package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class HubCustomizationTest {
    @Test fun widgetChoicesSurviveRestartAndInvalidEntriesCannotDuplicateTiles() {
        val selected=HubWidgetLayout.defaults.reversed().map {it.copy(size=HubWidgetLayout.Size.WIDE,enabled=it.id!="notes")}
        assertEquals(selected,HubWidgetLayout.restore(HubWidgetLayout.save(selected)))
        val repaired=HubWidgetLayout.restore("news:TALL:1;news:WIDE:1;bad:WIDE:1")
        assertEquals(HubWidgetLayout.defaults.map {it.id}.toSet(),repaired.map {it.id}.toSet())
        assertEquals(repaired.size,repaired.map {it.id}.distinct().size)
        assertFalse(HubWidgetLayout.place(selected,3).any {it.widget.id=="notes"})
    }
    @Test fun mixedTileSizesNeverOverlapOrLeaveTheGridOnPortraitOrLandscape() {
        for(cols in 1..3)for(size in HubWidgetLayout.Size.values()) {
            val layouts=listOf(HubWidgetLayout.defaults,HubWidgetLayout.defaults.reversed(),HubWidgetLayout.defaults.map {it.copy(size=size)})
            for(widgets in layouts) {
                val occupied=mutableSetOf<Pair<Int,Int>>()
                for(p in HubWidgetLayout.place(widgets,cols)) {
                    assertTrue(p.column>=0 && p.column+p.columns<=cols)
                    for(y in p.row until p.row+p.rows)for(x in p.column until p.column+p.columns)assertTrue(occupied.add(x to y))
                }
            }
        }
    }
    @Test fun defaultLayoutRetainsWeatherLeftHouseholdMiddleAndNewsRight() {
        val p=HubWidgetLayout.place(HubWidgetLayout.defaults,3).associateBy {it.widget.id}
        assertEquals(0,p.getValue("weather").column);assertEquals(2,p.getValue("news").column)
        for(id in listOf("today","notes","shopping"))assertEquals(1,p.getValue(id).column)
    }
    @Test fun swipingChangesPagesButIdleCannotInterruptVoice() {
        val n=HubNavigation();n.swipe(-1);assertEquals(HubNavigation.Page.GHOST,n.page)
        n.swipe(1);assertEquals(HubNavigation.Page.HOME,n.page)
        n.select(HubNavigation.Page.CALENDAR);assertFalse(n.idle(59_999,60));assertTrue(n.idle(60_000,60))
        n.voice("listening");assertFalse(n.idle(600_000,30));assertEquals(HubNavigation.Page.GHOST,n.page)
        n.voice("idle");n.select(HubNavigation.Page.ROOMS);assertFalse(n.idle(600_000,0))
    }
    @Test fun gesturesDoNotStealScrollingTapsOrMultiTouch() {
        val horizontal=HubSwipeGesture(50f,true)
        horizontal.down(0f,0f,true);assertEquals(0,horizontal.move(10f,80f,1));assertFalse(horizontal.end())
        horizontal.down(0f,0f,true);assertEquals(-1,horizontal.move(-70f,5f,1));assertTrue(horizontal.end())
        horizontal.down(0f,0f,false);assertEquals(0,horizontal.move(80f,0f,1))
        horizontal.down(0f,0f,true);assertEquals(0,horizontal.move(80f,0f,2));assertFalse(horizontal.end())
        val pull=HubSwipeGesture(50f,false)
        pull.down(0f,0f,true);assertEquals(0,pull.move(0f,-90f,1))
        pull.down(0f,0f,true);assertEquals(1,pull.move(3f,80f,1));assertEquals(0,pull.move(3f,90f,1));assertTrue(pull.end())
    }
}
