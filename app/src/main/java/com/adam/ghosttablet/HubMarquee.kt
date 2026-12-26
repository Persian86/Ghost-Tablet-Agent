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
internal class HubMarquee(context:Context,private val request:()->Unit,private val playerChanged:(Boolean)->Unit={}):FrameLayout(context) {
    private var web:WebView?=null
    private var active=false
    private var address=""
    private var retained=false
    var preparing=false;private set
    private var voiceEpoch=0
    private var generation=0
    private var playing=false
    var onPlaybackStarted:()->Unit={}
    private var playerOpen=false
    private fun player(value:Boolean){if(playerOpen!=value){playerOpen=value;playerChanged(value)}}
    private var failed=false
    private var clearHistoryOnCommit=false
    private var fullView:View?=null
    private var fullCallback:WebChromeClient.CustomViewCallback?=null
    private val ui=Handler(Looper.getMainLooper())
    val busy:Boolean get()=active && (playing || playerOpen)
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
            web?.evaluateJavascript("JSON.stringify({playing:Array.from(document.querySelectorAll('video,audio')).some(v=>!v.paused&&!v.ended),player:!!document.querySelector('.player')})") {value->
                if(active && generation==owner){
                    val state=try {org.json.JSONObject(org.json.JSONTokener(value).nextValue() as String)}catch(_:Exception){null}
                    val wasPlaying=playing
                    playing=state?.optBoolean("playing")==true;player(state?.optBoolean("player")==true);keepScreenOn=busy
                    if(playing && !wasPlaying)onPlaybackStarted()
                    if(!playing && wasPlaying && limitWaiting)applyLimit()
                }
            }
            ui.postDelayed(this,500)
        }
    }
    init {setBackgroundColor(Color.BLACK);addView(status,LayoutParams(-2,-2,Gravity.CENTER))}
    fun openLibrary(){setActive(false)}
    fun setActive(value:Boolean,preserveForVoice:Boolean=false) {
        if(value==active){
            if(!value && !preserveForVoice && (retained || preparing)){preparing=false;voiceEpoch++;retained=false;web?.apply {stopLoading();loadUrl("about:blank");onPause()}}
            return
        }
        active=value;generation++;ui.removeCallbacks(monitor);ui.removeCallbacks(timeout);removeCallbacks(open)
        if(value) {
            web?.onResume()
            if(retained && web!=null){
                retained=false;web?.visibility=View.VISIBLE
                web?.evaluateJavascript("(()=>{if(window.GhostMarquee){window.GhostMarquee.release();return;}const a=window.__ghostPausedMedia||[];delete window.__ghostPausedMedia;a.forEach(v=>{if(v.isConnected&&v.paused&&!v.ended)v.play().catch(()=>{});});})()",null)
            }else {loading();post(open)}
            ui.post(monitor)
        }else {
            hideFullscreen();player(false);playing=false;keepScreenOn=false
            if(preserveForVoice && address.isNotEmpty() && web!=null){
                retained=true
                web?.evaluateJavascript("(()=>{if(window.GhostMarquee){window.GhostMarquee.hold();return;}window.__ghostPausedMedia=Array.from(document.querySelectorAll('video,audio')).filter(v=>!v.paused&&!v.ended);window.__ghostPausedMedia.forEach(v=>v.pause());})()",null)
                web?.onPause()
            }else {preparing=false;voiceEpoch++;retained=false;web?.apply {stopLoading();loadUrl("about:blank");onPause()}}
        }
    }
    private var limit:Int?=null
    private var limitWaiting=false
    /** Child safety: the highest rating this screen may show. Marquee reads it from this cookie on every request. */
    private fun mark(url:String) {
        val jar=android.webkit.CookieManager.getInstance();jar.setAcceptCookie(true)
        jar.setCookie(url,if(limit==null)"mq_limit=; Path=/; Max-Age=0" else "mq_limit=$limit; Path=/; HttpOnly; SameSite=Lax; Max-Age=31536000")
        jar.flush()
    }
    fun childSafety(s:ChildSafe.State) {
        if(s.rating==limit && !limitWaiting)return
        limit=s.rating
        if(web==null || address.isEmpty())return
        // A film an adult started carries on when Ghost merely loses sight of them. A child arriving stops it.
        if(s.level=="G" && s.why!="child" && playing){limitWaiting=true;return}
        applyLimit()
    }
    private fun applyLimit() {
        limitWaiting=false;mark(address)
        web?.evaluateJavascript("window.GhostMarquee&&window.GhostMarquee.limitChanged?(window.GhostMarquee.limitChanged(),'ok'):'old'") {r->
            if(r!="\"ok\"" && limit!=null){web?.loadUrl("about:blank");if(active){loading();request()}}
        }
    }
    fun loading(){failed=false;message.text="Opening Marquee…";retry.visibility=View.GONE;status.visibility=View.VISIBLE;status.bringToFront()}
    fun error(text:String){if(active || preparing){ui.removeCallbacks(timeout);failed=true;message.text=text;retry.visibility=View.VISIBLE;status.visibility=View.VISIBLE;status.bringToFront()}}
    fun show(url:String) {
        if(!active && !preparing)return
        if(!MarqueeLink.valid(url))return error("Set a valid Marquee app address on Ghost Server, then tap Retry.")
        address=url;limitWaiting=false;mark(url)
        player(false);playing=false
        val view=web ?: WebView(context).also {v->
            v.settings.javaScriptEnabled=true;v.settings.domStorageEnabled=true
            v.settings.useWideViewPort=true;v.settings.loadWithOverviewMode=true;v.settings.textZoom=100
            v.settings.mediaPlaybackRequiresUserGesture=false
            v.settings.allowFileAccess=false;v.settings.allowContentAccess=false
            v.settings.mixedContentMode=android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            v.setBackgroundColor(Color.BLACK)
            v.webViewClient=object:WebViewClient() {
                override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=
                    request.isForMainFrame && !MarqueeLink.sameOrigin(address,request.url.toString())
                override fun doUpdateVisitedHistory(view:WebView,url:String,isReload:Boolean){
                    if(active && MarqueeLink.sameOrigin(address,url))player(android.net.Uri.parse(url).fragment?.startsWith("/play/")==true)
                }
                override fun onPageCommitVisible(view:WebView,url:String){if((active || preparing) && !failed && MarqueeLink.sameOrigin(address,url)){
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
                    fullView=view;fullCallback=callback;v.visibility=View.GONE;player(true)
                    addView(view,LayoutParams(-1,-1));keepScreenOn=true
                }
                override fun onHideCustomView(){hideFullscreen()}
            }
            web=v;addView(v,0,LayoutParams(-1,-1))
        }
        loading();clearHistoryOnCommit=true;view.visibility=View.VISIBLE;view.onResume();view.loadUrl(url)
        ui.removeCallbacks(timeout);ui.postDelayed(timeout,30_000)
    }
    fun cancelVoice(tokens:List<String>) {
        if(web!=null && MarqueeLink.sameOrigin(address,web?.url ?: ""))
            web?.evaluateJavascript("window.GhostMarquee?.cancel("+org.json.JSONArray(tokens).toString()+")",null)
    }
    fun voiceRequest(request:MarqueeVoiceBridge.Request,onConfirmed:()->Boolean) {
        val action=request.args.optString("action")
        if(action !in setOf("prepare","confirm")){request.fail("Unknown player request.");return}
        if(preparing){request.fail("Another player request is still being prepared.");return}
        preparing=true;val epoch=++voiceEpoch
        val deadline=android.os.SystemClock.elapsedRealtime()+if(action=="prepare")14500L else 3000L
        if(action=="prepare") {
            retained=true;web?.onResume()
            if(web==null || !MarqueeLink.sameOrigin(address,web?.url ?: ""))this.request()
        }
        fun poll() {
            if(epoch!=voiceEpoch || !request.valid()) {
                preparing=false;cancelVoice(listOf(request.token));request.fail("This voice request has ended.");return
            }
            if(android.os.SystemClock.elapsedRealtime()>deadline || failed) {
                preparing=false;cancelVoice(listOf(request.token));request.fail("Marquee is not ready. Open its page and sign in, or update Marquee.");return
            }
            val view=web
            if(view==null || !MarqueeLink.sameOrigin(address,view.url ?: "")){ui.postDelayed({poll()},150);return}
            val script=if(action=="prepare") "JSON.stringify(window.GhostMarquee?.hold()||null)" else
                "JSON.stringify(window.GhostMarquee?.result("+org.json.JSONObject.quote(request.args.optString("request_id"))+")||null)"
            view.evaluateJavascript(script) {raw->
                if(epoch!=voiceEpoch || !request.valid()){preparing=false;cancelVoice(listOf(request.token));request.fail("This voice request has ended.");return@evaluateJavascript}
                val obj=try {val decoded=org.json.JSONTokener(raw).nextValue();if(decoded is String)org.json.JSONObject(decoded) else null}catch(_:Exception){null}
                if(action=="prepare" && obj?.optInt("version")==1 && obj.optBoolean("ready")) {
                    preparing=false;retained=true
                    request.finish(org.json.JSONObject().put("ok",true).put("client_id",obj.optString("clientId")).put("connection_id",obj.optString("connectionId")))
                }else if(action=="confirm" && obj!=null){
                    preparing=false
                    if(obj.optString("status")=="queued") {
                        view.evaluateJavascript("window.GhostMarquee?.commit("+org.json.JSONObject.quote(request.args.optString("request_id"))+")") {committed->
                            if(request.valid() && committed=="true" && onConfirmed())request.finish(org.json.JSONObject().put("ok",true))
                            else {cancelVoice(listOf(request.token));request.fail("This voice request has ended.")}
                        }
                    }else {cancelVoice(listOf(request.token));request.fail("Marquee didn't queue that request on this tablet.")}
                }else ui.postDelayed({poll()},150)
            }
        }
        poll()
    }
    fun voiceEnded(){
        if(active && MarqueeLink.sameOrigin(address,web?.url ?: ""))
            web?.evaluateJavascript("window.GhostMarquee?.release()",null)
    }
    private fun hideFullscreen(){
        fullView?.let {removeView(it)};fullView=null
        val callback=fullCallback;fullCallback=null;callback?.onCustomViewHidden()
        web?.visibility=View.VISIBLE;keepScreenOn=busy
    }
    fun back():Boolean {
        if(fullView!=null){hideFullscreen();return true}
        val view=web
        if(active && playerOpen && view!=null){view.evaluateJavascript("window.__player?.stop()",null);player(false);return true}
        if(active && view!=null && view.canGoBack()){view.goBack();return true}
        return false
    }
    override fun onDetachedFromWindow(){
        setActive(false);ui.removeCallbacks(monitor);ui.removeCallbacks(timeout);removeCallbacks(open)
        web?.let {removeView(it);it.destroy()};web=null;address="";retained=false
        super.onDetachedFromWindow()
    }
}
