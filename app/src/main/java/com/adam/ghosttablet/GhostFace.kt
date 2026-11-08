package com.adam.ghosttablet

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.graphics.PixelFormat
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout

/** Drop-in avatar: native 3D at useful sizes; lightweight fallback for icons. */
class GhostFace(ctx: Context) : FrameLayout(ctx) {
    var state = "idle"
        set(value) { field=value; legacy.state=value }
    var level = 0f
        set(value) { field=value.coerceIn(0f,1f); legacy.level=field }
    var rings = true
        set(value) { field=value; legacy.rings=value }
    var dressUp = true
        set(value) { field=value; legacy.dressUp=value }
    private val legacy=LegacyGhostFace(ctx)
    private var surface: GLSurfaceView?=null
    private var renderer: GhostRenderer?=null
    private var failed=false
    private var paused=true
    private var foreground=true
    private var ready=false
    private var watching=false
    private val activity: Activity? = run {
        var c: Context=ctx
        while(c is ContextWrapper && c !is Activity) c=c.baseContext
        c as? Activity
    }
    private val lifecycle=object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(a: Activity) { if(a===activity) { foreground=true; updateRendering() } }
        override fun onActivityPaused(a: Activity) { if(a===activity) { foreground=false; updateRendering() } }
        override fun onActivityCreated(a: Activity,b: Bundle?) {}
        override fun onActivityStarted(a: Activity) {}
        override fun onActivityStopped(a: Activity) {}
        override fun onActivitySaveInstanceState(a: Activity,b: Bundle) {}
        override fun onActivityDestroyed(a: Activity) {}
    }
    private val tick=object : Runnable {
        override fun run() {
            if(!ready || paused || !isShown || !foreground) return
            renderer?.appearance=GhostAppearance(state,level,if(dressUp) Season.accessory() else "none",
                Season.accent(Ui.ACCENT),Season.id())
            surface?.requestRender()
            postDelayed(this,33)
        }
    }
    init {
        addView(legacy,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
        ready=true
    }
    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        val large=minOf(w,h)>=120*resources.displayMetrics.density
        if(large && surface==null && !failed) {
            val supports=(context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).deviceConfigurationInfo.reqGlEsVersion>=0x20000
            if(supports) try {
                val r=GhostRenderer { post { fallback() } }
                val view=GLSurfaceView(context)
                view.setEGLContextClientVersion(2)
                view.setEGLConfigChooser(8,8,8,8,16,0)
                view.holder.setFormat(PixelFormat.TRANSLUCENT)
                view.setZOrderMediaOverlay(true)
                view.setRenderer(r)
                view.renderMode=GLSurfaceView.RENDERMODE_WHEN_DIRTY
                view.onPause()
                surface=view; renderer=r
                addView(view,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
            } catch(e: Exception) { android.util.Log.w("Ghost3D","Falling back to canvas",e); fallback() }
        }
        surface?.visibility=if(large) View.VISIBLE else View.GONE
        legacy.visibility=if(large && surface!=null) View.GONE else View.VISIBLE
        updateRendering()
    }
    private fun fallback() {
        failed=true
        removeCallbacks(tick)
        surface?.let { it.onPause(); removeView(it) }
        surface=null; renderer=null; paused=true
        legacy.visibility=View.VISIBLE
    }
    private fun updateRendering() {
        if(!ready) return
        val draw=surface!=null && isAttachedToWindow && isShown && windowVisibility==View.VISIBLE && foreground && surface?.visibility==View.VISIBLE
        removeCallbacks(tick)
        if(draw) { if(paused) surface?.onResume(); paused=false; post(tick) }
        else { if(!paused) surface?.onPause(); paused=true }
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if(!watching) { activity?.application?.registerActivityLifecycleCallbacks(lifecycle); watching=true }
        updateRendering()
    }
    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        if(!paused) surface?.onPause()
        paused=true
        if(watching) activity?.application?.unregisterActivityLifecycleCallbacks(lifecycle)
        watching=false
        super.onDetachedFromWindow()
    }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updateRendering()
    }
    override fun onVisibilityChanged(changedView: View,visibility: Int) {
        super.onVisibilityChanged(changedView,visibility)
        updateRendering()
    }
}

