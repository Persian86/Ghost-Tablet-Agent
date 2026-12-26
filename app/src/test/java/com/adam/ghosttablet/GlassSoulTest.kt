package com.adam.ghosttablet

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Ghost here moves by the same numbers as the desktop Ghost, stays on the screen, and always settles down again. */
class GlassSoulTest {
    private val said=JSONObject(javaClass.classLoader!!.getResourceAsStream("glass_soul.json")!!.bufferedReader().readText())
    private fun same(what:String,want:JSONArray,from:Int,vararg got:Double)=got.forEachIndexed {i,v->assertEquals("$what ${want.get(0)} number $i",want.getDouble(from+i),v,2e-5)}
    private val wide=GalaxyLayout(1280f,800f)
    private val tall=GalaxyLayout(1080f,2400f)

    @Test fun movesExactlyLikeTheDesktopGhost() {
        val m=GlassMotion();val d=GlassMind();var t=0.0;var next=0
        val phases=listOf("IDLE","LISTENING","THINKING","SPEAKING","SLEEPING","TRAVELLING")
        val motion=said.getJSONArray("motion");val mind=said.getJSONArray("mind")
        for(i in 0 until 900) {
            val dt=if(i%3!=0)1/60.0 else 1/30.0;t+=dt;val x=sin(i/40.0);val y=cos(i/55.0)*.8
            d.advance(t,dt,phases[i/60%6],(i*0.37+.11)%1,if(i%90<40).3 else 0.0)
            m.advance(t,dt,x,y,d.rest,d.listen,d.think,sin(i/9.0)*.5,d.nod,d.micro);m.body(t,dt,x,y,d.rest,d.listen,d.think,d.energy,true)
            if(i%45==44) {
                same("mind",mind.getJSONArray(next),1,d.gaze,d.head,d.nod,d.energy,d.micro,d.rest,d.listen,d.think)
                same("motion",motion.getJSONArray(next),1,m.headTurn,m.headTilt,m.headPitch,m.leftArm,m.rightArm,m.lagX,m.lagZ,m.flutterX,m.flutterZ,m.flutterLift,
                    m.gazeX,m.gazeY,m.x,m.y,m.roll,m.yaw,m.lean);next++
            }
        }
        assertEquals(20,next)
    }
    @Test fun gesturesHaveTheSameShape() {
        val poses=said.getJSONArray("poses")
        for(i in 0 until poses.length()) {
            val w=poses.getJSONArray(i);val p=GlassPose(w.getString(0),w.getDouble(1),.9)
            same("pose",w,2,p.cheer,p.kiss,p.think,p.giggle,p.fall,p.fade,p.stretch,p.shy,p.proud);assertEquals(w.getInt(11),p.mouth)
        }
        val acting=said.getJSONArray("acting");for(i in 0 until acting.length()) {val w=acting.getJSONArray(i);same("swoop",w,1,*GlassActing.sample(w.getDouble(0)))}
        val blink=said.getJSONArray("blink");for(i in 0 until blink.length()) {val w=blink.getJSONArray(i);same("blink",w,1,GlassMotion.blink(w.getDouble(0)))}
    }
    @Test fun wavesHelloThenKeepsHimselfBusy() {
        val g=GlassSoul(Random(3));val seen=LinkedHashSet<String>();var last=""
        repeat(60*60*8) {g.advance(1/60.0);if(g.trick!=last){last=g.trick;if(last.isNotEmpty())seen+=last};assertTrue(g.x.isFinite() && g.roll.isFinite() && g.blink in .07..1.0)}
        assertEquals("wave",seen.first());assertTrue("$seen",seen.size>=10);assertFalse("fall" in seen)
    }
    @Test fun everyGestureEndsWhereItBegan() {
        for(name in GlassSoul.SECONDS.keys) {
            val g=GlassSoul(Random(5));repeat(60){g.advance(1/60.0)};assertTrue(g.perform(name));var frames=0
            while((g.trick==name || g.trick.isEmpty()) && frames<60*9) {g.advance(1/60.0);frames++;if(frames>60*8 && g.trick.isEmpty())break}
            assertTrue(name,g.trick!=name && g.presence>.99 && abs(g.wide-1)<.02 && abs(g.tall-1)<.02)
        }
    }
    @Test fun listeningStopsAGestureGently() {
        val g=GlassSoul(Random(5));repeat(60){g.advance(1/60.0)};g.perform("twirl");repeat(50){g.advance(1/60.0)}
        g.state="LISTENING";var before=g.yaw
        repeat(60){g.advance(1/60.0);assertTrue("a jump of ${g.yaw-before}",abs(g.yaw-before)<25);before=g.yaw}
        assertEquals("",g.trick);assertFalse("no tricks while someone is talking",g.perform("wave"))
    }
    @Test fun hisMouthMovesOnlyWhileHeTalks() {
        val g=GlassSoul(Random(5));repeat(60){g.advance(1/60.0)};assertEquals(0.0,g.mouthOpen,1e-6);assertTrue(g.smiling)
        g.state="SPEAKING";var most=0.0;repeat(120){g.advance(1/60.0);most=maxOf(most,g.mouthOpen)};assertTrue(most>.2);assertFalse(g.smiling)
        g.state="IDLE";repeat(90){g.advance(1/60.0)};assertTrue(g.mouthOpen<.01)
    }
    @Test fun roamsButNeverLeavesTheScreen() {
        for(l in listOf(wide,tall)) {
            val f=GlassFlight(Random(8));var far=0f;var fastest=0.0;var bx=0f
            repeat(60*300) {i->f.step(1/60.0,l,GlassFlight.Mode.FREE,false,false);if(i>0)fastest=maxOf(fastest,abs(f.x-bx).toDouble()*60);bx=f.x
                assertTrue(f.x in 0f..l.width && f.y in 0f..l.height);far=maxOf(far,abs(f.x-l.cx))}
            assertTrue("he explores",far>l.width*.15f);assertTrue("gently: ${fastest/l.s}",fastest<300*l.s)
        }
    }
    @Test fun canBePickedUpAndThrownAndComesToRest() {
        val f=GlassFlight(Random(8));repeat(30){f.step(1/60.0,wide,GlassFlight.Mode.FREE,false,false)}
        f.grab(300f,300f);f.drag(900f,350f);repeat(60){f.step(1/60.0,wide,GlassFlight.Mode.FREE,false,false)}
        assertEquals(900f,f.x,3f);f.drop(9000f,-3000f,wide)
        var turned=0.0;repeat(60*8){f.step(1/60.0,wide,GlassFlight.Mode.CENTRE,false,false);turned=maxOf(turned,abs(f.tumble));assertTrue(f.x in 0f..1280f && f.y in 0f..800f)}
        assertTrue(turned>20);assertEquals(0.0,abs(cos(f.tumble*PI/180)-1),.001);assertEquals(wide.cx,f.x,4f);assertEquals(wide.cy,f.y,4f)
    }
    @Test fun dressesLikeTheDesktopGhost() {
        assertEquals("santa_hat" to "",GlassOutfit.choose("santa_hat","christmas",31.0,0,true))
        assertEquals("rain_hat" to "rain",GlassOutfit.choose("none","",18.0,61,true));assertEquals("beanie" to "cold",GlassOutfit.choose("flower","spring",6.0,3,true))
        assertEquals("sun_hat" to "sunny",GlassOutfit.choose("none","",30.0,1,true));assertEquals("none" to "",GlassOutfit.choose("none","",30.0,1,false))
        assertEquals("none" to "",GlassOutfit.choose("none","",null,-1,true))
    }
    @Test fun hisSheetIsWhole() {
        val b=java.nio.ByteBuffer.wrap(File("src/main/assets/ghost/sheet.bin").readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x314F4847,b.getInt());val corners=b.getInt();val indices=b.getInt()
        assertEquals(12+corners*28+indices*2,b.capacity());assertTrue(corners in 5000..65535 && indices%3==0)
        repeat(corners*7){assertTrue(b.getFloat().isFinite())};repeat(indices){assertTrue((b.getShort().toInt() and 0xffff)<corners)}
    }
    @org.junit.Test fun everyTrickOnHisPageIsOneHeCanDo() {
        org.junit.Assert.assertEquals(GlassSoul.SECONDS.keys,GalaxyGhost.TRICKS.keys)
    }
}
