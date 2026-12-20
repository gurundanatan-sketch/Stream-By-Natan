package com.natan.streambynatan.overlay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.TextPaint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private fun alpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

/** Kurva masuk-keluar 0..1 untuk animasi muncul (cepat) lalu hilang (pelan). */
private fun inOut(elapsed: Long, total: Long, inMs: Long = 350, outMs: Long = 400): Float = when {
    elapsed < inMs -> elapsed / inMs.toFloat()
    elapsed > total - outMs -> ((total - elapsed) / outMs.toFloat()).coerceAtLeast(0f)
    else -> 1f
}

/**
 * ANIMASI NOTIFIKASI (follow, subscribe, hadiah, donasi, member, share):
 * kartu berkilau dari atas tengah dengan percikan cahaya sesuai gaya plugin ALERT.
 */
class AlertItem(
    private val icon: String,
    private val title: String,
    private val name: String,
    private val colors: List<Int>,
    private val totalMs: Long = 4500,
    private val brand: Brand.Style? = null,
) : StageView.Item() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val big = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD }
    private val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFF3C4.toInt() }
    private data class Spark(val ang: Float, val speed: Float, val size: Float, val color: Int)
    private val sparks = List(26) { Spark(Random.nextFloat() * 6.28f, 0.5f + Random.nextFloat(), 0.5f + Random.nextFloat(), colors.getOrElse(it % max(1, colors.size)) { Color.WHITE }) }

    override fun draw(c: Canvas, w: Int, h: Int, elapsedMs: Long) {
        val unit = min(w, h).toFloat()
        val k = inOut(elapsedMs, totalMs)
        val c1 = colors.getOrElse(0) { 0xFFD4AF37.toInt() }; val c2 = colors.getOrElse(1) { Color.WHITE }
        big.textSize = unit * 0.05f
        brand?.let { big.typeface = it.title }
        small.textSize = unit * 0.032f
        val nameW = big.measureText(name).coerceAtMost(w * 0.7f)
        val bw = max(nameW, small.measureText(title)) + unit * 0.2f
        val bh = unit * 0.17f
        val cx = w / 2f
        val top = h * 0.12f - (1f - k) * unit * 0.15f
        val r = RectF(cx - bw / 2, top, cx + bw / 2, top + bh)
        // percikan cahaya
        val t = elapsedMs / 1000f
        if (t < 1.6f) for (s in sparks) {
            val d = t * s.speed * unit * 0.35f
            p.color = alpha(s.color, (255 * (1f - t / 1.6f)).toInt())
            c.drawCircle(r.centerX() + cos(s.ang) * d, r.centerY() + sin(s.ang) * d, unit * 0.006f * s.size, p)
        }
        // kartu
        p.shader = LinearGradient(r.left, r.top, r.right, r.bottom, alpha(darker(c1), (235 * k).toInt()), alpha(0xFF0B0F1E.toInt(), (235 * k).toInt()), Shader.TileMode.CLAMP)
        c.drawRoundRect(r, bh / 2.4f, bh / 2.4f, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = unit * 0.005f; p.color = alpha(c1, (255 * k).toInt())
        c.drawRoundRect(r, bh / 2.4f, bh / 2.4f, p); p.style = Paint.Style.FILL
        // kilau menyapu
        val sweep = (t % 2.2f) / 2.2f
        c.save(); c.clipRect(r)
        p.shader = LinearGradient(r.left + r.width() * sweep - unit * 0.1f, 0f, r.left + r.width() * sweep + unit * 0.1f, 0f,
            intArrayOf(Color.TRANSPARENT, alpha(c2, (90 * k).toInt()), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        c.drawRect(r, p); p.shader = null; c.restore()
        // teks
        small.alpha = (255 * k).toInt(); big.alpha = (255 * k).toInt()
        val head = "$icon  $title"
        c.drawText(head, cx - small.measureText(head) / 2, r.top + bh * 0.38f, small)
        val shown = if (big.measureText(name) > w * 0.7f) name.take(24) + "…" else name
        c.drawText(shown, cx - big.measureText(shown) / 2, r.top + bh * 0.8f, big)
    }

    private fun darker(c: Int) = Color.rgb(Color.red(c) / 3, Color.green(c) / 3, Color.blue(c) / 3)
}

/** MOMEN PERAYAAN: konfeti dari dua sisi, tulisan besar berkilau, cahaya. */
class CelebrationItem(private val title: String, private val subtitle: String, private val colors: List<Int>, private val totalMs: Long = 7000) : StageView.Item() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val big = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD }
    private val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private data class Bit(val fromLeft: Boolean, val vx: Float, val vy: Float, val color: Int, val spin: Float, val delay: Float)
    private val pal = colors.ifEmpty { listOf(0xFFD4AF37.toInt(), 0xFFFF3DA8.toInt(), 0xFF22E5FF.toInt(), 0xFFFDE047.toInt()) }
    private val bits = List(120) { i -> Bit(i % 2 == 0, 0.25f + Random.nextFloat() * 0.5f, -(0.7f + Random.nextFloat() * 0.6f), pal[i % pal.size], Random.nextFloat() * 720f, Random.nextFloat() * 0.6f) }

    override fun draw(c: Canvas, w: Int, h: Int, elapsedMs: Long) {
        val unit = min(w, h).toFloat()
        val k = inOut(elapsedMs, totalMs)
        val t = elapsedMs / 1000f
        // konfeti: ditembakkan dari pojok bawah kiri & kanan
        for (b in bits) {
            val tt = (t - b.delay).coerceAtLeast(0f)
            if (tt <= 0f) continue
            val x0 = if (b.fromLeft) 0f else w.toFloat()
            val x = x0 + (if (b.fromLeft) 1 else -1) * b.vx * w * tt * 0.7f
            val y = h + b.vy * h * tt * 1.1f + 0.5f * h * 0.9f * tt * tt
            if (y > h + 40 || x < -40 || x > w + 40) continue
            p.color = alpha(b.color, (255 * k).toInt())
            c.save(); c.rotate(b.spin * tt, x, y)
            c.drawRect(x - unit * 0.009f, y - unit * 0.004f, x + unit * 0.009f, y + unit * 0.004f, p)
            c.restore()
        }
        // tulisan
        val scale = if (t < 0.5f) 0.6f + 0.4f * (t / 0.5f) + 0.1f * sin(t / 0.5f * PI.toFloat()) else 1f
        big.textSize = unit * 0.085f * scale
        big.shader = LinearGradient(0f, h * 0.3f, 0f, h * 0.3f + big.textSize, intArrayOf(Color.WHITE, 0xFFFDE047.toInt(), 0xFFD4AF37.toInt()), null, Shader.TileMode.CLAMP)
        big.alpha = (255 * k).toInt()
        big.setShadowLayer(unit * 0.02f, 0f, 0f, 0xCC000000.toInt())
        val l = StageView.layout(title, big, (w * 0.9f).toInt(), Layout.Alignment.ALIGN_CENTER, 2)
        c.save(); c.translate(w * 0.05f, h * 0.3f); l.draw(c); c.restore()
        big.shader = null
        if (subtitle.isNotBlank()) {
            small.textSize = unit * 0.04f; small.alpha = (255 * k).toInt()
            small.setShadowLayer(unit * 0.01f, 0f, 0f, 0xCC000000.toInt())
            val sl = StageView.layout(subtitle, small, (w * 0.86f).toInt(), Layout.Alignment.ALIGN_CENTER, 2)
            c.save(); c.translate(w * 0.07f, h * 0.3f + l.height + unit * 0.02f); sl.draw(c); c.restore()
        }
    }
}

