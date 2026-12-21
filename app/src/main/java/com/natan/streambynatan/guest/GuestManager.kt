package com.natan.streambynatan.guest

import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.launch
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.AudioAttributes
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.natan.streambynatan.data.GuestConfig
import com.natan.streambynatan.live.LiveBus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.webrtc.AudioTrack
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
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Batas umur tamu di ruang tunggu dari live sebelumnya (6 jam). */
private const val STALE_MS = 6L * 60 * 60 * 1000
private const val MAX_PEERS = 40

/**
 * Tamu live & kamera tambahan dari HP lain lewat WebRTC.
 * - Banyak orang bisa bergabung ke RUANG TUNGGU, antre berdasarkan siapa yang datang lebih dulu.
 * - Host memilih memasukkan 1 orang atau lebih.
 * - Host bisa membisukan mikrofon tamu (tamu bisa menyalakannya lagi sendiri) dan mengeluarkan tamu.
 * - Tamu bisa berbagi layar dari browser.
 * Firebase (Firestore) hanya jadi perantara (signaling).
 */
class GuestManager(private val context: Context) {
    data class Remote(
        val id: String,
        val name: String,
        val mode: String,              // guest | camera
        val joinedAt: Long,
        @Volatile var status: String = "waiting", // waiting | admitted | onstage
        @Volatile var frame: Bitmap? = null,
        @Volatile var micOn: Boolean = true,
        @Volatile var sharingScreen: Boolean = false,
        @Volatile var level: Float = 0f,
        @Volatile var lastSpokeAt: Long = 0L,
        /** Filter pilihan tamu (lihat Filters.presets). */
        @Volatile var filter: String = "normal",
        /** "app" = lewat aplikasi, "web" = lewat browser. */
        @Volatile var via: String = "web",
        /** Moderator host yang ikut masuk: tidak dihitung tamu dan tidak dibuatkan potongan rekaman. */
        @Volatile var isModerator: Boolean = false,
        /** Siaran bersama ke channel tamu: "" | request | approved | denied | off */
        @Volatile var costream: String = "",
        /** Suara tamu (untuk menyamakan keras suara). */
        @Volatile var audio: AudioTrack? = null,
        @Volatile var speechAvg: Float = 0.12f,
        @Volatile var volume: Double = 1.0,
        /** Tingkat suara mikrofon dari saluran data (HP kamera tambahan: hanya angka, bukan suara). */
        @Volatile var dcLevel: Float = 0f,
        /** Video YouTube tamu yang ikut menyiarkan (untuk membaca komentar channel tamu) & nama channelnya. */
        @Volatile var csYt: String = "",
        @Volatile var csChannel: String = "",
        /** Di belakang panggung: sudah tersambung & siap, tapi belum terlihat/terdengar penonton. */
        @Volatile var backstage: Boolean = false,
        /** uid akun aplikasi tamu (kosong kalau masuk lewat browser tanpa akun). */
        @Volatile var uid: String = "",
        @Volatile var camOn: Boolean = true,
    ) {
        val viaLabel: String get() = if (via == "app") "lewat aplikasi" else "lewat browser"
    }

    /** Perintah dari moderator (bisukan penonton, atur antrean pertanyaan, dll). Dijalankan oleh LiveBrain. */
    var onCommand: ((type: String, data: Map<String, Any?>) -> Unit)? = null
    /** Tamu selesai tersambung dan tampil di layar (diumumkan TTS aplikasi). */
    var onGuestConnected: ((name: String) -> Unit)? = null

    val remotes = ConcurrentHashMap<String, Remote>()
    /** uid moderator milik host (dimuat saat ruang tamu dibuka). */
    @Volatile private var moderatorUids: Set<String> = emptySet()
    /** uid moderator / tim yang diberi hak operator jarak jauh. */
    @Volatile var operatorUids: Set<String> = emptySet(); private set
    private val _waiting = MutableStateFlow<List<Remote>>(emptyList())
    /** Ruang tunggu, urut siapa yang datang lebih dulu. */
    val waiting: StateFlow<List<Remote>> = _waiting
    private val _stage = MutableStateFlow<List<Remote>>(emptyList())
    /** Tamu yang sudah naik ke siaran. */
    val stage: StateFlow<List<Remote>> = _stage

