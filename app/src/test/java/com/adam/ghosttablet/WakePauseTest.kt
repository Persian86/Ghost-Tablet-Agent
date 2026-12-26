package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class WakePauseTest {
    /** l = loud, . = quiet, ! = the listener says it heard "host" or "most" (just after that 100 ms). */
    private fun woke(s:String):Int {
        val p=WakePause();var n=0
        for(c in s) if(c=='!')p.alike() else if(p.next(if(c=='l')-25f else -60f))n++
        return n
    }
    @Test fun oneShortWordOnItsOwn() {
        assertEquals(1,woke("..........lllll!......"))
        assertEquals("heard a little late",1,woke("..........llll..!....."))
        assertEquals("once only",1,woke("..........lllll!...!.."))
    }
    @Test fun notInsideASentence() {
        assertEquals("most of the...",0,woke("..........llll!lllllllll......"))
        assertEquals("...the most",0,woke("....llllllllllllll!....."))
        assertEquals("no pause before",0,woke("..llllllll..llll!....."))
        assertEquals("nothing heard",0,woke("..........lllll......."))
    }
    @Test fun echoInTheRoom() {
        val p=WakePause();var woke=false
        repeat(10){p.next(-55f)}
        for(v in listOf(-30f,-24f,-25f,-28f)) p.next(v)
        p.alike();for(v in listOf(-34f,-40f,-46f,-52f)) if(p.next(v))woke=true
        assertTrue(woke)
    }
}