/** KARTU UCAPAN (salam, ulang tahun) dengan hiasan balon/bintang. */
class GreetingCardItem(private val header: String, private val title: String, private val body: String, private val birthday: Boolean, private val brand: Brand.Style?) : StageView.Item() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val head = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFF3C4.toInt(); letterSpacing = 0.1f }
    private val big = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEDEDED.toInt() }
    override fun draw(c: Canvas, w: Int, h: Int, elapsedMs: Long) {
        val unit = min(w, h).toFloat()
        val k = (elapsedMs / 400f).coerceAtMost(1f)
        val cw = min(w * 0.86f, unit * 1.1f)
        head.textSize = unit * 0.03f; big.textSize = unit * 0.055f; text.textSize = unit * 0.036f
        brand?.let { big.typeface = it.title }
        val tl = StageView.layout(title, big, (cw - unit * 0.1f).toInt(), Layout.Alignment.ALIGN_CENTER, 2)
        val bl = StageView.layout(body, text, (cw - unit * 0.1f).toInt(), Layout.Alignment.ALIGN_CENTER, 4)
        val ch = unit * 0.1f + tl.height + bl.height + unit * 0.06f
        val left = (w - cw) / 2; val top = h * 0.58f - ch / 2 + (1 - k) * unit * 0.1f
        val r = RectF(left, top, left + cw, top + ch)
        val c1 = if (birthday) 0xFFEC4899.toInt() else brand?.primary ?: 0xFFD4AF37.toInt()
        val c2 = if (birthday) 0xFF7C3AED.toInt() else brand?.secondary ?: 0xFF8B5CFF.toInt()
        p.shader = LinearGradient(r.left, r.top, r.right, r.bottom, alpha(c2, (230 * k).toInt()), alpha(0xFF0B0F1E.toInt(), (235 * k).toInt()), Shader.TileMode.CLAMP)
        c.drawRoundRect(r, unit * 0.04f, unit * 0.04f, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = unit * 0.005f; p.color = alpha(c1, (255 * k).toInt())
        c.drawRoundRect(r, unit * 0.04f, unit * 0.04f, p); p.style = Paint.Style.FILL
        // hiasan
        val t = elapsedMs / 1000f
        if (birthday) {
            val cols = intArrayOf(0xFFEC4899.toInt(), 0xFF38BDF8.toInt(), 0xFFFDE047.toInt(), 0xFF34D399.toInt())
            for (i in 0 until 6) {
                val bx = if (i < 3) r.left - unit * 0.02f + i * unit * 0.05f else r.right - unit * 0.12f + (i - 3) * unit * 0.05f
                val by = r.top - unit * 0.05f - sin(t * 2 + i) * unit * 0.012f
                p.color = alpha(cols[i % cols.size], (240 * k).toInt())
                c.drawOval(RectF(bx - unit * 0.025f, by - unit * 0.032f, bx + unit * 0.025f, by + unit * 0.032f), p)
                p.color = alpha(Color.WHITE, (150 * k).toInt()); p.strokeWidth = unit * 0.002f
                c.drawLine(bx, by + unit * 0.032f, bx, by + unit * 0.08f, p)
            }
        } else {
            for (i in 0 until 8) {
                p.color = alpha(c1, ((120 + 120 * sin(t * 3 + i)) * k).toInt())
                c.drawCircle(r.left + r.width() * (i + 0.5f) / 8f, r.top + unit * 0.02f, unit * 0.006f, p)
            }
        }
        head.alpha = (255 * k).toInt()
        c.drawText(header, r.centerX() - head.measureText(header) / 2, r.top + unit * 0.06f, head)
        c.save(); c.translate(r.left + unit * 0.05f, r.top + unit * 0.08f); tl.draw(c); c.translate(0f, tl.height + unit * 0.015f); bl.draw(c); c.restore()
    }
}

