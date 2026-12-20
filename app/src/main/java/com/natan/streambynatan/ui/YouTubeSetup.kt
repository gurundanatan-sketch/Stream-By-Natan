package com.natan.streambynatan.ui

import android.location.Geocoder
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MonetizationOn
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.natan.streambynatan.chat.BroadcastSettings
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.SecureStore
import com.natan.streambynatan.data.YtBroadcastPrefs
import com.natan.streambynatan.ui.theme.Neon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Membuat siaran YouTube dari pengaturan tersimpan: judul, deskripsi, thumbnail, visibilitas, audiens,
 * kategori, tag, bahasa, lokasi, latensi, dan jeda iklan otomatis. Stream key diambil otomatis.
 * Mengembalikan null kalau berhasil, atau pesan error.
 */
suspend fun createYouTubeBroadcast(activity: MainActivity, p: YtBroadcastPrefs, scheduleMinutes: Int = 0): String? = runCatching {
    if (p.title.isBlank()) return "Judul siaran YouTube masih kosong."
    val thumb = p.thumbnailUri.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
    val bytes = thumb?.let { u -> runCatching { activity.contentResolver.openInputStream(u)?.use { it.readBytes() } }.getOrNull() }
    val mime = thumb?.let { runCatching { activity.contentResolver.getType(it) }.getOrNull() } ?: "image/jpeg"
    // nama tempat -> titik lokasi (tanpa izin lokasi)
    val point = if (p.location.isBlank()) null else withContext(Dispatchers.IO) {
        runCatching {
            @Suppress("DEPRECATION")
            Geocoder(activity, Locale("id")).getFromLocationName(p.location, 1)?.firstOrNull()?.let { it.latitude to it.longitude }
        }.getOrNull()
    }
    val settings = BroadcastSettings(
        title = p.title.trim().take(100), description = p.description.take(5000), privacy = p.privacy, madeForKids = p.madeForKids,
        scheduledStart = if (scheduleMinutes > 0) System.currentTimeMillis() + scheduleMinutes * 60_000L else 0,
        categoryId = p.categoryId, tags = p.tags, latency = p.latency, enableDvr = p.enableDvr,
        thumbnail = bytes, thumbnailMime = mime, language = p.language,
        latitude = point?.first, longitude = point?.second, locationName = p.location,
        autoAds = p.autoAds, adIntervalSecs = p.adIntervalMinutes * 60,
    )
    // pengaturan yang sama dipakai untuk semua kanal yang dipilih
    val s = Graph.settings.current
    val extras = s.ytChannels.filter { it.enabled && it.account.isNotBlank() }
    val withMain = activity.youtubeConnected.value && (s.enableYouTube || extras.isEmpty())
    if (!withMain && extras.isEmpty()) return "Belum ada kanal YouTube yang terhubung dan dipilih."
    val done = mutableListOf<String>(); val failed = mutableListOf<String>(); val notes = mutableListOf<String>()
    if (withMain) runCatching { Graph.ytApi.createBroadcast(settings) }
        .onSuccess { r ->
            Graph.secure.put(SecureStore.YOUTUBE_KEY, r.key)
            Graph.settings.update { it.copy(youtubeServer = r.server, youtubeVideoId = r.videoId, enableYouTube = true) }
            done += s.ytMainTitle.ifBlank { "kanal utama" }; notes += r.notes
        }
        .onFailure { failed += s.ytMainTitle.ifBlank { "kanal utama" } + " (" + it.message?.take(80) + ")" }
    for (ch in extras) runCatching { Graph.ytApi.forAccount(ch.account).createBroadcast(settings) }
        .onSuccess { r ->
            Graph.secure.put("ytkey_" + ch.id, r.key)
            Graph.settings.update { st -> st.copy(ytChannels = st.ytChannels.map { if (it.id == ch.id) it.copy(server = r.server, videoId = r.videoId) else it }) }
            done += ch.title; notes += r.notes.map { "${ch.title}: $it" }
        }
        .onFailure { failed += ch.title + " (" + it.message?.take(80) + ")" }
    if (p.location.isNotBlank() && point == null) notes += "Lokasi \"${p.location}\" tidak ditemukan"
    if (done.isEmpty()) return "Gagal membuat siaran YouTube: " + failed.joinToString("; ")
    activity.message.value = "Siaran YouTube dibuat untuk: ${done.joinToString(", ")}. Stream key diambil otomatis." +
        (if (failed.isNotEmpty()) " Gagal: ${failed.joinToString("; ")}." else "") +
        (if (notes.isNotEmpty()) " Catatan: " + notes.distinct().joinToString("; ") + "." else "")
    null
}.getOrElse { "Gagal membuat siaran YouTube: ${it.message?.take(160)}" }

