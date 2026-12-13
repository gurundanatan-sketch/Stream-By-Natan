package com.natan.streambynatan.features

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/** Menyimpan gambar ke Galeri HP (folder Pictures/Natara Studio). */
object Gallery {
    const val FOLDER = "Natara Studio"

    fun saveBytes(context: Context, bytes: ByteArray, name: String, mime: String = "image/jpeg"): Boolean = runCatching {
        val fileName = name.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), " ").trim().ifBlank { "natara_${System.currentTimeMillis()}" } +
            if (mime == "image/png") ".png" else ".jpg"
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + FOLDER)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val r = context.contentResolver
            val uri = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            r.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
            r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), FOLDER).apply { mkdirs() }
            val f = File(dir, fileName)
            f.writeBytes(bytes)
            android.media.MediaScannerConnection.scanFile(context, arrayOf(f.absolutePath), arrayOf(mime), null)
        }
        true
    }.getOrDefault(false)

    fun saveFile(context: Context, file: File, name: String): Boolean {
        if (!file.exists()) return false
        val mime = if (file.extension.equals("png", true)) "image/png" else "image/jpeg"
        return saveBytes(context, file.readBytes(), name, mime)
    }
}
