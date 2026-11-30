package com.natan.streambynatan.features

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Latar belakang bawaan untuk fitur ganti latar (dibuat langsung di HP, tanpa file gambar).
 * Urutan daftar = urutan di menu Sempurnakan; "studio" selalu paling awal.
 */
object BackgroundPresets {
    data class Preset(val id: String, val label: String)

    val all = listOf(
        Preset("studio", "Studio"),
        Preset("studio_terang", "Studio terang"),
        Preset("studio_podcast", "Studio podcast"),
        Preset("studio_berita", "Studio berita"),
        Preset("studio_neon", "Studio neon"),
        Preset("panggung", "Panggung"),
        Preset("cahaya", "Cahaya lembut"),
        Preset("bokeh_hangat", "Bokeh hangat"),
        Preset("bokeh_biru", "Bokeh biru"),
        Preset("senja", "Senja"),
        Preset("langit_malam", "Langit malam"),
        Preset("laut", "Laut"),
        Preset("bata", "Dinding bata"),
        Preset("kayu", "Dinding kayu"),
        Preset("ruang_gelap", "Ruang gelap"),
        Preset("putih", "Putih bersih"),
        Preset("hijau", "Layar hijau"),
    )

    fun label(id: String) = all.firstOrNull { it.id == id }?.label ?: "Studio"

