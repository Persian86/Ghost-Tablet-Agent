package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class SharpestFaceTest {
    private fun stripes(soft:Int)=IntArray(32*32) {i->val x=i%32;(0..soft).map {if((x+it)/4%2==0)220 else 30}.average().toInt()}
    @Test fun aSharpPictureScoresMoreThanASoftOne() {
        assertTrue(SharpestFace.sharpness(stripes(0),32)>2*SharpestFace.sharpness(stripes(3),32))
        assertEquals(0.0,SharpestFace.sharpness(IntArray(1024) {90},32),0.0)
        assertEquals(0.0,SharpestFace.sharpness(IntArray(4),2),0.0)
    }
    @Test fun theSharpestIsKeptAndItKnowsWhenToStop() {
        val s=SharpestFace(1_000)
        assertNull(s.take());assertFalse(s.done(0));assertTrue(s.done(1_000))
        s.add(5.0) {byteArrayOf(1)};s.add(9.0) {byteArrayOf(2)};s.add(7.0) {byteArrayOf(3)}
        assertArrayEquals(byteArrayOf(2),s.take())
        s.add(20.0) {null};assertArrayEquals(byteArrayOf(2),s.take())       // a face too near the edge to crop
        repeat(SharpestFace.ENOUGH) {s.add(1.0) {null}};assertTrue(s.done(0))
    }
    @Test fun withNoCameraItSaysSo() {
        FaceEyes.scanner=null;assertTrue(FaceEyes.scan().startsWith("failed"))
        FaceEyes.scanner={false};assertEquals("no face seen",FaceEyes.scan())
        FaceEyes.scanner={true};assertEquals("scanned a face",FaceEyes.scan());FaceEyes.scanner=null
    }
}
