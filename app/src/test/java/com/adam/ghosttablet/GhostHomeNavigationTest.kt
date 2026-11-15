package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class GhostHomeNavigationTest {
    @Test fun homeButtonLeavesEveryPageForTheDashboard() {
        for(page in HubNavigation.Page.values()) {
            val navigation=HubNavigation();navigation.select(page)
            navigation.home(false)
            assertEquals(HubNavigation.Page.HOME,navigation.page)
        }
    }

    @Test fun homeDuringConversationKeepsTheConversationVisible() {
        val navigation=HubNavigation();navigation.select(HubNavigation.Page.MARQUEE)
        navigation.voice("speaking");navigation.home(true)
        assertEquals(HubNavigation.Page.GHOST,navigation.page)
        assertTrue(navigation.talking)
        navigation.voice("idle")
        // An explicit Home press cancels the automatic return to the previous media page.
        assertEquals(HubNavigation.Page.HOME,navigation.page)
    }

    @Test fun homeDoesNotStartAVoiceSession() {
        val navigation=HubNavigation();navigation.home(false)
        assertFalse(navigation.talking)
        assertFalse(navigation.voice("idle"))
    }
}
