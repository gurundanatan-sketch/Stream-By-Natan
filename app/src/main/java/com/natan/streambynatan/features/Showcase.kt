package com.natan.streambynatan.features

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.natan.streambynatan.audio.AudioDecoder
import com.natan.streambynatan.audio.CountdownSound
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.AppSettings
import com.natan.streambynatan.data.PlayVideo
import com.natan.streambynatan.data.SceneConfig
import com.natan.streambynatan.live.LiveBus
import com.natan.streambynatan.live.LiveEngine
import com.natan.streambynatan.live.LiveMode
import com.natan.streambynatan.overlay.Brand
import com.natan.streambynatan.overlay.StageHost
import com.natan.streambynatan.overlay.StingerItem
import com.natan.streambynatan.overlay.ThemeDecor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tampilan & brand selama live (Update 2B):
 * paket brand, tema musiman, logo sponsor, jumlah penonton, hitung mundur acara, gelombang suara,
 * ADEGAN, transisi berefek, JEDA SPONSOR, daftar VIDEO, PRESENTASI PDF, dan THUMBNAIL OTOMATIS.
 */
class Showcase(private val context: Context, private val engine: LiveEngine, private val brain: LiveBrain, private val host: StageHost) {
    private val g = Graph
    private val s: AppSettings get() = g.settings.current
    private val stage get() = host.stage
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** Pembaca PDF ke headset host. */
    val pdfReader by lazy { PdfReader(presentation) }
    val presentation by lazy { Presentation(context, stage).also { it.hostFrame = { engine.hostPreview() } } }

    fun start() {
        applyStage()
        scope.launch { loop() }
    }

    fun goLive() {
        val vs = s.videoSchedule
        if (vs.atStart && s.videos.isNotEmpty()) engine.afterIntro(1500) { playScheduled() }
        if (s.features.autoThumbnail && !engine.practice) scope.launch { autoThumbnail() }
    }

    fun stop() {
        stopVideo(silent = true)
        runCatching { pdfReader.clear() }
        presentation.close(silent = true)
        CountdownSound.stop()
        scope.cancel()
    }

    // ================================================================ lapisan brand
    private var decorKey = ""
    private var sponsorKey = ""

    fun applyStage() {
        val f = s.features
        stage.brand = Brand.current()
        // tema musiman
        val theme = s.seasonalTheme
        if (theme != decorKey) {
            decorKey = theme
            stage.decor = Plugins.byId(Plugins.Kind.THEME, theme)?.let { ThemeDecor(it.str("particles", "bintang"), it.colors()) }
        }
        // logo sponsor
        val sp = s.sponsor
        val key = if (f.sponsorLogos) sp.logos.joinToString("|") else ""
        if (key != sponsorKey) {
            sponsorKey = key
            if (key.isBlank()) stage.sponsorLogos = emptyList()
            else scope.launch {
                stage.sponsorLogos = withContext(Dispatchers.IO) { sp.logos.mapNotNull { loadBitmap(it, 400) } }
            }
        }
        stage.sponsorLabel = sp.label
        stage.sponsorEveryMs = sp.everySeconds.coerceAtLeast(5) * 1000L
        // hitung mundur acara
        val ev = s.eventCountdown
        stage.eventTitle = ev.title
        stage.eventTarget = if (ev.enabled) ev.targetMillis else 0L
        // gelombang suara di mode suara saja
        stage.waveformOn = f.waveform && (engine.mode == LiveMode.AUDIO_ONLY || f.audioOnly)
    }

