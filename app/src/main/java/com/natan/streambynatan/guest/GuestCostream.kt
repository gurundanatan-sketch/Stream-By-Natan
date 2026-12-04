package com.natan.streambynatan.guest

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.projection.MediaProjection
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.SecureStore
import com.natan.streambynatan.data.extraTargets
import com.natan.streambynatan.live.CanvasVideoSource
import com.pedro.common.ConnectChecker
import com.pedro.common.TimeUtils
import com.pedro.encoder.Frame
import com.pedro.encoder.input.audio.GetMicrophoneData
import com.pedro.encoder.input.sources.audio.AudioSource
import com.pedro.library.multiple.MultiStream
import com.pedro.library.multiple.MultiType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.max

/**
 * TAMU ikut menyiarkan acara ke channel-nya SENDIRI (YouTube, TikTok, Facebook, server lain),
 * memakai internet & stream key milik tamu (beban internet ditanggung masing-masing).
 * Gambar: tamu dan host berdampingan sama besar (susunan dibuat di HP tamu).
 * Suara: mikrofon tamu + suara host yang diterima tamu.
 * Efek grafis host (teks, kartu, logo) tidak ikut, karena susunannya dibuat di HP tamu.
 */
class GuestCostream(private val context: Context) {
    private val _state = MutableStateFlow("")
    val state: StateFlow<String> = _state
    @Volatile var running = false; private set

    /** Gambar terbaru: tamu sendiri & host. */
    @Volatile var myFrame: Bitmap? = null
    @Volatile var hostFrame: Bitmap? = null
    @Volatile var myName = "Tamu"
    @Volatile var hostName = "Host"
    val micQueue = PcmQueue()

    private var stream: MultiStream? = null
    private var canvas: CanvasVideoSource? = null
    private var tap: PlaybackTap? = null
    private var composer: Thread? = null
    private val targets = ArrayList<Pair<String, String>>() // nama -> url

    private inner class Checker(val label: String) : ConnectChecker {
        override fun onConnectionStarted(url: String) { _state.value = "$label: menyambung…" }
        override fun onConnectionSuccess() { _state.value = "$label: tersiar di channelmu" }
        override fun onConnectionFailed(reason: String) { _state.value = "$label gagal: $reason" }
        override fun onNewBitrate(bitrate: Long) {}
        override fun onDisconnect() { if (running) _state.value = "$label terputus" }
        override fun onAuthError() { _state.value = "$label: stream key salah" }
        override fun onAuthSuccess() {}
    }

    /** Daftar platform milikku yang akan dipakai (dari pengaturan aplikasi tamu sendiri). */
    fun plannedTargets(): List<Pair<String, String>> {
        val s = Graph.settings.current
        val list = ArrayList<Pair<String, String>>()
        fun join(server: String, key: String) = server.trimEnd('/') + "/" + key.trim()
        val yt = Graph.secure.get(SecureStore.YOUTUBE_KEY)
        if (s.enableYouTube && yt.isNotBlank()) list += "YouTube" to join(s.youtubeServer, yt)
        val tt = Graph.secure.get(SecureStore.TIKTOK_KEY)
        if (s.enableTikTok && tt.isNotBlank() && s.tiktokServer.isNotBlank()) list += "TikTok" to join(s.tiktokServer, tt)
        s.extraTargets().filter { it.enabled }.forEach { p ->
            val k = Graph.secure.get(p.keyName)
            if (p.server.isNotBlank() && k.isNotBlank()) list += p.name to join(p.server, k)
        }
        return list
    }

