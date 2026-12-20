package com.natan.streambynatan.features

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.natan.streambynatan.data.BackgroundConfig
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * Pengganti latar belakang: tubuhmu dipisahkan dari latar (ML Kit Selfie Segmentation),
 * lalu latarnya diganti gambar, video, atau efek buram. Kamu tetap terlihat utuh di depan.
 */
class BackgroundReplacer(private val context: Context, @Volatile var replace: Boolean = true, private val onFrame: (Bitmap) -> Unit) {
    private val segmenter = Segmentation.getClient(
        SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.STREAM_MODE).build()
    )
    private val exec = Executors.newSingleThreadExecutor()
    private var provider: ProcessCameraProvider? = null
    @Volatile private var bgImage: Bitmap? = null
    private var bgFrames: List<Bitmap> = emptyList()
    private var cfg = BackgroundConfig()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    @Volatile var front = true

    /** Mengganti latar saat live sedang berjalan. */
    fun update(config: BackgroundConfig, enabled: Boolean) {
        replace = enabled
        if (config != cfg) { cfg = config; presetBmp = null; exec.execute { loadBackground() } }
    }

    @Volatile private var presetBmp: Bitmap? = null

    fun start(owner: LifecycleOwner, config: BackgroundConfig) {
        cfg = config
        loadBackground()
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            val p = future.get(); provider = p
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(ResolutionSelector.Builder()
                    .setResolutionStrategy(ResolutionStrategy(android.util.Size(720, 1280), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                    .build())
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
            analysis.setAnalyzer(exec) { proxy ->
                try {
                    onFrame(composite(orient(proxy)))
                } catch (_: Exception) {
                } finally { proxy.close() }
            }
            runCatching {
                p.unbindAll()
                p.bindToLifecycle(owner, if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA, analysis)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    // ---------------------------------------------------------------- gambar kamera tanpa membuat bitmap baru tiap frame
    // Dulu setiap frame membuat 2 bitmap baru (salin + putar), sehingga memori cepat penuh dan HP sering
    // "tersendat" saat membersihkan memori. Sekarang bitmap dipakai ulang secara bergiliran.
    private var rawBmp: Bitmap? = null
    private val turned = arrayOfNulls<Bitmap>(3)
    private var turnIndex = 0
    private val turnMatrix = Matrix()
    private val turnPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private fun orient(proxy: androidx.camera.core.ImageProxy): Bitmap {
        val w = proxy.width; val h = proxy.height
        val plane = proxy.planes[0]
        val raw: Bitmap = if (plane.pixelStride == 4 && plane.rowStride == w * 4) {
            val b = rawBmp?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { rawBmp = it }
            plane.buffer.rewind(); b.copyPixelsFromBuffer(plane.buffer); b
        } else proxy.toBitmap()
        val deg = proxy.imageInfo.rotationDegrees
        val rot = deg == 90 || deg == 270
        val ow = if (rot) h else w; val oh = if (rot) w else h
        val out = turned[turnIndex]?.takeIf { it.width == ow && it.height == oh } ?: Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888).also { turned[turnIndex] = it }
        turnIndex = (turnIndex + 1) % turned.size
        turnMatrix.reset()
        turnMatrix.postTranslate(-w / 2f, -h / 2f)
        turnMatrix.postRotate(deg.toFloat())
        // Kamera depan TIDAK dicerminkan: penonton (TikTok, YouTube, ruang tunggu) melihat gambar yang benar, tulisan tidak terbalik.
        turnMatrix.postTranslate(ow / 2f, oh / 2f)
        Canvas(out).drawBitmap(raw, turnMatrix, turnPaint)
        return out
    }

    private fun loadBackground() {
        bgImage = null; bgFrames = emptyList()
        if (cfg.path.isBlank()) return
        runCatching {
            val uri = Uri.parse(cfg.path)
            if (cfg.type == "video") {
                val r = MediaMetadataRetriever(); r.setDataSource(context, uri)
                val dur = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 5000).coerceAtMost(12_000)
                bgFrames = (0 until 48).mapNotNull { i ->
                    r.getFrameAtTime(dur * 1000 * i / 48, MediaMetadataRetriever.OPTION_CLOSEST)?.let { f ->
                        val s = 720f / max(f.width, f.height)
                        if (s < 1f) Bitmap.createScaledBitmap(f, (f.width * s).toInt(), (f.height * s).toInt(), true) else f
                    }
                }
                r.release()
            } else if (cfg.type == "image") {
                context.contentResolver.openInputStream(uri)?.use { bgImage = BitmapFactory.decodeStream(it) }
            }
        }
    }

    private var frameIndex = 0

    // ---------------------------------------------------------------- pemisahan tubuh & latar
    // Topeng (mask) dihitung di gambar kecil supaya cepat (gerakan tetap lancar), lalu diperbesar halus
    // ke ukuran penuh. Tubuh digambar dari gambar kamera asli, jadi tetap tajam.
    private var cur = FloatArray(0)
    private var prev = FloatArray(0)
    private var tmp = FloatArray(0)
    private var alphaPx = IntArray(0)
    private var alphaBmp: Bitmap? = null
    private val outs = arrayOfNulls<Bitmap>(3)
    private var outIndex = 0
    private val maskPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
    }
    private val fullRect = RectF()

    private fun composite(frame: Bitmap): Bitmap {
        if (!replace) return frame
        val w = frame.width; val h = frame.height
        // 1. gambar kecil untuk dipisahkan (sisi panjang 512 piksel)
        val k = 512f / max(w, h)
        val sw = max(1, (w * k).toInt()); val sh = max(1, (h * k).toInt())
        val small = Bitmap.createScaledBitmap(frame, sw, sh, true)
        val mask = Tasks.await(segmenter.process(InputImage.fromBitmap(small, 0)))
        val mw = mask.width; val mh = mask.height; val n = mw * mh
        if (cur.size != n) { cur = FloatArray(n); prev = FloatArray(0); tmp = FloatArray(n); alphaPx = IntArray(n); alphaBmp = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888) }
        mask.buffer.order(ByteOrder.nativeOrder()).asFloatBuffer().get(cur)

        // 2. halus antar-gambar: tepi tidak berkedip, tapi gerakan besar langsung diikuti (tidak ada bayangan)
        if (prev.size == n) for (i in 0 until n) {
            val d = cur[i] - prev[i]
            if (d > -0.25f && d < 0.25f) cur[i] = cur[i] * 0.6f + prev[i] * 0.4f
        }
        if (prev.size != n) prev = FloatArray(n)
        System.arraycopy(cur, 0, prev, 0, n)

        // 3. haluskan tepi (rata-rata 3x3), lalu ubah jadi transparansi dengan kurva lembut
        for (y in 0 until mh) { val r = y * mw
            for (x in 0 until mw) { val a = if (x > 0) cur[r + x - 1] else cur[r + x]; val b = if (x < mw - 1) cur[r + x + 1] else cur[r + x]; tmp[r + x] = (a + cur[r + x] + b) / 3f } }
        for (y in 0 until mh) { val r = y * mw
            for (x in 0 until mw) {
                val a = if (y > 0) tmp[r - mw + x] else tmp[r + x]; val b = if (y < mh - 1) tmp[r + mw + x] else tmp[r + x]
                var t = ((a + tmp[r + x] + b) / 3f - 0.4f) / 0.35f
                t = if (t < 0f) 0f else if (t > 1f) 1f else t
                t = t * t * (3f - 2f * t)
                alphaPx[r + x] = ((t * 255f).toInt() shl 24) or 0xFFFFFF
            } }
        val am = alphaBmp!!
        am.setPixels(alphaPx, 0, mw, 0, 0, mw, mh)

        // 4. susun: latar dulu, lalu tubuh dari gambar kamera asli (tajam) dipotong dengan topeng yang diperbesar halus
        val out = outs[outIndex]?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { outs[outIndex] = it }
        outIndex = (outIndex + 1) % outs.size
        val c = Canvas(out)
        val bg: Bitmap? = when (cfg.type) {
            "video" -> bgFrames.takeIf { it.isNotEmpty() }?.let { it[(frameIndex++ / 2) % it.size] }
            "image" -> bgImage
            "preset" -> presetBmp?.takeIf { it.width == w && it.height == h }
                ?: BackgroundPresets.render(cfg.preset, w, h).also { presetBmp = it }
            else -> null
        }
        if (bg != null) {
            val s = max(w / bg.width.toFloat(), h / bg.height.toFloat())
            val dw = bg.width * s; val dh = bg.height * s
            c.drawBitmap(bg, null, RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), paint)
        } else {
            // efek buram: kecilkan lalu besarkan lagi
            val tiny = Bitmap.createScaledBitmap(small, max(1, sw / 12), max(1, sh / 12), true)
            fullRect.set(0f, 0f, w.toFloat(), h.toFloat())
            c.drawBitmap(tiny, null, fullRect, paint)
        }
        fullRect.set(0f, 0f, w.toFloat(), h.toFloat())
        val layer = c.saveLayer(fullRect, null)
        c.drawBitmap(frame, 0f, 0f, null)
        c.drawBitmap(am, null, fullRect, maskPaint)
        c.restoreToCount(layer)
        return out
    }

    fun stop() {
        runCatching { provider?.unbindAll() }
        provider = null
    }
}

