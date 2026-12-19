package com.natan.streambynatan.guest

import android.os.Handler
import android.os.Looper
import com.natan.streambynatan.core.NataraApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Ruang tunggu di server Cloudflare (Durable Object), lewat WebSocket:
 * - chat bersama (tamu yang menunggu bisa saling membalas, host & moderator ikut),
 * - jumlah tamu yang menunggu,
 * - status siaran ruang tunggu (sesi Realtime SFU milik host),
 * - perintah moderator ke host.
 * Tersambung ulang otomatis. Kalau server tidak bisa dijangkau, fitur lama (Firestore) tetap jalan.
 */
class LiveRoom(
    private val roomId: String,
    private val role: String,            // guest | host | mod
    private val name: String,
    private val needsToken: Boolean = role != "guest",
) {
    data class Chat(val name: String, val role: String, val text: String, val at: Long)
    data class Sfu(val sessionId: String, val audio: String, val video: String)

    private val _chat = MutableStateFlow<List<Chat>>(emptyList())
    val chat: StateFlow<List<Chat>> = _chat
    private val _count = MutableStateFlow(0)
    val count: StateFlow<Int> = _count
    private val _sfu = MutableStateFlow<Sfu?>(null)
    val sfu: StateFlow<Sfu?> = _sfu
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected

    var onChat: ((Chat) -> Unit)? = null
    var onCommand: ((type: String, data: JSONObject, uid: String, name: String) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var ws: WebSocket? = null
    @Volatile private var closed = false
    private var backoff = 2_000L

    fun connect() {
        if (closed) return
        scope.launch {
            val token = if (needsToken) NataraApi.idToken() else null
            if (needsToken && token == null) { retry(); return@launch }
            val q = StringBuilder("?role=").append(role).append("&name=").append(URLEncoder.encode(name, "UTF-8"))
            if (token != null) q.append("&token=").append(URLEncoder.encode(token, "UTF-8"))
            val req = Request.Builder().url(NataraApi.wsUrl("/v1/room/$roomId/ws") + q).build()
            ws = NataraApi.wsClient.newWebSocket(req, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { backoff = 2_000L; _connected.value = true }
                override fun onMessage(webSocket: WebSocket, text: String) { runCatching { handle(JSONObject(text)) } }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { _connected.value = false; retry() }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    _connected.value = false
                    if (response == null) NataraApi.rotate()
                    // bukan pemilik ruang / ruang penuh: jangan terus mencoba
                    if (response?.code == 403) closed = true
                    retry()
                }
            })
        }
    }

    private fun retry() {
        if (closed) return
        main.postDelayed({ connect() }, backoff)
        backoff = (backoff * 2).coerceAtMost(30_000L)
    }

    private fun parseChat(o: JSONObject) = Chat(o.optString("name"), o.optString("role"), o.optString("text"), o.optLong("at"))

    private fun handle(m: JSONObject) {
        when (m.optString("t")) {
            "hello" -> {
                val arr = m.optJSONArray("chat")
                _chat.value = (0 until (arr?.length() ?: 0)).map { parseChat(arr!!.getJSONObject(it)) }
                _count.value = m.optInt("count")
                _sfu.value = parseSfu(m.optJSONObject("state"))
            }
            "chat" -> {
                val c = parseChat(m)
                _chat.value = (_chat.value + c).takeLast(60)
                main.post { onChat?.invoke(c) }
            }
            "count" -> _count.value = m.optInt("n")
            "state" -> _sfu.value = parseSfu(m.optJSONObject("state"))
            "clear" -> { _chat.value = emptyList(); _sfu.value = null }
            "cmd" -> {
                val type = m.optString("type"); val data = m.optJSONObject("data") ?: JSONObject()
                val uid = m.optString("uid"); val n = m.optString("name")
                main.post { onCommand?.invoke(type, data, uid, n) }
            }
        }
    }

    private fun parseSfu(o: JSONObject?): Sfu? {
        if (o == null) return null
        val s = o.optString("sessionId"); if (s.isBlank()) return null
        return Sfu(s, o.optString("audio"), o.optString("video"))
    }

    private fun send(o: JSONObject) = ws?.send(o.toString()) == true

    fun sendChat(text: String): Boolean {
        val t = text.trim().take(300)
        if (t.isBlank()) return false
        return send(JSONObject().put("t", "chat").put("text", t))
    }

    /** Host: umumkan sesi siaran ruang tunggu (null = berhenti). */
    fun publishState(sfu: Sfu?) {
        val o = JSONObject().put("t", "state")
        if (sfu != null) o.put("sfu", JSONObject().put("sessionId", sfu.sessionId).put("audio", sfu.audio).put("video", sfu.video))
        send(o)
    }

    /** Moderator: perintah ke host. */
    fun sendCommand(type: String, data: JSONObject = JSONObject()) = send(JSONObject().put("t", "cmd").put("type", type).put("data", data))

    /** Host: live selesai, bersihkan chat & status siaran. */
    fun clear() = send(JSONObject().put("t", "clear"))

    fun close() {
        closed = true
        main.removeCallbacksAndMessages(null)
        runCatching { ws?.close(1000, "selesai") }
        ws = null
        _connected.value = false
    }
}
