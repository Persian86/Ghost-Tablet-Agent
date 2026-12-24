package com.adam.ghosttablet

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class GalaxyModelTest {
    private val wide=GalaxyLayout(1280f,800f)
    private fun build(dash:String="{}",timers:String="[]",shopping:String="[]",cameras:Int?=2,playing:String?=null,doors:List<GalaxyCard> =emptyList())=
        GalaxyCards.build(JSONObject(dash),JSONArray(timers),JSONArray(shopping),cameras,playing,doors,{0}) {it.optInt("remaining")}
    private fun settle(o:GalaxyOrbit){repeat(600) {o.step(1)};assertTrue(o.settled)}

    @Test fun worksWithNothingFromTheServer() {
        val c=GalaxyCards.build(null,JSONArray(),null,null,null,emptyList(),{0}) {0}
        assertEquals(listOf("cameras","shopping"),c.map {it.id});assertEquals("All done",c[1].value)
    }
    @Test fun showsTheSoonestTimerButNotAlarmsOrOnesAlreadyRinging() {
        val c=build(timers="""[{"kind":"alarm","remaining":5},{"kind":"timer","status":"ringing","remaining":0},
            {"kind":"timer","label":"roast","remaining":4000},{"kind":"timer","label":"eggs","remaining":252}]""").first()
        assertEquals("Eggs",c.title);assertEquals("4:12",c.value);assertEquals("4:12",c.text)
    }
    @Test fun aLockCanNeverBeSwitchedFromACard() {
        val c=build("""{"home":{"tiles":[{"entity_id":"lock.front","name":"Front door","state":"locked","switchable":true},
            {"entity_id":"light.lounge","name":"Lounge","state":"on","brightness":40,"switchable":true}]}}""")
        assertNull(c.first {it.id=="lock.front"}.entity)
        val light=c.first {it.id=="light.lounge"}
        assertEquals("light.lounge",light.entity);assertEquals("40%",light.value);assertEquals("light.lounge",c.first().id)
    }
    @Test fun onlyARealAlarmInterrupts() {
        fun state(s:String)=HubSecurity.urgent(JSONObject().put("status",JSONObject().put("state",s)))
        assertTrue(state("triggered"));assertTrue(state("pending"));assertFalse(state("armed_home"));assertFalse(state("disarmed"));assertFalse(HubSecurity.urgent(JSONObject()))
    }
    @Test fun countsOnlyWhatIsLeftToBuy() {
        val c=build(shopping="""[{"done":0},{"done":1},{"done":0}]""").last()
        assertEquals("2 things",c.value);assertEquals("2",c.text);assertEquals("shopping",c.id)
    }
    @Test fun rainShowsTheTemperatureInsteadOfASun() {
        fun shape(code:Int,day:Boolean)=build("""{"weather":{"temp":27,"desc":"clear","code":$code,"is_day":$day,"days":[{"max":31}]}}""").first {it.id=="weather"}
        assertEquals(GalaxyShape.SUN,shape(0,true).shape);assertEquals("Clear, high 31°",shape(0,true).title)
        assertEquals(GalaxyShape.TEXT,shape(61,true).shape);assertEquals(GalaxyShape.TEXT,shape(0,false).shape)
    }
    private fun door(id:String)=GalaxyCard(id,id,id,0,0,GalaxyShape.HOUSE,door=true)
    @Test fun theDoorsToOtherPagesComeAfterTheNewsAndNothingAppearsTwice() {
        val tiles=(1..9).joinToString(",") {"""{"entity_id":"light.l$it","name":"L$it","state":"on"}"""}
        val c=build("""{"weather":{"temp":1},"calendar":{"today":[{"title":"Swimming","time":"4:00 pm"}]},"home":{"tiles":[$tiles]}}""",
            """[{"remaining":5}]""","""[{"done":0}]""",playing="Song",doors=listOf(door("youtube"),door("marquee")))
        assertEquals(listOf("youtube","marquee"),c.takeLast(2).map {it.id});assertEquals(3,c.count {it.id.startsWith("light.")})
        assertEquals(c.size,c.map {it.id}.distinct().size);assertEquals(2,c.count {it.door})
    }
    @Test fun anEmptyDayStillHasACalendarButNotWithoutOne() {
        val c=build("""{"calendar":{"connected":true,"today":[]}}""").first {it.id=="calendar"}
        assertEquals("Free",c.value);assertTrue(c.door);assertTrue(build("""{"calendar":{"connected":false}}""").none {it.id=="calendar"})
    }
    @Test fun aFullRingShowsAFewAndHidesTheRestBehindGhost() {
        for(count in listOf(9,12,17)) {
            val o=GalaxyOrbit();o.reset(0)
            repeat(count*2) {n->
                val p=(0 until count).map {o.place(it,count,wide)};val front=o.front(count)
                assertEquals(wide.cx,p[front].x,.5f);assertEquals(1f,p[front].scale,.01f);assertEquals(7,p.count {it.alpha>.01f})
                assertTrue(p[(front+1)%count].x>wide.cx && p[(front+count-1)%count].x<wide.cx)
                o.bring((front+1)%count,count);settle(o);assertEquals("$count $n",(front+1)%count,o.front(count))
            }
        }
    }
    @Test fun cardsGlideInAndOutWithoutPopping() {
        val o=GalaxyOrbit();o.reset(0);var before=(0 until 12).map {o.place(it,12,wide)};o.bring(3,12)
        repeat(300) {o.step(1);val now=(0 until 12).map {i->o.place(i,12,wide)}
            for(i in 0 until 12)if(before[i].alpha>.05f || now[i].alpha>.05f)assertTrue(abs(before[i].x-now[i].x)<100 && abs(before[i].alpha-now[i].alpha)<.5f)
            before=now}
    }
    @Test fun tappingACardBringsItToTheFrontTheShortWay() {
        for(count in 1..17)for(start in 0 until count)for(i in 0 until count) {
            val o=GalaxyOrbit();o.reset(start);val before=o.target;o.bring(i,count)
            assertEquals(i,o.front(count));assertTrue(abs(o.target-before)<=count/2f)
        }
    }
    @Test fun theFrontCardIsBiggestAndInTheMiddle() {
        val o=GalaxyOrbit();o.reset(2);val places=(0 until 6).map {o.place(it,6,wide)}
        assertEquals(places[2],places.maxByOrNull {it.scale});assertEquals(wide.cx,places[2].x,.5f);assertEquals(1f,places[2].scale,.01f)
        assertEquals(0f,places[5].alpha,.01f)                     // the one right behind Ghost is hidden
    }
    @Test fun aSmallDragSpringsBackAndABigOneTurns() {
        val o=GalaxyOrbit();o.reset(0);o.drag(0f,.3f);o.release();settle(o);assertEquals(0,o.front(6))
        o.drag(0f,-.8f);o.release();settle(o);assertEquals(1,o.front(6))
        o.bring(2,6);settle(o);assertEquals(2,o.front(6))
    }
    @Test fun everythingFitsOnBothWaysRound() {
        for((w,h) in listOf(1280f to 800f,2000f to 1200f,2560f to 1600f,800f to 1280f,1200f to 2000f)) {
            val l=GalaxyLayout(w,h);val o=GalaxyOrbit();o.reset(0);val p=o.place(0,6,l)
            assertTrue("$w x $h",p.x-l.cardW/2>=0 && p.x+l.cardW/2<=w && p.y+l.cardH/2<=h && l.cy-150*l.shape>=0)
        }
    }
    @Test fun movesTheSameDistanceOnSlowAndFastScreens() {
        fun total(hz:Int):Int {val p=GalaxyPace();var n=0;for(i in 0..hz*2)n+=p.steps(1_000_000_000L+i*1_000_000_000L/hz);return n}
        assertTrue(abs(total(60)-120)<=2);assertTrue(abs(total(120)-120)<=2);assertTrue(abs(total(30)-120)<=2)
    }
    @Test fun aLongPauseIsNotCaughtUpAllAtOnce() {
        val p=GalaxyPace();p.steps(1L);assertEquals(6,p.steps(9_000_000_000L));assertTrue(p.steps(9_016_700_000L)<=2)
    }
    @Test fun measuresFramesASecond() {
        val p=GalaxyPace();var got:Int?=null
        for(i in 1..150)p.drawn(i*1_000_000_000L/60)?.let {got=it}
        assertEquals(60.0,got!!.toDouble(),1.0)
        assertEquals("smooth",GalaxyPace.verdict(58));assertEquals("a little slow",GalaxyPace.verdict(40));assertEquals("too slow",GalaxyPace.verdict(20))
    }
}
