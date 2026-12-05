package com.natan.streambynatan.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import android.widget.FrameLayout

/**
 * Pemutar video layar penuh di siaran (lapisan di bawah grafis, di atas kamera).
 * Gambar dirender lewat TextureView supaya ikut tersiar; suara diputar sebagai media dan ikut
 * tertangkap "audio internal" (atau dicampur langsung ke siaran oleh [com.natan.streambynatan.features.Showcase]).
 */
@SuppressLint("ViewConstructor")
class VideoLayer(context: Context) : FrameLayout(context) {
    private val texture = TextureView(context)
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private val main = Handler(Looper.getMainLooper())
    @Volatile var playing = false; private set
    private var pending: (() -> Unit)? = null
    var title = ""; private set

    init {
        setBackgroundColor(Color.BLACK)
        addView(texture, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) { surface = Surface(st); pending?.invoke(); pending = null }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) { fit() }
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { surface?.release(); surface = null; return true }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
    }

    /**
     * Memutar [uri]. [muted] = suara tidak diputar di sini (dicampur langsung ke siaran).
     * [onEnd] dipanggil saat video selesai / gagal (dengan pesan galat atau null).
     */
    fun play(uri: Uri, name: String, muted: Boolean, volume: Float, onStart: (Long) -> Unit, onEnd: (String?) -> Unit) {
        stopPlayer()
        title = name
        val start = {
            runCatching {
                val mp = MediaPlayer()
                mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                mp.setDataSource(context, uri)
                mp.setSurface(surface)
                mp.setOnPreparedListener { p ->
                    if (muted) p.setVolume(0f, 0f) else p.setVolume(volume, volume)
                    fit(p.videoWidth, p.videoHeight)
                    p.start(); playing = true
                    onStart(p.duration.toLong())
                }
                mp.setOnVideoSizeChangedListener { _, w, h -> fit(w, h) }
                mp.setOnCompletionListener { playing = false; main.post { onEnd(null) } }
                mp.setOnErrorListener { _, what, _ -> playing = false; main.post { onEnd("Video tidak bisa diputar (kode $what).") }; true }
                mp.prepareAsync()
                player = mp
            }.onFailure { onEnd("Video tidak bisa dibuka: ${it.message}") }
            Unit
        }
        if (surface != null) start() else pending = start
    }

    private var vw = 0; private var vh = 0
    private fun fit(w: Int = vw, h: Int = vh) {
        vw = w; vh = h
        if (w <= 0 || h <= 0 || width == 0 || height == 0) return
        // pas di layar (tanpa terpotong), sisanya hitam
        val viewW = width.toFloat(); val viewH = height.toFloat()
        val scale = minOf(viewW / w, viewH / h)
        val m = Matrix()
        m.setScale(w * scale / viewW, h * scale / viewH, viewW / 2, viewH / 2)
        texture.setTransform(m)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); fit() }

    val positionMs: Long get() = runCatching { player?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)

    fun setVolume(v: Float) { runCatching { player?.setVolume(v, v) } }

    fun stopPlayer() {
        playing = false
        pending = null
        player?.let { p -> runCatching { p.stop() }; runCatching { p.release() } }
        player = null
    }
}
