package com.natan.streambynatan.features

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.ReviewComment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * STUDIO AI: thumbnail sinematik, judul & deskripsi YouTube (Gemini, kunci milik pengguna).
 */
object StudioAi {

    /** Ukuran siap pakai: id → (lebar, tinggi, nama). */
    val ratios = listOf(
        Triple(16, 9, "16:9 YouTube"), Triple(9, 16, "9:16 TikTok, Shorts, Reels"), Triple(1, 1, "1:1 kotak"),
        Triple(4, 5, "4:5 Instagram"), Triple(4, 3, "4:3"), Triple(3, 4, "3:4"), Triple(21, 9, "21:9 lebar sinematik"),
    )

    data class Thumb(val file: File, val bytes: ByteArray, val description: String)

    /**
     * Membuat thumbnail. [subject] = foto orang (opsional, wajah dipertahankan).
     * [comment] = potongan review komentar (opsional), ditempel di tengah bawah.
     */
    suspend fun thumbnail(context: Context, prompt: String, w: Int, h: Int, subject: Uri?, comment: ReviewComment?, blurIdentity: Boolean): Thumb {
        val subjectBytes = subject?.let { u -> withContext(Dispatchers.IO) { BrollLibrary.decode(context, u, 1536)?.let { jpeg(it, 90) } } }
        val ratio = Gemini.nearestRatio(w, h)
        val full = buildString {
            append("Buat thumbnail video yang ESTETIK, ELEGAN, dan SINEMATIK: pencahayaan dramatis yang lembut, color grading film, ")
            append("kedalaman ruang (depth of field), komposisi rapi dengan satu fokus utama, detail tajam, kualitas foto profesional 4K. ")
            append("Rasio gambar $w:$h. ")
            append("Isi yang diminta: ").append(prompt.trim()).append(". ")
            append("Jangan menambahkan tulisan, logo, atau watermark kecuali isi yang diminta jelas menyebut teks tertentu; bila ada teks, tulis persis dan ejaannya benar. ")
            if (subjectBytes != null) {
                append("Gunakan orang di foto yang dilampirkan sebagai subjek utama. PERTAHANKAN identitasnya persis: struktur wajah, bentuk dan jarak mata, hidung, bibir, alis, rahang, dagu, telinga, warna kulit, dan ciri khas lainnya TIDAK BOLEH berubah. ")
                append("Yang boleh diperbaiki hanya: pencahayaan wajah yang lebih flattering, kulit lebih bersih tapi tetap natural (tidak plastik), rambut dan pakaian lebih rapi, ekspresi lebih hidup dan percaya diri, dan latar yang sinematik. ")
            }
            if (comment != null) append("Biarkan area TENGAH BAWAH (sekitar sepertiga tinggi gambar) cukup tenang dan tidak berisi wajah atau benda penting, karena akan ditempel kartu komentar di sana. ")
        }
        val raw = Gemini.image(full, listOfNotNull(subjectBytes), ratio)
        return withContext(Dispatchers.Default) {
            val src = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: throw Gemini.GeminiException("Gambar dari Gemini rusak")
            var out = fit(src, w, h)
            if (comment != null) out = placeComment(out, comment, blurIdentity)
            val bytes = Thumbnails.toJpeg(out)
            val file = Thumbnails.save(context, bytes)
            val desc = runCatching { Gemini.text("Jelaskan isi gambar thumbnail ini untuk tunanetra dalam 2 kalimat singkat bahasa Indonesia: subjek, suasana, warna, dan posisi tulisan bila ada.", temperature = 0.3, images = listOf(jpeg(out, 70))) }.getOrDefault("")
            Thumb(file, bytes, desc)
        }
    }

    /** Potong tengah ke rasio persis w:h, sisi panjang maksimal 1920 piksel. */
    fun fit(src: Bitmap, w: Int, h: Int): Bitmap {
        val want = w.toFloat() / h
        val have = src.width.toFloat() / src.height
        val (cw, ch) = if (have > want) ((src.height * want).toInt() to src.height) else (src.width to (src.width / want).toInt())
        val cropped = Bitmap.createBitmap(src, (src.width - cw) / 2, (src.height - ch) / 2, cw.coerceAtLeast(1), ch.coerceAtLeast(1))
        val long = maxOf(cw, ch)
        val target = minOf(1920, long * 2)
        val scale = target.toFloat() / long
        return if (scale == 1f) cropped else Bitmap.createScaledBitmap(cropped, (cw * scale).toInt().coerceAtLeast(1), (ch * scale).toInt().coerceAtLeast(1), true)
    }

