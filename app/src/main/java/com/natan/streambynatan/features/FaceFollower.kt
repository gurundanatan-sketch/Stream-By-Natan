package com.natan.streambynatan.features

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Kamera ikut wajah (seperti "Center Stage"): gambar host digeser & diperbesar halus
 * supaya wajah selalu di tengah, walaupun HP diam di tripod. Semua di HP, tanpa internet.
 * Wajah dicari ±3 kali per detik di gambar kecil; pergerakan bingkai dibuat lembut supaya tidak goyang.
 */
class FaceFollower(private val zoom: Float = 1.35f) {
    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).setMinFaceSize(0.08f).build()
    )
    private val busy = AtomicBoolean(false)
    private var lastDetect = 0L
    // titik tengah wajah yang dituju & posisi bingkai saat ini (0..1)
    @Volatile private var targetX = 0.5f
    @Volatile private var targetY = 0.42f
    @Volatile private var targetZoom = 1f
    private var curX = 0.5f; private var curY = 0.45f; private var curZoom = 1f
    private var lostAt = 0L
    private val buffers = arrayOfNulls<Bitmap>(2)
    private var idx = 0
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    fun process(src: Bitmap): Bitmap {
        val now = System.currentTimeMillis()
        if (now - lastDetect > 330 && busy.compareAndSet(false, true)) {
            lastDetect = now
            val scale = 320f / src.width
            val small = Bitmap.createScaledBitmap(src, 320, (src.height * scale).toInt().coerceAtLeast(2), true)
            detector.process(InputImage.fromBitmap(small, 0))
                .addOnSuccessListener { faces ->
                    val f = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                    if (f != null) {
                        val b = f.boundingBox
                        targetX = (b.exactCenterX() / small.width).coerceIn(0f, 1f)
                        // sedikit di atas tengah supaya ada ruang untuk bahu
                        targetY = ((b.exactCenterY() + b.height() * 0.35f) / small.height).coerceIn(0f, 1f)
                        targetZoom = zoom
                        lostAt = 0L
                    } else {
                        if (lostAt == 0L) lostAt = System.currentTimeMillis()
                        // wajah hilang lebih dari 2 detik: kembali ke gambar utuh
                        if (System.currentTimeMillis() - lostAt > 2000) { targetX = 0.5f; targetY = 0.5f; targetZoom = 1f }
                    }
                }
                .addOnCompleteListener { busy.set(false); small.recycle() }
        }
        // gerakan lembut menuju sasaran
        curX += (targetX - curX) * 0.08f
        curY += (targetY - curY) * 0.08f
        curZoom += (targetZoom - curZoom) * 0.05f
        if (curZoom < 1.02f) return src
        val w = src.width; val h = src.height
        val cw = w / curZoom; val ch = h / curZoom
        val left = (curX * w - cw / 2).coerceIn(0f, w - cw)
        val top = (curY * h - ch / 2).coerceIn(0f, h - ch)
        idx = 1 - idx
        val out = buffers[idx]?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { buffers[idx] = it }
        Canvas(out).drawBitmap(src, Rect(left.toInt(), top.toInt(), (left + cw).toInt(), (top + ch).toInt()), RectF(0f, 0f, w.toFloat(), h.toFloat()), paint)
        return out
    }
}
