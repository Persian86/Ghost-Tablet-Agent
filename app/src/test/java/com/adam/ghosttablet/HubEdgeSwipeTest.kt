package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class HubEdgeSwipeTest {
    private val width=1280f

    @Test fun onlyTheSideEdgesStartAnEdgeSwipe() {
        assertEquals(-1,HubEdge.side(10f,width,36f))
        assertEquals(1,HubEdge.side(1270f,width,36f))
        assertEquals(0,HubEdge.side(640f,width,36f))
        assertEquals(0,HubEdge.side(10f,100f,36f))
    }

    @Test fun rightEdgeGoesForwardAndLeftEdgeGoesBack() {
        val n=HubNavigation();n.select(HubNavigation.Page.ROOMS)
        assertEquals(HubNavigation.Page.GHOST,n.neighbour(HubEdge.direction(1)))
        assertEquals(HubNavigation.Page.HOME,n.neighbour(HubEdge.direction(-1)))
        n.swipe(HubEdge.direction(1));assertEquals(HubNavigation.Page.GHOST,n.page)
    }

    @Test fun neighbourWrapsAroundWithoutMoving() {
        val n=HubNavigation()
        assertEquals(HubNavigation.Page.SECURITY,n.neighbour(1))
        assertEquals(HubNavigation.Page.HOME,n.page)
    }

    @Test fun aLongDragFromTheEdgeChangesPage() {
        val d=HubEdgeDrag(16f,1.5f);d.down(1270f,400f,1,0)
        assertFalse(d.move(1262f,400f,1,10))          // under the slop: the page still has the touch
        assertTrue(d.move(1100f,402f,1,200))
        assertTrue(d.move(900f,404f,1,400))
        assertEquals(370f,d.distance,0.1f)
        assertTrue(d.end(width))
    }

    @Test fun aShortSlowDragSlidesBack() {
        val d=HubEdgeDrag(16f,1.5f);d.down(10f,400f,-1,0)
        assertTrue(d.move(60f,400f,1,200));assertTrue(d.move(110f,400f,1,600))
        assertFalse(d.end(width))
    }

    @Test fun aQuickFlickFromTheEdgeChangesPage() {
        val d=HubEdgeDrag(16f,1.5f);d.down(10f,400f,-1,0)
        assertTrue(d.move(40f,400f,1,10));assertTrue(d.move(120f,400f,1,40))
        assertTrue(d.end(width))
    }

    @Test fun verticalScrollingNearTheEdgeIsLeftAlone() {
        val d=HubEdgeDrag(16f,1.5f);d.down(10f,400f,-1,0)
        assertFalse(d.move(14f,300f,1,50));assertFalse(d.move(80f,250f,1,100))
        assertFalse(d.dragging);assertFalse(d.end(width))
    }

    @Test fun pinchingNearTheEdgeIsLeftAlone() {
        val d=HubEdgeDrag(16f,1.5f);d.down(10f,400f,-1,0)
        assertFalse(d.move(100f,400f,2,50));assertFalse(d.end(width))
    }

    @Test fun everyPageHasAnIcon() {
        HubNavigation.Page.values().forEach {assertTrue(hubPageIcon(it)!=0)}
    }
}
