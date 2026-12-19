package com.natan.streambynatan.features

import android.content.Context
import com.natan.streambynatan.BuildConfig
import com.natan.streambynatan.core.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * Bahan unduhan: efek suara & musik latar tambahan yang diunduh per item dari menu Sempurnakan saat live.
 * Disimpan di penyimpanan pribadi aplikasi (tidak muncul di galeri), dan bisa dihapus kapan saja.
 * Sumbernya rilis GitHub bertag "bahan" (gratis, tidak membebani server Natara).
 */
object Bahan {
    data class Item(val id: String, val kind: String, val label: String, val mood: String, val keywords: String, val file: String, val size: Long, val seconds: Double) {
        /** Ukuran yang mudah dibaca, misalnya "120 KB" atau "1,2 MB". */
        val sizeText: String get() = if (size >= 1_000_000) String.format(java.util.Locale("id"), "%.1f MB", size / 1_000_000.0) else "${(size / 1000).coerceAtLeast(1)} KB"
    }

    private val BASE = "https://github.com/${BuildConfig.GITHUB_REPO}/releases/download/bahan/"
    private val _items = MutableStateFlow<List<Item>>(emptyList())
    val items: StateFlow<List<Item>> = _items
    private val _downloaded = MutableStateFlow<Set<String>>(emptySet())
    val downloaded: StateFlow<Set<String>> = _downloaded
    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busy: StateFlow<Set<String>> = _busy
    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status

    fun dir(context: Context) = File(context.filesDir, "bahan").apply { mkdirs() }
    fun fileOf(context: Context, id: String): File? = _items.value.firstOrNull { it.id == id }?.let { File(dir(context), it.file) }?.takeIf { it.exists() }
        ?: File(dir(context), "$id.m4a").takeIf { it.exists() }

    private fun refreshDownloaded(context: Context) {
        _downloaded.value = dir(context).listFiles()?.filter { it.name.endsWith(".m4a") && it.length() > 0 }?.map { it.name.removeSuffix(".m4a") }?.toSet() ?: emptySet()
    }

    /** Ambil daftar bahan (sekali per sesi; daftar terakhir disimpan untuk dipakai tanpa internet). */
    suspend fun load(context: Context, force: Boolean = false) = withContext(Dispatchers.IO) {
        refreshDownloaded(context)
        if (_items.value.isNotEmpty() && !force) return@withContext
        val cache = File(dir(context), "bahan.json")
        val text = runCatching {
            Graph.http.newCall(Request.Builder().url(BASE + "bahan.json").build()).execute().use { r ->
                if (!r.isSuccessful) error("http ${r.code}")
                r.body!!.string().also { cache.writeText(it) }
            }
        }.getOrElse { if (cache.exists()) cache.readText() else { _status.value = "Daftar bahan belum bisa dimuat. Periksa internet lalu coba lagi."; return@withContext } }
        runCatching {
            val arr = JSONObject(text).getJSONArray("items")
            _items.value = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Item(o.getString("id"), o.optString("kind"), o.optString("label"), o.optString("mood"), o.optString("keywords"), o.getString("file"), o.optLong("size"), o.optDouble("seconds"))
            }
            _status.value = ""
        }
    }

    /** Unduh satu bahan. Mengembalikan true kalau berhasil. */
    suspend fun download(context: Context, item: Item): Boolean = withContext(Dispatchers.IO) {
        if (item.id in _busy.value) return@withContext false
        _busy.value = _busy.value + item.id
        try {
            val out = File(dir(context), item.file)
            val tmp = File(dir(context), item.file + ".part")
            val ok = runCatching {
                Graph.http.newCall(Request.Builder().url(BASE + item.file).build()).execute().use { r ->
                    if (!r.isSuccessful) error("http ${r.code}")
                    r.body!!.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                }
                tmp.length() > 0 && tmp.renameTo(out)
            }.getOrDefault(false)
            if (!ok) tmp.delete()
            refreshDownloaded(context)
            ok
        } finally { _busy.value = _busy.value - item.id }
    }

    /** Hapus semua bahan yang sudah diunduh. Mengembalikan jumlah byte yang dibebaskan. */
    fun deleteAll(context: Context): Long {
        var freed = 0L
        dir(context).listFiles()?.filter { it.name.endsWith(".m4a") || it.name.endsWith(".part") }?.forEach { freed += it.length(); it.delete(); Graph.sounds.invalidate(it.name.removeSuffix(".m4a")) }
        refreshDownloaded(context)
        return freed
    }

    fun usedBytes(context: Context): Long = dir(context).listFiles()?.filter { it.name.endsWith(".m4a") }?.sumOf { it.length() } ?: 0L
}
