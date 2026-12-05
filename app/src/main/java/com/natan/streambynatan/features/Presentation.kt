package com.natan.streambynatan.features

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.overlay.StageView
import kotlin.math.max
import kotlin.math.min

/**
 * MODE PRESENTASI: file PDF dari mana saja di HP tampil di siaran, halaman diganti lewat suara,
 * tombol, operator, atau otomatis. Posisi halaman dibisikkan ("Halaman 3 dari 12").
 */
class Presentation(private val context: Context, private val stage: StageView) {
    private val main = Handler(Looper.getMainLooper())
    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    @Volatile var pageCount = 0; private set
    @Volatile var page = 0; private set
    @Volatile var name = ""; private set
    private var item: PdfItem? = null
    /** Gambar host kecil di pojok (kalau mesin siaran punya gambar kamera terpisah). */
    var hostFrame: (() -> Bitmap?)? = null

    val active: Boolean get() = renderer != null && stage.isShowing(ID)

    /** Membuka PDF. Mengembalikan pesan galat, atau null bila berhasil. */
    fun open(uri: Uri, displayName: String): String? {
        close(silent = true)
        return runCatching {
            val fd = context.contentResolver.openFileDescriptor(uri, "r") ?: return "File PDF tidak bisa dibuka."
            val r = PdfRenderer(fd)
            if (r.pageCount == 0) { r.close(); fd.close(); return "PDF ini tidak punya halaman." }
            pfd = fd; renderer = r; pageCount = r.pageCount; page = 0
            name = displayName.ifBlank { "Presentasi" }
            val it = PdfItem().also { item = it }
            stage.show(ID, it)
            render()
            scheduleAuto()
            Graph.tts.whisper("Presentasi $name dibuka. Halaman 1 dari $pageCount.")
            null
        }.getOrElse { "PDF tidak bisa dibuka: ${it.message?.take(80)}" }
    }