    /** Menggambar latar sesuai ukuran layar siaran (tegak atau mendatar). */
    fun render(id: String, w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(max(1, w), max(1, h), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val W = w.toFloat(); val H = h.toFloat(); val S = min(W, H)
        fun vgrad(vararg colors: Int) { p.shader = LinearGradient(0f, 0f, 0f, H, colors, null, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, W, H, p); p.shader = null }
        fun glow(x: Float, y: Float, r: Float, color: Int) {
            p.shader = RadialGradient(x, y, r, intArrayOf(color, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            c.drawCircle(x, y, r, p); p.shader = null
        }
        fun vignette(strength: Int = 0xAA) {
            p.shader = RadialGradient(W / 2, H / 2, max(W, H) * 0.75f, intArrayOf(Color.TRANSPARENT, Color.argb(strength, 0, 0, 0)), floatArrayOf(0.55f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, W, H, p); p.shader = null
        }
        fun bokeh(seed: Int, colors: IntArray, count: Int) {
            val r = Random(seed)
            p.maskFilter = BlurMaskFilter(S * 0.02f, BlurMaskFilter.Blur.NORMAL)
            repeat(count) {
                p.color = colors[r.nextInt(colors.size)]
                p.alpha = 60 + r.nextInt(90)
                c.drawCircle(r.nextFloat() * W, r.nextFloat() * H, S * (0.03f + r.nextFloat() * 0.09f), p)
            }
            p.maskFilter = null; p.alpha = 255
        }
        fun floor(color: Int, from: Float = 0.72f) {
            p.shader = LinearGradient(0f, H * from, 0f, H, intArrayOf(Color.TRANSPARENT, color), null, Shader.TileMode.CLAMP)
            c.drawRect(0f, H * from, W, H, p); p.shader = null
        }

        when (id) {
            "studio_terang" -> {
                vgrad(0xFFE9EBF0.toInt(), 0xFFD6D9E0.toInt(), 0xFFC3C7D0.toInt())
                glow(W / 2, H * 0.42f, S * 0.9f, 0x66FFFFFF)
                floor(0x33000000)
            }
            "studio_podcast" -> {
                vgrad(0xFF1B1D24.toInt(), 0xFF14161B.toInt())
                // panel peredam suara
                val n = 6; val cell = W / n
                for (i in 0 until n) for (j in 0 until (H / cell).toInt() + 1) {
                    val x = i * cell; val y = j * cell
                    p.shader = LinearGradient(x, y, x + cell, y + cell, 0xFF2A2D36.toInt(), 0xFF181A20.toInt(), Shader.TileMode.CLAMP)
                    c.drawRoundRect(RectF(x + cell * 0.06f, y + cell * 0.06f, x + cell * 0.94f, y + cell * 0.94f), cell * 0.08f, cell * 0.08f, p)
                }
                p.shader = null
                glow(W * 0.82f, H * 0.2f, S * 0.6f, 0x88FFB25C.toInt())
                glow(W * 0.15f, H * 0.75f, S * 0.5f, 0x5522E5FF)
                vignette()
            }
            "studio_berita" -> {
                vgrad(0xFF06204A.toInt(), 0xFF0B3A7A.toInt(), 0xFF051733.toInt())
                p.color = 0x2244AAFF; p.strokeWidth = S * 0.003f
                val step = S / 10
                var x = 0f; while (x < W) { c.drawLine(x, 0f, x, H, p); x += step }
                var y = 0f; while (y < H) { c.drawLine(0f, y, W, y, p); y += step }
                p.shader = LinearGradient(0f, H * 0.35f, W, H * 0.55f, intArrayOf(Color.TRANSPARENT, 0x6699DDFF, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
                c.drawRect(0f, H * 0.35f, W, H * 0.55f, p); p.shader = null
                glow(W / 2, H * 0.45f, S * 0.7f, 0x443399FF)
                vignette(0x88)
            }
            "studio_neon" -> {
                vgrad(0xFF0B0F20.toInt(), 0xFF070A14.toInt())
                p.style = Paint.Style.STROKE; p.strokeWidth = S * 0.012f; p.strokeCap = Paint.Cap.ROUND
                p.maskFilter = BlurMaskFilter(S * 0.02f, BlurMaskFilter.Blur.SOLID)
                p.color = 0xFF22E5FF.toInt(); c.drawLine(W * 0.08f, H * 0.12f, W * 0.08f, H * 0.62f, p)
                p.color = 0xFF8B5CFF.toInt(); c.drawLine(W * 0.92f, H * 0.18f, W * 0.92f, H * 0.7f, p)
                p.color = 0xFFFF3DA8.toInt(); c.drawLine(W * 0.2f, H * 0.08f, W * 0.8f, H * 0.08f, p)
                p.maskFilter = null; p.style = Paint.Style.FILL
                glow(W * 0.1f, H * 0.4f, S * 0.45f, 0x3322E5FF)
                glow(W * 0.9f, H * 0.45f, S * 0.45f, 0x338B5CFF)
                floor(0x55FF3DA8)
            }
            "panggung" -> {
                vgrad(0xFF0A0610.toInt(), 0xFF120A1A.toInt())
                // tirai
                val folds = 8
                for (side in 0..1) for (i in 0 until folds) {
                    val fw = W * 0.18f / folds
                    val x = if (side == 0) i * fw else W - (i + 1) * fw
                    p.shader = LinearGradient(x, 0f, x + fw, 0f, intArrayOf(0xFF5A0A16.toInt(), 0xFF9A1426.toInt(), 0xFF5A0A16.toInt()), null, Shader.TileMode.CLAMP)
                    c.drawRect(x, 0f, x + fw, H, p)
                }
                p.shader = null
                // sorotan lampu
                for ((sx, col) in listOf(W * 0.3f to 0x55FFF2C0, W * 0.7f to 0x55C8E0FF)) {
                    val path = Path().apply { moveTo(sx - W * 0.03f, 0f); lineTo(sx + W * 0.03f, 0f); lineTo(W / 2 + W * 0.25f, H); lineTo(W / 2 - W * 0.25f, H); close() }
                    p.shader = LinearGradient(0f, 0f, 0f, H, intArrayOf(col, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
                    c.drawPath(path, p)
                }
                p.shader = null
                floor(0x66FFE6A0)
            }
            "cahaya" -> {
                vgrad(0xFFF7EBD3.toInt(), 0xFFE6CFA5.toInt(), 0xFFB98E5A.toInt())
                val r = Random(7)
                repeat(7) { i ->
                    val x = W * (0.1f + i * 0.13f) + r.nextFloat() * W * 0.04f
                    val path = Path().apply { moveTo(x, 0f); lineTo(x + W * 0.05f, 0f); lineTo(x + W * 0.25f, H); lineTo(x + W * 0.12f, H); close() }
                    p.shader = LinearGradient(0f, 0f, 0f, H, intArrayOf(0x55FFFFFF, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
                    c.drawPath(path, p)
                }
                p.shader = null
                glow(W / 2, 0f, S * 0.8f, 0x88FFFFFF.toInt())
            }
            "bokeh_hangat" -> { vgrad(0xFF2A160A.toInt(), 0xFF140A05.toInt()); bokeh(11, intArrayOf(0xFFFFC066.toInt(), 0xFFFF9A3C.toInt(), 0xFFFFE0A0.toInt()), 70); vignette() }
            "bokeh_biru" -> { vgrad(0xFF071428.toInt(), 0xFF030812.toInt()); bokeh(23, intArrayOf(0xFF3CA0FF.toInt(), 0xFF22E5FF.toInt(), 0xFF8B5CFF.toInt()), 70); vignette() }
            "senja" -> { vgrad(0xFF2B1055.toInt(), 0xFFD53369.toInt(), 0xFFFF9A44.toInt(), 0xFFFFD27A.toInt()); glow(W / 2, H * 0.8f, S * 0.5f, 0x88FFE8A0.toInt()) }
            "langit_malam" -> {
                vgrad(0xFF020515.toInt(), 0xFF0B1540.toInt(), 0xFF1A2560.toInt())
                val r = Random(5)
                repeat(220) { p.color = Color.WHITE; p.alpha = 80 + r.nextInt(175); c.drawCircle(r.nextFloat() * W, r.nextFloat() * H * 0.85f, S * (0.0015f + r.nextFloat() * 0.003f), p) }
                p.alpha = 255
                glow(W * 0.78f, H * 0.18f, S * 0.12f, 0xCCF4F1DE.toInt())
            }
            "laut" -> { vgrad(0xFF7ED6F5.toInt(), 0xFF2A9BC9.toInt(), 0xFF0B4F7A.toInt()); glow(W * 0.5f, H * 0.15f, S * 0.6f, 0x66FFFFFF) }
            "bata" -> {
                p.color = 0xFF3A2420.toInt(); c.drawRect(0f, 0f, W, H, p)
                val bh = S / 14; val bw = bh * 2.2f; val r = Random(3)
                var row = 0; var y = 0f
                while (y < H) {
                    var x = if (row % 2 == 0) 0f else -bw / 2
                    while (x < W) {
                        val shade = 0.8f + r.nextFloat() * 0.35f
                        p.color = Color.rgb((150 * shade).toInt().coerceAtMost(255), (68 * shade).toInt(), (52 * shade).toInt())
                        c.drawRect(x + bh * 0.06f, y + bh * 0.06f, x + bw - bh * 0.06f, y + bh - bh * 0.06f, p)
                        x += bw
                    }
                    y += bh; row++
                }
                vignette(0xCC)
            }
            "kayu" -> {
                val plank = W / 5; val r = Random(9)
                for (i in 0 until 6) {
                    val base = 0.85f + r.nextFloat() * 0.3f
                    p.shader = LinearGradient(i * plank, 0f, (i + 1) * plank, 0f,
                        intArrayOf(Color.rgb((120 * base).toInt(), (78 * base).toInt(), (45 * base).toInt()), Color.rgb((150 * base).toInt().coerceAtMost(255), (98 * base).toInt(), (58 * base).toInt())), null, Shader.TileMode.CLAMP)
                    c.drawRect(i * plank, 0f, (i + 1) * plank, H, p)
                }
                p.shader = null; p.color = 0x55000000; p.strokeWidth = S * 0.004f
                for (i in 1 until 6) c.drawLine(i * plank, 0f, i * plank, H, p)
                glow(W / 2, H * 0.35f, S * 0.8f, 0x44FFD9A0)
                vignette()
            }
            "ruang_gelap" -> { vgrad(0xFF16171C.toInt(), 0xFF0A0A0D.toInt()); glow(W / 2, H * 0.4f, S * 0.6f, 0x22FFFFFF); vignette(0xEE) }
            "putih" -> { p.color = 0xFFF8F8FA.toInt(); c.drawRect(0f, 0f, W, H, p) }
            "hijau" -> { p.color = 0xFF00B140.toInt(); c.drawRect(0f, 0f, W, H, p) }
            else -> { // studio: latar abu gelap mulus dengan lampu sorot lembut, seperti studio foto
                vgrad(0xFF2B2E36.toInt(), 0xFF1E2027.toInt(), 0xFF121318.toInt())
                glow(W / 2, H * 0.4f, S * 0.85f, 0x55A9B4C8)
                glow(W * 0.15f, H * 0.1f, S * 0.4f, 0x2222E5FF)
                glow(W * 0.85f, H * 0.1f, S * 0.4f, 0x228B5CFF)
                floor(0x66000000, 0.68f)
                vignette()
            }
        }
        return b
    }
}
