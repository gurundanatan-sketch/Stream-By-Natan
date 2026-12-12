package com.natan.streambynatan.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.natan.streambynatan.audio.CountdownSound
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.AppSettings
import com.natan.streambynatan.data.PlayVideo
import com.natan.streambynatan.features.Plugins
import com.natan.streambynatan.features.Thumbnails
import com.natan.streambynatan.live.LiveBus
import com.natan.streambynatan.live.LiveEngine
import com.natan.streambynatan.overlay.Brand
import com.natan.streambynatan.ui.theme.Neon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private typealias UpS = ((AppSettings) -> AppSettings) -> Unit

/** Nama file yang dipilih (untuk dibacakan). */
fun displayNameOf(activity: MainActivity, u: Uri): String = runCatching {
    activity.contentResolver.query(u, null, null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(android.provider.OpenableColumns.DISPLAY_NAME)) else null
    }
}.getOrNull().orEmpty().substringBeforeLast('.')

/** Membagikan / menyimpan file lewat lembar "Simpan ke…" Android (tidak otomatis). */
fun shareFile(activity: MainActivity, file: File, mime: String, title: String) {
    runCatching {
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
        activity.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), title))
    }.onFailure { activity.message.value = "Tidak bisa membagikan file: ${it.message}" }
}

// =========================================================================== saat live (menu Alat)
/** Adegan, video, presentasi PDF, dan jeda sponsor di menu Alat saat live. */
@Composable
fun ShowcaseLiveTools(activity: MainActivity, engine: LiveEngine?) {
    val brain = runCatching { engine?.brain }.getOrNull() ?: return
    val sc = brain.showcase
    val s by Graph.settings.state.collectAsState()
    var newScene by remember { mutableStateOf("") }

    SectionTitle("Adegan")
    Text("Satu adegan = kamera, mikrofon, musik, teks layar, papan nama, dan kamera kecil sekaligus. Bisa juga lewat suara: adegan ngobrol.", color = Neon.Muted)
    s.scenes.forEach { scene -> GhostButton("Pakai adegan ${scene.name}", icon = Icons.Filled.Movie) { sc.applyScene(scene) } }
    Field("Nama adegan baru (dari keadaan sekarang)", newScene) { newScene = it }
    GhostButton("Simpan keadaan sekarang jadi adegan", icon = Icons.Filled.Save) {
        sc.saveSceneNow(newScene); activity.message.value = "Adegan ${newScene.ifBlank { "baru" }} disimpan."; newScene = ""
    }

    SectionTitle("Video")
    var playing by remember { mutableStateOf(sc.videoPlaying) }
    LaunchedEffect(Unit) { while (true) { playing = sc.videoPlaying; delay(1000) } }
    if (playing) NeonButton("Hentikan video, kembali ke kamera", brush = Neon.live, icon = Icons.Filled.Stop) { sc.stopVideo() }
    GhostButton("Pilih video dari galeri dan putar sekarang", icon = Icons.Filled.VideoLibrary) {
        activity.pick(arrayOf("video/*")) { u -> sc.playPicked(u, displayNameOf(activity, u)) }
    }
    if (s.videos.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Putar acak", Modifier.weight(1f), Icons.Filled.Shuffle) { sc.playVideo(s.videos.filter { !it.sponsor }.ifEmpty { s.videos }.random()) }
            GhostButton("Putar semua berurutan", Modifier.weight(1f), Icons.Filled.QueueMusic) { sc.playAll() }
        }
        s.videos.forEach { v -> GhostButton("Putar ${v.name}", icon = Icons.Filled.PlayCircle) { sc.playVideo(v) } }
    }
    if (!LiveBus.stats.value.shareAudioOn) Text("Audio internal mati: suara video dicampur langsung ke siaran (maksimal 10 menit).", color = Neon.Muted)

    SectionTitle("Presentasi PDF")
    val pres = sc.presentation
    var presOn by remember { mutableStateOf(pres.active) }
    LaunchedEffect(Unit) { while (true) { presOn = pres.active; delay(800) } }
    GhostButton(if (presOn) "Ganti file PDF" else "Pilih file PDF dan tampilkan", icon = Icons.Filled.PictureAsPdf) {
        activity.pick(arrayOf("application/pdf")) { u -> sc.openPresentation(u, displayNameOf(activity, u)) }
    }
    if (!presOn && s.presentation.uri.isNotBlank()) GhostButton("Buka lagi: ${s.presentation.name}", icon = Icons.Filled.Slideshow) {
        sc.openPresentation(Uri.parse(s.presentation.uri), s.presentation.name)
    }
    if (presOn) {
        Text("Halaman ${pres.page + 1} dari ${pres.pageCount}", color = Neon.Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionTile("Sebelumnya", Icons.Filled.SkipPrevious, Modifier.weight(1f)) { pres.prev() }
            ActionTile("Berikutnya", Icons.Filled.SkipNext, Modifier.weight(1f)) { pres.next() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionTile("Geser ke atas", Icons.Filled.KeyboardArrowUp, Modifier.weight(1f)) { pres.scroll(false) }
            ActionTile("Geser ke bawah", Icons.Filled.KeyboardArrowDown, Modifier.weight(1f)) { pres.scroll(true) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionTile("Halaman pertama", Icons.Filled.FirstPage, Modifier.weight(1f)) { pres.first() }
            ActionTile("Halaman terakhir", Icons.Filled.LastPage, Modifier.weight(1f)) { pres.last() }
        }
        GhostButton("Tutup presentasi, kembali ke kamera", icon = Icons.Filled.Close) { sc.closePresentation() }
    }
    ChoiceRow("Ganti halaman otomatis", listOf("0" to "Tidak", "10" to "Tiap 10 detik", "20" to "Tiap 20 detik", "30" to "Tiap 30 detik", "60" to "Tiap 1 menit"),
        s.presentation.autoSeconds.toString()) { v -> Graph.settings.update { it.copy(presentation = it.presentation.copy(autoSeconds = v.toInt())) } }
    Text("Perintah suara: halaman berikutnya, halaman sebelumnya, ke halaman 5, halaman pertama, halaman terakhir, geser ke bawah, halaman berapa, tutup presentasi.", color = Neon.Muted)

    if (presOn) PdfReadControls(sc.pdfReader)

    SectionTitle("Sponsor")
    GhostButton("Jeda sponsor sekarang", icon = Icons.Filled.Campaign) { sc.sponsorBreak() }
    GhostButton("Buat thumbnail YouTube baru dari kamera", icon = Icons.Filled.Image) { sc.thumbnailNow() }
}

// =========================================================================== Pengaturan: Paket brand & layar pembuka
@Composable
fun BrandPage(activity: MainActivity, s: AppSettings, up: UpS) {
    val scope = rememberCoroutineScope()
    val owner = Brand.ownerMode()
    val k = s.brand

    GlassCard {
        SectionTitle("Paket brand")
        SwitchRow("Pakai paket brand", s.features.brandKit, "Warna, logo, dan huruf yang sama di semua tampilan siaran") { v -> up { it.copy(features = it.features.copy(brandKit = v)) } }
        Field("Nama yang tampil di siaran", k.name) { v -> up { it.copy(brand = it.brand.copy(name = v)) } }
        val logos = buildList {
            add("app" to "Logo aplikasi (netral)")
            if (owner) add("natara_gold" to "Logo emas Natara Studio (khusus pemilik)")
            if (k.logo.startsWith("content:")) add(k.logo to "Logo dari galeri")
        }
        ChoiceRow("Logo", logos, k.logo) { v -> up { it.copy(brand = it.brand.copy(logo = v)) } }
        GhostButton("Pilih logo sendiri dari galeri", icon = Icons.Filled.Image) {
            activity.pick(arrayOf("image/*")) { u -> up { it.copy(brand = it.brand.copy(logo = u.toString())) } }
        }
        val pal = Brand.palettes.firstOrNull { it.second == k.primary && it.third == k.secondary }?.first ?: ""
        ChoiceRow("Warna", Brand.palettes.map { it.first to it.first } + ("" to "Warna sendiri"), pal) { name ->
            Brand.palettes.firstOrNull { it.first == name }?.let { p -> up { it.copy(brand = it.brand.copy(primary = p.second, secondary = p.third)) } }
        }
        ColorRow("Warna utama", k.primary) { v -> up { it.copy(brand = it.brand.copy(primary = v)) } }
        ColorRow("Warna kedua", k.secondary) { v -> up { it.copy(brand = it.brand.copy(secondary = v)) } }
        ChoiceRow("Gaya huruf judul", listOf("klasik" to "Klasik (berkait, megah)", "modern" to "Modern (tegas)", "elegan" to "Elegan (tipis)"), k.font) { v -> up { it.copy(brand = it.brand.copy(font = v)) } }
    }

    GlassCard {
        SectionTitle("Layar pembuka emas (hitung mundur 10 detik)")
        val epic = s.intro.introTemplate == "emas_epik"
        SwitchRow("Pakai layar pembuka emas", epic && s.features.intro, "Logo berkilau, partikel emas, hitung mundur 10 sampai 1 dengan suaramu sendiri dan dentuman") { v ->
            up { it.copy(features = it.features.copy(intro = if (v) true else it.features.intro), intro = it.intro.copy(introTemplate = if (v) "emas_epik" else "ibadah", countdown = true, durationSec = if (v) maxOf(it.intro.durationSec, 10) else it.intro.durationSec)) }
        }
        Field("Tulisan besar", s.intro.title) { v -> up { it.copy(intro = it.intro.copy(title = v)) } }
        Field("Tulisan kecil (opsional)", s.intro.subtitle) { v -> up { it.copy(intro = it.intro.copy(subtitle = v)) } }
        ChoiceRow("Lama layar pembuka", listOf("10" to "10 detik", "15" to "15 detik", "20" to "20 detik", "30" to "30 detik"), maxOf(s.intro.durationSec, 10).toString()) { v ->
            up { it.copy(intro = it.intro.copy(durationSec = v.toInt())) }
        }
        Text("Hitungan suara selalu di 10 detik terakhir.", color = Neon.Muted)
        SwitchRow("Tunggu YouTube & TikTok tayang dulu", s.features.waitYouTubeIntro, "YouTube dan TikTok (termasuk lewat Restream) baru mulai menayangkan beberapa detik setelah live dimulai. Selama menunggu tampil layar Sebentar lagi dimulai, lalu layar pembuka diputar setelah tayang, jadi tidak terpotong. TikTok dianggap tayang saat pembaca komentar TikTok tersambung, jadi isi username TikTok di pengaturan.") { v -> up { it.copy(features = it.features.copy(waitYouTubeIntro = v)) } }
    }

    CountdownVoicesCard(activity, s, up)

    GlassCard {
        SectionTitle("Transisi berefek")
        SwitchRow("Transisi berefek", s.features.stinger, "Saat ganti adegan, video, jeda sponsor, dan setelah layar pembuka") { v -> up { it.copy(features = it.features.copy(stinger = v)) } }
        ChoiceRow("Gaya transisi", Plugins.all(Plugins.Kind.STINGER).map { it.id to it.name }, s.stingerStyle) { v -> up { it.copy(stingerStyle = v) } }
    }

    GlassCard {
        SectionTitle("Tema musiman (opsional)")
        ChoiceRow("Tema", listOf("" to "Tidak ada") + Plugins.all(Plugins.Kind.THEME).map { it.id to it.name }, s.seasonalTheme) { v -> up { it.copy(seasonalTheme = v) } }
        Text("Hiasan kecil melayang di pinggir layar (salju, lampion, konfeti, balon, dan lainnya). Wajahmu tidak tertutup.", color = Neon.Muted)
    }

    GlassCard {
        SectionTitle("Thumbnail YouTube otomatis")
        SwitchRow("Thumbnail otomatis", s.features.autoThumbnail, "Dibuat dari wajah terbaikmu di kamera setelah live dimulai, lalu dipasang ke YouTube") { v -> up { it.copy(features = it.features.copy(autoThumbnail = v)) } }
        ChoiceRow("Gaya thumbnail", listOf("" to "Otomatis sesuai judul") + Plugins.all(Plugins.Kind.THUMBNAIL).map { it.id to it.name }, s.thumbnailStyle) { v -> up { it.copy(thumbnailStyle = v) } }
        Text("Kalau kamu memilih thumbnail sendiri di Siaran YouTube, thumbnail sendiri yang dipakai.", color = Neon.Muted)
        var busy by remember { mutableStateOf(false) }
        var preview by remember { mutableStateOf<File?>(null) }
        GhostButton(if (busy) "Sedang membuat…" else "Coba buat dari foto galeri", icon = Icons.Filled.AutoAwesome) {
            if (busy) return@GhostButton
            activity.pick(arrayOf("image/*")) { u ->
                busy = true
                activity.message.value = "Membuat thumbnail, tunggu sebentar."
                scope.launch {
                    val f = withContext(Dispatchers.Default) {
                        runCatching {
                            val src = activity.contentResolver.openInputStream(u)?.use { android.graphics.BitmapFactory.decodeStream(it) } ?: error("Foto tidak bisa dibuka")
                            val sc = 1280f / maxOf(src.width, src.height)
                            val b = if (sc < 1f) android.graphics.Bitmap.createScaledBitmap(src, (src.width * sc).toInt(), (src.height * sc).toInt(), true) else src
                            val p = Graph.settings.current.ytBroadcast
                            Thumbnails.save(activity, Thumbnails.toJpeg(Thumbnails.generate(listOf(b), p.title.ifBlank { "Judul Live Kamu" }, p.description, Graph.settings.current.thumbnailStyle)))
                        }.getOrNull()
                    }
                    busy = false; preview = f
                    activity.message.value = if (f != null) "Thumbnail selesai. Gaya: ${Plugins.thumbnailFor(s.ytBroadcast.title, s.ytBroadcast.description, s.thumbnailStyle).name}." else "Thumbnail gagal dibuat."
                }
            }
        }
        preview?.let { f ->
            val bmp = remember(f) { android.graphics.BitmapFactory.decodeFile(f.absolutePath) }
            if (bmp != null) Image(bmp.asImageBitmap(), contentDescription = "Contoh thumbnail dengan judul ${s.ytBroadcast.title}", modifier = Modifier.fillMaxWidth())
            GhostButton("Simpan ke…", icon = Icons.Filled.Save) { shareFile(activity, f, "image/jpeg", "Simpan thumbnail ke") }
        }
    }

    GlassCard {
        SectionTitle("Sponsor")
        SwitchRow("Logo sponsor bergantian", s.features.sponsorLogos, "Tampil kecil di kanan bawah selama live") { v -> up { it.copy(features = it.features.copy(sponsorLogos = v)) } }
        Field("Tulisan di atas logo", s.sponsor.label) { v -> up { it.copy(sponsor = it.sponsor.copy(label = v)) } }
        ChoiceRow("Ganti logo setiap", listOf("10" to "10 detik", "20" to "20 detik", "30" to "30 detik", "60" to "1 menit"), s.sponsor.everySeconds.toString()) { v -> up { it.copy(sponsor = it.sponsor.copy(everySeconds = v.toInt())) } }
        Text("${s.sponsor.logos.size} logo sponsor.", color = Neon.Muted)
        s.sponsor.logos.forEachIndexed { i, l -> GhostButton("Hapus logo sponsor ${i + 1}", icon = Icons.Filled.Delete) { up { it.copy(sponsor = it.sponsor.copy(logos = it.sponsor.logos.filterNot { x -> x == l })) } } }
        GhostButton("Tambah logo sponsor dari galeri", icon = Icons.Filled.AddPhotoAlternate) {
            activity.pick(arrayOf("image/*")) { u -> up { it.copy(sponsor = it.sponsor.copy(logos = it.sponsor.logos + u.toString())) } }
        }
        val vids = s.videos
        ChoiceRow("Video untuk jeda sponsor", listOf("" to "Video bertanda sponsor / tidak ada") + vids.map { it.id to it.name }, s.sponsor.videoId) { v -> up { it.copy(sponsor = it.sponsor.copy(videoId = v)) } }
        Text("Ucapkan \"jeda sponsor\" saat live: transisi, video sponsor, lalu kembali ke kamera.", color = Neon.Muted)
    }

    GlassCard {
        SectionTitle("Hitung mundur acara besar")
        val ev = s.eventCountdown
        SwitchRow("Tampilkan hitung mundur", ev.enabled, "Kotak di atas layar, 10 detik terakhir angka besar dengan suara & dentuman") { v -> up { it.copy(eventCountdown = it.eventCountdown.copy(enabled = v)) } }
        Field("Nama acara", ev.title) { v -> up { it.copy(eventCountdown = it.eventCountdown.copy(title = v)) } }
        var time by remember { mutableStateOf("") }
        Field("Jam acara (contoh 19:30)", time) { time = it }
        GhostButton("Pasang jam acara", icon = Icons.Filled.Alarm) {
            val m = Regex("(\\d{1,2})[:.](\\d{2})").find(time)
            if (m == null) { activity.message.value = "Tulis jamnya seperti 19:30."; return@GhostButton }
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, m.groupValues[1].toInt().coerceIn(0, 23)); set(Calendar.MINUTE, m.groupValues[2].toInt().coerceIn(0, 59)); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                if (timeInMillis < System.currentTimeMillis()) add(Calendar.DAY_OF_MONTH, 1)
            }
            up { it.copy(eventCountdown = it.eventCountdown.copy(targetMillis = cal.timeInMillis, enabled = true)) }
            activity.message.value = "Hitung mundur ke " + SimpleDateFormat("EEEE HH:mm", Locale("id", "ID")).format(cal.time) + "."
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5, 15, 30, 60).forEach { min ->
                GhostButton("$min menit lagi", Modifier.weight(1f)) {
                    up { it.copy(eventCountdown = it.eventCountdown.copy(targetMillis = System.currentTimeMillis() + min * 60_000L, enabled = true)) }
                    activity.message.value = "Hitung mundur $min menit dipasang."
                }
            }
        }
        if (ev.targetMillis > System.currentTimeMillis()) Text("Menuju: " + SimpleDateFormat("EEEE, d MMMM HH:mm", Locale("id", "ID")).format(java.util.Date(ev.targetMillis)), color = Neon.Muted)
    }

    GlassCard {
        SectionTitle("Lainnya")
        SwitchRow("Jumlah penonton di layar", s.features.viewerCount, "Hanya tampil kalau penonton sudah mencapai batas") { v -> up { it.copy(features = it.features.copy(viewerCount = v)) } }
        NumberField("Tampilkan jumlah penonton mulai dari", s.viewerCountMin) { v -> up { it.copy(viewerCountMin = v) } }
        SwitchRow("Gelombang suara di mode suara saja", s.features.waveform, "Garis bergerak mengikuti suaramu") { v -> up { it.copy(features = it.features.copy(waveform = v)) } }
        GhostButton("Impor paket plugin (.json)", icon = Icons.Filled.Extension) {
            activity.pick(arrayOf("application/json", "text/plain", "application/octet-stream")) { u -> activity.message.value = Plugins.importPack(activity, u) }
        }
        Text("Paket plugin hanya berisi data (warna, kata kunci, jenis hiasan), jadi aman.", color = Neon.Muted)
    }
}

