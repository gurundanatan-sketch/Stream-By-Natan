package com.natan.streambynatan.ui

import com.natan.streambynatan.features.BackgroundPresets
import com.natan.streambynatan.data.extraTargets
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.OverlayMedia
import com.natan.streambynatan.data.SecureStore
import com.natan.streambynatan.data.ThemeImage
import com.natan.streambynatan.features.Filters
import com.natan.streambynatan.features.I18n
import com.natan.streambynatan.features.PreLiveCheck
import com.natan.streambynatan.live.LiveBus
import com.natan.streambynatan.live.LiveMode
import com.natan.streambynatan.live.LiveService
import com.natan.streambynatan.ui.theme.Neon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/** Halaman Live: sebelum live (tata letak sederhana) dan saat live (kamera penuh layar seperti TikTok). */
@Composable
fun LiveScreen(activity: MainActivity, openAccount: (String) -> Unit, openSettings: (String?) -> Unit) {
    val stats by LiveBus.stats.collectAsState()
    if (stats.isLive) LiveDashboard(activity, openAccount, openSettings) else GoLivePanel(activity, openAccount)
}

// =========================================================================== sebelum live
@Composable
private fun GoLivePanel(activity: MainActivity, openAccount: (String) -> Unit) {
    val settings by Graph.settings.state.collectAsState()
    val str by I18n.strings.collectAsState()
    val creator by Graph.social.isCreator.collectAsState()
    val unread by Graph.social.unreadFeedback.collectAsState()
    var mode by remember { mutableStateOf(LiveMode.CAMERA) }
    var practice by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = more) { more = false }
    var checking by remember { mutableStateOf(false) }
    var checkResult by remember { mutableStateOf<String?>(null) }
    var showYt by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    ScreenColumn {
        // 1) baris atas: judul + Kotak saran (khusus pembuat) + Akun
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("NATARA STUDIO LIVE", style = MaterialTheme.typography.labelMedium, color = Neon.Cyan)
                Text(str["ready"] ?: "Siap live?", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
            }
            if (creator) { TopIconButton(Icons.Filled.Inbox, str["inbox"] ?: "Kotak saran", unread) { openAccount("inbox") }; Spacer(Modifier.width(8.dp)) }
            TopIconButton(Icons.Filled.AccountCircle, str["account"] ?: "Akun") { openAccount("menu") }
        }

        // 2) platform tujuan: tinggal nyalakan / matikan
        SectionTitle(str["platforms"] ?: "Platform tujuan")
        // satu tombol: membuka daftar semua platform (centang beberapa sekaligus, lalu Simpan)
        var pickPlatforms by remember { mutableStateOf(false) }
        val chosen = buildList {
            if (settings.enableYouTube) add(if (settings.ytChannels.isEmpty()) "YouTube" else "YouTube 1")
            settings.ytChannels.forEachIndexed { i, ch -> if (ch.enabled) add("YouTube ${i + 2}") }
            if (settings.enableTikTok) add("TikTok")
            settings.extraPlatforms.filter { it.enabled }.forEach { add(it.name) }
        }
        NavRow("Pilih platform tujuan", if (chosen.isEmpty()) "Belum ada platform yang dipilih" else "Terpilih: " + chosen.joinToString(", "), Icons.Filled.Sensors) { pickPlatforms = true }
        if (pickPlatforms) PlatformPickerDialog(activity) { pickPlatforms = false }
        val count = (if (settings.enableYouTube) 1 else 0) + (if (settings.enableTikTok) 1 else 0) + settings.extraPlatforms.count { it.enabled } + settings.ytChannels.count { it.enabled }
        if (count >= 3) Text("$count platform sekaligus butuh internet unggah sekitar ${count * 3} Mbps. Coba Periksa sebelum live.", color = Neon.Amber)

        ThemeSuggestCard()

        // tampilan siaran: tegak atau mendatar
        SectionTitle("Tampilan siaran")
        ChoiceRow("Posisi", listOf("portrait" to "Tegak 9:16", "landscape" to "Mendatar 16:9"), if (settings.video.portrait) "portrait" else "landscape") { v ->
            Graph.settings.update { it.copy(video = it.video.copy(portrait = v == "portrait")) }
        }
        if (!settings.video.portrait) {
            Text("Putar HP ke posisi mendatar saat live. Cocok untuk YouTube.", color = Neon.Muted)
            Text("Gambar tegak yang muncul otomatis tampil setinggi layar di sisi:", color = Neon.Muted)
            ChoiceRow("Sisi gambar tegak", listOf("left" to "Kiri", "right" to "Kanan"), if (settings.layout.portraitImageSide == "right") "right" else "left") { v ->
                Graph.settings.update { it.copy(layout = it.layout.copy(portraitImageSide = v)) }
            }
            // Komentar TikTok tanpa kunci Euler dibaca lewat halaman TikTok tersembunyi (lebih berat & bikin HP panas)
            if (settings.enableTikTok && Graph.secure.get(SecureStore.EULER_API_KEY).isBlank()) GlassCard {
                Text("Biar HP lebih ringan saat live TikTok", style = MaterialTheme.typography.titleMedium, color = Neon.Amber)
                Text("Sekarang komentar TikTok dibaca lewat halaman TikTok yang dibuka diam-diam di HP. Cara ini cukup berat: HP lebih cepat panas dan baterai lebih boros. Dengan kunci Euler Stream (gratis), komentar, hadiah, dan like datang langsung dari server, jadi jauh lebih ringan.", color = Neon.Muted)
                GhostButton("Buat kunci Euler Stream (gratis)", icon = Icons.Filled.Key) { activity.requestTab.value = 2 }
            }
            if (settings.enableTikTok) GlassCard {
                Text("Tampilan di TikTok", style = MaterialTheme.typography.titleMedium)
                ChoiceRow("", listOf("native" to "Mendatar asli (seperti TikTok Live Studio)", "frame" to "Bingkai tegak (judul + latar buram)"), settings.layout.tiktokLandscape) { v ->
                    Graph.settings.update { it.copy(layout = it.layout.copy(tiktokLandscape = v)) }
                }
                if (settings.layout.tiktokLandscape == "native") {
                    Text("Penonton TikTok melihat video mendatar di tengah layar dan bisa memutar HP-nya untuk menonton layar penuh, sama seperti siaran dari TikTok Live Studio di laptop.", color = Neon.Muted)
                } else {
                    Text("Satu siaran dipakai untuk semua platform, jadi YouTube juga akan menerima bingkai tegak. Pilih ini kalau live ke TikTok saja, atau kalau tidak masalah YouTube ikut tegak. Hanya untuk sumber Kamera HP.", color = Neon.Amber)
                    Field("Judul di atas video (kosong = judul YouTube)", settings.layout.frameTitle) { v -> Graph.settings.update { it.copy(layout = it.layout.copy(frameTitle = v.take(80))) } }
                    SwitchRow("Tampilkan judul", settings.layout.frameShowTitle) { v -> Graph.settings.update { it.copy(layout = it.layout.copy(frameShowTitle = v)) } }
                    ChoiceRow("Latar", listOf("blur" to "Video diburamkan", "dark" to "Gelap bergradasi"), settings.layout.frameBackground) { v ->
                        Graph.settings.update { it.copy(layout = it.layout.copy(frameBackground = v)) }
                    }
                }
            }
        }

        // 3) sumber video & profil: masing-masing satu baris
        SectionTitle(str["source"] ?: "Sumber video")
        ChoiceRow("", listOf(LiveMode.CAMERA to "Kamera HP", LiveMode.SCREEN to "Layar", LiveMode.AUDIO_ONLY to "Suara saja", LiveMode.USB to "Webcam USB").map { it.first.name to it.second }, mode.name) { v ->
            mode = LiveMode.valueOf(v)
        }
        SectionTitle(str["profile"] ?: "Profil live")
        ChoiceRow("", settings.profiles.map { it.id to it.name }, settings.activeProfileId) { id -> Graph.settings.activateProfile(id) }

        // 4) tombol besar Mulai live
        val pulse by rememberInfiniteTransition(label = "p").animateFloat(1f, 1.04f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "s")
        NeonButton(if (practice) (str["start_practice"] ?: "MULAI LATIHAN") else (str["start_live"] ?: "MULAI LIVE"),
            Modifier.scale(pulse).heightIn(min = 64.dp), brush = if (practice) Neon.brandH else Neon.live, icon = Icons.Filled.PlayArrow) {
            val landscape = !settings.video.portrait
            // putar layar dulu supaya kamera menyesuaikan posisi mendatar
            if (landscape) activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            val yt = settings.ytBroadcast
            val anyYt = (settings.enableYouTube && activity.youtubeConnected.value) || settings.ytChannels.any { it.enabled && it.account.isNotBlank() }
            val makeYt = yt.autoCreate && anyYt && !practice && yt.title.isNotBlank()
            scope.launch {
                if (makeYt) {
                    activity.message.value = "Membuat siaran YouTube…"
                    createYouTubeBroadcast(activity, yt)?.let { activity.message.value = "$it Live tetap dimulai dengan stream key terakhir." }
                }
                if (landscape) delay(700)
                // izin rekam layar hanya diminta kalau memang mulai dengan berbagi layar;
                // berbagi layar dari kamera dilakukan di dalam live (Alat / "mulai berbagi layar")
                activity.startLive(mode, practice, mode == LiveMode.SCREEN)
                // kalau live batal dimulai (izin ditolak), kembalikan layar tegak
                delay(20_000)
                if (!LiveBus.stats.value.isLive) activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }

        // 5) opsi lainnya (dilipat)
        GhostButton((str["more_options"] ?: "Opsi lainnya") + if (more) " (tutup)" else "", icon = if (more) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore) { more = !more }
        if (more) {
            GlassCard {
                SwitchRow("Mode latihan", practice, "Tidak disiarkan, hanya direkam untuk didengar ulang") { practice = it }
                SwitchRow("Siaga dulu sebelum tersiar", settings.features.standbyStart,
                    "Mulai live hanya membuka layar live. Siaran ke semua platform baru dimulai setelah kamu menekan Mulai live sekarang (menu Alat, atau tombol di atas jendela mengambang saat berbagi layar).") { v ->
                    Graph.settings.update { it.copy(features = it.features.copy(standbyStart = v)) }
                }
                Text("Audio internal selalu ikut tersiar: suara aplikasi lain, tamu, dan Saweria. Saat mulai live, izinkan rekam layar supaya suaranya masuk.", color = Neon.Muted)
                ChoiceRow("Kualitas video", listOf("480" to "480p", "720" to "720p", "1080" to "1080p", "auto" to "Otomatis"), settings.quality) { q -> Graph.settings.update { it.copy(quality = q) } }
            }
            GuestPanel(activity)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton(if (checking) "Memeriksa…" else "Periksa sebelum live", Modifier.weight(1f), Icons.Filled.FactCheck) {
                    checking = true
                    scope.launch {
                        val r = PreLiveCheck.run(activity, Graph.settings.current)
                        checkResult = r.lines.joinToString("\n")
                        Graph.tts.whisper(r.spoken)
                        checking = false
                    }
                }
                GhostButton("Siaran YouTube", Modifier.weight(1f), Icons.Filled.SmartDisplay) { showYt = true }
            }
            if (settings.enableYouTube) {
                GhostButton("Cek monetisasi di YouTube Studio", icon = Icons.Filled.MonetizationOn) { openMonetizationCheck(activity) }
                Text("Pastikan monetisasi siaran menyala sebelum live (Edit > Monetisasi > Aktif). Hanya untuk kanal yang sudah dimonetisasi.", color = Neon.Muted)
            }
            if (settings.enableYouTube || settings.ytChannels.isNotEmpty()) YouTubeBroadcastCheckCard(activity)
            GhostButton("Tempel key TikTok dari clipboard", icon = Icons.Filled.ContentPaste) {
                val t = activity.clipboardText()
                if (t.isNullOrBlank()) activity.message.value = "Clipboard kosong."
                else { Graph.secure.put(SecureStore.TIKTOK_KEY, t); activity.message.value = "Key TikTok disimpan." }
            }
            checkResult?.let { r ->
                GlassCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text("Hasil pemeriksaan", style = MaterialTheme.typography.titleMedium)
                    Text(r, color = Neon.Muted)
                }
            }
        }
        Spacer(Modifier.height(30.dp))
    }
    if (showYt) YouTubeBroadcastDialog(activity) { showYt = false }
}