    /** Menempel potongan komentar di tengah bawah, dengan sudut membulat & bayangan lembut. */
    fun placeComment(base: Bitmap, c: ReviewComment, blurIdentity: Boolean): Bitmap {
        var card = BitmapFactory.decodeFile(c.image) ?: return base
        if (blurIdentity && c.identityBox.isNotBlank()) card = ReviewImport.blurIdentity(card, c.identityBox)
        val out = base.copy(Bitmap.Config.ARGB_8888, true)
        val W = out.width.toFloat(); val H = out.height.toFloat()
        val landscape = W >= H
        var cw = W * (if (landscape) 0.62f else 0.86f)
        var ch = cw * card.height / card.width
        val maxH = H * 0.34f
        if (ch > maxH) { ch = maxH; cw = ch * card.width / card.height }
        val left = (W - cw) / 2
        val top = H - H * 0.05f - ch
        val dst = RectF(left, top, left + cw, top + ch)
        val radius = cw * 0.035f
        val cv = Canvas(out)
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000; maskFilter = android.graphics.BlurMaskFilter(radius * 1.4f, android.graphics.BlurMaskFilter.Blur.NORMAL) }
        cv.drawRoundRect(RectF(dst.left, dst.top + radius * 0.5f, dst.right, dst.bottom + radius * 0.8f), radius, radius, shadow)
        val save = cv.save()
        cv.clipPath(android.graphics.Path().apply { addRoundRect(dst, radius, radius, android.graphics.Path.Direction.CW) })
        cv.drawBitmap(card, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        cv.restoreToCount(save)
        return out
    }

    private fun jpeg(b: Bitmap, q: Int): ByteArray = java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, q, it) }.toByteArray()

    data class TitleSet(val titles: List<String>, val description: String, val tags: List<String>)

    /** Judul (≤ 100 karakter) & deskripsi YouTube yang membuat penonton bertahan. */
    suspend fun titles(topic: String, extra: String): TitleSet {
        val prompt = """
            Kamu ahli strategi konten YouTube Indonesia. Buat judul & deskripsi untuk live/video berikut.
            Topik: ${topic.trim()}
            ${if (extra.isNotBlank()) "Catatan tambahan: ${extra.trim()}" else ""}
            Aturan judul: 5 pilihan, bahasa Indonesia natural, memancing rasa penasaran & janji manfaat yang jelas (tanpa clickbait bohong),
            kata kunci penting di depan, SETIAP judul MAKSIMAL 90 karakter, boleh 1 emoji bila cocok.
            Aturan deskripsi: 2 kalimat pembuka yang kuat (muncul sebelum "selengkapnya"), lalu ringkasan isi berpoin, ajakan subscribe/like/komentar,
            dan 3–5 hashtag relevan di akhir. Maksimal 1500 karakter.
            Tag: 8–15 kata kunci pencarian.
            Jawab JSON: {"titles":["..."],"description":"...","tags":["..."]}
        """.trimIndent()
        val o = Gemini.parseJson(Gemini.text(prompt, json = true, temperature = 0.9)) ?: throw Gemini.GeminiException("Jawaban Gemini tidak terbaca")
        val t = o.optJSONArray("titles")
        val titles = (0 until (t?.length() ?: 0)).map { t!!.optString(it).trim() }.filter { it.isNotBlank() }.map { clampTitle(it) }.distinct()
        val tg = o.optJSONArray("tags")
        val tags = (0 until (tg?.length() ?: 0)).map { tg!!.optString(it).trim().removePrefix("#") }.filter { it.isNotBlank() }
        return TitleSet(titles, o.optString("description").trim().take(5000), tags)
    }

    /** Judul YouTube paling banyak 100 karakter: dipotong di batas kata. */
    fun clampTitle(t: String): String {
        val s = t.replace(Regex("\\s+"), " ").trim().replace("<", "").replace(">", "")
        if (s.length <= 100) return s
        val cut = s.take(100)
        val sp = cut.lastIndexOf(' ')
        return (if (sp > 60) cut.take(sp) else cut).trimEnd(',', '-', '|', ':', ' ')
    }

    /** Menyimpan pilihan ke siaran YouTube berikutnya. */
    fun applyThumbnail(file: File) {
        Graph.settings.update { it.copy(ytBroadcast = it.ytBroadcast.copy(thumbnailUri = Uri.fromFile(file).toString())) }
    }
}
