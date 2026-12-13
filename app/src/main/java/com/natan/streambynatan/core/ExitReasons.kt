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
        if (live) p.edit().putLong("live_since", System.currentTimeMillis()).apply()
        else p.edit().remove("live_since").apply()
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
        val seen = p.getLong("seen", System.currentTimeMillis() - 72 * 3600_000L)
        val am = context.getSystemService(ActivityManager::class.java) ?: return null
        val list = am.getHistoricalProcessExitReasons(context.packageName, 0, 20)
            .filter { it.timestamp > seen && it.processName == context.packageName }
            .sortedBy { it.timestamp }
        p.edit().putLong("seen", System.currentTimeMillis()).remove("live_since").apply()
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
                if (e.reason == ApplicationExitInfo.REASON_CRASH_NATIVE || e.reason == ApplicationExitInfo.REASON_ANR) runCatching {
                    e.traceInputStream?.use { s ->
                        val bytes = s.readBytes()
                        appendLine("Jejak (awal):")
                        appendLine(String(bytes, 0, minOf(bytes.size, 12_000)))
                    }
                }
            }
        }
        runCatching { java.io.File(context.filesDir, "penyebab_tertutup.txt").writeText(text) }
        saveToDownloads(context, text)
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
