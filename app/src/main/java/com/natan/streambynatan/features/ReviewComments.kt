package com.natan.streambynatan.features

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import com.google.mlkit.vision.text.Text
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

    private fun load(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    }

    private fun save(context: Context, b: Bitmap, account: String, text: String, identity: Rect?): ReviewComment {
        val id = "rv_" + System.currentTimeMillis() + "_" + (1000..9999).random()
        val f = File(dir(context), "$id.png")
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val box = identity?.let { "${it.left},${it.top},${it.right},${it.bottom}" }.orEmpty()
        return ReviewComment(id, f.absolutePath, account, text, identityBox = box)
    }

    /**
     * Menyiapkan screenshot komentar. Kalau "Pangkas komentar otomatis" menyala, kotak-kotak komentar dicari
     * di screenshot (foto profil, nama akun, isi komentar), lalu masing-masing dipotong jadi satu gambar.
     * Hasilnya bisa lebih dari satu kalau dalam satu screenshot ada beberapa komentar.
     */
    suspend fun prepare(context: Context, uri: Uri, autoCrop: Boolean): List<ReviewComment> = withContext(Dispatchers.IO) {
        runCatching {
            val b = load(context, uri) ?: return@runCatching emptyList()
            val t = TextReader.read(b)
            val found = if (autoCrop) detect(b, t) else emptyList()
            val out = if (found.isEmpty()) {
                val (account, text, identity) = parseText(b, t)
                listOf(save(context, b, account, text, identity))
            } else found.map { c ->
                val crop = Bitmap.createBitmap(b, c.box.left, c.box.top, c.box.width(), c.box.height())
                val idBox = c.identity?.let { Rect(it.left - c.box.left, it.top - c.box.top, it.right - c.box.left, it.bottom - c.box.top) }
                save(context, crop, c.account, c.text, idBox).also { if (crop !== b) crop.recycle() }
            }
            b.recycle()
            out
        }.getOrDefault(emptyList())
    }

    /** Untuk kecocokan dengan versi sebelumnya: satu gambar, tanpa pangkas. */
    suspend fun import(context: Context, uri: Uri): ReviewComment? = prepare(context, uri, false).firstOrNull()

    private val noise = listOf(
        Regex("^\\d+\\s*(detik|dtk|menit|mnt|jam|hari|minggu|mgg|bulan|bln|tahun|thn|[smhdjw])\\b.*", RegexOption.IGNORE_CASE),
        Regex("^(balas|suka|reply|like|likes|terjemahkan|lihat terjemahan|see translation|penulis|author|disematkan|pinned|edited|diedit|kreator|creator)\\b.*", RegexOption.IGNORE_CASE),
        Regex("^(lihat|view|tampilkan|sembunyikan|hide)\\s.*(balasan|repl|komentar|comment).*", RegexOption.IGNORE_CASE),
        Regex("^[\\d.,]+\\s*(rb|k|jt|m)?$", RegexOption.IGNORE_CASE),
        Regex("^[·•|\\-\\s]+$"),
        Regex(".*(tambahkan komentar|tulis komentar|add comment|add a comment|komentari|ketik komentar).*", RegexOption.IGNORE_CASE),
        Regex("^\\d[\\d.,]*\\s*(rb|k|jt)?\\s*(komentar|comments?)$", RegexOption.IGNORE_CASE),
        Regex("^(komentar|comments?|urutkan|sort by|teratas|terbaru)$", RegexOption.IGNORE_CASE),
        Regex("^\\d{1,2}[.:]\\d{2}.*"),
    )
    private fun isNoise(l: String) = noise.any { it.matches(l.trim()) }

    private data class Line(val text: String, val box: Rect)
    private data class Found(val box: Rect, val account: String, val text: String, val identity: Rect?)

    private fun lines(t: Text?): List<Line> = t?.textBlocks.orEmpty().flatMap { it.lines }
        .mapNotNull { l -> l.boundingBox?.let { Line(l.text.trim(), it) } }.filter { it.text.isNotBlank() }.sortedBy { it.box.top }

    private fun looksLikeName(l: String) = l.length <= 40 && !l.endsWith(".") && !l.endsWith("?") && !l.endsWith("!") && l.split(' ').size <= 5

    /** Menebak nama akun (baris pendek pertama) dan isi komentar (sisanya) dari gambar utuh. */
    private fun parseText(b: Bitmap, t: Text?): Triple<String, String, Rect?> {
        val all = lines(t).filter { !isNoise(it.text) }
        if (all.isEmpty()) return Triple("", "", null)
        val nameIdx = all.indexOfFirst { looksLikeName(it.text) }.coerceAtLeast(0)
        val nameLine = all[nameIdx]
        val account = nameLine.text.substringBefore(" · ").removeSuffix(":").trim()
        val text = all.filterIndexed { i, _ -> i != nameIdx }.joinToString(" ") { it.text }.replace(Regex("\\s+"), " ").trim()
        return Triple(account, text, identityRect(nameLine.box, b.width, b.height))
    }

    fun parse(b: Bitmap): Pair<String, String> { val (a, t, _) = parseText(b, TextReader.read(b)); return a to t }

    /** Daerah foto profil (di kiri nama) + nama akun. */
    private fun identityRect(name: Rect, w: Int, h: Int): Rect {
        val lh = name.height().coerceAtLeast(12)
        val left = (name.left - lh * 3).coerceAtLeast(0)
        return Rect(left, (name.top - lh).coerceAtLeast(0), (name.right + lh / 2).coerceAtMost(w), (name.bottom + lh).coerceAtMost(h))
    }

    /** Mencari kotak-kotak komentar di screenshot layar penuh. */
    private fun detect(b: Bitmap, t: Text?): List<Found> {
        val w = b.width; val h = b.height
        // bilah status (jam, baterai) di paling atas tidak dipakai
        val all = lines(t).filter { it.box.top > h * 0.05f }
        if (all.size < 2) return emptyList()
        val mh = all.map { it.box.height() }.sorted()[all.size / 2].coerceAtLeast(10)
        // kelompokkan baris yang berdekatan: jarak besar = komentar baru
        val groups = ArrayList<MutableList<Line>>()
        for (l in all) {
            val cur = groups.lastOrNull()
            val bottom = cur?.maxOf { it.box.bottom } ?: Int.MIN_VALUE
            if (cur == null || l.box.top - bottom > mh * 0.85f) groups += mutableListOf(l) else cur += l
        }
        val out = ArrayList<Found>()
        for (gr in groups) {
            val content = gr.filter { !isNoise(it.text) }
            if (content.isEmpty()) continue
            val nameLine = content.first().takeIf { content.size >= 2 && looksLikeName(it.text) }
            val account = nameLine?.text?.substringBefore(" · ")?.removeSuffix(":")?.trim().orEmpty()
            val text = content.filter { it !== nameLine }.joinToString(" ") { it.text }.replace(Regex("\\s+"), " ").trim()
            if (text.length < 2) continue
            // komentar biasanya punya nama akun + isi; satu baris pendek tanpa nama (judul, tombol) dilewati
            if (nameLine == null && content.size == 1 && text.length < 12) continue
            val minL = gr.minOf { it.box.left }; val maxR = gr.maxOf { it.box.right }
            val top = gr.minOf { it.box.top }; val bot = gr.maxOf { it.box.bottom }
            // foto profil ada di kiri tulisan
            val avatar = if (minL > mh * 2) (mh * 2.8f).toInt() else 0
            val pad = (mh * 0.6f).toInt()
            val box = Rect((minL - avatar - pad).coerceAtLeast(0), (top - pad).coerceAtLeast(0), (maxR + pad * 2).coerceAtMost(w), (bot + pad).coerceAtMost(h))
            if (box.width() < 40 || box.height() < 20) continue
            out += Found(box, account, text, nameLine?.let { identityRect(it.box, w, h) })
            if (out.size >= 12) break
        }
        return out
    }

    fun delete(item: ReviewComment) { runCatching { File(item.image).delete() } }

    /** Menyamarkan foto profil & nama akun (dipakai saat ditampilkan, gambar aslinya tetap). */
    fun blurIdentity(b: Bitmap, box: String): Bitmap {
        val p = box.split(',').mapNotNull { it.trim().toIntOrNull() }
        if (p.size != 4) return b
        val r = Rect(p[0].coerceIn(0, b.width - 1), p[1].coerceIn(0, b.height - 1), p[2].coerceIn(1, b.width), p[3].coerceIn(1, b.height))
        if (r.width() < 4 || r.height() < 4) return b
        val out = b.copy(Bitmap.Config.ARGB_8888, true)
        val part = Bitmap.createBitmap(out, r.left, r.top, r.width(), r.height())
        val tiny = Bitmap.createScaledBitmap(part, (r.width() / 14).coerceAtLeast(1), (r.height() / 14).coerceAtLeast(1), true)
        val big = Bitmap.createScaledBitmap(tiny, r.width(), r.height(), true)
        android.graphics.Canvas(out).drawBitmap(big, r.left.toFloat(), r.top.toFloat(), null)
        return out
    }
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
            val d = g.settings.current.reviewDisplay
            val bmp = withContext(Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(item.image)?.let { if (d.blurIdentity && item.identityBox.isNotBlank()) ReviewImport.blurIdentity(it, item.identityBox) else it } }.getOrNull()
            }
            if (bmp == null) { g.tts.whisper("Gambar komentar tidak bisa dibuka."); return@launch }
            engine.stageHost.stage.show("review", ReviewCardItem(bmp, if (d.blurIdentity) "" else title, item.source, Brand.current(), d.sizePct, d.bottomPct, d.fillBottom), 0)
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
