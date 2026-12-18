package com.natan.streambynatan.features

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.ReviewComment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

// =====================================================================================
//  STUDIO THUMBNAIL BERGAYA CANVA (ramah TalkBack)
//  Desain terdiri dari lapisan yang bisa diedit: latar, foto orang (dipotong di HP, wajah asli),
//  judul, subjudul, komentar review, logo. Semua diedit di HP (gratis); hanya latar baru yang
//  memakai pembuat gambar AI (Cloudflare milik Natara, jatah harian per pengguna).
// =====================================================================================

@Serializable
data class ThumbLayer(
    val id: String,
    /** photo | text | comment | logo */
    val kind: String,
    /** Nama yang dibacakan, mis. "Judul", "Foto orang". */
    val name: String,
    val text: String = "",
    val path: String = "",
    /** Titik tengah lapisan (0..1 dari lebar/tinggi kanvas). */
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    /** Lebar lapisan (0..1 dari lebar kanvas). Untuk teks = lebar maksimal. */
    val w: Float = 0.4f,
    /** Tinggi huruf (0..1 dari tinggi kanvas), khusus teks. */
    val size: Float = 0.12f,
    val font: String = "anton",
    val color: Int = Color.WHITE,
    val strokeOn: Boolean = true,
    val strokeColor: Int = Color.BLACK,
    val shadow: Boolean = true,
    val glow: Boolean = false,
    val glowColor: Int = 0xFFFFC83D.toInt(),
    /** Warna kotak di belakang teks (0 = tanpa kotak). */
    val boxColor: Int = 0,
    val flip: Boolean = false,
    val visible: Boolean = true,
    /** Kotak wajah di dalam foto (0..1 dari ukuran foto): kiri, atas, kanan, bawah. */
    val face: List<Float> = emptyList(),
)

@Serializable
data class ThumbDesign(
    val id: String,
    val name: String,
    val w: Int = 16,
    val h: Int = 9,
    val template: String = "podcast",
    val bgPath: String = "",
    val bgTop: Int = 0xFF1B1035.toInt(),
    val bgBottom: Int = 0xFF0B4F6C.toInt(),
    val bgPrompt: String = "",
    val vignette: Boolean = true,
    val layers: List<ThumbLayer> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis(),
)

object ThumbStudio {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    // ------------------------------------------------------------------ huruf
    data class FontDef(val id: String, val label: String, val file: String, val weight: Int = 0)

    val fonts = listOf(
        FontDef("anton", "Anton (tebal, tegas)", "fonts/anton.ttf"),
        FontDef("bebas", "Bebas Neue (tinggi, modern)", "fonts/bebas.ttf"),
        FontDef("poppins", "Poppins Black (bulat, ramah)", "fonts/poppins_black.ttf"),
        FontDef("oswald", "Oswald Bold (berita)", "fonts/oswald.ttf", 700),
        FontDef("playfair", "Playfair Display (elegan)", "fonts/playfair.ttf", 800),
        FontDef("cinzel", "Cinzel (megah, klasik)", "fonts/cinzel.ttf", 700),
        FontDef("pacifico", "Pacifico (tulisan tangan)", "fonts/pacifico.ttf"),
    )
    private val typefaces = HashMap<String, Typeface>()

