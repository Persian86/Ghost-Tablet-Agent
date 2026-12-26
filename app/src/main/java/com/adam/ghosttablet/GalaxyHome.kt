package com.adam.ghosttablet

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/** A round button at the edge of the Galaxy home screen. "talk" is the coloured one. */
internal data class GalaxyKey(val id:String,val label:String,val icon:Int)

/**
 * The Galaxy home screen: Ghost among the stars, with the day's cards and every page on a ring around him.
 * It is one page of the app and never leaves it: [Host] says what's true and does what's asked. It draws only while it can be seen.
 */
@SuppressLint("ViewConstructor")
internal class GalaxyHome(private val activity:AppCompatActivity,private val keys:List<GalaxyKey>,private val host:Host):FrameLayout(activity) {
    interface Host {
        val timers:JSONArray
        val shopping:JSONArray?
        /** The pages this app has, as cards. */
        fun doors():List<GalaxyCard>
        fun remaining(timer:JSONObject):Int
        fun playing():String?
        /** A card, or a key, was tapped: a page's name, "timer", "music", "door" or "pages". */
        fun open(id:String)
        /** The front door, live: small in the corner, and over the ring when its card comes round. Null where it only opens on its own. */
        fun live():View?
        fun talk()
        /** The graphics chip can't draw this. */
        fun failed()
    }

    private var speed=GalaxyMotion.speed(activity)
    private val still get()=speed<=0f
    private val field=GalaxyField(activity,speed,null,{host.failed()}) {fps->framesASecond=fps}
    private lateinit var clock:TextView
    private lateinit var date:TextView
    private lateinit var said:TextView
    private lateinit var layout:GalaxyLayout
    private val orbit=GalaxyOrbit()
    private val pace=GalaxyPace()
    private var cards=listOf<GalaxyCard>()
    private val views=ArrayList<Tile>()
    private var dash:JSONObject?=null
    private var cameras:Int?=null
    private var voice="idle"
    private var touchedAt=0L
    private var turnedAt=0L
    private var openedAt=0L
    private var saidUntil=0L
    private var frame=0
    private var favouritesAt=0L
    private var doorSeen=0L
    private var timerSeen=""
    /** The last minute of a timer stays in front, with its numbers in lights. */
    private var counting=false
    private var restingOn:String?=null
    private var turning=false
    private var quick=false                                      // a screen that refreshes faster than it needs to

    private var ready=false
    private var dragging=false
    private var downX=0f;private var downY=0f;private var from=0f
    private val slop=ViewConfiguration.get(activity).scaledTouchSlop
    private val fixed=ArrayList<View>()
    /** The front door while its card is in front. It streams only while it shows. */
    private var live:View?=null
    private var liveName:TextView?=null
    /** Whether it stays in the corner the rest of the time. */
    private var corner=true
    private var centred:Boolean?=null
    /** Ghost, while a finger has hold of him. */
    private var holding=false
    private var moved=false
    private var pull:VelocityTracker?=null

    private class Tile(val box:LinearLayout,val title:TextView,val value:TextView,val icon:ImageView)

    init {
        setBackgroundColor(SKY)
        addView(field,LayoutParams(-1,-1))
        live=host.live()?.also {
            it.visibility=GONE;it.clipToOutline=true;it.z=90f
            it.background=Ui.round(Color.BLACK,Ui.dp(activity,22).toFloat());it.outlineProvider=android.view.ViewOutlineProvider.BACKGROUND
            addView(it,LayoutParams(0,0))
        }
    }

    // ── on and off ───────────────────────────────────────────────────────────
    /** Something else covers the whole screen (the night clock, photos), so there's no point drawing. */
    var covered=false
        set(value){if(value && !field)GalaxyPanel.closeAll();field=value;power()}
    private var seen=false
    private var running=false

    override fun onVisibilityAggregated(isVisible:Boolean) {super.onVisibilityAggregated(isVisible);seen=isVisible;power()}
    override fun onDetachedFromWindow() {seen=false;power();super.onDetachedFromWindow()}

    private fun power() {
        val on=seen && !covered
        if(on==running)return
        running=on
        if(on) {
            if(SystemClock.elapsedRealtime()-touchedAt>AWAY)restingOn=null
            touchedAt=SystemClock.elapsedRealtime();turnedAt=touchedAt;openedAt=touchedAt
            corner=doorOn(activity);speed=GalaxyMotion.speed(activity);this.field.motion(speed)
            pace.forget();this.field.onResume()
            quick=(display?.refreshRate ?: 60f)>75
            Choreographer.getInstance().postFrameCallback(tick)
            beat.run()
        }else {
            Choreographer.getInstance().removeFrameCallback(tick);removeCallbacks(beat)
            letGo();dragging=false;orbit.release();orbit.jump();hideDoor()
            this.field.onPause()
        }
    }
    private val beat=object:Runnable {override fun run(){second();postDelayed(this,1000)}}

