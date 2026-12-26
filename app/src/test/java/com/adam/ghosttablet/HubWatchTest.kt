package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class HubWatchTest {
    private var now=0L
    private fun HubWatch.run(frames:Int,times:Int)=(1..times).mapNotNull {now+=2_000;check(frames,now)}
    @Test fun aQuickHubIsLeftAlone() {assertTrue(HubWatch().run(60,500).isEmpty())}
    @Test fun aTabletThatWasNeverQuickIsLeftAlone() {assertTrue(HubWatch().run(8,500).isEmpty())}
    @Test fun aShortStumbleIsForgiven() {val w=HubWatch();w.run(60,5);assertTrue(w.run(2,3).isEmpty());assertTrue((w.run(60,2)+w.run(2,3)).isEmpty())}
    @Test fun mildestFirstThenTheWholeScreenThenRests() {
        val w=HubWatch();w.run(60,5)
        assertEquals(HubWatch.Step.values().toList(),w.run(1,45))
        assertTrue("one full restart in ten minutes",w.run(1,200).isEmpty())
    }
    @Test fun remembersWhatHelped() {
        val w=HubWatch();w.run(60,5);assertEquals(listOf(HubWatch.Step.DOOR),w.run(1,4))
        var by:HubWatch.Step?=null;repeat(8) {now+=2_000;w.check(60,now);w.fixedBy?.let {by=it}}
        assertEquals(HubWatch.Step.DOOR,by)
    }
    @Test fun readsThreads() {
        assertEquals("RenderThread (x)" to 30L,HubWatch.thread("12 (RenderThread (x)) S 1 2 3 4 5 6 7 8 9 10 20 10 0 0"))
        assertNull(HubWatch.thread("nonsense"))
        assertEquals(listOf("a" to 9L),HubWatch.busiest(mapOf(1 to ("a" to 1L),2 to ("b" to 5L)),mapOf(1 to ("a" to 10L),2 to ("b" to 5L))))
    }
}
