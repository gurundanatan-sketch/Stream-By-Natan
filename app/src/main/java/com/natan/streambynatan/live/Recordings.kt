package com.natan.streambynatan.live

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.natan.streambynatan.data.LocalStore
import com.natan.streambynatan.data.Moment
import com.natan.streambynatan.data.RecordingEntry
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Rekaman live di dalam aplikasi + penanda momen.
 * Setiap pertanyaan yang dijawab (dari dibacakan sampai tombol "Pertanyaan berikutnya"),
 * dan setiap poin khotbah, otomatis menjadi satu video pendek dengan judul sesuai pertanyaan/poin.
 * Tidak dibatasi durasi.
 */
class RecordingManager(private val context: Context, private val store: LocalStore) {
    var currentFile: File? = null
        private set
    private var recordStart = 0L
    private val moments = ArrayList<Moment>()
    private var openMoment: Pair<String, Long>? = null
    private var openKind = "question"
    var sessionId = ""
        private set

    /**
     * Rekaman dibuat per bagian (beberapa menit sekali) di folder parts_<sesi>.
     * Kalau HP mematikan aplikasi di tengah live, bagian yang sudah selesai tetap utuh
     * dan digabung lagi saat aplikasi dibuka. Paling banyak hanya bagian terakhir yang hilang.
     */
    private var partsDir: File? = null
    private var partIndex = 0

