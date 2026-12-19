package com.natan.streambynatan.features

import android.content.Context
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.core.NataraApi
import com.natan.streambynatan.data.SecureStore
import com.natan.streambynatan.live.LiveBus
import com.natan.streambynatan.live.LiveEvent
import com.natan.streambynatan.live.Platform
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Donasi Saweria lewat webhook resmi Saweria.
 * Saweria mengirim data donasi ke alamat webhook milikmu di server Natara; server meneruskannya ke HP ini.
 * HP memeriksa tanda tangan Saweria (HMAC-SHA256 dengan stream key dari link overlay Alert-mu),
 * jadi donasi palsu dari orang lain ditolak. Stream key tidak pernah dikirim ke server.
 */
class SaweriaHook(private val context: Context) {
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var ws: WebSocket? = null
    @Volatile private var running = false
    private var backoff = 2_000L
    private val seenPrefs by lazy { context.getSharedPreferences("saweria_hook_seen", Context.MODE_PRIVATE) }
    private var streamKey = ""
    private var startedAt = 0L

    fun start() {
        val id = hookId(context)
        streamKey = streamKeyFrom(Graph.secure.get(SecureStore.SAWERIA_OVERLAY))
        running = true
        startedAt = System.currentTimeMillis()
        connect(id)
    }

    private fun connect(id: String) {
        if (!running) return
        val req = Request.Builder().url(NataraApi.wsUrl("/v1/hook/$id/ws")).build()
        ws = NataraApi.wsClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { backoff = 2_000L }
            override fun onMessage(webSocket: WebSocket, text: String) {
                val m = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (m.optString("t")) {
                    // kiriman yang masuk saat HP belum tersambung (maks 1 jam terakhir, hanya sejak live dimulai)
                    "hello" -> m.optJSONArray("events")?.let { arr ->
                        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { e -> if (e.optLong("at") >= startedAt - 60_000) handle(e) }
                    }
                    "donation" -> handle(m)
                }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = retry(id)
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { if (response == null) NataraApi.rotate(); retry(id) }
        })
    }

    private fun retry(id: String) {
        if (!running) return
        main.postDelayed({ connect(id) }, backoff)
        backoff = (backoff * 2).coerceAtMost(30_000L)
    }

    private fun handle(e: JSONObject) {
        val body = e.optString("body")
        val d = runCatching { JSONObject(body) }.getOrNull() ?: return
        // data donasi bisa langsung di atas, atau di dalam "data"
        val p = d.optJSONObject("data") ?: d
        val id = p.optString("id")
        if (id.isBlank()) return
        if (streamKey.isNotBlank() && !verify(p, e.optString("sig"))) {
            LiveBus.feed("⚠️ Ada kiriman Saweria dengan tanda tangan tidak cocok, diabaikan.")
            return
        }
        if (seenPrefs.contains(id)) return
        val now = System.currentTimeMillis()
        val ed = seenPrefs.edit().putLong(id, now)
        seenPrefs.all.forEach { (k, v) -> if ((v as? Long ?: 0L) < now - 7 * 24 * 3600_000L) ed.remove(k) }
        ed.apply()
        val amount = p.optString("amount_raw").toDoubleOrNull()?.toLong() ?: p.optLong("amount_raw")
        val name = p.optString("donator_name").trim().take(40).ifBlank { "Seseorang" }
        val message = p.optString("message").trim().take(200)
        val amountText = "Rp" + String.format(java.util.Locale("id", "ID"), "%,d", amount).replace(',', '.')
        main.post { LiveBus.emit(LiveEvent.Donation(Platform.SAWERIA, name, name, amount, amountText, message)) }
    }

    /** Tanda tangan Saweria: HMAC-SHA256(stream key, version + id + amount_raw + donator_name + donator_email). */
    private fun verify(p: JSONObject, sig: String): Boolean {
        if (sig.isBlank()) return false
        val msg = p.optString("version") + p.optString("id") + p.optString("amount_raw") + p.optString("donator_name") + p.optString("donator_email")
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(streamKey.toByteArray(), "HmacSHA256")) }
        val hex = mac.doFinal(msg.toByteArray()).joinToString("") { "%02x".format(it) }
        return MessageDigest.isEqual(hex.toByteArray(), sig.trim().lowercase().toByteArray())
    }

    fun stop() {
        running = false
        main.removeCallbacksAndMessages(null)
        runCatching { ws?.close(1000, "selesai") }
        ws = null
    }

    companion object {
        /** Kode alamat webhook (acak, 32 huruf/angka), dibuat sekali lalu disimpan di HP. */
        fun hookId(context: Context): String {
            val cur = Graph.secure.get(SecureStore.SAWERIA_HOOK)
            if (cur.length >= 20) return cur
            val abc = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
            val r = SecureRandom()
            val id = (1..32).map { abc[r.nextInt(abc.length)] }.joinToString("")
            Graph.secure.put(SecureStore.SAWERIA_HOOK, id)
            return id
        }

        /** Buat kode baru (alamat lama tidak berlaku lagi). */
        fun resetHook(context: Context): String { Graph.secure.put(SecureStore.SAWERIA_HOOK, ""); return hookId(context) }

        fun webhookUrl(context: Context) = "${NataraApi.BASES[0]}/v1/saweria/${hookId(context)}"

        /** Stream key Saweria dari link overlay Alert (…?streamKey=xxxx). */
        fun streamKeyFrom(overlayUrl: String): String =
            runCatching { android.net.Uri.parse(overlayUrl.trim()).getQueryParameter("streamKey").orEmpty() }.getOrDefault("")
                .ifBlank { Regex("streamKey=([A-Za-z0-9_-]+)").find(overlayUrl)?.groupValues?.get(1).orEmpty() }
    }
}
