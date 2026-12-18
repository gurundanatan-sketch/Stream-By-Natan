package com.natan.streambynatan.features

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.BrollMedia
import com.natan.streambynatan.live.LiveBus
import com.natan.streambynatan.live.LiveEngine
import com.natan.streambynatan.overlay.Brand
import com.natan.streambynatan.overlay.BrollItem
import com.natan.streambynatan.overlay.EmphasisTextItem
import com.natan.streambynatan.overlay.VideoOverlayItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * SARAN B-ROLL DARI UCAPAN (sama seperti di Natara Editor Pro, tapi langsung saat live):
 * kata yang kamu ucapkan dicocokkan dengan
 *  1. Kata khusus buatanmu (gambar/video, efek suara, teks, musik pilihanmu),
 *  2. Gambar/video B-roll milikmu (kata pemicunya diisi otomatis dari isi gambar),
 *  3. Kamus bawaan: efek suara, teks penekanan, dan suasana musik.
 * Mode Otomatis: langsung tampil. Mode Campuran: yang yakin langsung tampil, sisanya jadi saran.
 * Mode Saran: semua dibisikkan dulu, ucapkan "pasang saran" untuk memasangnya.
 */
object BrollLibrary {
    /** Kata yang dimunculkan sebagai teks penekanan besar di layar. */
    val textWords: List<String> = listOf(
        "penting", "ingat", "rahasia", "gratis", "promo", "diskon", "luar biasa", "haleluya", "amin", "puji tuhan",
        "terima kasih", "selamat datang", "jangan lupa", "wajib", "awas", "hati hati", "spesial", "terbaru", "viral",
        "subscribe", "follow", "share", "bagikan", "tuhan yesus memberkati", "semangat", "mantap",
    )

    /** Kata → suasana musik. */
    val moodWords: Map<String, List<String>> = mapOf(
        "sedih" to listOf("sedih", "menangis", "duka", "kehilangan", "kecewa", "terharu", "sakit hati"),
        "semangat" to listOf("semangat", "ayo bangkit", "bangkit", "jangan menyerah", "luar biasa", "gas"),
        "rohani" to listOf("berdoa", "mari berdoa", "doa", "penyembahan", "pujian", "firman tuhan", "tuhan yesus"),
        "santai" to listOf("santai", "ngobrol", "rileks", "ngopi", "santuy"),
        "tegang" to listOf("tegang", "seram", "horor", "misteri", "menegangkan", "hantu"),
    )
    val moods = listOf("sedih" to "Sedih / haru", "semangat" to "Semangat", "rohani" to "Rohani / doa", "santai" to "Santai", "tegang" to "Tegang / misteri")

    /** Nama benda dari pengenal gambar (bahasa Inggris) → kata Indonesia. */
    private val labelId = mapOf(
        "beach" to "pantai", "sea" to "laut", "ocean" to "laut", "sky" to "langit", "cloud" to "awan", "sunset" to "senja",
        "mountain" to "gunung", "tree" to "pohon", "flower" to "bunga", "plant" to "tanaman", "forest" to "hutan", "grass" to "rumput",
        "river" to "sungai", "lake" to "danau", "rain" to "hujan", "snow" to "salju", "water" to "air", "fire" to "api",
        "food" to "makanan", "fruit" to "buah", "vegetable" to "sayur", "coffee" to "kopi", "cup" to "gelas", "bread" to "roti",
        "cake" to "kue", "rice" to "nasi", "noodle" to "mi", "meat" to "daging", "fish" to "ikan", "dessert" to "makanan penutup",
        "car" to "mobil", "motorcycle" to "motor", "bicycle" to "sepeda", "bus" to "bus", "train" to "kereta", "airplane" to "pesawat",
        "boat" to "perahu", "ship" to "kapal", "road" to "jalan", "bridge" to "jembatan", "building" to "gedung", "house" to "rumah",
        "church" to "gereja", "city" to "kota", "room" to "ruangan", "kitchen" to "dapur", "bed" to "tempat tidur", "chair" to "kursi",
        "table" to "meja", "window" to "jendela", "door" to "pintu", "dog" to "anjing", "cat" to "kucing", "bird" to "burung",
        "horse" to "kuda", "cow" to "sapi", "chicken" to "ayam", "animal" to "hewan", "pet" to "hewan peliharaan", "baby" to "bayi",
        "child" to "anak", "person" to "orang", "people" to "orang", "crowd" to "keramaian", "smile" to "senyum", "hand" to "tangan",
        "musical instrument" to "alat musik", "guitar" to "gitar", "piano" to "piano", "drum" to "drum", "music" to "musik",
        "microphone" to "mikrofon", "book" to "buku", "paper" to "kertas", "pen" to "pena", "phone" to "hp", "mobile phone" to "hp",
        "computer" to "komputer", "laptop" to "laptop", "television" to "tv", "camera" to "kamera", "money" to "uang",
        "shoe" to "sepatu", "clothing" to "baju", "dress" to "gaun", "hat" to "topi", "glasses" to "kacamata", "bag" to "tas",
        "toy" to "mainan", "balloon" to "balon", "gift" to "hadiah", "christmas" to "natal", "candle" to "lilin", "cross" to "salib",
        "night" to "malam", "moon" to "bulan", "star" to "bintang", "sun" to "matahari", "light" to "cahaya", "garden" to "taman",
        "park" to "taman", "sports" to "olahraga", "ball" to "bola", "football" to "sepak bola", "running" to "lari", "swimming" to "renang",
        "party" to "pesta", "wedding" to "pernikahan", "cool" to "keren", "fun" to "seru", "team" to "tim", "desk" to "meja",
    )

