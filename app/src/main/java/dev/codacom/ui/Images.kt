package dev.codacom.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.File

/**
 * Image decoding helpers shared by the composer preview and the conversation
 * thumbnails. Everything is downsampled: a phone photo must never be decoded
 * at full resolution just to show a preview.
 */
fun decodeImageFile(file: File, maxDim: Int): Bitmap? = runCatching {
    decodeBytes(file.readBytes(), maxDim)
}.getOrNull()

fun decodeBase64Image(data: String, maxDim: Int): Bitmap? = runCatching {
    decodeBytes(Base64.decode(data, Base64.DEFAULT), maxDim)
}.getOrNull()

private fun decodeBytes(bytes: ByteArray, maxDim: Int): Bitmap? {
    if (bytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDim) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}
