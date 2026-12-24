package com.adam.ghosttablet

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/*
 * How Ghost moves. The same sums as the 3D Ghost in the desktop app (core/assets/ghost: Motion.js, Character.js, Acting.js,
 * Mind.js and Ghost.qml), so he behaves the same everywhere. GlassSoulTest checks them against numbers from those files.
 * No Android in here.
 */

/** A value that eases to its target and keeps its speed when the target changes. */
internal class GlassSpring(var at:Double=0.0,var speed:Double=0.0) {
    fun to(target:Double,rate:Double,dt:Double):Double {
        val delta=at-target;val impulse=speed+rate*delta;val decay=exp(-rate*dt)
        at=target+(delta+impulse*dt)*decay;speed=(speed-rate*impulse*dt)*decay
        return at
    }
    /** Fabric only: a small bounce back. */
    fun recoil(target:Double,dt:Double):Double {
        val w=7.5;val a=w*.62;val b=w*sqrt(1-.62*.62)
        val d=at-target;val v=speed;val e=exp(-a*dt);val c=cos(b*dt);val s=sin(b*dt)
        at=target+e*(d*c+(v+a*d)*s/b);speed=e*(v*c-(a*v+w*w*d)*s/b)
        return at
    }
}

internal class GlassMotion {
    private val turn=GlassSpring();private val tilt=GlassSpring();private val pitch=GlassSpring();private val left=GlassSpring();private val right=GlassSpring()
    private val clothX=GlassSpring();private val clothZ=GlassSpring();private val lookX=GlassSpring();private val lookY=GlassSpring()
    private val waveX=GlassSpring();private val waveZ=GlassSpring();private val waveLift=GlassSpring()
    private val bodyX=GlassSpring();private val bodyY=GlassSpring();private val bodyRoll=GlassSpring();private val bodyYaw=GlassSpring();private val bodyPitch=GlassSpring()
    var headTurn=0.0;var headTilt=0.0;var headPitch=0.0;var leftArm=0.0;var rightArm=0.0;var lagX=0.0;var lagZ=0.0
    var flutterX=0.0;var flutterZ=0.0;var flutterLift=0.0;var gazeX=0.0;var gazeY=0.0
    var x=0.0;var y=0.0;var roll=0.0;var yaw=0.0;var lean=0.0

    fun advance(t:Double,step:Double,goX:Double,goY:Double,rest:Double,listen:Double,think:Double,wave:Double,nod:Double,micro:Double) {
        val dt=step.coerceIn(0.0,.1);val x=goX.coerceIn(-1.0,1.0);val y=goY.coerceIn(-1.0,1.0);val awake=1-rest*.8
        lagX=clothX.to(-x*.15,4.0,dt);lagZ=clothZ.to(y*.105,3.5,dt)
        headTurn=turn.to((sin(t*.47)*2.0+think*7.0+x*7.0)*awake,7.0,dt)
        headTilt=tilt.to((sin(t*.81+.5)*1.8-listen*3.0-x*3.5)*awake,6.0,dt)
        headPitch=pitch.to(sin(t*.91+1)*1.1*awake+rest*5.0+nod+y*3+micro*1.4,9.0,dt)
        leftArm=left.to(-sin(t*1.65+.8)*.038*awake-listen*.025+y*.035,8.0,dt)
        rightArm=right.to(sin(t*1.65+1.8)*.038*awake+wave*.62+listen*.025-y*.035,9.0,dt)
        flutterX=waveX.recoil(clothX.speed*.14*awake,dt);flutterZ=waveZ.recoil(clothZ.speed*.14*awake,dt)
        flutterLift=waveLift.recoil((abs(clothX.speed)+abs(clothZ.speed))*.055*awake+abs(micro)*.008,dt)
        gazeX=lookX.to((sin(t*.37)*.35+think*1.1+x*1.8)*awake,12.0,dt)
        gazeY=lookY.to((sin(t*.53+2)*.12+think*.8-y*.65)*awake,12.0,dt)
    }
    fun body(t:Double,step:Double,goX:Double,goY:Double,rest:Double,listen:Double,think:Double,energy:Double,flying:Boolean) {
        val dt=step.coerceIn(0.0,.1);val awake=1-rest*.45
        x=bodyX.to(sin(t*.60)*1.4*energy*awake,4.5,dt)
        y=bodyY.to((sin(t*1.10)*2.8*energy+sin(t*.49)*1.1)*awake,4.0,dt)
        roll=bodyRoll.to(-7*rest+4*think+sin(t*.65)*1.7-goX*(if(flying)18 else 4),5.0,dt)
        yaw=bodyYaw.to(sin(t*.43)*(2+listen*3)+goX*(if(flying)14 else 8),5.0,dt)
        lean=bodyPitch.to(sin(t*.78)+goY*(if(flying)9 else 3),5.0,dt)
    }
    companion object {
        fun blink(phase:Double):Double {
            if(phase<=0 || phase>=1)return 0.0
            var x=if(phase<.32)phase/.32 else (phase-.45)/.55
            x=x.coerceIn(0.0,1.0);x=x*x*(3-2*x)
            return if(phase<.32)x else if(phase<.45)1.0 else 1-x
        }
    }
}

