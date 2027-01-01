package com.hongtai.qimao.data

import android.content.ContentValues
import androidx.core.database.sqlite.transaction
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.time.LocalDateTime
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

// Versioned, fixed column order. No SQL, database pages, URI or executable content from an input file.
private val layout = linkedMapOf(
    "people" to "id,name,phone,star,tag,removed",
    "visits" to "id,person,at,created,kind,model,budget,note",
    "tasks" to "id,person,due,done,result,note,notified",
    "choices" to "book,value"
)
private val magic = "HTQM01".toByteArray(Charsets.US_ASCII)
private const val MAX_DATA = 16 * 1024 * 1024
private const val SALT_SIZE = 16
private const val IV_SIZE = 12
private const val TAG_SIZE = 16

private fun cipher(mode: Int, password: CharArray, salt: ByteArray, iv: ByteArray): Cipher {
    checkInput(password.size in 8..128, "密码应为 8～128 位")
    val spec = PBEKeySpec(password, salt, 600_000, 256)
    try {
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        val key = try { SecretKeySpec(raw, "AES") } finally { raw.fill(0) }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG_SIZE * 8, iv))
            updateAAD(magic)
        }
    } finally {
        spec.clearPassword()
    }
}

fun Store.backup(output: OutputStream, password: CharArray) {
    val random = SecureRandom()
    val salt = ByteArray(SALT_SIZE).also(random::nextBytes)
    val iv = ByteArray(IV_SIZE).also(random::nextBytes)
    val cipher = cipher(Cipher.ENCRYPT_MODE, password, salt, iv)
    val data = ByteArrayOutputStream()
    val stream = DataOutputStream(data)
    readableDatabase.transaction {
        layout.forEach { (table, columns) ->
            rawQuery("SELECT $columns FROM $table ORDER BY rowid", null).use { c ->
                stream.writeInt(c.count)
                while (c.moveToNext()) {
                    for (i in 0 until c.columnCount) {
                        stream.writeBoolean(!c.isNull(i))
                        if (!c.isNull(i)) stream.writeUTF(c.getString(i))
                    }
                    checkInput(data.size() <= MAX_DATA, "数据超过本版 16 MiB 备份上限")
                }
            }
        }
    }
    checkInput(data.size() <= MAX_DATA, "数据超过本版 16 MiB 备份上限")
    val plain = data.toByteArray()
    val ciphertext = try { cipher.doFinal(plain) } finally { plain.fill(0) }
    output.write(magic)
    output.write(salt)
    output.write(iv)
    output.write(ciphertext)
    output.flush()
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

/** Authenticate all bytes first, then replace all business tables in one rollback-safe transaction. */
fun Store.restore(source: InputStream, password: CharArray) {
    val input = DataInputStream(source)
    val header = ByteArray(magic.size).also { input.readFully(it) }
    checkInput(header.contentEquals(magic), "不是当前版本的宏泰汽贸备份")
    val salt = ByteArray(SALT_SIZE).also { input.readFully(it) }
    val iv = ByteArray(IV_SIZE).also { input.readFully(it) }
    val ciphertext = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        checkInput(n > 0 && ciphertext.size() + n <= MAX_DATA + TAG_SIZE, "备份文件无效或超过大小限制")
        ciphertext.write(buf, 0, n)
    }
    val plain = try {
        cipher(Cipher.DECRYPT_MODE, password, salt, iv).doFinal(ciphertext.toByteArray())
    } catch (_: GeneralSecurityException) {
        throw InputError("密码错误或备份已损坏，未更改数据")
    }
    try {
        val stream = DataInputStream(ByteArrayInputStream(plain))
        writableDatabase.transaction {
            layout.keys.reversed().forEach { delete(it, null, null) }
            layout.forEach { (table, columns) ->
                val count = stream.readInt()
                require(count in 0..plain.size / 4)
                val names = columns.split(',')
                repeat(count) { insertOrThrow(table, null, checkedRow(table, names, stream)) }
            }
            require(stream.read() == -1)
            require(number("SELECT COUNT(*) FROM people p WHERE NOT EXISTS(SELECT 1 FROM visits WHERE person=p.id)") == 0L)
        }
    } finally {
        plain.fill(0)
    }
}
