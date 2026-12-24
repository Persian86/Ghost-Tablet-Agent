package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class MarqueeNavigationTest {
    @Test fun confirmedPlaybackReturnsToMarqueeOnlyWhenConversationEnds() {
        val n=HubNavigation();n.voice("connecting");assertTrue(n.returnToMarquee())
        n.voice("speaking");assertEquals(HubNavigation.Page.GHOST,n.page)
        n.voice("idle");assertEquals(HubNavigation.Page.MARQUEE,n.page)
    }
    @Test fun manualNavigationOverridesAPlaybackReturnAndCannotBeReclaimed() {
        val n=HubNavigation();n.voice("connecting");assertTrue(n.returnToMarquee())
        n.select(HubNavigation.Page.ROOMS);assertFalse(n.returnToMarquee())
        n.voice("idle");assertEquals(HubNavigation.Page.HOME,n.page)
        assertFalse(n.returnToMarquee())
    }
    @Test fun mediaIsPartOfTheSwipeCycleAndSavedPage() {
        val n=HubNavigation();n.select(HubNavigation.Page.CAMERAS);n.swipe(-1)
        assertEquals(HubNavigation.Page.MARQUEE,n.page)
        val restored=HubNavigation();restored.restore(n.page.name);assertEquals(n.page,restored.page)
        n.swipe(-1);assertEquals(HubNavigation.Page.YOUTUBE,n.page)
        n.swipe(-1);assertEquals(HubNavigation.Page.SPOTIFY,n.page)
        n.swipe(-1);assertEquals(HubNavigation.Page.CALENDAR,n.page)
    }
    @Test fun playingMediaIsNotReplacedByIdleOrPresenceNavigation() {
        val n=HubNavigation();n.select(HubNavigation.Page.MARQUEE)
        assertFalse(n.idle(600000,60,true));assertEquals(HubNavigation.Page.MARQUEE,n.page)
        assertFalse(n.presence(false,true));assertEquals(HubNavigation.Page.MARQUEE,n.page)
        assertTrue(n.idle(600000,60,false));assertEquals(HubNavigation.Page.HOME,n.page)
    }
    @Test fun conversationReturnsToMediaAndManualNavigationOverridesIt() {
        val n=HubNavigation();n.select(HubNavigation.Page.MARQUEE)
        n.voice("connecting");assertEquals(HubNavigation.Page.GHOST,n.page)
        n.voice("speaking");n.voice("idle");assertEquals(HubNavigation.Page.MARQUEE,n.page)
        n.voice("connecting");n.select(HubNavigation.Page.HOME);n.voice("idle")
        assertEquals(HubNavigation.Page.HOME,n.page)
    }
    @Test fun ordinaryConversationsKeepTheirHomeReturnBehaviour() {
        val n=HubNavigation();n.voice("connecting");n.voice("idle")
        assertEquals(HubNavigation.Page.HOME,n.page)
    }
    @Test fun launchAndNavigationDoNotExposeCredentialsOrLeaveMarquee() {
        assertTrue(MarqueeLink.valid("https://media.test/marquee/"))
        for(url in listOf("javascript:alert(1)","file:///movies","https://user:password@media.test/","https://media.test/?token=secret"))
            assertFalse(MarqueeLink.valid(url))
        assertTrue(MarqueeLink.sameOrigin("https://media.test/","https://media.test:443/#/play/fixture"))
        assertFalse(MarqueeLink.sameOrigin("https://media.test/","https://other.test/"))
        assertFalse(MarqueeLink.sameOrigin("https://media.test/","http://media.test/"))
    }
}
