package com.natan.streambynatan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asImageBitmap
import com.natan.streambynatan.BuildConfig
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.*
import com.natan.streambynatan.features.Scheduler
import com.natan.streambynatan.features.SystemHelpers
import com.natan.streambynatan.features.Updater
import com.natan.streambynatan.overlay.Cinematics
import com.natan.streambynatan.overlay.Transitions
import com.natan.streambynatan.ui.theme.Neon
import kotlinx.coroutines.launch
import java.util.UUID

private data class Page(val id: String, val title: String, val subtitle: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

/** Halaman yang sekarang punya tab sendiri (tetap bisa dibuka dari tautan lama). */
private val tabPages = listOf(
    Page("gemini", "Asisten AI & Gemini", "Hallo Natara, kontrol layar saat live, Gemini API key milikmu sendiri", Icons.Filled.SmartToy),
    Page("studio_ai", "Studio AI: thumbnail & judul", "Thumbnail sinematik, judul (maks 100 karakter) & deskripsi YouTube", Icons.Filled.AutoFixHigh),
)

private val pages = listOf(
    Page("rekaman", "Rekaman", "Rekaman lengkap setiap live dan potongannya", Icons.Filled.VideoLibrary),
    Page("progres", "Progres", "Ringkasan tiap live dan perbandingannya", Icons.Filled.Insights),
    Page("keys", "Stream key & server", "YouTube, TikTok, komentar (tanpa API key TikTok)", Icons.Filled.Key),
    Page("video", "Video & koneksi", "Resolusi, bitrate adaptif, sambung ulang, rekam", Icons.Filled.HighQuality),
    Page("features", "Semua fitur", "Nyalakan atau matikan setiap fitur", Icons.Filled.ToggleOn),
    Page("profiles", "Profil live", "Ngobrol santai, Presentasi, Catatan live, Live music, dll", Icons.Filled.Badge),
    Page("tts", "Suara TTS", "Suara, kecepatan, volume (terpisah dari Jieshuo)", Icons.Filled.RecordVoiceOver),
    Page("templates", "Kalimat terima kasih", "Template {nama}, {hadiah}, {jumlah}, {koin}", Icons.Filled.FormatQuote),
    Page("comments", "Komentar & pertanyaan", "Kata tanya, singkatan, filter kata kasar, mute, terjemahan", Icons.Filled.Forum),
    Page("targets", "Target & timer", "Target like/koin/penonton, pengingat waktu", Icons.Filled.Flag),
    Page("tools", "Alat live", "Giveaway, kuis, request lagu, rundown, pengingat, papan nama, jeda", Icons.Filled.Build),
    Page("cues", "Getar, suara & TTS per kejadian", "Atur tanda untuk gift, tamu, koneksi putus, dll", Icons.Filled.Vibration),
    Page("screen", "Teks di layar", "Teks overlay, teks berjalan, subtitle, pengumuman", Icons.Filled.Subtitles),
    Page("faq", "Jawaban otomatis (FAQ)", "Pertanyaan yang sering ditanyakan", Icons.Filled.LiveHelp),
    Page("voice", "Perintah suara", "Kalimat pemicu yang bisa diatur", Icons.Filled.KeyboardVoice),
    Page("notes", "Catatan live & lirik", "Catatan poin, ayat, lirik Live music", Icons.Filled.MenuBook),
    Page("audience", "Penonton & jualan", "Bot perintah !, bar target, notifikasi, kartu ucapan, produk", Icons.Filled.Groups),
    Page("broll", "Saran B-roll dari ucapan", "Gambar, efek suara, teks, dan musik muncul dari kata yang kamu ucapkan", Icons.Filled.AutoAwesomeMotion),
    Page("review", "Review komentar", "Screenshot komentar dari media sosial lain, dipangkas otomatis, ditampilkan saat live", Icons.Filled.RateReview),
    Page("smart", "Kecerdasan & koneksi", "Bisikan suasana, pelatih bicara, ingatan penonton, latihan perintah, internet putus", Icons.Filled.Lightbulb),
    Page("lock", "Kunci Aplikasi", "Sidik jari, PIN, atau kata sandi (bawaan mati)", Icons.Filled.Lock),
    Page("brand", "Paket brand & layar pembuka", "Logo, warna, hitung mundur suaramu, thumbnail otomatis, sponsor, tema musiman", Icons.Filled.Palette),
    Page("media", "Adegan, video & presentasi", "Adegan siap pakai, daftar video, jadwal video, file PDF", Icons.Filled.Slideshow),
    Page("visual", "Tampilan & transisi", "Kartu ayat, kode QR, persembahan, Saweria, pembuka/penutup", Icons.Filled.AutoAwesome),
    Page("sound", "Mikrofon, musik & efek suara", "Peredam bising, gema, musik latar, suara gift", Icons.Filled.Equalizer),
    Page("camera", "Kamera & tamu", "Ganti latar, suara saja, nama kamera, tamu lewat link", Icons.Filled.Groups),
    Page("schedule", "Jadwal live", "Pengingat sebelum live", Icons.Filled.Event),
    Page("account", "Akun & cadangan", "Login, cadangan ke Firebase", Icons.Filled.CloudSync),
    Page("system", "Sistem & pembaruan", "Izin, baterai, Jangan Ganggu, versi baru", Icons.Filled.SystemUpdate),
)

@Composable
fun SettingsHome(open: (String) -> Unit) {
    ScreenColumn {
        ScreenTitle("Pengaturan", "Semua bisa diatur sendiri")
        pages.forEach { p -> NavRow(p.title, p.subtitle, p.icon) { open(p.id) } }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun SettingsPage(activity: MainActivity, id: String, back: () -> Unit) {
    val s by Graph.settings.state.collectAsState()
    val up: ((AppSettings) -> AppSettings) -> Unit = { Graph.settings.update(it) }
    val page = (pages + tabPages).firstOrNull { it.id == id } ?: run { back(); return }
    val registry = androidx.compose.runtime.remember(id) { SaveRegistry() }
    val save: () -> Unit = {
        registry.saveAll()
        activity.message.value = "Pengaturan ${page.title} disimpan."
        back()
    }
    // Rekaman & Progres punya daftar panjang sendiri: tidak dibungkus kolom gulir lagi
    if (id == "rekaman" || id == "progres") {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
            androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) { PageTopBar(onBack = back, onSave = save) }
            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { if (id == "rekaman") LibraryScreen() else ProgressScreen() }
        }
        return
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalSaveRegistry provides registry) { ScreenColumn {
        PageTopBar(onBack = back, onSave = save)
        ScreenTitle(page.title, page.subtitle)
        when (id) {
            "keys" -> KeysPage(activity, s, up)
            "video" -> VideoPage(s, up)
            "features" -> FeaturesPage(s.features) { f -> up { it.copy(features = f) } }
            "profiles" -> ProfilesPage(s, up)
            "tts" -> TtsPage(s, up)
            "templates" -> TemplatesPage(s, up)
            "comments" -> CommentsPage(s, up)
            "targets" -> TargetsPage(s, up)
            "tools" -> LiveToolsPage(activity, s, up)
            "cues" -> CuesPage(s, up)
            "screen" -> ScreenTextPage(s, up)
            "faq" -> FaqPage(activity, s, up)
            "voice" -> VoicePage(s, up)
            "notes" -> NotesPage(s, up)
            "audience" -> AudiencePage(activity, s, up)
            "smart" -> SmartPage(activity, s, up)
            "review" -> ReviewPage(activity, s, up)
            "broll" -> BrollPage(activity, s, up)
            "gemini" -> GeminiPage(activity, s, up)
            "studio_ai" -> StudioAiPage(activity, s, up)
            "lock" -> AppLockPage(activity, s, up)
            "brand" -> BrandPage(activity, s, up)
            "media" -> MediaPage(activity, s, up)
            "visual" -> VisualPage(activity, s, up)
            "sound" -> SoundPage(activity, s, up)
            "camera" -> CameraPage(activity, s, up)
            "schedule" -> SchedulePage(activity, s, up)
            "account" -> AccountPage(activity)
            "system" -> SystemPage(activity, s, up)
        }
        Spacer(Modifier.height(40.dp))
    } }
}

private typealias Up = ((AppSettings) -> AppSettings) -> Unit

@Composable
private fun KeysPage(activity: MainActivity, s: AppSettings, up: Up) {
    var ytKey by remember { mutableStateOf(Graph.secure.get(SecureStore.YOUTUBE_KEY)) }
    var ttKey by remember { mutableStateOf(Graph.secure.get(SecureStore.TIKTOK_KEY)) }
    var ytApi by remember { mutableStateOf(Graph.secure.get(SecureStore.YOUTUBE_API_KEY)) }
    var ytServer by remember { mutableStateOf(s.youtubeServer) }
    var ttServer by remember { mutableStateOf(s.tiktokServer) }
    GlassCard {
        SectionTitle("YouTube")
        SwitchRow("Live ke YouTube", s.enableYouTube) { v -> up { it.copy(enableYouTube = v) } }
        Field("Server YouTube", ytServer) { ytServer = it }
        Field("Stream key YouTube (tetap sama setiap live)", ytKey, secret = true) { ytKey = it }
        val connected by activity.youtubeConnected
        GhostButton(if (connected) "YouTube terhubung" else "Hubungkan YouTube (login Google)", icon = Icons.Filled.Link) { activity.connectYouTube() }
        if (connected) GhostButton("Putuskan YouTube", icon = Icons.Filled.LinkOff) { activity.disconnectYouTube() }
    }
    GlassCard {
        SectionTitle("TikTok")
        SwitchRow("Live ke TikTok", s.enableTikTok) { v -> up { it.copy(enableTikTok = v) } }
        Field("Server TikTok", ttServer) { ttServer = it }
        Field("Stream key TikTok (berganti setiap live)", ttKey, secret = true) { ttKey = it }
        GhostButton("Tempel key TikTok", icon = Icons.Filled.ContentPaste) { activity.clipboardText()?.let { ttKey = it } }
        GhostButton("Ambil stream key TikTok (login di aplikasi)", icon = Icons.Filled.Key) {
            activity.startActivity(android.content.Intent(activity, com.natan.streambynatan.chat.TikTokKeyActivity::class.java))
        }
        Text("Login ke TikTok sendiri di halaman yang terbuka, lalu ketuk Ambil server dan key. Isinya masuk otomatis ke kolom di atas.", color = Neon.Muted)
        // setelah kembali dari halaman pengambilan key, muat ulang isi kolom
        val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
        androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
            val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
                if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                    ttKey = Graph.secure.get(SecureStore.TIKTOK_KEY)
                    ttServer = Graph.settings.current.tiktokServer
                }
            }
            lifecycleOwner.lifecycle.addObserver(obs)
            onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
        }
    }
    // kanal YouTube tambahan: lewat login akun Google lain, atau manual dengan stream key
    SectionTitle("Kanal YouTube tambahan")
    Text("Tambah sebanyak yang kamu mau, lalu pilih kanal mana yang ikut live di halaman Live.", color = Neon.Muted)
    val ytKeys = remember { androidx.compose.runtime.mutableStateMapOf<String, String>().apply { s.ytChannels.forEach { put(it.id, Graph.secure.get("ytkey_" + it.id)) } } }
    s.ytChannels.forEachIndexed { i, ch ->
        fun setC(f: (YtChannel) -> YtChannel) = up { st -> st.copy(ytChannels = st.ytChannels.map { if (it.id == ch.id) f(it) else it }) }
        GlassCard {
            SwitchRow("YouTube ${i + 2}: " + ch.title.ifBlank { "kanal tambahan" }, ch.enabled, ch.account.ifBlank { "stream key manual" }) { v -> setC { it.copy(enabled = v) } }
            if (ch.account.isBlank()) {
                Field("Nama kanal", ch.title) { v -> setC { it.copy(title = v) } }
                Field("Stream key YouTube kanal ini", ytKeys[ch.id] ?: "", secret = true) { ytKeys[ch.id] = it }
                GhostButton("Tempel key", icon = Icons.Filled.ContentPaste) { activity.clipboardText()?.let { ytKeys[ch.id] = it } }
            } else Text("Stream key diambil otomatis saat siaran dibuat.", color = Neon.Muted)
            GhostButton("Hapus kanal ini", icon = Icons.Filled.Delete) {
                Graph.secure.put("ytkey_" + ch.id, "")
                up { st -> st.copy(ytChannels = st.ytChannels.filterNot { it.id == ch.id }) }
            }
        }
    }
    GhostButton("Tambah kanal lewat login Google", icon = Icons.Filled.Link) { activity.addYouTubeAccount() }
    GhostButton("Tambah kanal manual (stream key)", icon = Icons.Filled.Add) {
        up { st -> st.copy(ytChannels = st.ytChannels + YtChannel(java.util.UUID.randomUUID().toString().take(8), title = "Kanal ${st.ytChannels.size + 2}")) }
    }

    SectionTitle("Platform tambahan")
    val extraKeys = remember { androidx.compose.runtime.mutableStateMapOf<String, String>().apply { s.extraPlatforms.forEach { put(it.id, Graph.secure.get("key_" + it.id)) } } }
    s.extraPlatforms.forEach { p ->
        fun setP(f: (PlatformTarget) -> PlatformTarget) = up { st -> st.copy(extraPlatforms = st.extraPlatforms.map { if (it.id == p.id) f(it) else it }) }
        GlassCard {
            SwitchRow("Live ke ${p.name}", p.enabled) { v -> setP { it.copy(enabled = v) } }
            if (p.id.startsWith("custom")) Field("Nama platform", p.name) { v -> setP { it.copy(name = v) } }
            Field("Server RTMP/RTMPS", p.server) { v -> setP { it.copy(server = v.trim()) } }
            Field("Stream key ${p.name}", extraKeys[p.id] ?: "", secret = true) { extraKeys[p.id] = it }
            GhostButton("Tempel key", icon = Icons.Filled.ContentPaste) { activity.clipboardText()?.let { extraKeys[p.id] = it } }
        }
    }
    fun saveKeys() {
        extraKeys.forEach { (id, k) -> Graph.secure.put("key_" + id, k.trim()) }
        ytKeys.forEach { (id, k) -> Graph.secure.put("ytkey_" + id, k.trim()) }
        Graph.secure.put(SecureStore.YOUTUBE_KEY, ytKey.trim())
        Graph.secure.put(SecureStore.TIKTOK_KEY, ttKey.trim())
        up { it.copy(youtubeServer = ytServer.trim(), tiktokServer = ttServer.trim()) }
    }
    RegisterSave { saveKeys() }
    NeonButton("Simpan", icon = Icons.Filled.Save) {
        saveKeys()
        activity.message.value = "Tersimpan (terenkripsi di HP)."
    }
    GlassCard {
        SectionTitle("Komentar & kejadian")
        Field("Username TikTok (tanpa @)", s.tiktokUsername) { v -> up { it.copy(tiktokUsername = v.trim()) } }
        Text("Komentar, hadiah, ikuti, bagikan & penonton TikTok dibaca langsung dari halaman live TikTok kamu. Tidak perlu API key.", color = Neon.Muted)
        GhostButton("Buka halaman TikTok (login / verifikasi)", icon = Icons.Filled.OpenInBrowser) {
            activity.startActivity(android.content.Intent(activity, com.natan.streambynatan.chat.TikTokWebActivity::class.java))
        }
        GhostButton("Sambung ulang komentar TikTok", icon = Icons.Filled.Refresh) { Graph.tiktok.reload() }
        Field("ID video YouTube live (opsional)", s.youtubeVideoId) { v -> up { it.copy(youtubeVideoId = v.trim()) } }
        Field("API key YouTube Data (opsional kalau sudah login Google)", ytApi, secret = true) { ytApi = it; Graph.secure.put(SecureStore.YOUTUBE_API_KEY, it.trim()) }
        Field("Link kanal YouTube (untuk bagikan link)", s.youtubeChannelUrl) { v -> up { it.copy(youtubeChannelUrl = v.trim()) } }
    }
}

