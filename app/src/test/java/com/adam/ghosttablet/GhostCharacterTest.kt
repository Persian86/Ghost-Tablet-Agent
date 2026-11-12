package com.adam.ghosttablet
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
class GhostCharacterTest {
    @Test fun noImmediateGestureRepetitionAndQuietSuppressesChoices(){
        val mind=GhostMind();val names=listOf("wave","think","peek","wiggle")
        val seen=mutableSetOf<String>()
        repeat(4){val name=mind.choose(names,"calm",0f)!!;assertTrue(seen.add(name));mind.record(name)}
        assertNull(mind.choose(names,"quiet",0f))
        assertNull(mind.choose(listOf("swoop","fall"),"calm",0f))
    }
    @Test fun gazeLeadsHeadAndTemperamentSettlesGradually(){
        val mind=GhostMind();mind.frame(0f,.016f,"idle","playful",1f)
        val p=mind.frame(1f,.016f,"idle","quiet",1f)
        assertTrue(abs(p.gaze)>abs(p.head));assertTrue(p.energy>.8f)
        var end=p
        repeat(300){end=mind.frame(1f+it/60f,1/60f,"idle","quiet",1f)}
        assertEquals(.15f,end.energy,.002f)
        val listen=mind.frame(7f,.1f,"listening","quiet",1f)
        assertTrue(abs(listen.gaze)<abs(end.gaze))
        assertEquals(0f,mind.frame(7.05f,.05f,"listening","quiet",1f,0f).nod,0f)
        mind.frame(7.1f,.05f,"listening","quiet",1f,.6f)
        mind.frame(7.5f,.1f,"listening","quiet",1f,0f)
        assertTrue(abs(mind.frame(7.7f,.1f,"listening","quiet",1f,0f).nod)>.5f)
    }
    @Test fun quietNeverStartsAutomaticBigTricks(){
        val m=GhostMotion()
        for(i in 0..6000){val p=m.frame(i/30f,"idle","",temperament="quiet");assertEquals("",m.trick);assertTrue(p.attentionGaze.isFinite())}
        assertTrue(m.startTrick("swoop",201f)) // explicit requests still work
    }
    @Test fun retriesAreBoundedAndOnlyStableVisibilityResetsThem(){
        val r=GhostRecovery()
        assertEquals(2000L,r.failed(0));assertFalse(r.allowed(1999));assertTrue(r.allowed(2000))
        r.visible(2000);assertEquals(5000L,r.failed(2100))
        assertEquals(15000L,r.failed(7100));assertNull(r.failed(22100));assertFalse(r.allowed(999999))
        val hidden=GhostRecovery();hidden.failed(0);hidden.visible(2000);hidden.hidden();assertEquals(5000L,hidden.failed(62000))
        val stable=GhostRecovery();stable.failed(0);stable.visible(2000)
        assertEquals(2000L,stable.failed(62000))
    }
}
