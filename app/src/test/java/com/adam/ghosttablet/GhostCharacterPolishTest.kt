package com.adam.ghosttablet
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
class GhostCharacterPolishTest {
    @Test fun eyesAcquireTargetBeforeHeadFollows() {
        val mind=GhostMind();mind.frame(0f,1/60f,"idle","playful",.8f)
        var p=mind.frame(1f,1/60f,"idle","playful",.8f)
        assertTrue(abs(p.gaze)>.1f);assertEquals(0f,p.head,0f)
        p=mind.frame(1.08f,1/60f,"idle","playful",.8f);assertEquals(0f,p.head,0f)
        p=mind.frame(1.14f,1/60f,"idle","playful",.8f);assertTrue(abs(p.head)>0)
    }
    private fun phases(hz:Int):GhostMind.Pose {
        val mind=GhostMind();var p=GhostMind.Pose()
        repeat(hz*3){i->p=mind.frame((i+1f)/hz,1f/hz,if(i<hz)"listening" else if(i<hz*2)"thinking" else "sleeping","playful",.25f)}
        return p
    }
    @Test fun phaseBlendsRetainSmoothTimingAcrossFrameRates() {
        val a=phases(30);val b=phases(120)
        assertEquals(a.rest,b.rest,.001f);assertEquals(a.listen,b.listen,.001f);assertEquals(a.think,b.think,.001f)
        val start=GhostMind().frame(0f,1/60f,"listening","playful",0f)
        assertTrue(start.listen>0f && start.listen<.02f)
        val motion=GhostMotion();val p=motion.frame(.016f,"listening","")
        assertTrue(p.listening>0f && p.listening<.02f)
    }
    @Test fun tinyIdleReactionsSettleDuringConversationAndStayOffInQuietMode() {
        val mind=GhostMind();var peak=0f;var p=GhostMind.Pose()
        repeat(1500){i->p=mind.frame(i/60f,1/60f,"idle","playful",0f);peak=maxOf(peak,abs(p.micro));assertTrue(abs(p.micro)<=1f)}
        assertTrue(peak>.8f)
        repeat(180){p=mind.frame(25+it/60f,1/60f,"listening","playful",0f)}
        assertTrue(abs(p.micro)<.00001f)
        repeat(1800){p=mind.frame(28+it/60f,1/60f,"idle","quiet",0f)}
        assertTrue(abs(p.micro)<.00001f)
    }
    @Test fun clothFollowsTinyReactionThenSettles() {
        val motion=GhostSoftMotion();var p=motion.frame(0f,0f,0f,0f,0f,0f,0f,0f)
        repeat(90){p=motion.frame(0f,1/60f,0f,0f,0f,0f,0f,0f,micro=1f)}
        assertTrue(p.flutterLift in .005f.. .012f)
        p=motion.frame(0f,1/60f,0f,0f,0f,0f,0f,0f);assertTrue(p.flutterLift>.004f)
        repeat(300){p=motion.frame(0f,1/60f,0f,0f,0f,0f,0f,0f)}
        assertTrue(abs(p.flutterLift)<.0001f)
    }
    @Test fun optOutSuppressesAutomaticMicroReactions() {
        val mind=GhostMind()
        repeat(2400){assertEquals(0f,mind.frame(it/60f,1/60f,"idle","playful",0f,allowMicro=false).micro,0f)}
    }
}
