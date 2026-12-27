package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class GhostVoiceTest {
    @Test fun aShortLineIsSaidInOneGo() {
        assertEquals(listOf("Good evening, Sam. You've got 2 notes."),GhostVoice.pieces("  Good evening,  Sam. You've got 2 notes. "))
        assertTrue(GhostVoice.pieces("  ").isEmpty())
    }
    @Test fun aLongOneIsCutBetweenSentencesAndNothingIsLost() {
        val text=(1..40).joinToString(" ") {"This is headline number $it, and it is worth hearing."}
        val parts=GhostVoice.pieces(text)
        assertTrue(parts.size>5);assertTrue(parts.all {it.length<=300 && it.endsWith(".")});assertEquals(text,parts.joinToString(" "))
    }
    @Test fun aSentenceThatNeverEndsIsCutBetweenWords() {
        val text=(1..200).joinToString(" ") {"word$it"}
        val parts=GhostVoice.pieces(text)
        assertTrue(parts.all {it.length<=300});assertEquals(text,parts.joinToString(" "))
        assertEquals(700,GhostVoice.pieces("a".repeat(700)).sumOf {it.length})
    }
}