    private val labeler by lazy { ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.7f).build()) }

    /** Kata pemicu otomatis dari isi gambar + nama file. Dipanggil di luar utas utama. */
    fun autoTags(b: Bitmap, fileName: String): String {
        val fromName = TextTools.normalize(fileName.substringBeforeLast('.').replace('_', ' ').replace('-', ' '))
            .split(' ').filter { it.length >= 3 && !it.all(Char::isDigit) && it !in listOf("img", "vid", "screenshot", "image", "video", "whatsapp", "jpg", "png", "mp4") }
        val labels = runCatching { Tasks.await(labeler.process(InputImage.fromBitmap(b, 0))) }.getOrNull().orEmpty()
            .mapNotNull { labelId[it.text.lowercase()] }
        return (labels + fromName).distinct().take(8).joinToString(", ")
    }

    private fun dir(context: Context) = File(context.filesDir, "broll").apply { mkdirs() }

    /** Menambah gambar/video B-roll dari galeri. Gambar disalin ke aplikasi; video tetap dibaca dari tempat aslinya. */
    suspend fun import(context: Context, uri: Uri): BrollMedia? = withContext(Dispatchers.IO) {
        runCatching {
            val type = context.contentResolver.getType(uri).orEmpty()
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull().orEmpty()
            val id = "br_" + System.currentTimeMillis() + "_" + (100..999).random()
            if (type.startsWith("video")) {
                val r = android.media.MediaMetadataRetriever(); r.setDataSource(context, uri)
                val frame = r.getFrameAtTime(1_000_000); r.release()
                val tags = frame?.let { autoTags(it, name) } ?: autoTags(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), name)
                BrollMedia(id, uri.toString(), "video", name, tags)
            } else {
                val bmp = decode(context, uri, 1280) ?: return@runCatching null
                val f = File(dir(context), "$id.jpg")
                f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                val tags = autoTags(bmp, name)
                bmp.recycle()
                BrollMedia(id, f.absolutePath, "image", name, tags)
            }
        }.getOrNull()
    }

    fun decode(context: Context, uri: Uri, max: Int): Bitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= max) sample *= 2
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    }.getOrNull()

    fun decodePath(path: String, max: Int): Bitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= max) sample *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    fun delete(m: BrollMedia) { if (m.type == "image") runCatching { File(m.path).delete() } }
}

/** Satu hal yang cocok dengan ucapan. */
data class BrollHit(
    /** image | video | sfx | text | music */
    val kind: String,
    val word: String,
    /** Alamat gambar/video, id efek suara, isi teks, atau alamat musik. */
    val value: String,
    val label: String,
    /** true = yakin (kata khusus / B-roll milikmu), dipasang langsung di mode Campuran. */
    val sure: Boolean,
    val mood: String = "",
    /** Kata khusus yang ditandai "selalu langsung": dipasang walau mode Saran. */
    val forced: Boolean = false,
)

object BrollMatcher {
    /** Apakah kata/frasa [k] ada di kalimat [n] (sudah dinormalisasi, diapit spasi). Akhiran -nya/-lah/-kan ikut cocok. */
    fun has(n: String, k: String): Boolean {
        if (k.isBlank()) return false
        if (n.contains(" $k ")) return true
        if (k.length >= 4) for (suf in listOf("nya", "lah", "kah", "kan", "an", "mu", "ku")) if (n.contains(" $k$suf ")) return true
        return false
    }

