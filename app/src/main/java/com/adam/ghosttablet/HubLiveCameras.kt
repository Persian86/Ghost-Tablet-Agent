package com.adam.ghosttablet

import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * Keeps an authenticated camera viewer inside the swipeable hub: the all-camera grid on the
 * Cameras page, or (with [renew]) Home's front-doorbell panel, which reopens its ten-minute
 * link by itself and follows its own visibility so it only streams while Home is on screen.
 */
internal class HubLiveCameras(context:Context,private val opening:String="Opening all cameras live…",
                              private val renew:Boolean=false,private val request:()->Unit):FrameLayout(context) {
    private var web:WebView?=null
    private var active=false
    private var pageFailed=false
    private var currentLink=""
    private var scheduled=false
    private val ui=Handler(Looper.getMainLooper())
    private val recovery=CameraRecovery()
    private val message=Ui.text(context,opening,if(renew)15f else 18f,Ui.TEXT).apply {gravity=Gravity.CENTER}
    private val retry=Ui.text(context,"Retry",17f,Ui.ACCENT_SOFT).apply {
        gravity=Gravity.CENTER;minHeight=Ui.dp(context,52);isClickable=true;isFocusable=true
        setOnClickListener {recovery.begin(SystemClock.elapsedRealtime());reload()}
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
        if(active) {
            if(renew){recovery.begin(SystemClock.elapsedRealtime());stopStream();reload()}
            else {stopStream();error("Live view paused after ten minutes. Tap Retry to reopen.")}
        }
    }
    private val retryFetch=Runnable {if(active && recovery.remaining(SystemClock.elapsedRealtime())>0)reload()}
    private val loadTimeout=Runnable {if(active && !pageFailed)connectionError("The camera view did not open in time.")}
    init {setBackgroundColor(Color.BLACK);addView(status,LayoutParams(-2,-2,Gravity.CENTER))}
    /** The viewer was stopped. One that has been paused can come back black, so [renew]ed pictures get a new one. */
    private var stale=false
    /** Look after itself: when the picture stops, open it again. (The door-first screen watches its own.) */
    var watched=false
    private val watch=DoorWatch()
    private val check=object:Runnable {override fun run() {
        if(!active)return
        ask {answer->if(active && watch.heard(answer,SystemClock.elapsedRealtime())){android.util.Log.w("HubLiveCameras","The picture stopped, opening it again");fresh()}}
        ui.removeCallbacks(this);ui.postDelayed(this,DoorWatch.EVERY)
    }}
    fun setActive(value:Boolean) {
        if(active==value)return
        active=value
        if(value){recovery.begin(SystemClock.elapsedRealtime());watch.fresh();ui.removeCallbacks(check);if(watched)ui.postDelayed(check,DoorWatch.EVERY);reload()}
        else {stale=true;ui.removeCallbacks(check);removeCallbacks(fetch);scheduled=false;ui.removeCallbacks(expire);ui.removeCallbacks(retryFetch);ui.removeCallbacks(loadTimeout);stopStream()}
    }
    /** How the picture is getting on, in the words of [DoorWatch.ASK]; null when its page doesn't answer. */
    fun ask(answer:(String?)->Unit) {
        val page=web
        if(!active || page==null || pageFailed)return
        var said=false
        val late=Runnable {if(!said){said=true;answer(null)}}
        ui.postDelayed(late,5_000)
        page.evaluateJavascript(DoorWatch.ASK) {if(!said){said=true;ui.removeCallbacks(late);answer(it?.trim('"'))}}
    }
    /** Throw the viewer away and open a new one, in case the old one has clogged up. */
    fun fresh() {
        if(!active)return
        setActive(false);web?.let {removeView(it);it.destroy()};web=null;setActive(true)
    }
    fun reload() {
        if(!active || scheduled)return
        ui.removeCallbacks(retryFetch)
        loading();scheduled=true
        // Defer until the parent has assigned its HubPages instance and attached.
        post(fetch)
    }
    fun loading() {if(active){pageFailed=false;message.text=opening;retry.visibility=View.GONE;status.visibility=View.VISIBLE;status.bringToFront()}}
    fun error(text:String) {if(active){ui.removeCallbacks(retryFetch);ui.removeCallbacks(loadTimeout);pageFailed=true;message.text=text;retry.visibility=View.VISIBLE;status.visibility=View.VISIBLE;status.bringToFront()}}
    private fun connectionError(text:String) {
        if(!active || pageFailed)return
        stopStream()
        val delay=recovery.next(SystemClock.elapsedRealtime())
        error(if(delay==null)"$text Tap Retry to try again." else "$text Reconnecting in ${delay/1000}s…")
        if(delay!=null){retry.visibility=View.GONE;ui.postDelayed(retryFetch,delay)}
    }
    private fun documentVisible(url:String) {
        if(active && !pageFailed && url==currentLink){ui.removeCallbacks(loadTimeout);status.visibility=View.GONE}
    }
    fun show(path:String) {
        if(!active)return
        val base=ServerApi(context).base
        val url=HubCameraLink.resolve(base,path,bare=onTapPicture!=null) ?: return error("The live camera link was invalid. Tap Retry to try again.")
        if(stale && renew)web?.let {removeView(it);it.destroy();web=null}
        stale=false
        val view=web ?: WebView(context).also {v->
            v.settings.javaScriptEnabled=true;v.settings.domStorageEnabled=true
            v.settings.mediaPlaybackRequiresUserGesture=false
            v.settings.allowFileAccess=false;v.settings.allowContentAccess=false
            v.setBackgroundColor(Color.BLACK)
            v.webViewClient=object:WebViewClient() {
                override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=!HubCameraLink.sameOrigin(ServerApi(context).base,request.url.toString())
                // MJPEG images never finish downloading. Dismiss the shell loader
                // once the document is visible instead of waiting for every feed.
                override fun onPageCommitVisible(view:WebView,url:String)=documentVisible(url)
                override fun onPageFinished(view:WebView,url:String)=documentVisible(url)
                override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError){
                    if(!request.isForMainFrame || request.url.toString()!=currentLink)return
                    if(error.errorCode in listOf(ERROR_HOST_LOOKUP,ERROR_CONNECT,ERROR_TIMEOUT,ERROR_IO))connectionError("The camera connection was interrupted.")
                    else this@HubLiveCameras.error("Could not load the live camera view. Tap Retry.")
                }
                override fun onReceivedHttpError(view:WebView,request:WebResourceRequest,response:WebResourceResponse){
                    if(!request.isForMainFrame || request.url.toString()!=currentLink)return
                    if(CameraRecovery.retryHttp(response.statusCode))connectionError("Ghost Server is temporarily unavailable.")
                    else this@HubLiveCameras.error("Ghost Server declined this camera link. Open Cameras again.")
                }
                override fun onReceivedSslError(view:WebView,handler:android.webkit.SslErrorHandler,error:android.net.http.SslError) {
                    val certificate=if(Build.VERSION.SDK_INT>=29)error.certificate.x509Certificate else null
                    if(certificate!=null && Tls.on() && Tls.sha256(certificate)==Tls.pin && HubCameraLink.sameOrigin(ServerApi(context).base,error.url))handler.proceed()
                    else {handler.cancel();this@HubLiveCameras.error("The camera server certificate could not be verified.")}
                }
            }
            web=v;addView(v,0,LayoutParams(-1,-1))
        }
        val remaining=recovery.remaining(SystemClock.elapsedRealtime())
        if(remaining<=0) {
            if(!renew)return error("Live view paused after ten minutes. Tap Retry to reopen.")
            recovery.begin(SystemClock.elapsedRealtime())
        }
        loading();currentLink=url;view.onResume();view.loadUrl(url)
        ui.removeCallbacks(loadTimeout);ui.postDelayed(loadTimeout,30_000L.coerceAtMost(remaining))
        ui.removeCallbacks(expire);ui.postDelayed(expire,remaining)
    }
    /** Home's doorbell: the picture alone; a tap on it (not on Retry) opens the full camera view. */
    var onTapPicture:(()->Unit)?=null
    override fun onInterceptTouchEvent(ev:android.view.MotionEvent)=onTapPicture!=null && status.visibility!=View.VISIBLE
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev:android.view.MotionEvent):Boolean {
        val tap=onTapPicture ?: return super.onTouchEvent(ev)
        if(ev.actionMasked==android.view.MotionEvent.ACTION_UP)tap()
        return true
    }

    /** Home's doorbell: stream only while this view can actually be seen and nothing covers it. */
    var follow=false
    var covered=false
        set(value){field=value;if(follow)setActive(shownNow && !value)}
    private var shownNow=false
    override fun onVisibilityAggregated(isVisible:Boolean) {
        super.onVisibilityAggregated(isVisible)
        shownNow=isVisible
        if(follow)setActive(isVisible && !covered)
    }
    private fun stopStream(){currentLink="";web?.apply {stopLoading();loadUrl("about:blank");onPause()}}
    override fun onDetachedFromWindow() {
        removeCallbacks(fetch);scheduled=false;ui.removeCallbacks(check);ui.removeCallbacks(expire);ui.removeCallbacks(retryFetch);ui.removeCallbacks(loadTimeout);stopStream()
        web?.let {removeView(it);it.destroy()};web=null;active=false
        super.onDetachedFromWindow()
    }
}
