package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class HubNotesTest {
    @Test fun spokenOrTypedShoppingTextBecomesItems() {
        assertEquals(listOf("milk", "eggs", "bread"), HubNotes.items("milk, eggs and bread"))
        assertEquals(listOf("Milk", "Tea bags", "Bread"), HubNotes.items("Milk\n- Tea bags\n• Bread\nmilk"))
        assertTrue(HubNotes.items("  ,  \n ").isEmpty())
    }
    @Test fun notesKeepTheirColourAndASteadyTilt() {
        assertEquals(HubNotes.COLOURS["pink"], HubNotes.colour("pink", 7))
        assertEquals(HubNotes.colour("", 7), HubNotes.colour("tartan", 7))           // unknown → steady pick from id
        assertEquals(HubNotes.tilt(12), HubNotes.tilt(12), 0f)
        for (id in -3..40) assertTrue(kotlin.math.abs(HubNotes.tilt(id)) <= 1.4f)
    }
    @Test fun penPressureChangesWidthWithinLimits() {
        assertEquals(.5f, HubInk.pressure(0f), 1e-4f)
        assertEquals(1.5f, HubInk.pressure(1f), 1e-4f)
        assertEquals(1.5f, HubInk.pressure(7f), 1e-4f)
        assertTrue(HubInk.pressure(.3f) in .5f..1.5f)
    }
    @Test fun notesAndShoppingArePagesYouCanSwipeTo() {
        val nav = HubNavigation(); nav.select(HubNavigation.Page.CALENDAR)
        nav.swipe(-1); assertEquals(HubNavigation.Page.NOTES, nav.page)
        nav.swipe(-1); assertEquals(HubNavigation.Page.SHOPPING, nav.page)
        nav.swipe(-1); assertEquals(HubNavigation.Page.SECURITY, nav.page)
        nav.swipe(-1); assertEquals(HubNavigation.Page.HOME, nav.page)
        nav.restore("SHOPPING"); assertEquals(HubNavigation.Page.SHOPPING, nav.page)
    }
    @Test fun pantryAislesHaveAnOrderAndPictures() {
        assertTrue(HubPantry.ORDER.indexOf("Fruit") < HubPantry.ORDER.indexOf("Household"))
        assertEquals("⭐", HubPantry.aisleEmoji(HubPantry.OFTEN))
        assertEquals("🍎", HubPantry.aisleEmoji("Fruit")); assertEquals("🛒", HubPantry.aisleEmoji("Something new"))
    }
}
