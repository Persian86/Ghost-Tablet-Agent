package com.adam.ghosttablet
import org.junit.Assert.*
import org.junit.Test
class VoiceSetupAttemptTest {
    @Test fun slowHandshakeStillGetsAFullSetupWindow() {
        val gate=VoiceSetupAttempt();val id=gate.begin(0)
        assertTrue(gate.opened(id,14_000))
        assertEquals(19_000L,gate.remaining(id,15_000))
        assertNull(gate.expire(id,15_000))
        assertTrue(gate.ready(id));assertNull(gate.expire(id,40_000))
    }
    @Test fun unopenedConnectionHasItsOwnTimeout() {
        val gate=VoiceSetupAttempt();val id=gate.begin(0)
        assertNull(gate.expire(id,14_999));assertEquals(VoiceSetupAttempt.Phase.OPENING,gate.expire(id,15_000))
        assertFalse(gate.opened(id,15_001));assertFalse(gate.current(id))
    }
    @Test fun setupTimeoutIsDistinctAndRetriesOnlyOnce() {
        val gate=VoiceSetupAttempt();val first=gate.begin(0);assertTrue(gate.opened(first,1000))
        assertEquals(VoiceSetupAttempt.Phase.SETUP,gate.expire(first,21_000))
        assertTrue(gate.retry());assertFalse(gate.retry())
        val second=gate.begin(22_000);assertFalse(gate.current(first));assertFalse(gate.ready(first))
        assertTrue(gate.opened(second,23_000));assertEquals(VoiceSetupAttempt.Phase.SETUP,gate.expire(second,43_000))
        assertFalse(gate.retry());assertNull(gate.expire(second,44_000))
    }
    @Test fun stopRejectsEveryLateCallback() {
        val gate=VoiceSetupAttempt();val id=gate.begin(0);gate.stop()
        assertFalse(gate.opened(id,1));assertFalse(gate.ready(id));assertFalse(gate.current(id))
        assertNull(gate.remaining(id,100_000));assertNull(gate.expire(id,100_000));assertFalse(gate.retry())
    }
    @Test fun duplicateSetupCannotStartAudioTwiceOrTriggerRetry() {
        val gate=VoiceSetupAttempt();val id=gate.begin(0);assertTrue(gate.opened(id,1))
        assertFalse(gate.opened(id,2));assertTrue(gate.ready(id));assertFalse(gate.ready(id))
        assertFalse(gate.retry());assertNull(gate.remaining(id,200_000))
    }
    @Test fun timeoutWinningTheRaceRejectsALateReady() {
        val gate=VoiceSetupAttempt();val id=gate.begin(0);gate.opened(id,100)
        assertEquals(VoiceSetupAttempt.Phase.SETUP,gate.expire(id,20_100))
        assertFalse(gate.ready(id));assertFalse(gate.current(id))
    }
}
