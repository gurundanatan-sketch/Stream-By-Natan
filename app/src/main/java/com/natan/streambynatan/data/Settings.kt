package com.natan.streambynatan.data

import kotlinx.serialization.Serializable

/**
 * Semua pengaturan aplikasi (kecuali rahasia seperti stream key, yang disimpan terenkripsi di [SecureStore]).
 * Semuanya bisa diatur dari layar Pengaturan, dan dicadangkan ke Firebase (fitur cadangan pengaturan).
 */
@Serializable
data class AppSettings(
    val youtubeServer: String = "rtmp://a.rtmp.youtube.com/live2",
    val tiktokServer: String = "",
    val enableYouTube: Boolean = true,
    val enableTikTok: Boolean = true,
    val tiktokUsername: String = "",
    val youtubeVideoId: String = "",
    val youtubeChannelUrl: String = "",
    val video: VideoConfig = VideoConfig(),
    val features: FeatureToggles = FeatureToggles(),
    val tts: TtsConfig = TtsConfig(),
    val templates: Templates = Templates(),
    val abbreviations: Map<String, String> = Defaults.abbreviations,
    val questionWords: List<String> = Defaults.questionWords,
    val profanity: List<String> = Defaults.profanity,
    val brand: BrandKit = BrandKit(),
    val countdownVoices: List<CountdownVoice> = emptyList(),
    /** id suara hitung mundur yang dipakai: "" = tanpa suara, "random" = acak. */
    val countdownVoiceId: String = "random",
    val scenes: List<SceneConfig> = emptyList(),
    val sponsor: SponsorConfig = SponsorConfig(),
    val videos: List<PlayVideo> = emptyList(),
    val videoSchedule: VideoSchedule = VideoSchedule(),
    val eventCountdown: EventCountdown = EventCountdown(),
    /** id tema musiman yang dipakai ("" = tidak ada). */
    val seasonalTheme: String = "",
    /** id gaya thumbnail ("" = otomatis sesuai judul). */
    val thumbnailStyle: String = "",
    val viewerCountMin: Int = 10,
    /** id transisi berefek (plugin STINGER). */
    val stingerStyle: String = "sapuan_emas",
    // ---------------- Update 2C
    /** Perintah bot di komentar: "!jadwal" → balasan. {nama} = nama penonton. */
    val botCommands: List<BotCommand> = listOf(
        BotCommand("!halo", "Halo {nama}, selamat datang di live! Ketik !perintah untuk melihat perintah lain."),
        BotCommand("!sosmed", "Ikuti juga channel YouTube dan TikTok kami ya, {nama}."),
    ),
    /** Batas balasan bot di chat YouTube per live (menjaga kuota YouTube). */
    val botMaxReplies: Int = 60,
    val goal: GoalConfig = GoalConfig(),
    val products: List<ProductItem> = emptyList(),
    /** Laporan suasana dibisikkan setiap N menit. */
    val moodEveryMinutes: Int = 10,
    /** Bahasa terjemahan teks (subtitle) ucapan host. */
    val subtitleLanguage: String = "en",
    /** Batas data seluler selama live (MB); 0 = tanpa batas. */
    val mobileDataLimitMB: Int = 1500,
    val appLock: AppLockConfig = AppLockConfig(),
    /** Review komentar dari media sosial lain, disiapkan sebelum live. */
    val reviewComments: List<ReviewComment> = emptyList(),
    val reviewDisplay: ReviewDisplay = ReviewDisplay(),
    /** Saran B-roll & efek dari ucapan host. */
    val broll: BrollConfig = BrollConfig(),
    /** Asisten AI "Hallo Natara" + kontrol layar + Studio AI (Gemini). */
    val assistant: AssistantConfig = AssistantConfig(),
    val brollRules: List<BrollRule> = emptyList(),
    val brollMedia: List<BrollMedia> = emptyList(),
    /** Saran tema musiman yang sudah ditolak (contoh "natal-2026"). */
    val dismissedThemeSuggest: String = "",
    val presentation: PresentationConfig = PresentationConfig(),
    /** Kata/link yang membuat komentar disaring (judi online, promosi). Bisa diubah sendiri. */
    val blockedWords: List<String> = Defaults.blockedWords,
    val startingSoon: StartingSoonConfig = StartingSoonConfig(),
    val mutedViewers: List<String> = emptyList(),
    val targets: Targets = Targets(),
    val announcements: List<Announcement> = Defaults.announcements,
    val faq: List<FaqItem> = Defaults.faq,
    val faqCommandPhrases: List<String> = Defaults.faqCommands,
    val voiceCommands: Map<String, List<String>> = Defaults.voiceCommands,
    val profiles: List<LiveProfile> = Defaults.profiles,
    val activeProfileId: String = "santai",
    val notes: List<NoteScript> = emptyList(),
    val activeNoteId: String = "",
    val lyrics: List<LyricSong> = emptyList(),
    val activeLyricId: String = "",
    val prayerTriggers: List<String> = listOf("doa", "mohon doa", "tolong doakan", "minta doa", "doakan"),
    val offering: OfferingConfig = OfferingConfig(),
    val saweria: SaweriaConfig = SaweriaConfig(),
    val intro: IntroConfig = IntroConfig(),
    val transition: TransitionConfig = TransitionConfig(),
    val timer: TimerConfig = TimerConfig(),
    val ticker: TickerConfig = TickerConfig(),
    val overlayText: String = "",
    val subtitles: SubtitleConfig = SubtitleConfig(),
    val translate: TranslateConfig = TranslateConfig(),
    val micFx: MicFx = MicFx(),
    val music: MusicConfig = MusicConfig(),
    val giftSfx: GiftSfxConfig = GiftSfxConfig(),
    val customSounds: List<CustomSound> = emptyList(),
    val floatingSfx: List<String> = listOf("sfx_applause_synth", "sfx_ting", "sfx_drumroll", "sfx_success"),
    val background: BackgroundConfig = BackgroundConfig(),
    val audioOnlyImage: String = "",
    val cameraNames: Map<String, String> = mapOf("depan" to "kamera depan", "belakang" to "kamera belakang"),
    val shareMessage: String = "Saya sedang live sekarang, yuk gabung! {youtube} {tiktok}",
    val schedules: List<ScheduleItem> = emptyList(),
    val verseCard: CardStyle = CardStyle(),
    val qrStyle: QrStyle = QrStyle(),
    val faqCard: CardStyle = CardStyle(bgColor = 0xFF101830.toInt()),
    val guest: GuestConfig = GuestConfig(),
    val pollDurationSec: Int = 60,
    val silenceToHideVerseMs: Int = 2500,
    val updateCheckOnStart: Boolean = true,
    // ---------------- tambahan versi 2
    val onboardingDone: Boolean = false,
    val a11y: A11yConfig = A11yConfig(),
    val language: String = "id",
    val display: DisplayConfig = DisplayConfig(),
    /** Platform tambahan selain YouTube & TikTok (Facebook, server RTMP lain). Stream key disimpan terenkripsi. */
    val extraPlatforms: List<PlatformTarget> = Defaults.extraPlatforms,
    /** Kualitas video: 480 | 720 | 1080 | auto */
    val quality: String = "720",
    /** Pengaturan siaran YouTube terakhir (diisi otomatis saat membuat siaran berikutnya). */
    val ytBroadcast: YtBroadcastPrefs = YtBroadcastPrefs(),
    /** Tampilan siaran mendatar untuk TikTok. */
    val layout: LayoutConfig = LayoutConfig(),
    /** Nama kanal YouTube utama (diambil otomatis saat terhubung). */
    val ytMainTitle: String = "",
    /** Email akun Google untuk YouTube 1 (kanal utama). Dikunci supaya tidak tertukar dengan akun kanal tambahan. */
    val ytMainAccount: String = "",
    /** Kanal YouTube tambahan (akun Google lain). Pilih mana saja yang ikut live. */
    val ytChannels: List<YtChannel> = emptyList(),
    val filter: FilterConfig = FilterConfig(),
    val screenText: ScreenTextConfig = ScreenTextConfig(),
    val nameplate: NameplateConfig = NameplateConfig(),
    val commentDisplay: CommentDisplayConfig = CommentDisplayConfig(),
    val cues: Map<String, CueConfig> = Defaults.cues,
    val giveaway: GiveawayConfig = GiveawayConfig(),
    val quiz: List<QuizItem> = emptyList(),
    val songRequestKeyword: String = "!lagu",
    val quietWarnMinutes: Int = 3,
    val drinkReminderMinutes: Int = 45,
    val batteryWarnPercent: Int = 20,
    val temperatureWarnC: Int = 42,
    val rundown: List<RundownItem> = emptyList(),
    val themes: List<ThemeImage> = emptyList(),
    val themeTrigger: String = "tema",
    val themeDurationSec: Int = 12,
    val pause: PauseConfig = PauseConfig(),
    val overlays: List<OverlayMedia> = emptyList(),
    val voiceReplyTrigger: String = "balas",
)

