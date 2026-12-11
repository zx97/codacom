package dev.codacom.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import java.io.File

/**
 * Image helpers shared by the composer preview and the conversation
 * thumbnails. Previews are always downsampled: a phone photo must never be
 * decoded at full resolution just to show a thumbnail. Sending keeps the
 * original bytes unless the "resize" option is enabled.
 */
fun decodeImageFile(file: File, maxDim: Int): Bitmap? = runCatching {
    decodeBytes(file.readBytes(), maxDim)
}.getOrNull()

fun decodeBase64Image(data: String, maxDim: Int): Bitmap? = runCatching {
    decodeBytes(Base64.decode(data, Base64.DEFAULT), maxDim)
}.getOrNull()

fun decodeImageUri(context: Context, uri: Uri, maxDim: Int): Bitmap? = runCatching {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDim) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
}.getOrNull()

fun readImageBytes(context: Context, uri: Uri): ByteArray? = runCatching {
    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
}.getOrNull()

/**
 * Copies [file] into the shared gallery, under `Pictures/codacom`, and returns
 * the MediaStore URI. The camera writes to a temporary file first because some
 * OEM camera apps ignore MediaStore URIs; the copy happens afterwards.
 */
fun saveToGallery(context: Context, file: File): Uri? = runCatching {
    if (!file.isFile || file.length() == 0L) return null
    val name = "codacom-${System.currentTimeMillis()}.jpg"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/codacom")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "codacom",
            ).apply { mkdirs() }
            put(MediaStore.Images.Media.DATA, File(dir, name).absolutePath)
        }
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
    runCatching {
        resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
    }.onFailure {
        resolver.delete(uri, null, null)
        return null
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
    }
    uri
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
