package com.natan.streambynatan.ui

import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.AppSettings
import com.natan.streambynatan.data.BotCommand
import com.natan.streambynatan.data.ProductItem
import com.natan.streambynatan.features.AppLock
import com.natan.streambynatan.features.LiveBrain
import com.natan.streambynatan.features.Plugins
import com.natan.streambynatan.features.ViewerMemory
import com.natan.streambynatan.live.LiveBus
import com.natan.streambynatan.live.LiveEngine
import com.natan.streambynatan.ui.theme.Neon
import java.util.Calendar

private typealias Upd = ((AppSettings) -> AppSettings) -> Unit

// =========================================================================== layar kunci
@Composable
fun LockScreen(activity: MainActivity) {
    val lock = Graph.settings.current.appLock
    var secret by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    fun bio() {
        if (AppLock.biometricProblem(activity) != null) return
        AppLock.prompt(activity, onOk = { activity.unlocked() }, onFail = { error = "$it Pakai ${if (lock.method == "password") "kata sandi" else "PIN"}." })
    }
    LaunchedEffect(Unit) { if (lock.method == "biometric") bio() }
    ScreenColumn {
        Text("Aplikasi terkunci", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        Text("Buka dengan " + when (lock.method) { "biometric" -> "sidik jari atau wajah, atau PIN cadangan"; "password" -> "kata sandi"; else -> "PIN" } + ".", color = Neon.Muted)
        if (lock.method == "biometric") NeonButton("Pakai sidik jari atau wajah", Modifier.heightIn(min = 64.dp), icon = Icons.Filled.Fingerprint) { bio() }
        val isPin = lock.method != "password"
        OutlinedTextField(secret, { secret = it; error = "" }, label = { Text(if (isPin) "PIN" else "Kata sandi") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = if (isPin) KeyboardType.NumberPassword else KeyboardType.Password),
            modifier = Modifier.fillMaxWidth())
        NeonButton("Buka", icon = Icons.Filled.LockOpen) {
            if (AppLock.check(secret, lock.salt, lock.secretHash)) { secret = ""; activity.unlocked() }
            else { error = "Salah. Coba lagi."; secret = ""; activity.message.value = "PIN atau kata sandi salah." }
        }
        if (error.isNotBlank()) Text(error, color = Neon.Amber)
    }
}

// =========================================================================== Pengaturan: Kunci Aplikasi
@Composable
fun AppLockPage(activity: MainActivity, s: AppSettings, up: Upd) {
    val lock = s.appLock
    var method by remember { mutableStateOf(lock.method) }
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    GlassCard {
        SectionTitle("Kunci Aplikasi")
        Text("Bawaan mati. Kalau dinyalakan, aplikasi minta dibuka setiap kali dibuka lagi. Saat live berjalan, aplikasi tidak dikunci supaya tidak mengganggu.", color = Neon.Muted)
        Text(if (lock.enabled) "Status: menyala (" + when (lock.method) { "biometric" -> "sidik jari / wajah"; "password" -> "kata sandi"; else -> "PIN" } + ")" else "Status: mati")
        ChoiceRow("Cara membuka", listOf("biometric" to "Sidik jari atau wajah", "pin" to "PIN angka", "password" to "Kata sandi"), method) { method = it }
        if (method == "biometric") AppLock.biometricProblem(activity)?.let { Text(it, color = Neon.Amber) }
        val isPin = method != "password"
        Text(if (method == "biometric") "Buat PIN cadangan, dipakai kalau sidik jari gagal." else if (isPin) "Buat PIN, minimal 4 angka." else "Buat kata sandi, minimal 6 huruf.", color = Neon.Muted)
        val kb = KeyboardOptions(keyboardType = if (isPin) KeyboardType.NumberPassword else KeyboardType.Password)
        OutlinedTextField(a, { a = it }, label = { Text(if (isPin) "PIN baru" else "Kata sandi baru") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = kb, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(b, { b = it }, label = { Text("Ulangi") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = kb, modifier = Modifier.fillMaxWidth())
        NeonButton(if (lock.enabled) "Simpan perubahan kunci" else "Nyalakan Kunci Aplikasi", icon = Icons.Filled.Lock) {
            val min = if (isPin) 4 else 6
            when {
                a.length < min -> activity.message.value = if (isPin) "PIN minimal 4 angka." else "Kata sandi minimal 6 huruf."
                isPin && !a.all { it.isDigit() } -> activity.message.value = "PIN hanya angka."
                a != b -> activity.message.value = "Isian kedua tidak sama."
                method == "biometric" && AppLock.biometricProblem(activity) != null -> activity.message.value = AppLock.biometricProblem(activity)
                else -> {
                    val salt = AppLock.newSalt()
                    up { it.copy(appLock = it.appLock.copy(enabled = true, method = method, salt = salt, secretHash = AppLock.hash(a, salt))) }
                    a = ""; b = ""
                    activity.message.value = "Kunci Aplikasi menyala."
                }
            }
        }
        ChoiceRow("Kunci lagi setelah ditinggal", listOf("0" to "Langsung", "30" to "30 detik", "120" to "2 menit", "600" to "10 menit"), lock.afterSeconds.toString()) { v ->
            up { it.copy(appLock = it.appLock.copy(afterSeconds = v.toInt())) }
        }
        if (lock.enabled) GhostButton("Matikan Kunci Aplikasi", icon = Icons.Filled.LockOpen) {
            if (method == "biometric" && AppLock.biometricProblem(activity) == null) {
                AppLock.prompt(activity, onOk = { up { it.copy(appLock = it.appLock.copy(enabled = false)) }; activity.message.value = "Kunci Aplikasi mati." }, onFail = { activity.message.value = it })
            } else if (AppLock.check(a, lock.salt, lock.secretHash)) {
                up { it.copy(appLock = it.appLock.copy(enabled = false)) }; a = ""; activity.message.value = "Kunci Aplikasi mati."
            } else activity.message.value = "Untuk mematikan, isi PIN atau kata sandi lama di kolom pertama dulu."
        }
    }
}

// =========================================================================== Pengaturan: Penonton & jualan
@Composable
fun AudiencePage(activity: MainActivity, s: AppSettings, up: Upd) {
    val f = s.features
    fun feat(block: (com.natan.streambynatan.data.FeatureToggles) -> com.natan.streambynatan.data.FeatureToggles) = up { it.copy(features = block(it.features)) }

    GlassCard {
        SectionTitle("Bot perintah di komentar")
        SwitchRow("Bot perintah", f.bot, "Penonton mengetik !perintah, !tanya, !doa, !salam, atau perintah buatanmu") { v -> feat { it.copy(bot = v) } }
        SwitchRow("Jawaban bot diucapkan di siaran", f.botTikTokSpeak, "Untuk penonton YouTube dan TikTok. Bot tidak menulis di chat YouTube supaya kuota YouTube hemat.") { v -> feat { it.copy(botTikTokSpeak = v) } }
        Text("Bawaan: !perintah (daftar perintah), !tanya (masuk antrean pertanyaan), !doa (permohonan doa), !salam (kartu ucapan), !ultah (kartu ulang tahun), !beli (pesan produk). {nama} diganti nama penonton.", color = Neon.Muted)
        s.botCommands.forEachIndexed { i, c ->
            fun set(n: BotCommand) = up { st -> st.copy(botCommands = st.botCommands.mapIndexed { j, x -> if (j == i) n else x }) }
            GlassCard {
                Field("Perintah (diawali !)", c.trigger) { v -> set(c.copy(trigger = if (v.startsWith("!") || v.isBlank()) v.trim() else "!" + v.trim())) }
                Field("Balasan", c.reply, singleLine = false) { v -> set(c.copy(reply = v)) }
                GhostButton("Hapus perintah ${c.trigger}", icon = Icons.Filled.Delete) { up { st -> st.copy(botCommands = st.botCommands.filterIndexed { j, _ -> j != i }) } }
            }
        }
        GhostButton("Tambah perintah bot", icon = Icons.Filled.Add) { up { it.copy(botCommands = it.botCommands + BotCommand("!jadwal", "Live setiap Minggu jam 7 malam, {nama}.")) } }
    }

    GlassCard {
        SectionTitle("Tampilan untuk penonton")
        SwitchRow("Animasi notifikasi", f.alerts, "Kartu berkilau saat ada follow, subscribe, hadiah, Super Chat, member") { v -> feat { it.copy(alerts = v) } }
        SwitchRow("Hati beterbangan", f.flyingHearts, "Muncul di kanan bawah saat penonton menyukai live") { v -> feat { it.copy(flyingHearts = v) } }
        SwitchRow("Momen perayaan", f.celebration, "Konfeti & tulisan besar saat target tercapai, atau ucapkan: ayo rayakan") { v -> feat { it.copy(celebration = v) } }
        SwitchRow("Kartu ucapan & ulang tahun", f.greetingCards, "!salam, !ultah, dan donasi yang menyebut ulang tahun jadi kartu cantik") { v -> feat { it.copy(greetingCards = v) } }
    }

    GlassCard {
        SectionTitle("Bar target")
        SwitchRow("Bar target di layar", f.goalBar, "Bar berkilau di atas layar, terisi sesuai angka live") { v -> feat { it.copy(goalBar = v) } }
        Field("Judul target", s.goal.title) { v -> up { it.copy(goal = it.goal.copy(title = v)) } }
        ChoiceRow("Yang dihitung", listOf("likes" to "Like", "coins" to "Koin TikTok", "viewers" to "Penonton", "follows" to "Follow & subscribe", "comments" to "Komentar", "donations" to "Donasi (rupiah)"), s.goal.metric) { v -> up { it.copy(goal = it.goal.copy(metric = v)) } }
        NumberField("Angka target", s.goal.target.toInt()) { v -> up { it.copy(goal = it.goal.copy(target = v.toLong().coerceAtLeast(1))) } }
    }

    GlassCard {
        SectionTitle("Produk untuk jualan live (${s.products.size})")
        SwitchRow("Kartu produk", f.productCards, "Ucapkan: tampilkan produk lalu nama atau kodenya. Penonton memesan dengan !beli kode") { v -> feat { it.copy(productCards = v) } }
        s.products.forEach { p ->
            fun set(n: ProductItem) = up { st -> st.copy(products = st.products.map { if (it.id == p.id) n else it }) }
            GlassCard {
                Field("Nama produk", p.name) { v -> set(p.copy(name = v)) }
                Field("Harga (contoh Rp50.000)", p.price) { v -> set(p.copy(price = v)) }
                Field("Kode pesan (contoh A1)", p.code) { v -> set(p.copy(code = v.trim().replace(" ", ""))) }
                Field("Keterangan singkat (opsional)", p.note) { v -> set(p.copy(note = v)) }
                GhostButton(if (p.image.isBlank()) "Pilih foto produk" else "Ganti foto produk", icon = Icons.Filled.Image) {
                    activity.pick(arrayOf("image/*")) { u -> set(p.copy(image = u.toString())) }
                }
                GhostButton("Hapus produk ${p.name}", icon = Icons.Filled.Delete) { up { st -> st.copy(products = st.products.filterNot { it.id == p.id }) } }
            }
        }
        GhostButton("Tambah produk", icon = Icons.Filled.AddShoppingCart) {
            up { it.copy(products = it.products + ProductItem("p_" + System.currentTimeMillis(), "Produk ${it.products.size + 1}", code = "A${it.products.size + 1}")) }
        }
    }

    GlassCard {
        SectionTitle("Polling & kuis")
        SwitchRow("Hasil dibisikkan ke headsetmu", f.pollResultsWhisper, "Semua pilihan dan jumlah suaranya") { v -> feat { it.copy(pollResultsWhisper = v) } }
        SwitchRow("Hasil diumumkan ke penonton", f.pollResultsPublic, "Pemenang polling & juara kuis dibacakan") { v -> feat { it.copy(pollResultsPublic = v) } }
    }
}

// =========================================================================== Pengaturan: Kecerdasan & sistem
@Composable
fun SmartPage(activity: MainActivity, s: AppSettings, up: Upd) {
    val f = s.features
    fun feat(block: (com.natan.streambynatan.data.FeatureToggles) -> com.natan.streambynatan.data.FeatureToggles) = up { it.copy(features = block(it.features)) }

    GlassCard {
        SectionTitle("Bisikan pintar")
        SwitchRow("Laporan suasana berkala", f.moodReport, "Ramai atau sepi, komentar naik atau turun, penonton bertambah") { v -> feat { it.copy(moodReport = v) } }
        ChoiceRow("Laporan suasana setiap", listOf("5" to "5 menit", "10" to "10 menit", "15" to "15 menit", "30" to "30 menit"), s.moodEveryMinutes.toString()) { v -> up { it.copy(moodEveryMinutes = v.toInt()) } }
        SwitchRow("Keluhan teknis penonton", f.techComplaints, "Langsung dibisikkan kalau penonton bilang suara kecil, patah-patah, gelap, atau bergema") { v -> feat { it.copy(techComplaints = v) } }
        SwitchRow("Ringkasan otomatis untuk penonton baru", f.newViewerSummary, "Dibacakan ke penonton saat banyak yang baru bergabung, paling sering 10 menit sekali") { v -> feat { it.copy(newViewerSummary = v) } }
    }

    GlassCard {
        SectionTitle("Pelatih bicara (bawaan mati)")
        Text("Bisikan singkat ke headsetmu, penonton tidak mendengar. Paling sering sekali dalam beberapa menit.", color = Neon.Muted)
        SwitchRow("Kecepatan bicara", f.coachSpeed, "Bisikan: pelan sedikit") { v -> feat { it.copy(coachSpeed = v) } }
        SwitchRow("Kekerasan suara", f.coachVolume, "Bisikan: suaramu kecil, dekatkan mikrofon") { v -> feat { it.copy(coachVolume = v) } }
        SwitchRow("Diam terlalu lama", f.coachSilence, "Bisikan setelah 10 detik hening (tidak saat video, musik, atau tamu tampil)") { v -> feat { it.copy(coachSilence = v) } }
    }

    MemoryCard(activity, s, up)

    GlassCard {
        SectionTitle("Perintah suara")
        SwitchRow("Beberapa perintah dalam satu kalimat", f.multiCommand, "Contoh: pindah ke kamera belakang lalu musik 30 persen") { v -> feat { it.copy(multiCommand = v) } }
        VoicePracticeCard(activity, s)
    }

    GlassCard {
        SectionTitle("Subtitle terjemahan")
        SwitchRow("Terjemahkan ucapanmu", f.subtitleTranslate, "Baris kedua subtitle berisi terjemahan. Subtitle harus menyala") { v -> feat { it.copy(subtitleTranslate = v, subtitles = if (v) true else it.subtitles) } }
        ChoiceRow("Bahasa terjemahan", listOf("en" to "Inggris", "ms" to "Melayu", "zh" to "Mandarin", "ja" to "Jepang", "ko" to "Korea", "ar" to "Arab", "es" to "Spanyol", "nl" to "Belanda"), s.subtitleLanguage) { v -> up { it.copy(subtitleLanguage = v) } }
        Text("Model terjemahan diunduh sekali (sekitar 30 MB), setelah itu bekerja tanpa internet tambahan.", color = Neon.Muted)
    }

    GlassCard {
        SectionTitle("Rekaman & YouTube")
        SwitchRow("Klip sorotan otomatis", f.highlights, "Momen ramai, banjir like, hadiah besar, atau ucapkan: tandai momen") { v -> feat { it.copy(highlights = v) } }
        SwitchRow("Bab YouTube otomatis", f.ytChapters, "Setelah live, daftar bab (acara, adegan, video, presentasi) ditulis ke deskripsi video") { v -> feat { it.copy(ytChapters = v) } }
    }

    GlassCard {
        SectionTitle("Koneksi")
        SwitchRow("Tanya dulu sebelum lanjut live", f.reconnectConfirm, "Kalau internet putus lebih dari 20 detik, siaran masuk Siaga. Saat internet kembali, kamu ditanya: lanjutkan live?") { v -> feat { it.copy(reconnectConfirm = v) } }
        SwitchRow("Pindah ke data seluler otomatis", f.mobileDataGuard, "Kalau Wi-Fi tidak ada internet, siaran pindah ke data seluler dan pemakaiannya dihitung") { v -> feat { it.copy(mobileDataGuard = v) } }
        ChoiceRow("Batas data seluler per live", listOf("0" to "Tanpa batas", "500" to "500 MB", "1000" to "1 GB", "1500" to "1,5 GB", "3000" to "3 GB", "5000" to "5 GB"), s.mobileDataLimitMB.toString()) { v -> up { it.copy(mobileDataLimitMB = v.toInt()) } }
        Text("Saat batas tercapai, kualitas video diturunkan dan kamu diberi tahu lewat bisikan.", color = Neon.Muted)
    }

    GlassCard {
        SectionTitle("Saran tema musiman")
        SwitchRow("Sarankan tema sesuai bulan", f.themeSuggest, "Muncul di halaman Live, bisa diterima atau ditolak") { v -> feat { it.copy(themeSuggest = v) } }
    }
}

@Composable
private fun MemoryCard(activity: MainActivity, s: AppSettings, up: Upd) {
    var list by remember { mutableStateOf(ViewerMemory.all()) }
    GlassCard {
        SectionTitle("Ingatan penonton (${list.size})")
        SwitchRow("Ingat cerita penonton", s.features.viewerMemory, "Misalnya \"aku dari Medan\". Saat dia datang lagi, kamu dibisiki. Disimpan hanya di HP ini") { v -> up { it.copy(features = it.features.copy(viewerMemory = v)) } }
        list.take(30).forEach { e ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(e.name, style = MaterialTheme.typography.titleSmall)
                    Text(e.facts.joinToString(", "), color = Neon.Muted)
                }
                GhostButton("Hapus ingatan ${e.name}", icon = Icons.Filled.Delete) { ViewerMemory.delete(e.key); list = ViewerMemory.all() }
            }
        }
        if (list.size > 30) Text("Dan ${list.size - 30} penonton lain.", color = Neon.Muted)
        if (list.isNotEmpty()) GhostButton("Hapus semua ingatan penonton", icon = Icons.Filled.DeleteSweep) { ViewerMemory.clear(); list = ViewerMemory.all(); activity.message.value = "Semua ingatan penonton dihapus." }
    }
}

// =========================================================================== mode latihan perintah suara
@Composable
private fun VoicePracticeCard(activity: MainActivity, s: AppSettings) {
    var listening by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    val recognizer = remember { runCatching { SpeechRecognizer.createSpeechRecognizer(activity) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { runCatching { recognizer?.destroy() } } }

    fun explain(text: String): String {
        val joiners = Regex("\\s+(?:lalu|terus|kemudian|habis itu|setelah itu|sesudah itu|sekalian|sambil)\\s+")
        val parts = if (s.features.multiCommand) text.split(joiners).filter { it.isNotBlank() } else listOf(text)
        val found = parts.mapNotNull { p -> LiveBrain.match(p, s.voiceCommands)?.let { (a, rest) -> (actionLabels[a] ?: a) + if (rest.isNotBlank()) " ($rest)" else "" } }
        return "Terdengar: \"$text\". " + if (found.isEmpty()) "Tidak ada perintah yang cocok. Coba kalimat dari daftar Perintah suara." else "Perintah: " + found.joinToString(", lalu ") + "."
    }

    Text("Mode latihan: ucapkan perintah, aplikasi memberi tahu perintah apa yang terdengar tanpa menjalankannya.", color = Neon.Muted)
    NeonButton(if (listening) "Mendengarkan…" else "Latihan perintah suara", Modifier.heightIn(min = 56.dp), icon = Icons.Filled.RecordVoiceOver) {
        val r = recognizer ?: run { activity.message.value = "Pengenal suara tidak tersedia di HP ini."; return@NeonButton }
        if (listening) return@NeonButton
        listening = true
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onError(error: Int) {
                listening = false
                result = "Tidak terdengar apa-apa. Tekan lagi lalu bicara."
                activity.message.value = result
            }
            override fun onResults(results: Bundle?) {
                listening = false
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                result = if (text.isBlank()) "Tidak terdengar apa-apa." else explain(text)
                activity.message.value = result
            }
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
        // jeda sebentar supaya suara TalkBack tidak ikut terdengar
        activity.window.decorView.postDelayed({ runCatching { r.startListening(i) }.onFailure { listening = false } }, 1200)
    }
    if (result.isNotBlank()) Text(result)
}

// =========================================================================== saran tema musiman
@Composable
fun ThemeSuggestCard() {
    val s by Graph.settings.state.collectAsState()
    if (!s.features.themeSuggest) return
    val cal = Calendar.getInstance()
    val month = cal.get(Calendar.MONTH) + 1
    val theme = Plugins.all(Plugins.Kind.THEME).firstOrNull { it.data.optInt("month", 0) == month } ?: return
    val key = "${theme.id}-${cal.get(Calendar.YEAR)}"
    if (s.seasonalTheme == theme.id || s.dismissedThemeSuggest == key) return
    GlassCard {
        Text("Saran tema: ${theme.name}", style = MaterialTheme.typography.titleMedium)
        Text("Bulan ini cocok memakai hiasan tema ${theme.name} di siaran. Mau dipakai?", color = Neon.Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Pakai tema ${theme.name}", Modifier.weight(1f), Icons.Filled.AutoAwesome) { Graph.settings.update { it.copy(seasonalTheme = theme.id) } }
            GhostButton("Tidak, terima kasih", Modifier.weight(1f), Icons.Filled.Close) { Graph.settings.update { it.copy(dismissedThemeSuggest = key) } }
        }
    }
}

// =========================================================================== saat live (menu Alat)
@Composable
fun AudienceLiveTools(activity: MainActivity, engine: LiveEngine?) {
    val brain = runCatching { engine?.brain }.getOrNull() ?: return
    val s by Graph.settings.state.collectAsState()
    val stats by LiveBus.stats.collectAsState()
    if (stats.standby && engine?.droppedLive == true) {
        SectionTitle("Internet sempat putus")
        Text("Siaran sedang Siaga. Kalau internet sudah stabil, lanjutkan live.", color = Neon.Muted)
        NeonButton("Lanjutkan live", Modifier.heightIn(min = 64.dp), brush = Neon.live, icon = Icons.Filled.PlayArrow) { engine?.resumeAfterDrop() }
    }
    SectionTitle("Penonton")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile("Rayakan", Icons.Filled.AutoAwesome, Modifier.weight(1f)) { brain.audience.celebrate() }
        ActionTile("Penonton setia", Icons.Filled.EmojiEvents, Modifier.weight(1f)) { brain.audience.showLoyalBoard() }
        ActionTile("Sambut yang baru", Icons.Filled.EmojiPeople, Modifier.weight(1f)) { brain.insight.summaryForNewViewers() }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile("Suasana live", Icons.Filled.Insights, Modifier.weight(1f)) { brain.insight.moodReport() }
        ActionTile("Tandai momen", Icons.Filled.Star, Modifier.weight(1f)) { brain.insight.highlight("Ditandai host"); activity.message.value = "Momen ditandai." }
        ActionTile("Doa (${brain.prayers.size})", Icons.Filled.Favorite, Modifier.weight(1f)) { brain.readNextPrayer() }
    }
    if (s.products.isNotEmpty()) {
        SectionTitle("Jualan (${brain.audience.orders.size} pesanan)")
        s.products.forEach { p -> GhostButton("Tampilkan ${p.name} ${p.price}", icon = Icons.Filled.LocalOffer) { brain.audience.showProduct(p) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Tutup produk", Modifier.weight(1f), Icons.Filled.Close) { brain.audience.hideProduct() }
            GhostButton("Bacakan pesanan", Modifier.weight(1f), Icons.Filled.ReceiptLong) { brain.audience.readOrders() }
        }
        brain.audience.orders.takeLast(5).forEach { o -> Text("🛒 ${o.name}: ${o.product}" + if (o.note.isNotBlank()) " (${o.note})" else "", color = Neon.Muted) }
    }
}

// =========================================================================== Pengaturan: Review komentar
@Composable
fun ReviewPage(activity: MainActivity, s: AppSettings, up: Upd) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf("") }
    /** Screenshot yang berisi beberapa komentar: dipilih dulu mana yang dipakai. */
    var chooseQueue by remember { mutableStateOf<List<List<com.natan.streambynatan.data.ReviewComment>>>(emptyList()) }
    val list = s.reviewComments
    chooseQueue.firstOrNull()?.let { found ->
        ReviewChooser(found) { chosen ->
            found.filter { it !in chosen }.forEach { com.natan.streambynatan.features.ReviewImport.delete(it) }
            if (chosen.isNotEmpty()) Graph.settings.update { it.copy(reviewComments = it.reviewComments + chosen) }
            activity.message.value = "${chosen.size} komentar ditambahkan."
            chooseQueue = chooseQueue.drop(1)
        }
    }
    GlassCard {
        SectionTitle("Review komentar (${list.size})")
        Text("Siapkan screenshot komentar dari Facebook, Instagram, TikTok, WhatsApp, dan lainnya. Nama akun dan isi komentar dibaca otomatis dari gambarnya, lalu bisa kamu perbaiki. Saat live: ucapkan tampilkan review komentar, review komentar berikutnya, atau tutup review komentar.", color = Neon.Muted)
        SwitchRow("Bacakan ke headsetku", s.features.reviewReadAloud, "Nama akun dan isi komentar dibacakan pelan, penonton tidak mendengar") { v -> up { it.copy(features = it.features.copy(reviewReadAloud = v)) } }
        val d = s.reviewDisplay
        fun setD(f: (com.natan.streambynatan.data.ReviewDisplay) -> com.natan.streambynatan.data.ReviewDisplay) = up { it.copy(reviewDisplay = f(it.reviewDisplay)) }
        SwitchRow("Pangkas komentar otomatis", d.autoCrop, "Dari screenshot layar penuh, hanya kotak komentarnya yang diambil: foto profil, nama akun, dan isinya. Kalau ada beberapa komentar, kamu memilih mana yang dipakai.") { v -> setD { it.copy(autoCrop = v) } }
        SwitchRow("Samarkan foto profil & nama akun", d.blurIdentity, "Di layar siaran saja. Nama tetap dibacakan ke headsetmu.") { v -> setD { it.copy(blurIdentity = v) } }
        SwitchRow("Isi bawah (selebar layar)", d.fillBottom, "Komentar dibuat selebar layar di bagian bawah") { v -> setD { it.copy(fillBottom = v) } }
        if (!d.fillBottom) ChoiceRow("Ukuran komentar", listOf(50, 60, 70, 84, 100).map { "$it" to "$it persen lebar layar" }, "${d.sizePct}") { v -> setD { it.copy(sizePct = v.toInt()) } }
        ChoiceRow("Jarak dari tepi bawah", listOf(3, 7, 12, 18, 25).map { "$it" to "$it persen" + if (it >= 12) " (tidak tertutup tombol TikTok/YouTube)" else "" }, "${d.bottomPct}") { v -> setD { it.copy(bottomPct = v.toInt()) } }
        if (busy.isNotBlank()) Text(busy, color = Neon.Cyan, modifier = Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite })
        NeonButton("Tambah screenshot komentar (bisa banyak)", Modifier.heightIn(min = 56.dp), icon = Icons.Filled.AddPhotoAlternate) {
            if (busy.isNotBlank()) return@NeonButton
            activity.pickMany(arrayOf("image/*")) { uris ->
                if (uris.isEmpty()) return@pickMany
                scope.launch {
                    var added = 0
                    uris.forEachIndexed { i, u ->
                        busy = "Membaca screenshot ${i + 1} dari ${uris.size}…"
                        val found = com.natan.streambynatan.features.ReviewImport.prepare(activity, u, s.reviewDisplay.autoCrop)
                        if (found.size == 1) { Graph.settings.update { it.copy(reviewComments = it.reviewComments + found) }; added++ }
                        else if (found.size > 1) chooseQueue = chooseQueue + listOf(found)
                    }
                    busy = ""
                    val waiting = chooseQueue.sumOf { it.size }
                    activity.message.value = "$added komentar ditambahkan." + (if (waiting > 0) " Ada screenshot berisi beberapa komentar, pilih komentar yang mau dipakai." else " Periksa nama akun dan isinya.")
                }
            }
        }
        if (list.isNotEmpty()) GhostButton("Simpan semua potongan komentar ke Galeri", icon = Icons.Filled.Download) {
            scope.launch {
                val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    list.count { com.natan.streambynatan.features.Gallery.saveFile(activity, java.io.File(it.image), "komentar_${it.account.ifBlank { "review" }}_${it.id.takeLast(6)}") }
                }
                activity.message.value = if (ok > 0) "$ok potongan komentar disimpan di Galeri, folder Natara Studio." else "Gagal menyimpan ke Galeri."
            }
        }
        if (list.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Tandai semua belum tampil", Modifier.weight(1f), Icons.Filled.Replay) { up { st -> st.copy(reviewComments = st.reviewComments.map { it.copy(done = false) }) } }
            GhostButton("Hapus yang sudah tampil", Modifier.weight(1f), Icons.Filled.DeleteSweep) {
                list.filter { it.done }.forEach { com.natan.streambynatan.features.ReviewImport.delete(it) }
                up { st -> st.copy(reviewComments = st.reviewComments.filterNot { it.done }) }
            }
        }
    }
    list.forEachIndexed { i, item ->
        fun set(f: (com.natan.streambynatan.data.ReviewComment) -> com.natan.streambynatan.data.ReviewComment) = up { st -> st.copy(reviewComments = st.reviewComments.map { if (it.id == item.id) f(it) else it }) }
        GlassCard {
            Text("Komentar ${i + 1}" + if (item.done) " (sudah tampil)" else "", style = MaterialTheme.typography.titleMedium)
            val bmp = remember(item.image) { runCatching { android.graphics.BitmapFactory.decodeFile(item.image) }.getOrNull() }
            bmp?.let { androidx.compose.foundation.Image(it.asImageBitmap(), contentDescription = "Screenshot komentar dari ${item.account}: ${item.text}", modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp)) }
            Field("Nama akun", item.account) { v -> set { it.copy(account = v) } }
            Field("Isi komentar", item.text, singleLine = false) { v -> set { it.copy(text = v) } }
            Field("Asal (opsional, contoh Facebook)", item.source) { v -> set { it.copy(source = v) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Naik", Modifier.weight(1f), Icons.Filled.KeyboardArrowUp) {
                    if (i > 0) up { st -> st.copy(reviewComments = st.reviewComments.toMutableList().also { l -> val x = l.removeAt(i); l.add(i - 1, x) }) }
                }
                GhostButton("Turun", Modifier.weight(1f), Icons.Filled.KeyboardArrowDown) {
                    if (i < list.size - 1) up { st -> st.copy(reviewComments = st.reviewComments.toMutableList().also { l -> val x = l.removeAt(i); l.add(i + 1, x) }) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Baca ulang dari gambar", Modifier.weight(1f), Icons.Filled.DocumentScanner) {
                    scope.launch {
                        val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            runCatching { android.graphics.BitmapFactory.decodeFile(item.image)?.let { com.natan.streambynatan.features.ReviewImport.parse(it) } }.getOrNull()
                        }
                        if (r != null) { set { it.copy(account = r.first, text = r.second) }; activity.message.value = "Dibaca ulang: ${r.first}. ${r.second}" }
                    }
                }
                GhostButton("Simpan ke Galeri", Modifier.weight(1f), Icons.Filled.Download) {
                    scope.launch {
                        val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            com.natan.streambynatan.features.Gallery.saveFile(activity, java.io.File(item.image), "komentar_${item.account.ifBlank { "review" }}_${item.id.takeLast(6)}")
                        }
                        activity.message.value = if (ok) "Komentar ${i + 1} disimpan di Galeri, folder Natara Studio." else "Gagal menyimpan ke Galeri."
                    }
                }
                GhostButton("Hapus", Modifier.weight(1f), Icons.Filled.Delete) {
                    com.natan.streambynatan.features.ReviewImport.delete(item)
                    up { st -> st.copy(reviewComments = st.reviewComments.filterNot { it.id == item.id }) }
                }
            }
        }
    }
}

