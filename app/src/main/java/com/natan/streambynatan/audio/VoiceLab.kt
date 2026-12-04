package com.natan.streambynatan.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pengubah suara jenis FORMANT (TD-PSOLA sederhana, langsung di HP, tanpa internet).
 * Nada (pitch) dan warna suara (formant) diubah terpisah, jadi hasilnya terdengar seperti orang lain,
 * bukan sekadar suara yang dipercepat/diperlambat.
 *
 * Cara kerja singkat:
 * - Periode nada suara dideteksi terus-menerus (autokorelasi pada sinyal yang diperkecil).
 * - Potongan suara sepanjang 2 periode diambil tepat mengikuti periode itu (supaya tetap selaras).
 * - Tiap potongan "dipadatkan/direnggangkan" (mengubah formant) lalu ditempel ulang dengan jarak baru (mengubah nada).
 */
class FormantShifter(private val sampleRate: Int) {
    private val n = 1 shl 15
    private val mask = n - 1
    private val inBuf = FloatArray(n)
    private val outBuf = FloatArray(n)
    private var inPos = 0L
    private var outPos = 0L
    private var synMark = 0.0
    private var anaMark = 0.0
    private var period = sampleRate / 100.0
    private var sinceDetect = 0
    private var vibPhase = 0.0
    private var primed = false

    // deteksi nada di 1/4 laju sampel
    private val dsWin = 384
    private val minLag = sampleRate / 4 / 420
    private val maxLag = sampleRate / 4 / 60
    private val ds = FloatArray(dsWin + maxLag + 4)

    data class Voice(val pitch: Float, val formant: Float, val vibrato: Float = 0f, val vibratoHz: Float = 5f, val darken: Float = 0f)

    companion object {
        /** Pilihan suara formant. */
        val voices = mapOf(
            "female" to Voice(1.42f, 1.17f),
            "male" to Voice(0.72f, 0.86f),
            "child" to Voice(1.6f, 1.28f),
            "grandpa" to Voice(0.84f, 0.92f, vibrato = 0.025f, vibratoHz = 5.5f, darken = 0.35f),
            "grandma" to Voice(1.2f, 1.07f, vibrato = 0.035f, vibratoHz = 6f, darken = 0.25f),
            "father" to Voice(0.84f, 0.93f),
            "mother" to Voice(1.28f, 1.1f),
        )
    }

    private var lowpass = 0f

    /** Memproses [count] sampel mono di [s] (dari indeks [offset], melompat [stride]). */
    fun process(s: ShortArray, count: Int, stride: Int, v: Voice) {
        var i = 0
        while (i < count) {
            push(s[i].toFloat())
            var y = pull(v)
            if (v.darken > 0f) { lowpass += (y - lowpass) * (1f - v.darken); y = lowpass }
            val out = AudioDecoder.clip(y)
            for (c in 0 until stride) if (i + c < count) s[i + c] = out
            i += stride
        }
    }

    private fun push(x: Float) {
        inBuf[(inPos and mask.toLong()).toInt()] = x
        inPos++
        if (++sinceDetect >= 256) { sinceDetect = 0; detect() }
    }

    private fun sampleAt(pos: Double): Float {
        val p0 = kotlin.math.floor(pos).toLong()
        if (p0 < 0 || p0 + 1 >= inPos || inPos - p0 >= n - 2) return 0f
        val f = (pos - p0).toFloat()
        val a = inBuf[(p0 and mask.toLong()).toInt()]
        val b = inBuf[((p0 + 1) and mask.toLong()).toInt()]
        return a + (b - a) * f
    }

    /** Mengeluarkan satu sampel hasil (dengan jeda sekitar 60-80 ms). */
    private fun pull(v: Voice): Float {
        // buat potongan baru selama inputnya sudah cukup
        var guard = 0
        while (synMark + 2 * period + 8 < inPos && guard++ < 8) {
            while (anaMark + period <= synMark) anaMark += period
            if (anaMark > synMark + period) anaMark = synMark
            val a = if (synMark - anaMark > period / 2) anaMark + period else anaMark
            if (a + period * 1.5 >= inPos) break
            vibPhase += 2 * PI * v.vibratoHz * (period / v.pitch) / sampleRate
            val pitch = v.pitch * (1f + v.vibrato * sin(vibPhase).toFloat())
            addGrain(a, synMark, period, v.formant.toDouble(), pitch.toDouble())
            synMark += period / pitch
        }
        val ready = synMark - 2.0 * period / minOf(1.0, v.formant.toDouble()) - 4
        if (!primed) { if (inPos > sampleRate / 10 && outPos < ready) primed = true else return 0f }
        if (outPos >= ready) return 0f
        val idx = (outPos and mask.toLong()).toInt()
        val y = outBuf[idx]
        outBuf[idx] = 0f
        outPos++
        return y
    }