/** KARTU PRODUK jualan live: foto, nama, harga, kode pesan. */
class ProductCardItem(private val name: String, private val price: String, private val code: String, private val note: String, private val image: Bitmap?, private val brand: Brand.Style?) : StageView.Item() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val nameP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD }
    private val priceP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE5E7EB.toInt() }
    override fun draw(c: Canvas, w: Int, h: Int, elapsedMs: Long) {
        val unit = min(w, h).toFloat()
        val k = (elapsedMs / 350f).coerceAtMost(1f)
        val accent = brand?.primary ?: 0xFFFDE047.toInt()
        val cw = min(w * 0.92f, unit * 1.2f); val ch = unit * 0.3f
        val left = w * 0.04f - (1 - k) * cw; val top = h * 0.68f
        val r = RectF(left, top, left + cw, top + ch)
        p.color = 0xE60B0F1E.toInt(); c.drawRoundRect(r, unit * 0.03f, unit * 0.03f, p)
        p.color = accent; c.drawRoundRect(RectF(r.left, r.top, r.left + unit * 0.012f, r.bottom), unit * 0.006f, unit * 0.006f, p)
        var tx = r.left + unit * 0.04f
        image?.takeIf { !it.isRecycled }?.let { img ->
            val s = ch - unit * 0.05f
            val ir = RectF(tx, r.top + unit * 0.025f, tx + s, r.top + unit * 0.025f + s)
            c.save(); c.clipPath(Path().apply { addRoundRect(ir, unit * 0.02f, unit * 0.02f, Path.Direction.CW) })
            val sc = max(s / img.width, s / img.height); val dw = img.width * sc; val dh = img.height * sc
            c.drawBitmap(img, null, RectF(ir.centerX() - dw / 2, ir.centerY() - dh / 2, ir.centerX() + dw / 2, ir.centerY() + dh / 2), p)
            c.restore()
            tx = ir.right + unit * 0.03f
        }
        val tw = (r.right - tx - unit * 0.03f).toInt().coerceAtLeast(100)
        nameP.textSize = unit * 0.045f; priceP.textSize = unit * 0.06f; priceP.color = accent; small.textSize = unit * 0.028f
        val nl = StageView.layout(name, nameP, tw, Layout.Alignment.ALIGN_NORMAL, 2)
        c.save(); c.translate(tx, r.top + unit * 0.025f); nl.draw(c); c.restore()
        var y = r.top + unit * 0.025f + nl.height + priceP.textSize
        if (price.isNotBlank()) { c.drawText(price, tx, y, priceP); y += unit * 0.01f }
        val line = listOfNotNull(code.takeIf { it.isNotBlank() }?.let { "Ketik !beli $it" }, note.takeIf { it.isNotBlank() }).joinToString(" · ")
        if (line.isNotBlank()) {
            val ll = StageView.layout(line, small, tw, Layout.Alignment.ALIGN_NORMAL, 2)
            c.save(); c.translate(tx, min(y + unit * 0.01f, r.bottom - ll.height - unit * 0.015f)); ll.draw(c); c.restore()
        }
    }
}

