package com.natan.streambynatan.ui

import android.Manifest
import android.app.Activity
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.natan.streambynatan.chat.YouTubeAuth
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.SecureStore
import com.natan.streambynatan.features.Updater
import com.natan.streambynatan.guest.GuestService
import com.natan.streambynatan.live.LiveBus
import com.natan.streambynatan.live.LiveMode
import com.natan.streambynatan.live.LiveService
import com.natan.streambynatan.ui.theme.StreamTheme
import kotlinx.coroutines.launch

class MainActivity : androidx.fragment.app.FragmentActivity() {

    /** Kunci Aplikasi: true = layar kunci tampil. */
    val locked = mutableStateOf(false)
    private var backgroundAt = 0L
    /** Membuka pemilih file / izin Android sendiri tidak memicu kunci. */
    private var externalUntil = 0L


    /** Status yang dibaca layar Compose. */
    val clipboardKey = mutableStateOf<String?>(null)
    /** Kunci AI yang terdeteksi di papan klip: ("gemini" / "groq", kunci). */
    val aiClipboardKey = mutableStateOf<Pair<String, String>?>(null)
    /** Bertambah setiap ada kunci AI baru disimpan (halaman Kunci API ikut menyegarkan isinya). */
    val keySaved = mutableStateOf(0)
    /** Permintaan pindah tab utama dari halaman lain (0 Live, 1 Studio AI, 2 Kunci API, 3 Asisten AI, 4 Pengaturan). */
    val requestTab = mutableStateOf<Int?>(null)
    /** Akun Google untuk pembuat kunci Gemini otomatis (terpisah dari akun YouTube). */
    val cloudAccount = mutableStateOf("")
    val cloudStatus = mutableStateOf("")
    /** Setelah membuka situs Euler Stream, kunci yang disalin dikenali sebagai kunci Euler (bukan stream key). */
    @Volatile var expectEulerUntil = 0L
    val updateAvailable = mutableStateOf<Updater.Release?>(null)
    val youtubeConnected = mutableStateOf(false)
    /** Halaman chat YouTube (cadangan tanpa kuota) sedang dibuka. */
    val ytWebChat = mutableStateOf(false)
    val message = mutableStateOf<String?>(null)
    /** Undangan tamu yang sedang dibuka (dari link atau kode). */
    val guestInvite = mutableStateOf<GuestInvite?>(null)
    /** Undangan moderator dari link: (uid host, kode). */
    val modInvite = mutableStateOf<Pair<String, String>?>(null)
    /** Username dari link profil (/@username atau streambynatan://profile?u=…). */
    val profileLink = mutableStateOf<String?>(null)
    /** Beralih akun: email yang diisi otomatis di layar masuk / langsung pilih akun Google. */
    val pendingLoginEmail = mutableStateOf("")
    val pendingGoogleLogin = mutableStateOf(false)

    private var pendingMode = LiveMode.CAMERA
    private var pendingPractice = false
    private var pendingPick: ((Uri) -> Unit)? = null
    private var afterYouTubeAuth: (() -> Unit)? = null

