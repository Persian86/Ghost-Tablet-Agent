package com.adam.ghosttablet

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

/**
 * The door-first home screen, for a tablet by the bed or the front door. The front door is live and the biggest thing
 * here; Ghost stands beside it in a small window of his own, so the tablet has far less to draw than on the Galaxy
 * screen. When the bell rings the door fills the screen and he stops. At night there are two cameras and nothing else.
 */
@SuppressLint("ViewConstructor")
internal class DoorHome(private val activity:AppCompatActivity,private val host:Host):FrameLayout(activity),HubHome {
    interface Host {
        fun door():HubLiveCameras
        /** The second camera at night. */
        fun second():HubLiveCameras
        /** A page, by the names the Galaxy cards use; "more" is the panel with everything else. */
        fun open(id:String)
        fun talk()
        fun hat():String
        /** The door opened or closed: the night screen and the music may need to change. */
        fun changed()
        fun failed()
    }
    override val view get()=this
    private val field=GalaxyField(activity,GalaxyMotion.speed(activity),GalaxySpot(640f,405f,2.75f,195f,430f,1.62f),{host.failed()}) {}
    private val door=host.door();private val second=host.second()
    private val doorWatch=DoorWatch();private val secondWatch=DoorWatch()

    private var s=1f;private var wide=true;private var ready=false
    private var dash:JSONObject?=null;private var alarm:JSONObject?=null;private var count:Int?=null
    private var voice="idle";private var saidUntil=0L;private var busyUntil=0L
    private var music=MusicLive.state;private var pausedAt=0L
    /** The door fills the screen. */
    var full=false;private set
    private var rang=false;private var closeAt=0L
    /** Only the cameras. */
    var night=false;private set
    /** At night, the camera that was tapped: 0 = the door, 1 = the second one. */
    private var big=-1
    private var askedAt=0L

    private lateinit var clock:TextView;private lateinit var date:TextView;private lateinit var said:TextView
    private lateinit var doorName:TextView;private lateinit var speak:TextView;private lateinit var ghostTap:View
    private lateinit var title:TextView;private lateinit var note:TextView;private lateinit var hold:TextView
    private lateinit var bar:LinearLayout;private lateinit var haze:View;private lateinit var widget:FrameLayout
    private lateinit var song:TextView;private lateinit var band:TextView;private lateinit var art:ImageView;private lateinit var pause:ImageView;private lateinit var played:View
    private var cards=listOf<Pair<TextView,TextView>>();private var home=listOf<View>();private val made=ArrayList<View>()

    init {
        setBackgroundColor(GalaxyHome.SKY)
        addView(field,LayoutParams(0,0))
        for(v in listOf(door,second)) {v.clipToOutline=true;v.outlineProvider=ViewOutlineProvider.BACKGROUND;addView(v,LayoutParams(0,0))}
        second.visibility=GONE
        door.onTapPicture={if(night)grow(0) else if(!full)openDoor(false) else closeAt=SystemClock.elapsedRealtime()+DoorRules.OPEN_FOR}
        second.onTapPicture={if(night)grow(1)}
        // Beside the pictures at night there's only black: a touch there wakes the hub.
        setOnClickListener {if(night)host.open("wake")}
    }

