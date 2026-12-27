package com.adam.ghosttablet

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.view.PreviewView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** "What can you see?": Ghost among the stars with what the front camera shows him beside him. Closes when the chat ends. */
class LookActivity:AppCompatActivity() {
    private lateinit var stars:GalaxyStars
    private lateinit var heard:TextView
    private lateinit var said:TextView
    private lateinit var page:LinearLayout
    private lateinit var room:View
    private lateinit var side:LinearLayout
    private lateinit var camera:CameraPane
    private val listener:(Bus.Event)->Unit={onBus(it)}
    private var talked=false
    private val leave=Runnable {if(LiveSession.current==null)finish()}
    private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()) {if(it)see() else finish()}
    private fun dp(v:Int)=Ui.dp(this,v)

    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window,false)
        WindowInsetsControllerCompat(window,window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars());systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        stars=GalaxyStars(this,GalaxySpot(290f,400f,1.15f,195f,670f,.72f))
        val preview=PreviewView(this).apply {
            implementationMode=PreviewView.ImplementationMode.COMPATIBLE;scaleType=PreviewView.ScaleType.FILL_CENTER
            background=GalaxyGlass.of(dp(32).toFloat());clipToOutline=true;outlineProvider=ViewOutlineProvider.BACKGROUND
            contentDescription="What Ghost can see through the front camera"
        }
        camera=CameraPane(this,preview)
        heard=Ui.text(this,"",17f,Ui.TEXT2).apply {maxLines=2}
        said=Ui.text(this,"Ghost is looking",22f,Color.WHITE,Ui.MEDIUM).apply {maxLines=5;ellipsize=android.text.TextUtils.TruncateAt.END;setPadding(0,dp(4),0,0)}
        side=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            addView(preview,LinearLayout.LayoutParams(-1,0,1f))
            addView(heard,LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(14)});addView(said,LinearLayout.LayoutParams(-1,-2))
        }
        room=View(this)
        page=LinearLayout(this).apply {setPadding(dp(28),dp(28),dp(28),dp(28))}
        val root=FrameLayout(this).apply {
            setBackgroundColor(GalaxyHome.SKY);addView(stars,FrameLayout.LayoutParams(-1,-1));addView(page,FrameLayout.LayoutParams(-1,-1))
            addView(Ui.text(this@LookActivity,"Stop looking",17f,Color.WHITE,Ui.MEDIUM).apply {
                gravity=Gravity.CENTER;background=GalaxyGlass.of(dp(26).toFloat());setPadding(dp(22),0,dp(22),0);isFocusable=true;setOnClickListener {finish()}
            },FrameLayout.LayoutParams(-2,dp(52),Gravity.TOP or Gravity.START).apply {setMargins(dp(28),dp(28),0,0)})
        }
        setContentView(root);arrange()
        if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)see() else permission.launch(Manifest.permission.CAMERA)
    }

    /** Ghost on the left and the picture on the right; one above the other when the tablet stands up. */
    private fun arrange() {
        val wide=resources.displayMetrics.let {it.widthPixels>=it.heightPixels}
        page.removeAllViews();page.orientation=if(wide)LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if(wide){page.addView(room,LinearLayout.LayoutParams(0,-1,.44f));page.addView(side,LinearLayout.LayoutParams(0,-1,.56f))}
        else {page.addView(side,LinearLayout.LayoutParams(-1,0,.60f).apply {topMargin=dp(64)});page.addView(room,LinearLayout.LayoutParams(-1,0,.34f))}
    }
    override fun onConfigurationChanged(c:android.content.res.Configuration) {super.onConfigurationChanged(c);arrange()}

    private fun see() {
        camera.start(true){said.text=it}
        val live=LiveSession.current
        if(live==null)GhostService.talk(this)
        else lifecycleScope.launch {
            // Visual ID says who it is; the picture on its own can't.
            val who=if(HubPrefs.recognise(this@LookActivity))kotlinx.coroutines.withTimeoutOrNull(4_000) {name()} else null
            live.injectText("[CAMERA ON — the user is now showing you something through this tablet's front camera. Look at the frames; if they asked about it, answer."+
                (who?.let {" Visual ID recognises $it in front of the camera."} ?: " Visual ID hasn't matched the face yet; if they ask who they are, call who_is_here rather than going by the picture.")+"]")
        }
        voice(LiveSession.current?.presentationState ?: "connecting")
    }

    /** Who the first few pictures show, if it's somebody set up in Visual ID. */
    private suspend fun name():String? {
        val frames=kotlinx.coroutines.channels.Channel<ByteArray>(kotlinx.coroutines.channels.Channel.CONFLATED)
        camera.onFrame={frames.trySend(it)}
        try {
            repeat(4) {
                val picture=frames.receive()
                val r=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {try {ServerApi(this@LookActivity).identify(picture)}catch(_:Exception){null}} ?: return null
                if(r.optBoolean("disabled"))return null
                r.optString("for").takeIf {it.isNotBlank()}?.let {return it.take(40)}
            }
            return null
        }finally {camera.onFrame=null}
    }

    private fun voice(state:String) {
        val (doing,light)=when(state) {
            "listening"->"LISTENING" to GalaxyShape.WAVE
            "connecting","thinking","processing"->"THINKING" to GalaxyShape.RING
            "speaking"->"SPEAKING" to GalaxyShape.GHOST
            else->"IDLE" to GalaxyShape.GHOST
        }
        stars.field.state(doing);stars.field.show(light)
        if(state!="speaking")stars.field.loud(0f)
        stars.removeCallbacks(leave)
        if(state=="idle"){if(talked)stars.postDelayed(leave,4_000)} else talked=true
    }

    private fun onBus(e:Bus.Event) {
        when(e) {
            is Bus.Event.Voice->voice(e.state)
            is Bus.Event.Level->stars.field.loud(e.value)
            is Bus.Event.Heard->heard.text=e.text
            is Bus.Event.Said->said.text=e.text
            is Bus.Event.Camera->if(!e.on)finish()
            // the home screen has the buttons for these
            is Bus.Event.TimerRing,is Bus.Event.Alarm,is Bus.Event.Announce->finish()
            else->{}
        }
    }
    override fun onResume() {super.onResume();AppState.inForeground=true;Bus.listen(listener)}
    override fun onPause() {AppState.inForeground=false;Bus.unlisten(listener);super.onPause()}
    override fun onDestroy() {stars.removeCallbacks(leave);camera.stop();super.onDestroy()}

    companion object {
        fun intent(c:Context):Intent=Intent(c,LookActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