    private fun loadBitmap(uri: String, max: Int): Bitmap? = runCatching {
        val b = context.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it) } ?: return null
        val sc = max.toFloat() / maxOf(b.width, b.height)
        if (sc < 1f) Bitmap.createScaledBitmap(b, (b.width * sc).toInt(), (b.height * sc).toInt(), true) else b
    }.getOrNull()

    private var countdownSpokenFor = 0L
    private var lastScheduled = System.currentTimeMillis()

    private suspend fun loop() {
        while (scope.isActive) {
            delay(500)
            val st = LiveBus.stats.value
            // jumlah penonton (hanya kalau sudah melewati batas)
            stage.viewerCount = if (s.features.viewerCount && st.viewers >= s.viewerCountMin) st.viewers else -1
            stage.viewerText = buildList {
                if (s.enableTikTok) add("TikTok ${st.viewersTikTok}")
                if (s.enableYouTube) add("YouTube ${st.viewersYouTube}")
            }.let { if (it.size > 1 || (it.size == 1 && s.enableTikTok)) it.joinToString(" · ") else "" }
            // suara hitung mundur acara besar di 10 detik terakhir
            val ev = s.eventCountdown
            if (ev.enabled && ev.targetMillis > 0 && countdownSpokenFor != ev.targetMillis) {
                val left = ev.targetMillis - System.currentTimeMillis()
                if (left in 9_000..10_200) {
                    countdownSpokenFor = ev.targetMillis
                    main.postDelayed({ CountdownSound.play() }, (left - 10_000).coerceAtLeast(0))
                }
            }
            // video terjadwal
            val vs = s.videoSchedule
            if (vs.everyMinutes > 0 && s.videos.isNotEmpty() && !engine.standby) {
                if (System.currentTimeMillis() - lastScheduled >= vs.everyMinutes * 60_000L) {
                    lastScheduled = System.currentTimeMillis()
                    if (!host.videoPlaying && !presentation.active) playScheduled()
                }
            }
        }
    }

    // ================================================================ transisi berefek
    /** Menampilkan transisi berefek; [after] dijalankan saat layar tertutup penuh (pergantian tidak terlihat). */
    fun stinger(after: () -> Unit) {
        if (!s.features.stinger) { after(); return }
        val kind = Plugins.byId(Plugins.Kind.STINGER, s.stingerStyle)?.str("style", "sweep") ?: "sweep"
        stage.show("full_stinger", StingerItem(Brand.current(), kind), 1100)
        CountdownSound.stingerSound()
        main.postDelayed(after, 480)
    }

    // ================================================================ adegan
    /** Menyimpan keadaan sekarang sebagai adegan baru. */
    fun captureScene(name: String): SceneConfig {
        val f = s.features
        val st = LiveBus.stats.value
        return SceneConfig(
            id = "sc_" + System.currentTimeMillis(), name = name.trim().ifBlank { "Adegan ${s.scenes.size + 1}" },
            camera = engine.currentCamera, mic = if (st.micOn) "on" else "off",
            music = if (g.sounds.musicPlaying) s.music.trackId.ifBlank { "on" } else "off",
            screenText = s.screenText, nameplate = f.nameplate, ticker = f.ticker, pip = f.pipCameras, commentCard = f.commentCard,
        )
    }

    fun sceneByName(spoken: String): SceneConfig? {
        val list = s.scenes
        if (list.isEmpty() || spoken.isBlank()) return null
        val n = TextTools.normalize(spoken)
        list.firstOrNull { TextTools.normalize(it.name) == n }?.let { return it }
        val best = list.maxByOrNull { TextTools.overlap(n, it.name) } ?: return null
        return best.takeIf { TextTools.overlap(n, it.name) > 0f }
    }

    /** Memakai adegan: semua pengaturan diganti sekaligus di balik transisi berefek. */
    fun applyScene(sc: SceneConfig, announce: Boolean = true) {
        stinger {
            g.settings.update { st ->
                var f = st.features
                sc.nameplate?.let { f = f.copy(nameplate = it) }
                sc.ticker?.let { f = f.copy(ticker = it) }
                sc.pip?.let { f = f.copy(pipCameras = it) }
                sc.commentCard?.let { f = f.copy(commentCard = it) }
                st.copy(features = f, screenText = sc.screenText ?: st.screenText)
            }
            if (sc.camera.isNotBlank() && sc.camera != engine.currentCamera) runCatching { engine.switchTo(sc.camera) }
            when (sc.mic) { "on" -> engine.setMic(true); "off" -> engine.setMic(false) }
            when (sc.music) {
                "" -> {}
                "off" -> g.sounds.stopMusic()
                else -> if (!g.sounds.musicPlaying) g.sounds.startMusic(if (sc.music == "on") s.music.trackId else sc.music, s.music.customPath, true)
            }
            if (presentation.active && sc.full != "presentation") presentation.close(silent = true)
            when (sc.full) {
                "starting_soon" -> brain.startStartingSoon()
                "qr" -> brain.showQr(true)
                "offering" -> brain.showOffering(true)
                "pause" -> engine.setPaused(true)
                "presentation" -> s.presentation.uri.takeIf { it.isNotBlank() }?.let { openPresentation(Uri.parse(it), s.presentation.name) }
            }
            if (sc.overlayId.isNotBlank()) s.overlays.firstOrNull { it.id == sc.overlayId }?.let { brain.extras.showOverlay(it) }
            brain.applyStageSettings()
            brain.extras.applyStage()
            if (announce) g.tts.whisper("Adegan ${sc.name}.")
            runCatching { brain.insight.chapter(sc.name) }
            LiveBus.feed("🎬 Adegan: ${sc.name}")
        }
    }

    fun sceneFromSpeech(rest: String) {
        if (s.scenes.isEmpty()) { g.tts.whisper("Belum ada adegan. Buat di menu Alat, Adegan."); return }
        val sc = sceneByName(rest) ?: run { g.tts.whisper("Adegan $rest tidak ditemukan. Ada: " + s.scenes.joinToString(", ") { it.name }); return }
        applyScene(sc)
    }

    fun saveSceneNow(name: String) {
        val sc = captureScene(name)
        g.settings.update { it.copy(scenes = it.scenes + sc) }
        g.tts.whisper("Adegan ${sc.name} disimpan.")
    }

    /** Dipanggil saat susunan acara berpindah: adegan yang ditautkan langsung dipakai. */
    fun onRundown(index: Int) {
        val item = s.rundown.getOrNull(index) ?: return
        if (item.sceneId.isBlank()) return
        s.scenes.firstOrNull { it.id == item.sceneId }?.let { applyScene(it, announce = false) }
    }

    // ================================================================ video
    @Volatile private var musicWasOn = false
    private var videoQueue: ArrayDeque<PlayVideo> = ArrayDeque()
    @Volatile private var mixedAudio = false

    val videoPlaying: Boolean get() = host.videoPlaying

    fun playVideoByName(spoken: String) {
        val list = s.videos
        if (list.isEmpty()) { g.tts.whisper("Daftar video masih kosong. Tambahkan di menu Alat, Video."); return }
        val n = TextTools.normalize(spoken)
        when {
            n.isBlank() -> g.tts.whisper("Sebutkan nama videonya. Ada: " + list.joinToString(", ") { it.name })
            n.contains("acak") || n.contains("random") -> playVideo(list.random())
            n.contains("semua") || n.contains("berurutan") || n.contains("urut") -> playAll()
            else -> {
                val best = list.maxByOrNull { TextTools.overlap(n, it.name) }
                if (best == null || TextTools.overlap(n, best.name) <= 0f) g.tts.whisper("Video $spoken tidak ditemukan. Ada: " + list.joinToString(", ") { it.name })
                else playVideo(best)
            }
        }
    }

    fun playAll() {
        videoQueue = ArrayDeque(s.videos.filter { !it.sponsor })
        if (videoQueue.isEmpty()) { g.tts.whisper("Daftar video kosong."); return }
        playVideo(videoQueue.removeFirst(), keepQueue = true)
    }

    private fun playScheduled() {
        val vs = s.videoSchedule
        val v = s.videos.firstOrNull { it.id == vs.videoId } ?: s.videos.filter { !it.sponsor }.ifEmpty { s.videos }.randomOrNull() ?: return
        playVideo(v)
    }

    /** Memutar video layar penuh dengan suara; setelah selesai kembali ke kamera. */
    fun playVideo(v: PlayVideo, keepQueue: Boolean = false, onDone: (() -> Unit)? = null) {
        if (!keepQueue) videoQueue.clear()
        if (presentation.active) presentation.close(silent = true)
        val internal = LiveBus.stats.value.shareAudioOn
        val uri = Uri.parse(v.uri)
        val gain = Volumes.percent(s, "music").coerceAtLeast(40) / 100f
        stinger {
            musicWasOn = musicWasOn || g.sounds.musicPlaying
            if (g.sounds.musicPlaying) g.sounds.stopMusic()
            val layer = host.video()
            // Tanpa audio internal: suara video dicampur langsung ke siaran (maks. 10 menit)
            mixedAudio = !internal
            layer.play(uri, v.name, muted = !internal, volume = 1f,
                onStart = { durMs ->
                    if (!internal) scope.launch {
                        val pcm = withContext(Dispatchers.IO) { runCatching { AudioDecoder.decode(context, AudioDecoder.Src.UriSrc(uri), 44100, 2, maxSeconds = 600) }.getOrNull() }
                        if (pcm != null && host.videoPlaying) {
                            // lewati bagian yang sudah lewat selama memuat suara
                            val skip = (layer.positionMs * 44100 / 1000 * 2).toInt().coerceIn(0, pcm.size)
                            g.mixer.playEffect(pcm.copyOfRange(skip - skip % 2, pcm.size), gain.coerceIn(0.6f, 1f))
                        }
                    }
                    LiveBus.feed("🎞️ Video: ${v.name} (${durMs / 60000}:${String.format(java.util.Locale.US, "%02d", durMs / 1000 % 60)})")
                },
                onEnd = { err ->
                    if (err != null) g.tts.whisper(err)
                    if (videoQueue.isNotEmpty()) playVideo(videoQueue.removeFirst(), keepQueue = true, onDone = onDone)
                    else finishVideo(onDone)
                })
            g.tts.whisper("Video ${v.name} diputar.")
            runCatching { brain.insight.chapter("Video: ${v.name}") }
        }
    }

    private fun finishVideo(onDone: (() -> Unit)?) {
        stinger {
            host.removeVideo()
            if (musicWasOn) { musicWasOn = false; g.sounds.startMusic(s.music.trackId, s.music.customPath, s.music.loop) }
            g.tts.whisper("Video selesai. Kembali ke kamera.")
            onDone?.invoke()
        }
    }

    fun stopVideo(silent: Boolean = false) {
        videoQueue.clear()
        if (!host.videoPlaying && !silent) { g.tts.whisper("Tidak ada video yang diputar."); return }
        if (mixedAudio) g.mixer.clearEffects()
        if (silent) { host.removeVideo(); return }
        finishVideo(null)
    }

    /** Video dipilih dari galeri saat live, langsung diputar. */
    fun playPicked(uri: Uri, name: String) = playVideo(PlayVideo("pick_" + System.currentTimeMillis(), name.ifBlank { "Video" }, uri.toString()))

    // ================================================================ jeda sponsor
    fun sponsorBreak() {
        val sp = s.sponsor
        val v = s.videos.firstOrNull { it.id == sp.videoId } ?: s.videos.firstOrNull { it.sponsor }
        if (v == null && sp.logos.isEmpty()) { g.tts.whisper("Sponsor belum diatur. Isi di Pengaturan, Paket brand, Sponsor."); return }
        g.tts.whisper("Jeda sponsor.")
        LiveBus.feed("📣 Jeda sponsor")
        if (v != null) { playVideo(v); return }
        // tanpa video: logo sponsor tampil besar 10 detik
        scope.launch {
            val logos = withContext(Dispatchers.IO) { sp.logos.mapNotNull { loadBitmap(it, 900) } }
            if (logos.isEmpty()) return@launch
            stinger { stage.show("full_sponsor", com.natan.streambynatan.overlay.ImageItem(logos.first(), "full", "center", sp.label), 10_000) }
        }
    }

    // ================================================================ presentasi
    fun openPresentation(uri: Uri, name: String) {
        runCatching { pdfReader.clear() }
        stinger {
            presentation.open(uri, name)?.let { g.tts.whisper(it) } ?: runCatching { brain.insight.chapter("Presentasi: $name") }
            g.settings.update { it.copy(presentation = it.presentation.copy(uri = uri.toString(), name = name)) }
        }
    }

    fun closePresentation() { runCatching { pdfReader.clear() }; if (presentation.active) stinger { presentation.close() } else g.tts.whisper("Tidak ada presentasi.") }

    // ================================================================ thumbnail otomatis
    private suspend fun autoThumbnail() {
        val p = s.ytBroadcast
        if (p.thumbnailUri.isNotBlank()) return // memakai thumbnail sendiri
        val videoId = s.youtubeVideoId
        if (!s.enableYouTube || videoId.isBlank()) return
        // tunggu layar pembuka & beberapa detik siaran supaya wajah terlihat
        while (engine.introFinishedAt == 0L && scope.isActive) delay(1000)
        delay(25_000L)
        val frames = ArrayList<Bitmap>()
        repeat(6) {
            if (!scope.isActive) return
            if (stage.showingIds().none { id -> id.startsWith("full") } && !host.videoPlaying) engine.snapshot()?.let { frames += it }
            delay(3000)
        }
        val ok = withContext(Dispatchers.Default) {
            runCatching {
                val bmp = Thumbnails.generate(frames, p.title, p.description, s.thumbnailStyle)
                val bytes = Thumbnails.toJpeg(bmp)
                Thumbnails.save(context, bytes)
                g.ytApi.setThumbnail(videoId, bytes, "image/jpeg")
            }
        }
        frames.forEach { runCatching { it.recycle() } }
        if (ok.isSuccess) { g.tts.whisper("Thumbnail otomatis sudah dipasang di YouTube."); LiveBus.feed("🖼️ Thumbnail otomatis dipasang") }
        else LiveBus.feed("🖼️ Thumbnail otomatis gagal: ${ok.exceptionOrNull()?.message?.take(80)}")
    }

    /** "Buat thumbnail" lewat suara: dibuat ulang dari kamera sekarang. */
    fun thumbnailNow() {
        scope.launch {
            val videoId = s.youtubeVideoId
            if (videoId.isBlank()) { g.tts.whisper("Belum ada siaran YouTube dari aplikasi ini."); return@launch }
            g.tts.whisper("Membuat thumbnail. Lihat ke kamera dan tersenyum.")
            val frames = ArrayList<Bitmap>()
            repeat(4) { delay(1500); engine.snapshot()?.let { frames += it } }
            val r = withContext(Dispatchers.Default) {
                runCatching {
                    val p = s.ytBroadcast
                    val bytes = Thumbnails.toJpeg(Thumbnails.generate(frames, p.title, p.description, s.thumbnailStyle))
                    Thumbnails.save(context, bytes)
                    g.ytApi.setThumbnail(videoId, bytes, "image/jpeg")
                }
            }
            g.tts.whisper(if (r.isSuccess) "Thumbnail baru dipasang." else "Thumbnail gagal dipasang.")
        }
    }
}
