package com.adam.ghosttablet

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout

/** Native 3D at useful sizes; a matching sheet Ghost for compact/loading views. */
class GhostFace(ctx: Context) : FrameLayout(ctx) {
    var attentionEnabled=true
    private val attention=GhostAttention()
    fun attendTo(x:Float,y:Float) {attention.focus(x,y,android.os.SystemClock.elapsedRealtime());if(!paused)frameClock.schedule(0)}
    fun acknowledgeSpeech() {attention.acknowledge(android.os.SystemClock.elapsedRealtime())}
    var flightBank=0f
    var flightPitch=0f
    var flightYaw=0f
    var state = "idle"
        set(value) { field=value; loadingGhost.state=value; loadingGhost.invalidate() }
    var level = 0f
        set(value) { field=value.coerceIn(0f,1f); loadingGhost.opening=field; loadingGhost.invalidate() }
    var rings = true
    var dressUp = true
    private val loadingGhost=GhostLoadingFace(ctx)
    private var surface: GhostSurface?=null
    private var renderer: GhostRenderer?=null
    private var failed=false
    private val recovery=GhostRecovery()
    private var appearanceAt= -1000L
    private var appearanceRevision= -1
    private var appearanceDressUp=true
    private var cachedAppearance=GhostAppearance()
    private var moodHour=12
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
            loadingGhost.state=displayState
            loadingGhost.opening=if(speech.enabled && speech.shape.active) speech.shape.opening else level
            loadingGhost.mouthWidth=if(speech.enabled && speech.shape.active) speech.shape.width else 0f
            if(loadingGhost.visibility==View.VISIBLE) loadingGhost.invalidate()
            if(renderReady && !failed)recovery.visible(android.os.SystemClock.elapsedRealtime())
            val appearanceNow=android.os.SystemClock.elapsedRealtime()
            if(appearanceNow-appearanceAt>=1000 || appearanceRevision!=GhostStyle.revision || appearanceDressUp!=dressUp){
                cachedAppearance=readAppearance()
                moodHour=java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
                appearanceAt=appearanceNow;appearanceRevision=GhostStyle.revision;appearanceDressUp=dressUp
                updatePreview(minOf(width,height)>=64*resources.displayMetrics.density)
            }
            val pose=attention.sample(appearanceNow,displayState)
            val attentionAllowed=attentionEnabled && renderer?.performing!=true && kotlin.math.abs(flightBank)+kotlin.math.abs(flightPitch)+kotlin.math.abs(flightYaw)<.01f
            renderer?.appearance=cachedAppearance.copy(state=displayState,level=level,bank=flightBank,flightPitch=flightPitch+(if(attentionAllowed)pose.pitch else 0f),flightYaw=flightYaw+(if(attentionAllowed)pose.yaw else 0f),
                mouthOpen=if(speech.enabled)speech.shape.opening else -1f,mouthWide=if(speech.enabled)speech.shape.width else 0f,
                mood=GhostMood.current(appearanceNow,moodHour,displayState))
            surface?.requestFrame()
            val now=android.os.SystemClock.elapsedRealtime()
            if(now-powerCheckedAt>=5000){powerCheckedAt=now;powerSaving=power?.isPowerSaveMode==true}
            val active=displayState in setOf("speaking","listening","thinking","connecting","processing")
            val moving=(attentionEnabled && attention.active(appearanceNow)) || kotlin.math.abs(flightBank)+kotlin.math.abs(flightPitch)+kotlin.math.abs(flightYaw)>.01f || renderer?.performing==true || (!powerSaving && cachedAppearance.temperament!="quiet" && displayState !in setOf("sleeping","muted","asleep"))
            val compact=minOf(width,height)<64*resources.displayMetrics.density
            frameClock.schedule(if(compact)250L else AnimationBudget.delay(active,moving,
                (displayState in setOf("sleeping","muted","asleep") || (cachedAppearance.temperament=="quiet" && !active)),powerSaving))
        }
    }
    init {
        // The current character is visible from construction, before the first
        // measure/size callback. Never attach the retired round orb underneath.
        loadingGhost.visibility=View.VISIBLE
        addView(loadingGhost,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
        ready=true
    }
    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        val large=minOf(w,h)>=64*resources.displayMetrics.density
        if(large && surface==null && !failed) {
            val supports=(context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).deviceConfigurationInfo.reqGlEsVersion>=0x20000
            if(supports) try {
                // Worker reports initialization failures for the active surface.
                val r=GhostRenderer { }
                val view=GhostSurface(context,r,{
                    renderReady=false; updatePlaceholder()
                },{
                    if(surface!=null && !failed) { renderReady=true; recovery.visible(android.os.SystemClock.elapsedRealtime()); updatePlaceholder() }
                },{ fallback() },{ image,appearance ->
                    GhostPreviewFrames.remember(snapshotKey(appearance),image)
                })
                surface=view; renderer=r
                addView(view,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
            } catch(e: Exception) { android.util.Log.w("Ghost3D","Falling back to canvas",e); fallback() }
        }
        surface?.visibility=if(large) View.VISIBLE else View.GONE
        updatePlaceholder()
        updateRendering()
    }
    private fun updatePlaceholder() {
        val large=minOf(width,height)>=64*resources.displayMetrics.density
        // Keep a recognizable white Ghost on top until visible pixels arrive.
        // A black TextureView must never cover the preview underneath it.
        val loading=large && (!renderReady || failed || surface==null)
        loadingGhost.visibility=if(loading || !large) View.VISIBLE else View.INVISIBLE
        if(loading || !large) loadingGhost.bringToFront()
        updatePreview(large)
    }
    private fun readAppearance()=GhostAppearance(accessory=if(dressUp)GhostStyle.accessory(context,Season.accessory()) else "none",
        accent=Season.accent(Ui.ACCENT),season=Season.id(),palette=GhostStyle.palette(context),wisp=GhostStyle.wisp(context),
        translucent=GhostStyle.translucent(context),glasses=dressUp && GhostStyle.glasses(context),bowTie=dressUp && GhostStyle.bowTie(context),temperament=GhostStyle.temperament(context))
    private fun snapshotKey(a:GhostAppearance)=listOf(
        minOf(width,height)>=240*resources.displayMetrics.density,a.accessory,a.accent,a.season,a.palette,
        a.wisp,a.translucent,a.glasses,a.bowTie).joinToString("|")
    private fun updatePreview(large:Boolean) {
        val frame=if(large)GhostPreviewFrames.get(snapshotKey(readAppearance())) else null
        loadingGhost.snapshot=frame
        loadingGhost.mode=GhostPreviewPolicy.mode(large,renderReady,failed,frame!=null)
        loadingGhost.invalidate()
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
        updatePlaceholder()
        updateRendering()
    }
    private fun updateRendering() {
        if(!ready) return
        if(failed && isShown && foreground && isAttachedToWindow && recovery.allowed(android.os.SystemClock.elapsedRealtime())) { removeCallbacks(retryRenderer);post(retryRenderer) }
        val large=minOf(width,height)>=64*resources.displayMetrics.density
        val draw=isAttachedToWindow && isShown && windowVisibility==View.VISIBLE && foreground &&
            (large || loadingGhost.visibility==View.VISIBLE)
        frameClock.cancel()
        if(draw) { surface?.setRendering(true); paused=false; frameClock.schedule(0) }
        else { recovery.hidden(); renderer?.cancelQueuedSwoop(); surface?.setRendering(false); paused=true }
    }
    override fun onLayout(changed:Boolean,left:Int,top:Int,right:Int,bottom:Int) {
        super.onLayout(changed,left,top,right,bottom)
        // The TextureView can be created in onSizeChanged, after the parent's
        // measure pass. Do not wait for another size change to size its layers.
        val w=(right-left).coerceAtLeast(0)
        val h=(bottom-top).coerceAtLeast(0)
        val ws=View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY)
        val hs=View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY)
        for(i in 0 until childCount) {
            val child=getChildAt(i)
            if(child.measuredWidth!=w || child.measuredHeight!=h) child.measure(ws,hs)
            child.layout(0,0,w,h)
        }
        updateRendering()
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




