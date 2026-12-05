package com.natan.streambynatan.features

import android.os.Handler
import android.os.Looper
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.live.LiveBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * PEMBACA PDF ke headset host (penonton tidak mendengar).
 * Tulisan di halaman dibaca oleh pengenal teks di HP (bisa juga PDF hasil scan), dipotong per kalimat,
 * lalu dibacakan PELAN. Host bisa menyuruh ulang kalimat ini, mundur beberapa kalimat, ulang paragraf,
 * atau ulang dari kata tertentu, tanpa harus mengulang dari awal halaman.
 *
 * Mode "ikuti aku": setelah satu kalimat dibacakan, aplikasi menunggu kamu selesai mengucapkannya,
 * baru membacakan kalimat berikutnya. Mode "terus": kalimat dibacakan berurutan dengan jeda.
 */
class PdfReader(private val presentation: Presentation) {
    private val g = Graph
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    /** Satu kalimat beserta nomor paragrafnya. */
    data class Sentence(val text: String, val paragraph: Int)

    private val cache = HashMap<Int, List<Sentence>>()
    @Volatile private var sentences: List<Sentence> = emptyList()
    @Volatile var index = 0; private set
    @Volatile var active = false; private set
    @Volatile var paused = false; private set
    @Volatile private var speaking = false
    @Volatile private var waitingForHost = false
    @Volatile private var hostSpokeSince = false
    private var readPage = -1
    private var token = 0

    val total: Int get() = sentences.size

    init {
        // halaman berganti saat sedang membaca → langsung baca halaman baru dari awal
        presentation.onPageChanged = { p -> if (active && p != readPage) main.postDelayed({ startPage(announceStart = false) }, 300) }
    }

    private val rate: Float get() = g.settings.current.presentation.readRate.coerceIn(0.4f, 1.5f)

    // ================================================================ membaca tulisan halaman
    private suspend fun loadPage(p: Int): List<Sentence> {
        cache[p]?.let { return it }
        val list = withContext(Dispatchers.Default) {
            val bmp = presentation.renderForReading(p) ?: return@withContext emptyList<Sentence>()
            val result = runCatching { Tasks.await(recognizer.process(InputImage.fromBitmap(bmp, 0))) }.getOrNull()
            bmp.recycle()
            val out = ArrayList<Sentence>()
            result?.textBlocks?.forEachIndexed { para, block ->
                // baris dalam satu blok disambung; kata yang terpotong tanda hubung di akhir baris digabung
                val text = block.lines.joinToString(" ") { it.text.trim() }.replace(Regex("(\\w)- (\\w)"), "$1$2").replace(Regex("\\s+"), " ").trim()
                splitSentences(text).forEach { s -> out += Sentence(s, para) }
            }
            out
        }
        cache[p] = list
        return list
    }

    private fun splitSentences(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        // potong setelah . ! ? ; : (bukan singkatan umum / angka desimal)
        val parts = Regex("(?<=[.!?;:])\\s+(?=[\\p{Lu}0-9\"“(])").split(text)
        val out = ArrayList<String>()
        for (p in parts) {
            val t = p.trim()
            if (t.isEmpty()) continue
            // kalimat sangat panjang dipotong di koma supaya mudah diikuti
            if (t.length > 220) {
                var cur = StringBuilder()
                for (piece in t.split(Regex("(?<=,)\\s+"))) {
                    if (cur.length + piece.length > 160 && cur.isNotEmpty()) { out += cur.toString().trim(); cur = StringBuilder() }
                    cur.append(piece).append(' ')
                }
                if (cur.isNotBlank()) out += cur.toString().trim()
            } else out += t
        }
        return out
    }

    // ================================================================ kendali
    /** Mulai membacakan halaman yang sedang tampil, dari kalimat pertama. */
    fun startPage(announceStart: Boolean = true) {
        if (!presentation.active) { g.tts.whisper("Belum ada presentasi yang dibuka."); return }
        val my = ++token
        active = true; paused = false
        g.tts.stopWhisper()
        if (announceStart) g.tts.whisper("Membaca halaman ${presentation.page + 1}.", rate)
        scope.launch {
            val p = presentation.page
            val list = loadPage(p)
            if (my != token) return@launch
            readPage = p
            sentences = list
            index = 0
            if (list.isEmpty()) {
                g.tts.whisper("Tidak ada tulisan yang terbaca di halaman ini.", rate)
                return@launch
            }
            LiveBus.feed("📖 Membaca halaman ${p + 1}: ${list.size} kalimat")
            speakCurrent()
        }
    }