@Serializable
data class A11yConfig(
    /** true = semua bantuan suara aktif (bisikan catatan, pengumuman). false = tampil sebagai teks di layar. */
    val voiceAids: Boolean = false,
    val chosen: Boolean = false,
)

@Serializable
data class DisplayConfig(
    val theme: String = "dark", // dark | light
    val largeText: Boolean = false,
    val highContrast: Boolean = false,
)

@Serializable
data class YtBroadcastPrefs(
    val title: String = "",
    val description: String = "",
    /** public | unlisted | private */
    val privacy: String = "public",
    val madeForKids: Boolean = false,
    val categoryId: String = "22",
    val tags: List<String> = emptyList(),
    /** normal | low | ultraLow */
    val latency: String = "low",
    val enableDvr: Boolean = true,
    /** Bahasa judul & audio (kode ISO, misal id, en). */
    val language: String = "id",
    /** Nama tempat (dicari otomatis jadi titik lokasi). */
    val location: String = "",
    val thumbnailUri: String = "",
    /** Buat siaran baru otomatis dengan pengaturan ini setiap tombol Mulai live ditekan. */
    val autoCreate: Boolean = false,
    /** Jeda iklan otomatis selama live (hanya untuk kanal yang sudah dimonetisasi). */
    val autoAds: Boolean = false,
    val adIntervalMinutes: Int = 15,
)

