package com.natan.streambynatan.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.natan.streambynatan.live.LiveBus
import com.natan.streambynatan.live.LiveEvent
import com.natan.streambynatan.live.Platform

/**
 * Wadah grafis siaran: [StageView] + halaman overlay Saweria (link overlay rahasia milikmu).
 * Notifikasi & suara donasi Saweria tampil persis seperti di TikTok Live Studio, tanpa server tambahan.
 */
@SuppressLint("ViewConstructor", "SetJavaScriptEnabled")
class StageHost(context: Context) : FrameLayout(context) {
    val stage = StageView(context)
    private var web: WebView? = null
    private var lastDonationText = ""
    @Volatile private var armedAt = Long.MAX_VALUE

    // Sidik donasi yang sudah diumumkan, disimpan 3 hari supaya tidak muncul lagi di live berikutnya
    private val seenPrefs by lazy { context.getSharedPreferences("saweria_seen", android.content.Context.MODE_PRIVATE) }
    private fun fingerprint(t: String) = t.lowercase().replace(Regex("[^a-z0-9]"), "").take(160).hashCode().toString()
    private fun seenBefore(t: String): Boolean = seenPrefs.getLong(fingerprint(t), 0L) > System.currentTimeMillis() - 3 * 24 * 3600_000L
    private fun remember(t: String) {
        val now = System.currentTimeMillis()
        val e = seenPrefs.edit().putLong(fingerprint(t), now)
        seenPrefs.all.forEach { (k, v) -> if ((v as? Long ?: 0L) < now - 3 * 24 * 3600_000L) e.remove(k) }
        e.apply()
    }

    init {
        setBackgroundColor(Color.TRANSPARENT)
        addView(stage, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun setSaweria(overlayUrl: String) {
        if (overlayUrl.isBlank()) { removeSaweria(); return }
        val w = web ?: WebView(context).also { wv ->
            wv.setBackgroundColor(Color.TRANSPARENT)
            wv.settings.javaScriptEnabled = true
            wv.settings.domStorageEnabled = true
            wv.settings.mediaPlaybackRequiresUserGesture = false
            wv.webChromeClient = WebChromeClient()
            wv.addJavascriptInterface(Bridge(), "SBN")
            wv.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    // Isi halaman saat baru dibuka (donasi lama yang masih tertera) bukan donasi baru
                    armedAt = System.currentTimeMillis() + 8_000
                    view.evaluateJavascript(OBSERVER_JS, null)
                }
            }
            addView(wv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            web = wv
        }
        if (w.url != overlayUrl) { armedAt = Long.MAX_VALUE; w.loadUrl(overlayUrl) }
    }

    fun removeSaweria() {
        web?.let { removeView(it); it.destroy() }
        web = null
        removeMediaShare()
    }

    // ---------------------------------------------------------------- Mediashare Saweria
    private var media: WebView? = null
    val mediaShareOn: Boolean get() = media != null

    /**
     * Halaman Mediashare Saweria (video/lagu kiriman penonton) tampil di siaran.
     * Suaranya ikut tersiar kalau "Sertakan audio internal" menyala.
     */
    fun setMediaShare(url: String) {
        if (url.isBlank()) { removeMediaShare(); return }
        val w = media ?: WebView(context).also { wv ->
            wv.setBackgroundColor(Color.TRANSPARENT)
            wv.settings.javaScriptEnabled = true
            wv.settings.domStorageEnabled = true
            wv.settings.mediaPlaybackRequiresUserGesture = false
            wv.webChromeClient = WebChromeClient()
            wv.webViewClient = WebViewClient()
            // di bawah notifikasi donasi, di atas grafis lain
            addView(wv, 1, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            media = wv
        }
        if (w.url != url) w.loadUrl(url)
    }

    fun removeMediaShare() {
        media?.let { removeView(it); it.loadUrl("about:blank"); it.destroy() }
        media = null
    }

    /** Membaca teks notifikasi di halaman overlay, lalu diubah jadi kejadian donasi. */
    private inner class Bridge {
        @JavascriptInterface
        fun onText(text: String) {
            val clean = text.replace(Regex("\\s+"), " ").trim()
            if (clean.length < 4 || clean == lastDonationText) return
            lastDonationText = clean
            // Beberapa detik pertama setelah halaman dibuka: hanya dicatat, tidak dianggap donasi baru
            if (System.currentTimeMillis() < armedAt) { remember(clean); return }
            // Donasi yang sama persis sudah pernah diumumkan (mis. di live sebelumnya): abaikan
            if (seenBefore(clean)) return
            remember(clean)
            val amountMatch = Regex("Rp\\s?([0-9.,]+)", RegexOption.IGNORE_CASE).find(clean)
            val amountText = amountMatch?.value ?: ""
            val amount = amountMatch?.groupValues?.get(1)?.replace(".", "")?.replace(",", "")?.toLongOrNull() ?: 0L
            val name = (if (amountMatch != null) clean.substring(0, amountMatch.range.first) else clean)
                .replace(Regex("(baru saja|memberikan|mengirim|menyawer|donasi|telah)", RegexOption.IGNORE_CASE), "")
                .trim().take(40).ifBlank { "Seseorang" }
            val message = if (amountMatch != null) clean.substring(amountMatch.range.last + 1).trim().take(200) else ""
            LiveBus.emit(LiveEvent.Donation(Platform.SAWERIA, name, name, amount, amountText, message))
        }
    }

    // ---------------------------------------------------------------- video layar penuh
    private var videoLayer: VideoLayer? = null
    val videoPlaying: Boolean get() = videoLayer?.playing == true

    /** Lapisan video di bawah grafis siaran (logo, transisi tetap di atasnya). */
    fun video(): VideoLayer = videoLayer ?: VideoLayer(context).also {
        addView(it, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        videoLayer = it
    }

    fun removeVideo() {
        videoLayer?.let { it.stopPlayer(); removeView(it) }
        videoLayer = null
    }

    companion object {
        private const val OBSERVER_JS = """
            (function(){
              var last='';
              function check(){
                var t=(document.body&&document.body.innerText)||'';
                t=t.trim();
                if(t && t!==last){ last=t; try{ SBN.onText(t); }catch(e){} }
              }
              new MutationObserver(check).observe(document.documentElement,{subtree:true,childList:true,characterData:true});
              setInterval(check,1500);
            })();
        """
    }
}
