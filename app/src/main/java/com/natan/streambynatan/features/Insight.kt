package com.natan.streambynatan.features

import android.content.Context
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.AppSettings
import com.natan.streambynatan.live.LiveBus
import com.natan.streambynatan.live.LiveEngine
import com.natan.streambynatan.live.LiveEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque

/**
 * INGATAN PENONTON: fakta yang penonton ceritakan sendiri di komentar ("aku dari Medan", "aku suka kopi").
 * Disimpan HANYA di HP ini (tidak dikirim ke server), bisa dihapus kapan saja.
 */
object ViewerMemory {
    data class Entry(val key: String, val name: String, val facts: List<String>, val updated: Long)

    private val map = ConcurrentHashMap<String, Entry>()
    @Volatile private var loaded = false
    private fun file() = File(Graph.app.filesDir, "ingatan_penonton.json")

    @Synchronized private fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            val o = JSONObject(file().readText())
            o.keys().forEach { k ->
                val e = o.getJSONObject(k)
                val arr = e.optJSONArray("f") ?: JSONArray()
                map[k] = Entry(k, e.optString("n"), (0 until arr.length()).map { arr.optString(it) }, e.optLong("u"))
            }
        }
    }

    @Synchronized private fun save() {
        runCatching {
            val o = JSONObject()
            map.values.forEach { e -> o.put(e.key, JSONObject().put("n", e.name).put("f", JSONArray(e.facts)).put("u", e.updated)) }
            file().writeText(o.toString())
        }
    }

    fun all(): List<Entry> { load(); return map.values.sortedByDescending { it.updated } }
    fun get(key: String): Entry? { load(); return map[key] }

    fun add(key: String, name: String, fact: String) {
        load()
        val old = map[key]
        val facts = ((old?.facts ?: emptyList()).filterNot { it.equals(fact, true) } + fact).takeLast(6)
        map[key] = Entry(key, name, facts, System.currentTimeMillis())
        // batasi jumlah penonton yang diingat
        if (map.size > 800) map.values.sortedBy { it.updated }.take(map.size - 800).forEach { map.remove(it.key) }
        save()
    }

    fun delete(key: String) { load(); map.remove(key); save() }
    fun clear() { load(); map.clear(); save() }

    /** Fakta dari satu komentar, misalnya "dari Medan", "suka kopi", "kerja sebagai guru". */
    fun extract(text: String): String? {
        val t = " " + text.lowercase().replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ") + " "
        val me = "(?:aku|saya|sy|gue|gw|gua|ak|aq)"
        val patterns = listOf(
            Regex(" $me (?:dari|asal|asli|tinggal di|di) ([a-z]+(?: [a-z]+)?) ") to "dari %s",
            Regex(" $me (?:kerja|bekerja|jadi) (?:di|sebagai) ([a-z]+(?: [a-z]+){0,2}) ") to "kerja %s",
            Regex(" $me (?:suka|hobi|hobinya|senang) ([a-z]+(?: [a-z]+){0,2}) ") to "suka %s",
            Regex(" $me (?:ulang tahun|ultah) (?:tanggal |pada )?([0-9]{1,2} [a-z]+) ") to "ulang tahun %s",
            Regex(" $me (?:kelas|sekolah|kuliah) (?:di )?([a-z0-9]+(?: [a-z]+)?) ") to "sekolah/kuliah %s",
        )
        val skip = setOf("sini", "situ", "mana", "rumah", "sana", "tadi", "sih", "aja", "nih", "banget", "kamu", "kak", "bang")
        for ((re, fmt) in patterns) {
            val m = re.find(t) ?: continue
            val v = m.groupValues[1].trim()
            if (v.isBlank() || v.split(' ').first() in skip) continue
            return fmt.format(v)
        }
        return null
    }
}

/**
 * KECERDASAN LIVE (Update 2C):
 * laporan suasana (bisikan), keluhan teknis penonton, ingatan penonton, ringkasan untuk penonton baru,
 * subtitle terjemahan, klip sorotan otomatis, bab YouTube, pelatih bicara (kecepatan, kekerasan suara, hening).
 */
