package com.adam.ghosttablet

import org.junit.Assert.*
import org.json.JSONObject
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

    private fun a(vararg kv: String) = JSONObject().apply { kv.toList().chunked(2).forEach { put(it[0], it[1]) } }

    @Test fun musicStartingAnywhereStopsTheListening() {
        assertTrue(MusicHandoff.startsMusic("speaker_music", a("query", "jazz", "where", "kitchen"), "Playing Kind of Blue on Kitchen Echo."))
        assertTrue("default action is play", MusicHandoff.startsMusic("speaker_music", a("query", "acdc"), "Done."))
        assertTrue(MusicHandoff.startsMusic("speaker_music", a("action", "resume"), "Resumed."))
        assertTrue(MusicHandoff.startsMusic("play_music", a("query", "wiggles"), "Playing The Wiggles on Lounge Echo."))
        assertTrue(MusicHandoff.startsMusic("media", a("action", "play"), "play on Spotify"))
        assertTrue(MusicHandoff.startsMusic("music_follow", a(), "Moved the music to the Kitchen Echo."))
        assertTrue(MusicHandoff.startsMusic("spotify_extra", a("action", "more"), "Playing more from Powderfinger."))
        assertTrue(MusicHandoff.startsMusic("morning_routine", a(), "Starting your morning routine."))
    }

    @Test fun pausingAskingOrFailingKeepsListening() {
        assertFalse(MusicHandoff.startsMusic("speaker_music", a("action", "pause"), "Paused."))
        assertFalse(MusicHandoff.startsMusic("media", a("action", "pause"), "pause on Spotify"))
        assertFalse(MusicHandoff.startsMusic("music_follow", a("action", "on"), "Music will follow you from room to room when you talk to me."))
        assertFalse(MusicHandoff.startsMusic("spotify_extra", a("action", "like"), "Liked it."))
        assertFalse(MusicHandoff.startsMusic("play_music", a(), "What should I play?"))
        assertFalse(MusicHandoff.startsMusic("play_music", a("query", "x"), "Nothing is playing Spotify right now. Which speaker should it play on — for example the kitchen Echo, or everywhere? (Use speaker_music with where set to that speaker.)"))
        assertFalse(MusicHandoff.startsMusic("speaker_music", a("query", "x"), "Couldn't reach the Echo: no answer"))
        assertFalse(MusicHandoff.startsMusic("play_music", a("query", "zzz"), "I couldn't find zzz on Spotify."))
        assertFalse(MusicHandoff.startsMusic("weather", a(), "Sunny."))
    }

    @Test fun musicStartedHangsUpOnceWithoutBringingMusicBack() {
        MusicHandoff.takeHangUp()
        MusicHandoff.heard("stop")                 // resume off
        MusicHandoff.musicStarted()
        assertTrue(MusicHandoff.hangUpPending())
        assertTrue(MusicHandoff.takeHangUp())
        assertFalse(MusicHandoff.hangUpPending())
        assertFalse("music on an Echo isn't this device's to resume", MusicHandoff.pure().first)
    }
}
