package com.natan.streambynatan.ui

import android.graphics.Bitmap
import android.net.Uri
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
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.AppSettings
import com.natan.streambynatan.features.Gallery
import com.natan.streambynatan.features.Gemini
import com.natan.streambynatan.features.StudioAi
import com.natan.streambynatan.features.ThumbDesign
import com.natan.streambynatan.features.ThumbLayer
import com.natan.streambynatan.features.ThumbStudio
import com.natan.streambynatan.live.LiveBus
import com.natan.streambynatan.ui.theme.Neon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Studio thumbnail bergaya Canva yang ramah TalkBack:
 * buat desain (template + latar AI + foto orang + judul + komentar), lalu edit per lapisan
 * dengan tombol atau perintah kalimat, simpan sebagai draf, dan ekspor.
 */
@Composable
fun ThumbStudioSection(activity: MainActivity, s: AppSettings) {
    val scope = rememberCoroutineScope()
    var drafts by remember { mutableStateOf(ThumbStudio.list(activity)) }
    var current by remember { mutableStateOf<ThumbDesign?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var warnings by remember { mutableStateOf<List<String>>(emptyList()) }
    var selected by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }

    // formulir desain baru
    var template by remember { mutableStateOf("auto") }
    var rw by remember { mutableStateOf("16") }
    var rh by remember { mutableStateOf("9") }
    var prompt by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var subtitle by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<Uri?>(null) }
    var commentId by remember { mutableStateOf("") }
    var aiBg by remember { mutableStateOf(true) }
    var command by remember { mutableStateOf("") }
    var bgExtra by remember { mutableStateOf("") }

    fun say(t: String) { status = t; activity.message.value = t }
    fun edit(nd: ThumbDesign) { current = ThumbStudio.save(activity, nd); drafts = ThumbStudio.list(activity) }
    fun open(d: ThumbDesign) { current = d; selected = d.layers.firstOrNull { it.kind == "text" }?.id ?: d.layers.firstOrNull()?.id.orEmpty() }

    LaunchedEffect(current) {
        val d = current ?: run { preview = null; warnings = emptyList(); return@LaunchedEffect }
        val (bmp, warn) = withContext(Dispatchers.Default) { ThumbStudio.render(activity, d, 960) to ThumbStudio.warnings(activity, d) }
        preview = bmp; warnings = warn
    }

    if (busy.isNotBlank()) Text(busy, color = Neon.Cyan, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    if (status.isNotBlank()) Text(status, color = Neon.Muted, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })

    val d = current
    if (d == null) {
        // ------------------------------------------------------------ desain baru
        GlassCard {
            SectionTitle("Buat thumbnail")
            Text("Hasilnya desain berlapis yang masih bisa diedit seperti di Canva: latar, foto orang, judul, subjudul, komentar. Wajah di foto tidak diubah AI.", color = Neon.Muted)
            ChoiceRow("Gaya (template)", listOf("auto" to "Dipilihkan AI") + ThumbStudio.templates.map { it.id to it.label }, template) { template = it }
            ChoiceRow("Ukuran", StudioAi.ratios.map { "${it.first}:${it.second}" to it.third } + ("custom" to "Ukuran bebas"),
                StudioAi.ratios.firstOrNull { "${it.first}" == rw && "${it.second}" == rh }?.let { "${it.first}:${it.second}" } ?: "custom") { v ->
                if (v != "custom") { rw = v.substringBefore(':'); rh = v.substringAfter(':') }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Lebar", rw, Modifier.weight(1f), number = true) { rw = it.filter(Char::isDigit).take(4) }
                Field("Tinggi", rh, Modifier.weight(1f), number = true) { rh = it.filter(Char::isDigit).take(4) }
            }
            Field("Gambaran suasana latar (contoh: studio podcast malam, lampu neon ungu)", prompt, singleLine = false, minLines = 2) { prompt = it }
            Field("Judul di thumbnail (kosongkan supaya dibuatkan AI)", title) { title = it }
            Field("Subjudul (opsional)", subtitle) { subtitle = it }
            Text("Foto orang: " + if (photo == null) "belum dipilih" else "sudah dipilih. Orangnya dipotong dari latar di HP, wajah tetap asli.", color = Neon.Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton(if (photo == null) "Pilih foto orang" else "Ganti foto orang", Modifier.weight(1f), Icons.Filled.Face) { activity.pick(arrayOf("image/*")) { photo = it } }
                if (photo != null) GhostButton("Tanpa foto orang", Modifier.weight(1f), Icons.Filled.Close) { photo = null }
            }
            val comments = s.reviewComments
            if (comments.isNotEmpty()) ChoiceRow("Komentar review (opsional)", listOf("" to "Tanpa komentar") + comments.mapIndexed { i, c ->
                c.id to "Komentar ${i + 1}: ${c.account.ifBlank { "tanpa nama" }}, ${c.text.take(70)}"
            }, commentId) { commentId = it }
            SwitchRow("Latar dari AI", aiBg, "Latar sinematik dibuat AI milik Natara (gratis, ada jatah harian). Matikan untuk latar warna gradasi.") { aiBg = it }
            NeonButton(if (busy.isBlank()) "Buat desain" else "Sedang membuat…", Modifier.heightIn(min = 56.dp), icon = Icons.Filled.AutoAwesome, enabled = busy.isBlank()) {
                if (prompt.isBlank() && title.isBlank()) { say("Isi gambaran latar atau judul dulu."); return@NeonButton }
                val w = rw.toIntOrNull()?.coerceIn(1, 9999) ?: 16; val h = rh.toIntOrNull()?.coerceIn(1, 9999) ?: 9
                busy = "Membuat desain, biasanya 10 sampai 30 detik…"
                scope.launch {
                    runCatching {
                        ThumbStudio.create(activity, prompt.ifBlank { title }, title, subtitle, template, w, h, photo,
                            comments.firstOrNull { it.id == commentId }, s.reviewDisplay.blurIdentity, aiBg)
                    }.onSuccess { r ->
                        open(r.design); drafts = ThumbStudio.list(activity)
                        say("Desain jadi. " + r.note + " " + ThumbStudio.describe(activity, r.design))
                    }.onFailure { say("Gagal membuat desain: ${it.message?.take(80)}") }
                    busy = ""
                }
            }
        }
        // ------------------------------------------------------------ draf
        if (drafts.isNotEmpty()) GlassCard {
            SectionTitle("Draf thumbnail (${drafts.size})")
            drafts.take(12).forEach { x ->
                Text("${x.name}, ${x.w}:${x.h}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("Buka", Modifier.weight(1f), Icons.Filled.Edit) { open(x); say("Draf ${x.name} dibuka.") }
                    GhostButton("Salin", Modifier.weight(1f), Icons.Filled.ContentCopy) { val c = ThumbStudio.duplicate(activity, x); drafts = ThumbStudio.list(activity); open(c); say("Salinan dibuat dan dibuka. Ganti judulnya untuk episode baru.") }
                    GhostButton("Hapus", Modifier.weight(1f), Icons.Filled.Delete) { ThumbStudio.delete(activity, x); drafts = ThumbStudio.list(activity); say("Draf dihapus.") }
                }
            }
        }
        return
    }

    // ---------------------------------------------------------------- editor
    val desc = remember(d) { ThumbStudio.describe(activity, d) }
    GlassCard {
        SectionTitle("Edit: ${d.name}")
        preview?.let { Image(it.asImageBitmap(), contentDescription = desc, modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) }
        if (warnings.isEmpty()) Text("Tidak ada yang bertabrakan.", color = Neon.Muted)
        else Text("Perhatian: " + warnings.joinToString(" "), color = Neon.Amber, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Bacakan desain", Modifier.weight(1f), Icons.Filled.RecordVoiceOver) { say(desc) }
            GhostButton("Tutup", Modifier.weight(1f), Icons.Filled.Close) { current = null }
        }
    }

    // perintah kalimat
    GlassCard {
        SectionTitle("Perintah edit")
        Text("Ketik atau pakai dikte keyboard. Contoh: pindahkan judul ke kanan atas; fotonya perbesar sedikit; judul warna kuning garis hitam; tambah tulisan PART 2 di kiri bawah.", color = Neon.Muted)
        Field("Perintah", command, singleLine = false) { command = it }
        NeonButton(if (busy.isBlank()) "Terapkan perintah" else "Tunggu…", icon = Icons.Filled.Check, enabled = busy.isBlank() && command.isNotBlank()) {
            busy = "Menerapkan…"
            scope.launch {
                val (nd, msg) = runCatching { ThumbStudio.command(activity, d, command) }.getOrElse { Pair(d, Gemini.friendly(it)) }
                if (nd != d) edit(nd)
                say(msg); command = ""; busy = ""
            }
        }
    }

    // lapisan
    GlassCard {
        SectionTitle("Lapisan")
        ChoiceRow("Pilih lapisan", d.layers.mapIndexed { i, l -> l.id to "${i + 1}. " + ThumbStudio.describeLayer(activity, l) }, selected) { selected = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Tambah teks", Modifier.weight(1f), Icons.Filled.TextFields) { val nd = ThumbStudio.addText(d, "TULISAN BARU"); edit(nd); selected = nd.layers.last().id; say("Teks baru ditambahkan di tengah. Ubah isinya di bawah.") }
            GhostButton("Tambah logo", Modifier.weight(1f), Icons.Filled.AddPhotoAlternate) {
                activity.pick(arrayOf("image/*")) { u -> ThumbStudio.addImage(activity, d, u)?.let { nd -> edit(nd); selected = nd.layers.last().id; say("Logo ditambahkan di kiri atas.") } }
            }
        }
    }
    d.layers.firstOrNull { it.id == selected }?.let { l -> LayerControls(activity, d, l, ::edit, ::say) { id -> selected = id } }

    // latar
    GlassCard {
        SectionTitle("Latar")
        Text(if (d.bgPath.isNotBlank()) "Latar sekarang: gambar AI." else "Latar sekarang: warna gradasi ${ThumbStudio.colorName(d.bgTop)} ke ${ThumbStudio.colorName(d.bgBottom)}.", color = Neon.Muted)
        Field("Ubah suasana latar (opsional, contoh: lebih gelap, ada hujan)", bgExtra) { bgExtra = it }
        NeonButton(if (busy.isBlank()) "Latar baru dari AI" else "Tunggu…", icon = Icons.Filled.AutoAwesome, enabled = busy.isBlank()) {
            busy = "Membuat latar baru…"
            scope.launch { val (nd, msg) = ThumbStudio.newBackground(activity, d, bgExtra); if (nd != d) edit(nd); say(msg); busy = "" }
        }
        if (d.bgPath.isNotBlank()) GhostButton("Pakai latar warna saja", icon = Icons.Filled.FormatColorFill) { edit(d.copy(bgPath = "")); say("Latar diganti warna gradasi.") }
        ChoiceRow("Warna gradasi atas", ThumbStudio.colors.map { "${it.second}" to it.first }, "${d.bgTop}") { v -> edit(d.copy(bgTop = v.toInt())) }
        ChoiceRow("Warna gradasi bawah", ThumbStudio.colors.map { "${it.second}" to it.first }, "${d.bgBottom}") { v -> edit(d.copy(bgBottom = v.toInt())) }
        SwitchRow("Pinggiran gelap (vignette)", d.vignette, "Membuat bagian tengah lebih menonjol") { v -> edit(d.copy(vignette = v)) }
        ChoiceRow("Gaya", ThumbStudio.templates.map { it.id to it.label }, d.template) { v -> edit(d.copy(template = v, bgTop = ThumbStudio.template(v).top, bgBottom = ThumbStudio.template(v).bottom)) }
    }

    // ukuran & hasil
    GlassCard {
        SectionTitle("Ukuran & simpan")
        ChoiceRow("Ukuran", StudioAi.ratios.map { "${it.first}:${it.second}" to it.third }, "${d.w}:${d.h}") { v ->
            edit(ThumbStudio.resize(d, v.substringBefore(':').toInt(), v.substringAfter(':').toInt())); say("Ukuran diganti ke $v. Cek lagi posisinya.")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Simpan ke Galeri", Modifier.weight(1f), Icons.Filled.Download) {
                scope.launch {
                    val bytes = ThumbStudio.export(activity, d)
                    val ok = withContext(Dispatchers.IO) { Gallery.saveBytes(activity, bytes, "thumbnail_${d.name}_${d.w}x${d.h}") }
                    say(if (ok) "Thumbnail disimpan di Galeri, folder Natara Studio." else "Gagal menyimpan ke Galeri.")
                }
            }
            GhostButton("Pakai untuk YouTube", Modifier.weight(1f), Icons.Filled.Image) {
                scope.launch {
                    val bytes = ThumbStudio.export(activity, d)
                    val f = withContext(Dispatchers.IO) { com.natan.streambynatan.features.Thumbnails.save(activity, bytes) }
                    StudioAi.applyThumbnail(f)
                    say("Thumbnail dipakai untuk siaran YouTube berikutnya.")
                }
            }
        }
        if (LiveBus.stats.value.isLive && s.youtubeVideoId.isNotBlank()) GhostButton("Pasang ke siaran YouTube yang sedang live", icon = Icons.Filled.Upload) {
            scope.launch {
                val bytes = ThumbStudio.export(activity, d)
                say(runCatching { Graph.ytApi.setThumbnail(s.youtubeVideoId, bytes, "image/jpeg"); "Thumbnail siaran YouTube diganti." }.getOrElse { "Gagal mengganti thumbnail: ${it.message}" })
            }
        }
        GhostButton("Salin untuk episode baru", icon = Icons.Filled.ContentCopy) {
            val c = ThumbStudio.duplicate(activity, d); drafts = ThumbStudio.list(activity); open(c); say("Salinan dibuka. Ganti judulnya lewat lapisan Judul.")
        }
    }
}