@Serializable
data class LayoutConfig(
    /** Kalau siaran mendatar dan TikTok menyala: native = 16:9 asli (seperti TikTok Live Studio), frame = bingkai tegak. */
    val tiktokLandscape: String = "native",
    /** Judul di bagian atas bingkai tegak. */
    val frameTitle: String = "",
    val frameShowTitle: Boolean = true,
    /** blur = latar video diburamkan, dark = latar gelap bergradasi */
    val frameBackground: String = "blur",
    /** Gambar tegak di live mendatar tampil setinggi layar di sisi: left | right */
    val portraitImageSide: String = "left",
)

/** Kanal YouTube tambahan. Stream key disimpan terenkripsi di SecureStore dengan nama "ytkey_<id>". */
@Serializable
data class YtChannel(
    val id: String,
    /** Email akun Google (kosong = diisi manual dengan stream key, tanpa login). */
    val account: String = "",
    val title: String = "",
    val channelId: String = "",
    val server: String = "rtmp://a.rtmp.youtube.com/live2",
    /** ID video siaran terakhir yang dibuat aplikasi untuk kanal ini. */
    val videoId: String = "",
    val enabled: Boolean = true,
)

/** Satu tujuan siaran tambahan (platform tambahan + kanal YouTube tambahan). */
data class OutputTarget(val id: String, val name: String, val server: String, val keyName: String, val enabled: Boolean)

fun AppSettings.extraTargets(): List<OutputTarget> =
    extraPlatforms.map { OutputTarget(it.id, it.name, it.server, "key_" + it.id, it.enabled) } +
        ytChannels.map { OutputTarget("yt_" + it.id, "YouTube " + it.title.ifBlank { it.account.ifBlank { "tambahan" } }, it.server, "ytkey_" + it.id, it.enabled) }

@Serializable
data class PlatformTarget(
    val id: String,
    val name: String,
    val server: String,
    val enabled: Boolean = false,
)

@Serializable
data class FilterConfig(
    /** Filter siaran host (lihat Filters.presets). */
    val preset: String = "normal",
    val brightness: Float = 1f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val smoothSkin: Boolean = false,
)

@Serializable
data class ScreenTextConfig(
    val enabled: Boolean = false,
    val text: String = "",
    val position: String = "top", // top | center | bottom
    val size: Float = 1f,
    val color: Int = 0xFFFFFFFF.toInt(),
    val background: Boolean = true,
)

@Serializable
data class NameplateConfig(
    val enabled: Boolean = false,
    val name: String = "",
    val role: String = "Host",
    val position: String = "bottom_left", // bottom_left | top_left | top_right
    /** 0 = tampil terus, selain itu tampil N detik di awal live lalu hilang. */
    val showSeconds: Int = 0,
    val guestPlates: Boolean = true,
)

@Serializable
data class CommentDisplayConfig(
    /** Komentar ikut tampil di layar siaran. */
    val onStream: Boolean = false,
    /** Ukuran tulisan komentar di layar host. */
    val hostTextScale: Float = 1f,
    /** Letak kolom komentar di layar host: bottom | top */
    val hostPosition: String = "bottom",
)

@Serializable
data class CueConfig(
    val vibrate: Boolean = true,
    /** Pola getar: short | double | long | triple */
    val pattern: String = "short",
    val sound: String = "",
    val speak: Boolean = false,
)

@Serializable
data class GiveawayConfig(
    val keyword: String = "!ikut",
    val durationSec: Int = 120,
    val prize: String = "",
)

@Serializable
data class QuizItem(val question: String, val answer: String)

@Serializable
data class RundownItem(val title: String, val minutes: Int, /** Adegan yang otomatis dipakai saat acara ini dimulai ("" = tidak ada). */ val sceneId: String = "")

@Serializable
data class ThemeImage(val id: String, val title: String, val imagePath: String)

@Serializable
data class PauseConfig(
    val text: String = "Sebentar ya, live akan segera kembali",
    val imagePath: String = "",
    val muteMic: Boolean = true,
)

@Serializable
data class OverlayMedia(
    val id: String,
    val name: String,
    val uri: String,
    val type: String = "image", // image | video
    val size: String = "medium", // small | medium | full
    val position: String = "top_right",
)

@Serializable
data class VideoConfig(
    val width: Int = 720,
    val height: Int = 1280,
    val fps: Int = 30,
    val bitrateKbps: Int = 2500,
    val audioBitrateKbps: Int = 128,
    val portrait: Boolean = true,
    val adaptiveBitrate: Boolean = true,
    val recordWhileLive: Boolean = true,
    val autoReconnect: Boolean = true,
)

