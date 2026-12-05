package com.natan.streambynatan.features

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.TextPaint
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.natan.streambynatan.overlay.Brand
import com.natan.streambynatan.overlay.StageView
import java.io.File
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * THUMBNAIL OTOMATIS bergaya sinematik.
 * 1. Gaya (warna latar, berkas cahaya, bokeh) dipilih dari judul & deskripsi (plugin THUMBNAIL), atau gaya pilihanmu.
 * 2. Dari beberapa gambar kamera, dipilih wajah terbaik (paling jelas, mata terbuka, tersenyum).
 * 3. Tubuhmu dipisahkan dari latar lalu diberi cahaya pinggir keemasan.
 * 4. Judul dibuat besar & pas, plus logo brand dan tanda LIVE.
 * Semua dibuat di HP, tanpa server.
 */
object Thumbnails {
    const val W = 1280
    const val H = 720

    private val faceDetector by lazy {
        FaceDetection.getClient(FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.1f).build())
    }
    private val segmenter by lazy {
        Segmentation.getClient(SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).enableRawSizeMask().build())
    }

    /** Nilai sebuah gambar: besar wajah × mata terbuka × senyum. 0 = tidak ada wajah. Harus dipanggil di luar utas utama. */
    fun faceScore(b: Bitmap): Pair<Float, Rect?> = runCatching {
        val faces = Tasks.await(faceDetector.process(InputImage.fromBitmap(b, 0)))
        val f = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() } ?: return 0f to null
        val area = f.boundingBox.width() * f.boundingBox.height() / (b.width * b.height).toFloat()
        val eyes = ((f.leftEyeOpenProbability ?: 0.7f) + (f.rightEyeOpenProbability ?: 0.7f)) / 2f
        val smile = f.smilingProbability ?: 0.3f
        val centered = 1f - kotlin.math.abs(f.boundingBox.exactCenterX() / b.width - 0.5f)
        val tilt = 1f - (kotlin.math.abs(f.headEulerAngleY) / 60f).coerceIn(0f, 0.7f)
        (min(area, 0.25f) * 4f) * (0.3f + eyes) * (0.6f + 0.4f * smile) * centered * tilt to f.boundingBox
    }.getOrDefault(0f to null)

    /** Memisahkan orang dari latar (hasil: gambar dengan latar transparan), atau null. */
    private fun cutout(src: Bitmap): Bitmap? = runCatching {
        val mask = Tasks.await(segmenter.process(InputImage.fromBitmap(src, 0)))
        val mw = mask.width; val mh = mask.height
        val buf = mask.buffer.order(ByteOrder.nativeOrder()).asFloatBuffer()
        val alpha = IntArray(mw * mh)
        var any = 0
        for (i in 0 until mw * mh) {
            val v = buf.get(i)
            // tepi dihaluskan
            val a = ((v - 0.35f) / 0.4f).coerceIn(0f, 1f)
            if (a > 0.5f) any++
            alpha[i] = ((a * 255).toInt() shl 24) or 0xFFFFFF
        }
        if (any < mw * mh * 0.02f) return null
        val am = Bitmap.createBitmap(alpha, mw, mh, Bitmap.Config.ARGB_8888)
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawBitmap(src, 0f, 0f, null)
        val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        c.drawBitmap(am, null, Rect(0, 0, src.width, src.height), p)
        am.recycle()
        out
    }.getOrNull()

    private fun shade(c: Int, f: Float): Int = Color.rgb((Color.red(c) * f).toInt().coerceIn(0, 255), (Color.green(c) * f).toInt().coerceIn(0, 255), (Color.blue(c) * f).toInt().coerceIn(0, 255))
    private fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    /**
     * Membuat thumbnail 1280×720. [frames] = beberapa gambar kamera (boleh kosong).
     * Harus dipanggil di luar utas utama.
     */
    fun generate(frames: List<Bitmap>, title: String, description: String, styleId: String): Bitmap {
        val style = Plugins.thumbnailFor(title, description, styleId)
        val brand = Brand.current()
        val cols = style.colors().ifEmpty { listOf(0xFF070A14.toInt(), 0xFF2A1F0B.toInt(), brand.primary) }
        val dark = cols[0]; val mid = cols.getOrElse(1) { dark }; val accent = cols.getOrElse(2) { brand.primary }
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val rnd = Random(title.hashCode())

        // 1. latar: gradasi + sorot cahaya dari kanan atas
        p.shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(), intArrayOf(dark, mid, dark), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
        p.shader = RadialGradient(W * 0.72f, H * 0.35f, W * 0.55f, intArrayOf(withAlpha(accent, 150), withAlpha(accent, 0)), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p); p.shader = null
        // 2. berkas cahaya
        if (style.data.optBoolean("rays", true)) {
            c.save(); c.translate(W * 0.72f, -H * 0.15f)
            for (i in 0 until 9) {
                c.save(); c.rotate(-50f + i * 12f + rnd.nextFloat() * 4)
                p.shader = LinearGradient(0f, 0f, 0f, H * 1.3f, withAlpha(Color.WHITE, 60), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                val wd = 14f + rnd.nextFloat() * 30
                c.drawRect(-wd, 0f, wd, H * 1.3f, p)
                c.restore()
            }
            p.shader = null; c.restore()
        }
        // 3. bokeh (lingkaran cahaya buram)
        if (style.data.optBoolean("bokeh", true)) {
            p.maskFilter = BlurMaskFilter(12f, BlurMaskFilter.Blur.NORMAL)
            repeat(26) {
                p.color = withAlpha(if (rnd.nextBoolean()) accent else Color.WHITE, 30 + rnd.nextInt(60))
                c.drawCircle(rnd.nextFloat() * W, rnd.nextFloat() * H, 10f + rnd.nextFloat() * 46, p)
            }
            p.maskFilter = null
        }

        // 4. pilih wajah terbaik & potong orangnya
        val best = frames.filter { !it.isRecycled }.map { it to faceScore(it) }.filter { it.second.first > 0f }.maxByOrNull { it.second.first }
        val person = best?.let { cutout(it.first) }
        var textRight = W * 0.94f
        if (person != null && best != null) {
            val face = best.second.second
            // tinggi orang ±105% kanvas, wajah di sepertiga atas, sisi kanan
            val scale = (H * 1.05f) / person.height
            val dw = person.width * scale; val dh = person.height * scale
            val faceCx = (face?.exactCenterX() ?: (person.width / 2f)) * scale
            val faceTop = (face?.top?.toFloat() ?: (person.height * 0.2f)) * scale
            val lo = W * 0.35f - dw * 0.1f; val hi = max(lo, W - dw * 0.55f)
            val left = (W * 0.73f - faceCx).coerceIn(lo, hi)
            val top = (H * 0.16f - faceTop).coerceAtMost(H - dh * 0.95f).coerceAtLeast(H - dh)
            val dst = RectF(left, top, left + dw, top + dh)
            // cahaya pinggir keemasan di belakang orang
            val off = IntArray(2)
            val glowBase = person.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(18f, BlurMaskFilter.Blur.OUTER) }, off)
            val gd = RectF(dst.left + off[0] * scale, dst.top + off[1] * scale, dst.left + (off[0] + glowBase.width) * scale, dst.top + (off[1] + glowBase.height) * scale)
            p.color = if (brand.gold) brand.primary else 0xFFF4D27A.toInt()
            c.drawBitmap(glowBase, null, gd, p)
            p.color = withAlpha(0xFFFFE9A8.toInt(), 200)
            c.drawBitmap(glowBase, null, RectF(gd.left - 3, gd.top - 3, gd.right + 3, gd.bottom + 3), p)
            glowBase.recycle()
            p.color = Color.WHITE
            c.drawBitmap(person, null, dst, p)
            person.recycle()
            textRight = max(W * 0.5f, dst.left + dw * 0.15f)
        }

        // 5. bayangan bawah & kiri supaya judul terbaca
        p.shader = LinearGradient(0f, 0f, W * 0.65f, 0f, withAlpha(Color.BLACK, 190), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W * 0.65f, H.toFloat(), p)
        p.shader = LinearGradient(0f, H * 0.65f, 0f, H.toFloat(), Color.TRANSPARENT, withAlpha(Color.BLACK, 170), Shader.TileMode.CLAMP)
        c.drawRect(0f, H * 0.65f, W.toFloat(), H.toFloat(), p); p.shader = null

        // 6. judul
        val textLeft = W * 0.055f
        val tw = (textRight - textLeft).toInt().coerceAtLeast(400)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = brand.title; color = Color.WHITE }
        val text = title.trim().ifBlank { "LIVE" }.uppercase()
        val layout = StageView.fitLayout(text, tp, tw, (H * 0.5f).toInt(), 118f, 44f)
        val ly = H * 0.28f
        // outline gelap
        c.save(); c.translate(textLeft, ly)
        val stroke = TextPaint(tp).apply { setStyle(Paint.Style.STROKE); strokeWidth = tp.textSize * 0.12f; color = withAlpha(Color.BLACK, 200); strokeJoin = Paint.Join.ROUND }
        android.text.StaticLayout.Builder.obtain(text, 0, text.length, stroke, tw).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.0f).build().draw(c)
        tp.shader = LinearGradient(0f, 0f, 0f, layout.height.toFloat(), intArrayOf(Color.WHITE, 0xFFFFF3C4.toInt(), if (brand.gold) 0xFFD4AF37.toInt() else shade(accent, 1.2f)), null, Shader.TileMode.CLAMP)
        val main = android.text.StaticLayout.Builder.obtain(text, 0, text.length, tp, tw).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.0f).build()
        main.draw(c)
        c.restore()
        // garis aksen di bawah judul
        p.color = brand.primary
        val lineY = ly + main.height + 24f
        c.drawRoundRect(RectF(textLeft, lineY, textLeft + 180f, lineY + 10f), 5f, 5f, p)
        // nama brand di bawah garis
        val np = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = brand.body; color = 0xFFEDE6D3.toInt(); textSize = 34f; isFakeBoldText = true; letterSpacing = 0.08f }
        if (lineY + 70 < H) c.drawText(brand.name, textLeft, lineY + 62f, np)

        // 7. logo kiri atas & LIVE kanan atas
        brand.logo?.let { lg ->
            val sz = 110f
            p.color = Color.WHITE
            c.drawBitmap(lg, null, RectF(textLeft, 34f, textLeft + sz * lg.width / max(1, lg.height), 34f + sz), p)
        }
        val live = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 44f; isFakeBoldText = true; letterSpacing = 0.1f }
        val lw = live.measureText("LIVE")
        val lr = RectF(W - lw - 110f, 40f, W - 40f, 108f)
        p.color = 0xFFE11D2E.toInt(); c.drawRoundRect(lr, 14f, 14f, p)
        p.color = Color.WHITE; c.drawCircle(lr.left + 30f, lr.centerY(), 10f, p)
        c.drawText("LIVE", lr.left + 52f, lr.centerY() + 16f, live)

        // 8. vinyet & butiran halus (kesan film)
        p.shader = RadialGradient(W / 2f, H / 2f, W * 0.75f, intArrayOf(Color.TRANSPARENT, withAlpha(Color.BLACK, 150)), floatArrayOf(0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p); p.shader = null
        p.color = withAlpha(Color.WHITE, 10)
        repeat(2500) { c.drawPoint(rnd.nextFloat() * W, rnd.nextFloat() * H, p) }
        return out
    }

    /** Menyimpan sebagai JPG (≤ 2 MB, syarat YouTube). */
    fun toJpeg(b: Bitmap): ByteArray {
        var q = 92
        while (true) {
            val bos = java.io.ByteArrayOutputStream()
            b.compress(Bitmap.CompressFormat.JPEG, q, bos)
            if (bos.size() < 1_900_000 || q <= 50) return bos.toByteArray()
            q -= 10
        }
    }

    fun save(context: Context, bytes: ByteArray): File {
        val dir = File(context.filesDir, "thumbnails").apply { mkdirs() }
        dir.listFiles()?.sortedBy { it.lastModified() }?.dropLast(9)?.forEach { it.delete() }
        return File(dir, "thumbnail_${System.currentTimeMillis()}.jpg").apply { writeBytes(bytes) }
    }
}
