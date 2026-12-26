package com.adam.ghosttablet

import android.content.Context
import android.os.SystemClock
import java.util.concurrent.Executors

/** Reuses the already-authorized live mic; it never opens a microphone itself. */
/** For greeting people by name when that's on, and for child safety whenever that's on: the server needs to know
 *  whether it still hears a known adult. */
internal class VoiceIdentityProbe(context:Context,private val changed:(String?)->Unit) {
    private val ctx=context.applicationContext
    private val executor=Executors.newSingleThreadExecutor()
    private val buffer=ByteArray(16000*2*4)
    private var used=0
    private var nextAt=0L
    @Volatile private var busy=false
    @Volatile private var closed=false
    private var lastPerson:String?=null
    private var haveResult=false
    fun accept(pcm:ByteArray,count:Int,ghostSpeaking:Boolean) {
        if(closed || !wanted() || VoiceIdSettings.enrolling) {used=0;return}
        val now=SystemClock.elapsedRealtime()
        if(busy || now<nextAt){used=0;return}
        if(ghostSpeaking) {
            if(used>=16000*2*2) submit(now) else used=0
            return
        }
        val n=minOf(count,buffer.size-used)
        System.arraycopy(pcm,0,buffer,used,n);used+=n
        if(used==buffer.size)submit(now)
    }
    private fun wanted()=VoiceIdSettings.enabled(ctx) || ChildSafe.state.on
    private fun submit(now:Long) {
        val sample=buffer.copyOf(used);used=0;busy=true;nextAt=now+15_000
        try { executor.execute {
            try {
                val response=ServerApi(ctx).identifyVoice(sample)
                if(closed || !VoiceIdSettings.enabled(ctx))return@execute     // child safety only: the server already knows
                val who=response.optString("person").takeIf {it.isNotBlank() && it!="null"}
                val reason=response.optString("reason")
                if(who!=null || reason in setOf("unknown","ambiguous")) {
                    if(!haveResult || who!=lastPerson){haveResult=true;lastPerson=who;changed(who)}
                }
            } catch(_:Exception) { /* Offline/unavailable never becomes a guessed identity. */ }
            finally {busy=false}
        } } catch(_:java.util.concurrent.RejectedExecutionException) {busy=false}
    }
    fun close(){closed=true;used=0;executor.shutdownNow()}
}