/**
 * Membuka YouTube Studio untuk memeriksa / menyalakan monetisasi siaran.
 * Kalau siaran sudah dibuat dari aplikasi, langsung ke halaman siaran itu; kalau belum, ke Live Control Room.
 */
fun openMonetizationCheck(activity: MainActivity, videoId: String = Graph.settings.current.youtubeVideoId) {
    val id = videoId
    val url = if (id.isNotBlank()) "https://studio.youtube.com/video/$id/livestreaming" else "https://studio.youtube.com/channel/UC/livestreaming"
    runCatching { activity.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))) }
        .onSuccess { activity.message.value = "Di YouTube Studio: Edit > Monetisasi > Aktif, lalu pilih waktu iklan Otomatis." }
        .onFailure { activity.message.value = "Tidak bisa membuka YouTube Studio. Buka studio.youtube.com di browser." }
}

/** Halaman pengaturan siaran YouTube (layar penuh). Semua isian disimpan untuk live berikutnya. */
@Composable
fun YouTubeBroadcastDialog(activity: MainActivity, onClose: () -> Unit) {
    val s by Graph.settings.state.collectAsState()
    val p = s.ytBroadcast
    fun set(f: (YtBroadcastPrefs) -> YtBroadcastPrefs) = Graph.settings.update { it.copy(ytBroadcast = f(it.ytBroadcast)) }
    var scheduleMinutes by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val connected by activity.youtubeConnected

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Neon.Void)) {
            ScreenColumn {
                GhostButton("Kembali", icon = Icons.Filled.ArrowBack, onClick = onClose)
                ScreenTitle("Siaran YouTube", "Sekali atur untuk semua kanal yang dipilih. Semua isian disimpan untuk live berikutnya")
                if (!connected) GlassCard {
                    Text("Hubungkan akun Google dulu (sekali saja) supaya aplikasi bisa membuat siaran dan mengambil stream key.", color = Neon.Muted)
                    GhostButton("Hubungkan YouTube", icon = Icons.Filled.Link) { activity.connectYouTube() }
                }
                YouTubeChannelsCard(activity)
                GlassCard {
                    SectionTitle("Detail")
                    Field("Judul (wajib, maks. 100 huruf)", p.title) { v -> set { it.copy(title = v.take(100)) } }
                    Field("Deskripsi", p.description, singleLine = false, minLines = 4) { v -> set { it.copy(description = v) } }
                    if (p.thumbnailUri.isBlank()) GhostButton("Pilih thumbnail dari galeri", icon = Icons.Filled.Image) {
                        activity.pick(arrayOf("image/*")) { u -> set { it.copy(thumbnailUri = u.toString()) } }
                    } else {
                        Text("Thumbnail sudah dipilih.", color = Neon.Lime)
                        GhostButton("Ganti thumbnail", icon = Icons.Filled.Image) { activity.pick(arrayOf("image/*")) { u -> set { it.copy(thumbnailUri = u.toString()) } } }
                        GhostButton("Hapus thumbnail", icon = Icons.Filled.Delete) { set { it.copy(thumbnailUri = "") } }
                    }
                    Text("Thumbnail butuh kanal yang sudah verifikasi nomor HP. Ukuran disarankan 1280×720, maks. 2 MB.", color = Neon.Muted)
                }
                GlassCard {
                    SectionTitle("Visibilitas & audiens")
                    ChoiceRow("Visibilitas", listOf("public" to "Publik", "unlisted" to "Tidak publik", "private" to "Pribadi"), p.privacy) { v -> set { it.copy(privacy = v) } }
                    ChoiceRow("Audiens", listOf("no" to "Bukan untuk anak-anak", "yes" to "Dibuat untuk anak-anak"), if (p.madeForKids) "yes" else "no") { v -> set { it.copy(madeForKids = v == "yes") } }
                    if (p.madeForKids) Text("Konten untuk anak-anak: komentar live dan iklan yang dipersonalisasi dimatikan oleh YouTube.", color = Neon.Amber)
                }
                GlassCard {
                    SectionTitle("Monetisasi")
                    Text("Hanya berlaku kalau kanal sudah masuk Program Partner YouTube. Iklan mengikuti setelan monetisasi bawaan kanal di YouTube Studio.", color = Neon.Muted)
                    SwitchRow("Jeda iklan otomatis selama live", p.autoAds, "YouTube menyisipkan iklan secara berkala") { v -> set { it.copy(autoAds = v) } }
                    if (p.autoAds) DurationField("Iklan setiap", p.adIntervalMinutes, DurUnit.MIN, min = 5) { v -> set { it.copy(adIntervalMinutes = v.coerceAtLeast(5)) } }
                    Text("Saat live, jeda iklan manual ada di menu Lainnya.", color = Neon.Muted)
                    GhostButton("Cek monetisasi di YouTube Studio", icon = Icons.Filled.MonetizationOn) { openMonetizationCheck(activity) }
                }
                GlassCard {
                    SectionTitle("Kategori, tag, bahasa & lokasi")
                    // Semua kategori yang boleh dipilih untuk video/live YouTube (ID resmi YouTube)
                    ChoiceRow("Kategori", listOf(
                        "27" to "Edukasi / Pendidikan", "22" to "Orang & blog", "24" to "Hiburan", "10" to "Musik",
                        "20" to "Game", "23" to "Komedi", "26" to "Gaya & tips (cara membuat, kecantikan, masak)",
                        "28" to "Sains & teknologi", "25" to "Berita & politik", "17" to "Olahraga",
                        "1" to "Film & animasi", "2" to "Otomotif & kendaraan", "15" to "Hewan peliharaan & binatang",
                        "19" to "Perjalanan & acara", "29" to "Nirlaba & aktivisme (termasuk rohani & sosial)",
                    ), p.categoryId) { v -> set { it.copy(categoryId = v) } }
                    ListEditor("Tag", p.tags, "satu per baris") { v -> set { it.copy(tags = v) } }
                    ChoiceRow("Bahasa", listOf("id" to "Indonesia", "en" to "Inggris", "jv" to "Jawa", "su" to "Sunda", "ms" to "Melayu"), p.language) { v -> set { it.copy(language = v) } }
                    Field("Lokasi (nama kota/tempat, contoh: Manado)", p.location) { v -> set { it.copy(location = v) } }
                }
                GlassCard {
                    SectionTitle("Siaran")
                    ChoiceRow("Latensi", listOf("normal" to "Normal (kualitas terbaik)", "low" to "Rendah", "ultraLow" to "Sangat rendah (paling cepat balas komentar)"), p.latency) { v -> set { it.copy(latency = v) } }
                    SwitchRow("Penonton bisa memutar mundur (DVR)", p.enableDvr) { v -> set { it.copy(enableDvr = v) } }
                    DurationField("Jadwalkan mulai", scheduleMinutes, DurUnit.MIN, extras = listOf(0 to "Langsung"))  { scheduleMinutes = it }
                    SwitchRow("Buat siaran baru otomatis setiap Mulai live", p.autoCreate, "Memakai pengaturan di halaman ini, tanpa membuka halaman ini lagi") { v -> set { it.copy(autoCreate = v) } }
                }
                error?.let { Text(it, color = Neon.Red) }
                NeonButton(if (busy) "Membuat siaran…" else "Buat siaran YouTube sekarang", enabled = !busy && (connected || s.ytChannels.any { it.account.isNotBlank() }) && p.title.isNotBlank(), icon = Icons.Filled.SmartDisplay) {
                    busy = true; error = null
                    scope.launch {
                        error = createYouTubeBroadcast(activity, Graph.settings.current.ytBroadcast, scheduleMinutes)
                        busy = false
                        if (error == null) onClose()
                    }
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}


/**
 * Daftar kanal YouTube: kanal utama + kanal tambahan dari akun Google lain.
 * Pengguna bebas menambah berapa saja, lalu memilih mana yang ikut live (satu, dua, atau semuanya).
 */
@Composable
fun YouTubeChannelsCard(activity: MainActivity) {
    val s by Graph.settings.state.collectAsState()
    val connected by activity.youtubeConnected
    GlassCard {
        SectionTitle("Kanal YouTube yang ikut live")
        Text("Nyalakan kanal yang mau dipakai. Bisa satu kanal saja, atau beberapa sekaligus. Judul, thumbnail, dan pengaturan lain di halaman ini dipakai untuk semua kanal.", color = Neon.Muted)
        if (connected) {
            SwitchRow("YouTube 1: " + s.ytMainTitle.ifBlank { "kanal utama" }, s.enableYouTube, s.ytMainAccount.ifBlank { "akun belum dikunci" }) { v -> Graph.settings.update { it.copy(enableYouTube = v) } }
            GhostButton("Ganti akun YouTube 1", icon = Icons.Filled.Link) { activity.changeMainYouTubeAccount() }
        }
        else GhostButton("Hubungkan kanal YouTube utama", icon = Icons.Filled.Link) { activity.connectYouTube() }
        s.ytChannels.forEachIndexed { i, ch ->
            SwitchRow("YouTube ${i + 2}: " + ch.title.ifBlank { ch.account.ifBlank { "kanal tambahan" } }, ch.enabled,
                if (ch.account.isBlank()) "Stream key manual (diisi di Pengaturan, Stream key & server)" else ch.account) { v ->
                Graph.settings.update { st -> st.copy(ytChannels = st.ytChannels.map { if (it.id == ch.id) it.copy(enabled = v) else it }) }
            }
        }
        GhostButton("Tambah kanal YouTube (akun Google lain)", icon = Icons.Filled.Add) { activity.addYouTubeAccount() }
        val addStatus by activity.ytAddStatus
        if (addStatus.isNotBlank()) Text(addStatus, color = if (addStatus.startsWith("Berhasil")) Neon.Lime else Neon.Amber,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        val count = (if (connected && s.enableYouTube) 1 else 0) + s.ytChannels.count { it.enabled }
        if (count >= 2) Text("$count kanal YouTube sekaligus butuh internet unggah sekitar ${count * 3} Mbps.", color = Neon.Amber)
    }
}


/** Arti status siaran YouTube dalam bahasa sehari-hari. */
private fun lifeCycleText(s: String) = when (s) {
    "created", "ready" -> "belum pernah tayang (menunggu)"
    "testStarting", "testing" -> "menerima gambar tapi belum tayang ke penonton"
    "liveStarting" -> "sedang mulai tayang"
    "live" -> "sedang tayang"
    "complete" -> "sudah selesai"
    "revoked" -> "dihapus/dibatalkan YouTube"
    else -> s
}

private fun recordingText(s: String) = when (s) {
    "notRecording" -> "tidak direkam"
    "recording" -> "sedang direkam"
    "recorded" -> "sudah direkam jadi video"
    else -> s
}

/**
 * PERIKSA SIARAN YOUTUBE: menanyakan langsung ke YouTube status siaran-siaran terakhir di setiap kanal,
 * lalu membacakannya. Siaran yang masih "sedang tayang" padahal live sudah selesai bisa diselesaikan di sini.
 */
@androidx.compose.runtime.Composable
fun YouTubeBroadcastCheckCard(activity: MainActivity) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var stuck by remember { mutableStateOf<List<Triple<com.natan.streambynatan.chat.YouTubeApi, String, String>>>(emptyList()) }
    GlassCard {
        SectionTitle("Periksa siaran YouTube")
        Text("Kalau penonton hanya melihat Menunggu, tekan ini. Aplikasi menanyakan langsung ke YouTube status siaran terakhir di setiap kanal.", color = Neon.Muted)
        GhostButton(if (busy) "Memeriksa…" else "Periksa siaran YouTube terakhir", icon = Icons.Filled.SmartDisplay) {
            if (busy) return@GhostButton
            busy = true; result = ""
            scope.launch {
                val s = Graph.settings.current
                val accounts = buildList {
                    if (activity.youtubeConnected.value) add(Triple(Graph.ytApi, s.ytMainTitle.ifBlank { "Kanal utama" }, ""))
                    s.ytChannels.filter { it.account.isNotBlank() }.forEach { add(Triple(Graph.ytApi.forAccount(it.account), it.title.ifBlank { "Kanal tambahan" }, it.account)) }
                }
                val lines = ArrayList<String>(); val st = ArrayList<Triple<com.natan.streambynatan.chat.YouTubeApi, String, String>>()
                for ((api, name, _) in accounts) {
                    val r = withContext(Dispatchers.IO) { runCatching { api.recentBroadcasts(3) } }
                    r.onSuccess { list ->
                        lines += "$name:"
                        if (list.isEmpty()) lines += "  Tidak ada siaran."
                        list.forEach { b ->
                            lines += "  ${b.title.take(50)}: ${lifeCycleText(b.lifeCycle)}, ${recordingText(b.recording)}, " +
                                (if (b.actualStart.isBlank()) "belum pernah mulai" else "mulai ${b.actualStart.replace('T', ' ').take(16)} UTC") +
                                (if (b.actualEnd.isNotBlank()) ", selesai ${b.actualEnd.replace('T', ' ').take(16)} UTC" else "") +
                                (if (!b.recordFromStart) ", rekaman tidak disimpan" else "")
                            if (b.lifeCycle == "live" && com.natan.streambynatan.live.LiveService.engine == null) st += Triple(api, b.id, "$name: ${b.title.take(40)}")
                        }
                    }.onFailure { e -> lines += "$name: gagal diperiksa. ${e.message?.take(200)}" }
                }
                result = lines.joinToString("\n")
                stuck = st
                busy = false
                Graph.tts.whisper(if (st.isNotEmpty()) "Ada ${st.size} siaran yang masih tayang padahal live sudah selesai. Tekan Selesaikan." else "Pemeriksaan selesai.")
            }
        }
        if (result.isNotBlank()) Text(result, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        stuck.forEach { (api, id, label) ->
            GhostButton("Selesaikan siaran: $label", icon = Icons.Filled.SmartDisplay) {
                scope.launch {
                    val r = withContext(Dispatchers.IO) { runCatching { api.transition(id, "complete") } }
                    activity.message.value = if (r.isSuccess) "Siaran diselesaikan. Videonya sedang diproses YouTube." else "Gagal: ${r.exceptionOrNull()?.message?.take(120)}"
                    if (r.isSuccess) stuck = stuck.filterNot { it.second == id }
                }
            }
        }
    }
}


/**
 * CHAT YOUTUBE (HALAMAN WEB): cadangan tanpa kuota. Halaman live chat YouTube ditampilkan apa adanya
 * di dalam aplikasi, seperti dok chat di OBS, dan bisa dibaca dengan TalkBack.
 * Tidak dibacakan otomatis dan tidak diolah aplikasi (sesuai aturan YouTube).
 */
@androidx.compose.runtime.Composable
fun YouTubeWebChatHost(activity: MainActivity) {
    if (!activity.ytWebChat.value) return
    val s = Graph.settings.current
    val vid = s.youtubeVideoId
    Dialog(onDismissRequest = { activity.ytWebChat.value = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF0F0F0F))) {
            androidx.compose.foundation.layout.Row(Modifier.padding(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                GhostButton("Tutup chat YouTube", icon = Icons.Filled.ArrowBack) { activity.ytWebChat.value = false }
            }
            Text("Chat YouTube (halaman web, tanpa kuota). Geser dengan TalkBack untuk membaca komentar. Komentar di sini tidak dibacakan otomatis.",
                color = Neon.Muted, modifier = Modifier.padding(horizontal = 12.dp))
            if (vid.isBlank()) {
                Text("Belum ada siaran YouTube yang dibuat dari aplikasi.", modifier = Modifier.padding(12.dp))
            } else {
                androidx.compose.ui.viewinterop.AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
                    android.webkit.WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        // tampilan chat versi komputer (versi HP mengalihkan ke aplikasi YouTube)
                        settings.userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
                        webViewClient = android.webkit.WebViewClient()
                        loadUrl("https://www.youtube.com/live_chat?is_popout=1&v=$vid")
                    }
                }, onRelease = { it.destroy() })
            }
        }
    }
}