/** Hati beterbangan dari kanan bawah saat penonton menyukai live. */
class FlyingHearts {
    private data class Heart(val born: Long, val x0: Float, val drift: Float, val size: Float, val color: Int, val life: Long)
    private val hearts = java.util.concurrent.ConcurrentLinkedQueue<Heart>()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val colors = intArrayOf(0xFFFF3D6E.toInt(), 0xFFFF7AB6.toInt(), 0xFFFFD166.toInt(), 0xFFB794F4.toInt(), 0xFFFF4D4D.toInt())

    /** Menambah [n] hati (dibatasi supaya tidak berat). */
    fun add(n: Int) {
        val now = System.currentTimeMillis()
        repeat(n.coerceIn(1, 8)) { i ->
            if (hearts.size < 40) hearts.add(Heart(now + i * 120, 0.86f + Random.nextFloat() * 0.08f, Random.nextFloat() * 0.12f - 0.06f, 0.8f + Random.nextFloat() * 0.6f, colors[Random.nextInt(colors.size)], 2600L + Random.nextInt(900)))
        }
    }

    fun draw(c: Canvas, w: Int, h: Int) {
        if (hearts.isEmpty()) return
        val now = System.currentTimeMillis()
        val unit = min(w, h).toFloat()
        val it = hearts.iterator()
        while (it.hasNext()) {
            val ht = it.next()
            val age = now - ht.born
            if (age < 0) continue
            if (age > ht.life) { it.remove(); continue }
            val t = age / ht.life.toFloat()
            val x = (ht.x0 + ht.drift * t + sin(t * 9f) * 0.015f) * w
            val y = h * (0.9f - 0.55f * t)
            val s = unit * 0.028f * ht.size * (if (t < 0.12f) t / 0.12f else 1f)
            p.color = alpha(ht.color, (255 * (1f - t)).toInt())
            path.reset()
            path.moveTo(x, y + s * 0.9f)
            path.cubicTo(x - s * 1.4f, y - s * 0.1f, x - s * 0.6f, y - s * 1.1f, x, y - s * 0.4f)
            path.cubicTo(x + s * 0.6f, y - s * 1.1f, x + s * 1.4f, y - s * 0.1f, x, y + s * 0.9f)
            c.drawPath(path, p)
        }
    }
}