    private val peers = ConcurrentHashMap<String, PeerConnection>()
    private val registrations = ArrayList<ListenerRegistration>()
    private var factory: PeerConnectionFactory? = null
    private var egl: EglBase? = null
    private var localAudio: AudioTrack? = null
    private var cfg = GuestConfig()
    /** Ruang tunggu di server Cloudflare: chat bersama, jumlah penunggu, perintah moderator. */
    private var liveRoom: LiveRoom? = null
    /** Siaran 480p + suara host ke ruang tunggu lewat Cloudflare Realtime (hanya saat ada yang menunggu). */
    private var sfuPub: SfuLink.Publisher? = null
    @Volatile private var sfuStarting = false
    private var sfuEmptySince = 0L
    val waitingRoomCount: Int get() = liveRoom?.count?.value ?: 0
    val waitingRoomChat get() = liveRoom?.chat
    private val main = Handler(Looper.getMainLooper())
    /** Kode ruang tamu TETAP milik host ini (disimpan per akun), jadi link tamunya tidak berubah-ubah. */
    var roomId: String = ""
        private set
    private var roomOwner: String? = null
    private val roomPrefs get() = context.getSharedPreferences("ruang_tamu", Context.MODE_PRIVATE)
    private fun ownerKey() = "room_" + (com.natan.streambynatan.core.Graph.firebase.uid ?: "lokal")
    private fun newCode(): String {
        val chars = "abcdefghjkmnpqrstuvwxyz23456789"
        val rnd = java.security.SecureRandom()
        return (1..10).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
    }
    /** Memuat (atau membuat sekali saja) kode ruang tetap untuk akun yang sedang login. */
    fun ensureRoom(): String {
        val key = ownerKey()
        if (roomId.isNotBlank() && roomOwner == key) return roomId
        if (started) return roomId
        roomId = roomPrefs.getString(key, null) ?: newCode().also { roomPrefs.edit().putString(key, it).apply() }
        roomOwner = key
        return roomId
    }
    /** Membuat link tamu baru (link lama tidak bisa dipakai lagi). Dipakai kalau link tersebar ke orang yang salah. */
    fun renewRoom(config: GuestConfig): String {
        val wasStarted = started
        if (wasStarted) stop()
        val old = roomId
        roomId = newCode(); roomOwner = ownerKey()
        roomPrefs.edit().putString(ownerKey(), roomId).apply()
        if (old.isNotBlank()) db?.collection("rooms")?.document(old)?.update(mapOf("open" to false, "retired" to true))
        if (wasStarted) start(config)
        return roomId
    }
    var onRemotesChanged: (() -> Unit)? = null
    var onFrame: ((Remote) -> Unit)? = null
    @Volatile var started = false; private set

    private val db: FirebaseFirestore? get() = runCatching { FirebaseFirestore.getInstance() }.getOrNull()
    private fun peersCol() = db?.collection("rooms")?.document(roomId)?.collection("peers")