/** The shape of each gesture, [p] of the way through it. */
internal class GlassPose(name:String,progress:Double,weight:Double) {
    val cheer:Double;val kiss:Double;val think:Double;val giggle:Double;val fall:Double;val fade:Double;val stretch:Double;val shy:Double;val proud:Double
    val mouth:Int
    init {
        val p=progress.coerceIn(0.0,1.0);val w=weight.coerceIn(0.0,1.0)
        fun of(n:String,a:Double,b:Double,c:Double,d:Double)=if(name==n)window(a,b,c,d,p)*w else 0.0
        cheer=of("cheer",.05,.24,.70,.94);kiss=of("kiss",.05,.20,.55,.90);think=of("think",.05,.24,.72,.94)
        giggle=if(name=="giggle")sin(p*PI*12)*sin(PI*p)*w else 0.0
        fall=of("fall",.08,.30,.58,.96);stretch=of("stretch",.08,.34,.63,.96);shy=of("shy",.06,.30,.65,.95)
        proud=of("proud",.08,.32,.63,.94);fade=of("teleport",.0,.36,.62,1.0)
        mouth=when(name){"cheer","giggle","proud"->3;"kiss"->4;"think"->1;"fall"->5;else->0}
    }
    companion object {
        fun ease(a:Double,b:Double,x:Double):Double {val u=((x-a)/(b-a)).coerceIn(0.0,1.0);return u*u*(3-2*u)}
        fun window(a:Double,b:Double,c:Double,d:Double,x:Double)=ease(a,b,x)*(1-ease(c,d,x))
    }
}

/** The swoop: anticipation, a startle, a flight and a relieved settle. Gives x, y, roll, yaw, stretch, then sideways and upward speed. */
internal object GlassActing {
    private val keys=arrayOf(
        doubleArrayOf(.0,.0,.0,.0,.0,.0),doubleArrayOf(.13,-3.0,2.0,3.0,-9.0,.0),doubleArrayOf(.22,-5.0,-9.0,7.0,-12.0,-.055),
        doubleArrayOf(.30,10.0,14.0,-14.0,12.0,.09),doubleArrayOf(.39,5.0,8.0,-8.0,18.0,-.075),doubleArrayOf(.54,-34.0,25.0,22.0,-29.0,.13),
        doubleArrayOf(.67,30.0,-14.0,-23.0,31.0,.08),doubleArrayOf(.77,36.0,-6.0,-12.0,18.0,-.065),doubleArrayOf(.85,-10.0,7.0,8.0,-8.0,.025),
        doubleArrayOf(.94,2.0,-2.0,-2.0,2.0,-.008),doubleArrayOf(1.0,.0,.0,.0,.0,.0))
    fun sample(progress:Double):DoubleArray {
        val p=progress.coerceIn(0.0,1.0);var i=0
        while(i<keys.size-2 && p>keys[i+1][0])i++
        val a=keys[i];val b=keys[i+1];val span=b[0]-a[0];val u=(p-a[0])/span
        val prev=keys[max(0,i-1)];val next=keys[min(keys.size-1,i+2)]
        val out=DoubleArray(7)
        for(c in 1..5) {
            val m0=if(i==0)0.0 else (b[c]-prev[c])/(b[0]-prev[0])
            val m1=if(i==keys.size-2)0.0 else (next[c]-a[c])/(next[0]-a[0])
            out[c-1]=(2*u*u*u-3*u*u+1)*a[c]+(u*u*u-2*u*u+u)*span*m0+(-2*u*u*u+3*u*u)*b[c]+(u*u*u-u*u)*span*m1
            if(c<=2)out[4+c]=((6*u*u-6*u)*a[c]+(3*u*u-4*u+1)*span*m0+(-6*u*u+6*u)*b[c]+(3*u*u-2*u)*span*m1)/span/220
        }
        return out
    }
}

