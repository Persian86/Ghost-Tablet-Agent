package com.adam.ghosttablet

import java.util.ArrayDeque
import kotlin.math.*

internal data class SpeechShape(val active:Boolean=false,val level:Float=0f,val opening:Float=0f,val width:Float=0f)
internal data class SpeechWindow(val samples:Int,val shape:SpeechShape)
internal data class SpeechSnapshot(val enabled:Boolean=false,val shape:SpeechShape=SpeechShape())

/** Immutable cross-thread snapshot. An old session cannot clear a new speaker. */
internal object GhostSpeech {
    private var owner:Any?=null
    @Volatile var snapshot=SpeechSnapshot(); private set
    @Synchronized fun bind(token:Any) { owner=token; snapshot=SpeechSnapshot(true) }
    @Synchronized fun publish(token:Any,shape:SpeechShape) { if(owner===token) snapshot=SpeechSnapshot(true,shape) }
    @Synchronized fun release(token:Any) { if(owner===token) { owner=null; snapshot=SpeechSnapshot() } }
}

/** Audio-derived vowel-like shapes, not a phoneme recognizer or a mouth oscillator. */
internal object SpeechAnalysis {
    fun frames(pcm:ByteArray,rate:Int=24000):List<SpeechWindow> {
        require(rate>0)
        val hop=max(1,rate/50)
        return (0 until pcm.size/2 step hop).map { start ->
            val count=min(hop,pcm.size/2-start)
            val samples=DoubleArray(count) { i ->
                val at=(start+i)*2
                ((pcm[at+1].toInt() shl 8) or (pcm[at].toInt() and 255)).toShort()/32768.0
            }
            val rms=sqrt(samples.sumOf { it*it }/count)
            val level=(rms*8.192).toFloat().coerceIn(0f,1f)
            fun energy(frequency:Double):Double {
                val coefficient=2*cos(2*PI*frequency/rate)
                var a=0.0; var b=0.0
                for(i in samples.indices) {
                    val value=samples[i]*(.5-.5*cos(2*PI*i/max(1,count-1)))+coefficient*a-b
                    b=a; a=value
                }
                return max(0.0,a*a+b*b-coefficient*a*b)
            }
            val shape=if(rms<.0028) SpeechShape(true) else {
                val low=energy(500.0); val mid=energy(1500.0); val high=energy(2500.0)
                val total=low+mid+high+1e-12
                val width=((mid+high*.3)/total*2-1).toFloat().coerceIn(-1f,1f)
                val opening=(level.toDouble().pow(.65)*(.7+.3*low/total)).toFloat().coerceIn(0f,1f)
                SpeechShape(true,level,opening,width)
            }
            SpeechWindow(count,shape)
        }
    }
}

internal class SpeechTimeline {
    private data class Frame(val start:Long,val end:Long,val shape:SpeechShape)
    private val frames=ArrayDeque<Frame>()
    fun append(start:Long,windows:List<SpeechWindow>) {
        var cursor=start
        for(window in windows) { frames.addLast(Frame(cursor,cursor+window.samples,window.shape)); cursor+=window.samples }
        while(frames.size>2048) frames.removeFirst()
    }
    fun at(head:Long):SpeechShape {
        while(frames.isNotEmpty() && frames.first.end<=head) frames.removeFirst()
        val frame=frames.peekFirst() ?: return SpeechShape()
        return if(head>=frame.start) frame.shape else SpeechShape()
    }
    fun clear()=frames.clear()
}

/** AudioTrack's unsigned 32-bit frame counter can wrap during a long session. */
internal class SpeechPlaybackHead {
    private var previous=0L
    private var wraps=0L
    fun advance(raw:Int):Long {
        val value=raw.toLong() and 0xffff_ffffL
        if(value<previous && previous-value>0x8000_0000L) wraps+=0x1_0000_0000L
        previous=value
        return wraps+value
    }
    fun reset() { previous=0; wraps=0 }
}