@Composable
private fun VideoPage(s: AppSettings, up: Up) {
    val v = s.video
    fun set(f: (VideoConfig) -> VideoConfig) = up { it.copy(video = f(it.video)) }
    GlassCard {
        ChoiceRow("Resolusi", listOf("480" to "480p hemat", "720" to "720p", "1080" to "1080p"), minOf(v.width, v.height).toString()) { r ->
            val short = r.toInt(); val long = short * 16 / 9
            set { it.copy(width = short, height = long) }
        }
        ChoiceRow("Frame per detik", listOf("24" to "24", "30" to "30", "60" to "60"), v.fps.toString()) { f -> set { it.copy(fps = f.toInt()) } }
        SliderRow("Bitrate video", v.bitrateKbps.toFloat(), 600f..8000f, { "${it.toInt()} kbps" }) { b -> set { it.copy(bitrateKbps = b.toInt()) } }
        ChoiceRow("Bitrate audio", listOf("96" to "96 kbps", "128" to "128 kbps", "192" to "192 kbps"), v.audioBitrateKbps.toString()) { a -> set { it.copy(audioBitrateKbps = a.toInt()) } }
        SwitchRow("Tegak (portrait)", v.portrait, "Paling cocok untuk TikTok") { p -> set { it.copy(portrait = p) } }
        SwitchRow("Bitrate adaptif", v.adaptiveBitrate, "Turun otomatis saat internet lemah") { p -> set { it.copy(adaptiveBitrate = p) } }
        SwitchRow("Sambung ulang otomatis", v.autoReconnect) { p -> set { it.copy(autoReconnect = p) } }
        SwitchRow("Rekam live ke HP", v.recordWhileLive, "Diperlukan untuk potongan video per pertanyaan") { p -> set { it.copy(recordWhileLive = p) } }
    }
}

