package com.adam.ghosttablet

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class GalaxyModelTest {
    private val wide=GalaxyLayout(1280f,800f)
    private fun build(dash:String="{}",timers:String="[]",shopping:String="[]",cameras:Int?=2,playing:String?=null,doors:List<GalaxyCard> =emptyList(),visitor:GalaxyCard?=null)=
        GalaxyCards.build(JSONObject(dash),JSONArray(timers),JSONArray(shopping),cameras,playing,GalaxyCards.favourites(0,JSONArray()),visitor,doors,{0}) {it.optInt("remaining")}
    private fun settle(o:GalaxyOrbit){repeat(600) {o.step(1)};assertTrue(o.settled)}

    @Test fun worksWithNothingFromTheServer() {
        val c=GalaxyCards.build(null,JSONArray(),null,null,null,GalaxyCards.favourites(0,JSONArray()),null,emptyList(),{0}) {0}
        assertEquals(listOf("favourites","cameras","shopping","health"),c.map {it.id});assertEquals("All done",c[2].value)
    }
    @Test fun showsTheSoonestTimerButNotAlarmsOrOnesAlreadyRinging() {
        val c=build(timers="""[{"kind":"alarm","remaining":5},{"kind":"timer","status":"ringing","remaining":0},
            {"kind":"timer","label":"roast","remaining":4000},{"kind":"timer","label":"eggs","remaining":252}]""").first()
        assertEquals("Eggs",c.title);assertEquals("4:12",c.value);assertEquals("4:12",c.text)
    }
    @Test fun favouritesAreOneCardThatSaysHowManyAreOn() {
        fun card(chosen:Int,tiles:String)=GalaxyCards.favourites(chosen,JSONArray(tiles))
        assertEquals("Add yours",card(0,"[]").value);assertEquals("Open",card(2,"[]").value)      // chosen, but the house can't be reached
        assertEquals("All off",card(1,"""[{"state":"off"}]""").value);assertTrue(card(1,"""[{"state":"off"}]""").level<1f)
        val one=card(2,"""[{"name":"Heater","state":"on"},{"name":"Lamp","state":"off"}]""");assertEquals("Heater",one.title);assertEquals("On",one.value)
        val two=card(2,"""[{"name":"Heater","state":"on"},{"name":"TV","state":"playing"}]""");assertEquals("Favourites",two.title);assertEquals("2 on",two.value)
    }
    @Test fun devicesNobodyChoseGetNoCard() {
        val c=build("""{"home":{"tiles":[{"entity_id":"fan.heater","name":"Heater","state":"on","switchable":true}]}}""")
        assertTrue(c.none {it.title=="Heater"});assertEquals("favourites",c.first().id)
    }
    @Test fun searchingFavouritesTakesWordsInAnyOrder() {
        val all=listOf("fan.a" to "Nursery Heater  ·  Fan","light.lounge" to "Lounge lamp  ·  Light")
        assertEquals(listOf("fan.a"),GalaxyFavourites.find(all,"heater nursery").map {it.first});assertEquals(2,GalaxyFavourites.find(all," ").size);assertTrue(GalaxyFavourites.find(all,"garage").isEmpty())
    }
    @Test fun onlyARealAlarmInterrupts() {
        fun state(s:String)=HubSecurity.urgent(JSONObject().put("status",JSONObject().put("state",s)))
        assertTrue(state("triggered"));assertTrue(state("pending"));assertFalse(state("armed_home"));assertFalse(state("disarmed"));assertFalse(HubSecurity.urgent(JSONObject()))
    }
    @Test fun countsOnlyWhatIsLeftToBuy() {
        val c=build(shopping="""[{"done":0},{"done":1},{"done":0}]""").first {it.id=="shopping"}
        assertEquals("2 things",c.value);assertEquals("2",c.text);assertEquals("shopping",c.id)
    }
    @Test fun rainShowsTheTemperatureInsteadOfASun() {
        fun shape(code:Int,day:Boolean)=build("""{"weather":{"temp":27,"desc":"clear","code":$code,"is_day":$day,"days":[{"max":31}]}}""").first {it.id=="weather"}
        assertEquals(GalaxyShape.SUN,shape(0,true).shape);assertEquals("Clear, high 31°",shape(0,true).title)
        assertEquals(GalaxyShape.TEXT,shape(61,true).shape);assertEquals(GalaxyShape.TEXT,shape(0,false).shape)
    }
    private fun door(id:String)=GalaxyCard(id,id,id,0,0,GalaxyShape.HOUSE,door=true)
    @Test fun theDoorsToOtherPagesComeAfterTheNewsAndNothingAppearsTwice() {
        val c=build("""{"weather":{"temp":1},"calendar":{"today":[{"title":"Swimming","time":"4:00 pm"}]}}""",
            """[{"remaining":5}]""","""[{"done":0}]""",playing="Song",doors=listOf(door("youtube"),door("marquee")))
        assertEquals(listOf("youtube","marquee","health"),c.takeLast(3).map {it.id});assertEquals("favourites",c[1].id)
        assertEquals(c.size,c.map {it.id}.distinct().size);assertEquals(3,c.count {it.door})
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
    @Test fun yourOwnOrderAndWhatYouHid() {
        val c=listOf("favourites","cameras","weather","youtube").map(::door);fun ids(o:List<String>,h:Set<String>)=GalaxyCards.arrange(c,o,h).map {it.id}
        assertEquals(listOf("favourites","cameras","weather","youtube"),ids(emptyList(),emptySet()))
        assertEquals(listOf("youtube","weather","favourites","cameras"),ids(listOf("youtube","weather","favourites","cameras"),emptySet()))
        assertEquals(listOf("youtube","favourites","cameras"),ids(listOf("youtube"),setOf("weather")))          // a new page goes to the end
        assertEquals(4,ids(emptyList(),setOf("favourites","cameras","weather","youtube")).size)                  // never an empty ring
        assertEquals("door",GalaxyCards.arrange(c+door("door"),listOf("youtube"),setOf("door")).first().id)
    }
    @Test fun someoneAtTheDoorIsFirstForTenMinutes() {
        val d=GalaxyMoments.Door("delivery","Front Door",1_000_000)
        val c=GalaxyMoments.visitor(d,1_000_000+3*60_000)!!;assertEquals("Parcel",c.value);assertEquals("Front Door, 3 min ago",c.title)
        assertNull(GalaxyMoments.visitor(d,1_000_000+GalaxyMoments.DOOR_FOR+1));assertNull(GalaxyMoments.visitor(null,5))
        assertEquals("door",build(timers="""[{"remaining":5}]""",visitor=c).first().id)
    }
    @Test fun aHeaterStopsAtItsOwnLimits() {
        val unit=JSONObject("""{"current":24.5,"target":29.5,"min":16,"max":30,"step":0.5,"modes":["off","heat"]}""")
        assertEquals(30.0,GalaxyControls.step(29.5,1,unit),.001);assertEquals(30.0,GalaxyControls.step(30.0,1,unit),.001);assertEquals(16.0,GalaxyControls.step(16.0,-1,unit),.001)
        val t=JSONObject().put("state","heat").put("climate",unit);assertEquals("Heat to 29.5°, room 24.5°",GalaxyControls.says(t))
        assertEquals("Off, room 24.5°",GalaxyControls.says(t.put("state","off")))
    }
    @Test fun aHeaterThatHasNoTargetYetStartsFromTheRoom() {
        val unit=JSONObject("""{"current":20.6,"target":null,"min":16,"max":30,"step":1}""")
        assertEquals(22.0,GalaxyControls.step(unit.optDouble("target"),1,unit),.001);assertEquals("–",GalaxyControls.degrees(unit.optDouble("target")))
    }
    @Test fun healthComesForwardOnlyWhenSomethingIsOut() {
        val fine=build("""{"health":{"problems":0}}""").last();assertEquals("health",fine.id);assertTrue(fine.door);assertEquals("Everything's working",fine.title)
        val one=build("""{"health":{"problems":1,"first":"Side Gate"}}""").first();assertEquals("Side Gate isn't responding",one.title);assertFalse(one.door)
        assertEquals("3 out",build("""{"health":{"problems":3,"first":"x"}}""").first().value)
        assertEquals(1,build("""{"health":{"problems":3}}""").count {it.id=="health"})
        assertEquals("1 thing needs a look",GalaxyHealth.headline(1));assertEquals("5 min ago",GalaxyHealth.ago(301))
    }
    @Test fun theWeatherPageSaysWhetherItWillRain() {
        fun hours(vararg rain:Int)=rain.mapIndexed {i,r->JSONObject().put("time","2026-12-25T%02d:00".format(9+i)).put("rain",r)}
        assertEquals("Dry for the next 12 hours",GalaxyWeather.rain(hours(0,5,10)));assertEquals("Rain likely from about 11 am",GalaxyWeather.rain(hours(0,20,60)))
        assertEquals("Rain likely until about 10 am",GalaxyWeather.rain(hours(80,10)));assertEquals("",GalaxyWeather.rain(emptyList()))
        assertEquals("8:42 pm",GalaxyWeather.clock("20:42"));assertEquals("12 am",GalaxyWeather.clock("2026-12-25T00:00"));assertEquals("",GalaxyWeather.clock("soon"))
        val d=GalaxyWeather.details(JSONObject("""{"humidity":55,"wind":18,"wind_dir":"S"}"""),JSONObject("""{"uv":12,"sunset":"20:42"}"""),null)
        assertEquals(listOf("Humidity" to "55%","Wind" to "18 km/h S","UV today" to "12, extreme","Sunset" to "8:42 pm"),d)
    }
    @Test fun newsSaysHowOldItIs() {
        val now=java.time.Instant.parse("2026-12-25T10:00:00Z")
        assertEquals("30 min ago",GalaxyNews.ago("2026-12-25T09:30:00Z",now));assertEquals("5 h ago",GalaxyNews.ago("2026-12-25T05:00:00Z",now));assertEquals("",GalaxyNews.ago("",now))
    }
}
