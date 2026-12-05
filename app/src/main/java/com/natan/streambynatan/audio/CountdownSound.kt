package com.natan.streambynatan.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.CountdownVoice
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * SUARA HITUNG MUNDUR 10 → 1 dari rekaman suara sendiri (atau suara teman), plus efek dentuman & desir.
 * - Rekam sekali: ucapkan "sepuluh … sembilan … … satu" dengan jeda sebentar di antara angka.
 * - Aplikasi memotong otomatis jadi 10 bagian berdasarkan jeda hening.
 * - Bisa juga mengambil file suara (misalnya pesan suara WhatsApp dari teman).
 * - Banyak suara bisa disimpan; yang dipakai: suara pilihan atau acak.
 */
object CountdownSound {
    private const val RATE = 44100

    private fun dir(context: Context) = File(context.filesDir, "countdown").apply { mkdirs() }
    fun fileFor(context: Context, id: String) = File(dir(context), "$id.pcm")

    // ------------------------------------------------------------------ merekam
    @Volatile private var recording = false
    private var recThread: Thread? = null
    private var recBuffer = java.io.ByteArrayOutputStream()

    val isRecording get() = recording

    @SuppressLint("MissingPermission")
    fun startRecording(): Boolean {
        if (recording) return true
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = runCatching { AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 4) }.getOrNull() ?: return false
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return false }
        recBuffer = java.io.ByteArrayOutputStream()
        recording = true
        recThread = Thread({
            val buf = ByteArray(min)
            runCatching { rec.startRecording() }
            while (recording) {
                val n = rec.read(buf, 0, buf.size)
                if (n > 0) recBuffer.write(buf, 0, n)
                if (recBuffer.size() > RATE * 2 * 40) break // maks. 40 detik
            }
            runCatching { rec.stop() }; rec.release()
            recording = false
        }, "CountdownRec").apply { start() }
        return true
    }

    /** Menghentikan rekaman lalu menyimpannya. Mengembalikan pesan untuk dibacakan. */
    fun stopRecording(context: Context, name: String): Pair<CountdownVoice?, String> {
        recording = false
        runCatching { recThread?.join(1500) }
        val bytes = recBuffer.toByteArray()
        val pcm = ShortArray(bytes.size / 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm)
        return save(context, name, pcm)
    }

    /** Mengambil suara dari file (mp3, m4a, ogg, opus, wav). */
    fun importFile(context: Context, uri: Uri, name: String): Pair<CountdownVoice?, String> {
        val pcm = runCatching { AudioDecoder.decode(context, AudioDecoder.Src.UriSrc(uri), RATE, 1, maxSeconds = 60) }.getOrNull()
            ?: return null to "File suara tidak bisa dibaca."
        return save(context, name, pcm)
    }

    private fun save(context: Context, name: String, pcm: ShortArray): Pair<CountdownVoice?, String> {
        if (pcm.size < RATE) return null to "Rekaman terlalu pendek."
        val parts = split(pcm)
        val id = "cv_" + System.currentTimeMillis()
        val f = fileFor(context, id)
        val bb = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        bb.asShortBuffer().put(pcm)
        f.writeBytes(bb.array())
        val v = CountdownVoice(id, name.ifBlank { "Suara ${Graph.settings.current.countdownVoices.size + 1}" }, f.absolutePath)
        val msg = if (parts.size == 10) "Berhasil. Terdengar 10 hitungan, sudah dipotong rapi."
        else "Tersimpan, tetapi terdengar ${parts.size} bagian, bukan 10. Coba rekam ulang dengan jeda lebih jelas di antara angka. Untuk sementara aplikasi membaginya rata."
        return v to msg
    }

    // ------------------------------------------------------------------ memotong 10 angka
    /** Memotong rekaman berdasarkan jeda hening. Hasil: daftar (awal, akhir) dalam sampel. */
    fun split(pcm: ShortArray): List<IntRange> {
        val frame = RATE / 50 // 20 ms
        val n = pcm.size / frame
        if (n < 5) return emptyList()
        val rms = FloatArray(n) { i ->
            var s = 0.0
            for (k in i * frame until (i + 1) * frame) { val v = pcm[k] / 32768.0; s += v * v }
            sqrt(s / frame).toFloat()
        }
        val sorted = rms.sorted()
        val noise = sorted[(n * 0.1f).toInt()]
        val peak = sorted[(n * 0.98f).toInt().coerceAtMost(n - 1)]
        val thr = noise + (peak - noise) * 0.12f
        // cari bagian bersuara
        val regions = ArrayList<IntArray>()
        var start = -1; var quiet = 0
        for (i in 0 until n) {
            if (rms[i] > thr) { if (start < 0) start = i; quiet = 0 }
            else if (start >= 0) { quiet++; if (quiet >= 9) { regions += intArrayOf(start, i - quiet); start = -1; quiet = 0 } }
        }
        if (start >= 0) regions += intArrayOf(start, n - 1)
        // buang potongan sangat pendek (bunyi klik)
        regions.removeAll { it[1] - it[0] < 4 }
        // terlalu banyak: gabungkan yang jedanya paling pendek
        while (regions.size > 10) {
            var best = 0; var gap = Int.MAX_VALUE
            for (i in 0 until regions.size - 1) { val g = regions[i + 1][0] - regions[i][1]; if (g < gap) { gap = g; best = i } }
            regions[best] = intArrayOf(regions[best][0], regions[best + 1][1]); regions.removeAt(best + 1)
        }
        val pad = 3
        return regions.map { r -> ((r[0] - pad).coerceAtLeast(0) * frame) until ((r[1] + pad).coerceAtMost(n - 1) * frame) }
    }

    private fun load(path: String): ShortArray? = runCatching {
        val bytes = File(path).readBytes()
        val s = ShortArray(bytes.size / 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s); s
    }.getOrNull()

    /** 10 potongan suara (stereo) untuk angka 10 … 1, atau null bila belum ada rekaman. */
    fun segments(voice: CountdownVoice): List<ShortArray>? {
        val pcm = load(voice.path) ?: return null
        var parts = split(pcm)
        if (parts.size != 10) {
            // bagi rata bila pemotongan otomatis tidak pas
            val len = pcm.size / 10
            parts = (0 until 10).map { (it * len) until ((it + 1) * len) }
        }
        return parts.map { r -> stereo(pcm.copyOfRange(r.first, r.last + 1), fade = true) }
    }

    fun pickVoice(): CountdownVoice? {
        val s = Graph.settings.current
        if (s.countdownVoiceId.isBlank()) return null
        val list = s.countdownVoices.filter { File(it.path).exists() }
        if (list.isEmpty()) return null
        return list.firstOrNull { it.id == s.countdownVoiceId } ?: list.random()
    }

    private fun stereo(mono: ShortArray, fade: Boolean = false): ShortArray {
        val out = ShortArray(mono.size * 2)
        val f = if (fade) (RATE / 100).coerceAtMost(mono.size / 4) else 0
        for (i in mono.indices) {
            var g = 1f
            if (f > 0) { if (i < f) g = i / f.toFloat(); if (mono.size - i < f) g = (mono.size - i) / f.toFloat() }
            val v = (mono[i] * g).toInt().toShort()
            out[i * 2] = v; out[i * 2 + 1] = v
        }
        return out
    }

    // ------------------------------------------------------------------ efek suara buatan
    /** Dentuman sinematik: nada rendah yang turun + hentakan, [big] = dentuman terakhir yang lebih panjang. */
    fun boom(big: Boolean = false): ShortArray {
        val len = (RATE * if (big) 2.2f else 0.9f).toInt()
        val mono = ShortArray(len)
        val rnd = Random(3)
        var phase = 0.0; var lp = 0.0
        for (i in 0 until len) {
            val t = i / RATE.toDouble()
            val f = 35 + 75 * exp(-t * 7)
            phase += 2 * PI * f / RATE
            val env = exp(-t * (if (big) 1.6 else 4.5))
            lp += (rnd.nextDouble(-1.0, 1.0) - lp) * 0.08
            val click = if (t < 0.03) rnd.nextDouble(-1.0, 1.0) * (1 - t / 0.03) * 0.5 else 0.0
            val v = (sin(phase) * 0.85 + lp * 0.6 * exp(-t * 9) + click) * env
            mono[i] = (v * 30000).toInt().coerceIn(-32767, 32767).toShort()
        }
        return stereo(mono)
    }

    /** Desir angin yang membesar lalu hilang (sebelum masuk ke siaran). */
    fun whoosh(seconds: Float = 1.2f): ShortArray {
        val len = (RATE * seconds).toInt()
        val mono = ShortArray(len)
        val rnd = Random(9)
        var lp = 0.0; var bp = 0.0
        for (i in 0 until len) {
            val x = i / len.toDouble()
            val cutoff = 0.02 + 0.25 * x
            val noise = rnd.nextDouble(-1.0, 1.0)
            lp += (noise - lp) * cutoff
            bp += (lp - bp) * 0.5
            val env = if (x < 0.75) (x / 0.75) * (x / 0.75) else (1 - x) / 0.25
            mono[i] = ((lp - bp * 0.3) * env * 26000).toInt().coerceIn(-32767, 32767).toShort()
        }
        return stereo(mono)
    }

    /** Detak halus (dipakai bila belum ada rekaman suara). */
    private fun tick(): ShortArray {
        val len = RATE / 8
        val mono = ShortArray(len) { i -> val t = i / RATE.toDouble(); (sin(2 * PI * 1200 * t) * exp(-t * 40) * 14000).toInt().toShort() }
        return stereo(mono)
    }

    // ------------------------------------------------------------------ memutar
    @Volatile private var playId = 0

    /**
     * Memutar hitung mundur 10 detik ke siaran. Angka pertama dimulai sekarang.
     * Volume mengikuti pengaturan efek suara.
     */
    fun play(voice: CountdownVoice? = pickVoice(), withBooms: Boolean = true) {
        val my = ++playId
        Thread({
            val mixer = Graph.mixer
            val gain = runCatching { com.natan.streambynatan.features.Volumes.percent(Graph.settings.current, "sfx") / 100f }.getOrDefault(1f)
            val segs = voice?.let { segments(it) }
            val b = boom(); val big = boom(true); val w = whoosh(); val tk = tick()
            val t0 = System.currentTimeMillis()
            for (k in 0 until 10) {
                val due = t0 + k * 1000L
                val wait = due - System.currentTimeMillis()
                if (wait > 0) Thread.sleep(wait)
                if (my != playId) return@Thread
                if (withBooms) mixer.playEffect(b, gain * (0.45f + k * 0.04f))
                if (segs != null) mixer.playEffect(segs[k], gain * 1.4f) else mixer.playEffect(tk, gain)
                if (k == 8) mixer.playEffect(w, gain * 0.8f)
            }
            Thread.sleep((t0 + 10_000L - System.currentTimeMillis()).coerceAtLeast(0))
            if (my == playId && withBooms) mixer.playEffect(big, gain)
        }, "CountdownPlay").start()
    }

    fun stop() { playId++ }

    /** Bunyi untuk transisi berefek. */
    fun stingerSound() {
        val gain = runCatching { com.natan.streambynatan.features.Volumes.percent(Graph.settings.current, "sfx") / 100f }.getOrDefault(1f)
        Thread({ Graph.mixer.playEffect(whoosh(0.9f), gain * 0.7f) }, "StingerSnd").start()
    }

    /** Pratinjau di HP (lewat pemutar, tidak ke siaran). */
    fun preview(voice: CountdownVoice) {
        Thread({
            val segs = segments(voice) ?: return@Thread
            val gap = RATE / 2 * 2 // setengah detik hening (stereo)
            val arr = ShortArray(segs.sumOf { it.size + gap })
            var o = 0
            segs.forEach { s -> s.copyInto(arr, o); o += s.size + gap }
            val track = android.media.AudioTrack.Builder()
                .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(arr.size * 2).setTransferMode(android.media.AudioTrack.MODE_STATIC).build()
            track.write(arr, 0, arr.size); track.play()
            Thread.sleep(arr.size / 2 * 1000L / RATE + 300)
            track.release()
        }, "CountdownPreview").start()
    }

    fun delete(context: Context, voice: CountdownVoice) { runCatching { File(voice.path).delete() } }

    @Suppress("unused") private fun peak(a: ShortArray) = a.maxOfOrNull { abs(it.toInt()) } ?: 0
}
