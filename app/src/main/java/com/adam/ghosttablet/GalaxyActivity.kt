package com.adam.ghosttablet

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadata
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/**
 * A trial of the "Galaxy" home screen, opened from Settings. It never replaces the normal home screen: anything it can't
 * show itself (a ringing timer, an alert, a page) goes back there, and so does five minutes without a touch.
 */
class GalaxyActivity:AppCompatActivity() {
    private lateinit var stage:Stage
    private lateinit var field:GalaxyField
    private lateinit var clock:TextView
    private lateinit var date:TextView
    private lateinit var said:TextView
    private lateinit var speed:TextView
    private lateinit var layout:GalaxyLayout
    private val orbit=GalaxyOrbit()
    private val pace=GalaxyPace()
    private var cards=listOf<GalaxyCard>()
    private val views=ArrayList<Tile>()
    private var dash:JSONObject?=null
    private var cameras:Int?=null
    private var still=false
    private var voice="idle"
    private var touchedAt=0L
    private var turnedAt=0L
    private var openedAt=0L
    private var saidUntil=0L
    private var frame=0
    private var polling:Job?=null
    private var switching=false
    private var turning=false
    private var quick=false                                      // a screen that refreshes faster than it needs to

    private class Tile(val box:LinearLayout,val title:TextView,val value:TextView,val icon:ImageView)

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        if(!Prefs.isPaired(this)){finish();return}
        if(HubPrefs.overLock(this) && Build.VERSION.SDK_INT>=27)setShowWhenLocked(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window,false)
        WindowInsetsControllerCompat(window,window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        still=!ValueAnimator.areAnimatorsEnabled()
        dash=HubPrefs.lastDashboard(this)?.let {try {JSONObject(it)}catch(_:Exception){null}}
        field=GalaxyField(this,still,{Toast.makeText(this,"This tablet couldn't draw the Galaxy screen.",Toast.LENGTH_LONG).show();home()}) {fps->
            if(stage.ready)speed.text="Test screen: $fps frames a second, ${GalaxyPace.verdict(fps)}"
        }
        stage=Stage(this)
        setContentView(stage)
    }

    override fun onResume() {
        super.onResume()
        if(!::field.isInitialized)return
        AppState.inForeground=true
        touchedAt=SystemClock.elapsedRealtime();turnedAt=touchedAt;openedAt=touchedAt
        pace.forget();field.onResume()
        quick=(window.decorView.display?.refreshRate ?: 60f)>75
        voice=LiveSession.current?.presentationState ?: "idle"
        Bus.listen(bus)
        if(House.ringing!=null){home();return}
        Choreographer.getInstance().postFrameCallback(tick)
        polling=lifecycleScope.launch {
            launch {while(isActive){refresh();delay(60_000)}}
            while(isActive){second();delay(1000)}
        }
    }

    override fun onPause() {
        super.onPause()
        if(!::field.isInitialized)return
        AppState.inForeground=false
        Bus.unlisten(bus);polling?.cancel();polling=null
        Choreographer.getInstance().removeFrameCallback(tick)
        field.onPause()
    }

    // ── what's shown ─────────────────────────────────────────────────────────
    private suspend fun refresh() {
        val api=ServerApi(this)
        val (d,c)=withContext(Dispatchers.IO) {
            try {House.onTimers(api.timers().optJSONArray("items") ?: org.json.JSONArray())}catch(_:Exception){}
            try {House.onLists(api.lists().optJSONObject("lists") ?: JSONObject())}catch(_:Exception){}
            (try {api.dashboard()}catch(_:Exception){null}) to (try {api.cameraStatus().optJSONArray("cameras")?.length()}catch(_:Exception){null})
        }
        d?.let {dash=it};c?.let {cameras=it}
        update()
    }

    private fun second() {
        if(!stage.ready)return                                   // nothing is on the screen yet
        val now=Date()
        clock.text=SimpleDateFormat("h:mm",Locale.getDefault()).format(now)
        date.text=SimpleDateFormat("EEEE\nd MMMM",Locale.getDefault()).format(now)
        val t=SystemClock.elapsedRealtime()
        if(saidUntil in 1 until t){saidUntil=0;said.text=""}
        if(voice=="idle" && t-touchedAt>LEAVE_AFTER){home();return}
        if(voice=="idle" && !still && !stage.dragging && orbit.settled && cards.size>1 && t-turnedAt>TURN_EVERY && t-touchedAt>TURN_EVERY){orbit.next();turnedAt=t}
        update()
    }