    /** Mulai sesi rekaman baru; mengembalikan file bagian pertama. */
    fun newFile(): File {
        sessionId = UUID.randomUUID().toString().take(8)
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date())
        currentFile = File(store.recordingsDir, "live_${stamp}_$sessionId.mp4")
        partsDir = File(store.recordingsDir, "parts_${stamp}_$sessionId").apply { mkdirs() }
        partIndex = 0
        recordStart = 0L
        moments.clear(); openMoment = null
        return nextPart()
    }

    /** File untuk bagian rekaman berikutnya. */
    fun nextPart(): File {
        partIndex++
        return File(partsDir ?: store.recordingsDir, String.format(Locale.US, "%03d.mp4", partIndex))
    }

    /** Hanya bagian pertama yang menjadi titik nol (penanda momen tetap pas walau rekaman dibagi). */
    fun onRecordStarted() { if (recordStart == 0L) recordStart = System.currentTimeMillis() }

    /** Gabungkan bagian-bagian di [dir] menjadi [out]. true kalau [out] siap diputar. */
    private fun joinParts(dir: File, out: File): Boolean {
        val parts = dir.listFiles { f -> f.isFile && f.name.endsWith(".mp4") }.orEmpty()
            .sortedBy { it.name }.filter { it.length() > 10_000 && durationOf(it) > 0 }
        if (parts.isEmpty()) return false
        val ok = if (parts.size == 1) parts[0].renameTo(out) || runCatching { parts[0].copyTo(out, true); true }.getOrDefault(false)
            else FFmpeg.concat(parts, out, File(dir, "daftar.txt"))
        if (ok && durationOf(out) > 0) { dir.deleteRecursively(); return true }
        out.delete()
        return false
    }

    private fun now() = System.currentTimeMillis() - recordStart

    /** Mulai momen baru (pertanyaan dibacakan / poin dimulai). Momen sebelumnya ditutup. */
    fun beginMoment(title: String, kind: String) {
        if (recordStart == 0L) return
        endMoment()
        openMoment = title to now()
        openKind = kind
    }

    fun endMoment() {
        val (title, start) = openMoment ?: return
        val end = now()
        if (end - start > 1500) moments += Moment(title, start, end, openKind)
        openMoment = null
    }

    fun momentsCount() = moments.size

    /** Klip sorotan: dari [beforeMs] sebelum sekarang sampai [afterMs] sesudahnya (momen ramai, tawa, hadiah besar). */
    @Synchronized fun markHighlight(title: String, beforeMs: Long = 30_000, afterMs: Long = 15_000) {
        if (recordStart == 0L) return
        val t = now()
        val start = (t - beforeMs).coerceAtLeast(0)
        // jangan tumpang tindih dengan sorotan sebelumnya
        val last = moments.lastOrNull { it.kind == "highlight" }
        if (last != null && start < last.endMs) return
        moments += Moment("Sorotan - $title", start, t + afterMs, "highlight")
    }

    /** Detik rekaman saat ini (untuk bab YouTube), -1 kalau tidak merekam. */
    fun recordingMs(): Long = if (recordStart == 0L) -1 else now()

    /** Potongan per tamu: dari tamu naik ke siaran sampai tamu itu keluar (bisa bersamaan dengan momen pertanyaan). */
    private val guestOpen = HashMap<String, Pair<String, Long>>()

    @Synchronized fun beginGuest(id: String, name: String) {
        if (recordStart == 0L || guestOpen.containsKey(id)) return
        if (!com.natan.streambynatan.core.Graph.settings.current.features.guestClips) return
        guestOpen[id] = "Tamu $name" to now()
    }

    @Synchronized fun endGuest(id: String) {
        val (title, start) = guestOpen.remove(id) ?: return
        val end = now()
        if (end - start > 3000) moments += Moment(title, start, end, "guest")
    }

    /** Dipanggil setelah live selesai: simpan rekaman utama, lalu potong otomatis. */
    fun finish(clipsEnabled: Boolean, onProgress: (String) -> Unit): Int {
        endMoment()
        synchronized(this) { guestOpen.keys.toList().forEach { endGuest(it) } }
        val f = currentFile ?: return 0
        recordStart = 0L
        partsDir?.let { dir ->
            onProgress("Menggabungkan rekaman…")
            if (dir.exists() && !joinParts(dir, f)) {
                // penggabungan gagal: setiap bagian tetap disimpan sendiri-sendiri
                val parts = dir.listFiles { x -> x.isFile && x.name.endsWith(".mp4") }.orEmpty().sortedBy { it.name }
                    .filter { durationOf(it) > 0 }
                store.addRecordings(parts.mapIndexed { i, p ->
                    RecordingEntry(UUID.randomUUID().toString(), "Live bagian ${i + 1}", p.absolutePath, System.currentTimeMillis(), durationOf(p))
                })
                partsDir = null
                return 0
            }
            partsDir = null
        }
        if (!f.exists() || f.length() < 10_000) return 0
        val parent = RecordingEntry(sessionId, "Live " + SimpleDateFormat("d MMM yyyy HH:mm", Locale("id")).format(Date(f.lastModified())),
            f.absolutePath, System.currentTimeMillis(), durationOf(f))
        // rekaman utama langsung disimpan dulu, supaya tetap ada walau pemotongan klip gagal / aplikasi ditutup
        store.addRecordings(listOf(parent))
        val clips = ArrayList<RecordingEntry>()
        // review komentar selalu dipotong (satu komentar = satu klip); momen lain mengikuti pengaturan
        val toClip = if (clipsEnabled) moments.toList() else moments.filter { it.kind == "review" }
        if (toClip.isNotEmpty()) {
            val dir = File(f.parentFile, "clips_$sessionId").apply { mkdirs() }
            toClip.forEachIndexed { i, m ->
                runCatching {
                    val name = safeTitle(m.title).ifBlank { "Momen ${i + 1}" }
                    val out = File(dir, "${i + 1}. $name.mp4")
                    onProgress("Memotong ${i + 1} dari ${toClip.size}: $name")
                    // FFmpeg dulu; kalau gagal, cadangan MediaMuxer bawaan Android
                    if (FFmpeg.clip(f, out, m.startMs, m.endMs) || Clipper.clip(f, out, m.startMs, m.endMs)) {
                        val e = RecordingEntry(UUID.randomUUID().toString(), name, out.absolutePath, System.currentTimeMillis(), m.endMs - m.startMs, sessionId, "clip")
                        clips += e
                        store.addRecordings(listOf(e))
                    }
                }
            }
        }
        return clips.size
    }

    /**
     * Memulihkan rekaman live yang filenya ada tapi tidak tercatat di tab Rekaman
     * (misalnya aplikasi tertutup saat live diakhiri). Dipanggil saat aplikasi dibuka.
     */
    fun recoverOrphans(): Int = runCatching {
        // rekaman per bagian yang belum digabung (aplikasi dimatikan HP saat live) digabung dulu
        store.recordingsDir.listFiles { f -> f.isDirectory && f.name.startsWith("parts_") }.orEmpty()
            .filter { it.absolutePath != partsDir?.absolutePath }
            .forEach { dir -> runCatching {
                val out = File(store.recordingsDir, "live_" + dir.name.removePrefix("parts_") + ".mp4")
                val last = dir.listFiles().orEmpty().maxOfOrNull { it.lastModified() } ?: 0L
                if (joinParts(dir, out)) { if (last > 0) out.setLastModified(last) }
                else if (dir.listFiles().orEmpty().none { it.length() > 10_000 }) dir.deleteRecursively()
            } }
        val known = store.recordings().map { it.path }.toHashSet()
        val cur = currentFile?.absolutePath
        val found = store.recordingsDir.listFiles { f -> f.isFile && f.name.startsWith("live_") && f.name.endsWith(".mp4") }.orEmpty()
            .filter { it.absolutePath !in known && it.absolutePath != cur && it.length() > 100_000 && System.currentTimeMillis() - it.lastModified() > 60_000 }
        val entries = found.mapNotNull { f ->
            val d = durationOf(f)
            if (d <= 0) return@mapNotNull null
            val sid = f.nameWithoutExtension.substringAfterLast('_')
            RecordingEntry(sid.ifBlank { UUID.randomUUID().toString().take(8) },
                "Live " + SimpleDateFormat("d MMM yyyy HH:mm", Locale("id")).format(Date(f.lastModified())) + " (dipulihkan)",
                f.absolutePath, f.lastModified(), d)
        }
        if (entries.isNotEmpty()) store.addRecordings(entries)
        brokenFiles = found.size - entries.size
        entries.size
    }.getOrDefault(0)

    /** Jumlah file rekaman yang tidak bisa dipulihkan (aplikasi tertutup mendadak saat merekam). */
    @Volatile var brokenFiles = 0; private set

    fun addTranscript(text: String) {
        if (text.isBlank()) return
        val f = File(store.recordingsDir, "transkrip_$sessionId.txt")
        f.writeText(text)
        store.addRecordings(listOf(RecordingEntry(UUID.randomUUID().toString(), "Transkrip live", f.absolutePath, System.currentTimeMillis(), 0, sessionId, "transcript")))
    }

    private fun durationOf(f: File): Long = runCatching {
        val ex = MediaExtractor(); ex.setDataSource(f.absolutePath)
        var d = 0L
        for (i in 0 until ex.trackCount) d = maxOf(d, ex.getTrackFormat(i).getLong(MediaFormat.KEY_DURATION) / 1000)
        ex.release(); d
    }.getOrDefault(0L)

    companion object {
        fun safeTitle(t: String) = t.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), " ").replace(Regex("\\s+"), " ").trim().take(80)

        /** Menyalin file ke folder Download (atau Movies) supaya bisa dibagikan. */
        fun exportToDownloads(context: Context, file: File): Boolean = runCatching {
            val mime = if (file.extension == "txt") "text/plain" else "video/mp4"
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Natara Studio Live")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
                context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Natara Studio Live").apply { mkdirs() }
                file.copyTo(File(dir, file.name), overwrite = true)
            }
            true
        }.getOrDefault(false)
    }
}

