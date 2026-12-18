package com.natan.streambynatan.core

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityManager

/**
 * Penanda bahwa aplikasi sedang dipakai dengan pembaca layar (TalkBack, Jieshuo, dan sejenisnya).
 *
 * Dipakai untuk fitur yang KHUSUS pengguna tunanetra (komentar TikTok lewat Euler Stream milik pembuat).
 * Syaratnya semua harus terpenuhi, dan diperiksa ulang terus selama live:
 * 1. "Mode pembaca layar (tunanetra)" di aplikasi menyala,
 * 2. Jelajahi dengan sentuhan (touch exploration) aktif di HP,
 * 3. Ada layanan aksesibilitas bersuara (pembaca layar) yang menyala, selain layanan milik Natara sendiri.
 */
object ScreenReaderGate {
    fun active(context: Context): Boolean = runCatching {
        if (!Graph.settings.current.a11y.voiceAids) return false
        val am = context.getSystemService(AccessibilityManager::class.java) ?: return false
        if (!am.isEnabled || !am.isTouchExplorationEnabled) return false
        am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN)
            .any { it.resolveInfo?.serviceInfo?.packageName != context.packageName }
    }.getOrDefault(false)
}
