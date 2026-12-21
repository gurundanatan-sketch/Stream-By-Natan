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

    @Volatile private var turnAt = 0L
    /** Server relay (TURN) dari Cloudflare untuk sambungan tamu. Kosong kalau belum berhasil diambil (lalu hanya STUN). */
    @Volatile var turnServers: List<org.webrtc.PeerConnection.IceServer> = emptyList(); private set

    /** Ambil (atau perbarui) server TURN. Aman dipanggil berulang; hasilnya dipakai ulang selama 3 jam. */
    suspend fun refreshTurn() = withContext(Dispatchers.IO) {
        if (turnServers.isNotEmpty() && System.currentTimeMillis() - turnAt < 3 * 3600_000L) return@withContext
        repeat(BASES.size) {
            try {
                client.newCall(Request.Builder().url(base + "/v1/sfu/turn").get().build()).execute().use { r ->
                    val arr = JSONObject(r.body?.string().orEmpty()).optJSONArray("iceServers")
                    val out = ArrayList<org.webrtc.PeerConnection.IceServer>()
                    if (arr != null) for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val urls = ArrayList<String>()
                        val u = o.opt("urls")
                        if (u is org.json.JSONArray) for (k in 0 until u.length()) urls += u.getString(k) else if (u is String) urls += u
                        if (urls.isEmpty()) continue
                        val b = org.webrtc.PeerConnection.IceServer.builder(urls)
                        if (o.has("username")) b.setUsername(o.getString("username")).setPassword(o.optString("credential"))
                        out += b.createIceServer()
                    }
                    if (out.isNotEmpty()) { turnServers = out; turnAt = System.currentTimeMillis() }
                    return@withContext
                }
            } catch (_: Throwable) { rotate() }
        }
    }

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
