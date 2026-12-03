package com.adam.ghosttablet

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * YouTube as a page on the tablet, like Marquee. Plays signed out (Google doesn't allow signing in
 * inside an app's web view). Only YouTube's own pages open here; anything else is refused.
 * The page keeps its place when you leave it, with the video paused.
 */
internal class HubYouTube(context:Context,private val playerChanged:(Boolean)->Unit={}):FrameLayout(context) {
    private var web:WebView?=null
    private var active=false
    private var playing=false
    private var fullView:View?=null
    private var fullCallback:WebChromeClient.CustomViewCallback?=null
    private var pendingPlay=0          // > 0: open the first result of the search that's loading
    var onPlaybackStarted:()->Unit={}
    private val ui=Handler(Looper.getMainLooper())
    val busy:Boolean get()=active && (playing || fullView!=null)
    private val message=Ui.text(context,"Opening YouTube…",20f,Ui.TEXT).apply {gravity=Gravity.CENTER}
    private val retry=Ui.text(context,"Retry",18f,Ui.ACCENT_SOFT).apply {
        gravity=Gravity.CENTER;minHeight=Ui.dp(context,52);isClickable=true;isFocusable=true
        setOnClickListener {web?.reload() ?: load(HOME)}
    }
    private val status=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(Ui.dp(context,24),Ui.dp(context,20),Ui.dp(context,24),Ui.dp(context,20))
        setBackgroundColor(0xf011101a.toInt());addView(message);addView(retry)
    }
    private val monitor=object:Runnable {
        override fun run(){
            if(!active)return
            web?.evaluateJavascript("Array.from(document.querySelectorAll('video')).some(v=>!v.paused&&!v.ended&&v.readyState>2)") {value->
                val was=playing;playing=value=="true";keepScreenOn=busy
                if(playing && !was)onPlaybackStarted()
            }
            ui.postDelayed(this,700)
        }
    }
    init {setBackgroundColor(Color.BLACK);addView(status,LayoutParams(-2,-2,Gravity.CENTER))}

    fun setActive(value:Boolean) {
        if(value==active)return
        active=value;ui.removeCallbacks(monitor)
        if(value){
            if(web==null)load(HOME) else web?.onResume()
            ui.post(monitor)
        }else {
            hideFullscreen();playing=false;keepScreenOn=false
            web?.evaluateJavascript("document.querySelectorAll('video').forEach(v=>v.pause())",null)
            web?.onPause()
        }
    }

    /** Search YouTube; with [play], open the first video it finds. */
    fun search(query:String,play:Boolean) {
        val q=query.trim().take(200)
        if(q.isEmpty()){if(web==null)load(HOME);return}
        pendingPlay=if(play)1 else 0
        load("https://m.youtube.com/results?search_query="+Uri.encode(q))
    }

    private fun load(url:String) {
        val view=web ?: WebView(context).also {v->
            v.settings.javaScriptEnabled=true;v.settings.domStorageEnabled=true
            v.settings.useWideViewPort=true;v.settings.loadWithOverviewMode=true;v.settings.textZoom=100
            v.settings.mediaPlaybackRequiresUserGesture=false
            v.settings.allowFileAccess=false;v.settings.allowContentAccess=false
            v.settings.setSupportMultipleWindows(false)
            v.settings.mixedContentMode=android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            v.setBackgroundColor(Color.BLACK)
            v.webViewClient=object:WebViewClient() {
                override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=
                    request.isForMainFrame && !allowed(request.url)
                override fun onPageCommitVisible(view:WebView,url:String){status.visibility=View.GONE}
                override fun onPageFinished(view:WebView,url:String){if(pendingPlay>0 && url.contains("/results"))playFirst(view)}
                override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError){
                    if(request.isForMainFrame)fail("YouTube couldn't load. Check the tablet's internet connection, then tap Retry.")
                }
                override fun onReceivedSslError(view:WebView,handler:android.webkit.SslErrorHandler,error:android.net.http.SslError){
                    handler.cancel();fail("YouTube's secure connection could not be verified.")
                }
            }
            v.webChromeClient=object:WebChromeClient() {
                override fun onShowCustomView(view:View,callback:CustomViewCallback) {
                    if(!active || fullView!=null){callback.onCustomViewHidden();return}
                    fullView=view;fullCallback=callback;v.visibility=View.GONE
                    addView(view,LayoutParams(-1,-1));keepScreenOn=true;playerChanged(true)
                }
                override fun onHideCustomView(){hideFullscreen()}
            }
            web=v;addView(v,0,LayoutParams(-1,-1))
        }
        message.text="Opening YouTube…";retry.visibility=View.GONE;status.visibility=View.VISIBLE;status.bringToFront()
        view.visibility=View.VISIBLE;if(active)view.onResume();view.loadUrl(url)
    }

    /** YouTube builds its results after the page loads, so look for the first video for a few seconds. */
    private fun playFirst(view:WebView) {
        val attempt=pendingPlay
        if(attempt<=0)return
        if(attempt>20){pendingPlay=0;return}
        view.evaluateJavascript("(()=>{const a=Array.from(document.querySelectorAll('a[href*=\"/watch?v=\"]')).find(e=>e.offsetParent!==null);if(!a)return '';location.href=a.href;return 'ok'})()") {r->
            if(r=="\"ok\"")pendingPlay=0 else {pendingPlay=attempt+1;ui.postDelayed({playFirst(view)},400)}
        }
    }

    private fun fail(text:String){message.text=text;retry.visibility=View.VISIBLE;status.visibility=View.VISIBLE;status.bringToFront()}

    private fun hideFullscreen(){
        val had=fullView!=null
        fullView?.let {removeView(it)};fullView=null
        val callback=fullCallback;fullCallback=null;callback?.onCustomViewHidden()
        web?.visibility=View.VISIBLE;keepScreenOn=busy
        if(had)playerChanged(false)
    }

    fun back():Boolean {
        if(fullView!=null){hideFullscreen();return true}
        val view=web
        if(active && view!=null && view.canGoBack()){view.goBack();return true}
        return false
    }

    override fun onDetachedFromWindow(){
        setActive(false);ui.removeCallbacksAndMessages(null)
        web?.let {removeView(it);it.destroy()};web=null
        super.onDetachedFromWindow()
    }

    companion object {
        const val HOME="https://m.youtube.com/"
        private val HOSTS=setOf("youtube.com","m.youtube.com","www.youtube.com","consent.youtube.com","youtu.be")
        /** Only YouTube's own pages; sign-in, apps and other sites are refused. */
        fun allowed(uri:Uri):Boolean = uri.scheme=="https" && (uri.host ?: "").lowercase() in HOSTS
    }
}
