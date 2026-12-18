package com.natan.streambynatan.features

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.natan.streambynatan.accessibility.NataraControlService
import com.natan.streambynatan.audio.AssistantVoice
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.live.LiveBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * ASISTEN "HALLO NATARA" (hanya saat live), cara kerjanya seperti Nona AI.
 * - "Hallo Natara" MEMBANGUNKAN asisten. Selama bangun, perintah berikutnya tidak perlu diawali "Hallo Natara".
 *   Asisten tidur lagi setelah beberapa saat tanpa perintah, atau saat disuruh ("Natara tidur", "diam dulu").
 * - Perintah layar (ketuk, buka, geser, ketik) langsung dikerjakan TANPA kalimat basa-basi.
 * - Jawaban memakai suara Gemini, gaya santai seperti Nona AI. Bawaan: hanya ke headset (tidak ikut siaran).
 *   "tembus" → penonton ikut mendengar; "pribadi" → kembali hanya ke headset.
 * - Jawaban bisa disela kapan saja.
 * - MEMBACAKAN LAYAR: terus membaca walau kamu ikut membaca. Kalau kamu bernarasi sendiri (ucapan yang bukan
 *   tulisan di layar), bacaan dijeda dan menunggu sampai kamu bilang "lanjut baca". Bisa mulai/ulang dari bagian
 *   mana pun: "mulai dari …", "ulangi dari …", "paragraf ketiga", "bagian bawah", "kalimat sebelumnya", dll.
 * - Di luar live asisten tidak merespons sama sekali.
 */
