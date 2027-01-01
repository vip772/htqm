package com.hongtai.qimao.data

import android.content.ContentValues
import androidx.core.database.sqlite.transaction
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDateTime

// Versioned, fixed column order. No SQL, database pages, URI or executable content from an input file.
private val layout = linkedMapOf(
    "people" to "id,name,phone,star,tag,removed",
    "visits" to "id,person,at,created,kind,model,budget,note",
    "tasks" to "id,person,due,done,result,note,notified",
    "choices" to "book,value"
)

fun Store.backup(output: OutputStream, password: CharArray) = writeBackup(output, password) { stream ->
    readableDatabase.transaction {
        layout.forEach { (table, columns) ->
            rawQuery("SELECT $columns FROM $table ORDER BY rowid", null).use { c ->
                stream.writeInt(c.count)
                while (c.moveToNext()) {
                    for (i in 0 until c.columnCount) {
                        stream.writeBoolean(!c.isNull(i))
                        if (!c.isNull(i)) stream.writeUTF(c.getString(i))
                    }
                }
            }
        }
        stream.writeLong(number("SELECT COUNT(*) FROM visit_photos"))
        rawQuery("SELECT visit,slot,jpeg FROM visit_photos ORDER BY visit,slot", null).use { c ->
            while (c.moveToNext()) {
                val jpeg = c.getBlob(2)
                stream.writeLong(c.getLong(0))
                stream.writeByte(c.getInt(1))
                stream.writeInt(jpeg.size)
                stream.write(jpeg)
            }
        }
    }
}

private fun checkedRow(table: String, names: List<String>, input: DataInputStream): ContentValues {
    val row = ContentValues()
    for (name in names) {
        if (!input.readBoolean()) {
            require(name == "removed" || name == "done")
            row.putNull(name)
            continue
        }
        val v = input.readUTF()
        when (name) {
            "id", "person" -> require(v.toLong() in 1..Long.MAX_VALUE / 2)
            "removed", "due", "done", "created" -> require(v.toLong() in 0L..253402300799999L)
            "star", "notified" -> require(v == "0" || v == "1")
            "name" -> require(v.isNotBlank() && v.length <= 60)
            "phone" -> require(phoneKey(v) == v)
            "kind" -> Kind.valueOf(v)
            "book" -> Book.valueOf(v)
            "at" -> require(LocalDateTime.parse(v, stampFormat).format(stampFormat) == v)
            "budget", "tag" -> require(v.length <= 40)
            "result" -> require(v.length <= 60)
            "model", "value" -> require(v.length <= 100)
            "note" -> require(v.length <= 2000)
            else -> error("Unknown field")
        }
        row.put(name, v)
    }
    if (table == "choices") {
        val value = row.getAsString("value")
        require(value.isNotBlank() && (row.getAsString("book") != Book.TAG.name || value.length <= 40))
    }
    return row
}

/** Staged writes stay invisible until the format, references and final authentication all pass. */
fun Store.restore(source: InputStream, password: CharArray) = readBackup(source, password) { stream, hasPhotos ->
    // Reading the first record authenticates the first segment before touching the database.
    val people = stream.readInt()
    writableDatabase.transaction {
        layout.keys.reversed().forEach { delete(it, null, null) }
        layout.forEach { (table, columns) ->
            val count = if (table == "people") people else stream.readInt()
            require(count >= 0)
            val names = columns.split(',')
            repeat(count) { insertOrThrow(table, null, checkedRow(table, names, stream)) }
        }
        if (hasPhotos) {
            val count = stream.readLong()
            require(count in 0..number("SELECT COUNT(*) FROM visits") * MAX_VISIT_PHOTOS)
            var previous = 0L
            var nextSlot = 0
            for (i in 0L until count) {
                val visit = stream.readLong()
                if (visit != previous) {
                    require(visit > previous)
                    previous = visit
                    nextSlot = 0
                }
                val slot = stream.readUnsignedByte()
                require(slot == nextSlot && slot < MAX_VISIT_PHOTOS)
                nextSlot++
                val length = stream.readInt()
                require(length in 1..MAX_JPEG_BYTES)
                val photo = readBackupPhoto(ByteArray(length).also(stream::readFully))
                insertPhoto(visit, slot, photo)
            }
        }
        require(stream.read() == -1)
        require(number("SELECT COUNT(*) FROM people p WHERE NOT EXISTS(SELECT 1 FROM visits WHERE person=p.id)") == 0L)
    }
}
