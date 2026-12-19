package com.natan.streambynatan.core

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.natan.streambynatan.R
import com.natan.streambynatan.audio.PcmMixer
import com.natan.streambynatan.audio.SoundBoard
import com.natan.streambynatan.audio.TtsHub
import com.natan.streambynatan.chat.TikTokClient
import com.natan.streambynatan.chat.YouTubeApi
import com.natan.streambynatan.chat.YouTubeChatClient
import com.natan.streambynatan.data.LocalStore
import com.natan.streambynatan.data.SecureStore
import com.natan.streambynatan.data.SettingsRepository
import com.natan.streambynatan.features.CommentTranslator
import com.natan.streambynatan.features.SpeechHub
import com.natan.streambynatan.guest.GuestManager
import com.natan.streambynatan.live.RecordingManager
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Tempat semua komponen bersama dibuat sekali (service locator sederhana). */
object Graph {
    lateinit var app: Application; private set
    val settings by lazy { SettingsRepository(app) }
    val secure by lazy { SecureStore(app) }
    val local by lazy { LocalStore(app) }
    val http by lazy { OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build() }
    val mixer by lazy { PcmMixer(44100, 2) }
    val tts by lazy { TtsHub(app, mixer).also { it.config = settings.current.tts } }
    val sounds by lazy { SoundBoard(app, mixer) }
    val speech by lazy { SpeechHub(app) }
    val translator by lazy { CommentTranslator() }
    val tiktok by lazy { TikTokClient(app, http) }
    val ytApi by lazy { YouTubeApi(app, http) }
    val ytChat by lazy { YouTubeChatClient(ytApi) }
    val guests by lazy { GuestManager(app) }
    val euler by lazy { com.natan.streambynatan.chat.EulerClient(http) }
    val social by lazy { Social(app) }
    val guestClient by lazy { com.natan.streambynatan.guest.GuestClient(app) }
    val recordings by lazy { RecordingManager(app, local) }
    val firebase by lazy { FirebaseSync(app) }

    fun init(application: Application) {
        app = application
        val nm = application.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_LIVE, application.getString(R.string.notif_channel_live), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_REMINDER, application.getString(R.string.notif_channel_reminder), NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_UPDATE, application.getString(R.string.notif_channel_update), NotificationManager.IMPORTANCE_DEFAULT))
    }

    const val CH_LIVE = "live"
    const val CH_REMINDER = "reminder"
    const val CH_UPDATE = "update"
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // Penangkap error dipasang paling awal. Proses ":crash" hanya untuk layar laporan error.
        CrashReporter.install(this)
        val proc = if (android.os.Build.VERSION.SDK_INT >= 28) android.app.Application.getProcessName() else ""
        if (proc.endsWith(":crash")) return
        installAppCheck()
        Graph.init(this)
        // laporan error sebelumnya dikirim otomatis (tanpa data pribadi)
        CrashReporter.uploadPending(this)
        Graph.firebase.init()
        if (Graph.firebase.uid != null) Graph.social.onSignedIn()
    }
}

/**
 * Firebase App Check: setiap permintaan ke Firebase membawa "kartu identitas" dari Google Play Integrity,
 * yang membuktikan permintaan datang dari aplikasi asli (ditandatangani kunci Natara Studio Live) di HP sungguhan.
 * Harus dipasang sebelum Firebase lain dipakai. Aman kalau Firebase belum diatur.
 */
private fun Application.installAppCheck() {
    if (!com.natan.streambynatan.BuildConfig.HAS_FIREBASE) return
    runCatching {
        if (com.google.firebase.FirebaseApp.getApps(this).isEmpty()) com.google.firebase.FirebaseApp.initializeApp(this)
        val appCheck = com.google.firebase.appcheck.FirebaseAppCheck.getInstance()
        appCheck.installAppCheckProviderFactory(
            com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory.getInstance())
        appCheck.setTokenAutoRefreshEnabled(true)
    }.onFailure { android.util.Log.w("AppCheck", "App Check belum aktif: $it") }
}

fun Context.str(id: Int) = getString(id)
