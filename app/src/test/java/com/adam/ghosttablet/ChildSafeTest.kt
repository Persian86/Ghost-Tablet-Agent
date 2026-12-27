package com.adam.ghosttablet

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ChildSafeTest {
    private fun state(json:String)=ChildSafe.parse(JSONObject(json))
    @Test fun offMeansNoLimits() {
        val s=state("""{"on":false,"level":"G","blocked":["youtube"]}""")
        assertFalse(s.limited);assertTrue(s.youtube);assertNull(s.rating);assertTrue(s.blocked.isEmpty())
    }
    @Test fun gClosesYouTubeAndCapsMarqueeAtG() {
        val s=state("""{"on":true,"level":"G","why":"child","blocked":["youtube","look"],"youtube":true,"rating":0}""")
        assertTrue(s.limited);assertFalse(s.youtube);assertEquals(0,s.rating);assertEquals(setOf("youtube","look"),s.blocked)
    }
    @Test fun anUnknownLevelOrRatingIsTheSafeOne() {
        val s=state("""{"on":true,"level":"R18","youtube":true,"rating":4}""")
        assertEquals("G",s.level);assertFalse(s.youtube);assertEquals(1,s.rating)
        assertEquals(0,state("""{"on":true,"level":"G","rating":null}""").rating)
    }
    @Test fun pgOpensYouTubeOnlyIfTheServerSaysSo() {
        assertTrue(state("""{"on":true,"level":"PG","youtube":true,"rating":1}""").youtube)
        assertFalse(state("""{"on":true,"level":"PG","rating":1}""").youtube)
    }
    @Test fun aTabletThatHasNotHeardFromTheServerStartsAtG() {
        val s=ChildSafe.asleep("rules")
        assertTrue(s.limited);assertEquals("G",s.level);assertFalse(s.youtube);assertTrue("look" in s.blocked);assertEquals("rules",s.awayRules)
    }
    @Test fun levelsAreOrdered() {
        assertTrue(state("""{"on":true,"level":"G"}""").rank<state("""{"on":true,"level":"PG"}""").rank)
        assertTrue(state("""{"on":true,"level":"PG"}""").rank<state("""{"on":true,"level":"all"}""").rank)
    }
    @Test fun thePanelLineSaysHowLongIsLeft() {
        assertEquals("",ChildSafe.line(ChildSafe.State(),0))
        assertTrue(ChildSafe.line(state("""{"on":true,"level":"PG","until":1800}"""),600_000L).contains("21 more min"))
        assertTrue(ChildSafe.line(state("""{"on":true,"level":"G"}"""),0).startsWith("Rated G"))
    }
    @Test fun theCameraViewOpensAtGButItsPicturesStayOnTheTablet() {
        val g=state("""{"on":true,"level":"G","why":"unsure","blocked":["youtube","open_app","open_link","look"]}""")
        assertFalse(ChildSafe.blocks(g,"look"));assertFalse(ChildSafe.sees(g));assertTrue(ChildSafe.blocks(g,"youtube"))
        assertFalse(ChildSafe.sees(ChildSafe.asleep("")))
        assertTrue(ChildSafe.sees(state("""{"on":true,"level":"all"}""")));assertTrue(ChildSafe.sees(ChildSafe.State()))
        assertTrue(LookWords.known("Sam Example",false).contains("grown-up"));assertEquals("I can see you, Sam",LookWords.known("Sam Example",true))
    }
}
