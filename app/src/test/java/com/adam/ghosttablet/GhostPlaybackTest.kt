package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class GhostPlaybackTest {
    private class Output:SpeechAudioOutput {
        var accepted=0; var head=0; var releases=0; var zeroOnce=false
        override val playbackHead:Int get()=head
        override fun write(pcm:ByteArray,offset:Int,count:Int):Int {
            if(zeroOnce) { zeroOnce=false; return 0 }
            val n=minOf(120,count); accepted+=n; return n
        }
        override fun pause() {}
        override fun flush() { head=0; accepted=0 }
        override fun play() {}
        override fun stop() {}
        override fun release() { releases++ }
    }
    @Test fun retriesShortAndZeroWritesWithoutLosingSamples() {
        val out=Output().apply { zeroOnce=true }; val player=GhostSpeechPlayback(out)
        player.write(ByteArray(2002)) { true }
        assertEquals(2002,out.accepted)
        assertFalse(player.sample().active)
        out.head=480; assertTrue(player.sample().active)
        out.head=1001; assertFalse(player.sample().active)
        player.close()
    }
    @Test fun interruptResetsTimelineAndAcceptsANewTurn() {
        val out=Output(); val player=GhostSpeechPlayback(out)
        player.write(ByteArray(1920)) { true }
        out.head=100; assertTrue(player.sample().active)
        player.interrupt(); assertFalse(player.sample().active)
        player.write(ByteArray(960)) { true }
        out.head=1; assertTrue(player.sample().active)
        out.head=480; assertFalse(player.sample().active)
        player.close()
    }
    @Test fun cancellationDoesNotWriteTheRestOfTheChunk() {
        val out=Output(); val player=GhostSpeechPlayback(out)
        player.write(ByteArray(9600)) { out.accepted<960 }
        assertEquals(960,out.accepted)
        player.interrupt(); out.head=1; assertFalse(player.sample().active)
        player.close()
    }
    @Test fun closeIsIdempotentAndClearsTheFace() {
        val out=Output(); val player=GhostSpeechPlayback(out)
        player.close(); player.close()
        player.write(ByteArray(960)) { true }
        assertEquals(1,out.releases); assertEquals(0,out.accepted)
        assertFalse(GhostSpeech.snapshot.enabled)
    }
    @Test fun bufferedAudioCountsAsSpeakingBeforeThePlaybackHeadMoves() {
        val out=Output();val player=GhostSpeechPlayback(out)
        player.write(ByteArray(1920)){true}
        assertFalse(player.sample().active)
        assertTrue(player.hasPendingAudio())
        out.head=480;assertTrue(player.hasPendingAudio())
        out.head=960;assertFalse(player.hasPendingAudio())
        player.close()
    }
    @Test fun interruptAndCloseClearPendingAudioImmediately() {
        val out=Output();val player=GhostSpeechPlayback(out)
        player.write(ByteArray(1920)){true};assertTrue(player.hasPendingAudio())
        player.interrupt();assertFalse(player.hasPendingAudio())
        player.write(ByteArray(960)){true};assertTrue(player.hasPendingAudio())
        player.close();assertFalse(player.hasPendingAudio())
    }
    @Test fun failedWritesReportAnErrorInsteadOfInventingQueuedSamples() {
        var failure=0
        val out=object:SpeechAudioOutput {
            override val playbackHead=0
            override fun write(pcm:ByteArray,offset:Int,count:Int)= -6
            override fun pause(){};override fun flush(){};override fun play(){};override fun stop(){};override fun release(){}
        }
        val player=GhostSpeechPlayback(out){failure=it}
        player.write(ByteArray(960)){true}
        assertEquals(-6,failure);assertFalse(player.hasPendingAudio());player.close()
    }
}



