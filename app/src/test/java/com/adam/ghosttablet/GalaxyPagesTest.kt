package com.adam.ghosttablet

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.Locale

class GalaxyPagesTest {
    private fun at(day:Int,hour:Int)=Calendar.getInstance().apply {clear();set(2026,Calendar.DECEMBER,day,hour,0)}.timeInMillis
    private val shopping=JSONArray("""[{"id":4,"text":"Milk","emoji":"🥛","category":"Dairy & eggs","done":0},{"id":7,"text":"Apples","category":"Fruit","done":0},
        {"id":2,"text":"Bread","category":"Bakery","done":1},{"id":9,"text":"Batteries","category":"Shed","done":0}]""")

    @Test fun shoppingFollowsTheAislesAndLeavesOutWhatWasTickedBefore() {
        val l=GalaxyListModel.items(shopping,emptySet(),listOf("Fruit","Bakery","Dairy & eggs"))
        assertEquals(listOf("Apples","🥛  Milk","Batteries"),l.map {it.text});assertEquals("Fruit",l[0].note)
    }
    @Test fun somethingTickedJustNowStaysWhereItWasSoItCanBePutBack() {
        val l=GalaxyListModel.items(shopping,setOf("2"),listOf("Fruit","Bakery","Dairy & eggs"))
        assertEquals(listOf("7","2","4","9"),l.map {it.id});assertTrue(l[1].done);assertFalse(l[0].done)
    }
    @Test fun theLightCountsWhatIsLeft() {
        val one=GalaxyLine("1","Milk");val done=GalaxyLine("2","Bread",done=true)
        assertEquals(GalaxyShape.TEXT to "1",GalaxyListModel.picture(listOf(one,done)));assertEquals(GalaxyShape.TICK to "",GalaxyListModel.picture(listOf(done)))
        assertEquals(GalaxyShape.GHOST to "",GalaxyListModel.picture(emptyList()))
    }
    @Test fun onlyRemindersAreListedSoonestFirst() {
        val t=JSONArray("""[{"id":"a","kind":"timer","ends_at":1},{"id":"b","kind":"reminder","label":"call the vet","ends_at":${at(26,9)/1000},"days":""},
            {"id":"c","kind":"reminder","label":"bins out","ends_at":${at(25,19)/1000},"days":"fri"},{"id":"d","kind":"alarm","ends_at":2}]""")
        val l=GalaxyListModel.reminders(t,at(25,12))
        assertEquals(listOf("Bins out","Call the vet"),l.map {it.text});assertTrue(l[0].repeats);assertFalse(l[1].repeats);assertTrue(l[0].note.endsWith("repeats"))
    }
    @Test fun dueTimesReadTheWayPeopleSayThem() {
        val was=Locale.getDefault();Locale.setDefault(Locale.UK)
        try {
            assertEquals("7:00 pm",GalaxyListModel.due(at(25,19),at(25,23)));assertEquals("Tomorrow 1:00 am",GalaxyListModel.due(at(26,1),at(25,23)))
            assertTrue(GalaxyListModel.due(at(28,9),at(25,9)).startsWith("Mon"));assertTrue(GalaxyListModel.due(at(25,9)+20*86_400_000L,at(25,9)).startsWith("14 Jan"))
        }finally {Locale.setDefault(was)}
    }
    @Test fun sightingsSkipEmptyOnesAndSurviveNothing() {
        assertEquals(emptyList<Any>(),GalaxyCameras.sightings(null))
        val l=GalaxyCameras.sightings(JSONArray("""[{"at":5,"text":"Parcel left"},{"at":4,"text":""},{"at":3,"text":"Car pulled in"}]"""))
        assertEquals(listOf("Parcel left","Car pulled in"),l.map {it.text})
    }
    @Test fun aRecordingSaysHowToPlayIt() {
        val w=GalaxyDoor.wav(ByteArray(3200))
        assertEquals(3244,w.size);assertEquals("RIFF",String(w,0,4));assertEquals("data",String(w,36,4))
        assertEquals(16000,(w[24].toInt() and 255) or ((w[25].toInt() and 255) shl 8));assertEquals(3200,(w[40].toInt() and 255) or ((w[41].toInt() and 255) shl 8))
    }
    @Test fun ghostStandsWhereThePageSaysOnAnyScreen() {
        val spot=GalaxySpot(250f,290f,1.1f,325f,96f,.3f)
        for((w,h) in listOf(1280f to 800f,2000f to 1200f,1280f to 720f)) {
            val l=GalaxyLayout(w,h,spot);assertTrue(l.cx in l.shape*150..w*.35f);assertTrue(l.cy in 0f..h/2)
        }
        val tall=GalaxyLayout(1080f,2400f,spot);assertTrue(tall.cx>540f);assertTrue(tall.cx+165*tall.shape<=1080f)
        assertEquals(640f,GalaxyLayout(1280f,800f).cx,0f)
    }
    @Test fun movementHasThreeSpeeds() {assertEquals(listOf(1f,.35f,0f),GalaxyMotion.CHOICES.map {GalaxyMotion.of(it.first)})}
}
