package com.adam.ghosttablet
import org.junit.Assert.*
import org.junit.Test

class HubNavigationTest {
    @Test fun wakeConversationOpensGhostAndFinishingReturnsHome() {
        val navigation=HubNavigation();navigation.select(HubNavigation.Page.CALENDAR)
        assertTrue(navigation.voice("connecting"));assertEquals(HubNavigation.Page.GHOST,navigation.page)
        for(state in listOf("listening","thinking","speaking","listening")) {
            assertFalse(navigation.voice(state));assertEquals(HubNavigation.Page.GHOST,navigation.page)
        }
        navigation.voice("idle");assertEquals(HubNavigation.Page.HOME,navigation.page);assertFalse(navigation.talking)
    }
    @Test fun quickPageSelectionDuringSpeechDoesNotRestartOrEndConversation() {
        val navigation=HubNavigation();navigation.voice("listening")
        navigation.select(HubNavigation.Page.ROOMS)
        navigation.voice("speaking");assertEquals(HubNavigation.Page.ROOMS,navigation.page)
        assertTrue(navigation.talking)
        navigation.voice("idle");assertEquals(HubNavigation.Page.HOME,navigation.page)
    }
    @Test fun failedSetupReturnsHomeAndNextConversationCanOpenAgain() {
        val navigation=HubNavigation();navigation.voice("connecting");navigation.voice("idle")
        assertEquals(HubNavigation.Page.HOME,navigation.page)
        assertTrue(navigation.voice("listening"));assertEquals(HubNavigation.Page.GHOST,navigation.page)
    }
    @Test fun passiveWakeListeningDoesNotCoverManualPages() {
        val navigation=HubNavigation()
        for(page in HubNavigation().ring) {
            navigation.select(page);navigation.voice("idle");assertEquals(page,navigation.page)
        }
    }
    @Test fun rotationRetainsSelectedPageAndIgnoresInvalidSavedPage() {
        val navigation=HubNavigation();navigation.restore("CALENDAR")
        assertEquals(HubNavigation.Page.CALENDAR,navigation.page)
        navigation.restore("untrusted-page");assertEquals(HubNavigation.Page.HOME,navigation.page)
    }
    @Test fun lateVoiceCallbackCannotReopenGhostAfterEnd() {
        val navigation=HubNavigation();navigation.voice("listening");navigation.voice("idle")
        navigation.voice(HubNavigation.stateForSession("speaking",false))
        assertEquals(HubNavigation.Page.HOME,navigation.page);assertFalse(navigation.talking)
        navigation.voice(HubNavigation.stateForSession("connecting",true))
        assertEquals(HubNavigation.Page.GHOST,navigation.page)
    }
    @Test fun presenceChoosesHomeOrGhostAndConversationHasPriority() {
        val navigation=HubNavigation()
        navigation.presence(false);assertEquals(HubNavigation.Page.GHOST,navigation.page)
        navigation.presence(true);assertEquals(HubNavigation.Page.HOME,navigation.page)
        navigation.voice("listening");navigation.presence(false)
        assertEquals(HubNavigation.Page.GHOST,navigation.page)
        navigation.voice("idle");assertEquals(HubNavigation.Page.GHOST,navigation.page)
        navigation.voice("listening");navigation.presence(true);assertEquals(HubNavigation.Page.GHOST,navigation.page)
        navigation.voice("idle");assertEquals(HubNavigation.Page.HOME,navigation.page)
    }
    @Test fun manualPagesSurviveUnchangedOrUnknownPresence() {
        val navigation=HubNavigation();navigation.presence(true);navigation.select(HubNavigation.Page.CALENDAR)
        navigation.presence(true);navigation.presence(null)
        assertEquals(HubNavigation.Page.CALENDAR,navigation.page)
        navigation.presence(false);assertEquals(HubNavigation.Page.GHOST,navigation.page)
    }
    @Test fun onTheGalaxyHomeGhostTalksRightThere() {
        val navigation=HubNavigation().apply {galaxy=true}
        assertTrue(navigation.withGhost);assertTrue(navigation.voice("connecting"));assertEquals(HubNavigation.Page.HOME,navigation.page)
        navigation.voice("speaking");navigation.voice("idle");assertEquals(HubNavigation.Page.HOME,navigation.page)
        navigation.select(HubNavigation.Page.ROOMS);navigation.voice("listening");assertEquals(HubNavigation.Page.GHOST,navigation.page)
        navigation.voice("idle");assertEquals(HubNavigation.Page.HOME,navigation.page)
        navigation.presence(false);assertEquals(HubNavigation.Page.HOME,navigation.page)
    }
    @Test fun theClassicHomeIsItsOwnPageOnlyWithGalaxy() {
        val classic=HubNavigation();classic.select(HubNavigation.Page.NEWS);assertEquals(HubNavigation.Page.HOME,classic.page)
        classic.restore("NEWS");assertEquals(HubNavigation.Page.HOME,classic.page);assertFalse(HubNavigation.Page.NEWS in classic.ring)
        val galaxy=HubNavigation().apply {galaxy=true};galaxy.swipe(-1);assertEquals(HubNavigation.Page.NEWS,galaxy.page)
        galaxy.restore("NEWS");assertEquals(HubNavigation.Page.NEWS,galaxy.page);galaxy.swipe(1);assertEquals(HubNavigation.Page.HOME,galaxy.page)
        assertEquals(galaxy.ring.size,galaxy.ring.distinct().size)
    }
}