    private fun words(csv: String) = csv.split(',', ';', '\n').map { TextTools.normalize(it) }.filter { it.isNotBlank() }

    /** Semua yang cocok dengan kalimat, urut dari yang paling diutamakan. */
    fun match(text: String): List<BrollHit> {
        val s = Graph.settings.current
        val cfg = s.broll
        val n = " " + TextTools.normalize(text) + " "
        val ignore = words(cfg.ignoreWords)
        fun ok(k: String) = has(n, k) && ignore.none { it == k || it.contains(k) || k.contains(it) }
        val out = ArrayList<BrollHit>()
        // 1. kata khusus
        for (r in s.brollRules) {
            val w = words(r.words).firstOrNull { ok(it) } ?: continue
            if (r.media.isNotBlank() && cfg.images) out += BrollHit(r.mediaType, w, r.media, "${if (r.mediaType == "video") "video" else "gambar"} untuk kata $w", true, forced = r.always)
            if (r.sfx.isNotBlank() && cfg.sfx) out += BrollHit("sfx", w, r.sfx, "efek suara ${sfxName(r.sfx)}", true, forced = r.always)
            if (r.text.isNotBlank() && cfg.text) out += BrollHit("text", w, r.text, "teks ${r.text}", true, forced = r.always)
            if (r.music.isNotBlank() && cfg.music) out += BrollHit("music", w, r.music, "musik untuk kata $w", true, forced = r.always)
        }
        // 2. B-roll milikmu
        if (cfg.images) for (m in s.brollMedia) {
            val w = words(m.tags).firstOrNull { ok(it) } ?: continue
            out += BrollHit(m.type, w, m.path, "${if (m.type == "video") "video" else "gambar"} ${m.name.substringBeforeLast('.').ifBlank { w }}", true)
        }
        // 3. kamus bawaan
        if (cfg.builtinWords) {
            if (cfg.sfx) {
                // pustaka efek suara: kata pemicu & nama setiap efek; yang paling panjang (paling khusus) dipilih
                var best: Pair<String, String>? = null
                for (e in Graph.sounds.effects) if (e.auto) for (k in (e.keywords.split(',') + e.label.filter { !it.isDigit() })) {
                    val kk = TextTools.normalize(k); if (kk.length < 3) continue
                    if ((best == null || kk.length > best.first.length) && ok(kk)) best = kk to e.id
                }
                best?.let { (w, id) -> out += BrollHit("sfx", w, id, "efek suara ${sfxName(id)}", false) }
                // efek suara buatanmu yang namanya diucapkan
                // efek suara buatanmu (tanpa batas jumlah): nama & kata pemicunya; didahulukan dari pustaka
                for (c in s.customSounds) {
                    val k = (c.keywords.split(',') + c.name).map { TextTools.normalize(it) }.filter { it.length >= 3 }.firstOrNull { ok(it) } ?: continue
                    out.add(out.indexOfFirst { it.kind == "sfx" && !it.forced && !it.sure }.let { if (it < 0) out.size else it }, BrollHit("sfx", k, c.id, "efek suara ${c.name}", true))
                    break
                }
            }
            if (cfg.text) BrollLibrary.textWords.firstOrNull { ok(TextTools.normalize(it)) }?.let { w -> out += BrollHit("text", w, w.replaceFirstChar { it.uppercase() }, "teks $w", false) }
            if (cfg.music) for ((mood, list) in BrollLibrary.moodWords) {
                val path = cfg.moodMusic[mood].orEmpty(); if (path.isBlank()) continue
                val w = list.firstOrNull { ok(TextTools.normalize(it)) } ?: continue
                out += BrollHit("music", w, path, "musik suasana $mood", false, mood)
            }
        }
        // satu saja untuk setiap jenis (yang paling diutamakan)
        return out.distinctBy { if (it.kind == "video") "image" else it.kind }
    }

    fun sfxName(id: String): String =
        Graph.sounds.effects.firstOrNull { it.id == id }?.label ?: Graph.settings.current.customSounds.firstOrNull { it.id == id }?.name ?: id
}

/** Menjalankan saran B-roll saat live. */
class BrollShow(private val context: Context, private val engine: LiveEngine) {
    private val g = Graph
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val lastKind = HashMap<String, Long>()
    private val lastWord = HashMap<String, Long>()
    @Volatile var pending: List<BrollHit> = emptyList(); private set
    private var pendingAt = 0L
    @Volatile var showing: String? = null; private set