    /** Mulai menyiarkan. [projection] dipakai untuk menangkap suara host (Android 10+). */
    fun start(projection: MediaProjection?): String? {
        if (running) return null
        val list = plannedTargets()
        if (list.isEmpty()) return "Belum ada stream key di aplikasimu. Isi dulu di Pengaturan, Stream key & server."
        targets.clear(); targets += list
        val cv = CanvasVideoSource()
        val audio = CostreamAudio()
        tap = projection?.let { PlaybackTap(it, ownAppOnly = true) }
        audio.tap = tap
        val checkers = list.map { Checker(it.first) }.toTypedArray<ConnectChecker>()
        val st = MultiStream(context, checkers, null, null, null, cv, audio)
        val okV = st.prepareVideo(1280, 720, 2_500_000, 24, 2, 90)
        val okA = st.prepareAudio(44100, true, 128_000, false, false)
        if (!okV || !okA) return "HP ini belum bisa menyiarkan bersamaan. Coba tutup aplikasi lain."
        stream = st; canvas = cv
        running = true
        composer = Thread({
            val out = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
            val out2 = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
            var flip = false
            while (running) {
                val target = if (flip) out else out2
                flip = !flip
                runCatching { compose(target) }
                cv.submit(target)
                Thread.sleep(66)
            }
        }, "CostreamComposer").apply { start() }
        list.forEachIndexed { i, (_, url) -> runCatching { st.startStream(MultiType.RTMP, i, url) } }
        _state.value = "Menyiarkan ke: " + list.joinToString(", ") { it.first } + if (tap?.ok != true) ". Suara host tidak ikut (butuh Android 10 ke atas dan izin rekam layar)." else ""
        return null
    }

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD; textSize = 34f }

    /** Tamu dan host sama besar (atas-bawah). */
    private fun compose(out: Bitmap) {
        val c = Canvas(out)
        c.drawColor(0xFF070A14.toInt())
        val w = out.width.toFloat(); val h = out.height.toFloat()
        drawTile(c, hostFrame, hostName, RectF(0f, 0f, w, h / 2 - 3))
        drawTile(c, myFrame, myName, RectF(0f, h / 2 + 3, w, h))
    }

    private fun drawTile(c: Canvas, b: Bitmap?, name: String, r: RectF) {
        c.save(); c.clipRect(r)
        if (b != null && !b.isRecycled) {
            val s = max(r.width() / b.width, r.height() / b.height)
            val dw = b.width * s; val dh = b.height * s
            c.drawBitmap(b, null, RectF(r.centerX() - dw / 2, r.centerY() - dh / 2, r.centerX() + dw / 2, r.centerY() + dh / 2), paint)
        } else {
            paint.color = 0xFF151C36.toInt(); c.drawRect(r, paint)
        }
        val tw = label.measureText(name)
        paint.color = 0xAA000000.toInt()
        c.drawRoundRect(RectF(r.left + 14, r.bottom - 70, r.left + 44 + tw, r.bottom - 14), 14f, 14f, paint)
        c.drawText(name, r.left + 29, r.bottom - 30, label)
        c.restore()
    }

    fun stop() {
        if (!running) return
        running = false
        val st = stream
        targets.indices.forEach { i -> runCatching { st?.stopStream(MultiType.RTMP, i) } }
        runCatching { composer?.join(300) }
        runCatching { st?.release() }
        tap?.stop(); tap = null
        stream = null; canvas = null
        micQueue.clear()
        _state.value = "Siaran ke channelmu dihentikan."
    }

    /** Sumber suara: mikrofon tamu (dari WebRTC) + suara host (tangkapan suara aplikasi ini). */
    private inner class CostreamAudio : AudioSource() {
        @Volatile var tap: PlaybackTap? = null
        @Volatile private var on = false
        private var thread: Thread? = null

        override fun create(sampleRate: Int, isStereo: Boolean, echoCanceler: Boolean, noiseSuppressor: Boolean): Boolean = true

        override fun start(getMicrophoneData: GetMicrophoneData) {
            this.getMicrophoneData = getMicrophoneData
            on = true
            thread = Thread({
                val inN = 480 // 10 ms pada 48 kHz
                val mic = ShortArray(inN); val host = ShortArray(inN)
                val outFrames = sampleRate / 100
                val stereo = isStereo
                var next = System.nanoTime()
                while (on) {
                    micQueue.read(mic, inN)
                    tap?.read(host, inN) ?: java.util.Arrays.fill(host, 0.toShort())
                    val bytes = ByteArray(outFrames * (if (stereo) 4 else 2))
                    var o = 0
                    for (i in 0 until outFrames) {
                        val pos = i * (inN - 1).toFloat() / (outFrames - 1).coerceAtLeast(1)
                        val i0 = pos.toInt(); val f = pos - i0; val i1 = (i0 + 1).coerceAtMost(inN - 1)
                        val m = mic[i0] + (mic[i1] - mic[i0]) * f
                        val hst = host[i0] + (host[i1] - host[i0]) * f
                        val v = (m + hst).toInt().coerceIn(-32768, 32767)
                        val lo = (v and 0xFF).toByte(); val hi = ((v shr 8) and 0xFF).toByte()
                        bytes[o++] = lo; bytes[o++] = hi
                        if (stereo) { bytes[o++] = lo; bytes[o++] = hi }
                    }
                    runCatching { getMicrophoneData.inputPCMData(Frame(bytes, 0, bytes.size, TimeUtils.getCurrentTimeMicro())) }
                    next += 10_000_000L
                    val sleep = (next - System.nanoTime()) / 1_000_000L
                    if (sleep > 0) Thread.sleep(sleep) else if (sleep < -200) next = System.nanoTime()
                }
            }, "CostreamAudio").apply { start() }
        }

        override fun stop() { on = false; runCatching { thread?.join(300) }; thread = null }
        override fun isRunning(): Boolean = on
        override fun release() {}
    }
}
