package com.natan.streambynatan.core

import android.content.Context
import java.io.File

/**
 * Catatan log aplikasi sendiri selama live (lewat logcat, hanya log milik aplikasi ini).
 * Kalau aplikasi tertutup mendadak, baris-baris terakhirnya ikut masuk ke laporan
 * NataraStudio-penyebab-tertutup.txt supaya penyebabnya bisa dilacak.
 */
object LiveLog {
    @Volatile private var proc: Process? = null

    private fun file(c: Context) = File(c.filesDir, "live_log.txt")

    fun start(c: Context) {
        stop()
        runCatching {
            val f = file(c)
            f.delete(); File(f.path + ".1").delete()
            proc = ProcessBuilder(
                "logcat", "-v", "time", "--pid=" + android.os.Process.myPid(),
                "-f", f.absolutePath, "-r", "1024", "-n", "1"
            ).redirectErrorStream(true).start()
        }
    }

    fun stop() {
        runCatching { proc?.destroy() }
        proc = null
    }

    /** Baris terakhir log live sebelumnya (kosong kalau tidak ada). */
    fun tail(c: Context, lines: Int = 160): String = runCatching {
        val f = file(c)
        val all = ArrayList<String>()
        listOf(File(f.path + ".1"), f).filter { it.exists() }.forEach { all += it.readLines() }
        all.takeLast(lines).joinToString("\n") { it.take(400) }
    }.getOrDefault("")
}