/** Where his attention is: glances, nods while listening, small signs of life, and which gesture to do next. */
internal class GlassMind {
    private var phase="";private var nextLook=0.0;private var look=0.0;private var lookAt=0.0
    private val restS=GlassSpring();private val listenS=GlassSpring();private val thinkS=GlassSpring()
    private var microAt=-100.0;private var nextMicro=9.0;private var microSide=1;private var heard=false;private var silenceAt=0.0;private var nodAt=-100.0
    private val history=ArrayList<String>()
    var gaze=0.0;var head=0.0;var energy=1.0;var micro=0.0;var nod=0.0;var rest=0.0;var listen=0.0;var think=0.0

    fun record(name:String){history+=name;if(history.size>3)history.removeAt(0)}
    fun choose(names:List<String>,random:Double,weather:String="",season:String=""):String {
        val open=names.filter {it !in history}
        if(open.isEmpty())return ""
        fun weight(n:String):Int {
            var w=if(n in setOf("wave","peek","think","stretch","shy","proud"))3 else 1
            if(weather=="cold" && n=="stretch")w+=3
            if(weather=="rain" && (n=="think" || n=="shy"))w+=3
            if((weather=="sunny" || season=="birthday") && (n=="cheer" || n=="proud"))w+=3
            return w
        }
        var cursor=random.coerceIn(0.0,.999999)*open.sumOf {weight(it)}
        for(n in open){cursor-=weight(n);if(cursor<0)return n}
        return open.last()
    }
    fun advance(t:Double,step:Double,now:String,random:Double,level:Double) {
        val dt=step.coerceIn(0.0,.1);val r=random.coerceIn(0.0,.999999)
        val attentive=now in ATTENTIVE;val resting=now=="SLEEPING";val idle=now=="IDLE"
        if(now!=phase){phase=now;nextLook=t+.8;heard=false;nodAt=-100.0;look=0.0;lookAt=t;microAt=-100.0;nextMicro=t+5+r*8}
        if(!resting && t>=nextLook){look=if(attentive)0.0 else (r-.5)*3;lookAt=t;nextLook=t+2.5+r*4}
        energy+=(1-energy)*(1-exp(-dt*1.5))
        gaze+=((if(attentive || resting)0.0 else look)-gaze)*(1-exp(-dt*18))
        if(attentive || resting || t-lookAt>=.12)head+=(gaze*.8-head)*(1-exp(-dt*5))
        if(now=="LISTENING") {
            if(level>.08){heard=true;silenceAt=t}
            if(heard && t-silenceAt>.32 && t-nodAt>2){nodAt=t;heard=false}
        }
        if(idle && t>=nextMicro){microAt=t;microSide=if(r<.5)-1 else 1;nextMicro=t+9+r*8}
        val m=(t-microAt)/2.4
        micro+=((if(idle && m>=0 && m<1)sin(m*PI).pow(2)*microSide else 0.0)-micro)*(1-exp(-dt*7))
        val n=(t-nodAt)/.8
        nod=if(now=="LISTENING" && n>0 && n<1)sin(n*PI*2)*sin(n*PI)*2 else 0.0
        rest=restS.to(if(resting)1.0 else 0.0,5.0,dt).coerceIn(0.0,1.0)
        listen=listenS.to(if(now=="LISTENING")1.0 else 0.0,8.0,dt).coerceIn(0.0,1.0)
        think=thinkS.to(if(now=="THINKING")1.0 else 0.0,6.0,dt).coerceIn(0.0,1.0)
    }
    private companion object {val ATTENTIVE=setOf("LISTENING","THINKING","SPEAKING","TRAVELLING","PERFORMING")}
}

/** All of him, moment to moment. The renderer reads the values below; everything else tells him what's going on. */
internal class GlassSoul(private val random:Random=Random.Default) {
    // what's going on
    var state="IDLE"                      // IDLE, LISTENING, THINKING, SPEAKING or SLEEPING
    var level=0.0
    var travelX=0.0;var travelY=0.0       // -1..1, how fast he's flying
    var lookX=0.0;var lookY=0.0;var lookFor=0.0
    var music=false
    var weather="";var season=""
    var tumble=0.0

