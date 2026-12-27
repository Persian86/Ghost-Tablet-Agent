package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class HubPageNamesTest {
    @Test fun spotifyIsOurOwnPage() {
        for(said in listOf("Spotify","spotify","the Spotify card","Spotify app","Spotify page","my music","music player"))assertEquals(said,"spotify",HubPageNames.match(said))
        assertNull(HubPageNames.match("Spotify Kids"));assertNull(HubPageNames.match("Google Maps"));assertNull(HubPageNames.match("Camera"));assertNull(HubPageNames.match(""))
    }
    @Test fun otherNamesPeopleUse() {
        for((said,id) in listOf("Home Assistant" to "rooms","doorbell" to "frontdoor","shopping list" to "shopping","to-do list" to "shopping","the news" to "news","cameras" to "cameras","home screen" to "home","family map" to "people"))
            assertEquals(said,id,HubPageNames.match(said))
        for(id in HubPageNames.ids)assertEquals(id,HubPageNames.match(id))
    }
    @Test fun theMapIsWhereTheFamilyIsAndNotHomeAssistant() {
        for(said in listOf("map","the map","Maps","live map","map page","family map","the family","where everyone is"))assertEquals(said,"people",HubPageNames.match(said))
        assertEquals("fires",HubPageNames.match("fire map"));assertEquals("rooms",HubPageNames.match("floor plan"));assertNull(HubPageNames.match("Google Maps"))
    }
    @Test fun everyPlainPageExists() {
        val sheets=setOf("weather","news","people","fires","frontdoor")
        for(id in HubPageNames.ids-sheets)assertTrue(id,HubNavigation.Page.values().any {it.name.equals(id,true)})
    }
    @Test fun aPageAskedForStaysWhenHeStopsTalking() {
        val n=HubNavigation().apply {galaxy=true}
        n.voice("listening");n.asked(HubNavigation.Page.CALENDAR);n.voice("speaking");assertEquals(HubNavigation.Page.CALENDAR,n.page)
        n.voice("idle");assertEquals(HubNavigation.Page.CALENDAR,n.page)
        n.voice("listening");assertEquals(HubNavigation.Page.HOME,n.page);n.asked(HubNavigation.Page.HOME);n.voice("idle");assertEquals(HubNavigation.Page.HOME,n.page)
    }
}
