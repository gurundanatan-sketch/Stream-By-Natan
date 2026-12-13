package com.natan.streambynatan.chat

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.natan.streambynatan.live.LiveBus
import com.natan.streambynatan.live.LiveEvent
import com.natan.streambynatan.live.Platform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Izin resmi Google ("Hubungkan YouTube"), tanpa kata sandi. Token diminta ulang otomatis. */
object YouTubeAuth {
    private val scopes = listOf(
        Scope("https://www.googleapis.com/auth/youtube"),
    )

    /**
     * Email akun Google untuk kanal utama (YouTube 1). Tanpa ini, Google memakai akun yang TERAKHIR diberi izin,
     * sehingga setelah menambah kanal dari akun lain, kanal utama ikut tertukar.
     */
    @Volatile var mainAccount: String = ""

    /** [account] = email akun Google tertentu (kanal tambahan); null = akun utama. */
    private fun request(account: String? = null) = AuthorizationRequest.builder().setRequestedScopes(scopes).apply {
        val acc = account?.takeIf { it.isNotBlank() } ?: mainAccount.takeIf { it.isNotBlank() }
        if (acc != null) setAccount(android.accounts.Account(acc, "com.google"))
    }.build()

    /** Dari layar aplikasi: kalau perlu izin, kembalikan PendingIntent untuk dibuka. */
    suspend fun authorize(activity: Activity, account: String? = null): Pair<String?, PendingIntent?> {
        val r: AuthorizationResult = Identity.getAuthorizationClient(activity).authorize(request(account)).await()
        return if (r.hasResolution()) null to r.pendingIntent else r.accessToken to null
    }

    fun fromIntent(context: Context, data: android.content.Intent?): String? = runCatching {
        Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data).accessToken
    }.getOrNull()

    /**
     * Memutuskan YouTube: izin dicabut di server Google dan kunci masuk yang tersimpan di HP dihapus,
     * jadi saat Hubungkan YouTube lagi, layar izin Google muncul kembali.
     */
    suspend fun disconnect(context: Context, account: String? = null): Unit = withContext(Dispatchers.IO) {
        val token = silentToken(context, account) ?: return@withContext
        runCatching {
            com.natan.streambynatan.core.Graph.http.newCall(Request.Builder().url("https://oauth2.googleapis.com/revoke")
                .post(okhttp3.FormBody.Builder().add("token", token).build()).build()).execute().close()
        }
        runCatching { com.google.android.gms.auth.GoogleAuthUtil.clearToken(context, token) }
        Unit
    }

    /** Diam-diam (tanpa layar). Null kalau belum pernah diizinkan. */
    suspend fun silentToken(context: Context, account: String? = null): String? = runCatching {
        val r = Identity.getAuthorizationClient(context).authorize(request(account)).await()
        if (r.hasResolution()) null else r.accessToken
    }.getOrNull()
}

data class BroadcastSettings(
    val title: String,
    val description: String,
    val privacy: String = "public", // public | unlisted | private
    val madeForKids: Boolean = false,
    val scheduledStart: Long = 0,
    val categoryId: String = "22",
    val tags: List<String> = emptyList(),
    val latency: String = "low", // normal | low | ultraLow
    val enableDvr: Boolean = true,
    val thumbnail: ByteArray? = null,
    val thumbnailMime: String = "image/jpeg",
    val language: String = "id",
    /** Titik lokasi (null = tanpa lokasi) dan nama tempatnya. */
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationName: String = "",
    /** Jeda iklan otomatis (kanal yang sudah dimonetisasi). */
    val autoAds: Boolean = false,
    val adIntervalSecs: Int = 900,
)

/** Hasil membuat siaran: server, stream key, id video, dan catatan bagian yang gagal (tidak menggagalkan siaran). */
data class BroadcastResult(val server: String, val key: String, val videoId: String, val notes: List<String>)

