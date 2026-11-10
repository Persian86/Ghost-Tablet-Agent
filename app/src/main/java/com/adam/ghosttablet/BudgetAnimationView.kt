package com.adam.ghosttablet

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.view.View

/** A single cancellable redraw, suspended when hidden, detached or unfocused. */
open class BudgetAnimationView(ctx:Context):View(ctx) {
    private var initialized=false
    private val redraw=Runnable {if(canAnimate())invalidate()}
    private val power=ctx.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private var checkedAt= -5000L
    private var saving=false
    protected fun powerSaving():Boolean {
        val now=SystemClock.elapsedRealtime()
        if(now-checkedAt>=5000){checkedAt=now;saving=power?.isPowerSaveMode==true}
        return saving
    }
    private fun canAnimate()=isAttachedToWindow && isShown && windowVisibility==VISIBLE && hasWindowFocus()
    protected fun nextFrame(delay:Long) {
        removeCallbacks(redraw)
        if(canAnimate())postDelayed(redraw,delay)
    }
    init {initialized=true}
    private fun refresh(){if(!initialized)return;removeCallbacks(redraw);if(canAnimate())invalidate()}
    override fun onAttachedToWindow(){super.onAttachedToWindow();refresh()}
    override fun onDetachedFromWindow(){removeCallbacks(redraw);super.onDetachedFromWindow()}
    override fun onWindowVisibilityChanged(visibility:Int){super.onWindowVisibilityChanged(visibility);refresh()}
    override fun onVisibilityChanged(changedView:View,visibility:Int){super.onVisibilityChanged(changedView,visibility);refresh()}
    override fun onWindowFocusChanged(hasWindowFocus:Boolean){super.onWindowFocusChanged(hasWindowFocus);refresh()}
}
