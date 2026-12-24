package com.adam.ghosttablet

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Speaking through the doorbell: hold to talk, or have Ghost say something for you. */
internal object GalaxyDoor {
    private const val RATE=16000
    private const val MOST=20
    private val LINES=listOf("We'll be right there.","Please leave it at the door, thank you.","Sorry, we can't come to the door just now.")

    /** Plain recorded sound with the header that says how to play it. */
    fun wav(pcm:ByteArray):ByteArray {
        val b=ByteBuffer.allocate(44+pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36+pcm.size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE*2).putShort(2).putShort(16)
        return b.put("data".toByteArray()).putInt(pcm.size).put(pcm).array()
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show(a:AppCompatActivity) {
        fun dp(v:Int)=Ui.dp(a,v)
        val panel=GalaxyPanel(a)
        val note=Ui.text(a,"Whoever's outside hears you through the doorbell.",15f,Ui.TEXT2).apply {gravity=Gravity.CENTER;accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE}
        val lines=LinearLayout(a).apply {orientation=LinearLayout.VERTICAL}
        var recording:Job?=null
        var held=false
        fun send(what:suspend (ServerApi)->JSONObject) {
            note.text="Sending…"
            a.lifecycleScope.launch {
                note.text=try {what(ServerApi(a));"Said at the door."}catch(e:kotlinx.coroutines.CancellationException){throw e}
                    catch(e:Exception){e.message?.replace(Regex("^Ghost Server error \\d+: "),"") ?: "That didn't get through. Try again."}
            }
        }
        fun begin() {
            if(a.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){note.text="Ghost needs the microphone. Allow it in Settings, Voice.";return}
            if(recording?.isActive==true)return
            held=true;note.text="Speak now. Let go when you're done."
            recording=a.lifecycleScope.launch {
                val pcm=try {withContext(Dispatchers.IO) {record {held}}}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){null}
                if(pcm==null)note.text="The microphone didn't start. Try again."
                else if(pcm.size<RATE)note.text="That was very short. Hold the button while you speak."
                else send {api->withContext(Dispatchers.IO) {api.doorTalk(wav(pcm))}}
            }
        }
        val hold=Ui.text(a,"Hold to talk",20f,Color.rgb(11,10,28),Ui.MEDIUM).apply {
            gravity=Gravity.CENTER;isFocusable=true;background=GalaxyStrip.colours().apply {cornerRadius=dp(36).toFloat()};contentDescription="Hold to talk at the front door"
            setOnTouchListener {v,e->
                when(e.actionMasked) {
                    MotionEvent.ACTION_DOWN->{v.parent.requestDisallowInterceptTouchEvent(true);v.isPressed=true;v.scaleX=.97f;v.scaleY=.97f;begin()}
                    MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{v.isPressed=false;v.scaleX=1f;v.scaleY=1f;held=false}
                };true
            }
            // With a screen reader there's no holding: one tap starts, the next one ends.
            setOnClickListener {if(held)held=false else begin()}
        }
        fun line(text:String,tap:()->Unit)=lines.addView(Ui.text(a,text,17f,Ui.TEXT).apply {
            gravity=Gravity.CENTER_VERTICAL;minHeight=dp(54);setPadding(dp(20),dp(8),dp(20),dp(8));background=GalaxyGlass.of(dp(27).toFloat());isFocusable=true;setOnClickListener {tap()}
        },LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(8)})
        for(text in LINES)line(text) {send {api->withContext(Dispatchers.IO) {api.doorSay(text=text)}}}
        val box=LinearLayout(a).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(24),dp(22),dp(24),dp(22));background=Ui.round(Color.rgb(14,15,34),dp(30).toFloat(),0x33FFFFFF,dp(1))
            addView(Ui.text(a,"Talk at the front door",24f,Ui.TEXT,Ui.MEDIUM),LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(16)})
            addView(hold,LinearLayout.LayoutParams(-1,dp(72)))
            addView(note,LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(12);bottomMargin=dp(8)})
            addView(Ui.text(a,"Or have Ghost say it",15f,Ui.TEXT2,Ui.MEDIUM),LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(6)})
            addView(lines)
        }
        // "Hey Ghost" lets go of the microphone while this is open.
        VoiceIdSettings.enrolling=true;GhostService.instance?.pauseForVoiceEnrol()
        panel.setOnDismissListener {held=false;recording?.cancel();VoiceIdSettings.enrolling=false;GhostService.syncWake(a)}
        panel.open(android.widget.ScrollView(a).apply {isVerticalScrollBarEnabled=false;addView(box)},520)
        a.lifecycleScope.launch {
            val replies=withContext(Dispatchers.IO) {try {ServerApi(a).door().optJSONArray("replies")}catch(_:Exception){null}}
            for(i in 0 until (replies?.length() ?: 0).coerceAtMost(4))replies?.optString(i)?.takeIf {it.isNotBlank()}?.let {reply->
                line("Doorbell: $reply") {send {api->withContext(Dispatchers.IO) {api.doorSay(reply=reply)}}}
            }
        }
    }

    @SuppressLint("MissingPermission")      // asked for before this is called
    private fun record(held:()->Boolean):ByteArray {
        val least=AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
        val rec=AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(least,3200)*2)
        try {
            check(rec.state==AudioRecord.STATE_INITIALIZED);rec.startRecording()
            val out=ByteArrayOutputStream();val part=ByteArray(3200)
            while(held() && out.size()<RATE*2*MOST){val n=rec.read(part,0,part.size);check(n>0);out.write(part,0,n)}
            return out.toByteArray()
        }finally {try {rec.stop()}catch(_:Exception){};rec.release()}
    }
}