    fun loadFont(context: Context, id: String): Typeface = typefaces.getOrPut(id) {
        val f = fonts.firstOrNull { it.id == id } ?: fonts.first()
        runCatching {
            if (f.weight > 0) Typeface.Builder(context.assets, f.file).setFontVariationSettings("'wght' ${f.weight}").build()
            else Typeface.createFromAsset(context.assets, f.file)
        }.getOrNull() ?: Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    // ------------------------------------------------------------------ warna bernama
    val colors = listOf(
        "putih" to Color.WHITE, "hitam" to Color.BLACK, "kuning" to 0xFFFFD60A.toInt(), "emas" to 0xFFE8B34B.toInt(),
        "merah" to 0xFFE53935.toInt(), "oranye" to 0xFFFF7A1A.toInt(), "pink" to 0xFFFF3D9A.toInt(), "ungu" to 0xFF9B5CFF.toInt(),
        "biru" to 0xFF2F80FF.toInt(), "cyan" to 0xFF22E3FF.toInt(), "hijau" to 0xFF2BD96B.toInt(), "abu-abu" to 0xFF9AA0A6.toInt(),
    )

    fun colorName(c: Int): String {
        val best = colors.minBy { (_, v) ->
            val dr = Color.red(v) - Color.red(c); val dg = Color.green(v) - Color.green(c); val db = Color.blue(v) - Color.blue(c)
            dr * dr + dg * dg + db * db
        }
        return best.first
    }

    fun parseColor(s: String): Int? {
        val t = s.trim().lowercase()
        colors.firstOrNull { it.first == t || t.contains(it.first) }?.let { return it.second }
        if (t.contains("gold")) return 0xFFE8B34B.toInt()
        if (t.contains("red")) return 0xFFE53935.toInt()
        if (t.contains("yellow")) return 0xFFFFD60A.toInt()
        if (t.contains("white")) return Color.WHITE
        if (t.contains("black")) return Color.BLACK
        return runCatching { Color.parseColor(if (t.startsWith("#")) t else "#$t") }.getOrNull()
    }

    // ------------------------------------------------------------------ template
    data class Template(val id: String, val label: String, val top: Int, val bottom: Int, val style: String)

    val templates = listOf(
        Template("podcast", "Podcast & ngobrol (neon ungu-toska)", 0xFF1B1035.toInt(), 0xFF0B4F6C.toInt(), "moody podcast studio, neon purple and teal rim lights, bokeh, cinematic"),
        Template("review", "Review komentar (merah dramatis)", 0xFF2A0508.toInt(), 0xFF120A1F.toInt(), "dramatic dark studio, red and magenta light beams, smoke, cinematic"),
        Template("rohani", "Rohani & renungan (emas lembut)", 0xFF2B1D0E.toInt(), 0xFF0E1A2B.toInt(), "soft golden heavenly light rays through clouds, warm glow, peaceful, cinematic"),
        Template("berita", "Berita & informasi (tegas)", 0xFF0A1A3A.toInt(), 0xFF101318.toInt(), "modern newsroom background, blue screens, depth of field, cinematic"),
        Template("tutorial", "Tutorial & tips (cerah)", 0xFF0F3D3E.toInt(), 0xFF1E1E2E.toInt(), "clean modern desk setup, soft daylight, minimal, bright, cinematic"),
        Template("gaming", "Gaming & seru (neon)", 0xFF06001A.toInt(), 0xFF2B0057.toInt(), "futuristic neon gaming room, cyan and magenta glow, energetic, cinematic"),
        Template("elegan", "Elegan minimalis (hitam-emas)", 0xFF0D0D0D.toInt(), 0xFF2A2214.toInt(), "luxury black and gold abstract background, soft spotlight, elegant, cinematic"),
    )

    fun template(id: String) = templates.firstOrNull { it.id == id } ?: templates.first()

    private fun uid() = java.util.UUID.randomUUID().toString().take(8)

    /** Menyusun lapisan sesuai template. Posisi berbeda untuk gambar tegak (TikTok) dan mendatar (YouTube). */
    fun layout(t: String, portrait: Boolean, title: String, subtitle: String, photo: String, comment: String, accent: Int?): List<ThumbLayer> {
        val L = ArrayList<ThumbLayer>()
        fun photo(x: Float, y: Float, w: Float, glow: Int) {
            if (photo.isNotBlank()) L += ThumbLayer(uid(), "photo", "Foto orang", path = photo, x = x, y = y, w = w, glow = true, glowColor = glow, shadow = true)
        }
        fun text(name: String, s: String, x: Float, y: Float, w: Float, size: Float, font: String, color: Int, stroke: Boolean = true,
                 glow: Boolean = false, glowColor: Int = 0xFFFFC83D.toInt(), box: Int = 0) {
            if (s.isNotBlank()) L += ThumbLayer(uid(), "text", name, text = s, x = x, y = y, w = w, size = size, font = font, color = color,
                strokeOn = stroke, glow = glow, glowColor = glowColor, boxColor = box)
        }
        val yellow = 0xFFFFD60A.toInt(); val gold = 0xFFE8B34B.toInt(); val red = 0xFFE53935.toInt(); val cyan = 0xFF22E3FF.toInt()
        if (!portrait) when (t) {
            "review" -> {
                photo(0.80f, 0.56f, 0.40f, red)
                text("Judul", title, 0.40f, 0.18f, 0.76f, 0.15f, "bebas", Color.WHITE, glow = true, glowColor = accent ?: red)
                text("Subjudul", subtitle, 0.40f, 0.36f, 0.70f, 0.07f, "poppins", accent ?: yellow)
            }
            "rohani" -> {
                photo(0.50f, 0.66f, 0.44f, gold)
                text("Judul", title, 0.50f, 0.17f, 0.86f, 0.13f, "playfair", accent ?: gold, stroke = false, glow = true, glowColor = 0xFF5A3A00.toInt())
                text("Subjudul", subtitle, 0.50f, 0.32f, 0.70f, 0.06f, "cinzel", Color.WHITE, stroke = false)
            }
            "berita" -> {
                photo(0.76f, 0.56f, 0.44f, Color.WHITE)
                text("Judul", title, 0.34f, 0.62f, 0.62f, 0.12f, "oswald", Color.WHITE, stroke = false, box = accent ?: red)
                text("Subjudul", subtitle, 0.30f, 0.82f, 0.56f, 0.06f, "oswald", yellow, stroke = false, box = 0xE6000000.toInt())
            }
            "tutorial" -> {
                photo(0.77f, 0.56f, 0.42f, yellow)
                text("Judul", title, 0.34f, 0.38f, 0.62f, 0.14f, "poppins", Color.BLACK, stroke = false, box = accent ?: yellow)
                text("Subjudul", subtitle, 0.34f, 0.64f, 0.60f, 0.07f, "poppins", Color.WHITE)
            }
            "gaming" -> {
                photo(0.25f, 0.56f, 0.44f, cyan)
                text("Judul", title, 0.66f, 0.38f, 0.64f, 0.17f, "bebas", Color.WHITE, glow = true, glowColor = accent ?: cyan)
                text("Subjudul", subtitle, 0.66f, 0.62f, 0.58f, 0.07f, "poppins", accent ?: 0xFFFF3D9A.toInt())
            }
            "elegan" -> {
                photo(0.74f, 0.56f, 0.42f, gold)
                text("Judul", title, 0.34f, 0.42f, 0.60f, 0.12f, "cinzel", accent ?: gold, stroke = false, glow = true, glowColor = 0xFF000000.toInt())
                text("Subjudul", subtitle, 0.34f, 0.62f, 0.56f, 0.06f, "playfair", Color.WHITE, stroke = false)
            }
            else -> { // podcast
                photo(0.76f, 0.56f, 0.44f, 0xFF9B5CFF.toInt())
                text("Judul", title, 0.34f, 0.40f, 0.62f, 0.16f, "anton", accent ?: yellow)
                text("Subjudul", subtitle, 0.34f, 0.66f, 0.60f, 0.07f, "poppins", Color.WHITE)
            }
        } else {
            val glow = when (t) { "review" -> red; "rohani", "elegan" -> gold; "gaming" -> cyan; else -> 0xFF9B5CFF.toInt() }
            val font = when (t) { "review", "gaming" -> "bebas"; "rohani" -> "playfair"; "berita" -> "oswald"; "tutorial" -> "poppins"; "elegan" -> "cinzel"; else -> "anton" }
            val color = when (t) { "rohani", "elegan" -> gold; "review", "gaming", "berita" -> Color.WHITE; else -> yellow }
            photo(0.50f, 0.68f, 0.92f, glow)
            text("Judul", title, 0.50f, 0.15f, 0.90f, 0.075f, font, accent ?: color, stroke = t !in setOf("rohani", "elegan", "berita"),
                glow = t in setOf("review", "gaming", "rohani"), glowColor = glow, box = if (t == "berita") red else if (t == "tutorial") yellow else 0)
            text("Subjudul", subtitle, 0.50f, 0.27f, 0.84f, 0.036f, "poppins", Color.WHITE)
        }
        if (comment.isNotBlank()) L += ThumbLayer(uid(), "comment", "Komentar review", path = comment,
            x = 0.5f, y = if (portrait) 0.44f else 0.80f, w = if (portrait) 0.86f else 0.60f, shadow = true)
        return L
    }

    // ------------------------------------------------------------------ penyimpanan draf
    private fun dir(context: Context) = File(context.filesDir, "thumb_designs").apply { mkdirs() }
    fun assets(context: Context) = File(context.filesDir, "thumb_assets").apply { mkdirs() }

    fun save(context: Context, d: ThumbDesign): ThumbDesign {
        val nd = d.copy(updatedAt = System.currentTimeMillis())
        File(dir(context), nd.id + ".json").writeText(json.encodeToString(ThumbDesign.serializer(), nd))
        return nd
    }

    fun list(context: Context): List<ThumbDesign> = dir(context).listFiles { f -> f.extension == "json" }.orEmpty()
        .mapNotNull { runCatching { json.decodeFromString(ThumbDesign.serializer(), it.readText()) }.getOrNull() }
        .sortedByDescending { it.updatedAt }

    fun delete(context: Context, d: ThumbDesign) { File(dir(context), d.id + ".json").delete() }

    fun duplicate(context: Context, d: ThumbDesign): ThumbDesign =
        save(context, d.copy(id = uid(), name = d.name + " (salinan)", layers = d.layers.map { it.copy(id = uid()) }))

    // ------------------------------------------------------------------ menggambar
    private val bmpCache = object : android.util.LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private fun load(path: String, max: Int): Bitmap? {
        if (path.isBlank()) return null
        val key = "$path@$max"
        bmpCache.get(key)?.let { return it }
        return BrollLibrary.decodePath(path, max)?.also { bmpCache.put(key, it) }
    }

    /** Ukuran piksel: sisi panjang [long] piksel. */
    fun pixelSize(d: ThumbDesign, long: Int = 1280): Pair<Int, Int> =
        if (d.w >= d.h) long to (long * d.h / d.w).coerceAtLeast(1) else (long * d.w / d.h).coerceAtLeast(1) to long

    /** Menggambar desain. Panggil di luar utas utama. */
    fun render(context: Context, d: ThumbDesign, long: Int = 1280): Bitmap {
        val (W, H) = pixelSize(d, long)
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        // latar
        val bg = load(d.bgPath, 1600)
        if (bg != null) {
            val s = maxOf(W / bg.width.toFloat(), H / bg.height.toFloat())
            val m = Matrix().apply { setScale(s, s); postTranslate((W - bg.width * s) / 2f, (H - bg.height * s) / 2f) }
            c.drawBitmap(bg, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        } else {
            c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(), d.bgTop, d.bgBottom, Shader.TileMode.CLAMP) })
            // berkas cahaya & bokeh sederhana
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            val rnd = java.util.Random(d.id.hashCode().toLong())
            repeat(14) {
                val r = (0.02f + rnd.nextFloat() * 0.07f) * H
                p.shader = RadialGradient(rnd.nextFloat() * W, rnd.nextFloat() * H, r, intArrayOf(0x55FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
            }
            p.shader = RadialGradient(W * 0.75f, H * 0.3f, W * 0.6f, intArrayOf(0x40FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
        }
        if (d.vignette) c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), Paint().apply {
            shader = RadialGradient(W / 2f, H / 2f, maxOf(W, H) * 0.75f, intArrayOf(0x00000000, 0x00000000, 0xB0000000.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        })
        for (l in d.layers) if (l.visible) when (l.kind) {
            "text" -> drawText(context, c, l, W, H)
            else -> drawImage(c, l, W, H)
        }
        return out
    }

    /** Kotak lapisan di kanvas (piksel). */
    fun bounds(context: Context, l: ThumbLayer, W: Int, H: Int): RectF {
        if (l.kind == "text") {
            val lay = textLayout(context, l, W, H)
            val w = (0 until lay.lineCount).maxOfOrNull { lay.getLineWidth(it) } ?: 0f
            return RectF(l.x * W - w / 2, l.y * H - lay.height / 2f, l.x * W + w / 2, l.y * H + lay.height / 2f)
        }
        val b = load(l.path, 1600) ?: return RectF()
        val dw = l.w * W; val dh = dw * b.height / b.width
        return RectF(l.x * W - dw / 2, l.y * H - dh / 2, l.x * W + dw / 2, l.y * H + dh / 2)
    }

    private fun drawImage(c: Canvas, l: ThumbLayer, W: Int, H: Int) {
        val b = load(l.path, 1600) ?: return
        val dw = l.w * W; val dh = dw * b.height / b.width
        val dst = RectF(l.x * W - dw / 2, l.y * H - dh / 2, l.x * W + dw / 2, l.y * H + dh / 2)
        val save = c.save()
        if (l.flip) c.scale(-1f, 1f, dst.centerX(), dst.centerY())
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        if (l.kind == "comment") {
            val r = dw * 0.035f
            if (l.shadow) c.drawRoundRect(RectF(dst.left, dst.top + r * 0.5f, dst.right, dst.bottom + r), r, r,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x80000000.toInt(); maskFilter = BlurMaskFilter(r * 1.5f, BlurMaskFilter.Blur.NORMAL) })
            c.clipPath(Path().apply { addRoundRect(dst, r, r, Path.Direction.CW) })
            c.drawBitmap(b, null, dst, paint)
        } else {
            // cahaya pinggir (rim light) & bayangan dari bentuk orangnya sendiri
            val alpha = b.extractAlpha()
            val blur = dw * 0.025f
            if (l.shadow) c.drawBitmap(alpha, null, RectF(dst.left + blur, dst.top + blur, dst.right + blur, dst.bottom + blur),
                Paint(Paint.FILTER_BITMAP_FLAG).apply { color = 0x99000000.toInt(); maskFilter = BlurMaskFilter(blur * 1.6f, BlurMaskFilter.Blur.NORMAL) })
            if (l.glow) c.drawBitmap(alpha, null, dst, Paint(Paint.FILTER_BITMAP_FLAG).apply {
                color = (l.glowColor and 0x00FFFFFF) or 0xD0000000.toInt(); maskFilter = BlurMaskFilter(blur * 1.2f, BlurMaskFilter.Blur.OUTER)
            })
            c.drawBitmap(b, null, dst, paint)
        }
        c.restoreToCount(save)
    }

    private fun textPaint(context: Context, l: ThumbLayer, H: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = loadFont(context, l.font)
        textSize = (l.size * H).coerceAtLeast(8f)
        color = l.color
    }

    private fun textLayout(context: Context, l: ThumbLayer, W: Int, H: Int, paint: TextPaint = textPaint(context, l, H)): StaticLayout {
        // huruf otomatis dikecilkan kalau terlalu panjang (maks 3 baris)
        var p = paint
        var lay: StaticLayout
        val maxW = (l.w * W).toInt().coerceAtLeast(40)
        var guard = 0
        while (true) {
            lay = StaticLayout.Builder.obtain(l.text, 0, l.text.length, p, maxW).setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(0f, 0.92f).setIncludePad(false).build()
            if ((lay.lineCount <= 3 && (0 until lay.lineCount).none { lay.getLineWidth(it) > maxW + 1 }) || guard++ > 12) break
            p = TextPaint(p).apply { textSize *= 0.9f }
        }
        return lay
    }

    private fun drawText(context: Context, c: Canvas, l: ThumbLayer, W: Int, H: Int) {
        if (l.text.isBlank()) return
        val base = textPaint(context, l, H)
        val lay = textLayout(context, l, W, H, base)
        val ts = lay.paint.textSize
        val left = l.x * W - lay.width / 2f
        val top = l.y * H - lay.height / 2f
        if (l.boxColor != 0) {
            val tw = (0 until lay.lineCount).maxOf { lay.getLineWidth(it) }
            val pad = ts * 0.28f
            c.drawRoundRect(RectF(l.x * W - tw / 2 - pad, top - pad * 0.6f, l.x * W + tw / 2 + pad, top + lay.height + pad * 0.6f), ts * 0.18f, ts * 0.18f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = l.boxColor; if (l.shadow) setShadowLayer(ts * 0.15f, 0f, ts * 0.06f, 0x99000000.toInt()) })
        }
        c.save(); c.translate(left, top)
        if (l.glow) { lay.paint.apply { style = Paint.Style.FILL; color = l.color; setShadowLayer(ts * 0.35f, 0f, 0f, l.glowColor) }; lay.draw(c); lay.draw(c) }
        if (l.strokeOn) {
            lay.paint.apply { clearShadowLayer(); style = Paint.Style.STROKE; strokeWidth = ts * 0.13f; strokeJoin = Paint.Join.ROUND; color = l.strokeColor
                if (l.shadow && l.boxColor == 0) setShadowLayer(ts * 0.12f, 0f, ts * 0.06f, 0xAA000000.toInt()) }
            lay.draw(c)
        }
        lay.paint.apply { style = Paint.Style.FILL; color = l.color; clearShadowLayer()
            if (l.shadow && !l.strokeOn && l.boxColor == 0) setShadowLayer(ts * 0.12f, 0f, ts * 0.06f, 0xAA000000.toInt()) }
        lay.draw(c)
        c.restore()
    }

    // ------------------------------------------------------------------ deskripsi untuk TalkBack
    private fun where(x: Float, y: Float): String {
        val v = when { y < 0.36f -> "atas"; y > 0.64f -> "bawah"; else -> "tengah" }
        val h = when { x < 0.36f -> "kiri"; x > 0.64f -> "kanan"; else -> "tengah" }
        return when { v == "tengah" && h == "tengah" -> "tengah"; h == "tengah" -> "$v tengah"; v == "tengah" -> "$h tengah"; else -> "$h $v" }
    }

    fun describeLayer(context: Context, l: ThumbLayer): String = buildString {
        append(l.name)
        if (l.kind == "text") append(": \"").append(l.text).append("\", huruf ").append(fonts.firstOrNull { it.id == l.font }?.label?.substringBefore(" (") ?: l.font)
            .append(", ").append(colorName(l.color))
            .append(if (l.strokeOn) ", bergaris ${colorName(l.strokeColor)}" else "")
            .append(if (l.glow) ", bercahaya" else "")
            .append(if (l.boxColor != 0) ", di atas kotak ${colorName(l.boxColor)}" else "")
            .append(", tinggi huruf ").append((l.size * 100).toInt()).append(" persen")
        else append(", lebar ").append((l.w * 100).toInt()).append(" persen").append(if (l.flip) ", dibalik" else "").append(if (l.glow) ", bercahaya pinggir" else "")
        append(", posisi ").append(where(l.x, l.y))
        if (!l.visible) append(", disembunyikan")
    }

    fun describe(context: Context, d: ThumbDesign): String = buildString {
        append("Desain ${d.w} banding ${d.h}, gaya ${template(d.template).label.substringBefore(" (")}. ")
        append(if (d.bgPath.isNotBlank()) "Latar gambar AI. " else "Latar warna gradasi ${colorName(d.bgTop)} ke ${colorName(d.bgBottom)}. ")
        d.layers.forEachIndexed { i, l -> append("Lapisan ${i + 1}: ").append(describeLayer(context, l)).append(". ") }
    }

    /** Peringatan: tulisan menutupi wajah, keluar bingkai, terlalu kecil. */
    fun warnings(context: Context, d: ThumbDesign): List<String> {
        val (W, H) = pixelSize(d, 640)
        val frame = RectF(0f, 0f, W.toFloat(), H.toFloat())
        val out = ArrayList<String>()
        val faces = d.layers.filter { it.kind == "photo" && it.visible && it.face.size == 4 }.map { p ->
            val r = bounds(context, p, W, H)
            val fl = if (p.flip) 1f - p.face[2] else p.face[0]; val fr = if (p.flip) 1f - p.face[0] else p.face[2]
            RectF(r.left + r.width() * fl, r.top + r.height() * p.face[1], r.left + r.width() * fr, r.top + r.height() * p.face[3])
        }
        for (l in d.layers) if (l.visible) {
            val r = bounds(context, l, W, H)
            if (r.width() <= 0f || r.height() <= 0f) continue
            val inside = RectF(r).apply { intersect(frame) }
            val visibleArea = if (RectF.intersects(r, frame)) inside.width() * inside.height() / (r.width() * r.height()) else 0f
            if (visibleArea < 0.85f) out += "${l.name} sebagian keluar dari bingkai."
            if (l.kind == "text" || l.kind == "comment") for (f in faces) if (RectF.intersects(r, f)) {
                val ov = RectF(r).apply { intersect(f) }
                if (ov.width() * ov.height() > f.width() * f.height() * 0.12f) out += "${l.name} menutupi wajah."
            }
            if (l.kind == "text" && l.size < 0.045f && d.w >= d.h) out += "${l.name} terlalu kecil untuk dibaca di HP."
        }
        return out.distinct()
    }

    // ------------------------------------------------------------------ foto orang
    /** Memotong orang dari foto (di HP, wajah tidak diubah), merapikan cahaya & warna, lalu menyimpan PNG. */
    suspend fun preparePhoto(context: Context, uri: Uri): Pair<String, List<Float>>? = withContext(Dispatchers.Default) {
        val src = BrollLibrary.decode(context, uri, 1600) ?: return@withContext null
        val cut = Thumbnails.cutout(src)
        val img = cut?.let { trim(it) } ?: src
        // cahaya & warna sedikit dirapikan (kontras, kecerahan, saturasi) — bentuk wajah tetap asli
        val cm = ColorMatrix().apply {
            setSaturation(1.12f)
            postConcat(ColorMatrix(floatArrayOf(1.08f, 0f, 0f, 0f, 6f, 0f, 1.08f, 0f, 0f, 6f, 0f, 0f, 1.08f, 0f, 6f, 0f, 0f, 0f, 1f, 0f)))
        }
        val out = Bitmap.createBitmap(img.width, img.height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(img, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(cm) })
        val (_, box) = Thumbnails.faceScore(out)
        val face = box?.let { listOf(it.left / out.width.toFloat(), it.top / out.height.toFloat(), it.right / out.width.toFloat(), it.bottom / out.height.toFloat()) }.orEmpty()
        val f = File(assets(context), "photo_${uid()}.png")
        f.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        f.absolutePath to face
    }

    /** Membuang area transparan di sekeliling potongan. */
    private fun trim(b: Bitmap): Bitmap {
        val w = b.width; val h = b.height
        val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        var l = w; var t = h; var r = -1; var btm = -1
        for (y in 0 until h) for (x in 0 until w) if ((px[y * w + x] ushr 24) > 24) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > btm) btm = y }
        if (r < l || btm < t) return b
        return Bitmap.createBitmap(b, l, t, r - l + 1, btm - t + 1)
    }

