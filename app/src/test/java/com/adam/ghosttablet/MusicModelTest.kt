package com.adam.ghosttablet

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MusicModelTest {
    private val playing = JSONObject("""{"connected":true,"playing":true,"progress_ms":60000,"shuffle":false,
        "item":{"uri":"spotify:track:1","kind":"track","title":"My Happiness","subtitle":"Powderfinger","art":"https://i/1","duration_ms":276000},
        "device":{"id":"e1","name":"Kitchen Echo","type":"Speaker","active":true,"volume":40,"can_volume":true}}""")

    @Test fun readsWhatsPlayingAndMovesTheClockOn() {
        val st = Music.state(playing, nowMs = 1_000)
        assertTrue(st.showBar && st.playing)
        assertEquals("My Happiness", st.item!!.title)
        assertEquals("Kitchen Echo", st.device!!.name)
        assertEquals(40, st.device!!.volume)
        assertEquals(65_000L, st.progressAt(6_000))
        assertEquals(276_000L, st.progressAt(10_000_000))
        assertEquals(60_000L, st.copy(playing = false).progressAt(6_000))
        assertEquals("Playing on Kitchen Echo", Music.where(st))
        assertEquals("Paused · Kitchen Echo", Music.where(st.copy(playing = false)))
    }

    @Test fun notConnectedOrNothingLoadedHidesTheBar() {
        assertFalse(Music.state(JSONObject("""{"connected":false}"""), 0).showBar)
        assertFalse(Music.state(JSONObject("""{"connected":true,"playing":false,"item":null}"""), 0).showBar)
    }

    @Test fun searchResultsAndSpeakers() {
        val r = Music.results(JSONObject("""{"tracks":[{"uri":"spotify:track:1","kind":"track","title":"A"}],
            "artists":[],"albums":[{"uri":"","title":"no uri, skipped"}],"playlists":[{"uri":"spotify:playlist:9","kind":"playlist","title":"Chill"}]}"""))
        assertEquals(1, r.tracks.size); assertTrue(r.albums.isEmpty()); assertEquals("Chill", r.playlists[0].title)
        assertFalse(r.isEmpty)
        val speakers = Music.speakers(JSONObject("""{"devices":[
            {"id":"t1","name":"Bedroom Tab","type":"Tablet","active":false},
            {"id":"g1","name":"Everywhere","type":"CastAudio","active":false},
            {"id":"e1","name":"Kitchen Echo","type":"Speaker","active":true,"volume":null}]}"""))
        assertEquals(listOf("Kitchen Echo", "Bedroom Tab", "Everywhere"), speakers.map { it.name })
        assertNull(speakers[0].volume)
        assertEquals("Group", Music.speakerKind(speakers[2].type))
        assertTrue(Music.isHere(speakers[1], listOf("bedroom tab ", "SM-T870")))
        assertFalse(Music.isHere(speakers[0], listOf("", "SM-T870")))
    }

    @Test fun timesAndLabels() {
        assertEquals("4:36", Music.mmss(276_000)); assertEquals("0:00", Music.mmss(-5))
        assertEquals("Playlist", Music.kindLabel("playlist"))
    }

    @Test fun playPicksTheLikelyMeaning() {
        val r = Music.results(JSONObject("""{"tracks":[{"uri":"spotify:track:1","kind":"track","title":"My Happiness"}],
            "artists":[{"uri":"spotify:artist:p","kind":"artist","title":"Powderfinger"}],"albums":[],
            "playlists":[{"uri":"spotify:playlist:c","kind":"playlist","title":"Chill Sunday"}]}"""))
        assertEquals("spotify:artist:p", Music.best(r, "powderfinger")?.uri)
        assertEquals("spotify:playlist:c", Music.best(r, "  Chill   Sunday ")?.uri)
        assertEquals("spotify:track:1", Music.best(r, "happiness")?.uri)
        assertNull(Music.best(SearchResults(emptyList(), emptyList(), emptyList(), emptyList()), "x"))
    }
}