    private fun gapSec(kind: String): Int {
        val base = when (g.settings.current.broll.density) { "low" -> 45; "high" -> 10; else -> 20 }
        return when (kind) { "music" -> 180; "sfx" -> base / 2; else -> base }
    }

    /** Dari pengenal suara: satu kalimat selesai diucapkan. */
    fun onPhrase(text: String) {
        val cfg = g.settings.current.broll
        if (!cfg.enabled) return
        val now = System.currentTimeMillis()
        val hits = BrollMatcher.match(text).filter { h ->
            val k = if (h.kind == "video") "image" else h.kind
            now - (lastKind[k] ?: 0L) >= gapSec(k) * 1000L && now - (lastWord[h.word] ?: 0L) >= 60_000L
        }
        // Gemini (gratis, kunci milik pengguna) jadi pemilih utama. Saran lama dipakai sebagai cadangan
        // kalau pengguna belum punya kunci Gemini, atau Gemini sedang gagal / kuotanya habis.
        val ai = g.settings.current.assistant
        if (ai.brollAi && Gemini.hasAnyTextKey && now >= aiBackoffUntil) {
            if (aiBusy) return
            val trig = triggered(text, ai.brollTriggers)
            val words = TextTools.normalize(text).split(' ').count { it.isNotBlank() }
            // hemat kuota: kalimat pendek dilewati, dan paling sering sekali tiap 10 detik (kata pemicu langsung dipanggil)
            if (!trig && (words < 4 || now - lastAiAt < 10_000)) return
            lastAiAt = now; aiBusy = true
            scope.launch {
                val r = kotlinx.coroutines.withTimeoutOrNull(7000) { runCatching { aiPick(text) } }
                aiBusy = false
                val picked = r?.getOrNull()
                if (picked == null) { aiBackoffUntil = System.currentTimeMillis() + 60_000; dispatch(hits, System.currentTimeMillis()) }
                else dispatch(picked, System.currentTimeMillis())
            }
            return
        }
        dispatch(hits, now)
    }

    @Volatile private var aiBusy = false
    private var aiBackoffUntil = 0L

    private var lastAiAt = 0L

    private fun triggered(text: String, csv: String): Boolean {
        val n = " " + TextTools.normalize(text) + " "
        return csv.split(',', ';', '\n').map { TextTools.normalize(it) }.any { it.isNotBlank() && n.contains(" $it ") }
    }

    /** Gemini memilih B-roll yang paling pas dari koleksimu + pustaka bawaan. */
    private suspend fun aiPick(text: String): List<BrollHit> {
        val s = g.settings.current
        val cfg = s.broll
        val media = if (cfg.images) s.brollMedia.take(80) else emptyList()
        val sfx = if (cfg.sfx) (g.sounds.effects.filter { it.auto }.map { it.id to it.label } + s.customSounds.map { it.id to it.name }).take(120) else emptyList()
        val moods = if (cfg.music) BrollLibrary.moods.filter { cfg.moodMusic[it.first].orEmpty().isNotBlank() } else emptyList()
        // tidak ada yang bisa dipilih Gemini → pakai saran lama
        if (media.isEmpty() && sfx.isEmpty() && moods.isEmpty() && !cfg.text) throw IllegalStateException("kosong")
        val prompt = buildString {
            append("Host sedang live dan baru saja mengucapkan: \"").append(text.take(400)).append("\"\n")
            append("Pilih pelengkap visual/suara yang PALING PAS dengan makna kalimat itu. Boleh kosong bila tidak ada yang cocok.\n")
            if (media.isNotEmpty()) { append("GAMBAR/VIDEO (id | nama | isi):\n"); media.forEach { append(it.id).append(" | ").append(it.name).append(" | ").append(it.tags).append('\n') } }
            if (sfx.isNotEmpty()) { append("EFEK SUARA (id | nama):\n"); sfx.forEach { append(it.first).append(" | ").append(it.second).append('\n') } }
            if (moods.isNotEmpty()) append("SUASANA MUSIK: ").append(moods.joinToString(", ") { it.first }).append('\n')
            if (cfg.text) append("TEKS PENEKANAN: 1–3 kata kunci dari kalimat itu (huruf kapital di awal), atau kosong.\n")
            append("Jawab JSON: {\"media_id\":\"\",\"sfx_id\":\"\",\"text\":\"\",\"mood\":\"\",\"word\":\"kata pemicu dari kalimat\"}")
        }
        val o = Gemini.parseJson(Gemini.text(prompt, json = true, temperature = 0.3)) ?: throw IllegalStateException("parse")
        val w = o.optString("word").ifBlank { "gemini" }
        val out = ArrayList<BrollHit>()
        media.firstOrNull { it.id == o.optString("media_id") }?.let { m ->
            out += BrollHit(m.type, w, m.path, "${if (m.type == "video") "video" else "gambar"} ${m.name.substringBeforeLast('.').ifBlank { w }}", true)
        }
        sfx.firstOrNull { it.first == o.optString("sfx_id") }?.let { out += BrollHit("sfx", w, it.first, "efek suara ${it.second}", true) }
        o.optString("text").trim().take(40).takeIf { cfg.text && it.isNotBlank() }?.let { out += BrollHit("text", w, it, "teks $it", true) }
        moods.firstOrNull { it.first == o.optString("mood") }?.let { out += BrollHit("music", w, cfg.moodMusic[it.first].orEmpty(), "musik suasana ${it.first}", true, it.first) }
        val now = System.currentTimeMillis()
        return out.filter { h -> val k = if (h.kind == "video") "image" else h.kind; now - (lastKind[k] ?: 0L) >= gapSec(k) * 1000L }
    }