/** Saklar semua fitur. Bisa diubah langsung atau lewat profil live. */
@Serializable
data class FeatureToggles(
    /** Siaga dulu: Mulai live hanya menyiapkan kamera & alat; siaran ke semua platform dimulai dari tombol "Mulai live sekarang". */
    val standbyStart: Boolean = true,
    val readComments: Boolean = true,
    val commentsToBroadcast: Boolean = true,
    val questionQueue: Boolean = true,
    val thanksGift: Boolean = true,
    val thanksFollow: Boolean = true,
    val thanksShare: Boolean = true,
    val thanksSubscribe: Boolean = true,
    val loyalGreeting: Boolean = true,
    val newViewerGreeting: Boolean = true,
    val profanityFilter: Boolean = true,
    val translate: Boolean = false,
    val polls: Boolean = true,
    val targets: Boolean = true,
    val liveTimer: Boolean = true,
    val ticker: Boolean = false,
    val overlayText: Boolean = false,
    val subtitles: Boolean = false,
    val announcements: Boolean = false,
    val missedSummary: Boolean = true,
    val leaderboard: Boolean = true,
    val giftSfx: Boolean = true,
    val notesWhisper: Boolean = false,
    val scriptFollow: Boolean = true,
    val verseFromScript: Boolean = false,
    val verseFromVoice: Boolean = false,
    val prayerList: Boolean = false,
    val backgroundReplace: Boolean = false,
    val lyrics: Boolean = false,
    val offering: Boolean = false,
    val saweria: Boolean = false,
    val intro: Boolean = false,
    /** Layar pembuka baru diputar setelah YouTube benar-benar tayang (supaya tidak terpotong). */
    val waitYouTubeIntro: Boolean = true,
    val outro: Boolean = false,
    val cameraAssistant: Boolean = true,
    val transcript: Boolean = false,
    val voiceCommands: Boolean = true,
    val audioOnly: Boolean = false,
    val autoLight: Boolean = false,
    val shareLink: Boolean = false,
    val faq: Boolean = true,
    val momentClips: Boolean = true,
    val doNotDisturb: Boolean = true,
    val keepScreenOn: Boolean = true,
    val music: Boolean = false,
    val guests: Boolean = false,
    val progressStats: Boolean = true,
    // ---------------- tambahan versi 2 (semua opsional)
    val giveaway: Boolean = false,
    val quiz: Boolean = false,
    val songRequests: Boolean = false,
    val quietWarning: Boolean = false,
    val drinkReminder: Boolean = false,
    val batteryWarning: Boolean = true,
    val voiceReply: Boolean = false,
    val pauseButton: Boolean = true,
    val rundown: Boolean = false,
    val practiceReport: Boolean = false,
    val themes: Boolean = false,
    val nameplate: Boolean = false,
    val cues: Boolean = true,
    val touchLock: Boolean = true,
    /** Suara musik latar mengecil otomatis saat host berbicara. */
    val musicDucking: Boolean = false,
    val guestClips: Boolean = true,
    // ---------------- Update 1
    /** Kartu komentar putih khas Natara di layar siaran (lewat perintah suara / tombol). */
    val commentCard: Boolean = true,
    /** Donasi Saweria otomatis muncul sebagai kartu + bunyi notifikasi + dibacakan TTS. */
    val donationCard: Boolean = true,
    /** Logo & nama Natara Studio Live di kiri atas layar siaran. */
    val brandMark: Boolean = true,
    /** Jam & tanggal di kanan atas layar siaran. */
    val clock: Boolean = false,
    /** Layar "Segera Dimulai" dengan hitung mundur saat mulai live. */
    val startingSoon: Boolean = false,
    /** Saringan spam & link judi/promosi (komentar tidak dibacakan & tidak tampil). */
    val spamFilter: Boolean = true,
    /** Mode hemat panas otomatis: kualitas diturunkan saat HP terlalu panas. */
    val heatSaver: Boolean = true,
    /** Cek kesiapan dibacakan TTS sebelum live. */
    val readinessVoice: Boolean = true,
    // ---------------- Update 2A
    /** Sutradara AI: memilih kamera tambahan yang tayang sesuai siapa yang berbicara. */
    val director: Boolean = false,
    /** Sutradara AI hanya memberi saran (host menekan tombol konfirmasi), tidak mengganti sendiri. */
    val directorSuggestOnly: Boolean = true,
    /** Kamera tambahan lain tampil kecil di pojok (gambar dalam gambar). */
    val pipCameras: Boolean = false,
    /** Suara tiap tamu disamakan kerasnya otomatis. */
    val guestLeveling: Boolean = true,
    /** Tamu boleh meminta izin menyiarkan acara ke channel mereka sendiri. */
    val guestCostream: Boolean = true,
    // ---------------- Update 2B
    /** Paket brand dipakai di semua tampilan siaran. */
    val brandKit: Boolean = true,
    /** Logo sponsor bergilir di pojok layar. */
    val sponsorLogos: Boolean = false,
    /** Jumlah penonton tampil di layar siaran. */
    val viewerCount: Boolean = false,
    /** Thumbnail YouTube dibuat otomatis (kalau tidak memilih thumbnail sendiri). */
    val autoThumbnail: Boolean = true,
    /** Transisi berefek saat berganti adegan / jeda sponsor / layar pembuka. */
    val stinger: Boolean = true,
    /** Gelombang suara di mode suara saja. */
    val waveform: Boolean = true,
    // ---------------- Update 2C
    /** Bot perintah !… di komentar. */
    val bot: Boolean = true,
    /** Bot membalas di chat YouTube (memakai kuota YouTube). */
    val botYouTubeReply: Boolean = true,
    /** Balasan bot untuk penonton TikTok dibacakan (TikTok tidak bisa dibalas lewat aplikasi). */
    val botTikTokSpeak: Boolean = false,
    val goalBar: Boolean = false,
    /** Animasi notifikasi follow, subscribe, hadiah, donasi. */
    val alerts: Boolean = true,
    val flyingHearts: Boolean = true,
    val celebration: Boolean = true,
    val greetingCards: Boolean = true,
    val productCards: Boolean = false,
    /** Ringkasan otomatis untuk penonton baru (dibacakan ke penonton). */
    val newViewerSummary: Boolean = false,
    val moodReport: Boolean = false,
    /** Keluhan teknis penonton (suara kecil, patah-patah) langsung dibisikkan. */
    val techComplaints: Boolean = true,
    val viewerMemory: Boolean = true,
    val multiCommand: Boolean = true,
    val subtitleTranslate: Boolean = false,
    val highlights: Boolean = true,
    val ytChapters: Boolean = true,
    val coachSpeed: Boolean = false,
    val coachVolume: Boolean = false,
    val coachSilence: Boolean = false,
    val pollResultsWhisper: Boolean = true,
    val pollResultsPublic: Boolean = true,
    val reconnectConfirm: Boolean = true,
    val mobileDataGuard: Boolean = true,
    val themeSuggest: Boolean = true,
    /** Moderator yang tampil tidak diperbesar otomatis saat bicara (beda dengan tamu biasa). */
    val moderatorNoZoom: Boolean = true,
    /** Halaman PDF dibacakan ke headset host. */
    val pdfReader: Boolean = true,
    /** Review komentar: nama akun & isi dibacakan ke headset. */
    val reviewReadAloud: Boolean = true,
)

