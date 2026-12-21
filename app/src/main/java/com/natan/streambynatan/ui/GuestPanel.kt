package com.natan.streambynatan.ui

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.overlay.QrItem
import com.natan.streambynatan.ui.theme.Neon
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Panel host: ruang tunggu (antre siapa yang datang duluan), masukkan 1 atau lebih, bisukan, keluarkan. */
@Composable
fun GuestPanel(activity: MainActivity) {
    val gm = Graph.guests
    val waiting by gm.waiting.collectAsState()
    val onStage by gm.stage.collectAsState()
    var selected by remember { mutableStateOf(setOf<String>()) }
    var showLink by remember { mutableStateOf(false) }
    val s = Graph.settings.current
    val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    SectionTitle("Tamu live")
    if (!gm.started) {
        Text("Ruang tamu bisa dibuka sebelum live, supaya tamu sudah antre lebih dulu.", color = Neon.Muted)
        GhostButton("Buka ruang tamu", icon = Icons.Filled.GroupAdd) {
            if (!gm.start(s.guest)) activity.message.value = "Firebase belum diatur, tamu belum bisa dipakai."
            else if (!s.features.guests) Graph.settings.update { it.copy(features = it.features.copy(guests = true)) }
        }
    }
    GhostButton(if (showLink) "Sembunyikan link undangan" else "Link & kode QR undangan", icon = Icons.Filled.Link) { showLink = !showLink }
    if (showLink) GuestInviteCard(activity)
    if (!gm.started) return

    GlassCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Text("Ruang tunggu: ${waiting.size} orang", style = MaterialTheme.typography.titleMedium)
        if (waiting.isEmpty()) Text("Belum ada yang menunggu.", color = Neon.Muted)
        waiting.forEachIndexed { i, r ->
            SwitchRow("${i + 1}. ${r.name}${if (r.isModerator) " (moderator)" else ""}", r.id in selected, "${r.viaLabel} · datang ${fmt.format(Date(r.joinedAt))}${if (r.mode == "camera") " · kamera tambahan" else ""}") { on ->
                selected = if (on) selected + r.id else selected - r.id
            }
        }
        if (waiting.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Masukkan berikutnya", Modifier.weight(1f), Icons.Filled.PersonAdd) { gm.admitNext(1) }
                GhostButton("Masukkan terpilih (${selected.size})", Modifier.weight(1f), Icons.Filled.GroupAdd) {
                    gm.admit(selected.toList()); selected = emptySet()
                }
            }
            GhostButton("Masukkan semua") { gm.admit(waiting.map { it.id }); selected = emptySet() }
            GhostButton("Masukkan ke belakang panggung${if (selected.isNotEmpty()) " (${selected.size})" else " (berikutnya)"}", icon = Icons.Filled.MeetingRoom) {
                gm.admitBackstage(if (selected.isNotEmpty()) selected.toList() else waiting.take(1).map { it.id }); selected = emptySet()
            }
            Text("Belakang panggung: tamu sudah tersambung dan mendengarmu, tapi belum terlihat dan terdengar penonton. Naikkan ke panggung kapan saja, atau ucapkan naikkan tamu.", color = Neon.Muted)
            if (selected.isNotEmpty()) GhostButton("Tolak terpilih", icon = Icons.Filled.PersonRemove) {
                selected.forEach { gm.kick(it) }; selected = emptySet()
            }
        }
    }

    GlassCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Text("Di siaran: ${onStage.size} tamu", style = MaterialTheme.typography.titleMedium)
        onStage.forEach { r ->
            val state = when {
                r.status != "onstage" -> "menyambung…"
                r.backstage -> "di belakang panggung"
                r.sharingScreen -> "berbagi layar"
                else -> "kamera"
            }
            Text("${r.name}${if (r.isModerator) " (moderator)" else ""} · ${r.viaLabel} · $state · mic ${if (r.micOn) "menyala" else "mati"}" +
                if (r.filter != "normal") " · filter ${com.natan.streambynatan.features.Filters.byId(r.filter).label}" else "", style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Bisukan mic", Modifier.weight(1f), Icons.Filled.MicOff) { gm.muteGuest(r.id) }
                GhostButton("Keluarkan", Modifier.weight(1f), Icons.Filled.PersonRemove) { gm.kick(r.id) }
            }
            GhostButton(if (r.backstage) "Naikkan ${r.name} ke panggung" else "Pindahkan ${r.name} ke belakang panggung",
                icon = if (r.backstage) Icons.Filled.Upload else Icons.Filled.MeetingRoom) { gm.setBackstage(r.id, !r.backstage) }
            // tamu ingin menyiarkan acara ke channel-nya sendiri (internet & stream key milik tamu)
            when (r.costream) {
                "request" -> {
                    Text("${r.name} meminta izin menyiarkan acara ini ke channelnya sendiri, memakai internet dan stream key miliknya.", color = Neon.Amber)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("Izinkan", Modifier.weight(1f), Icons.Filled.Check) { gm.setCostream(r.id, true) }
                        GhostButton("Tolak", Modifier.weight(1f), Icons.Filled.Close) { gm.setCostream(r.id, false) }
                    }
                }
                "approved" -> GhostButton("Hentikan siaran ${r.name} ke channelnya", icon = Icons.Filled.Stop) { gm.setCostream(r.id, false) }
            }
        }
        Text("Saat hanya satu orang berbicara, layarnya otomatis penuh. Kalau tidak ada atau beberapa orang bicara bersamaan, ukuran layar sama.", color = Neon.Muted)
    }

    CameraDirectorCard()

    // Pesan dari tamu (ruang tunggu maupun yang sedang tampil), bisa dibalas
    val messages by com.natan.streambynatan.live.LiveBus.guestMessages.collectAsState()
    var replyTo by remember { mutableStateOf<String?>(null) }
    var reply by remember { mutableStateOf("") }
    GlassCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Text("Pesan tamu (${messages.size})", style = MaterialTheme.typography.titleMedium)
        if (messages.isEmpty()) Text("Belum ada pesan.", color = Neon.Muted)
        messages.takeLast(15).forEach { (peerId, name, text) ->
            Text("$name: $text", style = MaterialTheme.typography.bodyLarge)
            if (!name.startsWith("Kamu")) GhostButton("Balas $name", icon = Icons.Filled.Reply) { replyTo = peerId }
        }
        replyTo?.let { id ->
            Field("Balasan untuk ${gm.remotes[id]?.name ?: "tamu"}", reply) { reply = it.take(300) }
            GhostButton("Kirim balasan", icon = Icons.Filled.Send) { gm.reply(id, reply); reply = ""; replyTo = null }
        }
    }
}


