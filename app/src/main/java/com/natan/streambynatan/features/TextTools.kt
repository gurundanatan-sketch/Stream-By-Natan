package com.natan.streambynatan.features

import java.text.Normalizer

object TextTools {

    fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9?\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    /** Huruf berulang dirapikan: "anjiiiing" -> "anjing" (untuk mendeteksi kata kasar yang disamarkan). */
    private fun squeeze(word: String) = word.replace(Regex("(.)\\1+"), "$1")

    /** Filter kata kasar: kata yang cocok diganti "***". */
    fun censor(text: String, words: List<String>): Pair<String, Boolean> {
        if (words.isEmpty()) return text to false
        val set = words.map { squeeze(normalize(it)) }.toSet()
        var found = false
        val out = text.split(Regex("(?<=\\s)|(?=\\s)")).joinToString("") { token ->
            val n = squeeze(
                normalize(token).replace("4", "a").replace("1", "i").replace("3", "e").replace("0", "o")
                    .replace(Regex("[0-9?]"), "")
            )
            if (n.isNotBlank() && set.any { n == it || (it.length >= 4 && n.contains(it)) }) { found = true; "***" } else token
        }
        return out to found
    }

    /** Memanjangkan singkatan sebelum dibacakan TTS, misal "gmn" -> "gimana". */
    fun expand(text: String, abbreviations: Map<String, String>): String {
        if (abbreviations.isEmpty()) return text
        val lower = abbreviations.mapKeys { it.key.lowercase() }
        return Regex("[A-Za-z]+").replace(text) { m -> lower[m.value.lowercase()] ?: m.value }
    }

    /** Apakah komentar ini pertanyaan? Tanda tanya, kata tanya baku/tidak baku, "mau tanya", dan singkatan. */
    fun isQuestion(text: String, questionWords: List<String>): Boolean {
        if (text.contains('?')) return true
        val n = " " + normalize(text) + " "
        return questionWords.any { w ->
            val k = normalize(w)
            k.isNotEmpty() && (n.contains(" $k ") || n.startsWith(" $k"))
        }
    }

    /** Mengganti {nama}, {jumlah}, dst di template kalimat. */
    fun fill(template: String, vararg pairs: Pair<String, Any?>): String {
        var s = template
        for ((k, v) in pairs) s = s.replace("{$k}", v?.toString() ?: "")
        return s.replace(Regex("\\{[a-z]+\\}"), "").replace(Regex("\\s+"), " ").trim()
    }

    fun matchesAny(text: String, phrases: List<String>): String? {
        val n = normalize(text)
        return phrases.firstOrNull { p -> val k = normalize(p); k.isNotEmpty() && n.contains(k) }
    }

    fun startsWithAny(text: String, phrases: List<String>): String? {
        val n = normalize(text)
        return phrases.sortedByDescending { it.length }.firstOrNull { p -> val k = normalize(p); k.isNotEmpty() && n.startsWith(k) }
    }

    /** Kemiripan kata (0..1) untuk mengikuti bacaan naskah/lirik. */
    fun overlap(spoken: String, target: String): Float {
        val a = normalize(spoken).split(' ').filter { it.length > 1 }.toSet()
        val b = normalize(target).split(' ').filter { it.length > 1 }
        if (b.isEmpty() || a.isEmpty()) return 0f
        return b.count { it in a }.toFloat() / b.size
    }

    fun lastWords(text: String, n: Int): List<String> = normalize(text).split(' ').filter { it.isNotBlank() }.takeLast(n)

    // ------------------------------------------------------------ perintah suara (pencocokan longgar)
    /** Kata yang sering salah dengar oleh pengenal suara, disamakan dulu. */
    private val voiceSynonyms = mapOf(
        "laif" to "live", "life" to "live", "lif" to "live", "lip" to "live", "laiv" to "live", "lajf" to "live",
        "lives" to "live", "laive" to "live", "liv" to "live", "siaran" to "live", "streaming" to "live", "stream" to "live",
        "mic" to "mikrofon", "mik" to "mikrofon", "maik" to "mikrofon", "mikrofonnya" to "mikrofon", "microphone" to "mikrofon", "mikropon" to "mikrofon", "mike" to "mikrofon",
        "komen" to "komentar", "komennya" to "komentar", "comment" to "komentar", "komentarnya" to "komentar", "kommentar" to "komentar",
        "nyalain" to "nyalakan", "hidupkan" to "nyalakan", "aktifkan" to "nyalakan",
        "matiin" to "matikan", "nonaktifkan" to "matikan",
        "munculkan" to "tampilkan", "tunjukkan" to "tampilkan", "tunjukan" to "tampilkan", "tampilin" to "tampilkan",
        "sembunyiin" to "tutup", "sembunyikan" to "tutup", "hilangkan" to "tutup",
        "selesaikan" to "akhiri", "hentikan" to "akhiri", "stop" to "akhiri", "udahan" to "akhiri",
        "mulailah" to "mulai", "start" to "mulai", "sekarang" to "sekarang", "skrg" to "sekarang",
        "kamera" to "kamera", "camera" to "kamera",
    )

    /** Normalisasi khusus perintah suara: huruf kecil, tanpa tanda baca, kata-kata yang mirip disamakan. */
    fun voiceNormalize(text: String): List<String> =
        normalize(text).split(' ').filter { it.isNotBlank() }.map { voiceSynonyms[it] ?: it }

    private fun editDistance(a: String, b: String): Int {
        if (a == b) return 0
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]; dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return dp[b.length]
    }

    /** Kata mirip: sama persis, atau beda 1 huruf (kata 4-7 huruf) / 2 huruf (kata 8+ huruf). */
    private fun wordLike(spoken: String, want: String): Boolean {
        if (spoken == want) return true
        if (want.length < 4) return false
        val allowed = if (want.length >= 8) 2 else 1
        return kotlin.math.abs(spoken.length - want.length) <= allowed && editDistance(spoken, want) <= allowed
    }

    /**
     * Mencari [phrase] di dalam ucapan. Kata-katanya harus berurutan; boleh ada 1 kata sisipan di antaranya
     * (misal "mulai live nya sekarang"). Mengembalikan posisi kata setelah kalimat perintah, atau -1.
     */
    fun voiceFind(spoken: List<String>, phrase: List<String>): Int {
        if (phrase.isEmpty() || spoken.isEmpty()) return -1
        // perintah satu kata (misal "tahan", "ulangi") harus persis, supaya obrolan biasa tidak memicu perintah
        if (phrase.size == 1) return spoken.indexOf(phrase[0]).let { if (it < 0) -1 else it + 1 }
        for (start in spoken.indices) {
            if (!wordLike(spoken[start], phrase[0])) continue
            var si = start + 1; var pi = 1; var gaps = 0
            while (pi < phrase.size && si < spoken.size) {
                if (wordLike(spoken[si], phrase[pi])) { pi++; si++ }
                else if (gaps < 1) { gaps++; si++ }
                else break
            }
            if (pi == phrase.size) return si
        }
        return -1
    }
}
