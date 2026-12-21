package com.natan.streambynatan.guest

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpSender
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSink
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule

/**
 * Sisi TAMU di dalam aplikasi (gratis): kamera, mikrofon, dan berbagi layar HP.
 * Alurnya sama dengan halaman tamu di browser:
 * ruang tunggu (antre siapa yang duluan) → host memasukkan → tampil di siaran.
 * Host bisa membisukan mikrofon (tamu bisa menyalakannya lagi sendiri) dan mengeluarkan tamu.
 */
class GuestClient(private val context: Context) {

    data class Ui(
        val phase: Phase = Phase.IDLE,
        val status: String = "",
        val queuePos: Int = 0,
        val queueSize: Int = 0,
        val micOn: Boolean = true,
        val camOn: Boolean = true,
        val sharing: Boolean = false,
        val frontCamera: Boolean = true,
        val myName: String = "",
        val filter: String = "normal",
        /** Percakapan dengan host: (dari, isi). */
        val messages: List<Pair<String, String>> = emptyList(),
        /** Siaran bersama ke channel tamu sendiri: "" | request | approved | denied | live */
        val costream: String = "",
        val costreamStatus: String = "",
        /** Tidak memakai headset: peringatan untuk HP kamera tambahan (suara pembaca layar bisa tertangkap mikrofon host). */
        val noHeadset: Boolean = false,
        /** Chat bersama ruang tunggu (semua tamu yang menunggu + host + moderator): (nama, isi). */
        val roomChat: List<Pair<String, String>> = emptyList(),
        val roomCount: Int = 0,
        /** Status menonton siaran dari ruang tunggu. */
        val watchStatus: String = "",
        /** Host menandai tamu ini moderator, dan uid host untuk panel moderator. */
        val isMod: Boolean = false,
        val hostUid: String = "",
    )
    enum class Phase { IDLE, WAITING, CONNECTING, ONSTAGE, KICKED, LEFT, ERROR }

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui
    private val main = Handler(Looper.getMainLooper())

    private var factory: PeerConnectionFactory? = null
    var egl: EglBase? = null; private set
    private var pc: PeerConnection? = null
    private var videoSender: RtpSender? = null

    private var camCapturer: VideoCapturer? = null
    private var camHelper: SurfaceTextureHelper? = null
    private var camSource: VideoSource? = null
    private var camTrack: VideoTrack? = null
    private var audioTrack: AudioTrack? = null

    private var screenCapturer: VideoCapturer? = null
    private var screenHelper: SurfaceTextureHelper? = null
    private var screenSource: VideoSource? = null
    private var screenTrack: VideoTrack? = null

    private var peerRef: DocumentReference? = null
    private val regs = ArrayList<ListenerRegistration>()
    private var lastHostMute = 0L
    private var lastHostCmd = 0L
    private var lastStage = ""
    private var mode = "guest"
    private var preview: VideoSink? = null
    private val addedHostCandidates = HashSet<String>()

    // ruang tunggu Cloudflare: menonton 480p + chat bersama, tanpa mikrofon
    private var room: LiveRoom? = null
    private var viewer: SfuLink.Viewer? = null
    private var roomScope: kotlinx.coroutines.CoroutineScope? = null
    private val _waitVideo = MutableStateFlow<VideoTrack?>(null)
    /** Video siaran host untuk ditonton selama menunggu (null = belum ada / suara saja). */
    val waitVideo: StateFlow<VideoTrack?> = _waitVideo
    private val _hostVideo = MutableStateFlow<VideoTrack?>(null)
    /** Gambar siaran host yang datang langsung (tanpa server), dipakai layar tamu saat tampil. */
    val hostVideo: StateFlow<VideoTrack?> = _hostVideo