/** Paket brand: warna, logo, gaya huruf. Dipakai semua tampilan siaran supaya seragam seperti stasiun TV. */
@Serializable
data class BrandKit(
    val name: String = "",
    /** "natara_gold" (khusus pemilik), "app" (logo aplikasi), atau alamat gambar dari galeri. */
    val logo: String = "app",
    val primary: Int = 0xFFD4AF37.toInt(),
    val secondary: Int = 0xFF8B5CFF.toInt(),
    /** klasik | modern | elegan */
    val font: String = "klasik",
)

/** Satu rekaman suara hitung mundur 10 sampai 1 (dipotong otomatis per angka). */
@Serializable
data class CountdownVoice(val id: String, val name: String, val path: String)

/** Adegan: satu paket tampilan siaran yang bisa dipanggil sekaligus ("adegan ngobrol"). */
@Serializable
data class SceneConfig(
    val id: String,
    val name: String,
    /** "" = tidak diubah, "host", atau nama kamera tambahan. */
    val camera: String = "",
    /** "" = tidak diubah, "on", "off" */
    val mic: String = "",
    val music: String = "",
    val screenText: ScreenTextConfig? = null,
    val nameplate: Boolean? = null,
    val ticker: Boolean? = null,
    val pip: Boolean? = null,
    val commentCard: Boolean? = null,
    /** "" | starting_soon | pause | qr | offering | presentation */
    val full: String = "",
    /** id overlay tersimpan yang ditampilkan. */
    val overlayId: String = "",
)

@Serializable
data class SponsorConfig(
    val logos: List<String> = emptyList(),
    val everySeconds: Int = 20,
    val label: String = "Didukung oleh",
    /** Video sponsor untuk "jeda sponsor" (id dari daftar video). */
    val videoId: String = "",
)

/** Video siap putar. */
@Serializable
data class PlayVideo(val id: String, val name: String, val uri: String, val sponsor: Boolean = false)

/** Jadwal video otomatis: setiap [everyMinutes] menit memutar video [videoId] ("" = acak). */
@Serializable
data class VideoSchedule(val videoId: String = "", val everyMinutes: Int = 0, val atStart: Boolean = false)

/** Satu review komentar: gambar screenshot komentar + nama akun + isi (dibaca otomatis, bisa diperbaiki). */
@Serializable
data class ReviewComment(
    val id: String,
    val image: String,
    val account: String = "",
    val text: String = "",
    val source: String = "",
    val done: Boolean = false,
    /** Bagian foto profil + nama akun di gambar ("kiri,atas,kanan,bawah"), untuk disamarkan. */
    val identityBox: String = "",
)

