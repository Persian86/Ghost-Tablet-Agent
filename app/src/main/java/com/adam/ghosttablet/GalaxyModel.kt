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
internal enum class GalaxyShape { GHOST, WAVE, RING, TEXT, STAR, SUN, CAMERA, MUSIC, LOCK, PLAY, FILM, HOUSE, NOTE, PIN, FLAME, HEART, TICK }

/** [id] says what a tap opens. A [door] only leads to a page: it has no news of its own. */
internal data class GalaxyCard(
    val id:String, val title:String, val value:String, val icon:Int, val color:Int,
    val shape:GalaxyShape, val text:String="", val level:Float=1f, val door:Boolean=false)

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

    /** On, open or running: worth lighting up. */
    fun on(tile:JSONObject)=tile.optString("state") in setOf("on","playing","open","heat","cool","heat_cool","auto","dry","fan_only")
    /** One card for everything the person has pinned. The star is bright while any of it is on. */
    fun favourites(chosen:Int,tiles:JSONArray):GalaxyCard {
        val lit=objects(tiles).filter(::on)
        val value=if(chosen==0)"Add yours" else if(tiles.length()==0)"Open" else if(lit.isEmpty())"All off" else if(lit.size==1)"On" else "${lit.size} on"
        return GalaxyCard("favourites",lit.singleOrNull()?.optString("name")?.ifBlank {null} ?: "Favourites",value,R.drawable.ic_star,YELLOW,GalaxyShape.STAR,
            level=if(lit.isEmpty()).35f else 1f)
    }

    fun soonest(timers:JSONArray,remaining:(JSONObject)->Int)=
        objects(timers).filter {it.optString("kind","timer")=="timer" && it.optString("status")!="ringing"}.minByOrNull(remaining)

    /** The live cards, by the names people know them by, for arranging them while they aren't there. */
    val LIVE=listOf(GalaxyCard("favourites","","Favourites",R.drawable.ic_star,YELLOW,GalaxyShape.STAR),GalaxyCard("timer","","Running timer",R.drawable.ic_timer,AMBER,GalaxyShape.TEXT),
        GalaxyCard("cameras","","Cameras",R.drawable.ic_camera,VIOLET,GalaxyShape.CAMERA),GalaxyCard("music","","Playing now",R.drawable.ic_music,PINK,GalaxyShape.MUSIC),
        GalaxyCard("weather","","Weather",R.drawable.ic_wx_sun,SKY,GalaxyShape.SUN),GalaxyCard("calendar","","Calendar",R.drawable.ic_calendar,PINK,GalaxyShape.TEXT),
        GalaxyCard("shopping","","Shopping",R.drawable.ic_cart,GREEN,GalaxyShape.TEXT),
        GalaxyCard("health","","Health",R.drawable.ic_heart,GREEN,GalaxyShape.HEART))

    /** The person's own order, without what they've hidden. Someone at the door can't be hidden, and there's always something. */
    fun arrange(cards:List<GalaxyCard>,order:List<String>,hidden:Set<String>):List<GalaxyCard> {
        val kept=cards.filter {it.id=="door" || it.id !in hidden}.ifEmpty {cards}
        if(order.isEmpty())return kept
        return kept.sortedBy {if(it.id=="door")-1 else order.indexOf(it.id).let {i->if(i<0)Int.MAX_VALUE else i}}
    }

    /** What's happening now comes first, then the [doors] to the other pages. [remaining] gives the seconds left on a timer. */
    fun build(dash:JSONObject?,timers:JSONArray,shopping:JSONArray?,cameras:Int?,playing:String?,favourites:GalaxyCard,visitor:GalaxyCard?,doors:List<GalaxyCard>,sky:(Int)->Int,remaining:(JSONObject)->Int):List<GalaxyCard> {
        val out=ArrayList<GalaxyCard>()
        visitor?.let {out+=it}
        val health=dash?.optJSONObject("health")
        val down=health?.optInt("problems") ?: 0
        if(down>0)out+=GalaxyCard("health",if(down==1)"${health?.optString("first")} isn't responding" else "Things that need a look",
            if(down==1)"Check" else "$down out",R.drawable.ic_heart,CORAL,GalaxyShape.HEART)
        soonest(timers,remaining)?.let {t->
            val left=clock(remaining(t))
            out+=GalaxyCard("timer",nice(t.optString("label")).ifBlank {"Timer"},left,R.drawable.ic_timer,AMBER,GalaxyShape.TEXT,left)
        }
        out+=favourites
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
        out+=doors
        if(down==0)out+=GalaxyCard("health",if(health==null)"Is everything working?" else "Everything's working","Health",R.drawable.ic_heart,GREEN,GalaxyShape.HEART,door=true)
        return out
    }
}

/** Things that bring a card to the front by themselves. */
internal object GalaxyMoments {
    class Door(val kind:String,val camera:String,val at:Long)
    /** The last time someone was at the door. Set as the message arrives; the screen looks here. */
    @Volatile var door:Door?=null
    const val DOOR_FOR=10*60_000L

    fun visitor(d:Door?,now:Long):GalaxyCard? {
        if(d==null || now-d.at !in 0..DOOR_FOR)return null
        val ago=((now-d.at)/60_000).toInt()
        return GalaxyCard("door",d.camera.ifBlank {"Front door"}+if(ago==0)", just now" else ", $ago min ago",
            when(d.kind){"delivery"->"Parcel";"visitor"->"Visitor";else->"Doorbell"},R.drawable.ic_bell,GalaxyCards.CORAL,GalaxyShape.CAMERA)
    }
    /** The card to rest on when nobody has touched the screen for a while. */
    fun resting(hour:Int)=when(hour){in 5..9->"weather";in 17..21->"favourites";else->null}
}

/** Where things sit, for any screen size. Drawn at 1280x800 on its side and 390x844 upright, then scaled to fit. */
/** Where Ghost stands on a page of his own: measured on a 1280 by 800 screen, or 390 by 844 when it's tall. */
internal data class GalaxySpot(val x:Float,val y:Float,val scale:Float,val tallX:Float,val tallY:Float,val tallScale:Float)

internal class GalaxyLayout(val width:Float,val height:Float,val spot:GalaxySpot?=null) {
    val wide=width>=height
    val s=if(wide)min(width/1280f,height/800f) else min(width/390f,height/844f)
    val cx=if(spot==null)width/2 else if(wide)spot.x*s else width/2+(spot.tallX-195)*s
    val top=(height-(if(wide)800f else 844f)*s)/2
    val cy=if(spot==null)top+292*s else top+(if(wide)spot.y else spot.tallY)*s
    val shape=(if(spot!=null)(if(wide)spot.scale else spot.tallScale) else if(wide)1.3f else .98f)*s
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
