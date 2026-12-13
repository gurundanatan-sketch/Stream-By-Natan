package com.natan.streambynatan.ui

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.natan.streambynatan.accessibility.NataraControlService
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.AppSettings
import com.natan.streambynatan.data.SecureStore
import com.natan.streambynatan.features.Gallery
import com.natan.streambynatan.features.Gemini
import com.natan.streambynatan.features.StudioAi
import com.natan.streambynatan.live.LiveBus
import com.natan.streambynatan.ui.theme.Neon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private typealias AiUp = ((AppSettings) -> AppSettings) -> Unit

// =========================================================================== Pengaturan: Asisten AI & Gemini
@Composable
fun GeminiPage(activity: MainActivity, s: AppSettings, up: AiUp) {
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf(Graph.secure.get(SecureStore.GEMINI_API_KEY)) }
    var status by remember { mutableStateOf(if (Gemini.hasKey) "Kunci Gemini sudah tersimpan di HP ini." else "Kunci Gemini belum diisi.") }
    var showGuide by remember { mutableStateOf(!Gemini.hasKey) }
    var a11yOn by remember { mutableStateOf(NataraControlService.enabledInSettings(activity)) }
    var disclose by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { a11yOn = NataraControlService.enabledInSettings(activity); kotlinx.coroutines.delay(1500) } }
    val a = s.assistant
    fun setA(f: (com.natan.streambynatan.data.AssistantConfig) -> com.natan.streambynatan.data.AssistantConfig) = up { it.copy(assistant = f(it.assistant)) }

    if (disclose) AlertDialog(
        onDismissRequest = { disclose = false },
        title = { Text("Izin aksesibilitas (opsional)") },
        text = { Text("Natara Studio Live memakai layanan aksesibilitas HANYA untuk fitur asisten Hallo Natara: membaca tulisan di layar, lalu mengetuk, membuka, menggeser, dan mengetik sesuai perintah suaramu. Layanan ini hanya bekerja selama kamu sedang live; di luar live tidak membaca dan tidak melakukan apa pun. Saat kamu memberi perintah, daftar tulisan di layar dikirim ke Google Gemini memakai kunci API milikmu sendiri untuk menentukan langkahnya. Natara tidak menyimpan isi layarmu dan tidak mengirimnya ke server Natara. Kamu bisa mematikannya kapan saja di pengaturan Aksesibilitas HP.") },
        confirmButton = { TextButton(onClick = { disclose = false; NataraControlService.openSettings(activity) }) { Text("Setuju, buka pengaturan") } },
        dismissButton = { TextButton(onClick = { disclose = false }) { Text("Tidak sekarang") } },
    )

    GlassCard {
        SectionTitle("Gemini API key (punyamu sendiri)")
        Text("Setiap pengguna memakai kunci Gemini miliknya sendiri, gratis dari Google. Kunci disimpan terenkripsi hanya di HP ini: tidak dikirim ke server Natara, tidak disimpan di Firestore, dan tidak ikut cadangan.", color = Neon.Muted)
        Field("Gemini API key", key, secret = true) { key = it }
        NeonButton("Simpan dan uji kunci", icon = Icons.Filled.Key) {
            Graph.secure.put(SecureStore.GEMINI_API_KEY, key.trim())
            status = "Menguji kunci…"
            scope.launch {
                status = runCatching { Gemini.test(); "Kunci Gemini berhasil. Semua fitur AI siap dipakai." }.getOrElse { Gemini.friendly(it) }
                activity.message.value = status
            }
        }
        if (key.isNotBlank()) GhostButton("Hapus kunci dari HP ini", icon = Icons.Filled.Delete) {
            key = ""; Graph.secure.put(SecureStore.GEMINI_API_KEY, ""); status = "Kunci dihapus."
        }
        Text(status, color = Neon.Cyan, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        GhostButton(if (showGuide) "Sembunyikan panduan membuat kunci" else "Panduan lengkap membuat Gemini API key", icon = Icons.Filled.MenuBook) { showGuide = !showGuide }
        GhostButton("Buka aistudio.google.com/apikey", icon = Icons.Filled.OpenInNew) {
            runCatching { activity.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))) }
        }
    }
    if (showGuide) com.natan.streambynatan.ui.Guides.all.firstOrNull { it.id == "gemini_key" }?.steps?.forEachIndexed { i, (t, body) ->
        GlassCard {
            Text("Langkah ${i + 1}: $t", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(body, style = MaterialTheme.typography.bodyLarge)
        }
    }

    GlassCard {
        SectionTitle("Asisten Hallo Natara (hanya saat live)")
        SwitchRow("Asisten Hallo Natara saat live", a.enabled, "Panggil dengan ${a.wakePhrase}. Hanya merespons selama live; sebelum dan sesudah live diam walau dipanggil.") { v -> setA { it.copy(enabled = v) } }
        Field("Kata panggilan", a.wakePhrase) { v -> setA { it.copy(wakePhrase = v.ifBlank { "Hallo Natara" }) } }
        SwitchRow("Kontrol layar lewat suara", a.screenControl, "Ketuk, buka, geser, dan ketik apa saja di layar. Langsung dikerjakan tanpa kalimat basa-basi.") { v -> setA { it.copy(screenControl = v) } }
        Text(if (a11yOn) "Natara Kontrol layar: AKTIF di Aksesibilitas HP." else "Natara Kontrol layar: belum aktif di Aksesibilitas HP.", color = if (a11yOn) Neon.Cyan else Neon.Amber,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        GhostButton(if (a11yOn) "Buka pengaturan Aksesibilitas" else "Aktifkan Natara Kontrol layar", icon = Icons.Filled.Accessibility) {
            if (a11yOn) NataraControlService.openSettings(activity) else disclose = true
        }
        ChoiceRow("Suara asisten (Gemini)", Gemini.VOICES, a.voice) { v -> setA { it.copy(voice = v) } }
        Field("Gaya bicara", a.voiceStyle, singleLine = false) { v -> setA { it.copy(voiceStyle = v) } }
        ChoiceRow("Tetap bangun setelah perintah terakhir", listOf(30, 60, 120, 180, 300).map { "$it" to (if (it < 60) "$it detik" else "${it / 60} menit") }, "${a.awakeSec}") { v -> setA { it.copy(awakeSec = v.toInt()) } }
        SwitchRow("Bisa disela saat aku bicara", a.interruptOnSpeech, "Jawaban asisten berhenti begitu kamu bicara.") { v -> setA { it.copy(interruptOnSpeech = v) } }
        SwitchRow("Bacaan layar dijeda saat aku bernarasi", a.pauseOnNarration, "Kalau kamu ikut membaca, bacaan jalan terus. Kalau kamu bercerita sendiri, bacaan berhenti sejenak dan menunggu sampai kamu bilang lanjut baca.") { v -> setA { it.copy(pauseOnNarration = v) } }
        GhostButton("Coba suara asisten", icon = Icons.Filled.RecordVoiceOver) {
            scope.launch {
                val r = runCatching { Gemini.tts("Hai! Aku Natara. Literally siap nemenin live kamu hari ini, let's go!", a.voice, a.voiceStyle) }
                r.onSuccess { (pcm, rate) -> com.natan.streambynatan.audio.AssistantVoice(Graph.mixer).play(pcm, rate, toViewers = false) }
                    .onFailure { activity.message.value = Gemini.friendly(it) }
            }
        }
        Text("Cara pakai: ucapkan Hallo Natara untuk membangunkan. Selama bangun, perintah berikutnya tidak perlu diawali Hallo Natara. Asisten tidur lagi otomatis, atau ucapkan Natara tidur. Tembus: penonton ikut mendengar suara asisten. Pribadi: kembali hanya ke headset.", color = Neon.Muted)
        Text("Membacakan layar: bacakan layar, atau bacakan layar mulai dari lalu kata-katanya, paragraf ketiga, bagian bawah. Saat membaca: jeda, lanjut baca, ulangi, ulangi paragraf, ulangi dari lalu kata-katanya, mundur, lewati, baca dari awal, baca ulang layar setelah menggeser, berhenti baca.", color = Neon.Muted)
    }

    GlassCard {
        SectionTitle("Gemini untuk saran B-roll")
        SwitchRow("Saran B-roll lebih tepat dari Gemini", a.geminiBroll, "Gemini hanya dipanggil saat kamu mengucapkan kata pemicu, supaya kuota hemat. Saran B-roll biasa tetap jalan.") { v -> setA { it.copy(geminiBroll = v) } }
        Field("Kata/frasa pemicu (pisahkan dengan koma)", a.brollTriggers, singleLine = false) { v -> setA { it.copy(brollTriggers = v) } }
    }
}

// =========================================================================== Pengaturan: Studio AI
@Composable
fun StudioAiPage(activity: MainActivity, s: AppSettings, up: AiUp) {
    val scope = rememberCoroutineScope()
    var prompt by remember { mutableStateOf("") }
    var rw by remember { mutableStateOf("16") }
    var rh by remember { mutableStateOf("9") }
    var subject by remember { mutableStateOf<Uri?>(null) }
    var commentId by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<StudioAi.Thumb?>(null) }
    var topic by remember { mutableStateOf("") }
    var extra by remember { mutableStateOf("") }
    var titles by remember { mutableStateOf<StudioAi.TitleSet?>(null) }
    var chosenTitle by remember { mutableStateOf("") }

    if (!Gemini.hasKey) GlassCard {
        Text("Isi Gemini API key dulu di Pengaturan, Asisten AI dan Gemini.", color = Neon.Amber)
    }
    if (busy.isNotBlank()) Text(busy, color = Neon.Cyan, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })

    // ---------------- thumbnail
    GlassCard {
        SectionTitle("Thumbnail AI")
        Text("Thumbnail estetik, elegan, dan sinematik dari gambaranmu.", color = Neon.Muted)
        Field("Gambaran thumbnail (contoh: aku tersenyum di studio podcast, lampu neon ungu, tulisan BEDAH KOMENTAR)", prompt, singleLine = false, minLines = 3) { prompt = it }
        ChoiceRow("Ukuran", StudioAi.ratios.map { "${it.first}:${it.second}" to it.third } + ("custom" to "Ukuran bebas"),
            StudioAi.ratios.firstOrNull { "${it.first}" == rw && "${it.second}" == rh }?.let { "${it.first}:${it.second}" } ?: "custom") { v ->
            if (v != "custom") { rw = v.substringBefore(':'); rh = v.substringAfter(':') }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Lebar", rw, Modifier.weight(1f), number = true) { rw = it.filter(Char::isDigit).take(4) }
            Field("Tinggi", rh, Modifier.weight(1f), number = true) { rh = it.filter(Char::isDigit).take(4) }
        }
        Text("Foto orang (opsional): " + if (subject == null) "belum dipilih" else "sudah dipilih. Wajah dipertahankan, hanya dibuat lebih rapi dan sinematik.", color = Neon.Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton(if (subject == null) "Pilih foto orang" else "Ganti foto orang", Modifier.weight(1f), Icons.Filled.Face) { activity.pick(arrayOf("image/*")) { subject = it } }
            if (subject != null) GhostButton("Tanpa foto orang", Modifier.weight(1f), Icons.Filled.Close) { subject = null }
        }
        val comments = s.reviewComments
        if (comments.isNotEmpty()) {
            ChoiceRow("Komentar review di tengah bawah (opsional)", listOf("" to "Tanpa komentar") + comments.mapIndexed { i, c ->
                c.id to "Komentar ${i + 1}: ${c.account.ifBlank { "tanpa nama" }}, ${c.text.take(70)}"
            }, commentId) { commentId = it }
        } else Text("Untuk konten review komentar: tambahkan screenshot komentar dulu di Pengaturan, Review komentar, lalu pilih di sini.", color = Neon.Muted)
        NeonButton(if (busy.isBlank()) "Buat thumbnail" else "Sedang membuat…", Modifier.heightIn(min = 56.dp), icon = Icons.Filled.AutoAwesome, enabled = busy.isBlank()) {
            val w = rw.toIntOrNull()?.coerceIn(1, 9999) ?: 16; val h = rh.toIntOrNull()?.coerceIn(1, 9999) ?: 9
            if (prompt.isBlank()) { activity.message.value = "Tulis gambaran thumbnail dulu."; return@NeonButton }
            busy = "Membuat thumbnail, biasanya 15 sampai 40 detik…"
            scope.launch {
                runCatching { StudioAi.thumbnail(activity, prompt, w, h, subject, comments.firstOrNull { it.id == commentId }, s.reviewDisplay.blurIdentity) }
                    .onSuccess { result = it; activity.message.value = "Thumbnail jadi. " + it.description }
                    .onFailure { activity.message.value = Gemini.friendly(it) }
                busy = ""
            }
        }
    }
    result?.let { r ->
        GlassCard {
            SectionTitle("Hasil thumbnail")
            val bmp = remember(r.file) { android.graphics.BitmapFactory.decodeByteArray(r.bytes, 0, r.bytes.size) }
            bmp?.let { androidx.compose.foundation.Image(it.asImageBitmap(), contentDescription = "Thumbnail: " + r.description.ifBlank { prompt }, modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)) }
            if (r.description.isNotBlank()) Text(r.description, style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Simpan ke Galeri", Modifier.weight(1f), Icons.Filled.Download) {
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { Gallery.saveBytes(activity, r.bytes, "thumbnail_${System.currentTimeMillis()}") }
                        activity.message.value = if (ok) "Thumbnail disimpan di Galeri, folder Natara Studio." else "Gagal menyimpan ke Galeri."
                    }
                }
                GhostButton("Pakai untuk siaran YouTube", Modifier.weight(1f), Icons.Filled.Image) {
                    StudioAi.applyThumbnail(r.file)
                    activity.message.value = "Thumbnail dipakai untuk siaran YouTube berikutnya."
                }
            }
            if (LiveBus.stats.value.isLive && s.youtubeVideoId.isNotBlank()) GhostButton("Pasang ke siaran YouTube yang sedang live", icon = Icons.Filled.Upload) {
                scope.launch {
                    activity.message.value = runCatching { Graph.ytApi.setThumbnail(s.youtubeVideoId, r.bytes, "image/jpeg"); "Thumbnail siaran YouTube diganti." }
                        .getOrElse { "Gagal mengganti thumbnail: ${it.message}" }
                }
            }
        }
    }

    // ---------------- judul & deskripsi
    GlassCard {
        SectionTitle("Judul & deskripsi YouTube")
        Text("Judul dibuat untuk menahan penonton (retensi), selalu paling banyak 100 karakter.", color = Neon.Muted)
        Field("Topik live atau video", topic, singleLine = false, minLines = 2) { topic = it }
        Field("Catatan tambahan (opsional: target penonton, gaya, kata kunci)", extra, singleLine = false) { extra = it }
        NeonButton(if (busy.isBlank()) "Buat judul dan deskripsi" else "Tunggu…", Modifier.heightIn(min = 56.dp), icon = Icons.Filled.Title, enabled = busy.isBlank()) {
            if (topic.isBlank()) { activity.message.value = "Tulis topiknya dulu."; return@NeonButton }
            busy = "Membuat judul dan deskripsi…"
            scope.launch {
                runCatching { StudioAi.titles(topic, extra) }
                    .onSuccess { titles = it; chosenTitle = it.titles.firstOrNull().orEmpty(); activity.message.value = "${it.titles.size} judul siap. Pilih salah satu." }
                    .onFailure { activity.message.value = Gemini.friendly(it) }
                busy = ""
            }
        }
    }
    titles?.let { t ->
        GlassCard {
            SectionTitle("Pilihan judul")
            ChoiceRow("Judul", t.titles.map { it to "$it (${it.length} karakter)" }, chosenTitle) { chosenTitle = it }
            Field("Judul terpilih (bisa diubah, maks 100 karakter)", chosenTitle) { chosenTitle = it.take(100) }
            Text("${chosenTitle.length} dari 100 karakter", color = Neon.Muted)
            Field("Deskripsi", t.description, singleLine = false, minLines = 4) { v -> titles = t.copy(description = v) }
            if (t.tags.isNotEmpty()) Text("Tag: " + t.tags.joinToString(", "), color = Neon.Muted)
            NeonButton("Pakai untuk siaran YouTube", icon = Icons.Filled.Check) {
                val title = StudioAi.clampTitle(chosenTitle)
                up { it.copy(ytBroadcast = it.ytBroadcast.copy(title = title, description = t.description, tags = if (t.tags.isEmpty()) it.ytBroadcast.tags else t.tags)) }
                activity.message.value = "Judul, deskripsi, dan tag dipakai untuk siaran YouTube berikutnya."
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Salin judul", Modifier.weight(1f), Icons.Filled.ContentCopy) { copy(activity, StudioAi.clampTitle(chosenTitle)) }
                GhostButton("Salin deskripsi", Modifier.weight(1f), Icons.Filled.ContentCopy) { copy(activity, t.description) }
            }
        }
    }
}

private fun copy(activity: MainActivity, text: String) {
    val cm = activity.getSystemService(android.content.ClipboardManager::class.java)
    cm?.setPrimaryClip(android.content.ClipData.newPlainText("Natara", text))
    activity.message.value = "Disalin."
}
