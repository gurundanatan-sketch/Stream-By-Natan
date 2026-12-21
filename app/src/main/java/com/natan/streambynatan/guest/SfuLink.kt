package com.natan.streambynatan.guest

import android.os.Handler
import android.os.Looper
import com.natan.streambynatan.core.NataraApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoTrack
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Siaran ke ruang tunggu lewat Cloudflare Realtime (SFU).
 * HP host mengirim SATU kali (480p + suara), Cloudflare yang membagikannya ke semua tamu yang menunggu,
 * jadi beban HP host tidak bertambah walau tamunya banyak.
 */
object SfuLink {
    private val ice = listOf(PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer())
    private fun rtcConfig() = PeerConnection.RTCConfiguration(ice).apply {
        sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
    }

    private abstract class Obs : PeerConnection.Observer {
        override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
        override fun onIceConnectionChange(p0: PeerConnection.IceConnectionState?) {}
        override fun onIceConnectionReceivingChange(p0: Boolean) {}
        override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
        override fun onIceCandidate(p0: IceCandidate?) {}
        override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
        override fun onAddStream(p0: MediaStream?) {}
        override fun onRemoveStream(p0: MediaStream?) {}
        override fun onDataChannel(p0: DataChannel?) {}
        override fun onRenegotiationNeeded() {}
        override fun onAddTrack(p0: RtpReceiver?, p1: Array<out MediaStream>?) {}
    }