/**
 * REVIEW KOMENTAR di tengah bawah layar: gambar komentar naik perlahan dengan bingkai emas berkilau,
 * cahaya lembut di belakang, kilau menyapu sekali, dan label nama akun di atasnya.
 */
class ReviewCardItem(
    private val image: Bitmap, private val account: String, private val source: String, private val brand: Brand.Style?,
    /** Lebar maksimal (persen lebar layar), jarak dari bawah (persen tinggi layar), atau selebar layar. */
    private val sizePct: Int = 84, private val bottomPct: Int = 7, private val fillBottom: Boolean = false,
) : StageView.Item() {
    private companion object { /** Naik sedikit supaya gambar tidak tertutup subtitle di bawah layar. */ const val LIFT_PCT = 5 }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.08f }
    private val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFF3C4.toInt(); letterSpacing = 0.18f }
    private val sparks = List(18) { Triple(Random.nextFloat(), Random.nextFloat(), Random.nextFloat() * 6.28f) }

    override fun draw(c: Canvas, w: Int, h: Int, elapsedMs: Long) {
        if (image.isRecycled) return
        val unit = min(w, h).toFloat()
        val t = elapsedMs / 1000f
        val gold = brand?.primary ?: 0xFFD4AF37.toInt()
        // naik pelan dengan perlambatan (ease-out) dan sedikit membesar
        val k = (elapsedMs / 750f).coerceIn(0f, 1f)
        val ease = 1f - (1f - k) * (1f - k) * (1f - k)
        val scale = 0.9f + 0.1f * ease
        val pct = sizePct.coerceIn(30, 100) / 100f
        val maxW = if (fillBottom) w * 0.96f else w * pct
        val maxH = if (fillBottom) h * 0.5f else (h * (if (w > h) 0.36f else 0.3f) * pct / 0.84f).coerceAtMost(h * 0.6f)
        val s = min(maxW / image.width, maxH / image.height) * scale
        val iw = image.width * s; val ih = image.height * s
        val bottom = h * (1f - (bottomPct.coerceIn(0, 40) + LIFT_PCT) / 100f) + (1f - ease) * unit * 0.25f
        val r = RectF(w / 2f - iw / 2, bottom - ih, w / 2f + iw / 2, bottom)
        val corner = unit * 0.025f
        val a = (255 * ease).toInt()
        // cahaya lembut di belakang kartu
        p.shader = RadialGradient(r.centerX(), r.centerY(), max(iw, ih) * 0.75f, alpha(gold, (90 * ease).toInt()), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawCircle(r.centerX(), r.centerY(), max(iw, ih) * 0.75f, p); p.shader = null
        // bayangan & gambar dengan sudut membulat
        p.color = alpha(Color.BLACK, (140 * ease).toInt())
        c.drawRoundRect(RectF(r.left + 8, r.top + 12, r.right + 8, r.bottom + 12), corner, corner, p)
        c.save(); c.clipPath(Path().apply { addRoundRect(r, corner, corner, Path.Direction.CW) })
        p.alpha = a; c.drawBitmap(image, null, r, p); p.alpha = 255
        // kilau menyapu sekali
        if (t in 0.7f..1.9f) {
            val sx = r.left + (t - 0.7f) / 1.2f * (r.width() + unit * 0.3f) - unit * 0.15f
            p.shader = LinearGradient(sx - unit * 0.12f, 0f, sx + unit * 0.12f, 0f, intArrayOf(Color.TRANSPARENT, 0x66FFFFFF, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            c.drawRect(r, p); p.shader = null
        }
        c.restore()
        // bingkai emas berdenyut
        p.style = Paint.Style.STROKE; p.strokeWidth = unit * 0.006f
        p.color = alpha(gold, ((200 + 55 * sin(t * 2.5f)) * ease).toInt())
        c.drawRoundRect(r, corner, corner, p)
        p.strokeWidth = unit * 0.002f; p.color = alpha(0xFFFFF3C4.toInt(), (160 * ease).toInt())
        c.drawRoundRect(RectF(r.left - unit * 0.012f, r.top - unit * 0.012f, r.right + unit * 0.012f, r.bottom + unit * 0.012f), corner * 1.4f, corner * 1.4f, p)
        p.style = Paint.Style.FILL
        // percikan emas di sekitar bingkai
        for ((fx, fy, ph) in sparks) {
            val px = r.left + fx * r.width(); val py = if (fy < 0.5f) r.top - unit * 0.02f else r.bottom + unit * 0.02f
            p.color = alpha(0xFFFFE9A8.toInt(), ((120 + 120 * sin(t * 3 + ph)) * ease).toInt())
            c.drawCircle(px, py, unit * 0.004f, p)
        }
        // label: "REVIEW KOMENTAR" + nama akun
        label.textSize = unit * 0.034f; small.textSize = unit * 0.022f
        val head = "REVIEW KOMENTAR" + if (source.isNotBlank()) " · ${source.uppercase()}" else ""
        val name = account.take(32).ifBlank { " " }
        val lw = max(label.measureText(name), small.measureText(head)) + unit * 0.06f
        val lh = unit * 0.085f
        val lr = RectF(w / 2f - lw / 2, r.top - lh - unit * 0.02f, w / 2f + lw / 2, r.top - unit * 0.02f)
        p.shader = LinearGradient(lr.left, lr.top, lr.right, lr.bottom, alpha(brand?.secondary ?: 0xFF3B2A0A.toInt(), (235 * ease).toInt()), alpha(0xFF0B0F1E.toInt(), (235 * ease).toInt()), Shader.TileMode.CLAMP)
        c.drawRoundRect(lr, lh / 2, lh / 2, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = unit * 0.003f; p.color = alpha(gold, a)
        c.drawRoundRect(lr, lh / 2, lh / 2, p); p.style = Paint.Style.FILL
        small.alpha = a; label.alpha = a
        c.drawText(head, w / 2f - small.measureText(head) / 2, lr.top + lh * 0.38f, small)
        c.drawText(name, w / 2f - label.measureText(name) / 2, lr.top + lh * 0.82f, label)
    }
}


/**
 * B-ROLL dari ucapan: gambar atau video pendek yang muncul saat kata tertentu diucapkan.
 * Tampilan: full (layar penuh), pip (jendela kecil, ukuran & posisi bisa diatur),
 * split (layar terbagi: setengah layar di sisi posisi), bottom (tengah bawah).
 */
class BrollItem(
    private val image: Bitmap?,
    private val frames: List<Bitmap>?,
    private val display: String,
    private val sizePct: Int,
    private val position: String,
) : StageView.Item(fullScreen = display == "full") {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    override fun draw(c: Canvas, w: Int, h: Int, elapsedMs: Long) {
        val b = image ?: frames?.takeIf { it.isNotEmpty() }?.let { it[((elapsedMs * 8 / 1000) % it.size).toInt()] } ?: return
        if (b.isRecycled) return
        val k = (elapsedMs / 450f).coerceIn(0f, 1f)
        val ease = 1f - (1f - k) * (1f - k)
        val aspect = b.width / b.height.toFloat()
        val unit = min(w, h).toFloat()
        when (display) {
            "full" -> {
                p.alpha = (255 * ease).toInt()
                val sc = max(w / b.width.toFloat(), h / b.height.toFloat()) * (1.06f - 0.06f * ease)
                val dw = b.width * sc; val dh = b.height * sc
                c.drawBitmap(b, null, RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), p)
                p.alpha = 255
            }
            "split" -> {
                // setengah layar di sisi posisi (kiri/kanan untuk mendatar, atas/bawah untuk tegak)
                val r = when {
                    w > h && position.endsWith("left") -> RectF(0f, 0f, w / 2f, h.toFloat())
                    w > h -> RectF(w / 2f, 0f, w.toFloat(), h.toFloat())
                    position.startsWith("bottom") -> RectF(0f, h / 2f, w.toFloat(), h.toFloat())
                    else -> RectF(0f, 0f, w.toFloat(), h / 2f)
                }
                c.save(); c.clipRect(r)
                p.alpha = (255 * ease).toInt()
                val sc = max(r.width() / b.width, r.height() / b.height)
                val dw = b.width * sc; val dh = b.height * sc
                c.drawBitmap(b, null, RectF(r.centerX() - dw / 2, r.centerY() - dh / 2, r.centerX() + dw / 2, r.centerY() + dh / 2), p)
                p.alpha = 255
                c.restore()
                p.color = 0xCCFFFFFF.toInt(); p.strokeWidth = unit * 0.004f
                if (w > h) c.drawLine(w / 2f, 0f, w / 2f, h.toFloat(), p) else c.drawLine(0f, h / 2f, w.toFloat(), h / 2f, p)
            }
            else -> {
                val pos = if (display == "bottom") "bottom_center" else position
                var bw = w * sizePct.coerceIn(15, 90) / 100f
                var bh = bw / aspect
                val maxH = h * (if (display == "bottom") 0.4f else 0.6f)
                if (bh > maxH) { bh = maxH; bw = bh * aspect }
                val m = unit * 0.04f
                val left = when { pos.endsWith("left") -> m; pos.endsWith("right") -> w - bw - m; else -> (w - bw) / 2f }
                val top = when { pos.startsWith("top") -> h * 0.1f; pos.startsWith("bottom") -> h - bh - h * 0.12f; else -> (h - bh) / 2f }
                val sc = 0.85f + 0.15f * ease
                val r = RectF(left + bw * (1 - sc) / 2, top + bh * (1 - sc) / 2, left + bw * (1 + sc) / 2, top + bh * (1 + sc) / 2)
                val corner = unit * 0.03f
                p.color = alpha(Color.BLACK, (120 * ease).toInt())
                c.drawRoundRect(RectF(r.left + 6, r.top + 10, r.right + 6, r.bottom + 10), corner, corner, p)
                c.save(); c.clipPath(Path().apply { addRoundRect(r, corner, corner, Path.Direction.CW) })
                p.alpha = (255 * ease).toInt(); c.drawBitmap(b, null, r, p); p.alpha = 255
                c.restore()
                p.style = Paint.Style.STROKE; p.strokeWidth = unit * 0.005f; p.color = alpha(Color.WHITE, (220 * ease).toInt())
                c.drawRoundRect(r, corner, corner, p); p.style = Paint.Style.FILL
            }
        }
    }
}

/** TEKS PENEKANAN: kata penting yang diucapkan muncul besar di tengah dengan efek pop. */
class EmphasisTextItem(private val text: String, private val brand: Brand.Style?) : StageView.Item() {
    private val t = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; letterSpacing = 0.04f }
    private val stroke = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; textAlign = Paint.Align.CENTER; letterSpacing = 0.04f }

    override fun draw(c: Canvas, w: Int, h: Int, elapsedMs: Long) {
        val unit = min(w, h).toFloat()
        val a = inOut(elapsedMs, 2800, 220, 450)
        // pop: membesar sedikit lalu kembali
        val k = (elapsedMs / 260f).coerceIn(0f, 1f)
        val pop = if (k < 1f) 0.6f + 0.55f * k else 1.15f - 0.15f * ((elapsedMs - 260) / 200f).coerceIn(0f, 1f)
        val word = text.uppercase().take(28)
        val size = unit * (if (word.length > 14) 0.085f else 0.12f) * pop
        t.typeface = brand?.title ?: Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        stroke.typeface = t.typeface
        t.textSize = size; stroke.textSize = size; stroke.strokeWidth = size * 0.12f
        stroke.color = alpha(brand?.secondary ?: 0xFF0B0F1E.toInt(), (255 * a).toInt())
        val y = h * 0.42f
        t.shader = LinearGradient(0f, y - size, 0f, y, alpha(Color.WHITE, (255 * a).toInt()), alpha(brand?.primary ?: 0xFFFFD36B.toInt(), (255 * a).toInt()), Shader.TileMode.CLAMP)
        c.drawText(word, w / 2f, y, stroke)
        c.drawText(word, w / 2f, y, t)
        t.shader = null
    }
}

