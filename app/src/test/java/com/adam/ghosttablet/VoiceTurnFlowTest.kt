package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class VoiceTurnFlowTest {
    @Test fun onlyPendingCallsAreCancelledAtEndSoCompletedPlaybackCanStart() {
        val gate=VoiceToolGate();gate.register("completed");gate.claim("completed");gate.finish("completed")
        gate.register("pending");gate.claim("pending");gate.register("queued")
        assertTrue(gate.running("pending"));assertFalse(gate.running("completed"))
        assertEquals(setOf("pending","queued"),gate.pendingIds().toSet())
        gate.cancel(listOf("pending"));assertFalse(gate.running("pending"))
        gate.stop();assertTrue(gate.pendingIds().isEmpty())
    }
    @Test fun completionWaitsForTheSpeakerToDrain() {
        val flow=VoiceTurnFlow();flow.ready();assertEquals("listening",flow.next(false))
        assertEquals("speaking",flow.next(true));flow.completed()
        assertNull(flow.next(true));assertEquals("listening",flow.next(false))
    }
    @Test fun toolsShowThinkingUntilAudioOrCompletion() {
        val flow=VoiceTurnFlow();flow.ready();flow.processing()
        assertEquals("thinking",flow.next(false));assertEquals("speaking",flow.next(true))
        flow.completed();assertNull(flow.next(true));assertEquals("listening",flow.next(false))
    }
    @Test fun interruptedPlaybackReturnsToListeningWithoutEndingTheSession() {
        val flow=VoiceTurnFlow();flow.ready();flow.processing();flow.next(true)
        flow.interrupted();assertEquals("listening",flow.next(false))
        assertEquals("speaking",flow.next(true))
    }
    @Test fun stoppedSessionsCannotResurrectTheirPresentation() {
        val flow=VoiceTurnFlow();flow.ready();flow.next(true);flow.stop()
        assertEquals("idle",flow.next(false));flow.ready();flow.processing();assertNull(flow.next(true))
    }
    @Test fun identicalPlaybackSamplesDoNotFloodTheUi() {
        val flow=VoiceTurnFlow();flow.ready();flow.next(true)
        repeat(200){assertNull(flow.next(true))}
    }
    @Test fun setupDoesNotPretendToBeListening() {
        val flow=VoiceTurnFlow();flow.processing();assertNull(flow.next(false))
        flow.ready();assertEquals("thinking",flow.next(false))
    }
    @Test fun returningScreensReadStateWithoutConsumingAnUpdate() {
        val flow=VoiceTurnFlow();assertEquals("connecting",flow.state(false))
        flow.ready();assertEquals("speaking",flow.state(true));assertEquals("speaking",flow.next(true))
        assertEquals("listening",flow.state(false));assertEquals("listening",flow.next(false))
    }
    @Test fun outstandingActionsKeepThinkingEvenIfATurnBoundaryArrivesEarly() {
        val flow=VoiceTurnFlow();val gate=VoiceToolGate();flow.ready();gate.register("a");gate.claim("a")
        flow.completed();assertEquals("thinking",flow.next(false,gate.pending()))
        gate.finish("a");assertEquals("listening",flow.next(false,gate.pending()))
    }
    @Test fun transcriptSnapshotsAreClearedExactlyOnce() {
        val transcript=VoiceTurnTranscript();transcript.input(" hello");transcript.input(" Ghost ")
        transcript.output("Hi ");transcript.output("there")
        assertEquals(VoiceTurnTranscript.Turn("hello Ghost","Hi there"),transcript.take())
        assertEquals(VoiceTurnTranscript.Turn("",""),transcript.take())
    }
    @Test fun stopPreventsTheNextQueuedToolFromStarting() {
        val gate=VoiceToolGate();gate.register("a");gate.register("b")
        assertTrue(gate.claim("a"));gate.stop()
        assertFalse(gate.claim("b"));assertFalse(gate.finish("a"));assertFalse(gate.respond("a"))
    }
    @Test fun individualCancellationLeavesOtherCallsAvailable() {
        val gate=VoiceToolGate();gate.register("a");gate.register("b");gate.cancel(listOf("a"))
        assertFalse(gate.claim("a"));assertTrue(gate.claim("b"));assertTrue(gate.finish("b"));assertTrue(gate.respond("b"))
    }
    @Test fun lateResultsOfCancelledRunningCallsAreSuppressed() {
        val gate=VoiceToolGate();gate.register("a");gate.claim("a");gate.cancel(listOf("a"))
        assertFalse(gate.finish("a"));assertFalse(gate.respond("a"))
    }
    @Test fun duplicateIdsCannotRepeatAnAction() {
        val gate=VoiceToolGate();assertTrue(gate.register("a"));assertFalse(gate.register("a"))
        assertTrue(gate.claim("a"));assertFalse(gate.claim("a"));assertTrue(gate.finish("a"))
        assertFalse(gate.register("a"));assertFalse(gate.claim("a"))
    }
    @Test fun cancellationBeforeRegistrationIsStillHonoured() {
        val gate=VoiceToolGate();gate.cancel(listOf("a"));assertFalse(gate.register("a"));assertFalse(gate.claim("a"))
    }
    @Test fun cancelledGoodbyeDoesNotRemainEligibleToEndTheConversation() {
        val gate=VoiceToolGate();gate.register("bye");gate.claim("bye");gate.finish("bye")
        assertTrue(gate.respond("bye"));gate.cancel(listOf("bye"));assertFalse(gate.respond("bye"))
    }
    @Test fun dequeuedAudioRemainsPendingUntilItsWriteFinishes() {
        val epoch=VoiceAudioEpoch();val token=epoch.queued()
        assertTrue(epoch.pending());epoch.completed(token);assertFalse(epoch.pending())
    }
    @Test fun oldAudioWritersCannotConsumeTheNewTurnPacketCount() {
        val epoch=VoiceAudioEpoch();val old=epoch.queued();epoch.clear();val fresh=epoch.queued()
        assertNotEquals(old,fresh);epoch.completed(old);assertTrue(epoch.pending())
        epoch.completed(fresh);assertFalse(epoch.pending())
    }
    @Test fun multiplePacketsMustAllFinishBeforeListeningReturns() {
        val epoch=VoiceAudioEpoch();val a=epoch.queued();val b=epoch.queued()
        epoch.completed(a);assertTrue(epoch.pending());epoch.completed(b);assertFalse(epoch.pending())
    }
    private class Route:VoiceRouteOutput {
        var changes=0
        var rejectSpeaker=false
        override var mode=7
            set(value){changes++;field=value}
        override var speaker=false
            set(value){changes++;if(rejectSpeaker){rejectSpeaker=false;throw IllegalStateException()};field=value}
    }
    @Test fun endingBeforeAudioStartupDoesNotTouchAnotherAppsRoute() {
        val output=Route();val route=VoiceAudioRoute(output);route.release()
        assertEquals(0,output.changes);assertEquals(7,output.mode);assertFalse(output.speaker)
    }
    @Test fun acquiredAudioRestoresItsExactPreviousRouteOnlyOnce() {
        val output=Route();val route=VoiceAudioRoute(output);route.acquire(3)
        assertEquals(3,output.mode);assertTrue(output.speaker)
        route.release();val changes=output.changes;route.release()
        assertEquals(7,output.mode);assertFalse(output.speaker);assertEquals(changes,output.changes)
    }
    @Test fun partialRouteAcquisitionStillRestoresThePreviousSettings() {
        val output=Route();val route=VoiceAudioRoute(output);output.rejectSpeaker=true
        try {route.acquire(3);fail("Expected route failure")}catch(_:IllegalStateException){}
        route.release();assertEquals(7,output.mode);assertFalse(output.speaker)
    }
}