    private fun addGrain(center: Double, outCenter: Double, t: Double, f: Double, p: Double) {
        val half = (t / f).toInt().coerceAtLeast(8)
        val norm = (f / p).toFloat().coerceIn(0.2f, 2.5f)
        val oc = outCenter.toLong()
        for (k in -half..half) {
            val w = 0.5f * (1f + cos(PI * k / half).toFloat())
            val x = sampleAt(center + k * f)
            val pos = oc + k
            if (pos < outPos) continue
            val idx = (pos and mask.toLong()).toInt()
            outBuf[idx] += x * w * norm
        }
    }

    private fun detect() {
        val need = dsWin + maxLag
        if (inPos < need * 4L + 4) return
        // ambil sinyal terakhir dengan laju 1/4 (rata-rata 4 sampel)
        val start = inPos - need * 4L
        var energy = 0f
        for (j in 0 until need) {
            val b = start + j * 4L
            var acc = 0f
            for (q in 0 until 4) acc += inBuf[((b + q) and mask.toLong()).toInt()]
            ds[j] = acc / 4f
            if (j < dsWin) energy += ds[j] * ds[j]
        }
        if (energy < 2e5f) { period += (sampleRate / 100.0 - period) * 0.2; return }
        var best = -1f; var bestLag = 0
        for (lag in minLag..maxLag) {
            var acc = 0f; var e2 = 0f
            for (j in 0 until dsWin) { acc += ds[j] * ds[j + lag]; e2 += ds[j + lag] * ds[j + lag] }
            val r = acc / sqrt(energy * e2 + 1f)
            if (r > best) { best = r; bestLag = lag }
        }
        val target = if (best > 0.45f) bestLag * 4.0 else sampleRate / 100.0
        period += (target - period) * 0.5
        period = period.coerceIn(sampleRate / 450.0, sampleRate / 55.0)
    }
}

/**
 * Suara studio satu tombol: penyetara nada (EQ), kompresor, dan peredam desis huruf "s".
 * alami = tanpa olahan, radio = penuh & hangat seperti penyiar, podcast = jelas & rapat, panggung = lantang dengan sedikit gema.
 */
class StudioVoice(private val sampleRate: Int, private val channels: Int) {
    private class Biquad {
        var b0 = 1f; var b1 = 0f; var b2 = 0f; var a1 = 0f; var a2 = 0f
        private val z1 = FloatArray(2); private val z2 = FloatArray(2)
        fun run(x: Float, c: Int): Float {
            val y = b0 * x + z1[c]
            z1[c] = b1 * x - a1 * y + z2[c]
            z2[c] = b2 * x - a2 * y
            return y
        }
        fun lowShelf(fs: Int, f0: Double, gainDb: Double) = shelf(fs, f0, gainDb, true)
        fun highShelf(fs: Int, f0: Double, gainDb: Double) = shelf(fs, f0, gainDb, false)
        fun peak(fs: Int, f0: Double, gainDb: Double, q: Double) {
            val a = 10.0.pow(gainDb / 40); val w = 2 * PI * f0 / fs; val al = sin(w) / (2 * q)
            val a0 = 1 + al / a
            b0 = ((1 + al * a) / a0).toFloat(); b1 = (-2 * cos(w) / a0).toFloat(); b2 = ((1 - al * a) / a0).toFloat()
            a1 = (-2 * cos(w) / a0).toFloat(); a2 = ((1 - al / a) / a0).toFloat()
        }
        fun highPass(fs: Int, f0: Double) {
            val w = 2 * PI * f0 / fs; val al = sin(w) / (2 * 0.707); val a0 = 1 + al
            b0 = ((1 + cos(w)) / 2 / a0).toFloat(); b1 = (-(1 + cos(w)) / a0).toFloat(); b2 = b0
            a1 = (-2 * cos(w) / a0).toFloat(); a2 = ((1 - al) / a0).toFloat()
        }
        private fun shelf(fs: Int, f0: Double, gainDb: Double, low: Boolean) {
            val a = 10.0.pow(gainDb / 40); val w = 2 * PI * f0 / fs; val al = sin(w) / 2 * sqrt(2.0)
            val c = cos(w); val sa = 2 * sqrt(a) * al
            if (low) {
                val a0 = (a + 1) + (a - 1) * c + sa
                b0 = (a * ((a + 1) - (a - 1) * c + sa) / a0).toFloat(); b1 = (2 * a * ((a - 1) - (a + 1) * c) / a0).toFloat()
                b2 = (a * ((a + 1) - (a - 1) * c - sa) / a0).toFloat(); a1 = (-2 * ((a - 1) + (a + 1) * c) / a0).toFloat()
                a2 = (((a + 1) + (a - 1) * c - sa) / a0).toFloat()
            } else {
                val a0 = (a + 1) - (a - 1) * c + sa
                b0 = (a * ((a + 1) + (a - 1) * c + sa) / a0).toFloat(); b1 = (-2 * a * ((a - 1) + (a + 1) * c) / a0).toFloat()
                b2 = (a * ((a + 1) + (a - 1) * c - sa) / a0).toFloat(); a1 = (2 * ((a - 1) - (a + 1) * c) / a0).toFloat()
                a2 = (((a + 1) - (a - 1) * c - sa) / a0).toFloat()
            }
        }
    }