@Composable
private fun CountdownVoicesCard(activity: MainActivity, s: AppSettings, up: UpS) {
    val scope = rememberCoroutineScope()
    var recording by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    GlassCard {
        SectionTitle("Suara hitung mundur")
        Text("Rekam suaramu (atau teman) mengucapkan: sepuluh, sembilan, delapan, sampai satu, dengan jeda kira-kira satu detik di setiap angka. Aplikasi memotongnya otomatis.", color = Neon.Muted)
        Field("Nama suara (misalnya Suaraku, Suara Budi)", name) { name = it }
        if (!recording) NeonButton("Mulai rekam", Modifier.heightIn(min = 56.dp), icon = Icons.Filled.Mic) {
            activity.message.value = "Rekaman mulai setelah bunyi bip."
            scope.launch {
                delay(2500)
                runCatching { android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 80).startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 200) }
                delay(300)
                recording = CountdownSound.startRecording()
                if (!recording) activity.message.value = "Mikrofon tidak bisa dipakai. Periksa izin mikrofon."
            }
        } else NeonButton("Selesai rekam", Modifier.heightIn(min = 56.dp), brush = Neon.live, icon = Icons.Filled.Stop) {
            recording = false
            scope.launch {
                val (v, msg) = withContext(Dispatchers.IO) { CountdownSound.stopRecording(activity, name) }
                if (v != null) up { it.copy(countdownVoices = it.countdownVoices + v, countdownVoiceId = if (it.countdownVoiceId.isBlank()) "random" else it.countdownVoiceId) }
                activity.message.value = msg; name = ""
            }
        }
        GhostButton("Ambil dari file suara (misalnya pesan suara WhatsApp)", icon = Icons.Filled.LibraryMusic) {
            activity.pick(arrayOf("audio/*", "video/*")) { u ->
                scope.launch {
                    val (v, msg) = withContext(Dispatchers.IO) { CountdownSound.importFile(activity, u, name.ifBlank { displayNameOf(activity, u) }) }
                    if (v != null) up { it.copy(countdownVoices = it.countdownVoices + v) }
                    activity.message.value = msg; name = ""
                }
            }
        }
        ChoiceRow("Suara yang dipakai", listOf("random" to "Acak setiap live", "" to "Tanpa suara (dentuman saja)") + s.countdownVoices.map { it.id to it.name }, s.countdownVoiceId) { v -> up { it.copy(countdownVoiceId = v) } }
        s.countdownVoices.forEach { v ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Dengar ${v.name}", Modifier.weight(1f), Icons.Filled.PlayArrow) { CountdownSound.preview(v) }
                GhostButton("Hapus ${v.name}", Modifier.weight(1f), Icons.Filled.Delete) {
                    CountdownSound.delete(activity, v)
                    up { it.copy(countdownVoices = it.countdownVoices.filterNot { x -> x.id == v.id }, countdownVoiceId = if (it.countdownVoiceId == v.id) "random" else it.countdownVoiceId) }
                }
            }
        }
    }
}

