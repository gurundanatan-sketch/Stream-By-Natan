package com.natan.streambynatan.features

import com.natan.streambynatan.core.Graph
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import kotlin.coroutines.resume

/** Menguji kunci Euler Stream milik pengguna lewat sambungan WebSocket singkat. */
object EulerKey {
    enum class Result { VALID, INVALID, LIMIT, NETWORK }

    suspend fun test(key: String): Result {
        val url = "https://ws.eulerstream.com".toHttpUrl().newBuilder()
            .addQueryParameter("uniqueId", "tiktok")
            .addQueryParameter("apiKey", key.trim())
            .build().toString().replaceFirst("https://", "wss://")
        return withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine<Result> { cont ->
                val ws = Graph.http.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
                    fun done(r: Result, w: WebSocket) { if (cont.isActive) cont.resume(r); runCatching { w.close(1000, "uji") } }
                    override fun onOpen(webSocket: WebSocket, response: Response) = done(Result.VALID, webSocket)
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = done(code(code), webSocket)
                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = done(code(code), webSocket)
                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                        done(when (response?.code) { 401, 403 -> Result.INVALID; 429 -> Result.LIMIT; else -> Result.NETWORK }, webSocket)
                })
                cont.invokeOnCancellation { runCatching { ws.cancel() } }
            }
        } ?: Result.NETWORK
    }

    /** 4401 = kunci salah; 4429 = batas paket; kode lain (mis. 4404 akun tidak sedang live) = kunci diterima. */
    private fun code(c: Int): Result = when (c) {
        4401, 4403 -> Result.INVALID
        4429 -> Result.LIMIT
        else -> Result.VALID
    }

    fun message(r: Result): String = when (r) {
        Result.VALID -> "Kunci Euler Stream berhasil. Komentar TikTok akan dibaca lewat Euler."
        Result.INVALID -> "Kunci Euler Stream salah atau sudah tidak berlaku."
        Result.LIMIT -> "Kunci benar, tapi batas paket Euler sedang penuh. Coba lagi nanti."
        Result.NETWORK -> "Euler Stream belum bisa dihubungi. Periksa internet lalu coba lagi."
    }
}