class YouTubeApi(private val context: Context, private val http: OkHttpClient, private val account: String? = null) {
    /** API untuk akun Google lain (kanal YouTube tambahan). */
    fun forAccount(email: String?): YouTubeApi = if (email.isNullOrBlank()) this else YouTubeApi(context, http, email)

    /** Kanal YouTube milik akun ini: (id, nama). */
    suspend fun myChannel(): Pair<String, String>? = runCatching {
        val it = call("GET", "$base/channels?part=snippet&mine=true").optJSONArray("items")?.optJSONObject(0) ?: return null
        it.optString("id") to it.optJSONObject("snippet")?.optString("title").orEmpty()
    }.getOrNull()

    /** Seperti [myChannel], tapi mengembalikan alasan kalau gagal (untuk ditampilkan ke pengguna). */
    suspend fun myChannelOrError(): Pair<Pair<String, String>?, String> = try {
        if (YouTubeAuth.silentToken(context, account) == null) null to "Izin YouTube untuk akun ini belum diberikan."
        else {
            val it = call("GET", "$base/channels?part=snippet&mine=true").optJSONArray("items")?.optJSONObject(0)
            if (it == null) null to "Akun ini belum punya kanal YouTube."
            else (it.optString("id") to it.optJSONObject("snippet")?.optString("title").orEmpty()) to ""
        }
    } catch (e: Exception) { null to (e.message ?: e.toString()).take(200) }

    private val base = "https://www.googleapis.com/youtube/v3"
    private val json = "application/json; charset=utf-8".toMediaType()

