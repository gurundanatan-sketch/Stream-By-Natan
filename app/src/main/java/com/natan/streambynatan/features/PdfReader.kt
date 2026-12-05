package com.natan.streambynatan.features

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.live.LiveBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Pengenal tulisan (offline) bersama untuk pembaca PDF, pembaca layar, dan review komentar. */
object TextReader {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    /** Membaca tulisan dari gambar. Harus dipanggil di luar utas utama. */
    fun read(bmp: Bitmap): Text? = runCatching { Tasks.await(recognizer.process(InputImage.fromBitmap(bmp, 0))) }.getOrNull()

    /** Satu blok tulisan: isi yang sudah dirapikan + letaknya di gambar. */
    data class Block(val text: String, val box: Rect?)

    fun blocks(t: Text?): List<Block> = t?.textBlocks?.map { b ->
        Block(b.lines.joinToString(" ") { it.text.trim() }.replace(Regex("(\\w)- (\\w)"), "$1$2").replace(Regex("\\s+"), " ").trim(), b.boundingBox)
    }?.filter { it.text.isNotBlank() } ?: emptyList()

    fun splitSentences(text: String): List<String> {
        if (text.isBlank()) return emptyList()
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
}

/**
 * Pembaca kalimat ke headset host (penonton tidak mendengar), dipakai untuk PDF dan layar yang dibagikan.
 * Dibacakan PELAN per kalimat. Bisa diulang dari bagian mana pun: kalimat ini, mundur beberapa kalimat,
 * awal paragraf, dari kata tertentu, atau dari awal.
 *
 * Mode "ikuti aku": setelah satu kalimat dibacakan, aplikasi menunggu kamu selesai mengucapkannya,
 * baru membacakan kalimat berikutnya. Mode "terus": kalimat dibacakan berurutan dengan jeda.
 */
abstract class SentenceReader {
    protected val g = Graph
    protected val main = Handler(Looper.getMainLooper())
    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Satu kalimat beserta nomor paragrafnya. */
    data class Sentence(val text: String, val paragraph: Int)

    @Volatile protected var sentences: List<Sentence> = emptyList()
    @Volatile var index = 0; protected set
    @Volatile var active = false; protected set
    @Volatile var paused = false; protected set
    @Volatile private var speaking = false
    @Volatile private var waitingForHost = false
    protected var token = 0

    val total: Int get() = sentences.size

    protected val rate: Float get() = g.settings.current.presentation.readRate.coerceIn(0.4f, 1.5f)

    /** Kalimat yang dibacakan saat semua kalimat sudah habis. */
    protected abstract fun endMessage(): String

    protected fun sentencesFrom(blocks: List<TextReader.Block>): List<Sentence> {
        val out = ArrayList<Sentence>()
        blocks.forEachIndexed { para, b -> TextReader.splitSentences(b.text).forEach { out += Sentence(it, para) } }
        return out
    }

    /** Mulai membaca daftar kalimat baru dari kalimat pertama. */
    protected fun begin(list: List<Sentence>, emptyMessage: String) {
        sentences = list
        index = 0
        active = true; paused = false
        if (list.isEmpty()) { g.tts.whisper(emptyMessage, rate); return }
        speakCurrent()
    }

    private fun speakCurrent() {
        val s = sentences.getOrNull(index) ?: run { endOfText(); return }
        val my = token
        speaking = true; waitingForHost = false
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
        } else waitingForHost = true // ikuti aku: tunggu host mengucapkan kalimatnya dulu
    }

    /** Dari pengenal suara: host berbicara. [final] = host berhenti sebentar (kalimat selesai diucapkan). */
    fun onHostSpeech(final: Boolean) {
        if (!active || paused || !waitingForHost || !final) return
        waitingForHost = false
        val my = token
        main.postDelayed({ if (my == token && active && !paused && !speaking) { index++; speakCurrent() } }, 500)
    }

    private fun endOfText() {
        speaking = false; waitingForHost = false
        g.tts.whisper(endMessage(), rate)
    }

    protected fun restartAt(i: Int) {
        if (!active || sentences.isEmpty()) return
        ++token
        g.tts.stopWhisper()
        paused = false
        index = i.coerceIn(0, sentences.size - 1)
        speakCurrent()
    }

    /** Ulangi kalimat yang sedang/baru dibacakan. */
    fun repeat() = restartAt(index)