class Insight(private val context: Context, private val engine: LiveEngine, private val brain: LiveBrain) {
    private val g = Graph
    private val s: AppSettings get() = g.settings.current
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // ------------------------------------------------------------ suasana
    private val commentTimes = ConcurrentLinkedDeque<Long>()
    private val likeTimes = ConcurrentLinkedDeque<Pair<Long, Int>>()
    @Volatile private var positive = 0
    @Volatile private var negative = 0
    private var lastMoodViewers = -1
    private var lastMoodComments = 0
    private val positiveWords = listOf("mantap", "keren", "bagus", "amin", "haleluya", "puji tuhan", "wkwk", "haha", "hehe", "lucu", "suka", "love", "makasih", "terima kasih", "semangat", "luar biasa", "berkat", "❤", "🔥", "👍", "😂", "🙏")
    private val negativeWords = listOf("bosan", "bosen", "jelek", "ga jelas", "gak jelas", "lama", "garing", "males", "sedih", "kecewa", "👎")

    // ------------------------------------------------------------ keluhan teknis
    private val complaintAt = ConcurrentHashMap<String, Long>()
    private val complaints = listOf(
        "suara" to (listOf("suara kecil", "suaranya kecil", "ga kedengeran", "gak kedengeran", "nggak kedengeran", "tidak terdengar", "ga kedengaran", "gak kedengaran", "suara pelan", "suaranya pelan", "kurang keras") to "Ada penonton bilang suaramu kecil atau tidak terdengar."),
        "bisu" to (listOf("ga ada suara", "gak ada suara", "tidak ada suara", "no sound", "suaranya hilang", "suara hilang") to "Ada penonton bilang tidak ada suara."),
        "patah" to (listOf("patah", "putus putus", "putus-putus", "ngelag", "nge lag", "lag", "buffering", "macet", "loading terus", "ngadat") to "Ada penonton bilang siaran patah-patah."),
        "gambar" to (listOf("gelap", "ga keliatan", "gak keliatan", "nggak kelihatan", "tidak kelihatan", "buram", "blur", "gambarnya ilang", "layar hitam") to "Ada penonton bilang gambarnya gelap atau tidak terlihat."),
        "gema" to (listOf("gema", "echo", "suara dobel", "suaranya dobel", "bergema") to "Ada penonton bilang suaranya bergema atau dobel."),
    )

    // ------------------------------------------------------------ sorotan
    private val laughTimes = ConcurrentLinkedDeque<Long>()
    private var lastHighlightAt = 0L

    // ------------------------------------------------------------ bab YouTube
    data class Chapter(val atMs: Long, val title: String)
    val chapters = java.util.concurrent.CopyOnWriteArrayList<Chapter>()
    @Volatile private var liveAt = 0L

    // ------------------------------------------------------------ ringkasan penonton baru
    private var lastSummaryAt = 0L
    private val newViewerTimes = ConcurrentLinkedDeque<Long>()

    // ------------------------------------------------------------ pelatih bicara
    private var segStart = 0L
    private val segWpm = ArrayDeque<Float>()
    private var lastSpeedTip = 0L
    private var lastVolumeTip = 0L
    private var lastSilenceTip = 0L
    @Volatile private var lastSpeechAt = 0L
    private val speakingLevels = ArrayDeque<Float>()

    fun start() {
        scope.launch { loop() }
        scope.launch { levelLoop() }
    }

    /** Siaran benar-benar mulai (bukan siaga): titik 00:00 bab YouTube. */
    fun onLive() {
        liveAt = System.currentTimeMillis()
        chapters.clear()
        chapters += Chapter(0, "Pembukaan")
    }

    fun stop() {
        scope.cancel()
        if (s.features.ytChapters) uploadChapters()
    }

