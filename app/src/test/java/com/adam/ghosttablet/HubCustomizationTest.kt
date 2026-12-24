package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class HubCustomizationTest {
    @Test fun planAndCameraDragsRemainInsideTheInteractiveView() {
        val swipe=HubSwipeGesture(50f,true)
        swipe.down(400f,200f,HubSwipeRegion.page(true,400f,1200f,28f))
        assertEquals(0,swipe.move(100f,205f,1));assertFalse(swipe.end())
        for(start in listOf(10f,1190f)) {
            swipe.down(start,200f,HubSwipeRegion.page(true,start,1200f,28f))
            assertEquals(0,swipe.move(if(start<100f)start+90f else start-90f,200f,1))
            assertFalse(swipe.end())
        }
        assertTrue(HubSwipeRegion.page(false,400f,1200f,28f))
    }
    @Test fun pullDownNavigationDoesNotCaptureUpperPlanControls() {
        assertFalse(HubSwipeRegion.navigation(true,80f,28f,112f))
        assertTrue(HubSwipeRegion.navigation(true,12f,28f,112f))
        assertTrue(HubSwipeRegion.navigation(false,80f,28f,112f))
        assertFalse(HubSwipeRegion.page(true,0f,0f,28f))
    }
    @Test fun widgetChoicesSurviveRestartAndInvalidEntriesCannotDuplicateTiles() {
        val selected=HubWidgetLayout.defaults.reversed().map {it.copy(size=HubWidgetLayout.Size.WIDE,enabled=it.id!="notes")}
        assertEquals(selected,HubWidgetLayout.restore(HubWidgetLayout.save(selected)))
        val repaired=HubWidgetLayout.restore("news:TALL:1;news:WIDE:1;bad:WIDE:1")
        assertEquals(HubWidgetLayout.defaults.map {it.id}.toSet(),repaired.map {it.id}.toSet())
        assertEquals(repaired.size,repaired.map {it.id}.distinct().size)
        assertFalse(HubWidgetLayout.arrange(selected,1200,800).any {it.widget.id=="notes"})
    }
    @Test fun allWidgetSubsetsFillEveryViewportWithoutOverlapping() {
        val defaults=HubWidgetLayout.defaults
        for((width,height) in listOf(2560 to 1600,1920 to 1080,1280 to 800,800 to 1280)) {
            for(mask in 1 until (1 shl defaults.size))for(size in HubWidgetLayout.Size.values()) {
                val widgets=defaults.mapIndexed {i,w->w.copy(enabled=mask and (1 shl i)!=0,size=size)}
                val boxes=HubWidgetLayout.arrange(widgets,width,height)
                assertEquals(Integer.bitCount(mask),boxes.size)
                assertEquals(width.toLong()*height,boxes.sumOf {(it.right-it.left).toLong()*(it.bottom-it.top)})
                for(a in boxes) {
                    assertTrue(a.left>=0 && a.top>=0 && a.right<=width && a.bottom<=height)
                    assertTrue(a.right>a.left && a.bottom>a.top)
                    for(b in boxes)if(a!==b)assertFalse(a.left<b.right && b.left<a.right && a.top<b.bottom && b.top<a.bottom)
                }
            }
        }
    }
    @Test fun weatherKeepsAFullHeightLaneWhenOtherWidgetsAreCompact() {
        val boxes=HubWidgetLayout.arrange(HubWidgetLayout.defaults.map {it.copy(size=HubWidgetLayout.Size.COMPACT)},1200,900)
        val weather=boxes.first {it.widget.id=="weather"}
        assertEquals(0,weather.top);assertEquals(900,weather.bottom)
    }
    @Test fun twoWidgetsFillTheFullHeightSideBySide() {
        val boxes=HubWidgetLayout.arrange(HubWidgetLayout.defaults.filter {it.id in listOf("weather","news")},2560,1470)
        assertEquals(2,boxes.size)
        assertEquals(listOf(0,1280),boxes.map {it.left})
        assertTrue(boxes.all {it.top==0 && it.bottom==1470})
        assertEquals(2560,boxes.last().right)
    }
    @Test fun defaultLayoutRetainsWeatherLeftHouseholdMiddleAndNewsRight() {
        val p=HubWidgetLayout.arrange(HubWidgetLayout.defaults,1200,900).associateBy {it.widget.id}
        assertEquals(0,p.getValue("weather").left);assertEquals(800,p.getValue("news").left)
        for(id in listOf("today","notes","shopping"))assertEquals(400,p.getValue(id).left)
    }
    @Test fun swipingChangesPagesButIdleCannotInterruptVoice() {
        val n=HubNavigation();n.swipe(-1);assertEquals(HubNavigation.Page.ROOMS,n.page)
        n.swipe(1);assertEquals(HubNavigation.Page.HOME,n.page)
        n.select(HubNavigation.Page.CALENDAR);assertFalse(n.idle(59_999,60));assertTrue(n.idle(60_000,60))
        n.voice("listening");assertFalse(n.idle(600_000,30));assertEquals(HubNavigation.Page.GHOST,n.page)
        n.voice("idle");n.select(HubNavigation.Page.ROOMS);assertFalse(n.idle(600_000,0))
    }
    @Test fun exactRequestedSwipeCycleAndReverseArePreserved() {
        val n=HubNavigation()
        val cycle=listOf(HubNavigation.Page.ROOMS,HubNavigation.Page.GHOST,HubNavigation.Page.CAMERAS,HubNavigation.Page.MARQUEE,HubNavigation.Page.YOUTUBE,HubNavigation.Page.SPOTIFY,HubNavigation.Page.CALENDAR,
            HubNavigation.Page.NOTES,HubNavigation.Page.SHOPPING,HubNavigation.Page.HOME)
        for(page in cycle){n.swipe(-1);assertEquals(page,n.page)}
        for(page in listOf(HubNavigation.Page.SHOPPING,HubNavigation.Page.NOTES,HubNavigation.Page.CALENDAR,HubNavigation.Page.SPOTIFY,HubNavigation.Page.YOUTUBE,HubNavigation.Page.MARQUEE,HubNavigation.Page.CAMERAS,HubNavigation.Page.GHOST,HubNavigation.Page.ROOMS,HubNavigation.Page.HOME)) {
            n.swipe(1);assertEquals(page,n.page)
        }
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