    val motion=GlassMotion();val mind=GlassMind()
    var seconds=0.0;private set
    var trick="";private set
    var progress=0.0;private set
    private var elapsed=0.0;private var fadeIn=0.0;private var leaving=false;private var queued=""
    private var nextTrick=3.0;private var greeted=false
    private var blinkAt=-10.0;private var nextBlink=2.4;private var blinks=0
    private var before="";private var reaction="";private var reactionAt=-100.0
    private val joyS=GlassSpring();private val curiousS=GlassSpring();private val worriedS=GlassSpring();private val surpriseS=GlassSpring()
    private val lookS=GlassSpring();private val grooveS=GlassSpring();private val energyS=GlassSpring();private val flyX=GlassSpring();private val flyY=GlassSpring()
    private val form=Array(6){GlassSpring()}

    // what he looks like now
    var pose=GlassPose("",0.0,0.0);private set
    var acted=DoubleArray(7);private set
    var joy=0.0;var curious=0.0;var worried=0.0;var surprise=0.0;var skeptic=0.0
    var blink=1.0;var gazeX=0.0;var gazeY=0.0
    var headTurn=0.0;var headPitch=0.0
    var leftArm=0.0;var rightArm=0.0
    var x=0.0;var y=0.0;var roll=0.0;var yaw=0.0;var pitch=0.0;var wide=1.0;var tall=1.0;var fit=1.0
    var mouthOpen=0.0;var mouthWide=0.0;var glow=0.0;var juggle=0.0;var reading=0.0
    val lips=DoubleArray(6)               // width, height, curve, offset, grin, kiss
    var smiling=true
    val presence get()=1-pose.fade
    val weight get()=.5-.5*cos(PI*fadeIn)
    val performing get()=trick.isNotEmpty()

    init {settleLips(0,0.0)}

    /** Ask for a gesture; it waits for the current one to finish politely. */
    fun perform(name:String):Boolean {
        if(name !in SECONDS || state!="IDLE")return false
        if(performing){queued=name;leaving=true} else start(name)
        return true
    }
    private fun start(name:String){trick=name;progress=0.0;elapsed=0.0;leaving=false;mind.record(name);nextTrick=seconds+14+random.nextDouble()*14}