    // ================================================================ komentar & kejadian
    fun onComment(e: LiveEvent.Comment) {
        val now = System.currentTimeMillis()
        commentTimes.addLast(now)
        trim(commentTimes, now)
        val low = " " + e.text.lowercase() + " "
        if (positiveWords.any { low.contains(it) }) positive++
        if (negativeWords.any { low.contains(it) }) negative++
        // keluhan teknis
        if (s.features.techComplaints) for ((type, pair) in complaints) {
            val (words, msg) = pair
            if (words.any { w -> Regex("(^|[^a-z])" + Regex.escape(w) + "($|[^a-z])").containsMatchIn(low) }) {
                if (now - (complaintAt[type] ?: 0L) > 45_000) { complaintAt[type] = now; g.tts.whisper("$msg Dari ${e.name}."); LiveBus.feed("⚠️ ${msg.removeSuffix(".")} (${e.name})") }
                break
            }
        }
        // ingatan penonton
        if (s.features.viewerMemory && e.channel.isBlank()) ViewerMemory.extract(e.text)?.let { fact ->
            ViewerMemory.add(e.platform.name + ":" + e.userId.ifBlank { e.name }, e.name, fact)
        }
        // sorotan: banyak yang tertawa / heboh dalam 20 detik
        if (Regex("wk{2,}|haha|hihi|wkwk|😂|🤣|lol|ngakak").containsMatchIn(low)) {
            laughTimes.addLast(now)
            while (laughTimes.isNotEmpty() && now - laughTimes.first() > 20_000) laughTimes.pollFirst()
            if (laughTimes.size >= 5) { laughTimes.clear(); highlight("Momen lucu") }
        }
    }

    fun onEvent(e: LiveEvent) {
        val now = System.currentTimeMillis()
        when (e) {
            is LiveEvent.Like -> {
                likeTimes.addLast(now to e.count)
                while (likeTimes.isNotEmpty() && now - likeTimes.first().first > 60_000) likeTimes.pollFirst()
                // lonjakan like: lebih dari 300 like dalam 20 detik
                val recent = likeTimes.filter { now - it.first < 20_000 }.sumOf { it.second }
                if (recent >= 300) highlight("Banjir like")
            }
            is LiveEvent.Gift -> if (e.totalCoins >= s.giftSfx.bigThresholdCoins) highlight("Hadiah dari ${e.name}")
            is LiveEvent.Donation -> highlight("Donasi dari ${e.name}")
            is LiveEvent.SuperChat -> highlight("Super Chat dari ${e.name}")
            else -> {}
        }
    }

    /** Penonton baru menyapa: dicatat untuk ringkasan otomatis. */
    fun onNewViewer() { newViewerTimes.addLast(System.currentTimeMillis()) }

    /** Penonton yang pernah bercerita datang lagi: fakta tentang dia dibisikkan. */
    fun recall(key: String, name: String) {
        if (!s.features.viewerMemory) return
        val m = ViewerMemory.get(key) ?: return
        if (m.facts.isEmpty()) return
        g.tts.whisper("$name pernah cerita: " + m.facts.takeLast(2).joinToString(", ") + ".")
    }

    private fun trim(q: ConcurrentLinkedDeque<Long>, now: Long) { while (q.isNotEmpty() && now - q.first() > 15 * 60_000L) q.pollFirst() }

    // ================================================================ laporan suasana
    fun moodReport() {
        val now = System.currentTimeMillis()
        val perMin = commentTimes.count { now - it < 60_000 }
        val per5 = commentTimes.count { now - it < 5 * 60_000 } / 5f
        val st = LiveBus.stats.value
        val v = st.viewers
        val busy = when { perMin >= 15 -> "sangat ramai"; perMin >= 6 -> "ramai"; perMin >= 2 -> "hangat"; else -> "sepi" }
        val trend = when { perMin > per5 * 1.3f + 1 -> ", komentar sedang naik"; perMin < per5 * 0.6f -> ", komentar menurun"; else -> "" }
        val viewers = if (lastMoodViewers >= 0) {
            val d = v - lastMoodViewers
            when { d > 0 -> "Penonton $v, naik $d."; d < 0 -> "Penonton $v, turun ${-d}."; else -> "Penonton tetap $v." }
        } else "Penonton $v."
        val feel = when { positive > negative * 3 && positive >= 3 -> " Banyak yang senang."; negative > positive && negative >= 2 -> " Ada yang mulai bosan, coba ajak penonton bicara."; else -> "" }
        val text = "Suasana $busy, $perMin komentar semenit$trend. $viewers$feel"
        g.tts.whisper(text)
        LiveBus.feed("🌡️ $text")
        lastMoodViewers = v; positive = 0; negative = 0; lastMoodComments = st.comments
    }