/** Tampilan review komentar di layar siaran. */
@Serializable
data class ReviewDisplay(
    /** Dari screenshot layar penuh, ambil hanya kotak komentarnya. */
    val autoCrop: Boolean = true,
    /** Samarkan foto profil & nama akun di layar siaran. */
    val blurIdentity: Boolean = false,
    /** Lebar maksimal gambar (persen lebar layar). */
    val sizePct: Int = 84,
    /** Jarak dari tepi bawah (persen tinggi layar). */
    val bottomPct: Int = 7,
    /** Isi bawah: selebar layar. */
    val fillBottom: Boolean = false,
)

/** Saran B-roll, efek suara, teks, dan musik dari kata yang kamu ucapkan saat live. */
@Serializable
data class BrollConfig(
    val enabled: Boolean = false,
    /** auto = langsung tampil | mixed = yang yakin langsung, sisanya saran | suggest = semua jadi saran. */
    val mode: String = "auto",
    val images: Boolean = true,
    val sfx: Boolean = true,
    val text: Boolean = true,
    val music: Boolean = false,
    /** low | mid | high: seberapa sering. */
    val density: String = "mid",
    /** full | pip | split | bottom */
    val display: String = "pip",
    val sizePct: Int = 40,
    val position: String = "top_right",
    val durationSec: Int = 5,
    val sfxVolume: Float = 0.8f,
    /** Kamus bawaan (efek suara, teks penekanan, suasana musik). */
    val builtinWords: Boolean = true,
    /** Kata yang tidak boleh diberi efek, dipisah koma. */
    val ignoreWords: String = "",
    /** Musik untuk setiap suasana: sedih, semangat, rohani, santai, tegang (alamat file). */
    val moodMusic: Map<String, String> = emptyMap(),
)

/** Asisten AI saat live (Gemini, kunci milik pengguna). */
@Serializable
data class AssistantConfig(
    /** Asisten "Hallo Natara" saat live. Mati sampai pengguna menyalakannya. */
    val enabled: Boolean = false,
    /** Kata panggilan. */
    val wakePhrase: String = "Hallo Natara",
    /** Mengendalikan layar lewat layanan aksesibilitas (klik, ketuk, buka, geser, ketik). */
    val screenControl: Boolean = true,
    /** Suara Gemini. */
    val voice: String = "Kore",
    /** Gaya bicara untuk suara Gemini. */
    val voiceStyle: String = "santai, hangat, ekspresif, gaya anak muda Jakarta Selatan, emosi ikut isi kalimat",
    /** Ucapan host memotong jawaban asisten (kecuali saat membacakan layar). */
    val interruptOnSpeech: Boolean = true,
    /** Berapa detik asisten tetap bangun (tanpa perlu dipanggil lagi) setelah perintah terakhir. */
    val awakeSec: Int = 120,
    /** Saat membacakan layar: kalau host bernarasi sendiri, bacaan dijeda sampai host bilang "lanjut baca". */
    val pauseOnNarration: Boolean = true,
    /** (lama, tidak dipakai lagi) */
    val geminiBroll: Boolean = false,
    /** Saran B-roll dipilih Gemini (utama); saran lama jadi cadangan tanpa kunci / saat kuota habis. */
    val brollAi: Boolean = true,
    /** Kata/frasa yang langsung memanggil Gemini B-roll, dipisah koma. */
    val brollTriggers: String = "bayangkan, misalnya, contohnya, seperti, lihat ini, coba lihat, ibaratnya, kayak",
)

/** Kata khusus buatanmu: setiap kata ini diucapkan, langsung muncul gambar/efek/teks/musik pilihanmu. */
@Serializable
data class BrollRule(
    val id: String,
    val words: String = "",
    val media: String = "",
    val mediaType: String = "image",
    val sfx: String = "",
    val text: String = "",
    val music: String = "",
    /** true = selalu langsung dipasang (walau mode saran). */
    val always: Boolean = true,
)

/** Gambar/video B-roll milikmu, dengan kata pemicunya. */
@Serializable
data class BrollMedia(
    val id: String,
    val path: String,
    val type: String = "image",
    val name: String = "",
    /** Kata pemicu, dipisah koma (diisi otomatis dari isi gambar, bisa diubah). */
    val tags: String = "",
)

/** Perintah bot di komentar. */
@Serializable
data class BotCommand(val trigger: String, val reply: String)

/** Bar target di layar. metric: likes, coins, viewers, follows, comments, donations. */
@Serializable
data class GoalConfig(val title: String = "Target like", val metric: String = "likes", val target: Long = 1000)

/** Kartu produk untuk jualan live. */
@Serializable
data class ProductItem(val id: String, val name: String, val price: String = "", val code: String = "", val image: String = "", val note: String = "")

