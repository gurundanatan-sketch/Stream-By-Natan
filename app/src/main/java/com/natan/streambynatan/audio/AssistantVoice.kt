package com.natan.streambynatan.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.natan.streambynatan.core.Graph

/**
 * Pemutar suara asisten "Hallo Natara".
 * - PRIBADI (bawaan): hanya ke headset host. Tidak lewat pencampur siaran, dan diberi tanda
 *   "tidak boleh direkam aplikasi lain", jadi tidak ikut terekam walau suara berbagi layar ditangkap.
 * - TEMBUS: dicampur ke suara siaran supaya penonton ikut mendengar.
 */
class AssistantVoice(private val mixer: PcmMixer) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var track: AudioTrack? = null
    @Volatile private var token = 0
    @Volatile var speaking = false; private set
    private var publicEnd: Runnable? = null

    fun play(pcm: ShortArray, rate: Int, toViewers: Boolean, gain: Float = 1f, onDone: () -> Unit = {}) {
        stop()
        val my = ++token
        speaking = true
        if (toViewers && mixer.active) {
            val out = resample(pcm, rate, mixer.sampleRate, mixer.channels)
            mixer.queueSpeech(out, gain)
            val ms = pcm.size * 1000L / rate + 200
            val r = Runnable { if (my == token) { speaking = false; onDone() } }
            publicEnd = r; main.postDelayed(r, ms)
            return
        }
        Thread {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .apply { if (Build.VERSION.SDK_INT >= 29) setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE) }
                .build()
            val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val t = runCatching {
                AudioTrack.Builder().setAudioAttributes(attrs)
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(maxOf(min, rate)).setTransferMode(AudioTrack.MODE_STREAM).build()
            }.getOrNull()
            if (t == null) { main.post { if (my == token) { speaking = false; onDone() } }; return@Thread }
            track = t
            runCatching {
                t.setVolume(Graph.settings.current.tts.volume.coerceIn(0.1f, 1f))
                t.play()
                var i = 0
                val chunk = rate / 10
                while (i < pcm.size && my == token) {
                    val n = minOf(chunk, pcm.size - i)
                    t.write(pcm, i, n); i += n
                }
                if (my == token) Thread.sleep(250)
            }
            runCatching { t.stop() }; runCatching { t.release() }
            if (track === t) track = null
            main.post { if (my == token) { speaking = false; onDone() } }
        }.apply { name = "natara-voice"; isDaemon = true }.start()
    }

    /** Berhenti bicara sekarang (dipotong). */
    fun stop() {
        token++
        val wasPublic = publicEnd != null && speaking
        publicEnd?.let { main.removeCallbacks(it) }; publicEnd = null
        track?.let { runCatching { it.pause(); it.flush() } }
        if (wasPublic) runCatching { mixer.clearSpeech() }
        speaking = false
    }

    companion object {
        /** Mengubah PCM mono [from] Hz menjadi [to] Hz dengan [channels] saluran. */
        fun resample(src: ShortArray, from: Int, to: Int, channels: Int): ShortArray {
            if (src.isEmpty()) return src
            val outFrames = (src.size.toLong() * to / from).toInt()
            val out = ShortArray(outFrames * channels)
            val step = from.toDouble() / to
            for (f in 0 until outFrames) {
                val pos = f * step
                val i = pos.toInt()
                val frac = pos - i
                val a = src[minOf(i, src.size - 1)].toInt()
                val b = src[minOf(i + 1, src.size - 1)].toInt()
                val v = (a + (b - a) * frac).toInt().toShort()
                for (c in 0 until channels) out[f * channels + c] = v
            }
            return out
        }
    }
}
