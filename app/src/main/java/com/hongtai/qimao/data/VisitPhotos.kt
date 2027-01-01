package com.hongtai.qimao.data

import android.database.sqlite.SQLiteDatabase
import androidx.core.content.contentValuesOf

const val MAX_VISIT_PHOTOS = 9
// A bounded row fits a 1 MiB cursor window, including its small preview.
internal const val MAX_JPEG_BYTES = 896 * 1024
internal const val MAX_THUMB_BYTES = 64 * 1024

sealed interface VisitPhoto {
    data class Stored(val visit: Long, val slot: Int) : VisitPhoto
    class Added internal constructor(internal val jpeg: ByteArray, internal val thumb: ByteArray) : VisitPhoto
}

fun Visit.photos(): List<VisitPhoto.Stored> = List(photoCount) { VisitPhoto.Stored(id, it) }

internal fun SQLiteDatabase.createPhotoTable() {
    execSQL("""CREATE TABLE visit_photos (
        visit INTEGER NOT NULL REFERENCES visits(id) ON DELETE CASCADE,
        slot INTEGER NOT NULL CHECK(slot >= 0 AND slot < $MAX_VISIT_PHOTOS),
        thumb BLOB NOT NULL CHECK(length(thumb) BETWEEN 1 AND $MAX_THUMB_BYTES),
        jpeg BLOB NOT NULL CHECK(length(jpeg) BETWEEN 1 AND $MAX_JPEG_BYTES),
        PRIMARY KEY(visit,slot)
    )""")
}

internal fun SQLiteDatabase.insertPhoto(visit: Long, slot: Int, photo: VisitPhoto.Added) {
    insertOrThrow("visit_photos", null, contentValuesOf(
        "visit" to visit, "slot" to slot, "thumb" to photo.thumb, "jpeg" to photo.jpeg
    ))
}

/** Called in the visit transaction. Retained photos stay in order and new pictures append. */
internal fun SQLiteDatabase.savePhotos(visit: Long, photos: List<VisitPhoto>) {
    checkInput(photos.size <= MAX_VISIT_PHOTOS, "每次进店最多添加 $MAX_VISIT_PHOTOS 张图片")
    val prior = select("SELECT slot FROM visit_photos WHERE visit=? ORDER BY slot", listOf(visit.toString())) { getInt(0) }
    val kept = photos.filterIsInstance<VisitPhoto.Stored>()
    val slots = kept.map { it.slot }
    checkInput(kept.all { it.visit == visit } && kept == photos.take(kept.size) &&
        prior.filter { it in slots } == slots, "进店图片已变化，请重新打开记录")
    for (slot in prior) {
        if (slot !in slots) delete("visit_photos", "visit=? AND slot=?", arrayOf("$visit", "$slot"))
    }
    // After deletions all moves are towards lower slots, so no source can be overwritten.
    slots.forEachIndexed { index, old ->
        if (index != old) check(update("visit_photos", contentValuesOf("slot" to index),
            "visit=? AND slot=?", arrayOf("$visit", "$old")) == 1)
    }
    photos.forEachIndexed { index, photo ->
        if (photo is VisitPhoto.Added) insertPhoto(visit, index, photo)
    }
}

internal fun Store.photoBytes(photo: VisitPhoto, full: Boolean): ByteArray = when (photo) {
    is VisitPhoto.Added -> if (full) photo.jpeg else photo.thumb
    is VisitPhoto.Stored -> {
        val column = if (full) "jpeg" else "thumb"
        readableDatabase.select("SELECT $column FROM visit_photos WHERE visit=? AND slot=?",
            listOf(photo.visit.toString(), photo.slot.toString())) { getBlob(0) }.single()
    }
}
