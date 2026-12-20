package com.natan.streambynatan.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import com.natan.streambynatan.data.CardStyle
import com.natan.streambynatan.data.TransitionConfig
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min

/**
 * Lapisan grafis yang ditempel ke video SEBELUM dikirim ke YouTube & TikTok
 * (dirender ke siaran lewat ViewSurfaceFilterRender milik RootEncoder).
 * Isinya: teks overlay, teks berjalan, subtitle (paling bawah), kartu ayat, kode QR, info persembahan,
 * jawaban FAQ, pengumuman, layar pembuka/penutup sinematik, kotak tamu, notifikasi Saweria.
 */
@SuppressLint("ViewConstructor")
class StageView(context: Context) : View(context) {

    abstract class Item(val fullScreen: Boolean = false) {
        abstract fun draw(c: Canvas, w: Int, h: Int, elapsedMs: Long)
    }

    private class Entry(val item: Item, val shownAt: Long, var hideAt: Long, var exitStart: Long = 0L, val z: Int)

    private val entries = ConcurrentHashMap<String, Entry>()
    @Volatile var transition = TransitionConfig()
    @Volatile var tickerText: String = ""
    @Volatile var tickerSpeed: Float = 1f
    @Volatile var overlayText: String = ""
    @Volatile var subtitle: String = ""
    /** Terjemahan ucapan host (baris kedua subtitle). */
    @Volatile var subtitleTranslation: String = ""
    /** Bar target: (judul, nilai sekarang, target). null = sembunyi. */
    @Volatile var goal: Triple<String, Long, Long>? = null
    /** Hati beterbangan saat penonton menyukai live. */
    val hearts = FlyingHearts()
    @Volatile var subtitleScale: Float = 1f
    /** Bitmap tamu (WebRTC) yang ditampilkan sebagai kotak kecil. */
    val guestTiles = ConcurrentHashMap<String, Pair<String, Bitmap>>()

