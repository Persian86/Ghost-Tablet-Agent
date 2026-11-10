package com.adam.ghosttablet
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class GhostExpressionTest {
    @Test fun replySmileAndCheeksSettleWithoutChangingAudioMouth(){
        val m=GhostMotion()
        m.frame(0f,"speaking","");m.frame(.1f,"idle","")
        val happy=m.frame(.85f,"idle","")
        assertTrue(happy.smile>.09f && happy.cheek>1.1f)
        val settled=m.frame(2f,"idle","")
        assertEquals(.07f,settled.smile,.001f);assertEquals(1f,settled.cheek,.001f)
    }
    @Test fun listeningEyesAndSmileBlendAcrossFrames(){
        val m=GhostMotion();m.frame(0f,"idle","")
        val before=m.frame(.01f,"listening","")
        val later=m.frame(.1f,"listening","")
        assertTrue(before.eyeWidth>1 && later.eyeWidth>before.eyeWidth)
        assertTrue(before.smile>.03f && later.smile<before.smile)
    }
    @Test fun newGesturesHaveBoundedPosesAndFinish(){
        for(name in listOf("peek","wiggle")){
            val m=GhostMotion();assertTrue(m.startTrick(name,0f))
            for(i in 0..90){val p=m.frame(i/30f,"idle","")
                assertTrue(listOf(p.x,p.y,p.roll,p.pitch,p.yaw,p.eyeWidth,p.smile,p.cheek).all{it.isFinite()})
                assertTrue(abs(p.roll)<20 && abs(p.x)<.07f)
            }
            assertEquals("",m.trick)
        }
    }
    @Test fun conversationEasesOutAnExistingTrickAndDelaysTheNext(){
        for(state in listOf("speaking","listening","thinking","sleeping")){
            val m=GhostMotion();m.startTrick("flip",0f)
            val before=m.frame(.8f,"idle","")
            val first=m.frame(.8f,state,"")
            assertEquals(before.pitch,first.pitch,.001f)
            m.frame(1.01f,state,"")
            m.frame(1.21f,state,"")
            assertEquals("",m.trick)
            m.frame(4f,"idle","");assertEquals("",m.trick)
        }
    }
    @Test fun busyOrRemembranceRejectsExplicitNewTricks(){
        for(state in listOf("speaking","listening","thinking","muted","sleeping"))assertFalse(GhostMotion().startTrick("peek",0f,state))
        assertFalse(GhostMotion().startTrick("wiggle",0f,"idle","anzac"))
        assertFalse(GhostMotion().startTrick("unknown",0f))
    }
}