private val featureLabels: List<Triple<String, String, (FeatureToggles) -> Boolean>> = listOf(
    Triple("readComments", "Bacakan komentar", { it.readComments }),
    Triple("commentsToBroadcast", "Bacaan komentar ikut tersiar", { it.commentsToBroadcast }),
    Triple("questionQueue", "Antrean pertanyaan", { it.questionQueue }),
    Triple("thanksGift", "Terima kasih gift", { it.thanksGift }),
    Triple("thanksFollow", "Terima kasih follow", { it.thanksFollow }),
    Triple("thanksShare", "Terima kasih share", { it.thanksShare }),
    Triple("thanksSubscribe", "Terima kasih subscribe", { it.thanksSubscribe }),
    Triple("loyalGreeting", "Sapaan penonton setia", { it.loyalGreeting }),
    Triple("newViewerGreeting", "Sapaan penonton baru", { it.newViewerGreeting }),
    Triple("profanityFilter", "Filter kata kasar", { it.profanityFilter }),
    Triple("translate", "Terjemahan komentar", { it.translate }),
    Triple("polls", "Polling lewat komentar", { it.polls }),
    Triple("targets", "Target live", { it.targets }),
    Triple("liveTimer", "Penghitung waktu live", { it.liveTimer }),
    Triple("ticker", "Teks berjalan", { it.ticker }),
    Triple("overlayText", "Teks overlay", { it.overlayText }),
    Triple("subtitles", "Subtitle otomatis", { it.subtitles }),
    Triple("announcements", "Pengumuman otomatis", { it.announcements }),
    Triple("missedSummary", "Ringkasan komentar terlewat", { it.missedSummary }),
    Triple("leaderboard", "Papan peringkat pendukung", { it.leaderboard }),
    Triple("giftSfx", "Efek suara otomatis untuk gift", { it.giftSfx }),
    Triple("notesWhisper", "Naskah dibisikkan pelan", { it.notesWhisper }),
    Triple("verseFromScript", "Ayat otomatis dari naskah", { it.verseFromScript }),
    Triple("verseFromVoice", "Ayat otomatis dari suara", { it.verseFromVoice }),
    Triple("prayerList", "Daftar permohonan doa", { it.prayerList }),
    Triple("backgroundReplace", "Pengganti latar belakang bisa dipilih saat live (live tetap mulai dengan tampilan asli)", { it.backgroundReplace }),
    Triple("lyrics", "Lirik Live music di layar", { it.lyrics }),
    Triple("offering", "Info persembahan", { it.offering }),
    Triple("saweria", "Saweria", { it.saweria }),
    Triple("intro", "Layar pembuka", { it.intro }),
    Triple("outro", "Layar penutup", { it.outro }),
    Triple("cameraAssistant", "Asisten posisi kamera", { it.cameraAssistant }),
    Triple("autoLight", "Penyesuai cahaya otomatis", { it.autoLight }),
    Triple("transcript", "Transkrip live", { it.transcript }),
    Triple("voiceCommands", "Perintah suara", { it.voiceCommands }),
    Triple("audioOnly", "Mode suara saja", { it.audioOnly }),
    Triple("faq", "Jawaban otomatis (FAQ)", { it.faq }),
    Triple("momentClips", "Potong video per pertanyaan/poin", { it.momentClips }),
    Triple("music", "Musik latar saat mulai", { it.music }),
    Triple("guests", "Tamu & kamera tambahan", { it.guests }),
    Triple("doNotDisturb", "Jangan Ganggu saat live", { it.doNotDisturb }),
    Triple("keepScreenOn", "Layar tetap menyala", { it.keepScreenOn }),
    Triple("progressStats", "Perkembangan antar-live", { it.progressStats }),
    Triple("giveaway", "Giveaway lewat komentar", { it.giveaway }),
    Triple("quiz", "Kuis lewat komentar", { it.quiz }),
    Triple("songRequests", "Request lagu dari penonton", { it.songRequests }),
    Triple("quietWarning", "Peringatan saat live sepi", { it.quietWarning }),
    Triple("drinkReminder", "Pengingat minum", { it.drinkReminder }),
    Triple("batteryWarning", "Peringatan baterai & suhu HP", { it.batteryWarning }),
    Triple("pauseButton", "Tombol jeda layar", { it.pauseButton }),
    Triple("rundown", "Rundown acara", { it.rundown }),
    Triple("practiceReport", "Laporan latihan Catatan live", { it.practiceReport }),
    Triple("themes", "TEMA: gambar layar penuh lewat suara", { it.themes }),
    Triple("nameplate", "Papan nama di layar", { it.nameplate }),
    Triple("cues", "Getar, suara & TTS per kejadian", { it.cues }),
    Triple("touchLock", "Kunci sentuh saat live", { it.touchLock }),
    Triple("musicDucking", "Musik mengecil saat host bicara", { it.musicDucking }),
    Triple("guestClips", "Potong rekaman per tamu", { it.guestClips }),
    Triple("commentCard", "Kartu komentar di layar (perintah suara)", { it.commentCard }),
    Triple("donationCard", "Donasi Saweria: kartu, bunyi notifikasi & dibacakan", { it.donationCard }),
    Triple("brandMark", "Logo & nama brand di kiri atas", { it.brandMark }),
    Triple("clock", "Jam & tanggal di layar siaran", { it.clock }),
    Triple("startingSoon", "Layar Segera Dimulai dengan hitung mundur", { it.startingSoon }),
    Triple("spamFilter", "Saringan spam & link judi", { it.spamFilter }),
    Triple("heatSaver", "Hemat panas otomatis", { it.heatSaver }),
    Triple("readinessVoice", "Cek kesiapan dibacakan saat siaga", { it.readinessVoice }),
    Triple("director", "Sutradara AI untuk kamera tambahan", { it.director }),
    Triple("directorSuggestOnly", "Sutradara AI hanya memberi saran (konfirmasi dulu)", { it.directorSuggestOnly }),
    Triple("pipCameras", "Kamera tambahan kecil di pojok", { it.pipCameras }),
    Triple("guestLeveling", "Samakan kerasnya suara tamu", { it.guestLeveling }),
    Triple("guestCostream", "Tamu boleh ikut menyiarkan ke channelnya", { it.guestCostream }),
    Triple("brandKit", "Paket brand (logo, warna, huruf)", { it.brandKit }),
    Triple("stinger", "Transisi berefek", { it.stinger }),
    Triple("autoThumbnail", "Thumbnail YouTube otomatis", { it.autoThumbnail }),
    Triple("sponsorLogos", "Logo sponsor bergantian", { it.sponsorLogos }),
    Triple("viewerCount", "Jumlah penonton di layar", { it.viewerCount }),
    Triple("waveform", "Gelombang suara di mode suara saja", { it.waveform }),
    Triple("moderatorNoZoom", "Moderator tidak diperbesar saat bicara", { it.moderatorNoZoom }),
    Triple("pdfReader", "Bacakan PDF ke headset", { it.pdfReader }),
    Triple("reviewReadAloud", "Bacakan review komentar ke headset", { it.reviewReadAloud }),
)

/** Mengubah satu saklar berdasarkan nama (lewat JSON supaya ringkas). */
private fun toggle(f: FeatureToggles, key: String, value: Boolean): FeatureToggles {
    val obj = AppJson.encodeToJsonElement(FeatureToggles.serializer(), f) as kotlinx.serialization.json.JsonObject
    val next = kotlinx.serialization.json.JsonObject(obj + (key to kotlinx.serialization.json.JsonPrimitive(value)))
    return AppJson.decodeFromJsonElement(FeatureToggles.serializer(), next)
}

@Composable
fun FeaturesPage(f: FeatureToggles, onChange: (FeatureToggles) -> Unit) {
    GlassCard {
        featureLabels.forEach { (key, label, get) -> SwitchRow(label, get(f)) { onChange(toggle(f, key, it)) } }
    }
}

@Composable
private fun ProfilesPage(s: AppSettings, up: Up) {
    var name by remember { mutableStateOf("") }
    s.profiles.forEach { p ->
        GlassCard {
            Text(p.name + if (p.id == s.activeProfileId) " (aktif)" else "", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Aktifkan", Modifier.weight(1f)) { Graph.settings.activateProfile(p.id) }
                GhostButton("Simpan fitur sekarang", Modifier.weight(1f)) {
                    up { st -> st.copy(profiles = st.profiles.map { if (it.id == p.id) it.copy(features = st.features, noteId = st.activeNoteId) else it }) }
                }
            }
            GhostButton(if (p.preset == null) "Simpan juga kualitas & platform (preset siaran)" else "Perbarui preset siaran (kualitas & platform)") {
                up { st -> st.copy(profiles = st.profiles.map { if (it.id == p.id) it.copy(features = st.features, preset = BroadcastPreset(
                    st.quality, st.enableYouTube, st.enableTikTok,
                    st.extraPlatforms.filter { x -> x.enabled }.map { x -> x.id }, st.ytChannels.filter { x -> x.enabled }.map { x -> x.id })) else it }) }
            }
            if (p.preset != null) Text("Preset: ${p.preset.quality}p · " + listOfNotNull(
                "YouTube".takeIf { p.preset.enableYouTube }, "TikTok".takeIf { p.preset.enableTikTok },
            ).plus(s.extraPlatforms.filter { it.id in p.preset.extraOn }.map { it.name }).joinToString(", ").ifBlank { "tanpa platform" }, color = Neon.Muted)
            ChoiceRow("Template pembuka profil ini", listOf("" to "Bawaan") + Cinematics.templates, p.introTemplate) { t ->
                up { st -> st.copy(profiles = st.profiles.map { if (it.id == p.id) it.copy(introTemplate = t) else it }) }
            }
            if (s.profiles.size > 1) GhostButton("Hapus profil") { up { st -> st.copy(profiles = st.profiles.filterNot { it.id == p.id }) } }
        }
    }
    GlassCard {
        Field("Nama profil baru", name) { name = it }
        NeonButton("Tambah profil dari pengaturan sekarang") {
            if (name.isNotBlank()) up { st -> st.copy(profiles = st.profiles + LiveProfile(UUID.randomUUID().toString().take(6), name, st.features,
                preset = BroadcastPreset(st.quality, st.enableYouTube, st.enableTikTok,
                    st.extraPlatforms.filter { x -> x.enabled }.map { x -> x.id }, st.ytChannels.filter { x -> x.enabled }.map { x -> x.id }))) }
            name = ""
        }
    }
}

@Composable
private fun TtsPage(s: AppSettings, up: Up) {
    val t = s.tts
    fun set(f: (TtsConfig) -> TtsConfig) = up { val n = it.copy(tts = f(it.tts)); Graph.tts.config = n.tts; n }
    GlassCard {
        val voices = remember { Graph.tts.voices() }
        if (voices.isNotEmpty()) ChoiceRow("Suara", listOf("" to "Bawaan") + voices.map { it to it.substringAfter("-").take(24) }, t.voiceName) { v -> set { it.copy(voiceName = v) } }
        SliderRow("Kecepatan", t.rate, 0.5f..2f) { v -> set { it.copy(rate = v) } }
        SliderRow("Nada", t.pitch, 0.5f..2f) { v -> set { it.copy(pitch = v) } }
        SliderRow("Volume", t.volume, 0.1f..1f) { v -> set { it.copy(volume = v) } }
        SliderRow("Kecepatan bisikan", t.whisperRate, 0.5f..2f) { v -> set { it.copy(whisperRate = v) } }
        SliderRow("Kecepatan baca Catatan live", t.scriptRate, 0.4f..1.2f) { v -> set { it.copy(scriptRate = v) } }
        SwitchRow("Dengarkan TTS & efek suara di earphone", t.monitorPublicTts, "Tidak terdengar dobel oleh penonton") { v -> set { it.copy(monitorPublicTts = v) } }
        GhostButton("Coba suara") { Graph.tts.whisper("Halo, ini suara Natara Studio Live.") }
    }
}

@Composable
private fun TemplatesPage(s: AppSettings, up: Up) {
    val t = s.templates
    fun set(f: (Templates) -> Templates) = up { it.copy(templates = f(it.templates)) }
    GlassCard {
        Text("Kata pengganti: {nama} {hadiah} {jumlah} {koin} {pesan} {target}", color = Neon.Muted)
        Field("Gift", t.gift, singleLine = false) { v -> set { it.copy(gift = v) } }
        Field("Follow", t.follow, singleLine = false) { v -> set { it.copy(follow = v) } }
        Field("Subscribe", t.subscribe, singleLine = false) { v -> set { it.copy(subscribe = v) } }
        Field("Share", t.share, singleLine = false) { v -> set { it.copy(share = v) } }
        Field("Super Chat", t.superChat, singleLine = false) { v -> set { it.copy(superChat = v) } }
        Field("Member YouTube", t.member, singleLine = false) { v -> set { it.copy(member = v) } }
        Field("Saweria", t.saweria, singleLine = false) { v -> set { it.copy(saweria = v) } }
        Field("Penonton setia", t.loyal, singleLine = false) { v -> set { it.copy(loyal = v) } }
        Field("Penonton baru", t.newViewer, singleLine = false) { v -> set { it.copy(newViewer = v) } }
        Field("Cara membaca komentar", t.comment, singleLine = false) { v -> set { it.copy(comment = v) } }
        Field("Cara membaca pertanyaan", t.question, singleLine = false) { v -> set { it.copy(question = v) } }
        Field("Target tercapai", t.targetReached, singleLine = false) { v -> set { it.copy(targetReached = v) } }
    }
}

