package com.natan.streambynatan.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.guest.GuestClient
import com.natan.streambynatan.ui.theme.Neon
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

/**
 * Layar TAMU di dalam aplikasi (gratis, tanpa perlu akun).
 * Dibuka dari link undangan host atau dari kode undangan.
 */
@Composable
fun GuestJoinScreen(activity: MainActivity, invite: GuestInvite, onClose: () -> Unit) {
    val gc = Graph.guestClient
    val ui by gc.ui.collectAsState()
    val isCamera = invite.mode == "camera"
    fun hasPerms() = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        .all { ContextCompat.checkSelfPermission(activity, it) == PackageManager.PERMISSION_GRANTED }
    var perms by remember { mutableStateOf(hasPerms()) }
    var cameraReady by remember { mutableStateOf(false) }
    val prefs = remember { activity.getSharedPreferences("tamu", android.content.Context.MODE_PRIVATE) }
    // nama terakhir yang dipakai diingat, supaya tamu tidak perlu mengetik lagi
    var name by remember { mutableStateOf(prefs.getString(if (isCamera) "nama_kamera" else "nama", null) ?: Graph.firebase.displayName.orEmpty()) }
    var nameError by remember { mutableStateOf<String?>(null) }
    val askPerms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { perms = hasPerms() }

    LaunchedEffect(perms) {
        if (perms && !cameraReady) { runCatching { gc.startCamera(front = !isCamera) }; cameraReady = true }
    }

    var showYt by remember { mutableStateOf(false) }
    if (showYt) YouTubeBroadcastDialog(activity) { showYt = false }
    // panduan suara & getar untuk tamu tunanetra: setiap perubahan keadaan diumumkan
    val view = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(ui.phase) {
        val (msg, pattern) = when (ui.phase) {
            GuestClient.Phase.WAITING -> (if (isCamera) "Menyambung ke host." else "Kamu di ruang tunggu.") to longArrayOf(0, 60)
            GuestClient.Phase.CONNECTING -> "Host memasukkanmu. Menyambung." to longArrayOf(0, 60, 80, 60)
            GuestClient.Phase.ONSTAGE -> (if (isCamera) "Kamera tersambung." else "Kamu sudah tampil di siaran.") to longArrayOf(0, 200, 100, 200)
            GuestClient.Phase.KICKED -> "Kamu dikeluarkan dari siaran." to longArrayOf(0, 500)
            GuestClient.Phase.LEFT -> "Kamu sudah keluar." to longArrayOf(0, 300)
            GuestClient.Phase.ERROR -> "Sambungan gagal." to longArrayOf(0, 500, 150, 500)
            else -> "" to longArrayOf()
        }
        if (msg.isNotBlank()) {
            view.announceForAccessibility(msg)
            runCatching {
                val vib = activity.getSystemService(android.os.Vibrator::class.java)
                vib?.vibrate(android.os.VibrationEffect.createWaveform(pattern, -1))
            }
        }
    }
    // mikrofon dibisukan host / pesan baru: diumumkan & bergetar singkat
    LaunchedEffect(ui.micOn) {
        if (!ui.micOn && ui.phase == GuestClient.Phase.ONSTAGE && !isCamera) {
            view.announceForAccessibility("Mikrofonmu mati.")
            runCatching { activity.getSystemService(android.os.Vibrator::class.java)?.vibrate(android.os.VibrationEffect.createOneShot(120, 180)) }
        }
    }
    LaunchedEffect(ui.messages.size) {
        val last = ui.messages.lastOrNull() ?: return@LaunchedEffect
        if (last.first != "Kamu") {
            view.announceForAccessibility("Pesan dari ${last.first}: ${last.second}")
            runCatching { activity.getSystemService(android.os.Vibrator::class.java)?.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 40, 60, 40), -1)) }
        }
    }
    // peringatan headset untuk HP kamera tambahan diperbarui berkala
    LaunchedEffect(isCamera, ui.phase) {
        while (isCamera && (ui.phase == GuestClient.Phase.ONSTAGE || ui.phase == GuestClient.Phase.WAITING)) {
            val wasOk = !ui.noHeadset
            if (gc.refreshHeadset() && wasOk) {
                view.announceForAccessibility("Headset terlepas. Suara pembaca layar bisa tertangkap mikrofon host.")
                runCatching { activity.getSystemService(android.os.Vibrator::class.java)?.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 300, 150, 300, 150, 300), -1)) }
            }
            kotlinx.coroutines.delay(2000)
        }
    }

    val active = ui.phase == GuestClient.Phase.WAITING || ui.phase == GuestClient.Phase.CONNECTING || ui.phase == GuestClient.Phase.ONSTAGE
    fun close() { gc.reset(); onClose() }

    // Moderator yang ikut tampil sebagai tamu: panel moderator bisa dibuka tanpa keluar dari siaran
    var modHost by remember { mutableStateOf<String?>(null) }
    var showMod by remember { mutableStateOf(false) }
    LaunchedEffect(invite.room) {
        if (!isCamera && Graph.firebase.uid != null) modHost = runCatching { Graph.social.hostsIModerate().firstOrNull { it.room == invite.room }?.uid }.getOrNull()
    }
    if (showMod && modHost != null) {
        BackHandler { showMod = false }
        Column(Modifier.fillMaxSize()) {
            GlassCard(Modifier.padding(horizontal = 16.dp)) {
                Text(if (ui.phase == GuestClient.Phase.ONSTAGE) "Kamu tetap tampil di siaran. Mikrofon ${if (ui.micOn) "menyala" else "mati"}." else ui.status, color = Neon.Cyan)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("Kembali ke layar tamu", Modifier.weight(1f), Icons.Filled.ArrowBack) { showMod = false }
                    GhostButton(if (ui.micOn) "Matikan mikrofonku" else "Nyalakan mikrofonku", Modifier.weight(1f), if (ui.micOn) Icons.Filled.MicOff else Icons.Filled.Mic) { gc.setMic(!ui.micOn) }
                }
            }
            Box(Modifier.weight(1f)) { ModeratorPanel(activity, modHost!!) { showMod = false } }
        }
        return
    }

    BackHandler { if (active) gc.leave() else close() }

    ScreenColumn {
        Spacer(Modifier.height(16.dp))
        Text("NATARA STUDIO LIVE · TAMU", style = MaterialTheme.typography.labelMedium, color = Neon.Cyan)
        ScreenTitle(
            if (isCamera) "Jadi kamera tambahan" else "Gabung sebagai tamu live",
            if (isCamera) "HP ini akan menjadi kamera tambahan untuk siaran host." else "Gratis. Kamera, mikrofon, dan berbagi layar dari HP-mu.",
        )

        if (!perms) {
            GlassCard {
                Text("Izinkan kamera dan mikrofon supaya host bisa melihat dan mendengarmu.")
                NeonButton("Izinkan kamera & mikrofon") {
                    askPerms.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                }
            }
        } else if (cameraReady && gc.egl != null) {
            Box(
                Modifier.fillMaxWidth().height(360.dp).clip(RoundedCornerShape(22.dp)).background(Neon.Deep)
                    .semantics { contentDescription = if (ui.sharing) "Pratinjau layar yang kamu bagikan" else "Pratinjau kamera kamu" },
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxWidth().height(360.dp),
                    factory = { ctx ->
                        SurfaceViewRenderer(ctx).apply {
                            init(gc.egl!!.eglBaseContext, null)
                            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                            setMirror(!isCamera)
                            gc.setPreview(this)
                        }
                    },
                    update = { it.setMirror(ui.frontCamera && !ui.sharing) },
                    onRelease = { gc.setPreview(null); it.release() },
                )
            }
        }

        if (ui.status.isNotBlank()) {
            GlassCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                Text(ui.status, style = MaterialTheme.typography.titleMedium)
                if (ui.myName.isNotBlank()) Text("Tampil sebagai: ${ui.myName}", color = Neon.Cyan)
                if (ui.phase == GuestClient.Phase.WAITING && ui.queueSize > 0) {
                    Text("Antrean ke-${ui.queuePos} dari ${ui.queueSize}", color = Neon.Muted)
                }
            }
        }
        if (modHost != null && active) {
            GlassCard {
                Text("Kamu moderator di siaran ini.", style = MaterialTheme.typography.titleMedium)
                Text("Buka panel moderator untuk mengatur tamu, pertanyaan, bisikan, dan overlay gambar host. Kamu tetap tampil dan tetap bisa ngobrol.", color = Neon.Muted)
                NeonButton("Buka panel moderator", icon = Icons.Filled.SupervisorAccount) { showMod = true }
            }
        }

        when (ui.phase) {
            GuestClient.Phase.IDLE -> GlassCard {
                Text("Kode ruang: ${invite.room}", color = Neon.Muted)
                Text(
                    if (isCamera) "Beri nama kamera ini supaya host tahu kamera mana yang tersambung."
                    else "Nama wajib diisi. Nama ini tampil di ruang tunggu host dan di layar siaran, jadi penonton juga tahu siapa kamu.",
                    color = Neon.Muted,
                )
                Field(if (isCamera) "Nama kamera (misal: kamera mimbar)" else "Nama kamu (wajib)", name) {
                    name = it.take(GuestClient.MAX_NAME); nameError = null
                }
                nameError?.let { Text(it, color = Neon.Red, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }
                NeonButton(if (isCamera) "Sambungkan kamera" else "Masuk ruang tunggu", enabled = perms, icon = Icons.Filled.Login) {
                    val clean = GuestClient.cleanName(name)
                    if (clean.length < 2) {
                        nameError = if (isCamera) "Isi nama kamera dulu, minimal 2 huruf." else "Isi nama kamu dulu, minimal 2 huruf."
                    } else {
                        prefs.edit().putString(if (isCamera) "nama_kamera" else "nama", clean).apply()
                        gc.join(invite.room, clean, invite.mode)
                    }
                }
                GhostButton("Batal") { close() }
            }
            GuestClient.Phase.WAITING, GuestClient.Phase.CONNECTING, GuestClient.Phase.ONSTAGE -> {
            // ruang tunggu: menonton & mendengar siaran (480p) + chat bersama, tanpa mikrofon
            if (!isCamera && ui.phase == GuestClient.Phase.WAITING) {
                val wv by gc.waitVideo.collectAsState()
                GlassCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    SectionTitle("Siaran langsung")
                    Text(ui.watchStatus.ifBlank { "Menyambung ke ruang tunggu…" }, color = Neon.Muted)
                    Text("Di ruang tunggu kamu bisa menonton, mendengar, dan ngobrol dengan tamu lain. Mikrofonmu belum terkirim sampai host memasukkanmu.", color = Neon.Muted)
                    val track = wv
                    if (track != null && gc.egl != null) {
                        AndroidView(
                            modifier = Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(16.dp))
                                .semantics { contentDescription = "Video siaran langsung host" },
                            factory = { ctx ->
                                SurfaceViewRenderer(ctx).apply {
                                    init(gc.egl!!.eglBaseContext, null)
                                    setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                                    track.addSink(this)
                                }
                            },
                            onRelease = { v -> runCatching { track.removeSink(v) }; v.release() },
                        )
                    }
                }
                GlassCard {
                    SectionTitle(if (ui.roomCount > 0) "Chat ruang tunggu (${ui.roomCount} menunggu)" else "Chat ruang tunggu")
                    if (ui.roomChat.isEmpty()) Text("Belum ada pesan. Sapa tamu lain!", color = Neon.Muted)
                    ui.roomChat.takeLast(15).forEach { (from, text) -> Text("$from: $text", style = MaterialTheme.typography.bodyMedium) }
                    var rmsg by remember { mutableStateOf("") }
                    Field("Ketik pesan untuk semua", rmsg) { rmsg = it.take(300) }
                    GhostButton("Kirim ke chat ruang tunggu") { if (gc.sendRoomChat(rmsg)) rmsg = "" }
                }
            }
            GlassCard {
                if (!isCamera && ui.phase != GuestClient.Phase.WAITING) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton(if (ui.micOn) "Matikan mikrofon" else "Nyalakan mikrofon", Modifier.weight(1f), if (ui.micOn) Icons.Filled.Mic else Icons.Filled.MicOff) {
                        gc.setMic(!ui.micOn)
                    }
                    GhostButton(if (ui.camOn) "Matikan kamera" else "Nyalakan kamera", Modifier.weight(1f), if (ui.camOn) Icons.Filled.Videocam else Icons.Filled.VideocamOff) {
                        gc.setCam(!ui.camOn)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("Ganti kamera depan/belakang", Modifier.weight(1f), Icons.Filled.Cameraswitch) { gc.flipCamera() }
                    GhostButton(if (ui.sharing) "Hentikan berbagi layar" else "Bagikan layar", Modifier.weight(1f),
                        if (ui.sharing) Icons.Filled.StopScreenShare else Icons.Filled.ScreenShare) {
                        if (ui.sharing) gc.stopScreen() else activity.requestGuestScreenShare()
                    }
                }
                NeonButton("Keluar dari live", brush = Neon.live, icon = Icons.Filled.CallEnd) { gc.leave() }
            }
            // HP kamera tambahan tanpa headset: suara pembaca layar bisa tertangkap mikrofon host lewat udara
            if (isCamera && ui.noHeadset) GlassCard(Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) {
                Text("Pakai headset atau earphone, atau kecilkan volume pembaca layar di HP ini.", color = Neon.Amber, style = MaterialTheme.typography.titleMedium)
                Text("Aplikasi tidak pernah mengirim suara mikrofon HP kamera. Tapi kalau pembaca layar berbunyi keras dari speaker, suaranya bisa tertangkap mikrofon HP host di ruangan yang sama.", color = Neon.Muted)
            }
            if (isCamera) GlassCard {
                Text("Saat kamu berbagi layar dan memutar video, suara videonya ikut terkirim ke host dan tersiar. Suara pembaca layar tidak pernah ikut.", color = Neon.Muted)
            }
            // siaran bersama ke channel tamu sendiri
            if (!isCamera && ui.phase == GuestClient.Phase.ONSTAGE) GlassCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                SectionTitle("Siarkan juga ke channelku")
                Text("Acara ini ikut tersiar di channelmu sendiri (YouTube, TikTok, atau platform lain yang sudah kamu isi di Pengaturan, Stream key & server), memakai internetmu sendiri. Kamu dan host tampil berdampingan sama besar. Pakai headset supaya suara host tidak terdengar dobel.", color = Neon.Muted)
                when (ui.costream) {
                    "", "off", "denied" -> NeonButton("Minta izin host", icon = Icons.Filled.LiveTv) { gc.requestCostream() }
                    "request" -> Text("Menunggu izin host…", color = Neon.Amber)
                    "approved" -> NeonButton("Mulai siarkan ke channelku", icon = Icons.Filled.LiveTv) { activity.requestGuestCostream() }
                    "live" -> {
                        val cs by gc.costream.state.collectAsState()
                        Text(cs, color = Neon.Lime)
                        GhostButton("Hentikan siaran ke channelku", icon = Icons.Filled.Stop) { gc.stopCostream() }
                    }
                }
                GhostButton("Atur siaran YouTube-ku (judul, thumbnail, dll.)", icon = Icons.Filled.SmartDisplay) { showYt = true }
            }
            if (!isCamera) GlassCard {
                SectionTitle("Filter")
                Text("Filter terlihat di siaran host. Pratinjau di layarmu tetap tanpa filter.", color = Neon.Muted)
                ChoiceRow("Warna & gaya", com.natan.streambynatan.features.Filters.presets.map { it.id to it.label }, ui.filter) { id -> gc.setFilter(id) }
            }
            if (!isCamera) GlassCard {
                SectionTitle("Pesan untuk host")
                ui.messages.takeLast(12).forEach { (from, text) -> Text("$from: $text", style = MaterialTheme.typography.bodyMedium) }
                var msg by remember { mutableStateOf("") }
                Field("Ketik pesan", msg) { msg = it.take(300) }
                GhostButton("Kirim pesan") { gc.sendMessage(msg); msg = "" }
            }
            }
            GuestClient.Phase.KICKED, GuestClient.Phase.LEFT, GuestClient.Phase.ERROR -> GlassCard {
                NeonButton("Tutup") { close() }
            }
        }
    }
}
