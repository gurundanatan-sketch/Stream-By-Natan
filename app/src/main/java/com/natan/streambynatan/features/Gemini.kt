package com.natan.streambynatan.features

import android.util.Base64
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.SecureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * GOOGLE GEMINI (kunci API milik pengguna sendiri).
 * - Kunci disimpan terenkripsi HANYA di HP ini (SecureStore). Tidak pernah dikirim ke Firestore / server Natara.
 * - Setiap jenis panggilan mencoba model terbaru dulu, lalu model cadangan kalau model itu belum tersedia.
 */
object Gemini {
    val TEXT_MODELS = listOf("gemini-3.8-flash", "gemini-3.5-flash", "gemini-2.5-flash")
    val IMAGE_MODELS = listOf("gemini-3.1-flash-image", "gemini-2.5-flash-image")
    /** Model 2.5 sengaja tidak dipakai untuk suara karena lambat; kalau model 3.x gagal, langsung pakai suara HP. */
    val TTS_MODELS = listOf("gemini-3.8-flash-tts", "gemini-3.1-flash-tts-preview")

    /** Suara Gemini yang bisa dipilih (nama resmi). */
    val VOICES = listOf(
        "Kore" to "Kore (perempuan, tegas & hangat)", "Aoede" to "Aoede (perempuan, ringan)", "Leda" to "Leda (perempuan, muda)",
        "Zephyr" to "Zephyr (perempuan, cerah)", "Callirrhoe" to "Callirrhoe (perempuan, santai)", "Despina" to "Despina (perempuan, lembut)",
        "Puck" to "Puck (laki-laki, ceria)", "Charon" to "Charon (laki-laki, tenang)", "Fenrir" to "Fenrir (laki-laki, bersemangat)",
        "Orus" to "Orus (laki-laki, mantap)", "Achird" to "Achird (laki-laki, ramah)", "Sadachbia" to "Sadachbia (laki-laki, hidup)",
    )

    private const val BASE = "https://generativelanguage.googleapis.com/v1beta/models/"
    private val JSON = "application/json; charset=utf-8".toMediaType()
    private val client by lazy { Graph.http.newBuilder().readTimeout(120, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build() }

    /** Model yang terakhir berhasil, supaya berikutnya langsung dipakai. */
    private val working = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val workingAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun key(): String = Graph.secure.get(SecureStore.GEMINI_API_KEY).trim()
    val hasKey: Boolean get() = key().isNotBlank()

    class GeminiException(message: String, val keyProblem: Boolean = false, val quota: Boolean = false) : Exception(message)

    /** Pesan ramah untuk dibacakan ke pengguna. */
    fun friendly(e: Throwable): String = when {
        e is GeminiException && e.keyProblem -> "Kunci Gemini belum diisi atau salah. Buka halaman Kunci API atau Asisten AI."
        e is GeminiException && e.quota -> "Kuota Gemini gratis sedang habis" + (if (Groq.hasKey) " dan cadangan Groq juga sedang penuh. Coba lagi sebentar lagi." else ". Isi kunci cadangan Groq di halaman Kunci API supaya tetap jalan.")
        e is java.net.UnknownHostException || e is java.net.SocketTimeoutException -> "Internet lambat atau terputus, Gemini tidak bisa dihubungi."
        else -> "Gemini sedang bermasalah. Coba lagi."
    }

    /** Ada kunci Gemini atau kunci cadangan Groq (untuk fitur teks). */
    val hasAnyTextKey: Boolean get() = hasKey || Groq.hasKey

    /**
     * Memanggil generateContent, mencoba [models] berurutan.
     * Untuk teks: kalau Gemini gagal (kuota habis, sibuk, atau belum ada kunci) dan ada kunci Groq,
     * Groq dipakai otomatis sebagai cadangan.
     */
    suspend fun generate(kind: String, models: List<String>, body: JSONObject): JSONObject {
        if (kind != "text" || !Groq.hasKey) return generateGemini(kind, models, body)
        if (!hasKey) return Groq.generateAsGemini(body)
        return try { generateGemini(kind, models, body) } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            runCatching { Groq.generateAsGemini(body) }.getOrElse { throw e }
        }
    }

    private suspend fun generateGemini(kind: String, models: List<String>, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val k = key()
        if (k.isBlank()) throw GeminiException("no key", keyProblem = true)
        // model cadangan (2.5) hanya diingat 1 menit; setelah itu model terbaru dicoba lagi (kuota per menit sudah pulih)
        val cached = working[kind]?.takeIf { !it.startsWith("gemini-2.5") || System.currentTimeMillis() - (workingAt[kind] ?: 0L) < 60_000 }
        val order = (listOfNotNull(cached) + models).distinct()
        var last: Exception? = null
        for (m in order) {
            // model 2.5 lambat karena "berpikir" dulu: untuk teks, fitur berpikirnya dimatikan supaya cepat
            val payload = if (kind == "text" && m.startsWith("gemini-2.5")) JSONObject(body.toString()).also { b ->
                val gc = b.optJSONObject("generationConfig") ?: JSONObject().also { b.put("generationConfig", it) }
                gc.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
            } else body
            val req = Request.Builder().url(BASE + m + ":generateContent")
                .header("x-goog-api-key", k)
                .post(payload.toString().toRequestBody(JSON)).build()
            try {
                client.newCall(req).execute().use { r ->
                    val text = r.body?.string().orEmpty()
                    when {
                        r.isSuccessful -> { working[kind] = m; workingAt[kind] = System.currentTimeMillis(); return@withContext JSONObject(text) }
                        r.code == 401 || r.code == 403 || "API_KEY_INVALID" in text || "API key not valid" in text ->
                            throw GeminiException("key ${r.code}", keyProblem = true)
                        r.code == 429 -> last = GeminiException("quota", quota = true) // model lain mungkin masih punya kuota
                        else -> last = GeminiException("Gemini ${r.code}: ${text.take(200)}")
                    }
                }
            } catch (e: GeminiException) { if (e.keyProblem) throw e; last = e }
            catch (e: java.io.IOException) { last = e }
        }
        throw last ?: GeminiException("gagal")
    }

