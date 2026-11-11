package com.adam.ghosttablet

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout

/** Drop-in avatar: native 3D at useful sizes; lightweight fallback for icons. */
class GhostFace(ctx: Context) : FrameLayout(ctx) {
    var flightBank=0f
    var flightPitch=0f
    var flightYaw=0f
    var state = "idle"
        set(value) { field=value; legacy.state=value }
    var level = 0f
        set(value) { field=value.coerceIn(0f,1f); legacy.level=field }
    var rings = true
        set(value) { field=value; legacy.rings=value }
    var dressUp = true
        set(value) { field=value; legacy.dressUp=value }
    private val legacy=LegacyGhostFace(ctx)
    private var surface: GhostSurface?=null
    private var renderer: GhostRenderer?=null
    private var failed=false
    private var paused=true
    private var renderReady=false
    private var foreground=true
    private var ready=false
    private var watching=false
    private val power=ctx.applicationContext.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
    private var powerCheckedAt= -5000L
    private var powerSaving=false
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
            val speech=GhostSpeech.snapshot
            val displayState=if(speech.enabled && speech.shape.active) "speaking" else state
            renderer?.appearance=GhostAppearance(displayState,level,if(dressUp) GhostStyle.accessory(context,Season.accessory()) else "none",
                Season.accent(Ui.ACCENT),Season.id(),flightBank,flightPitch,flightYaw,
                if(speech.enabled) speech.shape.opening else -1f,if(speech.enabled) speech.shape.width else 0f,
                GhostStyle.palette(context),GhostStyle.wisp(context),GhostStyle.translucent(context),
                dressUp && GhostStyle.glasses(context),dressUp && GhostStyle.bowTie(context))
            surface?.requestFrame()
            val now=android.os.SystemClock.elapsedRealtime()
            if(now-powerCheckedAt>=5000){powerCheckedAt=now;powerSaving=power?.isPowerSaveMode==true}
            val active=displayState in setOf("speaking","listening","thinking","connecting","processing")
            val moving=kotlin.math.abs(flightBank)+kotlin.math.abs(flightPitch)+kotlin.math.abs(flightYaw)>.01f || renderer?.performing==true || (!powerSaving && displayState !in setOf("sleeping","muted","asleep"))
            postDelayed(this,AnimationBudget.delay(active,moving,
                displayState in setOf("sleeping","muted","asleep"),powerSaving))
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
                val view=GhostSurface(context,r,{
                    renderReady=false; legacy.visibility=View.VISIBLE
                },{
                    if(surface!=null && !failed) { renderReady=true; legacy.visibility=View.GONE }
                },{ fallback() })
                surface=view; renderer=r
                addView(view,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
            } catch(e: Exception) { android.util.Log.w("Ghost3D","Falling back to canvas",e); fallback() }
        }
        surface?.visibility=if(large) View.VISIBLE else View.GONE
        legacy.visibility=if(large && surface!=null && renderReady) View.GONE else View.VISIBLE
        updateRendering()
    }
    private fun fallback() {
        failed=true
        removeCallbacks(tick)
        surface?.let { it.setRendering(false); removeView(it) }
        surface=null; renderer=null; paused=true; renderReady=false
        legacy.visibility=View.VISIBLE
    }
    private fun updateRendering() {
        if(!ready) return
        val draw=surface!=null && isAttachedToWindow && isShown && windowVisibility==View.VISIBLE && foreground && surface?.visibility==View.VISIBLE
        removeCallbacks(tick)
        if(draw) { surface?.setRendering(true); paused=false; post(tick) }
        else { renderer?.cancelQueuedSwoop(); surface?.setRendering(false); paused=true }
    }
    fun performSwoop():Boolean {
        if(paused || !isShown || renderer?.requestSwoop()!=true)return false
        surface?.requestFrame();return true
    }
    fun showCharacterOptions(): Boolean = GhostStyle.menu(context,this)
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if(!watching) { activity?.application?.registerActivityLifecycleCallbacks(lifecycle); watching=true }
        updateRendering()
    }
    override fun onDetachedFromWindow() {
        renderer?.cancelQueuedSwoop()
        removeCallbacks(tick)
        surface?.setRendering(false)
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







