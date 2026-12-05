package com.natan.streambynatan.features

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.ReviewComment
import com.natan.streambynatan.live.LiveBus
import com.natan.streambynatan.live.LiveEngine
import com.natan.streambynatan.overlay.Brand
import com.natan.streambynatan.overlay.ReviewCardItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * REVIEW KOMENTAR: screenshot komentar dari media sosial lain disiapkan sebelum live.
 * Nama akun & isi komentar dibaca otomatis dari gambarnya (bisa diperbaiki).
 */
object ReviewImport {
    private fun dir(context: Context) = File(context.filesDir, "review").apply { mkdirs() }

    /** Menyalin gambar ke penyimpanan aplikasi (supaya tetap ada walau gambar aslinya dipindah) dan membaca tulisannya. */
    suspend fun import(context: Context, uri: Uri): ReviewComment? = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
            val b = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return@runCatching null
            val id = "rv_" + System.currentTimeMillis() + "_" + (100..999).random()
            val f = File(dir(context), "$id.png")
            f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val (account, text) = parse(b)
            b.recycle()
            ReviewComment(id, f.absolutePath, account, text)
        }.getOrNull()
    }

    private val noise = listOf(
        Regex("^\\d+\\s*(detik|dtk|menit|mnt|jam|hari|minggu|mgg|bulan|bln|tahun|thn|[smhdjw])\\b.*", RegexOption.IGNORE_CASE),
        Regex("^(balas|suka|reply|like|likes|terjemahkan|lihat terjemahan|see translation|penulis|author|disematkan|pinned|edited|diedit)\\b.*", RegexOption.IGNORE_CASE),
        Regex("^lihat \\d+ balasan.*", RegexOption.IGNORE_CASE),
        Regex("^view \\d+ repl.*", RegexOption.IGNORE_CASE),
        Regex("^[\\d.,]+\\s*(rb|k|jt|m)?$", RegexOption.IGNORE_CASE),
        Regex("^[·•|\\-\\s]+$"),
    )

    /** Menebak nama akun (baris pendek pertama) dan isi komentar (sisanya). */
    fun parse(b: Bitmap): Pair<String, String> {
        val t = TextReader.read(b) ?: return "" to ""
        val lines = t.textBlocks.flatMap { it.lines }.sortedBy { it.boundingBox?.top ?: 0 }
            .map { it.text.trim() }.filter { l -> l.isNotBlank() && noise.none { it.matches(l) } }
        if (lines.isEmpty()) return "" to ""
        val nameIdx = lines.indexOfFirst { l -> l.length <= 40 && !l.endsWith(".") && !l.endsWith("?") && l.split(' ').size <= 5 }.coerceAtLeast(0)
        val account = lines[nameIdx].substringBefore(" · ").removeSuffix(":").trim()
        val text = lines.filterIndexed { i, _ -> i != nameIdx }.joinToString(" ").replace(Regex("\\s+"), " ").trim()
        return account to text
    }

    fun delete(item: ReviewComment) { runCatching { File(item.image).delete() } }
}

/**
 * Menampilkan review komentar saat live: gambar komentar di tengah bawah dengan animasi sinematik,
 * nama akun & isi dibacakan pelan ke headset, dan setiap komentar dicatat jadi satu potongan video
 * (dari ditampilkan sampai "review komentar berikutnya" / "tutup review komentar").
 */
class ReviewShow(private val context: Context, private val engine: LiveEngine, private val brain: LiveBrain) {
    private val g = Graph
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    @Volatile var current: ReviewComment? = null; private set
    val active: Boolean get() = current != null

    private fun list() = g.settings.current.reviewComments

    /** Komentar pertama yang belum ditampilkan. */
    fun showNextUnseen() {
        val l = list()
        if (l.isEmpty()) { g.tts.whisper("Belum ada review komentar. Siapkan di Pengaturan, Review komentar."); return }
        val item = l.firstOrNull { !it.done && it.id != current?.id } ?: run { g.tts.whisper("Semua review komentar sudah ditampilkan."); close(); return }
        show(item)
    }

    fun next() {
        val l = list()
        val cur = current ?: return showNextUnseen()
        val i = l.indexOfFirst { it.id == cur.id }
        val nxt = l.drop(i + 1).firstOrNull { !it.done } ?: l.getOrNull(i + 1)
        if (nxt == null) { g.tts.whisper("Ini review komentar terakhir."); close(); return }
        show(nxt)
    }

    fun previous() {
        val l = list()
        val cur = current ?: return
        val i = l.indexOfFirst { it.id == cur.id }
        val prev = l.getOrNull(i - 1) ?: run { g.tts.whisper("Ini review komentar pertama."); return }
        show(prev)
    }

    fun show(item: ReviewComment) {
        val title = item.account.ifBlank { "Penonton" }
        // klip: satu komentar = satu potongan video
        g.recordings.beginMoment("Review komentar - $title", "review")
        current = item
        scope.launch {
            val bmp = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(item.image) }.getOrNull() }
            if (bmp == null) { g.tts.whisper("Gambar komentar tidak bisa dibuka."); return@launch }
            engine.stageHost.stage.show("review", ReviewCardItem(bmp, title, item.source, Brand.current()), 0)
            g.settings.update { s -> s.copy(reviewComments = s.reviewComments.map { if (it.id == item.id) it.copy(done = true) else it }) }
            read()
            LiveBus.feed("💬 Review komentar: $title")
            runCatching { brain.insight.chapter("Review komentar: $title") }
        }
    }

    /** Membacakan nama akun & isi komentar ke headset (pelan). */
    fun read() {
        val c = current ?: return
        if (!g.settings.current.features.reviewReadAloud) return
        g.tts.stopWhisper()
        val rate = g.settings.current.presentation.readRate.coerceIn(0.4f, 1.5f)
        g.tts.whisper("Komentar dari ${c.account.ifBlank { "penonton" }}.", rate)
        if (c.text.isNotBlank()) g.tts.whisper(c.text, rate)
        LiveBus.hostNote("${c.account}: ${c.text}")
    }

    fun close() {
        if (current == null) return
        engine.stageHost.stage.hide("review")
        g.recordings.endMoment()
        current = null
        g.tts.whisper("Review komentar ditutup.")
    }

    fun stop() { if (current != null) { engine.stageHost.stage.hide("review"); g.recordings.endMoment(); current = null } }
}
