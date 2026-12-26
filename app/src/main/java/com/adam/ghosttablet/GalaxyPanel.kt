package com.adam.ghosttablet

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlin.math.min

/**
 * Everything that opens over the Galaxy screen: a card in the middle, or the whole screen. It closes by itself when nobody
 * has touched it for a few minutes, and gets out of the way when Ghost is talking, a timer rings or someone's at the door.
 */
internal class GalaxyPanel(ctx:Context,private val whole:Boolean=false):Dialog(ctx,if(whole)android.R.style.Theme_Black_NoTitleBar else 0) {
    private val clock=Handler(Looper.getMainLooper())
    private val leave=Runnable {if(isShowing)dismiss()}
    private val owner=ctx as? LifecycleOwner
    private val gone=object:DefaultLifecycleObserver {override fun onDestroy(owner:LifecycleOwner){dismiss()}}

    init {if(!whole)requestWindowFeature(Window.FEATURE_NO_TITLE)}

    /** Put [content] up. [widthDp] is for a card; it never gets wider than the screen. */
    fun open(content:View,widthDp:Int=0) {
        setContentView(content)
        val w=window ?: return
        if(whole) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT)
            WindowCompat.setDecorFitsSystemWindows(w,false)
            // A wall tablet hides Android's bars; its pages do too.
            val bars=(context as? android.app.Activity ?: ownerOf(context))?.window?.decorView?.let {ViewCompat.getRootWindowInsets(it)}?.isVisible(WindowInsetsCompat.Type.statusBars())
            if(bars==false)WindowInsetsControllerCompat(w,w.decorView).apply {
                hide(WindowInsetsCompat.Type.systemBars());systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
            ViewCompat.setOnApplyWindowInsetsListener(content) {v,all->
                val i=all.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
                v.setPadding(i.left,i.top,i.right,i.bottom);all
            }
        }else {
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(min((context.resources.displayMetrics.widthPixels*.94f).toInt(),Ui.dp(context,widthDp)),-2)
        }
        show()
    }
    private tailrec fun ownerOf(c:Context):android.app.Activity?=when(c) {is android.app.Activity->c;is android.content.ContextWrapper->ownerOf(c.baseContext);else->null}

    override fun onStart() {super.onStart();shown+=this;owner?.lifecycle?.addObserver(gone);stay()}
    override fun onStop() {super.onStop();shown-=this;owner?.lifecycle?.removeObserver(gone);clock.removeCallbacks(leave)}
    private fun stay() {clock.removeCallbacks(leave);clock.postDelayed(leave,ALONE)}
    override fun dispatchTouchEvent(e:MotionEvent):Boolean {stay();return super.dispatchTouchEvent(e)}
    override fun dispatchKeyEvent(e:KeyEvent):Boolean {stay();return super.dispatchKeyEvent(e)}

    companion object {
        private const val ALONE=4*60_000L
        private val shown=LinkedHashSet<GalaxyPanel>()
        /** The sheet that's up was asked for out loud, so Ghost talking about it doesn't close it. */
        var asked=false
        /** Ghost started listening or talking. */
        fun closeAll() {if(!asked)closeNow()}
        /** Something more important needs the screen. */
        fun closeNow() {asked=false;shown.toList().forEach {it.dismiss()}}
    }
}
