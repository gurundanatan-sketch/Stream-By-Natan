package com.natan.streambynatan.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.AppSettings
import com.natan.streambynatan.data.BrollConfig
import com.natan.streambynatan.data.BrollMedia
import com.natan.streambynatan.data.BrollRule
import com.natan.streambynatan.features.BrollLibrary
import com.natan.streambynatan.features.BrollMatcher
import com.natan.streambynatan.live.LiveEngine
import com.natan.streambynatan.ui.theme.Neon
import kotlinx.coroutines.launch

private typealias UpB = ((AppSettings) -> AppSettings) -> Unit

private val modes = listOf(
    "auto" to "Otomatis penuh: langsung tampil tanpa memilih (bawaan)",
    "mixed" to "Campuran: yang yakin langsung tampil, sisanya saran",
    "suggest" to "Saran: dibisikkan dulu, ucapkan pasang saran",
)
private val displays = listOf(
    "pip" to "Jendela kecil (wajahmu tetap terlihat)",
    "bottom" to "Tengah bawah",
    "split" to "Layar terbagi (setengah layar)",
    "full" to "Layar penuh",
)
private val positions = listOf(
    "top_left" to "Kiri atas", "top_center" to "Tengah atas", "top_right" to "Kanan atas",
    "center_left" to "Kiri tengah", "center" to "Tengah", "center_right" to "Kanan tengah",
    "bottom_left" to "Kiri bawah", "bottom_center" to "Tengah bawah", "bottom_right" to "Kanan bawah",
)

