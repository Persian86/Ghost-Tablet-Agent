package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class GhostAnimationTest {
    @Test fun clothIsIndexedFiniteAndHasLongScallopedHem() {
        val mesh=GhostMesh.cloth()
        assertTrue(mesh.vertices.all { it.isFinite() })
        val count=mesh.vertices.size/6
        assertTrue(mesh.indices.all { (it.toInt() and 0xffff)<count })
        val x=(0 until count).map { mesh.vertices[it*6] }
        val y=(0 until count).map { mesh.vertices[it*6+1] }
        // The approved long sheet retains a rounded dome and extends below -1.8.
        assertTrue(x.max() in 1.30f..1.55f && x.min() in -1.55f..-1.30f)
        assertTrue(y.max() > 1.48f && y.min() < -1.8f)
        assertTrue(mesh.indices.size%3==0)
    }
    @Test fun approvedHeadLandmarksAndHemSeamRemainStable() {
        val top=GhostMesh.sheetPoint(0f,0f);assertEquals(1.49f,top[1],.0001f)
        val collar=GhostMesh.sheetPoint(.38f,(-PI/2).toFloat())
        assertEquals(.55f,collar[1],.0001f);assertEquals(.6536f,collar[2],.0001f)
        val first=GhostMesh.sheetPoint(1f,0f);val last=GhostMesh.sheetPoint(1f,(PI*2).toFloat())
        for(i in 0..2)assertEquals(first[i],last[i],.0001f)
        assertTrue(first[1]<-1.5f)
    }
    @Test fun frontClothNormalsFaceTheCamera() {
        val mesh=GhostMesh.cloth()
        val front=(0 until mesh.vertices.size/6).filter {
            abs(mesh.vertices[it*6])<.2f && mesh.vertices[it*6+2]>.45f
        }
        assertTrue(front.isNotEmpty())
        assertTrue(front.map { mesh.vertices[it*6+5] }.average()>.5)
    }
    @Test fun greetingFinishesAndReturnsToNormalPose() {
        val motion=GhostMotion()
        for(i in 0..95) motion.frame(i/30f,"idle","")
        assertEquals("wave",motion.trick)
        val p=motion.frame(6f,"idle","")
        assertEquals("",motion.trick)
        assertEquals(0f,p.wave,0f)
        assertEquals(0f,p.squash,0f)
        assertTrue(abs(p.pitch)<2 && abs(p.yaw)<3)
    }
    @Test fun noNewTricksDuringVoiceSleepOrRemembrance() {
        for(state in listOf("speaking","listening","thinking","connecting","sleeping","muted")) {
            val motion=GhostMotion()
            for(i in 0..3000) motion.frame(i/30f,state,"")
            assertEquals(state,"",motion.trick)
        }
        val motion=GhostMotion()
        for(i in 0..3000) motion.frame(i/30f,"idle","anzac")
        assertEquals("",motion.trick)
    }
    @Test fun animationRemainsFiniteAcrossLongPauses() {
        val motion=GhostMotion()
        for(t in listOf(0f,3f,4f,600f,600.02f,601f)) {
            val p=motion.frame(t,"idle","")
            assertTrue(listOf(p.x,p.y,p.pitch,p.yaw,p.roll,p.blink,p.squash,p.wave).all { it.isFinite() })
            assertTrue(p.blink in .079f..1f)
        }
    }
}