/** Kunci Aplikasi. method: biometric (sidik jari/wajah), pin, password. */
@Serializable
data class AppLockConfig(
    val enabled: Boolean = false,
    val method: String = "biometric",
    /** sha-256(salt + rahasia) dalam heksadesimal. */
    val secretHash: String = "",
    val salt: String = "",
    /** Kunci lagi setelah aplikasi ditinggal sekian detik. */
    val afterSeconds: Int = 30,
)

/** Mode presentasi (PDF). */
@Serializable
data class PresentationConfig(
    /** File PDF terakhir yang dipakai. */
    val uri: String = "",
    val name: String = "",
    /** Ganti halaman otomatis tiap N detik (0 = tidak). */
    val autoSeconds: Int = 0,
    /** Wajah host tampil kecil di pojok saat presentasi (bila kamera mendukung). */
    val hostPip: Boolean = true,
    /** Kecepatan membaca PDF ke headset (1 = normal). */
    val readRate: Float = 0.8f,
    /** "follow" = tunggu kamu selesai mengucapkan kalimat, lalu lanjut; "continuous" = terus membaca dengan jeda. */
    val readMode: String = "follow",
    /** Jeda antar kalimat (detik) di mode terus membaca. */
    val readGapSec: Float = 1.5f,
)

/** Hitung mundur acara besar di layar. */
@Serializable
data class EventCountdown(val title: String = "Menuju acara", val targetMillis: Long = 0L, val enabled: Boolean = false)

@Serializable
data class StartingSoonConfig(
    val minutes: Int = 3,
    val title: String = "Segera Dimulai",
    val subtitle: String = "Live akan dimulai sebentar lagi. Ajak teman-temanmu bergabung!",
)

@Serializable
data class TtsConfig(
    val enginePackage: String = "com.google.android.tts",
    val language: String = "id-ID",
    val voiceName: String = "",
    val rate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val volume: Float = 1.0f,
    val whisperRate: Float = 1.0f,
    val scriptRate: Float = 0.7f,
    val monitorPublicTts: Boolean = true,
)

@Serializable
data class Templates(
    val gift: String = "Terima kasih {nama} untuk {jumlah} {hadiah}, senilai {koin} koin!",
    val follow: String = "Terima kasih {nama} sudah follow!",
    val subscribe: String = "Terima kasih {nama} sudah subscribe!",
    val share: String = "Terima kasih {nama} sudah membagikan live ini!",
    val superChat: String = "Terima kasih {nama} untuk Super Chat {jumlah}!",
    val member: String = "Selamat bergabung jadi member, {nama}!",
    val saweria: String = "Terima kasih {nama} untuk dukungan {jumlah} lewat Saweria! {pesan}",
    val loyal: String = "Halo {nama}, sudah {jumlah} kali datang. Terima kasih setia menemani!",
    val newViewer: String = "Selamat datang, {nama}, makasih sudah mampir!",
    val comment: String = "{nama} bilang: {pesan}",
    val question: String = "Pertanyaan dari {nama}: {pesan}",
    val targetReached: String = "Hore! Target {target} sudah tercapai!",
)

@Serializable
data class Targets(
    val likes: Int = 1000,
    val coins: Int = 500,
    val viewers: Int = 50,
    val combined: Boolean = true,
)

@Serializable
data class Announcement(
    val text: String,
    val everyMinutes: Int = 15,
    val mode: String = "both", // tts | screen | both
    val enabled: Boolean = true,
)

@Serializable
data class FaqItem(
    val keywords: List<String>,
    val answer: String,
    val imagePath: String = "",
    val mode: String = "both", // tts | image | both
)

@Serializable
data class LiveProfile(
    val id: String,
    val name: String,
    val features: FeatureToggles,
    val noteId: String = "",
    val backgroundPath: String = "",
    val introTemplate: String = "",
    /** Preset siaran (opsional): kualitas & platform tujuan ikut tersimpan di profil ini. */
    val preset: BroadcastPreset? = null,
)

@Serializable
data class BroadcastPreset(
    val quality: String = "720",
    val enableYouTube: Boolean = true,
    val enableTikTok: Boolean = true,
    /** id platform tambahan / kanal YouTube tambahan yang dinyalakan. */
    val extraOn: List<String> = emptyList(),
    val ytOn: List<String> = emptyList(),
)

@Serializable
data class NoteScript(
    val id: String,
    val title: String,
    /** Naskah lengkap. Baris diawali "# " = judul poin. Ayat ditulis "[Yohanes 3:16] isi ayat". */
    val content: String,
)

@Serializable
data class LyricSong(val id: String, val title: String, val lines: String)

@Serializable
data class OfferingConfig(
    val imagePath: String = "",
    val text: String = "Persembahan / donasi",
    val durationSec: Int = 30,
    val size: String = "medium", // small | medium | full
    val position: String = "top_right",
)