    private fun update() {
        if(!stage.ready)return
        val playing=NowPlayingSource.active(this)?.takeIf {NowPlayingSource.isPlaying(this,it.packageName)}?.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
        val next=GalaxyCards.build(dash,House.timers,House.lists.optJSONArray("shopping"),cameras,playing,Ui::weatherIcon,House::remaining)
        if(next.map {it.id}!=cards.map {it.id}) {
            val front=cards.getOrNull(orbit.front(cards.size))?.id
            cards=next
            orbit.reset(next.indexOfFirst {it.id==front}.coerceAtLeast(0))
            stage.rebuild()
        }else cards=next
        cards.forEachIndexed {i,c->views[i].apply {
            if(title.text.toString()!=c.title)title.text=c.title
            if(value.text.toString()!=c.value)value.text=c.value
            box.contentDescription="${c.title}, ${c.value}"
        }}
        stage.place();light();dress(!playing.isNullOrBlank())
    }

    private fun dress(music:Boolean) {
        val w=dash?.optJSONObject("weather")?.takeIf {it.has("temp")}
        val (hat,feel)=GlassOutfit.choose(GhostStyle.accessory(this,Season.accessory()),Season.id(),w?.optDouble("temp"),w?.optInt("code",-1) ?: -1,w?.optBoolean("is_day",true) ?: true)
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
                if(c!=null && (still || (turnedAt!=openedAt && orbit.settled && since in PAUSE..PICTURE_FOR)))field.show(c.shape,if(c.shape==GalaxyShape.TEXT)c.text else "",c.level)
                else field.show(GalaxyShape.GHOST)
            }
        }
    }

    // ── movement: one clock for the cards and the light ──────────────────────
    private val tick=object:Choreographer.FrameCallback {
        override fun doFrame(nanos:Long) {
            Choreographer.getInstance().postFrameCallback(this)
            val steps=pace.steps(nanos)
            if(still){if(!orbit.settled){orbit.jump();stage.place();light()}}
            else if(!orbit.settled){if(!turning){turning=true;light()};orbit.step(steps);turnedAt=SystemClock.elapsedRealtime();stage.place()}else turning=false
            field.ring(orbit.angle,orbit.speed)
            // Always smooth; on a very fast screen, every second frame is plenty while nobody is using it.
            val busy=voice!="idle" || !orbit.settled || stage.dragging || SystemClock.elapsedRealtime()-touchedAt<BUSY_FOR
            field.measuring(busy)
            if(busy || !quick || ++frame%2==0)field.requestRender()
        }
    }

    // ── what taps do ─────────────────────────────────────────────────────────
    private fun tap(i:Int) {
        touchedAt=SystemClock.elapsedRealtime()
        val c=cards.getOrNull(i) ?: return
        val at=orbit.place(i,cards.size,layout);field.look(at.x,at.y,visit=c.entity!=null && i==orbit.front(cards.size))
        if(i!=orbit.front(cards.size)){orbit.bring(i,cards.size);turnedAt=touchedAt;return}
        c.open?.let {home(it);return}
        val id=c.entity ?: return
        if(switching)return
        switching=true
        lifecycleScope.launch {
            val r=withContext(Dispatchers.IO) {try {ServerApi(this@GalaxyActivity).homeSwitch(id)}catch(e:Exception){JSONObject().put("ok",false).put("error",e.message)}}
            switching=false
            if(r.optBoolean("ok"))refresh() else Toast.makeText(this@GalaxyActivity,r.optString("error","Didn't work"),Toast.LENGTH_SHORT).show()
        }
    }

    private fun talk() {
        touchedAt=SystemClock.elapsedRealtime()
        if(LiveSession.current!=null)GhostService.stopTalking(this)
        else if(ContextCompat.checkSelfPermission(this,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)GhostService.talk(this)
        else home()                                              // the normal screen asks for the microphone
    }

    private fun home(page:HubNavigation.Page?=null) {
        startActivity(Intent(this,HubActivity::class.java).apply {page?.let {putExtra(OPEN_PAGE,it.name)}})
        finish()
    }

    private val bus:(Bus.Event)->Unit={e->when(e) {
        is Bus.Event.Voice->{voice=HubNavigation.stateForSession(e.state,LiveSession.current!=null);touchedAt=SystemClock.elapsedRealtime();light()}
        is Bus.Event.Level->field.loud(e.value)
        is Bus.Event.Heard->say(e.text)
        is Bus.Event.Said->say(e.text)
        is Bus.Event.Announce->say(e.text)
        is Bus.Event.Timers,is Bus.Event.Lists->update()
        is Bus.Event.TimerRing->home()
        is Bus.Event.Alarm->if(GalaxyCards.urgent(e.msg))home(HubNavigation.Page.SECURITY)
        is Bus.Event.Camera->if(e.on)startActivity(Intent(this,MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_CONSOLE,true).putExtra("camera",true).putExtra("front",true))
        else->{}
    }}

    private fun say(text:String) {
        if(text.isBlank() || !stage.ready)return
        said.text=text.trim();saidUntil=SystemClock.elapsedRealtime()+15_000
    }

    // ── the screen ───────────────────────────────────────────────────────────
    @SuppressLint("ViewConstructor")
    private inner class Stage(ctx:Context):FrameLayout(ctx) {
        var ready=false;private set
        var dragging=false;private set
        private var downX=0f;private var downY=0f;private var from=0f
        private val slop=ViewConfiguration.get(ctx).scaledTouchSlop
        private val fixed=ArrayList<View>()
        /** Ghost, while a finger has hold of him. */
        private var holding=false
        private var moved=false
        private var pull:VelocityTracker?=null

        init {
            setBackgroundColor(Color.rgb(4,5,15))
            addView(field,LayoutParams(-1,-1))
        }

        override fun onSizeChanged(w:Int,h:Int,oldW:Int,oldH:Int) {
            super.onSizeChanged(w,h,oldW,oldH)
            if(w<=0 || h<=0)return
            layout=GalaxyLayout(w.toFloat(),h.toFloat())
            post {furnish();ready=true;rebuild();second()}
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
            speed=words((if(wide)15 else 12)*s,SOFT).apply {text="Test screen"}
            put(clock,-2,-2,Gravity.TOP or Gravity.START,edge,(if(wide)44 else 54)*s)
            put(date,-2,-2,Gravity.TOP or Gravity.END,edge,(if(wide)48 else 56)*s)
            put(said,((if(wide)640 else 330)*s).toInt(),-2,Gravity.TOP or Gravity.CENTER_HORIZONTAL,0f,(if(wide)40 else 112)*s)
            put(speed,-2,-2,(if(wide)Gravity.BOTTOM else Gravity.TOP) or Gravity.START,edge,(if(wide)36 else 30)*s)
            val bar=LinearLayout(context).apply {
                orientation=if(wide)LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                background=Ui.round(Color.rgb(18,18,42),40*s,0x33FFFFFF,1);val p=(8*s).toInt();setPadding(p,p,p,p)
            }
            fun key(icon:Int,label:String,back:android.graphics.drawable.Drawable?,tint:Int,go:()->Unit)=bar.addView(ImageView(context).apply {
                setImageResource(icon);imageTintList=ColorStateList.valueOf(tint);background=back;contentDescription=label
                val pad=(17*s).toInt();setPadding(pad,pad,pad,pad);isFocusable=true;setOnClickListener {go()}
            },LinearLayout.LayoutParams((60*s).toInt(),(60*s).toInt()).apply {val gap=(2*s).toInt();setMargins(if(wide)0 else gap,if(wide)gap else 0,if(wide)0 else gap,if(wide)gap else 0)})
            key(R.drawable.ic_house,"Normal home screen",null,Color.WHITE) {home()}
            key(R.drawable.ic_camera,"Cameras",null,Color.WHITE) {home(HubNavigation.Page.CAMERAS)}
            key(R.drawable.ic_mic,"Talk to Ghost",GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(Color.parseColor("#6BE7FF"),Color.parseColor("#8E7BFF"),Color.parseColor("#FF7AC6"))).apply {cornerRadius=30*s},Color.rgb(11,10,28)) {talk()}
            key(R.drawable.ic_cart,"Shopping",null,Color.WHITE) {home(HubNavigation.Page.SHOPPING)}
            key(R.drawable.ic_calendar,"Calendar",null,Color.WHITE) {home(HubNavigation.Page.CALENDAR)}
            if(wide)put(bar,-2,-2,Gravity.BOTTOM or Gravity.END,32*s,40*s) else put(bar,-2,-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,0f,28*s)
        }

        fun rebuild() {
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
                    isFocusable=true;outlineProvider=null;setOnClickListener {tap(i)}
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

        fun place() {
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

        /** A tap tickles him; a drag picks him up, and letting go mid-swing throws him. */
        private fun hold(e:MotionEvent):Boolean {
            touchedAt=SystemClock.elapsedRealtime();pull?.addMovement(e)
            when(e.actionMasked) {
                MotionEvent.ACTION_MOVE->if(moved)field.drag(e.x,e.y) else if(abs(e.x-downX)>slop || abs(e.y-downY)>slop){moved=true;field.grab(e.x,e.y)}
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{
                    if(moved){pull?.computeCurrentVelocity(1000);field.drop(pull?.xVelocity ?: 0f,pull?.yVelocity ?: 0f)} else if(e.actionMasked==MotionEvent.ACTION_UP)field.poke()
                    holding=false;pull?.recycle();pull=null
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
    }

    companion object {
        /** Tells the normal home screen which page to open. */
        const val OPEN_PAGE="open_page"
        private const val LEAVE_AFTER=5*60_000L
        private const val TURN_EVERY=20_000L
        /** A card's picture appears once the ring has stopped, and stays this long. */
        private const val PAUSE=250L
        private const val PICTURE_FOR=6_500L
        private const val BUSY_FOR=20_000L
        private val SOFT=Color.rgb(213,214,236)
    }
}