// =========================================================================== Pengaturan: Saran B-roll
@Composable
fun BrollPage(activity: MainActivity, s: AppSettings, up: UpB) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf("") }
    val c = s.broll
    fun set(f: (BrollConfig) -> BrollConfig) = up { it.copy(broll = f(it.broll)) }

    GlassCard {
        SectionTitle("Saran B-roll dari ucapanmu")
        Text("Saat live, kata yang kamu ucapkan dicocokkan dengan gambar atau video B-roll milikmu, efek suara, teks penekanan, dan musik suasana. Contoh: kamu bilang kemarin saya ke pantai, gambar pantai milikmu muncul. Kamu bilang luar biasa, terdengar tepuk tangan dan muncul tulisan LUAR BIASA.", color = Neon.Muted)
        SwitchRow("Nyalakan saran B-roll", c.enabled, "Bisa juga lewat suara: nyalakan saran b roll, matikan saran b roll") { v -> set { it.copy(enabled = v) } }
        ChoiceRow("Mode", modes, c.mode) { v -> set { it.copy(mode = v) } }
        Text("Yang dipasang", style = MaterialTheme.typography.titleSmall)
        SwitchRow("Gambar & video B-roll", c.images) { v -> set { it.copy(images = v) } }
        SwitchRow("Efek suara", c.sfx) { v -> set { it.copy(sfx = v) } }
        SwitchRow("Teks penekanan", c.text, "Kata penting muncul besar di tengah layar") { v -> set { it.copy(text = v) } }
        SwitchRow("Musik suasana", c.music, "Musik latar berganti sesuai suasana: sedih, semangat, rohani, santai, tegang. Pilih musiknya di bawah.") { v -> set { it.copy(music = v) } }
        ChoiceRow("Kepadatan", listOf("low" to "Sedikit (paling cepat setiap 45 detik)", "mid" to "Sedang (setiap 20 detik)", "high" to "Banyak (setiap 10 detik)"), c.density) { v -> set { it.copy(density = v) } }
        SwitchRow("Pakai kamus bawaan", c.builtinWords, "Efek suara, teks, dan musik untuk kata umum seperti luar biasa, gratis, berdoa, sedih") { v -> set { it.copy(builtinWords = v) } }
        Field("Kata yang diabaikan (pisahkan koma)", c.ignoreWords, singleLine = false) { v -> set { it.copy(ignoreWords = v) } }
    }

    GlassCard {
        SectionTitle("Tampilan gambar B-roll")
        ChoiceRow("Tampilan", displays, c.display) { v -> set { it.copy(display = v) } }
        if (c.display == "pip") {
            ChoiceRow("Ukuran", listOf(25, 30, 40, 50, 60, 75).map { "$it" to "$it persen lebar layar" }, "${c.sizePct}") { v -> set { it.copy(sizePct = v.toInt()) } }
            ChoiceRow("Posisi", positions, c.position) { v -> set { it.copy(position = v) } }
        }
        if (c.display == "split") ChoiceRow("Sisi", listOf("top_left" to "Atas atau kiri", "bottom_right" to "Bawah atau kanan"), if (c.position.startsWith("bottom") || c.position.endsWith("right")) "bottom_right" else "top_left") { v -> set { it.copy(position = v) } }
        ChoiceRow("Lama tampil", listOf(3, 4, 5, 7, 10, 15).map { "$it" to "$it detik" }, "${c.durationSec}") { v -> set { it.copy(durationSec = v.toInt()) } }
        ChoiceRow("Volume efek suara", listOf(0.4f, 0.6f, 0.8f, 1f).map { "$it" to "${(it * 100).toInt()} persen" }, "${c.sfxVolume}") { v -> set { it.copy(sfxVolume = v.toFloat()) } }
    }

    // ---------------- B-roll milikmu
    GlassCard {
        SectionTitle("Gambar & video B-roll milikmu (${s.brollMedia.size})")
        Text("Kata pemicunya diisi otomatis dari isi gambar (misalnya pantai, kucing, gereja) dan nama filenya. Periksa dan tambahkan kata sendiri, dipisah koma.", color = Neon.Muted)
        if (busy.isNotBlank()) Text(busy, color = Neon.Cyan, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        NeonButton("Tambah gambar atau video B-roll (bisa banyak)", Modifier.heightIn(min = 56.dp), icon = Icons.Filled.AddPhotoAlternate) {
            if (busy.isNotBlank()) return@NeonButton
            activity.pickMany(arrayOf("image/*", "video/*")) { uris ->
                if (uris.isEmpty()) return@pickMany
                scope.launch {
                    var added = 0
                    uris.forEachIndexed { i, u ->
                        busy = "Mengenali isi ${i + 1} dari ${uris.size}…"
                        BrollLibrary.import(activity, u)?.let { m -> Graph.settings.update { it.copy(brollMedia = it.brollMedia + m) }; added++ }
                    }
                    busy = ""
                    activity.message.value = "$added B-roll ditambahkan. Periksa kata pemicunya."
                }
            }
        }
    }
    s.brollMedia.forEachIndexed { i, m ->
        fun setM(f: (BrollMedia) -> BrollMedia) = up { st -> st.copy(brollMedia = st.brollMedia.map { if (it.id == m.id) f(it) else it }) }
        GlassCard {
            Text("B-roll ${i + 1}: ${if (m.type == "video") "video" else "gambar"} ${m.name}", style = MaterialTheme.typography.titleMedium)
            if (m.type == "image") {
                val bmp = remember(m.path) { BrollLibrary.decodePath(m.path, 600) }
                bmp?.let { Image(it.asImageBitmap(), contentDescription = "Gambar B-roll, kata pemicu: ${m.tags}", modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp)) }
            }
            Field("Kata pemicu (pisahkan koma)", m.tags, singleLine = false) { v -> setM { it.copy(tags = v) } }
            GhostButton("Hapus B-roll ini", icon = Icons.Filled.Delete) {
                BrollLibrary.delete(m)
                up { st -> st.copy(brollMedia = st.brollMedia.filterNot { it.id == m.id }) }
            }
        }
    }

    // ---------------- efek suara otomatis
    GlassCard {
        SectionTitle("Efek suara yang muncul otomatis")
        val auto = Graph.sounds.effects.filter { it.auto }
        Text("Dari pustaka, hanya ${auto.size} efek suara yang biasa dipakai di konten yang muncul otomatis: " + auto.joinToString(", ") { it.label } + ". Efek lain tetap bisa diputar manual atau dipasang lewat kata khusus.", color = Neon.Muted)
        Text("Efek suara buatanmu (${s.customSounds.size}, tanpa batas jumlah) juga muncul otomatis saat namanya atau kata pemicunya diucapkan, dan didahulukan dari pustaka.", color = Neon.Muted)
        NeonButton("Tambah efek suara sendiri (bisa banyak)", Modifier.heightIn(min = 56.dp), icon = Icons.Filled.LibraryAdd) {
            activity.pickMany(arrayOf("audio/*", "video/*")) { uris ->
                if (uris.isEmpty()) return@pickMany
                val added = uris.map { u ->
                    val name = runCatching {
                        activity.contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c2 -> if (c2.moveToFirst()) c2.getString(0) else null }
                    }.getOrNull().orEmpty().substringBeforeLast('.').replace('_', ' ').ifBlank { "Efek suara" }
                    com.natan.streambynatan.data.CustomSound("my_" + java.util.UUID.randomUUID().toString().take(8), name, u.toString())
                }
                up { it.copy(customSounds = it.customSounds + added) }
                activity.message.value = "${added.size} efek suara ditambahkan. Ganti namanya dan isi kata pemicunya."
            }
        }
    }
    s.customSounds.forEachIndexed { i, cs ->
        fun setC(f: (com.natan.streambynatan.data.CustomSound) -> com.natan.streambynatan.data.CustomSound) = up { st -> st.copy(customSounds = st.customSounds.map { if (it.id == cs.id) f(it) else it }) }
        GlassCard {
            Text("Efek suara buatanku ${i + 1}: ${cs.name}", style = MaterialTheme.typography.titleMedium)
            Field("Nama efek suara (juga jadi kata pemicu)", cs.name) { v -> setC { it.copy(name = v) } }
            Field("Kata pemicu tambahan (pisahkan koma)", cs.keywords, singleLine = false) { v -> setC { it.copy(keywords = v) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Coba", Modifier.weight(1f), Icons.Filled.PlayArrow) { Graph.mixer.active = true; Graph.sounds.play(cs.id, 1f, s.customSounds) }
                GhostButton("Hapus", Modifier.weight(1f), Icons.Filled.Delete) { up { st -> st.copy(customSounds = st.customSounds.filterNot { it.id == cs.id }) }; Graph.sounds.invalidate(cs.id) }
            }
        }
    }

    // ---------------- kata khusus
    GlassCard {
        SectionTitle("Kata khusus (${s.brollRules.size})")
        Text("Kata buatanmu sendiri. Contoh: setiap kamu bilang Natara Studio, muncul logo channel dengan suara ting. Kata khusus yang ditandai Selalu langsung dipasang tanpa bertanya, walau mode Saran.", color = Neon.Muted)
        GhostButton("Tambah kata khusus", icon = Icons.Filled.Add) {
            up { it.copy(brollRules = it.brollRules + BrollRule("rule_" + System.currentTimeMillis())) }
        }
    }
    val allSounds = listOf("" to "Tanpa efek suara") + Graph.sounds.effects.map { it.id to it.label } + s.customSounds.map { it.id to "${it.name} (punyaku)" }
    s.brollRules.forEachIndexed { i, r ->
        fun setR(f: (BrollRule) -> BrollRule) = up { st -> st.copy(brollRules = st.brollRules.map { if (it.id == r.id) f(it) else it }) }
        GlassCard {
            Text("Kata khusus ${i + 1}" + if (r.words.isNotBlank()) ": ${r.words}" else "", style = MaterialTheme.typography.titleMedium)
            Field("Kata atau kalimat pemicu (pisahkan koma)", r.words) { v -> setR { it.copy(words = v) } }
            Text(if (r.media.isBlank()) "Belum ada gambar atau video." else "Sudah ada ${if (r.mediaType == "video") "video" else "gambar"}.", color = Neon.Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton(if (r.media.isBlank()) "Pilih gambar/video" else "Ganti gambar/video", Modifier.weight(1f), Icons.Filled.Image) {
                    activity.pick(arrayOf("image/*", "video/*")) { u ->
                        val type = if (activity.contentResolver.getType(u).orEmpty().startsWith("video")) "video" else "image"
                        setR { it.copy(media = u.toString(), mediaType = type) }
                    }
                }
                if (r.media.isNotBlank()) GhostButton("Hapus gambar", Modifier.weight(1f), Icons.Filled.HideImage) { setR { it.copy(media = "") } }
            }
            ChoiceRow("Efek suara", allSounds, r.sfx) { v -> setR { it.copy(sfx = v) } }
            Field("Teks di layar (kosongkan kalau tidak perlu)", r.text) { v -> setR { it.copy(text = v) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton(if (r.music.isBlank()) "Pilih musik" else "Ganti musik", Modifier.weight(1f), Icons.Filled.MusicNote) {
                    activity.pick(arrayOf("audio/*")) { u -> setR { it.copy(music = u.toString()) } }
                }
                if (r.music.isNotBlank()) GhostButton("Hapus musik", Modifier.weight(1f), Icons.Filled.MusicOff) { setR { it.copy(music = "") } }
            }
            SwitchRow("Selalu langsung dipasang", r.always) { v -> setR { it.copy(always = v) } }
            GhostButton("Hapus kata khusus ini", icon = Icons.Filled.Delete) { up { st -> st.copy(brollRules = st.brollRules.filterNot { it.id == r.id }) } }
        }
    }

    // ---------------- musik suasana
    GlassCard {
        SectionTitle("Musik untuk setiap suasana")
        Text("Dipakai kalau Musik suasana menyala. Contoh: kamu bilang mari berdoa, musik rohani diputar.", color = Neon.Muted)
        BrollLibrary.moods.forEach { (mood, label) ->
            val has = c.moodMusic[mood].orEmpty().isNotBlank()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton((if (has) "Ganti musik " else "Pilih musik ") + label, Modifier.weight(1f), Icons.Filled.LibraryMusic) {
                    activity.pick(arrayOf("audio/*")) { u -> set { it.copy(moodMusic = it.moodMusic + (mood to u.toString())) } }
                }
                if (has) GhostButton("Hapus $label", Modifier.weight(1f), Icons.Filled.MusicOff) { set { it.copy(moodMusic = it.moodMusic - mood) } }
            }
        }
    }

    // ---------------- coba
    GlassCard {
        SectionTitle("Coba kalimat")
        var test by remember { mutableStateOf("") }
        var result by remember { mutableStateOf("") }
        Field("Ketik atau diktekan kalimat", test) { test = it }
        GhostButton("Coba cocokkan", icon = Icons.Filled.Search) {
            val hits = BrollMatcher.match(test)
            result = if (hits.isEmpty()) "Tidak ada yang cocok." else hits.joinToString(". ") { h ->
                "Kata ${h.word}: ${h.label}" + when {
                    c.mode == "auto" || (c.mode == "mixed" && h.sure) || h.forced -> ", langsung dipasang"
                    else -> ", jadi saran"
                }
            }
        }
        if (result.isNotBlank()) Text(result, color = Neon.Cyan, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

// =========================================================================== saat live (Alat)
@Composable
fun BrollLiveTools(engine: LiveEngine?) {
    val brain = runCatching { engine?.brain }.getOrNull() ?: return
    val s by Graph.settings.state.collectAsState()
    var pending by remember { mutableStateOf("") }
    var showing by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            pending = brain.broll.pending.joinToString(", ") { it.label }
            showing = brain.broll.showing
            kotlinx.coroutines.delay(700)
        }
    }
    SectionTitle("Saran B-roll dari ucapan")
    SwitchRow("Saran B-roll", s.broll.enabled, "Gambar, efek suara, teks, dan musik muncul dari kata yang kamu ucapkan") { v ->
        Graph.settings.update { it.copy(broll = it.broll.copy(enabled = v)) }
        if (!v) brain.broll.stop()
    }
    if (!s.broll.enabled) return
    ChoiceRow("Mode", modes, s.broll.mode) { v -> Graph.settings.update { it.copy(broll = it.broll.copy(mode = v)) } }
    if (pending.isNotBlank()) {
        Text("Saran: $pending", color = Neon.Cyan, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionTile("Pasang saran", Icons.Filled.Check, Modifier.weight(1f)) { brain.broll.accept() }
            ActionTile("Lewati", Icons.Filled.Close, Modifier.weight(1f)) { brain.broll.skip() }
        }
    }
    if (showing != null) GhostButton("Tutup B-roll: $showing", icon = Icons.Filled.HideImage) { brain.broll.hide() }
    Text("Perintah suara: pasang saran, lewati saran, tutup b roll, nyalakan atau matikan saran b roll. Atur gambar dan kata khusus di Pengaturan, Saran B-roll.", color = Neon.Muted)
}
