package com.adam.ghosttablet

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnpluggedTurnTest {
    @Test fun endsAfterAPauseOnceSomeoneSpoke() {
        val t = UnpluggedTurn(); t.reset(0)
        assertFalse(t.feed(0.01f, 100))
        assertFalse(t.feed(0.3f, 500))
        assertFalse(t.feed(0.02f, 900))
        assertFalse(t.feed(0.02f, 1700))
        assertTrue(t.feed(0.02f, 1850))
        assertTrue(t.spoke)
    }
    @Test fun aShortBreathDoesNotEndTheTurn() {
        val t = UnpluggedTurn(); t.reset(0)
        t.feed(0.3f, 100); t.feed(0.01f, 400)
        assertFalse(t.feed(0.3f, 1000))
        assertFalse(t.feed(0.01f, 1500))
        assertTrue(t.feed(0.01f, 2450))
    }
    @Test fun givesUpWhenNobodySpeaksAndCapsLongTurns() {
        val t = UnpluggedTurn(); t.reset(0)
        assertFalse(t.feed(0.0f, 6000)); assertTrue(t.feed(0.0f, 7000)); assertFalse(t.spoke)
        val long = UnpluggedTurn(); long.reset(0)
        assertFalse(long.feed(0.5f, 17_000)); assertTrue(long.feed(0.5f, 18_000))
    }
}