    private suspend fun call(method: String, url: String, body: JSONObject? = null, apiKey: String = ""): JSONObject =
        withContext(Dispatchers.IO) {
            val token = if (apiKey.isBlank()) YouTubeAuth.silentToken(context, account) else null
            val full = if (apiKey.isNotBlank()) url + (if (url.contains('?')) "&" else "?") + "key=" + apiKey else url
            val b = Request.Builder().url(full)
            token?.let { b.header("Authorization", "Bearer $it") }
            when (method) {
                "GET" -> b.get()
                else -> b.method(method, (body ?: JSONObject()).toString().toRequestBody(json))
            }
            http.newCall(b.build()).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) {
                    val reason = runCatching { JSONObject(text).getJSONObject("error").getJSONArray("errors").getJSONObject(0).optString("reason") }.getOrDefault("")
                    throw IllegalStateException(when (reason) {
                        "quotaExceeded", "dailyLimitExceeded", "rateLimitExceeded" ->
                            "Kuota harian YouTube aplikasi ini sudah habis (YouTube $reason). Kuota terisi lagi setiap pukul 16.00 WITA."
                        "liveStreamingNotEnabled" -> "Fitur live di kanal ini belum aktif (perlu verifikasi nomor HP, tunggu sampai 24 jam)."
                        "insufficientPermissions", "forbidden" -> "Izin YouTube kurang ($reason). Hubungkan ulang YouTube."
                        else -> "YouTube ${r.code}${if (reason.isNotBlank()) " ($reason)" else ""}: " + text.take(300)
                    })
                }
                if (text.isBlank()) JSONObject() else JSONObject(text)
            }
        }

    /**
     * Menambahkan daftar bab (00:00 Pembukaan …) ke deskripsi video YouTube.
     * Bab lama dari aplikasi (setelah penanda) diganti, isi deskripsi lainnya tetap.
     */
    suspend fun setChapters(videoId: String, chapters: String) {
        val js = call("GET", "$base/videos?part=snippet&id=$videoId")
        val item = js.optJSONArray("items")?.optJSONObject(0) ?: throw IllegalStateException("Video tidak ditemukan")
        val sn = item.getJSONObject("snippet")
        val marker = "— Bab —"
        val old = sn.optString("description").substringBefore("\n\n$marker").trimEnd()
        val desc = (if (old.isBlank()) "" else old + "\n\n") + marker + "\n" + chapters
        val body = JSONObject().put("id", videoId).put("snippet", JSONObject()
            .put("title", sn.optString("title"))
            .put("categoryId", sn.optString("categoryId", "22"))
            .put("description", desc.take(4900))
            .apply { sn.optJSONArray("tags")?.let { put("tags", it) }; sn.optString("defaultLanguage").takeIf { it.isNotBlank() }?.let { put("defaultLanguage", it) } })
        call("PUT", "$base/videos?part=snippet", body)
    }

    private fun iso(ms: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

    /**
     * Membuat siaran YouTube lengkap dari aplikasi: judul, deskripsi, thumbnail, audiens, visibilitas,
     * jadwal, kategori, tag, latensi. Stream key diambil otomatis.
     * Mengembalikan (url server rtmp, stream key, id video).
     */
    suspend fun createBroadcast(s: BroadcastSettings): BroadcastResult {
        val notes = mutableListOf<String>()
        val start = if (s.scheduledStart > System.currentTimeMillis()) s.scheduledStart else System.currentTimeMillis() + 30_000
        val bc = call("POST", "$base/liveBroadcasts?part=snippet,status,contentDetails", JSONObject().apply {
            put("snippet", JSONObject().put("title", s.title).put("description", s.description).put("scheduledStartTime", iso(start)))
            put("status", JSONObject().put("privacyStatus", s.privacy).put("selfDeclaredMadeForKids", s.madeForKids))
            put("contentDetails", JSONObject()
                .put("enableAutoStart", true).put("enableAutoStop", true)
                .put("enableDvr", s.enableDvr).put("latencyPreference", s.latency)
                .put("monitorStream", JSONObject().put("enableMonitorStream", false)))
        })
        val broadcastId = bc.getString("id")
        val st = call("POST", "$base/liveStreams?part=snippet,cdn,contentDetails", JSONObject().apply {
            put("snippet", JSONObject().put("title", "Natara Studio Live"))
            put("cdn", JSONObject().put("ingestionType", "rtmp").put("resolution", "variable").put("frameRate", "variable"))
            put("contentDetails", JSONObject().put("isReusable", true))
        })
        val ingestion = st.getJSONObject("cdn").getJSONObject("ingestionInfo")
        call("POST", "$base/liveBroadcasts/bind?id=$broadcastId&part=id,contentDetails&streamId=${st.getString("id")}")
        // kategori, tag, dan bahasa lewat videos.update
        runCatching {
            call("PUT", "$base/videos?part=snippet", JSONObject().put("id", broadcastId).put("snippet", JSONObject()
                .put("title", s.title).put("description", s.description).put("categoryId", s.categoryId)
                .put("tags", JSONArray(s.tags))
                .put("defaultLanguage", s.language).put("defaultAudioLanguage", s.language)))
        }.onFailure { notes += "Kategori/tag belum tersimpan" }
        // lokasi
        if (s.latitude != null && s.longitude != null) runCatching {
            call("PUT", "$base/videos?part=recordingDetails", JSONObject().put("id", broadcastId).put("recordingDetails", JSONObject()
                .put("location", JSONObject().put("latitude", s.latitude).put("longitude", s.longitude))
                .put("locationDescription", s.locationName)))
        }.onFailure { notes += "Lokasi ditolak YouTube" }
        // jeda iklan otomatis (hanya kanal yang dimonetisasi)
        if (s.autoAds) runCatching {
            call("PUT", "$base/liveBroadcasts?part=monetizationDetails", JSONObject().put("id", broadcastId).put("monetizationDetails",
                JSONObject().put("cuepointSchedule", JSONObject()
                    .put("enabled", true).put("scheduleStrategy", "concurrent")
                    .put("repeatIntervalSecs", s.adIntervalSecs.coerceAtLeast(300)))))
        }.onFailure { notes += "Iklan otomatis tidak bisa diatur (kanal belum dimonetisasi?)" }
        s.thumbnail?.let { t -> runCatching { setThumbnail(broadcastId, t, s.thumbnailMime) }.onFailure { notes += "Thumbnail gagal (kanal perlu verifikasi nomor HP)" } }
        return BroadcastResult(ingestion.getString("ingestionAddress"), ingestion.getString("streamName"), broadcastId, notes)
    }

    /** Status siaran: ready, testing, liveStarting, live, complete, revoked (kosong kalau tidak ditemukan). */
    suspend fun broadcastStatus(broadcastId: String): String =
        call("GET", "$base/liveBroadcasts?part=status&id=$broadcastId").optJSONArray("items")?.optJSONObject(0)
            ?.optJSONObject("status")?.optString("lifeCycleStatus").orEmpty()

    /** Memindahkan status siaran: "live" (mulai tayang) atau "complete" (selesai, jadi video yang bisa diputar). */
    suspend fun transition(broadcastId: String, status: String) {
        call("POST", "$base/liveBroadcasts/transition?broadcastStatus=$status&id=$broadcastId&part=status")
    }

    /** Siaran terakhir kanal ini, untuk pemeriksaan: id, judul, status siaran, status rekaman, mulai & selesai. */
    data class BroadcastInfo(val id: String, val title: String, val lifeCycle: String, val recording: String, val privacy: String,
                             val actualStart: String, val actualEnd: String, val recordFromStart: Boolean, val autoStart: Boolean)

    suspend fun recentBroadcasts(max: Int = 4): List<BroadcastInfo> {
        val items = call("GET", "$base/liveBroadcasts?part=snippet,status,contentDetails&mine=true&maxResults=$max").optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).map { i ->
            val o = items.getJSONObject(i)
            val sn = o.optJSONObject("snippet") ?: JSONObject(); val st = o.optJSONObject("status") ?: JSONObject(); val cd = o.optJSONObject("contentDetails") ?: JSONObject()
            BroadcastInfo(o.optString("id"), sn.optString("title"), st.optString("lifeCycleStatus"), st.optString("recordingStatus"), st.optString("privacyStatus"),
                sn.optString("actualStartTime"), sn.optString("actualEndTime"), cd.optBoolean("recordFromStart", true), cd.optBoolean("enableAutoStart", false))
        }
    }

    /** Menyisipkan jeda iklan sekarang (kanal yang dimonetisasi). */
    suspend fun insertAdBreak(broadcastId: String, durationSecs: Int = 30) {
        call("POST", "$base/liveBroadcasts/cuepoint?id=$broadcastId", JSONObject()
            .put("cueType", "cueTypeAd").put("durationSecs", durationSecs))
    }

    /** Thumbnail butuh kanal yang sudah verifikasi nomor HP. */
    suspend fun setThumbnail(videoId: String, bytes: ByteArray, mime: String) = withContext(Dispatchers.IO) {
        val token = YouTubeAuth.silentToken(context, account) ?: throw IllegalStateException("Belum terhubung ke YouTube")
        val req = Request.Builder()
            .url("https://www.googleapis.com/upload/youtube/v3/thumbnails/set?videoId=$videoId&uploadType=media")
            .header("Authorization", "Bearer $token")
            .post(bytes.toRequestBody(mime.toMediaType()))
            .build()
        http.newCall(req).execute().use { if (!it.isSuccessful) throw IllegalStateException("Thumbnail gagal: ${it.code} ${it.body?.string()?.take(200)}") }
    }

    suspend fun activeChatId(videoId: String, apiKey: String): Pair<String, String>? {
        if (videoId.isNotBlank()) {
            val v = call("GET", "$base/videos?part=liveStreamingDetails&id=$videoId", apiKey = apiKey)
            val details = v.optJSONArray("items")?.optJSONObject(0)?.optJSONObject("liveStreamingDetails")
            val chat = details?.optString("activeLiveChatId")
            // kolom chat sudah ada sejak siaran dibuat; komentar baru dibaca setelah siaran benar-benar tayang
            if (details?.optString("actualStartTime").isNullOrBlank()) return null
            if (!chat.isNullOrBlank()) return chat to videoId
        }
        if (YouTubeAuth.silentToken(context, account) != null) {
            val b = call("GET", "$base/liveBroadcasts?part=snippet&broadcastStatus=active&broadcastType=all")
            val item = b.optJSONArray("items")?.optJSONObject(0) ?: return null
            return item.getJSONObject("snippet").optString("liveChatId") to item.optString("id")
        }
        return null
    }

    suspend fun chatPage(chatId: String, pageToken: String?, apiKey: String): JSONObject =
        call("GET", "$base/liveChat/messages?liveChatId=$chatId&part=snippet,authorDetails&maxResults=200" +
            (pageToken?.let { "&pageToken=$it" } ?: ""), apiKey = apiKey)

    suspend fun videoStats(videoId: String, apiKey: String): Pair<Int, Long> {
        val v = call("GET", "$base/videos?part=liveStreamingDetails,statistics&id=$videoId", apiKey = apiKey)
        val item = v.optJSONArray("items")?.optJSONObject(0) ?: return 0 to 0L
        val viewers = item.optJSONObject("liveStreamingDetails")?.optString("concurrentViewers")?.toIntOrNull() ?: 0
        val likes = item.optJSONObject("statistics")?.optString("likeCount")?.toLongOrNull() ?: 0L
        return viewers to likes
    }

    suspend fun recentSubscribers(): List<Pair<String, String>> = runCatching {
        val r = call("GET", "$base/subscriptions?part=subscriberSnippet&myRecentSubscribers=true&maxResults=20")
        val items = r.optJSONArray("items") ?: JSONArray()
        (0 until items.length()).map {
            val sn = items.getJSONObject(it).getJSONObject("subscriberSnippet")
            sn.optString("channelId") to sn.optString("title")
        }
    }.getOrDefault(emptyList())
}