// =========================================================================== saat live
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LiveDashboard(activity: MainActivity, openAccount: (String) -> Unit, openSettings: (String?) -> Unit) {
    val st by LiveBus.stats.collectAsState()
    val feed by LiveBus.feed.collectAsState()
    val note by LiveBus.hostNote.collectAsState()
    val s by Graph.settings.state.collectAsState()
    val str by I18n.strings.collectAsState()
    val engine = LiveService.engine
    var sheet by remember { mutableStateOf<String?>(null) }
    var confirmStop by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(false) }
    // Chat TikTok tampil otomatis untuk host yang bisa melihat (mode pembaca layar mati)
    var showTtChat by remember { mutableStateOf(!Graph.settings.current.a11y.voiceAids) }
    // Tombol kembali hanya menutup yang sedang terbuka, tidak pernah keluar dari aplikasi saat live
    val backView = androidx.compose.ui.platform.LocalView.current
    androidx.activity.compose.BackHandler(enabled = true) {
        when {
            locked -> backView.announceForAccessibility("Layar dikunci. Tekan lama untuk membuka kunci.")
            sheet == "sempurnakan" && enhanceTab.isNotEmpty() -> enhanceTab = ""
            sheet != null -> sheet = null
            confirmStop -> confirmStop = false
            else -> backView.announceForAccessibility("Live masih berjalan. Untuk mengakhiri, tekan Akhiri.")
        }
    }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    // siaran mendatar: layar ikut mendatar selama live, kembali tegak setelah selesai
    val landscapeLive = remember { !Graph.settings.current.video.portrait }
    DisposableEffect(landscapeLive) {
        activity.requestedOrientation = if (landscapeLive) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose { activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // pratinjau siaran penuh layar
        AndroidView(
            modifier = Modifier.fillMaxSize().semantics { contentDescription = "Pratinjau siaran" },
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(h: SurfaceHolder) { LiveService.engine?.attachPreview(this@apply) }
                        override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
                        override fun surfaceDestroyed(h: SurfaceHolder) { LiveService.engine?.detachPreview() }
                    })
                }
            },
        )
        // kotak tamu di layar: TalkBack membacakan nama tamu saat kotaknya disentuh
        var manageGuest by remember { mutableStateOf<String?>(null) }
        manageGuest?.let { GuestManageDialog(it) { manageGuest = null } }
        val guestRegions by (engine?.stageHost?.stage?.guestRegions ?: kotlinx.coroutines.flow.MutableStateFlow(emptyList<com.natan.streambynatan.overlay.StageView.GuestRegion>())).collectAsState()
        if (guestRegions.isNotEmpty()) androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            guestRegions.forEach { g ->
                Box(
                    Modifier
                        .offset(x = maxWidth * g.l, y = maxHeight * g.t)
                        .size(width = maxWidth * (g.r - g.l), height = maxHeight * (g.b - g.t))
                        .semantics { contentDescription = "Tamu ${g.name}, sedang tampil di layar. Ketuk dua kali untuk mengelola." }
                        .clickable(onClickLabel = "Kelola tamu ${g.name}") { manageGuest = g.name },
                )
            }
        }

        Column(Modifier.fillMaxSize().padding(12.dp)) {
            // baris status atas
            val sec = if (st.standby) 0 else ((now - st.startedAt) / 1000).coerceAtLeast(0)
            val healthColor = when (st.health) { "merah" -> Neon.Red; "kuning" -> Neon.Amber; else -> Neon.Lime }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0x99000000)).padding(10.dp)
                    // Tidak dibacakan otomatis (angka berubah terus, TalkBack jadi mengulang-ulang).
                    // Sentuh baris ini kalau ingin mendengar status.
                    .semantics(mergeDescendants = true) {
                        contentDescription = if (st.standby) "Siaga, belum tersiar. Tekan Mulai live sekarang di menu Alat kalau sudah siap." else "${if (st.practice) "Latihan" else "Live"} ${sec / 60} menit. ${st.viewers} penonton, ${st.likes} like. Koneksi ${st.health}." +
                            (if (st.battery >= 0) " Baterai ${st.battery} persen." else "") + if (st.paused) " Layar dijeda." else ""
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LiveDot(!st.standby); Spacer(Modifier.width(6.dp))
                Text(if (st.standby) "SIAGA" else if (st.practice) "LATIHAN" else "LIVE", color = if (st.standby) Neon.Amber else Neon.Pink, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(8.dp))
                Text(String.format("%02d:%02d", sec / 60, sec % 60), color = Color.White)
                Spacer(Modifier.width(10.dp))
                Icon(Icons.Filled.Visibility, null, tint = Color.White, modifier = Modifier.size(18.dp)); Text(" ${st.viewers}", color = Color.White)
                Spacer(Modifier.width(10.dp))
                Icon(Icons.Filled.Favorite, null, tint = Neon.Pink, modifier = Modifier.size(18.dp)); Text(" ${st.likes}", color = Color.White)
                Spacer(Modifier.weight(1f))
                if (st.battery >= 0) Text("${st.battery}%  ", color = if (st.battery <= s.batteryWarnPercent) Neon.Red else Color.White)
                Box(Modifier.size(14.dp).clip(CircleShape).background(healthColor))
            }
            // catatan / teleprompter (kalau mode pembaca layar mati)
            if (note.isNotBlank() && !s.a11y.voiceAids) {
                Spacer(Modifier.height(8.dp))
                Text(note, style = MaterialTheme.typography.headlineSmall, color = Color.White,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xAA000000)).padding(12.dp))
            }
            Spacer(Modifier.weight(1f))
            // panel Chat TikTok: untuk host yang bisa melihat, memantau komentar TikTok langsung di layar live
            if (showTtChat && s.enableTikTok) {
                val ttChat by LiveBus.tiktokChat.collectAsState()
                Column(Modifier.fillMaxWidth().heightIn(max = 240.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xAA000000)).padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Chat TikTok", color = Neon.Cyan, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(st.tiktokChat, color = Neon.Muted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                    if (ttChat.isEmpty()) Text("Belum ada komentar TikTok di live ini.", color = Neon.Muted)
                    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                    LaunchedEffect(ttChat.size) { if (ttChat.isNotEmpty()) listState.scrollToItem(ttChat.size - 1) }
                    androidx.compose.foundation.lazy.LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(ttChat.size) { i -> Text(ttChat[i], color = Color.White, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            // komentar mengambang di kiri bawah
            Row(verticalAlignment = Alignment.Bottom) {
                // Tidak dibacakan otomatis oleh TalkBack; sentuh komentar kalau ingin mendengarnya.
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    feed.takeLast(6).forEach { line ->
                        Text(line, color = Color.White, style = MaterialTheme.typography.bodyMedium.copy(fontSize = MaterialTheme.typography.bodyMedium.fontSize * s.commentDisplay.hostTextScale),
                            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x77000000)).padding(horizontal = 10.dp, vertical = 4.dp))
                    }
                }
                // tombol cepat di kanan
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    QuickButton(if (st.micOn) Icons.Filled.Mic else Icons.Filled.MicOff, if (st.micOn) "Matikan mikrofon" else "Nyalakan mikrofon", !st.micOn) { engine?.setMic(!st.micOn) }
                    QuickButton(Icons.Filled.Cameraswitch, "Ganti kamera depan atau belakang") { engine?.switchFrontBack(st.activeCamera != "depan") }
                    if (s.enableTikTok) QuickButton(Icons.Filled.Forum, if (showTtChat) "Sembunyikan chat TikTok" else "Tampilkan chat TikTok", showTtChat) { showTtChat = !showTtChat }
                    if (s.features.pauseButton) QuickButton(if (st.paused) Icons.Filled.PlayCircle else Icons.Filled.PauseCircle, if (st.paused) "Lanjutkan layar" else "Jeda layar", st.paused) { engine?.setPaused(!st.paused) }
                    if (s.features.touchLock) QuickButton(Icons.Filled.Lock, "Kunci sentuhan") { locked = true }
                }
            }
            Spacer(Modifier.height(8.dp))
            // bar bawah seperti TikTok
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().clip(RoundedCornerShape(22.dp)).background(Color(0xCC070A14)).padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                val gw by Graph.guests.waiting.collectAsState()
                val msgs by LiveBus.guestMessages.collectAsState()
                BarButton(Icons.Filled.Groups, (str["guests"] ?: "Tamu") + if (gw.isNotEmpty()) " (${gw.size})" else "") { sheet = "tamu" }
                BarButton(Icons.Filled.Handyman, str["tools"] ?: "Alat") { sheet = "alat" }
                BarButton(Icons.Filled.Share, str["share"] ?: "Bagikan") { sheet = "bagikan" }
                BarButton(Icons.Filled.AutoAwesome, str["enhance"] ?: "Sempurnakan") { sheet = "sempurnakan" }
                BarButton(Icons.Filled.MoreHoriz, str["more"] ?: "Lainnya") { sheet = "lainnya" }
                BarButton(Icons.Filled.StopCircle, str["end_live"] ?: "Akhiri", tint = Neon.Pink) { confirmStop = true }
                if (msgs.isNotEmpty()) Unit
            }
        }

        // saran sutradara AI: tombol konfirmasi
        val suggestion by LiveBus.directorSuggestion.collectAsState()
        suggestion?.let { (_, label) ->
            Column(
                Modifier.align(Alignment.TopCenter).padding(top = 90.dp, start = 16.dp, end = 16.dp)
                    .clip(RoundedCornerShape(18.dp)).background(Color(0xEE0B1022)).padding(12.dp)
                    .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
            ) {
                Text("Saran sutradara: $label", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeonButton("Pindah", Modifier.weight(1f), icon = Icons.Filled.Check) { engine?.applyDirector() }
                    GhostButton("Abaikan", Modifier.weight(1f), Icons.Filled.Close) { engine?.dismissDirectorSuggestion() }
                }
            }
        }

        sheet?.let { name ->
            SheetPanel(when (name) {
                "tamu" -> str["guests"] ?: "Tamu"; "alat" -> str["tools"] ?: "Alat"; "bagikan" -> str["share"] ?: "Bagikan"
                "sempurnakan" -> str["enhance"] ?: "Sempurnakan"; else -> str["more"] ?: "Lainnya"
            }, onClose = { sheet = null }) {
                when (name) {
                    "tamu" -> GuestPanel(activity)
                    "alat" -> ToolsSheet(activity)
                    "bagikan" -> ShareSheet(activity)
                    "sempurnakan" -> EnhanceSheet(activity)
                    else -> MoreSheet(activity, openAccount = { sheet = null; openAccount(it) }, openSettings = { sheet = null; openSettings(it) })
                }
            }
        }

        // kunci sentuhan: semua sentuhan diabaikan, buka dengan tekan lama
        if (locked) Box(
            Modifier.fillMaxSize().background(Color(0x33000000))
                .combinedClickable(onClick = {}, onLongClick = { locked = false }, onLongClickLabel = "Buka kunci sentuhan")
                .semantics { contentDescription = "Layar dikunci. Tekan lama untuk membuka kunci."; onLongClick("Buka kunci") { locked = false; true } },
            contentAlignment = Alignment.Center,
        ) {
            Text("🔒 Layar dikunci\nTekan lama untuk membuka", color = Color.White, style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xAA000000)).padding(20.dp))
        }
    }

    if (confirmStop) AlertDialog(
        onDismissRequest = { confirmStop = false },
        title = { Text("Akhiri live?") },
        text = { Text(if (st.standby) "Kamu belum mulai tersiar. Layar live akan ditutup tanpa siaran." else "Siaran ke semua platform akan dihentikan, lalu rekaman dipotong otomatis.") },
        confirmButton = { TextButton(onClick = { confirmStop = false; activity.stopLive() }) { Text("Ya, akhiri") } },
        dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Batal") } },
    )
}

