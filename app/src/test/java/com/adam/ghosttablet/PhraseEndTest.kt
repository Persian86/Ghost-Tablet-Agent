package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class PhraseEndTest {
    private fun part(level:Double,seed:Int)=ByteArray(3200).also {b->val r=java.util.Random(seed.toLong())
        for(i in 0 until 1600){val v=(r.nextGaussian()*level*32767).toInt().coerceIn(-32768,32767);b[i*2]=v.toByte();b[i*2+1]=(v shr 8).toByte()}}
    private fun run(levels:List<Double>):Int? {val e=PhraseEnd();levels.forEachIndexed {i,l->if(e.heard(part(l,i),3200))return i+1};return null}
    private fun of(l:Double,n:Int)=List(n){l}
    @Test fun stopsSoonAfterThePhrase()=assertEquals(10+30+12,run(of(.002,10)+of(.08,30)+of(.002,40)))
    @Test fun aBreathInTheMiddleIsNotTheEnd()=assertEquals(5+15+6+15+12,run(of(.002,5)+of(.08,15)+of(.002,6)+of(.08,15)+of(.002,40)))
    @Test fun aNoisyRoomStillEnds()=assertNotNull(run(of(.012,8)+of(.12,30)+of(.012,40)))
    @Test fun silenceIsNeverAPhrase()=assertNull(run(of(.002,80)))
}