@Composable
private fun CommentsPage(s: AppSettings, up: Up) {
    GlassCard { ListEditor("Kata tanya & pemicu pertanyaan", s.questionWords) { v -> up { it.copy(questionWords = v) } } }
    GlassCard { MapEditor("Singkatan yang dipanjangkan", s.abbreviations) { v -> up { it.copy(abbreviations = v) } } }
    GlassCard { ListEditor("Kata kasar yang disensor", s.profanity) { v -> up { it.copy(profanity = v) } } }
    GlassCard {
        Text("Komentar yang berisi link, kata di bawah ini, komentar beruntun lebih dari 5 dalam 10 detik, atau komentar yang diulang-ulang tidak dibacakan dan tidak tampil. Tetap tercatat di riwayat dengan tanda disaring.", color = Neon.Muted)
        ListEditor("Kata judi & promosi yang disaring", s.blockedWords) { v -> up { it.copy(blockedWords = v) } }
    }
    GlassCard {
        Text("Layar Segera Dimulai", style = MaterialTheme.typography.titleMedium)
        Text("Muncul saat siaran mulai, dengan hitung mundur. Setelah habis otomatis pindah ke kamera. Nyalakan di Fitur: Layar Segera Dimulai.", color = Neon.Muted)
        DurationField("Lama hitung mundur", s.startingSoon.minutes, DurUnit.MIN, min = 1, max = 30) { v -> up { it.copy(startingSoon = it.startingSoon.copy(minutes = v.coerceIn(1, 30))) } }
        Field("Judul", s.startingSoon.title) { v -> up { it.copy(startingSoon = it.startingSoon.copy(title = v)) } }
        Field("Keterangan", s.startingSoon.subtitle, singleLine = false) { v -> up { it.copy(startingSoon = it.startingSoon.copy(subtitle = v)) } }
    }
    GlassCard { ListEditor("Penonton yang di-mute (nama/ID)", s.mutedViewers) { v -> up { it.copy(mutedViewers = v) } } }
    GlassCard { ListEditor("Kata pemicu permohonan doa", s.prayerTriggers) { v -> up { it.copy(prayerTriggers = v) } } }
    GlassCard {
        ChoiceRow("Terjemahkan ke", listOf("id" to "Indonesia", "en" to "Inggris"), s.translate.targetLanguage) { v -> up { it.copy(translate = it.translate.copy(targetLanguage = v)) } }
        SwitchRow("Bacakan hasil terjemahan", s.translate.readTranslated) { v -> up { it.copy(translate = it.translate.copy(readTranslated = v)) } }
        DurationField("Lama polling", s.pollDurationSec, DurUnit.SEC, min = 5, max = 3600) { v -> up { it.copy(pollDurationSec = v) } }
    }
}

@Composable
private fun TargetsPage(s: AppSettings, up: Up) {
    GlassCard {
        NumberField("Target like", s.targets.likes) { v -> up { it.copy(targets = it.targets.copy(likes = v)) } }
        NumberField("Target koin", s.targets.coins) { v -> up { it.copy(targets = it.targets.copy(coins = v)) } }
        NumberField("Target penonton", s.targets.viewers) { v -> up { it.copy(targets = it.targets.copy(viewers = v)) } }
        SwitchRow("Hitung juga total gabungan", s.targets.combined) { v -> up { it.copy(targets = it.targets.copy(combined = v)) } }
    }
    GlassCard {
        DurationField("Pengingat setiap", s.timer.reminderMinutes, DurUnit.MIN) { v -> up { it.copy(timer = it.timer.copy(reminderMinutes = v)) } }
        DurationField("Batas waktu live", s.timer.limitMinutes, DurUnit.MIN, extras = listOf(0 to "Tanpa batas")) { v -> up { it.copy(timer = it.timer.copy(limitMinutes = v)) } }
        DurationField("Peringatan sebelum habis", s.timer.warnBeforeMinutes, DurUnit.MIN) { v -> up { it.copy(timer = it.timer.copy(warnBeforeMinutes = v)) } }
    }
}

@Composable
private fun ScreenTextPage(s: AppSettings, up: Up) {
    GlassCard {
        Field("Teks overlay (atas layar)", s.overlayText, singleLine = false) { v -> up { it.copy(overlayText = v) } }
        Field("Teks berjalan", s.ticker.text, singleLine = false) { v -> up { it.copy(ticker = it.ticker.copy(text = v)) } }
        SliderRow("Kecepatan teks berjalan", s.ticker.speed, 0.3f..3f) { v -> up { it.copy(ticker = it.ticker.copy(speed = v)) } }
        SliderRow("Ukuran subtitle", s.subtitles.textSize, 0.6f..1.8f) { v -> up { it.copy(subtitles = it.subtitles.copy(textSize = v)) } }
    }
    SectionTitle("Pengumuman otomatis")
    s.announcements.forEachIndexed { i, a ->
        GlassCard {
            Field("Kalimat", a.text, singleLine = false) { v -> up { st -> st.copy(announcements = st.announcements.mapIndexed { j, x -> if (j == i) x.copy(text = v) else x }) } }
            DurationField("Diulang setiap", a.everyMinutes, DurUnit.MIN) { v -> up { st -> st.copy(announcements = st.announcements.mapIndexed { j, x -> if (j == i) x.copy(everyMinutes = v) else x }) } }
            ChoiceRow("Cara", listOf("tts" to "Dibacakan", "screen" to "Di layar", "both" to "Keduanya"), a.mode) { v -> up { st -> st.copy(announcements = st.announcements.mapIndexed { j, x -> if (j == i) x.copy(mode = v) else x }) } }
            GhostButton("Hapus") { up { st -> st.copy(announcements = st.announcements.filterIndexed { j, _ -> j != i }) } }
        }
    }
    GhostButton("Tambah pengumuman", icon = Icons.Filled.Add) { up { it.copy(announcements = it.announcements + Announcement("Pengumuman baru")) } }
}

@Composable
private fun FaqPage(activity: MainActivity, s: AppSettings, up: Up) {
    s.faq.forEachIndexed { i, f ->
        fun set(n: FaqItem) = up { st -> st.copy(faq = st.faq.mapIndexed { j, x -> if (j == i) n else x }) }
        GlassCard {
            ListEditor("Kata kunci pertanyaan", f.keywords) { set(f.copy(keywords = it)) }
            Field("Jawaban", f.answer, singleLine = false) { set(f.copy(answer = it)) }
            ChoiceRow("Cara menjawab", listOf("tts" to "Dibacakan", "image" to "Gambar", "both" to "Keduanya"), f.mode) { set(f.copy(mode = it)) }
            GhostButton(if (f.imagePath.isBlank()) "Pilih gambar jawaban" else "Gambar dipilih", icon = Icons.Filled.Image) {
                activity.pick(arrayOf("image/*")) { u -> set(f.copy(imagePath = u.toString())) }
            }
            GhostButton("Hapus") { up { st -> st.copy(faq = st.faq.filterIndexed { j, _ -> j != i }) } }
        }
    }
    GhostButton("Tambah pertanyaan", icon = Icons.Filled.Add) { up { it.copy(faq = it.faq + FaqItem(listOf("kata kunci"), "Jawaban")) } }
    GlassCard { ListEditor("Kalimat perintah untuk menampilkan jawaban", s.faqCommandPhrases) { v -> up { it.copy(faqCommandPhrases = v) } } }
}