    fun advance(step:Double) {
        val dt=step.coerceIn(0.0,.1);seconds+=dt
        val busy=state!="IDLE"
        if(busy){queued="";if(performing)leaving=true;nextTrick=max(nextTrick,seconds+8)}
        if(performing) {
            elapsed+=dt;val u=(elapsed/SECONDS.getValue(trick)).coerceIn(0.0,1.0)
            progress=if(trick=="swoop")u else .5-.5*cos(PI*u)
            fadeIn=(fadeIn+(if(leaving)-dt else dt)/.4).coerceIn(0.0,1.0)
            if(u>=1 || (leaving && fadeIn<=0)){trick="";progress=0.0;fadeIn=0.0;leaving=false;val next=queued;queued="";if(next.isNotEmpty() && !busy)start(next)}
        }else if(!busy && seconds>=nextTrick) {
            start(if(greeted)mind.choose(TRICKS,random.nextDouble(),weather,season).ifEmpty {"wave"} else "wave");greeted=true
        }
        if(state!=before) {
            reaction=if(before=="SPEAKING" && (state=="IDLE" || state=="LISTENING"))"nod" else if(before=="LISTENING" && (state=="THINKING" || state=="SPEAKING"))"acknowledge" else if(state=="LISTENING")"curious" else ""
            reactionAt=seconds;before=state
        }
        val r=((seconds-reactionAt)/1.5).coerceIn(0.0,1.0);val envelope=max(0.0,sin(r*PI)).pow(2)
        val warmth=if(reaction=="nod")envelope else 0.0
        val nod=when(reaction){"nod"->sin(r*PI*2)*envelope*5;"acknowledge"->envelope*2.4;else->0.0}

        val w=weight;pose=GlassPose(trick,progress,w)
        val swoop=trick=="swoop";acted=if(swoop)GlassActing.sample(progress) else DoubleArray(7);val aw=if(swoop)w else 0.0
        fun beat(a:Double,b:Double,c:Double,d:Double)=if(swoop)GlassPose.window(a,b,c,d,progress)*w else 0.0
        val startle=beat(.20,.28,.39,.56);val notice=beat(.02,.10,.20,.28);val relief=beat(.76,.85,.94,1.0)
        fit=1-.16*beat(.0,.12,.90,1.0)
        val arc=max(0.0,sin(progress*PI))*w
        val wiggle=if(trick=="wiggle")sin(progress*PI*6)*arc else 0.0;val peek=if(trick=="peek")arc else 0.0
        reading=if(trick=="read")min(1.0,sin(progress*PI)*3)*w else 0.0;juggle=if(trick=="juggle")min(1.0,sin(progress*PI)*3)*w else 0.0
        val wave=if(trick=="wave")sin(progress*PI)*sin(progress*PI*6)*w else wiggle*.6

        val goX=flyX.to(travelX,12.0,dt);val goY=flyY.to(travelY,12.0,dt)
        val doing=if(busy)state else if(abs(goX)+abs(goY)>.1 || swoop)"TRAVELLING" else if(performing)"PERFORMING" else "IDLE"
        mind.advance(seconds,dt,doing,random.nextDouble(),level)
        val rest=mind.rest;val listen=mind.listen;val think=mind.think
        motion.advance(seconds,dt,goX+acted[5]*aw,goY+acted[6]*aw,rest,listen,think,wave,nod+mind.nod,mind.micro)
        motion.body(seconds,dt,goX,goY,rest,listen,think,mind.energy,true)
        joy=joyS.to(min(1.0,pose.cheer+pose.proud*.65+abs(pose.giggle)+warmth*.5+relief+abs(mind.micro)*.1),16.0,dt)
        curious=curiousS.to(min(1.0,listen*.7+think*.8+pose.shy*.25+pose.think+notice),13.0,dt)
        worried=worriedS.to(max(pose.fall,startle),16.0,dt);surprise=surpriseS.to(max(pose.fall*.85,startle),18.0,dt);skeptic=notice
        if(state!="SLEEPING" && seconds>=nextBlink){blinkAt=seconds;blinks++;nextBlink=seconds+if(blinks%5==0).32 else 3.8+random.nextDouble()*3.4}
        blink=1-.92*max(rest,GlassMotion.blink((seconds-blinkAt)/.22))

        lookFor=max(0.0,lookFor-dt);val watching=lookS.to(if(lookFor>0)1.0 else 0.0,7.0,dt).coerceIn(0.0,1.0)
        gazeX=(motion.gazeX*2.6+mind.gaze)*(1-watching)+watching*lookX*4.2
        gazeY=(motion.gazeY*2.6-pose.shy*.8-reading*1.1+juggle*1.3)*(1-watching)-watching*lookY*3.6
        headPitch=motion.headPitch+pose.shy*8-pose.stretch*4+watching*lookY*9+reading*11-juggle*9
        headTurn=motion.headTurn+pose.shy*8+mind.head-notice*8+watching*lookX*16
        leftArm=motion.leftArm-pose.stretch*.38+pose.shy*.12-pose.proud*.12-joy*.35-surprise*.16-listen*.08+rest*.35
        rightArm=motion.rightArm+pose.stretch*.38-pose.shy*.12+pose.proud*.12+joy*.35+pose.think*.24+surprise*.16+listen*.08-rest*.35

        val dance=grooveS.to(if(music && !busy)1.0 else 0.0,3.0,dt)
        val bounce=if(trick=="bounce")sin(progress*PI*6)*sin(progress*PI)*w else 0.0
        val lift=if(swoop || !performing)0.0 else (if(trick=="bounce")sin(progress*PI*3).pow(2)*17 else sin(progress*PI)*10)*w
        x=motion.x+peek*4.5+acted[0]*aw
        y=motion.y+dance*5*abs(sin(seconds*PI*4))+pose.stretch*3+pose.proud*5+lift-pose.fall*10+pose.cheer*6+pose.giggle*2+acted[1]*aw
        roll=motion.roll+tumble+dance*6*sin(seconds*PI*2)+(if(reaction=="curious")-6*envelope else 0.0)-peek*9+wiggle*7+pose.fall*82+pose.giggle*2+acted[2]*aw
        yaw=motion.yaw+(if(trick=="twirl")360*progress*w else 0.0)+peek*9+acted[3]*aw
        pitch=motion.lean+(if(trick=="flip")360*progress*w else 0.0)
        wide=(1-sin(seconds*1.35)*.005+bounce*.05-acted[4]*aw*.55)*fit
        tall=(1+sin(seconds*1.35)*.009-bounce*.07+acted[4]*aw)*fit

        val talking=state=="SPEAKING"
        // The voice's loudness opens his mouth; if this device can't tell us how loud it is, he keeps a gentle rhythm.
        val open=if(talking)max(min(1.0,level*1.5),.45*abs(sin(seconds*9)*sin(seconds*5.3))) else 0.0
        mouthOpen+=(open-mouthOpen)*(1-exp(-dt*28));mouthWide=sin(seconds*5.1)*.45*mouthOpen
        glow=energyS.to(if(talking)min(1.0,mouthOpen*1.1) else if(state=="LISTENING").25 else 0.0,9.0,dt).coerceIn(0.0,1.0)
        smiling=!talking
        settleLips(if(state=="THINKING")1 else if(startle>.15)5 else if(relief>.1)3 else if(notice>.1)2 else pose.mouth,dt)
    }