// =========================================================================== saat live: review komentar & pembaca layar
@Composable
fun ReviewScreenLiveTools(activity: MainActivity, engine: LiveEngine?) {
    val brain = runCatching { engine?.brain }.getOrNull() ?: return
    val s by Graph.settings.state.collectAsState()
    val stats by LiveBus.stats.collectAsState()
    var showing by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { while (true) { showing = brain.review.current?.account; kotlinx.coroutines.delay(700) } }

    // ---------------- pembaca layar (hanya saat berbagi layar)
    if (stats.screenSharing) {
        SectionTitle("Bacakan layar ke headsetku")
        Text("Tulisan di layar yang dibagikan dibacakan pelan. Setelah menggeser layar, tekan Lanjut baca layar: hanya tulisan baru yang dibacakan.", color = Neon.Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionTile("Baca layar", Icons.Filled.RecordVoiceOver, Modifier.weight(1f)) { brain.screenReader.readScreen("all") }
            ActionTile("Bagian atas", Icons.Filled.VerticalAlignTop, Modifier.weight(1f)) { brain.screenReader.readScreen("top") }
            ActionTile("Bagian bawah", Icons.Filled.VerticalAlignBottom, Modifier.weight(1f)) { brain.screenReader.readScreen("bottom") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionTile("Lanjut baca layar", Icons.Filled.SkipNext, Modifier.weight(1f)) { brain.screenReader.readMore() }
            ActionTile("Ulangi kalimat", Icons.Filled.Replay, Modifier.weight(1f)) { brain.screenReader.repeat() }
            ActionTile("Kalimat sebelumnya", Icons.Filled.SkipPrevious, Modifier.weight(1f)) { brain.screenReader.back(1) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Berhenti membaca", Modifier.weight(1f), Icons.Filled.Stop) { brain.screenReader.stop() }
            GhostButton("Hentikan berbagi layar", Modifier.weight(1f), Icons.Filled.StopScreenShare) { brain.stopScreenShareAndReturn() }
        }
        if (!android.provider.Settings.canDrawOverlays(activity)) {
            Text("Supaya perintah hentikan berbagi layar bisa langsung membuka aplikasi ini lagi, izinkan Tampilkan di atas aplikasi lain.", color = Neon.Amber)
            GhostButton("Izinkan kembali otomatis ke aplikasi", icon = Icons.Filled.OpenInNew) {
                runCatching { activity.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + activity.packageName))) }
            }
        }
        Text("Perintah suara: baca layar, baca bagian atas, baca bagian bawah, lanjut baca layar, baca layar dari lalu kata-katanya, ulangi, kalimat sebelumnya, jeda baca, berhenti baca, hentikan berbagi layar.", color = Neon.Muted)
    }

    // ---------------- review komentar
    val list = s.reviewComments
    val left = list.count { !it.done }
    SectionTitle("Review komentar ($left belum tampil dari ${list.size})")
    if (list.isEmpty()) {
        Text("Belum ada. Siapkan screenshot komentar di Pengaturan, Review komentar.", color = Neon.Muted)
        return
    }
    if (showing != null) Text("Sedang tampil: $showing", color = Neon.Cyan)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile(if (showing == null) "Tampilkan review" else "Berikutnya", Icons.Filled.ChatBubble, Modifier.weight(1f)) { if (showing == null) brain.review.showNextUnseen() else brain.review.next() }
        ActionTile("Sebelumnya", Icons.Filled.SkipPrevious, Modifier.weight(1f)) { brain.review.previous() }
        ActionTile("Bacakan lagi", Icons.Filled.Replay, Modifier.weight(1f)) { brain.review.read() }
    }
    if (showing != null) GhostButton("Tutup review komentar", icon = Icons.Filled.Close) { brain.review.close() }
    list.forEach { item ->
        GhostButton((if (item.done) "✓ " else "") + "Tampilkan ${item.account.ifBlank { "komentar" }}: ${item.text.take(40)}", icon = Icons.Filled.Comment) { brain.review.show(item) }
    }
    Text("Perintah suara: tampilkan review komentar, review komentar berikutnya, review komentar sebelumnya, ulangi, tutup review komentar. Setiap komentar jadi satu potongan video di tab Rekaman.", color = Neon.Muted)
}


