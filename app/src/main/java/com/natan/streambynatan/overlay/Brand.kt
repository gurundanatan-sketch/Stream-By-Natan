package com.natan.streambynatan.overlay

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Typeface
import android.net.Uri
import com.natan.streambynatan.R
import com.natan.streambynatan.core.Graph

/**
 * Paket brand yang sedang dipakai: nama, logo, warna utama & kedua, gaya huruf.
 * - Logo "Natara Studio" emas (mahkota, salib, Bintang Daud) hanya untuk akun pembuat aplikasi.
 * - Pengguna lain memakai logo aplikasi (netral) atau logo mereka sendiri dari galeri.
 */
object Brand {
    data class Style(
        val name: String,
        val logo: Bitmap?,
        val primary: Int,
        val secondary: Int,
        val title: Typeface,
        val body: Typeface,
        val gold: Boolean,
    )

    @Volatile private var cacheKey = ""
    @Volatile private var cacheLogo: Bitmap? = null

    private fun appLogo(): Bitmap? = runCatching {
        val d = androidx.core.content.ContextCompat.getDrawable(Graph.app, R.mipmap.ic_launcher) ?: return null
        val b = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, 256, 256); d.draw(Canvas(b)); b
    }.getOrNull()

    private fun load(key: String): Bitmap? = when {
        key == "natara_gold" -> runCatching { BitmapFactory.decodeResource(Graph.app.resources, R.drawable.brand_natara_studio) }.getOrNull()
        key == "app" || key.isBlank() -> appLogo()
        else -> runCatching {
            Graph.app.contentResolver.openInputStream(Uri.parse(key))?.use { BitmapFactory.decodeStream(it) }?.let { b ->
                val s = 512f / maxOf(b.width, b.height)
                if (s < 1f) Bitmap.createScaledBitmap(b, (b.width * s).toInt(), (b.height * s).toInt(), true) else b
            }
        }.getOrNull() ?: appLogo()
    }

    /** Pemilik aplikasi boleh memakai logo emas Natara Studio. */
    fun ownerMode(): Boolean = runCatching { Graph.social.isCreator.value }.getOrDefault(false)

    fun current(): Style {
        val s = Graph.settings.current
        val k = s.brand
        val active = s.features.brandKit
        var logoKey = if (active) k.logo else "app"
        if (logoKey == "natara_gold" && !ownerMode()) logoKey = "app"
        if (logoKey != cacheKey) { cacheLogo = load(logoKey); cacheKey = logoKey }
        val title = when (if (active) k.font else "modern") {
            "klasik" -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
            "elegan" -> Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            else -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val gold = logoKey == "natara_gold"
        return Style(
            name = (if (active) k.name else "").ifBlank { if (gold) "Natara Studio" else "Natara Studio Live" },
            logo = cacheLogo,
            primary = if (active) k.primary else 0xFF22E5FF.toInt(),
            secondary = if (active) k.secondary else 0xFF8B5CFF.toInt(),
            title = title,
            body = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
            gold = gold,
        )
    }

    /** Pilihan warna siap pakai untuk paket brand. */
    val palettes: List<Triple<String, Int, Int>> = listOf(
        Triple("Emas elegan", 0xFFD4AF37.toInt(), 0xFF3B2A0A.toInt()),
        Triple("Emas & ungu", 0xFFD4AF37.toInt(), 0xFF8B5CFF.toInt()),
        Triple("Natara neon", 0xFF22E5FF.toInt(), 0xFF8B5CFF.toInt()),
        Triple("Biru kerajaan", 0xFF2563EB.toInt(), 0xFFD4AF37.toInt()),
        Triple("Merah anggur", 0xFF9F1239.toInt(), 0xFFF5D0A9.toInt()),
        Triple("Hijau zamrud", 0xFF047857.toInt(), 0xFFD4AF37.toInt()),
        Triple("Hitam putih", 0xFFF5F5F5.toInt(), 0xFF111111.toInt()),
        Triple("Merah muda", 0xFFFF3DA8.toInt(), 0xFFFDE047.toInt()),
    )
}
