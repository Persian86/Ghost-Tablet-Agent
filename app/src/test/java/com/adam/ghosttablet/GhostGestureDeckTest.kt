package com.adam.ghosttablet
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
class GhostGestureDeckTest {
    @Test fun everyDesktopGestureRunsFinishesAndStaysFinite() {
        assertEquals(19,GhostGestures.labels.size)
        for(name in GhostGestures.labels.keys) {
            val motion=GhostMotion();assertTrue("Cannot start $name",motion.startTrick(name,0f))
            val count=((GhostGestures.duration(name)+.2f)*60).toInt()
            repeat(count+1) {i->val p=motion.frame(i/60f,"idle","")
                assertTrue("Nonfinite $name",listOf(p.x,p.y,p.pitch,p.roll,p.yaw,p.presence,p.soft.left,p.soft.right,p.soft.pitch).all {it.isFinite()})
                assertTrue(p.presence in 0f..1f);assertTrue(p.cover in 0f..1f);assertTrue(p.clap in 0f..1f)
                assertTrue(p.point in 0f..1f);assertTrue(abs(p.soft.left)<2.5f && abs(p.soft.right)<2.5f)
            }
            assertEquals("Did not finish $name","",motion.trick)
        }
    }
    @Test fun clothArmGesturesAndCharacterPosesAreDistinct() {
        fun mid(name:String):GhostMotion.Pose {
            val motion=GhostMotion();motion.startTrick(name,0f);var result=motion.frame(0f,"idle","")
            repeat(97){result=motion.frame(it/60f,"idle","")};return result
        }
        assertTrue(mid("peekaboo").cover>.8f)
        assertTrue(mid("point").point>.8f)
        assertTrue(mid("stretch").soft.left<-.25f && mid("stretch").soft.right>.25f)
        assertTrue(mid("shy").soft.turn>5f && mid("shy").soft.pitch>5f)
        assertTrue(mid("proud").face.joy>.3f)
        val clap=GhostMotion();clap.startTrick("clap",0f)
        val trace=(0..156).map {clap.frame(it/60f,"idle","").clap}
        assertTrue(trace.max()>.9f);assertTrue(trace.zipWithNext().any {(a,b)->a-b>.05f})
    }
    @Test fun conversationRejectsAndSoftlyCancelsEveryGesture() {
        for(name in GhostGestures.labels.keys) {
            assertFalse(GhostMotion().startTrick(name,0f,"speaking"))
            val motion=GhostMotion();motion.startTrick(name,0f);motion.frame(.8f,"idle","")
            motion.frame(.8f,"listening","");val result=motion.frame(1.21f,"listening","")
            assertEquals("",motion.trick);assertEquals(1f,result.presence,0f)
        }
    }
    @Test fun teleportAndLegacyVanishShareTheFadeWithoutChangingSpeech() {
        for(name in listOf("teleport","vanish")) {
            val motion=GhostMotion();assertTrue(motion.startTrick(name,0f))
            assertEquals(0f,motion.frame(1.3f,"idle","").presence,.001f)
            assertEquals(1f,motion.frame(2.8f,"idle","").presence,0f)
        }
    }
}