// =========================================================================== Pengaturan: Adegan, video & presentasi
@Composable
fun MediaPage(activity: MainActivity, s: AppSettings, up: UpS) {
    GlassCard {
        SectionTitle("Adegan (${s.scenes.size})")
        Text("Adegan dibuat saat live (menu Alat, Simpan keadaan sekarang jadi adegan) atau lewat suara: simpan adegan ngobrol. Panggil dengan: adegan ngobrol.", color = Neon.Muted)
        s.scenes.forEach { sc ->
            fun set(f: (com.natan.streambynatan.data.SceneConfig) -> com.natan.streambynatan.data.SceneConfig) = up { st -> st.copy(scenes = st.scenes.map { if (it.id == sc.id) f(it) else it }) }
            GlassCard {
                Field("Nama adegan", sc.name) { v -> set { it.copy(name = v) } }
                ChoiceRow("Tampilan penuh", listOf("" to "Tidak ada", "presentation" to "Presentasi PDF terakhir", "qr" to "Kode QR Saweria", "offering" to "Info donasi", "starting_soon" to "Segera Dimulai", "pause" to "Jeda layar"), sc.full) { v -> set { it.copy(full = v) } }
                ChoiceRow("Overlay", listOf("" to "Tidak ada") + s.overlays.map { it.id to it.name }, sc.overlayId) { v -> set { it.copy(overlayId = v) } }
                GhostButton("Hapus adegan ${sc.name}", icon = Icons.Filled.Delete) { up { st -> st.copy(scenes = st.scenes.filterNot { it.id == sc.id }) } }
            }
        }
        if (s.rundown.isNotEmpty() && s.scenes.isNotEmpty()) {
            SectionTitle("Adegan otomatis per susunan acara")
            s.rundown.forEachIndexed { i, r ->
                ChoiceRow(r.title, listOf("" to "Tidak ada") + s.scenes.map { it.id to it.name }, r.sceneId) { v ->
                    up { st -> st.copy(rundown = st.rundown.mapIndexed { j, it -> if (j == i) it.copy(sceneId = v) else it }) }
                }
            }
        }
    }

    GlassCard {
        SectionTitle("Daftar video (${s.videos.size})")
        Text("Video diputar layar penuh dengan suara, lalu kembali ke kamera. Saat live: putar video lagu pembuka, putar video acak, putar video semua, hentikan video.", color = Neon.Muted)
        s.videos.forEach { v ->
            fun set(f: (PlayVideo) -> PlayVideo) = up { st -> st.copy(videos = st.videos.map { if (it.id == v.id) f(it) else it }) }
            GlassCard {
                Field("Nama video (untuk perintah suara)", v.name) { n -> set { it.copy(name = n) } }
                SwitchRow("Video sponsor", v.sponsor, "Dipakai saat jeda sponsor, tidak ikut putar acak") { b -> set { it.copy(sponsor = b) } }
                GhostButton("Hapus video ${v.name}", icon = Icons.Filled.Delete) { up { st -> st.copy(videos = st.videos.filterNot { it.id == v.id }) } }
            }
        }
        GhostButton("Tambah video dari galeri", icon = Icons.Filled.VideoLibrary) {
            activity.pick(arrayOf("video/*")) { u ->
                val n = displayNameOf(activity, u).ifBlank { "Video ${s.videos.size + 1}" }
                up { it.copy(videos = it.videos + PlayVideo("v_" + System.currentTimeMillis(), n, u.toString())) }
                activity.message.value = "Video $n ditambahkan."
            }
        }
        SectionTitle("Jadwal video")
        val vs = s.videoSchedule
        ChoiceRow("Putar otomatis setiap", listOf("0" to "Tidak", "10" to "10 menit", "15" to "15 menit", "20" to "20 menit", "30" to "30 menit", "60" to "1 jam"), vs.everyMinutes.toString()) { v -> up { it.copy(videoSchedule = it.videoSchedule.copy(everyMinutes = v.toInt())) } }
        ChoiceRow("Video terjadwal", listOf("" to "Acak") + s.videos.map { it.id to it.name }, vs.videoId) { v -> up { it.copy(videoSchedule = it.videoSchedule.copy(videoId = v)) } }
        SwitchRow("Putar satu video saat live dimulai", vs.atStart, "Setelah layar pembuka") { b -> up { it.copy(videoSchedule = it.videoSchedule.copy(atStart = b)) } }
    }

    GlassCard {
        SectionTitle("Presentasi PDF")
        Text("PDF bisa diambil dari mana saja di HP, juga saat live (menu Alat). " + if (s.presentation.uri.isNotBlank()) "File terakhir: ${s.presentation.name}." else "", color = Neon.Muted)
        GhostButton("Pilih file PDF", icon = Icons.Filled.PictureAsPdf) {
            activity.pick(arrayOf("application/pdf")) { u -> val n = displayNameOf(activity, u); up { it.copy(presentation = it.presentation.copy(uri = u.toString(), name = n)) }; activity.message.value = "PDF $n dipilih." }
        }
        SectionTitle("Bacakan PDF ke headset")
        SwitchRow("Pembaca PDF", s.features.pdfReader, "Tulisan halaman dibacakan pelan ke headsetmu, penonton tidak mendengar") { b -> up { it.copy(features = it.features.copy(pdfReader = b)) } }
        ChoiceRow("Kecepatan baca", listOf("0.6" to "Sangat pelan", "0.7" to "Pelan", "0.8" to "Agak pelan", "0.9" to "Sedang", "1.0" to "Normal"),
            String.format(java.util.Locale.US, "%.1f", s.presentation.readRate)) { v -> up { it.copy(presentation = it.presentation.copy(readRate = v.toFloat())) } }
        ChoiceRow("Cara membaca", listOf("follow" to "Ikuti aku: tunggu aku selesai mengucapkan", "continuous" to "Terus membaca dengan jeda"), s.presentation.readMode) { v -> up { it.copy(presentation = it.presentation.copy(readMode = v)) } }
        if (s.presentation.readMode == "continuous") ChoiceRow("Jeda antar kalimat", listOf("1.0" to "1 detik", "1.5" to "1,5 detik", "2.5" to "2,5 detik", "4.0" to "4 detik"),
            String.format(java.util.Locale.US, "%.1f", s.presentation.readGapSec)) { v -> up { it.copy(presentation = it.presentation.copy(readGapSec = v.toFloat())) } }
        SwitchRow("Wajahmu kecil di pojok", s.presentation.hostPip, "Berlaku saat ganti latar atau tamu menyala") { b -> up { it.copy(presentation = it.presentation.copy(hostPip = b)) } }
        ChoiceRow("Ganti halaman otomatis", listOf("0" to "Tidak", "10" to "Tiap 10 detik", "20" to "Tiap 20 detik", "30" to "Tiap 30 detik", "60" to "Tiap 1 menit"),
            s.presentation.autoSeconds.toString()) { v -> up { it.copy(presentation = it.presentation.copy(autoSeconds = v.toInt())) } }
    }
}