    private fun speakCurrent() {
        val s = sentences.getOrNull(index) ?: run { endOfPage(); return }
        val my = token
        speaking = true; waitingForHost = false; hostSpokeSince = false
        LiveBus.hostNote(s.text)
        g.tts.whisper(s.text, rate) {
            main.post {
                if (my != token || !active) return@post
                speaking = false
                afterSentence()
            }
        }
    }

    private fun afterSentence() {
        if (paused) return
        val cfg = g.settings.current.presentation
        if (cfg.readMode == "continuous") {
            val my = token
            main.postDelayed({ if (my == token && active && !paused) { index++; speakCurrent() } }, (cfg.readGapSec * 1000).toLong().coerceIn(300, 6000))
        } else {
            // ikuti aku: tunggu host mengucapkan kalimatnya dulu
            waitingForHost = true
        }
    }

    /** Dari pengenal suara: host berbicara. [final] = host berhenti sebentar (kalimat selesai diucapkan). */
    fun onHostSpeech(final: Boolean) {
        if (!active || paused || !waitingForHost) return
        hostSpokeSince = true
        if (final) {
            waitingForHost = false
            val my = token
            main.postDelayed({ if (my == token && active && !paused && !speaking) { index++; speakCurrent() } }, 500)
        }
    }

    private fun endOfPage() {
        speaking = false; waitingForHost = false
        val last = presentation.page >= presentation.pageCount - 1
        g.tts.whisper(if (last) "Akhir halaman terakhir." else "Akhir halaman. Ucapkan halaman berikutnya untuk lanjut membaca.", rate)
    }

    private fun restartAt(i: Int, say: String? = null) {
        if (!active || sentences.isEmpty()) { startPage(); return }
        ++token
        g.tts.stopWhisper()
        paused = false
        index = i.coerceIn(0, sentences.size - 1)
        say?.let { g.tts.whisper(it, rate) }
        speakCurrent()
    }

    /** Ulangi kalimat yang sedang/baru dibacakan. */
    fun repeat() = restartAt(index)

    /** Mundur [n] kalimat. */
    fun back(n: Int = 1) = restartAt(index - n.coerceAtLeast(1))

    /** Kalimat berikutnya (tanpa menunggu). */
    fun next() {
        if (!active) { startPage(); return }
        if (index >= sentences.size - 1) { ++token; g.tts.stopWhisper(); endOfPage(); return }
        restartAt(index + 1)
    }

    /** Ulangi dari awal paragraf ini. */
    fun repeatParagraph() {
        val para = sentences.getOrNull(index)?.paragraph ?: return repeat()
        restartAt(sentences.indexOfFirst { it.paragraph == para }.coerceAtLeast(0))
    }

    /** Ulangi dari kalimat yang memuat kata-kata yang disebut, misalnya "ulangi dari kasih itu sabar". */
    fun repeatFrom(words: String) {
        val q = TextTools.normalize(words.removePrefix("dari").trim())
        if (q.isBlank() || sentences.isEmpty()) return repeat()
        // cari kalimat yang paling cocok, utamakan yang sebelum posisi sekarang
        val best = sentences.indices.maxByOrNull { i ->
            val score = TextTools.overlap(q, sentences[i].text)
            score + if (i <= index) 0.05f else 0f
        } ?: return repeat()
        if (TextTools.overlap(q, sentences[best].text) <= 0f) { g.tts.whisper("Kata itu tidak ditemukan di halaman ini. Mengulang kalimat ini.", rate); restartAt(index); return }
        restartAt(best)
    }

    /** Dari awal halaman. */
    fun fromTop() = restartAt(0)

    fun pause() {
        if (!active) return
        paused = true; ++token
        g.tts.stopWhisper()
        g.tts.whisper("Membaca dijeda. Ucapkan lanjut baca untuk melanjutkan.", rate)
    }

    fun resume() {
        if (!active) { startPage(); return }
        paused = false
        restartAt(index)
    }

    fun stop(silent: Boolean = false) {
        if (!active) return
        active = false; paused = false; waitingForHost = false; ++token
        g.tts.stopWhisper()
        if (!silent) g.tts.whisper("Berhenti membaca.")
    }

    /** Lebih pelan / lebih cepat (disimpan di pengaturan). */
    fun changeRate(delta: Float) {
        g.settings.update { it.copy(presentation = it.presentation.copy(readRate = (it.presentation.readRate + delta).coerceIn(0.4f, 1.5f))) }
        val pct = (g.settings.current.presentation.readRate * 100).toInt()
        g.tts.whisper("Kecepatan baca $pct persen.", g.settings.current.presentation.readRate)
    }

    fun where() {
        if (!active || sentences.isEmpty()) { g.tts.whisper("Belum membaca."); return }
        g.tts.whisper("Kalimat ${index + 1} dari ${sentences.size}, halaman ${presentation.page + 1}.")
    }

    fun clear() { stop(silent = true); cache.clear() }
}
