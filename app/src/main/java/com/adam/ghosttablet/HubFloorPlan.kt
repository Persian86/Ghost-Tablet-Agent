package com.adam.ghosttablet

import android.app.AlertDialog
import android.content.Context
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import org.json.JSONObject

internal object HubFloorPlanSettings {
    private fun prefs(c:Context)=c.getSharedPreferences("ghost_hub_floorplan",Context.MODE_PRIVATE)
    fun url(c:Context)=prefs(c).getString("url","").orEmpty()
    fun valid(value:String):Boolean = try {
        val u=Uri.parse(value)
        u.scheme in listOf("http","https") && !u.host.isNullOrBlank() && u.userInfo==null &&
            u.queryParameterNames.none {it.lowercase() in setOf("token","access_token","auth_token","password")}
    }catch(_:Exception){false}
    fun edit(c:Context) {
        val box=EditText(c).apply {setText(url(c));hint="Home Assistant floor-plan dashboard URL";inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI;setSingleLine()}
        val dialog=AlertDialog.Builder(c).setTitle("Home Assistant floor plan").setMessage("Paste the dashboard address for your floor plan. Sign in normally on the Home Assistant page; do not put passwords or tokens in this address.")
            .setView(box).setPositiveButton("Save",null).setNeutralButton("Clear") {_,_->prefs(c).edit().remove("url").apply()}.setNegativeButton("Cancel",null).create()
        dialog.setOnShowListener {dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val value=box.text.toString().trim()
            if(!valid(value))box.error="Enter a complete http:// or https:// dashboard address without credentials"
            else {prefs(c).edit().putString("url",value).apply();dialog.dismiss()}
        }};dialog.show()
    }
}

/** The user's actual HA dashboard; no invented floor plan or injected credentials. */
internal class HubFloorPlan(context:Context,private val settings:()->Unit):FrameLayout(context) {
    private var web:WebView?=null
    private var loaded=""
    private var active=false
    private val kioskScript by lazy {context.assets.open("ghost-floorplan-kiosk.js").bufferedReader().use {it.readText()}}
    // HA uses client-side navigation after login. That does not reliably trigger
    // onPageFinished, so keep a small, idempotent bootstrap active while visible.
    private val fullscreen=object:Runnable {
        override fun run() {
            if(!active || !isAttachedToWindow)return
            web?.let {applyFullscreen(it)}
            postDelayed(this,1500)
        }
    }
    private fun applyFullscreen(view:WebView) {
        if(active && loaded.isNotBlank())
            view.evaluateJavascript(kioskScript.replace("__GHOST_DASHBOARD_URL__",JSONObject.quote(loaded)),null)
    }
    private val empty=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(Ui.dp(context,24),Ui.dp(context,24),Ui.dp(context,24),Ui.dp(context,24))
        addView(Ui.text(context,"Home Assistant floor plan",26f,Ui.TEXT,Ui.MEDIUM))
        addView(Ui.text(context,"Add your floor-plan dashboard address in Settings → Home Assistant. Then sign in here with your normal Home Assistant account.",17f,Ui.TEXT2).apply {gravity=Gravity.CENTER})
        addView(Ui.text(context,"Open Settings",18f,Ui.ACCENT_SOFT).apply {minHeight=Ui.dp(context,56);gravity=Gravity.CENTER;isClickable=true;isFocusable=true;setOnClickListener {settings()}})
    }
    init {addView(empty,LayoutParams(-1,-1))}
    fun setActive(value:Boolean) {
        val entering=value && !active
        active=value
        removeCallbacks(fullscreen)
        if(!value){web?.onPause();return}
        val url=HubFloorPlanSettings.url(context)
        if(!HubFloorPlanSettings.valid(url)){web?.visibility=View.GONE;empty.visibility=View.VISIBLE;return}
        empty.visibility=View.GONE
        val view=web ?: WebView(context).also {v->
            v.settings.javaScriptEnabled=true;v.settings.domStorageEnabled=true
            v.settings.allowFileAccess=false;v.settings.allowContentAccess=false
            v.settings.mixedContentMode=android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            v.webViewClient=object:WebViewClient() {
                override fun onPageFinished(view:WebView,url:String) {
                    applyFullscreen(view)
                }
                override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean {
                    val target=request.url;val origin=Uri.parse(loaded)
                    return target.scheme!=origin.scheme || target.host!=origin.host || target.port!=origin.port || target.userInfo!=null
                }
            }
            web=v;addView(v,LayoutParams(-1,-1))
        }
        view.visibility=View.VISIBLE;view.onResume()
        val currentPath=Uri.parse(view.url.orEmpty()).path.orEmpty().trimEnd('/')
        val authenticating=currentPath.startsWith("/auth/") || currentPath.startsWith("/onboarding")
        if(url!=loaded || (entering && !authenticating && currentPath.isNotEmpty() && currentPath!=Uri.parse(url).path.orEmpty().trimEnd('/'))) {
            loaded=url;view.loadUrl(url)
        }else applyFullscreen(view)
        if(isAttachedToWindow)postDelayed(fullscreen,1500)
    }
    override fun onAttachedToWindow(){super.onAttachedToWindow();if(active)setActive(true)}
    override fun onDetachedFromWindow(){removeCallbacks(fullscreen);web?.let {removeView(it);it.destroy()};web=null;loaded="";super.onDetachedFromWindow()}
}
