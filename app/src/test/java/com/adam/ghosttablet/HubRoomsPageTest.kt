package com.adam.ghosttablet

import org.junit.Assert.assertEquals
import org.junit.Test

class HubRoomsPageTest {
    @Test fun roomsDashboardSitsOnTheSameHomeAssistantAsTheFloorPlan() {
        assertEquals("http://192.168.1.20:8123/ghost-rooms/rooms", HubFloorPlanSettings.roomsFrom("http://192.168.1.20:8123/home-3d/0"))
        assertEquals("https://ha.example.com/ghost-rooms/rooms", HubFloorPlanSettings.roomsFrom("https://ha.example.com/lovelace/floor"))
    }
    @Test fun noFloorPlanMeansNoGuess() {
        assertEquals("", HubFloorPlanSettings.roomsFrom(""))
        assertEquals("", HubFloorPlanSettings.roomsFrom("not a url"))
        assertEquals("", HubFloorPlanSettings.roomsFrom("file:///sdcard/x.html"))
    }
}
