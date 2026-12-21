package com.natan.streambynatan.live

import com.natan.streambynatan.data.extraTargets
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.projection.MediaProjection
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import androidx.lifecycle.LifecycleOwner
import com.natan.streambynatan.core.Graph
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelChildren
import com.natan.streambynatan.data.AppSettings
import com.natan.streambynatan.data.FilterConfig
import com.natan.streambynatan.data.SecureStore
import com.natan.streambynatan.features.BackgroundReplacer
import com.natan.streambynatan.features.CameraAssistant
import com.natan.streambynatan.features.LiveBrain
import com.natan.streambynatan.overlay.CinematicItem
import com.natan.streambynatan.overlay.StageHost
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.gl.render.filters.BaseFilterRender
import com.pedro.encoder.input.gl.render.filters.BrightnessFilterRender
import com.pedro.encoder.input.sources.audio.AudioSource
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.audio.MixAudioSource
import com.pedro.encoder.input.sources.video.Camera2Source
import com.pedro.encoder.input.sources.video.ScreenSource
import com.pedro.encoder.input.sources.video.VideoSource
import com.pedro.encoder.input.video.CameraHelper
import com.pedro.extrasources.CameraUvcSource
import com.pedro.library.base.recording.RecordController
import com.pedro.library.multiple.MultiStream
import com.pedro.library.multiple.MultiType
import com.pedro.library.util.BitrateAdapter
import com.pedro.library.view.TakePhotoCallback
import com.natan.streambynatan.audio.MonitorPlayer
import com.natan.streambynatan.audio.StudioAudioEffect

enum class LiveMode(val label: String) {
    CAMERA("Kamera"), SCREEN("Bagikan layar"), AUDIO_ONLY("Suara saja"), USB("Webcam USB")
}

/**
 * Mesin siaran: satu encoder, dikirim sekaligus ke YouTube dan TikTok (RootEncoder MultiStream),
 * dengan bitrate adaptif, sambung ulang otomatis, rekaman ke HP, lapisan grafis, dan pencampur audio.
 */
class LiveEngine(private val context: Context, private val owner: LifecycleOwner) {
    private val g = Graph
    private val main = Handler(Looper.getMainLooper())
    private val settings: AppSettings get() = g.settings.current

    private lateinit var stream: MultiStream
    val stageHost = StageHost(context)
    private val stageFilter = SafeViewSurfaceFilter()
    private var brightness: BrightnessFilterRender? = null
    private var audioSource: AudioSource? = null
    private var effect: StudioAudioEffect? = null
    private var camera2: Camera2Source? = null
    private var canvasSource: CanvasVideoSource? = null
    private var bgReplacer: BackgroundReplacer? = null
    private var projection: MediaProjection? = null
    /** Izin rekam layar awal sudah dipakai untuk gambar layar (izin hanya bisa dipakai sekali untuk itu). */
    private var projectionDisplayUsed = false
    /** Izin rekam layar baru yang diminta di tengah live (menu Alat, Bagikan layar). */
    private var shareProjection: MediaProjection? = null
    private var sourceBeforeShare: VideoSource? = null
    private var modeBeforeShare = LiveMode.CAMERA
    private var monitor: MonitorPlayer? = null
    var mode = LiveMode.CAMERA; private set
    var practice = false; private set
    lateinit var brain: LiveBrain; private set
    private val assistant = CameraAssistant { g.tts.whisper(it) }
    private var compositor = com.natan.streambynatan.guest.StageCompositor()
    /** Bingkai tegak untuk TikTok saat siaran mendatar (gaya TikTok Live Studio). */
    private val frame = FrameComposer()
    /** true = siaran mendatar dikemas dalam bingkai tegak (judul + latar buram). */
    var frameMode = false; private set
    private var ytIndex = -1
    private var ttIndex = -1
    /** Platform tambahan: id -> indeks klien RTMP. */
    private val extraIndex = LinkedHashMap<String, Int>()
    private var stopping = false
    private var activeCameraName = "depan"
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var wasOffline = false

    private val bitrateAdapter = BitrateAdapter { br -> runCatching { stream.setVideoBitrateOnFly(br) } }

    private inner class Checker(val label: String, val isYt: Boolean, val extraId: String = "") : ConnectChecker {
        private fun state(s: String) = LiveBus.stats {
            when {
                extraId.isNotBlank() -> it.copy(extraStates = it.extraStates + (extraId to s))
                isYt -> it.copy(youtubeState = s)
                else -> it.copy(tiktokState = s)
            }
        }
        private fun index() = if (extraId.isNotBlank()) extraIndex[extraId] ?: -1 else if (isYt) ytIndex else ttIndex
        override fun onConnectionStarted(url: String) = state("Menyambung…")
        override fun onConnectionSuccess() { state("Live"); LiveBus.announce("$label tersambung, kamu sudah live") }
        override fun onConnectionFailed(reason: String) {
            val idx = index()
            val client = runCatching { stream.getStreamClient(MultiType.RTMP, idx) }.getOrNull()
            if (!stopping && settings.video.autoReconnect && client?.reTry(5000, reason) == true) {
                state("Menyambung ulang…")
                g.tts.whisper("Koneksi $label bermasalah, menyambung ulang.")
            } else {
                state("Gagal: $reason")
                if (!stopping) { g.tts.whisper("$label gagal tersambung."); if (this@LiveEngine::brain.isInitialized) brain.extras.cue("connection_lost", "$label terputus") }
                main.post { runCatching { stream.stopStream(MultiType.RTMP, idx) } }
            }
        }
        override fun onNewBitrate(bitrate: Long) {
            LiveBus.stats { it.copy(bitrateKbps = bitrate / 1000) }
            if (settings.video.adaptiveBitrate || settings.quality == "auto") {
                val idx = index()
                val congested = runCatching { stream.getStreamClient(MultiType.RTMP, idx).hasCongestion(20f) }.getOrDefault(false)
                bitrateAdapter.adaptBitrate(bitrate, congested)
            }
        }
        override fun onDisconnect() = state("Terputus")
        override fun onAuthError() = state("Stream key salah")
        override fun onAuthSuccess() = state("Masuk")
    }

    private val ytChecker = Checker("YouTube", true)
    private val ttChecker = Checker("TikTok", false)
    // platform tambahan + kanal YouTube tambahan
    private val extraCheckers = settings.extraTargets().map { Checker(it.name, false, it.id) }

