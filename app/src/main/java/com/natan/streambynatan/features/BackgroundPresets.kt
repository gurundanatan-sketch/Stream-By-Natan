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
        Preset("studio_biru", "Studio biru"),
        Preset("studio_ungu", "Studio ungu"),
        Preset("studio_hangat", "Studio hangat"),
        Preset("studio_lampu", "Studio lampu cincin"),
        Preset("studio_musik", "Studio musik"),
        Preset("studio_gaming", "Studio gaming"),
        Preset("ruang_kerja", "Ruang kerja"),
        Preset("rak_buku", "Rak buku"),
        Preset("kafe", "Kafe"),
        Preset("ruang_tamu", "Ruang tamu"),
        Preset("panggung", "Panggung"),
        Preset("cahaya", "Cahaya lembut"),
        Preset("bokeh_hangat", "Bokeh hangat"),
        Preset("bokeh_biru", "Bokeh biru"),
        Preset("senja", "Senja"),
        Preset("langit_malam", "Langit malam"),
        Preset("laut", "Laut"),
        Preset("pantai", "Pantai"),
        Preset("pegunungan", "Pegunungan"),
        Preset("hutan", "Hutan"),
        Preset("taman", "Taman"),
        Preset("kota_malam", "Kota malam"),
        Preset("aurora", "Aurora"),
        Preset("galaksi", "Galaksi"),
        Preset("kaca_patri", "Kaca patri"),
        Preset("bata", "Dinding bata"),
        Preset("kayu", "Dinding kayu"),
        Preset("marmer", "Marmer"),
        Preset("beton", "Dinding beton"),
        Preset("abstrak", "Abstrak gelombang"),
        Preset("gradien_neon", "Gradien neon"),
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

        fun studioBase(top: Int, mid: Int, bottom: Int, light: Int) {
            vgrad(top, mid, bottom); glow(W / 2, H * 0.4f, S * 0.85f, light); floor(0x66000000, 0.68f); vignette()
        }
        fun silhouette(seed: Int, baseY: Float, amp: Float, color: Int, peaks: Int) {
            val r = Random(seed); val path = Path().apply { moveTo(0f, H) ; lineTo(0f, baseY) }
            val step = W / peaks
            var x = 0f
            while (x <= W + step) { path.lineTo(x, baseY - amp * (0.3f + r.nextFloat() * 0.7f)); x += step / 2; path.lineTo(x, baseY - amp * r.nextFloat() * 0.3f); x += step / 2 }
            path.lineTo(W, H); path.close(); p.color = color; c.drawPath(path, p)
        }
        fun shelves(seed: Int, rows: Int, wood: Int) {
            val r = Random(seed); val rowH = H / rows
            for (i in 0 until rows) {
                val y = i * rowH
                p.color = wood; c.drawRect(0f, y + rowH * 0.9f, W, y + rowH, p)
                var x = W * 0.02f
                while (x < W * 0.98f) {
                    val bw = S * (0.025f + r.nextFloat() * 0.03f); val bh = rowH * (0.55f + r.nextFloat() * 0.33f)
                    p.color = Color.rgb(60 + r.nextInt(140), 40 + r.nextInt(100), 40 + r.nextInt(110))
                    c.drawRect(x, y + rowH * 0.9f - bh, x + bw, y + rowH * 0.9f, p)
                    x += bw + S * 0.004f + if (r.nextInt(9) == 0) S * 0.05f else 0f
                }
            }
        }

        when (id) {
            "studio_biru" -> studioBase(0xFF14254A.toInt(), 0xFF0E1A36.toInt(), 0xFF070D1C.toInt(), 0x553C7CFF)
            "studio_ungu" -> studioBase(0xFF2A1745.toInt(), 0xFF1C0F33.toInt(), 0xFF0E0819.toInt(), 0x559B6BFF)
            "studio_hangat" -> studioBase(0xFF3A2A1E.toInt(), 0xFF2A1E15.toInt(), 0xFF16100B.toInt(), 0x66FFC58A)
            "studio_lampu" -> {
                vgrad(0xFF1E2027.toInt(), 0xFF15161B.toInt())
                p.style = Paint.Style.STROKE; p.strokeWidth = S * 0.035f
                p.maskFilter = BlurMaskFilter(S * 0.03f, BlurMaskFilter.Blur.NORMAL)
                p.color = 0xCCFFF6E8.toInt(); c.drawCircle(W / 2, H * 0.4f, S * 0.36f, p)
                p.maskFilter = null; p.style = Paint.Style.FILL
                glow(W / 2, H * 0.4f, S * 0.7f, 0x33FFF6E8)
                floor(0x66000000, 0.7f); vignette()
            }
            "studio_musik" -> {
                vgrad(0xFF1A1410.toInt(), 0xFF100C09.toInt())
                // panel kayu vertikal + lampu hangat
                val n = 14; val sw = W / n
                for (i in 0 until n) { p.color = if (i % 2 == 0) 0xFF3B2618.toInt() else 0xFF311F14.toInt(); c.drawRect(i * sw, 0f, (i + 1) * sw - S * 0.004f, H * 0.75f, p) }
                glow(W * 0.25f, H * 0.15f, S * 0.45f, 0x77FFB36B); glow(W * 0.75f, H * 0.15f, S * 0.45f, 0x77FFB36B)
                floor(0x99000000.toInt(), 0.6f); vignette()
            }
            "studio_gaming" -> {
                vgrad(0xFF0A0B14.toInt(), 0xFF05060B.toInt())
                p.style = Paint.Style.STROKE; p.strokeWidth = S * 0.008f
                p.maskFilter = BlurMaskFilter(S * 0.015f, BlurMaskFilter.Blur.SOLID)
                val r = Random(31)
                repeat(9) { i ->
                    p.color = if (i % 2 == 0) 0xFF22E5FF.toInt() else 0xFFFF3DA8.toInt()
                    val x = r.nextFloat() * W; val y = r.nextFloat() * H * 0.7f; val len = S * (0.1f + r.nextFloat() * 0.25f)
                    if (r.nextBoolean()) c.drawLine(x, y, x + len, y, p) else c.drawLine(x, y, x, y + len, p)
                }
                p.maskFilter = null; p.style = Paint.Style.FILL
                glow(W * 0.2f, H * 0.3f, S * 0.5f, 0x2222E5FF); glow(W * 0.8f, H * 0.4f, S * 0.5f, 0x22FF3DA8)
                floor(0x553C2A8B, 0.72f)
            }
            "ruang_kerja" -> {
                vgrad(0xFFD9D2C5.toInt(), 0xFFC7BEAE.toInt(), 0xFF9C9282.toInt())
                // jendela terang
                p.color = 0xFFF4F7FA.toInt(); c.drawRect(W * 0.08f, H * 0.12f, W * 0.42f, H * 0.5f, p)
                p.color = 0xFFB8B0A2.toInt(); c.drawRect(W * 0.245f, H * 0.12f, W * 0.255f, H * 0.5f, p); c.drawRect(W * 0.08f, H * 0.305f, W * 0.42f, H * 0.315f, p)
                // rak kecil
                p.color = 0xFF7A5A3C.toInt(); c.drawRect(W * 0.58f, H * 0.3f, W * 0.94f, H * 0.315f, p)
                val r = Random(4); var x = W * 0.6f
                while (x < W * 0.9f) { val bh = H * (0.05f + r.nextFloat() * 0.05f); p.color = Color.rgb(90 + r.nextInt(120), 70 + r.nextInt(80), 60 + r.nextInt(90)); c.drawRect(x, H * 0.3f - bh, x + W * 0.025f, H * 0.3f, p); x += W * 0.03f }
                // tanaman
                p.color = 0xFF3F7A45.toInt(); c.drawCircle(W * 0.86f, H * 0.62f, S * 0.09f, p); c.drawCircle(W * 0.8f, H * 0.58f, S * 0.07f, p)
                p.color = 0xFF8A6A4A.toInt(); c.drawRect(W * 0.8f, H * 0.66f, W * 0.9f, H * 0.75f, p)
                glow(W * 0.25f, H * 0.3f, S * 0.6f, 0x55FFFFFF); vignette(0x66)
            }
            "rak_buku" -> { p.color = 0xFF2A1C12.toInt(); c.drawRect(0f, 0f, W, H, p); shelves(12, 6, 0xFF5A3C24.toInt()); glow(W / 2, H * 0.35f, S * 0.8f, 0x44FFD9A0); vignette(0xBB) }
            "kafe" -> {
                vgrad(0xFF3B2A1F.toInt(), 0xFF24180F.toInt())
                bokeh(41, intArrayOf(0xFFFFD08A.toInt(), 0xFFFFB45E.toInt(), 0xFFFFF0C8.toInt()), 45)
                p.color = 0xFF4A3222.toInt(); c.drawRect(0f, H * 0.72f, W, H * 0.76f, p)
                floor(0xAA000000.toInt(), 0.74f); vignette()
            }
            "ruang_tamu" -> {
                vgrad(0xFFE8DFD2.toInt(), 0xFFD8CBB8.toInt())
                // sofa
                p.color = 0xFF6E7F8C.toInt(); c.drawRoundRect(RectF(W * 0.08f, H * 0.6f, W * 0.92f, H * 0.82f), S * 0.04f, S * 0.04f, p)
                p.color = 0xFF5E6E7A.toInt(); c.drawRoundRect(RectF(W * 0.05f, H * 0.68f, W * 0.95f, H * 0.86f), S * 0.04f, S * 0.04f, p)
                // lukisan & lampu
                p.color = 0xFFB58A5C.toInt(); c.drawRect(W * 0.3f, H * 0.2f, W * 0.7f, H * 0.42f, p)
                p.shader = LinearGradient(W * 0.32f, H * 0.22f, W * 0.68f, H * 0.4f, intArrayOf(0xFF7FB2C9.toInt(), 0xFFE9C38F.toInt()), null, Shader.TileMode.CLAMP)
                c.drawRect(W * 0.32f, H * 0.22f, W * 0.68f, H * 0.4f, p); p.shader = null
                glow(W * 0.88f, H * 0.3f, S * 0.35f, 0x66FFD9A0)
                floor(0x55402A18, 0.84f); vignette(0x77)
            }
            "pantai" -> {
                vgrad(0xFF8FD3F4.toInt(), 0xFFCFEFFB.toInt())
                p.shader = LinearGradient(0f, H * 0.55f, 0f, H * 0.72f, intArrayOf(0xFF2C9CC4.toInt(), 0xFF56C1D8.toInt()), null, Shader.TileMode.CLAMP)
                c.drawRect(0f, H * 0.55f, W, H * 0.72f, p)
                p.shader = LinearGradient(0f, H * 0.72f, 0f, H, intArrayOf(0xFFF1DDB4.toInt(), 0xFFD9BF8E.toInt()), null, Shader.TileMode.CLAMP)
                c.drawRect(0f, H * 0.72f, W, H, p); p.shader = null
                glow(W * 0.75f, H * 0.18f, S * 0.18f, 0xDDFFFBE6.toInt())
            }
            "pegunungan" -> {
                vgrad(0xFFF6C99B.toInt(), 0xFFE8A3A0.toInt(), 0xFF8C7BB0.toInt())
                silhouette(2, H * 0.62f, H * 0.22f, 0xFF7C6C9E.toInt(), 3)
                silhouette(5, H * 0.72f, H * 0.18f, 0xFF5A4E7E.toInt(), 4)
                silhouette(8, H * 0.84f, H * 0.14f, 0xFF3A3258.toInt(), 5)
            }
            "hutan" -> {
                vgrad(0xFFCFE6C8.toInt(), 0xFF8DB98A.toInt(), 0xFF3E6B44.toInt())
                val r = Random(13)
                for (layer in 0..2) {
                    val col = intArrayOf(0xFF6E9A6A.toInt(), 0xFF4A7650.toInt(), 0xFF2A4A30.toInt())[layer]
                    p.color = col
                    repeat(9 + layer * 3) {
                        val x = r.nextFloat() * W; val top = H * (0.25f + layer * 0.12f + r.nextFloat() * 0.1f); val tw = S * (0.08f + layer * 0.03f)
                        val path = Path().apply { moveTo(x, top); lineTo(x + tw, H); lineTo(x - tw, H); close() }
                        c.drawPath(path, p)
                    }
                }
                glow(W * 0.5f, H * 0.1f, S * 0.7f, 0x55FFFFE0)
            }
            "taman" -> { vgrad(0xFF9BD27A.toInt(), 0xFF4E9A4A.toInt(), 0xFF2E6B33.toInt()); bokeh(55, intArrayOf(0xFFFFE27A.toInt(), 0xFFFF9FC0.toInt(), 0xFFFFFFFF.toInt(), 0xFFB6F28C.toInt()), 60) }
            "kota_malam" -> {
                vgrad(0xFF0B1030.toInt(), 0xFF1B1F4A.toInt(), 0xFF2E2A55.toInt())
                val r = Random(21); var x = 0f
                while (x < W) {
                    val bw = S * (0.06f + r.nextFloat() * 0.1f); val bh = H * (0.2f + r.nextFloat() * 0.4f)
                    p.color = 0xFF0A0C1C.toInt(); c.drawRect(x, H - bh, x + bw, H, p)
                    p.color = 0xCCFFD27A.toInt()
                    var wy = H - bh + S * 0.02f
                    while (wy < H - S * 0.02f) { var wx = x + S * 0.012f; while (wx < x + bw - S * 0.02f) { if (r.nextInt(3) == 0) c.drawRect(wx, wy, wx + S * 0.01f, wy + S * 0.014f, p); wx += S * 0.022f }; wy += S * 0.03f }
                    x += bw + S * 0.006f
                }
                bokeh(77, intArrayOf(0xFFFFC870.toInt(), 0xFFFF6FA0.toInt()), 18)
            }
            "aurora" -> {
                vgrad(0xFF020A14.toInt(), 0xFF061A2A.toInt(), 0xFF0A1220.toInt())
                p.maskFilter = BlurMaskFilter(S * 0.08f, BlurMaskFilter.Blur.NORMAL)
                for ((i, col) in intArrayOf(0x8822FFAA.toInt(), 0x6622E5FF, 0x558B5CFF).withIndex()) {
                    p.color = col
                    val path = Path().apply { moveTo(0f, H * (0.3f + i * 0.08f)); cubicTo(W * 0.3f, H * (0.1f + i * 0.05f), W * 0.6f, H * (0.5f + i * 0.04f), W, H * (0.25f + i * 0.07f)); lineTo(W, H * (0.35f + i * 0.07f)); cubicTo(W * 0.6f, H * (0.6f + i * 0.04f), W * 0.3f, H * (0.2f + i * 0.05f), 0f, H * (0.4f + i * 0.08f)); close() }
                    c.drawPath(path, p)
                }
                p.maskFilter = null
                silhouette(3, H * 0.9f, H * 0.08f, 0xFF02060C.toInt(), 6)
            }
            "galaksi" -> {
                vgrad(0xFF05030F.toInt(), 0xFF0F0828.toInt())
                glow(W * 0.4f, H * 0.4f, S * 0.6f, 0x558B5CFF); glow(W * 0.65f, H * 0.55f, S * 0.5f, 0x44FF3DA8); glow(W * 0.5f, H * 0.3f, S * 0.4f, 0x3322E5FF)
                val r = Random(17)
                repeat(350) { p.color = Color.WHITE; p.alpha = 60 + r.nextInt(195); c.drawCircle(r.nextFloat() * W, r.nextFloat() * H, S * (0.001f + r.nextFloat() * 0.0035f), p) }
                p.alpha = 255
            }
            "kaca_patri" -> {
                p.color = 0xFF14100C.toInt(); c.drawRect(0f, 0f, W, H, p)
                val r = Random(29); val cols = intArrayOf(0xFF2F6FD6.toInt(), 0xFFD63A3A.toInt(), 0xFFE8B93A.toInt(), 0xFF3AA86B.toInt(), 0xFF8E4FD6.toInt())
                val cell = S / 7
                var y = 0f
                while (y < H) { var x = 0f
                    while (x < W) { p.color = cols[r.nextInt(cols.size)]; p.alpha = 150 + r.nextInt(80); c.drawRect(x + cell * 0.05f, y + cell * 0.05f, x + cell * 0.95f, y + cell * 0.95f, p); x += cell }
                    y += cell }
                p.alpha = 255
                glow(W / 2, H * 0.3f, S * 0.8f, 0x66FFF2D0)
                vignette(0xCC)
            }
            "marmer" -> {
                vgrad(0xFFF3F1EE.toInt(), 0xFFE4E1DC.toInt())
                p.style = Paint.Style.STROKE; p.color = 0x55908A80; p.maskFilter = BlurMaskFilter(S * 0.004f, BlurMaskFilter.Blur.NORMAL)
                val r = Random(37)
                repeat(14) {
                    p.strokeWidth = S * (0.002f + r.nextFloat() * 0.006f)
                    val path = Path().apply { moveTo(r.nextFloat() * W, 0f); cubicTo(r.nextFloat() * W, H * 0.3f, r.nextFloat() * W, H * 0.6f, r.nextFloat() * W, H) }
                    c.drawPath(path, p)
                }
                p.maskFilter = null; p.style = Paint.Style.FILL
            }
            "beton" -> {
                vgrad(0xFF8E9094.toInt(), 0xFF7A7C80.toInt(), 0xFF5E6064.toInt())
                val r = Random(43)
                repeat(900) { p.color = if (r.nextBoolean()) 0x18FFFFFF else 0x18000000; c.drawCircle(r.nextFloat() * W, r.nextFloat() * H, S * (0.002f + r.nextFloat() * 0.01f), p) }
                p.color = 0x22000000; p.strokeWidth = S * 0.003f
                c.drawLine(0f, H * 0.33f, W, H * 0.33f, p); c.drawLine(0f, H * 0.66f, W, H * 0.66f, p); c.drawLine(W * 0.5f, 0f, W * 0.5f, H, p)
                glow(W / 2, H * 0.35f, S * 0.7f, 0x33FFFFFF); vignette(0x88)
            }
            "abstrak" -> {
                vgrad(0xFF101A3A.toInt(), 0xFF1B0F33.toInt())
                for ((i, col) in intArrayOf(0x663C7CFF, 0x558B5CFF, 0x55FF3DA8, 0x4422E5FF).withIndex()) {
                    p.color = col
                    val y0 = H * (0.35f + i * 0.12f)
                    val path = Path().apply { moveTo(0f, y0); cubicTo(W * 0.3f, y0 - H * 0.12f, W * 0.7f, y0 + H * 0.12f, W, y0 - H * 0.04f); lineTo(W, H); lineTo(0f, H); close() }
                    c.drawPath(path, p)
                }
            }
            "gradien_neon" -> {
                p.shader = LinearGradient(0f, 0f, W, H, intArrayOf(0xFF22E5FF.toInt(), 0xFF8B5CFF.toInt(), 0xFFFF3DA8.toInt()), null, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, W, H, p); p.shader = null; vignette(0x99)
            }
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
        return if (id == "putih" || id == "hijau") b else natural(b, id.hashCode())
    }

    /**
     * Supaya latar terasa seperti ruangan sungguhan di belakang kamera: sedikit buram (seperti fokus kamera
     * ke orang di depan) dan butiran halus seperti gambar kamera asli.
     */
    private fun natural(src: Bitmap, seed: Int): Bitmap {
        val w = src.width; val h = src.height
        val small = Bitmap.createScaledBitmap(src, max(1, w / 3), max(1, h / 3), true)
        val out = Bitmap.createScaledBitmap(small, w, h, true).copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out); val p = Paint()
        val r = Random(seed); val dots = (w * h) / 180
        repeat(dots) {
            p.color = if (r.nextBoolean()) 0x10FFFFFF else 0x14000000
            val x = r.nextFloat() * w; val y = r.nextFloat() * h
            c.drawRect(x, y, x + 1.5f, y + 1.5f, p)
        }
        return out
    }
}
