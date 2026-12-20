package com.natan.streambynatan.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.view.Surface
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource
import kotlin.math.max

/**
 * Sumber video yang digambar sendiri: dipakai untuk
 * - pengganti latar belakang (tubuhmu tetap terlihat, latar diganti),
 * - mode suara saja (gambar pilihanmu),
 * - kamera tambahan dari HP lain / tamu lewat link browser.
 * Gambar dikirim lewat [submit], lalu digambar ke video dengan fps yang sama.
 */
class CanvasVideoSource(private val placeholder: Bitmap? = null) : VideoSource() {
    private var surface: Surface? = null
    @Volatile private var frame: Bitmap? = null
    @Volatile private var running = false
    private var thread: Thread? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    var outW = 0; private set
    var outH = 0; private set

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = true

    override fun start(surfaceTexture: SurfaceTexture) {
        this.surfaceTexture = surfaceTexture
        val rotate = rotation == 90 || rotation == 270
        outW = if (rotate) height else width
        outH = if (rotate) width else height
        surfaceTexture.setDefaultBufferSize(outW, outH)
        surface = Surface(surfaceTexture)
        running = true
        thread = Thread({
            val delay = 1000L / max(1, fps)
            // Digambar dengan GPU (hardware canvas): jauh lebih ringan daripada menggambar di CPU.
            // Kalau HP tidak mendukung, otomatis kembali ke cara lama.
            // Canvas GPU (lockHardwareCanvas) bisa menutup aplikasi lewat crash native "drawRenderNode called on a context with no surface"
            // kalau permukaan dilepas pustaka siaran tepat saat menggambar. Canvas biasa hanya melempar error biasa yang bisa ditangkap.
            var hardware = false
            var lastDrawn: Bitmap? = null
            var lastDrawAt = 0L
            while (running) {
                val start = System.currentTimeMillis()
                val b = frame ?: placeholder
                // gambar yang sama tidak perlu digambar ulang terus; cukup disegarkan tiap 200 ms supaya video tetap mengalir
                if (b !== lastDrawn || start - lastDrawAt >= 200) runCatching {
                    val s = surface ?: return@runCatching
                    // permukaan sudah dilepas pustaka siaran: jangan digambar (menggambar ke sana membuat aplikasi tertutup)
                    if (surfaceTexture?.isReleased != false || !s.isValid) return@runCatching
                    val c: Canvas = if (hardware) runCatching { s.lockHardwareCanvas() }.getOrElse { hardware = false; s.lockCanvas(null) } else s.lockCanvas(null)
                    try { drawFrame(c, b) } finally { s.unlockCanvasAndPost(c) }
                    lastDrawn = b; lastDrawAt = start
                }
                val spent = System.currentTimeMillis() - start
                if (spent < delay) Thread.sleep(delay - spent)
            }
        }, "CanvasVideoSource").apply { priority = Thread.MAX_PRIORITY - 1; start() }
    }

    private val dst = RectF()

    private fun drawFrame(c: Canvas, b: Bitmap?) {
        c.drawColor(Color.BLACK)
        if (b == null || b.isRecycled) return
        // isi penuh (crop tengah) supaya tidak ada garis hitam
        val s = max(outW / b.width.toFloat(), outH / b.height.toFloat())
        val dw = b.width * s; val dh = b.height * s
        dst.set((outW - dw) / 2, (outH - dh) / 2, (outW + dw) / 2, (outH + dh) / 2)
        c.drawBitmap(b, null, dst, paint)
    }

    fun submit(bitmap: Bitmap) { frame = bitmap }

    override fun stop() {
        running = false
        // tunggu gambar terakhir selesai sebelum permukaannya dilepas
        thread?.join(2000)
        thread = null
        surface?.release()
        surface = null
    }

    override fun release() {}
    override fun isRunning(): Boolean = running

    override fun getOrientationConfig(): OrientationConfig {
        val isPortrait = (rotation == 90 || rotation == 270) != (height > width)
        return OrientationConfig(cameraOrientation = 0, isPortrait = isPortrait, forced = OrientationForced.NONE)
    }
}