    fun userText(t: String) = JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", t)))

    fun system(t: String) = JSONObject().put("parts", JSONArray().put(JSONObject().put("text", t)))

    fun imagePart(bytes: ByteArray, mime: String = "image/jpeg") =
        JSONObject().put("inlineData", JSONObject().put("mimeType", mime).put("data", Base64.encodeToString(bytes, Base64.NO_WRAP)))

    fun textOf(resp: JSONObject): String {
        val parts = resp.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: return ""
        return (0 until parts.length()).mapNotNull { parts.optJSONObject(it) }
            .filter { !it.optBoolean("thought", false) }
            .joinToString("") { it.optString("text", "") }.trim()
    }

    /** Teks biasa. [json] = minta jawaban JSON murni. */
    suspend fun text(prompt: String, systemText: String = "", json: Boolean = false, temperature: Double = 0.8, images: List<ByteArray> = emptyList()): String {
        val parts = JSONArray()
        images.forEach { parts.put(imagePart(it)) }
        parts.put(JSONObject().put("text", prompt))
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", JSONObject().put("temperature", temperature).apply { if (json) put("responseMimeType", "application/json") })
        if (systemText.isNotBlank()) body.put("systemInstruction", system(systemText))
        return textOf(generate("text", TEXT_MODELS, body))
    }

    /** Rasio yang didukung pembuat gambar Gemini. */
    val IMAGE_RATIOS = listOf("1:1", "2:3", "3:2", "3:4", "4:3", "4:5", "5:4", "9:16", "16:9", "21:9")

    /** Rasio Gemini yang paling dekat dengan lebar:tinggi yang diminta. */
    fun nearestRatio(w: Int, h: Int): String {
        val want = Math.log(w.toDouble() / h.toDouble())
        return IMAGE_RATIOS.minBy { r -> val (a, b) = r.split(':').map { it.toDouble() }; Math.abs(Math.log(a / b) - want) }
    }

    /** Membuat / mengedit gambar. Mengembalikan byte gambar (PNG/JPEG) atau melempar error. */
    suspend fun image(prompt: String, inputs: List<ByteArray>, ratio: String): ByteArray {
        val parts = JSONArray()
        inputs.forEach { parts.put(imagePart(it)) }
        parts.put(JSONObject().put("text", prompt))
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", JSONObject()
                .put("responseModalities", JSONArray().put("TEXT").put("IMAGE"))
                .put("imageConfig", JSONObject().put("aspectRatio", ratio)))
        val resp = generate("image", IMAGE_MODELS, body)
        val arr = resp.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            ?: throw GeminiException("Gemini tidak membuat gambar")
        for (i in 0 until arr.length()) {
            val d = arr.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
            return Base64.decode(d.optString("data"), Base64.DEFAULT)
        }
        throw GeminiException("Gemini tidak membuat gambar: " + textOf(resp).take(120))
    }

    /** Suara Gemini: PCM 16-bit mono + sample rate. */
    suspend fun tts(text: String, voice: String, style: String): Pair<ShortArray, Int> {
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject()
                .put("text", "Ucapkan dengan gaya $style. Natural seperti manusia: intonasi hidup, jeda wajar, " +
                    "emosi sesuai isi, tidak kaku dan tidak seperti robot:\n$text")))))
            .put("generationConfig", JSONObject()
                .put("responseModalities", JSONArray().put("AUDIO"))
                .put("speechConfig", JSONObject().put("voiceConfig", JSONObject()
                    .put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice)))))
        val resp = generate("tts", TTS_MODELS, body)
        val part = resp.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
            ?.optJSONArray("parts")?.optJSONObject(0)?.optJSONObject("inlineData")
            ?: throw GeminiException("Gemini TTS tidak mengembalikan suara")
        val bytes = Base64.decode(part.optString("data"), Base64.DEFAULT)
        val rate = Regex("rate=(\\d+)").find(part.optString("mimeType"))?.groupValues?.get(1)?.toIntOrNull() ?: 24_000
        val pcm = ShortArray(bytes.size / 2)
        java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm)
        return pcm to rate
    }

    /** Uji kunci: panggilan teks sangat pendek. */
    suspend fun test(): String {
        // hanya Gemini (tanpa cadangan Groq), supaya hasil uji benar-benar tentang kunci Gemini
        val body = JSONObject().put("contents", JSONArray().put(userText("Jawab satu kata saja: siap")))
            .put("generationConfig", JSONObject().put("temperature", 0.0))
        return textOf(generateGemini("text", TEXT_MODELS, body))
    }

    /** Mengambil objek JSON dari jawaban (kadang dibungkus ```json). */
    fun parseJson(s: String): JSONObject? {
        val t = s.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        return runCatching { JSONObject(t) }.getOrNull()
            ?: runCatching { JSONObject(t.substring(t.indexOf('{'), t.lastIndexOf('}') + 1)) }.getOrNull()
    }
}