    // ── what's shown ─────────────────────────────────────────────────────────
    fun data(d:JSONObject){dash=d;update()}
    fun cameras(count:Int?){cameras=count;update()}
    fun voice(state:String) {
        if(state==voice)return
        voice=state;touchedAt=SystemClock.elapsedRealtime()
        if(state!="idle")GalaxyPanel.closeAll()
        if(state!="speaking")field.loud(0f)
        light()
    }
    fun loud(level:Float)=field.loud(level)
    /** Pictures drawn so far, or null while he isn't on the screen. */
    val drawn:Int? get()=if(running && ready)this.field.drawn else null
    /** Let go of the graphics chip and take hold of it again. */
    fun again(){if(running){running=false;Choreographer.getInstance().removeFrameCallback(tick);removeCallbacks(beat);field.onPause();power()}}
    fun say(text:String) {
        if(text.isBlank() || !ready)return
        said.text=text.trim();saidUntil=SystemClock.elapsedRealtime()+15_000
    }
    /** Bring a card to the front, if it's there: the weather, when that's what was asked about. */
    fun focus(id:String) {
        val i=cards.indexOfFirst {it.id==id};if(i<0)return
        orbit.bring(i,cards.size);turnedAt=SystemClock.elapsedRealtime()
    }

    private fun second() {
        if(!ready)return                                         // nothing is on the screen yet
        val now=Date()
        clock.text=SimpleDateFormat("h:mm",Locale.getDefault()).format(now)
        date.text=SimpleDateFormat("EEEE\nd MMMM",Locale.getDefault()).format(now)
        val t=SystemClock.elapsedRealtime()
        if(running)checkFavourites(t)
        if(saidUntil in 1 until t){saidUntil=0;said.text=""}
        if(voice=="idle" && !still && !dragging && !counting && orbit.settled && t-turnedAt>TURN_EVERY && t-touchedAt>TURN_EVERY)turnToNews(t)
        update()
        moments(t)
        showDoor()
    }