/**
 * Link undangan tamu TETAP milik host ini. Cukup dibagikan sekali (misalnya ke grup WhatsApp),
 * dipakai lagi di setiap live. Bisa diganti dengan "Buat link baru" kalau tersebar ke orang yang salah.
 */
@Composable
fun GuestInviteCard(activity: MainActivity) {
    val gm = Graph.guests
    val s = Graph.settings.current
    var version by remember { mutableStateOf(0) }
    var confirmRenew by remember { mutableStateOf(false) }
    val link = remember(version) { gm.link(s.guest, "guest") }
    GlassCard {
        Text("Link tamu tetap milikmu. Bagikan sekali saja, link ini bisa dipakai di setiap live.", color = Neon.Muted)
        Text(link, color = Neon.Cyan)
        Text("Kode ruang: ${gm.roomId}", color = Neon.Muted)
        val bmp = remember(link) { QrItem.makeQr(link, 480, 0xFF000000.toInt(), 0xFFFFFFFF.toInt()) }
        Image(bmp.asImageBitmap(), "Kode QR undangan tamu", Modifier.height(220.dp))
        GhostButton("Bagikan link undangan", icon = Icons.Filled.Share) {
            val text = "Gabung live saya sebagai tamu: $link\n\nLink ini bisa dipakai setiap saya live. Link membuka aplikasi Natara Studio Live (gratis). Kalau belum punya, ada tombol Unduh aplikasi atau Masuk lewat browser."
            activity.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Bagikan"))
        }
        GhostButton("Salin link undangan", icon = Icons.Filled.Link) {
            val cm = activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Link tamu", link))
            activity.message.value = "Link tamu disalin."
        }
        GhostButton("Bagikan link download aplikasi", icon = Icons.Filled.Share) {
            val dl = com.natan.streambynatan.BuildConfig.HOSTING_URL + "/"
            activity.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Unduh aplikasi Natara Studio Live (gratis): $dl"), "Bagikan"))
        }
        if (!confirmRenew) {
            GhostButton("Buat link baru") { confirmRenew = true }
        } else {
            Text("Link lama tidak bisa dipakai lagi, dan kamu perlu membagikan link baru ke tamu. Lanjutkan?", color = Neon.Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Ya, buat link baru", Modifier.weight(1f)) {
                    gm.renewRoom(s.guest); version++; confirmRenew = false
                    activity.message.value = "Link tamu baru sudah dibuat. Bagikan link baru ini ke tamu."
                }
                GhostButton("Batal", Modifier.weight(1f)) { confirmRenew = false }
            }
        }
    }
}


