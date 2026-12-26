package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class TabletMediaNavigationTest {
    @Test fun openingMarqueeDuringVoiceKeepsItOpenAfterTheReply() {
        val n=HubNavigation();n.voice("connecting");n.openMarquee()
        assertEquals(HubNavigation.Page.MARQUEE,n.page);assertTrue(n.returnToMarquee())
        n.voice("idle");assertEquals(HubNavigation.Page.MARQUEE,n.page)
    }
    @Test fun selectingAnotherPageStillOverridesTheMediaReturn() {
        val n=HubNavigation();n.voice("connecting");n.openMarquee();n.select(HubNavigation.Page.CAMERAS)
        assertFalse(n.returnToMarquee());n.voice("idle");assertNotEquals(HubNavigation.Page.MARQUEE,n.page)
    }
    @Test fun androidEdgesAndInteractiveContentDoNotStartGhostPageSwipes() {
        for(interactive in listOf(true,false))for(x in listOf(0f,10f,1199f,1200f))
            assertFalse(HubSwipeRegion.page(interactive,x,1200f,28f))
        assertTrue(HubSwipeRegion.page(false,600f,1200f,28f))
        assertFalse(HubSwipeRegion.page(true,600f,1200f,28f))
    }
    @Test fun footerSwipesMoveOnlyOnePageAndDoNotCaptureVerticalScrolling() {
        val swipe=HubSwipeGesture(50f,true);swipe.down(500f,700f,true)
        assertEquals(-1,swipe.move(400f,700f,1));assertEquals(0,swipe.move(200f,700f,1));assertTrue(swipe.end())
        swipe.down(500f,700f,true);assertEquals(0,swipe.move(510f,600f,1));assertFalse(swipe.end())
    }
    @Test fun balancedWakeFilesRetainTheInstalledDefaultsAndUnknownSettingsRecover() {
        assertEquals("balanced",WakeSensitivity.normalise("invalid"))
        assertEquals("kws/keywords.txt",WakeSensitivity.file(false,"balanced"))
        assertEquals("kws/keywords_plus_ghost.txt",WakeSensitivity.file(true,"balanced"))
        assertEquals(WakeSensitivity.file(true,"balanced"),WakeSensitivity.file(true,"invalid"))
    }
    @Test fun sensitivitySelectsSeparateAssetsForBothPhraseModes() {
        val files=WakeSensitivity.options.flatMap {(level,_)->listOf(false,true).map {WakeSensitivity.file(it,level)}}
        assertEquals(6,files.toSet().size)
    }
    @Test fun shippedThresholdsChangeInTheRightDirectionAndBareGhostStaysStricter() {
        val assets=listOf(File("src/main/assets"),File("app/src/main/assets")).firstOrNull {it.isDirectory}
            ?: error("Run this test from the Android app or repository directory")
        // Each phrase: how much it's boosted, and how sure the listener must be.
        fun phrases(level:String)=File(assets,WakeSensitivity.file(true,level)).readLines().filter {it.isNotBlank() && !it.endsWith("@"+WakePause.ALIKE)}.map {
            Regex(":([0-9.]+) #([0-9.]+)").find(it)!!.let {m->m.groupValues[1].toFloat() to m.groupValues[2].toFloat()}
        }
        val low=phrases("low");val balanced=phrases("balanced");val high=phrases("high")
        for(values in listOf(low,balanced,high)){assertEquals(5,values.size);assertTrue(values.last().second>values.first().second)}
        for((stricter,easier) in listOf(low to balanced,balanced to high))for(i in low.indices) {
            assertTrue(easier[i].first>=stricter[i].first);assertTrue(easier[i].second<=stricter[i].second);if(i<4)assertNotEquals(stricter[i],easier[i])
        }
        assertTrue(WakeSensitivity.paths("low")<=WakeSensitivity.paths("balanced"));assertTrue(WakeSensitivity.paths("balanced")<WakeSensitivity.paths("high"))
    }
}