/** Memilih komentar dari screenshot yang berisi beberapa komentar. */
@Composable
private fun ReviewChooser(found: List<com.natan.streambynatan.data.ReviewComment>, onDone: (List<com.natan.streambynatan.data.ReviewComment>) -> Unit) {
    var picked by remember(found) { mutableStateOf(setOf<String>()) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { onDone(emptyList()) },
        title = { Text("Ditemukan ${found.size} komentar. Pilih yang mau dipakai.") },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                GhostButton(if (picked.size == found.size) "Batalkan semua pilihan" else "Pilih semua", icon = Icons.Filled.DoneAll) {
                    picked = if (picked.size == found.size) emptySet() else found.map { it.id }.toSet()
                }
                found.forEachIndexed { i, c ->
                    val on = c.id in picked
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .toggleable(value = on, role = androidx.compose.ui.semantics.Role.Checkbox) { v -> picked = if (v) picked + c.id else picked - c.id }
                            .padding(vertical = 6.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.Checkbox(checked = on, onCheckedChange = null)
                        Column(Modifier.padding(start = 8.dp)) {
                            Text("Komentar ${i + 1} dari akun ${c.account.ifBlank { "tanpa nama" }}: ${c.text}", style = MaterialTheme.typography.bodyMedium)
                            val bmp = remember(c.image) { runCatching { android.graphics.BitmapFactory.decodeFile(c.image) }.getOrNull() }
                            bmp?.let { androidx.compose.foundation.Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxWidth().heightIn(max = 120.dp)) }
                        }
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { onDone(found.filter { it.id in picked }) }) { Text("Pakai ${picked.size} komentar") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { onDone(emptyList()) }) { Text("Batal") } },
    )
}
