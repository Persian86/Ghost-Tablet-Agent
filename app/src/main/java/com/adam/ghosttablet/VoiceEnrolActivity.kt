package com.adam.ghosttablet

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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
import java.util.Locale

/** Four deliberate samples, bound by the server to the owner-authorised person. */
class VoiceEnrolActivity:AppCompatActivity() {
    private var name=""
    private var ticket=""
    private var index=0
    private var complete=false
    private var consented=false
    private var phrases=listOf<String>()
    private var tts:TextToSpeech?=null
    private var ttsReady=false
    private var job:Job?=null
    @Volatile private var recorder:AudioRecord?=null
    private lateinit var title:TextView
    private lateinit var hint:TextView
    private lateinit var phrase:TextView
    private lateinit var record:Button
    private lateinit var hear:Button
    private fun dp(v:Int)=Ui.dp(this,v)
    private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()){ok ->
        if(ok)recordPhrase() else hint.text="Microphone permission is needed only while recording your phrases."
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
        record=Button(this).apply {text="Record phrase";isEnabled=false;setOnClickListener {requestRecording()}}
        root.addView(title);root.addView(hint);root.addView(phrase)
        root.addView(record,LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(64)))
        hear=Button(this).apply {text="Hear phrase again";isEnabled=false;setOnClickListener {if(job?.isActive!=true)showPhrase()}}
        root.addView(hear)
        root.addView(Button(this).apply {text="Skip / close";setOnClickListener {finish()}})
        setContentView(ScrollView(this).apply {addView(root)})
        tts=TextToSpeech(applicationContext){status -> runOnUiThread {
            ttsReady=status==TextToSpeech.SUCCESS
            if(ttsReady){tts?.language=Locale("en","AU");if(phrases.isNotEmpty() && job?.isActive!=true)showPhrase()}
        }}
        tts?.setOnUtteranceProgressListener(object:UtteranceProgressListener(){
            override fun onStart(id:String?){}
            override fun onDone(id:String?){runOnUiThread {if(!complete && job?.isActive!=true)record.isEnabled=phrases.isNotEmpty()}}
            @Deprecated("Android callback")
            override fun onError(id:String?){runOnUiThread {record.isEnabled=phrases.isNotEmpty()}}
        })
        AlertDialog.Builder(this).setTitle("Let Ghost recognise your voice?")
            .setMessage("Read four short phrases in a quiet room. Audio goes to your Ghost Server, which keeps a voice print, not the recordings. This links your voice to your household profile for personalisation. It does not unlock anything. You can skip or re-record later.")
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
                if(complete)finished() else showPhrase()
            }catch(e:CancellationException){throw e}
            catch(e:Exception){hint.text=e.message?:"Could not start voice enrolment";if(hint.text.contains("expired"))ticket="";record.text="Try again";record.isEnabled=true;record.setOnClickListener {details()}}
        }
    }
    private fun showPhrase() {
        if(complete || index !in phrases.indices)return
        title.text="${name.substringBefore(' ')} · phrase ${index+1} of ${phrases.size}"
        hint.text="Listen, then tap Record and read the phrase normally. Recording lasts six seconds."
        phrase.text=phrases[index];record.text="Record phrase";record.setOnClickListener {requestRecording()}
        hear.isEnabled=true
        record.isEnabled=true
        if(ttsReady){record.isEnabled=false;if(tts?.speak(phrases[index],TextToSpeech.QUEUE_FLUSH,null,"phrase-$index")==TextToSpeech.ERROR)record.isEnabled=true}
    }
    private fun requestRecording() {
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){permission.launch(Manifest.permission.RECORD_AUDIO);return}
        recordPhrase()
    }
    @android.annotation.SuppressLint("MissingPermission")
    private fun recordPhrase() {
        if(complete || job?.isActive==true || index !in phrases.indices)return
        tts?.stop();record.isEnabled=false;hear.isEnabled=false;hint.text="Recording… read the phrase now."
        job=lifecycleScope.launch {
            try {
                val pcm=withContext(Dispatchers.IO) {
                    ensureActive()
                    val minimum=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
                    val rec=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,maxOf(minimum,3200)*2)
                    recorder=rec
                    try {
                        check(rec.state==AudioRecord.STATE_INITIALIZED){"Microphone could not start"}
                        ensureActive();rec.startRecording()
                        val bytes=ByteArrayOutputStream();val buffer=ByteArray(3200)
                        while(bytes.size()<16000*2*6) {
                            ensureActive();val n=rec.read(buffer,0,minOf(buffer.size,16000*2*6-bytes.size()))
                            check(n>0){"Microphone recording failed"};bytes.write(buffer,0,n)
                        }
                        bytes.toByteArray()
                    }finally {try {rec.stop()}catch(_:Exception){};rec.release();recorder=null}
                }
                hint.text="Checking that recording…"
                val result=withContext(Dispatchers.IO){ServerApi(this@VoiceEnrolActivity).sendVoiceSample(ticket,index,pcm)}
                index=result.optInt("samples");complete=result.optBoolean("complete")
                if(complete)finished() else showPhrase()
            }catch(e:CancellationException){throw e}
            catch(e:Exception){
                hint.text=e.message?:"That recording did not work. Try again."
                record.text="Check progress / retry";record.isEnabled=true;hear.isEnabled=false
                // An upload may have succeeded even when its response was lost.
                record.setOnClickListener {start("","")}
            }
        }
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
            else {record.text="Continue setup";record.isEnabled=true;record.setOnClickListener {details()}}
        }
    }
    override fun onPause(){job?.cancel();try {recorder?.stop()}catch(_:Exception){};tts?.stop();VoiceIdSettings.enrolling=false;GhostService.syncWake(this);super.onPause()}
    override fun onDestroy(){tts?.shutdown();super.onDestroy()}
}