    /** Menyiapkan semua sumber & encoder. [proj] wajib untuk mode layar / audio internal. */
    fun prepare(mode: LiveMode, practice: Boolean, proj: MediaProjection?) {
        this.mode = mode; this.practice = practice; this.projection = proj
        projectionDisplayUsed = mode == LiveMode.SCREEN
        val s = settings
        val landscape = !s.video.portrait
        frameMode = landscape && s.enableTikTok && s.layout.tiktokLandscape == "frame" && mode == LiveMode.CAMERA
        compositor = if (landscape) com.natan.streambynatan.guest.StageCompositor(1280, 720) else com.natan.streambynatan.guest.StageCompositor(720, 1280)
        frame.title = s.layout.frameTitle.ifBlank { s.ytBroadcast.title }
        frame.showTitle = s.layout.frameShowTitle
        frame.background = s.layout.frameBackground
        com.natan.streambynatan.overlay.portraitImageSide = s.layout.portraitImageSide
        val video = when {
            mode == LiveMode.SCREEN && proj != null -> ScreenSource(context, proj)
            mode == LiveMode.USB -> CameraUvcSource()
            mode == LiveMode.AUDIO_ONLY || s.features.audioOnly -> CanvasVideoSource(loadImage(s.audioOnlyImage) ?: defaultCover()).also { canvasSource = it }
            s.features.backgroundReplace || s.features.guests || frameMode -> CanvasVideoSource().also { canvasSource = it }
            else -> Camera2Source(context).also { camera2 = it }
        }
        // Mikrofon + audio internal (Android 10+) kalau ada izin rekam layar, selain itu mikrofon saja.
        val audio: AudioSource = if (proj != null && Build.VERSION.SDK_INT >= 29) MixAudioSource(proj) else MicrophoneSource()
        audioSource = audio
        // YouTube, TikTok, lalu platform tambahan (Facebook, Instagram, server lain) dari satu encoder
        val checkers = arrayOf<ConnectChecker>(ytChecker, ttChecker) + extraCheckers
        stream = MultiStream(context, checkers, null, null, null, video, audio)
        ytIndex = 0; ttIndex = 1
        extraIndex.clear()
        settings.extraTargets().forEachIndexed { i, p -> extraIndex[p.id] = 2 + i }
        for (i in checkers.indices) runCatching {
            stream.getStreamClient(MultiType.RTMP, i).setReTries(10)
        }

        val v = qualityConfig(s)
        val long = maxOf(v.width, v.height); val short = minOf(v.width, v.height)
        // tegak (9:16) atau mendatar (16:9); bingkai tegak TikTok tetap dikirim tegak
        val encoderPortrait = v.portrait || frameMode
        val rotation = if (encoderPortrait) 90 else 0
        // Satu encoder saja: siaran & rekaman di HP memakai video yang sama (ringan, tidak panas)
        val okV = stream.prepareVideo(long, short, v.bitrateKbps * 1000, v.fps, 2, rotation)
        val okA = stream.prepareAudio(44100, true, v.audioBitrateKbps * 1000, echoCanceler = false, noiseSuppressor = s.micFx.noiseSuppressor)
        if (!okV || !okA) throw IllegalStateException("HP ini tidak mendukung pengaturan video/audio tersebut. Coba turunkan resolusi.")
        bitrateAdapter.setMaxBitrate(v.bitrateKbps * 1000)
        currentBitrate = v.bitrateKbps

        // Pencampur audio untuk TTS/efek/musik ke siaran
        val fx = StudioAudioEffect(g.mixer, 44100, 2).also {
            it.fx = s.micFx
            it.speechTap = { pcm -> g.speech.feed(pcm) }
            it.broadcastTap = { pcm, n -> g.guests.feedHostMix(pcm, n) }
            it.levelListener = { lvl -> compositor.hostLevel = lvl; stageHost.stage.audioLevel = lvl; if (lvl > 0.08f && compositor.hostMicOn) hostLoudAt = System.currentTimeMillis(); levelForUi?.invoke(lvl) }
            it.ducking = s.features.musicDucking
            it.duckLevel = s.music.duckLevel
        }
        effect = fx
        when (audio) {
            is MixAudioSource -> { audio.setAudioEffect(fx); audio.microphoneVolume = s.micFx.micVolume; audio.internalVolume = s.micFx.internalVolume }
            is MicrophoneSource -> { audio.setAudioEffect(fx); audio.microphoneVolume = s.micFx.micVolume }
        }
        if (s.tts.monitorPublicTts || s.micFx.monitorSelf) { monitor = MonitorPlayer(44100, 2); g.mixer.monitor = monitor }
        g.mixer.musicGain = s.music.volume

        // Lapisan grafis siaran
        stageFilter.setScale(100f, 100f)
        stageFilter.setPosition(0f, 0f)
        stageHost.layoutParams = if (encoderPortrait) ViewGroup.LayoutParams(short, long) else ViewGroup.LayoutParams(long, short)
        stageFilter.setView(stageHost)
        if (s.features.autoLight) {
            brightness = BrightnessFilterRender().also { it.setBrightness(0f) }
            assistant.onBrightness = { lum -> brightness?.setBrightness(((0.45f - lum) * 0.5f).coerceIn(-0.12f, 0.2f)) }
        }
        // Live selalu mulai dengan warna kamera asli: filter warna yang tertinggal dari live sebelumnya bikin gambar warna-warni.
        if (settings.filter != FilterConfig()) g.settings.update { it.copy(filter = FilterConfig(smoothSkin = it.filter.smoothSkin)) }
        // Sekali saja: nyalakan jumlah penonton (TikTok) di layar live, tanpa batas minimal.
        runCatching {
            val sp = context.getSharedPreferences("natara_migrasi", android.content.Context.MODE_PRIVATE)
            if (!sp.getBoolean("viewer_count_v1", false)) {
                g.settings.update { it.copy(viewerCountMin = 0, features = it.features.copy(viewerCount = true)) }
                sp.edit().putBoolean("viewer_count_v1", true).apply()
            }
        }
        applyFilters()
        brain = LiveBrain(context, this, stageHost)
    }

    /** Siaga: semua sudah siap, tapi belum disiarkan. Siaran dimulai lewat [goLive]. */
    var standby = false; private set

    fun start() {
        val s = settings
        stopping = false
        g.mixer.active = true
        standby = !practice && s.features.standbyStart
        if (!standby) beginBroadcast(s)
        else LiveBus.stats { it.copy(youtubeState = if (s.enableYouTube) "Siaga" else "Mati", tiktokState = if (s.enableTikTok) "Siaga" else "Mati",
            extraStates = s.extraTargets().filter { t -> t.enabled }.associate { t -> t.id to "Siaga" }) }
        // Kamera depan sebagai bawaan
        camera2?.let { cam -> main.postDelayed({ if (cam.getCameraFacing() == CameraHelper.Facing.BACK) runCatching { cam.switchCamera() } }, 600) }
        if (mode == LiveMode.CAMERA && canvasSource != null && (s.features.backgroundReplace || s.features.guests || frameMode)) {
            compositor.hostName = g.firebase.displayName ?: "Host"
            // Live selalu mulai dengan tampilan kamera asli. Latar pengganti baru dipakai setelah dipilih (Sempurnakan → Latar).
            g.settings.update { it.copy(background = it.background.copy(active = false)) }
            bgReplacer = BackgroundReplacer(context, replace = false) { bmp -> onHostFrame(bmp) }.also { it.start(owner, s.background) }
        }
        LiveBus.stats { LiveStats(isLive = true, standby = standby, practice = practice, startedAt = System.currentTimeMillis(),
            youtubeState = it.youtubeState, tiktokState = it.tiktokState, extraStates = it.extraStates, screenSharing = mode == LiveMode.SCREEN,
            micOn = true, shareAudioOn = audioSource is MixAudioSource) }
        if (!standby) startIntro(s)
        watchNetwork()
        // Siaga: belum ada audio siaran → pengenal suara mendengar lewat mikrofonnya sendiri
        g.speech.useOwnMic(standby)
        if (!standby) syncSpeechSource()
        brain.start(standby)
        if (!standby) main.postDelayed(assistantTick, 5000)
        else g.tts.whisper("Siaga. Belum tersiar. Tekan Mulai live sekarang di menu Alat kalau sudah siap.")
    }

    /** Tombol "Mulai live sekarang": satu tombol untuk semua platform yang dinyalakan. */
    fun goLive(): Boolean {
        if (droppedLive) return resumeAfterDrop()
        if (!standby || stopping) return false
        standby = false
        val s = settings
        beginBroadcast(s)
        LiveBus.stats { it.copy(standby = false, startedAt = System.currentTimeMillis()) }
        g.tts.whisper("Menyambung ke semua platform. Kamu mulai live.")
        startIntro(s)
        brain.goLive()
        com.natan.streambynatan.core.ExitReasons.markLive(context, true)
        watchThermal()
        syncSpeechSource()
        main.postDelayed(assistantTick, 5000)
        return true
    }

    /** Setelah siaran/rekaman berjalan, perintah suara pindah ke audio siaran (tidak berebut mikrofon). */
    private fun syncSpeechSource() {
        main.postDelayed({
            if (stopping) return@postDelayed
            g.speech.useOwnMic(!(stream.isStreaming || stream.isRecording))
        }, 2500)
    }

    private val recordListener = RecordController.Listener { status ->
        if (status == RecordController.Status.RECORDING) g.recordings.onRecordStarted()
        LiveBus.stats { it.copy(recording = status == RecordController.Status.RECORDING || status == RecordController.Status.STARTED || status == RecordController.Status.RESUMED) }
    }

    /**
     * Rekaman disimpan per bagian (setiap beberapa menit file ditutup rapi dan bagian baru dimulai).
     * Kalau HP mematikan aplikasi di tengah live, rekaman sampai bagian terakhir yang selesai tetap aman.
     * Hanya dilakukan saat siaran sedang terkirim (pustaka siaran butuh encoder tetap jalan).
     */
    private val rotateRecord: Runnable = Runnable {
        if (stopping) return@Runnable
        if (stream.isRecording && stream.isStreaming) runCatching {
            stream.stopRecord()
            stream.startRecord(g.recordings.nextPart().absolutePath, null, recordListener)
        }.onFailure { LiveBus.feed("Rekaman bagian baru gagal: ${it.message?.take(80)}") }
        main.postDelayed(rotateRecord, RECORD_PART_MS)
    }