    /** Menyalin potongan komentar (identitas disamarkan bila diminta). */
    fun prepareComment(context: Context, c: ReviewComment, blurIdentity: Boolean): String {
        var card = BitmapFactory.decodeFile(c.image) ?: return ""
        if (blurIdentity && c.identityBox.isNotBlank()) card = ReviewImport.blurIdentity(card, c.identityBox)
        val f = File(assets(context), "comment_${uid()}.png")
        f.outputStream().use { card.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return f.absolutePath
    }

    // ------------------------------------------------------------------ membuat desain baru
    data class Plan(val bgPrompt: String, val title: String, val subtitle: String, val template: String, val accent: Int?)

    /** Gemini (teks, gratis) menyusun rencana desain. Tanpa kunci Gemini: memakai isian pengguna apa adanya. */
    suspend fun plan(prompt: String, title: String, subtitle: String, templateId: String): Plan {
        val t0 = if (templateId == "auto") "podcast" else templateId
        if (!Gemini.hasAnyTextKey) return Plan("${prompt.trim()}, ${template(t0).style}", title, subtitle, t0, null)
        val ask = """
            Kamu desainer thumbnail YouTube profesional. Rancang thumbnail yang estetik, elegan, sinematik.
            Gambaran dari pengguna: ${prompt.trim()}
            Judul dari pengguna: ${title.ifBlank { "(kosong, buatkan)" }}
            Subjudul dari pengguna: ${subtitle.ifBlank { "(kosong, boleh dibuatkan atau dibiarkan kosong)" }}
            Gaya: ${if (templateId == "auto") "pilih salah satu: " + templates.joinToString(", ") { it.id } else templateId}
            Aturan:
            - bg_prompt: bahasa Inggris, HANYA latar belakang (tanpa orang, tanpa tulisan), sinematik, detail cahaya & suasana,
              sisakan ruang kosong untuk orang dan judul. Maks 60 kata.
            - title: kalau judul dari pengguna ada, PAKAI PERSIS. Kalau kosong, buat 2–5 kata HURUF KAPITAL yang memancing rasa penasaran.
            - subtitle: maks 6 kata, boleh kosong.
            - accent: warna aksen hex yang serasi, mis. #FFD60A.
            Jawab JSON: {"bg_prompt":"","title":"","subtitle":"","template":"","accent":""}
        """.trimIndent()
        return runCatching {
            val o = Gemini.parseJson(Gemini.text(ask, json = true, temperature = 0.8))!!
            val t = o.optString("template").takeIf { tid -> templates.any { it.id == tid } } ?: t0
            Plan(o.optString("bg_prompt").ifBlank { "${prompt.trim()}, ${template(t).style}" } + ", " + template(t).style,
                title.ifBlank { o.optString("title") }, subtitle.ifBlank { o.optString("subtitle") },
                if (templateId == "auto") t else t0, parseColor(o.optString("accent")))
        }.getOrElse { Plan("${prompt.trim()}, ${template(t0).style}", title, subtitle, t0, null) }
    }

    data class Created(val design: ThumbDesign, val note: String)

    suspend fun create(context: Context, prompt: String, title: String, subtitle: String, templateId: String,
                       w: Int, h: Int, photo: Uri?, comment: ReviewComment?, blurIdentity: Boolean, aiBackground: Boolean): Created {
        val p = plan(prompt, title, subtitle, templateId)
        val notes = ArrayList<String>()
        val photoRes = photo?.let { preparePhoto(context, it) }
        if (photo != null && photoRes == null) notes += "Foto orang tidak bisa dibaca."
        val commentPath = comment?.let { withContext(Dispatchers.IO) { prepareComment(context, it, blurIdentity) } }.orEmpty()
        var bgPath = ""
        if (aiBackground) when (val r = ThumbCloud.background(context, p.bgPrompt)) {
            is ThumbCloud.Result.Ok -> { bgPath = r.path; if (r.remaining.isNotBlank() && r.remaining != "unlimited") notes += "Sisa jatah latar AI hari ini: ${r.remaining}." }
            is ThumbCloud.Result.Fail -> notes += r.message + " Latar memakai warna gradasi dulu; tekan Latar baru dari AI nanti."
        }
        val tp = template(p.template)
        val layers = layout(p.template, h > w, p.title, p.subtitle, photoRes?.first.orEmpty(), commentPath, p.accent)
            .map { if (it.kind == "photo") it.copy(face = photoRes?.second.orEmpty()) else it }
        val d = save(context, ThumbDesign(uid(), p.title.ifBlank { prompt.take(30) }.ifBlank { "Thumbnail" }, w, h, p.template, bgPath, tp.top, tp.bottom, p.bgPrompt, true, layers))
        return Created(d, notes.joinToString(" "))
    }

    /** Membuat latar baru dari AI untuk desain yang sudah ada. */
    suspend fun newBackground(context: Context, d: ThumbDesign, extra: String): Pair<ThumbDesign, String> {
        val prompt = (if (extra.isNotBlank()) "${extra.trim()}, " else "") + d.bgPrompt.ifBlank { template(d.template).style }
        return when (val r = ThumbCloud.background(context, prompt)) {
            is ThumbCloud.Result.Ok -> save(context, d.copy(bgPath = r.path, bgPrompt = prompt)) to
                ("Latar baru siap." + if (r.remaining.isNotBlank() && r.remaining != "unlimited") " Sisa jatah hari ini: ${r.remaining}." else "")
            is ThumbCloud.Result.Fail -> d to r.message
        }
    }

    // ------------------------------------------------------------------ mengedit
    fun update(d: ThumbDesign, id: String, f: (ThumbLayer) -> ThumbLayer) = d.copy(layers = d.layers.map { if (it.id == id) f(it) else it })

    val positions = listOf(
        "kiri atas" to (0.25f to 0.2f), "atas tengah" to (0.5f to 0.2f), "kanan atas" to (0.75f to 0.2f),
        "kiri tengah" to (0.25f to 0.5f), "tengah" to (0.5f to 0.5f), "kanan tengah" to (0.75f to 0.5f),
        "kiri bawah" to (0.25f to 0.8f), "bawah tengah" to (0.5f to 0.8f), "kanan bawah" to (0.75f to 0.8f),
    )

    /** Mencari lapisan dari kata di perintah ("judul", "foto", "komentar", "subjudul"). */
    private fun find(d: ThumbDesign, word: String): ThumbLayer? {
        val w = word.lowercase()
        return when {
            "sub" in w -> d.layers.firstOrNull { it.name == "Subjudul" }
            "judul" in w || "title" in w || "tulisan" in w || "teks" in w -> d.layers.firstOrNull { it.name == "Judul" } ?: d.layers.firstOrNull { it.kind == "text" }
            "foto" in w || "orang" in w || "wajah" in w || "aku" in w || "saya" in w || "photo" in w -> d.layers.firstOrNull { it.kind == "photo" }
            "komentar" in w || "comment" in w -> d.layers.firstOrNull { it.kind == "comment" }
            "logo" in w -> d.layers.firstOrNull { it.kind == "logo" }
            else -> d.layers.firstOrNull { it.name.equals(word, true) || it.id == word }
        }
    }

    /**
     * Menerapkan perintah edit dalam bahasa sehari-hari ("pindahkan judul ke kanan atas", "fotonya perbesar sedikit").
     * Dengan kunci Gemini: dipahami Gemini (gratis). Tanpa kunci: pengenal sederhana di HP.
     */
    suspend fun command(context: Context, d: ThumbDesign, text: String): Pair<ThumbDesign, String> {
        if (Gemini.hasAnyTextKey) runCatching { return applyOps(d, geminiOps(context, d, text)) }
        return localCommand(d, text)
    }

    private suspend fun geminiOps(context: Context, d: ThumbDesign, text: String): JSONArray {
        val layers = d.layers.joinToString("\n") { "${it.id} | ${it.name} | ${it.kind} | " + String.format(java.util.Locale.US, "x=%.2f y=%.2f w=%.2f size=%.3f", it.x, it.y, it.w, it.size) + if (it.kind == "text") " | teks=\"${it.text}\"" else "" }
        val ask = """
            Ubah perintah edit thumbnail menjadi daftar operasi JSON. Kanvas ${d.w}:${d.h}, x dan y = titik tengah (0..1, kiri-atas = 0,0).
            Lapisan (id | nama | jenis | posisi):
            $layers
            Perintah: "$text"
            Operasi yang boleh (field "layer" = id lapisan):
            {"op":"move","layer":"","x":0.5,"y":0.5} | {"op":"nudge","layer":"","dx":0.05,"dy":0} | {"op":"scale","layer":"","factor":1.2}
            {"op":"color","layer":"","hex":"#FFD60A"} | {"op":"stroke","layer":"","on":true,"hex":"#000000"} | {"op":"glow","layer":"","on":true,"hex":"#22E3FF"}
            {"op":"shadow","layer":"","on":true} | {"op":"box","layer":"","hex":"#E53935"} (hex kosong = tanpa kotak) | {"op":"font","layer":"","font":"anton|bebas|poppins|oswald|playfair|cinzel|pacifico"}
            {"op":"text","layer":"","value":""} | {"op":"flip","layer":""} | {"op":"hide","layer":"","on":true} | {"op":"delete","layer":""}
            {"op":"front","layer":""} | {"op":"back","layer":""} | {"op":"add_text","value":"","x":0.5,"y":0.5,"size":0.08,"hex":"#FFFFFF","font":"poppins"}
            {"op":"bg_colors","top":"#000000","bottom":"#333333"} | {"op":"vignette","on":true}
            "sedikit" = langkah kecil (nudge 0.04, scale 1.1). Jangan menutupi wajah orang dengan tulisan.
            Jawab JSON: {"ops":[...],"say":"ringkasan perubahan dalam 1 kalimat bahasa Indonesia"}
        """.trimIndent()
        val o = Gemini.parseJson(Gemini.text(ask, json = true, temperature = 0.2)) ?: throw IllegalStateException("parse")
        return o.optJSONArray("ops")!!.also { it.put(JSONObject().put("op", "_say").put("value", o.optString("say"))) }
    }

    private fun applyOps(d0: ThumbDesign, ops: JSONArray): Pair<ThumbDesign, String> {
        var d = d0
        var say = ""
        for (i in 0 until ops.length()) {
            val o = ops.optJSONObject(i) ?: continue
            val id = o.optString("layer")
            val target = d.layers.firstOrNull { it.id == id } ?: find(d, id)
            fun upd(f: (ThumbLayer) -> ThumbLayer) { if (target != null) d = update(d, target.id, f) }
            when (o.optString("op")) {
                "_say" -> say = o.optString("value")
                "move" -> upd { it.copy(x = o.optDouble("x", it.x.toDouble()).toFloat().coerceIn(0f, 1f), y = o.optDouble("y", it.y.toDouble()).toFloat().coerceIn(0f, 1f)) }
                "nudge" -> upd { it.copy(x = (it.x + o.optDouble("dx", 0.0).toFloat()).coerceIn(0f, 1f), y = (it.y + o.optDouble("dy", 0.0).toFloat()).coerceIn(0f, 1f)) }
                "scale" -> upd { val f = o.optDouble("factor", 1.0).toFloat().coerceIn(0.2f, 5f); if (it.kind == "text") it.copy(size = (it.size * f).coerceIn(0.02f, 0.4f), w = (it.w * f).coerceIn(0.2f, 1f)) else it.copy(w = (it.w * f).coerceIn(0.05f, 1.5f)) }
                "color" -> parseColor(o.optString("hex"))?.let { c -> upd { it.copy(color = c) } }
                "stroke" -> upd { it.copy(strokeOn = o.optBoolean("on", true), strokeColor = parseColor(o.optString("hex")) ?: it.strokeColor) }
                "glow" -> upd { it.copy(glow = o.optBoolean("on", true), glowColor = parseColor(o.optString("hex")) ?: it.glowColor) }
                "shadow" -> upd { it.copy(shadow = o.optBoolean("on", true)) }
                "box" -> upd { it.copy(boxColor = parseColor(o.optString("hex")) ?: 0) }
                "font" -> o.optString("font").takeIf { f -> fonts.any { it.id == f } }?.let { f -> upd { it.copy(font = f) } }
                "text" -> upd { it.copy(text = o.optString("value", it.text)) }
                "flip" -> upd { it.copy(flip = !it.flip) }
                "hide" -> upd { it.copy(visible = !o.optBoolean("on", true)) }
                "delete" -> if (target != null) d = d.copy(layers = d.layers.filter { it.id != target.id })
                "front" -> if (target != null) d = d.copy(layers = d.layers.filter { it.id != target.id } + target)
                "back" -> if (target != null) d = d.copy(layers = listOf(target) + d.layers.filter { it.id != target.id })
                "add_text" -> d = d.copy(layers = d.layers + ThumbLayer(uid(), "text", "Teks ${d.layers.count { it.kind == "text" } + 1}",
                    text = o.optString("value"), x = o.optDouble("x", 0.5).toFloat(), y = o.optDouble("y", 0.5).toFloat(), w = 0.8f,
                    size = o.optDouble("size", 0.08).toFloat(), color = parseColor(o.optString("hex")) ?: Color.WHITE,
                    font = o.optString("font").takeIf { f -> fonts.any { it.id == f } } ?: "poppins"))
                "bg_colors" -> d = d.copy(bgTop = parseColor(o.optString("top")) ?: d.bgTop, bgBottom = parseColor(o.optString("bottom")) ?: d.bgBottom)
                "vignette" -> d = d.copy(vignette = o.optBoolean("on", true))
            }
        }
        return d to say.ifBlank { "Perubahan diterapkan." }
    }

    /** Pengenal perintah sederhana tanpa internet. */
    fun localCommand(d: ThumbDesign, text: String): Pair<ThumbDesign, String> {
        val t = text.lowercase()
        val target = find(d, t) ?: return d to "Sebutkan bagiannya: judul, subjudul, foto, atau komentar."
        var nd = d
        val small = "sedikit" in t
        positions.firstOrNull { (name, _) -> t.contains(name) || t.contains(name.split(' ').reversed().joinToString(" ")) }?.let { (name, xy) ->
            return update(d, target.id) { it.copy(x = xy.first, y = xy.second) } to "${target.name} dipindah ke $name."
        }
        when {
            Regex("besar|gede").containsMatchIn(t) -> nd = applyOps(d, JSONArray().put(JSONObject().put("op", "scale").put("layer", target.id).put("factor", if (small) 1.1 else 1.25))).first
            Regex("kecil").containsMatchIn(t) -> nd = applyOps(d, JSONArray().put(JSONObject().put("op", "scale").put("layer", target.id).put("factor", if (small) 0.9 else 0.8))).first
            Regex("\\bnaik|ke atas").containsMatchIn(t) -> nd = update(d, target.id) { it.copy(y = (it.y - if (small) 0.04f else 0.1f).coerceIn(0f, 1f)) }
            Regex("turun|ke bawah").containsMatchIn(t) -> nd = update(d, target.id) { it.copy(y = (it.y + if (small) 0.04f else 0.1f).coerceIn(0f, 1f)) }
            Regex("ke kiri|geser kiri").containsMatchIn(t) -> nd = update(d, target.id) { it.copy(x = (it.x - if (small) 0.04f else 0.1f).coerceIn(0f, 1f)) }
            Regex("ke kanan|geser kanan").containsMatchIn(t) -> nd = update(d, target.id) { it.copy(x = (it.x + if (small) 0.04f else 0.1f).coerceIn(0f, 1f)) }
            Regex("balik|mirror").containsMatchIn(t) -> nd = update(d, target.id) { it.copy(flip = !it.flip) }
            Regex("sembunyi|hilangkan").containsMatchIn(t) -> nd = update(d, target.id) { it.copy(visible = false) }
            Regex("tampilkan|munculkan").containsMatchIn(t) -> nd = update(d, target.id) { it.copy(visible = true) }
            Regex("garis").containsMatchIn(t) -> nd = update(d, target.id) { it.copy(strokeOn = !Regex("tanpa garis|hapus garis").containsMatchIn(t), strokeColor = parseColor(t.substringAfter("garis")) ?: it.strokeColor) }
            Regex("cahaya|glow|nyala").containsMatchIn(t) -> nd = update(d, target.id) { it.copy(glow = !Regex("tanpa|matikan").containsMatchIn(t)) }
            else -> colors.firstOrNull { t.contains(it.first) }?.let { (n, c) -> nd = update(d, target.id) { it.copy(color = c) }; return nd to "${target.name} jadi $n." }
                ?: return d to "Perintah belum dipahami. Isi kunci Gemini supaya perintah bebas bisa dipahami."
        }
        return nd to "${target.name} diubah."
    }

    /** Mengganti ukuran. Kalau arah berubah (mendatar ↔ tegak), posisi disusun ulang sesuai template; gaya tetap. */
    fun resize(d: ThumbDesign, w: Int, h: Int): ThumbDesign {
        if ((w >= h) == (d.w >= d.h)) return d.copy(w = w, h = h)
        val fresh = layout(d.template, h > w, "x", "x", "x", "x", null)
        fun ref(l: ThumbLayer) = fresh.firstOrNull { it.name == l.name } ?: fresh.firstOrNull { it.kind == l.kind }
        return d.copy(w = w, h = h, layers = d.layers.map { l ->
            val r = ref(l) ?: return@map l
            l.copy(x = r.x, y = r.y, w = r.w, size = if (l.kind == "text") r.size else l.size)
        })
    }

    /** Menambah gambar/logo sendiri sebagai lapisan. */
    fun addImage(context: Context, d: ThumbDesign, uri: Uri): ThumbDesign? {
        val b = BrollLibrary.decode(context, uri, 1200) ?: return null
        val f = File(assets(context), "logo_${uid()}.png")
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return d.copy(layers = d.layers + ThumbLayer(uid(), "logo", "Logo ${d.layers.count { it.kind == "logo" } + 1}", path = f.absolutePath,
            x = 0.12f, y = 0.14f, w = 0.14f, shadow = true))
    }

    fun addText(d: ThumbDesign, text: String): ThumbDesign =
        d.copy(layers = d.layers + ThumbLayer(uid(), "text", "Teks ${d.layers.count { it.kind == "text" } + 1}", text = text,
            x = 0.5f, y = 0.5f, w = 0.8f, size = if (d.w >= d.h) 0.08f else 0.04f, font = "poppins"))

    /** Mengganti foto orang (dipotong ulang di HP). */
    suspend fun replacePhoto(context: Context, d: ThumbDesign, layerId: String, uri: Uri): ThumbDesign? {
        val (path, face) = preparePhoto(context, uri) ?: return null
        return update(d, layerId) { it.copy(path = path, face = face) }
    }

    /** Mengekspor desain ke gambar JPEG. */
    suspend fun export(context: Context, d: ThumbDesign): ByteArray = withContext(Dispatchers.Default) {
        Thumbnails.toJpeg(render(context, d, 1280))
    }
}

/** Pembuat latar AI milik Natara (Cloudflare Worker). Pengguna tidak perlu kunci apa pun. */
object ThumbCloud {
    private const val CONFIG_URL = "https://natara-studio.my.id/app-config.json"
    /**
     * Alamat cadangan, dicoba berurutan. Alamat domain sendiri didahulukan karena sebagian
     * operator di Indonesia memblokir *.workers.dev.
     */
    private val FALLBACKS = listOf("https://api.natara-studio.my.id", "https://natara-thumbnail.natara-studio.workers.dev")
    /** Alamat yang terakhir berhasil. */
    @Volatile private var working: String? = null
    private val client by lazy { Graph.http.newBuilder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).build() }

