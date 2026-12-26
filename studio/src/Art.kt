package dev.nulldori.eamemu.studio

import android.content.Context
import android.graphics.*
import android.media.ExifInterface
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import java.io.IOException

fun Context.art(sid: String) = File(filesDir, "$sid.jpg")

// Only the resized image is retained. The original URI and EXIF data are discarded.
fun Context.importArt(uri: Uri, sid: String) {
    require(uri.scheme == "content")
    fun stream() = requireNotNull(contentResolver.openInputStream(uri))
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    stream().use { BitmapFactory.decodeStream(it, null, options) }
    require(options.outWidth > 0 && options.outHeight > 0)
    options.inSampleSize = sampleSize(options.outWidth, options.outHeight)
    options.inJustDecodeBounds = false
    val source = requireNotNull(stream().use { BitmapFactory.decodeStream(it, null, options) })
    val orientation = runCatching {
        stream().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
    }.getOrDefault(1)
    val matrix = Matrix().apply {
        postTranslate(-source.width / 2f, -source.height / 2f)
        postRotate(when (orientation) {
            3, 4 -> 180f
            5, 6 -> 90f
            7, 8 -> -90f
            else -> 0f
        })
        if (orientation in listOf(2, 4, 5, 7)) postScale(-1f, 1f)
        val scale = if (orientation in 5..8)
            maxOf(1080f / source.height, 681f / source.width)
        else maxOf(1080f / source.width, 681f / source.height)
        postScale(scale, scale)
        postTranslate(540f, 340.5f)
    }
    val output = Bitmap.createBitmap(1080, 681, Bitmap.Config.ARGB_8888)
    Canvas(output).drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
    source.recycle()
    try {
        saveArt(sid, output)
    } catch (e: IOException) {
        throw ArtWriteException(e)
    } finally { output.recycle() }
}

class ArtWriteException(cause: IOException) : IOException(cause)

private fun Context.saveArt(sid: String, output: Bitmap) {
    val file = AtomicFile(art(sid))
    val dest = file.startWrite()
    try {
        if (!output.compress(Bitmap.CompressFormat.JPEG, 92, dest)) throw IOException()
        file.finishWrite(dest)
    } catch (e: Exception) {
        file.failWrite(dest)
        throw e
    }
}
