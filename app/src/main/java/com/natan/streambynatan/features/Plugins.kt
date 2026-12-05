package com.natan.streambynatan.features

import android.content.Context
import android.net.Uri
import com.natan.streambynatan.core.Graph
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * SISTEM PLUGIN tampilan & suara.
 * Seperti colokan listrik: mesinnya dibuat sekali, lalu setiap desain (gaya thumbnail, tema musiman, transisi,
 * layar pembuka, animasi notifikasi, filter, latar, musik, efek suara) adalah "plugin" terpisah dengan bentuk yang sama.
 * - Plugin bawaan didaftarkan di sini.
 * - Plugin tambahan bisa diimpor sebagai PAKET (.json) tanpa update aplikasi (Pengaturan, Paket brand & tampilan, Impor paket).
 *   Ke depan paket bisa diunduh dari server.
 */
object Plugins {
    enum class Kind(val label: String) {
        THUMBNAIL("Gaya thumbnail"), THEME("Tema musiman"), STINGER("Transisi berefek"), OPENING("Layar pembuka"),
        ALERT("Animasi notifikasi"), FILTER("Filter"), BACKGROUND("Latar"), MUSIC("Musik"), SFX("Efek suara"),
    }

    /** Satu plugin: id unik, nama tampilan, jenis, dan data bebas (warna, kata kunci, partikel, dll.). */
    data class Plugin(val id: String, val name: String, val kind: Kind, val data: JSONObject = JSONObject(), val builtIn: Boolean = true) {
        fun colors(): List<Int> = data.optJSONArray("colors")?.let { a -> (0 until a.length()).map { parseColor(a.optString(it)) } } ?: emptyList()
        fun str(key: String, def: String = "") = data.optString(key, def)
        fun num(key: String, def: Double) = data.optDouble(key, def)
        fun words(): List<String> = data.optJSONArray("keywords")?.let { a -> (0 until a.length()).map { a.optString(it).lowercase() } } ?: emptyList()
    }

    private val imported = ArrayList<Plugin>()
    @Volatile private var loaded = false

    private fun parseColor(s: String): Int = runCatching { android.graphics.Color.parseColor(if (s.startsWith("#")) s else "#$s") }.getOrDefault(0xFFD4AF37.toInt())

    private fun j(vararg pairs: Pair<String, Any>): JSONObject = JSONObject().apply { pairs.forEach { (k, v) -> put(k, if (v is List<*>) JSONArray(v) else v) } }

    // ------------------------------------------------------------ plugin bawaan
    /** Gaya thumbnail: warna latar, kata kunci judul yang cocok, berkas cahaya, bokeh. */
    private val thumbnails = listOf(
        Plugin("cahaya_emas", "Cahaya Emas (ibadah, rohani)", Kind.THUMBNAIL, j("colors" to listOf("#1a1206", "#5c3d0c", "#f4d27a"), "keywords" to listOf("ibadah", "doa", "renungan", "firman", "khotbah", "pujian", "rohani", "gereja", "kebaktian", "persekutuan", "minggu", "natal", "paskah"), "rays" to true, "bokeh" to true)),
        Plugin("panggung_musik", "Panggung Musik", Kind.THUMBNAIL, j("colors" to listOf("#12051f", "#6d1b9c", "#ff3da8"), "keywords" to listOf("musik", "lagu", "nyanyi", "konser", "cover", "akustik", "band", "worship", "karaoke"), "rays" to true, "bokeh" to true)),
        Plugin("santai_hangat", "Ngobrol Santai", Kind.THUMBNAIL, j("colors" to listOf("#2a120c", "#a64b2a", "#ffc28a"), "keywords" to listOf("ngobrol", "santai", "curhat", "cerita", "sharing", "nongkrong", "q&a", "tanya jawab", "podcast"), "rays" to false, "bokeh" to true)),
        Plugin("edukasi_bersih", "Belajar & Edukasi", Kind.THUMBNAIL, j("colors" to listOf("#061a33", "#0c5fa8", "#8fd3ff"), "keywords" to listOf("belajar", "kelas", "tutorial", "edukasi", "kursus", "pelajaran", "seminar", "webinar", "tips", "cara"), "rays" to false, "bokeh" to false)),
        Plugin("malam_bulan", "Malam & Renungan", Kind.THUMBNAIL, j("colors" to listOf("#020617", "#1e2a5a", "#c7d2fe"), "keywords" to listOf("malam", "tengah malam", "tenang", "refleksi", "hening"), "rays" to true, "bokeh" to true)),
        Plugin("neon_game", "Game & Neon", Kind.THUMBNAIL, j("colors" to listOf("#05010f", "#3b0a8f", "#22e5ff"), "keywords" to listOf("game", "main", "mabar", "gaming", "esport", "turnamen", "ml", "pubg", "ff", "minecraft"), "rays" to false, "bokeh" to true)),
        Plugin("jualan_cerah", "Jualan & Promo", Kind.THUMBNAIL, j("colors" to listOf("#1f0505", "#c2410c", "#fde047"), "keywords" to listOf("jual", "promo", "diskon", "flash sale", "produk", "review", "unboxing", "toko", "murah"), "rays" to true, "bokeh" to false)),
        Plugin("natara_gold", "Natara Elegan (bawaan)", Kind.THUMBNAIL, j("colors" to listOf("#070a14", "#2a1f0b", "#d4af37"), "keywords" to listOf<String>(), "rays" to true, "bokeh" to true)),
    )