internal val actionLabels = mapOf(
    "next_question" to "Pertanyaan berikutnya", "repeat_question" to "Ulangi pertanyaan", "hold_question" to "Tahan",
    "skip_question" to "Lewati", "finish_question" to "Selesai menjawab", "go_live" to "Mulai live sekarang", "end_live" to "Akhiri live sekarang", "missed_summary" to "Ringkasan komentar", "top_supporters" to "Pendukung teratas",
    "read_prayers" to "Bacakan doa", "show_qr" to "Tampilkan kode QR", "hide_qr" to "Sembunyikan kode QR",
    "show_offering" to "Tampilkan persembahan", "hide_offering" to "Sembunyikan persembahan", "show_answer" to "Tampilkan jawaban",
    "hide_overlay" to "Tutup tampilan", "next_point" to "Poin berikutnya", "camera_front" to "Kamera depan",
    "camera_back" to "Kamera belakang", "switch_camera" to "Pindah ke kamera (diikuti nama kamera)", "mic_off" to "Matikan mikrofon",
    "mic_on" to "Nyalakan mikrofon", "poll_result" to "Hasil polling", "live_time" to "Durasi live", "music_toggle" to "Putar/hentikan musik",
    "pause_screen" to "Jeda layar", "resume_screen" to "Buka layar", "giveaway_draw" to "Undi pemenang", "quiz_next" to "Kuis berikutnya",
    "next_song" to "Lagu berikutnya", "rundown_next" to "Acara berikutnya", "live_status" to "Status live (durasi, penonton, sambungan, baterai, suhu)",
    "show_last_comment" to "Tampilkan komentar terakhir di layar", "show_comment_from" to "Tampilkan komentar dari (diikuti nama penonton)",
    "hide_comment" to "Tutup kartu komentar", "skip_countdown" to "Lewati hitung mundur Segera Dimulai", "readiness" to "Cek kesiapan live",
    "director_on" to "Sutradara AI otomatis", "director_off" to "Matikan sutradara AI", "director_accept" to "Terima saran sutradara",
    "director_reject" to "Abaikan saran sutradara", "pip_on" to "Tampilkan kamera kecil (gambar dalam gambar)", "pip_off" to "Tutup kamera kecil",
    "voice_change" to "Ubah suara jadi (perempuan, laki-laki, anak, kakek, nenek, bapak, ibu, asli)",
    "studio_voice" to "Pakai suara (radio, podcast, panggung, alami)", "monitor_on" to "Dengar suara siaran di headset", "monitor_off" to "Berhenti dengar suara siaran", "guest_onstage" to "Naikkan tamu dari belakang panggung",
    "scene" to "Pakai adegan (sebutkan namanya)", "scene_save" to "Simpan keadaan sekarang jadi adegan", "sponsor_break" to "Jeda sponsor",
    "video_play" to "Putar video (sebutkan nama, acak, atau semua)", "video_stop" to "Hentikan video",
    "pres_next" to "Presentasi: halaman berikutnya", "pres_prev" to "Presentasi: halaman sebelumnya", "pres_goto" to "Presentasi: ke halaman (nomor)",
    "pres_first" to "Presentasi: halaman pertama", "pres_last" to "Presentasi: halaman terakhir", "pres_down" to "Presentasi: geser ke bawah",
    "pres_up" to "Presentasi: geser ke atas", "pres_where" to "Presentasi: halaman berapa", "pres_close" to "Tutup presentasi",
    "thumbnail_now" to "Buat thumbnail baru dari kamera",
    "celebrate" to "Momen perayaan (konfeti)", "loyal_board" to "Papan penonton setia", "birthday" to "Kartu ulang tahun (sebutkan nama)",
    "show_product" to "Tampilkan kartu produk (sebutkan nama/kode)", "hide_product" to "Tutup kartu produk", "read_orders" to "Bacakan pesanan",
    "new_viewer_summary" to "Ringkasan untuk penonton baru", "mood_report" to "Laporan suasana live", "highlight" to "Tandai momen sorotan",
    "chapter" to "Bab YouTube baru (sebutkan judul)", "poll_results" to "Hasil polling", "resume_live" to "Lanjutkan live setelah internet kembali",
    "pdf_read" to "Bacakan halaman PDF ke headset", "pdf_repeat" to "Ulangi kalimat PDF", "pdf_back" to "Kalimat PDF sebelumnya",
    "pdf_back2" to "Mundur dua kalimat", "pdf_back3" to "Mundur tiga kalimat", "pdf_back5" to "Mundur lima kalimat",
    "pdf_next" to "Kalimat PDF berikutnya", "pdf_paragraph" to "Ulangi paragraf PDF", "pdf_from" to "Ulangi dari kata yang disebut",
    "pdf_top" to "Baca dari awal halaman", "pdf_pause" to "Jeda membaca PDF", "pdf_resume" to "Lanjut membaca PDF", "pdf_stop" to "Berhenti membaca PDF",
    "broll_accept" to "Pasang saran B-roll", "broll_skip" to "Lewati saran B-roll", "broll_on" to "Nyalakan saran B-roll",
    "broll_off" to "Matikan saran B-roll", "broll_hide" to "Tutup gambar B-roll",
    "yt_webchat" to "Buka chat YouTube (halaman web, tanpa kuota)", "screen_start" to "Mulai berbagi layar", "share_link" to "Bagikan link live", "stop_platforms" to "Hentikan siaran sosial media (live di aplikasi tetap jalan)",
    "review_show" to "Tampilkan review komentar", "review_next" to "Review komentar berikutnya", "review_prev" to "Review komentar sebelumnya",
    "review_close" to "Tutup review komentar", "review_repeat" to "Bacakan lagi review komentar",
    "screen_read" to "Baca layar yang dibagikan", "screen_read_top" to "Baca bagian atas layar", "screen_read_bottom" to "Baca bagian bawah layar",
    "screen_read_more" to "Lanjut baca layar (tulisan baru setelah digeser)", "screen_read_from" to "Baca layar dari kata yang disebut",
    "screen_stop" to "Hentikan berbagi layar & kembali ke aplikasi",
    "pdf_slower" to "Baca PDF lebih pelan", "pdf_faster" to "Baca PDF lebih cepat", "pdf_where" to "Posisi kalimat PDF",
)

@Composable
private fun VoicePage(s: AppSettings, up: Up) {
    s.voiceCommands.forEach { (action, phrases) ->
        GlassCard {
            ListEditor(actionLabels[action] ?: action, phrases) { v -> up { st -> st.copy(voiceCommands = LinkedHashMap(st.voiceCommands).apply { put(action, v) }) } }
        }
    }
}