    /** Mundur [n] kalimat. */
    fun back(n: Int = 1) = restartAt(index - n.coerceAtLeast(1))

    /** Kalimat berikutnya (tanpa menunggu). */
    open fun next() {
        if (!active) return
        if (index >= sentences.size - 1) { ++token; g.tts.stopWhisper(); index = sentences.size; endOfText(); return }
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
        val best = sentences.indices.maxByOrNull { i -> TextTools.overlap(q, sentences[i].text) + if (i <= index) 0.05f else 0f } ?: return repeat()
        if (TextTools.overlap(q, sentences[best].text) <= 0f) { g.tts.whisper("Kata itu tidak ditemukan. Mengulang kalimat ini.", rate); restartAt(index); return }
        restartAt(best)
    }

    /** Dari kalimat pertama. */
    fun fromTop() = restartAt(0)

    fun pause() {
        if (!active) return
        paused = true; ++token
        g.tts.stopWhisper()
        g.tts.whisper("Membaca dijeda. Ucapkan lanjut baca untuk melanjutkan.", rate)
    }

    open fun resume() {
        if (!active) return
        paused = false
        restartAt(index)
    }

    open fun stop(silent: Boolean = false) {
        if (!active) return
        active = false; paused = false; waitingForHost = false; ++token
        g.tts.stopWhisper()
        if (!silent) g.tts.whisper("Berhenti membaca.")
    }

    /** Lebih pelan / lebih cepat (disimpan di pengaturan). */
    fun changeRate(delta: Float) {
        g.settings.update { it.copy(presentation = it.presentation.copy(readRate = (it.presentation.readRate + delta).coerceIn(0.4f, 1.5f))) }
        val r = g.settings.current.presentation.readRate
        g.tts.whisper("Kecepatan baca ${(r * 100).toInt()} persen.", r)
    }

    open fun where() {
        if (!active || sentences.isEmpty()) { g.tts.whisper("Belum membaca."); return }
        g.tts.whisper("Kalimat ${index + 1} dari ${sentences.size}.")
    }
}

/**
 * PEMBACA PDF ke headset host. Tulisan halaman dibaca oleh pengenal teks di HP (bisa juga PDF hasil scan).
 * Saat halaman berganti sambil membaca, pembacaan pindah ke halaman baru.
 */
class PdfReader(private val presentation: Presentation) : SentenceReader() {
    private val cache = HashMap<Int, List<Sentence>>()
    private var readPage = -1

    init {
        presentation.onPageChanged = { p -> if (active && p != readPage) main.postDelayed({ startPage(announceStart = false) }, 300) }
    }

    override fun endMessage(): String =
        if (presentation.page >= presentation.pageCount - 1) "Akhir halaman terakhir." else "Akhir halaman. Ucapkan halaman berikutnya untuk lanjut membaca."

    private suspend fun loadPage(p: Int): List<Sentence> {
        cache[p]?.let { return it }
        val list = withContext(Dispatchers.Default) {
            val bmp = presentation.renderForReading(p) ?: return@withContext emptyList<Sentence>()
            val blocks = TextReader.blocks(TextReader.read(bmp))
            bmp.recycle()
            sentencesFrom(blocks)
        }
        cache[p] = list
        return list
    }

    /** Mulai membacakan halaman yang sedang tampil, dari kalimat pertama. */
    fun startPage(announceStart: Boolean = true) {
        if (!presentation.active) { g.tts.whisper("Belum ada presentasi yang dibuka."); return }
        val my = ++token
        g.tts.stopWhisper()
        if (announceStart) g.tts.whisper("Membaca halaman ${presentation.page + 1}.", rate)
        active = true
        scope.launch {
            val p = presentation.page
            val list = loadPage(p)
            if (my != token) return@launch
            readPage = p
            if (list.isNotEmpty()) LiveBus.feed("📖 Membaca halaman ${p + 1}: ${list.size} kalimat")
            begin(list, "Tidak ada tulisan yang terbaca di halaman ini.")
        }
    }

    override fun next() { if (!active) startPage() else super.next() }
    override fun resume() { if (!active) startPage() else super.resume() }

    override fun where() {
        if (!active || total == 0) { g.tts.whisper("Belum membaca."); return }
        g.tts.whisper("Kalimat ${index + 1} dari $total, halaman ${presentation.page + 1}.")
    }

    fun clear() { stop(silent = true); cache.clear() }
}
