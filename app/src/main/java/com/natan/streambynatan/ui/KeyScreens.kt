package com.natan.streambynatan.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInNew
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
    val saved by activity.keySaved
    androidx.compose.runtime.LaunchedEffect(saved) {
        gem = Graph.secure.get(SecureStore.GEMINI_API_KEY); grq = Graph.secure.get(SecureStore.GROQ_API_KEY)
        if (Gemini.hasKey) gemStatus = "Kunci Gemini tersimpan di HP ini."
        if (Groq.hasKey) grqStatus = "Kunci Groq tersimpan di HP ini."
    }
    val registry = remember { SaveRegistry() }
    fun saveTyped() {
        if (gem.trim() != Graph.secure.get(SecureStore.GEMINI_API_KEY)) Graph.secure.put(SecureStore.GEMINI_API_KEY, gem.trim())
        if (grq.trim() != Graph.secure.get(SecureStore.GROQ_API_KEY)) Graph.secure.put(SecureStore.GROQ_API_KEY, grq.trim())
    }
    CompositionLocalProvider(LocalSaveRegistry provides registry) { ScreenColumn {
        PageTopBar(onBack = null) { saveTyped(); activity.message.value = "Kunci API disimpan." }
        ScreenTitle("Kunci API", "Buat kunci Gemini gratis dan kunci cadangan Groq")
        GlassCard {
            Text("Semua fitur AI memakai Gemini sebagai yang utama. Kalau kuota Gemini gratis habis, Groq dipakai otomatis sebagai cadangan. Keduanya gratis dan dibuat dengan akunmu sendiri. Kunci disimpan terenkripsi hanya di HP ini: tidak dikirim ke server Natara.", color = Neon.Muted)
            Text("Cara paling mudah: tekan tombol Buat kunci, buat kuncinya di halaman resmi, tekan Salin di sana, lalu kembali ke Natara. Natara langsung mengenali kunci yang kamu salin dan menanyakan apakah mau disimpan.", color = Neon.Muted)
        }

        // ---------------- Gemini
        GlassCard {
            SectionTitle("1. Kunci Gemini gratis (utama)")
            listOf(
                "Tekan Buat kunci Gemini gratis. Halaman Google AI Studio terbuka di browser.",
                "Masuk dengan akun Google-mu kalau diminta. Kalau muncul persetujuan ketentuan, centang lalu tekan Lanjutkan.",
                "Tekan tombol Create API key (Buat kunci API). Kalau diminta memilih proyek, pilih proyek yang sudah ada atau buat proyek baru.",
                "Setelah kunci muncul (diawali AIza), tekan tombol Copy (Salin) di sebelahnya.",
                "Kembali ke Natara. Jawab Ya saat ditanya apakah kunci Gemini mau disimpan. Selesai.",
            ).forEachIndexed { i, t -> Text("Langkah ${i + 1}: $t", style = MaterialTheme.typography.bodyLarge) }
            NeonButton("Buat kunci Gemini gratis", icon = Icons.Filled.OpenInNew) { openWeb(activity, "https://aistudio.google.com/apikey") }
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
            if (gem.isNotBlank()) GhostButton("Hapus kunci Gemini", icon = Icons.Filled.Delete) { gem = ""; Graph.secure.put(SecureStore.GEMINI_API_KEY, ""); gemStatus = "Kunci Gemini dihapus." }
            Text(gemStatus, color = Neon.Cyan, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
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
