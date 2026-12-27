package com.adam.ghosttablet

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Four deliberate samples, bound by the server to the owner-authorised person. */
class VoiceEnrolActivity:AppCompatActivity() {
    private var name=""
    private var ticket=""
    private var index=0
    private var complete=false
    private var consented=false
    private var phrases=listOf<String>()
    private var caps:Capabilities?=null
    private var job:Job?=null
    @Volatile private var recorder:AudioRecord?=null
    private lateinit var title:TextView
    private lateinit var hint:TextView
    private lateinit var phrase:TextView
    private lateinit var record:Button
    private fun dp(v:Int)=Ui.dp(this,v)
    private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()){ok ->
        if(ok)run() else hint.text="Microphone permission is needed only while recording your phrases."
    }
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        VoiceIdSettings.enrolling=true
        GhostService.instance?.pauseForVoiceEnrol()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_SECURE)
        name=intent.getStringExtra("person").orEmpty()
        ticket=intent.getStringExtra("voice_ticket").orEmpty()
        val root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(28),dp(36),dp(28),dp(28));setBackgroundColor(Ui.BG)
        }
        title=Ui.text(this,"Learn your voice",28f,Ui.TEXT)
        hint=Ui.text(this,"",17f,Ui.DIM)
        phrase=Ui.text(this,"",24f,Ui.TEXT).apply {setPadding(0,28,0,28)}
        record=Button(this).apply {text="Start";isEnabled=false;setOnClickListener {go()}}
        root.addView(title);root.addView(hint);root.addView(phrase)
        root.addView(record,LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(64)))
        root.addView(Button(this).apply {text="Skip / close";setOnClickListener {finish()}})
        setContentView(ScrollView(this).apply {addView(root)})
        AlertDialog.Builder(this).setTitle("Let Ghost recognise your voice?")
            .setMessage("Ghost says four short phrases, one at a time, and you say each one back. Do it in a quiet room. Audio goes to your Ghost Server, which keeps a voice print, not the recordings. This links your voice to your household profile for personalisation. It does not unlock anything. You can skip or re-record later.")
            .setPositiveButton("Continue"){_,_-> consented=true;if(name.isNotBlank() && ticket.isNotBlank())start("","") else details()}
            .setNegativeButton("Skip"){_,_->finish()}.setOnCancelListener {finish()}.show()
    }
    private fun details() {
        val root=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        val who=EditText(this).apply {hint="Existing Visual ID person’s name";setText(name)}
        val password=EditText(this).apply {hint="Ghost Server admin password";isSaveEnabled=false;inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD}
        val code=EditText(this).apply {hint="Two-step code, if enabled";isSaveEnabled=false;inputType=InputType.TYPE_CLASS_NUMBER}
        root.addView(who);root.addView(password);root.addView(code)
        AlertDialog.Builder(this).setTitle("Whose voice?").setView(root)
            .setPositiveButton("Start"){_,_->name=who.text.toString().trim();start(password.text.toString(),code.text.toString());password.setText("");code.setText("")}
            .setNegativeButton("Cancel"){_,_->finish()}.show()
    }
    private fun start(password:String,code:String) {
        job=lifecycleScope.launch {
            record.isEnabled=false;hint.text="Preparing voice enrolment…"
            try {
                val result=withContext(Dispatchers.IO){ServerApi(this@VoiceEnrolActivity).startVoiceEnrol(name,password,code,ticket)}
                ticket=result.getString("ticket")
                val list=result.getJSONArray("phrases");phrases=(0 until list.length()).map {list.getString(it)}
                index=result.optInt("samples");complete=result.optBoolean("complete")
                if(complete)finished() else {
                    // Ghost Server keeps each phrase once it's made, so the later ones start straight away
                    launch(Dispatchers.IO){for(p in phrases)try {ServerApi(this@VoiceEnrolActivity).speech(p)}catch(_:Exception){break}}
                    phrasesNow()
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){hint.text=plain(e,"Could not start learning your voice");if(hint.text.contains("expired"))ticket="";button("Try again"){if(ticket.isBlank())details() else start("","")}}
        }
    }
    private fun plain(e:Exception,otherwise:String)=e.message?.replace(Regex("^Ghost Server error \\d+: "),"")?.ifBlank {null} ?: otherwise
    private fun button(text:String,tap:()->Unit){record.text=text;record.isEnabled=true;record.setOnClickListener {tap()}}
    private fun go() {
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){permission.launch(Manifest.permission.RECORD_AUDIO);return}
        run()
    }
    private fun run() {if(!complete && job?.isActive!=true)job=lifecycleScope.launch {phrasesNow()}}

    /** Ghost says each phrase in his own voice, then listens. Nobody has to touch anything unless it keeps going wrong. */
    private suspend fun phrasesNow() {
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){button("Start"){go()};go();return}
        var tries=0;var said=-1
        record.isEnabled=false;record.text="Nothing to press"
        while(!complete && index in phrases.indices) {
            title.text="${name.substringBefore(' ')}, phrase ${index+1} of ${phrases.size}"
            phrase.text=phrases[index]
            if(tries!=1 || said!=index) {
                said=index                                   // after one miss, just let them say it again
                hint.text="Listen to Ghost first"
                withContext(Dispatchers.IO){GhostVoice.say(this@VoiceEnrolActivity,ServerApi(this@VoiceEnrolActivity),phrases[index]){
                    (caps ?: Capabilities(applicationContext).also {c->caps=c}).plainVoice(it);Thread.sleep(1_500L+it.length*70L)}}
                kotlinx.coroutines.delay(300)
            }
            hint.text="Now you say it"
            try {
                val pcm=withContext(Dispatchers.IO){hearPhrase()}
                hint.text="Checking…"
                val result=withContext(Dispatchers.IO){ServerApi(this@VoiceEnrolActivity).sendVoiceSample(ticket,index,pcm)}
                index=result.optInt("samples");complete=result.optBoolean("complete");tries=0
                if(!complete){hint.text="Got it";kotlinx.coroutines.delay(600)}
            }catch(e:CancellationException){throw e}
            catch(e:Exception) {
                hint.text=plain(e,"That didn't work.")
                kotlinx.coroutines.delay(2_600)
                // The server knows how many it has: it may have started again, or kept one whose answer was lost.
                val now=withContext(Dispatchers.IO){try {ServerApi(this@VoiceEnrolActivity).startVoiceEnrol(name,"","",ticket)}catch(_:Exception){null}}
                if(now!=null){index=now.optInt("samples");complete=now.optBoolean("complete")}
                if(++tries>=4 && !complete){button("Try again"){run()};return}
            }
        }
        if(complete)finished()
    }

    /** Up to eight seconds, but it stops soon after they do. */
    @android.annotation.SuppressLint("MissingPermission")
    private suspend fun hearPhrase():ByteArray {
        val context=kotlin.coroutines.coroutineContext
        val minimum=AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
        val rec=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(minimum,3200)*2)
        recorder=rec
        try {
            check(rec.state==AudioRecord.STATE_INITIALIZED){"The microphone couldn't start."}
            rec.startRecording()
            val bytes=ByteArrayOutputStream();val part=ByteArray(3200);val end=PhraseEnd()
            while(bytes.size()<RATE*2*8) {
                context.ensureActive()
                val n=rec.read(part,0,part.size);check(n>0){"The microphone stopped."}
                bytes.write(part,0,n)
                if(end.heard(part,n))break
            }
            return bytes.toByteArray()
        }finally {try {rec.stop()}catch(_:Exception){};rec.release();recorder=null}
    }
    private fun finished() {
        complete=true;VoiceIdSettings.setEnabled(this,true)
        title.text="Voice profile saved";phrase.text="Ghost can now try to recognise $name during voice conversations."
        hint.text="Uncertain voices remain unknown. You can turn this off or re-record in Settings."
        record.text="Done";record.isEnabled=true;record.setOnClickListener {finish()}
    }
    override fun onResume(){
        super.onResume();VoiceIdSettings.enrolling=true;GhostService.instance?.pauseForVoiceEnrol()
        if(consented && !complete && job?.isActive!=true) {
            if(ticket.isNotBlank())start("","")
            else button("Continue setup"){details()}
        }
    }
    override fun onPause(){job?.cancel();try {recorder?.stop()}catch(_:Exception){};VoiceIdSettings.enrolling=false;GhostService.syncWake(this);super.onPause()}
    private companion object {const val RATE=16000}
}

/** Notices when somebody has said their phrase and gone quiet. Fed a tenth of a second at a time. */
internal class PhraseEnd {
    private var floor=1.0
    private var spoke=0
    private var quiet=0
    private var parts=0
    fun heard(pcm:ByteArray,count:Int):Boolean {
        var sum=0.0;val n=count/2
        for(i in 0 until n){val v=((pcm[i*2+1].toInt() shl 8) or (pcm[i*2].toInt() and 255)).toShort()/32768.0;sum+=v*v}
        val level=if(n==0)0.0 else kotlin.math.sqrt(sum/n)
        parts++;floor=minOf(floor*1.02,maxOf(level,.0015))
        if(level>maxOf(.010,floor*3)){spoke++;quiet=0} else quiet++
        return parts>=25 && spoke>=12 && quiet>=12
    }
}
