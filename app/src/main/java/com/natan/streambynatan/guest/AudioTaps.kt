package com.natan.streambynatan.guest

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Process
import org.webrtc.VideoFrame

/**
 * Menangkap suara yang DIPUTAR di HP (Android 10+), bukan suara mikrofon.
 * - [ownAppOnly] = false: suara aplikasi lain (misalnya video YouTube saat berbagi layar), suara aplikasi ini sendiri dikecualikan.
 * - [ownAppOnly] = true: hanya suara aplikasi ini (misalnya suara host yang diterima tamu).
 * Suara pembaca layar (TalkBack) TIDAK PERNAH ikut, karena Android tidak mengizinkan suara aksesibilitas direkam.
 */
class PlaybackTap(projection: MediaProjection, private val ownAppOnly: Boolean, val rate: Int = 48000) {
    private val ring = ShortArray(rate * 2)
    private var written = 0L
    private var readPos = 0L
    @Volatile private var running = true
    private var rec: AudioRecord? = null
    private var thread: Thread? = null
    val ok: Boolean get() = rec != null

    init {
        if (Build.VERSION.SDK_INT >= 29) runCatching { start(projection) }
    }

    @SuppressLint("MissingPermission", "NewApi")
    private fun start(projection: MediaProjection) {
        val b = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
        if (ownAppOnly) b.addMatchingUid(Process.myUid()) else b.excludeUid(Process.myUid())
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val r = AudioRecord.Builder()
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
            .setBufferSizeInBytes(maxOf(min * 2, rate / 5))
            .setAudioPlaybackCaptureConfig(b.build())
            .build()
        r.startRecording()
        rec = r
        thread = Thread({
            val buf = ShortArray(rate / 100)
            while (running) {
                val n = runCatching { r.read(buf, 0, buf.size) }.getOrDefault(-1)
                if (n <= 0) { Thread.sleep(5); continue }
                synchronized(ring) {
                    for (i in 0 until n) ring[((written + i) % ring.size).toInt()] = buf[i]
                    written += n
                    if (written - readPos > ring.size / 2) readPos = written - rate / 20 // terlalu tertinggal: lompat
                }
            }
        }, "PlaybackTap").apply { start() }
    }

    /** Mengambil [n] sampel mono (diisi diam kalau belum ada suara). */
    fun read(dst: ShortArray, n: Int) {
        synchronized(ring) {
            val avail = (written - readPos).toInt()
            val take = minOf(avail, n)
            for (i in 0 until take) dst[i] = ring[((readPos + i) % ring.size).toInt()]
            for (i in take until n) dst[i] = 0
            readPos += take
        }
    }

    fun stop() {
        running = false
        runCatching { thread?.join(300) }
        runCatching { rec?.stop() }
        runCatching { rec?.release() }
        rec = null
    }
}

/** Antrean suara mikrofon (mono) dari WebRTC, dipakai untuk siaran tamu ke channel-nya sendiri. */
class PcmQueue(private val capacity: Int = 48000) {
    private val ring = ShortArray(capacity)
    private var written = 0L
    private var readPos = 0L
    fun push(src: ShortArray, n: Int) {
        synchronized(ring) {
            for (i in 0 until n) ring[((written + i) % capacity).toInt()] = src[i]
            written += n
            if (written - readPos > capacity / 2) readPos = written - capacity / 10
        }
    }
    fun read(dst: ShortArray, n: Int) {
        synchronized(ring) {
            val take = minOf((written - readPos).toInt(), n)
            for (i in 0 until take) dst[i] = ring[((readPos + i) % capacity).toInt()]
            for (i in take until n) dst[i] = 0
            readPos += take
        }
    }
    fun clear() { synchronized(ring) { readPos = written } }
}

/** Mengubah gambar video WebRTC (I420) jadi Bitmap. [maxW] membatasi lebar supaya ringan. */
fun videoFrameToBitmap(frame: VideoFrame, maxW: Int = 720): Bitmap? = runCatching {
    val i420 = frame.buffer.toI420() ?: return null
    try {
        var step = 1
        while (i420.width / step > maxW) step++
        val w = i420.width / step; val h = i420.height / step
        val px = IntArray(w * h)
        val y = i420.dataY; val u = i420.dataU; val v = i420.dataV
        for (row in 0 until h) {
            val sy = row * step
            for (col in 0 until w) {
                val sx = col * step
                val yy = (y.get(sy * i420.strideY + sx).toInt() and 0xFF) - 16
                val uu = (u.get((sy / 2) * i420.strideU + sx / 2).toInt() and 0xFF) - 128
                val vv = (v.get((sy / 2) * i420.strideV + sx / 2).toInt() and 0xFF) - 128
                val c = 1.164f * yy
                val r = (c + 1.596f * vv).toInt().coerceIn(0, 255)
                val g = (c - 0.392f * uu - 0.813f * vv).toInt().coerceIn(0, 255)
                val b = (c + 2.017f * uu).toInt().coerceIn(0, 255)
                px[row * w + col] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        var bmp = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        if (frame.rotation != 0) bmp = Bitmap.createBitmap(bmp, 0, 0, w, h, Matrix().apply { postRotate(frame.rotation.toFloat()) }, true)
        bmp
    } finally { i420.release() }
}.getOrNull()