@Composable
private fun QuickButton(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(52.dp).clip(CircleShape).background(if (active) Neon.Pink else Color(0x99000000))
            .border(1.dp, Color(0x55FFFFFF), CircleShape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(26.dp)) }
}

@Composable
private fun BarButton(icon: ImageVector, label: String, tint: Color = Color.White, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label }.padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(26.dp))
        Text(label, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** Panel bawah (seperti lembar menu TikTok), bisa digulir. */
@Composable
private fun SheetPanel(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable(onClickLabel = "Tutup $title", onClick = onClose)) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.78f)
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(Neon.Deep)
                .clickable(enabled = false) {}
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).semantics { heading() })
                GhostButton("Tutup", icon = Icons.Filled.Close, onClick = onClose)
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                content()
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

// =========================================================================== Alat
@Composable
private fun ToolsSheet(activity: MainActivity) {
    val engine = LiveService.engine
    val brain = runCatching { engine?.brain }.getOrNull()
    val extras = runCatching { brain?.extras }.getOrNull()
    val s by Graph.settings.state.collectAsState()
    var showPoll by remember { mutableStateOf(false) }
    var prize by remember { mutableStateOf(s.giveaway.prize) }
    val stats by LiveBus.stats.collectAsState()

    if (stats.standby) {
        SectionTitle("Mulai siaran")
        val targets = buildList {
            if (s.enableYouTube) add(if (s.ytChannels.isEmpty()) "YouTube" else "YouTube 1")
            s.ytChannels.forEachIndexed { i, ch -> if (ch.enabled) add("YouTube ${i + 2}") }
            if (s.enableTikTok) add("TikTok")
            s.extraPlatforms.filter { it.enabled }.forEach { add(it.name) }
        }
        Text("Kamu masih SIAGA, belum tersiar ke mana pun. Satu tombol ini menyambungkan semua platform sekaligus" +
            (if (targets.isNotEmpty()) ": ${targets.joinToString(", ")}." else ". Belum ada platform yang dinyalakan."), color = Neon.Muted)
        NeonButton("Mulai live sekarang", Modifier.heightIn(min = 64.dp), brush = Neon.live, icon = Icons.Filled.PlayArrow) {
            if (engine?.goLive() == true) activity.message.value = "Menyambung ke semua platform…"
        }
    }

    if (s.features.saweria && Graph.secure.get(com.natan.streambynatan.data.SecureStore.SAWERIA_MEDIASHARE).isNotBlank() && engine != null) {
        SectionTitle("Mediashare Saweria")
        var mediaOn by remember { mutableStateOf(engine.stageHost.mediaShareOn) }
        GhostButton(if (mediaOn) "Matikan Mediashare (video kiriman penonton)" else "Nyalakan Mediashare (video kiriman penonton)") {
            if (mediaOn) engine.stageHost.removeMediaShare() else engine.stageHost.setMediaShare(Graph.secure.get(com.natan.streambynatan.data.SecureStore.SAWERIA_MEDIASHARE))
            mediaOn = engine.stageHost.mediaShareOn
            activity.message.value = if (mediaOn) "Mediashare menyala." else "Mediashare mati."
        }
        Text("Untuk melewati satu video saja, pakai tombol Skip di dasbor Saweria.", color = Neon.Muted)
    }

    SectionTitle("Berbagi layar")
    if (stats.screenSharing) {
        Text("Layar HP sedang tersiar. Semua yang tampil di layar ikut terlihat penonton.", color = Neon.Muted)
        GhostButton("Hentikan berbagi layar, kembali ke kamera", icon = Icons.Filled.StopScreenShare) { engine?.stopScreenShare() }
    } else {
        Text("Tampilkan layar HP ke penonton tanpa memutus live. Tutup notifikasi pribadi dulu.", color = Neon.Muted)
        NeonButton("Bagikan layar", icon = Icons.Filled.ScreenShare) { activity.shareScreenDuringLive() }
    }
    GhostButton("Bagikan link live", icon = Icons.Filled.Share) { activity.shareLiveLink() }
    val ytChatState = LiveBus.stats.collectAsState().value.youtubeChat
    val ttChatState = LiveBus.stats.collectAsState().value.tiktokChat
    if (s.enableTikTok) Text("Pembaca komentar TikTok: $ttChatState", color = Neon.Muted)
    GhostButton(if (ytChatState.contains("Kuota")) "Kuota YouTube habis: buka chat YouTube (tanpa kuota)" else "Buka chat YouTube (halaman web, tanpa kuota)", icon = Icons.Filled.Forum) { activity.ytWebChat.value = true }
    ReviewScreenLiveTools(activity, engine)
    BrollLiveTools(engine)

    SectionTitle("Kamera")
    val names = remember { engine?.cameraNames().orEmpty() }
    var camNow by remember { mutableStateOf(engine?.currentCamera.orEmpty()) }
    ChoiceRow("Kamera aktif", names.map { it to it }, names.firstOrNull { camNow.isNotBlank() && it.contains(camNow) }.orEmpty()) { n ->
        if (engine?.switchTo(n) != true) activity.message.value = "Kamera $n tidak tersedia." else camNow = engine?.currentCamera.orEmpty()
    }
    GhostButton("Tambah kamera dari HP lain", icon = Icons.Filled.AddAPhoto) {
        val gm = Graph.guests
        if (!gm.started && !gm.start(s.guest)) { activity.message.value = "Firebase belum diatur."; return@GhostButton }
        shareText(activity, "Jadikan HP ini kamera tambahan live saya: ${gm.link(s.guest, "camera")}", "Tambah kamera")
    }
    Text("Perintah suara tetap bisa dipakai, misalnya: pindah ke kamera belakang.", color = Neon.Muted)

    AudienceLiveTools(activity, engine)
    ShowcaseLiveTools(activity, engine)

    SectionTitle("Pertanyaan (${brain?.questions?.size ?: 0})")
    brain?.currentQuestion?.let { q -> Text("Sedang dijawab: ${q.name}: ${q.text}") }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile("Berikutnya", Icons.Filled.SkipNext, Modifier.weight(1f)) { brain?.nextQuestion() }
        ActionTile("Ulangi", Icons.Filled.Replay, Modifier.weight(1f)) { brain?.repeatQuestion() }
        ActionTile(if (brain?.holding == true) "Lanjut" else "Tahan", Icons.Filled.PauseCircle, Modifier.weight(1f)) { brain?.toggleHold() }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile("Lewati", Icons.Filled.FastForward, Modifier.weight(1f)) { brain?.skipQuestion() }
        ActionTile("Selesai menjawab", Icons.Filled.Check, Modifier.weight(1f)) { brain?.finishQuestion() }
    }

    SectionTitle("Giveaway")
    Field("Hadiah (opsional)", prize) { prize = it }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GhostButton("Mulai giveaway", Modifier.weight(1f), Icons.Filled.Redeem) { extras?.startGiveaway(prize) }
        GhostButton("Undi sekarang", Modifier.weight(1f), Icons.Filled.Casino) { extras?.drawWinner() }
    }
    extras?.giveaway?.let { Text("Peserta: ${it.entrants.size} · kata kunci ${it.keyword}", color = Neon.Muted) }

    SectionTitle("Kuis & polling")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GhostButton("Kuis berikutnya", Modifier.weight(1f), Icons.Filled.Quiz) { extras?.nextQuiz() }
        GhostButton("Papan skor", Modifier.weight(1f), Icons.Filled.Leaderboard) { extras?.showQuizScores() }
    }
    GhostButton("Polling", icon = Icons.Filled.Poll) { showPoll = true }

    SectionTitle("Lagu permintaan (${extras?.songQueue?.size ?: 0})")
    extras?.songQueue?.take(5)?.forEachIndexed { i, r -> Text("${i + 1}. ${r.song} · dari ${r.name}") }
    GhostButton("Lagu berikutnya", icon = Icons.Filled.QueueMusic) { extras?.nextSong() }

    SectionTitle("Susunan acara")
    val ri = extras?.rundownIndex ?: -1
    Text(if (ri in s.rundown.indices) "Sekarang: ${s.rundown[ri].title}" else if (s.rundown.isEmpty()) "Belum diisi (Pengaturan, Alat live)" else "Belum dimulai", color = Neon.Muted)
    GhostButton("Acara berikutnya", icon = Icons.Filled.Schedule) { extras?.nextRundown() }

    SectionTitle("Lainnya")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile("QR Saweria", Icons.Filled.QrCode2, Modifier.weight(1f)) { brain?.showQr(true) }
        ActionTile("Pendukung teratas", Icons.Filled.EmojiEvents, Modifier.weight(1f)) { brain?.topSupporters() }
        ActionTile("Info donasi", Icons.Filled.Savings, Modifier.weight(1f)) { brain?.showOffering(true) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile("Ringkasan komentar", Icons.Filled.Summarize, Modifier.weight(1f)) { brain?.missedSummary() }
        ActionTile("Tampilkan jawaban", Icons.Filled.QuestionAnswer, Modifier.weight(1f)) { brain?.showFaqAnswer() }
        ActionTile("Tutup tampilan", Icons.Filled.HideImage, Modifier.weight(1f)) { brain?.hideOverlays() }
    }
    SwitchRow("Pengumuman otomatis", s.features.announcements, "Pesan diulang otomatis setiap beberapa menit") { v -> Graph.settings.update { it.copy(features = it.features.copy(announcements = v)) } }
    SwitchRow("Target live", s.features.targets, "Target like ${s.targets.likes}, koin ${s.targets.coins}, penonton ${s.targets.viewers}") { v -> Graph.settings.update { it.copy(features = it.features.copy(targets = v)) } }
    if (showPoll) PollDialog({ q, opts -> brain?.startPoll(q, opts) }) { showPoll = false }
}