    // ── on and off ───────────────────────────────────────────────────────────
    private var seen=false;private var running=false;private var showing=false;private var lastDrawn=0L
    override var covered=false
        set(value){field=value;power()}
    override val drawn:Int? get()=if(running && ready)this.field.drawn else null
    override fun onVisibilityAggregated(isVisible:Boolean) {super.onVisibilityAggregated(isVisible);seen=isVisible;power()}
    override fun onAttachedToWindow() {super.onAttachedToWindow();MusicLive.watch(context,musicWatch)}
    override fun onDetachedFromWindow() {seen=false;power();MusicLive.unwatch(musicWatch);stopTalking();quietMusic(false);super.onDetachedFromWindow()}
    private fun power() {
        val shown=seen && !covered
        if(shown!=showing) {showing=shown;removeCallbacks(beat);if(shown)beat.run()}
        val on=shown && !full && !night
        this.field.visibility=if(full || night)GONE else VISIBLE
        if(on==running)return
        running=on
        if(on) {
            this.field.motion(GalaxyMotion.speed(activity));this.field.onResume();lastDrawn=0L
            Choreographer.getInstance().postFrameCallback(tick)
        }else {Choreographer.getInstance().removeFrameCallback(tick);this.field.onPause()}
    }
    override fun again() {if(running){running=false;Choreographer.getInstance().removeFrameCallback(tick);this.field.onPause();power()}}
    private val tick=object:Choreographer.FrameCallback {override fun doFrame(nanos:Long) {
        if(!running)return
        Choreographer.getInstance().postFrameCallback(this)
        val busy=voice!="idle" || SystemClock.elapsedRealtime()<busyUntil
        if(DoorRules.due(nanos-lastDrawn,DoorRules.frames(busy))){lastDrawn=nanos;this@DoorHome.field.requestRender()}
    }}
    private val beat=object:Runnable {override fun run(){removeCallbacks(this);if(!showing)return;second();postDelayed(this,1000)}}

    // ── what's happening ─────────────────────────────────────────────────────
    override fun voice(state:String) {
        if(state==voice)return
        voice=state
        if(state!="idle"){GalaxyPanel.closeAll();if(full && !rang)closeDoor()}
        if(state!="speaking")field.loud(0f)
        render()
    }
    override fun loud(level:Float)=field.loud(level)
    override fun say(text:String) {
        if(text.isBlank() || !ready)return
        said.text=text.trim();saidUntil=SystemClock.elapsedRealtime()+15_000;render()
    }
    override fun data(d:JSONObject){dash=d;update()}
    override fun cameras(count:Int?){this.count=count;update()}
    /** The house alarm and who's home, as the Security page gets them. */
    fun alarm(a:JSONObject?){if(a!=null){alarm=a;update()}}
    override fun focus(id:String){}
    override fun arrange()=host.open("settings")
    private val musicWatch:(MusicState)->Unit={
        if(music.playing && !it.playing)pausedAt=SystemClock.elapsedRealtime()
        music=it;if(ready)render()
    }
    /** The widget stays a minute after a pause, so the song can be carried on. */
    private val musicOn get()=music.showBar && (music.playing || (pausedAt>0 && SystemClock.elapsedRealtime()-pausedAt<60_000))

    private fun second() {
        if(!ready)return
        val now=Date();val t=SystemClock.elapsedRealtime()
        clock.text=SimpleDateFormat("h:mm",Locale.getDefault()).format(now)
        date.text=SimpleDateFormat("EEEE\nd MMM",Locale.getDefault()).format(now)
        if(saidUntil in 1 until t){saidUntil=0;said.text=""}
        if(full && !talking && t>closeAt)closeDoor()
        if(t-askedAt>DoorWatch.EVERY){askedAt=t;ask(door,doorWatch);if(night)ask(second,secondWatch)}
        render()
    }
    private fun ask(v:HubLiveCameras,w:DoorWatch)=v.ask {answer->
        if(w.heard(answer,SystemClock.elapsedRealtime())){android.util.Log.w("DoorHome","The picture stopped, opening it again");w.fresh();v.fresh()}
        if(ready)render()
    }