    private val permissions: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    private val projectionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) LiveService.start(this, pendingMode, pendingPractice, r.resultCode, r.data)
        else if (pendingMode == LiveMode.SCREEN) message.value = "Izin rekam layar ditolak."
        else LiveService.start(this, pendingMode, pendingPractice, Activity.RESULT_CANCELED, null)
        afterStart()
    }

    private val guestProjection = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        if (r.resultCode == Activity.RESULT_OK && data != null) {
            GuestService.start(this, screen = true) { Graph.guestClient.startScreen(data) }
        } else message.value = "Berbagi layar dibatalkan."
    }

    private val liveShareProjection = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK && r.data != null) {
            LiveService.shareScreen(this, r.resultCode, r.data)
            afterShareStarted()
        } else message.value = "Berbagi layar dibatalkan."
    }

    /** Host: mulai berbagi layar saat live sedang berjalan (menu Alat). */
    fun shareScreenDuringLive() {
        val e = LiveService.engine ?: run { message.value = "Live belum berjalan."; return }
        if (e.mode == LiveMode.SCREEN) { message.value = "Layar sudah dibagikan."; return }
        if (e.hasUnusedProjection) {
            LiveService.shareScreen(this, Activity.RESULT_CANCELED, null)
            afterShareStarted()
        } else {
            liveShareProjection.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
        }
    }

    private fun afterShareStarted() {
        message.value = "Layar dibagikan. Buka aplikasi yang mau ditampilkan. Tombol Stop di tombol mengambang untuk kembali ke kamera."
        // pindah ke layar utama HP supaya yang tersiar bukan tampilan aplikasi ini sendiri
        window.decorView.postDelayed({ moveTaskToBack(true) }, 1200)
    }

    /** Tamu: minta izin rekam layar untuk berbagi layar ke host. */
    private val costreamProjection = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        if (r.resultCode == Activity.RESULT_OK && data != null) {
            GuestService.start(this, screen = true) {
                val mp = runCatching { getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, data) }.getOrNull()
                Graph.guestClient.startCostream(mp)
            }
        } else {
            // tanpa izin rekam layar tetap bisa, tapi suara host tidak ikut ke channel tamu
            Graph.guestClient.startCostream(null)
        }
    }

    /** Tamu mulai menyiarkan acara ke channel-nya sendiri (izin rekam layar dipakai untuk menangkap suara host). */
    fun requestGuestCostream() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        costreamProjection.launch(mpm.createScreenCaptureIntent())
    }

    fun requestGuestScreenShare() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        guestProjection.launch(mpm.createScreenCaptureIntent())
    }

    private val ytAuthLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val token = YouTubeAuth.fromIntent(this, r.data)
        youtubeConnected.value = token != null
        message.value = if (token != null) "YouTube terhubung." else "Gagal menghubungkan YouTube."
        if (token != null) { refreshMainChannelTitle(); afterYouTubeAuth?.invoke() }
        afterYouTubeAuth = null
    }

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            pendingPick?.invoke(uri)
        }
        pendingPick = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.natan.streambynatan.features.SpeechHub.restoreAfterCrash(this)
        YouTubeAuth.mainAccount = Graph.settings.current.ytMainAccount
        cloudAccount.value = Graph.secure.get("cloud_account")
        lifecycleScope.launch { Graph.settings.state.collect { YouTubeAuth.mainAccount = it.ytMainAccount } }
        com.natan.streambynatan.ui.theme.Neon.apply(Graph.settings.current.display)
        com.natan.streambynatan.features.I18n.apply(this, Graph.settings.current.language)
        if (Graph.settings.current.features.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // rekaman live yang tidak tercatat (aplikasi tertutup saat live diakhiri) dipulihkan
        if (LiveService.engine == null) Thread {
            val why = com.natan.streambynatan.core.ExitReasons.check(applicationContext)
            val n = Graph.recordings.recoverOrphans()
            val broken = Graph.recordings.brokenFiles
            if (n > 0 || broken > 0 || why != null) runOnUiThread {
                message.value = (why?.let { "$it " } ?: "") +
                    (if (n > 0) "$n rekaman live dipulihkan. Lihat di tab Rekaman. " else "") +
                    (if (broken > 0) "$broken rekaman tidak bisa dibuka karena aplikasi tertutup mendadak saat merekam." else "")
            }
        }.start()
        handleInvite(intent)
        if (Graph.settings.current.appLock.enabled) locked.value = true
        if (guestInvite.value == null) askBasicPermissions()
        window.decorView.postDelayed({ handleShortcut(intent) }, 800)
        setContent { StreamTheme { AppRoot(this); YouTubeWebChatHost(this) } }
        lifecycleScope.launch {
            youtubeConnected.value = YouTubeAuth.silentToken(this@MainActivity) != null
            if (youtubeConnected.value) refreshMainChannelTitle()
            if (Graph.settings.current.updateCheckOnStart) updateAvailable.value = Updater.check()
        }
        // Selama live, TalkBack tidak membaca apa pun secara otomatis (hanya saat kamu menyentuh layar).
        // Suara pemberitahuan tetap dari TTS aplikasi seperti biasa.
        lifecycleScope.launch {
            LiveBus.announce.collect { msg ->
                if (LiveBus.stats.value.isLive) return@collect
                window.decorView.announceForAccessibility(msg)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleInvite(intent)
        handleShortcut(intent)
    }

    override fun onStop() {
        super.onStop()
        backgroundAt = System.currentTimeMillis()
    }

    override fun onStart() {
        super.onStart()
        val lock = Graph.settings.current.appLock
        val now = System.currentTimeMillis()
        // tidak dikunci saat live berjalan (supaya tidak mengganggu), atau saat kembali dari pemilih file
        if (lock.enabled && backgroundAt > 0 && now - backgroundAt > lock.afterSeconds * 1000L && now > externalUntil && LiveService.engine == null) locked.value = true
    }

    /** Pintasan ikon aplikasi & pemberitahuan jadwal live: mulai siaga, live latihan, panduan, pengaturan. */
    val shortcutPage = mutableStateOf<String?>(null)
    private var pendingShortcut: Intent? = null

    /** Dipanggil layar kunci setelah berhasil dibuka. */
    fun unlocked() {
        locked.value = false
        backgroundAt = 0L
        pendingShortcut?.let { pendingShortcut = null; handleShortcut(it) }
    }

    private fun handleShortcut(src: Intent?) {
        val i = src ?: return
        val action = i.action ?: return
        if (action !in listOf(ACTION_START_LIVE, ACTION_PRACTICE, ACTION_GUIDES, ACTION_SETTINGS, ACTION_SHARE_SCREEN, ACTION_SHARE_LINK, ACTION_YT_CHAT)) return
        if (action == ACTION_YT_CHAT) { i.action = Intent.ACTION_MAIN; if (!locked.value) ytWebChat.value = true; return }
        if (action == ACTION_SHARE_SCREEN) { i.action = Intent.ACTION_MAIN; if (!locked.value) shareScreenDuringLive(); return }
        if (action == ACTION_SHARE_LINK) { i.action = Intent.ACTION_MAIN; if (!locked.value) shareLiveLink(); return }
        if (locked.value) { pendingShortcut = Intent(i); i.action = Intent.ACTION_MAIN; return }
        when (action) {
            ACTION_START_LIVE, ACTION_PRACTICE -> {
                if (LiveService.engine != null) { message.value = "Live sudah berjalan."; return }
                if (action == ACTION_START_LIVE && !Graph.settings.current.features.standbyStart) {
                    message.value = "Mulai siaga sedang mati di Pengaturan. Buka tab Live lalu tekan Mulai live."; return
                }
                if (!basicPermissionsGranted()) { askBasicPermissions(); return }
                startLive(LiveMode.CAMERA, action == ACTION_PRACTICE, false)
            }
            ACTION_GUIDES -> shortcutPage.value = "guides"
            ACTION_SETTINGS -> shortcutPage.value = "settings"
            else -> return
        }
        i.action = Intent.ACTION_MAIN
    }

    // ---------------------------------------------------------------- Simpan ke…
    private var pendingSave: java.io.File? = null
    private val saveVideo = registerForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { uri -> finishSave(uri) }
    private val saveText = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri -> finishSave(uri) }

    /** Memilih sendiri tempat menyimpan (Simpan ke…), tidak otomatis. */
    fun saveAs(file: java.io.File) {
        pendingSave = file
        externalUntil = System.currentTimeMillis() + 5 * 60_000L
        if (file.name.endsWith(".txt")) saveText.launch(file.name) else saveVideo.launch(file.name)
    }

    private fun finishSave(uri: Uri?) {
        val f = pendingSave ?: return
        pendingSave = null
        if (uri == null) { message.value = "Batal menyimpan."; return }
        lifecycleScope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { contentResolver.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } } != null }.getOrDefault(false)
            }
            message.value = if (ok) "Tersimpan." else "Gagal menyimpan."
        }
    }

    private fun handleInvite(i: Intent?) {
        val uri = i?.data ?: return
        if (uri.scheme == "streambynatan" && uri.host == "profile") {
            uri.getQueryParameter("u")?.takeIf { it.isNotBlank() }?.let { profileLink.value = it }
            return
        }
        if (uri.path.orEmpty().startsWith("/@")) {
            profileLink.value = uri.path!!.removePrefix("/@").trim('/')
            return
        }
        if (uri.path.orEmpty().startsWith("/mod") || (uri.scheme == "streambynatan" && uri.host == "mod")) {
            val h = uri.getQueryParameter("h").orEmpty(); val c = uri.getQueryParameter("c").orEmpty()
            if (h.isNotBlank() && c.isNotBlank()) modInvite.value = h to c
            return
        }
        parseInvite(uri.toString())?.let { guestInvite.value = it }
    }

    fun basicPermissionsGranted(): Boolean =
        listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            .all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

    /** Izin foto & video serta musik & audio (untuk latar, overlay, tema, dan musik dari galeri). */
    fun mediaPermissions(): List<String> =
        if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        else listOf(Manifest.permission.READ_EXTERNAL_STORAGE)

    fun mediaPermissionsGranted(): Boolean = mediaPermissions().all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

    fun askMediaPermissions() { permissions.launch(mediaPermissions().toTypedArray()) }

    fun askBasicPermissions() {
        val list = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS
        val missing = list.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) permissions.launch(missing.toTypedArray())
    }

    /** Mulai live. Mode layar (dan audio internal) butuh izin rekam layar dari Android. */
    fun startLive(mode: LiveMode, practice: Boolean, withInternalAudio: Boolean) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            askBasicPermissions(); message.value = "Izinkan mikrofon dulu."; return
        }
        pendingMode = mode; pendingPractice = practice
        externalUntil = System.currentTimeMillis() + 2 * 60_000L
        if (mode == LiveMode.SCREEN || withInternalAudio) {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            projectionLauncher.launch(mpm.createScreenCaptureIntent())
        } else {
            LiveService.start(this, mode, practice, Activity.RESULT_CANCELED, null)
            afterStart()
        }
    }

    /** Tidak ada lagi jendela berbagi link saat menekan Mulai live: link dibagikan dari dalam live (Alat / perintah suara). */
    private fun afterStart() {}

    /** Bagikan link live (YouTube & TikTok) lewat aplikasi lain, dari dalam live. */
    fun shareLiveLink() {
        val s = Graph.settings.current
        val yt = when {
            s.youtubeVideoId.isNotBlank() -> "https://youtube.com/watch?v=${s.youtubeVideoId}"
            s.youtubeChannelUrl.isNotBlank() -> s.youtubeChannelUrl.trimEnd('/') + "/live"
            else -> ""
        }
        val tt = if (s.tiktokUsername.isNotBlank()) "https://www.tiktok.com/@${s.tiktokUsername.removePrefix("@")}/live" else ""
        val text = s.shareMessage.replace("{youtube}", yt).replace("{tiktok}", tt).trim()
        if (text.isBlank()) { message.value = "Belum ada link live. Isi pesan bagikan di Pengaturan."; return }
        runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Bagikan link live")) }
    }

    fun stopLive() = LiveService.stop(this)

    private var pendingPickMany: ((List<Uri>) -> Unit)? = null
    private val pickerMany = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { u -> runCatching { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        pendingPickMany?.invoke(uris); pendingPickMany = null
    }

    /** Memilih beberapa file sekaligus (misalnya banyak screenshot komentar). */
    fun pickMany(mime: Array<String>, onPicked: (List<Uri>) -> Unit) {
        externalUntil = System.currentTimeMillis() + 5 * 60_000L
        pendingPickMany = onPicked
        pickerMany.launch(mime)
    }

    fun pick(mime: Array<String>, onPicked: (Uri) -> Unit) {
        externalUntil = System.currentTimeMillis() + 5 * 60_000L
        pendingPick = onPicked
        picker.launch(mime)
    }

    /** Nama kanal YouTube utama, untuk ditampilkan di pilihan platform. */
    private fun refreshMainChannelTitle() {
        lifecycleScope.launch {
            Graph.ytApi.myChannel()?.let { (_, title) -> if (title.isNotBlank()) Graph.settings.update { it.copy(ytMainTitle = title) } }
        }
    }

    // ------------------------------------------------------------ kanal YouTube tambahan (akun Google lain)
    private var pendingExtraAccount: String? = null
    /** Keterangan proses menambah kanal YouTube, tampil langsung di kartu kanal (tidak tertutup jendela lain). */
    val ytAddStatus = mutableStateOf("")
    private fun ytStatus(text: String) { ytAddStatus.value = text; message.value = text }

    // ------------------------------------------------------------------ pembuat kunci Gemini otomatis
    private val cloudAccountPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val email = r.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME)
        if (r.resultCode == RESULT_OK && !email.isNullOrBlank()) authorizeCloud(email)
        else cloudStatus.value = "Belum ada akun Google yang dipilih."
    }

    private val cloudAuthLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val token = com.natan.streambynatan.features.GeminiKeyMaker.fromIntent(this, r.data)
        val email = pendingCloudAccount; pendingCloudAccount = null
        if (token != null && email != null) cloudConnected(email)
        else { cloudStatus.value = "Izin Google tidak diberikan."; message.value = cloudStatus.value }
    }
    private var pendingCloudAccount: String? = null

    private fun cloudConnected(email: String) {
        cloudAccount.value = email
        Graph.secure.put("cloud_account", email)
        cloudStatus.value = "Akun Google $email terhubung untuk membuat kunci Gemini."
        message.value = cloudStatus.value
    }

    /** Langkah 1: pilih akun Google, lalu beri izin mengelola Google Cloud (hanya untuk membuat kunci Gemini). */
    fun connectCloud() {
        runCatching {
            cloudAccountPicker.launch(com.google.android.gms.common.AccountPicker.newChooseAccountIntent(
                com.google.android.gms.common.AccountPicker.AccountChooserOptions.Builder()
                    .setAllowableAccountsTypes(listOf("com.google")).setAlwaysShowAccountPicker(true).build()))
        }.onFailure { message.value = "Tidak bisa membuka pilihan akun: ${it.message}" }
    }

    private fun authorizeCloud(email: String) {
        cloudStatus.value = "Meminta izin Google untuk $email…"
        lifecycleScope.launch {
            runCatching { com.natan.streambynatan.features.GeminiKeyMaker.authorize(this@MainActivity, email) }.onSuccess { (token, pi) ->
                if (token != null) cloudConnected(email)
                else if (pi != null) { pendingCloudAccount = email; cloudAuthLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build()) }
            }.onFailure { cloudStatus.value = "Gagal meminta izin Google: ${it.message}"; message.value = cloudStatus.value }
        }
    }

    private val accountPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val email = r.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME)
        if (r.resultCode == RESULT_OK && !email.isNullOrBlank() && email.equals(Graph.settings.current.ytMainAccount, ignoreCase = true))
            ytStatus("$email sudah dipakai untuk YouTube 1. Pilih akun Google yang lain.")
        else if (r.resultCode == RESULT_OK && !email.isNullOrBlank()) authorizeExtra(email)
        else ytStatus("Batal menambah akun YouTube. Belum ada akun yang dipilih.")
    }

    private val ytExtraAuthLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val email = pendingExtraAccount; pendingExtraAccount = null
        if (email != null && YouTubeAuth.fromIntent(this, r.data) != null) finishExtra(email)
        else ytStatus("Google tidak memberi izin untuk ${email ?: "akun ini"}. " +
            "Kalau tadi muncul tulisan Akses diblokir, tambahkan email ini sebagai Pengguna uji di Google Cloud Console (Audience). " +
            "Kalau muncul Google belum memverifikasi aplikasi ini, tekan Lanjutan lalu Buka Natara Studio Live.")
    }

    /** Memilih akun Google untuk YouTube 1 (kanal utama). [thenAddExtra] = lanjut menambah kanal tambahan. */
    private var afterMainPick: (() -> Unit)? = null
    private val mainAccountPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val email = r.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME)
        val next = afterMainPick; afterMainPick = null
        if (r.resultCode == RESULT_OK && !email.isNullOrBlank()) {
            YouTubeAuth.mainAccount = email
            Graph.settings.update { it.copy(ytMainAccount = email, ytMainTitle = "") }
            ytStatus("YouTube 1 memakai akun $email.")
            connectYouTube(next)
        } else ytStatus("Batal memilih akun untuk YouTube 1.")
    }

    private fun pickMainAccount(then: (() -> Unit)?) {
        afterMainPick = then
        ytStatus("Pilih akun Google untuk YouTube 1 (kanal utama).")
        runCatching {
            mainAccountPicker.launch(com.google.android.gms.common.AccountPicker.newChooseAccountIntent(
                com.google.android.gms.common.AccountPicker.AccountChooserOptions.Builder()
                    .setAllowableAccountsTypes(listOf("com.google")).setAlwaysShowAccountPicker(true).build()))
        }.onFailure { ytStatus("Tidak bisa membuka pilihan akun: ${it.message}") }
    }

    /** Ganti akun Google untuk YouTube 1. */
    fun changeMainYouTubeAccount() = pickMainAccount(null)

    /** Menambah kanal YouTube dari akun Google lain: pilih akun, beri izin, lalu kanalnya masuk daftar. */
    fun addYouTubeAccount() {
        // akun YouTube 1 harus dikunci dulu, supaya tidak ikut tertukar dengan akun baru
        if (Graph.settings.current.ytMainAccount.isBlank()) { pickMainAccount { addYouTubeAccount() }; return }
        runCatching {
            val i = com.google.android.gms.common.AccountPicker.newChooseAccountIntent(
                com.google.android.gms.common.AccountPicker.AccountChooserOptions.Builder()
                    .setAllowableAccountsTypes(listOf("com.google"))
                    .setAlwaysShowAccountPicker(true)
                    .build())
            accountPicker.launch(i)
        }.onFailure { message.value = "Tidak bisa membuka pilihan akun: ${it.message}" }
    }

    private fun authorizeExtra(email: String) {
        ytStatus("Meminta izin YouTube untuk $email…")
        lifecycleScope.launch {
            runCatching { YouTubeAuth.authorize(this@MainActivity, email) }.onSuccess { (token, pi) ->
                if (token != null) finishExtra(email)
                else if (pi != null) { pendingExtraAccount = email; ytExtraAuthLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build()) }
                else ytStatus("Google tidak mengembalikan izin untuk $email. Coba lagi.")
            }.onFailure { ytStatus("Gagal menghubungkan $email: ${it.message}") }
        }
    }

    private fun finishExtra(email: String) {
        ytStatus("Mengambil kanal YouTube milik $email…")
        lifecycleScope.launch {
            val (ch, err) = Graph.ytApi.forAccount(email).myChannelOrError()
            if (ch == null) { ytStatus("Kanal dari $email belum bisa ditambahkan. Alasan: $err"); return@launch }
            val mainId = if (youtubeConnected.value) Graph.ytApi.myChannel()?.first else null
            val s = Graph.settings.current
            if (ch.first == mainId || s.ytChannels.any { it.channelId == ch.first }) {
                ytStatus("Kanal ${ch.second} sudah ada di daftar. Kalau kanal yang kamu maksud adalah kanal kedua di akun Google yang sama (akun merek), tambahkan lewat stream key manual di Pengaturan, Stream key & server.")
                return@launch
            }
            Graph.settings.update {
                it.copy(ytChannels = it.ytChannels + com.natan.streambynatan.data.YtChannel(
                    id = java.util.UUID.randomUUID().toString().take(8), account = email, title = ch.second, channelId = ch.first))
            }
            ytStatus("Berhasil. Kanal YouTube ${ch.second} ditambahkan dan langsung ikut live dengan pengaturan siaran yang sama.")
        }
    }

    /** Pengaturan → Stream key & server → Putuskan YouTube. */
    fun disconnectYouTube() {
        lifecycleScope.launch {
            runCatching { YouTubeAuth.disconnect(this@MainActivity) }
            youtubeConnected.value = false
            message.value = "YouTube diputuskan. Tekan Hubungkan YouTube untuk menghubungkan lagi."
        }
    }

    fun connectYouTube(then: (() -> Unit)? = null) {
        if (Graph.settings.current.ytMainAccount.isBlank()) { pickMainAccount(then); return }
        lifecycleScope.launch {
            runCatching { YouTubeAuth.authorize(this@MainActivity) }.onSuccess { (token, pi) ->
                if (token != null) { youtubeConnected.value = true; message.value = "YouTube terhubung."; refreshMainChannelTitle(); then?.invoke() }
                else if (pi != null) { afterYouTubeAuth = then; ytAuthLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build()) }
            }.onFailure { message.value = "Gagal: ${it.message}. Pastikan OAuth sudah diatur di Google Cloud Console." }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) checkClipboardForTikTokKey()
    }

    /** Deteksi key TikTok di clipboard (key TikTok berganti setiap live). */
    /** Teks clipboard yang sudah pernah ditanyakan sebagai key TikTok. */
    private var askedClipboard: String? = null

    private fun checkClipboardForTikTokKey() {
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        val text = runCatching { cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim() }.getOrNull() ?: return
        val looksLikeKey = text.length in 16..120 && !text.contains(' ') && !text.startsWith("http") &&
            (text.startsWith("stream-") || text.contains("?") || text.count { it.isDigit() } >= 4)
        // Kunci Google (Gemini, YouTube API) diawali "AIza": bukan stream key TikTok.
        val googleKey = text.startsWith("AIza")
        val known = text == Graph.secure.get(SecureStore.TIKTOK_KEY) || text == Graph.secure.get(SecureStore.YOUTUBE_KEY) ||
            text == Graph.secure.get(SecureStore.GEMINI_API_KEY) || text == Graph.secure.get(SecureStore.YOUTUBE_API_KEY)
        // Kunci AI (Gemini diawali AIza, Groq diawali gsk_): tawarkan disimpan sebagai kunci AI
        if (text != askedClipboard && aiClipboardKey.value == null) {
            val kind = when {
                KeyShapes.groq.matches(text) && text != Graph.secure.get(SecureStore.GROQ_API_KEY) -> "groq"
                KeyShapes.gemini.matches(text) && text != Graph.secure.get(SecureStore.GEMINI_API_KEY) &&
                    text != Graph.secure.get(SecureStore.YOUTUBE_API_KEY) -> "gemini"
                else -> null
            }
            if (kind != null) { askedClipboard = text; aiClipboardKey.value = kind to text; return }
        }
        // Kunci Euler Stream yang baru disalin setelah membuka situs Euler dari tab Kunci API
        if (System.currentTimeMillis() < expectEulerUntil && text != askedClipboard && aiClipboardKey.value == null &&
            text.length in 16..300 && !text.contains(' ') && !text.contains('\n') && !text.startsWith("http") &&
            !text.startsWith("AIza") && !text.startsWith("gsk_") && text != Graph.secure.get(SecureStore.EULER_API_KEY)) {
            askedClipboard = text; aiClipboardKey.value = "euler" to text; return
        }
        val groqKey = text.startsWith("gsk_")
        // Sekali dijawab (Ya atau Tidak), teks yang sama tidak ditanyakan lagi.
        if (looksLikeKey && !googleKey && !groqKey && !known && text != askedClipboard && clipboardKey.value == null) {
            askedClipboard = text
            clipboardKey.value = text
        }
    }

    fun clipboardText(): String? {
        val cm = getSystemService(ClipboardManager::class.java) ?: return null
        return runCatching { cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim() }.getOrNull()
    }

    fun installUpdate(rel: Updater.Release) {
        if (!Updater.canInstall(this)) { Updater.openInstallPermission(this); message.value = "Nyalakan izin pasang aplikasi, lalu tekan Perbarui lagi."; return }
        lifecycleScope.launch {
            message.value = "Mengunduh pembaruan…"
            val f = Updater.download(this@MainActivity, rel) { }
            if (f != null) Updater.install(this@MainActivity, f) else message.value = "Unduhan gagal."
        }
    }

    companion object {
        const val ACTION_START_LIVE = "com.natan.streambynatan.START_LIVE"
        const val ACTION_PRACTICE = "com.natan.streambynatan.PRACTICE"
        const val ACTION_GUIDES = "com.natan.streambynatan.GUIDES"
        const val ACTION_SETTINGS = "com.natan.streambynatan.SETTINGS"
        /** Dari perintah suara saat live: mulai berbagi layar / bagikan link live. */
        const val ACTION_SHARE_SCREEN = "com.natan.streambynatan.SHARE_SCREEN"
        const val ACTION_SHARE_LINK = "com.natan.streambynatan.SHARE_LINK"
        const val ACTION_YT_CHAT = "com.natan.streambynatan.YT_CHAT"

        /** Membaca link undangan (https://…/join/?room=…, streambynatan://join?room=…, …/guest/?room=…) atau kode ruang saja. */
        fun parseInvite(text: String): GuestInvite? {
            val t = text.trim()
            if (t.isBlank()) return null
            if (t.contains("://")) {
                val u = runCatching { Uri.parse(t) }.getOrNull() ?: return null
                val room = u.getQueryParameter("room")?.trim().orEmpty()
                if (room.isBlank()) return null
                return GuestInvite(room, if (u.getQueryParameter("mode") == "camera") "camera" else "guest")
            }
            return if (Regex("^[A-Za-z0-9_-]{4,40}$").matches(t)) GuestInvite(t, "guest") else null
        }
    }
}

data class GuestInvite(val room: String, val mode: String)
