package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class YouTubeNavigationTest {
    @Test fun askingGhostForYouTubeKeepsThePageOpenAfterTheReply() {
        val n=HubNavigation();n.voice("connecting");n.openYouTube()
        assertEquals(HubNavigation.Page.YOUTUBE,n.page)
        n.voice("idle");assertEquals(HubNavigation.Page.YOUTUBE,n.page)
    }
    @Test fun aPlayingVideoIsNotInterruptedByIdleOrPresence() {
        val n=HubNavigation();n.select(HubNavigation.Page.YOUTUBE)
        assertFalse(n.idle(600000,60,true));assertEquals(HubNavigation.Page.YOUTUBE,n.page)
        assertFalse(n.presence(false,true));assertEquals(HubNavigation.Page.YOUTUBE,n.page)
        assertTrue(n.idle(600000,60,false));assertEquals(HubNavigation.Page.HOME,n.page)
    }
    @Test fun talkingFromYouTubeComesBackToIt() {
        val n=HubNavigation();n.select(HubNavigation.Page.YOUTUBE)
        n.voice("listening");assertEquals(HubNavigation.Page.GHOST,n.page)
        n.voice("idle");assertEquals(HubNavigation.Page.YOUTUBE,n.page)
    }
    @Test fun youTubeSitsAfterMarqueeWithItsOwnIcon() {
        val n=HubNavigation();n.select(HubNavigation.Page.MARQUEE)
        assertEquals(HubNavigation.Page.YOUTUBE,n.neighbour(-1))
        assertNotEquals(hubPageIcon(HubNavigation.Page.MARQUEE),hubPageIcon(HubNavigation.Page.YOUTUBE))
    }
}
