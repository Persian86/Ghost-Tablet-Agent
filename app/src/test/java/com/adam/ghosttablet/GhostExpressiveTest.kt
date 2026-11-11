package com.adam.ghosttablet
import org.junit.Assert.*
import org.junit.Test

class GhostExpressiveTest {
    @Test fun expressionSpringsAgreeAcrossFrameRates(){
        fun run(hz:Int):GhostFaceMotion.Pose {
            val f=GhostFaceMotion();var p=GhostFaceMotion.Pose()
            for(i in 1..hz)p=f.frame(1f/hz,1f,.8f,.7f,.9f,0f)
            return p
        }
        val a=run(30);val b=run(120)
        assertTrue(a.joy>.99f)
        assertEquals(a.joy,b.joy,.001f);assertEquals(a.curious,b.curious,.001f)
        assertEquals(a.worried,b.worried,.001f);assertEquals(a.surprise,b.surprise,.001f)
    }
    @Test fun speakingCancelsFaceAndKeepsAvatarVisible(){
        val m=GhostMotion();assertTrue(m.startTrick("cheer",0f))
        var p=m.frame(0f,"idle","")
        for(i in 1..60)p=m.frame(i/60f,"idle","")
        assertTrue(p.face.joy>.2f)
        for(i in 61..150)p=m.frame(i/60f,"speaking","")
        assertEquals("",m.trick);assertEquals(1f,p.presence,0f)
        assertTrue(p.face.joy<.001f && p.face.surprise<.001f)
    }
    @Test fun contextRecreationClearsOldFaceAndFallUsesStartledMouth(){
        val m=GhostMotion();assertTrue(m.startTrick("fall",0f))
        var p=m.frame(0f,"idle","")
        for(i in 1..75)p=m.frame(i/60f,"idle","")
        assertEquals(5,p.expression);assertTrue(p.face.surprise>.4f)
        m.resetTransient();p=m.frame(1.27f,"idle","")
        assertEquals(0,p.expression);assertEquals(0f,p.face.worried,0f)
        assertEquals(0f,p.face.surprise,0f);assertEquals(1f,p.presence,0f)
    }

    @Test fun mouthMorphsWithoutSnappingAndResetsToSmile(){
        val f=GhostFaceMotion()
        val first=f.frame(0f,0f,0f,0f,0f,0f,5).mouth
        assertEquals(.055f,first[1],0f)
        var p=f.frame(1/60f,0f,0f,0f,0f,0f,5).mouth
        assertTrue(p[1]>.055f && p[1]<.68f)
        for(i in 1..60)p=f.frame(1/60f,0f,0f,0f,0f,0f,5).mouth
        assertTrue(p[1]>.67f)
        val next=f.frame(1/60f,0f,0f,0f,0f,0f,0).mouth
        assertTrue(next[1]>.055f && next[1]<p[1])
        f.reset();assertEquals(.055f,f.frame(0f,0f,0f,0f,0f,0f).mouth[1],0f)
    }
}
