package com.adam.ghosttablet
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class GhostQualityTest {
    private fun trace(hz:Int):List<GhostSoftMotion.Pose> {
        val m=GhostSoftMotion()
        return (0 until hz*6).map {i->m.frame(i.toFloat()/hz,1f/hz,if(i<hz)1f else 0f,0f,0f,0f,0f,0f)}
    }
    @Test fun stopProducesSmallClothRecoilThenSettles() {
        for(hz in listOf(15,30,60,120)) {
            val p=trace(hz)
            assertTrue(p.subList(hz,hz*3).any{abs(it.flutterX)>.002f})
            assertTrue(p.all{abs(it.flutterX)<.05f && abs(it.flutterLift)<.025f})
            assertTrue(abs(p.last().flutterX)<.0001f)
        }
        assertEquals(trace(30)[45].flutterX,trace(120)[180].flutterX,.003f)
    }
    @Test fun blinkClosesQuicklyAndReopensSoftly() {
        assertTrue(GhostSoftMotion.blinkClosure(.2f)>GhostSoftMotion.blinkClosure(.8f))
        assertEquals(1f,GhostSoftMotion.blinkClosure(.4f),0f)
        assertEquals(0f,GhostSoftMotion.blinkClosure(1f),0f)
    }
    @Test fun displayCadenceDoesNotOverworkHighRefreshScreens() {
        for(hz in listOf(60,90,120)) {
            val c=GhostFrameCadence();c.request(16)
            val frames=(0 until hz).count {c.due(it*1_000_000_000L/hz)}
            assertTrue("$hz Hz: $frames frames",frames in 59..61)
            c.request(100)
            val resting=(0 until hz).count{c.due(1_000_000_000L+it*1_000_000_000L/hz)}
            assertTrue(resting in 9..11)
            c.reset();assertTrue(c.due(20_000_000_000L))
        }
    }
    @Test fun restingCadenceStaysAtThirtyWithoutLongTermDrift() {
        for(hz in listOf(60,90,120)) {
            val cadence=GhostFrameCadence();cadence.request(33)
            val times=(0 until hz*60).map {it*1_000_000_000L/hz}.filter {cadence.due(it)}
            assertTrue("$hz Hz: ${times.size} resting frames",times.size in 1799..1801)
            assertTrue(times.zipWithNext().all {(a,b)->abs((b-a)-33_333_333L)<1_000_000L})
            // A background gap resumes immediately, without catch-up frames.
            assertTrue(cadence.due(90_000_000_000L))
            assertFalse(cadence.due(90_000_000_000L))
            cadence.reset();assertTrue(cadence.due(91_000_000_000L))
        }
    }
}
