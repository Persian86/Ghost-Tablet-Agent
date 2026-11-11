package com.adam.ghosttablet
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class GhostRichMotionTest {
    @Test fun handFreeClipsAreBoundedAndReturnVisible(){
        for(name in listOf("giggle","think","cheer","kiss","fall","vanish")){
            val m=GhostMotion();assertTrue(m.startTrick(name,0f))
            for(i in 0..130){val p=m.frame(i/30f,"idle","")
                assertTrue(listOf(p.pitch,p.yaw,p.roll,p.presence,p.soft.turn,p.soft.lagX).all{it.isFinite()})
                assertTrue(p.presence in 0f..1f)
            }
            assertEquals("",m.trick);assertEquals(1f,m.frame(4.4f,"idle","").presence,0f)
        }
        for(name in listOf("clap","point","peekaboo"))assertFalse(GhostMotion().startTrick(name,0f))
    }
    @Test fun conversationCancelsVanishAndRestoresVisibility(){
        val m=GhostMotion();m.startTrick("vanish",0f)
        assertEquals(0f,m.frame(1.3f,"idle","").presence,.001f)
        m.frame(1.3f,"speaking","");val p=m.frame(1.71f,"speaking","")
        assertEquals("",m.trick);assertEquals(1f,p.presence,0f)
    }
    @Test fun trailingFabricSettlesWithoutSnapping(){
        val m=GhostSoftMotion();var p=m.frame(0f,0f,0f,0f,0f,0f,0f,0f)
        for(i in 1..120)p=m.frame(i/60f,1/60f,1f,0f,0f,0f,0f,0f)
        assertTrue(p.turn>0 && p.lagX<-.09f)
        val stopped=m.frame(2.02f,1/60f,0f,0f,0f,0f,0f,0f)
        assertTrue(stopped.lagX<-.09f && abs(stopped.lagX-p.lagX)<.01f)
        for(i in 1..300)p=m.frame(2+i/60f,1/60f,0f,0f,0f,0f,0f,0f)
        assertTrue(abs(p.lagX)<.0001f)
    }
    @Test fun recreatedSurfaceCannotRemainVanished(){
        val m=GhostMotion();m.startTrick("vanish",0f);assertEquals(0f,m.frame(1.3f,"idle","").presence,.001f)
        m.resetTransient();assertEquals(1f,m.frame(1.31f,"idle","").presence,0f);assertEquals("",m.trick)
    }
    @Test fun travelResponseIsFrameRateIndependent(){
        fun run(hz:Int):GhostSoftMotion.Pose { val m=GhostSoftMotion();var p=m.frame(0f,0f,0f,0f,0f,0f,0f,0f)
            for(i in 1..hz*3)p=m.frame(i.toFloat()/hz,1f/hz,1f,-.5f,0f,1f,0f,0f)
            return p }
        val a=run(30);val b=run(120)
        assertEquals(a.lagX,b.lagX,.001f);assertEquals(a.turn,b.turn,.08f)
    }
}