    // ================================================================ ringkasan untuk penonton baru
    fun summaryForNewViewers() {
        val parts = ArrayList<String>()
        parts += "Selamat datang yang baru bergabung!"
        val title = s.ytBroadcast.title.ifBlank { "" }
        if (title.isNotBlank()) parts += "Kita sedang live: $title."
        val ri = brain.extras.rundownIndex
        if (ri in s.rundown.indices) parts += "Sekarang bagiannya: ${s.rundown[ri].title}."
        val done = chapters.drop(1).takeLast(3).map { it.title }
        if (done.isNotEmpty()) parts += "Tadi sudah ada: " + done.joinToString(", ") + "."
        val pres = runCatching { brain.showcase.presentation }.getOrNull()
        if (pres != null && pres.active) parts += "Kita sedang membahas presentasi ${pres.name}, halaman ${pres.page + 1}."
        if (s.features.bot) parts += "Ketik tanda seru tanya untuk bertanya."
        brain.publicSay(parts.joinToString(" "))
        lastSummaryAt = System.currentTimeMillis()
        LiveBus.feed("👋 Ringkasan untuk penonton baru dibacakan")
    }

    // ================================================================ sorotan & bab
    fun highlight(title: String) {
        if (!s.features.highlights) return
        val now = System.currentTimeMillis()
        if (now - lastHighlightAt < 45_000) return
        lastHighlightAt = now
        g.recordings.markHighlight(title)
        LiveBus.feed("✨ Sorotan ditandai: $title")
    }

    /** Menandai bab baru untuk video YouTube (setelah live, ditulis ke deskripsi). */
    fun chapter(title: String) {
        if (liveAt == 0L || title.isBlank()) return
        val at = System.currentTimeMillis() - liveAt
        val last = chapters.lastOrNull()
        // bab YouTube minimal 10 detik; bab yang terlalu dekat diganti judulnya
        if (last != null && at - last.atMs < 15_000) { chapters[chapters.size - 1] = last.copy(title = title.take(60)); return }
        chapters += Chapter(at, title.take(60))
    }

