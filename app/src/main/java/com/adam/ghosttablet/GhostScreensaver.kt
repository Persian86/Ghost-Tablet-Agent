package com.adam.ghosttablet

import android.content.Context
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import kotlin.math.*

/** In-app idle scene: flying Ghost with a moving, upright clock and hint. */
internal class GhostScreensaver(context: Context, onWake: () -> Unit) : FrameLayout(context) {
    private val stage=FrameLayout(context)
    private val ghost=GhostFace(context).apply { rings=false; contentDescription="Ghost screensaver" }
    private val clock=TextClock(context).apply {
        format12Hour="h:mm a"; format24Hour="HH:mm"
        textSize=24f; gravity=Gravity.CENTER
    }
    private val hint=TextView(context).apply {
        text="Tap anywhere to return"; textSize=13f; gravity=Gravity.CENTER
    }
    private val power=context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
    private var active=false
    private var built=false
    private var started=0L
    private fun dp(value: Int)=(value*resources.displayMetrics.density).toInt()
    private val flightClock:GhostFrameClock=GhostFrameClock { step.run() }
    private val step=object : Runnable {
        override fun run() {
            if(!active || !isAttachedToWindow || !isShown || windowVisibility!=View.VISIBLE) return
            val t=(SystemClock.elapsedRealtime()-started)/1000f
            val margin=dp(20).toFloat()
            val spanX=(width-stage.width-2*margin).coerceAtLeast(0f)
            val spanY=(height-stage.height-2*margin).coerceAtLeast(0f)
            val flight=GhostFlight.frame(t)
            stage.translationX=margin+spanX*flight.x
            stage.translationY=margin+spanY*flight.y
            ghost.flightBank=flight.bank
            ghost.flightPitch=flight.pitch
            ghost.flightYaw=flight.yaw
            ghost.scaleX=flight.scale; ghost.scaleY=flight.scale
            setBackgroundColor(Ui.BG)
            clock.setTextColor(Season.soft(Ui.TEXT2))
            hint.setTextColor(Ui.DIM)
            flightClock.schedule(AnimationBudget.delay(false,moving=true,saving=power?.isPowerSaveMode==true))
        }
    }
    init {
        setBackgroundColor(Ui.BG)
        contentDescription="Ghost screensaver. Tap to return to the dashboard"
        isFocusable=true
        setOnClickListener { onWake() }
        addView(stage)
        stage.addView(ghost)
        val words=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
        words.addView(clock,LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,dp(34)))
        words.addView(hint,LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,dp(24)))
        stage.addView(words,LayoutParams(LayoutParams.MATCH_PARENT,dp(58),Gravity.BOTTOM))
        addView(SeasonParticles(context),LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
        built=true
    }
    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        val size=minOf(dp(360),(min(w,h)*.48f).toInt()).coerceAtLeast(1)
        stage.layoutParams=LayoutParams(size,size+dp(58))
        ghost.layoutParams=LayoutParams(size,size)
        restart()
    }
    fun setActive(value: Boolean) {
        active=value
        if(value) { started=SystemClock.elapsedRealtime(); ghost.state="idle"; ghost.level=0f }
        visibility=if(value) View.VISIBLE else View.GONE
        restart()
    }
    private fun restart() { if(!built) return; flightClock.cancel(); if(active && isAttachedToWindow && isShown && windowVisibility==View.VISIBLE) flightClock.schedule(0) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); restart() }
    override fun onDetachedFromWindow() { flightClock.cancel(); super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); restart() }
}




