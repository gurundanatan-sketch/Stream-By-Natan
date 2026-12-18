package com.natan.streambynatan.chat

import com.natan.streambynatan.live.LiveBus
import com.natan.streambynatan.live.LiveEvent
import com.natan.streambynatan.live.Platform
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Komentar TikTok lewat Euler Stream untuk:
 * - pembuat aplikasi (kunci langsung), dan
 * - pengguna tunanetra / pembaca layar, lewat server Natara (kunci tetap di server, tidak pernah ke HP).
 * Pengguna lain memakai pembaca halaman live TikTok ([TikTokClient]).
 * Komentar & kejadian TikTok LIVE lewat Euler Stream (WebSocket, JSON).
 * Isi: komentar, gift (jumlah koin & streak), like, follow, share, join, jumlah penonton.
 */
class EulerClient(private val http: OkHttpClient) {
    private var ws: WebSocket? = null
    @Volatile private var wanted = false
    private var username = ""
    private var apiKey = ""
    private var retries = 0

    /** Mode server: kunci Euler milik pembuat ada di server Natara, HP hanya menerima isinya. */
    @Volatile private var proxy = false
    private var proxyBases: List<String> = emptyList()
    private var baseIndex = 0
    /** Dipanggil kalau jalur server tidak bisa dipakai (belum disiapkan, ditolak, jatah habis). */
    private var onUnavailable: ((String) -> Unit)? = null
    /** Dipanggil berkala selama mode server; false = syarat (pembaca layar) tidak terpenuhi lagi. */
    private var stillAllowed: (() -> Boolean)? = null
    private var gateThread: Thread? = null

    fun connect(uniqueId: String, key: String) {
        if (uniqueId.isBlank() || key.isBlank()) {
            LiveBus.stats { it.copy(tiktokChat = "Isi username TikTok & API key Euler di pengaturan") }
            return
        }
        proxy = false
        username = uniqueId.removePrefix("@"); apiKey = key; wanted = true; retries = 0
        open()
    }

    /**
     * Komentar TikTok lewat Euler Stream milik pembuat, diteruskan server Natara.
     * KHUSUS pengguna pembaca layar: [allowed] diperiksa setiap 30 detik; kalau pembaca layar dimatikan,
     * sambungan diputus dan [fallback] dipanggil (kembali ke pembaca halaman live TikTok).
     */
    fun connectViaServer(uniqueId: String, bases: List<String>, allowed: () -> Boolean, fallback: (String) -> Unit) {
        if (uniqueId.isBlank()) { LiveBus.stats { it.copy(tiktokChat = "Isi username TikTok di pengaturan") }; return }
        proxy = true; proxyBases = bases; baseIndex = 0
        onUnavailable = fallback; stillAllowed = allowed
        username = uniqueId.removePrefix("@"); apiKey = ""; wanted = true; retries = 0
        gateThread?.interrupt()
        gateThread = Thread {
            try {
                while (wanted && proxy) {
                    Thread.sleep(30_000)
                    if (wanted && proxy && stillAllowed?.invoke() == false) { giveUp("Pembaca layar tidak aktif lagi"); break }
                }
            } catch (_: InterruptedException) { }
        }.apply { isDaemon = true; start() }
        open()
    }

    private fun giveUp(why: String) {
        val cb = onUnavailable
        disconnect()
        cb?.invoke(why)
    }

    private fun open() {
        if (proxy) { openProxy(); return }
        val url = "https://ws.eulerstream.com".toHttpUrl().newBuilder()
            .addQueryParameter("uniqueId", username)
            .addQueryParameter("apiKey", apiKey)
            .addQueryParameter("features.bundleEvents", "true")
            .build().toString().replaceFirst("https://", "wss://")
        LiveBus.stats { it.copy(tiktokChat = "Menyambung…") }
        ws = http.newBuilder().pingInterval(20, TimeUnit.SECONDS).build()
            .newWebSocket(Request.Builder().url(url).build(), listener())
    }

    private fun openProxy() {
        Thread {
            val token = runCatching {
                val u = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser ?: return@runCatching null
                com.google.android.gms.tasks.Tasks.await(u.getIdToken(false), 20, TimeUnit.SECONDS).token
            }.getOrNull()
            if (!wanted) return@Thread
            if (token.isNullOrBlank()) { giveUp("Belum masuk akun Natara"); return@Thread }
            val base = proxyBases.getOrNull(baseIndex % maxOf(1, proxyBases.size)) ?: run { giveUp("Server tidak tersedia"); return@Thread }
            val url = (base.trimEnd('/') + "/v1/tiktok-chat").toHttpUrl().newBuilder()
                .addQueryParameter("uniqueId", username).build().toString().replaceFirst("https://", "wss://")
            LiveBus.stats { it.copy(tiktokChat = "Menyambung (khusus pembaca layar)…") }
            ws = http.newBuilder().pingInterval(20, TimeUnit.SECONDS).build().newWebSocket(
                Request.Builder().url(url).header("Authorization", "Bearer $token").header("X-Natara-Access", "screen-reader").build(),
                listener())
        }.start()
    }