    /** Someone at the door, a timer about to finish, or a new part of the day brings its card round. */
    private fun moments(t:Long) {
        if(dragging)return
        GalaxyMoments.door?.let {if(it.at!=doorSeen){doorSeen=it.at;focus("door")}}
        val timer=GalaxyCards.soonest(host.timers,host::remaining)
        val last=timer!=null && host.remaining(timer) in 1..60
        if(last && timer!!.optString("id")!=timerSeen){timerSeen=timer.optString("id");focus("timer")}
        counting=last && cards.getOrNull(orbit.front(cards.size))?.id=="timer"
        val rest=GalaxyMoments.resting(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
        if(rest!=restingOn && voice=="idle" && !counting && (restingOn==null || t-touchedAt>TURN_EVERY)){restingOn=rest;rest?.let(::focus)}
    }

    private fun showDoor() {
        if(live==null || !ready)return                           // nothing to place it on yet
        val front=running && voice=="idle" && orbit.settled && !dragging && cards.getOrNull(orbit.front(cards.size))?.id in setOf("door","frontdoor")
        // The corner is where Ghost's words go on a narrow screen, so it makes way while he's talking.
        if(front)placeDoor(true) else if(running && corner && (layout.wide || voice=="idle"))placeDoor(false) else hideDoor()
    }
    private fun hideDoor(){live?.visibility=GONE;liveName?.visibility=GONE}
    /** One picture that moves and grows, so the camera never has to be opened twice. */
    private fun placeDoor(middle:Boolean) {
        val view=live ?: return
        if(centred!=middle) {
            centred=middle;val s=layout.s
            val w=(if(middle)(if(layout.wide)500 else 340) else if(layout.wide)304 else 150)*s;val h=(if(middle)(if(layout.wide)281 else 191) else if(layout.wide)171 else 84)*s
            val x=if(middle)layout.cx-w/2 else if(layout.wide)36*s else width-w-26*s
            val y=if(middle)layout.cy-h/2-(if(layout.wide)10 else 0)*s else if(layout.wide)height-h-36*s else 86*s
            view.layoutParams=LayoutParams(w.toInt(),h.toInt()).apply {leftMargin=x.toInt();topMargin=y.toInt()}
            view.z=if(middle)90f else 260f
            liveName?.layoutParams=LayoutParams(-2,-2).apply {leftMargin=(x+10*s).toInt();topMargin=(y+10*s).toInt()}
        }
        view.visibility=VISIBLE;liveName?.visibility=if(middle || !layout.wide)GONE else VISIBLE
    }

    /** Which tiles there are, and in what order. */
    fun arrange()=GalaxyArrange.show(activity,GalaxyCards.LIVE+host.doors()){update()}

    /** By itself the ring only stops at cards with something to say; the doors to other pages wait to be turned to. */
    private fun turnToNews(now:Long) {
        val n=cards.size;val at=orbit.front(n)
        val next=(1..n).map {(at+it)%n}.firstOrNull {!cards[it].door} ?: return
        if(next!=at)orbit.bring(next,n)
        turnedAt=now
    }

    fun update() {
        if(!ready)return
        val playing=host.playing()
        val next=GalaxyCards.build(dash,host.timers,host.shopping,cameras,playing,GalaxyFavourites.card(activity),
            GalaxyMoments.visitor(GalaxyMoments.door,System.currentTimeMillis()),host.doors(),Ui::weatherIcon,host::remaining).let {GalaxyArrange.apply(activity,it)}
        if(next.map {it.id}!=cards.map {it.id}) {
            val front=cards.getOrNull(orbit.front(cards.size))?.id
            cards=next
            orbit.reset(next.indexOfFirst {it.id==front}.coerceAtLeast(0))
            rebuild()
        }else cards=next
        cards.forEachIndexed {i,c->views[i].apply {
            if(title.text.toString()!=c.title)title.text=c.title
            if(value.text.toString()!=c.value)value.text=c.value
            box.contentDescription="${c.title}, ${c.value}"
        }}
        place();light();dress(!playing.isNullOrBlank())
    }

    private fun dress(music:Boolean) {
        val w=dash?.optJSONObject("weather")?.takeIf {it.has("temp")}
        val (hat,feel)=GlassOutfit.choose(GhostStyle.accessory(activity,Season.accessory()),Season.id(),w?.optDouble("temp"),w?.optInt("code",-1) ?: -1,w?.optBoolean("is_day",true) ?: true)
        field.around(hat,feel,Season.id(),music)
    }

    /** Ghost has the screen to himself until a card comes to the front; then the light makes a picture of it for a few seconds. */
    private fun light() {
        val c=cards.getOrNull(orbit.front(cards.size))
        when(voice) {
            "listening"->{field.state("LISTENING");field.show(GalaxyShape.WAVE)}
            "connecting","thinking","processing"->{field.state("THINKING");field.show(GalaxyShape.RING)}
            "speaking"->{field.state("SPEAKING");field.show(GalaxyShape.GHOST)}
            else->{
                field.state("IDLE")
                val since=SystemClock.elapsedRealtime()-turnedAt
                if(c!=null && (still || counting || (turnedAt!=openedAt && orbit.settled && since in PAUSE..PICTURE_FOR)))field.show(c.shape,if(c.shape==GalaxyShape.TEXT)c.text else "",c.level)
                else field.show(GalaxyShape.GHOST)
            }
        }
    }

    // ── movement: one clock for the cards and the light ──────────────────────
    private val tick=object:Choreographer.FrameCallback {
        override fun doFrame(nanos:Long) {
            Choreographer.getInstance().postFrameCallback(this)
            val steps=pace.steps(nanos)
            if(still){if(!orbit.settled){orbit.jump();place();light()}}
            else if(!orbit.settled){if(!turning){turning=true;showDoor();light()};orbit.step(steps);turnedAt=SystemClock.elapsedRealtime();place()}else turning=false
            field.ring(orbit.angle,orbit.speed)
            // Always smooth; on a very fast screen, every second frame is plenty while nobody is using it.
            val busy=voice!="idle" || !orbit.settled || dragging || SystemClock.elapsedRealtime()-touchedAt<BUSY_FOR
            field.measuring(busy)
            if(busy || !quick || ++frame%2==0)field.requestRender()
        }
    }

    // ── what taps do ─────────────────────────────────────────────────────────
    private fun tap(i:Int) {
        touchedAt=SystemClock.elapsedRealtime()
        val c=cards.getOrNull(i) ?: return
        val front=i==orbit.front(cards.size);val mine=c.id=="favourites"
        val at=orbit.place(i,cards.size,layout);field.look(at.x,at.y,visit=mine && front)
        if(!front){orbit.bring(i,cards.size);turnedAt=touchedAt;return}
        when(c.id) {
            "favourites"->GalaxyFavourites.show(activity){update()}
            "health"->GalaxyHealth.show(activity);"weather"->GalaxyWeather.show(activity);"news"->GalaxyNews.show(activity)
            else->host.open(c.id)
        }
    }

    /** Whether the favourites are on or off, looked up twice a minute while this can be seen. */
    private fun checkFavourites(now:Long) {
        if(favouritesAt!=0L && now-favouritesAt<30_000)return
        favouritesAt=now
        activity.lifecycleScope.launch {if(GalaxyFavourites.load(activity))update()}
    }

    // ── the screen ───────────────────────────────────────────────────────────
    override fun onSizeChanged(w:Int,h:Int,oldW:Int,oldH:Int) {
        super.onSizeChanged(w,h,oldW,oldH)
        if(w<=0 || h<=0)return
        layout=GalaxyLayout(w.toFloat(),h.toFloat())
        centred=null
        post {furnish();nameDoor();ready=true;rebuild();second()}
    }

    private fun words(px:Float,color:Int,bold:Boolean=false)=TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX,px);setTextColor(color);typeface=if(bold)Ui.MEDIUM else Ui.REGULAR;includeFontPadding=false
    }
    private fun put(v:View,w:Int,h:Int,gravity:Int,x:Float,y:Float) {
        fixed+=v
        addView(v,LayoutParams(w,h,gravity).apply {leftMargin=x.toInt();rightMargin=x.toInt();topMargin=y.toInt();bottomMargin=y.toInt()})
        v.z=500f
    }

    private fun furnish() {
        fixed.forEach {removeView(it)};fixed.clear()
        val s=layout.s;val wide=layout.wide;val edge=(if(wide)56 else 26)*s
        clock=words((if(wide)76 else 44)*s,Color.WHITE,true)
        date=words((if(wide)21 else 15)*s,SOFT).apply {gravity=Gravity.END;setLineSpacing(0f,1.2f)}
        said=words((if(wide)24 else 17)*s,Color.WHITE).apply {gravity=Gravity.CENTER;maxLines=2;ellipsize=TextUtils.TruncateAt.END;accessibilityLiveRegion=ACCESSIBILITY_LIVE_REGION_POLITE}
        put(clock,-2,-2,Gravity.TOP or Gravity.START,edge,(if(wide)44 else 36)*s)
        put(date,-2,-2,Gravity.TOP or Gravity.END,edge,(if(wide)48 else 38)*s)
        put(said,((if(wide)640 else 330)*s).toInt(),-2,Gravity.TOP or Gravity.CENTER_HORIZONTAL,0f,(if(wide)40 else 98)*s)
        val bar=GalaxyStrip.build(context,s,wide,keys) {touchedAt=SystemClock.elapsedRealtime();if(it=="talk")host.talk() else host.open(it)}
        if(wide)put(bar,-2,-2,Gravity.BOTTOM or Gravity.END,32*s,40*s) else put(bar,-2,-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,0f,28*s)
    }

    /** Says which camera the corner is showing. */
    private fun nameDoor() {
        if(live==null)return
        val s=layout.s;centred=null
        liveName=words(14*s,Color.WHITE,true).apply {
            text="Front door";background=Ui.round(SKY,13*s);setPadding((11*s).toInt(),(6*s).toInt(),(11*s).toInt(),(6*s).toInt());z=261f;visibility=GONE
            importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
        }.also {fixed+=it;addView(it,LayoutParams(-2,-2))}
    }

    private fun rebuild() {
        views.forEach {removeView(it.box)};views.clear()
        val k=layout.text;val pad=(20*k).toInt()
        cards.forEachIndexed {i,c->
            val tint=c.color and 0xFFFFFF
            val title=words(16*k,Color.WHITE,true).apply {maxLines=1;ellipsize=TextUtils.TruncateAt.END}
            val value=words(38*k,Color.WHITE,true).apply {maxLines=1;ellipsize=TextUtils.TruncateAt.END;letterSpacing=-.03f}
            val icon=ImageView(context).apply {setImageResource(c.icon);imageTintList=ColorStateList.valueOf(c.color)}
            val box=LinearLayout(context).apply {
                orientation=LinearLayout.VERTICAL;setPadding(pad,pad,pad,pad)
                background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(over(tint,.42f),over(tint,.12f),over(tint,.08f))).apply {
                    cornerRadius=30*k;setStroke((1.5f*k).toInt().coerceAtLeast(1),tint or 0xBF000000.toInt())}
                addView(icon,LinearLayout.LayoutParams((38*k).toInt(),(38*k).toInt()))
                addView(View(context),LinearLayout.LayoutParams(0,0,1f))
                addView(title,LinearLayout.LayoutParams(-1,-2));addView(value,LinearLayout.LayoutParams(-1,-2).apply {topMargin=(5*k).toInt()})
                isFocusable=true;outlineProvider=null;setOnClickListener {tap(i)};setOnLongClickListener {touchedAt=SystemClock.elapsedRealtime();arrange();true}
            }
            views+=Tile(box,title,value,icon)
            addView(box,LayoutParams(layout.cardW.toInt(),layout.cardH.toInt()))
        }
        place()
    }

    /** The card colour laid over the dark glass, as one solid colour. */
    private fun over(rgb:Int,a:Float):Int {
        fun mix(c:Int,b:Int)=(c*a+b*(1-a)).toInt()
        return Color.rgb(mix(rgb shr 16 and 255,11),mix(rgb shr 8 and 255,10),mix(rgb and 255,28))
    }

    private fun place() {
        views.forEachIndexed {i,v->
            val p=orbit.place(i,cards.size,layout)
            v.box.apply {
                translationX=p.x-layout.cardW/2;translationY=p.y-layout.cardH/2
                scaleX=p.scale;scaleY=p.scale;alpha=p.alpha;rotationY=p.turn;cameraDistance=12000*resources.displayMetrics.density/2
                z=(p.depth+1)*100;visibility=if(p.alpha<=.01f)View.INVISIBLE else View.VISIBLE
            }
        }
    }

    override fun onInterceptTouchEvent(e:MotionEvent):Boolean {
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN->{downX=e.x;downY=e.y;from=orbit.target;touchedAt=SystemClock.elapsedRealtime()}
            MotionEvent.ACTION_MOVE->if(!dragging && abs(e.x-downX)>slop)dragging=true
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->dragging=false
        }
        return dragging
    }

    private fun letGo(){holding=false;pull?.recycle();pull=null}

    /** A tap tickles him; a drag picks him up, and letting go mid-swing throws him. */
    private fun hold(e:MotionEvent):Boolean {
        touchedAt=SystemClock.elapsedRealtime();pull?.addMovement(e)
        when(e.actionMasked) {
            MotionEvent.ACTION_MOVE->if(moved)field.drag(e.x,e.y) else if(abs(e.x-downX)>slop || abs(e.y-downY)>slop){moved=true;field.grab(e.x,e.y)}
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{
                if(moved){pull?.computeCurrentVelocity(1000);field.drop(pull?.xVelocity ?: 0f,pull?.yVelocity ?: 0f)} else if(e.actionMasked==MotionEvent.ACTION_UP)field.poke()
                letGo()
            }
        }
        return true
    }

    @SuppressLint("ClickableViewAccessibility")      // the cards themselves are ordinary buttons
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(e.actionMasked==MotionEvent.ACTION_DOWN && field.touches(e.x,e.y)) {
            holding=true;moved=false;pull=VelocityTracker.obtain().apply {addMovement(e)};field.look(e.x,e.y);return true
        }
        if(holding)return hold(e)
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN->return true
            MotionEvent.ACTION_MOVE->{
                if(abs(e.x-downX)>slop)dragging=true
                if(dragging){touchedAt=SystemClock.elapsedRealtime();turnedAt=touchedAt;orbit.drag(from,(e.x-downX)/min(190*layout.s,layout.rx*.85f))}
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{dragging=false;orbit.release();turnedAt=SystemClock.elapsedRealtime()}
        }
        return true
    }

    companion object {
        private fun sp(c:android.content.Context)=c.getSharedPreferences("ghost_galaxy",android.content.Context.MODE_PRIVATE)
        /** The front door camera, small and live in the corner of the home screen. */
        fun doorOn(c:android.content.Context)=sp(c).getBoolean("door_corner",true)
        fun setDoor(c:android.content.Context,on:Boolean)=sp(c).edit().putBoolean("door_corner",on).apply()
        /** The last speed measured on this device, for the settings page. */
        @Volatile var framesASecond=0;private set
        private const val TURN_EVERY=20_000L
        private const val AWAY=5*60_000L
        /** A card's picture appears once the ring has stopped, and stays this long. */
        private const val PAUSE=250L
        private const val PICTURE_FOR=6_500L
        private const val BUSY_FOR=20_000L
        private val SOFT=Color.rgb(213,214,236)
        val SKY=Color.rgb(4,5,15)
    }
}