@Composable
private fun NotesPage(s: AppSettings, up: Up) {
    GlassCard {
        Text("Tulis naskah lengkap. Baris diawali # menjadi judul poin. Ayat ditulis: [Yohanes 3:16] Karena begitu besar kasih Allah…", color = Neon.Muted)
    }
    s.notes.forEach { n ->
        GlassCard {
            Field("Judul", n.title) { v -> up { st -> st.copy(notes = st.notes.map { if (it.id == n.id) it.copy(title = v) else it }) } }
            Field("Naskah / catatan poin", n.content, singleLine = false, minLines = 8) { v -> up { st -> st.copy(notes = st.notes.map { if (it.id == n.id) it.copy(content = v) else it }) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton(if (s.activeNoteId == n.id) "Dipakai" else "Pakai", Modifier.weight(1f)) { up { it.copy(activeNoteId = n.id) } }
                GhostButton("Hapus", Modifier.weight(1f)) { up { st -> st.copy(notes = st.notes.filterNot { it.id == n.id }) } }
            }
        }
    }
    GhostButton("Tambah naskah", icon = Icons.Filled.Add) { up { it.copy(notes = it.notes + NoteScript(UUID.randomUUID().toString().take(6), "Naskah baru", "# Poin 1\n")) } }
    SectionTitle("Lirik Live music")
    s.lyrics.forEach { l ->
        GlassCard {
            Field("Judul lagu", l.title) { v -> up { st -> st.copy(lyrics = st.lyrics.map { if (it.id == l.id) it.copy(title = v) else it }) } }
            Field("Lirik (satu baris per baris)", l.lines, singleLine = false, minLines = 6) { v -> up { st -> st.copy(lyrics = st.lyrics.map { if (it.id == l.id) it.copy(lines = v) else it }) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton(if (s.activeLyricId == l.id) "Dipakai" else "Pakai", Modifier.weight(1f)) { up { it.copy(activeLyricId = l.id) } }
                GhostButton("Hapus", Modifier.weight(1f)) { up { st -> st.copy(lyrics = st.lyrics.filterNot { it.id == l.id }) } }
            }
        }
    }
    GhostButton("Tambah lagu", icon = Icons.Filled.Add) { up { it.copy(lyrics = it.lyrics + LyricSong(UUID.randomUUID().toString().take(6), "Lagu baru", "")) } }
}

private val sizes = listOf("small" to "Kecil di pojok", "medium" to "Sedang", "full" to "Penuh layar")
private val positions = listOf("top_left" to "Kiri atas", "top_right" to "Kanan atas", "center" to "Tengah", "bottom_left" to "Kiri bawah", "bottom_right" to "Kanan bawah")

@Composable
private fun VisualPage(activity: MainActivity, s: AppSettings, up: Up) {
    GlassCard {
        SectionTitle("Transisi")
        ChoiceRow("Gaya transisi", Transitions.styles, s.transition.style) { v -> up { it.copy(transition = it.transition.copy(style = v)) } }
        SliderRow("Kecepatan transisi", s.transition.durationMs.toFloat(), 150f..2000f, { "${it.toInt()} ms" }) { v -> up { it.copy(transition = it.transition.copy(durationMs = v.toInt())) } }
    }
    GlassCard {
        SectionTitle("Kartu ayat")
        ColorRow("Warna latar 1", s.verseCard.bgColor) { v -> up { it.copy(verseCard = it.verseCard.copy(bgColor = v)) } }
        ColorRow("Warna latar 2", s.verseCard.bgColor2) { v -> up { it.copy(verseCard = it.verseCard.copy(bgColor2 = v)) } }
        ColorRow("Warna huruf", s.verseCard.textColor) { v -> up { it.copy(verseCard = it.verseCard.copy(textColor = v)) } }
        ColorRow("Warna aksen", s.verseCard.accentColor) { v -> up { it.copy(verseCard = it.verseCard.copy(accentColor = v)) } }
        SliderRow("Ukuran huruf", s.verseCard.fontScale, 0.6f..1.6f) { v -> up { it.copy(verseCard = it.verseCard.copy(fontScale = v)) } }
        GhostButton(if (s.verseCard.bgImage.isBlank()) "Pakai foto sendiri sebagai latar" else "Foto latar dipilih (ketuk untuk ganti)", icon = Icons.Filled.Image) {
            activity.pick(arrayOf("image/*")) { u -> up { it.copy(verseCard = it.verseCard.copy(bgImage = u.toString())) } }
        }
        if (s.verseCard.bgImage.isNotBlank()) GhostButton("Hapus foto latar") { up { it.copy(verseCard = it.verseCard.copy(bgImage = "")) } }
        DurationField("Sembunyikan ayat dari suara setelah diam", s.silenceToHideVerseMs, DurUnit.MS) { v -> up { it.copy(silenceToHideVerseMs = v) } }
    }
    GlassCard {
        SectionTitle("Saweria")
        var overlay by remember { mutableStateOf(Graph.secure.get(SecureStore.SAWERIA_OVERLAY)) }
        Field("Link halaman Saweria (saweria.co/namamu)", s.saweria.pageLink) { v -> up { it.copy(saweria = it.saweria.copy(pageLink = v.trim())) } }
        Field("Link overlay Alert Saweria (rahasia)", overlay, secret = true) { overlay = it; Graph.secure.put(SecureStore.SAWERIA_OVERLAY, it.trim()) }
        if (overlay.contains("mediashare", ignoreCase = true)) Text("Ini link Mediashare, bukan Alert. Di Saweria, salin link dari bagian ALERT (berisi kata alert), lalu tempel di sini. Link Mediashare ditempel di kolom di bawah.", color = Neon.Red)
        Text("Untuk notifikasi donasi: dibacakan, diberi ucapan terima kasih, dan tampil di layar.", color = Neon.Muted)
        SwitchRow("Terima donasi lewat webhook (disarankan, lebih ringan)", s.saweria.webhook) { v -> up { it.copy(saweria = it.saweria.copy(webhook = v)) } }
        if (s.saweria.webhook) {
            var hookUrl by remember { mutableStateOf(com.natan.streambynatan.features.SaweriaHook.webhookUrl(activity)) }
            Text("Dengan webhook, Saweria langsung mengirim data donasi ke aplikasi lewat server Natara. HP tidak perlu membuka halaman overlay tersembunyi, jadi lebih ringan dan tidak ada donasi yang terlewat.", color = Neon.Muted)
            Text("Cara memasang:", style = MaterialTheme.typography.titleSmall)
            Text("1. Tekan Salin alamat webhook di bawah.\n2. Buka halaman Integrasi di Saweria (tombol di bawah), cari bagian Webhook.\n3. Tempel alamatnya, nyalakan, lalu simpan.\n4. Pastikan link overlay Alert di atas sudah diisi: aplikasi memakainya untuk memastikan donasi benar-benar dari Saweria.", color = Neon.Muted)
            Text(hookUrl, color = Neon.Cyan, modifier = Modifier.semantics { contentDescription = "Alamat webhook Saweria milikmu" })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Salin alamat webhook", Modifier.weight(1f), Icons.Filled.ContentCopy) {
                    activity.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Webhook Saweria", hookUrl))
                    activity.message.value = "Alamat webhook disalin. Tempel di Saweria, bagian Integrasi, Webhook."
                }
                GhostButton("Buka Integrasi Saweria", Modifier.weight(1f), Icons.Filled.OpenInNew) {
                    runCatching { activity.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://saweria.co/admin/integrations"))) }
                }
            }
            if (com.natan.streambynatan.features.SaweriaHook.streamKeyFrom(overlay).isBlank())
                Text("Link overlay Alert belum diisi. Tanpa itu, donasi tetap masuk tapi tidak bisa dipastikan keasliannya.", color = Neon.Amber)
            GhostButton("Buat alamat webhook baru (kalau alamat lama tersebar)") {
                hookUrl = "${com.natan.streambynatan.core.NataraApi.BASES[0]}/v1/saweria/${com.natan.streambynatan.features.SaweriaHook.resetHook(activity)}"
                activity.message.value = "Alamat webhook baru dibuat. Ganti juga alamatnya di Saweria."
            }
        }
        var mediaShare by remember { mutableStateOf(Graph.secure.get(SecureStore.SAWERIA_MEDIASHARE)) }
        Field("Link Mediashare Saweria (rahasia)", mediaShare, secret = true) { mediaShare = it; Graph.secure.put(SecureStore.SAWERIA_MEDIASHARE, it.trim()) }
        if (mediaShare.contains("/alert", ignoreCase = true)) Text("Ini link Alert, bukan Mediashare. Di Saweria, salin link dari bagian MEDIASHARE.", color = Neon.Red)
        Text("Untuk video atau lagu kiriman penonton saat menyawer. Tampil di siaran; suaranya ikut tersiar karena audio internal selalu aktif (izinkan rekam layar saat mulai live). Bisa dimatikan saat live dari menu Alat. Kosongkan kalau tidak dipakai.", color = Neon.Muted)
        Field("Tulisan di atas kode QR", s.qrStyle.title) { v -> up { it.copy(qrStyle = it.qrStyle.copy(title = v)) } }
        ColorRow("Warna latar QR", s.qrStyle.bgColor) { v -> up { it.copy(qrStyle = it.qrStyle.copy(bgColor = v)) } }
        ColorRow("Warna kode QR", s.qrStyle.fgColor) { v -> up { it.copy(qrStyle = it.qrStyle.copy(fgColor = v)) } }
        ColorRow("Warna tulisan QR", s.qrStyle.textColor) { v -> up { it.copy(qrStyle = it.qrStyle.copy(textColor = v)) } }
        ChoiceRow("Ukuran QR", sizes, s.qrStyle.size) { v -> up { it.copy(qrStyle = it.qrStyle.copy(size = v)) } }
        ChoiceRow("Posisi QR", positions, s.qrStyle.position) { v -> up { it.copy(qrStyle = it.qrStyle.copy(position = v)) } }
        DurationField("Lama tampil QR", s.qrStyle.durationSec, DurUnit.SEC, wholeLive = true) { v -> up { it.copy(qrStyle = it.qrStyle.copy(durationSec = v)) } }
    }
    GlassCard {
        SectionTitle("Info persembahan / donasi")
        GhostButton(if (s.offering.imagePath.isBlank()) "Pilih gambar QRIS / rekening" else "Gambar dipilih", icon = Icons.Filled.Image) {
            activity.pick(arrayOf("image/*")) { u -> up { it.copy(offering = it.offering.copy(imagePath = u.toString())) } }
        }
        Field("Keterangan", s.offering.text, singleLine = false) { v -> up { it.copy(offering = it.offering.copy(text = v)) } }
        ChoiceRow("Ukuran", sizes, s.offering.size) { v -> up { it.copy(offering = it.offering.copy(size = v)) } }
        ChoiceRow("Posisi", positions, s.offering.position) { v -> up { it.copy(offering = it.offering.copy(position = v)) } }
        DurationField("Lama tampil", s.offering.durationSec, DurUnit.SEC, wholeLive = true) { v -> up { it.copy(offering = it.offering.copy(durationSec = v)) } }
    }
    GlassCard {
        SectionTitle("Layar pembuka & penutup sinematik")
        ChoiceRow("Template pembuka", Cinematics.templates, s.intro.introTemplate) { v -> up { it.copy(intro = it.intro.copy(introTemplate = v)) } }
        Field("Judul pembuka", s.intro.title) { v -> up { it.copy(intro = it.intro.copy(title = v)) } }
        Field("Subjudul pembuka", s.intro.subtitle) { v -> up { it.copy(intro = it.intro.copy(subtitle = v)) } }
        SwitchRow("Hitung mundur", s.intro.countdown) { v -> up { it.copy(intro = it.intro.copy(countdown = v)) } }
        ChoiceRow("Template penutup", Cinematics.templates, s.intro.outroTemplate) { v -> up { it.copy(intro = it.intro.copy(outroTemplate = v)) } }
        Field("Judul penutup", s.intro.outroTitle) { v -> up { it.copy(intro = it.intro.copy(outroTitle = v)) } }
        Field("Subjudul penutup", s.intro.outroSubtitle) { v -> up { it.copy(intro = it.intro.copy(outroSubtitle = v)) } }
        SliderRow("Lama tampil", s.intro.durationSec.toFloat(), 3f..30f, { "${it.toInt()} detik" }) { v -> up { it.copy(intro = it.intro.copy(durationSec = v.toInt())) } }
        val music = Graph.sounds.musicTracks
        if (music.isNotEmpty()) ChoiceRow("Musik pembuka/penutup", music.map { it.id to it.label }, s.intro.musicId) { v -> up { it.copy(intro = it.intro.copy(musicId = v)) } }
    }
}

@Composable
private fun SoundPage(activity: MainActivity, s: AppSettings, up: Up) {
    val fx = s.micFx
    fun setFx(f: (MicFx) -> MicFx) = up { it.copy(micFx = f(it.micFx)) }
    GlassCard {
        SectionTitle("Mikrofon")
        SwitchRow("Peredam bising (bawaan Android)", fx.noiseSuppressor, "Berlaku saat live berikutnya") { v -> setFx { it.copy(noiseSuppressor = v) } }
        SwitchRow("Peredam bising kuat", fx.strongNoiseGate, "Meredam kipas, kendaraan, keramaian saat kamu diam") { v -> setFx { it.copy(strongNoiseGate = v) } }
        SwitchRow("Peredam bising AI (RNNoise)", fx.aiNoiseSuppression, "Paling kuat: meredam kipas, kendaraan, keramaian, suaramu tetap jelas") { v -> setFx { it.copy(aiNoiseSuppression = v) } }
        SwitchRow("Penyeimbang volume", fx.volumeBalancer, "Suara tidak naik turun") { v -> setFx { it.copy(volumeBalancer = v) } }
        SwitchRow("Gema ringan (seperti di gedung gereja)", fx.reverb) { v -> setFx { it.copy(reverb = v) } }
        if (fx.reverb) SliderRow("Kekuatan gema", fx.reverbAmount, 0.05f..0.8f) { v -> setFx { it.copy(reverbAmount = v) } }
        SliderRow("Volume mikrofon", fx.micVolume, 0f..2f) { v -> setFx { it.copy(micVolume = v) } }
        SliderRow("Volume audio internal", fx.internalVolume, 0f..2f) { v -> setFx { it.copy(internalVolume = v) } }
    }
    GlassCard {
        SectionTitle("Musik latar")
        val tracks = Graph.sounds.musicTracks
        ChoiceRow("Pilih musik", tracks.map { it.id to "${it.label} (${it.mood})" }, s.music.trackId) { v -> up { it.copy(music = it.music.copy(trackId = v, customPath = "")) } }
        GhostButton(if (s.music.customPath.isBlank()) "Pakai lagu sendiri dari HP" else "Lagu sendiri dipilih", icon = Icons.Filled.LibraryMusic) {
            activity.pick(arrayOf("audio/*")) { u -> up { it.copy(music = it.music.copy(customPath = u.toString())) } }
        }
        SliderRow("Volume musik", s.music.volume, 0f..1f) { v -> up { it.copy(music = it.music.copy(volume = v)) }; Graph.mixer.musicGain = v }
        SwitchRow("Ulangi terus", s.music.loop) { v -> up { it.copy(music = it.music.copy(loop = v)) } }
        Text("Musik dari Incompetech wajib mencantumkan kredit Kevin MacLeod (lihat Sistem > Kredit).", color = Neon.Muted)
    }
    val allSounds = Graph.sounds.effects.map { it.id to it.label } + s.customSounds.map { it.id to "${it.name} (punyaku)" }
    GlassCard {
        SectionTitle("Efek suara otomatis untuk gift")
        ChoiceRow("Gift kecil", allSounds, s.giftSfx.smallSound) { v -> up { it.copy(giftSfx = it.giftSfx.copy(smallSound = v)) } }
        ChoiceRow("Gift besar", allSounds, s.giftSfx.bigSound) { v -> up { it.copy(giftSfx = it.giftSfx.copy(bigSound = v)) } }
        ChoiceRow("Follow / subscribe", allSounds, s.giftSfx.followSound) { v -> up { it.copy(giftSfx = it.giftSfx.copy(followSound = v)) } }
        ChoiceRow("Share", allSounds, s.giftSfx.shareSound) { v -> up { it.copy(giftSfx = it.giftSfx.copy(shareSound = v)) } }
        NumberField("Batas gift besar (koin)", s.giftSfx.bigThresholdCoins) { v -> up { it.copy(giftSfx = it.giftSfx.copy(bigThresholdCoins = v)) } }
        SliderRow("Volume efek suara", s.giftSfx.volume, 0f..1.5f) { v -> up { it.copy(giftSfx = it.giftSfx.copy(volume = v)) } }
    }
    GlassCard {
        SectionTitle("Efek suara sendiri (dari file audio atau video)")
        s.customSounds.forEach { c ->
            Text(c.name, style = MaterialTheme.typography.titleMedium)
            DurationField("Mulai dari detik ke", c.startMs.toInt(), DurUnit.MS) { v -> up { st -> st.copy(customSounds = st.customSounds.map { if (it.id == c.id) it.copy(startMs = v.toLong()) else it }) }; Graph.sounds.invalidate(c.id) }
            DurationField("Selesai di detik ke", c.endMs.toInt(), DurUnit.MS, extras = listOf(0 to "Sampai habis")) { v -> up { st -> st.copy(customSounds = st.customSounds.map { if (it.id == c.id) it.copy(endMs = v.toLong()) else it }) }; Graph.sounds.invalidate(c.id) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Coba", Modifier.weight(1f)) { Graph.mixer.active = true; Graph.sounds.play(c.id, 1f, s.customSounds) }
                GhostButton("Hapus", Modifier.weight(1f)) { up { st -> st.copy(customSounds = st.customSounds.filterNot { it.id == c.id }, floatingSfx = st.floatingSfx - c.id) } }
            }
        }
        GhostButton("Tambah dari file audio/video", icon = Icons.Filled.Add) {
            activity.pick(arrayOf("audio/*", "video/*")) { u ->
                val name = u.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Suara saya"
                up { it.copy(customSounds = it.customSounds + CustomSound("my_" + UUID.randomUUID().toString().take(6), name, u.toString())) }
            }
        }
    }
    GlassCard {
        SectionTitle("Pintasan efek suara (jendela mengambang & layar live)")
        allSounds.forEach { (sid, label) ->
            SwitchRow(label, sid in s.floatingSfx) { on -> up { it.copy(floatingSfx = if (on) (it.floatingSfx + sid).distinct() else it.floatingSfx - sid) } }
        }
    }
}

@Composable
private fun CameraPage(activity: MainActivity, s: AppSettings, up: Up) {
    GlassCard {
        SectionTitle("Pengganti latar belakang")
        ChoiceRow("Jenis latar", listOf("blur" to "Efek buram", "image" to "Gambar", "video" to "Video"), s.background.type) { v -> up { it.copy(background = it.background.copy(type = v)) } }
        GhostButton(if (s.background.path.isBlank()) "Pilih gambar/video latar" else "Latar dipilih", icon = Icons.Filled.Wallpaper) {
            activity.pick(arrayOf("image/*", "video/*")) { u ->
                val isVideo = activity.contentResolver.getType(u)?.startsWith("video") == true
                up { it.copy(background = BackgroundConfig(if (isVideo) "video" else "image", u.toString())) }
            }
        }
        Text("Fitur ini cukup berat: HP bisa lebih cepat panas dan baterai lebih boros.", color = Neon.Muted)
    }
    GlassCard {
        SectionTitle("Mode suara saja")
        GhostButton(if (s.audioOnlyImage.isBlank()) "Pilih gambar (misal salib / foto profil)" else "Gambar dipilih", icon = Icons.Filled.Image) {
            activity.pick(arrayOf("image/*")) { u -> up { it.copy(audioOnlyImage = u.toString()) } }
        }
    }
    GlassCard {
        SectionTitle("Nama kamera (untuk perintah suara)")
        Field("Kamera depan", s.cameraNames["depan"] ?: "") { v -> up { it.copy(cameraNames = it.cameraNames + ("depan" to v)) } }
        Field("Kamera belakang", s.cameraNames["belakang"] ?: "") { v -> up { it.copy(cameraNames = it.cameraNames + ("belakang" to v)) } }
        Text("HP lain yang tersambung memakai nama yang diisi di HP itu, misal \"kamera mimbar\". Ucapkan \"pindah ke kamera mimbar\".", color = Neon.Muted)
    }
    GlassCard {
        SectionTitle("Tamu & kamera tambahan (WebRTC)")
        Field("Alamat halaman tamu (Firebase Hosting)", s.guest.webBaseUrl) { v -> up { it.copy(guest = it.guest.copy(webBaseUrl = v.trim())) } }
        Field("Server TURN (opsional)", s.guest.turnUrl) { v -> up { it.copy(guest = it.guest.copy(turnUrl = v.trim())) } }
        Field("Nama pengguna TURN", s.guest.turnUser) { v -> up { it.copy(guest = it.guest.copy(turnUser = v)) } }
        Field("Kata sandi TURN", s.guest.turnPass, secret = true) { v -> up { it.copy(guest = it.guest.copy(turnPass = v)) } }
        SwitchRow("Tamu di ruang tunggu bisa menonton siaran (480p)", s.guest.waitingRoomBroadcast) { v -> up { it.copy(guest = it.guest.copy(waitingRoomBroadcast = v)) } }
        var link by remember { mutableStateOf("") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Link tamu (tetap)", Modifier.weight(1f)) { link = Graph.guests.link(s.guest, "guest") }
            GhostButton("Link kamera HP lain", Modifier.weight(1f)) { if (Graph.guests.start(s.guest)) link = Graph.guests.link(s.guest, "camera") else activity.message.value = "Firebase belum diatur." }
        }
        if (link.isNotBlank()) {
            Text("Link ini tetap milikmu dan bisa dipakai di setiap live. Untuk membuat link baru, buka menu Tamu, lalu Link & kode QR undangan, lalu Buat link baru.", color = Neon.Muted)
            Text(link, color = Neon.Cyan)
            val bmp = remember(link) { com.natan.streambynatan.overlay.QrItem.makeQr(link, 480, 0xFF000000.toInt(), 0xFFFFFFFF.toInt()) }
            androidx.compose.foundation.Image(bmp.asImageBitmap(), "Kode QR untuk bergabung", Modifier.height(220.dp))
            GhostButton("Bagikan link", icon = Icons.Filled.Share) {
                activity.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, link), "Bagikan"))
            }
        }
        Text("Webcam USB: colok lewat kabel OTG, lalu pilih sumber \"Webcam USB\". HP lain dengan mode USB \"Webcam\" juga terbaca sebagai webcam.", color = Neon.Muted)
    }
}