    private var preset = ""
    private val hp = Biquad(); private val low = Biquad(); private val mud = Biquad(); private val presence = Biquad(); private val air = Biquad()
    private val sib = Biquad() // pendeteksi desis (6,5 kHz)
    private var env = 0f; private var gain = 1f; private var sibEnv = 0f
    private var ratio = 1f; private var threshold = 1f; private var makeup = 1f

    private fun setup(p: String) {
        preset = p
        val fs = sampleRate
        hp.highPass(fs, 80.0)
        when (p) {
            "radio" -> { low.lowShelf(fs, 140.0, 4.5); mud.peak(fs, 350.0, -2.5, 1.0); presence.peak(fs, 3200.0, 3.0, 1.0); air.highShelf(fs, 9000.0, 2.0); ratio = 4f; threshold = 0.18f; makeup = 1.9f }
            "podcast" -> { low.lowShelf(fs, 120.0, 2.5); mud.peak(fs, 300.0, -3.0, 1.0); presence.peak(fs, 2800.0, 2.5, 1.0); air.highShelf(fs, 10000.0, 1.5); ratio = 3f; threshold = 0.2f; makeup = 1.6f }
            else -> { low.lowShelf(fs, 150.0, 1.5); mud.peak(fs, 400.0, -1.5, 1.0); presence.peak(fs, 3500.0, 3.5, 0.9); air.highShelf(fs, 8000.0, 3.0); ratio = 2.5f; threshold = 0.25f; makeup = 1.4f }
        }
        sib.peak(fs, 6500.0, 12.0, 2.0)
    }

    fun process(s: ShortArray, count: Int, p: String) {
        if (p == "alami" || p.isBlank()) return
        if (p != preset) setup(p)
        val atk = 1f - kotlin.math.exp(-1f / (0.005f * sampleRate))
        val rel = 1f - kotlin.math.exp(-1f / (0.12f * sampleRate))
        var i = 0
        while (i < count) {
            for (c in 0 until channels) {
                if (i + c >= count) break
                val ch = c.coerceAtMost(1)
                var x = s[i + c] / 32768f
                x = hp.run(x, ch); x = low.run(x, ch); x = mud.run(x, ch); x = presence.run(x, ch); x = air.run(x, ch)
                // peredam desis: kalau pita 6,5 kHz terlalu kuat, suara dilembutkan sebentar
                val sb = abs(sib.run(x, ch)) - abs(x)
                sibEnv += (max(0f, sb) - sibEnv) * 0.01f
                val deEss = if (sibEnv > 0.08f) (0.08f / sibEnv).coerceIn(0.45f, 1f) else 1f
                // kompresor
                val a = abs(x)
                env += (a - env) * (if (a > env) atk else rel)
                val target = if (env > threshold) (threshold + (env - threshold) / ratio) / env else 1f
                gain += (target - gain) * 0.02f
                s[i + c] = AudioDecoder.clip(x * gain * deEss * makeup * 32768f)
            }
            i += channels
        }
    }
}