// =========================================================================== Bagikan
@Composable
private fun ShareSheet(activity: MainActivity) {
    val brain = runCatching { LiveService.engine?.brain }.getOrNull()
    val p by Graph.social.profile.collectAsState()
    val links = remember { brain?.liveLinks().orEmpty() + if (p.username.isNotBlank()) mapOf("profil" to p.shareUrl) else emptyMap() }
    val text = remember(links) {
        "Saya sedang live sekarang, yuk gabung!\n" + links.entries.joinToString("\n") { (k, v) -> "${k.replaceFirstChar { it.uppercase() }}: $v" }
    }
    if (links.isEmpty()) Text("Isi ID video YouTube atau username TikTok supaya link live bisa dibagikan.", color = Neon.Muted)
    links.forEach { (k, v) -> Text("${k.replaceFirstChar { it.uppercase() }}: $v", color = Neon.Cyan) }
    GhostButton("Salin link", icon = Icons.Filled.ContentCopy) {
        activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("link live", text))
        activity.message.value = "Link disalin."
    }
    val apps = listOf(
        "WhatsApp" to "com.whatsapp", "WhatsApp Bisnis" to "com.whatsapp.w4b", "Telegram" to "org.telegram.messenger",
        "Facebook" to "com.facebook.katana", "Messenger" to "com.facebook.orca", "Instagram" to "com.instagram.android",
        "X (Twitter)" to "com.twitter.android", "Threads" to "com.instagram.barcelona", "TikTok" to "com.zhiliaoapp.musically",
        "LINE" to "jp.naver.line.android", "Discord" to "com.discord", "Gmail" to "com.google.android.gm",
    )
    apps.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { (label, pkg) ->
                GhostButton(label, Modifier.weight(1f), Icons.Filled.Send) {
                    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).setPackage(pkg)
                    runCatching { activity.startActivity(i) }.onFailure { activity.message.value = "$label belum terpasang." }
                }
            }
        }
    }
    GhostButton("SMS", icon = Icons.Filled.Sms) {
        runCatching { activity.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).putExtra("sms_body", text)) }
    }
    NeonButton("Aplikasi lain…", icon = Icons.Filled.Share) { shareText(activity, text, "Bagikan link live") }
}

// =========================================================================== Sempurnakan
/** Tab terakhir yang dibuka di Sempurnakan (diingat selama aplikasi terbuka). */
private var enhanceTab by mutableStateOf("")

/** Gambar kecil pratinjau untuk kotak pilihan latar & filter (dibuat sekali, di latar belakang). */
private object EnhanceThumbs {
    val bg = androidx.compose.runtime.mutableStateMapOf<String, androidx.compose.ui.graphics.ImageBitmap>()
    var sample by mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    private var started = false
    suspend fun load() {
        if (started) return
        started = true
        val first = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching { BackgroundPresets.render("pantai", 96, 150).asImageBitmap() }.getOrNull()
        }
        sample = first
        BackgroundPresets.all.forEach { p ->
            val img = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                runCatching { BackgroundPresets.render(p.id, 96, 150).asImageBitmap() }.getOrNull()
            }
            if (img != null) bg[p.id] = img
        }
    }
}

/** Kotak pilihan bergambar seperti di TikTok. TalkBack membaca nama dan apakah sedang dipilih. */
@Composable
private fun PickTile(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    image: androidx.compose.ui.graphics.ImageBitmap? = null,
    colorFilter: androidx.compose.ui.graphics.ColorFilter? = null,
    icon: ImageVector? = null,
    announce: String? = null,
    onClick: () -> Unit,
) {
    val view = androidx.compose.ui.platform.LocalView.current
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.RadioButton, onClickLabel = "pilih $label") {
                onClick()
                announce?.let { a -> view.postDelayed({ view.announceForAccessibility(a) }, 300) }
            }
            .semantics(mergeDescendants = true) {
                contentDescription = label
                this.selected = selected
                stateDescription = if (selected) "dipilih" else ""
            }
            .padding(3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.8f)
                .clip(RoundedCornerShape(14.dp))
                .background(Neon.Glass)
                .border(if (selected) 3.dp else 1.dp, if (selected) Neon.Pink else Neon.Line, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (image != null) androidx.compose.foundation.Image(image, null, Modifier.fillMaxSize(),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop, colorFilter = colorFilter)
            else if (icon != null) Icon(icon, null, tint = if (selected) Neon.Pink else Neon.Cyan, modifier = Modifier.size(30.dp))
            if (selected) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp).clip(CircleShape).background(Neon.Pink), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (selected) Neon.Pink else Neon.Text, maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Susunan kotak pilihan, 4 per baris. */