/** Tombol-tombol untuk satu lapisan. */
@Composable
private fun LayerControls(activity: MainActivity, d: ThumbDesign, l: ThumbLayer, edit: (ThumbDesign) -> Unit, say: (String) -> Unit, select: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    fun upd(msg: String, f: (ThumbLayer) -> ThumbLayer) { edit(ThumbStudio.update(d, l.id, f)); say(msg) }
    val step = 0.04f
    GlassCard {
        SectionTitle("Atur: ${l.name}")
        if (l.kind == "text") Field("Isi teks", l.text, singleLine = false) { v -> edit(ThumbStudio.update(d, l.id) { it.copy(text = v) }) }
        ChoiceRow("Posisi", ThumbStudio.positions.map { it.first to it.first },
            ThumbStudio.positions.minBy { (_, p) -> (p.first - l.x) * (p.first - l.x) + (p.second - l.y) * (p.second - l.y) }.first) { v ->
            val p = ThumbStudio.positions.first { it.first == v }.second
            upd("${l.name} di $v.") { it.copy(x = p.first, y = p.second) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GhostButton("Kiri", Modifier.weight(1f), Icons.Filled.ArrowBack) { upd("Geser kiri.") { it.copy(x = (it.x - step).coerceIn(0f, 1f)) } }
            GhostButton("Kanan", Modifier.weight(1f), Icons.Filled.ArrowForward) { upd("Geser kanan.") { it.copy(x = (it.x + step).coerceIn(0f, 1f)) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GhostButton("Naik", Modifier.weight(1f), Icons.Filled.ArrowUpward) { upd("Naik.") { it.copy(y = (it.y - step).coerceIn(0f, 1f)) } }
            GhostButton("Turun", Modifier.weight(1f), Icons.Filled.ArrowDownward) { upd("Turun.") { it.copy(y = (it.y + step).coerceIn(0f, 1f)) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GhostButton("Perbesar", Modifier.weight(1f), Icons.Filled.ZoomIn) {
                upd("Diperbesar.") { if (it.kind == "text") it.copy(size = (it.size * 1.12f).coerceAtMost(0.4f), w = (it.w * 1.08f).coerceAtMost(1f)) else it.copy(w = (it.w * 1.12f).coerceAtMost(1.5f)) }
            }
            GhostButton("Perkecil", Modifier.weight(1f), Icons.Filled.ZoomOut) {
                upd("Diperkecil.") { if (it.kind == "text") it.copy(size = (it.size * 0.89f).coerceAtLeast(0.02f)) else it.copy(w = (it.w * 0.89f).coerceAtLeast(0.05f)) }
            }
        }
        val colorOptions = ThumbStudio.colors.map { "${it.second}" to it.first }
        if (l.kind == "text") {
            ChoiceRow("Huruf", ThumbStudio.fonts.map { it.id to it.label }, l.font) { v -> upd("Huruf diganti.") { it.copy(font = v) } }
            ChoiceRow("Warna tulisan", colorOptions, "${l.color}") { v -> upd("Warna tulisan ${ThumbStudio.colorName(v.toInt())}.") { it.copy(color = v.toInt()) } }
            SwitchRow("Garis tepi", l.strokeOn, "Garis di sekeliling huruf supaya jelas terbaca") { v -> upd(if (v) "Garis tepi menyala." else "Garis tepi mati.") { it.copy(strokeOn = v) } }
            if (l.strokeOn) ChoiceRow("Warna garis", colorOptions, "${l.strokeColor}") { v -> upd("Warna garis ${ThumbStudio.colorName(v.toInt())}.") { it.copy(strokeColor = v.toInt()) } }
            ChoiceRow("Kotak di belakang tulisan", listOf("0" to "Tanpa kotak") + colorOptions, "${l.boxColor}") { v -> upd(if (v == "0") "Tanpa kotak." else "Kotak ${ThumbStudio.colorName(v.toInt())}.") { it.copy(boxColor = v.toInt()) } }
        }
        if (l.kind == "text" || l.kind == "photo") {
            SwitchRow(if (l.kind == "photo") "Cahaya pinggir" else "Tulisan bercahaya", l.glow, "") { v -> upd(if (v) "Cahaya menyala." else "Cahaya mati.") { it.copy(glow = v) } }
            if (l.glow) ChoiceRow("Warna cahaya", colorOptions, "${l.glowColor}") { v -> upd("Cahaya ${ThumbStudio.colorName(v.toInt())}.") { it.copy(glowColor = v.toInt()) } }
        }
        SwitchRow("Bayangan", l.shadow, "") { v -> upd(if (v) "Bayangan menyala." else "Bayangan mati.") { it.copy(shadow = v) } }
        if (l.kind == "photo" || l.kind == "logo") GhostButton("Balik kiri-kanan", icon = Icons.Filled.Flip) { upd("Dibalik.") { it.copy(flip = !it.flip) } }
        if (l.kind == "photo") GhostButton("Ganti foto orang", icon = Icons.Filled.Face) {
            activity.pick(arrayOf("image/*")) { u ->
                say("Memotong foto…")
                scope.launch { ThumbStudio.replacePhoto(activity, d, l.id, u)?.let { edit(it); say("Foto diganti.") } ?: say("Foto tidak bisa dibaca.") }
            }
        }
        SwitchRow("Tampilkan", l.visible, "") { v -> upd(if (v) "Ditampilkan." else "Disembunyikan.") { it.copy(visible = v) } }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GhostButton("Ke depan", Modifier.weight(1f), Icons.Filled.FlipToFront) { edit(d.copy(layers = d.layers.filter { it.id != l.id } + l)); say("${l.name} paling depan.") }
            GhostButton("Ke belakang", Modifier.weight(1f), Icons.Filled.FlipToBack) { edit(d.copy(layers = listOf(l) + d.layers.filter { it.id != l.id })); say("${l.name} paling belakang.") }
        }
        GhostButton("Hapus lapisan ini", icon = Icons.Filled.Delete) {
            val nd = d.copy(layers = d.layers.filter { it.id != l.id }); edit(nd); select(nd.layers.firstOrNull()?.id.orEmpty()); say("${l.name} dihapus.")
        }
    }
}