/** Cadangan pemotong video (MediaMuxer) kalau FFmpeg gagal. */
object Clipper {
    fun clip(src: File, dst: File, startMs: Long, endMs: Long): Boolean = runCatching {
        val ex = MediaExtractor(); ex.setDataSource(src.absolutePath)
        val muxer = MediaMuxer(dst.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val map = HashMap<Int, Int>()
        var maxSize = 1 shl 20
        var videoTrack = -1
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                ex.selectTrack(i)
                map[i] = muxer.addTrack(f)
                if (mime.startsWith("video/")) videoTrack = i
                if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) maxSize = maxOf(maxSize, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            }
        }
        muxer.start()
        val buf = ByteBuffer.allocate(maxSize)
        val info = MediaCodec.BufferInfo()
        ex.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        var firstTs = -1L
        while (true) {
            info.size = ex.readSampleData(buf, 0)
            if (info.size < 0) break
            val t = ex.sampleTime
            if (t > endMs * 1000) break
            val track = ex.sampleTrackIndex
            if (firstTs < 0) firstTs = t
            info.presentationTimeUs = (t - firstTs).coerceAtLeast(0)
            info.offset = 0
            info.flags = if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            map[track]?.let { muxer.writeSampleData(it, buf, info) }
            ex.advance()
        }
        muxer.stop(); muxer.release(); ex.release()
        videoTrack >= 0 && dst.length() > 1000
    }.getOrElse { dst.delete(); false }
}
