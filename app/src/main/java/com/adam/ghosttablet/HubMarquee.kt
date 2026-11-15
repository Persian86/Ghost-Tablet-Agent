package com.adam.ghosttablet

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Marquee owns sign-in, profiles, library and playback; no native credential bridge. */
internal class HubMarquee(context:Context,private val request:()->Unit):FrameLayout(context) {
    private var web:WebView?=null
    private var active=false
    private var address=""
    private var retained=false
    private var generation=0
    private var playing=false
    private var failed=false
    private var clearHistoryOnCommit=false
    private var fullView:View?=null
    private var fullCallback:WebChromeClient.CustomViewCallback?=null
    private val ui=Handler(Looper.getMainLooper())
    val busy:Boolean get()=active && playing
    private val message=Ui.text(context,"Opening Marquee…",20f,Ui.TEXT).apply {gravity=Gravity.CENTER}
    private val retry=Ui.text(context,"Retry",18f,Ui.ACCENT_SOFT).apply {
        gravity=Gravity.CENTER;minHeight=Ui.dp(context,52);isClickable=true;isFocusable=true
        setOnClickListener {if(active){loading();request()}}
    }
    private val status=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(Ui.dp(context,24),Ui.dp(context,20),Ui.dp(context,24),Ui.dp(context,20))
        setBackgroundColor(0xf011101a.toInt());addView(message);addView(retry)
    }
    private val open=Runnable {if(active && isAttachedToWindow)request()}
    private val timeout=Runnable {error("Marquee is taking too long to open. Check its connection and tap Retry.")}
    private val monitor=object:Runnable {
        override fun run(){
            if(!active)return
            val owner=generation
            web?.evaluateJavascript("Array.from(document.querySelectorAll('video,audio')).some(v=>!v.paused&&!v.ended)") {value->
                if(active && generation==owner){playing=value=="true";keepScreenOn=busy}
            }
            ui.postDelayed(this,2000)
        }
    }
    init {setBackgroundColor(Color.BLACK);addView(status,LayoutParams(-2,-2,Gravity.CENTER))}
    fun setActive(value:Boolean,preserveForVoice:Boolean=false) {
        if(value==active){
            if(!value && !preserveForVoice && retained){retained=false;web?.apply {stopLoading();loadUrl("about:blank");onPause()}}
            return
        }
        active=value;generation++;ui.removeCallbacks(monitor);ui.removeCallbacks(timeout);removeCallbacks(open)
        if(value) {
            web?.onResume()
            if(retained && web!=null){
                retained=false;web?.visibility=View.VISIBLE
                web?.evaluateJavascript("(()=>{const a=window.__ghostPausedMedia||[];delete window.__ghostPausedMedia;a.forEach(v=>{if(v.isConnected&&v.paused&&!v.ended)v.play().catch(()=>{});});})()",null)
            }else {loading();post(open)}
            ui.post(monitor)
        }else {
            hideFullscreen();playing=false;keepScreenOn=false
            if(preserveForVoice && address.isNotEmpty() && web!=null){
                retained=true
                web?.evaluateJavascript("(()=>{window.__ghostPausedMedia=Array.from(document.querySelectorAll('video,audio')).filter(v=>!v.paused&&!v.ended);window.__ghostPausedMedia.forEach(v=>v.pause());})()",null)
                web?.onPause()
            }else {retained=false;web?.apply {stopLoading();loadUrl("about:blank");onPause()}}
        }
    }
    fun loading(){failed=false;message.text="Opening Marquee…";retry.visibility=View.GONE;status.visibility=View.VISIBLE;status.bringToFront()}
    fun error(text:String){if(active){ui.removeCallbacks(timeout);failed=true;message.text=text;retry.visibility=View.VISIBLE;status.visibility=View.VISIBLE;status.bringToFront()}}
    fun show(url:String) {
        if(!active)return
        if(!MarqueeLink.valid(url))return error("Set a valid Marquee app address on Ghost Server, then tap Retry.")
        address=url
        val view=web ?: WebView(context).also {v->
            v.settings.javaScriptEnabled=true;v.settings.domStorageEnabled=true
            v.settings.mediaPlaybackRequiresUserGesture=false
            v.settings.allowFileAccess=false;v.settings.allowContentAccess=false
            v.settings.mixedContentMode=android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            v.setBackgroundColor(Color.BLACK)
            v.webViewClient=object:WebViewClient() {
                override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=
                    request.isForMainFrame && !MarqueeLink.sameOrigin(address,request.url.toString())
                override fun onPageCommitVisible(view:WebView,url:String){if(active && !failed && MarqueeLink.sameOrigin(address,url)){
                    ui.removeCallbacks(timeout);status.visibility=View.GONE
                    if(clearHistoryOnCommit){view.clearHistory();clearHistoryOnCommit=false}
                }}
                override fun onReceivedHttpError(view:WebView,request:WebResourceRequest,response:WebResourceResponse){if(request.isForMainFrame)this@HubMarquee.error("Marquee returned an error. Check the app address and sign-in, then tap Retry.")}
                override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError){if(request.isForMainFrame && request.url.toString()!="about:blank")this@HubMarquee.error("Marquee couldn't load. Check its app address and connection, then tap Retry.")}
                override fun onReceivedSslError(view:WebView,handler:android.webkit.SslErrorHandler,error:android.net.http.SslError){handler.cancel();this@HubMarquee.error("Marquee's secure connection could not be verified. Check its certificate.")}
            }
            v.webChromeClient=object:WebChromeClient() {
                override fun onShowCustomView(view:View,callback:CustomViewCallback) {
                    if(!active || fullView!=null){callback.onCustomViewHidden();return}
                    fullView=view;fullCallback=callback;v.visibility=View.GONE
                    addView(view,LayoutParams(-1,-1));keepScreenOn=true
                }
                override fun onHideCustomView(){hideFullscreen()}
            }
            web=v;addView(v,0,LayoutParams(-1,-1))
        }
        loading();clearHistoryOnCommit=true;view.visibility=View.VISIBLE;view.onResume();view.loadUrl(url)
        ui.removeCallbacks(timeout);ui.postDelayed(timeout,30_000)
    }
    private fun hideFullscreen(){
        fullView?.let {removeView(it)};fullView=null
        val callback=fullCallback;fullCallback=null;callback?.onCustomViewHidden()
        web?.visibility=View.VISIBLE;keepScreenOn=busy
    }
    fun back():Boolean {
        if(fullView!=null){hideFullscreen();return true}
        val view=web
        if(active && view!=null && view.canGoBack()){view.goBack();return true}
        return false
    }
    override fun onDetachedFromWindow(){
        setActive(false);ui.removeCallbacks(monitor);ui.removeCallbacks(timeout);removeCallbacks(open)
        web?.let {removeView(it);it.destroy()};web=null;address="";retained=false
        super.onDetachedFromWindow()
    }
}
