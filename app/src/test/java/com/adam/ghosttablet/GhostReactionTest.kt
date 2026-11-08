package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class GhostReactionTest {
    @Test fun listeningTiltReturnsToNormalWithoutStartingATrick() {
        val motion=GhostMotion()
        motion.frame(0f,"idle",""); motion.frame(.1f,"listening","")
        val curious=motion.frame(.85f,"listening","")
        val normal=motion.frame(2f,"listening","")
        assertTrue(curious.roll< -3f && abs(normal.roll)<3f)
        assertEquals("",motion.trick)
    }
    @Test fun replyCompletionGivesOneGentleNod() {
        val motion=GhostMotion()
        motion.frame(0f,"speaking",""); motion.frame(.1f,"listening","")
        assertTrue(motion.frame(.5f,"listening","").pitch>2f)
        assertTrue(abs(motion.frame(3f,"listening","").pitch)<2f)
    }
    @Test fun thinkingGazeRemainsSmallAndFinite() {
        val motion=GhostMotion()
        for(i in 0..100) {
            val p=motion.frame(i/30f,"thinking","")
            assertTrue(p.gazeY in 0f.. .017f && abs(p.gazeX)<.01f)
        }
    }
}