/** Compact and immediate preview: the current sheet body, curled tip and blue eyes. */
private class GhostLoadingFace(context: Context) : View(context) {
    var mode=GhostPreviewPolicy.Mode.LOADING
    var snapshot:Bitmap?=null
    var state="idle"
    var opening=0f
    var mouthWidth=0f
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds=RectF()
    private val shading=LinearGradient(10f,20f,90f,85f,
        intArrayOf(Color.WHITE,Color.rgb(247,246,251),Color.rgb(202,201,217)),
        floatArrayOf(0f,.55f,1f),Shader.TileMode.CLAMP)
    private val glass=LinearGradient(12f,8f,86f,96f,
        intArrayOf(Color.rgb(58,64,140),Color.rgb(28,25,66),Color.rgb(92,36,104)),
        floatArrayOf(0f,.55f,1f),Shader.TileMode.CLAMP)
    private val cloth=Path().apply {
        moveTo(18f,78f)
        cubicTo(9f,70f,0f,64f,8f,59f)
        cubicTo(20f,53f,27f,52f,29f,37f)
        cubicTo(30f,16f,41f,12f,49f,13f)
        cubicTo(58f,14f,58f,4f,53f,4f)
        cubicTo(68f,1f,71f,22f,71f,37f)
        cubicTo(73f,52f,80f,53f,92f,59f)
        cubicTo(100f,64f,91f,70f,82f,78f)
        lineTo(79f,91f)
        cubicTo(74f,79f,71f,79f,66f,90f)
        cubicTo(60f,100f,56f,83f,50f,85f)
        cubicTo(44f,83f,40f,100f,34f,90f)
        cubicTo(29f,79f,26f,79f,21f,91f)
        close()
    }
    private val smile=Path().apply {
        moveTo(45f,57f); quadTo(50f,60f,55f,57f)
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if(mode==GhostPreviewPolicy.Mode.HIDDEN)return
        if(mode==GhostPreviewPolicy.Mode.SNAPSHOT) {
            snapshot?.let { frame ->
                paint.shader=null;paint.style=Paint.Style.FILL;paint.color=Color.WHITE;paint.isFilterBitmap=true
                bounds.set(0f,0f,width.toFloat(),height.toFloat())
                canvas.drawBitmap(frame,null,bounds,paint)
            }
            return
        }
        if(mode==GhostPreviewPolicy.Mode.LOADING) {
            paint.shader=null;paint.style=Paint.Style.FILL;paint.color=Color.rgb(184,166,255)
            val size=minOf(width,height).toFloat()
            for(n in -1..1)canvas.drawCircle(width*.5f+n*size*.055f,height*.5f,size*.012f,paint)
            return
        }
        val size=minOf(width,height)*.84f
        canvas.save()
        canvas.translate((width-size)/2f,(height-size)/2f)
        canvas.scale(size/100f,size/100f)
        paint.style=Paint.Style.FILL
        paint.color=Color.WHITE
        val galaxy=GhostStyle.palette(context)=="galaxy"
        paint.shader=if(galaxy)glass else shading
        canvas.drawPath(cloth,paint)
        paint.shader=null
        if(galaxy) {
            paint.style=Paint.Style.STROKE;paint.strokeWidth=1.1f;paint.color=Color.rgb(150,150,214)
            canvas.drawPath(cloth,paint);paint.style=Paint.Style.FILL
        }
        paint.color=Color.rgb(222,220,233)
        canvas.drawOval(32f,32f,47f,50f,paint)
        canvas.drawOval(53f,32f,68f,50f,paint)
        paint.color=Color.WHITE
        canvas.drawOval(33f,32f,47f,49f,paint)
        canvas.drawOval(53f,32f,67f,49f,paint)
        paint.color=Color.rgb(62,152,220)
        canvas.drawOval(36f,35f,46f,48f,paint)
        canvas.drawOval(54f,35f,64f,48f,paint)
        paint.color=Color.rgb(10,27,45)
        canvas.drawOval(39f,37f,45f,47f,paint)
        canvas.drawOval(55f,37f,61f,47f,paint)
        paint.color=Color.WHITE
        canvas.drawCircle(40f,38f,1.8f,paint)
        canvas.drawCircle(56f,38f,1.8f,paint)
        paint.color=Color.rgb(243,164,189)
        canvas.drawOval(29f,51f,39f,54f,paint)
        canvas.drawOval(61f,51f,71f,54f,paint)
        paint.color=Color.BLACK
        paint.style=Paint.Style.STROKE
        paint.strokeWidth=1.2f
        paint.strokeCap=Paint.Cap.ROUND
        if(state=="speaking") {
            paint.style=Paint.Style.FILL
            val half=3.5f+mouthWidth.coerceIn(-1f,1f)
            canvas.drawOval(50f-half,57f,50f+half,58f+opening.coerceIn(0f,1f)*6f,paint)
        } else canvas.drawPath(smile,paint)
        canvas.restore()
    }
}

/** At most two recent avatar-only frames; style changes invalidate old identities. */
private object GhostPreviewFrames {
    private val frames=LinkedHashMap<String,Bitmap>()
    fun get(key:String)=frames[key]
    fun remember(key:String,image:Bitmap) {
        frames.remove(key)
        frames[key]=image
        while(frames.size>2)frames.remove(frames.keys.first())
        // Views may still be drawing an evicted frame. Let GC own its lifetime.
    }
}