    /** Membersihkan data tamu lama (lebih dari 7 hari) dan perintah moderator yang sudah dijalankan, supaya ruangan tetap ringan & data tamu tidak tersimpan lama. */
    private fun cleanupOldGuests(store: FirebaseFirestore) {
        val room = store.collection("rooms").document(roomId)
        val limit = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching {
                val old = room.collection("peers").whereLessThan("joinedAt", limit).limit(100).get().await()
                for (p in old.documents) {
                    for (sub in listOf("messages", "guestCandidates", "hostCandidates")) {
                        runCatching { p.reference.collection(sub).limit(300).get().await().documents.forEach { it.reference.delete() } }
                    }
                    p.reference.delete()
                }
                room.collection("commands").whereEqualTo("done", true).limit(200).get().await().documents.forEach {
                    if ((it.getLong("at") ?: 0L) < limit) it.reference.delete()
                }
            }
        }
    }

    fun link(cfg: GuestConfig, mode: String): String {
        ensureRoom()
        val base = cfg.webBaseUrl.trimEnd('/').ifBlank { com.natan.streambynatan.BuildConfig.HOSTING_URL }
        // Satu link pintar: membuka aplikasi kalau terpasang, kalau belum muncul halaman "Unduh aplikasi" / "Masuk lewat browser"
        return "$base/join/?room=$roomId&mode=$mode"
    }

    fun start(config: GuestConfig): Boolean {
        val store = db ?: run { LiveBus.feed("Tamu: Firebase belum diatur."); return false }
        cfg = config
        if (started) return true
        if (factory == null) init()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { runCatching { com.natan.streambynatan.core.NataraApi.refreshTurn() } }
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            val mods = com.natan.streambynatan.core.Graph.social.myModerators()
            moderatorUids = mods.map { it.uid }.toSet()
            operatorUids = mods.filter { it.operator }.map { it.uid }.toSet()
        }
        ensureRoom()
        val openedAt = System.currentTimeMillis()
        val me = com.natan.streambynatan.core.Graph.firebase
        store.collection("rooms").document(roomId).set(mapOf(
            "createdAt" to System.currentTimeMillis(), "open" to true,
            "hostUid" to (me.uid ?: ""), "hostName" to (me.displayName ?: "Host"),
        ))
        com.natan.streambynatan.core.Graph.social.publishRoom(roomId)
        cleanupOldGuests(store)
        openLiveRoom(me.displayName ?: "Host")
        // perintah moderator
        registrations += store.collection("rooms").document(roomId).collection("commands")
            .addSnapshotListener { snap, _ ->
                snap?.documentChanges?.filter { it.type == DocumentChange.Type.ADDED }?.forEach { ch ->
                    val d = ch.document
                    if (d.getBoolean("done") == true) return@forEach
                    val type = d.getString("type") ?: return@forEach
                    main.post { onCommand?.invoke(type, d.data) }
                    d.reference.update("done", true)
                }
            }
        registrations += store.collection("rooms").document(roomId).collection("peers")
            .addSnapshotListener { snap, _ ->
                snap?.documentChanges?.forEach { ch ->
                    val d = ch.document
                    if (ch.type == DocumentChange.Type.REMOVED) { drop(d.id, notify = false); return@forEach }
                    val status = d.getString("status") ?: "waiting"
                    if (status == "ended") { drop(d.id, notify = false); return@forEach }
                    // tamu lama yang tertinggal dari live sebelumnya (lebih dari 6 jam) dibersihkan
                    if (!remotes.containsKey(d.id) && (d.getLong("joinedAt") ?: 0L) < openedAt - STALE_MS) {
                        if (status == "waiting" || status == "admitted") d.reference.update("status", "left")
                        return@forEach
                    }
                    if (status == "left" || status == "kicked") { drop(d.id, notify = false); return@forEach }
                    // batas antrean supaya ruangan tidak dibanjiri tamu palsu
                    if (!remotes.containsKey(d.id) && remotes.size >= MAX_PEERS) {
                        if (status == "waiting") d.reference.update("status", "kicked")
                        return@forEach
                    }
                    val r = remotes.getOrPut(d.id) {
                        Remote(d.id, uniqueName(GuestClient.cleanName(d.getString("name").orEmpty()).ifBlank { "Tamu" }), d.getString("mode") ?: "guest", d.getLong("joinedAt") ?: System.currentTimeMillis())
                            .also {
                                it.isModerator = d.getString("uid").orEmpty().let { u -> u.isNotBlank() && u in moderatorUids }
                                if (it.mode == "guest") {
                                    LiveBus.announce("${if (it.isModerator) "Moderator " else ""}${it.name} masuk ruang tunggu, ${if (d.getString("app") == "web") "lewat browser" else "lewat aplikasi"}")
                                    onWaiting?.invoke(it)
                                }
                                listenMessages(d.id)
                            }
                    }
                    r.filter = d.getString("filter") ?: "normal"
                    r.camOn = d.getBoolean("camOn") ?: true
                    r.uid = d.getString("uid").orEmpty()
                    // beri tahu tamu kalau dia moderator host ini, supaya menu "Alat moderator" muncul di layarnya
                    if (r.mode == "guest") {
                        val shouldMod = r.uid.isNotBlank() && r.uid in moderatorUids
                        r.isModerator = shouldMod
                        if (shouldMod != (d.getBoolean("mod") == true)) {
                            d.reference.update(mapOf("mod" to shouldMod, "hostUid" to (com.natan.streambynatan.core.Graph.firebase.uid ?: "")))
                        }
                    }
                    r.csYt = d.getString("csYt").orEmpty().take(20)
                    r.csChannel = GuestClient.cleanName(d.getString("csChannel").orEmpty())
                    val cs = d.getString("costream").orEmpty()
                    if (cs != r.costream) {
                        val old = r.costream
                        r.costream = cs
                        if (cs == "request" && old != "request") {
                            LiveBus.announce("${r.name} meminta izin menyiarkan acara ini ke channelnya sendiri. Buka menu Tamu untuk mengizinkan.")
                            onCostreamRequest?.invoke(r)
                        }
                    }
                    r.via = if (d.getString("app") == "web") "web" else "app"
                    r.micOn = d.getBoolean("micOn") ?: true
                    r.sharingScreen = d.getBoolean("screen") ?: false
                    if (r.status == "waiting" && status == "admitted") r.status = "admitted"
                    // kamera tambahan dari HP sendiri langsung diterima
                    if (r.mode == "camera" && r.status == "waiting") admit(listOf(r.id))
                    val offer = d.get("offer") as? Map<*, *>
                    if (offer != null && r.status != "waiting" && !peers.containsKey(d.id) && d.get("answer") == null) {
                        accept(d.id, offer["sdp"] as? String ?: return@forEach)
                    }
                }
                publish()
            }
        started = true
        main.post(statsTick)
        main.postDelayed(programTick, 1000)
        main.postDelayed(sfuTick, 4000)
        return true
    }

    // ------------------------------------------------------------ ruang tunggu Cloudflare
    private fun openLiveRoom(hostName: String) {
        liveRoom?.close()
        val r = LiveRoom(roomId, "host", hostName.take(40))
        r.onChat = { c ->
            if (c.role == "guest") {
                val s = com.natan.streambynatan.core.Graph.settings.current
                val text = com.natan.streambynatan.features.TextTools.censor(c.text, s.profanity).first
                val remote = remotes.values.firstOrNull { it.name.equals(c.name, ignoreCase = true) && it.status == "waiting" }
                LiveBus.guestMessage(remote?.id ?: "ruang", c.name.ifBlank { "Tamu" } + " (ruang tunggu)", text)
                LiveBus.feed("💬 Ruang tunggu, ${c.name}: $text")
                onGuestMessage?.invoke(remote, text)
            }
        }
        // perintah moderator lewat server Cloudflare (lebih cepat dari Firestore); hanya moderator terdaftar
        r.onCommand = { type, data, uid, name ->
            if (uid in moderatorUids) {
                val map = HashMap<String, Any?>()
                data.keys().forEach { k -> map[k] = data.opt(k) }
                map["by"] = name.ifBlank { "Moderator" }; map["uid"] = uid
                onCommand?.invoke(type, map)
            }
        }
        r.connect()
        liveRoom = r
    }

    /** Host membalas di chat ruang tunggu (terbaca semua tamu yang menunggu). */
    fun replyWaitingRoom(text: String): Boolean {
        val ok = liveRoom?.sendChat(text) == true
        if (ok) LiveBus.guestMessage("ruang", "Kamu → ruang tunggu", text.take(300))
        return ok
    }

    /** Siaran ruang tunggu menyala hanya saat ada tamu yang menunggu (hemat baterai & jatah). */
    private val sfuTick = object : Runnable {
        override fun run() {
            if (!started) return
            val room = liveRoom
            val waitingNow = (room?.count?.value ?: 0) > 0
            val pub = sfuPub
            if (waitingNow && room?.connected?.value == true && pub?.session == null && !sfuStarting && cfg.waitingRoomBroadcast) {
                sfuStarting = true
                val f = factory
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
                    val p = sfuPub ?: f?.let { SfuLink.Publisher(it, roomId) }.also { sfuPub = it }
                    val s = runCatching { p?.start(localAudio, programTrack()) }.getOrNull()
                    if (s != null) { room.publishState(s); LiveBus.feed("📡 Siaran ruang tunggu menyala (480p).") }
                    sfuStarting = false
                }
            }
            if (waitingNow) sfuEmptySince = 0L
            else if (pub?.session != null) {
                if (sfuEmptySince == 0L) sfuEmptySince = System.currentTimeMillis()
                else if (System.currentTimeMillis() - sfuEmptySince > 60_000) { stopSfu(); LiveBus.feed("📡 Ruang tunggu kosong, siaran ruang tunggu dimatikan.") }
            }
            main.postDelayed(this, 5000)
        }
    }

    private fun stopSfu() {
        sfuPub?.stop()
        liveRoom?.publishState(null)
        sfuEmptySince = 0L
    }

    /** Kalau dua tamu memakai nama sama, yang berikutnya diberi nomor (Budi, Budi 2) supaya host bisa membedakan. */
    private fun uniqueName(name: String): String {
        val taken = remotes.values.map { it.name.lowercase() }.toSet()
        if (name.lowercase() !in taken) return name
        var i = 2
        while ("$name $i".lowercase() in taken) i++
        return "$name $i"
    }

    var onWaiting: ((Remote) -> Unit)? = null
    var onCostreamRequest: ((Remote) -> Unit)? = null

    /** Host mengizinkan / menolak tamu menyiarkan acara ke channel tamu sendiri (internet & stream key milik tamu). */
    fun setCostream(id: String, allow: Boolean) {
        val r = remotes[id] ?: return
        r.costream = if (allow) "approved" else "denied"
        peersCol()?.document(id)?.update("costream", r.costream)
        LiveBus.announce(if (allow) "${r.name} diizinkan menyiarkan ke channelnya." else "Siaran ${r.name} ke channelnya dihentikan.")
        publish()
    }

    // ------------------------------------------------------------ gambar acara untuk tamu yang ikut menyiarkan
    private var programSource: org.webrtc.VideoSource? = null
    private var programTrack: VideoTrack? = null

    private fun programTrack(): VideoTrack? {
        programTrack?.let { return it }
        val f = factory ?: return null
        val src = f.createVideoSource(false)
        src.capturerObserver.onCapturerStarted(true)
        programSource = src
        return f.createVideoTrack("host-acara", src).also { programTrack = it }
    }

    private val programTick = object : Runnable {
        override fun run() {
            if (!started) return
            val need = remotes.values.any { (it.costream == "approved" || (it.via == "app" && it.mode == "guest")) && it.status == "onstage" } || sfuPub?.session != null
            if (need) com.natan.streambynatan.live.LiveService.engine?.grabProgram { bmp -> runCatching { pushProgram(bmp) } }
            // saat berbagi layar, mengambil gambar sebesar layar itu berat: jarangkan supaya berbagi layar dan sambungan tamu tidak tersendat
            main.postDelayed(this, if (com.natan.streambynatan.live.LiveService.engine?.isScreenSharing == true) 500L else 120L)
        }
    }

    /** Bitmap acara (dari siaran host) → bingkai video WebRTC kecil (360 lebar) untuk tamu. */
    private fun pushProgram(bmp: Bitmap) {
        val src = programSource ?: return
        // 480p untuk ruang tunggu (Cloudflare), 360 kalau hanya untuk tamu yang ikut menyiarkan
        val side = if (sfuPub?.session != null) 480 else 360
        var w: Int; var h: Int
        if (bmp.width <= bmp.height) { w = side; h = (bmp.height * side.toFloat() / bmp.width).toInt() }
        else { h = side; w = (bmp.width * side.toFloat() / bmp.height).toInt() }
        w = w and 1.inv(); h = h and 1.inv()
        if (w < 16 || h < 16) return
        val small = Bitmap.createScaledBitmap(bmp, w, h, true)
        val rgba = java.nio.ByteBuffer.allocateDirect(w * h * 4)
        small.copyPixelsToBuffer(rgba); rgba.rewind()
        val i420 = org.webrtc.JavaI420Buffer.allocate(w, h)
        org.webrtc.YuvHelper.ABGRToI420(rgba, w * 4, i420.dataY, i420.strideY, i420.dataU, i420.strideU, i420.dataV, i420.strideV, w, h)
        val frame = VideoFrame(i420, 0, System.nanoTime())
        src.capturerObserver.onFrameCaptured(frame)
        frame.release()
        if (small != bmp) small.recycle()
    }
    var onGuestMessage: ((Remote?, String) -> Unit)? = null
    private val messageListeners = ConcurrentHashMap<String, ListenerRegistration>()

    /** Pesan dari tamu di ruang tunggu (atau saat tampil). Disaring kata kasar sebelum ditampilkan. */
    private fun listenMessages(peerId: String) {
        val col = peersCol()?.document(peerId)?.collection("messages") ?: return
        val startAt = System.currentTimeMillis() - 5_000
        messageListeners[peerId] = col.addSnapshotListener { snap, _ ->
            snap?.documentChanges?.filter { it.type == DocumentChange.Type.ADDED }?.forEach { ch ->
                val d = ch.document
                if (d.getString("from") != "guest") return@forEach
                if ((d.getLong("at") ?: 0L) < startAt) return@forEach
                val raw = d.getString("text").orEmpty().take(300)
                val s = com.natan.streambynatan.core.Graph.settings.current
                val text = com.natan.streambynatan.features.TextTools.censor(raw, s.profanity).first
                val r = remotes[peerId]
                LiveBus.guestMessage(peerId, r?.name ?: "Tamu", text)
                LiveBus.feed("✉️ ${r?.name ?: "Tamu"}: $text")
                main.post { onGuestMessage?.invoke(r, text) }
            }
        }
    }

    /** Balasan host / moderator untuk tamu. */
    fun reply(peerId: String, text: String, from: String = "host") {
        if (text.isBlank()) return
        peersCol()?.document(peerId)?.collection("messages")?.add(mapOf(
            "from" to from, "name" to (com.natan.streambynatan.core.Graph.firebase.displayName ?: "Host").take(40),
            "text" to text.take(300), "at" to System.currentTimeMillis(),
        ))
        LiveBus.guestMessage(peerId, "Kamu → ${remotes[peerId]?.name ?: "tamu"}", text)
    }

    /** Status ruang untuk moderator (antrean pertanyaan, penonton terakhir). */
    fun publishRoomState(data: Map<String, Any?>) {
        if (!started || roomId.isBlank()) return
        db?.collection("rooms")?.document(roomId)?.update(data)
    }

    private fun publish() {
        _waiting.value = remotes.values.filter { it.status == "waiting" && it.mode == "guest" }.sortedBy { it.joinedAt }
        _stage.value = remotes.values.filter { it.status != "waiting" && it.mode == "guest" }.sortedBy { it.joinedAt }
        onRemotesChanged?.invoke()
    }

    /** Memasukkan satu atau beberapa tamu dari ruang tunggu (urutan antrean tetap dihormati). */
    fun admit(ids: List<String>) {
        ids.mapNotNull { remotes[it] }.sortedBy { it.joinedAt }.forEach { r ->
            r.status = "admitted"
            peersCol()?.document(r.id)?.update("status", "admitted")
        }
        publish()
    }

    fun admitNext(count: Int = 1) = admit(_waiting.value.take(count).map { it.id })

    /** Masukkan tamu ke BELAKANG PANGGUNG: tersambung & bisa mendengar host, tapi belum tampil di siaran. */
    fun admitBackstage(ids: List<String>) {
        ids.mapNotNull { remotes[it] }.forEach { r -> r.backstage = true; peersCol()?.document(r.id)?.update("stage", "back") }
        admit(ids)
    }

    /** Pindahkan tamu ke belakang panggung (true) atau naikkan ke panggung (false). */
    fun setBackstage(id: String, back: Boolean) {
        val r = remotes[id] ?: return
        r.backstage = back
        runCatching { r.audio?.setVolume(if (back) 0.0 else r.volume) }
        peersCol()?.document(id)?.update("stage", if (back) "back" else "on")
        LiveBus.announce(if (back) "${r.name} di belakang panggung" else "${r.name} naik ke panggung")
        publish()
    }

    /** Menaikkan tamu pertama yang menunggu di belakang panggung. */
    fun bringNextOnStage(): String? {
        val r = remotes.values.filter { it.backstage && it.mode == "guest" && it.status == "onstage" }.minByOrNull { it.joinedAt } ?: return null
        setBackstage(r.id, false)
        return r.name
    }

    /** Membisukan mikrofon tamu. Tamu tetap bisa menyalakannya lagi sendiri. */
    fun muteGuest(id: String) {
        peersCol()?.document(id)?.update(mapOf("hostMuteAt" to System.currentTimeMillis(), "micOn" to false))
        remotes[id]?.micOn = false
        LiveBus.announce("Mikrofon ${remotes[id]?.name ?: "tamu"} dibisukan")
        publish()
    }

    /** Host menyalakan lagi mikrofon tamu (mematikan: lihat muteGuest). */
    fun unmuteGuest(id: String) {
        peersCol()?.document(id)?.update("hostCmd", mapOf("mic" to true, "at" to System.currentTimeMillis()))
        remotes[id]?.micOn = true
        LiveBus.announce("Mikrofon ${remotes[id]?.name ?: "tamu"} dinyalakan")
        publish()
    }

    /** Host menyalakan / mematikan kamera tamu. */
    fun setGuestCam(id: String, on: Boolean) {
        peersCol()?.document(id)?.update("hostCmd", mapOf("cam" to on, "at" to System.currentTimeMillis()))
        remotes[id]?.camOn = on
        LiveBus.announce("Kamera ${remotes[id]?.name ?: "tamu"} ${if (on) "dinyalakan" else "dimatikan"}")
        publish()
    }

    /** Menjadikan tamu moderator, atau mencabutnya. Hanya bisa untuk tamu yang masuk dengan akun aplikasi. */
    fun setModerator(id: String, on: Boolean) {
        val r = remotes[id] ?: return
        if (r.uid.isBlank()) { LiveBus.announce("${r.name} masuk tanpa akun aplikasi, jadi belum bisa dijadikan moderator"); return }
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            val social = com.natan.streambynatan.core.Graph.social
            if (on) { if (!social.addModeratorByUid(r.uid, r.name)) { LiveBus.announce("Gagal menjadikan ${r.name} moderator"); return@launch } }
            else social.removeModerator(r.uid)
            moderatorUids = if (on) moderatorUids + r.uid else moderatorUids - r.uid
            r.isModerator = on
            peersCol()?.document(id)?.update(mapOf("mod" to on, "hostUid" to (com.natan.streambynatan.core.Graph.firebase.uid ?: "")))
            LiveBus.announce(if (on) "${r.name} sekarang moderator" else "${r.name} bukan moderator lagi")
            publish()
        }
    }

    /** Mengeluarkan tamu dari siaran (atau dari ruang tunggu). */
    fun kick(id: String) {
        val name = remotes[id]?.name ?: "Tamu"
        peersCol()?.document(id)?.update("status", "kicked")
        drop(id)
        LiveBus.announce("$name dikeluarkan")
    }

    // ------------------------------------------------------------ suara siaran → ruang tunggu
    private val hostMix = PcmQueue(96000)
    @Volatile private var hostMixAt = 0L
    private var mixPos = 0.0

    /** Dipanggil dari utas audio siaran (44,1 kHz stereo). Disimpan sebagai mono 48 kHz. */
    fun feedHostMix(s: ShortArray, n: Int) {
        if (sfuPub?.session == null) return
        val frames = n / 2
        val out = ShortArray((frames * 48000L / 44100L).toInt() + 2)
        var o = 0
        var pos = mixPos
        while (true) {
            val i = pos.toInt()
            if (i + 1 >= frames) break
            val frac = (pos - i).toFloat()
            val a = (s[i * 2] + s[i * 2 + 1]) / 2f
            val b = (s[(i + 1) * 2] + s[(i + 1) * 2 + 1]) / 2f
            if (o < out.size) out[o++] = (a + (b - a) * frac).toInt().coerceIn(-32768, 32767).toShort()
            pos += 44100.0 / 48000.0
        }
        mixPos = pos - frames
        hostMix.push(out, o)
        hostMixAt = System.currentTimeMillis()
    }

    private fun replaceWithHostMix(channels: Int, rate: Int, buf: java.nio.ByteBuffer) {
        // hanya saat siaran ruang tunggu menyala dan belum ada tamu yang tampil (supaya suara tamu tidak balik ke tamu)
        if (sfuPub?.session == null) return
        if (remotes.values.any { it.status == "onstage" || it.status == "admitted" }) return
        if (System.currentTimeMillis() - hostMixAt > 1500) return
        val ch = channels.coerceAtLeast(1)
        val frames = buf.remaining() / 2 / ch
        if (frames <= 0) return
        val need = (frames.toLong() * 48000L / rate.coerceAtLeast(8000)).toInt().coerceAtLeast(1)
        val src = ShortArray(need)
        hostMix.read(src, need)
        val bb = buf.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val start = buf.position()
        for (i in 0 until frames) {
            val v = src[(i.toLong() * need / frames).toInt().coerceIn(0, need - 1)]
            for (c in 0 until ch) bb.putShort(start + (i * ch + c) * 2, v)
        }
    }

    private fun init() {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions())
        val e = EglBase.create(); egl = e
        // Suara tamu diputar sebagai "media" supaya ikut tertangkap audio internal dan tersiar.
        val adm = JavaAudioDeviceModule.builder(context)
            .setAudioSource(MediaRecorder.AudioSource.MIC)
            // Mikrofon sudah dipakai mesin siaran, jadi mikrofon WebRTC bisa sunyi. Untuk ruang tunggu,
            // isinya diganti dengan suara siaran yang sama persis dengan yang didengar penonton TikTok/YouTube.
            .setAudioRecordDataCallback { _, channels, rate, buf -> replaceWithHostMix(channels, rate, buf) }
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .createAudioDeviceModule()
        factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(adm)
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(e.eglBaseContext))
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(e.eglBaseContext, true, true))
            .createPeerConnectionFactory()
        val f = factory!!
        localAudio = f.createAudioTrack("host-audio", f.createAudioSource(MediaConstraints()))
    }

    private fun iceServers(): List<PeerConnection.IceServer> {
        val list = mutableListOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
        )
        list += com.natan.streambynatan.core.NataraApi.turnServers
        if (cfg.turnUrl.isNotBlank()) list += PeerConnection.IceServer.builder(cfg.turnUrl).setUsername(cfg.turnUser).setPassword(cfg.turnPass).createIceServer()
        return list
    }

    private fun accept(peerId: String, offerSdp: String) {
        val f = factory ?: return
        val peerDoc = peersCol()?.document(peerId) ?: return
        val remote = remotes[peerId] ?: return
        val rtc = PeerConnection.RTCConfiguration(iceServers()).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN }
        val pc = f.createPeerConnection(rtc, object : PeerConnection.Observer {
            override fun onIceCandidate(c: IceCandidate) {
                peerDoc.collection("hostCandidates").add(mapOf("candidate" to c.sdp, "sdpMid" to c.sdpMid, "sdpMLineIndex" to c.sdpMLineIndex))
            }
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {
                (receiver.track() as? VideoTrack)?.addSink(FrameGrabber(remote))
                (receiver.track() as? AudioTrack)?.let { at ->
                    remote.audio = at; if (remote.backstage) runCatching { at.setVolume(0.0) }
                    // suara tamu juga masuk ke siaran (TikTok / YouTube), kecuali di belakang panggung atau mikrofon mati
                    runCatching {
                        at.addSink(object : org.webrtc.AudioTrackSink {
                            override fun onData(audioData: java.nio.ByteBuffer, bitsPerSample: Int, sampleRate: Int, numberOfChannels: Int, numberOfFrames: Int, absoluteCaptureTimestampMs: Long) {
                                if (bitsPerSample != 16 || remote.mode != "guest" || remote.backstage || !remote.micOn || remote.status != "onstage") return
                                com.natan.streambynatan.core.Graph.mixer.feedGuest(peerId, audioData, sampleRate, numberOfChannels, numberOfFrames, remote.volume.toFloat().coerceIn(0.6f, 2.8f))
                            }
                        })
                    }
                }
            }
            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                LiveBus.feed("${remote.name}: ${newState.name.lowercase()}")
                when (newState) {
                    PeerConnection.PeerConnectionState.CONNECTED -> {
                        remote.status = "onstage"
                        // diumumkan TTS aplikasi & pembaca layar
                        if (remote.mode == "guest") main.post { onGuestConnected?.invoke(remote.name) }
                        // moderator tidak dihitung tamu, jadi tidak dibuatkan potongan rekaman
                        if (remote.mode == "guest" && !remote.isModerator && com.natan.streambynatan.core.Graph.settings.current.features.guestClips)
                            com.natan.streambynatan.core.Graph.recordings.beginGuest(remote.id, remote.name)
                        main.post { publish() }
                    }
                    // Sambungan putus (misalnya jaringan berpindah atau HP sibuk saat berbagi layar): jangan langsung
                    // mengeluarkan tamu. Tunggu tamu menyambung ulang sendiri (tawaran baru), baru menyerah.
                    PeerConnection.PeerConnectionState.FAILED -> main.post {
                        if (remotes[peerId] == null) return@post
                        com.natan.streambynatan.core.Graph.recordings.endGuest(peerId)
                        peers.remove(peerId)?.let { runCatching { it.close() } }
                        remote.status = "admitted"
                        publish()
                        LiveBus.announce("Sambungan ${remote.name} terputus, menunggu menyambung ulang")
                        peerDoc.get().addOnSuccessListener { d ->
                            val offer = d.get("offer") as? Map<*, *>
                            if (offer != null && d.get("answer") == null && !peers.containsKey(peerId)) accept(peerId, offer["sdp"] as? String ?: return@addOnSuccessListener)
                        }
                        main.postDelayed({ if (remotes[peerId] != null && !peers.containsKey(peerId)) drop(peerId) }, 30_000)
                    }
                    else -> Unit
                }
            }
            override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(p0: PeerConnection.IceConnectionState?) {}
            override fun onIceConnectionReceivingChange(p0: Boolean) {}
            override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
            override fun onAddStream(p0: MediaStream?) {}
            override fun onRemoveStream(p0: MediaStream?) {}
            override fun onDataChannel(dc: DataChannel?) {
                // tingkat suara mikrofon tamu / HP kamera (angka saja, untuk sutradara AI)
                dc?.registerObserver(object : DataChannel.Observer {
                    override fun onBufferedAmountChange(p0: Long) {}
                    override fun onStateChange() {}
                    override fun onMessage(buffer: DataChannel.Buffer) {
                        val bytes = ByteArray(buffer.data.remaining()); buffer.data.get(bytes)
                        String(bytes).toFloatOrNull()?.let { lv ->
                            remote.dcLevel = lv
                            if (remote.mode == "camera" && lv > 0.06f) remote.lastSpokeAt = System.currentTimeMillis()
                        }
                    }
                })
            }
            override fun onRenegotiationNeeded() {}
        }) ?: return
        peers[peerId] = pc
        if (remote.mode == "guest") localAudio?.let { pc.addTrack(it, listOf("host")) }
        pc.setRemoteDescription(object : SimpleSdp() {
            override fun onSetSuccess() {
                // tamu lewat aplikasi bisa menerima gambar acara (untuk siaran ke channel tamu sendiri)
                if (remote.mode == "guest" && remote.via == "app") runCatching {
                    val t = pc.transceivers.firstOrNull { it.mediaType == org.webrtc.MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO }
                    val track = programTrack()
                    if (t != null && track != null) {
                        t.setDirection(org.webrtc.RtpTransceiver.RtpTransceiverDirection.SEND_RECV)
                        t.sender.setTrack(track, false)
                    }
                }
                pc.createAnswer(object : SimpleSdp() {
                    override fun onCreateSuccess(sdp: SessionDescription) {
                        pc.setLocalDescription(SimpleSdp(), sdp)
                        peerDoc.update("answer", mapOf("type" to "answer", "sdp" to sdp.description))
                    }
                }, MediaConstraints())
            }
        }, SessionDescription(SessionDescription.Type.OFFER, offerSdp))
        registrations += peerDoc.collection("guestCandidates").addSnapshotListener { snap, _ ->
            snap?.documentChanges?.filter { it.type == DocumentChange.Type.ADDED }?.forEach { ch ->
                val d = ch.document
                pc.addIceCandidate(IceCandidate(d.getString("sdpMid"), (d.getLong("sdpMLineIndex") ?: 0L).toInt(), d.getString("candidate") ?: return@forEach))
            }
        }
        LiveBus.announce("${remote.name} naik sebagai ${if (remote.mode == "camera") "kamera tambahan" else "tamu"}")
    }

    /** Membaca tingkat suara tiap tamu (untuk tahu siapa yang sedang berbicara). */
    private val statsTick = object : Runnable {
        override fun run() {
            if (!started) return
            for ((id, pc) in peers) {
                val r = remotes[id] ?: continue
                runCatching {
                    pc.getStats { report ->
                        var lvl = 0.0
                        for (st in report.statsMap.values) {
                            if (st.type == "inbound-rtp" && st.members["kind"] == "audio") {
                                lvl = maxOf(lvl, (st.members["audioLevel"] as? Number)?.toDouble() ?: 0.0)
                            }
                        }
                        r.level = lvl.toFloat()
                        if (r.mode == "guest" && lvl > 0.04 && r.micOn) r.lastSpokeAt = System.currentTimeMillis()
                        // menyamakan keras suara tamu: yang pelan dikeraskan, yang keras dipelankan (pelan-pelan)
                        if (r.mode == "guest" && !r.backstage && lvl > 0.04 && com.natan.streambynatan.core.Graph.settings.current.features.guestLeveling) {
                            r.speechAvg = r.speechAvg * 0.97f + lvl.toFloat() * 0.03f
                            val want = (0.16 / r.speechAvg.coerceAtLeast(0.02f)).coerceIn(0.6, 2.8)
                            r.volume += (want - r.volume) * 0.1
                            runCatching { r.audio?.setVolume(r.volume) }
                        }
                    }
                }
            }
            main.postDelayed(this, 300)
        }
    }

    fun drop(peerId: String, notify: Boolean = true) {
        com.natan.streambynatan.core.Graph.recordings.endGuest(peerId)
        com.natan.streambynatan.core.Graph.mixer.removeGuest(peerId)
        messageListeners.remove(peerId)?.remove()
        peers.remove(peerId)?.let { runCatching { it.close() } }
        remotes.remove(peerId)
        if (notify) publish() else main.post { publish() }
    }

    fun stop() {
        started = false
        main.removeCallbacks(programTick)
        main.removeCallbacks(sfuTick)
        runCatching { stopSfu() }
        sfuPub = null
        liveRoom?.clear()
        liveRoom?.close()
        liveRoom = null
        registrations.forEach { it.remove() }
        registrations.clear()
        peers.keys.toList().forEach { drop(it) }
        remotes.clear()
        publish()
        messageListeners.values.forEach { it.remove() }
        messageListeners.clear()
        if (roomId.isNotBlank()) {
            val room = db?.collection("rooms")?.document(roomId)
            room?.update("open", false)
            // live selesai: tamu yang masih antre / tampil diberi tahu, supaya antrean bersih untuk live berikutnya
            room?.collection("peers")?.whereIn("status", listOf("waiting", "admitted"))?.get()
                ?.addOnSuccessListener { snap -> snap.documents.forEach { it.reference.update("status", "ended") } }
        }
        com.natan.streambynatan.core.Graph.social.publishRoom("")
    }

    /** Mengambil gambar dari video tamu (sekitar 12 fps) untuk ditempel ke siaran. */
    private inner class FrameGrabber(private val remote: Remote) : VideoSink {
        private var last = 0L
        override fun onFrame(frame: VideoFrame) {
            val now = System.currentTimeMillis()
            if (now - last < 80) return
            last = now
            runCatching {
                val i420 = frame.buffer.toI420() ?: return
                try {
                    val step = if (i420.width > 960) 2 else 1
                    val w = i420.width / step; val h = i420.height / step
                    val px = IntArray(w * h)
                    val y = i420.dataY; val u = i420.dataU; val v = i420.dataV
                    for (row in 0 until h) {
                        val sy = row * step
                        for (col in 0 until w) {
                            val sx = col * step
                            val yy = (y.get(sy * i420.strideY + sx).toInt() and 0xFF) - 16
                            val uu = (u.get((sy / 2) * i420.strideU + sx / 2).toInt() and 0xFF) - 128
                            val vv = (v.get((sy / 2) * i420.strideV + sx / 2).toInt() and 0xFF) - 128
                            val c = 1.164f * yy
                            val r = (c + 1.596f * vv).toInt().coerceIn(0, 255)
                            val g = (c - 0.392f * uu - 0.813f * vv).toInt().coerceIn(0, 255)
                            val b = (c + 2.017f * uu).toInt().coerceIn(0, 255)
                            px[row * w + col] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                        }
                    }
                    var bmp = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
                    if (frame.rotation != 0) {
                        bmp = Bitmap.createBitmap(bmp, 0, 0, w, h, Matrix().apply { postRotate(frame.rotation.toFloat()) }, true)
                    }
                    // filter pilihan tamu diterapkan di sini, jadi berlaku di semua tata letak siaran
                    com.natan.streambynatan.features.Filters.colorFilter(remote.filter)?.let { cf ->
                        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
                        android.graphics.Canvas(out).drawBitmap(bmp, 0f, 0f, android.graphics.Paint().apply { colorFilter = cf })
                        bmp = out
                    }
                    remote.frame = bmp
                    onFrame?.invoke(remote)
                } finally { i420.release() }
            }
        }
    }

    open class SimpleSdp : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) { LiveBus.feed("WebRTC: $error") }
        override fun onSetFailure(error: String?) { LiveBus.feed("WebRTC: $error") }
    }
}