    private fun settleLips(kind:Int,dt:Double) {
        val to=doubleArrayOf(when(kind){1->.23;3->.65;4->.13;5->.42;else->.57},when(kind){1->.36;3->.21;4->.19;5->.68;else->.37},
            when(kind){0->.44;2->-.17;3->.12;else->0.0},when(kind){0->-.26;2->.08;3->-.06;else->0.0},if(kind==3)1.0 else 0.0,if(kind==4)1.0 else 0.0)
        for(i in 0..5) {if(dt==0.0)form[i].at=to[i];lips[i]=form[i].to(to[i],22.0,dt)}
        tongue=kind==0
    }
    var tongue=true;private set

    companion object {
        val SECONDS=mapOf("read" to 6.4,"juggle" to 4.4,"swoop" to 7.6,"fall" to 3.6,"think" to 3.2,"stretch" to 3.2,"shy" to 3.2,"wave" to 2.6,"cheer" to 2.6,
            "twirl" to 2.4,"flip" to 2.4,"bounce" to 2.4,"peek" to 2.4,"wiggle" to 2.4,"giggle" to 2.4,"kiss" to 2.4,"proud" to 2.4,"teleport" to 2.4)
        /** What he does on his own. Falling over is only for when you poke him. */
        val TRICKS=listOf("swoop","wave","peek","wiggle","twirl","bounce","giggle","think","cheer","kiss","stretch","shy","proud","read","juggle","flip","teleport")
        val POKES=listOf("giggle","wiggle","twirl","cheer","bounce","fall","kiss","flip")
    }
}

/** What to put on him, as the desktop app decides it: a special day first, then the weather, then the season. */
internal object GlassOutfit {
    /** The hat, and what the weather makes him feel like doing. */
    fun choose(accessory:String,season:String,temp:Double?,code:Int,day:Boolean):Pair<String,String> {
        if(season.isNotEmpty() && season !in setOf("winter","summer","spring","autumn"))return accessory to ""
        if(temp==null)return accessory to ""
        if(code in setOf(51,53,55,56,57,61,63,65,66,67,80,81,82,95,96,99))return "rain_hat" to "rain"
        if(temp<12 || code in setOf(71,73,75,77,85,86))return "beanie" to "cold"
        if(day && code in 0..2 && temp>=26)return "sun_hat" to "sunny"
        return (if(accessory=="beanie" || accessory=="sunglasses")"none" else accessory) to ""
    }
}

/** Where he is on the screen. He has the run of it: he wanders, rests, slips behind the cards, and can be picked up and thrown. */
internal class GlassFlight(private val random:Random=Random.Default) {
    var x=0f;private set
    var y=0f;private set
    var scale=1f;private set
    var tumble=0.0;private set
    var held=false;private set
    var speedX=0.0;private set
    var speedY=0.0;private set
    private var placed=false
    private val px=GlassSpring();private val py=GlassSpring();private val size=GlassSpring(1.0)
    private var toX=0.0;private var toY=0.0;private var toScale=1.0;private var rest=4.0;private var thrown=false
    private var fingerX=0.0;private var fingerY=0.0

    enum class Mode {FREE,CENTRE,ASIDE}