    private fun dispatch(hits: List<BrollHit>, now: Long) {
        val cfg = g.settings.current.broll
        if (hits.isEmpty()) return
        val (apply, suggest) = when (cfg.mode) {
            "auto" -> hits to emptyList()
            "suggest" -> hits.partition { it.forced }
            else -> hits.partition { it.sure }
        }
        apply.forEach { applyHit(it) }
        if (suggest.isNotEmpty()) {
            pending = suggest; pendingAt = now
            suggest.forEach { lastWord[it.word] = now }
            g.tts.whisper("Saran " + suggest.joinToString(", ") { it.label } + ". Ucapkan pasang saran.")
            main.removeCallbacks(expire); main.postDelayed(expire, 15_000)
        }
    }

    private val expire = Runnable { pending = emptyList() }

    fun accept() {
        val p = pending
        if (p.isEmpty() || System.currentTimeMillis() - pendingAt > 15_000) { g.tts.whisper("Tidak ada saran."); pending = emptyList(); return }
        pending = emptyList()
        p.forEach { applyHit(it) }
        g.tts.whisper("Saran dipasang.")
    }

    fun skip() { if (pending.isNotEmpty()) { pending = emptyList(); g.tts.whisper("Saran dilewati.") } }

    /** Memasang satu hal ke siaran. */
    fun applyHit(h: BrollHit) {
        val now = System.currentTimeMillis()
        lastKind[if (h.kind == "video") "image" else h.kind] = now; lastWord[h.word] = now
        val cfg = g.settings.current.broll
        val stage = engine.stageHost.stage
        when (h.kind) {
            "image" -> scope.launch {
                val b = withContext(Dispatchers.IO) {
                    if (h.value.startsWith("content:")) BrollLibrary.decode(context, Uri.parse(h.value), 1280) else BrollLibrary.decodePath(h.value, 1280)
                } ?: return@launch
                stage.show(ID, BrollItem(b, null, cfg.display, cfg.sizePct, cfg.position), cfg.durationSec.coerceIn(2, 30) * 1000L)
                showing = h.label
                main.postDelayed({ if (!stage.isShowing(ID)) showing = null }, cfg.durationSec * 1000L + 500)
            }
            "video" -> scope.launch {
                val frames = withContext(Dispatchers.IO) { VideoOverlayItem.load(context, Uri.parse(h.value), maxSeconds = cfg.durationSec.coerceIn(2, 20)) }
                if (frames.isEmpty()) return@launch
                stage.show(ID, BrollItem(null, frames, cfg.display, cfg.sizePct, cfg.position), cfg.durationSec.coerceIn(2, 30) * 1000L)
                showing = h.label
            }
            "sfx" -> g.sounds.play(h.value, cfg.sfxVolume, g.settings.current.customSounds)
            "text" -> stage.show(TEXT_ID, EmphasisTextItem(h.value, Brand.current()), 2800)
            "music" -> g.sounds.startMusic("", h.value, true)
        }
        LiveBus.feed("✨ B-roll: ${h.label}")
    }

    fun hide() { engine.stageHost.stage.hide(ID); engine.stageHost.stage.hide(TEXT_ID); showing = null }

    fun stop() { hide(); pending = emptyList(); main.removeCallbacks(expire) }

    companion object { const val ID = "broll"; const val TEXT_ID = "broll_text" }
}