    /** Siaran tamu ke channel-nya sendiri. */
    val costream = GuestCostream(context)
    /** Tingkat suara mikrofon (dikirim ke host lewat saluran data, bukan suaranya). */
    @Volatile private var micLevel = 0f
    private var levelChannel: DataChannel? = null
    /** Suara dari layar yang dibagikan (video, musik), tanpa suara pembaca layar. */
    @Volatile private var screenTap: PlaybackTap? = null
    private val tapBuf = ShortArray(4800)
    private var hostSink: VideoSink? = null
    private var mySink: VideoSink? = null

    /**
     * Dipanggil WebRTC untuk setiap potongan suara mikrofon SEBELUM dikirim ke host.
     * - Mengukur keras suara (untuk sutradara AI di HP host).
     * - Menyalin suara mikrofon untuk siaran tamu ke channel-nya sendiri.
     * - Berbagi layar: suara video/musik dari layar ikut dicampur.
     * - Mode kamera tambahan: suara mikrofon TIDAK dikirim sama sekali (diganti suara layar saja / diam),
     *   jadi suara pembaca layar dan obrolan di dekat HP kamera tidak pernah bocor ke siaran.
     */
    private fun onRecorded(format: Int, channels: Int, rate: Int, buf: java.nio.ByteBuffer) {
        if (format != android.media.AudioFormat.ENCODING_PCM_16BIT) return
        val sb = buf.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val n = sb.remaining()
        if (n <= 0) return
        val pcm = ShortArray(n); sb.get(pcm)
        var peak = 0
        for (v in pcm) { val a = kotlin.math.abs(v.toInt()); if (a > peak) peak = a }
        micLevel = micLevel * 0.6f + (peak / 32768f) * 0.4f
        if (costream.running && channels == 1) costream.micQueue.push(pcm, n)
        val tap = screenTap
        val replace = mode == "camera"
        if (tap == null && !replace) return
        val frames = n / channels.coerceAtLeast(1)
        if (tap != null && rate == tap.rate && frames <= tapBuf.size) tap.read(tapBuf, frames)
        else java.util.Arrays.fill(tapBuf, 0, minOf(frames, tapBuf.size), 0.toShort())
        for (i in 0 until n) {
            val t = tapBuf[(i / channels.coerceAtLeast(1)).coerceAtMost(tapBuf.size - 1)].toInt()
            pcm[i] = if (replace) t.toShort() else (pcm[i] + t).coerceIn(-32768, 32767).toShort()
        }
        val out = buf.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN)
        out.asShortBuffer().put(pcm)
    }

    private val levelTick = object : Runnable {
        override fun run() {
            val dc = levelChannel ?: return
            if (dc.state() == DataChannel.State.OPEN) {
                val b = java.nio.ByteBuffer.wrap(String.format(java.util.Locale.US, "%.3f", micLevel).toByteArray())
                runCatching { dc.send(DataChannel.Buffer(b, false)) }
            }
            main.postDelayed(this, 200)
        }
    }

    private val db: FirebaseFirestore? get() = runCatching { FirebaseFirestore.getInstance() }.getOrNull()

    private fun set(block: (Ui) -> Ui) = _ui.update(block)

    private fun ensureFactory() {
        if (factory != null) return
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions())
        val e = EglBase.create(); egl = e
        // Suara host diputar sebagai "media" (bisa ditangkap untuk siaran tamu sendiri);
        // setiap potongan suara mikrofon lewat onRecorded dulu sebelum dikirim.
        val adm = JavaAudioDeviceModule.builder(context)
            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioRecordDataCallback { f, ch, rate, b -> runCatching { onRecorded(f, ch, rate, b) } }
            .createAudioDeviceModule()
        factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(adm)
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(e.eglBaseContext))
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(e.eglBaseContext, true, true))
            .createPeerConnectionFactory()
    }

    /** Menyalakan kamera untuk pratinjau (sebelum masuk ruang tunggu). */
    fun startCamera(front: Boolean = true) {
        ensureFactory()
        if (camTrack != null) return
        val f = factory ?: return
        val e = egl ?: return
        val en = Camera2Enumerator(context)
        val name = en.deviceNames.firstOrNull { en.isFrontFacing(it) == front } ?: en.deviceNames.firstOrNull() ?: return
        val cap = en.createCapturer(name, null)
        val helper = SurfaceTextureHelper.create("tamu-kamera", e.eglBaseContext)
        val src = f.createVideoSource(false)
        cap.initialize(helper, context, src.capturerObserver)
        cap.startCapture(720, 1280, 30)
        camCapturer = cap; camHelper = helper; camSource = src
        camTrack = f.createVideoTrack("tamu-video", src).also { t -> preview?.let { t.addSink(it) } }
        set { it.copy(frontCamera = front) }
    }

    /** Pratinjau di layar tamu (kamera atau layar yang sedang dibagikan). */
    fun setPreview(sink: VideoSink?) {
        val old = preview
        if (old != null) { camTrack?.removeSink(old); screenTrack?.removeSink(old) }
        preview = sink
        if (sink != null) (if (_ui.value.sharing) screenTrack else camTrack)?.addSink(sink)
    }

    /** Masuk ruang tunggu. */
    fun join(room: String, name: String, joinMode: String) {
        val store = db ?: run { set { it.copy(phase = Phase.ERROR, status = "Firebase belum diatur di versi aplikasi ini.") }; return }
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { runCatching { com.natan.streambynatan.core.NataraApi.refreshTurn() } }
        mode = if (joinMode == "camera") "camera" else "guest"
        startCamera(front = mode != "camera")
        val f = factory ?: return
        // Kamera tambahan juga punya jalur suara, tapi isinya hanya suara layar (video yang dibagikan), tidak pernah mikrofon.
        if (audioTrack == null) {
            val c = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
            }
            audioTrack = f.createAudioTrack("tamu-audio", f.createAudioSource(c))
        }
        val col = store.collection("rooms").document(room).collection("peers")
        val ref = col.document(); peerRef = ref
        val shown = cleanName(name).ifBlank { if (mode == "camera") "Kamera tambahan" else "Tamu" }
        set { it.copy(myName = shown) }
        ref.set(mapOf(
            "name" to shown,
            "mode" to mode, "status" to "waiting", "joinedAt" to System.currentTimeMillis(),
            "micOn" to (mode == "guest"), "screen" to false, "app" to "android", "filter" to _ui.value.filter,
            // uid akun (kalau login) supaya host tahu kalau yang masuk adalah moderatornya
            "uid" to (runCatching { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid }.getOrNull() ?: ""),
        ))
        set { it.copy(phase = Phase.WAITING, status = if (mode == "camera") "Menyambung ke host…" else "Kamu di ruang tunggu. Tunggu host memasukkanmu.", micOn = mode == "guest", noHeadset = mode == "camera" && !headsetConnected()) }
        GuestService.start(context, screen = false)
        if (mode == "guest") {
            regs += col.whereEqualTo("status", "waiting").addSnapshotListener { snap, _ ->
                val list = snap?.documents?.sortedBy { it.getLong("joinedAt") ?: 0L } ?: return@addSnapshotListener
                val pos = list.indexOfFirst { it.id == ref.id }
                if (pos >= 0) set { it.copy(queuePos = pos + 1, queueSize = list.size, status = "Kamu di ruang tunggu, antrean ke-${pos + 1} dari ${list.size}. Tunggu host memasukkanmu.") }
            }
        }
        if (mode == "guest") openWaitingRoom(room, shown)
        regs += ref.addSnapshotListener { doc, _ -> doc?.let { onMyDoc(it) } }
        // balasan host / moderator
        regs += ref.collection("messages").addSnapshotListener { snap, _ ->
            snap?.documentChanges?.filter { it.type == DocumentChange.Type.ADDED }?.forEach { ch ->
                val d = ch.document
                val from = d.getString("from") ?: return@forEach
                val label = if (from == "guest") "Kamu" else (if (from == "mod") "Moderator " else "Host ") + d.getString("name").orEmpty()
                set { it.copy(messages = (it.messages + (label to d.getString("text").orEmpty())).takeLast(50)) }
            }
        }
    }

    private fun openWaitingRoom(roomId: String, shown: String) {
        closeWaitingRoom()
        val f = factory ?: return
        val r = LiveRoom(roomId, "guest", shown)
        val v = SfuLink.Viewer(f, roomId)
        v.onVideo = { t -> _waitVideo.value = t }
        v.onStatus = { msg -> set { it.copy(watchStatus = msg) } }
        room = r; viewer = v
        val sc = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
        roomScope = sc
        sc.launch { r.chat.collect { list -> set { it.copy(roomChat = list.map { c -> (if (c.role == "host") "Host ${c.name}" else if (c.role == "mod") "Moderator ${c.name}" else c.name) to c.text }) } } }
        sc.launch { r.count.collect { n -> set { it.copy(roomCount = n) } } }
        var watching: String? = null
        sc.launch {
            r.sfu.collect { sfu ->
                val ph = _ui.value.phase
                if (ph != Phase.WAITING && ph != Phase.CONNECTING && ph != Phase.ONSTAGE) return@collect
                if (sfu == null) {
                    if (watching != null) { v.stop(); watching = null }
                    set { it.copy(watchStatus = "Host belum menyalakan siaran ruang tunggu.") }
                } else if (watching != sfu.sessionId) {
                    v.stop(); watching = sfu.sessionId
                    set { it.copy(watchStatus = "Membuka siaran…") }
                    v.start()
                }
            }
        }
        r.connect()
    }

    /** Berhenti menonton (misalnya setelah dimasukkan host: sekarang tersambung langsung). */
    private fun stopWatching() {
        viewer?.stop()
        _waitVideo.value = null
        set { it.copy(watchStatus = "") }
    }

    private fun closeWaitingRoom() {
        stopWatching()
        roomScope?.let { runCatching { it.coroutineContext[kotlinx.coroutines.Job]?.cancel() } }
        roomScope = null
        room?.close(); room = null; viewer = null
    }

    /** Kirim pesan ke chat ruang tunggu (dibaca semua tamu yang menunggu, host, dan moderator). */
    fun sendRoomChat(text: String): Boolean = room?.sendChat(text) == true

    private fun onMyDoc(d: DocumentSnapshot) {
        val status = d.getString("status") ?: return
        if (status == "admitted" && pc == null && !reconnecting) {
            set { it.copy(phase = Phase.CONNECTING, status = "Host memasukkanmu. Menyambung…") }
            viewer?.setAudio(false) // video siaran tetap tampil; suara host lewat sambungan langsung
            connect()
        }
        if (status == "kicked") {
            set { it.copy(phase = Phase.KICKED, status = "Kamu dikeluarkan dari siaran oleh host.") }
            cleanup()
            return
        }
        if (status == "ended") {
            set { it.copy(phase = Phase.LEFT, status = "Live sudah selesai. Terima kasih sudah ikut! Link yang sama bisa dipakai lagi di live berikutnya.") }
            cleanup()
            return
        }
        val mod = d.getBoolean("mod") == true
        val hu = d.getString("hostUid").orEmpty()
        if (mod != _ui.value.isMod || hu != _ui.value.hostUid) {
            set { it.copy(isMod = mod, hostUid = hu, status = if (mod && !it.isMod) "Host menjadikanmu moderator. Menu Alat moderator sekarang ada di layarmu." else it.status) }
        }
        @Suppress("UNCHECKED_CAST")
        val hc = d.get("hostCmd") as? Map<String, Any?>
        val hcAt = (hc?.get("at") as? Number)?.toLong() ?: 0L
        if (hc != null && hcAt != 0L && hcAt != lastHostCmd) {
            val stale = lastHostCmd == 0L && System.currentTimeMillis() - hcAt > 10_000
            lastHostCmd = hcAt
            if (!stale) {
                (hc["mic"] as? Boolean)?.let { setMic(it, report = false); set { u -> u.copy(status = if (it) "Host menyalakan mikrofonmu." else "Host mematikan mikrofonmu.") } }
                (hc["cam"] as? Boolean)?.let { setCam(it); set { u -> u.copy(status = if (it) "Host menyalakan kameramu." else "Host mematikan kameramu.") } }
            }
        }
        val hm = d.getLong("hostMuteAt") ?: 0L
        if (hm != 0L && hm != lastHostMute) {
            val stale = lastHostMute == 0L && System.currentTimeMillis() - hm > 10_000
            lastHostMute = hm
            if (!stale) {
                setMic(false, report = false)
                set { it.copy(status = "Mikrofonmu dibisukan host. Kamu bisa menyalakannya lagi dengan tombol Nyalakan mikrofon.") }
            }
        }
        // belakang panggung / panggung
        val stg = d.getString("stage").orEmpty()
        if (stg != lastStage) {
            lastStage = stg
            when (stg) {
                "back" -> set { it.copy(status = "Kamu di belakang panggung. Host bisa menaikkanmu kapan saja. Penonton belum melihat dan mendengarmu.") }
                "on" -> set { it.copy(status = "Kamu naik ke panggung! Penonton sekarang melihat dan mendengarmu.") }
            }
        }
        // siaran bersama ke channel tamu sendiri
        val cs = d.getString("costream").orEmpty()
        val cur = _ui.value.costream
        when {
            cs == "approved" && cur != "approved" && cur != "live" ->
                set { it.copy(costream = "approved", status = "Host mengizinkan kamu menyiarkan acara ini ke channelmu. Tekan Mulai siarkan ke channelku.") }
            cs == "denied" && cur != "denied" -> {
                stopCostream()
                set { it.copy(costream = "denied", status = "Host belum mengizinkan atau menghentikan siaran ke channelmu.") }
            }
        }
        @Suppress("UNCHECKED_CAST")
        val answer = d.get("answer") as? Map<String, Any?>
        val p = pc
        if (answer != null && p != null && p.remoteDescription == null) {
            val sdp = answer["sdp"] as? String ?: return
            p.setRemoteDescription(GuestManager.SimpleSdp(), SessionDescription(SessionDescription.Type.ANSWER, sdp))
        }
    }

    private var reconnects = 0
    private var reconnectSince = 0L
    @Volatile private var reconnecting = false

    /** Sambungan ke host putus: menyambung ulang otomatis (maksimal 4 kali dalam 2 menit) tanpa keluar dari live. */
    private fun reconnect(): Boolean {
        val ref = peerRef ?: return false
        val now = System.currentTimeMillis()
        if (now - reconnectSince > 120_000) { reconnects = 0; reconnectSince = now }
        if (++reconnects > 4) return false
        reconnecting = true
        set { it.copy(status = "Sambungan terputus. Menyambung ulang…") }
        runCatching { pc?.close() }; pc = null; videoSender = null; _hostVideo.value = null
        addedHostCandidates.clear()
        ref.update(mapOf("answer" to com.google.firebase.firestore.FieldValue.delete(), "offer" to com.google.firebase.firestore.FieldValue.delete()))
            .addOnCompleteListener { main.post { reconnecting = false; if (pc == null && _ui.value.phase != Phase.LEFT && _ui.value.phase != Phase.KICKED) connect() } }
        return true
    }

    private fun connect() {
        val f = factory ?: return
        val ref = peerRef ?: return
        val ice = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
        ) + com.natan.streambynatan.core.NataraApi.turnServers
        val rtc = PeerConnection.RTCConfiguration(ice).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN }
        val p0 = java.util.concurrent.atomic.AtomicReference<PeerConnection?>(null)
        val p = f.createPeerConnection(rtc, object : PeerConnection.Observer {
            override fun onIceCandidate(c: IceCandidate) {
                ref.collection("guestCandidates").add(mapOf("candidate" to c.sdp, "sdpMid" to c.sdpMid, "sdpMLineIndex" to c.sdpMLineIndex))
            }
            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                when (newState) {
                    PeerConnection.PeerConnectionState.CONNECTED -> set {
                        it.copy(phase = Phase.ONSTAGE, status = if (mode == "camera") "Tersambung sebagai kamera tambahan." else if (lastStage == "back") "Kamu di belakang panggung. Penonton belum melihat dan mendengarmu." else "Kamu sudah tampil di siaran!")
                    }
                    PeerConnection.PeerConnectionState.FAILED -> if (pc === p0.get()) { if (!reconnect()) set { it.copy(phase = Phase.ERROR, status = "Sambungan gagal. Keluar lalu gabung lagi.") } }
                    PeerConnection.PeerConnectionState.DISCONNECTED -> main.postDelayed({
                        val cur = pc
                        if (cur != null && cur === p0.get() && cur.connectionState() == PeerConnection.PeerConnectionState.DISCONNECTED) reconnect()
                    }, 12_000)
                    else -> Unit
                }
            }
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {
                // suara host diputar otomatis; gambar acara dari host dipakai untuk siaran ke channel tamu sendiri
                (receiver.track() as? VideoTrack)?.let { vt ->
                    _hostVideo.value = vt
                    val sink = object : VideoSink {
                        private var last = 0L
                        override fun onFrame(frame: org.webrtc.VideoFrame) {
                            if (!costream.running) return
                            val now = System.currentTimeMillis()
                            if (now - last < 66) return
                            last = now
                            videoFrameToBitmap(frame, 540)?.let { costream.hostFrame = it }
                        }
                    }
                    hostSink = sink
                    vt.addSink(sink)
                }
            }
            override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(p0: PeerConnection.IceConnectionState?) {}
            override fun onIceConnectionReceivingChange(p0: Boolean) {}
            override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
            override fun onAddStream(p0: MediaStream?) {}
            override fun onRemoveStream(p0: MediaStream?) {}
            override fun onDataChannel(p0: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
        }) ?: return
        pc = p; p0.set(p)
        // saluran data kecil untuk tingkat suara (sutradara AI di HP host)
        levelChannel = runCatching { p.createDataChannel("lvl", DataChannel.Init().apply { ordered = false; maxRetransmits = 0 }) }.getOrNull()
        main.postDelayed(levelTick, 500)
        audioTrack?.let { p.addTrack(it, listOf("tamu")) }
        val v = if (_ui.value.sharing) screenTrack else camTrack
        v?.let { videoSender = p.addTrack(it, listOf("tamu")) }
        regs += ref.collection("hostCandidates").addSnapshotListener { snap, _ ->
            snap?.documentChanges?.filter { it.type == DocumentChange.Type.ADDED }?.forEach { ch ->
                val d = ch.document
                if (!addedHostCandidates.add(d.id)) return@forEach
                val sdp = d.getString("candidate") ?: return@forEach
                p.addIceCandidate(IceCandidate(d.getString("sdpMid"), (d.getLong("sdpMLineIndex") ?: 0L).toInt(), sdp))
            }
        }
        p.createOffer(object : GuestManager.SimpleSdp() {
            override fun onCreateSuccess(sdp: SessionDescription) {
                p.setLocalDescription(GuestManager.SimpleSdp(), sdp)
                ref.update("offer", mapOf("type" to "offer", "sdp" to sdp.description))
            }
        }, MediaConstraints())
    }

    /** Kirim pesan ke host dari ruang tunggu (disaring kata kasar oleh host). */
    fun sendMessage(text: String) {
        val t = text.trim().take(300)
        if (t.isBlank()) return
        peerRef?.collection("messages")?.add(mapOf("from" to "guest", "name" to _ui.value.myName, "text" to t, "at" to System.currentTimeMillis()))
    }

    /** Filter video tamu (diterapkan host saat menggambar video tamu ke siaran). */
    fun setFilter(id: String) {
        peerRef?.update("filter", id)
        set { it.copy(filter = id, status = "Filter: " + com.natan.streambynatan.features.Filters.byId(id).label) }
    }

    fun setMic(on: Boolean, report: Boolean = true) {
        audioTrack?.setEnabled(on)
        peerRef?.update("micOn", on)
        set { it.copy(micOn = on, status = if (report) (if (on) "Mikrofon menyala." else "Mikrofon mati.") else it.status) }
    }

    fun setCam(on: Boolean) {
        camTrack?.setEnabled(on)
        peerRef?.update("camOn", on)
        set { it.copy(camOn = on, status = if (on) "Kamera menyala." else "Kamera mati.") }
    }

    fun flipCamera() {
        val cap = camCapturer as? CameraVideoCapturer ?: return
        cap.switchCamera(null)
        set { it.copy(frontCamera = !it.frontCamera, status = if (it.frontCamera) "Kamera belakang." else "Kamera depan.") }
    }

    /** Berbagi layar HP. Dipanggil setelah izin rekam layar diberikan dan layanan latar depan siap. */
    fun startScreen(permissionData: Intent) {
        ensureFactory()
        val f = factory ?: return
        val e = egl ?: return
        stopScreenInternal()
        val cap = ScreenCapturerAndroid(permissionData, object : MediaProjection.Callback() {
            override fun onStop() { main.post { stopScreen() } }
        })
        val helper = SurfaceTextureHelper.create("tamu-layar", e.eglBaseContext)
        val src = f.createVideoSource(true)
        cap.initialize(helper, context, src.capturerObserver)
        val dm = context.resources.displayMetrics
        val scale = minOf(1f, 720f / minOf(dm.widthPixels, dm.heightPixels))
        cap.startCapture((dm.widthPixels * scale).toInt(), (dm.heightPixels * scale).toInt(), 15)
        val track = f.createVideoTrack("tamu-layar", src)
        screenCapturer = cap; screenHelper = helper; screenSource = src; screenTrack = track
        preview?.let { camTrack?.removeSink(it); track.addSink(it) }
        videoSender?.setTrack(track, false)
        // suara video/musik dari layar ikut terkirim (tanpa suara pembaca layar)
        (cap as? ScreenCapturerAndroid)?.mediaProjection?.let { mp ->
            screenTap?.stop(); screenTap = PlaybackTap(mp, ownAppOnly = false).takeIf { it.ok }
        }
        mySink?.let { s -> camTrack?.removeSink(s); track.addSink(s) }
        peerRef?.update("screen", true)
        set { it.copy(sharing = true, status = "Kamu sedang berbagi layar.") }
    }

    fun stopScreen() {
        if (screenTrack == null) return
        screenTap?.stop(); screenTap = null
        mySink?.let { s -> screenTrack?.removeSink(s); camTrack?.addSink(s) }
        videoSender?.setTrack(camTrack, false)
        preview?.let { screenTrack?.removeSink(it); camTrack?.addSink(it) }
        stopScreenInternal()
        peerRef?.update("screen", false)
        GuestService.start(context, screen = costream.running)
        set { it.copy(sharing = false, status = "Berbagi layar dihentikan.") }
    }

    private fun stopScreenInternal() {
        runCatching { screenCapturer?.stopCapture() }
        runCatching { screenCapturer?.dispose() }
        runCatching { screenTrack?.dispose() }
        runCatching { screenSource?.dispose() }
        runCatching { screenHelper?.dispose() }
        screenCapturer = null; screenTrack = null; screenSource = null; screenHelper = null
    }

    fun leave() {
        peerRef?.update("status", "left")
        set { it.copy(phase = Phase.LEFT, status = "Kamu sudah keluar. Terima kasih!") }
        cleanup()
    }

    /** Kembali ke keadaan awal (setelah keluar / dikeluarkan). */
    fun reset() { cleanup(); _ui.value = Ui() }

    // ------------------------------------------------------------ siaran bersama ke channel tamu
    /** Tamu meminta izin host untuk menyiarkan acara ini ke channel-nya sendiri. */
    fun requestCostream() {
        if (costream.plannedTargets().isEmpty()) {
            set { it.copy(status = "Isi dulu stream key channelmu di Pengaturan, Stream key & server, lalu minta izin lagi.") }
            return
        }
        peerRef?.update("costream", "request")
        set { it.copy(costream = "request", status = "Permintaan terkirim. Tunggu host mengizinkan.") }
    }

    /** Mulai menyiarkan ke channel sendiri (setelah diizinkan host). [projection] untuk menangkap suara host. */
    fun startCostream(projection: android.media.projection.MediaProjection?) {
        if (_ui.value.costream != "approved") return
        costream.myName = _ui.value.myName
        val sink = object : VideoSink {
            private var last = 0L
            override fun onFrame(frame: org.webrtc.VideoFrame) {
                val now = System.currentTimeMillis()
                if (now - last < 66) return
                last = now
                videoFrameToBitmap(frame, 540)?.let { costream.myFrame = it }
            }
        }
        mySink = sink
        (if (_ui.value.sharing) screenTrack else camTrack)?.addSink(sink)
        val err = costream.start(projection)
        if (err != null) { set { it.copy(status = err) }; return }
        set { it.copy(costream = "live", status = "Kamu sedang menyiarkan acara ini ke channelmu sendiri.") }
        // video YouTube milik tamu (kalau dibuat lewat Siaran YouTube) supaya host bisa membaca komentar dari channel tamu
        val st = com.natan.streambynatan.core.Graph.settings.current
        if (st.enableYouTube && st.youtubeVideoId.isNotBlank())
            peerRef?.update(mapOf("csYt" to st.youtubeVideoId.take(20), "csChannel" to _ui.value.myName))
    }

    fun stopCostream() {
        mySink?.let { s -> camTrack?.removeSink(s); screenTrack?.removeSink(s) }
        mySink = null
        if (costream.running) {
            costream.stop()
            peerRef?.update("costream", "off")
            set { it.copy(costream = "", status = "Siaran ke channelmu dihentikan.") }
        }
    }

    /** Apakah headset / earphone (kabel atau Bluetooth) sedang tersambung. */
    fun headsetConnected(): Boolean = runCatching {
        val am = context.getSystemService(android.media.AudioManager::class.java)
        am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type in setOf(
                android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET, android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                android.media.AudioDeviceInfo.TYPE_USB_HEADSET, android.media.AudioDeviceInfo.TYPE_BLE_HEADSET,
            )
        }
    }.getOrDefault(false)

    /** Dipanggil layar tamu berkala: memperbarui peringatan headset untuk HP kamera tambahan. */
    fun refreshHeadset(): Boolean {
        val none = mode == "camera" && !headsetConnected()
        if (none != _ui.value.noHeadset) set { it.copy(noHeadset = none) }
        return none
    }

    private fun cleanup() {
        main.removeCallbacks(levelTick)
        closeWaitingRoom()
        stopCostream()
        screenTap?.stop(); screenTap = null
        runCatching { levelChannel?.close() }; levelChannel = null
        hostSink = null
        regs.forEach { it.remove() }; regs.clear()
        addedHostCandidates.clear()
        runCatching { pc?.close() }; pc = null; videoSender = null
        stopScreenInternal()
        preview?.let { camTrack?.removeSink(it) }
        runCatching { camCapturer?.stopCapture() }
        runCatching { camCapturer?.dispose() }
        runCatching { camTrack?.dispose() }
        runCatching { camSource?.dispose() }
        runCatching { camHelper?.dispose() }
        runCatching { audioTrack?.dispose() }
        _hostVideo.value = null
        camCapturer = null; camTrack = null; camSource = null; camHelper = null; audioTrack = null
        peerRef = null; lastHostMute = 0L; lastHostCmd = 0L; lastStage = ""
        GuestService.stop(context)
    }

    companion object {
        const val MAX_NAME = 30
        /** Merapikan nama tamu: tanpa spasi berlebih & karakter aneh, maksimal 30 huruf. */
        fun cleanName(raw: String): String =
            raw.replace(Regex("[\\p{Cntrl}<>]"), "").replace(Regex("\\s+"), " ").trim().take(MAX_NAME)
    }
}