    @Synchronized private fun render() {
        val r = renderer ?: return
        runCatching {
            val p = r.openPage(page)
            val targetW = 1280
            val h = (targetW.toFloat() * p.height / max(1, p.width)).toInt().coerceIn(200, 4000)
            val bmp = Bitmap.createBitmap(targetW, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            p.close()
            item?.setPage(bmp, "${page + 1} / $pageCount")
        }
    }

    /** Gambar halaman beresolusi tinggi untuk dibaca tulisannya (pembaca PDF). */
    @Synchronized fun renderForReading(index: Int = page): Bitmap? {
        val r = renderer ?: return null
        return runCatching {
            val p = r.openPage(index.coerceIn(0, pageCount - 1))
            val w = 1800
            val h = (w.toFloat() * p.height / max(1, p.width)).toInt().coerceIn(300, 6000)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            p.close()
            bmp
        }.getOrNull()
    }

    /** Dipanggil setiap kali halaman berganti (untuk pembaca PDF). */
    var onPageChanged: ((Int) -> Unit)? = null

    private fun announce() {
        onPageChanged?.invoke(page)
        Graph.tts.whisper("Halaman ${page + 1} dari $pageCount.")
        com.natan.streambynatan.live.LiveBus.announce("Halaman ${page + 1} dari $pageCount")
    }

    fun next() { if (renderer == null) return noPdf(); if (page >= pageCount - 1) { Graph.tts.whisper("Sudah halaman terakhir."); return }; page++; render(); announce(); scheduleAuto() }
    fun prev() { if (renderer == null) return noPdf(); if (page <= 0) { Graph.tts.whisper("Sudah halaman pertama."); return }; page--; render(); announce(); scheduleAuto() }
    fun goTo(n: Int) { if (renderer == null) return noPdf(); val t = (n - 1).coerceIn(0, pageCount - 1); page = t; render(); announce(); scheduleAuto() }
    fun first() = goTo(1)
    fun last() = goTo(pageCount)
    fun scroll(down: Boolean) {
        val it = item ?: return noPdf()
        if (!it.scroll(if (down) 0.4f else -0.4f)) Graph.tts.whisper(if (down) "Sudah paling bawah." else "Sudah paling atas.")
    }
    fun whereAmI() { if (renderer == null) noPdf() else announce() }

    private fun noPdf() { Graph.tts.whisper("Belum ada presentasi yang dibuka.") }

    private val autoNext = Runnable {
        if (renderer == null) return@Runnable
        if (page < pageCount - 1) next() else Graph.tts.whisper("Presentasi sampai halaman terakhir.")
    }

    private fun scheduleAuto() {
        main.removeCallbacks(autoNext)
        val sec = Graph.settings.current.presentation.autoSeconds
        if (sec > 0 && renderer != null) main.postDelayed(autoNext, sec * 1000L)
    }

    fun close(silent: Boolean = false) {
        main.removeCallbacks(autoNext)
        val had = renderer != null
        stage.hide(ID)
        synchronized(this) {
            runCatching { renderer?.close() }; runCatching { pfd?.close() }
            renderer = null; pfd = null; item = null; pageCount = 0
        }
        if (had && !silent) Graph.tts.whisper("Presentasi ditutup. Kamera tampil.")
    }

    /** Halaman PDF di layar siaran (layar penuh), dengan wajah host kecil di pojok kanan bawah. */
    private inner class PdfItem : StageView.Item(fullScreen = true) {
        @Volatile private var bmp: Bitmap? = null
        @Volatile private var label = ""
        @Volatile private var offset = 0f // 0..1 posisi gulir
        private var shownOffset = 0f
        private val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; isFakeBoldText = true }
        private var lastW = 1; private var lastH = 1

        fun setPage(b: Bitmap, l: String) { val old = bmp; bmp = b; label = l; offset = 0f; shownOffset = 0f; old?.let { o -> main.postDelayed({ o.recycle() }, 500) } }

        /** Menggulir. Mengembalikan false kalau sudah mentok. */
        fun scroll(delta: Float): Boolean {
            val b = bmp ?: return false
            val scale = lastW.toFloat() / b.width
            val visible = lastH / (b.height * scale)
            if (visible >= 1f) return false
            val n = (offset + delta * visible / (1f - visible).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
            if (n == offset) return false
            offset = n; return true
        }

        override fun draw(c: Canvas, w: Int, h: Int, elapsedMs: Long) {
            lastW = w; lastH = h
            c.drawColor(0xFF20232B.toInt())
            val b = bmp ?: return
            if (b.isRecycled) return
            // lebar penuh; kalau halaman lebih pendek dari layar, pas tengah
            val scaleW = w.toFloat() / b.width
            val scaleH = h.toFloat() / b.height
            val landscapePage = b.width > b.height
            val scale = if (landscapePage || b.height * scaleW <= h) min(scaleW, scaleH) else scaleW
            val dw = b.width * scale; val dh = b.height * scale
            shownOffset += (offset - shownOffset) * 0.25f
            val top = if (dh <= h) (h - dh) / 2 else -(dh - h) * shownOffset
            c.drawBitmap(b, null, RectF((w - dw) / 2, top, (w + dw) / 2, top + dh), p)
            // wajah host kecil
            if (Graph.settings.current.presentation.hostPip) hostFrame?.invoke()?.takeIf { !it.isRecycled }?.let { hf ->
                val unit = min(w, h)
                val pw = unit * 0.28f; val ph = pw * hf.height / max(1, hf.width)
                val r = RectF(w - pw - unit * 0.03f, h - ph - unit * 0.1f, w - unit * 0.03f, h - unit * 0.1f)
                p.color = Color.WHITE; c.drawRoundRect(RectF(r.left - 4, r.top - 4, r.right + 4, r.bottom + 4), 18f, 18f, p)
                c.save(); val path = android.graphics.Path().apply { addRoundRect(r, 14f, 14f, android.graphics.Path.Direction.CW) }; c.clipPath(path)
                c.drawBitmap(hf, null, r, p); c.restore()
            }
            // nomor halaman
            val unit = min(w, h)
            txt.textSize = unit * 0.028f
            val tw = txt.measureText(label)
            p.color = 0x99000000.toInt()
            c.drawRoundRect(RectF(unit * 0.03f, h - unit * 0.075f, unit * 0.03f + tw + unit * 0.04f, h - unit * 0.025f), unit * 0.02f, unit * 0.02f, p)
            c.drawText(label, unit * 0.05f, h - unit * 0.038f, txt)
        }
    }

    companion object {
        const val ID = "full_presentation"

        /** Mengambil nomor halaman dari ucapan: "ke halaman 5", "halaman lima". */
        fun pageFromSpeech(text: String): Int? {
            Regex("(\\d{1,3})").find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
            val words = mapOf("satu" to 1, "dua" to 2, "tiga" to 3, "empat" to 4, "lima" to 5, "enam" to 6, "tujuh" to 7, "delapan" to 8, "sembilan" to 9, "sepuluh" to 10,
                "sebelas" to 11, "dua belas" to 12, "tiga belas" to 13, "empat belas" to 14, "lima belas" to 15, "dua puluh" to 20)
            return words.entries.sortedByDescending { it.key.length }.firstOrNull { text.contains(it.key) }?.value
        }
    }
}
