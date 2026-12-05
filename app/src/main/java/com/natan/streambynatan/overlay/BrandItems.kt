package com.natan.streambynatan.overlay

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.TextPaint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private fun mix(a: Int, b: Int, t: Float): Int {
    val tt = t.coerceIn(0f, 1f)
    val r = (Color.red(a) + (Color.red(b) - Color.red(a)) * tt).toInt()
    val g = (Color.green(a) + (Color.green(b) - Color.green(a)) * tt).toInt()
    val bl = (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * tt).toInt()
    return Color.rgb(r, g, bl)
}
private fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

/**
 * LAYAR PEMBUKA EPIK (emas): cahaya bergerak, partikel emas, logo berkilau, tulisan "Segera Dimulai",
 * lalu hitung mundur besar 10 → 1. Di angka terakhir muncul kilatan cahaya, lalu siaran masuk ke kamera.
 * Suara hitungan (rekaman sendiri) & dentuman diputar terpisah oleh [com.natan.streambynatan.audio.CountdownSound].
 */
class EpicOpeningItem(
    private val title: String,
    private val subtitle: String,
    private val totalMs: Long,
    private val style: Brand.Style,
    private val countdown: Boolean = true,
) : StageView.Item(fullScreen = true) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val big = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = this@EpicOpeningItem.style.title }
    private val titleP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = this@EpicOpeningItem.style.title; letterSpacing = 0.12f; color = Color.WHITE }
    private val subP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = this@EpicOpeningItem.style.body; color = 0xFFE7E2D1.toInt() }
    private data class Spark(val x: Float, val y: Float, val r: Float, val speed: Float, val phase: Float)
    private val sparks = List(70) { Spark(Random.nextFloat(), Random.nextFloat(), 0.6f + Random.nextFloat() * 2.4f, 0.02f + Random.nextFloat() * 0.06f, Random.nextFloat() * 6.28f) }

    override fun draw(c: Canvas, w: Int, h: Int, elapsedMs: Long) {
        val unit = min(w, h).toFloat()
        val t = elapsedMs / 1000f
        val gold = style.primary; val deep = style.secondary
        // latar gelap keemasan
        p.shader = RadialGradient(w / 2f, h * 0.42f, max(w, h) * 0.8f, intArrayOf(mix(deep, gold, 0.25f), mix(deep, Color.BLACK, 0.6f), Color.BLACK), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null
        // berkas cahaya berputar pelan dari atas
        c.save(); c.translate(w / 2f, -h * 0.05f)
        for (i in 0 until 7) {
            val ang = (-60 + i * 20 + sin(t * 0.4f + i) * 6).toFloat()
            c.save(); c.rotate(ang)
            p.shader = LinearGradient(0f, 0f, 0f, h * 1.1f, withAlpha(gold, 70), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawRect(-unit * 0.04f, 0f, unit * 0.04f, h * 1.1f, p)
            c.restore()
        }
        p.shader = null; c.restore()
        // partikel emas naik perlahan
        for (s in sparks) {
            val y = ((s.y - t * s.speed) % 1f + 1f) % 1f
            val tw = 0.5f + 0.5f * sin(t * 3f + s.phase)
            glow.color = withAlpha(mix(gold, Color.WHITE, 0.5f), (200 * tw).toInt())
            c.drawCircle(s.x * w, y * h, s.r * unit / 500f * (1.5f), glow)
        }
        // logo berkilau
        val remaining = ((totalMs - elapsedMs) / 1000f)
        var y = h * 0.2f
        style.logo?.let { logo ->
            val size = unit * 0.32f
            val pulse = 1f + 0.03f * sin(t * 2.2f)
            val r = RectF(w / 2f - size / 2 * pulse, y, w / 2f + size / 2 * pulse, y + size * pulse)
            glow.color = withAlpha(gold, 90); glow.maskFilter = BlurMaskFilter(unit * 0.06f, BlurMaskFilter.Blur.NORMAL)
            c.drawCircle(r.centerX(), r.centerY(), size * 0.45f, glow); glow.maskFilter = null
            p.alpha = (255 * min(1f, t / 1.2f)).toInt()
            c.drawBitmap(logo, null, r, p); p.alpha = 255
            // kilau menyapu logo
            val sweep = ((t * 0.5f) % 1.6f) - 0.3f
            c.save(); c.clipRect(r)
            p.shader = LinearGradient(r.left + r.width() * sweep - size * 0.2f, r.top, r.left + r.width() * sweep + size * 0.2f, r.bottom,
                intArrayOf(Color.TRANSPARENT, 0x66FFFFFF, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            c.drawRect(r, p); p.shader = null
            c.restore()
            y = r.bottom + unit * 0.05f
        }
        // judul "Segera Dimulai"
        titleP.textSize = unit * 0.072f
        titleP.shader = LinearGradient(0f, y, 0f, y + titleP.textSize, intArrayOf(mix(gold, Color.WHITE, 0.7f), gold), null, Shader.TileMode.CLAMP)
        val tl = StageView.layout(title.uppercase(), titleP, (w * 0.9f).toInt(), Layout.Alignment.ALIGN_CENTER, 2)
        c.save(); c.translate(w * 0.05f, y); tl.draw(c); c.restore()
        titleP.shader = null
        y += tl.height + unit * 0.02f
        if (subtitle.isNotBlank()) {
            subP.textSize = unit * 0.036f
            val sl = StageView.layout(subtitle, subP, (w * 0.84f).toInt(), Layout.Alignment.ALIGN_CENTER, 2)
            c.save(); c.translate(w * 0.08f, y); sl.draw(c); c.restore()
            y += sl.height
        }
        // hitung mundur 10 detik terakhir: angka besar berdenyut
        val n = kotlin.math.ceil(remaining).toInt()
        if (countdown && n in 1..10) {
            val frac = remaining - (n - 1) // 1 → 0 dalam satu detik
            val scale = 1f + 0.35f * (frac - 0.5f).coerceAtLeast(0f) * 2f
            big.textSize = unit * 0.3f * scale
            big.shader = LinearGradient(0f, h * 0.62f, 0f, h * 0.62f + big.textSize, intArrayOf(Color.WHITE, gold, mix(gold, deep, 0.5f)), null, Shader.TileMode.CLAMP)
            glow.color = withAlpha(gold, (160 * frac).toInt()); glow.maskFilter = BlurMaskFilter(unit * 0.05f, BlurMaskFilter.Blur.NORMAL)
            val cy = max(y + big.textSize * 0.9f, h * 0.72f)
            c.drawCircle(w / 2f, cy - big.textSize * 0.35f, big.textSize * 0.55f, glow); glow.maskFilter = null
            c.drawText(n.toString(), w / 2f, cy, big)
            big.shader = null
            // cincin yang mengecil
            glow.style = Paint.Style.STROKE; glow.strokeWidth = unit * 0.008f; glow.color = withAlpha(gold, (220 * frac).toInt())
            c.drawCircle(w / 2f, cy - big.textSize * 0.35f, big.textSize * (0.6f + 0.4f * frac), glow)
            glow.style = Paint.Style.FILL
        }
        // kilatan cahaya di detik terakhir
        if (countdown && remaining < 0.35f) {
            p.color = withAlpha(Color.WHITE, (255 * (1f - remaining / 0.35f)).toInt().coerceIn(0, 230))
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        }
    }
}

/** Transisi berefek (stinger) sekitar 1 detik: sapuan cahaya brand + logo, menutupi pergantian adegan. */
class StingerItem(private val style: Brand.Style, private val kind: String, private val durationMs: Long = 1100) : StageView.Item(fullScreen = true) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    override fun draw(c: Canvas, w: Int, h: Int, elapsedMs: Long) {
        val t = (elapsedMs / durationMs.toFloat()).coerceIn(0f, 1f)
        val unit = min(w, h).toFloat()
        val cover = if (t < 0.5f) t * 2 else (1f - t) * 2 // 0 → 1 → 0
        when (kind) {
            "curtain" -> {
                p.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, style.secondary, style.primary, Shader.TileMode.CLAMP)
                val half = w / 2f * cover
                c.drawRect(0f, 0f, half, h.toFloat(), p); c.drawRect(w - half, 0f, w.toFloat(), h.toFloat(), p)
                p.shader = null
            }
            "logo" -> {
                p.color = withAlpha(style.secondary, (255 * cover).toInt()); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            }
            else -> {
                // sapuan diagonal
                val x = -w * 0.6f + (w * 2.2f) * t
                c.save(); c.rotate(-18f, w / 2f, h / 2f)
                p.shader = LinearGradient(x - w * 0.7f, 0f, x, 0f, intArrayOf(Color.TRANSPARENT, style.secondary, style.primary, withAlpha(Color.WHITE, 230)), floatArrayOf(0f, 0.35f, 0.85f, 1f), Shader.TileMode.CLAMP)
                c.drawRect(x - w * 0.7f, -h * 0.5f, x, h * 1.5f, p); p.shader = null
                c.restore()
            }
        }
        style.logo?.let { logo ->
            if (cover > 0.35f) {
                val size = unit * 0.28f * (0.85f + 0.15f * cover)
                p.alpha = (255 * ((cover - 0.35f) / 0.65f)).toInt()
                c.drawBitmap(logo, null, RectF(w / 2f - size / 2, h / 2f - size / 2, w / 2f + size / 2, h / 2f + size / 2), p)
                p.alpha = 255
            }
        }
    }
}

/** Hiasan tema musiman yang melayang di siaran (salju, lampion, konfeti, balon, kembang api, kelopak, bintang). */
class ThemeDecor(private val particles: String, private val colors: List<Int>) {
    private data class Bit(var x: Float, var y: Float, val size: Float, val speed: Float, val sway: Float, val phase: Float, val color: Int)
    private val rnd = Random(7)
    private val bits = List(if (particles == "lampion") 9 else 38) {
        Bit(rnd.nextFloat(), rnd.nextFloat(), 0.5f + rnd.nextFloat(), 0.03f + rnd.nextFloat() * 0.05f, rnd.nextFloat() * 0.03f, rnd.nextFloat() * 6.28f,
            colors.getOrElse(it % max(1, colors.size)) { Color.WHITE })
    }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var last = 0L

    fun draw(c: Canvas, w: Int, h: Int) {
        val now = System.currentTimeMillis()
        val dt = if (last == 0L) 0f else ((now - last) / 1000f).coerceAtMost(0.1f)
        last = now
        val unit = min(w, h) / 100f
        val rising = particles == "balon" || particles == "lampion" || particles == "bintang"
        for (b in bits) {
            b.y += (if (rising) -1 else 1) * b.speed * dt
            if (b.y > 1.05f) b.y = -0.05f
            if (b.y < -0.05f) b.y = 1.05f
            val sx = (b.x + sin(now / 900.0 + b.phase).toFloat() * b.sway) * w
            val sy = b.y * h
            // hiasan hanya di sepanjang tepi, supaya wajah host tidak tertutup
            if (sx > w * 0.16f && sx < w * 0.84f && sy > h * 0.12f && particles != "kembang_api") continue
            when (particles) {
                "salju" -> { p.color = withAlpha(Color.WHITE, 220); c.drawCircle(sx, sy, unit * 0.9f * b.size, p) }
                "konfeti", "konfeti_merah_putih" -> {
                    p.color = b.color; c.save(); c.rotate((now / 6 % 360).toFloat() + b.phase * 50, sx, sy)
                    c.drawRect(sx - unit * 0.7f, sy - unit * 0.35f, sx + unit * 0.7f, sy + unit * 0.35f, p); c.restore()
                }
                "balon" -> {
                    p.color = withAlpha(b.color, 230); c.drawOval(RectF(sx - unit * 2f * b.size, sy - unit * 2.6f * b.size, sx + unit * 2f * b.size, sy + unit * 2.6f * b.size), p)
                    p.color = withAlpha(Color.WHITE, 150); p.strokeWidth = unit * 0.15f; c.drawLine(sx, sy + unit * 2.6f * b.size, sx, sy + unit * 6f * b.size, p)
                }
                "lampion" -> {
                    p.color = withAlpha(b.color, 235); c.drawRoundRect(RectF(sx - unit * 2.2f, sy - unit * 3f, sx + unit * 2.2f, sy + unit * 3f), unit * 1.8f, unit * 1.8f, p)
                    p.color = withAlpha(0xFFFFE08A.toInt(), 160); c.drawCircle(sx, sy, unit * 1.2f, p)
                }
                "kelopak" -> { p.color = withAlpha(b.color, 210); c.save(); c.rotate(b.phase * 57 + now / 20 % 360, sx, sy); c.drawOval(RectF(sx - unit, sy - unit * 0.5f, sx + unit, sy + unit * 0.5f), p); c.restore() }
                "kembang_api" -> {
                    val cyc = ((now / 1000f + b.phase) % 3f) / 3f
                    if (b.x < 0.3f || b.x > 0.7f) {
                        val r = cyc * unit * 12f * b.size
                        p.color = withAlpha(b.color, (255 * (1f - cyc)).toInt())
                        for (k in 0 until 10) { val a = k * PI / 5; c.drawCircle(b.x * w + cos(a).toFloat() * r, b.y * h * 0.4f + sin(a).toFloat() * r, unit * 0.45f, p) }
                    }
                }
                else -> { // bintang berkelip
                    p.color = withAlpha(b.color, (120 + 120 * abs(sin(now / 400.0 + b.phase))).toInt()); c.drawCircle(sx, sy, unit * 0.6f * b.size, p)
                }
            }
        }
    }
}