    /** Tema musiman (untuk semua kalangan): warna aksen & hiasan yang melayang di layar. */
    private val themes = listOf(
        Plugin("tahun_baru", "Tahun Baru", Kind.THEME, j("colors" to listOf("#fde047", "#f472b6"), "particles" to "kembang_api", "month" to 1)),
        Plugin("imlek", "Imlek", Kind.THEME, j("colors" to listOf("#dc2626", "#facc15"), "particles" to "lampion", "month" to 2)),
        Plugin("ramadan", "Ramadan & Lebaran", Kind.THEME, j("colors" to listOf("#065f46", "#fbbf24"), "particles" to "bintang", "month" to 3)),
        Plugin("nyepi", "Nyepi", Kind.THEME, j("colors" to listOf("#1e293b", "#e2e8f0"), "particles" to "bintang", "month" to 3)),
        Plugin("paskah", "Paskah", Kind.THEME, j("colors" to listOf("#a78bfa", "#fef3c7"), "particles" to "kelopak", "month" to 4)),
        Plugin("waisak", "Waisak", Kind.THEME, j("colors" to listOf("#f59e0b", "#fef3c7"), "particles" to "lampion", "month" to 5)),
        Plugin("kemerdekaan", "Kemerdekaan (17 Agustus)", Kind.THEME, j("colors" to listOf("#dc2626", "#ffffff"), "particles" to "konfeti_merah_putih", "month" to 8)),
        Plugin("natal", "Natal", Kind.THEME, j("colors" to listOf("#16a34a", "#dc2626"), "particles" to "salju", "month" to 12)),
        Plugin("ulang_tahun", "Ulang tahun", Kind.THEME, j("colors" to listOf("#ec4899", "#38bdf8"), "particles" to "balon", "month" to 0)),
    )

    /** Transisi berefek (stinger). */
    private val stingers = listOf(
        Plugin("sapuan_emas", "Sapuan Emas", Kind.STINGER, j("style" to "sweep")),
        Plugin("kilau_logo", "Kilau Logo", Kind.STINGER, j("style" to "logo")),
        Plugin("tirai", "Tirai", Kind.STINGER, j("style" to "curtain")),
    )

    /** Layar pembuka (template sinematik yang sudah ada + layar pembuka emas yang baru). */
    private fun openings(): List<Plugin> = listOf(Plugin("emas_epik", "Emas Epik (hitung mundur 10 detik)", Kind.OPENING)) +
        com.natan.streambynatan.overlay.Cinematics.templates.map { (id, name) -> Plugin(id, name, Kind.OPENING) }

