package com.adam.ghosttablet

internal interface SpeechAudioOutput {
    val playbackHead:Int
    fun write(pcm:ByteArray,offset:Int,count:Int):Int
    fun pause(); fun flush(); fun play(); fun stop(); fun release()
}

/** Playback bookkeeping independent of Android, so short writes/reset are testable. */
internal class GhostSpeechPlayback(private val output:SpeechAudioOutput,private val error:(Int)->Unit={}) {
    private val lock=Any()
    private val timeline=SpeechTimeline()
    private val head=SpeechPlaybackHead()
    private var submitted=0L
    private var generation=0
    private var closed=false
    init { GhostSpeech.bind(this) }
    fun write(pcm:ByteArray,keepWriting:()->Boolean) {
        val token=synchronized(lock) { if(closed) return; generation }
        val windows=SpeechAnalysis.frames(pcm)
        synchronized(lock) {
            if(closed || token!=generation || !keepWriting()) return
            timeline.append(submitted,windows)
        }
        var offset=0
        while(offset+1<pcm.size && keepWriting()) {
            val written=synchronized(lock) {
                if(closed || token!=generation) return
                output.write(pcm,offset,minOf(960,pcm.size-offset) and -2).also { if(it>0) submitted+=it/2 }
            }
            if(written==0) { Thread.sleep(5); continue }
            if(written<0) { synchronized(lock) { timeline.clear() }; error(written); return }
            offset+=written
        }
    }
    fun sample():SpeechShape=synchronized(lock) {
        if(closed) return@synchronized SpeechShape()
        val shape=try {
            val position=head.advance(output.playbackHead)
            if(position>0 && position<submitted) timeline.at(position) else SpeechShape()
        } catch(_:IllegalStateException) { SpeechShape() }
        GhostSpeech.publish(this,shape)
        shape
    }
    fun hasPendingAudio():Boolean=synchronized(lock) {
        if(closed)return@synchronized false
        try {head.advance(output.playbackHead)<submitted} catch(_:IllegalStateException){false}
    }
    fun interrupt()=synchronized(lock) {
        if(closed) return@synchronized
        generation++; output.pause(); output.flush()
        submitted=0; head.reset(); timeline.clear()
        GhostSpeech.publish(this,SpeechShape()); output.play()
    }
    fun close()=synchronized(lock) {
        if(closed) return@synchronized
        closed=true; generation++; timeline.clear()
        try { output.stop() } catch(_:Exception) {}
        try { output.release() } catch(_:Exception) {} finally { GhostSpeech.release(this) }
    }
}



