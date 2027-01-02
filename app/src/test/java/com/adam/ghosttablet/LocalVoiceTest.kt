package com.adam.ghosttablet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalVoiceTest {
    private val block = ByteArray(1280)                        // 40 ms
    private fun EndOfSpeech.feed(ms: Int, level: Float): EndOfSpeech.State { repeat(ms / 40) { add(block, level) }; return state }

    @Test fun oneSentence() {
        val e = EndOfSpeech()
        assertEquals(EndOfSpeech.State.WAITING, e.feed(1_000, 0.01f))
        assertEquals(EndOfSpeech.State.SPEAKING, e.feed(1_200, 0.3f))
        assertEquals(EndOfSpeech.State.SPEAKING, e.feed(400, 0.01f))      // a breath
        assertEquals(EndOfSpeech.State.SPEAKING, e.feed(600, 0.3f))
        assertEquals(EndOfSpeech.State.DONE, e.feed(1_000, 0.01f))
        assertTrue(e.audio().size / 32 in 2_900..3_800)                    // the sentence, not the silence before it
    }

    @Test fun nobodySpeaks() = assertEquals(EndOfSpeech.State.NOTHING, EndOfSpeech().feed(9_000, 0.01f))

    @Test fun aKnockIsNotASentence() {
        val e = EndOfSpeech()
        e.feed(400, 0.01f); e.feed(120, 0.6f)
        assertEquals(EndOfSpeech.State.WAITING, e.feed(1_000, 0.01f))
    }

    @Test fun aNoisyRoomStillEnds() {
        val e = EndOfSpeech()
        e.feed(4_000, 0.045f); e.feed(1_500, 0.4f)
        assertEquals(EndOfSpeech.State.DONE, e.feed(1_200, 0.045f))
    }

    @Test fun neverLongerThanTheServerTakes() {
        val e = EndOfSpeech()
        assertEquals(EndOfSpeech.State.DONE, e.feed(20_000, 0.9f))
        assertTrue(e.audio().size <= 16_000 * 2 * 15)
    }

    @Test fun waitingTime() {
        val c = VoiceClock()
        assertNull(c.answered(1_000))                          // Ghost spoke first
        for (i in 1..10) c.mic(0.3f, i * 40L)
        c.mic(0.01f, 900)
        assertEquals(1_100L, c.answered(1_500))
        assertNull(c.answered(1_600))                          // the rest of the same reply
    }

    @Test fun anAnswerInPieces() {
        val seen = mutableListOf<String>()
        val lines = sequenceOf("""{"heard":"hi"}""", """{"audio":"AAAA","rate":24000,"say":"Hello."}""", "", """{"text":"Hello. Bye.","over":true,"done":true}""")
        val r = LocalVoice.parts(lines) { p -> seen += listOf("heard", "audio", "text").first { p.has(it) } }
        assertEquals(listOf("heard", "audio", "text"), seen)
        assertEquals("hi", r.getString("heard")); assertTrue(r.getBoolean("over")); assertTrue(!r.has("audio"))
    }

    @Test fun anOlderServerSendsItAllAtOnce() {
        val r = LocalVoice.parts(sequenceOf("""{"heard":"hi","text":"Hello.","audio":"AAAA","rate":16000}""")) { }
        assertEquals("Hello.", r.getString("text"))
    }

    @Test fun halfAnAnswerIsAnError() {
        try { LocalVoice.parts(sequenceOf("""{"heard":"hi"}""")) { }; throw AssertionError("accepted") } catch (_: java.io.IOException) { }
    }
}
