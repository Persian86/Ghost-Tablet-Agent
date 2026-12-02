package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class MusicHandoffTest {
    @Test fun startedHereHangsUpOnceAndStopWordsCancelTheResume() {
        MusicHandoff.startedHere()
        assertTrue(MusicHandoff.takeHangUp())
        assertFalse("only once", MusicHandoff.takeHangUp())
        assertTrue(MusicHandoff.pure().first)
        MusicHandoff.heard("what's the weather tomorrow")
        assertTrue("an ordinary question keeps the music coming back", MusicHandoff.pure().first)
        MusicHandoff.heard("pause the music please")
        assertFalse("asked to pause: leave it paused", MusicHandoff.pure().first)
        val stop = MusicHandoff.pure().third
        listOf("stop", "turn it off", "turn the music off", "quiet", "that's enough").forEach { assertTrue(it, stop.containsMatchIn(it)) }
        listOf("play some jazz", "next song", "what's on today").forEach { assertFalse(it, stop.containsMatchIn(it)) }
    }
}
