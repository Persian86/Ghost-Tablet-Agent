package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class MusicAppTest {
    @Test fun spotifyUnlessAnotherAppIsNamed() {
        assertEquals("spotify", MusicApp.choose("", installed = { it == MusicApp.SPOTIFY }))
        assertEquals("youtubemusic", MusicApp.choose("YouTube Music", installed = { true }))
        assertEquals("", MusicApp.choose("", installed = { false }))   // no Spotify: whatever plays music
    }
}
