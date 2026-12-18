package com.natan.streambynatan.features

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.TextPaint
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.AppSettings
import com.natan.streambynatan.data.FaqItem
import com.natan.streambynatan.data.LiveSummary
import com.natan.streambynatan.data.LoyalViewer
import com.natan.streambynatan.data.SecureStore
import com.natan.streambynatan.data.extraTargets
import com.natan.streambynatan.live.LiveBus
import com.natan.streambynatan.live.LiveEngine
import com.natan.streambynatan.live.LiveEvent
import com.natan.streambynatan.live.LiveMode
import com.natan.streambynatan.live.Platform
import com.natan.streambynatan.overlay.BannerItem
import com.natan.streambynatan.overlay.CardItem
import com.natan.streambynatan.overlay.ImageItem
import com.natan.streambynatan.overlay.QrItem
import com.natan.streambynatan.overlay.StageHost
import com.natan.streambynatan.overlay.StageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * "Otak" live: mengolah semua komentar & kejadian, membacakan TTS, efek suara, antrean pertanyaan,
 * doa, polling, FAQ, penonton setia, target, papan pendukung, pengumuman, timer, perintah suara,
 * subtitle, naskah khotbah, ayat otomatis, lirik, dan transkrip.
 */
class LiveBrain(private val context: Context, private val engine: LiveEngine, private val host: StageHost) {
    /** Pembaca komentar untuk kanal YouTube tambahan. */
    private val extraYtChats = mutableListOf<com.natan.streambynatan.chat.YouTubeChatClient>()
    private val g = Graph
    private val s: AppSettings get() = g.settings.current
    private val stage: StageView get() = host.stage
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val pendingLikes = HashMap<Platform, LiveEvent.Like>()
    private val pendingViewers = HashMap<Platform, LiveEvent.Viewers>()
    private val main = Handler(Looper.getMainLooper())

    // ------------------------------------------------ antrean pertanyaan
    data class Question(val platform: Platform, val name: String, val text: String)
    val questions = CopyOnWriteArrayList<Question>()
    @Volatile var currentQuestion: Question? = null; private set
    @Volatile var holding = false; private set
    private val missed = CopyOnWriteArrayList<LiveEvent.Comment>()

    // ------------------------------------------------ doa, polling, FAQ
    data class Prayer(val name: String, val text: String)
    val prayers = CopyOnWriteArrayList<Prayer>()
    private var prayerIndex = 0
    data class Poll(val question: String, val options: List<String>, val votes: ConcurrentHashMap<String, Int> = ConcurrentHashMap())
    @Volatile var poll: Poll? = null; private set
    private var pendingFaq: FaqItem? = null
    private val faqCounts = HashMap<FaqItem, Int>()

    // ------------------------------------------------ penonton & angka
    private val loyal = g.local.loyalViewers()
    private val seenThisLive = HashSet<String>()
    private val supporters = ConcurrentHashMap<String, Long>() // nama -> koin
    private val likesBy = ConcurrentHashMap<String, Long>()
    private val commentsBy = ConcurrentHashMap<String, Int>()
    private val reachedTargets = HashSet<String>()
    /** Nama penonton yang baru berkomentar (untuk tombol mute saat live). */
    val recentCommenters = java.util.Collections.synchronizedList(ArrayList<String>())
    /** 50 komentar terakhir (sudah disaring), untuk "tampilkan komentar terakhir / dari X". */
    private val recentComments = java.util.concurrent.ConcurrentLinkedDeque<LiveEvent.Comment>()
    /** Penyaring spam: waktu komentar per penonton & isi terakhir. */
    private val spamTimes = ConcurrentHashMap<String, ArrayDeque<Long>>()
    private val spamLast = ConcurrentHashMap<String, Pair<String, Long>>()

    // ------------------------------------------------ suara
    private val transcript = StringBuilder()
    private var script: ParsedScript? = null
    private var scriptPos = 0
    private var scriptWaiting = false
    private var activeVerse: ParsedScript.Seg.Verse? = null
    private var voiceVerseRef: String? = null
    private var voiceVerseText = StringBuilder()
    private var lastSpeechAt = 0L
    private var lyricIndex = 0
    private var startedAt = 0L

    /** Penonton (Update 2C): bot, notifikasi, target, perayaan, kartu, produk. */
    val audience: Audience by lazy { Audience(context, engine, this) }
    /** Kecerdasan (Update 2C): suasana, ingatan penonton, sorotan, bab, pelatih bicara. */
    val insight: Insight by lazy { Insight(context, engine, this) }

    /** Review komentar dari media sosial lain. */
    val review: ReviewShow by lazy { ReviewShow(context, engine, this) }
    /** Saran B-roll, efek suara, teks, dan musik dari ucapan. */
    val broll: BrollShow by lazy { BrollShow(context, engine) }
    /** Pembaca layar saat berbagi layar. */
    val screenReader: ScreenReader by lazy { ScreenReader(engine) }
    /** Asisten "Hallo Natara" (Gemini + kontrol layar), hanya selama live. */
    private var assistant: NataraAssistant? = null

    private fun liveInfoText(): String {
        val st = LiveBus.stats.value
        val last = recentComments.toList().takeLast(5).joinToString(" | ") { "${it.name}: ${it.text.take(80)}" }
        val mins = (System.currentTimeMillis() - startedAt) / 60000
        return "sudah live $mins menit; penonton TikTok ${st.viewersTikTok}, YouTube ${st.viewersYouTube}; like TikTok ${st.likesTikTok}; " +
            "komentar ${st.comments}; follow ${st.follows}; mode ${engine.mode}" + if (last.isNotBlank()) "; komentar terakhir: $last" else ""
    }

    /** Pembaca yang sedang aktif: layar (saat berbagi layar) atau PDF. */
    fun activeReader(): SentenceReader? = when {
        screenReader.active -> screenReader
        runCatching { showcase.pdfReader.active }.getOrDefault(false) -> showcase.pdfReader
        else -> null
    }

    /** Untuk perintah baca: yang aktif, atau pembaca layar saat berbagi layar, atau PDF. */
    private fun reader(): SentenceReader = activeReader() ?: if (engine.mode == LiveMode.SCREEN) screenReader else showcase.pdfReader