    fun reset(){placed=false}
    fun grab(gx:Float,gy:Float){held=true;thrown=false;fingerX=gx.toDouble();fingerY=gy.toDouble()}
    fun drag(gx:Float,gy:Float){fingerX=gx.toDouble();fingerY=gy.toDouble()}
    fun drop(vx:Float,vy:Float,l:GalaxyLayout) {
        held=false
        val speed=sqrt((vx*vx+vy*vy).toDouble());val most=2600.0*l.s
        if(speed>420*l.s){thrown=true;val k=min(1.0,most/speed);px.speed=vx*k;py.speed=vy*k}
        rest=3.0
    }
    /** Fly over to something that was tapped. */
    fun visit(gx:Float,gy:Float,l:GalaxyLayout){toX=gx.toDouble();toY=gy.toDouble();keepIn(l);toScale=.85;rest=5.0;thrown=false}

    private fun keepIn(l:GalaxyLayout) {
        val m=reach(l);toX=toX.coerceIn(m,max(m,l.width-m));toY=toY.coerceIn(l.top+190.0*l.s,l.top+(if(l.wide)560.0 else 600.0)*l.s)
    }
    private fun reach(l:GalaxyLayout)=(if(l.wide)150.0 else 105.0)*l.s

    fun step(step:Double,l:GalaxyLayout,mode:Mode,busy:Boolean,still:Boolean) {
        val dt=step.coerceIn(0.0,.1);val homeX=l.cx.toDouble();val homeY=l.cy.toDouble()
        if(!placed){placed=true;px.at=homeX;py.at=homeY;px.speed=0.0;py.speed=0.0;toX=homeX;toY=homeY}
        if(still){x=homeX.toFloat();y=homeY.toFloat();scale=1f;return}
        val ux=px.at;val uy=py.at
        if(held){px.to(fingerX,16.0,dt);py.to(fingerY,16.0,dt)}
        else if(thrown) {
            // Glide on, bounce off the edges, spin a little, settle.
            val m=reach(l)*.7;val decay=exp(-dt/1.1)
            px.at+=px.speed*dt;py.at+=py.speed*dt;px.speed*=decay;py.speed*=decay
            if(px.at<m || px.at>l.width-m){px.at=px.at.coerceIn(m,l.width-m);px.speed*=-.55}
            if(py.at<m || py.at>l.height-m){py.at=py.at.coerceIn(m,l.height-m);py.speed*=-.55}
            tumble+=px.speed*dt*.35/l.s
            if(sqrt(px.speed*px.speed+py.speed*py.speed)<60*l.s){thrown=false;toX=px.at;toY=py.at;keepIn(l);rest=2.0}
        }else {
            when(mode) {
                Mode.CENTRE->{toX=homeX;toY=homeY;toScale=1.0;rest=2.5}
                Mode.ASIDE->{toX=homeX-(if(l.wide)345 else 118)*l.s;toY=homeY-(if(l.wide)6 else 60)*l.s;toScale=if(l.wide).66 else .42;rest=1.0}
                Mode.FREE->if(!busy) {
                    rest-=dt
                    if(rest<=0) {
                        val pick=random.nextDouble();val side=if(random.nextBoolean())1 else -1
                        if(pick<.34){toX=homeX;toY=homeY;toScale=1.0}
                        else if(pick<.52){toX=homeX+side*l.rx*.72;toY=l.orbitY+20.0*l.s;toScale=.8}      // behind a card, peeking out
                        else {toX=homeX+(random.nextDouble()*2-1)*l.width*.36;toY=homeY+(random.nextDouble()*1.3-.45)*130*l.s;toScale=.72+random.nextDouble()*.36}
                        keepIn(l);rest=5+random.nextDouble()*6
                    }
                }
            }
            // Ease there with a top speed, so a long flight is a glide rather than a dart.
            val limit=(if(mode==Mode.FREE)250.0 else 620.0)*l.s;val lead=limit/1.9
            px.to(px.at+(toX-px.at).coerceIn(-lead,lead),1.9*if(mode==Mode.FREE)1.0 else 1.8,dt);py.to(py.at+(toY-py.at).coerceIn(-lead,lead),1.9*if(mode==Mode.FREE)1.0 else 1.8,dt)
        }
        if(!thrown){val whole=Math.round(tumble/360)*360.0;tumble=whole+(tumble-whole)*exp(-dt*4);if(abs(tumble-whole)<.05)tumble=0.0}
        if(dt>0){speedX=((px.at-ux)/dt/(170*l.s)).coerceIn(-1.0,1.0);speedY=((uy-py.at)/dt/(170*l.s)).coerceIn(-1.0,1.0)}
        scale=size.to(if(held)1.0 else toScale,2.6,dt).toFloat();x=px.at.toFloat();y=py.at.toFloat()
    }
}