@Composable
private fun <T> TileGrid(items: List<T>, columns: Int = 4, tile: @Composable (T, Modifier) -> Unit) {
    items.chunked(columns).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            row.forEach { tile(it, Modifier.weight(1f)) }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** Kotak kategori Sempurnakan (ikon besar + nama). */
@Composable
private fun CategoryTile(label: String, icon: ImageVector, position: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Neon.Glass)
            .border(1.dp, Neon.Line, RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClickLabel = "buka $label", onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "$label, $position" }
            .heightIn(min = 96.dp)
            .padding(vertical = 14.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(Neon.brand), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = Neon.Text, maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun EnhanceSheet(activity: MainActivity) {
    val s by Graph.settings.state.collectAsState()
    val engine = LiveService.engine
    val extras = runCatching { engine?.brain?.extras }.getOrNull()
    fun upd(block: (com.natan.streambynatan.data.AppSettings) -> com.natan.streambynatan.data.AppSettings) = Graph.settings.update(block)
    LaunchedEffect(Unit) { EnhanceThumbs.load() }
    // setiap kali Sempurnakan dibuka lagi, mulai dari kotak 9 kategori
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { enhanceTab = "" } }

    // ---------------- 9 kategori: 3 di atas, 3 di tengah, 3 di bawah. Ketuk untuk membuka semua pilihannya.
    val tabs = listOf(
        Triple("filter", "Filter", Icons.Filled.FilterVintage),
        Triple("kecantikan", "Kecantikan", Icons.Filled.Face),
        Triple("latar", "Latar", Icons.Filled.Wallpaper),
        Triple("overlay", "Overlay", Icons.Filled.Layers),
        Triple("tema", "Tema", Icons.Filled.Collections),
        Triple("teks", "Layar & teks", Icons.Filled.TextFields),
        Triple("efek", "Efek suara", Icons.Filled.Campaign),
        Triple("mic", "Mikrofon", Icons.Filled.GraphicEq),
        Triple("musik", "Musik", Icons.Filled.MusicNote),
    )
    if (enhanceTab.isEmpty() || tabs.none { it.first == enhanceTab }) {
        Text("Pilih kategori. Ada 9 kotak: 3 baris, masing-masing 3 kotak.", color = Neon.Muted)
        tabs.chunked(3).forEachIndexed { row, items ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items.forEachIndexed { col, (id, label, icon) ->
                    CategoryTile(label, icon, "baris ${row + 1}, kotak ${col + 1}", Modifier.weight(1f)) { enhanceTab = id }
                }
            }
        }
        return
    }
    val current = tabs.first { it.first == enhanceTab }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GhostButton("Kembali ke semua kategori", Modifier.weight(1f), Icons.Filled.ArrowBack) { enhanceTab = "" }
    }
    Text(current.second, style = MaterialTheme.typography.titleLarge, color = Neon.Text,
        modifier = Modifier.semantics { heading() })

    when (enhanceTab) {
        // ---------------- filter: kotak bergambar, langsung terpasang saat diketuk
        "filter" -> {
            Text("Ketuk filter untuk langsung memakainya.", color = Neon.Muted)
            TileGrid(Filters.presets) { p, m ->
                val cf = p.matrix?.let { androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(it.array)) }
                PickTile(p.label, s.filter.preset == p.id, m, image = EnhanceThumbs.sample, colorFilter = cf, icon = Icons.Filled.FilterVintage,
                    announce = "Filter ${p.label} dipilih") {
                    upd { it.copy(filter = it.filter.copy(preset = p.id)) }; engine?.applyFilters()
                }
            }
        }
        // ---------------- kecantikan & penyesuaian
        "kecantikan" -> {
            SwitchRow("Kulit halus", s.filter.smoothSkin) { v -> upd { it.copy(filter = it.filter.copy(smoothSkin = v)) }; engine?.applyFilters() }
            SliderRow("Kecerahan", s.filter.brightness, 0.5f..1.6f) { v -> upd { it.copy(filter = it.filter.copy(brightness = v)) }; engine?.applyFilters() }
            SliderRow("Kontras", s.filter.contrast, 0.5f..1.8f) { v -> upd { it.copy(filter = it.filter.copy(contrast = v)) }; engine?.applyFilters() }
            SliderRow("Kepekatan warna", s.filter.saturation, 0f..2f) { v -> upd { it.copy(filter = it.filter.copy(saturation = v)) }; engine?.applyFilters() }
            GhostButton("Kembalikan ke awal", icon = Icons.Filled.Undo) {
                upd { it.copy(filter = it.filter.copy(brightness = 1f, contrast = 1f, saturation = 1f, smoothSkin = false)) }; engine?.applyFilters()
            }
        }
        // ---------------- latar belakang: kotak bergambar
        "latar" -> {
            val bgSelected = when {
                !s.features.backgroundReplace || !s.background.active -> "none"
                s.background.type == "preset" -> "preset:" + s.background.preset
                else -> s.background.type
            }
            fun applyBg() {
                if (engine != null && !engine.updateBackground())
                    activity.message.value = "Latar baru dipakai mulai live berikutnya. Live ini dimulai tanpa fitur ganti latar."
            }
            Text("Hanya untuk sumber Kamera HP. Tubuhmu tetap terlihat, latarnya yang diganti.", color = Neon.Muted)
            val special = listOf(
                Triple("none", "Asli", Icons.Filled.Person), Triple("blur", "Buram", Icons.Filled.BlurOn),
                Triple("image", "Gambar galeri", Icons.Filled.AddPhotoAlternate), Triple("video", "Video galeri", Icons.Filled.VideoLibrary),
            )
            TileGrid(special) { (id, label, icon), m ->
                PickTile(label, bgSelected == id, m, icon = icon, announce = if (id == "image" || id == "video") null else "Latar belakang $label dipilih") {
                    when (id) {
                        "none" -> { upd { it.copy(background = it.background.copy(active = false)) }; applyBg() }
                        "blur" -> { upd { it.copy(background = it.background.copy(type = "blur", active = true), features = it.features.copy(backgroundReplace = true)) }; applyBg() }
                        "image" -> activity.pick(arrayOf("image/*")) { u -> upd { it.copy(background = it.background.copy(type = "image", path = u.toString(), active = true), features = it.features.copy(backgroundReplace = true)) }; applyBg() }
                        "video" -> activity.pick(arrayOf("video/*")) { u -> upd { it.copy(background = it.background.copy(type = "video", path = u.toString(), active = true), features = it.features.copy(backgroundReplace = true)) }; applyBg() }
                    }
                }
            }
            SectionTitle("Latar bawaan")
            TileGrid(BackgroundPresets.all) { p, m ->
                PickTile(p.label, bgSelected == "preset:" + p.id, m, image = EnhanceThumbs.bg[p.id], icon = Icons.Filled.Wallpaper,
                    announce = "Latar belakang ${p.label} dipilih") {
                    upd { it.copy(background = it.background.copy(type = "preset", preset = p.id, active = true), features = it.features.copy(backgroundReplace = true)) }; applyBg()
                }
            }
        }
        // ---------------- overlay gambar & video
        "overlay" -> {
            GhostButton("Tampilkan gambar dari galeri sekali", icon = Icons.Filled.AddPhotoAlternate) { activity.pick(arrayOf("image/*")) { u -> extras?.showImageOnce(u) } }
            if (s.overlays.isNotEmpty()) SectionTitle("Overlay tersimpan (ketuk untuk tampilkan)")
            TileGrid(s.overlays, columns = 3) { o, m ->
                PickTile(o.name, false, m, icon = if (o.type == "video") Icons.Filled.Movie else Icons.Filled.Image) { extras?.showOverlay(o) }
            }
            s.overlays.forEach { o -> GhostButton("Hapus ${o.name}", icon = Icons.Filled.Delete) { upd { it.copy(overlays = it.overlays.filterNot { x -> x.id == o.id }) } } }
            SectionTitle("Tambah overlay baru")
            var ovSize by remember { mutableStateOf("medium") }
            var ovPos by remember { mutableStateOf("top_right") }
            ChipRow("Ukuran", listOf("small" to "Kecil", "medium" to "Sedang", "full" to "Penuh"), ovSize) { ovSize = it }
            ChipRow("Posisi", listOf("top_left" to "Kiri atas", "top_right" to "Kanan atas", "center" to "Tengah", "bottom_left" to "Kiri bawah", "bottom_right" to "Kanan bawah"), ovPos) { ovPos = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Tambah gambar", Modifier.weight(1f), Icons.Filled.AddPhotoAlternate) {
                    activity.pick(arrayOf("image/*")) { u -> upd { it.copy(overlays = it.overlays + OverlayMedia(UUID.randomUUID().toString().take(6), "Gambar ${it.overlays.size + 1}", u.toString(), "image", ovSize, ovPos)) } }
                }
                GhostButton("Tambah video", Modifier.weight(1f), Icons.Filled.VideoCall) {
                    activity.pick(arrayOf("video/*")) { u -> upd { it.copy(overlays = it.overlays + OverlayMedia(UUID.randomUUID().toString().take(6), "Video ${it.overlays.size + 1}", u.toString(), "video", ovSize, ovPos)) } }
                }
            }
        }
        // ---------------- tema
        "tema" -> {
            SwitchRow("Tema otomatis lewat suara", s.features.themes, "Ucapkan kalimat apa saja yang ada kata ${s.themeTrigger}") { v -> upd { it.copy(features = it.features.copy(themes = v)) } }
            TileGrid(s.themes, columns = 3) { t, m -> PickTile(t.title, false, m, icon = Icons.Filled.Wallpaper) { extras?.showTheme(t) } }
            s.themes.forEach { t -> GhostButton("Hapus tema ${t.title}", icon = Icons.Filled.Delete) { upd { it.copy(themes = it.themes.filterNot { x -> x.id == t.id }) } } }
            var themeTitle by remember { mutableStateOf("") }
            Field("Judul tema baru (misal: persahabatan)", themeTitle) { themeTitle = it }
            GhostButton("Pilih gambar tema dari galeri", icon = Icons.Filled.AddPhotoAlternate) {
                if (themeTitle.isBlank()) { activity.message.value = "Isi judul tema dulu."; return@GhostButton }
                val title = themeTitle
                activity.pick(arrayOf("image/*")) { u -> upd { it.copy(themes = it.themes + ThemeImage(UUID.randomUUID().toString().take(6), title, u.toString()), features = it.features.copy(themes = true)) } }
                themeTitle = ""
            }
        }
        // ---------------- teks layar
        "teks" -> {
            SwitchRow("Tampilkan teks layar", s.screenText.enabled) { v -> upd { it.copy(screenText = it.screenText.copy(enabled = v)) } }
            Field("Teks atau judul", s.screenText.text, singleLine = false, minLines = 2) { v -> upd { it.copy(screenText = it.screenText.copy(text = v, enabled = v.isNotBlank() || it.screenText.enabled)) } }
            ChipRow("Posisi teks", listOf("top" to "Atas", "center" to "Tengah", "bottom" to "Bawah"), s.screenText.position) { v -> upd { it.copy(screenText = it.screenText.copy(position = v)) } }
            SliderRow("Ukuran teks", s.screenText.size, 0.5f..2.5f) { v -> upd { it.copy(screenText = it.screenText.copy(size = v)) } }
            ColorRow("Warna teks", s.screenText.color) { v -> upd { it.copy(screenText = it.screenText.copy(color = v)) } }
            SwitchRow("Latar gelap di belakang teks", s.screenText.background) { v -> upd { it.copy(screenText = it.screenText.copy(background = v)) } }
            SectionTitle("Tampilan siaran")
            fun feat2(block: (com.natan.streambynatan.data.FeatureToggles) -> com.natan.streambynatan.data.FeatureToggles) {
                upd { it.copy(features = block(it.features)) }; runCatching { engine?.brain?.applyStageSettings() }
            }
            SwitchRow("Logo & nama Natara Studio Live", s.features.brandMark, "Kiri atas layar, terlihat penonton. Kalau TikTok menyala, diletakkan di bawah profil TikTok.") { v -> feat2 { it.copy(brandMark = v) } }
            SwitchRow("Jam & tanggal", s.features.clock, "Kanan atas layar siaran") { v -> feat2 { it.copy(clock = v) } }
            SwitchRow("Kartu komentar", s.features.commentCard, "Ucapkan: tampilkan komentar terakhir, tampilkan komentar dari (nama), atau tutup komentar") { v -> feat2 { it.copy(commentCard = v) } }
            SwitchRow("Donasi Saweria otomatis tampil", s.features.donationCard, "Kartu muncul, bunyi notifikasi terdengar penonton, lalu dibacakan TTS") { v -> feat2 { it.copy(donationCard = v) } }
            SwitchRow("Layar Segera Dimulai", s.features.startingSoon, "Hitung mundur ${s.startingSoon.minutes} menit saat siaran mulai, lalu otomatis pindah ke kamera") { v -> feat2 { it.copy(startingSoon = v) } }
            val brain = runCatching { engine?.brain }.getOrNull()
            if (brain != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Tampilkan komentar terakhir", Modifier.weight(1f), Icons.Filled.Comment) { brain.showLastComment() }
                GhostButton("Tutup komentar", Modifier.weight(1f), Icons.Filled.Close) { brain.hideCommentCard() }
            }
            if (brain != null) GhostButton("Tampilkan Segera Dimulai sekarang", icon = Icons.Filled.Timer) { brain.startStartingSoon() }
        }
        // ---------------- efek suara
        "efek" -> {
            Text("Ketuk untuk memutar efek suara. Pilih kategori atau cari dengan nama.", color = Neon.Muted)
            val labels = Graph.sounds.effects.associate { it.id to it.label } + s.customSounds.associate { it.id to it.name }
            var sfxCat by remember { mutableStateOf("fav") }
            var sfxFind by remember { mutableStateOf("") }
            val cats = listOf("fav" to "Favorit & punyaku", "all" to "Semua (${Graph.sounds.effects.size})") + Graph.sounds.categories.map { c -> c to "$c (${Graph.sounds.effects.count { it.mood == c }})" }
            ChoiceRow("Kategori efek suara", cats, sfxCat) { sfxCat = it }
            Field("Cari efek suara", sfxFind) { sfxFind = it }
            val q = com.natan.streambynatan.features.TextTools.normalize(sfxFind)
            val ids = when {
                q.isNotBlank() -> (Graph.sounds.effects.filter { e -> com.natan.streambynatan.features.TextTools.normalize(e.label + " " + e.keywords + " " + e.mood).contains(q) }.map { it.id } +
                    s.customSounds.filter { com.natan.streambynatan.features.TextTools.normalize(it.name).contains(q) }.map { it.id })
                sfxCat == "fav" -> (s.floatingSfx + s.customSounds.map { it.id } + Graph.sounds.effects.take(24).map { it.id }).distinct()
                sfxCat == "all" -> Graph.sounds.effects.map { it.id }
                else -> Graph.sounds.effects.filter { it.mood == sfxCat }.map { it.id }
            }
            if (ids.isEmpty()) Text("Tidak ada efek suara yang cocok.", color = Neon.Muted)
            TileGrid(ids) { id, m -> PickTile(labels[id] ?: id, false, m, icon = Icons.Filled.Campaign) { Graph.sounds.play(id, s.giftSfx.volume, s.customSounds) } }
            BahanSection(activity, "sfx") { id -> Graph.sounds.play(id, s.giftSfx.volume, s.customSounds) }
            // ---- myinstants: tinggal pilih kategori lalu ketuk suaranya, langsung bunyi ke siaran
            val miCats by com.natan.streambynatan.features.Myinstants.categories.collectAsState()
            val miSounds by com.natan.streambynatan.features.Myinstants.sounds.collectAsState()
            val miStatus by com.natan.streambynatan.features.Myinstants.status.collectAsState()
            val miBusy by com.natan.streambynatan.features.Myinstants.busy.collectAsState()
            var miOpen by remember { mutableStateOf(false) }
            var miCat by remember { mutableStateOf(com.natan.streambynatan.features.Myinstants.sources[0].first) }
            val miScope = rememberCoroutineScope()
            SectionTitle("Efek suara myinstants")
            if (!miOpen) {
                Text("Ribuan suara meme dan reaksi dari myinstants. Dimuat lewat internet saat dibuka.", color = Neon.Muted)
                GhostButton("Buka efek suara myinstants", icon = Icons.Filled.Campaign) { miOpen = true; miScope.launch { com.natan.streambynatan.features.Myinstants.open() } }
            } else {
                if (miStatus.isNotBlank()) Text(miStatus, color = Neon.Muted, modifier = Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite })
                if (miCats.isNotEmpty()) ChoiceRow("Kategori myinstants", miCats, miCat) { c -> miCat = c; miScope.launch { com.natan.streambynatan.features.Myinstants.choose(c) } }
                TileGrid(miSounds) { snd, m -> PickTile(snd.title, false, m, icon = Icons.Filled.Campaign) { com.natan.streambynatan.features.Myinstants.play(activity, snd, s.giftSfx.volume) } }
                if (miSounds.isNotEmpty()) GhostButton(if (miBusy) "Memuat…" else "Muat suara lainnya", icon = Icons.Filled.ExpandMore) { if (!miBusy) miScope.launch { com.natan.streambynatan.features.Myinstants.more() } }
            }
        }
        // ---------------- mikrofon & pengubah suara
        "mic" -> {
            fun mic(block: (com.natan.streambynatan.data.MicFx) -> com.natan.streambynatan.data.MicFx) { upd { it.copy(micFx = block(it.micFx)) }; engine?.updateMicFx() }
            SwitchRow("Peredam bising AI (RNNoise)", s.micFx.aiNoiseSuppression) { v -> mic { it.copy(aiNoiseSuppression = v) } }
            SwitchRow("Peredam bising kuat", s.micFx.strongNoiseGate) { v -> mic { it.copy(strongNoiseGate = v) } }
            SwitchRow("Penyeimbang volume", s.micFx.volumeBalancer) { v -> mic { it.copy(volumeBalancer = v) } }
            SwitchRow("Gema ruangan", s.micFx.reverb) { v -> mic { it.copy(reverb = v) } }
            SectionTitle("Pengubah suara")
            val voices = listOf(
                Triple("none", "Asli", Icons.Filled.RecordVoiceOver), Triple("robot", "Robot", Icons.Filled.SmartToy),
                Triple("high", "Tinggi", Icons.Filled.ArrowUpward), Triple("chipmunk", "Cempreng", Icons.Filled.Pets),
                Triple("deep", "Berat", Icons.Filled.ArrowDownward), Triple("giant", "Raksasa", Icons.Filled.Landscape),
                Triple("echo", "Gema", Icons.Filled.SurroundSound), Triple("phone", "Telepon", Icons.Filled.Phone),
            )
            TileGrid(voices) { (id, label, icon), m ->
                PickTile(label, s.micFx.voiceChanger == id, m, icon = icon, announce = "Suara $label dipilih") { mic { it.copy(voiceChanger = id) } }
            }
            SectionTitle("Ubah jadi suara orang lain (formant)")
            Text("Nada dan warna suara diubah terpisah, jadi terdengar seperti orang lain. Perintah suara tetap mengenali suara aslimu.", color = Neon.Muted)
            val people = listOf(
                Triple("female", "Perempuan", Icons.Filled.Face), Triple("male", "Laki-laki", Icons.Filled.Person),
                Triple("child", "Anak-anak", Icons.Filled.ChildCare), Triple("grandpa", "Kakek", Icons.Filled.Elderly),
                Triple("grandma", "Nenek", Icons.Filled.Elderly), Triple("father", "Bapak", Icons.Filled.Man),
                Triple("mother", "Ibu", Icons.Filled.Woman), Triple("none", "Asli", Icons.Filled.RecordVoiceOver),
            )
            TileGrid(people) { (id, label, icon), m ->
                PickTile(label, s.micFx.voiceChanger == id, m, icon = icon, announce = "Suara $label dipilih") { mic { it.copy(voiceChanger = id) } }
            }
            SectionTitle("Suara studio satu tombol")
            val presets = listOf(
                Triple("alami", "Alami", Icons.Filled.Mic), Triple("radio", "Radio", Icons.Filled.Radio),
                Triple("podcast", "Podcast", Icons.Filled.Podcasts), Triple("panggung", "Panggung", Icons.Filled.TheaterComedy),
            )
            TileGrid(presets) { (id, label, icon), m ->
                PickTile(label, s.micFx.studioPreset == id, m, icon = icon, announce = "Suara $label dipilih") { mic { it.copy(studioPreset = id) } }
            }
            Text("Radio: penuh dan hangat seperti penyiar. Podcast: jelas dan rapat. Panggung: lantang dengan gema tipis. Alami: tanpa olahan.", color = Neon.Muted)
            SectionTitle("Dengar suara siaran")
            SwitchRow("Dengar suara siaran lengkap di headset", s.micFx.monitorSelf,
                "Kamu mendengar persis yang didengar penonton, termasuk suaramu sendiri, musik, efek, dan TTS. Pakai headset supaya tidak berdengung.") { v -> mic { it.copy(monitorSelf = v) } }
            SectionTitle("Pengatur volume")
            VolumeMixer()
        }
        // ---------------- musik latar
        else -> {
            val playing = Graph.sounds.musicPlaying
            NeonButton(if (playing) "Hentikan musik" else "Putar musik", icon = if (playing) Icons.Filled.Stop else Icons.Filled.MusicNote) {
                if (Graph.sounds.musicPlaying) Graph.sounds.stopMusic() else Graph.sounds.startMusic(s.music.trackId, s.music.customPath, s.music.loop)
            }
            SliderRow("Volume musik", s.music.volume, 0f..1f, { "${(it * 100).toInt()}%" }) { v -> upd { it.copy(music = it.music.copy(volume = v)) }; Graph.mixer.musicGain = v }
            GhostButton(if (s.music.customPath.isNotBlank()) "Lagu dari galeri: ${s.music.customName.ifBlank { "dipilih" }}" else "Impor audio dari galeri", icon = Icons.Filled.LibraryMusic) {
                activity.pick(arrayOf("audio/*", "video/*")) { u ->
                    val name = runCatching { activity.contentResolver.query(u, null, null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(android.provider.OpenableColumns.DISPLAY_NAME)) else null } }.getOrNull().orEmpty()
                    upd { it.copy(music = it.music.copy(customPath = u.toString(), customName = name)) }
                    if (Graph.sounds.musicPlaying) Graph.sounds.startMusic("", u.toString(), s.music.loop)
                }
            }
            SectionTitle("Musik bawaan")
            TileGrid(Graph.sounds.musicTracks, columns = 3) { t, m ->
                PickTile(t.label, s.music.customPath.isBlank() && s.music.trackId == t.id, m, icon = Icons.Filled.MusicNote, announce = "Musik ${t.label} dipilih") {
                    upd { it.copy(music = it.music.copy(trackId = t.id, customPath = "")) }
                    if (Graph.sounds.musicPlaying) Graph.sounds.startMusic(t.id, "", s.music.loop)
                }
            }
            BahanSection(activity, "music", selected = if (s.music.customPath.isBlank()) s.music.trackId else "") { id ->
                upd { it.copy(music = it.music.copy(trackId = id, customPath = "")) }
                Graph.sounds.startMusic(id, "", s.music.loop)
            }
        }
    }
}

