package com.adam.ghosttablet

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Toothbrush mode, full screen: Ghost Server hands out a page that lasts half an hour (/brush/<token>) and this shows
 * it. "Hey Ghost" is off while it's open, because the songs would set it off, and other music is paused.
 * The page closes itself by opening /brush/close.
 */
class BrushActivity:AppCompatActivity() {
    private lateinit var web:WebView
    private lateinit var close:TextView
    private var focus:AudioFocusRequest?=null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        if(Build.VERSION.SDK_INT>=27){setShowWhenLocked(true);setTurnScreenOn(true)}
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window,false)
        WindowInsetsControllerCompat(window,window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val root=FrameLayout(this).apply {setBackgroundColor(SKY)}
        web=WebView(this).apply {
            settings.javaScriptEnabled=true
            settings.mediaPlaybackRequiresUserGesture=false       // asked for out loud, nobody taps before the song starts
            settings.allowFileAccess=false;settings.allowContentAccess=false
            setBackgroundColor(SKY)
            webViewClient=Page()
        }
        root.addView(web,FrameLayout.LayoutParams(-1,-1))
        // The page has its own close button; this one is for while it's loading, or if it never does.
        val d=resources.displayMetrics.density
        close=TextView(this).apply {
            text="✕";contentDescription="Close";textSize=22f;setTextColor(Color.WHITE);gravity=Gravity.CENTER
            background=GradientDrawable().apply {shape=GradientDrawable.OVAL;setColor(0x99000000.toInt())}
            setOnClickListener {finish()}
        }
        root.addView(close,FrameLayout.LayoutParams((52*d).toInt(),(52*d).toInt(),Gravity.TOP or Gravity.END).apply {setMargins(0,(16*d).toInt(),(16*d).toInt(),0)})
        setContentView(root)
        open(intent)
    }

    override fun onNewIntent(intent:Intent) {super.onNewIntent(intent);setIntent(intent);open(intent)}

    private fun open(i:Intent) {
        val path=i.getStringExtra(PATH).orEmpty()
        if(!HubCameraLink.brushPath(path))return finish()
        web.loadUrl(Prefs.server(this).trimEnd('/')+path+if(i.getBooleanExtra(START,false))"?start=1" else "")
    }

    private fun gone() {
        if(isFinishing)return
        Toast.makeText(this,"Couldn't open Toothbrush mode. Is Ghost Server on?",Toast.LENGTH_LONG).show();finish()
    }

    private inner class Page:WebViewClient() {
        override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean {
            val url=request.url.toString()
            if(request.url.path=="/brush/close"){finish();return true}
            return !HubCameraLink.sameOrigin(Prefs.server(this@BrushActivity),url)
        }
        override fun onPageFinished(view:WebView,url:String) {
            // only once the page is really up: a failed load finishes too
            view.evaluateJavascript("!!window.brush") {if(it=="true")close.visibility=android.view.View.GONE}
        }
        override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError) {if(request.isForMainFrame)gone()}
        override fun onReceivedHttpError(view:WebView,request:WebResourceRequest,response:WebResourceResponse) {if(request.isForMainFrame)gone()}
        // Ghost Server's own HTTPS certificate: accept it only if it's the pinned one (Tls.kt)
        override fun onReceivedSslError(view:WebView,handler:android.webkit.SslErrorHandler,error:android.net.http.SslError) {
            val x=if(Build.VERSION.SDK_INT>=29)error.certificate.x509Certificate else null
            if(x!=null && Tls.on() && Tls.sha256(x)==Tls.pin && HubCameraLink.sameOrigin(Prefs.server(this@BrushActivity),error.url))handler.proceed()
            else {handler.cancel();gone()}
        }
    }

    override fun onResume() {
        super.onResume()
        VoiceIdSettings.enrolling=true;GhostService.instance?.pauseForVoiceEnrol()
        web.onResume()
        focus=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()).setOnAudioFocusChangeListener {}.build()
            .also {audio().requestAudioFocus(it)}
    }

    override fun onPause() {
        web.evaluateJavascript("window.brush&&brush.pause()",null)     // someone at the door: carry on afterwards
        focus?.let {audio().abandonAudioFocusRequest(it)};focus=null
        VoiceIdSettings.enrolling=false;GhostService.syncWake(this)
        super.onPause()
    }

    override fun onDestroy() {web.loadUrl("about:blank");web.destroy();super.onDestroy()}

    private fun audio()=getSystemService(Context.AUDIO_SERVICE) as AudioManager

    companion object {
        private const val PATH="path"
        private const val START="start"
        private val SKY=Color.rgb(5,8,24)
        /** [start]: asked for out loud, so go straight to the toothpaste countdown. */
        fun intent(c:Context,path:String,start:Boolean=false):Intent=Intent(c,BrushActivity::class.java).putExtra(PATH,path).putExtra(START,start)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
