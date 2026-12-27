package com.adam.ghosttablet

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout

/** Reserves its own layout space; never overlays the floor plan, cameras or Ghost. */
internal class HubHealthPanel(context:Context,private val retry:()->Unit,private val settings:()->Unit):LinearLayout(context) {
    var playback=false
        set(value){field=value;render()}
    private var connection=ConnectionHealth()
    private val savedHome=SavedHome()
    private var homeVisible=true
    private val linkText=Ui.text(context,"",14f,Ui.TEXT).apply {maxLines=3}
    private val actionText=Ui.text(context,"",14f,Ui.TEXT).apply {maxLines=4}
    private val retryButton=Ui.text(context,"Retry",14f,Ui.ACCENT_SOFT).apply {
        gravity=Gravity.CENTER;minWidth=Ui.dp(context,88);minimumHeight=Ui.dp(context,48)
        isClickable=true;isFocusable=true;setOnClickListener {if(connection.phase=="signin")settings() else retry()}
    }
    private val dismiss=Ui.text(context,"Dismiss",14f,Ui.ACCENT_SOFT).apply {
        gravity=Gravity.CENTER;minWidth=Ui.dp(context,88);minimumHeight=Ui.dp(context,48)
        isClickable=true;isFocusable=true;setOnClickListener {CompanionActions.state.dismiss();render()}
    }
    private val linkRow=LinearLayout(context).apply {
        gravity=Gravity.CENTER_VERTICAL;addView(linkText,LayoutParams(0,-2,1f));addView(retryButton,LayoutParams(-2,-2))
    }
    private val actionRow=LinearLayout(context).apply {
        gravity=Gravity.CENTER_VERTICAL;addView(actionText,LayoutParams(0,-2,1f));addView(dismiss,LayoutParams(-2,-2))
    }
    private val tick=object:Runnable {override fun run(){render()}}
    init {
        orientation=VERTICAL;setPadding(Ui.dp(context,14),Ui.dp(context,4),Ui.dp(context,4),Ui.dp(context,4))
        background=FrostedUi.glass(context,16);addView(linkRow,LayoutParams(-1,-2));addView(actionRow,LayoutParams(-1,-2))
        actionText.accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        visibility=GONE
    }
    fun connection(value:ConnectionHealth){connection=value;render()}
    fun home(saved:Boolean){savedHome.set(saved,android.os.SystemClock.elapsedRealtime());render()}
    fun page(home:Boolean){homeVisible=home;render()}
    fun render() {
        removeCallbacks(tick)
        if(playback){visibility=GONE;return}
        val now=android.os.SystemClock.elapsedRealtime()
        val problem=connection.phase!="online"
        val old=if(homeVisible)savedHome.message(now) else null
        val showHome=old!=null
        linkRow.visibility=if(problem || showHome)VISIBLE else GONE
        linkText.text=if(problem)connection.message(now) else old.orEmpty()
        retryButton.text=if(connection.phase=="signin")"Settings" else if(connection.phase=="approval")"Check again" else "Retry"
        val receipt=CompanionActions.state.snapshot(now)
        actionRow.visibility=if(receipt!=null)VISIBLE else GONE
        val text=receipt?.let {"${it.label} · ${it.title}\n${it.detail}"} ?: ""
        if(actionText.text.toString()!=text)actionText.text=text
        actionText.setTextColor(if(receipt?.phase=="confirmed")Ui.OK else Ui.TEXT)
        actionText.contentDescription=actionText.text
        visibility=if(problem || showHome || receipt!=null)VISIBLE else GONE
        if(visibility==VISIBLE && isAttachedToWindow && windowVisibility==VISIBLE)postDelayed(tick,1000)
    }
    override fun onAttachedToWindow(){super.onAttachedToWindow();render()}
    override fun onWindowVisibilityChanged(value:Int){
        super.onWindowVisibilityChanged(value)
        if(value==VISIBLE && isAttachedToWindow)post(tick) else removeCallbacks(tick)
    }
    override fun onDetachedFromWindow(){removeCallbacks(tick);super.onDetachedFromWindow()}
}
