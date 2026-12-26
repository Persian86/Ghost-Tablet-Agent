package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class FaceScanTest {
    private val ahead=FaceScan.Look(1)
    private fun straighten(s:FaceScan,from:Long=1_000):Long {
        var t=from;var shot:Int?=null
        while(shot==null && t<from+5_000){t+=100;shot=s.see(ahead,t).shot}
        assertEquals(FaceScan.STRAIGHT,shot);return t
    }
    @Test fun aSlowCircleFillsTheWholeRingByItself() {
        val s=FaceScan();var t=straighten(s);val got=ArrayList<Int>()
        for(i in 0..200) {
            t+=60;val a=i/200.0*2.2*PI                                    // about twelve seconds round
            s.see(FaceScan.Look(1,right=(20*cos(a)).toFloat(),up=(13*sin(a)).toFloat()),t).shot?.let {got+=it}
        }
        assertEquals((0 until FaceScan.PARTS).toSet(),got.toSet());assertEquals(FaceScan.PARTS,got.size);assertTrue(s.done(t));assertEquals(9,s.taken)
    }
    @Test fun partsGoRoundFromYourRight() {
        assertEquals(listOf(0,2,4,6),listOf(FaceScan.part(20f,0f),FaceScan.part(0f,20f),FaceScan.part(-20f,0f),FaceScan.part(0f,-20f)))
        assertEquals(listOf(1,3,5,7),listOf(FaceScan.part(9f,9f),FaceScan.part(-9f,9f),FaceScan.part(-9f,-9f),FaceScan.part(9f,-9f)))
    }
    @Test fun itSaysWhatIsWrongAndTakesNothing() {
        val s=FaceScan()
        for((l,words) in listOf(FaceScan.Look(0) to "Look at the tablet",FaceScan.Look(2) to "Just one person at a time",ahead.copy(light=.05f) to "It's too dark. Turn a light on",
            ahead.copy(size=.1f) to "Come a little closer",ahead.copy(size=.95f) to "Move back a little",ahead.copy(x=.9f) to "Put your face in the circle"))
            for(k in 0..20)assertEquals(FaceScan.Step(words),s.see(l,1_000L+k*100))
        assertEquals(0,s.taken)
    }
    @Test fun movingOrBlinkingIsNotAStraightPicture() {
        val s=FaceScan()
        for(k in 0..30)assertNull(s.see(ahead.copy(right=if(k%2==0)-6f else 6f),1_000L+k*100).shot)
        for(k in 0..30)assertNull(s.see(ahead.copy(eyes=.05f),9_000L+k*100).shot)
        straighten(s,20_000)
    }
    @Test fun turningTooFastWaits() {
        val s=FaceScan();val t=straighten(s)
        s.see(ahead.copy(right=-20f),t+300);val r=s.see(ahead.copy(right=20f),t+400)
        assertNull(r.shot);assertEquals("A little slower",r.hint)
    }
    @Test fun aSmallChildWhoOnlyLooksSidewaysStillFinishes() {
        val s=FaceScan();var t=straighten(s)
        for(a in listOf(0f to 0f,18f to 0f,18f to 0f,14f to 9f,14f to 9f,-18f to 0f,-18f to 0f,-14f to 9f,-14f to 9f)){t+=500;s.see(ahead.copy(right=a.first,up=a.second),t)}
        assertEquals(5,s.taken);assertFalse(s.done(t));assertEquals("Now look up",s.see(ahead,t+5_500).hint);assertTrue(s.done(t+21_000))
    }
    @Test fun aBadPictureIsTakenAgain() {
        val s=FaceScan();var t=straighten(s)
        s.see(ahead.copy(right=18f),t+300);t+=500;s.see(ahead.copy(right=18f),t);assertTrue(s.ring[0])
        s.undo(0);assertFalse(s.ring[0]);t+=400;assertEquals(0,s.see(ahead.copy(right=18f),t).shot)
        s.undo(FaceScan.STRAIGHT);assertFalse(s.done(t+60_000));straighten(s,t+1_000)
    }
}