/** Kamera tambahan: daftar kamera, sutradara AI, gambar dalam gambar. */
@Composable
private fun CameraDirectorCard() {
    val gm = Graph.guests
    val s by Graph.settings.state.collectAsState()
    val engine = com.natan.streambynatan.live.LiveService.engine
    val cams by androidx.compose.runtime.produceState(initialValue = emptyList<com.natan.streambynatan.guest.GuestManager.Remote>()) {
        while (true) { value = gm.remotes.values.filter { it.mode == "camera" }.sortedBy { it.joinedAt }; kotlinx.coroutines.delay(1500) }
    }
    fun feat(block: (com.natan.streambynatan.data.FeatureToggles) -> com.natan.streambynatan.data.FeatureToggles) =
        Graph.settings.update { it.copy(features = block(it.features)) }
    GlassCard {
        Text("Kamera tambahan: ${cams.size}", style = MaterialTheme.typography.titleMedium)
        if (cams.isEmpty()) Text("Belum ada HP yang tersambung sebagai kamera tambahan. Bagikan link kamera tambahan dari HP lain.", color = Neon.Muted)
        if (engine != null) GhostButton("Tampilkan kamera host", icon = Icons.Filled.Person) { engine.switchTo("depan") }
        cams.forEach { r ->
            GhostButton("Tampilkan ${r.name}" + if (r.sharingScreen) " (berbagi layar)" else "", icon = Icons.Filled.Videocam) { engine?.switchTo(r.name) }
        }
        SwitchRow("Sutradara AI", s.features.director,
            "Memilih kamera sesuai siapa yang bicara: satu orang bicara tampil besar, dua orang bicara tampil sama besar, kamera yang berbagi layar diperbesar. Pindah kamera hanya setelah orangnya bicara 3 detik.") { v ->
            feat { it.copy(director = v) }; engine?.directorManual = false
        }
        if (s.features.director) SwitchRow("Hanya saran (minta konfirmasi)", s.features.directorSuggestOnly,
            "Sutradara berbisik dulu dan menampilkan tombol Pindah. Kamu yang memutuskan.") { v -> feat { it.copy(directorSuggestOnly = v) } }
        SwitchRow("Gambar dalam gambar", s.features.pipCameras, "Kamera lain tampil kecil di pojok kanan bawah siaran") { v -> feat { it.copy(pipCameras = v) } }
        SwitchRow("Samakan keras suara tamu", s.features.guestLeveling, "Tamu yang suaranya pelan dikeraskan, yang keras dipelankan") { v -> feat { it.copy(guestLeveling = v) } }
        Text("HP kamera tambahan tidak pernah mengirim suara mikrofonnya. Yang terkirim hanya suara video dari layar yang dibagikan. Suara pembaca layar tidak pernah ikut.", color = Neon.Muted)
    }
}


/** Host mengetuk layar tamu di siaran: kelola mic, kamera, keluarkan, dan moderator. */
@Composable
fun GuestManageDialog(guestName: String, onDismiss: () -> Unit) {
    val gm = Graph.guests
    val stage by gm.stage.collectAsState()
    val r = stage.firstOrNull { it.name == guestName }
    var tick by remember { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(800); tick++ } }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Kelola tamu: $guestName") },
        text = {
            if (r == null) { Text("Tamu ini sudah tidak ada di siaran."); return@AlertDialog }
            androidx.compose.foundation.layout.Column(
                Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val t = tick
                Text(if (r.status == "onstage") "Tersambung. ${r.viaLabel}. Mikrofon ${if (r.micOn) "menyala" else "mati"}, kamera ${if (r.camOn) "menyala" else "mati"}${if (r.isModerator) ". Moderator." else "."}"
                else "Sedang menyambung…", modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                GhostButton(if (r.micOn) "Matikan mikrofonnya" else "Nyalakan mikrofonnya", icon = if (r.micOn) Icons.Filled.MicOff else Icons.Filled.Mic) {
                    if (r.micOn) gm.muteGuest(r.id) else gm.unmuteGuest(r.id)
                }
                GhostButton(if (r.camOn) "Matikan kameranya" else "Nyalakan kameranya", icon = if (r.camOn) Icons.Filled.VideocamOff else Icons.Filled.Videocam) { gm.setGuestCam(r.id, !r.camOn) }
                if (r.isModerator) GhostButton("Hapus moderator", icon = Icons.Filled.RemoveModerator) { gm.setModerator(r.id, false) }
                else GhostButton("Tambah moderator", icon = Icons.Filled.AddModerator) { gm.setModerator(r.id, true) }
                GhostButton("Keluarkan ${r.name}", icon = Icons.Filled.PersonRemove) { gm.kick(r.id); onDismiss() }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Tutup") } },
    )
}
