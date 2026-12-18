package com.natan.streambynatan.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * KONTROL LAYAR NATARA (opsional, sama seperti di Nona AI).
 * Dipakai asisten "Hallo Natara" untuk membaca layar, mengetuk, membuka, menggeser, dan mengetik
 * lewat perintah suara. HANYA bekerja selama live sedang berjalan ([liveActive]); di luar live
 * layanan ini tidak membaca dan tidak melakukan apa pun.
 * Diaktifkan pengguna sendiri: Pengaturan HP → Aksesibilitas → Natara – Kontrol layar saat live.
 */
class NataraControlService : AccessibilityService() {

    companion object {
        @Volatile var instance: NataraControlService? = null
            private set
        val isRunning: Boolean get() = instance != null

        /** Diisi LiveBrain: true hanya selama live benar-benar tersiar. */
        @Volatile var liveActive: Boolean = false

        private const val MAX_ELEMENTS = 120
        private const val MAX_TEXT = 80

        /** Apakah layanan dinyalakan di pengaturan aksesibilitas HP. */
        fun enabledInSettings(context: Context): Boolean {
            val list = android.provider.Settings.Secure.getString(context.contentResolver,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            return list.contains(context.packageName + "/", ignoreCase = true) && list.contains("NataraControlService", ignoreCase = true)
        }

        fun openSettings(context: Context) = runCatching {
            context.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        /**
         * Menyala di pengaturan tapi tidak tersambung. Terjadi kalau aplikasi pernah tertutup mendadak:
         * Android menandai layanan "Tidak berfungsi" dan tidak menyalakannya lagi sampai dimatikan lalu
         * dinyalakan ulang (atau aplikasi diperbarui).
         */
        fun stuck(context: Context): Boolean = enabledInSettings(context) && !isRunning

        /** Membuka langsung halaman "Natara – Kontrol layar saat live" di pengaturan Aksesibilitas. */
        fun openDetails(context: Context) {
            val comp = android.content.ComponentName(context, NataraControlService::class.java).flattenToString()
            val ok = runCatching {
                context.startActivity(Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                    .putExtra(Intent.EXTRA_COMPONENT_NAME, comp).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
            if (!ok) openSettings(context)
        }
    }

    private val lastElements = mutableListOf<AccessibilityNodeInfo>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onDestroy() { instance = null; lastElements.clear(); super.onDestroy() }

    private fun blocked(): String? = if (!liveActive) "GAGAL: kontrol layar hanya bisa dipakai saat live" else null

    // ------------------------------------------------------------------ membaca layar

    /** Daftar elemen bernomor untuk Gemini, mis. [3] button "Cari" (540,120). */
    fun dumpScreen(): String {
        blocked()?.let { return it }
        lastElements.clear()
        val root = rootInActiveWindow ?: return "LAYAR: tidak terbaca (coba lagi sebentar)"
        val sb = StringBuilder()
        sb.append("APP: ").append(root.packageName ?: "?").append('\n')
        walk(root, sb)
        if (lastElements.isEmpty()) sb.append("(tidak ada elemen yang bisa dipakai)\n")
        return sb.toString()
    }

    private fun walk(node: AccessibilityNodeInfo?, sb: StringBuilder) {
        if (node == null || lastElements.size >= MAX_ELEMENTS) return
        if (!node.isVisibleToUser) return
        val label = labelOf(node)
        val useful = node.isClickable || node.isEditable || node.isScrollable || node.isCheckable || label.isNotEmpty()
        if (useful) {
            val r = Rect().also { node.getBoundsInScreen(it) }
            if (r.width() > 0 && r.height() > 0) {
                val idx = lastElements.size
                lastElements.add(node)
                sb.append('[').append(idx).append("] ").append(kindOf(node))
                if (label.isNotEmpty()) sb.append(" \"").append(label).append('"')
                sb.append(" (").append(r.centerX()).append(',').append(r.centerY()).append(')')
                if (node.isEditable) sb.append(" editable")
                if (node.isScrollable) sb.append(" scrollable")
                if (node.isCheckable) sb.append(if (node.isChecked) " checked" else " unchecked")
                if (!node.isEnabled) sb.append(" disabled")
                sb.append('\n')
            }
        }
        for (i in 0 until node.childCount) walk(node.getChild(i), sb)
    }

    /** Semua tulisan yang terlihat di layar, urut dari atas ke bawah, beserta letak tingginya (0 = atas, 1 = bawah). */
    fun screenText(): List<Pair<String, Float>> {
        if (!liveActive) return emptyList()
        val root = rootInActiveWindow ?: return emptyList()
        val items = ArrayList<Pair<Rect, String>>()
        fun collect(n: AccessibilityNodeInfo?) {
            if (n == null || !n.isVisibleToUser) return
            val t = (n.text ?: n.contentDescription)?.toString()?.trim().orEmpty()
            if (t.isNotEmpty()) items.add(Pair(Rect().also { n.getBoundsInScreen(it) }, t))
            for (i in 0 until n.childCount) collect(n.getChild(i))
        }
        collect(root)
        val h = resources.displayMetrics.heightPixels.coerceAtLeast(1).toFloat()
        val out = ArrayList<Pair<String, Float>>()
        for ((r, t) in items.sortedWith(compareBy({ it.first.top / 12 }, { it.first.left }))) {
            if (out.none { it.first == t || (it.first.contains(t) && t.length < 12) }) out.add(Pair(t, (r.exactCenterY() / h).coerceIn(0f, 1f)))
        }
        return out
    }

    private fun labelOf(n: AccessibilityNodeInfo): String {
        val t = (n.text ?: n.contentDescription ?: n.hintText ?: "").toString().replace('\n', ' ').trim()
        return if (t.length > MAX_TEXT) t.take(MAX_TEXT) + "…" else t
    }

    private fun kindOf(n: AccessibilityNodeInfo): String {
        val c = n.className?.toString() ?: ""
        return when {
            n.isEditable -> "edit"
            c.endsWith("Button") || c.endsWith("ImageButton") -> "button"
            c.endsWith("CheckBox") || c.endsWith("Switch") -> "toggle"
            n.isScrollable -> "list"
            n.isClickable -> "clickable"
            else -> "text"
        }
    }

    // ------------------------------------------------------------------ aksi

    private fun element(index: Int): AccessibilityNodeInfo? = lastElements.getOrNull(index)

    suspend fun click(index: Int, long: Boolean = false): String {
        blocked()?.let { return it }
        val node = element(index) ?: return "GAGAL: elemen [$index] tidak ada, baca layar ulang"
        var target: AccessibilityNodeInfo? = node
        if (long) {
            while (target != null && !target.isLongClickable) target = target.parent
            if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) return "OK: tekan lama [$index]"
        } else {
            while (target != null && !target.isClickable) target = target.parent
            if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return "OK: klik [$index]"
        }
        val r = Rect().also { node.getBoundsInScreen(it) }
        return if (tap(r.centerX().toFloat(), r.centerY().toFloat(), if (long) 800 else 60)) "OK: ketuk [$index]" else "GAGAL: tidak bisa klik [$index]"
    }

    fun typeText(index: Int, text: String): String {
        blocked()?.let { return it }
        val node = element(index) ?: return "GAGAL: elemen [$index] tidak ada"
        if (!node.isEditable) return "GAGAL: [$index] bukan kolom input"
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) "OK: ketik di [$index]" else "GAGAL: tidak bisa mengetik di [$index]"
    }

    fun pressEnter(index: Int): String {
        blocked()?.let { return it }
        val node = element(index) ?: return "GAGAL: elemen [$index] tidak ada"
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val ok = node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            return if (ok) "OK: enter di [$index]" else "GAGAL: enter tidak didukung"
        }
        return "GAGAL: enter butuh Android 11+, klik tombol cari/kirim saja"
    }

    suspend fun scroll(direction: String, index: Int = -1): String {
        blocked()?.let { return it }
        val forward = direction == "down" || direction == "right"
        val scrollable = element(index)?.takeIf { it.isScrollable } ?: lastElements.firstOrNull { it.isScrollable }
        if (scrollable != null) {
            val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            if (scrollable.performAction(action)) return "OK: scroll $direction"
        }
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat(); val h = dm.heightPixels.toFloat()
        val ok = when (direction) {
            "down" -> swipe(w / 2, h * 0.75f, w / 2, h * 0.25f)
            "up" -> swipe(w / 2, h * 0.25f, w / 2, h * 0.75f)
            "right" -> swipe(w * 0.8f, h / 2, w * 0.2f, h / 2)
            else -> swipe(w * 0.2f, h / 2, w * 0.8f, h / 2)
        }
        return if (ok) "OK: geser $direction" else "GAGAL: scroll"
    }

    fun pressKey(key: String): String {
        blocked()?.let { return it }
        val action = when (key) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings" -> GLOBAL_ACTION_QUICK_SETTINGS
            else -> return "GAGAL: tombol '$key' tidak dikenal"
        }
        return if (performGlobalAction(action)) "OK: tekan $key" else "GAGAL: tekan $key"
    }

    // ------------------------------------------------------------------ gerakan

    private suspend fun tap(x: Float, y: Float, ms: Long = 60): Boolean =
        dispatch(GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, 0, ms))

    private suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float): Boolean =
        dispatch(GestureDescription.StrokeDescription(Path().apply { moveTo(x1, y1); lineTo(x2, y2) }, 0, 350))

    private suspend fun dispatch(stroke: GestureDescription.StrokeDescription): Boolean =
        suspendCancellableCoroutine { cont ->
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            val sent = dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) { if (cont.isActive) cont.resume(true) }
                override fun onCancelled(g: GestureDescription?) { if (cont.isActive) cont.resume(false) }
            }, null)
            if (!sent && cont.isActive) cont.resume(false)
        }
}
