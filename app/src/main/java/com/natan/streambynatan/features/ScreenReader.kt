package com.natan.streambynatan.features

import com.natan.streambynatan.live.LiveBus
import com.natan.streambynatan.live.LiveEngine
import com.natan.streambynatan.live.LiveMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * PEMBACA LAYAR saat berbagi layar: tulisan di layar yang sedang dibagikan dibaca pelan ke headset host.
 * - "baca layar": semua tulisan yang terlihat, dari atas.
 * - "baca bagian atas" / "baca bagian bawah": setengah layar saja.
 * - "baca layar dari …": mulai dari kalimat yang memuat kata itu.
 * - Setelah menggeser layar, "lanjut baca layar": hanya tulisan BARU yang belum dibacakan.
 * Ulangi, kalimat sebelumnya, jeda baca, berhenti baca, dll. sama seperti pembaca PDF.
 */
class ScreenReader(private val engine: LiveEngine) : SentenceReader() {
    /** Kalimat yang sudah dibacakan (supaya setelah digeser tidak diulang). */
    private val alreadyRead = HashSet<String>()

    override fun endMessage(): String = "Akhir tulisan di layar. Geser layar lalu ucapkan lanjut baca layar."

    private fun key(s: String) = TextTools.normalize(s)

    /**
     * Mengambil gambar layar yang sedang dibagikan, lalu membaca tulisannya.
     * Grafis siaran (logo brand di kiri atas, subtitle di bawah) tidak ikut dibaca.
     */
    private suspend fun capture(region: String): List<Sentence> {
        val bmp = engine.snapshot() ?: return emptyList()
        return withContext(Dispatchers.Default) {
            val w = bmp.width; val h = bmp.height
            val f = g.settings.current.features
            val blocks = TextReader.blocks(TextReader.read(bmp)).filter { b ->
                val r = b.box ?: return@filter true
                val cy = r.exactCenterY() / h
                val inBrand = f.brandMark && r.bottom < h * 0.16f && r.right < w * 0.5f
                val inSubtitle = f.subtitles && r.top > h * 0.86f
                val inRegion = when (region) { "top" -> cy < 0.5f; "bottom" -> cy >= 0.5f; else -> true }
                !inBrand && !inSubtitle && inRegion
            }.sortedWith(compareBy({ it.box?.top ?: 0 }, { it.box?.left ?: 0 }))
            bmp.recycle()
            sentencesFrom(blocks)
        }
    }

    private fun ready(): Boolean {
        if (engine.mode != LiveMode.SCREEN) { g.tts.whisper("Kamu sedang tidak berbagi layar."); return false }
        return true
    }

    /** "baca layar" / "baca bagian atas" / "baca bagian bawah". */
    fun readScreen(region: String = "all") {
        if (!ready()) return
        val my = ++token
        g.tts.stopWhisper()
        active = true
        scope.launch {
            val list = capture(region)
            if (my != token) return@launch
            alreadyRead.clear(); list.forEach { alreadyRead += key(it.text) }
            if (list.isNotEmpty()) LiveBus.feed("📱 Membaca layar: ${list.size} kalimat")
            begin(list, "Tidak ada tulisan yang terbaca di layar.")
        }
    }

    /** Setelah menggeser layar: hanya tulisan baru. */
    fun readMore() {
        if (!ready()) return
        val my = ++token
        g.tts.stopWhisper()
        active = true
        scope.launch {
            val list = capture("all").filter { key(it.text) !in alreadyRead }
            if (my != token) return@launch
            list.forEach { alreadyRead += key(it.text) }
            begin(list, "Tidak ada tulisan baru. Geser layar sedikit lagi, lalu ucapkan lanjut baca layar.")
        }
    }

    /** "baca layar dari …": mulai dari kalimat yang memuat kata-kata itu. */
    fun readFrom(words: String) {
        if (!ready()) return
        val my = ++token
        g.tts.stopWhisper()
        active = true
        scope.launch {
            val list = capture("all")
            if (my != token) return@launch
            alreadyRead.clear(); list.forEach { alreadyRead += key(it.text) }
            begin(list, "Tidak ada tulisan yang terbaca di layar.")
            if (list.isNotEmpty()) repeatFrom(words)
        }
    }

    override fun next() { if (!active) readScreen() else super.next() }
    override fun resume() { if (!active) readScreen() else super.resume() }

    fun clear() { stop(silent = true); alreadyRead.clear() }
}