/** Tombol pembaca PDF (selama presentasi). */
@Composable
private fun PdfReadControls(reader: com.natan.streambynatan.features.PdfReader) {
    val s by Graph.settings.state.collectAsState()
    if (!s.features.pdfReader) return
    var reading by remember { mutableStateOf(reader.active) }
    var pos by remember { mutableStateOf("") }
    var paused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { reading = reader.active; paused = reader.paused; pos = if (reader.active && reader.total > 0) "Kalimat ${reader.index + 1} dari ${reader.total}" else ""; delay(700) } }
    SectionTitle("Bacakan ke headsetku")
    Text("Tulisan halaman dibacakan pelan ke headsetmu saja. " + if (s.presentation.readMode == "follow") "Setelah satu kalimat, aplikasi menunggu kamu selesai mengucapkannya." else "Kalimat dibacakan terus dengan jeda.", color = Neon.Muted)
    if (pos.isNotBlank()) Text(pos)
    if (!reading) NeonButton("Bacakan halaman ini", Modifier.heightIn(min = 56.dp), icon = Icons.Filled.RecordVoiceOver) { reader.startPage() }
    else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionTile("Ulangi kalimat", Icons.Filled.Replay, Modifier.weight(1f)) { reader.repeat() }
            ActionTile("Kalimat sebelumnya", Icons.Filled.SkipPrevious, Modifier.weight(1f)) { reader.back(1) }
            ActionTile("Kalimat berikutnya", Icons.Filled.SkipNext, Modifier.weight(1f)) { reader.next() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionTile("Ulangi paragraf", Icons.Filled.Subject, Modifier.weight(1f)) { reader.repeatParagraph() }
            ActionTile("Dari awal halaman", Icons.Filled.VerticalAlignTop, Modifier.weight(1f)) { reader.fromTop() }
            ActionTile(if (paused) "Lanjut baca" else "Jeda baca", if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, Modifier.weight(1f)) { if (reader.paused) reader.resume() else reader.pause(); paused = reader.paused }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Lebih pelan", Modifier.weight(1f), Icons.Filled.Remove) { reader.changeRate(-0.1f) }
            GhostButton("Lebih cepat", Modifier.weight(1f), Icons.Filled.Add) { reader.changeRate(0.1f) }
        }
        GhostButton("Berhenti membaca", icon = Icons.Filled.Stop) { reader.stop() }
    }
    Text("Perintah suara: bacakan halaman, ulangi (kalimat ini), kalimat sebelumnya, mundur dua kalimat, ulangi paragraf, ulangi dari lalu kata-katanya, ulangi dari awal, kalimat berikutnya, jeda baca, lanjut baca, baca lebih pelan, berhenti baca.", color = Neon.Muted)
}
