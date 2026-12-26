package com.adam.ghosttablet

import android.content.Context
import android.graphics.SurfaceTexture
import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import java.util.concurrent.atomic.AtomicBoolean

/** Ordinary composited View: no SurfaceView hole punching beneath the hub UI. */
internal class GhostSurface(context: Context, private val renderer: GhostRenderer,
                            private val waiting: () -> Unit, private val ready: () -> Unit,
                            private val failed: () -> Unit,
                            private val remember: (Bitmap,GhostAppearance) -> Unit) : TextureView(context), TextureView.SurfaceTextureListener {
    @Volatile private var drawing=false
    private var worker: Worker?=null
    private var verified=false
    private var blankFrames=0
    init { isOpaque=false; surfaceTextureListener=this }
    fun setRendering(active: Boolean) { drawing=active }
    fun requestFrame() { if(drawing) worker?.request() }
    override fun onSurfaceTextureAvailable(texture: SurfaceTexture,width: Int,height: Int) {
        verified=false; blankFrames=0
        waiting()
        worker=Worker(texture,width,height).also { it.start() }
    }
    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture,width: Int,height: Int) { worker?.resize(width,height) }
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        if(verified || worker==null) return
        // eglSwapBuffers only submits a buffer. Wait for the TextureView's
        // actual update and check that it contains the character, not a clear.
        // In proportion: squeezed into a square, he'd be a sliver on a wide strip and never be noticed.
        val (sw,sh)=GhostFrameCheck.within(width,height,32,160)
        val image=try { getBitmap(sw,sh) } catch(_:Exception) { null }
        val visible=if(image!=null) try {
            val pixels=IntArray(sw*sh)
            image.getPixels(pixels,0,sw,0,0,sw,sh)
            GhostFrameCheck.hasCharacter(pixels)
        } finally { image.recycle() } else false
        if(visible) { verified=true; rememberFrame(); ready() }
        else if(++blankFrames>=30) {
            verified=true // stop readbacks while the fallback is being posted
            val previous=worker
            post { if(worker===previous && previous!=null) failed() }
        }
    }
    private fun rememberFrame() {
        if(width<16 || height<16)return
        // Only this avatar texture is copied, never the Activity or camera.
        // Sharp enough to stand in for him while he loads: he is as tall as the short side, whatever the shape.
        val (w,h)=GhostFrameCheck.within(width,height,360,1280)
        val image=try { getBitmap(w,h) } catch(_:Exception) { null } ?: return
        val (cols,rows)=GhostFrameCheck.within(w,h,24,120)
        val sample=IntArray(cols*rows) { n -> image.getPixel(((n%cols+.5f)*w/cols).toInt().coerceAtMost(w-1),((n/cols+.5f)*h/rows).toInt().coerceAtMost(h-1)) }
        if(GhostFrameCheck.hasCharacter(sample)) remember(image,renderer.appearance)
        else image.recycle()
    }
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        if(verified) rememberFrame()
        verified=false
        waiting()
        val previous=worker; worker=null
        if(previous!=null) previous.close() else texture.release()
        // The render thread releases the texture after EGL has stopped using it.
        return false
    }
    private inner class Worker(private val texture: SurfaceTexture,private var width: Int,private var height: Int) {
        private val thread=HandlerThread("Ghost3D")
        private lateinit var handler: Handler
        private var display: EGLDisplay=EGL14.EGL_NO_DISPLAY
        private var context: EGLContext=EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface=EGL14.EGL_NO_SURFACE
        private var nativeSurface: Surface?=null
        private val pending=AtomicBoolean(false)
        @Volatile private var closed=false
        private var initialized=false
        fun start() {
            thread.start(); handler=Handler(thread.looper)
            handler.post {
                try {
                    display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                    check(display!=EGL14.EGL_NO_DISPLAY)
                    val versions=IntArray(2)
                    check(EGL14.eglInitialize(display,versions,0,versions,1))
                    // 4x multisampling smooths the sheet's outline and hem on big screens;
                    // fall back to the plain config on GPUs that don't offer it.
                    fun attributes(samples:Int,depth:Int=24)=intArrayOf(EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,
                        EGL14.EGL_SURFACE_TYPE,EGL14.EGL_WINDOW_BIT,
                        EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,
                        EGL14.EGL_ALPHA_SIZE,8,EGL14.EGL_DEPTH_SIZE,depth,
                        EGL14.EGL_SAMPLE_BUFFERS,if(samples>0)1 else 0,EGL14.EGL_SAMPLES,samples,EGL14.EGL_NONE)
                    val configs=arrayOfNulls<EGLConfig>(1); val count=IntArray(1)
                    val chosen=listOf(attributes(4),attributes(0),attributes(0,depth=16)).any { wanted ->
                        EGL14.eglChooseConfig(display,wanted,0,configs,0,1,count,0) && count[0]>0 && configs[0]!=null
                    }
                    check(chosen)
                    context=EGL14.eglCreateContext(display,configs[0],EGL14.EGL_NO_CONTEXT,
                        intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE),0)
                    check(context!=EGL14.EGL_NO_CONTEXT)
                    nativeSurface=Surface(texture)
                    eglSurface=EGL14.eglCreateWindowSurface(display,configs[0],nativeSurface,
                        intArrayOf(EGL14.EGL_NONE),0)
                    check(eglSurface!=EGL14.EGL_NO_SURFACE)
                    check(EGL14.eglMakeCurrent(display,eglSurface,eglSurface,context))
                    renderer.onSurfaceCreated(null,null)
                    check(renderer.isReady) { "Avatar shader initialization failed" }
                    renderer.onSurfaceChanged(null,width,height)
                    initialized=true
                } catch(e: Exception) { fail(e) }
            }
        }
        fun request() {
            if(closed || !pending.compareAndSet(false,true)) return
            handler.post {
                try {
                    if(!closed && drawing && initialized) {
                        renderer.onDrawFrame(null)
                        check(EGL14.eglSwapBuffers(display,eglSurface))
                    }
                } catch(e: Exception) { fail(e) }
                finally { pending.set(false) }
            }
        }
        fun resize(w: Int,h: Int) { handler.post { width=w; height=h; if(initialized && !closed) renderer.onSurfaceChanged(null,w,h) } }
        private fun fail(error: Exception) {
            android.util.Log.e("Ghost3D","Composited renderer failed; keeping fallback",error)
            drawing=false
            post { if(!closed && worker===this@Worker) failed() }
        }
        fun close() {
            if(closed) return
            closed=true
            handler.post {
                if(display!=EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT)
                    if(eglSurface!=EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display,eglSurface)
                    if(context!=EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display,context)
                    EGL14.eglTerminate(display)
                    EGL14.eglReleaseThread()
                }
                nativeSurface?.release(); texture.release(); thread.quitSafely()
            }
        }
    }
}