/** Membaca komentar, Super Chat, member, subscriber baru, penonton & like dari YouTube. */
class YouTubeChatClient(private val api: YouTubeApi, private val secondary: Boolean = false, private val channelLabel: String = "") {
    private val scope = CoroutineScope(Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var quotaWarned = false
    /** ID live chat yang sedang aktif (untuk membalas komentar). */
    @Volatile var chatId: String? = null; private set

    fun start(videoId: String, apiKey: String) {
        stop()
        job = scope.launch {
            if (!secondary) LiveBus.stats { it.copy(youtubeChat = "Mencari siaran aktif…") }
            var found: Pair<String, String>? = null
            // menunggu siaran tayang (sampai sekitar 30 menit), dicek setiap 20 detik (1 poin per cek)
            for (attempt in 0 until 90) {
                found = runCatching { api.activeChatId(videoId, apiKey) }.getOrNull()
                if (found != null) break
                if (!secondary && attempt == 0) LiveBus.stats { it.copy(youtubeChat = "Menunggu siaran YouTube tayang…") }
                delay(20_000)
            }
            val (chatId, vid) = found ?: run { if (!secondary) LiveBus.stats { it.copy(youtubeChat = "Siaran aktif tidak ditemukan") }; return@launch }
            this@YouTubeChatClient.chatId = chatId
            if (!secondary) {
                // kanal tambahan hanya membaca komentar; jumlah penonton & subscriber dari kanal utama
                LiveBus.stats { it.copy(youtubeChat = "Tersambung") }
                launch { pollStats(vid, apiKey) }
                launch { pollSubscribers() }
            }
            var page: String? = null
            var first = true
            var quiet = 0
            while (isActive) {
                val r = runCatching { api.chatPage(chatId, page, apiKey) }
                r.onFailure {
                    if (!secondary) LiveBus.stats { s -> s.copy(youtubeChat = "Galat: ${it.message?.take(90)}") }
                    // kuota habis: jangan terus mencoba (malah menghabiskan kuota kanal lain),
                    // dan tawarkan halaman chat YouTube sebagai cadangan (sekali saja)
                    val quota = it.message?.contains("Kuota") == true
                    if (quota && !secondary && !quotaWarned) {
                        quotaWarned = true
                        LiveBus.feed("⚠️ Kuota YouTube habis. Buka chat YouTube di Alat untuk membaca komentar dengan TalkBack.")
                        com.natan.streambynatan.core.Graph.tts.whisper("Kuota YouTube hari ini habis, komentar YouTube tidak bisa dibacakan. Ucapkan buka chat youtube untuk membaca komentar dengan TalkBack.")
                    }
                    delay(if (quota) 600_000 else 20_000)
                }
                val js = r.getOrNull() ?: continue
                page = js.optString("nextPageToken").ifBlank { page }
                val items = js.optJSONArray("items") ?: JSONArray()
                if (!first) handle(items)
                first = false // komentar lama sebelum aplikasi tersambung tidak dibacakan
                quiet = if (items.length() == 0) quiet + 1 else 0
                // Setiap pembacaan komentar memakai kuota harian YouTube (5 unit). Dibuat hemat supaya
                // live panjang di beberapa kanal sekaligus tidak menghabiskan kuota:
                // kanal utama 8 detik (15 detik saat sepi), kanal tambahan 20 detik (40 detik saat sepi).
                val base = if (secondary) 20_000L else 8_000L
                val wait = if (quiet >= 3) base * 2 else base
                delay(maxOf(js.optLong("pollingIntervalMillis", 5000), wait))
            }
        }
    }

    private fun handle(items: JSONArray) {
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            val sn = item.optJSONObject("snippet") ?: continue
            val au = item.optJSONObject("authorDetails") ?: JSONObject()
            val id = au.optString("channelId"); val name = au.optString("displayName")
            val e: LiveEvent? = when (sn.optString("type")) {
                "textMessageEvent" -> LiveEvent.Comment(Platform.YOUTUBE, id, name, sn.optString("displayMessage"), channelLabel)
                "superChatEvent" -> sn.optJSONObject("superChatDetails")?.let {
                    LiveEvent.SuperChat(Platform.YOUTUBE, id, name, it.optString("amountDisplayString"), it.optString("userComment"), it.optLong("amountMicros"))
                }
                "superStickerEvent" -> sn.optJSONObject("superStickerDetails")?.let {
                    LiveEvent.SuperChat(Platform.YOUTUBE, id, name, it.optString("amountDisplayString"), "", it.optLong("amountMicros"))
                }
                "newSponsorEvent", "memberMilestoneChatEvent" -> LiveEvent.Member(Platform.YOUTUBE, id, name)
                else -> null
            }
            e?.let { LiveBus.emit(it) }
        }
    }

    private suspend fun pollStats(videoId: String, apiKey: String) {
        var lastLikes = -1L
        while (true) {
            runCatching { api.videoStats(videoId, apiKey) }.getOrNull()?.let { (v, likes) ->
                LiveBus.emit(LiveEvent.Viewers(Platform.YOUTUBE, v))
                if (lastLikes >= 0 && likes > lastLikes) LiveBus.emit(LiveEvent.Like(Platform.YOUTUBE, "", "", (likes - lastLikes).toInt(), likes))
                lastLikes = likes
            }
            delay(60_000)
        }
    }

    private suspend fun pollSubscribers() {
        val seen = HashSet<String>()
        api.recentSubscribers().forEach { seen.add(it.first) }
        while (true) {
            delay(120_000)
            for ((id, name) in api.recentSubscribers()) if (seen.add(id)) LiveBus.emit(LiveEvent.Subscribe(Platform.YOUTUBE, id, name))
        }
    }

    fun stop() { job?.cancel(); job = null; if (!secondary) LiveBus.stats { it.copy(youtubeChat = "Mati") } }
}