    /** Mulai rekaman dan siaran ke semua platform yang dinyalakan. */
    private fun beginBroadcast(s: AppSettings, withRecord: Boolean = true) {
        // Rekam ke HP (selalu untuk mode latihan, supaya bisa didengar ulang)
        if (withRecord && (s.video.recordWhileLive || practice) && !stream.isRecording) {
            val f = g.recordings.newFile()
            runCatching { stream.startRecord(f.absolutePath, null, recordListener) }
                .onFailure { LiveBus.feed("Rekaman gagal dimulai: ${it.message}") }
            main.removeCallbacks(rotateRecord); main.postDelayed(rotateRecord, RECORD_PART_MS)
        }
        if (!practice) {
            s.extraTargets().filter { it.enabled }.forEach { p ->
                val key = g.secure.get(p.keyName)
                val idx = extraIndex[p.id] ?: return@forEach
                if (p.server.isNotBlank() && key.isNotBlank()) runCatching { stream.startStream(MultiType.RTMP, idx, join(p.server, key)) }
                else LiveBus.stats { it.copy(extraStates = it.extraStates + (p.id to "Server/key kosong")) }
            }
            val ytKey = g.secure.get(SecureStore.YOUTUBE_KEY)
            val ttKey = g.secure.get(SecureStore.TIKTOK_KEY)
            if (s.enableYouTube && ytKey.isNotBlank()) stream.startStream(MultiType.RTMP, ytIndex, join(s.youtubeServer, ytKey))
            else LiveBus.stats { it.copy(youtubeState = if (s.enableYouTube) "Stream key kosong" else "Mati") }
            if (s.enableTikTok && ttKey.isNotBlank() && s.tiktokServer.isNotBlank()) stream.startStream(MultiType.RTMP, ttIndex, join(s.tiktokServer, ttKey))
            else LiveBus.stats { it.copy(tiktokState = if (s.enableTikTok) "Server/key TikTok kosong" else "Mati") }
            ensureYouTubeLive(s)
        }
    }

    /** Siaran YouTube yang dibuat aplikasi untuk live ini: (api akun, id siaran, nama kanal). */
    private fun youTubeBroadcasts(s: AppSettings): List<Triple<com.natan.streambynatan.chat.YouTubeApi, String, String>> {
        val out = ArrayList<Triple<com.natan.streambynatan.chat.YouTubeApi, String, String>>()
        if (s.enableYouTube && s.youtubeVideoId.isNotBlank()) out += Triple(g.ytApi, s.youtubeVideoId, s.ytMainTitle.ifBlank { "kanal utama" })
        s.ytChannels.filter { it.enabled && it.account.isNotBlank() && it.videoId.isNotBlank() }
            .forEach { out += Triple(g.ytApi.forAccount(it.account), it.videoId, it.title.ifBlank { "kanal tambahan" }) }
        return out
    }