@Composable
private fun SchedulePage(activity: MainActivity, s: AppSettings, up: Up) {
    var title by remember { mutableStateOf("") }
    var days by remember { mutableStateOf(0) }
    var hour by remember { mutableStateOf(19) }
    var minute by remember { mutableStateOf(0) }
    var before by remember { mutableStateOf(15) }
    var weekly by remember { mutableStateOf(true) }
    val fmt = java.text.SimpleDateFormat("EEEE d MMM HH:mm", java.util.Locale("id"))
    s.schedules.forEach { sc ->
        GlassCard {
            Text(sc.title, style = MaterialTheme.typography.titleMedium)
            Text(fmt.format(java.util.Date(sc.epochMillis)) + (if (sc.repeatWeekly) " · setiap minggu" else "") + " · ingatkan ${sc.remindMinutesBefore} menit sebelumnya", color = Neon.Muted)
            GhostButton("Hapus") { up { st -> st.copy(schedules = st.schedules.filterNot { it.id == sc.id }) } }
        }
    }
    GlassCard {
        Field("Judul live", title) { title = it }
        ChoiceRow("Hari", (0..30).map { it.toString() to (if (it == 0) "Hari ini" else if (it == 1) "Besok" else "$it hari lagi") }, days.toString()) { days = it.toInt() }
        ChoiceRow("Jam", (0..23).map { it.toString() to "%02d".format(it) }, hour.toString()) { hour = it.toInt() }
        ChoiceRow("Menit", (0..59).map { it.toString() to "%02d".format(it) }, minute.toString()) { minute = it.toInt() }
        DurationField("Ingatkan sebelumnya", before, DurUnit.MIN) { before = it }
        SwitchRow("Ulangi setiap minggu", weekly) { weekly = it }
        NeonButton("Tambah jadwal", icon = Icons.Filled.AlarmAdd) {
            val cal = java.util.Calendar.getInstance().apply {
                add(java.util.Calendar.DAY_OF_YEAR, days); set(java.util.Calendar.HOUR_OF_DAY, hour); set(java.util.Calendar.MINUTE, minute); set(java.util.Calendar.SECOND, 0)
            }
            val item = ScheduleItem(UUID.randomUUID().toString().take(6), title.ifBlank { "Live" }, cal.timeInMillis, before, weekly)
            up { it.copy(schedules = it.schedules + item) }
            Scheduler.scheduleAll(activity, Graph.settings.current.schedules)
            activity.message.value = "Jadwal disimpan."
        }
    }
}

@Composable
private fun AccountPage(activity: MainActivity) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    GlassCard {
        if (!Graph.firebase.available) Text("Firebase belum diatur (google-services.json). Lihat panduan di README.", color = Neon.Amber)
        else Text(Graph.firebase.email?.let { "Masuk sebagai $it" } ?: "Belum masuk", style = MaterialTheme.typography.titleMedium)
        NeonButton("Cadangkan pengaturan ke Firebase", icon = Icons.Filled.CloudUpload) {
            scope.launch { status = Graph.firebase.backupSettings(Graph.settings.exportJson()) ?: "Cadangan tersimpan." }
        }
        GhostButton("Pulihkan dari Firebase", icon = Icons.Filled.CloudDownload) {
            scope.launch {
                val json = Graph.firebase.restoreSettings()
                status = if (json != null && Graph.settings.importJson(json)) "Pengaturan dipulihkan." else "Tidak ada cadangan."
            }
        }
        if (Graph.firebase.uid != null) GhostButton("Keluar dari akun", icon = Icons.Filled.Logout) { Graph.firebase.signOut(); status = "Sudah keluar. Buka ulang aplikasi untuk masuk lagi." }
        if (status.isNotBlank()) Text(status, color = Neon.Lime)
        Text("Stream key dan API key tidak ikut dicadangkan, tetap aman di HP.", color = Neon.Muted)
    }
}