    /** "hentikan berbagi layar": kembali ke kamera, lalu aplikasi Natara dibuka lagi di depan. */
    fun stopScreenShareAndReturn() {
        if (engine.mode != LiveMode.SCREEN) { g.tts.whisper("Kamu sedang tidak berbagi layar."); return }
        runCatching { screenReader.clear() }
        engine.stopScreenShare()
        val canReturn = android.provider.Settings.canDrawOverlays(context)
        if (canReturn) runCatching {
            context.startActivity(android.content.Intent(context, com.natan.streambynatan.ui.MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        g.tts.whisper(if (canReturn) "Berbagi layar dihentikan. Kembali ke aplikasi Natara." else "Berbagi layar dihentikan. Buka aplikasi Natara sendiri. Supaya bisa kembali otomatis, izinkan Tampilkan di atas aplikasi lain.")
    }

    /** Membuka aplikasi Natara untuk tindakan yang butuh layar (izin berbagi layar, pilihan bagikan). */
    private fun openActivity(action: String, say: String) {
        if (action == com.natan.streambynatan.ui.MainActivity.ACTION_SHARE_SCREEN && engine.mode == LiveMode.SCREEN) { g.tts.whisper("Layar sudah dibagikan."); return }
        runCatching {
            context.startActivity(android.content.Intent(context, com.natan.streambynatan.ui.MainActivity::class.java).setAction(action)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }.onFailure { g.tts.whisper("Buka aplikasi Natara dulu, lalu ucapkan lagi."); return }
        g.tts.whisper(say)
    }

    private var stopPlatformsAskedAt = 0L

    /** "Hentikan siaran sosial media": perlu diucapkan dua kali supaya tidak terhenti tanpa sengaja. */
    private fun requestStopPlatforms() {
        if (engine.practice) { g.tts.whisper("Ini mode latihan, tidak ada siaran ke sosial media."); return }
        if (engine.standby) { g.tts.whisper("Siaran ke sosial media sudah tidak berjalan. Ucapkan lanjutkan live untuk menyiarkan lagi."); return }
        val now = System.currentTimeMillis()
        if (now - stopPlatformsAskedAt <= 10_000) {
            stopPlatformsAskedAt = 0L
            if (engine.stopPlatforms()) g.tts.whisper("Siaran ke YouTube, TikTok, dan platform lain dihentikan. Live di aplikasi tetap jalan. Ucapkan lanjutkan live untuk menyiarkan lagi, atau akhiri live sekarang untuk selesai.")
        } else {
            stopPlatformsAskedAt = now
            g.tts.whisper("Yakin menghentikan siaran ke sosial media? Live di aplikasi tetap jalan. Ucapkan sekali lagi dalam sepuluh detik.")
        }
    }

    /** Tampilan & brand (Update 2B): adegan, video, presentasi, sponsor, thumbnail otomatis. */
    val showcase: Showcase by lazy { Showcase(context, engine, this, host) }

    /** Fitur tambahan versi 2 (giveaway, kuis, TEMA, penanda, moderator, dll). */
    val extras: LiveExtras by lazy { LiveExtras(context, engine, this) }

    /** Diucapkan ke penonton (TTS ikut siaran). */
    fun publicSay(text: String) = thank(text)

    private val speechListener = object : SpeechHub.Listener {
        override fun onPartial(text: String) { main.post { onSpeech(text, final = false) } }
        override fun onFinal(text: String) { main.post { onSpeech(text, final = true) } }
    }

    /** true setelah benar-benar tersiar (bukan sekadar siaga). */
    private var wentLive = false

    /**
     * [standby] = siaga: kamera, tamu, musik, komentar sudah siap, tapi belum tersiar.
     * Pengingat waktu, pengumuman otomatis, dan kabar "sedang live" ke pengikut baru jalan di [goLive].
     */
    fun start(standby: Boolean = false) {
        startedAt = System.currentTimeMillis()
        LiveBus.clearFeed()
        // live baru: tidak ada sisa pemberitahuan / chat dari live sebelumnya
        LiveBus.clearTikTokChat()
        LiveBus.clearGuestMessages()
        LiveBus.hostNote("")
        LiveBus.directorSuggestion.value = null
        applyStageSettings()
        val f = s.features
        if (f.saweria) {
            host.setSaweria(g.secure.get(SecureStore.SAWERIA_OVERLAY))
            host.setMediaShare(g.secure.get(SecureStore.SAWERIA_MEDIASHARE))
        }
        if (f.music) g.sounds.startMusic(s.music.trackId, s.music.customPath, s.music.loop)
        if (f.guests) g.guests.start(s.guest).also { ok ->
            if (ok) {
                g.guests.onRemotesChanged = { refreshGuestTiles() }
                g.guests.onFrame = { refreshGuestTiles() }
            }
        }
        // komentar & kejadian
        // Like & jumlah penonton datang puluhan kali per detik di TikTok. Kalau setiap kejadian langsung
        // mengubah layar, HP sibuk menggambar ulang dan siaran jadi patah-patah. Jadi keduanya
        // dikumpulkan dulu, lalu diproses sekali per detik. Komentar, hadiah, follow, dll tetap langsung.
        scope.launch { LiveBus.events.collect { e ->
            when (e) {
                is LiveEvent.Like -> {
                    if (e.name.isNotBlank() && s.mutedViewers.none { it.equals(e.name, true) || it.equals(e.userId, true) }) likesBy.merge(e.name, e.count.toLong(), Long::plus)
                    val prev = pendingLikes[e.platform]
                    pendingLikes[e.platform] = if (prev == null) e.copy(userId = "", name = "") else prev.copy(count = prev.count + e.count, total = maxOf(prev.total, e.total))
                }
                is LiveEvent.Viewers -> pendingViewers[e.platform] = e
                else -> runCatching { handle(e) }
            }
        } }
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(1000)
                val likes = pendingLikes.values.toList(); pendingLikes.clear()
                val views = pendingViewers.values.toList(); pendingViewers.clear()
                likes.forEach { runCatching { handle(it) } }
                views.forEach { runCatching { handle(it) } }
            }
        }
        // pengenal suara
        val needSpeech = f.subtitles || f.voiceCommands || f.notesWhisper || f.verseFromScript || f.verseFromVoice || f.lyrics || f.transcript || f.themes || s.assistant.enabled || s.broll.enabled
        if (needSpeech) { g.speech.addListener(speechListener); g.speech.start() }
        loadScript()
        showcase.start()
        scope.launch { housekeepingLoop() }
        if (!standby) goLive()
        else if (f.readinessVoice && !engine.practice) scope.launch {
            kotlinx.coroutines.delay(4000)
            if (!wentLive) g.tts.whisper(PreLiveCheck.run(context, s, duringLive = true).spoken.replace("Silakan mulai live.", "Ucapkan mulai live sekarang kalau sudah siap."))
        }
    }

    /** Dipanggil saat siaran benar-benar dimulai (langsung, atau dari tombol Mulai live sekarang). */
    fun goLive() {
        if (wentLive) return
        wentLive = true
        startedAt = System.currentTimeMillis()
        val f = s.features
        if (f.notesWhisper && script != null) engine.afterIntro(if (f.intro) 1500 else 2000) { whisperNextSentence() }
        connectChats()
        showcase.goLive()
        if (f.startingSoon && !engine.practice) startStartingSoon()
        scope.launch { timerLoop() }
        scope.launch { announcementLoop() }
        extras.start()
        audience.start()
        insight.start()
        insight.onLive()
        if (!engine.practice) g.social.publishLive(true, liveLinks())
        if (s.assistant.enabled) assistant = NataraAssistant(context, { liveInfoText() }, { t -> extras.onSpeech(t, true) || (s.features.voiceCommands && handleCommand(t)) }).also { it.live = true }
    }


    /** Komentar TikTok & YouTube disambungkan saat benar-benar live. */
    private fun connectChats() {
        // TikTok & YouTube
        if (!engine.practice) {
            if (s.enableTikTok) {
                // Pembuat aplikasi: Euler Stream (API key dari Firestore). Pengguna lain: halaman live TikTok.
                // Pengguna tunanetra (pembaca layar aktif): Euler Stream lewat server Natara. Lainnya: halaman live TikTok.
                if (g.social.useEuler) g.euler.connect(s.tiktokUsername.removePrefix("@"), g.secure.get(SecureStore.EULER_API_KEY))
                else if (com.natan.streambynatan.core.ScreenReaderGate.active(context)) {
                    g.euler.connectViaServer(s.tiktokUsername.removePrefix("@"),
                        listOf("https://api.natara-studio.my.id", "https://natara-thumbnail.natara-studio.workers.dev"),
                        allowed = { com.natan.streambynatan.core.ScreenReaderGate.active(context) },
                        fallback = { why ->
                            LiveBus.feed("ℹ️ Komentar TikTok pindah ke pembaca halaman live ($why).")
                            g.tiktok.connect(s.tiktokUsername)
                        })
                }
                else g.tiktok.connect(s.tiktokUsername)
            }
            if (s.enableYouTube) g.ytChat.start(s.youtubeVideoId, g.secure.get(SecureStore.YOUTUBE_API_KEY))
            // Hemat kuota: komentar YouTube hanya dibaca dari kanal utama. Kanal tambahan cukup menyiarkan;
            // komentarnya bisa dibaca lewat halaman chat YouTube (tanpa kuota).
            extraYtChats.forEach { it.stop() }; extraYtChats.clear()
        }
    }

    /** Tautan live untuk dibagikan (YouTube, TikTok, profil). */
    fun liveLinks(): Map<String, String> = buildMap {
        val st = s
        when {
            st.youtubeVideoId.isNotBlank() -> put("youtube", "https://youtube.com/watch?v=${st.youtubeVideoId}")
            st.youtubeChannelUrl.isNotBlank() -> put("youtube", st.youtubeChannelUrl.trimEnd('/') + "/live")
        }
        if (st.tiktokUsername.isNotBlank()) put("tiktok", "https://www.tiktok.com/@${st.tiktokUsername.removePrefix("@")}/live")
    }

    fun stop() {
        if (wentLive) runCatching { extras.stop() }
        if (wentLive) { runCatching { audience.stop() }; runCatching { insight.stop() } }
        if (!engine.practice && wentLive) g.social.publishLive(false, emptyMap())
        g.speech.removeListener(speechListener)
        g.speech.stop()
        g.tiktok.disconnect()
        runCatching { g.euler.disconnect() }
        g.ytChat.stop()
        extraYtChats.forEach { it.stop() }; extraYtChats.clear()
        guestChats.values.forEach { it.stop() }; guestChats.clear()
        g.guests.stop()
        runCatching { showcase.stop() }
        runCatching { review.stop() }; runCatching { broll.stop() }
        runCatching { screenReader.clear() }
        runCatching { assistant?.shutdown() }; assistant = null
        com.natan.streambynatan.accessibility.NataraControlService.liveActive = false
        g.tts.stopWhisper()
        if (wentLive) { recordSummary(); speakSummary() }
        g.local.saveLoyal(loyal)
        g.firebase.syncLoyal(loyal.values.toList())
        scope.cancel()
    }

    fun applyStageSettings() {
        val f = s.features
        stage.transition = s.transition
        stage.tickerText = if (f.ticker) s.ticker.text else ""
        stage.tickerSpeed = s.ticker.speed
        stage.overlayText = if (f.overlayText) s.overlayText else ""
        stage.subtitleScale = s.subtitles.textSize
        if (!f.subtitles) stage.subtitle = ""
        stage.brandOn = f.brandMark
        stage.brandLow = s.enableTikTok && !engine.practice
        stage.clockOn = f.clock
        runCatching { showcase.applyStage() }
        engine.updateMicFx()
        g.mixer.musicGain = s.music.volume
    }

    // ================================================================ kejadian
    private fun say(text: String) {
        if (text.isBlank()) return
        val clean = TextTools.expand(text, s.abbreviations)
        if (s.features.commentsToBroadcast) g.tts.speakPublic(clean) else g.tts.whisper(clean)
    }

    /** Nama penonton untuk diucapkan; kalau TikTok tidak mengirim nama, pakai "seseorang". */
    private fun who(name: String): String = name.trim().ifBlank { "seseorang" }

    private fun thank(text: String) { g.tts.speakPublic(TextTools.expand(text, s.abbreviations)) }

    private fun sfx(id: String) { if (s.features.giftSfx && id.isNotBlank()) g.sounds.play(id, s.giftSfx.volume, s.customSounds) }

    private suspend fun handle(e: LiveEvent) {
        val f = s.features
        if (e.userId.isNotBlank() && s.mutedViewers.any { it.equals(e.name, true) || it.equals(e.userId, true) }) return
        if (wentLive && e !is LiveEvent.Comment) { runCatching { audience.onEvent(e) }; runCatching { insight.onEvent(e) } }
        when (e) {
            is LiveEvent.Comment -> onComment(e)
            is LiveEvent.Gift -> {
                val nm = who(e.name)
                LiveBus.stats { it.copy(coins = it.coins + e.totalCoins) }
                if (e.name.isNotBlank()) supporters.merge(e.name, e.totalCoins.toLong(), Long::plus)
                LiveBus.feed("🎁 $nm: ${e.count}× ${e.giftName} (${e.totalCoins} koin)")
                sfx(if (e.totalCoins >= s.giftSfx.bigThresholdCoins) s.giftSfx.bigSound else s.giftSfx.smallSound)
                if (e.totalCoins >= s.giftSfx.bigThresholdCoins) extras.cue("gift_big", "Hadiah besar dari $nm: ${e.giftName}")
                if (f.thanksGift) thank(TextTools.fill(s.templates.gift, "nama" to nm, "hadiah" to e.giftName, "jumlah" to e.count, "koin" to e.totalCoins))
                checkTargets()
            }
            is LiveEvent.Like -> {
                LiveBus.stats { if (e.platform == Platform.TIKTOK) it.copy(likesTikTok = maxOf(it.likesTikTok + e.count, e.total)) else it.copy(likesYouTube = maxOf(it.likesYouTube, e.total)) }
                if (e.name.isNotBlank()) likesBy.merge(e.name, e.count.toLong(), Long::plus)
                checkTargets()
            }
            is LiveEvent.Follow -> {
                LiveBus.stats { it.copy(follows = it.follows + 1) }
                LiveBus.feed("➕ ${who(e.name)} follow")
                if (s.cues["follow"]?.let { it.vibrate || it.speak || it.sound.isNotBlank() } == true) extras.cue("follow", "${who(e.name)} follow")
                sfx(s.giftSfx.followSound)
                if (f.thanksFollow) thank(TextTools.fill(s.templates.follow, "nama" to who(e.name)))
            }
            is LiveEvent.Subscribe -> {
                LiveBus.stats { it.copy(subscribes = it.subscribes + 1) }
                LiveBus.feed("🔔 ${e.name} subscribe")
                sfx(s.giftSfx.followSound)
                if (f.thanksSubscribe) thank(TextTools.fill(s.templates.subscribe, "nama" to e.name))
            }
            is LiveEvent.Share -> {
                LiveBus.stats { it.copy(shares = it.shares + 1) }
                sfx(s.giftSfx.shareSound)
                LiveBus.feed("📣 ${who(e.name)} membagikan live")
                if (f.thanksShare) thank(TextTools.fill(s.templates.share, "nama" to who(e.name)))
            }
            is LiveEvent.SuperChat -> {
                supporters.merge(e.name, e.micros / 1_000_000L * 10, Long::plus)
                LiveBus.feed("💲 ${e.name}: ${e.amountText} ${e.text}")
                sfx(s.giftSfx.bigSound)
                if (f.thanksGift) thank(TextTools.fill(s.templates.superChat, "nama" to e.name, "jumlah" to e.amountText))
                if (e.text.isNotBlank()) onComment(LiveEvent.Comment(e.platform, e.userId, e.name, e.text))
                if (s.features.commentCard) showCommentCard(e.name, e.text.ifBlank { "Super Chat" }, e.platform.label, "💲 Super Chat ${e.amountText}", 10_000)
            }
            is LiveEvent.Member -> {
                sfx(s.giftSfx.bigSound)
                thank(TextTools.fill(s.templates.member, "nama" to e.name))
            }
            is LiveEvent.Donation -> {
                LiveBus.stats { it.copy(donations = it.donations + e.amount) }
                supporters.merge(e.name, e.amount / 100, Long::plus)
                LiveBus.feed("💝 Saweria ${e.name}: ${e.amountText} ${e.message}")
                if (f.donationCard) {
                    // bunyi notifikasi ikut tersiar (terdengar penonton), lalu kartu muncul & dibacakan
                    g.sounds.play("sfx_notif", maxOf(0.8f, s.giftSfx.volume), s.customSounds)
                    val msg = if (f.profanityFilter) TextTools.censor(e.message, s.profanity).first else e.message
                    showCommentCard(e.name, msg.ifBlank { "Terima kasih atas dukungannya!" }, "Saweria", "💝 Donasi ${e.amountText}", 12_000)
                }
                thank(TextTools.fill(s.templates.saweria, "nama" to e.name, "jumlah" to e.amountText, "pesan" to e.message))
            }
            is LiveEvent.Join -> greet(e.platform, e.userId, e.name, fromComment = false)
            is LiveEvent.Viewers -> {
                LiveBus.stats {
                    val n = if (e.platform == Platform.TIKTOK) it.copy(viewersTikTok = e.count) else it.copy(viewersYouTube = e.count)
                    n.copy(peakViewers = maxOf(n.peakViewers, n.viewers))
                }
                checkTargets()
            }
        }
    }

    private suspend fun onComment(raw: LiveEvent.Comment) {
        val f = s.features
        var text = raw.text.trim()
        if (text.isEmpty()) return
        if (f.profanityFilter) text = TextTools.censor(text, s.profanity).first
        if (f.spamFilter) spamReason(raw.platform.name + ":" + raw.userId.ifBlank { raw.name }, text)?.let { why ->
            LiveBus.feed("🚫 Disaring ($why) · ${raw.name}: ${text.take(60)}")
            return
        }
        val e = raw.copy(text = text)
        recentComments.addLast(e)
        while (recentComments.size > 50) recentComments.pollFirst()
        LiveBus.stats { it.copy(comments = it.comments + 1) }
        commentsBy.merge(e.name, 1, Int::plus)
        synchronized(recentCommenters) { recentCommenters.remove(e.name); recentCommenters.add(0, e.name); while (recentCommenters.size > 30) recentCommenters.removeAt(recentCommenters.size - 1) }
        LiveBus.feed("💬 ${e.platform.label} · ${e.name}: $text")
        if (wentLive) runCatching { insight.onComment(e) }
        greet(e.platform, e.userId, e.name, fromComment = true)
        if (wentLive && audience.onComment(e)) return
        if (extras.onComment(e)) return

        // polling
        poll?.let { p ->
            val opt = text.trim().uppercase().removePrefix("PILIH ").trim()
            val idx = if (opt.length == 1 && opt[0] in 'A'..'Z') opt[0] - 'A' else opt.toIntOrNull()?.minus(1) ?: -1
            if (idx in p.options.indices) { p.votes[e.platform.name + e.userId.ifBlank { e.name }] = idx; return }
        }
        // permohonan doa
        if (f.prayerList) TextTools.startsWithAny(text, s.prayerTriggers)?.let { trig ->
            val body = text.substring(minOf(text.length, trig.length)).trim(' ', ':', ',', '-')
            prayers += Prayer(e.name, body.ifBlank { text })
            LiveBus.feed("🙏 Permohonan doa dari ${e.name}")
            return
        }
        // FAQ
        if (f.faq) s.faq.firstOrNull { item -> TextTools.matchesAny(text, item.keywords) != null }?.let { item ->
            val n = (faqCounts[item] ?: 0) + 1
            faqCounts[item] = n
            pendingFaq = item
            g.tts.whisper("Ada yang tanya ${item.keywords.first()}" + if (n > 1) ", sudah $n kali." else ".")
        }
        // terjemahan
        var readText = text
        if (f.translate) g.translator.translate(text, s.translate.targetLanguage)?.let { (tr, lang) ->
            LiveBus.feed("🌐 ($lang) $tr")
            if (s.translate.readTranslated) readText = tr
        }
        // pertanyaan
        if (f.questionQueue && TextTools.isQuestion(text, s.questionWords)) {
            questions += Question(e.platform, e.name, readText)
            LiveBus.stats { it.copy(questions = it.questions + 1) }
            LiveBus.announce("Pertanyaan baru dari ${e.name}. ${questions.size} di antrean")
            if (s.cues["question_new"]?.let { it.vibrate || it.speak || it.sound.isNotBlank() } == true) extras.cue("question_new", "Pertanyaan baru dari ${e.name}")
            return
        }
        // komentar biasa tetap dibacakan (komentar dari channel tamu disebut channelnya)
        if (holding || currentQuestion != null) { if (f.missedSummary) missed += e.copy(text = readText); return }
        val prefix = if (e.channel.isNotBlank()) "Komentar dari channel ${e.channel}. " else ""
        if (f.readComments && !g.mixer.isSpeaking) say(prefix + TextTools.fill(s.templates.comment, "nama" to e.name, "pesan" to readText))
        else if (f.missedSummary) missed += e.copy(text = readText)
    }

    /** Sapaan penonton baru & penonton setia. */
    private fun greet(platform: Platform, userId: String, name: String, fromComment: Boolean) {
        if (name.isBlank()) return
        val key = platform.name + ":" + userId.ifBlank { name }
        if (!seenThisLive.add(key)) return
        if (wentLive) runCatching { insight.recall(key, name) }
        val prev = loyal[key]
        val visits = (prev?.visits ?: 0) + 1
        loyal[key] = LoyalViewer(key, name, visits, System.currentTimeMillis())
        val f = s.features
        if (prev != null && visits >= 2) {
            if (f.loyalGreeting) thank(TextTools.fill(s.templates.loyal, "nama" to name, "jumlah" to visits))
        } else if (fromComment) {
            LiveBus.stats { it.copy(newViewers = it.newViewers + 1) }
            if (wentLive) runCatching { insight.onNewViewer() }
            if (f.newViewerGreeting) thank(TextTools.fill(s.templates.newViewer, "nama" to name))
        }
    }

    private fun checkTargets() {
        if (!s.features.targets) return
        val st = LiveBus.stats.value
        val t = s.targets
        fun hit(key: String, label: String, value: Long, target: Int) {
            if (target > 0 && value >= target && reachedTargets.add(key)) {
                thank(TextTools.fill(s.templates.targetReached, "target" to label))
                sfx(s.giftSfx.bigSound)
                stage.show("banner_target", BannerItem("🎉 Target $label tercapai!"), 6000)
            }
        }
        hit("likes_tt", "${t.likes} like TikTok", st.likesTikTok, t.likes)
        hit("likes_yt", "${t.likes} like YouTube", st.likesYouTube, t.likes)
        hit("coins", "${t.coins} koin", st.coins, t.coins)
        hit("viewers_tt", "${t.viewers} penonton TikTok", st.viewersTikTok.toLong(), t.viewers)
        hit("viewers_yt", "${t.viewers} penonton YouTube", st.viewersYouTube.toLong(), t.viewers)
        if (t.combined) {
            hit("likes_all", "${t.likes} like gabungan", st.likes, t.likes)
            hit("viewers_all", "${t.viewers} penonton gabungan", st.viewers.toLong(), t.viewers)
        }
    }

    // ================================================================ aksi (tombol, jendela mengambang, perintah suara)
    fun nextQuestion() {
        g.recordings.endMoment()
        currentQuestion = null
        val q = questions.firstOrNull()
        if (q == null) { g.tts.whisper("Antrean pertanyaan kosong."); flushMissedHint(); return }
        questions.remove(q)
        currentQuestion = q
        holding = false
        g.recordings.beginMoment(q.text, "question")
        say(TextTools.fill(s.templates.question, "nama" to q.name, "pesan" to q.text))
        LiveBus.announce("Pertanyaan dari ${q.name}. Sisa ${questions.size}")
    }

    fun repeatQuestion() { currentQuestion?.let { say(TextTools.fill(s.templates.question, "nama" to it.name, "pesan" to it.text)) } ?: g.tts.whisper("Belum ada pertanyaan yang aktif.") }

    fun toggleHold() {
        holding = !holding
        g.tts.whisper(if (holding) "Ditahan. Komentar ditampung dulu." else "Lanjut.")
    }

    /** Selesai menjawab pertanyaan: komentar biasa kembali dibacakan. */
    fun finishQuestion() {
        if (currentQuestion == null) { g.tts.whisper("Tidak ada pertanyaan yang sedang dijawab."); return }
        g.recordings.endMoment()
        currentQuestion = null
        g.tts.whisper("Selesai. Komentar dibacakan lagi.")
        flushMissedHint()
    }

    fun skipQuestion() {
        val q = currentQuestion ?: questions.firstOrNull()
        if (q == null) { g.tts.whisper("Tidak ada pertanyaan."); return }
        if (q == currentQuestion) { currentQuestion = null } else questions.remove(q)
        g.tts.whisper("Dilewati.")
    }

    private fun flushMissedHint() { if (missed.isNotEmpty()) g.tts.whisper("Ada ${missed.size} komentar yang terlewat.") }

    /** Ringkasan komentar yang terlewat saat menjawab pertanyaan atau saat ditahan. */
    fun missedSummary() {
        val list = missed.toList(); missed.clear()
        if (list.isEmpty()) { g.tts.whisper("Tidak ada komentar yang terlewat."); return }
        val cats = linkedMapOf(
            "minta lagu" to listOf("lagu", "nyanyi", "musik"),
            "bertanya soal jadwal" to listOf("jadwal", "kapan", "jam berapa"),
            "minta didoakan" to listOf("doa", "doakan"),
            "menyapa" to listOf("halo", "hai", "salam", "selamat", "shalom", "syalom"),
            "memuji" to listOf("keren", "mantap", "bagus", "berkat", "amin"),
        )
        val parts = cats.mapNotNull { (label, kw) ->
            val n = list.count { c -> kw.any { TextTools.normalize(c.text).contains(it) } }
            if (n > 0) "$n orang $label" else null
        }
        val names = list.map { it.name }.distinct().take(5).joinToString(", ")
        g.tts.whisper("Ada ${list.size} komentar. " + (if (parts.isNotEmpty()) parts.joinToString(", ") + ". " else "") + "Dari $names.")
    }

    fun readNextPrayer() {
        if (prayerIndex >= prayers.size) { g.tts.whisper(if (prayers.isEmpty()) "Belum ada permohonan doa." else "Semua permohonan doa sudah dibacakan."); return }
        val p = prayers[prayerIndex++]
        g.tts.whisper("Dari ${p.name}: ${p.text}")
    }

    fun readAllPrayers() {
        if (prayers.isEmpty()) { g.tts.whisper("Belum ada permohonan doa."); return }
        prayers.drop(prayerIndex).forEach { g.tts.whisper("Dari ${it.name}: ${it.text}") }
        prayerIndex = prayers.size
    }

    fun topSupporters(show: Boolean = true) {
        val top = supporters.entries.sortedByDescending { it.value }.take(3)
        val text = if (top.isEmpty()) "Belum ada pendukung dengan gift hari ini."
        else "Pendukung teratas hari ini: " + top.joinToString(", ") { "${it.key} ${it.value} koin" } + "."
        thank(text)
        if (show && top.isNotEmpty()) stage.show("full_leader", CardItem(top.mapIndexed { i, e -> "${i + 1}. ${e.key} — ${e.value} koin" }.joinToString("\n"),
            "Terima kasih atas dukungannya!", s.faqCard, header = "Pendukung teratas"), 10_000)
    }

    /** Hasil polling terakhir (untuk perintah "hasil polling"). */
    @Volatile var lastPollResult = ""

    /** Penonton paling sering hadir: (nama, jumlah kehadiran). */
    fun loyalTop(n: Int): List<Pair<String, Int>> = loyal.values.sortedByDescending { it.visits }.take(n).map { it.name to it.visits }

    fun startPoll(question: String, options: List<String>) {
        val opts = options.filter { it.isNotBlank() }.take(6)
        if (opts.size < 2) return
        poll = Poll(question, opts)
        val letters = opts.mapIndexed { i, o -> "${'A' + i}. $o" }
        thank("Polling: $question. " + letters.joinToString(". ") + ". Ketik hurufnya di komentar.")
        stage.show("poll", BannerItem("📊 $question\n" + letters.joinToString("   ")), s.pollDurationSec * 1000L)
        main.postDelayed({ finishPoll() }, s.pollDurationSec * 1000L)
    }

    fun finishPoll() {
        val p = poll ?: return
        poll = null
        val counts = p.options.indices.map { i -> p.votes.values.count { it == i } }
        val total = counts.sum()
        val lines = p.options.mapIndexed { i, o -> "${'A' + i}. $o: ${counts[i]} suara" }
        val win = counts.indices.maxByOrNull { counts[it] } ?: 0
        val result = if (total == 0) "Polling selesai, belum ada suara." else "Hasil polling: ${p.options[win]} menang dengan ${counts[win]} dari $total suara."
        if (s.features.pollResultsPublic) thank(result)
        if (s.features.pollResultsWhisper) g.tts.whisper("Hasil polling ${p.question}. " + lines.joinToString(". ") + ".")
        lastPollResult = result + " " + lines.joinToString(". ")
        stage.show("full_poll", CardItem(lines.joinToString("\n"), "Total $total suara", s.faqCard, header = p.question), 10_000)
    }

    fun showQr(show: Boolean) {
        if (!show) { stage.hide("qr"); return }
        val link = s.saweria.pageLink
        if (link.isBlank()) { g.tts.whisper("Link Saweria belum diisi di pengaturan."); return }
        stage.show(if (s.qrStyle.size == "full") "full_qr" else "qr", QrItem(link, s.qrStyle), s.qrStyle.durationSec * 1000L)
    }

    fun showOffering(show: Boolean) {
        val o = s.offering
        if (!show) { stage.hide("offering"); stage.hide("full_offering"); return }
        val bmp = loadBitmap(o.imagePath)
        if (bmp == null && o.text.isBlank()) { g.tts.whisper("Gambar persembahan belum dipilih."); return }
        val item = if (bmp != null) ImageItem(bmp, o.size, o.position, o.text) else BannerItem(o.text)
        stage.show(if (o.size == "full") "full_offering" else "offering", item, o.durationSec * 1000L)
    }

    /** Menampilkan jawaban dari pertanyaan yang sering ditanyakan (gambar/TTS/keduanya). */
    fun showFaqAnswer() {
        val item = pendingFaq ?: run { g.tts.whisper("Belum ada pertanyaan berulang yang dikenali."); return }
        pendingFaq = null
        if (item.mode != "tts") {
            val bmp = loadBitmap(item.imagePath)
            if (bmp != null) stage.show("full_faq", ImageItem(bmp, "full", "center", item.answer), 12_000)
            else stage.show("full_faq", CardItem(item.answer, item.keywords.first(), s.faqCard, header = "Jawaban"), 12_000)
        }
        if (item.mode != "image") thank(item.answer)
    }

    fun hideOverlays() { stage.hideAll() }

    fun announceTime() {
        val m = (System.currentTimeMillis() - startedAt) / 60000
        g.tts.whisper("Sudah live $m menit.")
    }

    // ================================================================ suara & naskah
    private fun onSpeech(text: String, final: Boolean) {
        val f = s.features
        lastSpeechAt = System.currentTimeMillis()
        // mikrofon mati: perintah suara tetap jalan, tapi tidak ada yang tampil/tercatat di siaran
        val muted = !LiveBus.stats.value.micOn
        if (f.subtitles && !muted) { stage.subtitle = text; main.removeCallbacks(clearSubtitle); main.postDelayed(clearSubtitle, if (final) 3500 else 5000) }
        if (wentLive) runCatching { insight.onSpeech(text, final) }
        if (final && f.transcript && !muted) {
            val sec = (System.currentTimeMillis() - startedAt) / 1000
            transcript.append(String.format("[%02d:%02d] ", sec / 60, sec % 60)).append(text).append('\n')
        }
        if (wentLive && assistant?.onSpeech(text, final) == true) return
        if (final && extras.onSpeech(text, final)) return
        if (final && f.voiceCommands && handleCommand(text)) return
        if (wentLive && f.pdfReader) runCatching { activeReader()?.onHostSpeech(final) }
        if (f.notesWhisper) followScript(text, final)
        if (muted) return
        if (final && s.broll.enabled && activeReader() == null && assistant?.reading != true) runCatching { broll.onPhrase(text) }
        if (f.verseFromScript) verseFromScript(text)
        if (f.verseFromVoice && engine.mode != LiveMode.SCREEN) verseFromVoice(text, final)
        if (f.lyrics) followLyrics(text)
    }

    private val clearSubtitle = Runnable { stage.subtitle = "" }

    /** Akhiri live lewat suara: harus diucapkan dua kali dalam 10 detik, supaya tidak berhenti tanpa sengaja. */
    private var endAskedAt = 0L
    private fun requestEndByVoice() {
        val now = System.currentTimeMillis()
        if (now - endAskedAt <= 10_000) {
            endAskedAt = 0L
            g.tts.whisper("Mengakhiri live.")
            com.natan.streambynatan.live.LiveService.stop(context)
        } else {
            endAskedAt = now
            g.tts.whisper("Yakin mengakhiri live? Ucapkan akhiri live sekarang sekali lagi dalam sepuluh detik.")
        }
    }

    // ================================================================ kartu komentar & saringan
    /** Alasan komentar disaring (link, judi/promosi, banjir komentar, pengulangan), atau null kalau aman. */
    private fun spamReason(who: String, text: String): String? {
        val lower = text.lowercase()
        if (Regex("(https?://|www\\.|\\b[a-z0-9-]+\\.(com|net|org|xyz|id|co|io|me|ly|vip|site|online|top|link|asia|bet)\\b|bit\\.ly|t\\.me/|wa\\.me/)").containsMatchIn(lower)) return "link"
        val words = " " + TextTools.normalize(text) + " "
        if (s.blockedWords.any { w -> val k = TextTools.normalize(w); k.isNotEmpty() && words.contains(" $k ") }) return "kata terlarang"
        val now = System.currentTimeMillis()
        val times = spamTimes.getOrPut(who) { ArrayDeque() }
        synchronized(times) {
            times.addLast(now)
            while (times.isNotEmpty() && now - times.first() > 10_000) times.removeFirst()
            if (times.size > 5) return "terlalu cepat"
        }
        val last = spamLast[who]
        spamLast[who] = lower to now
        if (last != null && last.first == lower && now - last.second < 60_000) return "diulang"
        if (Regex("(.)\\1{9,}").containsMatchIn(lower)) return "huruf diulang"
        return null
    }

    /** Menampilkan kartu komentar putih khas Natara di layar siaran. */
    fun showCommentCard(name: String, text: String, platform: String, label: String = "", durationMs: Long = 10_000) {
        stage.show(COMMENT_CARD, com.natan.streambynatan.overlay.CommentCardItem(name, text.take(220), platform, label), durationMs)
    }

    fun showLastComment() {
        val c = recentComments.peekLast() ?: run { g.tts.whisper("Belum ada komentar."); return }
        showCommentCard(c.name, c.text, c.platform.label)
        g.tts.whisper("Komentar ${c.name} ditampilkan.")
    }

    fun hideCommentCard() { stage.hide(COMMENT_CARD) }

    private fun showCommentFrom(nameSpoken: String) {
        if (nameSpoken.isBlank()) { g.tts.whisper("Sebutkan nama penontonnya. Misalnya: tampilkan komentar dari Budi."); return }
        val want = TextTools.normalize(nameSpoken)
        val wantWords = want.split(' ').filter { it.isNotBlank() }
        val c = recentComments.descendingIterator().asSequence().firstOrNull { cm ->
            val n = TextTools.normalize(cm.name)
            n.contains(want) || want.contains(n) || wantWords.any { w -> w.length >= 3 && n.split(' ').any { it.startsWith(w) || w.startsWith(it) && it.length >= 3 } }
        }
        if (c == null) { g.tts.whisper("Komentar dari $nameSpoken tidak ditemukan."); return }
        showCommentCard(c.name, c.text, c.platform.label)
        g.tts.whisper("Komentar ${c.name} ditampilkan.")
    }

    // ================================================================ Segera Dimulai
    fun startStartingSoon() {
        val cfg = s.startingSoon
        val ms = cfg.minutes.coerceIn(1, 30) * 60_000L
        stage.show(STARTING_SOON, com.natan.streambynatan.overlay.StartingSoonItem(cfg.title, cfg.subtitle, System.currentTimeMillis() + ms, com.natan.streambynatan.overlay.Brand.current().logo ?: stage.logo))
        main.removeCallbacks(startingSoonEnd)
        main.postDelayed(startingSoonEnd, ms)
        g.tts.whisper("Layar Segera Dimulai tampil ${cfg.minutes} menit. Ucapkan lewati hitung mundur kalau mau langsung mulai.")
    }

    private val startingSoonEnd = Runnable { endStartingSoon() }

    fun endStartingSoon() {
        main.removeCallbacks(startingSoonEnd)
        if (!stage.isShowing(STARTING_SOON)) return
        stage.hide(STARTING_SOON)
        g.tts.whisper("Hitung mundur selesai. Kamera tampil.")
    }

    /** Pengenal sering memotong satu kalimat jadi beberapa hasil; perintah yang sama tidak dijalankan dua kali dalam 2,5 detik. */
    private var lastCmd = ""
    private var lastCmdAt = 0L

    /** Perintah dari operator jarak jauh (teks), dijalankan sama seperti perintah suara. */
    fun runTextCommand(text: String): Boolean { lastCmd = ""; return handleCommand(text) }

    /** Kata penyambung untuk beberapa perintah dalam satu kalimat. */
    private val joiners = Regex("\\s+(?:lalu|terus|kemudian|habis itu|setelah itu|sesudah itu|sekalian|sambil)\\s+")

    private fun handleCommand(text: String): Boolean {
        if (s.features.multiCommand) {
            val parts = text.split(joiners).map { it.trim() }.filter { it.isNotBlank() }
            if (parts.size > 1) {
                val volumeWords = listOf("persen", "kecilkan", "keraskan", "besarkan", "pelankan", "volume")
                val found = parts.filter { p -> matchCommand(p) != null || volumeWords.any { p.lowercase().contains(it) } }
                if (found.size >= 2) {
                    found.forEachIndexed { i, p -> main.postDelayed({ lastCmd = ""; handleSingleCommand(p) }, i * 900L) }
                    return true
                }
            }
        }
        return handleSingleCommand(text)
    }

    /** Perintah yang cocok dengan kalimat: (aksi, sisa kalimat), atau null. Dipakai juga oleh mode latihan. */
    fun matchCommand(text: String): Pair<String, String>? = Companion.match(text, s.voiceCommands)

    companion object {
        fun match(text: String, commands: Map<String, List<String>>): Pair<String, String>? {
            val spoken = TextTools.voiceNormalize(text)
            if (spoken.isEmpty()) return null
            var bestAction = ""; var bestEnd = -1; var bestLen = 0
            for ((action, phrases) in commands) for (p in phrases) {
                val words = TextTools.voiceNormalize(p)
                if (words.size <= bestLen) continue
                val end = TextTools.voiceFind(spoken, words)
                if (end >= 0) { bestAction = action; bestEnd = end; bestLen = words.size }
            }
            if (bestAction.isEmpty()) return null
            return bestAction to spoken.drop(bestEnd).joinToString(" ").trim()
        }
    }

    private fun handleSingleCommand(text: String): Boolean {
        val spoken = TextTools.voiceNormalize(text)
        if (spoken.isEmpty()) return false
        // cari kalimat perintah yang paling panjang & cocok (supaya "lewati hitung mundur" tidak dianggap "lewati")
        var bestAction = ""; var bestEnd = -1; var bestLen = 0
        for ((action, phrases) in s.voiceCommands) for (p in phrases) {
            val words = TextTools.voiceNormalize(p)
            if (words.size <= bestLen) continue
            val end = TextTools.voiceFind(spoken, words)
            if (end >= 0) { bestAction = action; bestEnd = end; bestLen = words.size }
        }
        if (bestAction.isEmpty()) {
            // pengatur volume lewat suara: "musik 50 persen", "kecilkan musik", "keraskan tamu"
            Volumes.fromSpeech(spoken)?.let { msg ->
                val now = System.currentTimeMillis()
                if (lastCmd == "volume" && now - lastCmdAt < 2500) return true
                lastCmd = "volume"; lastCmdAt = now
                g.tts.whisper(msg); return true
            }
            // kalimat perintah FAQ yang bisa diatur sendiri
            if (s.faqCommandPhrases.any { TextTools.voiceFind(spoken, TextTools.voiceNormalize(it)) >= 0 }) { showFaqAnswer(); return true }
            return false
        }
        val now = System.currentTimeMillis()
        if (bestAction == lastCmd && now - lastCmdAt < 2500) return true
        lastCmd = bestAction; lastCmdAt = now
        val rest = spoken.drop(bestEnd).joinToString(" ").trim()
        runCommand(bestAction, rest)
        return true
    }

    /** Menjalankan satu aksi perintah suara + konfirmasi suara pelan ke host (tidak terdengar penonton). */
    private fun runCommand(action: String, rest: String) {
        fun ok(msg: String) = g.tts.whisper(msg)
        when (action) {
            "next_question" -> nextQuestion()
            "repeat_question" -> {
                // sedang membaca layar/PDF: "ulangi" mengulang kalimat, "ulangi dari …" dari kata itu;
                // sedang review komentar: komentar dibacakan lagi
                val reader = activeReader()
                when {
                    reader != null && currentQuestion == null -> if (rest.startsWith("dari ")) reader.repeatFrom(rest) else reader.repeat()
                    review.active && currentQuestion == null -> review.read()
                    else -> repeatQuestion()
                }
            }
            // ---------------- saran B-roll dari ucapan
            "screen_start" -> main.post { openActivity(com.natan.streambynatan.ui.MainActivity.ACTION_SHARE_SCREEN, "Membuka berbagi layar. Tekan Mulai sekarang.") }
            "yt_webchat" -> main.post { openActivity(com.natan.streambynatan.ui.MainActivity.ACTION_YT_CHAT, "Membuka chat YouTube. Geser dengan TalkBack untuk membaca komentar.") }
            "share_link" -> main.post { openActivity(com.natan.streambynatan.ui.MainActivity.ACTION_SHARE_LINK, "Membuka pilihan bagikan link live.") }
            "stop_platforms" -> main.post { requestStopPlatforms() }
            "broll_accept" -> broll.accept()
            "broll_skip" -> broll.skip()
            "broll_on" -> { g.settings.update { it.copy(broll = it.broll.copy(enabled = true)) }; ok("Saran B-roll menyala.") }
            "broll_off" -> { g.settings.update { it.copy(broll = it.broll.copy(enabled = false)) }; broll.stop(); ok("Saran B-roll mati.") }
            "broll_hide" -> { broll.hide(); ok("B-roll ditutup.") }
            // ---------------- review komentar
            "review_show" -> review.showNextUnseen()
            "review_next" -> review.next()
            "review_prev" -> review.previous()
            "review_close" -> review.close()
            "review_repeat" -> review.read()
            // ---------------- pembaca layar & berbagi layar
            "screen_read" -> screenReader.readScreen("all")
            "screen_read_top" -> screenReader.readScreen("top")
            "screen_read_bottom" -> screenReader.readScreen("bottom")
            "screen_read_more" -> screenReader.readMore()
            "screen_read_from" -> screenReader.readFrom(rest)
            "screen_stop" -> main.post { stopScreenShareAndReturn() }
            // ---------------- pembaca PDF
            "pdf_read" -> showcase.pdfReader.startPage()
            "pdf_repeat" -> reader().repeat()
            "pdf_back" -> reader().back(1)
            "pdf_back2" -> reader().back(2)
            "pdf_back3" -> reader().back(3)
            "pdf_back5" -> reader().back(5)
            "pdf_next" -> reader().next()
            "pdf_paragraph" -> reader().repeatParagraph()
            "pdf_from" -> reader().repeatFrom(rest)
            "pdf_top" -> reader().fromTop()
            "pdf_pause" -> reader().pause()
            "pdf_resume" -> reader().resume()
            "pdf_stop" -> reader().stop()
            "pdf_slower" -> reader().changeRate(-0.1f)
            "pdf_faster" -> reader().changeRate(0.1f)
            "pdf_where" -> reader().where()
            "hold_question" -> toggleHold()
            "skip_question" -> skipQuestion()
            "finish_question" -> finishQuestion()
            "go_live" -> main.post { if (!engine.goLive()) ok(if (engine.standby) "Belum bisa mulai." else "Kamu sudah live.") }
            "end_live" -> main.post { requestEndByVoice() }
            "missed_summary" -> missedSummary()
            "top_supporters" -> topSupporters()
            "read_prayers" -> readNextPrayer()
            "show_qr" -> { showQr(true); ok("Kode QR ditampilkan.") }
            "hide_qr" -> { showQr(false); ok("Kode QR ditutup.") }
            "show_offering" -> { showOffering(true); ok("Info persembahan ditampilkan.") }
            "hide_offering" -> { showOffering(false); ok("Info persembahan ditutup.") }
            "show_answer" -> showFaqAnswer()
            "hide_overlay" -> { hideOverlays(); ok("Tampilan ditutup.") }
            "next_point" -> nextPoint()
            "camera_front" -> { engine.switchFrontBack(true); ok("Kamera depan.") }
            "camera_back" -> { engine.switchFrontBack(false); ok("Kamera belakang.") }
            "switch_camera" -> if (rest.isNotBlank() && engine.switchTo(rest)) ok("Pindah ke $rest.") else ok(if (rest.isBlank()) "Sebutkan nama kameranya." else "Kamera $rest tidak ditemukan.")
            "mic_off" -> { engine.setMic(false); ok("Mikrofon dimatikan. Perintah suara tetap aktif.") }
            "mic_on" -> { engine.setMic(true); ok("Mikrofon menyala.") }
            "poll_result" -> finishPoll()
            "live_time" -> announceTime()
            "live_status" -> speakLiveStatus()
            "music_toggle" -> if (g.sounds.musicPlaying) { g.sounds.stopMusic(); ok("Musik dihentikan.") } else { g.sounds.startMusic(s.music.trackId, s.music.customPath, true); ok("Musik diputar.") }
            "pause_screen" -> { engine.setPaused(true); ok("Layar dijeda.") }
            "resume_screen" -> { engine.setPaused(false); ok("Layar dibuka lagi.") }
            "giveaway_draw" -> extras.drawWinner()
            "quiz_next" -> extras.nextQuiz()
            "next_song" -> extras.nextSong()
            "rundown_next" -> extras.nextRundown()
            "show_last_comment" -> showLastComment()
            "show_comment_from" -> showCommentFrom(rest)
            "hide_comment" -> { stage.hide(COMMENT_CARD); ok("Komentar ditutup.") }
            "skip_countdown" -> if (stage.isShowing(STARTING_SOON)) { endStartingSoon(); ok("Hitung mundur dilewati.") } else ok("Tidak ada hitung mundur.")
            "readiness" -> { ok("Memeriksa kesiapan."); scope.launch { g.tts.whisper(PreLiveCheck.run(context, s, duringLive = true).spoken) } }
            "director_on" -> { engine.directorManual = false; feature { it.copy(director = true) }; ok("Sutradara otomatis menyala.") }
            "director_off" -> { feature { it.copy(director = false) }; engine.dismissDirectorSuggestion(); ok("Sutradara dimatikan.") }
            "director_accept" -> if (LiveBus.directorSuggestion.value != null) { engine.applyDirector(); ok("Pindah.") } else ok("Tidak ada saran sutradara.")
            "director_reject" -> { engine.dismissDirectorSuggestion(); ok("Saran diabaikan.") }
            "pip_on" -> { feature { it.copy(pipCameras = true) }; ok("Kamera kecil ditampilkan.") }
            "pip_off" -> { feature { it.copy(pipCameras = false) }; ok("Kamera kecil ditutup.") }
            "voice_change" -> {
                val map = linkedMapOf("perempuan" to "female", "wanita" to "female", "cewek" to "female", "laki" to "male", "pria" to "male", "cowok" to "male",
                    "anak" to "child", "kakek" to "grandpa", "nenek" to "grandma", "bapak" to "father", "ayah" to "father", "ibu" to "mother", "mama" to "mother",
                    "robot" to "robot", "gema" to "echo", "telepon" to "phone", "asli" to "none", "normal" to "none")
                val id = map.entries.firstOrNull { rest.contains(it.key) }?.value
                if (id == null) ok("Sebutkan suaranya, misalnya ubah suara jadi perempuan.")
                else { g.settings.update { it.copy(micFx = it.micFx.copy(voiceChanger = id)) }; engine.updateMicFx(); ok(if (id == "none") "Suara kembali asli." else "Suara diubah.") }
            }
            "studio_voice" -> {
                val id = when { rest.contains("radio") -> "radio"; rest.contains("podcast") -> "podcast"; rest.contains("panggung") -> "panggung"; rest.contains("alami") || rest.contains("normal") || rest.contains("asli") -> "alami"; else -> null }
                if (id == null) ok("Pilih: suara radio, podcast, panggung, atau alami.")
                else { g.settings.update { it.copy(micFx = it.micFx.copy(studioPreset = id)) }; engine.updateMicFx(); ok("Suara $id.") }
            }
            "guest_onstage" -> g.guests.bringNextOnStage()?.let { ok("$it naik ke panggung.") } ?: ok("Tidak ada tamu di belakang panggung.")
            "monitor_on" -> { g.settings.update { it.copy(micFx = it.micFx.copy(monitorSelf = true)) }; engine.updateMicFx(); ok("Kamu mendengar suara siaran lengkap.") }
            "monitor_off" -> { g.settings.update { it.copy(micFx = it.micFx.copy(monitorSelf = false)) }; engine.updateMicFx(); ok("Suara siaran tidak diperdengarkan lagi.") }
            "scene" -> showcase.sceneFromSpeech(rest)
            "scene_save" -> showcase.saveSceneNow(rest)
            "sponsor_break" -> showcase.sponsorBreak()
            "video_play" -> showcase.playVideoByName(rest)
            "video_stop" -> showcase.stopVideo()
            "pres_next" -> showcase.presentation.next()
            "pres_prev" -> showcase.presentation.prev()
            "pres_goto" -> when {
                rest.contains("pertama") -> showcase.presentation.first()
                rest.contains("terakhir") -> showcase.presentation.last()
                else -> Presentation.pageFromSpeech(rest)?.let { showcase.presentation.goTo(it) } ?: ok("Sebutkan nomor halamannya.")
            }
            "pres_first" -> showcase.presentation.first()
            "pres_last" -> showcase.presentation.last()
            "pres_down" -> showcase.presentation.scroll(true)
            "pres_up" -> showcase.presentation.scroll(false)
            "pres_where" -> showcase.presentation.whereAmI()
            "pres_close" -> showcase.closePresentation()
            "thumbnail_now" -> showcase.thumbnailNow()
            // ---------------- Update 2C
            "celebrate" -> audience.celebrate(if (rest.isNotBlank()) "🎉 " + rest.replaceFirstChar { it.uppercase() } else "🎉 Terima kasih semuanya!")
            "loyal_board" -> audience.showLoyalBoard()
            "birthday" -> rest.removePrefix("untuk ").removePrefix("buat ").trim().takeIf { it.isNotBlank() }
                ?.let { n -> audience.birthdayCard(n.split(' ').joinToString(" ") { w -> w.replaceFirstChar { c -> c.uppercase() } }) } ?: ok("Sebutkan namanya, misalnya: ucapkan ulang tahun untuk Budi.")
            "show_product" -> audience.productFromSpeech(rest)
            "hide_product" -> audience.hideProduct()
            "read_orders" -> audience.readOrders()
            "new_viewer_summary" -> insight.summaryForNewViewers()
            "mood_report" -> insight.moodReport()
            "highlight" -> { insight.highlight(rest.ifBlank { "Ditandai host" }); ok("Momen ditandai.") }
            "chapter" -> { insight.chapter(rest.ifBlank { "Bagian baru" }.replaceFirstChar { it.uppercase() }); ok("Bab baru: ${rest.ifBlank { "bagian baru" }}.") }
            "poll_results" -> ok(lastPollResult.ifBlank { "Belum ada hasil polling." })
            "resume_live" -> main.post { if (!engine.resumeAfterDrop()) ok("Siaran tidak sedang dijeda karena internet.") }
            else -> ok("Perintah belum dikenal.")
        }
    }

    private fun feature(block: (com.natan.streambynatan.data.FeatureToggles) -> com.natan.streambynatan.data.FeatureToggles) =
        g.settings.update { it.copy(features = block(it.features)) }

    /** "Status live": durasi, penonton per platform, sambungan, baterai, suhu. */
    private fun speakLiveStatus() {
        val st = LiveBus.stats.value
        val parts = mutableListOf<String>()
        if (engine.standby) parts += "Masih siaga, belum tersiar."
        else parts += "Sudah live ${(System.currentTimeMillis() - startedAt) / 60000} menit."
        if (s.enableTikTok) parts += "TikTok ${st.viewersTikTok} penonton, ${st.tiktokState}."
        if (s.enableYouTube) parts += "YouTube ${st.viewersYouTube} penonton, ${st.youtubeState}."
        st.extraStates.forEach { (id, state) -> parts += "${s.extraTargets().firstOrNull { it.id == id }?.name ?: id} $state." }
        parts += "Internet ${st.network.lowercase()}."
        if (st.battery >= 0) parts += "Baterai ${st.battery} persen."
        if (st.temperatureC > 0) parts += "Suhu ${st.temperatureC.toInt()} derajat" + when {
            st.temperatureC >= 45 -> ", panas sekali."
            st.temperatureC >= 40 -> ", agak panas."
            else -> ", aman."
        }
        if (!st.micOn) parts += "Mikrofon sedang mati."
        g.tts.whisper(parts.joinToString(" "))
    }

    private fun loadScript() {
        val note = s.notes.firstOrNull { it.id == s.activeNoteId } ?: s.notes.firstOrNull()
        script = note?.let { ParsedScript(it) }
        scriptPos = 0
    }

    /** Naskah dibisikkan pelan satu kalimat, lalu menunggu sampai kamu selesai mengucapkannya. */
    private fun whisperNextSentence() {
        val sc = script ?: return
        if (scriptPos >= sc.segments.size) { g.tts.whisper("Naskah selesai."); return }
        val seg = sc.segments[scriptPos]
        if (seg is ParsedScript.Seg.Heading) {
            g.recordings.beginMoment(seg.text, "point")
            extras.onPoint(seg.text)
            g.tts.whisper("Poin: ${seg.text}", s.tts.scriptRate)
            scriptPos++
            main.postDelayed({ whisperNextSentence() }, 600)
            return
        }
        val text = if (seg is ParsedScript.Seg.Verse) "${seg.ref}. ${seg.text}" else seg.text
        scriptWaiting = false
        g.tts.whisper(text, s.tts.scriptRate) { main.post { scriptWaiting = true } }
    }

    private fun followScript(spoken: String, final: Boolean) {
        val sc = script ?: return
        if (!scriptWaiting || scriptPos >= sc.segments.size) return
        val target = sc.segments[scriptPos].text
        val last = TextTools.lastWords(target, 2).joinToString(" ")
        val done = TextTools.normalize(spoken).contains(last) || (final && TextTools.overlap(spoken, target) >= 0.5f)
        if (done) { scriptWaiting = false; scriptPos++; main.postDelayed({ whisperNextSentence() }, 300) }
    }

    fun nextPoint() {
        val sc = script ?: return
        val next = sc.headings.firstOrNull { it > scriptPos }
        if (next == null) { g.tts.whisper("Sudah poin terakhir."); return }
        g.tts.stopWhisper()
        scriptPos = next
        whisperNextSentence()
    }

    fun nextSentence() {
        val sc = script ?: return
        if (scriptPos < sc.segments.size) scriptPos++
        g.tts.stopWhisper(); whisperNextSentence()
    }

    /** Ayat dari naskah: muncul saat disebut, hilang saat kata terakhir ayat selesai dibaca. */
    private fun verseFromScript(spoken: String) {
        val sc = script ?: return
        val cur = activeVerse
        if (cur == null) {
            val v = sc.findVerse(spoken) ?: return
            activeVerse = v
            showVerse(v.ref, v.text, cardBg())
            main.removeCallbacks(verseSafetyHide); main.postDelayed(verseSafetyHide, 90_000)
        } else {
            val last = TextTools.lastWords(cur.text, 3).joinToString(" ")
            if (last.isNotBlank() && TextTools.normalize(spoken).contains(last)) hideVerse()
        }
    }

    private val verseSafetyHide = Runnable { hideVerse() }

    private fun hideVerse() {
        activeVerse = null
        voiceVerseRef = null
        stage.hide("full_verse")
    }

    private fun showVerse(ref: String, text: String, bg: Bitmap?) {
        stage.show("full_verse", CardItem(text, ref, s.verseCard, bg))
    }

    private fun cardBg(): Bitmap? = loadBitmap(s.verseCard.bgImage)

    /** Ayat dari suara (live biasa tanpa naskah): teks diambil dari bacaanmu sendiri. */
    private fun verseFromVoice(text: String, final: Boolean) {
        val ref = voiceVerseRef
        if (ref == null) {
            val found = Scripture.detect(text) ?: return
            voiceVerseRef = found
            voiceVerseText = StringBuilder()
            showVerse(found, "…", cardBg())
            scheduleVoiceVerseHide()
            return
        }
        if (Scripture.detect(text) == ref) return // masih menyebut referensinya
        val shown = (voiceVerseText.toString() + " " + text).trim()
        if (final) voiceVerseText.append(' ').append(text)
        showVerse(ref, shown.takeLast(400), cardBg())
        scheduleVoiceVerseHide()
    }

    private val voiceVerseHide = Runnable { if (System.currentTimeMillis() - lastSpeechAt >= s.silenceToHideVerseMs) hideVerse() else scheduleVoiceVerseHide() }
    private fun scheduleVoiceVerseHide() { main.removeCallbacks(voiceVerseHide); main.postDelayed(voiceVerseHide, s.silenceToHideVerseMs.toLong()) }

    /** Lirik pujian: baris yang sedang dinyanyikan muncul di bawah layar. */
    private fun followLyrics(spoken: String) {
        val song = s.lyrics.firstOrNull { it.id == s.activeLyricId } ?: s.lyrics.firstOrNull() ?: return
        val lines = song.lines.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return
        var best = -1; var score = 0.35f
        for (i in lyricIndex until minOf(lines.size, lyricIndex + 4)) {
            val sc = TextTools.overlap(spoken, lines[i]); if (sc > score) { score = sc; best = i }
        }
        if (best < 0 && lyricIndex > 0) { // mungkin kembali ke reff/awal
            for (i in lines.indices) { val sc = TextTools.overlap(spoken, lines[i]); if (sc > 0.6f) { best = i; break } }
        }
        if (best >= 0) {
            lyricIndex = best
            stage.show("lyric", LyricItem(lines[best], lines.getOrNull(best + 1) ?: ""), 9000)
        }
    }

    fun transcriptText(): String = if (s.features.transcript) transcript.toString() else ""

    // ================================================================ loop waktu
    private suspend fun timerLoop() {
        var lastReminder = 0L
        var warned = false
        while (scope.isActive) {
            delay(20_000)
            if (!s.features.liveTimer) continue
            val min = (System.currentTimeMillis() - startedAt) / 60000
            val t = s.timer
            if (t.reminderMinutes > 0 && min > 0 && min % t.reminderMinutes == 0L && min != lastReminder) {
                lastReminder = min
                g.tts.whisper("Sudah live $min menit.")
            }
            if (t.limitMinutes > 0) {
                if (!warned && min >= t.limitMinutes - t.warnBeforeMinutes) { warned = true; g.tts.whisper("${t.warnBeforeMinutes} menit lagi waktu live habis.") }
                if (min >= t.limitMinutes) { g.tts.whisper("Waktu live sudah habis."); delay(60_000) }
            }
        }
    }

    private suspend fun announcementLoop() {
        val last = HashMap<Int, Long>()
        while (scope.isActive) {
            delay(15_000)
            if (!s.features.announcements) continue
            val now = System.currentTimeMillis()
            s.announcements.forEachIndexed { i, a ->
                if (!a.enabled || a.text.isBlank()) return@forEachIndexed
                val prev = last[i] ?: startedAt
                if (now - prev >= a.everyMinutes.coerceAtLeast(1) * 60_000L) {
                    last[i] = now
                    if (a.mode != "screen") thank(a.text)
                    if (a.mode != "tts") stage.show("banner_ann", BannerItem(a.text), 10_000)
                }
            }
        }
    }

    private suspend fun housekeepingLoop() {
        while (scope.isActive) {
            delay(5_000)
            applyStageSettings()
            g.mixer.musicGain = s.music.volume
            syncGuestChats()
        }
    }

    /** Komentar YouTube dari channel tamu yang ikut menyiarkan acara ini juga dibaca (disebut nama channelnya). */
    private val guestChats = HashMap<String, com.natan.streambynatan.chat.YouTubeChatClient>()
    private fun syncGuestChats() {
        if (engine.practice || !wentLive) return
        val active = g.guests.remotes.values.filter { it.costream == "approved" && it.csYt.isNotBlank() }
        active.forEach { r ->
            if (!guestChats.containsKey(r.id)) {
                val label = r.csChannel.ifBlank { r.name }
                guestChats[r.id] = com.natan.streambynatan.chat.YouTubeChatClient(g.ytApi, secondary = true, channelLabel = label)
                    .also { it.start(r.csYt, g.secure.get(SecureStore.YOUTUBE_API_KEY)) }
                LiveBus.feed("💬 Komentar channel $label ikut dibaca")
            }
        }
        guestChats.keys.filter { id -> active.none { it.id == id } }.forEach { id -> guestChats.remove(id)?.stop() }
    }

    /** Di mode berbagi layar, tamu tampil sebagai kotak kecil. Di mode kamera, tamu disusun oleh StageCompositor. */
    private fun refreshGuestTiles() {
        stage.guestTiles.clear()
        if (engine.composesGuests) return
        for (r in g.guests.stage.value) if (r.status == "onstage" && !r.backstage) r.frame?.let { stage.guestTiles[r.id] = r.name to it }
    }

    /** Mute penonton tertentu: komentarnya tidak dibaca dan tidak diproses lagi. */
    fun muteViewer(name: String) {
        g.settings.update { it.copy(mutedViewers = (it.mutedViewers + name).distinct()) }
        g.tts.whisper("$name di-mute.")
    }

    /** Ringkasan setelah live, dibacakan untukmu. */
    private fun speakSummary() {
        val st = LiveBus.stats.value
        val min = (System.currentTimeMillis() - startedAt) / 60000
        val top = supporters.entries.maxByOrNull { it.value }?.key
        val text = "Live selesai. Durasi $min menit. Puncak ${st.peakViewers} penonton, ${st.likes} like, ${st.coins} koin, " +
            "${st.comments} komentar, ${st.questions} pertanyaan, ${st.follows} follow, ${st.subscribes} subscribe, ${st.shares} share, " +
            "${st.newViewers} penonton baru." + (top?.let { " Pendukung teratas: $it." } ?: "")
        g.tts.whisper(text)
        LiveBus.feed("📋 $text")
    }

    private fun recordSummary() {
        val st = LiveBus.stats.value
        val summary = LiveSummary(
            UUID.randomUUID().toString(), startedAt, System.currentTimeMillis(), s.activeProfileId, engine.practice,
            st.peakViewers, st.likes, st.coins, st.comments, st.questions, st.follows, st.shares, st.subscribes,
            st.newViewers, st.donations, supporters.entries.sortedByDescending { it.value }.take(5).map { "${it.key} (${it.value})" },
        )
        g.local.addSummary(summary)
        g.firebase.saveSummary(summary)
    }

    private fun loadBitmap(path: String): Bitmap? = runCatching {
        if (path.isBlank()) null else context.contentResolver.openInputStream(Uri.parse(path))?.use { BitmapFactory.decodeStream(it) }
    }.getOrNull()

    /** Baris lirik di sepertiga bawah layar. */
    private class LyricItem(private val line: String, private val next: String) : StageView.Item() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val t = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD) }
        private val n = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCBFD4FF.toInt(); typeface = Typeface.SERIF }
        override fun draw(c: Canvas, w: Int, h: Int, elapsedMs: Long) {
            t.textSize = w * 0.058f; n.textSize = w * 0.04f
            val l1 = StageView.layout(line, t, (w * 0.86f).toInt(), Layout.Alignment.ALIGN_CENTER, 3)
            val l2 = StageView.layout(next, n, (w * 0.86f).toInt(), Layout.Alignment.ALIGN_CENTER, 2)
            val total = l1.height + l2.height + 30
            val top = h * 0.68f - total / 2f
            p.color = 0x99000000.toInt()
            c.drawRoundRect(RectF(w * 0.04f, top - 20, w * 0.96f, top + total + 10), 28f, 28f, p)
            c.save(); c.translate(w * 0.07f, top); l1.draw(c); c.translate(0f, l1.height + 14f); l2.draw(c); c.restore()
        }
    }
}

private const val COMMENT_CARD = "comment_card"
private const val STARTING_SOON = "full_starting_soon"