    /** Posisi kotak tamu di layar (pecahan 0..1), untuk dibacakan TalkBack saat disentuh. */
    data class GuestRegion(val name: String, val l: Float, val t: Float, val r: Float, val b: Float)
    private val _guestRegions = kotlinx.coroutines.flow.MutableStateFlow<List<GuestRegion>>(emptyList())
    val guestRegions: kotlinx.coroutines.flow.StateFlow<List<GuestRegion>> = _guestRegions
    private fun r2(v: Float) = Math.round(v * 50f) / 50f
    /** Teks layar bebas dari host (Sempurnakan > Teks layar). */
    @Volatile var screenText: com.natan.streambynatan.data.ScreenTextConfig? = null
    /** Papan nama: (nama, keterangan), posisi bottom_left | top_left | top_right. */
    @Volatile var nameplate: Pair<String, String>? = null
    @Volatile var nameplatePosition: String = "bottom_left"
    /** Komentar yang ikut tampil di layar siaran: (nama, isi, waktu). */
    val streamComments = java.util.concurrent.ConcurrentLinkedDeque<Triple<String, String, Long>>()
    fun pushComment(name: String, text: String) {
        streamComments.addLast(Triple(name, text.take(120), System.currentTimeMillis()))
        while (streamComments.size > 4) streamComments.pollFirst()
    }
    /** Logo + nama aplikasi di kiri atas (terlihat penonton). [brandLow] = digeser ke bawah profil TikTok. */
    @Volatile var brandOn: Boolean = false
    @Volatile var brandLow: Boolean = false
    /** Jam & tanggal di kanan atas. */
    @Volatile var clockOn: Boolean = false
    val logo: Bitmap? by lazy {
        runCatching {
            val d = androidx.core.content.ContextCompat.getDrawable(context, com.natan.streambynatan.R.mipmap.ic_launcher) ?: return@runCatching null
            val b = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
            val cv = Canvas(b); d.setBounds(0, 0, 192, 192); d.draw(cv); b
        }.getOrNull()
    }
    private val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
    private val clockPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); textAlign = Paint.Align.RIGHT }
    private val datePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFDDE3FF.toInt(); typeface = Typeface.SANS_SERIF; textAlign = Paint.Align.RIGHT }
    private val idLocale = java.util.Locale("id", "ID")
    private val timeFmt = java.text.SimpleDateFormat("HH:mm", idLocale)
    private val dateFmt = java.text.SimpleDateFormat("EEEE, d MMMM yyyy", idLocale)

    /** Paket brand (nama, logo, warna) — diperbarui oleh mesin siaran. */
    @Volatile var brand: Brand.Style? = null
    /** Hiasan tema musiman (null = mati). */
    @Volatile var decor: ThemeDecor? = null
    /** Logo sponsor bergantian di kanan bawah. */
    @Volatile var sponsorLogos: List<Bitmap> = emptyList()
    @Volatile var sponsorLabel: String = "Didukung oleh"
    @Volatile var sponsorEveryMs: Long = 20_000
    /** Jumlah penonton di layar (-1 = sembunyi). */
    @Volatile var viewerCount: Int = -1
    /** Teks jumlah penonton per platform, misalnya "TikTok 12 · YouTube 3". Kosong = pakai angka gabungan. */
    @Volatile var viewerText: String = ""
    /** Hitung mundur acara besar: judul & waktu target (0 = mati). */
    @Volatile var eventTitle: String = ""
    @Volatile var eventTarget: Long = 0L
    /** Gelombang suara saat mode hanya suara. */
    @Volatile var waveformOn: Boolean = false
    @Volatile var audioLevel: Float = 0f
    private val waveHistory = FloatArray(48)
    private var waveIndex = 0
    private var lastWave = 0L

    private fun drawBrand(c: Canvas, w: Int, h: Int) {
        if (!brandOn) return
        val b = brand
        val unit = minOf(w, h)
        val size = unit * 0.075f
        val left = w * 0.035f
        // TikTok menutupi kiri atas dengan profil host → logo diletakkan di bawahnya
        val top = if (brandLow) h * 0.115f else h * 0.025f
        brandPaint.textSize = unit * 0.032f
        b?.let { brandPaint.typeface = it.title }
        val label = b?.name ?: "Natara Studio Live"
        val tw = brandPaint.measureText(label)
        boxPaint.color = 0x66070A14
        val box = RectF(left - size * 0.12f, top - size * 0.12f, left + size + tw + size * 0.55f, top + size * 1.12f)
        c.drawRoundRect(box, size * 0.6f, size * 0.6f, boxPaint)
        if (b != null) {
            boxPaint.style = Paint.Style.STROKE; boxPaint.strokeWidth = unit * 0.003f; boxPaint.color = (b.primary and 0x00FFFFFF) or 0xAA000000.toInt()
            c.drawRoundRect(box, size * 0.6f, size * 0.6f, boxPaint); boxPaint.style = Paint.Style.FILL
        }
        (b?.logo ?: logo)?.let { c.drawBitmap(it, null, RectF(left, top, left + size, top + size), null) }
        brandPaint.color = if (b?.gold == true) 0xFFF4D27A.toInt() else Color.WHITE
        brandPaint.setShadowLayer(4f, 0f, 1f, 0x99000000.toInt())
        c.drawText(label, left + size + size * 0.25f, top + size / 2f + brandPaint.textSize * 0.36f, brandPaint)
    }

    private val extraPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }

    /** Logo sponsor bergantian (kanan bawah, di atas teks berjalan). */
    private fun drawSponsors(c: Canvas, w: Int, h: Int) {
        val list = sponsorLogos
        if (list.isEmpty()) return
        val unit = minOf(w, h)
        val idx = ((System.currentTimeMillis() / sponsorEveryMs.coerceAtLeast(3000)) % list.size).toInt()
        val bmp = list[idx]
        val boxH = unit * 0.11f
        val logoW = boxH * bmp.width / max(1, bmp.height)
        extraPaint.textSize = unit * 0.022f
        val right = w * 0.965f; val bottom = h * 0.86f
        val bw = max(logoW, extraPaint.measureText(sponsorLabel)) + unit * 0.03f
        boxPaint.color = 0xAAFFFFFF.toInt()
        val r = RectF(right - bw, bottom - boxH - extraPaint.textSize * 1.6f, right, bottom)
        c.drawRoundRect(r, unit * 0.015f, unit * 0.015f, boxPaint)
        extraPaint.color = 0xFF222222.toInt()
        c.drawText(sponsorLabel, r.left + unit * 0.015f, r.top + extraPaint.textSize * 1.2f, extraPaint)
        c.drawBitmap(bmp, null, RectF(r.centerX() - logoW / 2, r.bottom - boxH - unit * 0.005f, r.centerX() + logoW / 2, r.bottom - unit * 0.01f), null)
        extraPaint.color = Color.WHITE
    }

    /** Jumlah penonton (kanan atas, di bawah jam). */
    private fun drawViewerCount(c: Canvas, w: Int, h: Int) {
        val n = viewerCount
        if (n < 0) return
        val unit = minOf(w, h)
        extraPaint.textSize = unit * 0.03f
        val text = if (viewerText.isNotBlank()) "\u25CF $viewerText" else "\u25CF $n menonton"
        val tw = extraPaint.measureText(text)
        val right = w * 0.965f
        val top = (if (brandLow) h * 0.115f else h * 0.025f) + (if (clockOn) unit * 0.12f else 0f)
        boxPaint.color = 0x99B91C1C.toInt()
        c.drawRoundRect(RectF(right - tw - unit * 0.03f, top, right, top + extraPaint.textSize * 1.6f), unit * 0.02f, unit * 0.02f, boxPaint)
        c.drawText(text, right - tw - unit * 0.015f, top + extraPaint.textSize * 1.12f, extraPaint)
    }

    /** Hitung mundur acara besar di bagian atas. 10 detik terakhir angkanya besar di tengah. */
    private fun drawEventCountdown(c: Canvas, w: Int, h: Int) {
        val target = eventTarget
        if (target <= 0L) return
        val left = target - System.currentTimeMillis()
        if (left < -3000) return
        val unit = minOf(w, h)
        val gold = brand?.primary ?: 0xFFD4AF37.toInt()
        if (left in 1..10_000) {
            val n = ((left + 999) / 1000).toInt()
            extraPaint.textSize = unit * 0.32f
            extraPaint.color = gold
            extraPaint.setShadowLayer(unit * 0.03f, 0f, 0f, 0xCC000000.toInt())
            val tw = extraPaint.measureText(n.toString())
            c.drawText(n.toString(), w / 2f - tw / 2, h / 2f + extraPaint.textSize * 0.35f, extraPaint)
            extraPaint.clearShadowLayer(); extraPaint.color = Color.WHITE
            return
        }
        if (left <= 0) {
            extraPaint.textSize = unit * 0.07f; extraPaint.color = gold
            val t = eventTitle.ifBlank { "Saatnya!" }
            c.drawText(t, w / 2f - extraPaint.measureText(t) / 2, h * 0.5f, extraPaint)
            extraPaint.color = Color.WHITE
            return
        }
        val sec = left / 1000
        val hh = sec / 3600; val mm = (sec % 3600) / 60; val ss = sec % 60
        val time = if (hh > 0) String.format(idLocale, "%d:%02d:%02d", hh, mm, ss) else String.format(idLocale, "%02d:%02d", mm, ss)
        extraPaint.textSize = unit * 0.026f
        val title = eventTitle.ifBlank { "Menuju acara" }
        val big = unit * 0.05f
        val bw = max(extraPaint.measureText(title), big * 0.6f * time.length) + unit * 0.05f
        val top = if (brandLow) h * 0.2f else h * 0.12f
        boxPaint.color = 0xCC070A14.toInt()
        val r = RectF(w / 2f - bw / 2, top, w / 2f + bw / 2, top + extraPaint.textSize * 1.5f + big * 1.2f)
        c.drawRoundRect(r, unit * 0.02f, unit * 0.02f, boxPaint)
        boxPaint.style = Paint.Style.STROKE; boxPaint.strokeWidth = unit * 0.003f; boxPaint.color = gold
        c.drawRoundRect(r, unit * 0.02f, unit * 0.02f, boxPaint); boxPaint.style = Paint.Style.FILL
        c.drawText(title, w / 2f - extraPaint.measureText(title) / 2, top + extraPaint.textSize * 1.25f, extraPaint)
        extraPaint.textSize = big; extraPaint.color = gold
        c.drawText(time, w / 2f - extraPaint.measureText(time) / 2, r.bottom - big * 0.3f, extraPaint)
        extraPaint.color = Color.WHITE
    }

    /** Gelombang suara bergerak di tengah bawah (mode hanya suara). */
    private fun drawWaveform(c: Canvas, w: Int, h: Int) {
        if (!waveformOn) return
        val now = System.currentTimeMillis()
        if (now - lastWave > 60) { waveHistory[waveIndex] = audioLevel.coerceIn(0f, 1f); waveIndex = (waveIndex + 1) % waveHistory.size; lastWave = now }
        val unit = minOf(w, h)
        val n = waveHistory.size
        val totalW = w * 0.8f
        val barW = totalW / n
        val cy = h * 0.62f
        val maxH = unit * 0.22f
        val col = brand?.primary ?: 0xFF22E5FF.toInt()
        for (i in 0 until n) {
            val v = waveHistory[(waveIndex + i) % n]
            val bh = maxH * (0.04f + v)
            boxPaint.color = col
            val x = w * 0.1f + i * barW
            c.drawRoundRect(RectF(x + barW * 0.2f, cy - bh / 2, x + barW * 0.8f, cy + bh / 2), barW * 0.3f, barW * 0.3f, boxPaint)
        }
    }

    private fun drawClock(c: Canvas, w: Int, h: Int) {
        if (!clockOn) return
        val unit = minOf(w, h)
        val now = java.util.Date()
        clockPaint.textSize = unit * 0.045f; datePaint.textSize = unit * 0.026f
        val right = w * 0.965f
        // di TikTok kanan atas tertutup jumlah penonton → turunkan juga
        val top = if (brandLow) h * 0.115f else h * 0.025f
        val time = timeFmt.format(now); val date = dateFmt.format(now)
        val bw = maxOf(clockPaint.measureText(time), datePaint.measureText(date)) + unit * 0.04f
        val bh = clockPaint.textSize * 1.2f + datePaint.textSize * 1.4f + unit * 0.02f
        boxPaint.color = 0x66070A14
        c.drawRoundRect(RectF(right - bw, top, right + unit * 0.015f, top + bh), unit * 0.02f, unit * 0.02f, boxPaint)
        c.drawText(time, right - unit * 0.005f, top + clockPaint.textSize * 1.05f, clockPaint)
        c.drawText(date, right - unit * 0.005f, top + clockPaint.textSize * 1.2f + datePaint.textSize * 1.1f, datePaint)
    }

    private var tickerX = Float.NaN
    private var zCounter = 0
    var onChange: ((List<String>) -> Unit)? = null

    private val tickerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD }
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD }
    private val overlayPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }

    init { setBackgroundColor(Color.TRANSPARENT) }

    /** Menampilkan item. [durationMs] 0 = tampil sampai [hide] dipanggil. */
    fun show(id: String, item: Item, durationMs: Long = 0) {
        val now = System.currentTimeMillis()
        entries[id] = Entry(item, now, if (durationMs > 0) now + durationMs else 0L, 0L, zCounter++)
        onChange?.invoke(entries.keys.toList())
    }

    fun hide(id: String) {
        entries[id]?.let { if (it.exitStart == 0L) it.exitStart = System.currentTimeMillis() }
    }

    fun hideAll() { entries.keys.forEach { hide(it) } }

    fun isShowing(id: String) = entries[id]?.let { it.exitStart == 0L } ?: false

    fun showingIds(): List<String> = entries.filter { it.value.exitStart == 0L }.keys.toList()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width; val h = height
        if (w == 0 || h == 0) { postInvalidateDelayed(50); return }
        val now = System.currentTimeMillis()
        val dur = transition.durationMs.coerceAtLeast(1).toLong()

        drawGuests(canvas, w, h)
        drawOverlayText(canvas, w, h)
        drawScreenText(canvas, w, h)
        drawComments(canvas, w, h)
        drawTicker(canvas, w, h)
        drawNameplate(canvas, w, h)
        drawSubtitle(canvas, w, h)
        val fullCover = entries.values.any { it.item.fullScreen && it.exitStart == 0L && (it.item is StartingSoonItem || it.item is EpicOpeningItem) }
        if (!fullCover) {
            runCatching { decor?.draw(canvas, w, h) }
            drawWaveform(canvas, w, h)
            drawBrand(canvas, w, h); drawClock(canvas, w, h)
            drawViewerCount(canvas, w, h); drawSponsors(canvas, w, h); drawEventCountdown(canvas, w, h)
            drawGoal(canvas, w, h)
            hearts.draw(canvas, w, h)
        }

        val sorted = entries.entries.sortedBy { it.value.z }
        for ((id, e) in sorted) {
            if (e.hideAt in 1..now && e.exitStart == 0L) e.exitStart = now
            val enter = min(1f, (now - e.shownAt).toFloat() / dur)
            val exit = if (e.exitStart > 0) min(1f, (now - e.exitStart).toFloat() / dur) else 0f
            if (exit >= 1f) { entries.remove(id); onChange?.invoke(entries.keys.toList()); continue }
            val p = Transitions.ease(enter) * (1f - Transitions.ease(exit))
            // Lapisan transparan (saveLayer) itu berat; hanya dipakai saat sedang muncul/menghilang.
            // Setelah tampil penuh, item digambar langsung supaya siaran tetap ringan.
            val save = if (p >= 0.999f) canvas.save()
                else canvas.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), (255 * Transitions.alphaFor(transition.style, p)).toInt())
            if (p < 0.999f) Transitions.apply(canvas, transition.style, p, w, h)
            e.item.draw(canvas, w, h, now - e.shownAt)
            canvas.restoreToCount(save)
        }
        postInvalidateDelayed(33)
    }

    private fun drawOverlayText(c: Canvas, w: Int, h: Int) {
        val text = overlayText.takeIf { it.isNotBlank() } ?: return
        overlayPaint.textSize = minOf(w, h) * 0.042f
        val layout = layout(text, overlayPaint, (w * 0.86f).toInt(), Layout.Alignment.ALIGN_CENTER)
        val top = h * 0.05f
        boxPaint.color = 0x99000000.toInt()
        c.drawRoundRect(RectF(w * 0.05f, top - 12, w * 0.95f, top + layout.height + 12), 24f, 24f, boxPaint)
        c.save(); c.translate(w * 0.07f, top); layout.draw(c); c.restore()
    }

    private val plateName = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    private val plateRole = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF22E5FF.toInt(); typeface = Typeface.DEFAULT }
    private val commentName = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF22E5FF.toInt(); typeface = Typeface.DEFAULT_BOLD }
    private val commentText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    private fun drawScreenText(c: Canvas, w: Int, h: Int) {
        val st = screenText ?: return
        if (!st.enabled || st.text.isBlank()) return
        overlayPaint.color = st.color
        overlayPaint.textSize = minOf(w, h) * 0.05f * st.size.coerceIn(0.5f, 2.5f)
        val layout = layout(st.text, overlayPaint, (w * 0.86f).toInt(), Layout.Alignment.ALIGN_CENTER, 4)
        val top = when (st.position) { "center" -> (h - layout.height) / 2f; "bottom" -> h * 0.62f; else -> h * 0.13f }
        if (st.background) {
            boxPaint.color = 0x99000000.toInt()
            c.drawRoundRect(RectF(w * 0.05f, top - 14, w * 0.95f, top + layout.height + 14), 26f, 26f, boxPaint)
        }
        c.save(); c.translate(w * 0.07f, top); layout.draw(c); c.restore()
        overlayPaint.color = Color.WHITE
    }

    /** Komentar penonton di sisi kiri layar siaran (maksimal 4, hilang sendiri setelah 12 detik). */
    private fun drawComments(c: Canvas, w: Int, h: Int) {
        if (streamComments.isEmpty()) return
        val now = System.currentTimeMillis()
        streamComments.removeIf { now - it.third > 12_000 }
        commentName.textSize = minOf(w, h) * 0.03f; commentText.textSize = minOf(w, h) * 0.032f
        var y = h * 0.58f
        for ((name, text, _) in streamComments) {
            val l = layout(text, commentText, (w * 0.58f).toInt(), Layout.Alignment.ALIGN_NORMAL, 2)
            val boxH = commentName.textSize * 1.3f + l.height + 16
            boxPaint.color = 0x88000000.toInt()
            c.drawRoundRect(RectF(w * 0.03f, y, w * 0.65f, y + boxH), 18f, 18f, boxPaint)
            c.drawText(name, w * 0.05f, y + commentName.textSize * 1.15f, commentName)
            c.save(); c.translate(w * 0.05f, y + commentName.textSize * 1.4f); l.draw(c); c.restore()
            y += boxH + 10
        }
    }

    /** Papan nama (misal "Natan · Host"), di kiri bawah DI ATAS teks berjalan, atau di posisi lain. */
    private fun drawNameplate(c: Canvas, w: Int, h: Int) {
        val (name, role) = nameplate ?: return
        if (name.isBlank()) return
        plateName.textSize = minOf(w, h) * 0.048f; plateRole.textSize = minOf(w, h) * 0.032f
        val tw = maxOf(plateName.measureText(name), plateRole.measureText(role)) + w * 0.08f
        val bh = plateName.textSize * 1.3f + (if (role.isNotBlank()) plateRole.textSize * 1.4f else 0f) + 20
        val tickerReserve = if (tickerText.isNotBlank()) w * 0.04f * 1.8f + 10 else 0f
        val subReserve = if (subtitle.isNotBlank()) h * 0.13f else h * 0.03f
        val (left, top) = when (nameplatePosition) {
            "top_left" -> w * 0.04f to h * 0.1f
            "top_right" -> (w * 0.96f - tw) to h * 0.1f
            else -> w * 0.04f to (h - subReserve - tickerReserve - bh - 16)
        }
        boxPaint.shader = LinearGradient(left, 0f, left + tw, 0f, 0xE622E5FF.toInt(), 0xE68B5CFF.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(left, top, left + 10, top + bh, boxPaint)
        boxPaint.shader = null
        boxPaint.color = 0xCC070A14.toInt()
        c.drawRect(left + 10, top, left + tw, top + bh, boxPaint)
        c.drawText(name, left + w * 0.04f, top + plateName.textSize * 1.15f, plateName)
        if (role.isNotBlank()) c.drawText(role, left + w * 0.04f, top + plateName.textSize * 1.3f + plateRole.textSize * 1.15f, plateRole)
    }

    /** Teks berjalan, diletakkan sedikit DI ATAS subtitle supaya tidak bertumpuk. */
    private fun drawTicker(c: Canvas, w: Int, h: Int) {
        val text = tickerText.takeIf { it.isNotBlank() } ?: return
        tickerPaint.textSize = minOf(w, h) * 0.04f
        val barH = tickerPaint.textSize * 1.8f
        val subReserve = if (subtitle.isNotBlank()) h * 0.13f else h * 0.02f
        val bottom = h - subReserve
        boxPaint.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, 0xCC22E5FF.toInt(), 0xCC8B5CFF.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, bottom - barH, w.toFloat(), bottom, boxPaint)
        boxPaint.shader = null
        val tw = tickerPaint.measureText(text)
        if (tickerX.isNaN() || tickerX < -tw) tickerX = w.toFloat()
        tickerX -= 3f * tickerSpeed * (w / 720f)
        c.drawText(text, tickerX, bottom - barH * 0.32f, tickerPaint)
    }

    /** Subtitle otomatis di bagian PALING BAWAH video. */
    private fun drawSubtitle(c: Canvas, w: Int, h: Int) {
        val text = subtitle.takeIf { it.isNotBlank() } ?: return
        subPaint.textSize = minOf(w, h) * 0.045f * subtitleScale
        val layout = layout(text.takeLast(140), subPaint, (w * 0.9f).toInt(), Layout.Alignment.ALIGN_CENTER, maxLines = 2)
        val tr = subtitleTranslation.takeIf { it.isNotBlank() }?.let { t ->
            val tp = TextPaint(subPaint).apply { color = 0xFFFDE047.toInt(); textSize = subPaint.textSize * 0.9f }
            layout(t.takeLast(160), tp, (w * 0.9f).toInt(), Layout.Alignment.ALIGN_CENTER, maxLines = 2)
        }
        val bottom = h - h * 0.015f
        val top = bottom - layout.height - (tr?.height ?: 0) - 16
        boxPaint.color = 0xB3000000.toInt()
        c.drawRoundRect(RectF(w * 0.03f, top - 8, w * 0.97f, bottom), 18f, 18f, boxPaint)
        c.save(); c.translate(w * 0.05f, top); layout.draw(c)
        tr?.let { c.translate(0f, layout.height.toFloat()); it.draw(c) }
        c.restore()
    }

    /** Bar target di atas tengah: judul, isi bar berkilau, angka. */
    private fun drawGoal(c: Canvas, w: Int, h: Int) {
        val (title, value, target) = goal ?: return
        if (target <= 0) return
        val unit = minOf(w, h)
        val frac = (value.toFloat() / target).coerceIn(0f, 1f)
        val bw = minOf(w * 0.6f, unit * 0.9f); val bh = unit * 0.035f
        val left = (w - bw) / 2
        val top = (if (brandLow) h * 0.2f else h * 0.115f) + if (eventTarget > 0L) unit * 0.16f else 0f
        extraPaint.textSize = unit * 0.026f
        val label = "$title  ${fmtNum(value)} / ${fmtNum(target)}"
        boxPaint.color = 0xAA070A14.toInt()
        c.drawRoundRect(RectF(left - unit * 0.02f, top - extraPaint.textSize * 1.5f, left + bw + unit * 0.02f, top + bh + unit * 0.015f), unit * 0.02f, unit * 0.02f, boxPaint)
        c.drawText(label, w / 2f - extraPaint.measureText(label) / 2, top - extraPaint.textSize * 0.4f, extraPaint)
        boxPaint.color = 0x55FFFFFF
        c.drawRoundRect(RectF(left, top, left + bw, top + bh), bh / 2, bh / 2, boxPaint)
        val col = brand?.primary ?: 0xFF22E5FF.toInt()
        val col2 = brand?.secondary ?: 0xFF8B5CFF.toInt()
        if (frac > 0f) {
            boxPaint.shader = android.graphics.LinearGradient(left, 0f, left + bw, 0f, col2, col, android.graphics.Shader.TileMode.CLAMP)
            c.drawRoundRect(RectF(left, top, left + maxOf(bh, bw * frac), top + bh), bh / 2, bh / 2, boxPaint)
            boxPaint.shader = null
            // kilau berjalan
            val sx = left + ((System.currentTimeMillis() % 2000) / 2000f) * bw * frac
            boxPaint.color = 0x66FFFFFF
            c.drawRoundRect(RectF(sx - bh, top + bh * 0.15f, sx, top + bh * 0.55f), bh / 4, bh / 4, boxPaint)
        }
    }

    private fun fmtNum(n: Long): String = when {
        n >= 1_000_000 -> String.format(idLocale, "%.1fjt", n / 1_000_000.0)
        n >= 10_000 -> String.format(idLocale, "%.1frb", n / 1000.0)
        else -> String.format(idLocale, "%,d", n)
    }

    private fun drawGuests(c: Canvas, w: Int, h: Int) {
        if (guestTiles.isEmpty()) { if (_guestRegions.value.isNotEmpty()) _guestRegions.value = emptyList(); return }
        val regions = ArrayList<GuestRegion>()
        val tileW = w * 0.32f
        var y = h * 0.14f
        for ((_, pair) in guestTiles) {
            val (name, bmp) = pair
            if (bmp.isRecycled) continue
            val tileH = tileW * bmp.height / max(1, bmp.width)
            val r = RectF(w - tileW - w * 0.03f, y, w - w * 0.03f, y + tileH)
            boxPaint.color = 0xFF22E5FF.toInt()
            c.drawRoundRect(RectF(r.left - 4, r.top - 4, r.right + 4, r.bottom + 4), 20f, 20f, boxPaint)
            c.drawBitmap(bmp, null, r, null)
            tickerPaint.textSize = minOf(w, h) * 0.03f
            boxPaint.color = 0xAA000000.toInt()
            c.drawRect(r.left, r.bottom - tickerPaint.textSize * 1.5f, r.right, r.bottom, boxPaint)
            c.drawText(name, r.left + 10, r.bottom - tickerPaint.textSize * 0.4f, tickerPaint)
            regions += GuestRegion(name, r2(r.left / w), r2(r.top / h), r2(r.right / w), r2(r.bottom / h))
            y += tileH + 24
        }
        if (regions != _guestRegions.value) _guestRegions.value = regions
    }

    companion object {
        fun layout(text: String, paint: TextPaint, width: Int, align: Layout.Alignment, maxLines: Int = 40): StaticLayout =
            StaticLayout.Builder.obtain(text, 0, text.length, paint, max(1, width))
                .setAlignment(align)
                .setLineSpacing(0f, 1.12f)
                .setMaxLines(maxLines)
                .setEllipsize(android.text.TextUtils.TruncateAt.END)
                .build()

        /** Mengecilkan huruf sampai teks muat di kotak. */
        fun fitLayout(text: String, paint: TextPaint, width: Int, maxHeight: Int, startSize: Float, minSize: Float): StaticLayout {
            var size = startSize
            var l: StaticLayout
            do {
                paint.textSize = size
                l = layout(text, paint, width, Layout.Alignment.ALIGN_CENTER)
                size *= 0.92f
            } while (l.height > maxHeight && size > minSize)
            return l
        }

        fun gradient(style: CardStyle, w: Int, h: Int): LinearGradient =
            LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), style.bgColor, style.bgColor2, Shader.TileMode.CLAMP)
    }
}