/**
 * Bahan unduhan (efek suara / musik tambahan): ketuk untuk mengunduh, ketuk lagi untuk memakai.
 * Tersimpan hanya di aplikasi (tidak masuk galeri) dan bisa dihapus semua sekaligus.
 */
@Composable
private fun BahanSection(activity: MainActivity, kind: String, selected: String = "", onUse: (String) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val items by com.natan.streambynatan.features.Bahan.items.collectAsState()
    val have by com.natan.streambynatan.features.Bahan.downloaded.collectAsState()
    val busy by com.natan.streambynatan.features.Bahan.busy.collectAsState()
    val status by com.natan.streambynatan.features.Bahan.status.collectAsState()
    LaunchedEffect(Unit) { com.natan.streambynatan.features.Bahan.load(ctx) }
    val list = items.filter { it.kind == kind }
    SectionTitle(if (kind == "music") "Musik tambahan (unduh)" else "Efek suara tambahan (unduh)")
    Text("Ketuk untuk mengunduh, lalu ketuk lagi untuk memakai. Disimpan di aplikasi saja, tidak masuk galeri.", color = Neon.Muted)
    if (status.isNotBlank()) Text(status, color = Neon.Amber)
    if (list.isEmpty() && status.isBlank()) Text("Memuat daftar…", color = Neon.Muted)
    TileGrid(list, columns = if (kind == "music") 2 else 3) { b, m ->
        val got = b.id in have
        val loading = b.id in busy
        val label = when { loading -> "Mengunduh ${b.label}…"; got -> b.label; else -> "Unduh ${b.label} (${b.sizeText})" }
        PickTile(label, got && b.id == selected, m, icon = if (got) (if (kind == "music") Icons.Filled.MusicNote else Icons.Filled.Campaign) else Icons.Filled.Download) {
            if (loading) return@PickTile
            if (got) onUse(b.id)
            else scope.launch {
                val ok = com.natan.streambynatan.features.Bahan.download(ctx, b)
                activity.message.value = if (ok) "${b.label} sudah diunduh. Ketuk lagi untuk memakai." else "Gagal mengunduh ${b.label}. Periksa internet lalu coba lagi."
            }
        }
    }
    if (have.any { id -> list.any { it.id == id } }) GhostButton("Hapus bahan yang diunduh", icon = Icons.Filled.Delete) {
        if (kind == "music" && have.contains(selected)) Graph.sounds.stopMusic()
        val freed = com.natan.streambynatan.features.Bahan.deleteAll(ctx)
        activity.message.value = "Bahan unduhan dihapus (${freed / 1000} KB dibebaskan)."
    }
}