    // ── the door ─────────────────────────────────────────────────────────────
    /** The door over the whole screen: [ringing] when the bell was pressed, otherwise because someone asked. */
    fun openDoor(ringing:Boolean) {
        rang=ringing;closeAt=SystemClock.elapsedRealtime()+if(ringing)DoorRules.RING_FOR else DoorRules.OPEN_FOR
        if(ready){title.text=if(ringing)"Someone’s at the front door" else "Front door";note.text=HEARD}
        if(full)return
        full=true;big=-1
        GalaxyPanel.closeNow();quietMusic(true)
        power();arrangeAll();host.changed()
    }
    private fun closeDoor() {
        if(!full)return
        full=false;rang=false;stopTalking();quietMusic(false)
        power();arrangeAll();host.changed()
    }
    /** What Ghost says about the visitor goes under the picture instead of over it. */
    fun announce(text:String):Boolean {if(!full || !rang)return false;note.text=text.removePrefix("📷 ");return true}
    /** Back, or Home, was pressed. True when there was something to close. */
    fun back():Boolean {if(full){closeDoor();return true};if(night && big>=0){grow(big);return true};return false}
    fun night(on:Boolean) {
        if(on==night)return
        night=on;big=-1;secondWatch.fresh()
        power();arrangeAll()
    }
    private fun grow(which:Int){big=if(big==which)-1 else which;arrangeAll()}

