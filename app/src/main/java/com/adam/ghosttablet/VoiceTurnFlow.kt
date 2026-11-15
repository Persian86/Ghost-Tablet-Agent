package com.adam.ghosttablet

/** Presentation follows real playback, not how quickly the network generated the audio. */
internal class VoiceTurnFlow {
    private var ready=false
    private var stopped=false
    private var processing=false
    private var last="connecting"
    @Synchronized fun ready(){if(!stopped)ready=true}
    @Synchronized fun processing(){if(!stopped)processing=true}
    @Synchronized fun completed(){processing=false}
    @Synchronized fun interrupted(){processing=false}
    @Synchronized fun stop(){stopped=true;ready=false;processing=false}
    @Synchronized fun state(playbackPending:Boolean,toolsPending:Boolean=false):String =
        when {stopped->"idle";!ready->"connecting";playbackPending->"speaking";processing || toolsPending->"thinking";else->"listening"}
    @Synchronized fun next(playbackPending:Boolean,toolsPending:Boolean=false):String? {
        val state=state(playbackPending,toolsPending)
        if(last==state)return null
        last=state;return state
    }
}

/** Transcript fragments may arrive while End takes the final snapshot on another thread. */
internal class VoiceTurnTranscript {
    data class Turn(val user:String,val assistant:String)
    private val user=StringBuilder()
    private val assistant=StringBuilder()
    @Synchronized fun input(text:String){user.append(text)}
    @Synchronized fun output(text:String){assistant.append(text)}
    @Synchronized fun take():Turn {
        val turn=Turn(user.toString().trim(),assistant.toString().trim())
        user.setLength(0);assistant.setLength(0);return turn
    }
}

/** Counts packets through both queueing and writing; interrupt invalidates the entire old epoch. */
internal class VoiceAudioEpoch {
    @Volatile var generation=0;private set
    private var packets=0
    @Synchronized fun queued():Int {packets++;return generation}
    @Synchronized fun completed(token:Int) {if(token==generation)packets=(packets-1).coerceAtLeast(0)}
    @Synchronized fun clear(){generation++;packets=0}
    @Synchronized fun pending()=packets>0
}
