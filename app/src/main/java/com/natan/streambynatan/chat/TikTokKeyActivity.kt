package com.natan.streambynatan.chat

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.SecureStore
import org.json.JSONObject

/**
 * Bantuan ambil stream key TikTok. Pengguna login sendiri ke halaman TikTok LIVE di dalam aplikasi.
 * Tombol di atas membaca server dan key yang ditampilkan halaman itu untuk akunnya sendiri,
 * lalu mengisinya ke pengaturan siaran. Tidak ada cookie atau data lain yang diambil.
 */
class TikTokKeyActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var status: TextView

    private val reader = """
        (function(){
          var out={server:'',key:''};
          var vals=[];
          document.querySelectorAll('input,textarea').forEach(function(e){ if(e.value){ vals.push(e.value.trim()); } });
          var txt=document.body?document.body.innerText:'';
          var all=vals.concat([txt]);
          for(var i=0;i<all.length;i++){ var m=all[i].match(/rtmps?:\/\/[^\s"']+/); if(m){ out.server=m[0]; break; } }
          for(var j=0;j<vals.length;j++){
            if(/^rtmps?:/.test(vals[j])) continue;
            if(/^[A-Za-z0-9_\-?=&.]{16,}${'$'}/.test(vals[j])){ out.key=vals[j]; break; }
          }
          return JSON.stringify(out);
        })()
    """.trimIndent()

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.userAgentString = TikTokClient.DESKTOP_UA
        web.settings.useWideViewPort = true
        web.settings.loadWithOverviewMode = true
        web.settings.builtInZoomControls = true
        web.settings.displayZoomControls = false
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val s = request.url.scheme.orEmpty()
                return s != "http" && s != "https"
            }
        }
        status = TextView(this).apply {
            text = "Login ke TikTok. Di halaman ini isi judul dan topik LIVE, ketuk Save and Go LIVE (belum tayang). Setelah Server URL dan Stream key muncul di bagian bawah, ketuk Ambil server dan key."
            setPadding(24, 16, 24, 16)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val take = Button(this).apply {
            text = "Ambil server dan key dari halaman"
            contentDescription = "Ambil server dan key dari halaman"
            setOnClickListener { grab() }
        }
        val done = Button(this).apply {
            text = "Selesai, kembali ke aplikasi"
            contentDescription = "Selesai, kembali ke aplikasi"
            setOnClickListener { CookieManager.getInstance().flush(); finish() }
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
            val match = ViewGroup.LayoutParams.MATCH_PARENT
            addView(status, LinearLayout.LayoutParams(match, wrap))
            addView(take, LinearLayout.LayoutParams(match, wrap))
            addView(done, LinearLayout.LayoutParams(match, wrap))
            addView(web, LinearLayout.LayoutParams(match, 0, 1f))
        }
        setContentView(root)
        web.loadUrl("https://livecenter.tiktok.com/producer")
    }

    private fun grab() {
        web.evaluateJavascript(reader) { raw ->
            val json = runCatching {
                // evaluateJavascript mengembalikan string JSON yang dibungkus tanda kutip
                val inner = org.json.JSONTokener(raw).nextValue() as? String ?: ""
                JSONObject(inner)
            }.getOrNull()
            val server = json?.optString("server").orEmpty()
            val key = json?.optString("key").orEmpty()
            when {
                server.isBlank() && key.isBlank() -> status.text = "Belum ketemu. Di halaman producer, isi judul dan topik, ketuk Save and Go LIVE, tunggu Server URL dan Stream key muncul di bawah, lalu ketuk lagi. Kalau akunmu belum memenuhi syarat dari TikTok, halaman itu memang tidak menampilkan key."
                else -> {
                    if (server.isNotBlank()) Graph.settings.update { it.copy(tiktokServer = server) }
                    if (key.isNotBlank()) Graph.secure.put(SecureStore.TIKTOK_KEY, key)
                    status.text = buildString {
                        append("Berhasil. ")
                        append(if (server.isNotBlank()) "Server terisi. " else "Server belum terbaca, isi manual. ")
                        append(if (key.isNotBlank()) "Stream key terisi." else "Stream key belum terbaca, salin manual dari halaman.")
                    }
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else { CookieManager.getInstance().flush(); super.onBackPressed() }
    }

    override fun onDestroy() { web.destroy(); super.onDestroy() }
}
