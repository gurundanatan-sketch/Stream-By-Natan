package com.natan.streambynatan.core

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import com.natan.streambynatan.BuildConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Mencari tahu kenapa aplikasi tertutup sebelumnya (dari catatan Android sendiri).
 * Berguna kalau live tiba-tiba mati: apakah karena error, karena memori HP penuh,
 * karena dimatikan penghemat baterai, atau karena aplikasi diusap dari daftar aplikasi terbaru.
 * Hasilnya diumumkan di aplikasi dan disimpan di Download/NataraStudio-penyebab-tertutup.txt.
 */
object ExitReasons {
    private const val PREFS = "exit_reasons"

    /** Dipanggil saat live mulai / selesai, supaya tahu apakah aplikasi tertutup di tengah live. */
    fun markLive(context: Context, live: Boolean) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (live) { p.edit().putLong("live_since", System.currentTimeMillis()).apply(); LiveLog.start(context) }
        else { p.edit().remove("live_since").apply(); LiveLog.stop() }
    }

    private fun reasonText(r: Int): String = when (r) {
        ApplicationExitInfo.REASON_CRASH -> "aplikasi error (crash)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "error di bagian mesin video/suara (crash native)"
        ApplicationExitInfo.REASON_ANR -> "aplikasi macet terlalu lama (tidak merespons)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "memori HP penuh, Android menutup aplikasi"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Android menilai aplikasi memakai terlalu banyak daya/prosesor"
        ApplicationExitInfo.REASON_SIGNALED -> "dimatikan oleh sistem HP (biasanya penghemat baterai atau pembersih memori)"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "dihentikan paksa (Paksa berhenti, atau diusap dari daftar aplikasi terbaru)"
        ApplicationExitInfo.REASON_USER_STOPPED -> "dihentikan oleh pengguna"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "izin aplikasi diubah"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "layanan yang dibutuhkan aplikasi berhenti"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "gagal memulai"
        ApplicationExitInfo.REASON_EXIT_SELF -> "aplikasi menutup dirinya sendiri"
        ApplicationExitInfo.REASON_OTHER -> "ditutup sistem HP (alasan lain)"
        14 -> "dibekukan sistem HP"
        15, 16 -> "aplikasi diperbarui"
        else -> "tidak diketahui ($r)"
    }

    /**
     * Memeriksa penutupan yang belum pernah dilaporkan.
     * @return kalimat singkat untuk diumumkan, atau null kalau tidak ada yang perlu dilaporkan.
     */
    fun check(context: Context): String? = runCatching {
        if (Build.VERSION.SDK_INT < 30) return null
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val liveSince = p.getLong("live_since", 0L)
        val seen = p.getLong("seen2", System.currentTimeMillis() - 72 * 3600_000L)
        val am = context.getSystemService(ActivityManager::class.java) ?: return null
        val list = am.getHistoricalProcessExitReasons(context.packageName, 0, 20)
            .filter { it.timestamp > seen && it.processName == context.packageName }
            .sortedBy { it.timestamp }
        p.edit().putLong("seen2", System.currentTimeMillis()).remove("live_since").apply()
        // penutupan biasa tidak perlu dilaporkan
        val bad = list.filter { it.reason !in setOf(ApplicationExitInfo.REASON_EXIT_SELF, 15, 16) }
        if (bad.isEmpty()) return null
        val fmt = SimpleDateFormat("d MMM yyyy HH:mm:ss", Locale("id"))
        val text = buildString {
            appendLine("NATARA STUDIO LIVE - PENYEBAB APLIKASI TERTUTUP")
            appendLine("Versi: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}")
            if (liveSince > 0) appendLine("Sedang live sejak: ${fmt.format(Date(liveSince))}")
            bad.forEach { e ->
                appendLine()
                appendLine("Waktu     : ${fmt.format(Date(e.timestamp))}")
                appendLine("Penyebab  : ${reasonText(e.reason)} [kode ${e.reason}, status ${e.status}]")
                appendLine("Keterangan: ${e.description ?: "-"}")
                appendLine("Saat itu  : importance ${e.importance}, memori ${e.pss / 1024} MB (pss), ${e.rss / 1024} MB (rss)")
                if (e.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) runCatching {
                    e.traceInputStream?.use { s -> appendLine(Tombstone.describe(s.readBytes())) }
                }
                if (e.reason == ApplicationExitInfo.REASON_ANR) runCatching {
                    e.traceInputStream?.use { s ->
                        val t = String(s.readBytes())
                        appendLine("Jejak (awal):")
                        appendLine(t.take(12_000))
                    }
                }
            }
        }
        val withLog = if (liveSince > 0) {
            val log = LiveLog.tail(context)
            if (log.isNotBlank()) text + "\nLog aplikasi terakhir sebelum tertutup:\n" + log + "\n" else text
        } else text
        runCatching { java.io.File(context.filesDir, "penyebab_tertutup.txt").writeText(withLog) }
        saveToDownloads(context, withLog)
        val last = bad.last()
        val during = liveSince > 0 && last.timestamp >= liveSince
        (if (during) "Live sebelumnya berhenti karena " else "Aplikasi sebelumnya tertutup karena ") +
            reasonText(last.reason) + ". Detail disimpan di folder Download, file NataraStudio-penyebab-tertutup."
    }.getOrNull()

    private fun saveToDownloads(context: Context, text: String) = runCatching {
        if (Build.VERSION.SDK_INT < 29) return@runCatching
        val r = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "NataraStudio-penyebab-tertutup.txt")
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
        }
        r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)?.let { uri ->
            r.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
        }
    }

    /** Laporan terakhir (untuk ditampilkan lagi). */
    fun lastReport(context: Context): String =
        runCatching { java.io.File(context.filesDir, "penyebab_tertutup.txt").readText() }.getOrDefault("")
}

