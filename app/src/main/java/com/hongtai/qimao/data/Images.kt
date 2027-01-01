package com.hongtai.qimao.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.roundToInt

private const val IMAGE_EDGE = 2048
private const val THUMB_EDGE = 240

/** Decode one selection at a time. The only retained data is our own size-limited JPEG pair. */
internal fun preparePhoto(resolver: ContentResolver, uri: Uri): VisitPhoto.Added {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    val bitmap = if (Build.VERSION.SDK_INT >= 28) {
        // ImageDecoder applies EXIF (including mirrored orientations) before returning pixels.
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val w = info.size.width
            val h = info.size.height
            val edge = maxOf(w, h)
            if (edge > IMAGE_EDGE) {
                val scale = IMAGE_EDGE.toDouble() / edge
                decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
            }
        }
    } else decodeLegacy(resolver, uri)
    return try {
        val data = encode(bitmap, IMAGE_EDGE, 87, MAX_JPEG_BYTES)
        VisitPhoto.Added(data, encode(bitmap, THUMB_EDGE, 78, MAX_THUMB_BYTES))
    } finally {
        bitmap.recycle()
    }
}

private fun decodeLegacy(resolver: ContentResolver, uri: Uri): Bitmap {
    fun open() = checkNotNull(resolver.openInputStream(uri))
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, options) }
    require(options.outWidth > 0 && options.outHeight > 0)
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > IMAGE_EDGE) {
        options.inSampleSize *= 2
    }
    val orientation = try {
        open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
    } catch (_: IOException) { ExifInterface.ORIENTATION_NORMAL }
    val source = requireNotNull(open().use { BitmapFactory.decodeStream(it, null, options) })
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
        else -> return source
    }
    return try { Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true) }
    finally { source.recycle() }
}

// Scaling before each retry bounds even very detailed photographs. Re-encoding drops GPS/EXIF.
private fun encode(source: Bitmap, edge: Int, quality: Int, limit: Int): ByteArray {
    val original = maxOf(source.width, source.height)
    var target = minOf(original, edge)
    while (true) {
        val frame = if (target == original && !source.hasAlpha()) source else {
            val scale = target.toDouble() / original
            val w = (source.width * scale).roundToInt().coerceAtLeast(1)
            val h = (source.height * scale).roundToInt().coerceAtLeast(1)
            createBitmap(w, h).also {
                Canvas(it).apply {
                    drawColor(Color.WHITE)
                    drawBitmap(source, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
                }
            }
        }
        val out = ByteArrayOutputStream()
        try {
            check(frame.compress(Bitmap.CompressFormat.JPEG, quality, out))
        } finally {
            if (frame !== source) frame.recycle()
        }
        if (out.size() <= limit) return out.toByteArray()
        check(target > 96)
        target = target * 4 / 5
    }
}

/** Restores never trust dimensions or allocate a bitmap using unbounded archive values. */
internal fun readBackupPhoto(jpeg: ByteArray): VisitPhoto.Added {
    require(jpeg.size in 1..MAX_JPEG_BYTES)
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)
    require(options.outMimeType == "image/jpeg" && options.outWidth in 1..IMAGE_EDGE && options.outHeight in 1..IMAGE_EDGE)
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize >= 2 * THUMB_EDGE) {
        options.inSampleSize *= 2
    }
    val bitmap = requireNotNull(BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options))
    return try { VisitPhoto.Added(jpeg, encode(bitmap, THUMB_EDGE, 78, MAX_THUMB_BYTES)) }
    finally { bitmap.recycle() }
}