@Serializable
data class SaweriaConfig(
    val pageLink: String = "",
    val showQrOnCommand: Boolean = true,
    /** Donasi diterima lewat webhook (server Natara) alih-alih membaca halaman overlay: lebih ringan & pasti. */
    val webhook: Boolean = false,
)

@Serializable
data class QrStyle(
    val title: String = "Dukung lewat Saweria",
    val bgColor: Int = 0xFFFFFFFF.toInt(),
    val fgColor: Int = 0xFF000000.toInt(),
    val textColor: Int = 0xFF111111.toInt(),
    val size: String = "medium",
    val position: String = "bottom_right",
    val durationSec: Int = 300,
)

@Serializable
data class CardStyle(
    val bgColor: Int = 0xFF0B1022.toInt(),
    val bgColor2: Int = 0xFF2A1250.toInt(),
    val textColor: Int = 0xFFFFFFFF.toInt(),
    val accentColor: Int = 0xFF22E5FF.toInt(),
    val fontScale: Float = 1.0f,
    val bgImage: String = "",
)

@Serializable
data class IntroConfig(
    val introTemplate: String = "ibadah",
    val outroTemplate: String = "ibadah",
    val title: String = "Live segera dimulai",
    val subtitle: String = "",
    val outroTitle: String = "Terima kasih sudah menonton",
    val outroSubtitle: String = "Sampai jumpa di live berikutnya",
    val durationSec: Int = 10,
    val countdown: Boolean = true,
    val musicId: String = "bgm_cinematic_pad",
)

@Serializable
data class TransitionConfig(
    val style: String = "fade",
    val durationMs: Int = 500,
)

@Serializable
data class TimerConfig(
    val reminderMinutes: Int = 30,
    val limitMinutes: Int = 0,
    val warnBeforeMinutes: Int = 10,
)

@Serializable
data class TickerConfig(
    val text: String = "Selamat datang di live Natara Studio Live",
    val speed: Float = 1.0f,
)

@Serializable
data class SubtitleConfig(
    val textSize: Float = 1.0f,
    val showOnTop: Boolean = false,
)

@Serializable
data class TranslateConfig(
    val targetLanguage: String = "id",
    val readTranslated: Boolean = true,
)

@Serializable
data class MicFx(
    val noiseSuppressor: Boolean = true,
    val strongNoiseGate: Boolean = false,
    val aiNoiseSuppression: Boolean = false,
    val reverb: Boolean = false,
    val reverbAmount: Float = 0.25f,
    val volumeBalancer: Boolean = true,
    val micVolume: Float = 1.0f,
    val internalVolume: Float = 1.0f,
    /** Pengubah suara: none | robot | high | deep | chipmunk | giant | echo | phone
     *  | female | male | child | grandpa | grandma | father | mother (formant) */
    val voiceChanger: String = "none",
    /** Suara studio satu tombol: alami | radio | podcast | panggung */
    val studioPreset: String = "alami",
    /** Dengar suara siaran lengkap (termasuk suaramu sendiri) lewat headset. */
    val monitorSelf: Boolean = false,
    val monitorSelfLevel: Float = 0.7f,
)

@Serializable
data class MusicConfig(
    val trackId: String = "",
    val customPath: String = "",
    val volume: Float = 0.25f,
    val loop: Boolean = true,
    /** Tingkat musik saat host berbicara (0..1 dari volume normal). Musik mengecil, tidak hilang. */
    val duckLevel: Float = 0.35f,
    val customName: String = "",
)

@Serializable
data class GiftSfxConfig(
    val smallSound: String = "sfx_ting",
    val bigSound: String = "sfx_applause_synth",
    val followSound: String = "sfx_notif",
    val shareSound: String = "sfx_pop",
    val bigThresholdCoins: Int = 100,
    val volume: Float = 0.8f,
)

@Serializable
data class CustomSound(
    val id: String,
    val name: String,
    val uri: String,
    val startMs: Long = 0,
    val endMs: Long = 0,
    /** Kata pemicu tambahan untuk saran dari ucapan (dipisah koma). Nama efek juga jadi pemicu. */
    val keywords: String = "",
)

@Serializable
data class BackgroundConfig(
    val type: String = "preset", // preset | blur | image | video
    val path: String = "",
    /** Latar bawaan (lihat BackgroundPresets), dipakai kalau type = preset. */
    val preset: String = "studio",
    /** Sedang dipakai di live ini. Setiap live mulai dengan tampilan kamera asli; latar dipakai setelah dipilih. */
    val active: Boolean = false,
)

@Serializable
data class ScheduleItem(
    val id: String,
    val title: String,
    val epochMillis: Long,
    val remindMinutesBefore: Int = 10,
    val repeatWeekly: Boolean = false,
)

@Serializable
data class GuestConfig(
    val webBaseUrl: String = "",
    val turnUrl: String = "",
    val turnUser: String = "",
    val turnPass: String = "",
    /** Tamu di ruang tunggu bisa menonton & mendengar siaran (480p lewat Cloudflare, tanpa membebani HP host). */
    val waitingRoomBroadcast: Boolean = true,
)