/** Pilihan singkat berupa tombol berjajar (tanpa jendela tambahan). */
@Composable
private fun ChipRow(label: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = Neon.Muted)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (id, name) ->
            val on = id == selected
            Text(name, color = Color.White, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Neon.Pink else Neon.Glass)
                    .border(1.dp, if (on) Neon.Pink else Neon.Line, RoundedCornerShape(50))
                    .clickable(role = Role.RadioButton) { onSelect(id) }
                    .semantics { contentDescription = "$label $name"; this.selected = on }
                    .heightIn(min = 44.dp).padding(horizontal = 14.dp, vertical = 12.dp))
        }
    }
}

// =========================================================================== Lainnya
@Composable
private fun MoreSheet(activity: MainActivity, openAccount: (String) -> Unit, openSettings: (String?) -> Unit) {
    val s by Graph.settings.state.collectAsState()
    val engine = LiveService.engine
    fun feat(block: (com.natan.streambynatan.data.FeatureToggles) -> com.natan.streambynatan.data.FeatureToggles) = Graph.settings.update { it.copy(features = block(it.features)) }

    SectionTitle("Live")
    SwitchRow("Kunci sentuhan", s.features.touchLock, "Tombol gembok di layar live") { v -> feat { it.copy(touchLock = v) } }
    SwitchRow("Tombol jeda layar", s.features.pauseButton) { v -> feat { it.copy(pauseButton = v) } }
    SwitchRow("Rekam siaran ke HP", s.video.recordWhileLive, "Bawaan menyala, matikan kalau memori hampir penuh (berlaku live berikutnya)") { v -> Graph.settings.update { it.copy(video = it.video.copy(recordWhileLive = v)) } }
    ChoiceRow("Kualitas video (berlaku live berikutnya)", listOf("480" to "480p", "720" to "720p", "1080" to "1080p", "auto" to "Otomatis"), s.quality) { q -> Graph.settings.update { it.copy(quality = q) } }
    SwitchRow("Jangan Ganggu otomatis", s.features.doNotDisturb) { v -> feat { it.copy(doNotDisturb = v) } }
    SwitchRow("Layar tetap menyala", s.features.keepScreenOn) { v -> feat { it.copy(keepScreenOn = v) } }
    SwitchRow("Subtitle otomatis", s.features.subtitles) { v -> feat { it.copy(subtitles = v) } }
    SwitchRow("Perintah suara", s.features.voiceCommands) { v -> feat { it.copy(voiceCommands = v) } }
    SwitchRow("Papan nama", s.features.nameplate, "Nama dan keterangan tampil di siaran") { v -> feat { it.copy(nameplate = v) } }

    if (s.enableYouTube) {
        SectionTitle("YouTube")
        GhostButton("Cek monetisasi di YouTube Studio" + if (s.ytChannels.isNotEmpty()) " (YouTube 1)" else "", icon = Icons.Filled.MonetizationOn) { openMonetizationCheck(activity) }
    }
    s.ytChannels.filter { it.enabled }.forEachIndexed { i, ch ->
        if (i == 0 && !s.enableYouTube) SectionTitle("YouTube")
        GhostButton("Cek monetisasi: ${ch.title.ifBlank { "kanal tambahan" }}", icon = Icons.Filled.MonetizationOn) { openMonetizationCheck(activity, ch.videoId) }
    }
    val adTargets = buildList {
        if (s.enableYouTube && s.youtubeVideoId.isNotBlank()) add(null to s.youtubeVideoId)
        s.ytChannels.filter { it.enabled && it.account.isNotBlank() && it.videoId.isNotBlank() }.forEach { add(it.account to it.videoId) }
    }
    if (adTargets.isNotEmpty()) {
        val scope = rememberCoroutineScope()
        GhostButton("Jeda iklan sekarang (kanal dimonetisasi)", icon = Icons.Filled.SmartDisplay) {
            scope.launch {
                var ok = 0; var fail = ""
                for ((acc, vid) in adTargets) runCatching { Graph.ytApi.forAccount(acc).insertAdBreak(vid, 30) }
                    .onSuccess { ok++ }.onFailure { fail = it.message?.take(100).orEmpty() }
                activity.message.value = if (ok > 0) "Jeda iklan 30 detik dikirim ke $ok kanal YouTube." + (if (fail.isNotBlank()) " Sebagian gagal: $fail" else "")
                    else "Jeda iklan gagal: $fail"
            }
        }
    }
    if (engine?.frameMode == true) {
        SectionTitle("Bingkai TikTok")
        var t by remember { mutableStateOf(s.layout.frameTitle.ifBlank { s.ytBroadcast.title }) }
        Field("Judul di atas video", t) { t = it.take(80) }
        GhostButton("Pakai judul ini") {
            Graph.settings.update { it.copy(layout = it.layout.copy(frameTitle = t)) }
            engine.setFrameTitle(t, Graph.settings.current.layout.frameShowTitle)
        }
    }

    SectionTitle("Musik latar")
    SwitchRow("Musik mengecil saat host bicara", s.features.musicDucking, "Musik tidak hilang, hanya mengecil, lalu kembali normal") { v -> feat { it.copy(musicDucking = v) }; engine?.updateMicFx() }
    SliderRow("Tingkat musik saat bicara", s.music.duckLevel, 0.05f..0.9f, { "${(it * 100).toInt()}%" }) { v -> Graph.settings.update { it.copy(music = it.music.copy(duckLevel = v)) }; engine?.updateMicFx() }

    SectionTitle("Pengaturan komentar")
    SwitchRow("Bacakan komentar (TTS)", s.features.readComments) { v -> feat { it.copy(readComments = v) } }
    SwitchRow("Filter kata kasar", s.features.profanityFilter) { v -> feat { it.copy(profanityFilter = v) } }
    SwitchRow("Terjemahkan komentar asing", s.features.translate) { v -> feat { it.copy(translate = v) } }
    SwitchRow("Tampilkan komentar di layar siaran", s.commentDisplay.onStream) { v -> Graph.settings.update { it.copy(commentDisplay = it.commentDisplay.copy(onStream = v)) } }
    SliderRow("Ukuran komentar di layarmu", s.commentDisplay.hostTextScale, 0.7f..2f) { v -> Graph.settings.update { it.copy(commentDisplay = it.commentDisplay.copy(hostTextScale = v)) } }
    SliderRow("Kecepatan TTS", s.tts.rate, 0.5f..2f) { v -> Graph.settings.update { it.copy(tts = it.tts.copy(rate = v)) }; Graph.tts.config = Graph.settings.current.tts }
    var showMute by remember { mutableStateOf(false) }
    GhostButton("Mute penonton", icon = Icons.Filled.VoiceOverOff) { showMute = true }
    if (showMute) {
        val brain = runCatching { engine?.brain }.getOrNull()
        val names = brain?.recentCommenters?.toList().orEmpty()
        if (names.isEmpty()) Text("Belum ada yang berkomentar.", color = Neon.Muted)
        names.forEach { n -> GhostButton("Mute $n") { brain?.muteViewer(n) } }
    }

    SectionTitle("Penanda & bantuan")
    SwitchRow("Getaran & suara penanda", s.features.cues) { v -> feat { it.copy(cues = v) } }
    SwitchRow("Peringatan baterai & suhu", s.features.batteryWarning) { v -> feat { it.copy(batteryWarning = v) } }
    SwitchRow("Pengingat minum & istirahat", s.features.drinkReminder, "Setiap ${s.drinkReminderMinutes} menit") { v -> feat { it.copy(drinkReminder = v) } }
    SwitchRow("Peringatan live sepi", s.features.quietWarning, "Kalau ${s.quietWarnMinutes} menit tidak ada komentar") { v -> feat { it.copy(quietWarning = v) } }
    SwitchRow("Mode pembaca layar (tunanetra)", s.a11y.voiceAids) { v -> Graph.settings.update { it.copy(a11y = it.a11y.copy(voiceAids = v, chosen = true)) } }

    SectionTitle("Platform tujuan")
    val st by LiveBus.stats.collectAsState()
    Text("YouTube: ${st.youtubeState} · TikTok: ${st.tiktokState}")
    s.extraTargets().filter { it.enabled }.forEach { p -> Text("${p.name}: ${st.extraStates[p.id] ?: "Mati"}") }

    SectionTitle("Lainnya")
    NavRow("Moderator", "Tambah moderator lewat username atau link", Icons.Filled.AdminPanelSettings) { openAccount("moderators") }
    NavRow("Getaran & suara per kejadian", "Atur pola getar, efek suara, dan peringatan suara", Icons.Filled.Vibration) { openSettings("cues") }
    NavRow("Pengaturan lengkap", "Semua pengaturan aplikasi", Icons.Filled.Settings) { openSettings(null) }
}