/**
 * Asisten posisi kamera & penyesuai cahaya: memeriksa gambar siaran beberapa detik sekali,
 * lalu membisikkan saran yang hanya kamu dengar.
 */
class CameraAssistant(private val whisper: (String) -> Unit) {
    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).build()
    )
    private var lastAdvice = ""
    private var lastAt = 0L
    private var goodCount = 0
    var onBrightness: ((Float) -> Unit)? = null

    fun analyze(bmp: Bitmap, positionHelp: Boolean, lightHelp: Boolean) {
        val small = Bitmap.createScaledBitmap(bmp, 270, 480, true)
        val lum = luminance(small)
        if (lightHelp) onBrightness?.invoke(lum)
        detector.process(InputImage.fromBitmap(small, 0)).addOnSuccessListener { faces ->
            val advice = when {
                lightHelp && lum < 0.18f -> "Ruangan agak gelap, coba nyalakan lampu atau hadap ke cahaya."
                lightHelp && lum > 0.85f -> "Cahaya terlalu terang, coba geser sedikit dari sumber cahaya."
                !positionHelp -> ""
                faces.isEmpty() -> "Wajahmu tidak terlihat di kamera."
                else -> {
                    val f = faces.maxBy { it.boundingBox.width() }.boundingBox
                    val cx = f.centerX() / 270f; val top = f.top / 480f; val size = f.width() / 270f
                    when {
                        cx < 0.33f -> "Wajahmu terlalu ke kiri, geser sedikit ke kanan."
                        cx > 0.67f -> "Wajahmu terlalu ke kanan, geser sedikit ke kiri."
                        top < 0.03f -> "Wajahmu terpotong di atas, mundurkan HP sedikit."
                        size > 0.75f -> "Terlalu dekat, mundurkan HP sedikit."
                        size < 0.18f -> "Terlalu jauh, dekatkan HP sedikit."
                        else -> "ok"
                    }
                }
            }
            val now = System.currentTimeMillis()
            if (advice == "ok") {
                goodCount++
                if (lastAdvice.isNotEmpty() && lastAdvice != "ok") { whisper("Posisi sudah pas."); lastAdvice = "ok" }
            } else if (advice.isNotEmpty() && (advice != lastAdvice || now - lastAt > 45_000)) {
                whisper(advice); lastAdvice = advice; lastAt = now; goodCount = 0
            }
        }
    }

    private fun luminance(b: Bitmap): Float {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        var sum = 0L
        var i = 0
        while (i < px.size) { val p = px[i]; sum += (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000; i += 7 }
        return sum / (px.size / 7f) / 255f
    }
}