    private fun stamp(ms: Long): String {
        val sec = ms / 1000
        val h = sec / 3600; val m = (sec % 3600) / 60; val ss = sec % 60
        return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, ss) else String.format(java.util.Locale.US, "%02d:%02d", m, ss)
    }

    fun chaptersText(): String = chapters.joinToString("\n") { "${stamp(it.atMs)} ${it.title}" }

    private fun uploadChapters() {
        val list = chapters.toList()
        val videoId = s.youtubeVideoId
        if (engine.practice || list.size < 3 || videoId.isBlank() || !s.enableYouTube) {
            if (list.size >= 2) LiveBus.feed("📑 Bab: " + chaptersText().replace("\n", " · "))
            return
        }
        val text = chaptersText()
        LiveBus.feed("📑 Bab YouTube:\n$text")
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { g.ytApi.setChapters(videoId, text) }
                .onSuccess { g.tts.whisper("Bab YouTube sudah ditulis ke deskripsi video.") }
                .onFailure { LiveBus.feed("Bab YouTube gagal ditulis: ${it.message?.take(80)}") }
        }
    }

    // ================================================================ ucapan host
    fun onSpeech(text: String, final: Boolean) {
        val now = System.currentTimeMillis()
        if (segStart == 0L || now - lastSpeechAt > 2500) segStart = now
        lastSpeechAt = now
        if (!final) return
        // kecepatan bicara (kata per menit) dari kalimat yang cukup panjang
        val words = text.trim().split(Regex("\\s+")).size
        val dur = (now - segStart).coerceAtLeast(1) / 60_000f
        segStart = 0L
        if (words >= 8 && dur > 0.04f) {
            segWpm.addLast(words / dur)
            while (segWpm.size > 4) segWpm.removeFirst()
            if (s.features.coachSpeed && segWpm.size >= 3 && segWpm.average() > 185 && now - lastSpeedTip > 180_000) {
                lastSpeedTip = now; g.tts.whisper("Pelan sedikit.")
            }
        }
        // subtitle terjemahan
        if (s.features.subtitles && s.features.subtitleTranslate && LiveBus.stats.value.micOn) {
            val target = s.subtitleLanguage
            scope.launch {
                val tr = g.translator.translateFrom(text, "id", target) ?: return@launch
                engine.stageHost.stage.subtitleTranslation = tr
                delay(4500)
                if (engine.stageHost.stage.subtitleTranslation == tr) engine.stageHost.stage.subtitleTranslation = ""
            }
        }
    }

    /** Membaca kekerasan suara host setiap 0,2 detik untuk pelatih bicara. */
    private suspend fun levelLoop() {
        while (scope.isActive) {
            delay(200)
            val lvl = engine.stageHost.stage.audioLevel
            val now = System.currentTimeMillis()
            if (now - lastSpeechAt < 1500 && lvl > 0.02f) {
                speakingLevels.addLast(lvl)
                while (speakingLevels.size > 150) speakingLevels.removeFirst() // ±30 detik
            }
        }
    }

    // ================================================================ putaran rutin
    private suspend fun loop() {
        var lastMood = System.currentTimeMillis()
        while (scope.isActive) {
            delay(5_000)
            val f = s.features
            val now = System.currentTimeMillis()
            val live = !engine.standby && liveAt > 0
            // laporan suasana berkala
            if (live && f.moodReport && now - lastMood >= s.moodEveryMinutes.coerceAtLeast(3) * 60_000L) { lastMood = now; moodReport() }
            // ringkasan otomatis untuk penonton baru: 5 penonton baru dalam 3 menit, paling sering 10 menit sekali
            while (newViewerTimes.isNotEmpty() && now - newViewerTimes.first() > 180_000) newViewerTimes.pollFirst()
            if (live && f.newViewerSummary && newViewerTimes.size >= 5 && now - lastSummaryAt > 600_000 && now - liveAt > 300_000) {
                newViewerTimes.clear(); summaryForNewViewers()
            }
            // pelatih: suara kecil (rata-rata puncak selama bicara di bawah batas)
            if (live && f.coachVolume && speakingLevels.size >= 100 && now - lastVolumeTip > 180_000) {
                val avg = speakingLevels.average().toFloat()
                if (avg < 0.12f) { lastVolumeTip = now; speakingLevels.clear(); g.tts.whisper("Suaramu kecil. Dekatkan mikrofon.") }
            }
            // pelatih: hening terlalu lama
            if (live && f.coachSilence && now - lastSilenceTip > 60_000 && now - maxOf(lastSpeechAt, liveAt) > 10_000 && quietAllowed()) {
                lastSilenceTip = now
                g.tts.whisper("Sudah ${(now - maxOf(lastSpeechAt, liveAt)) / 1000} detik hening.")
            }
        }
    }

    /** Hening wajar saat video, presentasi otomatis, musik, layar penuh, atau tamu sedang tampil. */
    private fun quietAllowed(): Boolean {
        val stage = engine.stageHost.stage
        if (engine.stageHost.videoPlaying) return false
        if (g.sounds.musicPlaying) return false
        if (stage.showingIds().any { it.startsWith("full") }) return false
        if (g.guests.remotes.values.any { it.status == "onstage" && !it.backstage }) return false
        if (!LiveBus.stats.value.micOn || LiveBus.stats.value.paused) return false
        return true
    }
}