    private val focusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build()
    }
    private var quieted=false
    /** Whatever is playing on this tablet turns itself down while the door is open. */
    private fun quietMusic(on:Boolean) {
        if(on==quieted)return
        quieted=on
        val am=context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        try {if(on)am.requestAudioFocus(focusRequest) else am.abandonAudioFocusRequest(focusRequest)}catch(_:Exception){}
    }

    private var recording:Job?=null
    @Volatile private var held=false
    private val talking get()=held || recording?.isActive==true
    private fun stopTalking(){held=false;recording?.cancel();recording=null;listenAgain()}
    /** "Hey Ghost" stays off the microphone from the press until the recording is done, whatever else happens meanwhile. */
    private var micTaken=false
    private fun takeMic(){micTaken=true;VoiceIdSettings.enrolling=true;GhostService.instance?.pauseForVoiceEnrol()}
    private fun listenAgain(){if(micTaken){micTaken=false;VoiceIdSettings.enrolling=false;GhostService.syncWake(activity)}}
    private fun begin() {
        if(activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){note.text="Ghost needs the microphone. Allow it in Settings, Voice.";return}
        if(recording?.isActive==true)return
        held=true;note.text="Speak now. Let go when you’re done."
        takeMic()
        recording=activity.lifecycleScope.launch {
            val pcm=try {withContext(Dispatchers.IO) {GalaxyDoor.record {held}}}catch(e:CancellationException){throw e}catch(_:Exception){null}
            held=false;listenAgain()
            closeAt=SystemClock.elapsedRealtime()+DoorRules.RING_FOR
            when {
                pcm==null->note.text="The microphone didn’t start. Try again."
                pcm.size<GalaxyDoor.RATE->note.text="That was very short. Hold the button while you speak."
                else->send("Said at the door.") {it.doorTalk(GalaxyDoor.wav(pcm))}
            }
        }
    }
    private suspend fun send(done:String,what:(ServerApi)->JSONObject) {
        note.text="Sending…"
        note.text=try {withContext(Dispatchers.IO) {what(ServerApi(activity))};done}catch(e:CancellationException){throw e}
            catch(e:Exception){e.message?.replace(Regex("^Ghost Server error \\d+: "),"")?.ifBlank {null} ?: "That didn’t get through. Try again."}
        closeAt=SystemClock.elapsedRealtime()+DoorRules.RING_FOR
    }

    // ── the screen, on a 1280 by 800 grid (800 by 1280 when it stands up) ────
    override fun onSizeChanged(w:Int,h:Int,oldW:Int,oldH:Int) {
        super.onSizeChanged(w,h,oldW,oldH)
        if(w<=0 || h<=0)return
        wide=w>=h;s=if(wide)min(w/1280f,h/800f) else min(w/800f,h/1280f)
        post {furnish();ready=true;arrangeAll();second()}
    }
    private fun words(px:Float,color:Int,bold:Boolean=false)=TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX,px*s);setTextColor(color);typeface=if(bold)Ui.MEDIUM else Ui.REGULAR;includeFontPadding=false
    }
    private fun box(x:Float,y:Float,w:Float,h:Float):LayoutParams {
        val gx=(width-(if(wide)1280 else 800)*s)/2;val gy=(height-(if(wide)800 else 1280)*s)/2
        return LayoutParams(if(w<0)w.toInt() else (w*s).toInt(),if(h<0)h.toInt() else (h*s).toInt()).apply {leftMargin=(gx+x*s).toInt();topMargin=(gy+y*s).toInt()}
    }
    private fun <V:View> put(v:V,x:Float,y:Float,w:Float,h:Float):V {made+=v;addView(v,box(x,y,w,h));return v}
    private fun over(c:Int,a:Float):Int {
        fun mix(up:Int,down:Int)=(up*a+down*(1-a)).toInt()
        return Color.rgb(mix(Color.red(c),4),mix(Color.green(c),5),mix(Color.blue(c),15))
    }

    private fun furnish() {
        made.forEach {removeView(it)};made.clear()
        clock=put(words(if(wide)78f else 92f,Color.WHITE,true).apply {letterSpacing=-.02f},if(wide)940f else 28f,if(wide)26f else 36f,-2f,-2f)
        date=put(words(21f,SOFT).apply {gravity=Gravity.END;setLineSpacing(0f,1.2f)},if(wide)1090f else 560f,if(wide)34f else 48f,if(wide)162f else 212f,-2f)
        said=put(words(21f,Color.WHITE).apply {
            gravity=Gravity.CENTER_HORIZONTAL;maxLines=3;ellipsize=TextUtils.TruncateAt.END;setLineSpacing(0f,1.15f);accessibilityLiveRegion=ACCESSIBILITY_LIVE_REGION_POLITE
        },if(wide)936f else 28f,if(wide)452f else 735f,if(wide)316f else 372f,82f)
        haze=put(Haze(context),if(wide)924f else 420f,if(wide)112f else 612f,if(wide)344f else 352f,if(wide)306f else 328f)
        ghostTap=put(View(context).apply {isFocusable=true;contentDescription="Ghost. Tap to talk to him";setOnClickListener {busy();host.talk()}},if(wide)940f else 440f,if(wide)130f else 630f,312f,if(wide)280f else 300f)
        val row=LinearLayout(context).apply {orientation=LinearLayout.VERTICAL}
        val kinds=listOf(Card("cameras","Cameras",R.drawable.ic_camera,0xFF8E9BFF),Card("rooms","Room controls",R.drawable.ic_bulb,0xFFFFD46B),Card("people","Family",R.drawable.ic_pin,0xFF4FE6A4),
            Card("security","Security",R.drawable.ic_lock,0xFF4FE6A4),Card("weather","Weather",R.drawable.ic_wx_partly,0xFF58CCFF),Card("pages","Everything else",R.drawable.ic_layers,0xFFB79BFF))
        val views=ArrayList<Pair<TextView,TextView>>()
        for(some in kinds.chunked(if(wide)6 else 3))row.addView(LinearLayout(context).apply {
            some.forEachIndexed {i,c->
                val top=words(19f,SOFT).apply {maxLines=1;ellipsize=TextUtils.TruncateAt.END};val value=words(27f,Color.WHITE,true).apply {maxLines=1;ellipsize=TextUtils.TruncateAt.END}
                views+=top to value;top.text=c.title
                addView(LinearLayout(context).apply {
                    orientation=LinearLayout.VERTICAL;setPadding((18*s).toInt(),(20*s).toInt(),(12*s).toInt(),(18*s).toInt());isFocusable=true;setOnClickListener {tap(c.id)}
                    background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(over(c.tint,.38f),over(c.tint,.11f),over(c.tint,.11f))).apply {cornerRadius=24*s;setStroke((1.5f*s).toInt().coerceAtLeast(1),(c.tint and 0xFFFFFF) or 0xB8000000.toInt())}
                    addView(ImageView(context).apply {setImageResource(c.icon);imageTintList=ColorStateList.valueOf(c.tint)},LinearLayout.LayoutParams((42*s).toInt(),(42*s).toInt()))
                    addView(View(context),LinearLayout.LayoutParams(0,0,1f))
                    addView(top);addView(value,LinearLayout.LayoutParams(-1,-2).apply {topMargin=(4*s).toInt()})
                },LinearLayout.LayoutParams(0,-1,1f).apply {if(i>0)leftMargin=(16*s).toInt()})
            }
        },LinearLayout.LayoutParams(-1,0,1f).apply {if(row.childCount>0)topMargin=(16*s).toInt()})
        cards=views
        put(row,28f,if(wide)551f else 956f,if(wide)1224f else 744f,if(wide)221f else 296f)
        furnishMusic()
        doorName=put(words(20f,Color.WHITE,true).apply {
            gravity=Gravity.CENTER_VERTICAL;background=Ui.round(0xCC04050F.toInt(),22*s);setPadding((17*s).toInt(),(9*s).toInt(),(17*s).toInt(),(9*s).toInt());importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
        },0f,0f,-2f,-2f)
        speak=put(words(21f,Color.rgb(11,13,28),true).apply {
            text="Speak";gravity=Gravity.CENTER;background=Ui.round(Color.rgb(238,240,255),30*s);isFocusable=true;contentDescription="Speak at the front door";setOnClickListener {openDoor(false)}
        },0f,0f,150f,60f)
        home=listOf(clock,date,said,haze,ghostTap,row,widget)
        furnishDoor()
    }
    private class Card(val id:String,val title:String,val icon:Int,tint:Long) {val tint=tint.toInt()}

    /** His window fades into the screen instead of ending in a straight edge. */
    private class Haze(c:Context):View(c) {
        private val top=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,FADE);private val bottom=GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,FADE)
        private val left=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,FADE);private val right=GradientDrawable(GradientDrawable.Orientation.RIGHT_LEFT,FADE)
        init {importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
        override fun onSizeChanged(w:Int,h:Int,oldW:Int,oldH:Int) {
            val x=w/6;val y=h/8
            top.setBounds(0,0,w,y);bottom.setBounds(0,h-y,w,h);left.setBounds(0,0,x,h);right.setBounds(w-x,0,w,h)
        }
        override fun onDraw(canvas:android.graphics.Canvas){top.draw(canvas);bottom.draw(canvas);left.draw(canvas);right.draw(canvas)}
        private companion object {val FADE=intArrayOf(GalaxyHome.SKY,GalaxyHome.SKY and 0xFFFFFF)}
    }

    private fun furnishMusic() {
        song=words(20f,Color.WHITE,true).apply {maxLines=1;ellipsize=TextUtils.TruncateAt.END};band=words(16f,Color.rgb(185,216,200)).apply {maxLines=1;ellipsize=TextUtils.TruncateAt.END}
        art=ImageView(context).apply {scaleType=ImageView.ScaleType.CENTER_CROP;background=Ui.round(Color.rgb(30,70,52),12*s);clipToOutline=true;outlineProvider=ViewOutlineProvider.BACKGROUND}
        fun key(icon:Int,label:String,tap:()->Unit)=ImageView(context).apply {
            setImageResource(icon);imageTintList=ColorStateList.valueOf(Color.WHITE);contentDescription=label;isFocusable=true;val p=(12*s).toInt();setPadding(p,p,p,p);setOnClickListener {busy();tap()}
        }
        pause=key(R.drawable.ic_pause,"Pause") {MusicLive.control(context,JSONObject().put("action",if(music.playing)"pause" else "resume"))}
        val line=LinearLayout(context).apply {
            gravity=Gravity.CENTER_VERTICAL;setPadding((12*s).toInt(),0,(6*s).toInt(),(8*s).toInt())
            addView(art,LinearLayout.LayoutParams((58*s).toInt(),(58*s).toInt()))
            addView(LinearLayout(context).apply {orientation=LinearLayout.VERTICAL;addView(song);addView(band,LinearLayout.LayoutParams(-1,-2).apply {topMargin=(4*s).toInt()})},LinearLayout.LayoutParams(0,-2,1f).apply {leftMargin=(12*s).toInt()})
            addView(pause,LinearLayout.LayoutParams((52*s).toInt(),(58*s).toInt()))
            addView(key(R.drawable.ic_next,"Next song") {MusicLive.control(context,JSONObject().put("action","next"))},LinearLayout.LayoutParams((52*s).toInt(),(58*s).toInt()))
        }
        played=View(context).apply {background=Ui.round(Color.rgb(30,215,96),3*s);pivotX=0f}
        widget=put(FrameLayout(context).apply {
            background=Ui.round(Color.rgb(16,42,32),26*s,0x991ED760.toInt(),(1.5f*s).toInt().coerceAtLeast(1));isFocusable=true;setOnClickListener {host.open("spotify")}
            addView(line,LayoutParams(-1,-1))
            addView(View(context).apply {background=Ui.round(0x26FFFFFF,3*s)},LayoutParams(-1,(5*s).toInt(),Gravity.BOTTOM).apply {setMargins((20*s).toInt(),0,(20*s).toInt(),(10*s).toInt())})
            addView(played,LayoutParams(-1,(5*s).toInt(),Gravity.BOTTOM).apply {setMargins((20*s).toInt(),0,(20*s).toInt(),(10*s).toInt())})
        },if(wide)936f else 28f,if(wide)421f else 725f,if(wide)316f else 372f,102f)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun furnishDoor() {
        title=words(if(wide)44f else 38f,Color.WHITE,true).apply {text=if(rang)"Someone’s at the front door" else "Front door"}
        note=words(21f,SOFT).apply {text=HEARD;accessibilityLiveRegion=ACCESSIBILITY_LIVE_REGION_POLITE}
        hold=words(28f,Color.rgb(28,3,8),true).apply {
            text="Hold to speak";gravity=Gravity.CENTER;isFocusable=true;background=Ui.round(Color.rgb(255,107,129),52*s);contentDescription="Hold to speak at the front door"
            setOnTouchListener {v,e->
                when(e.actionMasked) {
                    MotionEvent.ACTION_DOWN->{v.parent.requestDisallowInterceptTouchEvent(true);v.scaleX=.97f;v.scaleY=.97f;begin()}
                    MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{v.scaleX=1f;v.scaleY=1f;held=false}
                };true
            }
            // With a screen reader there's no holding: one tap starts, the next one ends.
            setOnClickListener {if(held)held=false else begin()}
        }
        fun pill(text:String,plain:Boolean=false,tap:()->Unit)=words(20f,Color.WHITE).apply {
            this.text=text;gravity=Gravity.CENTER;maxLines=2;setPadding((14*s).toInt(),(6*s).toInt(),(14*s).toInt(),(6*s).toInt());isFocusable=true;setOnClickListener {tap()}
            background=Ui.round(if(plain)0x00000000 else Color.rgb(27,30,54),24*s,0x4DFFFFFF,(1.5f*s).toInt().coerceAtLeast(1))
        }
        val lines=LinearLayout(context)
        GalaxyDoor.LINES.forEachIndexed {i,l->lines.addView(pill(l) {activity.lifecycleScope.launch {send("Ghost said it at the door.") {it.doorSay(text=l)}}},LinearLayout.LayoutParams(0,-1,1.7f).apply {if(i>0)leftMargin=(14*s).toInt()})}
        lines.addView(pill("Close",true) {closeDoor()},LinearLayout.LayoutParams(0,-1,1f).apply {leftMargin=(14*s).toInt()})
        bar=put(LinearLayout(context).apply {
            orientation=LinearLayout.VERTICAL;gravity=Gravity.BOTTOM;isClickable=false
            background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(0x0004050F,0xE004050F.toInt(),0xFF04050F.toInt()))
            setPadding((36*s).toInt(),(110*s).toInt(),(36*s).toInt(),(28*s).toInt())
            addView(LinearLayout(context).apply {
                gravity=Gravity.CENTER_VERTICAL
                addView(LinearLayout(context).apply {orientation=LinearLayout.VERTICAL;addView(title);addView(note,LinearLayout.LayoutParams(-1,-2).apply {topMargin=(10*s).toInt()})},LinearLayout.LayoutParams(0,-2,1f))
                addView(hold,LinearLayout.LayoutParams((280*s).toInt(),(104*s).toInt()).apply {leftMargin=(20*s).toInt()})
            },LinearLayout.LayoutParams(-1,-2))
            addView(lines,LinearLayout.LayoutParams(-1,((if(wide)72 else 96)*s).toInt()).apply {topMargin=(18*s).toInt()})
        },0f,0f,-1f,-2f)
        bar.layoutParams=LayoutParams(-1,-2,Gravity.BOTTOM)
    }

    /** Where everything goes for what's going on. The cameras are moved, never opened again. */
    private fun arrangeAll() {
        if(!ready)return
        val whole=LayoutParams(-1,-1);val still=LayoutParams(1,1)
        home.forEach {it.visibility=if(full || night)GONE else VISIBLE}
        bar.visibility=if(full)VISIBLE else GONE
        this.field.layoutParams=if(wide)box(924f,112f,344f,306f) else box(420f,612f,352f,328f)
        door.background=Ui.round(Color.BLACK,if(full || big==0)0f else (if(night)18 else 26)*s);second.background=Ui.round(Color.BLACK,if(big==1)0f else 18*s)
        second.visibility=if(night && !full)VISIBLE else GONE
        door.layoutParams=when {
            full || (night && big==0)->whole
            night && big==1->still
            night->if(wide)box(0f,174f,634f,452f) else box(0f,170f,800f,460f)
            else->if(wide)box(28f,28f,880f,495f) else box(28f,180f,744f,419f)
        }
        second.layoutParams=when {big==1->whole;big==0->still;else->if(wide)box(646f,174f,634f,452f) else box(0f,650f,800f,460f)}
        doorName.layoutParams=if(full)LayoutParams(-2,-2).apply {leftMargin=(28*s).toInt();topMargin=(24*s).toInt()} else if(wide)box(46f,46f,-2f,-2f) else box(46f,198f,-2f,-2f)
        speak.layoutParams=if(wide)box(738f,443f,150f,60f) else box(602f,519f,150f,60f)
        val dim=if(night && !full)NIGHT_DIM else 1f
        door.alpha=dim;second.alpha=dim
        setBackgroundColor(if(night && !full)Color.BLACK else GalaxyHome.SKY)
        render()
    }

    override fun update() {
        if(!ready)return
        val w=DoorRules.weather(dash)
        val values=listOf(count?.let {if(it==0)"None" else "$it live"} ?: "Open",DoorRules.rooms(dash),DoorRules.family(alarm),DoorRules.security(alarm),w?.second ?: "Open","All pages")
        cards.forEachIndexed {i,(top,value)->
            if(i==4 && w!=null && top.text.toString()!=w.first)top.text=w.first
            if(value.text.toString()!=values[i])value.text=values[i]
            (value.parent as? View)?.contentDescription="${top.text}, ${values[i]}"
        }
    }

    private fun render() {
        if(!ready)return
        update()
        val (doing,line)=when(voice) {
            "listening","connecting"->"LISTENING" to "Go ahead, I’m listening"
            "thinking","processing"->"THINKING" to "Thinking"
            "speaking"->"SPEAKING" to ""
            else->"IDLE" to "Say “Hey Ghost” or tap him"
        }
        field.state(doing);field.show(GalaxyShape.GHOST);field.around(host.hat(),"",Season.id(),music.playing)
        if(saidUntil==0L && said.text.toString()!=line)said.text=line
        val tune=musicOn && voice=="idle" && saidUntil==0L
        if(!full && !night){widget.visibility=if(tune)VISIBLE else GONE;said.visibility=if(tune)GONE else VISIBLE}
        music.item?.let {item->
            if(song.text.toString()!=item.title){song.text=item.title;band.text=item.subtitle;MusicArt.into(art,item.art)}
            pause.setImageResource(if(music.playing)R.drawable.ic_pause else R.drawable.ic_play);pause.contentDescription=if(music.playing)"Pause" else "Play"
            played.scaleX=if(item.durationMs>0)(music.progressAt(SystemClock.elapsedRealtime()).toFloat()/item.durationMs).coerceIn(0f,1f) else 0f
        }
        val words=if(doorWatch.live)"●  Front door" else "○  Front door, connecting"
        if(doorName.text.toString()!=words)doorName.text=words
        doorName.visibility=if(night && !full)GONE else VISIBLE
        speak.visibility=if(full || night)GONE else VISIBLE
    }

    // ── taps ─────────────────────────────────────────────────────────────────
    private fun busy(){busyUntil=SystemClock.elapsedRealtime()+8_000}
    override fun dispatchTouchEvent(e:MotionEvent):Boolean {
        busy();if(full)closeAt=maxOf(closeAt,SystemClock.elapsedRealtime()+DoorRules.RING_FOR)
        return super.dispatchTouchEvent(e)
    }
    private fun tap(id:String) {when(id) {"weather"->GalaxyWeather.show(activity);"pages"->pages();else->host.open(id)}}

    /** Everything that isn't on a card. */
    fun pages() {
        fun dp(v:Int)=Ui.dp(activity,v)
        val panel=GalaxyPanel(activity)
        val column=LinearLayout(activity).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(24),dp(22),dp(24),dp(22));background=Ui.round(Color.rgb(14,15,34),dp(30).toFloat(),0x33FFFFFF,dp(1))
            addView(Ui.text(activity,"All pages",28f,Ui.TEXT,Ui.MEDIUM),LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(16)})
        }
        fun tile(id:String,name:String,icon:Int)=LinearLayout(activity).apply {
            orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;background=GalaxyGlass.of(dp(22).toFloat());isFocusable=true;contentDescription=name
            addView(Ui.icon(activity,icon,34,Ui.ACCENT_SOFT));addView(Ui.text(activity,name,19f,Ui.TEXT),LinearLayout.LayoutParams(-2,-2).apply {topMargin=dp(10)})
            setOnClickListener {panel.dismiss();host.open(id)}
        }
        for(some in PAGES.chunked(3))column.addView(LinearLayout(activity).apply {
            some.forEachIndexed {i,(id,name,icon)->addView(tile(id,name,icon),LinearLayout.LayoutParams(0,dp(118),1f).apply {if(i>0)leftMargin=dp(12)})}
        },LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(12)})
        panel.open(column,620)
    }

    private companion object {
        val SOFT=Color.rgb(213,214,236)
        const val HEARD="They hear you through the doorbell."
        const val NIGHT_DIM=.62f
        val PAGES=listOf(Triple("spotify","Spotify",R.drawable.ic_music),Triple("timer","Timers",R.drawable.ic_timer),Triple("fires","Fires",R.drawable.ic_alert),
            Triple("ghost","Ghost",R.drawable.ic_ghost_line),Triple("settings","Settings",R.drawable.ic_settings),Triple("more","Tablet controls",R.drawable.ic_layers))
    }
}
