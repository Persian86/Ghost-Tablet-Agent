package com.adam.ghosttablet

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.math.max

/**
 * The grown-up check: a few pictures and a few seconds of voice, taken together and matched on Ghost Server
 * against the adults who may allow PG. Nothing is kept. If it doesn't match, the owner's phone is asked and this
 * screen waits for the answer. This tablet never decides anything itself.
 */
class GrownUpActivity:AppCompatActivity() {
    private var job:Job?=null
    private var capture:ImageCapture?=null
    @Volatile private var recorder:AudioRecord?=null
    private lateinit var title:TextView
    private lateinit var hint:TextView
    private lateinit var phrase:TextView
    private lateinit var main:TextView
    private lateinit var phone:TextView
    private lateinit var preview:PreviewView
    private var what=""
    private fun dp(v:Int)=Ui.dp(this,v)
    private val permission=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if(allowed())camera() else say("Ghost can't check here","The camera and microphone aren't allowed on this tablet. Ask on the phone instead.")
    }
    private fun allowed()=listOf(Manifest.permission.CAMERA,Manifest.permission.RECORD_AUDIO)
        .all {checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED}

    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        VoiceIdSettings.enrolling=true;GhostService.instance?.pauseForVoiceEnrol()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_SECURE)
        window.statusBarColor=Ui.BG
        what=intent.getStringExtra("what").orEmpty().take(80)
        val root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setBackgroundColor(GalaxyHome.SKY);setPadding(dp(28),dp(24),dp(28),dp(24))
        }
        title=Ui.heading(this,"Grown-up check").apply {gravity=Gravity.CENTER}
        hint=Ui.text(this,"Look at the tablet, tap Start, then read this out loud.",18f,Ui.TEXT2).apply {gravity=Gravity.CENTER;setPadding(0,dp(8),0,dp(14))}
        phrase=Ui.text(this,PHRASE,24f,Ui.TEXT,Ui.MEDIUM).apply {gravity=Gravity.CENTER;setPadding(0,dp(16),0,dp(20))}
        preview=PreviewView(this).apply {scaleType=PreviewView.ScaleType.FILL_CENTER}
        val frame=FrameLayout(this).apply {
            background=Ui.round(Ui.SURFACE,dp(140).toFloat(),Ui.LINE,dp(2));clipToOutline=true
            outlineProvider=android.view.ViewOutlineProvider.BACKGROUND;addView(preview,FrameLayout.LayoutParams(-1,-1))
        }
        main=pill("Start",Ui.ACCENT,Ui.BG) {check()}
        phone=pill("Ask on the phone",Ui.SURFACE2,Ui.TEXT) {ask()}
        root.addView(title);root.addView(hint)
        root.addView(frame,LinearLayout.LayoutParams(dp(280),dp(280)))
        root.addView(phrase)
        root.addView(LinearLayout(this).apply {
            gravity=Gravity.CENTER
            for(v in listOf(main,phone,pill("Close",Ui.SURFACE2,Ui.TEXT) {finish()}))
                addView(v,LinearLayout.LayoutParams(-2,dp(56)).apply {setMargins(dp(6),0,dp(6),0)})
        })
        setContentView(root)
        if(allowed())camera() else permission.launch(arrayOf(Manifest.permission.CAMERA,Manifest.permission.RECORD_AUDIO))
    }

    private fun pill(text:String,bg:Int,fg:Int,tap:()->Unit)=Ui.text(this,text,18f,fg,Ui.MEDIUM).apply {
        gravity=Gravity.CENTER;background=Ui.round(bg,dp(28).toFloat());setPadding(dp(28),0,dp(28),0)
        isClickable=true;isFocusable=true;setOnClickListener {tap()}
    }
    private fun say(t:String,h:String,words:String="") {title.text=t;hint.text=h;phrase.text=words}
    private fun busy(on:Boolean) {for(v in listOf(main,phone)) {v.isEnabled=!on;v.alpha=if(on).45f else 1f}}

    private fun camera() {
        val future=ProcessCameraProvider.getInstance(this)
        future.addListener({
            if(isFinishing || isDestroyed)return@addListener
            try {
                val p=future.get()
                capture=ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                p.unbindAll()
                p.bindToLifecycle(this,CameraSelector.DEFAULT_FRONT_CAMERA,Preview.Builder().build().also {it.setSurfaceProvider(preview.surfaceProvider)},capture)
            }catch(_:Exception){say("Ghost can't check here","The camera couldn't start. Ask on the phone instead.")}
        },ContextCompat.getMainExecutor(this))
    }

    private suspend fun picture():ByteArray?=suspendCancellableCoroutine {next->
        val c=capture ?: return@suspendCancellableCoroutine next.resume(null)
        c.takePicture(ContextCompat.getMainExecutor(this),object:ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image:ImageProxy) {
                val jpeg=try {small(Presence.upright(image.toBitmap(),image.imageInfo.rotationDegrees))}catch(_:Exception){null}
                image.close();if(next.isActive)next.resume(jpeg)
            }
            override fun onError(e:ImageCaptureException){if(next.isActive)next.resume(null)}
        })
    }
    private fun small(src:Bitmap):ByteArray {
        val scale=800f/max(src.width,src.height)
        val b=if(scale<1f)Bitmap.createScaledBitmap(src,(src.width*scale).toInt(),(src.height*scale).toInt(),true) else src
        return ByteArrayOutputStream().also {b.compress(Bitmap.CompressFormat.JPEG,88,it)}.toByteArray()
    }

    @android.annotation.SuppressLint("MissingPermission")
    private suspend fun record(seconds:Int):ByteArray=withContext(Dispatchers.IO) {
        val least=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
        val rec=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(least,3200)*2)
        recorder=rec
        try {
            check(rec.state==AudioRecord.STATE_INITIALIZED){"The microphone couldn't start"}
            rec.startRecording()
            val out=ByteArrayOutputStream();val buffer=ByteArray(3200);val want=16000*2*seconds
            while(out.size()<want) {
                ensureActive();val n=rec.read(buffer,0,minOf(buffer.size,want-out.size()))
                check(n>0){"The microphone stopped"};out.write(buffer,0,n)
            }
            out.toByteArray()
        }finally {try {rec.stop()}catch(_:Exception){};rec.release();recorder=null}
    }

    private fun check() {
        if(job?.isActive==true)return
        if(!allowed()){permission.launch(arrayOf(Manifest.permission.CAMERA,Manifest.permission.RECORD_AUDIO));return}
        busy(true)
        job=lifecycleScope.launch {
            try {
                val api=ServerApi(this@GrownUpActivity)
                val start=withContext(Dispatchers.IO){api.childCheckStart()}
                say("Read this out loud","Keep looking at the tablet.",start.optString("say",PHRASE))
                delay(500)
                val pictures=mutableListOf<ByteArray>()
                val pcm=coroutineScope {
                    val voice=async {record(start.optInt("seconds",4).coerceIn(3,8)+1)}
                    repeat(start.optInt("photos",3).coerceIn(2,4)) {picture()?.let {p->pictures+=p};delay(900)}
                    voice.await()
                }
                say("Checking…","This takes a few seconds.")
                val r=withContext(Dispatchers.IO){api.childCheck(start.getString("ticket"),pictures,pcm)}
                if(r.optBoolean("ok"))allowed("Hi ${r.optString("who").substringBefore(' ')}. PG is allowed here for 30 minutes.")
                else if(r.optBoolean("asked"))waitFor(r.optString("request_id"),r.optLong("expires"),"That didn't match a grown-up who can allow this.")
                else say("That didn't match","The owner's phone isn't connected, so nobody could be asked. You can try again.")
            }catch(e:CancellationException){throw e}
            catch(e:Exception){say("The check didn't work",e.message?.replace(Regex("^Ghost Server error \\d+: "),"") ?: "Try again.")}
            busy(false);main.text="Try again"
        }
    }

    private fun ask() {
        if(job?.isActive==true)return
        busy(true)
        job=lifecycleScope.launch {
            try {
                val r=withContext(Dispatchers.IO){ServerApi(this@GrownUpActivity).childAsk(what)}
                if(r.optBoolean("asked"))waitFor(r.optString("request_id"),r.optLong("expires"),"")
                else say("Nobody could be asked","The owner's phone isn't connected right now.")
            }catch(e:CancellationException){throw e}
            catch(e:Exception){say("That didn't work",e.message?.replace(Regex("^Ghost Server error \\d+: "),"") ?: "Try again.")}
            busy(false);main.text="Try again"
        }
    }

    /** The phone has it now. Wait here for the answer until the request runs out. */
    private suspend fun waitFor(id:String,expires:Long,first:String) {
        say("Asking on the phone",(if(first.isBlank())"" else "$first ")+"Waiting for an answer…")
        while(System.currentTimeMillis()/1000<expires+5) {
            delay(2_000)
            val r=withContext(Dispatchers.IO){try {ServerApi(this@GrownUpActivity).child(id)}catch(_:Exception){null}} ?: continue
            when(r.optString("request")) {
                "approved","done"->{allowed("PG is allowed here for 30 minutes.");return}
                "rejected"->{say("Not this time","The answer was no.");return}
                "gone"->break
            }
        }
        say("No answer","Nobody answered on the phone. You can ask again.")
    }

    private suspend fun allowed(text:String) {say("All good",text);delay(2_200);finish()}

    override fun onResume(){super.onResume();VoiceIdSettings.enrolling=true;GhostService.instance?.pauseForVoiceEnrol()}
    override fun onPause() {
        job?.cancel();try {recorder?.stop()}catch(_:Exception){}
        VoiceIdSettings.enrolling=false;GhostService.syncWake(this)
        super.onPause();if(!isChangingConfigurations && allowed())finish()
    }

    companion object {
        private const val PHRASE="Hey Ghost, it's me. Please let us watch something together."
        fun intent(c:Context,what:String)=Intent(c,GrownUpActivity::class.java).putExtra("what",what)
        fun open(c:Context,what:String){c.startActivity(intent(c,what).apply {if(c !is android.app.Activity)addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)})}
    }
}
