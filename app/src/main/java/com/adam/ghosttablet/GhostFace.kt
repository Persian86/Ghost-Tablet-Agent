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
    private val recovery=GhostRecovery()
    private var appearanceAt= -1000L
    private var appearanceRevision= -1
    private var appearanceDressUp=true
    private var cachedAppearance=GhostAppearance()
    private val retryRenderer=Runnable {
        if(isAttachedToWindow && isShown && foreground && recovery.allowed(android.os.SystemClock.elapsedRealtime())){
            failed=false;onSizeChanged(width,height,width,height)
        }
    }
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
    private val frameClock:GhostFrameClock=GhostFrameClock { tick.run() }
    private val tick=object : Runnable {
        override fun run() {
            if(!ready || paused || !isShown || !foreground) return
            val speech=GhostSpeech.snapshot
            val displayState=if(speech.enabled && speech.shape.active) "speaking" else state
            if(renderReady && !failed)recovery.visible(android.os.SystemClock.elapsedRealtime())
            val appearanceNow=android.os.SystemClock.elapsedRealtime()
            if(appearanceNow-appearanceAt>=1000 || appearanceRevision!=GhostStyle.revision || appearanceDressUp!=dressUp){
                cachedAppearance=GhostAppearance(accessory=if(dressUp)GhostStyle.accessory(context,Season.accessory()) else "none",
                    accent=Season.accent(Ui.ACCENT),season=Season.id(),palette=GhostStyle.palette(context),wisp=GhostStyle.wisp(context),
                    translucent=GhostStyle.translucent(context),glasses=dressUp && GhostStyle.glasses(context),bowTie=dressUp && GhostStyle.bowTie(context),temperament=GhostStyle.temperament(context))
                appearanceAt=appearanceNow;appearanceRevision=GhostStyle.revision;appearanceDressUp=dressUp
            }
            renderer?.appearance=cachedAppearance.copy(state=displayState,level=level,bank=flightBank,flightPitch=flightPitch,flightYaw=flightYaw,
                mouthOpen=if(speech.enabled)speech.shape.opening else -1f,mouthWide=if(speech.enabled)speech.shape.width else 0f)
            surface?.requestFrame()
            val now=android.os.SystemClock.elapsedRealtime()
            if(now-powerCheckedAt>=5000){powerCheckedAt=now;powerSaving=power?.isPowerSaveMode==true}
            val active=displayState in setOf("speaking","listening","thinking","connecting","processing")
            val moving=kotlin.math.abs(flightBank)+kotlin.math.abs(flightPitch)+kotlin.math.abs(flightYaw)>.01f || renderer?.performing==true || (!powerSaving && cachedAppearance.temperament!="quiet" && displayState !in setOf("sleeping","muted","asleep"))
            frameClock.schedule(AnimationBudget.delay(active,moving,
                (displayState in setOf("sleeping","muted","asleep") || (cachedAppearance.temperament=="quiet" && !active)),powerSaving))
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
                val r=GhostRenderer { }
                val view=GhostSurface(context,r,{
                    renderReady=false; legacy.visibility=View.VISIBLE
                },{
                    if(surface!=null && !failed) { renderReady=true; recovery.visible(android.os.SystemClock.elapsedRealtime()); legacy.visibility=View.GONE }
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
        if(failed)return
        failed=true
        val delay=recovery.failed(android.os.SystemClock.elapsedRealtime())
        removeCallbacks(retryRenderer)
        if(delay!=null)postDelayed(retryRenderer,delay)
        frameClock.cancel()
        surface?.let { it.setRendering(false); removeView(it) }
        surface=null; renderer=null; paused=true; renderReady=false
        legacy.visibility=View.VISIBLE
    }
    private fun updateRendering() {
        if(!ready) return
        if(failed && isShown && foreground && isAttachedToWindow && recovery.allowed(android.os.SystemClock.elapsedRealtime())) { removeCallbacks(retryRenderer);post(retryRenderer) }
        val draw=surface!=null && isAttachedToWindow && isShown && windowVisibility==View.VISIBLE && foreground && surface?.visibility==View.VISIBLE
        frameClock.cancel()
        if(draw) { surface?.setRendering(true); paused=false; frameClock.schedule(0) }
        else { recovery.hidden(); renderer?.cancelQueuedSwoop(); surface?.setRendering(false); paused=true }
    }
    fun acknowledgeArrival():Boolean {
        if(paused || !isShown || renderer?.requestGreeting()!=true)return false
        surface?.requestFrame();return true
    }
    fun performSwoop():Boolean {
        if(paused || !isShown || renderer?.requestSwoop()!=true)return false
        surface?.requestFrame();return true
    }
    fun performGesture(name:String):Boolean {
        if(paused || !isShown || state !in setOf("idle","ready") || renderer?.requestGesture(name)!=true)return false
        surface?.requestFrame();return true
    }
    fun showGestures(anchor:View=this):Boolean=GhostStyle.gestures(context,anchor,this)
    fun showCharacterOptions(): Boolean = GhostStyle.menu(context,this)
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if(!watching) { activity?.application?.registerActivityLifecycleCallbacks(lifecycle); watching=true }
        updateRendering()
    }
    override fun onDetachedFromWindow() {
        removeCallbacks(retryRenderer)
        recovery.hidden()
        renderer?.cancelQueuedSwoop()
        frameClock.cancel()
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








