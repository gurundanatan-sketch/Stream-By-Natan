package com.natan.streambynatan.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.SecureStore
import com.natan.streambynatan.features.Gemini
import com.natan.streambynatan.features.GeminiKeyMaker
import com.natan.streambynatan.features.Groq
import com.natan.streambynatan.ui.theme.Neon
import kotlinx.coroutines.launch

/** Bentuk kunci yang dikenali dari papan klip. */
object KeyShapes {
    val gemini = Regex("^AIza[0-9A-Za-z_\\-]{30,45}$")
    val groq = Regex("^gsk_[0-9A-Za-z]{30,80}$")
}

private fun openWeb(activity: MainActivity, url: String) {
    runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { activity.message.value = "Tidak ada browser untuk membuka $url" }
}

// =========================================================================== Tab 3: Kunci API
/**
 * Pembuat kunci API: kunci Gemini gratis (utama) dan kunci Groq gratis (cadangan).
 * Kunci dibuat di situs resmi masing-masing dengan akun pengguna sendiri, lalu otomatis
 * terdeteksi saat disalin dan disimpan terenkripsi hanya di HP ini.
 */
@Composable
fun KeyMakerScreen(activity: MainActivity) {
    val scope = rememberCoroutineScope()
    var gem by remember { mutableStateOf(Graph.secure.get(SecureStore.GEMINI_API_KEY)) }
    var grq by remember { mutableStateOf(Graph.secure.get(SecureStore.GROQ_API_KEY)) }
    var gemStatus by remember { mutableStateOf(if (Gemini.hasKey) "Kunci Gemini tersimpan di HP ini." else "Belum ada kunci Gemini.") }
    var grqStatus by remember { mutableStateOf(if (Groq.hasKey) "Kunci Groq tersimpan di HP ini." else "Belum ada kunci Groq.") }
    var eul by remember { mutableStateOf(Graph.secure.get(SecureStore.EULER_API_KEY)) }
    var eulStatus by remember { mutableStateOf(if (Graph.secure.get(SecureStore.EULER_API_KEY).isNotBlank()) "Kunci Euler Stream tersimpan di HP ini." else "Belum ada kunci Euler Stream.") }
    var testingEul by remember { mutableStateOf(false) }
    var projects by remember { mutableStateOf<List<GeminiKeyMaker.Project>>(emptyList()) }
    var chosenProject by remember { mutableStateOf("") }
    var loadingProjects by remember { mutableStateOf(false) }
    var making by remember { mutableStateOf("") }
    var manualGem by remember { mutableStateOf(false) }
    val saved by activity.keySaved
    androidx.compose.runtime.LaunchedEffect(saved) {
        gem = Graph.secure.get(SecureStore.GEMINI_API_KEY); grq = Graph.secure.get(SecureStore.GROQ_API_KEY); eul = Graph.secure.get(SecureStore.EULER_API_KEY)
        if (Gemini.hasKey) gemStatus = "Kunci Gemini tersimpan di HP ini."
        if (Groq.hasKey) grqStatus = "Kunci Groq tersimpan di HP ini."
    }
    val registry = remember { SaveRegistry() }
    fun saveTyped() {
        if (gem.trim() != Graph.secure.get(SecureStore.GEMINI_API_KEY)) Graph.secure.put(SecureStore.GEMINI_API_KEY, gem.trim())
        if (grq.trim() != Graph.secure.get(SecureStore.GROQ_API_KEY)) Graph.secure.put(SecureStore.GROQ_API_KEY, grq.trim())
        if (eul.trim() != Graph.secure.get(SecureStore.EULER_API_KEY)) Graph.secure.put(SecureStore.EULER_API_KEY, eul.trim())
    }
    CompositionLocalProvider(LocalSaveRegistry provides registry) { ScreenColumn {
        PageTopBar(onBack = null) { saveTyped(); activity.message.value = "Kunci API disimpan." }
        ScreenTitle("Kunci API", "Kunci Gemini (otomatis), cadangan Groq, dan Euler Stream untuk komentar TikTok")
        GlassCard {
            Text("Semua fitur AI memakai Gemini sebagai yang utama. Kalau kuota Gemini gratis habis, Groq dipakai otomatis sebagai cadangan. Keduanya gratis dan dibuat dengan akunmu sendiri. Kunci disimpan terenkripsi hanya di HP ini: tidak dikirim ke server Natara.", color = Neon.Muted)
            Text("Cara paling mudah: tekan tombol Buat kunci, buat kuncinya di halaman resmi, tekan Salin di sana, lalu kembali ke Natara. Natara langsung mengenali kunci yang kamu salin dan menanyakan apakah mau disimpan.", color = Neon.Muted)
        }

        // ---------------- Gemini
        GlassCard {
            SectionTitle("1. Kunci Gemini gratis (utama)")
            Text(gemStatus, color = Neon.Cyan, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Text("Cara otomatis (disarankan)", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text("Kunci dibuat langsung oleh Google di akunmu sendiri, tanpa menyalin apa pun. Natara hanya memakai izin Google Cloud untuk tiga hal: membaca daftar proyekmu, menyalakan Gemini API, dan membuat satu kunci khusus Gemini.", color = Neon.Muted)

            // Langkah 1: akun Google
            val cloudEmail by activity.cloudAccount
            val cloudMsg by activity.cloudStatus
            Text("Langkah 1: hubungkan akun Google", style = MaterialTheme.typography.titleSmall)
            Text(if (cloudEmail.isBlank()) "Belum ada akun Google yang terhubung." else "Akun Google: $cloudEmail", color = Neon.Muted)
            NeonButton(if (cloudEmail.isBlank()) "Hubungkan akun Google" else "Ganti akun Google", icon = Icons.Filled.AccountCircle) { activity.connectCloud() }
            if (cloudMsg.isNotBlank()) Text(cloudMsg, color = Neon.Cyan, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })

            // Langkah 2: buat proyek di situs Google Cloud
            Text("Langkah 2: buat proyek Google Cloud", style = MaterialTheme.typography.titleSmall)
            Text("Lewati langkah ini kalau sudah punya proyek. Tombol di bawah membuka halaman New Project (Proyek baru) di situs resmi Google Cloud dengan akun yang sama. Isi Project name (Nama proyek) bebas, misalnya natara, biarkan Location seperti apa adanya, lalu tekan CREATE (Buat). Tunggu sampai muncul pemberitahuan proyek selesai dibuat, kira-kira 30 detik, lalu kembali ke Natara.", color = Neon.Muted)
            GhostButton("Buat proyek di Google Cloud", icon = Icons.Filled.OpenInNew) {
                val u = "https://console.cloud.google.com/projectcreate" + (if (cloudEmail.isNotBlank()) "?authuser=" + Uri.encode(cloudEmail) else "")
                openWeb(activity, u)
            }

            // Langkah 3: pilih proyek
            Text("Langkah 3: pilih proyek", style = MaterialTheme.typography.titleSmall)
            GhostButton(if (loadingProjects) "Memuat daftar proyek…" else "Segarkan daftar proyek", icon = Icons.Filled.Refresh) {
                if (cloudEmail.isBlank()) { activity.message.value = "Hubungkan akun Google dulu (langkah 1)."; return@GhostButton }
                loadingProjects = true
                scope.launch {
                    val token = GeminiKeyMaker.silentToken(activity, cloudEmail)
                    if (token == null) { activity.message.value = "Izin Google belum diberikan. Tekan Hubungkan akun Google."; loadingProjects = false; return@launch }
                    runCatching { GeminiKeyMaker.projects(token) }
                        .onSuccess { list ->
                            projects = list
                            if (chosenProject !in list.map { it.id }) chosenProject = list.firstOrNull()?.id.orEmpty()
                            activity.message.value = if (list.isEmpty()) "Belum ada proyek. Buat dulu di langkah 2." else "${list.size} proyek ditemukan. Terpilih: ${list.first { it.id == chosenProject }.name}."
                        }
                        .onFailure { activity.message.value = it.message ?: "Gagal memuat proyek." }
                    loadingProjects = false
                }
            }
            if (projects.isNotEmpty()) ChoiceRow("Proyek", projects.map { it.id to "${it.name} (${it.id})" }, chosenProject) { chosenProject = it }

            // Langkah 4: buat kunci otomatis
            Text("Langkah 4: buat kunci", style = MaterialTheme.typography.titleSmall)
            NeonButton(if (making.isNotBlank()) making else "Buat kunci Gemini otomatis", icon = Icons.Filled.Key, enabled = making.isBlank()) {
                val p = projects.firstOrNull { it.id == chosenProject }
                if (cloudEmail.isBlank()) { activity.message.value = "Hubungkan akun Google dulu (langkah 1)."; return@NeonButton }
                if (p == null) { activity.message.value = "Pilih proyek dulu (langkah 3)."; return@NeonButton }
                making = "Menyiapkan…"
                scope.launch {
                    val token = GeminiKeyMaker.silentToken(activity, cloudEmail)
                    if (token == null) { activity.message.value = "Izin Google belum diberikan. Tekan Hubungkan akun Google."; making = ""; return@launch }
                    runCatching { GeminiKeyMaker.createKey(token, p) { making = it; activity.message.value = it } }
                        .onSuccess { k ->
                            gem = k; Graph.secure.put(SecureStore.GEMINI_API_KEY, k); activity.keySaved.value++
                            making = "Menguji kunci baru…"
                            // kunci baru kadang butuh beberapa detik sebelum aktif
                            var result = ""
                            for (i in 0 until 4) {
                                result = runCatching { Gemini.test(); "Kunci Gemini otomatis berhasil dibuat dan disimpan. Semua fitur AI siap dipakai." }.getOrElse { Gemini.friendly(it) }
                                if (result.startsWith("Kunci Gemini otomatis")) break
                                kotlinx.coroutines.delay(5000)
                            }
                            gemStatus = if (result.startsWith("Kunci Gemini otomatis")) result else "Kunci sudah dibuat dan disimpan. Uji pertama belum berhasil; biasanya kunci baru aktif dalam 1 sampai 2 menit."
                            activity.message.value = gemStatus
                        }
                        .onFailure { gemStatus = it.message ?: "Gagal membuat kunci."; activity.message.value = gemStatus }
                    making = ""
                }
            }

            // Cara manual
            GhostButton(if (manualGem) "Tutup cara manual" else "Cara manual lewat Google AI Studio", icon = if (manualGem) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore) { manualGem = !manualGem }
            if (manualGem) {
                listOf(
                    "Tekan Buka Google AI Studio. Halaman kunci API Google AI Studio terbuka di browser.",
                    "Masuk dengan akun Google-mu kalau diminta. Kalau muncul persetujuan ketentuan, centang lalu tekan Lanjutkan.",
                    "Tekan tombol Create API key (Buat kunci API). Kalau diminta memilih proyek, pilih proyek yang sudah ada atau buat proyek baru.",
                    "Setelah kunci muncul (diawali AIza), tekan tombol Copy (Salin) di sebelahnya.",
                    "Kembali ke Natara. Jawab Ya saat ditanya apakah kunci Gemini mau disimpan.",
                ).forEachIndexed { i, t -> Text("${i + 1}. $t", style = MaterialTheme.typography.bodyLarge) }
                GhostButton("Buka Google AI Studio", icon = Icons.Filled.OpenInNew) { openWeb(activity, "https://aistudio.google.com/apikey") }
                Field("Gemini API key", gem, secret = true) { gem = it }
                GhostButton("Tempel dari papan klip", icon = Icons.Filled.ContentPaste) { activity.clipboardText()?.let { gem = it.trim() } }
                NeonButton("Simpan dan uji kunci Gemini", icon = Icons.Filled.Key) {
                    Graph.secure.put(SecureStore.GEMINI_API_KEY, gem.trim())
                    gemStatus = "Menguji kunci Gemini…"
                    scope.launch {
                        gemStatus = runCatching { Gemini.test(); "Kunci Gemini berhasil. Semua fitur AI siap dipakai." }.getOrElse { Gemini.friendly(it) }
                        activity.message.value = gemStatus
                    }
                }
            }
            if (gem.isNotBlank()) GhostButton("Hapus kunci Gemini dari HP ini", icon = Icons.Filled.Delete) { gem = ""; Graph.secure.put(SecureStore.GEMINI_API_KEY, ""); gemStatus = "Kunci Gemini dihapus." }
        }

        // ---------------- Groq
        GlassCard {
            SectionTitle("2. Kunci Groq gratis (cadangan)")
            listOf(
                "Tekan Buat kunci Groq gratis. Halaman GroqCloud terbuka di browser.",
                "Masuk dengan akun Google atau email. Tidak perlu kartu.",
                "Tekan Create API Key (Buat kunci API), isi nama bebas, misalnya Natara, lalu tekan Submit.",
                "Kunci (diawali gsk_) hanya ditampilkan sekali. Langsung tekan Copy (Salin).",
                "Kembali ke Natara. Jawab Ya saat ditanya apakah kunci Groq mau disimpan. Selesai.",
            ).forEachIndexed { i, t -> Text("Langkah ${i + 1}: $t", style = MaterialTheme.typography.bodyLarge) }
            NeonButton("Buat kunci Groq gratis", icon = Icons.Filled.OpenInNew) { openWeb(activity, "https://console.groq.com/keys") }
            Field("Groq API key", grq, secret = true) { grq = it }
            GhostButton("Tempel dari papan klip", icon = Icons.Filled.ContentPaste) { activity.clipboardText()?.let { grq = it.trim() } }
            NeonButton("Simpan dan uji kunci Groq", icon = Icons.Filled.Key) {
                Graph.secure.put(SecureStore.GROQ_API_KEY, grq.trim())
                grqStatus = "Menguji kunci Groq…"
                scope.launch {
                    grqStatus = runCatching { Groq.test(); "Kunci Groq berhasil. Cadangan siap." }
                        .getOrElse { if ((it as? Gemini.GeminiException)?.keyProblem == true) "Kunci Groq salah." else "Groq belum bisa dihubungi. Coba lagi." }
                    activity.message.value = grqStatus
                }
            }
            if (grq.isNotBlank()) GhostButton("Hapus kunci Groq", icon = Icons.Filled.Delete) { grq = ""; Graph.secure.put(SecureStore.GROQ_API_KEY, ""); grqStatus = "Kunci Groq dihapus." }
            Text(grqStatus, color = Neon.Cyan, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }

        // ---------------- Euler Stream
        GlassCard {
            SectionTitle("3. Kunci Euler Stream gratis (komentar TikTok)")
            Text(eulStatus, color = Neon.Cyan, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Text("Dengan kunci ini, komentar, hadiah, ikuti, dan bagikan dari live TikTok-mu dibaca lewat Euler Stream: lebih lengkap dan lebih stabil dibanding membaca halaman live TikTok. Paket Community gratis selamanya, tanpa kartu: 1.500 permintaan per hari, 100 live berbeda per hari, dan 25 sambungan sekaligus. Itu lebih dari cukup untuk satu akun. Tanpa kunci ini, komentar TikTok tetap dibaca dari halaman live TikTok seperti biasa.", color = Neon.Muted)
            listOf(
                "Tekan Daftar di Euler Stream. Halaman berjudul Create an account (Buat akun) terbuka di browser.",
                "Daftar dengan Google: ketuk dua kali tombol Google (TalkBack membacanya sebagai pilihan). Tulisan tombol yang sama berubah menjadi Click to confirm atau Klik untuk konfirmasi; ketuk dua kali lagi. Lalu muncul kotak verifikasi Cloudflare (Verify you are human atau Verifikasi bahwa Anda manusia); ketuk kotaknya dan tunggu beberapa detik sampai halaman pilih akun Google terbuka sendiri. Langkah ini diwajibkan situs Euler Stream, aplikasi tidak bisa melewatinya. Jangan tekan tulisan Masuk atau Sign in di bawah, itu untuk akun yang sudah ada. Cara lain: isi kolom Email (tertulis name@example.com), tekan Daftar dengan Email, lalu buka tautan yang dikirim ke emailmu.",
                "Kalau ternyata sudah punya akun, di bagian bawah ada tulisan Already have an account? Sign in. Tekan Sign in, lalu masuk dengan cara yang sama.",
                "Setelah masuk, kamu dibawa ke Dashboard (dasbor) Euler Stream. Buka bagian API Keys (kunci API), lalu buat kunci baru dengan tombol pembuat kunci di sana.",
                "Penting: kunci hanya ditampilkan SATU KALI. Langsung tekan tombol salin (copy) di sebelah kunci. Kalau terlewat, kuncinya tidak bisa dilihat lagi dan harus dibuat ulang.",
                "Kembali ke Natara. Natara mengenali kunci yang baru kamu salin dan bertanya apakah kunci Euler Stream mau disimpan. Jawab Ya, lalu tunggu hasil ujinya.",
            ).forEachIndexed { i, t -> Text("Langkah ${i + 1}: $t", style = MaterialTheme.typography.bodyLarge) }
            NeonButton("Daftar di Euler Stream (gratis)", icon = Icons.Filled.OpenInNew) {
                activity.expectEulerUntil = System.currentTimeMillis() + 20 * 60_000L
                openWeb(activity, "https://www.eulerstream.com/register")
            }
            GhostButton("Sudah punya akun: buka Dashboard Euler Stream", icon = Icons.Filled.OpenInNew) {
                activity.expectEulerUntil = System.currentTimeMillis() + 20 * 60_000L
                openWeb(activity, "https://www.eulerstream.com/dashboard")
            }
            Field("Kunci API Euler Stream", eul, secret = true) { eul = it }
            GhostButton("Tempel dari papan klip", icon = Icons.Filled.ContentPaste) { activity.clipboardText()?.let { eul = it.trim() } }
            NeonButton(if (testingEul) "Menguji…" else "Simpan dan uji kunci Euler Stream", icon = Icons.Filled.Key, enabled = !testingEul) {
                Graph.secure.put(SecureStore.EULER_API_KEY, eul.trim()); Graph.secure.put("euler_from_creator", "")
                testingEul = true; eulStatus = "Menguji kunci Euler Stream…"
                scope.launch {
                    eulStatus = com.natan.streambynatan.features.EulerKey.message(com.natan.streambynatan.features.EulerKey.test(eul.trim()))
                    activity.message.value = eulStatus; testingEul = false
                }
            }
            if (eul.isNotBlank()) GhostButton("Hapus kunci Euler Stream", icon = Icons.Filled.Delete) { eul = ""; Graph.secure.put(SecureStore.EULER_API_KEY, ""); eulStatus = "Kunci Euler Stream dihapus. Komentar TikTok kembali dibaca dari halaman live TikTok." }
        }
        Spacer(Modifier.height(24.dp))
    } }
}

// =========================================================================== Tab 2: Studio AI
@Composable
fun StudioAiTab(activity: MainActivity) {
    val s by Graph.settings.state.collectAsState()
    val registry = remember { SaveRegistry() }
    CompositionLocalProvider(LocalSaveRegistry provides registry) { ScreenColumn {
        PageTopBar(onBack = null) { registry.saveAll(); activity.message.value = "Studio AI disimpan." }
        ScreenTitle("Studio AI", "Thumbnail bergaya Canva, judul (maks 100 karakter) & deskripsi YouTube")
        StudioAiPage(activity, s) { Graph.settings.update(it) }
        Spacer(Modifier.height(24.dp))
    } }
}

// =========================================================================== Tab 4: Asisten AI
@Composable
fun AssistantTab(activity: MainActivity) {
    val s by Graph.settings.state.collectAsState()
    val registry = remember { SaveRegistry() }
    CompositionLocalProvider(LocalSaveRegistry provides registry) { ScreenColumn {
        PageTopBar(onBack = null) { registry.saveAll(); activity.message.value = "Pengaturan Asisten AI disimpan." }
        Text("Asisten AI", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        Text("Hallo Natara, kontrol layar saat live, saran B-roll. Gemini utama, Groq cadangan.", color = Neon.Muted)
        GeminiPage(activity, s) { Graph.settings.update(it) }
        Spacer(Modifier.height(24.dp))
    } }
}