    sealed class Result {
        data class Ok(val path: String, val remaining: String) : Result()
        data class Fail(val message: String) : Result()
    }

    private suspend fun urls(): List<String> = withContext(Dispatchers.IO) {
        val fromSite = runCatching {
            client.newCall(Request.Builder().url("$CONFIG_URL?t=${System.currentTimeMillis() / 600_000}").build()).execute().use { r ->
                JSONObject(r.body?.string().orEmpty()).optString("thumbnailWorker").trim().trimEnd('/')
            }
        }.getOrDefault("")
        (listOfNotNull(working, fromSite.ifBlank { null }) + FALLBACKS).distinct()
    }

    suspend fun background(context: Context, prompt: String): Result {
        val bases = urls()
        val user = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
            ?: return Result.Fail("Masuk ke akun Natara dulu (menu Akun) untuk memakai latar AI.")
        val token = runCatching { user.getIdToken(false).await().token }.getOrNull()
            ?: return Result.Fail("Login Natara perlu diperbarui. Coba keluar lalu masuk lagi.")
        for (base in bases) {
            val r = withContext(Dispatchers.IO) { runCatching { call(context, base, token, prompt) }.getOrNull() }
            if (r != null) { working = base; return r }
        }
        return Result.Fail("Pembuat latar AI tidak bisa dijangkau dari internetmu. Coba jaringan lain, atau coba lagi nanti.")
    }

