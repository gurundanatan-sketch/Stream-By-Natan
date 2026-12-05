package com.natan.streambynatan.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * GAMBAR & VIDEO DARI GALERI MODERATOR untuk overlay di siaran host.
 * Tanpa server tambahan: file dipotong kecil-kecil dan dikirim lewat Firestore ruang tamu
 * (hanya host & moderator yang bisa membaca). Setelah host mengambilnya, salinan di Firestore dihapus.
 */
object ModMedia {
    /** Ukuran potongan sebelum base64 (hasil base64 ±933 KB, di bawah batas 1 MB per dokumen). */
    private const val CHUNK = 700_000
    const val MAX_VIDEO_BYTES = 20L * 1024 * 1024

    data class Item(val id: String, val name: String, val type: String, val file: File)

    private fun db() = FirebaseFirestore.getInstance()

    private fun sizeOf(context: Context, uri: Uri): Long = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst()) c.getLong(0) else -1L } ?: -1L
    }.getOrDefault(-1L)

    /** Gambar diperkecil (maks. 1600 px). PNG tetap PNG supaya latar transparan tidak hilang. */
    private fun imageBytes(context: Context, uri: Uri): ByteArray? {
        val mime = context.contentResolver.getType(uri).orEmpty()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
        val b = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
        val sc = 1600f / maxOf(b.width, b.height)
        val scaled = if (sc < 1f) Bitmap.createScaledBitmap(b, (b.width * sc).toInt(), (b.height * sc).toInt(), true) else b
        val out = ByteArrayOutputStream()
        if (mime.contains("png") || scaled.hasAlpha()) scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
        else scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return out.toByteArray()
    }

    /**
     * Moderator mengirim gambar/video. [progress] dipanggil dengan kalimat kemajuan.
     * Mengembalikan id media, atau melempar galat dengan pesan yang bisa dibacakan.
     */
    suspend fun send(context: Context, room: String, uri: Uri, type: String, name: String, progress: (String) -> Unit): String = withContext(Dispatchers.IO) {
        val me = Graph.firebase.uid ?: error("Masuk akun dulu.")
        val bytes: ByteArray = if (type == "image") imageBytes(context, uri) ?: error("Gambar tidak bisa dibuka.")
        else {
            val size = sizeOf(context, uri)
            if (size > MAX_VIDEO_BYTES) error("Video terlalu besar (${size / 1024 / 1024} MB). Maksimal 20 MB, sekitar 1 menit. Potong dulu videonya.")
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Video tidak bisa dibuka.")
        }
        if (bytes.size > MAX_VIDEO_BYTES) error("File terlalu besar. Maksimal 20 MB.")
        val chunks = (bytes.size + CHUNK - 1) / CHUNK
        val ref = db().collection("rooms").document(room).collection("media").document()
        ref.set(mapOf("uid" to me, "by" to (Graph.firebase.displayName ?: "Moderator"), "name" to name.take(60),
            "type" to type, "size" to bytes.size, "chunks" to chunks, "at" to System.currentTimeMillis(), "ready" to false)).await()
        for (i in 0 until chunks) {
            val part = bytes.copyOfRange(i * CHUNK, minOf(bytes.size, (i + 1) * CHUNK))
            ref.collection("chunks").document(i.toString()).set(mapOf("i" to i, "d" to Base64.encodeToString(part, Base64.NO_WRAP))).await()
            if (chunks > 1) withContext(Dispatchers.Main) { progress("Mengirim ${i + 1} dari $chunks bagian…") }
        }
        ref.update("ready", true).await()
        ref.id
    }

    /** Host mengambil media dari moderator, menyimpannya di HP, lalu menghapus salinan di Firestore. */
    suspend fun fetch(context: Context, room: String, id: String): Item = withContext(Dispatchers.IO) {
        val ref = db().collection("rooms").document(room).collection("media").document(id)
        var doc = ref.get().await()
        // tunggu sampai semua bagian terkirim (maks. ±2 menit)
        var waited = 0
        while (doc.getBoolean("ready") != true && waited < 120) { kotlinx.coroutines.delay(1000); waited++; doc = ref.get().await() }
        if (!doc.exists()) error("Media tidak ditemukan.")
        val type = doc.getString("type") ?: "image"
        val name = doc.getString("name") ?: "Dari moderator"
        val chunks = (doc.getLong("chunks") ?: 0L).toInt()
        val dir = File(context.cacheDir, "modmedia").apply { mkdirs() }
        val f = File(dir, "$id." + if (type == "video") "mp4" else "img")
        f.outputStream().use { out ->
            for (i in 0 until chunks) {
                val c = ref.collection("chunks").document(i.toString()).get().await()
                out.write(Base64.decode(c.getString("d").orEmpty(), Base64.NO_WRAP))
            }
        }
        // salinan di Firestore tidak diperlukan lagi
        runCatching {
            for (i in 0 until chunks) ref.collection("chunks").document(i.toString()).delete()
            ref.delete()
        }
        Item(id, name, type, f)
    }

    /** Menghapus file sementara setelah live. */
    fun clearCache(context: Context) { runCatching { File(context.cacheDir, "modmedia").deleteRecursively() } }
}