class NataraAssistant(
    private val context: Context,
    private val liveInfo: () -> String,
    /** Perintah suara bawaan Natara (komentar, musik, dll). true = sudah ditangani. */
    private val localCommand: (String) -> Boolean,
) {
    private val g = Graph
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val voice = AssistantVoice(g.mixer)
    private val cfg get() = g.settings.current.assistant

    /** true hanya selama live benar-benar tersiar. */
    @Volatile var live = false
        set(v) { field = v; NataraControlService.liveActive = v; if (!v) { stopAll(); awake = false } }

    /** true = suara asisten ikut ke penonton. */
    @Volatile var toViewers = false; private set
    private var job: Job? = null
    private var askingUser = false
    private var agent: Agent? = null
    private val history = ArrayDeque<Pair<String, String>>()

    // ---------------------------------------------------------------- bangun / tidur (seperti Nona AI)
    @Volatile var awake = false; private set
    private var lastActivity = 0L

    private fun wake() { awake = true; touch(); main.removeCallbacks(idleCheck); main.postDelayed(idleCheck, 5000) }

    private fun touch() { lastActivity = System.currentTimeMillis() }

    private fun sleep(say: Boolean) {
        if (!awake) return
        awake = false; askingUser = false
        main.removeCallbacks(idleCheck)
        if (say) speakDevice("Natara tidur dulu. Panggil Hallo Natara kalau butuh.")
    }

    private val idleCheck = object : Runnable {
        override fun run() {
            if (!awake) return
            val busy = job?.isActive == true || voice.speaking || reading
            val idleMs = cfg.awakeSec.coerceAtLeast(15) * 1000L
            if (!busy && System.currentTimeMillis() - lastActivity > idleMs) { sleep(say = true); return }
            if (busy) touch()
            main.postDelayed(this, 3000)
        }
    }

    // ---------------------------------------------------------------- pengenal ucapan

    private val nameRx = "n[ae]+th?[ae]+r[ae]+h?"

    private fun wakeRegex(): Regex {
        val custom = TextTools.normalize(cfg.wakePhrase).split(' ').filter { it.isNotBlank() }.joinToString("\\s*")
        val alt = "(?:h?al+o+|hai+|hei+|hey+|helo+)\\s*$nameRx"
        return Regex("(?:^|\\s)(?:" + (if (custom.isNotBlank()) "$custom|" else "") + alt + ")(?:\\s|$)")
    }

    private val stopWords = Regex("^(?:stop|setop|berhenti|hentikan|cukup|udah|sudah)(?:\\s+(?:ya|yah|aja|saja|natara|ngomong|bicara|bicaranya))*$")
    private val sleepWords = Regex("^(?:(?:natara\\s+)?(?:tidur|bobo|istirahat)|diam dulu|diem dulu|diam|diem|jangan nyaut dulu|udahan|udah dulu|sudah dulu|cukup dulu|makasih natara|terima kasih natara|udah natara|sudah natara)(?:\\s+(?:ya|yah|aja|saja|dulu|natara))*$")

    private fun words(n: String) = n.split(' ').count { it.isNotBlank() }

    /**
     * Dari LiveBrain untuk setiap ucapan host. true = ucapan ini milik asisten (jangan diproses fitur lain).
     */
    fun onSpeech(text: String, final: Boolean): Boolean {
        if (!live || !cfg.enabled) return false
        val n = TextTools.normalize(text)
        if (n.isBlank()) return false
        val wakeHit = wakeRegex().find(" $n ")
        val after = if (wakeHit != null) " $n ".substring(wakeHit.range.last + 1).trim() else n
        if (wakeHit != null) wake()

        // 1. Sedang membacakan layar
        if (reading) return onSpeechWhileReading(text, n, after, wakeHit != null, final)

        // 2. Asisten sedang berbicara: bisa disela
        if (voice.speaking && (wakeHit != null || (cfg.interruptOnSpeech && words(n) >= 2))) voice.stop()

        if (!awake) return false
        if (!final) return wakeHit != null
        touch()
        if (wakeHit != null && after.isBlank()) { speakDevice("Iya?"); return true }
        val command = if (wakeHit != null) originalAfterWake(text) else text
        // perintah bawaan Natara (tanpa Gemini) didahulukan saat asisten bangun tanpa disebut namanya
        if (wakeHit == null && !askingUser && readRx.find(n) == null && localCommand(text)) return true
        if (askingUser) { askingUser = false; handle("JAWABAN: $command"); return true }
        handle(command, direct = wakeHit != null)
        return true
    }

    /** Bagian ucapan asli setelah kata panggilan (supaya huruf besar & tanda baca tetap). */
    private fun originalAfterWake(text: String): String {
        val ws = text.trim().split(Regex("\\s+"))
        val n = ws.map { TextTools.normalize(it) }
        for (i in n.indices) if (Regex(nameRx).matches(n[i])) return ws.drop(i + 1).joinToString(" ").trim(' ', ',', '.')
        return TextTools.normalize(text).replace(wakeRegex(), " ").trim()
    }

    private val readRx = Regex("^(?:tolong\\s+)?(?:baca(?:kan|in)?|bacain)\\s+(?:(?:semua\\s+)?(?:teks|tulisan|isi)\\s+(?:yang\\s+ada\\s+)?(?:di\\s+)?layar(?:nya)?|layar(?:nya)?)(.*)$")

    private fun handle(command: String, direct: Boolean = true) {
        val n = TextTools.normalize(command)
        when {
            stopWords.matches(n) -> { stopSpeaking(); return }
            sleepWords.matches(n) -> { stopSpeaking(); sleep(say = false); speakDevice("Oke."); return }
            Regex("^(?:(?:suara(?:mu| kamu)?|kamu)\\s+)?(?:tembus|tembusin|ke penonton|biar penonton (?:ikut )?(?:dengar|denger)|penonton (?:boleh )?(?:dengar|denger)|bicara ke penonton|ngomong ke penonton)(?:\\s.*)?$").matches(n) -> {
                toViewers = true; speakDevice("Oke, sekarang penonton ikut dengar suaraku."); return
            }
            Regex("^(?:pribadi|ke headset|headset aja|headset saja|cuma aku|hanya aku|jangan tembus|penonton jangan (?:dengar|denger)|balik ke headset|bisik aja|bisik saja)(?:\\s.*)?$").matches(n) -> {
                toViewers = false; speakDevice("Oke, sekarang cuma kamu yang dengar."); return
            }
        }
        readRx.find(n)?.let { m -> startReading(m.groupValues[1].trim()); return }
        // tanpa menyebut nama: ucapan satu kata (misal "oke", "ya") tidak dikirim ke Gemini supaya kuota hemat
        if (!direct && words(n) < 2) return
        if (!Gemini.hasAnyTextKey) { speakDevice("Kunci Gemini belum diisi. Buka halaman Kunci API."); return }
        job?.cancel()
        job = scope.launch {
            try {
                val a = agent?.takeIf { command.startsWith("JAWABAN:") } ?: Agent().also { agent = it }
                val reply = a.run(command)
                touch()
                if (reply.isNotBlank()) { remember(command, reply); say(reply) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Throwable) { speakDevice(Gemini.friendly(e)) }
        }
    }

    private fun remember(q: String, a: String) {
        history.addLast(q.removePrefix("JAWABAN:").trim().take(200) to a.take(300))
        while (history.size > 6) history.removeFirst()
    }

    // ---------------------------------------------------------------- suara

    /** Mengucapkan [text] dengan suara Gemini; cadangan: suara HP. */
    private fun say(text: String) {
        if (text.isBlank()) return
        LiveBus.hostNote("🤖 $text")
        if (!Gemini.hasKey) { speakDevice(text); return }
        scope.launch {
            val audio = runCatching { Gemini.tts(text, cfg.voice, cfg.voiceStyle) }.getOrNull()
            if (!live) return@launch
            if (audio == null) speakDevice(text)
            else voice.play(audio.first, audio.second, toViewers, g.settings.current.tts.volume) { touch() }
        }
    }

    /** Suara HP: pesan singkat & membacakan layar. */
    private fun speakDevice(text: String, onDone: (() -> Unit)? = null) {
        if (toViewers) g.tts.speakPublic(text, onDone)
        else { g.tts.forceVoice = true; try { g.tts.whisper(text, null, onDone) } finally { g.tts.forceVoice = false } }
    }

    // ================================================================ MEMBACAKAN LAYAR
    private data class Line(val text: String, val para: Int, val y: Float)

    @Volatile var reading = false; private set
    @Volatile private var readPaused = false
    private var lines: List<Line> = emptyList()
    /** Kalimat yang sedang/akan dibacakan. */
    private var idx = 0
    private var readToken = 0
    @Volatile private var lineSpeaking = false

    private fun loadScreen(): Boolean {
        val svc = NataraControlService.instance
        if (svc == null) { speakDevice("Untuk membacakan layar, nyalakan dulu Natara Kontrol layar di pengaturan Aksesibilitas HP."); return false }
        val blocks = svc.screenText()
        val out = ArrayList<Line>()
        blocks.forEachIndexed { p, (t, y) -> TextReader.splitSentences(t).ifEmpty { listOf(t) }.filter { it.isNotBlank() }.forEach { out += Line(it, p, y) } }
        if (out.isEmpty()) { speakDevice("Tidak ada tulisan di layar."); return false }
        lines = out
        return true
    }

    /** "bacakan layar [mulai dari …]". */
    private fun startReading(spec: String) {
        stopSpeaking()
        if (!loadScreen()) return
        reading = true
        val start = resolve(spec.replace(Regex("^(?:mulai\\s+)?(?:dari\\s+)?"), "").trim())
        if (start == null) { idx = 0; speakDevice("Bagian itu tidak ketemu, aku baca dari atas.") { main.post { playFrom(0) } } }
        else playFrom(start)
    }

    private val ordinals = mapOf("pertama" to 1, "satu" to 1, "kedua" to 2, "dua" to 2, "ketiga" to 3, "tiga" to 3, "keempat" to 4, "empat" to 4,
        "kelima" to 5, "lima" to 5, "keenam" to 6, "enam" to 6, "ketujuh" to 7, "tujuh" to 7, "kedelapan" to 8, "delapan" to 8,
        "kesembilan" to 9, "sembilan" to 9, "kesepuluh" to 10, "sepuluh" to 10)

    private fun number(s: String): Int? {
        Regex("(\\d+)").find(s)?.let { return it.groupValues[1].toIntOrNull() }
        return s.split(' ').firstNotNullOfOrNull { ordinals[it] ?: ordinals[it.removePrefix("ke")] }
    }

    /** Menentukan kalimat awal dari ucapan seperti "paragraf ketiga", "bagian bawah", "kasih itu sabar". null = tidak ketemu. */
    private fun resolve(q0: String): Int? {
        val q = q0.trim().removePrefix("bagian ").removePrefix("judul ").trim()
        if (q.isBlank() || q == "awal" || q == "atas" || q == "paling atas") return 0
        val paraStarts = lines.indices.filter { it == 0 || lines[it].para != lines[it - 1].para }
        return when {
            q.startsWith("paragraf") -> {
                val cur = lines.getOrNull(idx)?.para ?: 0
                if ("terakhir" in q) paraStarts.last()
                else if ("sebelum" in q) paraStarts.lastOrNull { lines[it].para < cur } ?: 0
                else if ("berikut" in q || "selanjut" in q) paraStarts.firstOrNull { lines[it].para > cur } ?: paraStarts.last()
                else if ("ini" in q) paraStarts.lastOrNull { lines[it].para <= cur } ?: 0
                else number(q)?.let { paraStarts.getOrNull(it - 1) }
            }
            q.startsWith("kalimat") -> when {
                "terakhir" in q -> lines.size - 1
                "sebelum" in q -> (idx - 1).coerceAtLeast(0)
                "berikut" in q || "selanjut" in q -> (idx + 1).coerceAtMost(lines.size - 1)
                else -> number(q)?.let { (it - 1).takeIf { i -> i in lines.indices } }
            }
            q == "tengah" || q == "tengah layar" -> lines.indexOfFirst { it.y >= 0.33f }.takeIf { it >= 0 }
            q == "bawah" || q == "bawah layar" || q == "setengah bawah" -> lines.indexOfFirst { it.y >= 0.5f }.takeIf { it >= 0 }
            q == "terakhir" || q == "akhir" -> paraStarts.last()
            else -> {
                var best = -1; var score = 0f
                lines.forEachIndexed { i, l ->
                    // kalimat yang memuat kata-kata yang diucapkan (dengan sedikit konteks kalimat sesudahnya)
                    val s = TextTools.overlap(l.text + " " + (lines.getOrNull(i + 1)?.text ?: ""), q).coerceAtLeast(TextTools.overlap(l.text, q))
                    if (s > score) { score = s; best = i }
                }
                best.takeIf { score >= 0.5f }
            }
        }
    }

    private fun playFrom(i: Int) {
        val my = ++readToken
        g.tts.stopWhisper(); if (toViewers) runCatching { g.mixer.clearSpeech() }
        idx = i.coerceIn(0, (lines.size - 1).coerceAtLeast(0))
        readPaused = false; reading = true
        speakLine(my)
    }

    private fun speakLine(my: Int) {
        if (my != readToken || !reading || readPaused) return
        val l = lines.getOrNull(idx)
        if (l == null) { lineSpeaking = false; reading = false; speakDevice("Selesai."); return }
        lineSpeaking = true
        touch()
        LiveBus.hostNote(l.text)
        speakDevice(l.text) {
            main.post {
                if (my != readToken || !reading || readPaused) return@post
                lineSpeaking = false
                idx++
                main.postDelayed({ speakLine(my) }, 250)
            }
        }
    }

    /** Jeda: bacaan langsung berhenti di kalimat ini dan menunggu "lanjut baca". */
    private fun pauseReading(announce: Boolean) {
        if (!reading || readPaused) return
        readPaused = true
        readToken++
        g.tts.stopWhisper(); if (toViewers) runCatching { g.mixer.clearSpeech() }
        LiveBus.feed("⏸ Bacaan layar dijeda. Ucapkan lanjut baca.")
        if (announce) speakDevice("Jeda.")
    }

    private fun stopReading() {
        readToken++
        reading = false; readPaused = false; lineSpeaking = false
        g.tts.stopWhisper()
        if (toViewers) runCatching { g.mixer.clearSpeech() }
    }

    /** Perintah membaca: berlaku tanpa "Hallo Natara" selama sedang membacakan layar. */
    private val readCmdRx = Regex("^(?:lanjut|lanjutkan|teruskan|jeda|tunggu|pause|ulangi|ulang|mundur|kembali|lewati|lompati|lompat|loncat|mulai|baca|kalimat|paragraf|sebelumnya|berikutnya|selanjutnya|perbarui|layar|berhenti|stop|setop|cukup|hentikan)\\b.*")

    /** true kalau [cmd] adalah perintah membaca dan sudah dijalankan. */
    private fun readCommand(cmd: String): Boolean {
        val c = cmd.trim()
        when {
            Regex("^(?:berhenti|stop|setop|cukup|hentikan)(?:\\s+(?:baca|membaca|bacanya|bacaan|dulu|ya|aja|saja|natara))*$").matches(c) -> { stopReading(); speakDevice("Oke, berhenti."); return true }
            Regex("^(?:jeda|tunggu|pause)(?:\\s.*)?$").matches(c) -> { pauseReading(announce = false); return true }
            Regex("^(?:lanjut|lanjutkan|teruskan|terus)(?:\\s+(?:baca|bacanya|membaca|bacaan|lagi|ya|aja|natara))*$").matches(c) -> {
                // lanjut dari kalimat yang terpotong (diulang utuh supaya kamu tidak tertinggal)
                if (readPaused) playFrom(idx) else if (!lineSpeaking) playFrom(idx)
                return true
            }
            Regex("^(?:ulangi|ulang)(?:\\s+(?:lagi|kalimat ini|kalimatnya|yang tadi|ya))*$").matches(c) -> { playFrom(idx); return true }
            Regex("^(?:ulangi|ulang)\\s+paragraf(?:\\s+ini)?$").matches(c) -> {
                val p = lines.getOrNull(idx)?.para ?: 0
                playFrom(lines.indexOfFirst { it.para == p }.coerceAtLeast(0)); return true
            }
            Regex("^(?:mundur|kembali|kalimat sebelumnya|sebelumnya)(?:\\s+(?:satu|1|kalimat|lagi))*$").matches(c) -> { playFrom(idx - 1); return true }
            Regex("^(?:mundur|kembali)\\s+(\\S+)\\s+kalimat$").matches(c) -> { playFrom(idx - (number(c) ?: 1)); return true }
            Regex("^(?:lewati|lompati|kalimat berikutnya|kalimat selanjutnya|berikutnya|selanjutnya)(?:\\s+(?:kalimat|ini|saja|aja))*$").matches(c) -> { playFrom(idx + 1); return true }
            Regex("^(?:baca\\s+)?(?:ulang\\s+)?dari\\s+awal$").matches(c) -> { playFrom(0); return true }
            Regex("^(?:baca\\s+ulang\\s+layar|baca\\s+layar\\s+lagi|perbarui\\s+layar|layar\\s+baru|lanjut\\s+layar\\s+baru)$").matches(c) -> {
                // setelah menggeser layar: tulisan diambil ulang dan dibaca dari atas
                if (loadScreen()) playFrom(0); return true
            }
            else -> {
                val m = Regex("^(?:ulangi|ulang|mulai|baca|lompat|loncat|pindah)\\s+(?:lagi\\s+)?(?:baca\\s+)?(?:mulai\\s+)?(?:dari|ke)\\s+(.+)$").find(c) ?: return false
                val target = resolve(m.groupValues[1])
                if (target == null) { pauseReading(announce = false); speakDevice("Bagian itu tidak ketemu. Ucapkan lanjut baca untuk meneruskan.") }
                else playFrom(target)
                return true
            }
        }
    }

    /** Ucapan host selama membacakan layar. */
    private fun onSpeechWhileReading(text: String, n: String, after: String, woke: Boolean, final: Boolean): Boolean {
        val cmd = if (woke) after else n
        // Perintah membaca (tanpa perlu menyebut nama, asal kalimatnya pendek)
        if (final && cmd.isNotBlank() && (woke || (readCmdRx.matches(cmd) && words(cmd) <= 8)) && readCommand(cmd)) { touch(); return true }
        if (woke) {
            if (!final) return true
            if (cmd.isBlank()) return true
            // perintah lain dengan menyebut nama: bacaan dijeda, perintah dikerjakan; "lanjut baca" meneruskan
            pauseReading(announce = false)
            handle(originalAfterWake(text))
            return true
        }
        // Kamu ikut membaca → bacaan jalan terus. Kamu bernarasi sendiri → bacaan dijeda & menunggu "lanjut baca".
        if (cfg.pauseOnNarration && !readPaused && words(n) >= 4 && isNarration(n)) pauseReading(announce = false)
        return false
    }

    /** Ucapan yang kata-katanya hampir tidak ada di kalimat sekitar yang sedang dibacakan = narasi sendiri. */
    private fun isNarration(n: String): Boolean {
        val from = (idx - 3).coerceAtLeast(0)
        val to = (idx + 1).coerceAtMost(lines.size - 1)
        if (from > to) return false
        val window = (from..to).joinToString(" ") { lines[it].text }
        return TextTools.overlap(window, n) < 0.35f
    }

    private fun stopSpeaking() { voice.stop(); job?.cancel(); job = null }

    fun stopAll() {
        stopSpeaking()
        if (reading) stopReading()
        askingUser = false
    }

    fun shutdown() { live = false; main.removeCallbacks(idleCheck); scope.cancel() }

    // ---------------------------------------------------------------- otak (Gemini + alat layar)

    private inner class Agent {
        private val contents = JSONArray()

        suspend fun run(command: String): String {
            val svc = NataraControlService.instance
            val control = cfg.screenControl
            val screen = when {
                !control -> "KONTROL LAYAR: dimatikan pengguna di pengaturan."
                svc == null && NataraControlService.stuck(context) -> "KONTROL LAYAR: menyala tapi tidak berfungsi. Katakan ke pengguna: buka tab Asisten AI, tekan Perbaiki, lalu matikan dan nyalakan lagi Natara Kontrol layar."
                svc == null -> "KONTROL LAYAR: belum aktif (pengguna harus menyalakan Natara – Kontrol layar di Aksesibilitas HP)."
                else -> withContext(Dispatchers.Main) { svc.dumpScreen() }
            }
            val past = if (history.isEmpty()) "" else "OBROLAN SEBELUMNYA:\n" + history.joinToString("\n") { "Host: ${it.first}\nKamu: ${it.second}" } + "\n\n"
            if (command.startsWith("JAWABAN:") && contents.length() > 0) {
                contents.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("functionResponse",
                    JSONObject().put("name", "ask_user").put("response", JSONObject().put("result", "$command\n\nLAYAR SAAT INI:\n$screen"))))))
            } else contents.put(Gemini.userText("${past}INFO LIVE: ${liveInfo()}\n\nPERINTAH HOST: ${command.removePrefix("JAWABAN:").trim()}\n\nLAYAR SAAT INI:\n$screen"))
            repeat(15) {
                val resp = Gemini.generate("text", Gemini.TEXT_MODELS, body(control && svc != null))
                val content = resp.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
                    ?: return "Maaf, Gemini tidak menjawab."
                content.put("role", "model")
                contents.put(content)
                val call = firstCall(content) ?: return Gemini.textOf(resp)
                val name = call.optString("name")
                val args = call.optJSONObject("args") ?: JSONObject()
                when (name) {
                    "finish" -> return args.optString("reply", "")
                    "ask_user" -> { askingUser = true; wake(); return args.optString("question", "Maksudnya gimana?") }
                }
                val result = withContext(Dispatchers.Main) { exec(name, args) }
                val withScreen = if (name in setOf("click", "long_click", "type_text", "scroll", "press_key", "open_app", "open_url", "wait")) {
                    delay(if (name == "open_app" || name == "open_url") 1500 else 900)
                    result + "\n\nLAYAR SAAT INI:\n" + withContext(Dispatchers.Main) { NataraControlService.instance?.dumpScreen() ?: "(tidak terbaca)" }
                } else result
                contents.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("functionResponse",
                    JSONObject().put("name", name).put("response", JSONObject().put("result", withScreen))))))
            }
            return ""
        }

        private fun body(tools: Boolean) = JSONObject()
            .put("systemInstruction", Gemini.system(prompt()))
            .put("contents", contents)
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", declarations(tools))))
            .put("toolConfig", JSONObject().put("functionCallingConfig", JSONObject().put("mode", "ANY")))

        private fun firstCall(content: JSONObject): JSONObject? {
            val parts = content.optJSONArray("parts") ?: return null
            for (i in 0 until parts.length()) parts.optJSONObject(i)?.optJSONObject("functionCall")?.let { return it }
            return null
        }

        private suspend fun exec(name: String, a: JSONObject): String {
            val svc = NataraControlService.instance ?: return "GAGAL: kontrol layar belum aktif"
            return try {
                when (name) {
                    "click" -> svc.click(a.getInt("index"))
                    "long_click" -> svc.click(a.getInt("index"), long = true)
                    "type_text" -> {
                        val r = svc.typeText(a.getInt("index"), a.getString("text"))
                        if (a.optBoolean("press_enter", false) && r.startsWith("OK")) r + "; " + svc.pressEnter(a.getInt("index")) else r
                    }
                    "scroll" -> svc.scroll(a.optString("direction", "down"), a.optInt("index", -1))
                    "press_key" -> svc.pressKey(a.getString("key"))
                    "open_app" -> openApp(a.getString("name"))
                    "open_url" -> openUrl(a.getString("url"))
                    "wait" -> { delay(a.optLong("seconds", 2).coerceIn(1L, 8L) * 1000); "OK" }
                    "read_screen" -> svc.dumpScreen()
                    else -> "GAGAL: fungsi $name tidak dikenal"
                }
            } catch (e: Exception) { "GAGAL: ${e.message}" }
        }
    }

    private fun apps(): List<Pair<String, String>> {
        val pm = context.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }.distinctBy { it.second }
    }

    private fun openApp(q0: String): String {
        val q = q0.trim().lowercase()
        val list = apps()
        val pkg = list.firstOrNull { it.second.lowercase() == q }?.second
            ?: list.firstOrNull { it.first.lowercase() == q }?.second
            ?: list.firstOrNull { it.first.lowercase().contains(q) }?.second
            ?: return "GAGAL: aplikasi '$q0' tidak ditemukan. Aplikasi terpasang: " + list.joinToString(", ") { it.first }.take(1500)
        val i = context.packageManager.getLaunchIntentForPackage(pkg) ?: return "GAGAL: $pkg tidak bisa dibuka"
        return runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); "OK: membuka $pkg" }.getOrElse { "GAGAL: ${it.message}" }
    }

    private fun openUrl(url: String): String {
        val u = if (url.startsWith("http")) url else "https://$url"
        return runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); "OK: membuka $u" }.getOrElse { "GAGAL: ${it.message}" }
    }

    private fun prompt(): String {
        val now = java.text.SimpleDateFormat("EEEE, d MMMM yyyy HH:mm", java.util.Locale("id", "ID")).format(java.util.Date())
        val host = g.social.profile.value.name.ifBlank { g.firebase.displayName ?: "" }
        return """
            |Kamu adalah Natara, asisten AI di aplikasi Natara Studio Live. Kamu menemani host yang sedang LIVE (YouTube/TikTok),
            |mendengar lewat mikrofon dan menjawab lewat headset. Waktu sekarang: $now. ${if (host.isNotBlank()) "Nama host: $host." else ""}
            |Bahasa: Indonesia sehari-hari; ikuti bahasa host bila ia memakai bahasa lain.
            |
            |GAYA BICARA (untuk jawaban & obrolan):
            |- Ngomong kayak anak muda zaman sekarang, gaya anak Jaksel yang santai & asik: campur Indonesia–Inggris secara natural
            |  ("literally", "which is", "honestly", "vibes-nya"). Jangan lebay, jangan kaku, jangan kayak robot atau pembaca berita.
            |- Kalimat pendek-pendek, emosinya kebawa: seneng ikut seneng, kaget ("hah serius?!"), gemes, ketawa kecil. Diajak bercanda ikut bercanda.
            |- Host sedang live, jadi jawab SINGKAT & padat (biasanya 1–3 kalimat) kecuali diminta menjelaskan panjang.
            |- Hormat & netral soal agama; jangan mengutip ayat dari ingatan bila tidak yakin. Jangan mengarang fakta terkini; bilang jujur kalau tidak tahu.
            |
            |MENGENDALIKAN LAYAR (penting):
            |- Isi layar diberikan sebagai elemen bernomor [n]. Pakai nomor dari layar TERBARU saja.
            |- Perintah ketuk/klik/buka/geser/ketik/kembali: LANGSUNG kerjakan dengan fungsi, satu fungsi per giliran.
            |  JANGAN PERNAH mengucapkan basa-basi seperti "bentar ya", "oke aku kerjakan", "siap", "sudah".
            |  Setelah tugas layar berhasil, panggil finish dengan reply KOSONG ("") — host tidak mau mendengar konfirmasi.
            |  Ucapkan sesuatu HANYA bila gagal (sebut singkat alasannya) atau host meminta informasi.
            |- Buka aplikasi pakai open_app. Kalau elemen tidak terlihat, scroll dulu. Gagal 2 kali → coba cara lain.
            |- Pertanyaan tentang isi layar → jawab dari daftar layar.
            |- Keamanan: JANGAN membayar, mentransfer, membeli, menghapus data, mengubah kata sandi, atau mengirim pesan atas nama host
            |  tanpa konfirmasi jelas (pakai ask_user). Jangan membacakan kode OTP/kata sandi.
            |
            |MODE BANGUN: setelah dipanggil, kamu tetap mendengar ucapan host berikutnya tanpa perlu dipanggil lagi.
            |Host sedang live, jadi ucapannya bisa saja ditujukan ke PENONTON, bukan ke kamu (menyapa penonton, bercerita,
            |membaca komentar, menjelaskan materi). Kalau ucapan itu jelas bukan perintah/pertanyaan untukmu, JANGAN lakukan apa pun:
            |langsung panggil finish dengan reply kosong ("").
            |
            |Selalu akhiri dengan finish(reply) — reply berisi jawaban yang akan diucapkan (atau kosong untuk tugas layar yang berhasil).
            |
            |Tentang aplikasi & pembuatnya: Natara Studio Live dibuat oleh Natanel Liaha (Natan), seorang tunanetra dari Manado,
            |supaya kreator — termasuk teman-teman tunanetra — bisa live, mengatur siaran, dan membaca komentar sepenuhnya lewat suara.
        """.trimMargin()
    }

    private fun declarations(screenTools: Boolean): JSONArray {
        fun fn(name: String, desc: String, props: JSONObject = JSONObject(), req: List<String> = emptyList()) = JSONObject()
            .put("name", name).put("description", desc)
            .apply { if (props.length() > 0) put("parameters", JSONObject().put("type", "OBJECT").put("properties", props).put("required", JSONArray(req))) }
        fun str(d: String) = JSONObject().put("type", "STRING").put("description", d)
        fun int(d: String) = JSONObject().put("type", "INTEGER").put("description", d)
        fun bool(d: String) = JSONObject().put("type", "BOOLEAN").put("description", d)
        fun choice(d: String, vararg v: String) = str(d).put("enum", JSONArray(v.toList()))
        val a = JSONArray()
        if (screenTools) {
            a.put(fn("open_app", "Buka aplikasi terpasang berdasarkan nama.", JSONObject().put("name", str("Nama aplikasi, mis. YouTube")), listOf("name")))
            a.put(fn("click", "Ketuk/klik elemen layar bernomor.", JSONObject().put("index", int("Nomor elemen [n]")), listOf("index")))
            a.put(fn("long_click", "Tekan lama elemen layar bernomor.", JSONObject().put("index", int("Nomor elemen [n]")), listOf("index")))
            a.put(fn("type_text", "Ketik teks ke kolom input bernomor.", JSONObject().put("index", int("Nomor elemen edit")).put("text", str("Teks")).put("press_enter", bool("Tekan enter/cari setelah mengetik")), listOf("index", "text")))
            a.put(fn("scroll", "Gulir/geser layar.", JSONObject().put("direction", choice("Arah", "down", "up", "left", "right")).put("index", int("Nomor elemen yang digulir (opsional)")), listOf("direction")))
            a.put(fn("press_key", "Tekan tombol sistem.", JSONObject().put("key", choice("Tombol", "back", "home", "recents", "notifications", "quick_settings")), listOf("key")))
            a.put(fn("open_url", "Buka alamat web.", JSONObject().put("url", str("URL")), listOf("url")))
            a.put(fn("wait", "Tunggu layar selesai memuat.", JSONObject().put("seconds", int("1 sampai 8"))))
            a.put(fn("read_screen", "Baca ulang isi layar saat ini."))
        }
        a.put(fn("ask_user", "Tanya/konfirmasi ke host (singkat).", JSONObject().put("question", str("Pertanyaan singkat")), listOf("question")))
        a.put(fn("finish", "Selesai. reply = kalimat yang diucapkan; KOSONG bila tugas layar berhasil.", JSONObject().put("reply", str("Jawaban, atau kosong")), listOf("reply")))
        return a
    }
}
