package com.adam.ghosttablet

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DoorRulesTest {
    @Test fun onlyTheBellFillsTheScreen() {
        for(k in listOf("caller","doorbell","ring"))assertTrue(k,DoorRules.bell(k))
        for(k in listOf("delivery","visitor","parcel",""))assertFalse(k,DoorRules.bell(k))
    }
    @Test fun ghostIsDrawnAtThePaceAskedFor() {
        for(screen in listOf(60,120))for(want in listOf(30,60)) {
            var last=0L;var drawn=0
            for(i in 1..screen*4){val now=i*1_000_000_000L/screen;if(DoorRules.due(now-last,want)){last=now;drawn++}}
            assertEquals("$want on $screen",want*4,drawn)
        }
    }
    @Test fun cardsSayWhatIsTrue() {
        fun j(s:String)=JSONObject(s)
        assertEquals("Open",DoorRules.rooms(null))
        assertEquals("2 on",DoorRules.rooms(j("""{"home":{"tiles":[{"state":"on"},{"state":"off"},{"state":"on"}]}}""")))
        assertEquals("All off",DoorRules.rooms(j("""{"home":{"tiles":[{"state":"off"}]}}""")))
        assertEquals("See map",DoorRules.family(null))
        assertEquals("All home",DoorRules.family(j("""{"people":[1,2,3],"home":3}""")))
        assertEquals("1 of 3 home",DoorRules.family(j("""{"people":[1,2,3],"home":1}""")))
        assertEquals("On, home",DoorRules.security(j("""{"state":"armed_home"}""")));assertEquals("Open",DoorRules.security(null))
        assertEquals("High 21°" to "17°",DoorRules.weather(j("""{"weather":{"temp":17,"days":[{"max":21}]}}""")));assertNull(DoorRules.weather(j("{}")))
    }
    @Test fun theSecondCameraIsFoundByPartOfItsName() {
        val names=listOf("Front door","Sam's room","Garage")
        assertEquals("Sam's room",DoorRules.camera("sam",names));assertEquals("Garage",DoorRules.camera("garage",names))
        assertNull(DoorRules.camera("",names));assertNull(DoorRules.camera("attic",names))
    }
    @Test fun aPictureThatStopsIsOpenedAgain() {
        val w=DoorWatch();var now=0L
        fun hear(a:String?):Boolean {now+=DoorWatch.EVERY;return w.heard(a,now)}
        for(i in 1..50)assertFalse(hear("v$i"))
        assertTrue(w.live)
        assertEquals(listOf(false,false,true),(1..3).map {hear("v50")})
        assertFalse(w.live)
        w.fresh();assertEquals("not again straight away",listOf(false,false,false),(1..3).map {hear(null)})
        repeat(5){hear("iFront door")};assertTrue(w.live)
        assertEquals(listOf(false,false,true),(1..3).map {hear("iFront door · Reconnecting…")})
    }
    @Test fun aDoorFirstHubOnlySwipesToItsOwnPages() {
        val n=HubNavigation().apply {galaxy=true;doorFirst=true}
        assertEquals(listOf(HubNavigation.Page.HOME,HubNavigation.Page.CAMERAS,HubNavigation.Page.ROOMS),n.ring)
        n.select(HubNavigation.Page.CAMERAS);n.swipe(-1);assertEquals(HubNavigation.Page.ROOMS,n.page);n.swipe(-1);assertEquals(HubNavigation.Page.HOME,n.page)
    }
}