/** Pengatur volume tanpa geser: ketuk kategori, lalu pilih angka persen. TalkBack menyebut hasilnya. */
@Composable
fun VolumeMixer() {
    val s by Graph.settings.state.collectAsState()
    var open by remember { mutableStateOf<String?>(null) }
    val view = androidx.compose.ui.platform.LocalView.current
    com.natan.streambynatan.features.Volumes.cats.forEach { c ->
        val pct = com.natan.streambynatan.features.Volumes.percent(s, c.id)
        GhostButton("${c.label}: $pct%", icon = Icons.Filled.VolumeUp) { open = c.id }
    }
    Text("Bisa juga lewat suara, misalnya: musik 50 persen, kecilkan musik, keraskan tamu.", color = Neon.Muted)
    open?.let { id ->
        val cat = com.natan.streambynatan.features.Volumes.cats.first { it.id == id }
        val cur = com.natan.streambynatan.features.Volumes.percent(s, id)
        fun pick(v: Int) {
            com.natan.streambynatan.features.Volumes.set(id, v)
            view.postDelayed({ view.announceForAccessibility("${cat.label} ${v.coerceIn(0, cat.max)} persen") }, 300)
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { open = null },
            title = { Text("${cat.label}: $cur%") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("Kurangi 10%", Modifier.weight(1f), Icons.Filled.Remove) { pick(cur - 10) }
                        GhostButton("Tambah 10%", Modifier.weight(1f), Icons.Filled.Add) { pick(cur + 10) }
                    }
                    (0..cat.max step 10).toList().chunked(4).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { v ->
                                val on = v == cur
                                Text("$v%", color = Color.White, style = MaterialTheme.typography.labelLarge,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                        .background(if (on) Neon.Pink else Neon.Glass)
                                        .clickable(role = Role.RadioButton, onClickLabel = "pilih $v persen") { pick(v) }
                                        .semantics { contentDescription = "$v persen"; selected = on }
                                        .heightIn(min = 48.dp).padding(vertical = 12.dp))
                            }
                            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { open = null }) { Text("Selesai") } },
        )
    }
}


/** Daftar semua platform tujuan dengan centang, tombol Simpan dan Batal (ramah pembaca layar). */
@Composable
private fun PlatformPickerDialog(activity: MainActivity, onClose: () -> Unit) {
    val st = Graph.settings.current
    var yt by remember { mutableStateOf(st.enableYouTube) }
    var tt by remember { mutableStateOf(st.enableTikTok) }
    val ytCh = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>().apply { st.ytChannels.forEach { put(it.id, it.enabled) } } }
    val extra = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>().apply { st.extraPlatforms.forEach { put(it.id, it.enabled) } } }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Platform tujuan live") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Centang semua platform yang ikut live, lalu tekan Simpan.", color = Neon.Muted)
                val ytReady = Graph.secure.get(SecureStore.YOUTUBE_KEY).isNotBlank() || activity.youtubeConnected.value
                val ytName = if (st.ytChannels.isEmpty()) "YouTube" else "YouTube 1" + (if (st.ytMainTitle.isNotBlank()) ": ${st.ytMainTitle}" else "")
                SwitchRow(ytName, yt, if (ytReady) "" else "Belum ada stream key") { yt = it }
                st.ytChannels.forEachIndexed { i, ch ->
                    val ready = ch.account.isNotBlank() || Graph.secure.get("ytkey_" + ch.id).isNotBlank()
                    SwitchRow("YouTube ${i + 2}: " + ch.title.ifBlank { ch.account.ifBlank { "tambahan" } }, ytCh[ch.id] == true, if (ready) "" else "Belum ada stream key") { ytCh[ch.id] = it }
                }
                val ttReady = Graph.secure.get(SecureStore.TIKTOK_KEY).isNotBlank() && st.tiktokServer.isNotBlank()
                SwitchRow("TikTok", tt, if (ttReady) "" else "Belum ada stream key") { tt = it }
                st.extraPlatforms.forEach { p ->
                    val ready = Graph.secure.get("key_${p.id}").isNotBlank() && p.server.isNotBlank()
                    SwitchRow(p.name, extra[p.id] == true, if (ready) "" else "Belum diatur") { extra[p.id] = it }
                }
            }
        },
        confirmButton = { TextButton(onClick = {
            Graph.settings.update { s -> s.copy(
                enableYouTube = yt, enableTikTok = tt,
                ytChannels = s.ytChannels.map { it.copy(enabled = ytCh[it.id] ?: it.enabled) },
                extraPlatforms = s.extraPlatforms.map { it.copy(enabled = extra[it.id] ?: it.enabled) },
            ) }
            activity.message.value = "Platform tujuan disimpan."
            onClose()
        }) { Text("Simpan") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Batal") } },
    )
}