    /** Satu percobaan ke satu alamat. Melempar error kalau alamat tidak bisa dijangkau. */
    private fun call(context: Context, base: String, token: String, prompt: String): Result {
                val req = Request.Builder().url("$base/v1/background").header("Authorization", "Bearer $token")
                    .post(JSONObject().put("prompt", prompt.take(1800)).toString().toRequestBody("application/json".toMediaType())).build()
                return client.newCall(req).execute().use { r ->
                    when (r.code) {
                        200 -> {
                            val bytes = r.body?.bytes() ?: return@use Result.Fail("Latar AI kosong. Coba lagi.")
                            val f = File(ThumbStudio.assets(context), "bg_${System.currentTimeMillis()}.jpg")
                            f.writeBytes(bytes)
                            Result.Ok(f.absolutePath, r.header("x-natara-remaining").orEmpty())
                        }
                        401 -> Result.Fail("Login Natara tidak dikenali. Coba keluar lalu masuk lagi.")
                        429 -> Result.Fail("Jatah latar AI hari ini sudah habis. Besok bisa lagi.")
                        503 -> Result.Fail("Pembuat latar AI sedang penuh hari ini. Coba lagi besok.")
                        400 -> Result.Fail("Gambaran latar tidak bisa dibuat. Coba kata-kata lain.")
                        else -> Result.Fail("Pembuat latar AI sedang bermasalah. Coba lagi.")
                    }
                }
    }
}
