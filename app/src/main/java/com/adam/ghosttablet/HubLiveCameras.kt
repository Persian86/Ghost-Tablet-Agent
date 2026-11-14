package com.adam.ghosttablet

import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Keeps the authenticated all-camera viewer inside the swipeable hub. */
internal class HubLiveCameras(context:Context,private val request:()->Unit):FrameLayout(context) {
    private var web:WebView?=null
    private var active=false
    private var pageFailed=false
    private var currentLink=""
    private var scheduled=false
    private val ui=Handler(Looper.getMainLooper())
    private val message=Ui.text(context,"Opening all cameras live…",18f,Ui.TEXT).apply {gravity=Gravity.CENTER}
    private val retry=Ui.text(context,"Retry",17f,Ui.ACCENT_SOFT).apply {
        gravity=Gravity.CENTER;minHeight=Ui.dp(context,52);isClickable=true;isFocusable=true
        setOnClickListener {reload()}
    }
    private val status=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(Ui.dp(context,24),Ui.dp(context,20),Ui.dp(context,24),Ui.dp(context,20))
        setBackgroundColor(0xee11101a.toInt());addView(message);addView(retry)
    }
    private val fetch=Runnable {
        scheduled=false
        if(active && isAttachedToWindow)request()
    }
    private val expire=Runnable {
        if(active){stopStream();error("Live view paused after ten minutes. Tap Retry to reopen.")}
    }
    init {setBackgroundColor(Color.BLACK);addView(status,LayoutParams(-2,-2,Gravity.CENTER))}
    fun setActive(value:Boolean) {
        if(active==value)return
        active=value
        if(value)reload() else {removeCallbacks(fetch);scheduled=false;ui.removeCallbacks(expire);stopStream()}
    }
    fun reload() {
        if(!active || scheduled)return
        loading();scheduled=true
        // Defer until the parent has assigned its HubPages instance and attached.
        post(fetch)
    }
    fun loading() {if(active){pageFailed=false;message.text="Opening all cameras live…";retry.visibility=View.GONE;status.visibility=View.VISIBLE;status.bringToFront()}}
    fun error(text:String) {if(active){pageFailed=true;message.text=text;retry.visibility=View.VISIBLE;status.visibility=View.VISIBLE;status.bringToFront()}}
    fun show(path:String) {
        if(!active)return
        val base=ServerApi(context).base
        val url=HubCameraLink.resolve(base,path) ?: return error("The live camera link was invalid. Tap Retry to try again.")
        val view=web ?: WebView(context).also {v->
            v.settings.javaScriptEnabled=true;v.settings.domStorageEnabled=true
            v.settings.mediaPlaybackRequiresUserGesture=false
            v.settings.allowFileAccess=false;v.settings.allowContentAccess=false
            v.setBackgroundColor(Color.BLACK)
            v.webViewClient=object:WebViewClient() {
                override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=!HubCameraLink.sameOrigin(ServerApi(context).base,request.url.toString())
                // MJPEG images never finish downloading. Dismiss the shell loader
                // once the document is visible instead of waiting for every feed.
                override fun onPageCommitVisible(view:WebView,url:String){if(active && !pageFailed && url==currentLink)status.visibility=View.GONE}
                override fun onPageFinished(view:WebView,url:String){if(active && !pageFailed && url==currentLink)status.visibility=View.GONE}
                override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError){if(request.isForMainFrame)this@HubLiveCameras.error("Could not load the live camera view. Tap Retry.")}
                override fun onReceivedSslError(view:WebView,handler:android.webkit.SslErrorHandler,error:android.net.http.SslError) {
                    val certificate=if(Build.VERSION.SDK_INT>=29)error.certificate.x509Certificate else null
                    if(certificate!=null && Tls.on() && Tls.sha256(certificate)==Tls.pin && HubCameraLink.sameOrigin(ServerApi(context).base,error.url))handler.proceed()
                    else {handler.cancel();this@HubLiveCameras.error("The camera server certificate could not be verified.")}
                }
            }
            web=v;addView(v,0,LayoutParams(-1,-1))
        }
        loading();currentLink=url;view.onResume();view.loadUrl(url)
        ui.removeCallbacks(expire);ui.postDelayed(expire,10*60_000L)
    }
    private fun stopStream(){currentLink="";web?.apply {stopLoading();loadUrl("about:blank");onPause()}}
    override fun onDetachedFromWindow() {
        removeCallbacks(fetch);scheduled=false;ui.removeCallbacks(expire);stopStream()
        web?.let {removeView(it);it.destroy()};web=null;active=false
        super.onDetachedFromWindow()
    }
}
