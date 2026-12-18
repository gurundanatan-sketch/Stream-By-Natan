package com.natan.streambynatan.live

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.View
import com.pedro.encoder.input.gl.render.filters.`object`.BaseObjectFilterRender
import com.pedro.encoder.utils.ViewPresentation
import com.pedro.encoder.utils.gl.GlUtil

/**
 * Lapisan grafis siaran (teks, kartu, Saweria, dll.) yang digambar lewat layar virtual.
 *
 * Salinan ViewSurfaceFilterRender milik RootEncoder dengan perbaikan keamanan:
 * - Jendela tampilan ditutup DULU di thread utama, baru layar virtual dan permukaannya dilepas.
 *   (Versi asli melepas layar virtual saat jendelanya masih menggambar, yang bisa membuat
 *   Android menutup aplikasi dengan pesan "drawRenderNode called on a context with no surface".)
 * - Kalau Android menutup jendela tampilan sendiri di tengah live, jendelanya dipasang lagi.
 */
class SafeViewSurfaceFilter : BaseObjectFilterRender() {
    private var surfaceTexture: SurfaceTexture? = null
    private var surface: Surface? = null
    private var virtualDisplay: VirtualDisplay? = null
    @Volatile private var presentation: ViewPresentation? = null
    private var ctx: Context? = null
    @Volatile private var view: View? = null
    @Volatile private var released = false
    private val main = Handler(Looper.getMainLooper())

    override fun initGlFilter(context: Context) {
        ctx = context
        released = false
        fragment = com.pedro.encoder.R.raw.surface_fragment
        super.initGlFilter(context)
        GlUtil.createExternalTextures(streamObjectTextureId.size, streamObjectTextureId, 0)
        val st = SurfaceTexture(streamObjectTextureId[0]).also { it.setDefaultBufferSize(width, height) }
        surfaceTexture = st
        val s = Surface(st)
        surface = s
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        virtualDisplay = dm.createVirtualDisplay(
            "NataraStage", width, height, context.resources.displayMetrics.densityDpi,
            s, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
        )
        startRender()
    }

    override fun drawFilter() {
        runCatching { surfaceTexture?.updateTexImage() }
        super.drawFilter()
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, streamObjectTextureId[0])
        GLES20.glUniform1f(uAlphaHandle, if (streamObjectTextureId[0] == -1) 0f else alpha)
    }

    override fun release() {
        released = true
        super.release()
        val vd = virtualDisplay
        val st = surfaceTexture
        val s = surface
        virtualDisplay = null; surfaceTexture = null; surface = null
        val teardown = Runnable {
            val p = presentation
            presentation = null
            runCatching { p?.dismiss() }
            // beri waktu jendela selesai ditutup sebelum layarnya dilepas
            main.postDelayed({
                runCatching { vd?.release() }
                runCatching { s?.release() }
                runCatching { st?.release() }
            }, 300)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) teardown.run() else main.post(teardown)
    }

    fun setView(v: View?) {
        if (v == null) return
        view = v
        startRender()
    }

    private fun startRender() {
        main.post {
            if (released) return@post
            val c = ctx ?: return@post
            val vd = virtualDisplay ?: return@post
            val v = view ?: return@post
            val old = presentation
            presentation = null
            runCatching { old?.dismiss() }
            val p = ViewPresentation(c, vd.display)
            presentation = p
            p.setOnDismissListener {
                // ditutup oleh Android (bukan oleh kita): pasang lagi supaya lapisan grafis tidak hilang
                if (!released && presentation === p) {
                    presentation = null
                    main.postDelayed({ startRender() }, 500)
                }
            }
            runCatching { p.setContentView(v); p.show() }.onFailure {
                if (presentation === p) presentation = null
            }
        }
    }
}