@Composable
private fun SystemPage(activity: MainActivity, s: AppSettings, up: Up) {
    val scope = rememberCoroutineScope()
    GlassCard {
        SectionTitle("Izin")
        GhostButton("Izin kamera, mikrofon, notifikasi", icon = Icons.Filled.Security) { activity.askBasicPermissions() }
        GhostButton(if (SystemHelpers.canDrawOverlays(activity)) "Jendela mengambang: diizinkan" else "Izinkan jendela mengambang", icon = Icons.Filled.PictureInPicture) { SystemHelpers.requestOverlay(activity) }
        GhostButton(if (SystemHelpers.isIgnoringBattery(activity)) "Pengecualian baterai: aktif" else "Kecualikan dari penghemat baterai", icon = Icons.Filled.BatteryChargingFull) { SystemHelpers.requestIgnoreBattery(activity) }
        GhostButton(if (SystemHelpers.hasDndAccess(activity)) "Akses Jangan Ganggu: diizinkan" else "Izinkan akses Jangan Ganggu", icon = Icons.Filled.DoNotDisturbOn) { SystemHelpers.requestDnd(activity) }
        GhostButton(if (Updater.canInstall(activity)) "Pasang aplikasi tidak dikenal: diizinkan" else "Izinkan pasang aplikasi tidak dikenal", icon = Icons.Filled.InstallMobile) { Updater.openInstallPermission(activity) }
    }
    GlassCard {
        SectionTitle("Pembaruan")
        Text("Versi ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", color = Neon.Muted)
        SwitchRow("Cek versi baru saat aplikasi dibuka", s.updateCheckOnStart) { v -> up { it.copy(updateCheckOnStart = v) } }
        NeonButton("Cek pembaruan sekarang", icon = Icons.Filled.SystemUpdate) {
            scope.launch {
                val r = Updater.check()
                if (r == null) activity.message.value = "Sudah versi terbaru." else activity.updateAvailable.value = r
            }
        }
    }
    GlassCard {
        SectionTitle("Kredit musik & efek suara")
        val credits = remember { runCatching { activity.assets.open("credits.txt").bufferedReader().readText() }.getOrDefault("") }
        Text(credits.take(4000), style = MaterialTheme.typography.bodyMedium, color = Neon.Muted)
    }
}


@Composable
private fun LiveToolsPage(activity: MainActivity, s: AppSettings, up: Up) {
    GlassCard {
        SectionTitle("Giveaway")
        SwitchRow("Aktifkan giveaway", s.features.giveaway) { v -> up { it.copy(features = it.features.copy(giveaway = v)) } }
        Field("Kata ikut (penonton menulis ini di komentar)", s.giveaway.keyword) { v -> up { it.copy(giveaway = it.giveaway.copy(keyword = v.trim())) } }
        DurationField("Lama pendaftaran", s.giveaway.durationSec, DurUnit.SEC, wholeLive = true) { v -> up { it.copy(giveaway = it.giveaway.copy(durationSec = v)) } }
        Field("Hadiah", s.giveaway.prize) { v -> up { it.copy(giveaway = it.giveaway.copy(prize = v)) } }
    }
    GlassCard {
        SectionTitle("Kuis")
        SwitchRow("Aktifkan kuis", s.features.quiz) { v -> up { it.copy(features = it.features.copy(quiz = v)) } }
        Text("Tulis satu soal per baris: pertanyaan | jawaban", color = Neon.Muted)
        ListEditor("Soal kuis", s.quiz.map { it.question + " | " + it.answer }) { lines ->
            up { it.copy(quiz = lines.mapNotNull { l -> val parts = l.split("|"); if (parts.size >= 2 && parts[0].isNotBlank()) QuizItem(parts[0].trim(), parts[1].trim()) else null }) }
        }
    }
    GlassCard {
        SectionTitle("Request lagu")
        SwitchRow("Terima request lagu", s.features.songRequests) { v -> up { it.copy(features = it.features.copy(songRequests = v)) } }
        Field("Kata pemicu request", s.songRequestKeyword) { v -> up { it.copy(songRequestKeyword = v.trim()) } }
    }
    GlassCard {
        SectionTitle("Rundown acara")
        SwitchRow("Aktifkan rundown", s.features.rundown) { v -> up { it.copy(features = it.features.copy(rundown = v)) } }
        Text("Satu bagian per baris: judul | menit", color = Neon.Muted)
        ListEditor("Bagian acara", s.rundown.map { it.title + " | " + it.minutes }) { lines ->
            up { it.copy(rundown = lines.mapNotNull { l -> val parts = l.split("|"); val t = parts[0].trim(); if (t.isBlank()) null else RundownItem(t, parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 5) }) }
        }
    }
    GlassCard {
        SectionTitle("Pengingat & peringatan")
        SwitchRow("Pengingat minum", s.features.drinkReminder) { v -> up { it.copy(features = it.features.copy(drinkReminder = v)) } }
        DurationField("Ingatkan minum setiap", s.drinkReminderMinutes, DurUnit.MIN) { v -> up { it.copy(drinkReminderMinutes = v) } }
        SwitchRow("Peringatan live sepi", s.features.quietWarning) { v -> up { it.copy(features = it.features.copy(quietWarning = v)) } }
        DurationField("Dianggap sepi setelah tanpa komentar", s.quietWarnMinutes, DurUnit.MIN) { v -> up { it.copy(quietWarnMinutes = v) } }
        SwitchRow("Peringatan baterai & suhu", s.features.batteryWarning) { v -> up { it.copy(features = it.features.copy(batteryWarning = v)) } }
        NumberField("Peringatan baterai di bawah (%)", s.batteryWarnPercent) { v -> up { it.copy(batteryWarnPercent = v) } }
        NumberField("Peringatan suhu di atas (°C)", s.temperatureWarnC) { v -> up { it.copy(temperatureWarnC = v) } }
    }
    GlassCard {
        SectionTitle("Papan nama")
        val n = s.nameplate
        fun setN(f: (NameplateConfig) -> NameplateConfig) = up { it.copy(nameplate = f(it.nameplate)) }
        SwitchRow("Tampilkan papan nama", n.enabled) { v -> setN { it.copy(enabled = v) }; up { it.copy(features = it.features.copy(nameplate = v)) } }
        Field("Nama", n.name) { v -> setN { it.copy(name = v) } }
        Field("Peran / keterangan", n.role) { v -> setN { it.copy(role = v) } }
        ChoiceRow("Letak", listOf("bottom_left" to "Kiri bawah", "top_left" to "Kiri atas", "top_right" to "Kanan atas"), n.position) { v -> setN { it.copy(position = v) } }
        DurationField("Tampil di awal selama", n.showSeconds, DurUnit.SEC, extras = listOf(0 to "Selama live")) { v -> setN { it.copy(showSeconds = v) } }
        SwitchRow("Papan nama untuk tamu juga", n.guestPlates) { v -> setN { it.copy(guestPlates = v) } }
    }
    GlassCard {
        SectionTitle("Jeda layar")
        SwitchRow("Tombol jeda di layar live", s.features.pauseButton) { v -> up { it.copy(features = it.features.copy(pauseButton = v)) } }
        Field("Tulisan saat jeda", s.pause.text, singleLine = false) { v -> up { it.copy(pause = it.pause.copy(text = v)) } }
        SwitchRow("Matikan mikrofon saat jeda", s.pause.muteMic) { v -> up { it.copy(pause = it.pause.copy(muteMic = v)) } }
        GhostButton(if (s.pause.imagePath.isBlank()) "Pilih gambar jeda dari galeri" else "Ganti gambar jeda", icon = Icons.Filled.Image) {
            activity.pick(arrayOf("image/*")) { u -> up { it.copy(pause = it.pause.copy(imagePath = u.toString())) } }
        }
        if (s.pause.imagePath.isNotBlank()) GhostButton("Hapus gambar jeda", icon = Icons.Filled.Delete) { up { it.copy(pause = it.pause.copy(imagePath = "")) } }
    }
    GlassCard {
        SectionTitle("TEMA")
        SwitchRow("Aktifkan TEMA", s.features.themes, "Saat kamu mengucapkan kata pemicu diikuti judul tema, gambarnya tampil layar penuh") { v -> up { it.copy(features = it.features.copy(themes = v)) } }
        Field("Kata pemicu", s.themeTrigger) { v -> up { it.copy(themeTrigger = v.trim()) } }
        DurationField("Lama tampil", s.themeDurationSec, DurUnit.SEC, wholeLive = true) { v -> up { it.copy(themeDurationSec = v) } }
        Text("Daftar tema diatur di Sempurnakan, bagian TEMA, saat live.", color = Neon.Muted)
    }
    GlassCard {
        SectionTitle("Lain-lain")
        SwitchRow("Laporan latihan Catatan live", s.features.practiceReport) { v -> up { it.copy(features = it.features.copy(practiceReport = v)) } }
        SwitchRow("Kunci sentuh saat live", s.features.touchLock, "Tekan lama untuk membuka kunci") { v -> up { it.copy(features = it.features.copy(touchLock = v)) } }
        SwitchRow("Potong rekaman per tamu", s.features.guestClips) { v -> up { it.copy(features = it.features.copy(guestClips = v)) } }
    }
}

@Composable
private fun CuesPage(s: AppSettings, up: Up) {
    GlassCard {
        SwitchRow("Aktifkan tanda per kejadian", s.features.cues, "Hanya kamu yang merasakan/mendengar, tidak ikut tersiar") { v -> up { it.copy(features = it.features.copy(cues = v)) } }
    }
    val sounds = remember { listOf("" to "Tanpa suara") + Graph.sounds.effects.map { it.id to it.label } }
    Defaults.cueLabels.forEach { (key, label) ->
        val c = s.cues[key] ?: CueConfig()
        fun setC(f: (CueConfig) -> CueConfig) = up { it.copy(cues = it.cues + (key to f(it.cues[key] ?: CueConfig()))) }
        GlassCard {
            SectionTitle(label)
            SwitchRow("Getar", c.vibrate) { v -> setC { it.copy(vibrate = v) } }
            if (c.vibrate) ChoiceRow("Pola getar", listOf("short" to "Pendek", "double" to "Dua kali", "long" to "Panjang", "triple" to "Tiga kali"), c.pattern) { v -> setC { it.copy(pattern = v) } }
            ChoiceRow("Suara", sounds, c.sound) { v -> setC { it.copy(sound = v) } }
            SwitchRow("Ucapkan dengan TTS", c.speak) { v -> setC { it.copy(speak = v) } }
        }
    }
}