/**
 * Pembaca laporan crash native Android (format protobuf "tombstone") tanpa pustaka tambahan.
 * Diambil: pesan abort, nama thread yang crash beserta urutan fungsinya, dan log terakhir aplikasi.
 */
internal object Tombstone {
    private class Reader(val b: ByteArray, var p: Int = 0, val end: Int = b.size) {
        fun more() = p < end
        fun varint(): Long { var r = 0L; var sh = 0; while (true) { val c = b[p++].toInt() and 0xff; r = r or ((c and 0x7f).toLong() shl sh); if (c < 0x80) return r; sh += 7 } }
        /** (nomor field, tipe, nilai varint atau rentang byte) */
        fun next(): Triple<Int, Int, Any> {
            val k = varint(); val f = (k ushr 3).toInt(); val w = (k and 7).toInt()
            return when (w) {
                0 -> Triple(f, w, varint())
                1 -> { p += 8; Triple(f, w, 0L) }
                2 -> { val l = varint().toInt(); val s = p; p += l; Triple(f, w, s until p) }
                5 -> { p += 4; Triple(f, w, 0L) }
                else -> throw IllegalStateException("wire $w")
            }
        }
        fun str(r: IntRange) = String(b, r.first, r.last - r.first + 1)
        fun sub(r: IntRange) = Reader(b, r.first, r.last + 1)
    }

    private class Frame(var fn: String = "", var file: String = "", var off: Long = 0)
    private class Th(var id: Long = 0, var name: String = "", val frames: ArrayList<Frame> = ArrayList())

    private fun thread(r: Reader): Th {
        val t = Th()
        while (r.more()) {
            val (f, w, v) = r.next()
            when {
                f == 1 && w == 0 -> t.id = v as Long
                f == 2 && w == 2 -> t.name = r.str(v as IntRange)
                f == 4 && w == 2 -> {
                    val fr = Frame(); val q = r.sub(v as IntRange)
                    while (q.more()) {
                        val (ff, ww, vv) = q.next()
                        when {
                            ff == 4 && ww == 2 -> fr.fn = q.str(vv as IntRange)
                            ff == 5 && ww == 0 -> fr.off = vv as Long
                            ff == 6 && ww == 2 -> fr.file = q.str(vv as IntRange)
                        }
                    }
                    t.frames += fr
                }
            }
        }
        return t
    }

    fun describe(bytes: ByteArray): String = runCatching {
        val r = Reader(bytes)
        var tid = 0L; var abort = ""; var signal = ""
        val threads = HashMap<Long, Th>()
        val logs = ArrayList<String>()
        while (r.more()) {
            val (f, w, v) = r.next()
            when {
                f == 6 && w == 0 -> tid = v as Long
                f == 14 && w == 2 -> abort = r.str(v as IntRange)
                f == 10 && w == 2 -> { val q = r.sub(v as IntRange); while (q.more()) { val (ff, ww, vv) = q.next(); if (ff == 2 && ww == 2) signal = q.str(vv as IntRange) } }
                f == 16 && w == 2 -> {
                    val q = r.sub(v as IntRange)
                    while (q.more()) { val (ff, ww, vv) = q.next(); if (ff == 2 && ww == 2) { val t = thread(q.sub(vv as IntRange)); threads[t.id] = t } }
                }
                f == 18 && w == 2 -> {
                    val q = r.sub(v as IntRange)
                    while (q.more()) {
                        val (ff, ww, vv) = q.next()
                        if (ff == 2 && ww == 2) {
                            val m = q.sub(vv as IntRange); var tag = ""; var msg = ""; var time = ""; var prio = 0L
                            while (m.more()) { val (a, b2, c) = m.next(); when {
                                a == 1 && b2 == 2 -> time = m.str(c as IntRange)
                                a == 4 && b2 == 0 -> prio = c as Long
                                a == 5 && b2 == 2 -> tag = m.str(c as IntRange)
                                a == 6 && b2 == 2 -> msg = m.str(c as IntRange)
                            } }
                            logs += "${time.takeLast(18)} ${"VDIWEF".getOrElse((prio - 2).toInt().coerceIn(0, 5)) { 'I' }}/$tag: ${msg.trim().take(300)}"
                        }
                    }
                }
            }
        }
        buildString {
            appendLine("Sinyal    : $signal")
            appendLine("Pesan     : $abort")
            val t = threads[tid]
            appendLine("Thread    : ${t?.name ?: "?"} (tid $tid)")
            t?.frames?.take(40)?.forEachIndexed { i, fr ->
                appendLine("  #$i ${fr.fn.ifBlank { "?" }}${if (fr.off > 0) "+${fr.off}" else ""}  (${fr.file.substringAfterLast('/')})")
            }
            if (logs.isNotEmpty()) {
                appendLine("Log terakhir:")
                logs.takeLast(80).forEach { appendLine("  $it") }
            }
        }
    }.getOrElse { "Jejak crash tidak bisa dibaca: ${it.message}" }
}
