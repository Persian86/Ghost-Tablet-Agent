package com.adam.ghosttablet
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class GhostActingTest {
    @Test fun curvesAreBoundedAndReturnToRest(){
        for(i in 0..2000){val p=GhostActing.sample(i/2000f)
            assertTrue(listOf(p.x,p.y,p.roll,p.yaw,p.stretch,p.vx,p.vy).all{it.isFinite()})
            assertTrue(abs(p.x)<.43f && abs(p.y)<.30f && abs(p.roll)<30 && abs(p.stretch)<.16f)
        }
        for(t in listOf(0f,1f)){val p=GhostActing.sample(t)
            for(v in listOf(p.x,p.y,p.roll,p.yaw,p.stretch,p.vx,p.vy))assertEquals(0f,v,.0001f)
        }
        assertEquals(-.34f,GhostActing.sample(.54f).x,.0001f)
        assertEquals(.30f,GhostActing.sample(.67f).x,.0001f)
        for(t in listOf(.13f,.22f,.30f,.39f,.54f,.67f,.77f,.85f,.94f)){
            val a=GhostActing.sample(t-.000001f);val b=GhostActing.sample(t+.000001f)
            assertEquals(a.x,b.x,.001f);assertEquals(a.vx,b.vx,.01f);assertEquals(a.vy,b.vy,.01f)
        }
    }
    @Test fun coordinatedActingFinishesAndResets(){
        val m=GhostMotion();assertTrue(m.startTrick("swoop",0f))
        var notice=false;var startled=false;var stretched=false;var trail=false
        for(i in 0..470){val p=m.frame(i/60f,"idle","")
            notice=notice || p.notice>.5f
            startled=startled || (p.expression==5 && p.face.surprise>.4f)
            stretched=stretched || p.stretch>.08f
            trail=trail || abs(p.soft.lagX)>.03f
            assertTrue(p.fit in .83f..1.001f && p.presence==1f)
        }
        val end=m.frame(8f,"idle","")
        assertTrue(notice && startled && stretched && trail)
        assertEquals("",m.trick);assertEquals(1f,end.fit,0f);assertEquals(0f,end.stretch,0f)
    }
    @Test fun attentionCancelsAndContextResetClearsActing(){
        for(state in listOf("speaking","listening","thinking","sleeping","muted")){
            val m=GhostMotion();m.startTrick("swoop",0f)
            for(i in 0..150)m.frame(i/60f,"idle","")
            m.frame(2.51f,state,"");val p=m.frame(3f,state,"")
            assertEquals("",m.trick);assertEquals(1f,p.fit,0f);assertEquals(0f,p.notice,0f)
            assertFalse(m.startTrick("swoop",3f,state))
        }
        val m=GhostMotion();m.startTrick("swoop",0f);m.frame(2f,"idle","")
        m.resetTransient();val p=m.frame(2.02f,"idle","")
        assertEquals(1f,p.fit,0f);assertEquals(0f,p.stretch,0f);assertEquals(0f,p.notice,0f)
        assertFalse(m.startTrick("swoop",3f,"idle","anzac"))
    }
}
