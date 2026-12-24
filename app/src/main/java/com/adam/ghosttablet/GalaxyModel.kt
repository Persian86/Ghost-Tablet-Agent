package com.adam.ghosttablet

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** The Galaxy home screen's arithmetic, with no Android in it so it can be tested on its own. */

/** What the points of light can turn into. */
internal enum class GalaxyShape { GHOST, WAVE, RING, TEXT, BULB, SUN, CAMERA, MUSIC, LOCK, FAN, PLAY, FILM, HOUSE, NOTE, PIN, FLAME }

/** [id] says what a tap opens, unless [entity] is a device it can switch. A [door] only leads to a page: it has no news of its own. */
internal data class GalaxyCard(
    val id:String, val title:String, val value:String, val icon:Int, val color:Int,
    val shape:GalaxyShape, val text:String="", val level:Float=1f, val entity:String?=null, val door:Boolean=false)

internal object GalaxyCards {
    const val AMBER=0xFFFFB13D.toInt(); const val YELLOW=0xFFFFE25C.toInt(); const val VIOLET=0xFFB9A6FF.toInt()
    const val PINK=0xFFFF6FA8.toInt(); const val SKY=0xFF58CCFF.toInt(); const val GREEN=0xFF4FE6A4.toInt(); const val CORAL=0xFFFF7A5C.toInt()

    private fun objects(a:JSONArray?)=(0 until (a?.length() ?: 0)).mapNotNull {a?.optJSONObject(it)}
    private fun nice(s:String)=s.trim().replaceFirstChar {if(it.isLowerCase())it.titlecase(Locale.getDefault()) else it.toString()}
    /** The server says 0 and 1; older ones said false and true. */
    private fun done(item:JSONObject)=item.optBoolean("done") || item.optInt("done")!=0

    fun clock(seconds:Int):String {
        val h=seconds/3600;val m=seconds/60%60;val s=seconds%60
        return if(h>0)"%d:%02d:%02d".format(h,m,s) else "%d:%02d".format(m,s)
    }
    /** Seconds left, counting down from when the list of timers arrived. */
    fun remaining(t:JSONObject,arrived:Long,now:Long)=(t.optInt("remaining")-((now-arrived)/1000).toInt()).coerceAtLeast(0)

    /** What's happening now comes first, then the [doors] to the other pages. [remaining] gives the seconds left on a timer. */
    fun build(dash:JSONObject?,timers:JSONArray,shopping:JSONArray?,cameras:Int?,playing:String?,doors:List<GalaxyCard>,sky:(Int)->Int,remaining:(JSONObject)->Int):List<GalaxyCard> {
        val out=ArrayList<GalaxyCard>()
        objects(timers).filter {it.optString("kind","timer")=="timer" && it.optString("status")!="ringing"}.minByOrNull(remaining)?.let {t->
            val left=clock(remaining(t))
            out+=GalaxyCard("timer",nice(t.optString("label")).ifBlank {"Timer"},left,R.drawable.ic_timer,AMBER,GalaxyShape.TEXT,left)
        }
        val tiles=objects(dash?.optJSONObject("home")?.optJSONArray("tiles"))
        fun on(t:JSONObject)=t.optString("state") in setOf("on","playing","open","unlocked","heat","cool","heat_cool")
        // Lights that are on come first, then locks and fans; every other device is on the controls page.
        val shown=tiles.filter {it.optString("entity_id").substringBefore('.') in setOf("light","lock","fan")}
            .sortedBy {when {it.optString("entity_id").startsWith("light.") && on(it)->0;it.optString("entity_id").startsWith("lock.")->1;on(it)->2;else->3}}
        for(t in shown.take(3)) {
            val domain=t.optString("entity_id").substringBefore('.')
            val bright=if(t.has("brightness"))t.optInt("brightness").coerceIn(0,100) else null
            val value=if(domain=="light" && on(t) && bright!=null)"$bright%" else nice(t.optString("state").replace('_',' '))
            out+=GalaxyCard(t.optString("entity_id"),t.optString("name"),value,
                when(domain) {"lock"->R.drawable.ic_lock;"fan"->R.drawable.ic_fan;else->R.drawable.ic_bulb},
                when(domain) {"lock"->GREEN;"fan"->SKY;else->YELLOW},
                when(domain) {"lock"->GalaxyShape.LOCK;"fan"->GalaxyShape.FAN;else->GalaxyShape.BULB},
                level=if(domain!="light")1f else if(!on(t)).18f else (bright ?: 100)/100f*.8f+.2f,
                entity=t.optString("entity_id").takeIf {t.optBoolean("switchable") && domain!="lock"})
        }
        out+=GalaxyCard("cameras","Cameras",when(cameras) {null->"Open";0->"None yet";else->"$cameras live"},R.drawable.ic_camera,VIOLET,GalaxyShape.CAMERA)
        playing?.takeIf {it.isNotBlank()}?.let {out+=GalaxyCard("music","Playing now",it,R.drawable.ic_music,PINK,GalaxyShape.MUSIC)}
        dash?.optJSONObject("weather")?.takeIf {it.has("temp")}?.let {w->
            val high=objects(w.optJSONArray("days")).firstOrNull()?.takeIf {it.has("max")}?.optInt("max")
            val text="${w.optInt("temp")}°"
            val clear=w.optInt("code",3) in 0..1 && w.optBoolean("is_day",true)
            out+=GalaxyCard("weather",nice(w.optString("desc")).ifBlank {"Weather"}+(high?.let {", high $it°"} ?: ""),text,sky(w.optInt("code")),SKY,
                if(clear)GalaxyShape.SUN else GalaxyShape.TEXT,text)
        }
        val calendar=dash?.optJSONObject("calendar")
        val event=objects(calendar?.optJSONArray("today")).firstOrNull()
        if(event!=null) {
            val time=event.optString("time").ifBlank {"Today"}
            out+=GalaxyCard("calendar",event.optString("title").ifBlank {"Today"},time,R.drawable.ic_calendar,PINK,GalaxyShape.TEXT,
                time.takeWhile {it.isDigit() || it==':'}.ifBlank {"!"})
        }else if(calendar?.optBoolean("connected")==true)out+=GalaxyCard("calendar","Nothing else today","Free",R.drawable.ic_calendar,PINK,GalaxyShape.TEXT,"0",door=true)
        val left=objects(shopping).count {!done(it)}
        out+=GalaxyCard("shopping","Shopping",if(left==0)"All done" else if(left==1)"1 thing" else "$left things",R.drawable.ic_cart,GREEN,
            GalaxyShape.TEXT,left.toString(),door=left==0)
        return out+doors
    }
}

