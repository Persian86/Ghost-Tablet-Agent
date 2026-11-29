package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class HubWeatherTest {
    @Test fun detailTilesShowOnlyWhatTheServerSent() {
        val all=HubWeather.details(25,5,18,"N",32,11,"20:21")
        assertEquals(listOf("Feels like","Rain","Wind","Humidity","UV","Sunset"),all.map {it.label})
        assertEquals("18 km/h N",all[2].value)
        assertEquals("11 Extreme",all[4].value);assertTrue(all[4].warn)
        assertEquals("8:21 pm",all[5].value)
        assertEquals(listOf("Feels like"),HubWeather.details(25,null,null,null,null,null,null).map {it.label})
    }

    @Test fun uvAndClockWords() {
        assertEquals("2 Low",HubWeather.uvWord(2));assertEquals("7 High",HubWeather.uvWord(7))
        assertFalse(HubWeather.details(null,null,null,null,null,7,null)[0].warn)
        assertEquals("12:05 am",HubWeather.clock12("00:05"));assertEquals("12:30 pm",HubWeather.clock12("12:30"))
        assertNull(HubWeather.clock12("25:00"));assertNull(HubWeather.clock12("soon"));assertNull(HubWeather.clock12(null))
    }

    @Test fun fireDangerAndAllClear() {
        val lines=HubWeather.fireLines(HubWeather.FireStatus(rating="High",district="Central",near=0,km=20))
        assertEquals(2,lines.size)
        assertEquals("Fire danger: High · Central",lines[0].title);assertEquals("No total fire ban today",lines[0].detail)
        assertEquals("VicEmergency: no warnings within 20 km of home",lines[1].title);assertTrue(lines[1].shield)
    }

    @Test fun totalFireBanAndWarningsStandOut() {
        val lines=HubWeather.fireLines(HubWeather.FireStatus(rating="Extreme",district="Central",ban=true,near=2,km=20,
            top="Watch and Act: Grass fire at Diggers Rest — 8 km south-west of home.",topLevel=2))
        assertTrue(lines[0].detail.startsWith("Total Fire Ban today"))
        assertEquals("Watch and Act: Grass fire at Diggers Rest — 8 km south-west of home.",lines[1].title)
        assertEquals("2 near home within 20 km · tap for details",lines[1].detail);assertFalse(lines[1].shield)
    }

    @Test fun noRatingNoBanLeavesOnlyTheWarningsLine() {
        assertEquals(1,HubWeather.fireLines(HubWeather.FireStatus(rating="",near=0)).size)
        assertTrue(HubWeather.fireLines(HubWeather.FireStatus(rating="",near=null)).isEmpty())
        assertTrue(HubWeather.fireLines(null).isEmpty())
        assertEquals("Warnings near home",HubWeather.fireLines(HubWeather.FireStatus(homeKnown=false))[0].title)
    }

    @Test fun picksTheFrontDoorbell() {
        assertEquals("Front Doorbell",HubWeather.doorbell(listOf("Backyard","Driveway","Front Doorbell")))
        assertEquals("Front porch",HubWeather.doorbell(listOf("Garage","Front porch")))
        assertEquals("Garage",HubWeather.doorbell(listOf("","Garage")))
        assertEquals("DOOR BELL Fluent",HubWeather.doorbell(listOf("METER Fluent","SIDE HOUSE Fluent","DOOR BELL Fluent")))
        assertNull(HubWeather.doorbell(emptyList()))
    }
}
