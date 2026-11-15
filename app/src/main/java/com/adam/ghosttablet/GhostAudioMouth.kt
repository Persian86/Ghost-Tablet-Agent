package com.adam.ghosttablet

import android.media.AudioTrack

/** Android adapter; playback bookkeeping is covered by JVM tests. */
internal class GhostAudioMouth(track:AudioTrack,private val failed:(Int)->Unit={}) {
    private val player=GhostSpeechPlayback(object:SpeechAudioOutput {
        override val playbackHead:Int get()=track.playbackHeadPosition
        override fun write(pcm:ByteArray,offset:Int,count:Int)=track.write(pcm,offset,count,AudioTrack.WRITE_NON_BLOCKING)
        override fun pause() { track.pause() }
        override fun flush() { track.flush() }
        override fun play() { track.play() }
        override fun stop() { track.stop() }
        override fun release() { track.release() }
    }) { android.util.Log.w("GhostSpeech","AudioTrack write failed: $it");failed(it) }
    fun write(pcm:ByteArray,keepWriting:()->Boolean)=player.write(pcm,keepWriting)
    fun sample()=player.sample()
    fun hasPendingAudio()=player.hasPendingAudio()
    fun interrupt()=player.interrupt()
    fun close()=player.close()
}