    private val alerts = listOf(
        Plugin("kilau_emas", "Kilau Emas", Kind.ALERT, j("colors" to listOf("#d4af37", "#fff3c4"))),
        Plugin("bintang", "Bintang", Kind.ALERT, j("colors" to listOf("#22e5ff", "#8b5cff"))),
        Plugin("konfeti", "Konfeti", Kind.ALERT, j("colors" to listOf("#ff3da8", "#fde047"))),
    )

    private fun ensure(context: Context = Graph.app) {
        if (loaded) return
        loaded = true
        runCatching {
            dir(context).listFiles { f -> f.extension == "json" }?.forEach { f -> runCatching { parsePack(f.readText()) }.getOrNull()?.let { imported += it } }
        }
    }

    private fun dir(context: Context) = File(context.filesDir, "plugins").apply { mkdirs() }

    /** Semua plugin satu jenis (bawaan + paket yang diimpor). */
    fun all(kind: Kind): List<Plugin> {
        ensure()
        val builtIn: List<Plugin> = when (kind) {
            Kind.THUMBNAIL -> thumbnails
            Kind.THEME -> themes
            Kind.STINGER -> stingers
            Kind.OPENING -> openings()
            Kind.ALERT -> alerts
            Kind.FILTER -> Filters.presets.map { Plugin(it.id, it.label, Kind.FILTER) }
            Kind.BACKGROUND -> BackgroundPresets.all.map { Plugin(it.id, it.label, Kind.BACKGROUND) }
            Kind.MUSIC -> runCatching { Graph.sounds.musicTracks.map { Plugin(it.id, it.label, Kind.MUSIC) } }.getOrDefault(emptyList())
            Kind.SFX -> runCatching { Graph.sounds.effects.map { Plugin(it.id, it.label, Kind.SFX) } }.getOrDefault(emptyList())
        }
        return builtIn + imported.filter { it.kind == kind }
    }

    fun byId(kind: Kind, id: String): Plugin? = all(kind).firstOrNull { it.id == id }

    /** Gaya thumbnail yang paling cocok dengan judul & deskripsi siaran. */
    fun thumbnailFor(title: String, description: String, chosen: String): Plugin {
        if (chosen.isNotBlank()) byId(Kind.THUMBNAIL, chosen)?.let { return it }
        val text = " " + (title + " " + description).lowercase() + " "
        val scored = all(Kind.THUMBNAIL).map { p -> p to p.words().count { w -> w.isNotBlank() && text.contains(w) } }
        return scored.filter { it.second > 0 }.maxByOrNull { it.second }?.first ?: thumbnails.last()
    }

    /**
     * Paket plugin (.json): { "name": "...", "plugins": [ { "kind": "theme", "id": "...", "name": "...", ... } ] }
     * atau satu plugin saja. Hanya berisi data (warna, kata kunci, jenis hiasan), bukan kode, jadi aman.
     */
    private fun parsePack(text: String): List<Plugin> {
        val root = JSONObject(text)
        val arr = root.optJSONArray("plugins") ?: JSONArray().put(root)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val kind = runCatching { Kind.valueOf(o.optString("kind").uppercase()) }.getOrNull() ?: return@mapNotNull null
            val id = o.optString("id").replace(Regex("[^a-z0-9_]"), "").take(40)
            if (id.isBlank()) return@mapNotNull null
            Plugin("pk_$id", o.optString("name", id).take(60), kind, o, builtIn = false)
        }
    }

    /** Mengimpor paket plugin dari file. Mengembalikan jumlah plugin yang ditambahkan, atau pesan galat. */
    fun importPack(context: Context, uri: Uri): String = runCatching {
        val text = context.contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() } ?: return "File tidak bisa dibuka."
        if (text.length > 500_000) return "Paket terlalu besar."
        val list = parsePack(text)
        if (list.isEmpty()) return "Paket tidak berisi plugin yang dikenali."
        File(dir(context), "paket_${System.currentTimeMillis()}.json").writeText(text)
        imported += list
        "${list.size} plugin ditambahkan: " + list.joinToString(", ") { it.name }
    }.getOrElse { "Paket tidak valid: ${it.message}" }
}