    private fun listener() = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            retries = 0
            LiveBus.stats { it.copy(tiktokChat = if (proxy) "Tersambung (Euler, khusus pembaca layar)" else "Tersambung") }
        }
        override fun onMessage(webSocket: WebSocket, text: String) { runCatching { parse(text) } }
        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { closed(code, reason) }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            val http = response?.code ?: -1
            if (proxy && http in setOf(401, 403, 429, 503)) {
                giveUp(when (http) {
                    401 -> "Login Natara perlu diperbarui"
                    403 -> "Khusus pengguna pembaca layar"
                    429 -> "Jatah sambungan hari ini habis"
                    else -> "Belum disiapkan pembuat aplikasi"
                })
                return
            }
            // alamat server lain dicoba bergantian (sebagian operator memblokir workers.dev)
            if (proxy) baseIndex++
            closed(-1, t.message ?: "gagal")
        }
    }

    private fun closed(code: Int, reason: String) {
        val msg = when (code) {
            4404 -> "Akun belum live di TikTok"
            4401 -> "API key Euler salah"
            4429 -> "Terlalu banyak sambungan (batas paket)"
            else -> "Terputus: $reason"
        }
        LiveBus.stats { it.copy(tiktokChat = msg) }
        if (wanted && code != 4401 && retries < 30) {
            retries++
            Thread { Thread.sleep(minOf(30_000L, 3_000L * retries)); if (wanted) open() }.start()
        } else if (wanted && proxy) giveUp(msg)
    }

    fun disconnect() {
        wanted = false
        gateThread?.interrupt(); gateThread = null
        onUnavailable = null; stillAllowed = null
        ws?.close(1000, "selesai")
        ws = null
        LiveBus.stats { it.copy(tiktokChat = "Mati") }
    }

    private fun parse(text: String) {
        val root = JSONObject(text)
        val msgs: JSONArray = root.optJSONArray("messages") ?: JSONArray().put(root)
        for (i in 0 until msgs.length()) handle(msgs.getJSONObject(i))
    }

    /**
     * Nama & id penonton. Bentuk data TikTok berbeda-beda per jenis kejadian (komentar, hadiah, bagikan,
     * ikuti, bergabung), jadi nama dicari di beberapa tempat: objek user/fromUser/sender/member, kolom
     * nama di data itu sendiri, lalu potongan teks bawaan TikTok ("{0:user} membagikan LIVE").
     */
    private fun userOf(d: JSONObject): Pair<String, String> {
        fun str(o: JSONObject?, vararg keys: String): String {
            if (o == null) return ""
            for (k in keys) { val v = o.optString(k).trim(); if (v.isNotBlank() && v != "null") return v }
            return ""
        }
        fun pick(u: JSONObject?): Pair<String, String>? {
            if (u == null) return null
            val id = str(u, "uniqueId", "displayId", "display_id", "unique_id", "username", "userId", "id", "secUid")
            val name = str(u, "nickname", "nickName", "nick_name", "displayName", "name")
            return if (id.isBlank() && name.isBlank()) null else id to name.ifBlank { id }
        }
        val candidates = listOf("user", "fromUser", "from_user", "sender", "member", "author", "userInfo", "user_info")
        for (k in candidates) pick(d.optJSONObject(k))?.let { return it }
        pick(d)?.takeIf { str(d, "nickname", "nickName", "uniqueId", "displayId").isNotBlank() }?.let { return it }
        // Teks bawaan TikTok: common.displayText.pieces[].userValue.user
        val pieces = d.optJSONObject("common")?.optJSONObject("displayText")?.optJSONArray("pieces")
            ?: d.optJSONObject("displayText")?.optJSONArray("pieces")
        if (pieces != null) for (i in 0 until pieces.length()) {
            val p = pieces.optJSONObject(i) ?: continue
            val uv = p.optJSONObject("userValue") ?: p.optJSONObject("user_value")
            pick(uv?.optJSONObject("user") ?: uv)?.let { return it }
        }
        return "" to ""
    }

    private fun handle(m: JSONObject) {
        val type = m.optString("type")
        val d = m.optJSONObject("data") ?: return
        val (id, name) = userOf(d)
        val e: LiveEvent? = when (type) {
            "WebcastChatMessage" -> LiveEvent.Comment(Platform.TIKTOK, id, name, d.optString("comment"))
            "WebcastGiftMessage" -> {
                val gift = d.optJSONObject("giftDetails") ?: JSONObject()
                val combo = gift.optBoolean("combo", false) || gift.optInt("giftType") == 1
                val repeatEnd = d.optInt("repeatEnd", 0) == 1
                // gift beruntun (streak) baru dihitung saat streak selesai
                if (combo && !repeatEnd) null
                else LiveEvent.Gift(
                    Platform.TIKTOK, id, name,
                    gift.optString("giftName").ifBlank { "hadiah" },
                    d.optInt("repeatCount", 1).coerceAtLeast(1),
                    gift.optInt("diamondCount", 1),
                )
            }
            "WebcastLikeMessage" -> LiveEvent.Like(Platform.TIKTOK, id, name, d.optInt("likeCount", 1), d.optLong("totalLikeCount", 0))
            "WebcastSocialMessage" -> {
                val pattern = d.optJSONObject("common")?.optJSONObject("displayText")?.optString("defaultPattern").orEmpty().lowercase()
                val action = d.optString("action").lowercase()
                when {
                    pattern.contains("share") || action.contains("share") || d.optString("shareType").isNotBlank() && d.optInt("shareCount") > 0 ->
                        LiveEvent.Share(Platform.TIKTOK, id, name)
                    pattern.contains("follow") || action.contains("follow") || action == "1" ->
                        LiveEvent.Follow(Platform.TIKTOK, id, name)
                    else -> null
                }
            }
            "WebcastMemberMessage", "SyntheticJoinMessage" -> LiveEvent.Join(Platform.TIKTOK, id, name)
            "WebcastRoomUserSeqMessage" -> LiveEvent.Viewers(Platform.TIKTOK, d.optInt("viewerCount", d.optInt("totalUser", 0)))
            else -> null
        }
        e?.let { LiveBus.emit(it) }
    }
}
