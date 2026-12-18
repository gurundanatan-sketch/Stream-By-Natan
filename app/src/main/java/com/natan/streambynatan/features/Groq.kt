package com.natan.streambynatan.features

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
 * GROQ (cadangan Gemini). Kunci milik pengguna sendiri, disimpan terenkripsi hanya di HP ini.
 *
 * Dipakai otomatis kalau Gemini gagal (kuota gratis habis, server sibuk, atau kunci Gemini belum ada).
 * Permintaan berformat Gemini diterjemahkan ke format Groq (kompatibel OpenAI), lalu jawabannya
 * dikembalikan dalam bentuk Gemini lagi, sehingga semua fitur AI (asisten, B-roll, judul, thumbnail)
 * tidak perlu tahu sedang memakai yang mana. Groq tidak bisa membuat gambar atau suara.
 */
object Groq {
    private const val URL = "https://api.groq.com/openai/v1/chat/completions"
    /** Dicoba berurutan; model kecil di akhir karena jatah gratisnya paling longgar. */
    val TEXT_MODELS = listOf("openai/gpt-oss-120b", "llama-3.3-70b-versatile", "openai/gpt-oss-20b", "llama-3.1-8b-instant")
    val VISION_MODELS = listOf("meta-llama/llama-4-scout-17b-16e-instruct", "meta-llama/llama-4-maverick-17b-128e-instruct")
    private val JSON = "application/json; charset=utf-8".toMediaType()
    private val client by lazy { Graph.http.newBuilder().readTimeout(90, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build() }
    @Volatile private var workingText: String? = null

    fun key(): String = Graph.secure.get(SecureStore.GROQ_API_KEY).trim()
    val hasKey: Boolean get() = key().isNotBlank()

    /** Menjalankan permintaan berformat Gemini lewat Groq; jawabannya berformat Gemini. */
    suspend fun generateAsGemini(body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val k = key()
        if (k.isBlank()) throw Gemini.GeminiException("no groq key", keyProblem = true)
        val (messages, hasImage) = toMessages(body)
        val req = JSONObject().put("messages", messages)
        val gc = body.optJSONObject("generationConfig")
        gc?.optDouble("temperature")?.takeIf { !it.isNaN() }?.let { req.put("temperature", it.coerceIn(0.0, 2.0)) }
        val wantJson = gc?.optString("responseMimeType") == "application/json"
        if (wantJson) req.put("response_format", JSONObject().put("type", "json_object"))
        val tools = toTools(body)
        if (tools.length() > 0) {
            req.put("tools", tools)
            val mode = body.optJSONObject("toolConfig")?.optJSONObject("functionCallingConfig")?.optString("mode")
            req.put("tool_choice", if (mode == "ANY") "required" else "auto")
        }
        val models = if (hasImage) VISION_MODELS else (listOfNotNull(workingText) + TEXT_MODELS).distinct()
        var last: Exception? = null
        for (m in models) {
            req.put("model", m)
            try {
                client.newCall(Request.Builder().url(URL).header("Authorization", "Bearer $k")
                    .post(req.toString().toRequestBody(JSON)).build()).execute().use { r ->
                    val text = r.body?.string().orEmpty()
                    when {
                        r.isSuccessful -> { if (!hasImage) workingText = m; return@withContext toGemini(JSONObject(text)) }
                        r.code == 401 || r.code == 403 -> throw Gemini.GeminiException("groq key ${r.code}", keyProblem = true)
                        r.code == 429 -> last = Gemini.GeminiException("groq quota", quota = true)
                        else -> last = Gemini.GeminiException("Groq ${r.code}: ${text.take(200)}")
                    }
                }
            } catch (e: Gemini.GeminiException) { if (e.keyProblem) throw e; last = e }
            catch (e: java.io.IOException) { last = e }
        }
        throw last ?: Gemini.GeminiException("Groq gagal")
    }

    /** Uji kunci Groq. */
    suspend fun test(): String {
        val body = JSONObject().put("contents", JSONArray().put(Gemini.userText("Jawab satu kata saja: siap")))
            .put("generationConfig", JSONObject().put("temperature", 0.0))
        return Gemini.textOf(generateAsGemini(body))
    }

    // ------------------------------------------------------------------ Gemini → Groq
    private fun toMessages(body: JSONObject): Pair<JSONArray, Boolean> {
        val out = JSONArray()
        var hasImage = false
        body.optJSONObject("systemInstruction")?.optJSONArray("parts")?.let { parts ->
            val t = (0 until parts.length()).joinToString("\n") { parts.optJSONObject(it)?.optString("text").orEmpty() }.trim()
            if (t.isNotBlank()) out.put(JSONObject().put("role", "system").put("content", t))
        }
        if (body.optJSONObject("generationConfig")?.optString("responseMimeType") == "application/json")
            out.put(JSONObject().put("role", "system").put("content", "Jawab HANYA dengan satu objek JSON yang valid."))
        // id panggilan fungsi: Gemini tidak memakai id, jadi dibuat berurutan dan dicocokkan lewat nama
        val pending = ArrayList<Pair<String, String>>() // (nama, id)
        var counter = 0
        val contents = body.optJSONArray("contents") ?: JSONArray()
        for (i in 0 until contents.length()) {
            val c = contents.optJSONObject(i) ?: continue
            val role = c.optString("role", "user")
            val parts = c.optJSONArray("parts") ?: JSONArray()
            val texts = ArrayList<String>()
            val images = ArrayList<String>()
            val calls = JSONArray()
            for (j in 0 until parts.length()) {
                val p = parts.optJSONObject(j) ?: continue
                if (p.optBoolean("thought", false)) continue
                p.optString("text").takeIf { it.isNotBlank() }?.let { texts += it }
                p.optJSONObject("inlineData")?.let { d ->
                    images += "data:${d.optString("mimeType", "image/jpeg")};base64,${d.optString("data")}"
                }
                p.optJSONObject("functionCall")?.let { fc ->
                    val id = "call_${counter++}"
                    pending += fc.optString("name") to id
                    calls.put(JSONObject().put("id", id).put("type", "function").put("function",
                        JSONObject().put("name", fc.optString("name")).put("arguments", (fc.optJSONObject("args") ?: JSONObject()).toString())))
                }
                p.optJSONObject("functionResponse")?.let { fr ->
                    val name = fr.optString("name")
                    val idx = pending.indexOfFirst { it.first == name }.takeIf { it >= 0 } ?: pending.indices.firstOrNull()
                    val id = idx?.let { pending.removeAt(it).second } ?: "call_${counter++}"
                    out.put(JSONObject().put("role", "tool").put("tool_call_id", id).put("content",
                        (fr.optJSONObject("response") ?: JSONObject()).let { r -> r.optString("result").ifBlank { r.toString() } }.take(30_000)))
                }
            }
            if (role == "model") {
                if (texts.isEmpty() && calls.length() == 0) continue
                val m = JSONObject().put("role", "assistant").put("content", texts.joinToString("\n"))
                if (calls.length() > 0) m.put("tool_calls", calls)
                out.put(m)
            } else if (texts.isNotEmpty() || images.isNotEmpty()) {
                if (images.isEmpty()) out.put(JSONObject().put("role", "user").put("content", texts.joinToString("\n")))
                else {
                    hasImage = true
                    val arr = JSONArray()
                    images.take(5).forEach { u -> arr.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", u))) }
                    arr.put(JSONObject().put("type", "text").put("text", texts.joinToString("\n").ifBlank { "Jelaskan gambar ini." }))
                    out.put(JSONObject().put("role", "user").put("content", arr))
                }
            }
        }
        return out to hasImage
    }

    private fun toTools(body: JSONObject): JSONArray {
        val out = JSONArray()
        val tools = body.optJSONArray("tools") ?: return out
        for (i in 0 until tools.length()) {
            val decl = tools.optJSONObject(i)?.optJSONArray("functionDeclarations") ?: continue
            for (j in 0 until decl.length()) {
                val d = decl.optJSONObject(j) ?: continue
                val params = d.optJSONObject("parameters")?.let { lowerTypes(it) } ?: JSONObject().put("type", "object").put("properties", JSONObject())
                out.put(JSONObject().put("type", "function").put("function", JSONObject()
                    .put("name", d.optString("name")).put("description", d.optString("description")).put("parameters", params)))
            }
        }
        return out
    }

    /** Skema Gemini memakai tipe huruf besar (OBJECT, STRING); Groq/OpenAI huruf kecil. */
    private fun lowerTypes(o: JSONObject): JSONObject {
        val r = JSONObject()
        o.keys().forEach { k ->
            when (val v = o.get(k)) {
                is JSONObject -> r.put(k, lowerTypes(v))
                is JSONArray -> r.put(k, JSONArray().also { a -> for (i in 0 until v.length()) { val x = v.get(i); a.put(if (x is JSONObject) lowerTypes(x) else x) } })
                is String -> r.put(k, if (k == "type") v.lowercase() else v)
                else -> r.put(k, v)
            }
        }
        if (r.optString("type") == "object" && !r.has("properties")) r.put("properties", JSONObject())
        return r
    }

    // ------------------------------------------------------------------ Groq → Gemini
    private fun toGemini(resp: JSONObject): JSONObject {
        val msg = resp.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message") ?: JSONObject()
        val parts = JSONArray()
        msg.optString("content").takeIf { it.isNotBlank() && it != "null" }?.let { parts.put(JSONObject().put("text", it)) }
        msg.optJSONArray("tool_calls")?.let { calls ->
            for (i in 0 until calls.length()) {
                val f = calls.optJSONObject(i)?.optJSONObject("function") ?: continue
                val args = runCatching { JSONObject(f.optString("arguments", "{}")) }.getOrDefault(JSONObject())
                parts.put(JSONObject().put("functionCall", JSONObject().put("name", f.optString("name")).put("args", args)))
            }
        }
        return JSONObject().put("candidates", JSONArray().put(JSONObject()
            .put("content", JSONObject().put("role", "model").put("parts", parts))))
            .put("via", "groq")
    }
}
