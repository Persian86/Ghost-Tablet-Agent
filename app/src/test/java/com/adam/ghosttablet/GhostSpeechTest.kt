package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class GhostSpeechTest {
    private fun tone(frequency:Double,samples:Int=480):ByteArray=ByteArray(samples*2).also { pcm ->
        for(i in 0 until samples) {
            val v=(sin(2*PI*frequency*i/24000)*5000).toInt()
            pcm[i*2]=v.toByte(); pcm[i*2+1]=(v shr 8).toByte()
        }
    }
    @Test fun silenceClosesAndSignalsFollowRealAudio() {
        val quiet=SpeechAnalysis.frames(ByteArray(960)).single().shape
        assertEquals(0f,quiet.opening,0f)
        val low=SpeechAnalysis.frames(tone(500.0)).single().shape
        val wide=SpeechAnalysis.frames(tone(1500.0)).single().shape
        assertTrue(low.opening>0f && wide.opening>0f)
        assertTrue(low.width< -.8f && wide.width>.8f)
    }
    @Test fun framesAccountForPartialWindows() {
        val windows=SpeechAnalysis.frames(tone(500.0,1001))
        assertEquals(listOf(480,480,41),windows.map { it.samples })
    }
    @Test fun queuedAudioWaitsForPlaybackHead() {
        val timeline=SpeechTimeline()
        timeline.append(1000,SpeechAnalysis.frames(tone(500.0)))
        assertFalse(timeline.at(999).active)
        assertTrue(timeline.at(1000).active)
        assertFalse(timeline.at(1480).active)
    }
    @Test fun windowsDoNotDriftAcrossChunkBoundaries() {
        val timeline=SpeechTimeline()
        timeline.append(0,SpeechAnalysis.frames(tone(500.0)))
        timeline.append(480,SpeechAnalysis.frames(tone(1500.0)))
        assertTrue(timeline.at(479).width<0)
        assertTrue(timeline.at(480).width>0)
        assertFalse(timeline.at(960).active)
    }
    @Test fun interruptionClearsPendingShapes() {
        val timeline=SpeechTimeline()
        timeline.append(0,SpeechAnalysis.frames(tone(500.0)))
        timeline.clear()
        assertFalse(timeline.at(0).active)
    }
    @Test fun playbackHeadWrapsAndResets() {
        val head=SpeechPlaybackHead()
        assertEquals(4294967290L,head.advance(-6))
        assertEquals(4294967298L,head.advance(2))
        head.reset(); assertEquals(3L,head.advance(3))
    }
    @Test fun oldSessionsCannotOverwriteTheNewSpeaker() {
        val old=Any(); val fresh=Any()
        GhostSpeech.bind(old); GhostSpeech.bind(fresh)
        GhostSpeech.publish(fresh,SpeechShape(true,.5f,.7f,-.8f))
        GhostSpeech.release(old)
        GhostSpeech.publish(old,SpeechShape())
        assertTrue(GhostSpeech.snapshot.enabled && GhostSpeech.snapshot.shape.active)
        assertEquals(.7f,GhostSpeech.snapshot.shape.opening,0f)
        GhostSpeech.release(fresh); assertFalse(GhostSpeech.snapshot.enabled)
    }
}



