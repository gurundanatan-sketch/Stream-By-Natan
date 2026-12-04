package com.natan.streambynatan.features

import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.AppSettings
import com.natan.streambynatan.live.LiveService
import kotlin.math.roundToInt

/**
 * Pengatur volume lengkap (seperti mixer di OBS), tanpa perlu menggeser:
 * pilih kategorinya, lalu pilih angka persen. Bisa juga lewat suara: "musik 50 persen", "kecilkan musik".
 */
object Volumes {
    data class Cat(val id: String, val label: String, val max: Int, val words: List<String>)

    val cats = listOf(
        Cat("mic", "Mikrofon", 150, listOf("mikrofon", "suaraku", "suara saya")),
        Cat("guests", "Tamu & audio internal", 150, listOf("tamu", "audio internal", "suara tamu", "internal")),
        Cat("music", "Musik latar", 100, listOf("musik", "lagu")),
        Cat("sfx", "Efek suara", 100, listOf("efek", "efek suara", "sound efek")),
        Cat("tts", "Suara TTS", 100, listOf("tts", "suara bacaan", "pembaca", "robot")),
    )

    fun percent(s: AppSettings, id: String): Int = ((when (id) {
        "mic" -> s.micFx.micVolume
        "guests" -> s.micFx.internalVolume
        "music" -> s.music.volume
        "sfx" -> s.giftSfx.volume
        else -> s.tts.volume
    }) * 100).roundToInt()

    fun set(id: String, percent: Int) {
        val max = cats.firstOrNull { it.id == id }?.max ?: 100
        val v = percent.coerceIn(0, max) / 100f
        Graph.settings.update { s ->
            when (id) {
                "mic" -> s.copy(micFx = s.micFx.copy(micVolume = v))
                "guests" -> s.copy(micFx = s.micFx.copy(internalVolume = v))
                "music" -> s.copy(music = s.music.copy(volume = v))
                "sfx" -> s.copy(giftSfx = s.giftSfx.copy(volume = v))
                else -> s.copy(tts = s.tts.copy(volume = v))
            }
        }
        runCatching { LiveService.engine?.updateMicFx() }
        if (id == "music") Graph.mixer.musicGain = v
    }

    fun label(id: String) = cats.firstOrNull { it.id == id }?.label ?: id

    /**
     * Mengenali perintah volume dari ucapan. Mengembalikan kalimat konfirmasi, atau null kalau bukan perintah volume.
     * Contoh: "musik 50 persen", "volume tamu 80", "kecilkan musik", "keraskan mikrofon sedikit".
     */
    fun fromSpeech(words: List<String>): String? {
        val text = " " + words.joinToString(" ") + " "
        val cat = cats.firstOrNull { c -> c.words.any { w -> text.contains(" $w ") } } ?: return null
        val num = Regex("(\\d{1,3})").find(text)?.groupValues?.get(1)?.toIntOrNull()
        val down = listOf("kecilkan", "pelankan", "turunkan", "kurangi").any { text.contains(" $it ") }
        val up = listOf("keraskan", "besarkan", "naikkan", "tambah", "tambahkan").any { text.contains(" $it ") }
        val volWord = text.contains(" persen ") || text.contains(" volume ")
        val cur = percent(Graph.settings.current, cat.id)
        val target = when {
            num != null && (volWord || up || down || text.contains(" jadi ")) -> num
            down -> cur - (if (text.contains(" sedikit ")) 10 else 20)
            up -> cur + (if (text.contains(" sedikit ")) 10 else 20)
            text.contains(" bisukan ") || (text.contains(" matikan ") && cat.id != "mic") -> 0
            else -> return null
        }.coerceIn(0, cat.max)
        set(cat.id, target)
        return "${cat.label} $target persen."
    }
}
