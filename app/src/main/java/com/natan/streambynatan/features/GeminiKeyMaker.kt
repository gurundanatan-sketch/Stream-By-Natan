package com.natan.streambynatan.features

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.natan.streambynatan.core.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * PEMBUAT KUNCI GEMINI OTOMATIS (lewat akun Google pengguna sendiri).
 *
 * Izin yang diminta: cloud-platform. Dipakai HANYA untuk:
 * 1. membaca daftar proyek Google Cloud milik pengguna,
 * 2. menyalakan Gemini API (generativelanguage.googleapis.com) di proyek yang dipilih,
 * 3. membuat satu kunci API yang dibatasi hanya untuk Gemini API.
 * Kunci yang dibuat disimpan terenkripsi hanya di HP ini. Tidak ada data Google Cloud yang dikirim ke server Natara.
 * Izin ini terpisah dari izin YouTube.
 */
object GeminiKeyMaker {
    private const val SCOPE = "https://www.googleapis.com/auth/cloud-platform"
    private val JSON = "application/json; charset=utf-8".toMediaType()

    data class Project(val id: String, val number: String, val name: String)

    class MakerException(message: String) : Exception(message)

    private fun request(account: String) = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(SCOPE)))
        .setAccount(android.accounts.Account(account, "com.google"))
        .build()

    /** Dari layar: token langsung, atau PendingIntent layar izin Google yang harus dibuka. */
    suspend fun authorize(activity: Activity, account: String): Pair<String?, PendingIntent?> {
        val r = Identity.getAuthorizationClient(activity).authorize(request(account)).await()
        return if (r.hasResolution()) null to r.pendingIntent else r.accessToken to null
    }

    fun fromIntent(context: Context, data: android.content.Intent?): String? = runCatching {
        Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data).accessToken
    }.getOrNull()

    /** Tanpa layar; null kalau izin belum pernah diberikan. */
    suspend fun silentToken(context: Context, account: String): String? = runCatching {
        if (account.isBlank()) return null
        val r = Identity.getAuthorizationClient(context).authorize(request(account)).await()
        if (r.hasResolution()) null else r.accessToken
    }.getOrNull()

    private fun call(token: String, method: String, url: String, body: JSONObject? = null): JSONObject {
        val b = Request.Builder().url(url).header("Authorization", "Bearer $token")
        when (method) {
            "POST" -> b.post((body ?: JSONObject()).toString().toRequestBody(JSON))
            else -> b.get()
        }
        Graph.http.newCall(b.build()).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                val msg = runCatching { JSONObject(text).optJSONObject("error")?.optString("message") }.getOrNull().orEmpty()
                throw MakerException(when {
                    r.code == 401 -> "Izin Google kedaluwarsa. Tekan Hubungkan akun Google lagi."
                    r.code == 403 && "billing" in msg.lowercase() -> "Proyek ini butuh akun penagihan. Pilih proyek lain atau buat proyek baru."
                    r.code == 403 -> "Akun ini tidak punya izin di proyek tersebut. Pilih proyek milikmu sendiri."
                    r.code == 429 -> "Google sedang membatasi permintaan. Coba lagi sebentar lagi."
                    else -> "Google menolak (${r.code}). ${msg.take(160)}"
                })
            }
            return if (text.isBlank()) JSONObject() else JSONObject(text)
        }
    }

    /** Daftar proyek Google Cloud aktif milik akun ini (terbaru dulu). */
    suspend fun projects(token: String): List<Project> = withContext(Dispatchers.IO) {
        val out = ArrayList<Project>()
        var page: String? = null
        do {
            val url = "https://cloudresourcemanager.googleapis.com/v1/projects?pageSize=200&filter=lifecycleState%3AACTIVE" +
                (page?.let { "&pageToken=$it" } ?: "")
            val o = call(token, "GET", url)
            val arr = o.optJSONArray("projects") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                out += Project(p.optString("projectId"), p.optString("projectNumber"), p.optString("name").ifBlank { p.optString("projectId") })
            }
            page = o.optString("nextPageToken").takeIf { it.isNotBlank() }
        } while (page != null && out.size < 500)
        out
    }

    private suspend fun waitOp(token: String, base: String, op: JSONObject, what: String): JSONObject {
        var cur = op
        repeat(40) {
            if (cur.optBoolean("done", false)) {
                cur.optJSONObject("error")?.let { e -> throw MakerException("$what gagal: ${e.optString("message").take(160)}") }
                return cur
            }
            delay(1500)
            cur = withContext(Dispatchers.IO) { call(token, "GET", base + cur.optString("name")) }
        }
        throw MakerException("$what terlalu lama. Coba lagi.")
    }

    /**
     * Menyalakan Gemini API di [project], lalu membuat kunci yang hanya berlaku untuk Gemini API.
     * Mengembalikan kunci (diawali AIza).
     */
    suspend fun createKey(token: String, project: Project, progress: (String) -> Unit): String {
        progress("Menyalakan Gemini API di proyek ${project.name}…")
        val enable = withContext(Dispatchers.IO) {
            call(token, "POST", "https://serviceusage.googleapis.com/v1/projects/${project.number}/services:batchEnable",
                JSONObject().put("serviceIds", JSONArray().put("generativelanguage.googleapis.com").put("apikeys.googleapis.com")))
        }
        waitOp(token, "https://serviceusage.googleapis.com/v1/", enable, "Menyalakan Gemini API")
        progress("Membuat kunci Gemini…")
        val body = JSONObject()
            .put("displayName", "Natara Studio Live (Gemini)")
            .put("restrictions", JSONObject().put("apiTargets", JSONArray().put(JSONObject().put("service", "generativelanguage.googleapis.com"))))
        val op = withContext(Dispatchers.IO) {
            call(token, "POST", "https://apikeys.googleapis.com/v2/projects/${project.id}/locations/global/keys", body)
        }
        val done = waitOp(token, "https://apikeys.googleapis.com/v2/", op, "Membuat kunci")
        val res = done.optJSONObject("response") ?: JSONObject()
        res.optString("keyString").takeIf { it.isNotBlank() }?.let { return it }
        val name = res.optString("name").takeIf { it.isNotBlank() } ?: throw MakerException("Google tidak mengembalikan kunci.")
        progress("Mengambil kunci…")
        val ks = withContext(Dispatchers.IO) { call(token, "GET", "https://apikeys.googleapis.com/v2/$name/keyString") }
        return ks.optString("keyString").takeIf { it.isNotBlank() } ?: throw MakerException("Google tidak mengembalikan kunci.")
    }
}
