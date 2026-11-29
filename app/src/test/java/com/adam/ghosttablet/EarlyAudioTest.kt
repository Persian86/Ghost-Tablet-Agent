package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class EarlyAudioTest {
    @Test fun keepsSpeechInOrderUntilDrained() {
        val e=EarlyAudio()
        e.add(byteArrayOf(1,2));e.add(byteArrayOf(3));e.add(ByteArray(0))
        val out=e.drain()
        assertEquals(listOf(listOf<Byte>(1,2),listOf<Byte>(3)),out.map {it.toList()})
        assertEquals(0,e.bytes);assertTrue(e.drain().isEmpty())
    }
    @Test fun dropsTheOldestBeyondTheLimit() {
        val e=EarlyAudio(maxBytes=4)
        e.add(byteArrayOf(1,1));e.add(byteArrayOf(2,2));e.add(byteArrayOf(3,3))
        assertEquals(listOf<Byte>(2,2,3,3),e.drain().flatMap {it.toList()})
    }
    @Test fun twelveSecondsByDefault() {
        val e=EarlyAudio()
        repeat(500){e.add(ByteArray(1280))}           // 20 s of 40 ms blocks
        assertEquals(12*32_000,e.bytes)
    }
}