/** "SEBENTAR LAGI DIMULAI": tampil sambil menunggu YouTube mulai menayangkan, sebelum layar pembuka. */
class WaitingStartItem(private val title: String, private val brand: Brand.Style?) : StageView.Item(fullScreen = true) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val big = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; letterSpacing = 0.12f }
    private val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; letterSpacing = 0.06f }

    override fun draw(c: Canvas, w: Int, h: Int, elapsedMs: Long) {
        val unit = min(w, h).toFloat()
        val gold = brand?.primary ?: 0xFFF4D27A.toInt()
        val dark = brand?.secondary ?: 0xFF0B0F1E.toInt()
        p.shader = RadialGradient(w / 2f, h * 0.45f, max(w, h) * 0.75f, intArrayOf(alpha(gold, 70), dark, Color.BLACK), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null
        // cincin berdenyut
        val k = (elapsedMs % 2400) / 2400f
        p.style = Paint.Style.STROKE
        for (i in 0..2) {
            val kk = (k + i / 3f) % 1f
            p.strokeWidth = unit * 0.006f * (1 - kk) + 1
            p.color = alpha(gold, (200 * (1 - kk)).toInt())
            c.drawCircle(w / 2f, h * 0.4f, unit * (0.08f + 0.22f * kk), p)
        }
        p.style = Paint.Style.FILL
        p.color = gold
        c.drawCircle(w / 2f, h * 0.4f, unit * 0.035f * (1f + 0.15f * kotlin.math.sin(elapsedMs / 300f)), p)
        // tulisan
        big.typeface = brand?.title ?: Typeface.create(Typeface.SERIF, Typeface.BOLD)
        big.textSize = unit * 0.07f
        c.drawText("SEBENTAR LAGI DIMULAI", w / 2f, h * 0.62f, big)
        small.typeface = brand?.body ?: Typeface.DEFAULT
        small.textSize = unit * 0.04f; small.color = alpha(gold, 230)
        if (title.isNotBlank()) c.drawText(title.take(40), w / 2f, h * 0.62f + unit * 0.08f, small)
        val dots = ".".repeat(1 + ((elapsedMs / 500) % 3).toInt())
        small.color = alpha(Color.WHITE, 200)
        c.drawText("Menyambungkan siaran$dots", w / 2f, h * 0.62f + unit * 0.15f, small)
    }
}
