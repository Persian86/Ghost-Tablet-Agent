package com.adam.ghosttablet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HubSecurityTest {
    @Test fun securityIsAPageWithALockIcon() {
        val nav = HubNavigation(); nav.restore("SECURITY")
        assertEquals(HubNavigation.Page.SECURITY, nav.page)
        assertEquals("Security", nav.page.title)
        assertEquals(R.drawable.ic_lock, hubPageIcon(HubNavigation.Page.SECURITY))
    }
    @Test fun securityOpensFromThePanelButStaysOutOfTheSwipeRing() {
        assertTrue(HubNavigation.Page.SECURITY !in HubNavigation.RING)
        val nav = HubNavigation(); nav.select(HubNavigation.Page.SECURITY)
        assertEquals(HubNavigation.Page.SECURITY, nav.page)
        nav.swipe(-1); assertEquals(HubNavigation.Page.ROOMS, nav.page)
    }
    @Test fun theTabletCanOnlyTurnTheAlarmOn() {
        val src = listOf(java.io.File("src/main/java/com/adam/ghosttablet/ServerApi.kt"), java.io.File("app/src/main/java/com/adam/ghosttablet/ServerApi.kt")).first { it.isFile }.readText()
        assertTrue(src.contains("/api/v1/alarm/arm"))
        assertTrue(!src.contains("disarm", ignoreCase = true))
    }
}