    /**
     * YouTube kadang tidak memulai siaran sendiri walau gambar sudah masuk: penonton hanya melihat "Menunggu …"
     * dan videonya tidak bisa diputar. Setelah gambar terkirim, setiap siaran dicek; kalau masih menunggu,
     * aplikasi memulainya sendiri (status "live").
     */
    private fun ensureYouTubeLive(s: AppSettings) {
        val list = youTubeBroadcasts(s)
        if (list.isEmpty()) return
        introScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            kotlinx.coroutines.delay(20_000L)
            val pending = list.toMutableList()
            var tries = 0
            while (pending.isNotEmpty() && tries++ < 15 && !stopping) {
                val it_ = pending.iterator()
                while (it_.hasNext()) {
                    val (api, id, name) = it_.next()
                    val st = runCatching { api.broadcastStatus(id) }.getOrNull() ?: continue
                    when (st) {
                        "live", "complete", "revoked", "" -> it_.remove()
                        "ready", "testing" -> runCatching { api.transition(id, "live") }
                            .onSuccess { LiveBus.feed("▶️ YouTube $name dimulai oleh aplikasi") }
                            .onFailure { e -> if (tries == 15) LiveBus.feed("YouTube $name belum tayang: ${e.message?.take(80)}") }
                        else -> {} // liveStarting / testStarting: tunggu
                    }
                }
                kotlinx.coroutines.delay(6000)
            }
        }
    }

    /** Saat live diakhiri: semua siaran YouTube ditutup dengan benar supaya langsung jadi video yang bisa diputar. */
    private fun completeYouTube(s: AppSettings) {
        val list = youTubeBroadcasts(s)
        if (list.isEmpty() || practice) return
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
            kotlinx.coroutines.delay(4000)
            for ((api, id, _) in list) runCatching {
                if (api.broadcastStatus(id) == "live") api.transition(id, "complete")
            }
        }
    }

    private fun join(server: String, key: String) = server.trimEnd('/') + "/" + key.trim()

    private val assistantTick = object : Runnable {
        override fun run() {
            if (!stream.isStreaming && !stream.isRecording) return
            val s = settings
            val wantPos = s.features.cameraAssistant && (mode == LiveMode.CAMERA || mode == LiveMode.USB)
            if ((wantPos || s.features.autoLight) && stageHost.stage.showingIds().none { it.startsWith("full") }) {
                stream.getGlInterface().takePhoto(TakePhotoCallback { bmp -> runCatching { assistant.analyze(bmp, wantPos, s.features.autoLight) } })
            }
            main.postDelayed(this, 6000)
        }
    }

    // ================================================================ layar pembuka menunggu YouTube tayang
    /** Waktu layar pembuka selesai (0 = belum). */
    @Volatile var introFinishedAt = 0L; private set
    /** Sedang menunggu YouTube benar-benar mulai menayangkan. */
    @Volatile var waitingForYouTube = false; private set
    private val afterIntroActions = ArrayList<Pair<Long, () -> Unit>>()
    private val introScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)

    /** Menjalankan [action] [extraMs] setelah layar pembuka selesai (langsung dijadwalkan kalau sudah selesai). */
    fun afterIntro(extraMs: Long, action: () -> Unit) {
        main.post { if (introFinishedAt > 0) main.postDelayed(action, extraMs) else afterIntroActions += extraMs to action }
    }

    private fun introFinished() {
        if (introFinishedAt > 0) return
        introFinishedAt = System.currentTimeMillis()
        val l = afterIntroActions.toList(); afterIntroActions.clear()
        l.forEach { (ms, a) -> main.postDelayed({ if (!stopping) a() }, ms) }
    }

    /**
     * YouTube baru mulai menayangkan (dan merekam siaran) beberapa detik setelah gambar pertama diterima.
     * Supaya layar pembuka tidak hilang di YouTube, aplikasi menunggu status siaran "live" dulu
     * (selama itu tampil layar "Sebentar lagi dimulai"), baru layar pembuka diputar.
     */
    private fun startIntro(s: AppSettings) {
        introFinishedAt = 0L
        if (!s.features.intro) { main.post { introFinished() }; return }
        val vid = s.youtubeVideoId
        val waitYt = s.enableYouTube && vid.isNotBlank()
        // TikTok (langsung atau lewat Restream) baru tayang beberapa detik setelah siaran masuk.
        // Tandanya: pembaca komentar TikTok (Euler / halaman live) berhasil tersambung ke live.
        val waitTt = s.enableTikTok && s.tiktokUsername.isNotBlank()
        if (practice || !s.features.waitYouTubeIntro || (!waitYt && !waitTt)) { playCinematic(intro = true) { introFinished() }; return }
        waitingForYouTube = true
        stageHost.stage.show("full_waiting", com.natan.streambynatan.overlay.WaitingStartItem(s.intro.title, com.natan.streambynatan.overlay.Brand.current()), 0)
        val names = listOfNotNull(if (waitYt) "YouTube" else null, if (waitTt) "TikTok" else null).joinToString(" dan ")
        g.tts.whisper("Menunggu $names mulai menayangkan. Layar pembuka diputar setelah tayang.")
        LiveBus.feed("⏳ Menunggu $names tayang sebelum layar pembuka")
        introScope.launch {
            val started = System.currentTimeMillis()
            val deadline = started + 75_000L
            var ytStatus = ""; var errors = 0
            var ytDone = !waitYt
            var ttDone = !waitTt
            while (System.currentTimeMillis() < deadline && !stopping && !(ytDone && ttDone)) {
                if (!ytDone) {
                    val r = runCatching { g.ytApi.broadcastStatus(vid) }
                    if (r.isFailure) { if (++errors >= 4) ytDone = true } else {
                        ytStatus = r.getOrDefault("")
                        // siaran lama yang sudah selesai: tidak perlu ditunggu
                        if (ytStatus == "live" || ytStatus == "complete" || ytStatus == "revoked") ytDone = true
                    }
                }
                if (!ttDone && LiveBus.stats.value.tiktokChat.startsWith("Tersambung")) ttDone = true
                // YouTube sudah tayang: TikTok ditunggu paling lama 25 detik lagi supaya YouTube tidak terlalu lama menunggu
                if (ytDone && !ttDone && waitYt && System.currentTimeMillis() - started > 45_000L) ttDone = true
                if (!(ytDone && ttDone)) kotlinx.coroutines.delay(3000)
            }
            val ok = (!waitYt || ytStatus == "live") && (!waitTt || LiveBus.stats.value.tiktokChat.startsWith("Tersambung"))
            kotlinx.coroutines.delay(4000) // jeda kecil supaya penonton pertama sudah tersambung
            waitingForYouTube = false
            if (stopping) return@launch
            stageHost.stage.hide("full_waiting")
            g.tts.whisper(if (ok) "$names sudah tayang. Layar pembuka dimulai." else "Layar pembuka dimulai.")
            playCinematic(intro = true) { introFinished() }
        }
    }

    fun playCinematic(intro: Boolean, done: () -> Unit) {
        val c = settings.intro
        val template = if (intro) c.introTemplate else c.outroTemplate
        val hadMusic = g.sounds.musicPlaying
        if (template == "emas_epik") {
            // Layar pembuka emas: hitung mundur 10 detik dengan suara rekaman sendiri + dentuman
            val ms = maxOf(c.durationSec, 10) * 1000L
            val style = com.natan.streambynatan.overlay.Brand.current()
            stageHost.stage.show("full_cinematic", com.natan.streambynatan.overlay.EpicOpeningItem(
                if (intro) c.title else c.outroTitle, if (intro) c.subtitle else c.outroSubtitle, ms, style, countdown = intro && c.countdown), ms)
            if (c.musicId.isNotBlank() && !hadMusic) g.sounds.startMusic(c.musicId, "", loop = true)
            if (intro && c.countdown) main.postDelayed({ if (!stopping) com.natan.streambynatan.audio.CountdownSound.play() }, ms - 10_000L)
            main.postDelayed({
                if (!hadMusic) g.sounds.stopMusic()
                // transisi berefek dari layar pembuka ke kamera
                if (intro && settings.features.stinger) {
                    val kind = com.natan.streambynatan.features.Plugins.byId(com.natan.streambynatan.features.Plugins.Kind.STINGER, settings.stingerStyle)?.str("style", "sweep") ?: "sweep"
                    stageHost.stage.show("full_stinger", com.natan.streambynatan.overlay.StingerItem(style, kind), 1100)
                }
                done()
            }, ms + 100)
            return
        }
        val ms = c.durationSec * 1000L
        stageHost.stage.show("full_cinematic", CinematicItem(template,
            if (intro) c.title else c.outroTitle,
            if (intro) c.subtitle else c.outroSubtitle, ms, intro && c.countdown), ms)
        if (c.musicId.isNotBlank() && !hadMusic) g.sounds.startMusic(c.musicId, "", loop = true)
        main.postDelayed({ if (!hadMusic) g.sounds.stopMusic(); done() }, ms + 300)
    }

    /** Akhiri live: tampilkan layar penutup dulu kalau diaktifkan. */
    fun requestStop(onStopped: () -> Unit) {
        if (stopping) return
        stopping = true
        runCatching { introScope.coroutineContext[kotlinx.coroutines.Job]?.cancelChildren() }
        if (settings.features.outro && !practice && !standby) playCinematic(intro = false) { stopNow(onStopped) } else stopNow(onStopped)
    }

    private fun stopNow(onStopped: () -> Unit) {
        main.removeCallbacks(assistantTick)
        main.removeCallbacks(rotateRecord)
        com.natan.streambynatan.core.ExitReasons.markLive(context, false)
        unwatchThermal()
        brain.stop()
        bgReplacer?.stop()
        val wasOnAir = !standby && !practice
        runCatching { stream.stopStream(MultiType.RTMP, ytIndex) }
        runCatching { stream.stopStream(MultiType.RTMP, ttIndex) }
        extraIndex.values.forEach { i -> runCatching { stream.stopStream(MultiType.RTMP, i) } }
        if (wasOnAir || droppedLive) completeYouTube(settings)
        runCatching { if (stream.isOnPreview) stream.stopPreview() }
        val wasRecording = stream.isRecording
        runCatching { if (wasRecording) stream.stopRecord() }
        runCatching { stream.release() }
        g.mixer.active = false
        g.mixer.clearSpeech()
        g.sounds.stopMusic()
        g.mixer.monitor = null
        monitor?.release()
        networkCallback?.let { runCatching { (context.getSystemService(ConnectivityManager::class.java)).unregisterNetworkCallback(it) } }
        main.removeCallbacks(dropCheck); main.removeCallbacks(wifiNoInternet); main.removeCallbacks(dataTick)
        runCatching { releaseCellular(silent = true) }
        droppedLive = false
        runCatching { projection?.stop() }
        runCatching { shareProjection?.stop() }
        stageHost.removeSaweria()
        LiveBus.stats { it.copy(isLive = false, youtubeState = "Mati", tiktokState = "Mati", recording = false) }
        Thread {
            val clips = g.recordings.finish(settings.features.momentClips) { LiveBus.feed(it) }
            brain.transcriptText().let { g.recordings.addTranscript(it) }
            if (wasRecording) {
                val msg = if (clips > 0) "Selesai, $clips video siap." else "Rekaman tersimpan."
                main.post { g.tts.whisper(msg); LiveBus.announce(msg) }
            }
            main.post(onStopped)
        }.start()
    }

    // ---------------------------------------------------------------- kendali
    /**
     * Mikrofon nyala/mati untuk SIARAN. Saat mati, suaramu tidak terdengar penonton,
     * tapi aplikasi tetap mendengarmu, jadi perintah suara dan TTS tetap merespons.
     */
    fun setMic(on: Boolean) {
        effect?.micMuted = !on
        compositor.hostMicOn = on
        LiveBus.stats { it.copy(micOn = on) }
    }

    /** Bagikan audio (suara aplikasi lain/internal) nyala/mati. */
    fun setShareAudio(on: Boolean) {
        (audioSource as? MixAudioSource)?.internalVolume = if (on) settings.micFx.internalVolume else 0f
        LiveBus.stats { it.copy(shareAudioOn = on && audioSource is MixAudioSource) }
    }

    fun updateMicFx() {
        effect?.fx = settings.micFx
        // pemantau headset dinyalakan kalau dipakai (TTS penonton atau suara siaran lengkap)
        if ((settings.micFx.monitorSelf || settings.tts.monitorPublicTts) && monitor == null && effect != null) {
            monitor = MonitorPlayer(44100, 2); g.mixer.monitor = monitor
        }
        (audioSource as? MixAudioSource)?.let {
            it.microphoneVolume = settings.micFx.micVolume
            it.internalVolume = if (LiveBus.stats.value.shareAudioOn) settings.micFx.internalVolume else 0f
        }
        (audioSource as? MicrophoneSource)?.let { it.microphoneVolume = settings.micFx.micVolume }
        g.mixer.musicGain = settings.music.volume
        effect?.ducking = settings.features.musicDucking
        effect?.duckLevel = settings.music.duckLevel
    }

    // ---------------------------------------------------------------- kualitas & filter
    private var currentBitrate = 2500

    /**
     * Mode hemat panas bertingkat:
     * 1 = panas (bitrate 60%), 2 = sangat panas (bitrate 40%), supaya HP tidak sampai mematikan aplikasi.
     * Kembali normal setelah suhu turun.
     */
    @Volatile var heatLevel = 0; private set
    val heatSaving: Boolean get() = heatLevel > 0
    /** Batas data seluler tercapai: kualitas tetap diturunkan walau HP sudah dingin. */
    private var dataSaving = false

    fun setHeatSaving(on: Boolean, quiet: Boolean = false) = setHeatLevel(if (on) maxOf(1, heatLevel) else 0, quiet)

    fun setHeatLevel(level: Int, quiet: Boolean = false) {
        val lv = if (dataSaving) maxOf(level, 1) else level.coerceIn(0, 2)
        if (lv == heatLevel || !this::stream.isInitialized) return
        val prev = heatLevel
        heatLevel = lv
        val target = (currentBitrate * when (lv) { 0 -> 1f; 1 -> 0.6f; else -> 0.4f }).toInt()
        bitrateAdapter.setMaxBitrate(target * 1000)
        runCatching { stream.setVideoBitrateOnFly(target * 1000) }
        if (quiet) return
        val msg = when {
            lv == 2 -> "HP sangat panas. Kualitas video diturunkan banyak supaya HP tidak mematikan aplikasi. Kalau bisa, lepas casing, cabut charger, atau hentikan berbagi layar sebentar."
            lv == 1 && prev == 0 -> "HP panas. Mode hemat panas aktif, kualitas video diturunkan sedikit supaya live tetap lancar."
            lv == 1 -> "Suhu HP mulai turun. Kualitas video dinaikkan sedikit."
            else -> "Suhu HP sudah turun. Kualitas video kembali normal."
        }
        g.tts.whisper(msg)
        LiveBus.feed("🌡️ $msg")
    }

    /** Android memberi tahu langsung saat HP memanas (tanpa menunggu pemeriksaan 30 detik). */
    private var thermalListener: Any? = null

    private fun watchThermal() {
        if (android.os.Build.VERSION.SDK_INT < 29 || thermalListener != null) return
        val pm = context.getSystemService(android.os.PowerManager::class.java) ?: return
        val l = android.os.PowerManager.OnThermalStatusChangedListener { st ->
            if (stopping || !settings.features.heatSaver) return@OnThermalStatusChangedListener
            when {
                st >= android.os.PowerManager.THERMAL_STATUS_CRITICAL -> setHeatLevel(2)
                st >= android.os.PowerManager.THERMAL_STATUS_MODERATE && heatLevel == 0 -> setHeatLevel(1)
            }
        }
        runCatching { pm.addThermalStatusListener(context.mainExecutor, l); thermalListener = l }
    }

    private fun unwatchThermal() {
        if (android.os.Build.VERSION.SDK_INT < 29) return
        val l = thermalListener as? android.os.PowerManager.OnThermalStatusChangedListener ?: return
        runCatching { context.getSystemService(android.os.PowerManager::class.java)?.removeThermalStatusListener(l) }
        thermalListener = null
    }

    /** Kualitas video pilihan: 480p, 720p, 1080p, atau otomatis (turun sendiri saat internet lemah). */
    private fun qualityConfig(s: AppSettings): com.natan.streambynatan.data.VideoConfig {
        val v = s.video
        return when (s.quality) {
            "480" -> v.copy(width = 480, height = 854, bitrateKbps = 1200)
            "1080" -> v.copy(width = 1080, height = 1920, bitrateKbps = 4500)
            "auto" -> v.copy(width = 720, height = 1280, bitrateKbps = 2500, adaptiveBitrate = true)
            "720" -> v.copy(width = 720, height = 1280, bitrateKbps = 2500)
            else -> v
        }
    }

    /**
     * Menyusun ulang filter siaran: filter warna + penyesuaian dasar + kulit halus di bawah,
     * lapisan grafis (teks, kartu, overlay) paling atas supaya tidak ikut terwarnai.
     */
    fun applyFilters() {
        if (!this::stream.isInitialized) return
        val gl = stream.getGlInterface()
        val f = settings.filter
        // Lapisan grafis (stageFilter) TIDAK dilepas-pasang setiap ganti filter: melepasnya saat
        // RootEncoder masih menyiapkan tampilannya membuat aplikasi tertutup (InvalidDisplayException).
        // Yang diganti hanya filter warna di bawahnya.
        if (stageOwner !== gl) {
            runCatching { gl.clearFilters() }
            colorFilters.clear()
            runCatching { gl.addFilter(stageFilter) }
            stageOwner = gl
        }
        colorFilters.forEach { old -> runCatching { gl.removeFilter(old) } }
        colorFilters.clear()
        val list = ArrayList<BaseFilterRender>()
        com.natan.streambynatan.features.Filters.byId(f.preset).gpu.forEach { name ->
            (com.natan.streambynatan.features.Filters.gpu(name) as? BaseFilterRender)?.let { flt ->
                when (name) {
                    "BrightnessFilterRender" -> com.natan.streambynatan.features.Filters.setFloat(flt, "setBrightness", 0.06f)
                    "TemperatureFilterRender" -> com.natan.streambynatan.features.Filters.setFloat(flt, "setTemperature", if (f.preset == "sejuk") 0.35f else 0.75f)
                    "ContrastFilterRender" -> com.natan.streambynatan.features.Filters.setFloat(flt, "setContrast", if (f.preset == "dramatis") 1.4f else 1.2f)
                    "SaturationFilterRender" -> com.natan.streambynatan.features.Filters.setFloat(flt, "setSaturation", if (f.preset == "sinematik") 0.8f else 1.5f)
                }
                list += flt
            }
        }
        if (f.brightness != 1f) BrightnessFilterRender().also { it.setBrightness(((f.brightness - 1f) * 0.4f).coerceIn(-0.3f, 0.3f)); list += it }
        if (f.contrast != 1f) (com.natan.streambynatan.features.Filters.gpu("ContrastFilterRender") as? BaseFilterRender)?.let {
            com.natan.streambynatan.features.Filters.setFloat(it, "setContrast", f.contrast); list += it
        }
        if (f.saturation != 1f) (com.natan.streambynatan.features.Filters.gpu("SaturationFilterRender") as? BaseFilterRender)?.let {
            com.natan.streambynatan.features.Filters.setFloat(it, "setSaturation", f.saturation); list += it
        }
        if (f.smoothSkin) (com.natan.streambynatan.features.Filters.gpu("BeautyFilterRender") as? BaseFilterRender)?.let { list += it }
        brightness?.let { list += it }
        // Berbagi layar: warna layar apa adanya (kecerahan normal), tanpa filter kamera atau penerang otomatis,
        // supaya tulisan dan data jelas dan nyaman di mata.
        if (mode == LiveMode.SCREEN) list.clear()
        list.forEachIndexed { i, flt -> runCatching { gl.addFilter(i, flt) }.onSuccess { colorFilters += flt } }
    }
    private val colorFilters = ArrayList<BaseFilterRender>()
    private var stageOwner: Any? = null

    // ---------------------------------------------------------------- pratinjau layar penuh (seperti TikTok)
    fun attachPreview(view: android.view.SurfaceView) {
        if (!this::stream.isInitialized) return
        runCatching { if (stream.isOnPreview) stream.stopPreview(); stream.startPreview(view) }
    }

    fun detachPreview() {
        if (!this::stream.isInitialized) return
        runCatching { if (stream.isOnPreview) stream.stopPreview() }
    }

    // ---------------------------------------------------------------- jeda layar
    /** Menutup layar siaran sementara dengan gambar/tulisan "Sebentar ya", mikrofon ikut dibisukan (opsional). */
    fun setPaused(on: Boolean) {
        val p = settings.pause
        if (on) {
            val bmp = runCatching { if (p.imagePath.isBlank()) null else context.contentResolver.openInputStream(Uri.parse(p.imagePath))?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
            stageHost.stage.show("full_pause", if (bmp != null) com.natan.streambynatan.overlay.ImageItem(bmp, "full", "center", p.text, backdrop = true)
                else com.natan.streambynatan.overlay.CardItem(p.text, "Natara Studio Live", settings.faqCard, header = "Jeda sebentar"))
            if (p.muteMic) setMic(false)
        } else {
            stageHost.stage.hide("full_pause")
            if (p.muteMic) setMic(true)
        }
        LiveBus.stats { it.copy(paused = on) }
    }

    fun switchFrontBack(front: Boolean? = null) {
        val cam = camera2
        if (cam != null) {
            val isFront = cam.getCameraFacing() == CameraHelper.Facing.FRONT
            if (front == null || front != isFront) runCatching { cam.switchCamera() }
        } else bgReplacer?.let { r ->
            r.front = front ?: !r.front
            r.stop(); r.start(owner, settings.background)
        }
        activeCameraName = if (front ?: true) "depan" else "belakang"
        LiveBus.stats { it.copy(activeCamera = activeCameraName) }
    }

    /** Pindah ke kamera bernama (kamera depan/belakang, webcam USB, atau HP lain lewat link). */
    fun switchTo(name: String): Boolean {
        val n = name.lowercase().trim()
        val names = settings.cameraNames
        // mode susunan (tamu/ganti latar): kamera tambahan dipilih tanpa mengganti sumber video, supaya tamu tetap tampil
        if (composesGuests) {
            directorManual = true
            LiveBus.directorSuggestion.value = null
            when {
                names["depan"]?.lowercase()?.contains(n) == true || n.contains("depan") || n.contains("host") -> { mainCameraId = null; switchFrontBack(true); return true }
                names["belakang"]?.lowercase()?.contains(n) == true || n.contains("belakang") -> { mainCameraId = null; switchFrontBack(false); return true }
            }
            val cam = g.guests.remotes.values.firstOrNull { it.mode == "camera" && (it.name.lowercase().contains(n) || n.contains(it.name.lowercase())) } ?: return false
            mainCameraId = cam.id
            activeCameraName = cam.name
            LiveBus.stats { it.copy(activeCamera = cam.name) }
            return true
        }
        when {
            names["depan"]?.lowercase()?.contains(n) == true || n.contains("depan") -> { toCamera2(); switchFrontBack(true); return true }
            names["belakang"]?.lowercase()?.contains(n) == true || n.contains("belakang") -> { toCamera2(); switchFrontBack(false); return true }
            n.contains("usb") || n.contains("webcam") -> { change(CameraUvcSource()); activeCameraName = "usb"; return true }
        }
        val remote = g.guests.remotes.values.firstOrNull { it.mode == "camera" && (it.name.lowercase().contains(n) || n.contains(it.name.lowercase())) }
            ?: return false
        val src = CanvasVideoSource()
        change(src)
        g.guests.onFrame = { r -> if (r.id == remote.id) r.frame?.let { src.submit(it) } }
        activeCameraName = remote.name
        LiveBus.stats { it.copy(activeCamera = remote.name) }
        return true
    }

    private fun toCamera2() {
        if (stream.videoSource is Camera2Source) return
        change(Camera2Source(context).also { camera2 = it })
    }

    private fun change(src: VideoSource) {
        runCatching { stream.changeVideoSource(src) }.onFailure { LiveBus.feed("Gagal ganti kamera: ${it.message}") }
        if (src !is Camera2Source) camera2 = null
    }

    /**
     * Izin rekam layar dari awal live (audio internal) yang belum dipakai untuk gambar layar.
     * Dipakai lagi supaya tidak perlu minta izin baru (izin baru bisa mematikan audio internal).
     */
    val hasUnusedProjection: Boolean get() = projection != null && !projectionDisplayUsed

    fun takeUnusedProjection(): MediaProjection? =
        projection?.takeIf { !projectionDisplayUsed }?.also { projectionDisplayUsed = true }

    /** Kamera latar dihentikan sementara selama berbagi layar. */
    private var bgPausedForShare = false

    val isScreenSharing: Boolean get() = mode == LiveMode.SCREEN

    /** Izin rekam layar berakhir sendiri (bukan lewat tombol hentikan): kembali ke kamera supaya live tidak macet. */
    fun onShareEnded() {
        if (mode == LiveMode.SCREEN && shareProjection != null) {
            LiveBus.feed("Berbagi layar berhenti sendiri, kembali ke kamera.")
            stopScreenShare()
        }
    }

    /** Mulai berbagi layar di tengah live. Live tetap jalan, hanya gambarnya yang pindah ke layar HP. */
    fun startScreenShare(proj: MediaProjection): Boolean {
        if (mode == LiveMode.SCREEN) return true
        if (!this::stream.isInitialized) return false
        val before = stream.videoSource
        return runCatching { stream.changeVideoSource(ScreenSource(context, proj)) }.fold(
            onSuccess = {
                sourceBeforeShare = before; modeBeforeShare = mode
                if (proj !== projection) shareProjection = proj
                camera2 = null
                mode = LiveMode.SCREEN
                runCatching { applyFilters() }
                // kamera + pemisah latar (AI) tidak terlihat saat berbagi layar: dihentikan supaya HP tidak panas dan memori lega
                bgReplacer?.let { r -> runCatching { r.stop() }; bgPausedForShare = true }
                attachShareAudio(proj)
                LiveBus.stats { it.copy(screenSharing = true) }
                LiveBus.feed("Berbagi layar dimulai.")
                true
            },
            onFailure = {
                LiveBus.feed("Gagal berbagi layar: ${it.message}")
                if (proj !== projection) runCatching { proj.stop() }
                false
            },
        )
    }

    /** Audio internal yang dipasang karena berbagi layar di tengah live (dilepas lagi saat berhenti berbagi). */
    private var shareAudioAttached = false

    /** Saat berbagi layar dari kamera: suara aplikasi lain (video, musik) ikut tersiar bersama mikrofon. */
    private fun attachShareAudio(proj: MediaProjection) {
        if (Build.VERSION.SDK_INT < 29 || audioSource !is MicrophoneSource) return
        runCatching {
            val mix = MixAudioSource(proj)
            effect?.let { mix.setAudioEffect(it) }
            mix.microphoneVolume = settings.micFx.micVolume
            mix.internalVolume = settings.micFx.internalVolume
            stream.changeAudioSource(mix)
            audioSource = mix
            shareAudioAttached = true
            LiveBus.stats { it.copy(shareAudioOn = true) }
        }.onFailure { LiveBus.feed("Suara layar tidak ikut: ${it.message?.take(60)}") }
    }

    private fun detachShareAudio() {
        if (!shareAudioAttached) return
        shareAudioAttached = false
        runCatching {
            val mic = MicrophoneSource()
            effect?.let { mic.setAudioEffect(it) }
            mic.microphoneVolume = settings.micFx.micVolume
            stream.changeAudioSource(mic)
            audioSource = mic
        }
        LiveBus.stats { it.copy(shareAudioOn = false) }
    }

    /** Hentikan berbagi layar: kembali ke sumber sebelumnya (biasanya kamera), live tetap jalan. */
    fun stopScreenShare() {
        if (mode != LiveMode.SCREEN) return
        if (this::brain.isInitialized) runCatching { brain.screenReader.clear() }
        val prev = sourceBeforeShare
        val prevMode = if (prev != null) modeBeforeShare else LiveMode.CAMERA
        sourceBeforeShare = null
        mode = prevMode
        runCatching { applyFilters() }
        if (bgPausedForShare) { bgPausedForShare = false; bgReplacer?.let { r -> runCatching { r.start(owner, settings.background) } } }
        when {
            prev is CanvasVideoSource -> change(prev)
            prevMode == LiveMode.USB -> change(CameraUvcSource())
            else -> toCamera2()
        }
        detachShareAudio()
        shareProjection?.let { runCatching { it.stop() } }
        shareProjection = null
        LiveBus.stats { it.copy(screenSharing = false) }
    }

    /** Nama kamera yang sedang dipakai. */
    val currentCamera: String get() = activeCameraName

    fun cameraNames(): List<String> = buildList {
        addAll(settings.cameraNames.values)
        add("webcam usb")
        g.guests.remotes.values.filter { it.mode == "camera" }.forEach { add(it.name) }
    }

    val isRunning: Boolean get() = this::stream.isInitialized && (stream.isStreaming || stream.isRecording)

    // ---------------------------------------------------------------- internet putus & data seluler
    /** true = siaran dijeda (Siaga) karena internet putus; menunggu host memilih "Lanjutkan live". */
    @Volatile var droppedLive = false; private set
    private val dropCheck = Runnable {
        if (wasOffline && !standby && !practice && !stopping && settings.features.reconnectConfirm) dropToStandby()
    }
    private var cellular: Network? = null
    private var cellularCallback: ConnectivityManager.NetworkCallback? = null
    private var cellularStartBytes = -1L
    private var dataWarned = 0
    private var lastTransport = ""
    private val wifiNoInternet = Runnable { switchToCellular() }

    /** Internet putus terlalu lama: siaran berhenti dan masuk Siaga (rekaman tetap jalan). */
    private fun dropToStandby() {
        standby = true; droppedLive = true
        runCatching { stream.stopStream(MultiType.RTMP, ytIndex) }
        runCatching { stream.stopStream(MultiType.RTMP, ttIndex) }
        extraIndex.values.forEach { i -> runCatching { stream.stopStream(MultiType.RTMP, i) } }
        LiveBus.stats { it.copy(standby = true, youtubeState = if (settings.enableYouTube) "Siaga (internet putus)" else "Mati",
            tiktokState = if (settings.enableTikTok) "Siaga (internet putus)" else "Mati") }
        g.tts.whisper("Internet putus terlalu lama. Siaran dijeda dan masuk Siaga. Rekaman di HP tetap jalan.")
        LiveBus.announce("Siaran dijeda karena internet putus")
    }

    /**
     * "Hentikan siaran sosial media": siaran ke YouTube, TikTok, dan platform lain dihentikan,
     * tapi live di aplikasi TIDAK berhenti (kamera, rekaman, perintah suara tetap jalan).
     * Bisa dilanjutkan lagi dengan "lanjutkan live".
     */
    fun stopPlatforms(): Boolean {
        if (standby || stopping || practice) return false
        standby = true; droppedLive = true
        runCatching { stream.stopStream(MultiType.RTMP, ytIndex) }
        runCatching { stream.stopStream(MultiType.RTMP, ttIndex) }
        extraIndex.values.forEach { i -> runCatching { stream.stopStream(MultiType.RTMP, i) } }
        LiveBus.stats { it.copy(standby = true, youtubeState = if (settings.enableYouTube) "Dihentikan" else "Mati",
            tiktokState = if (settings.enableTikTok) "Dihentikan" else "Mati",
            extraStates = it.extraStates.mapValues { "Dihentikan" }) }
        LiveBus.feed("⏹️ Siaran ke sosial media dihentikan, live di aplikasi tetap jalan")
        return true
    }

    /** "Lanjutkan live" setelah internet kembali. */
    fun resumeAfterDrop(): Boolean {
        if (!droppedLive || stopping) return false
        droppedLive = false; standby = false
        beginBroadcast(settings, withRecord = false)
        LiveBus.stats { it.copy(standby = false) }
        g.tts.whisper("Melanjutkan live ke semua platform.")
        LiveBus.feed("▶️ Live dilanjutkan")
        return true
    }

    private fun watchNetwork() {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                if (cm.activeNetwork == null) {
                    wasOffline = true
                    LiveBus.stats { it.copy(network = "Terputus") }
                    g.tts.whisper("Peringatan, koneksi internet terputus.")
                    main.removeCallbacks(dropCheck); main.postDelayed(dropCheck, 20_000)
                }
            }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val kbps = caps.linkUpstreamBandwidthKbps
                val label = when { kbps <= 0 -> "Tidak diketahui"; kbps < settings.video.bitrateKbps -> "Lemah"; else -> "Baik" }
                LiveBus.stats { it.copy(network = label) }
                val transport = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                    else -> "lain"
                }
                if (transport != lastTransport) {
                    if (lastTransport == "wifi" && transport == "cellular") g.tts.whisper("Wi-Fi terputus, siaran pindah ke data seluler.")
                    if (lastTransport == "cellular" && transport == "wifi") g.tts.whisper("Kembali memakai Wi-Fi.")
                    if (transport == "cellular" && cellularStartBytes < 0) cellularStartBytes = uidBytes()
                    lastTransport = transport
                }
                val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                // Wi-Fi tersambung tapi tidak ada internet → pindah ke data seluler
                if (transport == "wifi" && !validated && settings.features.mobileDataGuard) { main.removeCallbacks(wifiNoInternet); main.postDelayed(wifiNoInternet, 8000) }
                if (transport == "wifi" && validated) { main.removeCallbacks(wifiNoInternet); releaseCellular() }
                if (wasOffline && validated) {
                    wasOffline = false
                    main.removeCallbacks(dropCheck)
                    if (droppedLive) {
                        g.tts.whisper("Internet kembali. Lanjutkan live? Ucapkan lanjutkan live, atau tekan Lanjutkan live di menu Alat.")
                        LiveBus.announce("Internet kembali. Lanjutkan live?")
                    } else g.tts.whisper("Koneksi kembali.")
                }
            }
        }
        networkCallback = cb
        runCatching { cm.registerDefaultNetworkCallback(cb) }
        main.postDelayed(dataTick, 30_000)
    }

    /** Memakai data seluler untuk siaran saat Wi-Fi tidak ada internet. */
    private fun switchToCellular() {
        if (stopping || cellular != null || !settings.features.mobileDataGuard) return
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        val req = android.net.NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (stopping) return
                cellular = network
                runCatching { cm.bindProcessToNetwork(network) }
                cellularStartBytes = uidBytes()
                main.post { g.tts.whisper("Wi-Fi tidak ada internet. Siaran pindah ke data seluler."); LiveBus.feed("📶 Pindah ke data seluler") }
            }
            override fun onLost(network: Network) { if (network == cellular) { cellular = null; runCatching { cm.bindProcessToNetwork(null) } } }
        }
        cellularCallback = cb
        runCatching { cm.requestNetwork(req, cb) }.onFailure { cellularCallback = null }
    }

    private fun releaseCellular(silent: Boolean = false) {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        if (cellular != null) runCatching { cm.bindProcessToNetwork(null) }
        if (cellular != null && !silent) { g.tts.whisper("Wi-Fi ada internet lagi. Kembali memakai Wi-Fi.") }
        cellular = null
        cellularCallback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        cellularCallback = null
    }

    private fun uidBytes(): Long = runCatching {
        val uid = android.os.Process.myUid()
        android.net.TrafficStats.getUidTxBytes(uid) + android.net.TrafficStats.getUidRxBytes(uid)
    }.getOrDefault(-1L)

    /** Menghitung pemakaian data seluler selama live; batas tercapai → kualitas diturunkan + bisikan. */
    private val dataTick = object : Runnable {
        override fun run() {
            if (stopping) return
            val limit = settings.mobileDataLimitMB
            val onCell = cellular != null || lastTransport == "cellular"
            if (onCell && limit > 0 && cellularStartBytes >= 0) {
                val usedMb = (uidBytes() - cellularStartBytes) / (1024 * 1024)
                if (usedMb >= limit && dataWarned < 2) {
                    dataWarned = 2
                    setHeatSaving(true, quiet = true)
                    dataSaving = true
                    g.tts.whisper("Batas data seluler $limit megabyte tercapai. Kualitas video diturunkan.")
                } else if (usedMb >= limit * 0.8 && dataWarned < 1) {
                    dataWarned = 1
                    g.tts.whisper("Data seluler sudah terpakai $usedMb megabyte, hampir mencapai batas.")
                }
            }
            main.postDelayed(this, 30_000)
        }
    }

    private fun loadImage(path: String): Bitmap? = runCatching {
        if (path.isBlank()) null else context.contentResolver.openInputStream(Uri.parse(path))?.use { BitmapFactory.decodeStream(it) }
    }.getOrNull()

    private fun defaultCover(): Bitmap {
        // mengikuti tampilan live: tegak 720×1280, mendatar 1280×720
        val (w, h) = if (settings.video.portrait) 720 to 1280 else 1280 to 720
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        CinematicItem("malam", "Sedang siaran suara", "Natara Studio Live", 1, false).draw(c, w, h, 4000)
        return b
    }

    /** Tamu disusun bersama host (ukuran sama / pembicara penuh layar) hanya di mode kamera. */
    val composesGuests: Boolean get() = mode == LiveMode.CAMERA && bgReplacer != null

    // ---------------------------------------------------------------- kamera tambahan: sutradara AI, gambar dalam gambar
    /** Gambar utama: null = kamera host, id kamera tambahan, atau [SPLIT] (dua kamera sama besar). */
    @Volatile var mainCameraId: String? = null
    /** Host memilih kamera sendiri: sutradara AI diam sampai diucapkan "sutradara otomatis". */
    @Volatile var directorManual = false
    @Volatile private var hostLoudAt = 0L
    private var splitIds: Pair<String, String>? = null
    private var candidate: String? = null
    private var candidateSince = 0L
    private var suggested: String? = null
    private val pipBuffers = arrayOfNulls<Bitmap>(2)
    private var pipIndex = 0
    private val pipPaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val pipLabel = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = android.graphics.Typeface.DEFAULT_BOLD }

    /** Mengambil gambar acara saat ini (untuk tamu yang ikut menyiarkan ke channel-nya). */
    fun grabProgram(cb: (Bitmap) -> Unit) {
        if (!this::stream.isInitialized || stopping) return
        runCatching { stream.getGlInterface().takePhoto(TakePhotoCallback { b -> cb(b) }) }
    }

    private fun cameraRemotes() = g.guests.remotes.values.filter { it.mode == "camera" && it.status == "onstage" && it.frame != null }

    /** Sutradara AI: satu orang bicara → kameranya; dua bicara → sama besar; yang berbagi layar → diperbesar. */
    private fun directorTick() {
        val s = settings
        if (!s.features.director || directorManual) { candidate = null; return }
        val now = System.currentTimeMillis()
        val cams = cameraRemotes()
        if (cams.isEmpty()) { if (mainCameraId != null) mainCameraId = null; return }
        val sharing = cams.firstOrNull { it.sharingScreen }
        val speaking = cams.filter { now - it.lastSpokeAt < 900 }
        val hostSpeaking = now - hostLoudAt < 900
        val wanted: String = when {
            sharing != null -> sharing.id
            speaking.size >= 2 -> { splitIds = speaking[0].id to speaking[1].id; SPLIT }
            speaking.size == 1 -> speaking[0].id
            hostSpeaking -> HOST
            else -> return // tidak ada yang bicara: tetap seperti sekarang
        }
        val current = mainCameraId ?: HOST
        if (wanted == current) { candidate = null; return }
        if (wanted != candidate) { candidate = wanted; candidateSince = now; return }
        if (now - candidateSince < (if (sharing != null) 1000 else 3000)) return
        if (s.features.directorSuggestOnly) {
            if (suggested != wanted) {
                suggested = wanted
                val label = directorLabel(wanted)
                LiveBus.directorSuggestion.value = wanted to label
                g.tts.whisper("Saran sutradara: $label. Tekan Pindah di layar, atau ucapkan ya pindah.")
            }
        } else applyDirector(wanted)
    }

    private fun directorLabel(id: String): String = when (id) {
        HOST -> "kembali ke kamera host"
        SPLIT -> "dua kamera berdampingan"
        else -> "pindah ke " + (g.guests.remotes[id]?.name ?: "kamera tambahan")
    }

    /** Menjalankan pilihan sutradara (dipanggil otomatis, atau dari tombol konfirmasi / ucapan "ya pindah"). */
    fun applyDirector(id: String? = LiveBus.directorSuggestion.value?.first) {
        val target = id ?: return
        mainCameraId = if (target == HOST) null else target
        activeCameraName = if (target == HOST) "depan" else directorLabel(target).removePrefix("pindah ke ")
        LiveBus.stats { it.copy(activeCamera = activeCameraName) }
        LiveBus.directorSuggestion.value = null
        suggested = null; candidate = null
    }

    fun dismissDirectorSuggestion() { LiveBus.directorSuggestion.value = null; candidate = null }

    private fun splitFrame(a: Bitmap, nameA: String, b: Bitmap, nameB: String, w: Int, h: Int): Bitmap {
        val out = nextPipBuffer(w, h)
        val c = android.graphics.Canvas(out)
        c.drawColor(0xFF070A14.toInt())
        val portrait = h >= w
        val r1 = if (portrait) android.graphics.RectF(0f, 0f, w.toFloat(), h / 2f - 3) else android.graphics.RectF(0f, 0f, w / 2f - 3, h.toFloat())
        val r2 = if (portrait) android.graphics.RectF(0f, h / 2f + 3, w.toFloat(), h.toFloat()) else android.graphics.RectF(w / 2f + 3, 0f, w.toFloat(), h.toFloat())
        drawFit(c, a, r1, nameA); drawFit(c, b, r2, nameB)
        return out
    }

    private fun drawFit(c: android.graphics.Canvas, b: Bitmap, r: android.graphics.RectF, name: String) {
        c.save(); c.clipRect(r)
        val sc = maxOf(r.width() / b.width, r.height() / b.height)
        val dw = b.width * sc; val dh = b.height * sc
        c.drawBitmap(b, null, android.graphics.RectF(r.centerX() - dw / 2, r.centerY() - dh / 2, r.centerX() + dw / 2, r.centerY() + dh / 2), pipPaint)
        if (name.isNotBlank()) {
            pipLabel.textSize = maxOf(20f, r.width() * 0.045f)
            val tw = pipLabel.measureText(name)
            pipPaint.color = 0xAA000000.toInt()
            c.drawRoundRect(android.graphics.RectF(r.left + 10, r.bottom - pipLabel.textSize * 1.8f, r.left + 30 + tw, r.bottom - 10), 12f, 12f, pipPaint)
            c.drawText(name, r.left + 20, r.bottom - pipLabel.textSize * 0.65f - 6, pipLabel)
        }
        c.restore()
    }

    private fun nextPipBuffer(w: Int, h: Int): Bitmap {
        pipIndex = 1 - pipIndex
        val b = pipBuffers[pipIndex]
        if (b != null && b.width == w && b.height == h) return b
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { pipBuffers[pipIndex] = it }
    }

    /** Gambar dalam gambar: sumber lain tampil kecil di pojok kanan bawah. */
    private fun withPip(scene: Bitmap, small: List<Pair<Bitmap, String>>): Bitmap {
        if (small.isEmpty()) return scene
        val out = nextPipBuffer(scene.width, scene.height)
        val c = android.graphics.Canvas(out)
        c.drawBitmap(scene, 0f, 0f, null)
        val w = scene.width; val h = scene.height
        val boxW = minOf(w, h) * 0.3f
        var bottom = h * 0.78f
        small.take(2).forEach { (b, name) ->
            val boxH = boxW * b.height / b.width.coerceAtLeast(1)
            val r = android.graphics.RectF(w - boxW - w * 0.03f, bottom - boxH, w - w * 0.03f, bottom)
            pipPaint.color = 0xFF22E5FF.toInt()
            c.drawRoundRect(android.graphics.RectF(r.left - 4, r.top - 4, r.right + 4, r.bottom + 4), 16f, 16f, pipPaint)
            drawFit(c, b, r, name)
            bottom = r.top - 16
        }
        return out
    }

    @Volatile private var lastHostFrame: Bitmap? = null
    private var lastHostFrameAt = 0L
    @Volatile private var hostPreviewAt = 0L
    @Volatile private var fullFrameRequest: ((Bitmap) -> Unit)? = null

    /** Gambar kamera host kecil (tanpa grafis) untuk pojok presentasi. Null kalau mode kamera biasa. */
    fun hostPreview(): Bitmap? { hostPreviewAt = System.currentTimeMillis(); return lastHostFrame }

    /** Mengambil satu gambar kamera (untuk thumbnail). Tanpa grafis bila memungkinkan. */
    suspend fun snapshot(): Bitmap? = kotlinx.coroutines.withTimeoutOrNull(3000) {
        kotlinx.coroutines.suspendCancellableCoroutine<Bitmap?> { cont ->
            val done: (Bitmap?) -> Unit = { b -> if (cont.isActive) cont.resumeWith(Result.success(b)) }
            if (composesGuests) fullFrameRequest = done
            else runCatching { stream.getGlInterface().takePhoto(TakePhotoCallback { b -> done(b) }) }.onFailure { done(null) }
        }
    }

    private fun onHostFrame(bmp: Bitmap) {
        val src = canvasSource ?: return
        val s = settings
        val host = bmp
        fullFrameRequest?.let { r -> fullFrameRequest = null; runCatching { r(host.copy(Bitmap.Config.ARGB_8888, false)) } }
        val nowMs = System.currentTimeMillis()
        if (nowMs - hostPreviewAt < 1500 && nowMs - lastHostFrameAt > 200) {
            lastHostFrameAt = nowMs
            runCatching { val sc = 360f / host.width; lastHostFrame = Bitmap.createScaledBitmap(host, 360, (host.height * sc).toInt().coerceAtLeast(2), true) }
        }
        runCatching { directorTick() }
        val cams = cameraRemotes()
        val hostLabel = g.firebase.displayName ?: "Host"
        val main: Bitmap = when (val id = mainCameraId) {
            null -> host
            SPLIT -> {
                val pair = splitIds
                val a = pair?.let { g.guests.remotes[it.first] }; val b = pair?.let { g.guests.remotes[it.second] }
                val fa = a?.frame; val fb = b?.frame
                if (a != null && b != null && fa != null && fb != null) splitFrame(fa, a.name, fb, b.name, host.width, host.height)
                else { mainCameraId = null; host }
            }
            else -> cams.firstOrNull { it.id == id }?.frame ?: run { mainCameraId = null; host }
        }
        val onStage = g.guests.stage.value
        var scene = if (s.features.guests && onStage.any { it.status == "onstage" }) compositor.render(main, onStage) else main
        if (s.features.pipCameras) {
            val small = buildList {
                if (mainCameraId != null) add(host to hostLabel)
                cams.filter { it.id != mainCameraId && (mainCameraId != SPLIT || splitIds?.let { p -> it.id != p.first && it.id != p.second } != false) }
                    .forEach { r -> r.frame?.let { add(it to r.name) } }
            }
            scene = withPip(scene, small)
        }
        src.submit(if (frameMode) frame.compose(scene) else scene)
    }

    @Volatile private var levelForUi: ((Float) -> Unit)? = null
    /** Mengganti latar belakang saat live. Mengembalikan false kalau live ini dimulai tanpa fitur ganti latar. */
    fun updateBackground(): Boolean {
        val r = bgReplacer ?: return false
        val s = settings
        r.update(s.background, s.background.active)
        return true
    }

    /** Mengubah judul bingkai tegak TikTok saat live. */
    fun setFrameTitle(title: String, show: Boolean) { frame.title = title; frame.showTitle = show }

    fun micLevelListener(l: ((Float) -> Unit)?) { levelForUi = l }
    fun overlayBackgroundColor(): Int = Color.TRANSPARENT
}

/** Panjang satu bagian rekaman. Kalau aplikasi dimatikan HP, paling banyak bagian terakhir ini yang hilang. */
private const val RECORD_PART_MS = 3 * 60_000L
private const val HOST = "host"
private const val SPLIT = "split"