    private suspend fun create(pc: PeerConnection, offer: Boolean): SessionDescription = suspendCancellableCoroutine { c ->
        val o = object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription) { c.resume(sdp) }
            override fun onCreateFailure(e: String?) { c.resumeWithException(IllegalStateException(e)) }
            override fun onSetSuccess() {}
            override fun onSetFailure(e: String?) {}
        }
        if (offer) pc.createOffer(o, MediaConstraints()) else pc.createAnswer(o, MediaConstraints())
    }

    private suspend fun set(pc: PeerConnection, sdp: SessionDescription, local: Boolean) = suspendCancellableCoroutine<Unit> { c ->
        val o = object : SdpObserver {
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onCreateFailure(p0: String?) {}
            override fun onSetSuccess() { c.resume(Unit) }
            override fun onSetFailure(e: String?) { c.resumeWithException(IllegalStateException(e)) }
        }
        if (local) pc.setLocalDescription(o, sdp) else pc.setRemoteDescription(o, sdp)
    }

    // ================================================================ HOST: kirim ke ruang tunggu
    class Publisher(private val factory: PeerConnectionFactory, private val roomId: String) {
        @Volatile var session: LiveRoom.Sfu? = null; private set
        private var pc: PeerConnection? = null

        /** Mulai kirim suara host + gambar acara. Mengembalikan sesi (untuk diumumkan ke ruang tunggu) atau null. */
        suspend fun start(audio: AudioTrack?, video: VideoTrack?): LiveRoom.Sfu? {
            stop()
            val token = NataraApi.idToken() ?: return null
            val p = factory.createPeerConnection(rtcConfig(), object : Obs() {}) ?: return null
            pc = p
            val names = mutableListOf<Pair<RtpTransceiver, String>>()
            val tag = roomId.takeLast(6) + "-" + (System.currentTimeMillis() % 100000)
            audio?.let { names += p.addTransceiver(it, RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY)) to "a-$tag" }
            video?.let { t ->
                val tr = p.addTransceiver(t, RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY))
                // batasi ±600 kbps: cukup untuk 480p dan hemat jatah
                runCatching {
                    val params = tr.sender.parameters
                    params.encodings.forEach { it.maxBitrateBps = 600_000; it.maxFramerate = 15 }
                    tr.sender.parameters = params
                }
                names += tr to "v-$tag"
            }
            val offer = create(p, true)
            set(p, offer, true)
            val tracks = JSONArray()
            names.forEach { (tr, n) -> tracks.put(JSONObject().put("mid", tr.mid).put("trackName", n)) }
            val (code, res) = NataraApi.post("/v1/sfu/publish", JSONObject().put("sdp", p.localDescription?.description ?: offer.description).put("tracks", tracks), token)
            if (code != 200 || res.optString("sdp").isBlank()) { stop(); return null }
            set(p, SessionDescription(SessionDescription.Type.ANSWER, res.optString("sdp")), false)
            val s = LiveRoom.Sfu(res.optString("sessionId"), names.firstOrNull { it.second.startsWith("a-") }?.second.orEmpty(),
                names.firstOrNull { it.second.startsWith("v-") }?.second.orEmpty())
            session = s
            return s
        }

        fun stop() {
            runCatching { pc?.close() }
            runCatching { pc?.dispose() }
            pc = null; session = null
        }
    }

    // ================================================================ TAMU: menonton dari ruang tunggu
    class Viewer(private val factory: PeerConnectionFactory, private val roomId: String) {
        private var pc: PeerConnection? = null
        private val main = Handler(Looper.getMainLooper())
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        @Volatile var mode: String = "video"; private set
        var onVideo: ((VideoTrack?) -> Unit)? = null
        var onStatus: ((String) -> Unit)? = null
        @Volatile private var running = false
        private var audioOnly = false
        private var audioTrack: AudioTrack? = null
        @Volatile private var audioOn = true

        /** Setelah tamu tampil di siaran, suara host sudah datang lewat sambungan langsung; matikan suara ini agar tidak dobel. */
        fun setAudio(on: Boolean) { audioOn = on; main.post { runCatching { audioTrack?.setEnabled(on) } } }

        private val beat = object : Runnable {
            override fun run() {
                if (!running) return
                scope.launch {
                    val m = runCatching { NataraApi.post("/v1/sfu/beat", JSONObject().put("mode", mode)).second.optString("mode") }.getOrDefault("")
                    // jatah gratis bulan ini hampir habis: turun ke suara saja / berhenti
                    if (m == "audio" && mode == "video") main.post { audioOnly = true; restart() }
                    if (m == "off") main.post { stop(); onStatus?.invoke("Siaran ruang tunggu dimatikan sementara sampai bulan depan.") }
                }
                main.postDelayed(this, 60_000)
            }
        }

        fun start(audioOnly: Boolean = false) {
            this.audioOnly = audioOnly
            running = true
            scope.launch { runCatching { open() }.onFailure { main.post { onStatus?.invoke("Siaran ruang tunggu belum bisa dibuka.") } } }
        }

        private fun restart() { close(); start(audioOnly) }

        private suspend fun open() {
            val (code, res) = NataraApi.post("/v1/sfu/pull", JSONObject().put("room", roomId).put("audioOnly", audioOnly))
            if (code == 404) { main.post { onStatus?.invoke("Host belum mulai siaran.") }; return }
            if (code == 503) { main.post { onStatus?.invoke("Siaran ruang tunggu dimatikan sementara sampai bulan depan.") }; return }
            if (code != 200) error("pull $code")
            mode = res.optString("mode", "video")
            val sid = res.optString("sessionId")
            val p = factory.createPeerConnection(rtcConfig(), object : Obs() {
                override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                    val t = receiver?.track()
                    if (t is VideoTrack) main.post { onVideo?.invoke(t) }
                    if (t is AudioTrack) { audioTrack = t; t.setEnabled(audioOn) }
                }
                override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                    if (newState == PeerConnection.PeerConnectionState.FAILED && running) main.postDelayed({ if (running) restart() }, 3000)
                }
            }) ?: error("pc")
            pc = p
            set(p, SessionDescription(SessionDescription.Type.OFFER, res.optString("sdp")), false)
            val ans = create(p, false)
            set(p, ans, true)
            NataraApi.post("/v1/sfu/answer", JSONObject().put("sessionId", sid).put("sdp", p.localDescription?.description ?: ans.description))
            main.post {
                onStatus?.invoke(if (mode == "audio") "Mendengarkan siaran (suara saja, menghemat jatah)." else "Menonton siaran langsung.")
                main.removeCallbacks(beat); main.postDelayed(beat, 60_000)
            }
        }

        private fun close() {
            main.removeCallbacks(beat)
            main.post { onVideo?.invoke(null) }
            runCatching { pc?.close() }
            runCatching { pc?.dispose() }
            pc = null
        }

        fun stop() { running = false; close() }
    }
}
