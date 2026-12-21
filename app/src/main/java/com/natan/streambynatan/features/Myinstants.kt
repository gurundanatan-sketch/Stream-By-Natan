package com.natan.streambynatan.features

import android.content.Context
import com.natan.streambynatan.audio.AudioDecoder
import com.natan.streambynatan.core.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Efek suara dari myinstants.com. Daftarnya dimuat langsung dari situs saat dibuka (tidak disalin ke server kita);
 * satu suara diunduh kecil-kecil ke cache HP, lalu diputar ke siaran. Cukup ketuk, tidak perlu mengetik.
 */
object Myinstants {
    data class Sound(val title: String, val path: String)

    private const val BASE = "https://www.myinstants.com"
    val sources = listOf("/en/index/id/" to "Terpopuler di Indonesia", "/en/trending/" to "Sedang tren")

    private val _categories = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val categories: StateFlow<List<Pair<String, String>>> = _categories
    private val _sounds = MutableStateFlow<List<Sound>>(emptyList())
    val sounds: StateFlow<List<Sound>> = _sounds
    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private var curPath = ""
    private var curPage = 0
    private val pcmCache = ConcurrentHashMap<String, ShortArray>()

    private fun get(url: String): String? = runCatching {
        Graph.http.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android 13) NataraStudioLive").build()).execute().use { r ->
            if (!r.isSuccessful) null else r.body?.string()
        }
    }.getOrNull()

    private fun clean(t: String) = t.replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").trim()

    private fun parseSounds(html: String): List<Sound> {
        val out = ArrayList<Sound>()
        val seen = HashSet<String>()
        val anchors = Regex("class=\"instant-link[^\"]*\"[^>]*>([^<]+)<").findAll(html).map { clean(it.groupValues[1]) }.toList()
        var idx = 0
        for (m in Regex("<button\\b[^>]*>").findAll(html)) {
            val tag = m.value
            val p = Regex("play\\('([^']+)'").find(tag)?.groupValues?.get(1) ?: continue
            if (!p.contains("/media/sounds/") || !seen.add(p)) { idx++; continue }
            val t = Regex("title=\"([^\"]*)\"").find(tag)?.groupValues?.get(1)?.let { clean(it).removePrefix("Play ").removeSuffix(" sound") }
            val title = (anchors.getOrNull(idx) ?: t ?: p.substringAfterLast('/').substringBeforeLast('.')).ifBlank { "Suara" }
            out += Sound(title, p)
            idx++
        }
        return out
    }

    /** Muat daftar kategori (sekali per sesi) dan halaman pertama dari sumber terpopuler. */
    suspend fun open() = withContext(Dispatchers.IO) {
        if (_categories.value.isNotEmpty() && _sounds.value.isNotEmpty()) return@withContext
        _busy.value = true; _status.value = "Memuat daftar suara…"
        val html = get("$BASE/en/index/id/")
        if (html == null) { _status.value = "Daftar suara belum bisa dimuat. Periksa internet lalu coba lagi."; _busy.value = false; return@withContext }
        _categories.value = sources + Regex("href=\"(/(?:[a-z]{2}/)?categories/([^\"/?]+)/?)\"").findAll(html)
            .map { it.groupValues[1] to URLDecoder.decode(it.groupValues[2], "UTF-8") }.distinctBy { it.first }.toList()
        curPath = sources[0].first; curPage = 1
        _sounds.value = parseSounds(html)
        _status.value = if (_sounds.value.isEmpty()) "Belum ada suara yang terbaca dari situs." else ""
        _busy.value = false
        prefetch(_sounds.value.take(12))
    }

    suspend fun choose(path: String) = withContext(Dispatchers.IO) {
        _busy.value = true; _status.value = "Memuat…"
        curPath = path; curPage = 1
        val html = get(BASE + path)
        _sounds.value = html?.let { parseSounds(it) }.orEmpty()
        _status.value = if (html == null) "Belum bisa memuat. Periksa internet." else if (_sounds.value.isEmpty()) "Kategori ini kosong." else ""
        _busy.value = false
        prefetch(_sounds.value.take(12))
    }

    suspend fun more() = withContext(Dispatchers.IO) {
        if (curPath.isBlank()) return@withContext
        _busy.value = true
        val html = get("$BASE$curPath?page=${curPage + 1}")
        val add = html?.let { parseSounds(it) }.orEmpty().filter { n -> _sounds.value.none { it.path == n.path } }
        if (add.isNotEmpty()) { curPage++; _sounds.value = _sounds.value + add; _status.value = "" } else _status.value = "Tidak ada suara lagi."
        _busy.value = false
        prefetch(add.take(8))
    }

    private fun fileOf(context: Context, path: String) = File(File(context.cacheDir, "myinstants").apply { mkdirs() }, path.hashCode().toUInt().toString() + ".mp3")

    private fun download(context: Context, s: Sound): File? {
        val f = fileOf(context, s.path)
        if (f.exists() && f.length() > 0) return f
        return runCatching {
            Graph.http.newCall(Request.Builder().url(BASE + s.path).header("User-Agent", "Mozilla/5.0 (Linux; Android 13) NataraStudioLive").build()).execute().use { r ->
                if (!r.isSuccessful) return null
                f.outputStream().use { o -> r.body!!.byteStream().copyTo(o) }
            }
            f
        }.getOrNull()?.takeIf { it.length() > 0 }
    }

    /** Unduh duluan sebagian suara supaya saat diketuk langsung bunyi. */
    private fun prefetch(list: List<Sound>) {
        val app = runCatching { Graph.app }.getOrNull() ?: return
        Thread { list.forEach { runCatching { download(app, it) } } }.start()
    }

    /** Putar ke siaran (penonton ikut mendengar). */
    fun play(context: Context, s: Sound, gain: Float) {
        Thread {
            val pcm = pcmCache[s.path] ?: run {
                val f = download(context, s) ?: run { _status.value = "Suara belum bisa diunduh. Periksa internet."; return@Thread }
                runCatching { AudioDecoder.decode(context, AudioDecoder.Src.FileSrc(f), Graph.mixer.sampleRate, Graph.mixer.channels, maxSeconds = 20) }.getOrNull()
                    ?.also { if (pcmCache.size < 60) pcmCache[s.path] = it }
            }
            if (pcm != null) { Graph.mixer.active = true; Graph.mixer.playEffect(pcm, gain) } else _status.value = "Suara ini tidak bisa diputar."
        }.start()
    }
}
