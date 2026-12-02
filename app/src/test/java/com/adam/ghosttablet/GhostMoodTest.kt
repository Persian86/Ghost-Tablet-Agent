package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class GhostMoodTest {
    @Test fun wordsSetAMoodForAMoment() {
        GhostMood.fromWords("Haha, that's a good one!", now = 1_000)
        assertEquals("laugh", GhostMood.current(2_000, 14, "speaking"))
        assertEquals("", GhostMood.current(10_000, 14, "speaking"))
        GhostMood.fromWords("Aww, I love this song", now = 20_000)
        assertEquals("love", GhostMood.current(21_000, 14, "idle"))
        GhostMood.fromWords("Just between us, nice one.", now = 30_000)
        assertEquals("wink", GhostMood.current(30_500, 14, "idle"))
        GhostMood.fromWords("The weather is fine today.", now = 40_000)
        assertEquals("", GhostMood.current(40_100, 14, "idle"))
    }

    @Test fun sleepyLateAtNightWhileIdle() {
        assertEquals("sleepy", GhostMood.current(100_000, 23, "idle"))
        assertEquals("sleepy", GhostMood.current(100_000, 4, "ready"))
        assertEquals("", GhostMood.current(100_000, 23, "speaking"))
        assertEquals("", GhostMood.current(100_000, 9, "idle"))
    }
}