/** Where things sit, for any screen size. Drawn at 1280x800 on its side and 390x844 upright, then scaled to fit. */
internal class GalaxyLayout(val width:Float,val height:Float) {
    val wide=width>=height
    val s=if(wide)min(width/1280f,height/800f) else min(width/390f,height/844f)
    val cx=width/2
    val top=(height-(if(wide)800f else 844f)*s)/2
    val cy=top+292*s
    val shape=(if(wide)1.3f else .98f)*s
    val orbitY=top+(if(wide)420 else 404)*s
    val rx=(if(wide)455 else 205)*s
    val ry=(if(wide)165 else 150)*s
    val drop=(if(wide)45 else 36)*s
    val cardW=(if(wide)300 else 232)*s
    val cardH=(if(wide)220 else 176)*s
    val text=if(wide)1.25f*s else s
}

internal data class GalaxyPlace(val x:Float,val y:Float,val scale:Float,val alpha:Float,val depth:Float,val turn:Float)

/**
 * Cards on a tilted ring. [angle] counts cards: at 0 card 0 is in front, at -1 card 1 is.
 * There's room for eight. With more, the rest wait out of sight behind Ghost and come round as it turns.
 */
internal class GalaxyOrbit {
    var angle=.7f;private set
    var target=0f;private set
    var speed=0f;private set
    val settled get()=abs(target-angle)<.004f && abs(speed)<.0008f

    fun drag(from:Float,cards:Float) {target=from+cards}
    fun release() {target=target.roundToInt().toFloat()}
    fun front(count:Int)=if(count<=0)0 else ((-target.roundToInt())%count+count)%count
    /** Turn the short way round until card [i] is in front. */
    fun bring(i:Int,count:Int) {
        if(count<=0)return
        var n=(i-front(count))%count
        if(n>count/2)n-=count
        if(n< -count/2)n+=count
        target=target.roundToInt().toFloat()-n
    }
    /** A card came or went: start from [front] again without a spin. */
    fun reset(front:Int) {target=-front.toFloat();angle=target;speed=0f}
    fun jump() {angle=target;speed=0f}
    fun step(steps:Int) {repeat(steps) {speed+=(target-angle)*.016f;speed*=.86f;angle+=speed};if(settled)jump()}

    fun place(i:Int,count:Int,l:GalaxyLayout):GalaxyPlace {
        val slots=count.coerceIn(3,ROOM)
        val round=count.coerceAtLeast(1)
        var from=(i+angle)%round                                 // how many cards round from the front, the short way
        if(from>round/2f)from-=round else if(from< -round/2f)from+=round
        val a=from.coerceIn(-slots/2f,slots/2f)*2*PI.toFloat()/slots
        val d=cos(a);val u=(d+1)/2;val near=u.pow(1.6f)
        return GalaxyPlace(l.cx+sin(a)*l.rx,l.orbitY+d*l.ry+l.drop*near,.36f+.64f*near,((d+.82f)*4).coerceIn(0f,1f)*(.55f+.45f*u),d,sin(a)*-34f-speed*60f)
    }
    private companion object { const val ROOM=8 }
}

/** Keeps movement the same speed on every screen, and measures how smooth it really is. */
internal class GalaxyPace {
    private var last=0L
    private var rest=0f
    /** How many 60ths of a second to move on by. */
    fun steps(nanos:Long):Int {
        if(last==0L){last=nanos;return 1}
        val due=(nanos-last)/1e9f*60f+rest
        last=nanos
        val n=floor(due).toInt().coerceIn(0,6)
        rest=(due-n).coerceIn(0f,1f)
        return n
    }
    fun forget(){last=0L;rest=0f}

    private var since=0L
    private var frames=0
    /** Counts drawn frames; gives frames a second every two seconds, otherwise null. */
    fun drawn(nanos:Long):Int? {
        if(since==0L || nanos-since>4_000_000_000L){since=nanos;frames=0;return null}
        frames++
        if(nanos-since<2_000_000_000L)return null
        return (frames*1e9/(nanos-since)).roundToInt().also {since=nanos;frames=0}
    }

    /** Skip a slow stretch that was slow on purpose. */
    fun forgetFrames(){since=0L;frames=0}

    companion object {
        fun verdict(fps:Int)=when {fps>=50->"smooth";fps>=35->"a little slow";else->"too slow"}
    }
}
