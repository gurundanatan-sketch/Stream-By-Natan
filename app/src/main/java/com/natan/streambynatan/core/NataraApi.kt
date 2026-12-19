package com.natan.streambynatan.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Server Natara di Cloudflare (Worker): ruang tunggu tamu, siaran ke ruang tunggu (Realtime SFU),
 * penerus webhook Saweria, dan laporan error. Alamat domain sendiri didahulukan karena sebagian
 * operator di Indonesia memblokir *.workers.dev.
 */
object NataraApi {
    val BASES = listOf("https://api.natara-studio.my.id", "https://natara-thumbnail.natara-studio.workers.dev")
    @Volatile var base: String = BASES[0]; private set

    val client by lazy { Graph.http.newBuilder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build() }
    val wsClient by lazy { Graph.http.newBuilder().pingInterval(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).build() }

    fun wsUrl(path: String): String = base.replaceFirst("https://", "wss://") + path

    /** Ganti ke alamat cadangan (dipanggil kalau alamat sekarang gagal dijangkau). */
    fun rotate() { base = BASES[(BASES.indexOf(base) + 1) % BASES.size] }

    suspend fun idToken(): String? = runCatching {
        com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
    }.getOrNull()

    /** POST JSON ke server, mencoba alamat cadangan kalau perlu. Mengembalikan (kode, isi). */
    suspend fun post(path: String, body: JSONObject, token: String? = null): Pair<Int, JSONObject> = withContext(Dispatchers.IO) {
        var last: Throwable? = null
        repeat(BASES.size) {
            try {
                val rb = Request.Builder().url(base + path).post(body.toString().toRequestBody("application/json".toMediaType()))
                if (token != null) rb.header("Authorization", "Bearer $token")
                client.newCall(rb.build()).execute().use { r ->
                    val txt = r.body?.string().orEmpty()
                    return@withContext r.code to (runCatching { JSONObject(txt) }.getOrDefault(JSONObject()))
                }
            } catch (t: Throwable) { last = t; rotate() }
        }
        throw last ?: IllegalStateException("server")
    }
}
