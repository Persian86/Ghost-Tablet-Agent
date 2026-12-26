package com.adam.ghosttablet

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Hub screen settings, kept on the tablet. */
object HubPrefs {
    private fun sp(c: Context) = c.getSharedPreferences("ghost_hub", Context.MODE_PRIVATE)
    fun nightMode(c: Context) = sp(c).getBoolean("night", true)
    fun setNightMode(c: Context, v: Boolean) = sp(c).edit().putBoolean("night", v).apply()
    fun nightStart(c: Context) = sp(c).getString("night_start", "22:00") ?: "22:00"
    fun nightEnd(c: Context) = sp(c).getString("night_end", "06:30") ?: "06:30"
    /** "charging" (default), "always" or "never". */
    fun keepAwake(c: Context) = sp(c).getString("awake", "charging") ?: "charging"
    fun setKeepAwake(c: Context, v: String) = sp(c).edit().putString("awake", v).apply()
    fun overLock(c: Context) = sp(c).getBoolean("over_lock", true)
    fun setOverLock(c: Context, v: Boolean) = sp(c).edit().putBoolean("over_lock", v).apply()
    /** Wake the screen when someone walks up (front camera, on the tablet only). */
    fun presence(c: Context) = sp(c).getBoolean("presence", true)
    fun setPresence(c: Context, v: Boolean) = sp(c).edit().putBoolean("presence", v).apply()
    /** Visual ID: ask Ghost Server who it is, and greet them by name. */
    fun recognise(c: Context) = sp(c).getBoolean("recognise", true)
    fun setRecognise(c: Context, v: Boolean) = sp(c).edit().putBoolean("recognise", v).apply()
    fun sayHello(c: Context) = sp(c).getBoolean("say_hello", true)
    fun setSayHello(c: Context, v: Boolean) = sp(c).edit().putBoolean("say_hello", v).apply()
    fun photoFrame(c: Context) = sp(c).getBoolean("photo_frame", true) && !ghostSaver(c)
    fun setPhotoFrame(c: Context, v: Boolean) = sp(c).edit().putBoolean("photo_frame", v).apply {
        if(v) putBoolean("ghost_saver",false)
    }.apply()
    fun ghostSaver(c: Context) = sp(c).getBoolean("ghost_saver", true)
    fun setGhostSaver(c: Context,v: Boolean) = sp(c).edit().putBoolean("ghost_saver",v).apply {
        if(v) putBoolean("photo_frame",false)
    }.apply()
    fun ghostDelay(c: Context) = sp(c).getInt("ghost_delay",2).coerceIn(1,30)
    fun setGhostDelay(c: Context,v: Int) = sp(c).edit().putInt("ghost_delay",v.coerceIn(1,30)).apply()
    /** Home is the Galaxy screen. Off brings the classic Home back. */
    fun galaxy(c: Context) = sp(c).getBoolean("galaxy_home", true)
    fun setGalaxy(c: Context, v: Boolean) = sp(c).edit().putBoolean("galaxy_home", v).apply()
    /** Home is the front door (DoorHome), lighter than the Galaxy screen. Only with Galaxy on. */
    fun doorFirst(c: Context) = galaxy(c) && sp(c).getBoolean("door_first", DOOR_FIRST)
    fun setDoorFirst(c: Context, v: Boolean) = sp(c).edit().putBoolean("door_first", v).apply()
    /** The camera beside the front door at night: its name, or part of it. */
    fun nightCamera(c: Context) = sp(c).getString("night_camera", NIGHT_CAMERA).orEmpty()
    fun setNightCamera(c: Context, v: String) = sp(c).edit().putString("night_camera", v).apply()
    fun cameraNames(c: Context) = sp(c).getString("camera_names", "").orEmpty().split('\n').filter { it.isNotBlank() }
    fun saveCameraNames(c: Context, names: List<String>) { if (names.isNotEmpty() && names != cameraNames(c)) sp(c).edit().putString("camera_names", names.joinToString("\n")).apply() }
    private const val DOOR_FIRST = false
    private const val NIGHT_CAMERA = ""
    /** The last time the hub slowed right down, in words, for the settings page. */
    fun slowNote(c: Context) = sp(c).getString("slow_note", "").orEmpty()
    fun slowNote(c: Context, words: String) { sp(c).edit().putString("slow_note", words.take(600)).apply() }
    fun lastDashboard(c: Context) = sp(c).getString("dash", null)
    fun saveDashboard(c: Context, s: String) = sp(c).edit().putString("dash", s).apply()
}

/**
 * Ghost Hub — the shared tablet's always-on screen.
 *
 *   Home: the Galaxy screen (GalaxyHome), with Ghost, live cards and a card for every page.
 *   With Galaxy off, the classic Home: Ghost | clock and weather | news highlights and the front door, live.
 *   Swipe-down navigation opens Ghost, Cameras, Rooms, Calendar and Settings.
 *   The full companion and gestures live on the Ghost conversation page.
 *
 * Messages from other devices ("dinner's ready!") appear as a big banner. At night it
 * dims to just the clock; a touch wakes it. The screen stays on while charging.
 */
class HubActivity : AppCompatActivity() {

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    private val hubNavigation=HubNavigation()
    private lateinit var hubPages:HubPages
    private var securityPage:HubSecurity?=null
    private fun serverError(e:Throwable?)=(e?.message ?: "Couldn't reach Ghost Server.").substringAfter("error ").replace(Regex("^\\d{3}: "),"")
    private lateinit var homeStatus:TextView
    private lateinit var homeSaid:TextView
    private lateinit var skyBox:FrameLayout
    private lateinit var weatherDetails:LinearLayout
    private lateinit var fireBox:LinearLayout
    private val doorbells=ArrayList<HubLiveCameras>()
    private var doorbellName:String?=null
    private var updateHomeGhostSize:(()->Unit)?=null
    private val pullNavigation by lazy {HubSwipeGesture(dp(64).toFloat(),false)}
    private val pageSwipe by lazy {HubSwipeGesture(dp(72).toFloat(),true)}
    private val edgeDrag by lazy {HubEdgeDrag(dp(16).toFloat(),resources.displayMetrics.density*.9f)}
    private var edgeDirection=0
    private lateinit var main: LinearLayout
    private lateinit var clock: TextView
    private lateinit var date: TextView
    private lateinit var forecast: LinearLayout
    private lateinit var agenda: LinearLayout
    private lateinit var news: LinearLayout
    private lateinit var newsStatus: TextView
    private lateinit var weatherReport: TextView
    private var dashboardRefreshing=false
    private var householdRefreshing=false
    private var householdCheckedAt=0L
    private lateinit var orb: GhostFace
    private lateinit var status: TextView
    private lateinit var lastHeard: TextView
    private lateinit var lastSaid: TextView
    private lateinit var fitFrame:FitFrame
    private var musicBar:FrameLayout?=null
    private lateinit var linkDot: TextView
    private lateinit var banner: TextView
    private lateinit var night: TextView
    private lateinit var greetLbl: TextView
    private lateinit var timerRow: LinearLayout
    private lateinit var notesBox: LinearLayout
    private lateinit var notesBoard: HubNotesBoard
    private lateinit var shoppingBoard: HubShoppingBoard
    private val inkCache = android.util.LruCache<String, android.graphics.Bitmap>(24)
    private lateinit var listBox: LinearLayout
    private lateinit var ringCard: LinearLayout
    private lateinit var ringText: TextView
    private lateinit var photoLayer: FrameLayout
    private lateinit var photoA: ImageView
    private lateinit var photoB: ImageView
    private lateinit var photoClock: TextView
    private var presence: Presence? = null
    private var roomPresent:Boolean?=null
    private var facesOn = false
    private var photoAfterMin = 5
    private var lastActivity = android.os.SystemClock.elapsedRealtime()
    private lateinit var ghostSaver: GhostScreensaver
    private lateinit var hubParticles: SeasonParticles
    private var embeddedFullscreen=false
    private var alarmUrgent=false                // the house alarm is going off, or about to
    private var openingMarquee=false
    private var person: String? = null            // who Visual ID last recognised here
    private var personUntil = 0L
    private var personAgenda = JSONArray()
    private var photoIds = JSONArray()
    private var photoIdsAt = 0L
    private var photoIndex = 0
    private var photoShowingA = true
    private var tts: android.speech.tts.TextToSpeech? = null
    private var wakeListening = false
    private var awakeUntil = 0L
    private var plugged = false

    private val busListener: (Bus.Event) -> Unit = { onBus(it) }
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) GhostService.syncWake(this)
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS))
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val battery = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            applyKeepAwake()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Prefs.isPaired(this)) {
            startActivity(Intent(this, MainActivity::class.java)); finish(); return
        }
        if (HubPrefs.overLock(this) && Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        Season.load(this)
        Season.watch(seasonWatch)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        hubNavigation.galaxy=HubPrefs.galaxy(this);Ui.galaxy=hubNavigation.galaxy;hubNavigation.doorFirst=HubPrefs.doorFirst(this)
        hubNavigation.restore(if(savedInstanceState?.getBoolean("hub_talking")==true && LiveSession.current==null)
            "HOME" else savedInstanceState?.getString("hub_page"))
        build()
        onBackPressedDispatcher.addCallback(this,object:OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if(doorHome?.back()==true)return
                if(hubPages.hideNavigation())return
                if(hubPages.marqueeBack())return
                if(hubPages.youtubeBack())return
                if(hubNavigation.page!=HubNavigation.Page.HOME)hubPages.select(HubNavigation.Page.HOME)
                else android.widget.Toast.makeText(this@HubActivity,"Swipe in from the left or right edge to change page, or swipe down from the top for every page.",android.widget.Toast.LENGTH_SHORT).show()
            }
        })
        HubPrefs.lastDashboard(this)?.let { try { render(JSONObject(it));hubPages.savedHome(true) } catch (_: Exception) { } }
        GhostService.start(this)
        if (!granted(Manifest.permission.RECORD_AUDIO)) micPermission.launch(Manifest.permission.RECORD_AUDIO)
        if(intent?.getBooleanExtra("open_marquee",false)==true)hubPages.openMarqueePage()
        intent?.let(::showAsked)
        if(intent?.getBooleanExtra("open_youtube",false)==true)openYouTube(intent)
        if (intent?.action == Shortcuts.ACTION_TALK && IntentGuard.trusted(this, intent)) ui.postDelayed({ toggleTalk() }, 500)
    }

    // ── the door-first home screen ───────────────────────────────────────────
    private var doorHome:DoorHome?=null
    private var rungAt=0L
    private fun doorFirstHome()=DoorHome(this,object:DoorHome.Host {
        override fun door()=doorbellView {}
        override fun second()=secondView()
        override fun open(id:String)=openGalaxy(id)
        override fun talk()=toggleTalk()
        override fun hat()=GhostStyle.accessory(this@HubActivity,Season.accessory())
        override fun changed()=applyNight()
        override fun failed() {
            HubPrefs.setGalaxy(this@HubActivity,false)
            android.widget.Toast.makeText(this@HubActivity,"This tablet couldn't draw Ghost, so the classic Home is back.",android.widget.Toast.LENGTH_LONG).show()
            recreate()
        }
    }).also {doorHome=it;it.voice(LiveSession.current?.presentationState ?: "idle")}
    /** The bell: the door over whatever is on the screen, once for each press. */
    private fun rung() {
        val home=doorHome ?: return
        val ring=GalaxyMoments.door ?: return
        if(ring.at==rungAt || !DoorRules.bell(ring.kind) || System.currentTimeMillis()-ring.at>DoorRules.FRESH)return
        rungAt=ring.at
        stopPhotos();home.openDoor(true)
        if(hubNavigation.page!=HubNavigation.Page.HOME)hubPages.select(HubNavigation.Page.HOME)
        applyNight()
    }
    /** The camera beside the door at night, chosen in Settings. */
    private fun secondView():HubLiveCameras {
        lateinit var view:HubLiveCameras
        view=HubLiveCameras(this,opening="Opening the second camera…",renew=true) {lifecycleScope.launch {
            val r=withContext(Dispatchers.IO) {try {
                val api=ServerApi(this@HubActivity);val cams=api.cameraStatus().optJSONArray("cameras") ?: JSONArray()
                val name=DoorRules.camera(HubPrefs.nightCamera(this@HubActivity),(0 until cams.length()).map {cams.getJSONObject(it).optString("name")})
                if(name==null)Result.success("") else Result.success(api.cameraView(name).getString("path"))
            }catch(e:Exception){Result.failure(e)}}
            r.onSuccess {if(it.isEmpty())view.error("Ghost Server doesn’t have this camera yet. Choose it in Settings, Home widgets.") else view.show(it)}
                .onFailure {
                    view.error("Can’t reach the second camera.")
                    ui.removeCallbacksAndMessages(view);ui.postAtTime({if(view.isShown)view.reload()},view,android.os.SystemClock.uptimeMillis()+60_000L)
                }
        }}.apply {follow=true;onTapPicture={};contentDescription="Second camera, live. Tap to make it bigger."}
        doorbells+=view;return view
    }

    // ── the Galaxy home screen ───────────────────────────────────────────────
    private fun galaxyHome()=GalaxyHome(this,listOf(
        GalaxyKey("pages","All pages",R.drawable.ic_layers),GalaxyKey("cameras","Cameras",R.drawable.ic_camera),GalaxyKey("talk","Talk to Ghost",R.drawable.ic_mic),
        GalaxyKey("shopping","Shopping",R.drawable.ic_cart),GalaxyKey("calendar","Calendar",R.drawable.ic_calendar)),object:GalaxyHome.Host {
        override val timers get()=House.timers
        override val shopping get()=House.lists.optJSONArray("shopping")
        override fun remaining(timer:JSONObject)=House.remaining(timer)
        override fun playing()=MusicLive.state.takeIf {it.playing}?.item?.title ?: NowPlayingSource.active(this@HubActivity)?.takeIf {NowPlayingSource.isPlaying(this@HubActivity,it.packageName)}
            ?.metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)
        override fun doors():List<GalaxyCard> {
            val notes=House.notes.length()
            return listOf(
                GalaxyCard("frontdoor","Live","Front door",R.drawable.ic_bell,GalaxyCards.CORAL,GalaxyShape.CAMERA,door=true),
                GalaxyCard("youtube","Watch","YouTube",R.drawable.ic_screen_play,GalaxyCards.CORAL,GalaxyShape.PLAY,door=true),
                GalaxyCard("spotify","Listen","Spotify",R.drawable.ic_music,GalaxyCards.GREEN,GalaxyShape.MUSIC,door=true),
                GalaxyCard("marquee","Films and shows","Marquee",R.drawable.ic_play,GalaxyCards.VIOLET,GalaxyShape.FILM,door=true),
                GalaxyCard("brush","Two minutes","Toothbrush",R.drawable.ic_brush,GalaxyCards.SKY,GalaxyShape.STAR,door=true),
                GalaxyCard("rooms","Home Assistant","Rooms",R.drawable.ic_layers,GalaxyCards.YELLOW,GalaxyShape.HOUSE,door=true),
                GalaxyCard("notes","Notes",if(notes==0)"None" else if(notes==1)"1 note" else "$notes notes",R.drawable.ic_note,GalaxyCards.AMBER,GalaxyShape.NOTE,door=true),
                GalaxyCard("people","Where everyone is","Family",R.drawable.ic_pin,GalaxyCards.GREEN,GalaxyShape.PIN,door=true),
                GalaxyCard("fires","Warnings near home","Fires",R.drawable.ic_alert,GalaxyCards.CORAL,GalaxyShape.FLAME,door=true),
                GalaxyCard("security","House alarm","Security",R.drawable.ic_lock,GalaxyCards.GREEN,GalaxyShape.LOCK,door=true),
                GalaxyCard("news","Headlines","News",R.drawable.ic_news,GalaxyCards.SKY,GalaxyShape.NOTE,door=true),
                GalaxyCard("ghost","Tricks and chat","Ghost",R.drawable.ic_ghost_line,GalaxyCards.VIOLET,GalaxyShape.GHOST,door=true))
        }
        override fun open(id:String)=openGalaxy(id)
        override fun live()=doorbellView {hubPages.select(HubNavigation.Page.DOOR)}
        override fun talk()=toggleTalk()
        override fun failed() {
            HubPrefs.setGalaxy(this@HubActivity,false)
            android.widget.Toast.makeText(this@HubActivity,"This tablet couldn't draw the Galaxy screen, so the classic Home is back.",android.widget.Toast.LENGTH_LONG).show()
            recreate()
        }
    }).also {it.voice(LiveSession.current?.presentationState ?: "idle")}

    /** "Show me Spotify": one of our own pages, by the names in [HubPageNames]. */
    private fun showAsked(from:Intent) {
        val id=from.getStringExtra(OPEN_PAGE) ?: return
        from.removeExtra(OPEN_PAGE)
        if(id !in HubPageNames.ids || (hubNavigation.doorFirst && id in DoorRules.LEFT_OUT))return
        val talking=hubNavigation.talking
        stopPhotos();stopGhostSaver();awakeUntil=System.currentTimeMillis()+60_000;applyNight()
        when(id) {
            "marquee"->hubPages.openMarqueePage()
            "youtube"->hubPages.openYouTubePage()
            "fires"->{GalaxyPanel.asked=talking;showFires()}
            "people"->showPeople()
            "weather","news"->if(!Ui.galaxy)hubPages.asked(HubNavigation.Page.HOME) else {
                GalaxyPanel.asked=talking
                if(id=="weather")GalaxyWeather.show(this) else GalaxyNews.show(this)
            }
            "frontdoor"->doorHome?.let {hubPages.select(HubNavigation.Page.HOME);it.openDoor(false)} ?: hubPages.asked(HubNavigation.Page.DOOR)
            else->hubPages.asked(HubNavigation.Page.values().first {it.name.equals(id,true)})
        }
    }
    private fun openGalaxy(id:String) {when(id) {
        "pages","more"->hubPages.showNavigation()
        "settings"->openConsole(settings=true)
        "wake"->{awakeUntil=System.currentTimeMillis()+60_000;applyNight()}
        "timer"->showUtilities()
        "talk"->toggleTalk()
        "plan"->hubPages.swapFloorPlan()
        "frontdoor"->hubPages.select(HubNavigation.Page.DOOR)
        "music","spotify"->hubPages.select(HubNavigation.Page.SPOTIFY)
        "brush"->showBrushing()
        "people"->showPeople();"fires"->showFires()
        else->hubPages.select(HubNavigation.Page.values().firstOrNull {it.name.equals(id,true)} ?: HubNavigation.Page.ROOMS)
    }}
    /** The buttons beside every page but Home, which has its own. */
    private val galaxyKeys get()=if(hubNavigation.doorFirst)listOf(
        GalaxyKey("home","Home",R.drawable.ic_house),GalaxyKey("cameras","Cameras",R.drawable.ic_camera),GalaxyKey("talk","Talk to Ghost",R.drawable.ic_mic),
        GalaxyKey("rooms","Room controls",R.drawable.ic_bulb)) else listOf(
        GalaxyKey("home","Home",R.drawable.ic_house),GalaxyKey("cameras","Cameras",R.drawable.ic_camera),GalaxyKey("talk","Talk to Ghost",R.drawable.ic_mic),
        GalaxyKey("shopping","Lists",R.drawable.ic_cart),GalaxyKey("calendar","Calendar",R.drawable.ic_calendar))
    private var galaxyCameras:GalaxyCameras?=null
    private var galaxyLists:GalaxyLists?=null

    private fun ghostPage()=GalaxyGhost(this,galaxyKeys,::openGalaxy,object:GalaxyGhost.Host {
        override fun talk()=toggleTalk()
        override fun touched(){lastActivity=android.os.SystemClock.elapsedRealtime();awakeUntil=System.currentTimeMillis()+60_000}
        override fun hat()=GhostStyle.accessory(this@HubActivity,Season.accessory())
    })
    private fun camerasPage()=GalaxyCameras(this,galaxyKeys,::openGalaxy,object:GalaxyCameras.Host {
        override fun live(pick:()->String?):View {
            lateinit var view:HubLiveCameras
            view=HubLiveCameras(this@HubActivity,opening="Opening the camera…",renew=true) {
                pick()?.let {name->lifecycleScope.launch {
                    val r=withContext(Dispatchers.IO) {try {Result.success(ServerApi(this@HubActivity).cameraView(name).getString("path"))}catch(e:Exception){Result.failure(e)}}
                    if(name!=pick())return@launch                    // another one was picked meanwhile
                    r.onSuccess {view.show(it)}.onFailure {view.error("Couldn’t open $name. Tap Retry.")}
                }}
            }
            view.follow=true;view.onTapPicture={pick()?.let(::openCamera)}
            doorbells+=view;return view
        }
        override fun reload(live:View){(live as HubLiveCameras).reload()}
        override fun open(camera:String?) {
            if(camera!=null)return openCamera(camera)
            lifecycleScope.launch {
                val v=withContext(Dispatchers.IO) {try {ServerApi(this@HubActivity).cameraView("all")}catch(_:Exception){null}}
                if(v!=null)startActivity(CameraFeedActivity.intent(this@HubActivity,v.getString("path"),"Cameras")) else toast("Couldn’t open the cameras. Check Ghost Server.")
            }
        }
        override fun seenToday()=openSeenToday()
        override fun speak()=GalaxyDoor.show(this@HubActivity)
    }).also {galaxyCameras=it}

    private fun listsPage()=GalaxyLists(this,galaxyKeys,::openGalaxy,object:GalaxyLists.Host {
        override val lists get()=House.lists
        override val timers get()=House.timers
        override val aisles get()=HubPantry.ORDER
        override val pantry={openPantry()}
        override val notes={hubPages.select(HubNavigation.Page.NOTES)}
        override fun add(tab:GalaxyListModel.Tab,how:GalaxyLists.How) {
            val mode=HubComposer.Mode.valueOf(how.name)
            when(tab) {
                GalaxyListModel.Tab.TODO->shoppingComposer(mode,"to do")
                GalaxyListModel.Tab.REMINDERS->reminderComposer(mode)
                else->shoppingComposer(mode)
            }
        }
        override fun tick(tab:GalaxyListModel.Tab,id:String,done:Boolean) {if(tab==GalaxyListModel.Tab.REMINDERS)endReminder(id) else id.toIntOrNull()?.let {listItem(it,done)}}
        override fun remove(tab:GalaxyListModel.Tab,id:String) {if(tab==GalaxyListModel.Tab.REMINDERS)endReminder(id) else id.toIntOrNull()?.let {listItem(it,done=false,delete=true)}}
    }).also {galaxyLists=it}
    private fun endReminder(id:String) {
        lifecycleScope.launch {
            val ok=withContext(Dispatchers.IO) {try {ServerApi(this@HubActivity).timerAction(id,"cancel");true}catch(_:Exception){false}}
            if(!ok){toast("Couldn’t reach Ghost Server, so that reminder is still set.");galaxyLists?.update()}
        }
    }
    /** In ordinary words: Ghost works out what and when, and answers with what he set. */
    private fun reminderComposer(mode:HubComposer.Mode) {
        interacted()
        HubComposer(this,"What should Ghost remind you about, and when?",forNote=false,names=emptyList(),start=mode,example="Call Mum tomorrow at 5…") {r->
            val what=r.text.trim().replace(Regex("^remind me (to )?",RegexOption.IGNORE_CASE),"")
            if(what.isNotBlank())lifecycleScope.launch {
                toast("Setting it…")
                val said=withContext(Dispatchers.IO) {try {ServerApi(this@HubActivity).chat("Remind me to $what").optString("text")}catch(e:Exception){e.message.orEmpty()}}
                toast(said.ifBlank {"Couldn’t set that. Try again."})
            }
        }.show()
    }
    private fun openSeenToday() {
        lifecycleScope.launch {
            val r=withContext(Dispatchers.IO) {try {Result.success(ServerApi(this@HubActivity).today())} catch(e:Exception){Result.failure(e)}}
            val path=r.getOrNull()?.optString("path").orEmpty()
            if(path.startsWith("/cam/today-"))startActivity(CameraFeedActivity.intent(this@HubActivity,path,"Seen today"))
            else android.widget.Toast.makeText(this@HubActivity,serverError(r.exceptionOrNull()),android.widget.Toast.LENGTH_LONG).show()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if(intent.getBooleanExtra("open_marquee",false))hubPages.openMarqueePage()
        showAsked(intent)
        if(intent.getBooleanExtra("open_youtube",false))openYouTube(intent)
        if(GhostHome.isHomeIntent(intent)) {
            stopPhotos();stopGhostSaver();doorHome?.back()
            hubPages.launcherHome(LiveSession.current!=null)
            awakeUntil=System.currentTimeMillis()+60_000;applyNight()
        }
        if (intent.action == Shortcuts.ACTION_TALK && IntentGuard.trusted(this, intent) && LiveSession.current == null) toggleTalk()
        if(intent.getBooleanExtra("ghost_mode",false) && LiveSession.current!=null) {
            if(doorHome?.night!=true)awakeUntil=System.currentTimeMillis()+60_000
            stopPhotos()
            hubPages.conversation();applyNight()
        }
    }

    override fun onSaveInstanceState(outState:Bundle) {
        outState.putString("hub_page",hubNavigation.page.name)
        outState.putBoolean("hub_talking",hubNavigation.talking)
        super.onSaveInstanceState(outState)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        build()
        HubPrefs.lastDashboard(this)?.let { try { render(JSONObject(it));hubPages.savedHome(true) } catch (_: Exception) { } }
        loadCameras()
    }

    override fun onResume() {
        super.onResume()
        if((hubPages.galaxy!=null)!=HubPrefs.galaxy(this) || (doorHome!=null)!=HubPrefs.doorFirst(this)){recreate();return}     // changed in Settings
        AppState.inForeground = true
        MarqueeVoiceBridge.attach({hubPages.handleMarqueeVoice(it)},{hubPages.cancelMarqueeVoice(it)})
        orb.attentionEnabled=CompanionPrefs.attention(this)
        applyAmbientEffects()
        Bus.listen(busListener)
        setVoice(LiveSession.current?.presentationState ?: "idle")
        ContextCompat.registerReceiver(this, battery, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        GhostService.syncWake(this)
        refreshLink()
        updateHomeGhostSize?.invoke()
        lastActivity = android.os.SystemClock.elapsedRealtime()
        tick.run()
        refresh.run()
        loadCameras()
        drawHousehold()
        timerTick.run();rung()
        watch.pause();watchAt=0L;ui.removeCallbacks(watchTick);ui.postDelayed(watchTick,4_000)
        startPresence()
        ChildSafe.watchers+=childWatch;childWatch(ChildSafe.state)
        House.ringing?.let { showRing(it, "") }
    }

    override fun onPause() {
        super.onPause()
        ChildSafe.watchers-=childWatch
        MarqueeVoiceBridge.detach()
        AppState.inForeground = false
        pullNavigation.end();pageSwipe.end()
        val peeking=edgeDrag.dragging;edgeDrag.end(0f)
        if(::hubPages.isInitialized){if(peeking)hubPages.endPeek(edgeDirection,false);hubPages.hideNavigation();hubPages.pauseEmbeddedPages()}
        Bus.unlisten(busListener)
        try { unregisterReceiver(battery) } catch (_: Exception) { }
        ui.removeCallbacks(tick); ui.removeCallbacks(refresh); ui.removeCallbacks(watchTick)
        ui.removeCallbacks(timerTick); ui.removeCallbacks(photoTick)
        presence?.close(); presence = null;roomPresent=null
        stopPhotos()
    }

    override fun onDestroy() {
        Season.unwatch(seasonWatch)
        super.onDestroy()
        tts?.shutdown(); tts = null
    }

    /** Any touch counts as someone using the hub: it ends the photo frame and resets the idle clock. */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        lastActivity = android.os.SystemClock.elapsedRealtime()
        if (::ghostSaver.isInitialized && ghostSaver.visibility == View.VISIBLE) {
            if(ev.action == android.view.MotionEvent.ACTION_UP) stopPhotos()
            return true
        }
        if (::photoLayer.isInitialized && photoLayer.visibility == View.VISIBLE) {
            if (ev.action == android.view.MotionEvent.ACTION_UP) stopPhotos()
            return true
        }
        if(::hubPages.isInitialized) {
            val allowed=doorHome?.night!=true && doorHome?.full!=true && hasWindowFocus() && !hubPages.navigationOpen && (!::night.isInitialized || night.visibility!=View.VISIBLE) &&
                (!::ringCard.isInitialized || ringCard.visibility!=View.VISIBLE) && (!::banner.isInitialized || banner.visibility!=View.VISIBLE)
            when(ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN->{
                    val interactive=hubPages.onGalaxy || hubNavigation.page in setOf(HubNavigation.Page.ROOMS,HubNavigation.Page.CAMERAS,HubNavigation.Page.MARQUEE,HubNavigation.Page.SPOTIFY)
                    val edge=dp(28).toFloat()
                    pullNavigation.down(ev.rawX,ev.rawY,allowed && HubSwipeRegion.navigation(interactive,ev.y,edge,dp(112).toFloat()))
                    val rail=hubPages.pageNavigationTouch(ev.rawX,ev.rawY)
                    // Option F: the side edges change page on every page, even ones that keep their own drags.
                    val side=if(allowed && !hubPages.mediaFullscreen)HubEdge.side(ev.x,window.decorView.width.toFloat(),dp(EDGE_BAND).toFloat()) else 0
                    edgeDrag.down(ev.rawX,ev.rawY,side,ev.eventTime);edgeDirection=HubEdge.direction(side)
                    pageSwipe.down(ev.rawX,ev.rawY,side==0 && allowed && !hubPages.mediaFullscreen && (rail || HubSwipeRegion.page(interactive,ev.x,window.decorView.width.toFloat(),edge)))
                }
                android.view.MotionEvent.ACTION_MOVE->{
                    val wasDragging=edgeDrag.dragging
                    if(edgeDrag.move(ev.rawX,ev.rawY,ev.pointerCount,ev.eventTime)) {
                        if(!wasDragging) {
                            val cancel=android.view.MotionEvent.obtain(ev);cancel.action=android.view.MotionEvent.ACTION_CANCEL
                            super.dispatchTouchEvent(cancel);cancel.recycle()
                            pullNavigation.end();pageSwipe.end()
                        }
                        hubPages.peek(edgeDirection,edgeDrag.distance);return true
                    }
                    val pull=pullNavigation.move(ev.rawX,ev.rawY,ev.pointerCount)
                    val direction=if(pullNavigation.consuming)0 else pageSwipe.move(ev.rawX,ev.rawY,ev.pointerCount)
                    if(pull!=0 || direction!=0) {
                        val cancel=android.view.MotionEvent.obtain(ev);cancel.action=android.view.MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(cancel);cancel.recycle()
                        if(pull!=0){pageSwipe.end();hubPages.showNavigation()} else {pullNavigation.end();hubPages.swipePage(direction)}
                    }
                    if(pullNavigation.consuming || pageSwipe.consuming)return true
                }
                android.view.MotionEvent.ACTION_UP,android.view.MotionEvent.ACTION_CANCEL->{
                    if(edgeDrag.dragging) {
                        val go=edgeDrag.end(window.decorView.width.toFloat()) && ev.actionMasked==android.view.MotionEvent.ACTION_UP
                        pullNavigation.end();pageSwipe.end();hubPages.endPeek(edgeDirection,go);return true
                    }
                    edgeDrag.end(0f)
                    val used=pullNavigation.end();val swiped=pageSwipe.end();if(used || swiped)return true
                }
                android.view.MotionEvent.ACTION_POINTER_DOWN->{
                    if(edgeDrag.dragging)return true
                    if(pullNavigation.consuming || pageSwipe.consuming)return true
                    pullNavigation.end();pageSwipe.end()
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    // ── layout (design: "Tablet — Hub") ──────────────────────────────────────
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
    private fun tv(s: String, size: Float, color: Int = Ui.TEXT, bold: Boolean = false) =
        Ui.text(this, s, size, color, if (bold) Ui.MEDIUM else Ui.REGULAR)
    private fun panel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        FrostedUi.card(this, 24)
        setPadding(dp(18), dp(16), dp(18), dp(16))
    }
    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight).apply {
        setMargins(dp(5), dp(5), dp(5), dp(5))
    }
    private fun heading(s: String, icon: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        addView(Ui.icon(this@HubActivity, icon, 22, Ui.ACCENT_SOFT))
        addView(tv(s, 21f, Ui.TEXT, bold = true).apply { setPadding(dp(8), 0, 0, 0) })
    }

    private lateinit var sky: FrostedWeatherSky
    private lateinit var cityText: TextView
    private var quietLbl: TextView? = null

    /** "☾ House quiet · until 6am" in the bottom bar while house quiet mode is on. */
    private fun refreshQuiet() {
        val l = quietLbl ?: return
        val on = Quiet.houseActive(this)
        l.visibility = if (on) View.VISIBLE else View.GONE
        l.text = if (on) "☾  " + (Quiet.label(this) ?: "Quiet") else ""
    }
    private lateinit var tempText: TextView
    private lateinit var descText: TextView
    private var openingCameras=false

    private fun build() {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        root = FrameLayout(this);musicBar=null;doorbells.clear();galaxyCameras=null;galaxyLists=null
        main = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(12)) }
        val masthead=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(6),0,dp(6),dp(6)) }
        masthead.addView(tv("Ghost",24f,Ui.TEXT,bold=true))
        masthead.addView(tv("Your smart home companion",14f,Ui.TEXT2).apply {
            setPadding(dp(18),0,dp(10),0);maxLines=1;ellipsize=TextUtils.TruncateAt.END
        },LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f))
        masthead.addView(FrameLayout(this).apply {
            isClickable=true;isFocusable=true;contentDescription="Show page buttons. Swipe down from the top."
            addView(View(this@HubActivity).apply {background=Ui.round(Ui.ACCENT_SOFT,dp(3).toFloat())},FrameLayout.LayoutParams(dp(32),dp(4),Gravity.CENTER))
            setOnClickListener {hubPages.showNavigation()}
        },LinearLayout.LayoutParams(dp(64),dp(40)))
        main.addView(masthead,LinearLayout.LayoutParams(-1,-2))

        // Home (approved on the canvas, 24 Nov 2026): Ghost fills the left panel, one full weather
        // panel in the middle (live sky on top, details and fire warnings below), news over the live
        // front doorbell on the right. Notes, Shopping and Today live on their own pages (swipe or voice).
        val left=panel().apply {gravity=Gravity.CENTER_HORIZONTAL}
        val ghostRoom=FrameLayout(this)
        val homeGhostDock=FrameLayout(this).apply { contentDescription="Ghost — tap to talk" }
        ghostRoom.addView(homeGhostDock,FrameLayout.LayoutParams(dp(220),dp(248),Gravity.CENTER))
        left.addView(ghostRoom,LinearLayout.LayoutParams(-1,0,1f))
        homeStatus=Ui.text(this,"",16f,Ui.ACCENT,Ui.REGULAR).apply {gravity=Gravity.CENTER;maxLines=2;setPadding(0,dp(6),0,dp(4))}
        left.addView(homeStatus,LinearLayout.LayoutParams(-1,-2))
        greetLbl=Ui.text(this,"",17f,Ui.ACCENT_SOFT,Ui.LIGHT).apply {gravity=Gravity.CENTER;setPadding(0,dp(2),0,dp(4));visibility=View.GONE;maxLines=2}
        left.addView(greetLbl,LinearLayout.LayoutParams(-1,-2))
        homeSaid=Ui.text(this,"",16f,Ui.TEXT).apply {
            maxLines=4;ellipsize=TextUtils.TruncateAt.END;setLineSpacing(0f,1.1f);visibility=View.GONE
            background=Ui.round(Ui.SURFACE2,dp(18).toFloat());setPadding(dp(14),dp(12),dp(14),dp(12))
        }
        left.addView(homeSaid,LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(8)})
        left.addView(Ui.text(this,"Tap to talk",17f,Ui.BG,Ui.MEDIUM).apply {
            gravity=Gravity.CENTER;isClickable=true;isFocusable=true;contentDescription="Tap to talk to Ghost"
            background=Ui.round(Ui.ACCENT,dp(28).toFloat());setOnClickListener {toggleTalk()}
        },LinearLayout.LayoutParams(-1,dp(56)).apply {topMargin=dp(12)})
        // Ghost as big as the panel allows (it keeps the companion's 1 : 1.13 shape).
        updateHomeGhostSize={
            val w=ghostRoom.width;val h=ghostRoom.height
            if(w>0 && h>0) {
                val width=minOf((w*.94f).toInt(),(h/1.13f).toInt()).coerceAtLeast(dp(80));val height=(width*1.13f).toInt()
                val lp=homeGhostDock.layoutParams as FrameLayout.LayoutParams
                if(lp.width!=width || lp.height!=height)homeGhostDock.layoutParams=FrameLayout.LayoutParams(width,height,Gravity.CENTER)
            }
        }
        ghostRoom.addOnLayoutChangeListener {_,_,_,_,_,_,_,_,_->ghostRoom.post {updateHomeGhostSize?.invoke()}}

        val weatherPanel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;FrostedUi.card(this,24);clipToOutline=true
        }
        skyBox=FrameLayout(this).apply {background=skyGradient(true)}
        sky=FrostedWeatherSky(this).apply {contentDescription="Animated weather"}
        skyBox.addView(sky,FrameLayout.LayoutParams(-1,-1))
        val clockWords=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(14),dp(20),0) }
        clock=Ui.text(this,"",54f,Color.WHITE,Ui.MEDIUM).apply {letterSpacing=-.04f;maxLines=1;setShadowLayer(dp(8).toFloat(),0f,0f,0x66000000)
            setAutoSizeTextTypeUniformWithConfiguration(24,54,2,android.util.TypedValue.COMPLEX_UNIT_SP)}
        date=Ui.text(this,"",15f,Color.WHITE).apply {setPadding(0,dp(4),0,0);maxLines=1;ellipsize=TextUtils.TruncateAt.END;setShadowLayer(dp(6).toFloat(),0f,0f,0x66000000)}
        cityText=Ui.text(this,"",14f,0xE6FFFFFF.toInt()).apply {maxLines=1;ellipsize=TextUtils.TruncateAt.END;setShadowLayer(dp(6).toFloat(),0f,0f,0x66000000)}
        clockWords.addView(clock);clockWords.addView(date);clockWords.addView(cityText)
        skyBox.addView(clockWords,FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.START))
        // fade the sky into the panel so the details below read as one card
        skyBox.addView(View(this).apply {background=android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x000E0E11,0xEB0E0E11.toInt()))},FrameLayout.LayoutParams(-1,dp(80),Gravity.BOTTOM))
        val nowRow=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.BOTTOM;setPadding(dp(20),0,dp(20),dp(12))}
        tempText=Ui.text(this,"—",60f,Color.WHITE,Ui.LIGHT).apply {setShadowLayer(dp(8).toFloat(),0f,0f,0x66000000)}
        descText=Ui.text(this,"",18f,Color.WHITE).apply {setPadding(dp(14),0,0,dp(12));maxLines=2;setShadowLayer(dp(6).toFloat(),0f,0f,0x66000000)}
        nowRow.addView(tempText);nowRow.addView(descText,LinearLayout.LayoutParams(0,-2,1f))
        skyBox.addView(nowRow,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
        weatherPanel.addView(skyBox,LinearLayout.LayoutParams(-1,0,1.15f))
        val weatherBody=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(10),dp(16),dp(14))}
        weatherDetails=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL}
        weatherBody.addView(weatherDetails,LinearLayout.LayoutParams(-1,-2))
        forecast=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL}
        weatherBody.addView(forecast,LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(10)})
        weatherReport=Ui.text(this,"",12f,Ui.DIM).apply {visibility=View.GONE;setPadding(0,dp(6),0,0)}
        weatherBody.addView(weatherReport)
        fireBox=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;isClickable=true;isFocusable=true
            contentDescription="Fire danger and emergency warnings. Tap for details.";setOnClickListener {showFires()}
        }
        weatherBody.addView(View(this),LinearLayout.LayoutParams(-1,0,1f))
        weatherBody.addView(fireBox,LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(8)})
        weatherPanel.addView(weatherBody,LinearLayout.LayoutParams(-1,0,1f))
        renderFire(null)

        fun householdCard(title:String,icon:Int,content:LinearLayout,add:(()->Unit)?=null):LinearLayout {
            val card=panel()
            card.addView(if(add==null)heading(title,icon) else headingWithAdd(title,icon,"Add to $title",add))
            card.addView(ScrollView(this).apply {isVerticalScrollBarEnabled=false;addView(content)},LinearLayout.LayoutParams(-1,0,1f))
            return card
        }
        agenda=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        notesBox=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        listBox=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        val todayCard=householdCard("Today",R.drawable.ic_calendar,agenda)
        val notesCard=householdCard("Notes",R.drawable.ic_note,notesBox){askNote()}
        val shoppingCard=householdCard("Shopping",R.drawable.ic_cart,listBox){askListItem()}
        // The Home cards are previews: tapping one opens its full page.
        notesCard.isClickable=true;notesCard.setOnClickListener {hubPages.select(HubNavigation.Page.NOTES)}
        shoppingCard.isClickable=true;shoppingCard.setOnClickListener {hubPages.select(HubNavigation.Page.SHOPPING)}
        notesBoard=HubNotesBoard(this,add={noteComposer(it)},done={id->noteDone(id)},loadInk={name,show->loadInk(name,show)})
        shoppingBoard=HubShoppingBoard(this,add={shoppingComposer(it)},pantry={openPantry()},
            tick={id->listItem(id,done=true)},remove={id->listItem(id,done=false,delete=true)})
        timerRow=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}

        val newsPanel=panel()
        newsPanel.addView(heading("News highlights",R.drawable.ic_news))
        newsStatus=tv("Top stories · tap here to refresh",12f,Ui.TEXT2).apply {
            minHeight=dp(44);gravity=Gravity.CENTER_VERTICAL;isClickable=true;isFocusable=true
            setOnClickListener {ui.removeCallbacks(refresh);refresh.run()}
        }
        newsPanel.addView(newsStatus)
        news=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        news.addView(tv("Loading headlines…",16f,Ui.TEXT2))
        newsPanel.addView(ScrollView(this).apply {isVerticalScrollBarEnabled=false;addView(news)},LinearLayout.LayoutParams(-1,0,1f))

        // Live front doorbell: streams only while Home is showing (paused under night/photos/other pages).
        val doorPanel=FrameLayout(this).apply {FrostedUi.card(this,24);clipToOutline=true}
        // Just the picture, edge to edge (the viewer's ?bare mode); tap it for the full camera view.
        if(!hubNavigation.galaxy)doorPanel.addView(doorbellView {doorbellName?.let {openCamera(it)} ?: openCameras()},FrameLayout.LayoutParams(-1,-1))
        val rightColumn=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        rightColumn.addView(newsPanel,LinearLayout.LayoutParams(-1,0,1f).apply {bottomMargin=dp(10)})
        rightColumn.addView(doorPanel,LinearLayout.LayoutParams(-1,0,1f))

        val home=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL;setPadding(dp(5),dp(5),dp(5),dp(5))}
        home.addView(left,LinearLayout.LayoutParams(0,-1,.24f).apply {rightMargin=dp(10)})
        home.addView(weatherPanel,LinearLayout.LayoutParams(0,-1,.34f).apply {rightMargin=dp(10)})
        home.addView(rightColumn,LinearLayout.LayoutParams(0,-1,.42f))
        val dashboard:View=home

        // bottom bar: ghost, what to say / last reply, link, cameras, settings
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = Ui.round(Ui.SURFACE, dp(48).toFloat(), Ui.LINE, dp(1))
            setPadding(dp(8), dp(4), dp(14), dp(4))
        }
        orb = GhostFace(this).apply {
            rings = false; contentDescription = "Tap to talk to Ghost"
            setOnClickListener { toggleTalk() }
            setOnLongClickListener { orb.showCharacterOptions() }
        }
        // Give the shared 3D companion enough space for its drapes and seasonal hats.
        bar.addView(orb, LinearLayout.LayoutParams(dp(144), dp(144)))
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(10), 0) }
        status = Ui.text(this, "", 19f, Ui.TEXT, Ui.LIGHT).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        lastHeard = tv("", 13f, Ui.DIM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; visibility = View.GONE }
        lastSaid = tv("", 14f, Ui.DIM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(4), 0, 0) }
        words.addView(status); words.addView(lastHeard); words.addView(lastSaid)
        bar.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        quietLbl = tv("", 13f, Ui.ACCENT_SOFT).apply {
            setPadding(dp(14), dp(6), dp(14), dp(6)); maxLines = 1
            background = Ui.round(Ui.ON_BG, dp(16).toFloat())
            isClickable = true
            setOnClickListener { openConsole(settings = true) }
        }
        bar.addView(quietLbl, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        refreshQuiet()
        linkDot = tv("", 13f, Ui.TEXT2).apply { setPadding(dp(8), 0, dp(12), 0); maxLines = 1 }
        bar.addView(linkDot)
        bar.addView(Ui.iconButton(this, R.drawable.ic_eye, "Let Ghost see through this tablet's camera", 56, Ui.SURFACE2, Ui.TEXT2) {
            openConsole(camera = true)
        }, LinearLayout.LayoutParams(dp(56), dp(56)).apply { leftMargin = dp(8) })
        // Measure the 144dp companion plus padding; the old 88dp strip clipped it.
        hubPages=HubPages(this,hubNavigation,dashboard,bar,orb,
            talk={toggleTalk()},endTalk={GhostService.stopTalking(this)},settings={openConsole(settings=true)},camera={openCamera(it)},allCameras={openCameras()},
            refreshCameras={loadCameras()},makeTile={tile(it)},interacted={
                lastActivity=android.os.SystemClock.elapsedRealtime();if(doorHome?.night!=true)awakeUntil=System.currentTimeMillis()+60_000
                stopPhotos();if(::night.isInitialized)applyNight()
            },homeGhost=homeGhostDock,utilities={showUtilities()},people={showPeople()},fires={showFires()},
            securityPage=HubSecurity(this,
                load={done->lifecycleScope.launch {
                    val r=withContext(Dispatchers.IO) {try {Result.success(ServerApi(this@HubActivity).security())} catch(e:Exception){Result.failure(e)}}
                    done(r.getOrNull(),r.exceptionOrNull()?.let {serverError(it)})
                }},
                arm={mode,done->lifecycleScope.launch {
                    val r=withContext(Dispatchers.IO) {try {Result.success(ServerApi(this@HubActivity).armAlarm(mode))} catch(e:Exception){Result.failure(e)}}
                    done(r.getOrNull(),r.exceptionOrNull()?.let {serverError(it)})
                }},
                cameras={hubPages.select(HubNavigation.Page.CAMERAS)},
                seenToday={openSeenToday()},
                interacted={lastActivity=android.os.SystemClock.elapsedRealtime();awakeUntil=System.currentTimeMillis()+60_000}).also {securityPage=it},
            notesPage=notesBoard,shoppingPage=if(hubNavigation.galaxy)listsPage() else shoppingBoard,calendarPage=HubCalendar(this) {start,days,done->
                lifecycleScope.launch {
                    val r=withContext(Dispatchers.IO) {try {Result.success(ServerApi(this@HubActivity).calendar(start.toString(),days))} catch(e:Exception){Result.failure(e)}}
                    done(r.getOrNull(),r.exceptionOrNull()?.message)
                }
            },galaxy=if(hubNavigation.doorFirst)doorFirstHome() else if(hubNavigation.galaxy)GalaxyHub(galaxyHome()) else null,
            doorPage=if(hubNavigation.galaxy && !hubNavigation.doorFirst)doorbellView {doorbellName?.let {openCamera(it)} ?: openCameras()} else null,
            camerasPage=if(hubNavigation.galaxy)camerasPage() else null,ghostPage=if(hubNavigation.galaxy)ghostPage() else null,
            framed={page,here->if(hubNavigation.galaxy)GalaxyShell(this,page,if(here=="rooms" && HubFloorPlanSettings.both(this))listOf(GalaxyKey("plan","Switch between rooms and the floor plan",R.drawable.ic_layers))+galaxyKeys else galaxyKeys,here,edge=here=="rooms",go=::openGalaxy) else page},editWidgets={
                hubPages.galaxy?.arrange() ?: HubWidgetEditor.show(this) {}
            },openMarquee={openMarquee()},retryConnection={
                if(GhostService.instance?.linkUp!=true)GhostService.reconnect(this)
                if(!dashboardRefreshing){ui.removeCallbacks(refresh);refresh.run()}
            },fullscreenChanged={full->
                embeddedFullscreen=full
                if(::fitFrame.isInitialized)fitFrame.scaleToCanvas=!full
                applyAmbientEffects()
                masthead.visibility=if(full)View.GONE else View.VISIBLE
                if(full)main.setPadding(0,0,0,0) else main.setPadding(dp(16),dp(12),dp(16),dp(12))
            })
        hubPages.cameraLoading(openingCameras)
        main.addView(hubPages,LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f))
        val fit = FitFrame(this).apply {scaleToCanvas=!embeddedFullscreen;addView(main)}
        fitFrame=fit
        root.addView(fit, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) {_,insets->
            val safe=insets.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures() or WindowInsetsCompat.Type.displayCutout())
            root.setPadding(safe.left,safe.top,safe.right,safe.bottom)
            insets
        }
        androidx.core.view.ViewCompat.requestApplyInsets(root)
        // the season's bats / snow / hearts drifting over the hub (never takes taps)
        hubParticles=SeasonParticles(this)
        applyAmbientEffects()
        root.addView(hubParticles, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        ghostSaver=GhostScreensaver(this) { stopPhotos() }.apply { setActive(false) }
        root.addView(ghostSaver, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // announcement banner (camera alerts, "dinner's ready")
        banner = Ui.text(this, "", 32f, Color.parseColor("#1E1206"), Ui.REGULAR).apply {
            gravity = Gravity.CENTER
            background = Ui.round(Ui.AMBER, dp(28).toFloat())
            setPadding(dp(36), dp(28), dp(36), dp(28))
            visibility = View.GONE
            elevation = dp(12).toFloat()
            setOnClickListener { visibility = View.GONE }
        }
        root.addView(banner, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER).apply { setMargins(dp(60), 0, dp(60), 0) })

        // Spotify: a highlighted Now Playing bar whenever music is on; tap it for the full player
        // (the Galaxy screen has a card for it instead)
        musicBar=FrameLayout(this).apply {addView(MusicBar(this@HubActivity),FrameLayout.LayoutParams(-1,-2))}
        root.addView(musicBar, FrameLayout.LayoutParams(minOf(dp(560), resources.displayMetrics.widthPixels - dp(32)),
            ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(52) })

        // a timer or alarm going off
        ringCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = Ui.round(Color.parseColor("#2A1020"), dp(32).toFloat(), Color.parseColor("#FF6B81"), dp(2))
            setPadding(dp(28), dp(28), dp(28), dp(28)); elevation = dp(16).toFloat(); visibility = View.GONE
        }
        ringCard.addView(Ui.icon(this, R.drawable.ic_timer, 56, Color.parseColor("#FF6B81")))
        ringText = Ui.text(this, "", 32f, Ui.TEXT, Ui.MEDIUM).apply { gravity = Gravity.CENTER; maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(14), 0, dp(22)) }
        ringCard.addView(ringText, LinearLayout.LayoutParams(-1, -2))
        val ringBtns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        for ((n, b) in listOf(bigButton("Stop", Color.parseColor("#FF6B81"), Color.parseColor("#2A0A12")) { stopRinging() },
            bigButton("+1 min", Ui.SURFACE2, Ui.TEXT) { ringAddTime(60) }, bigButton("Snooze 9", Ui.SURFACE2, Ui.TEXT) { ringAddTime(9 * 60) }).withIndex()) {
            b.minWidth = 0; b.maxLines = 1; b.setPadding(dp(8), dp(18), dp(8), dp(18))
            ringBtns.addView(b, LinearLayout.LayoutParams(0, -2, if (n == 0) 1.3f else 1f).apply { if (n > 0) leftMargin = dp(12) })
        }
        ringCard.addView(ringBtns, LinearLayout.LayoutParams(-1, -2))
        root.addView(ringCard, FrameLayout.LayoutParams(ringWidth(), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        // photo frame: the household's photos while nobody's using the hub
        photoLayer = FrameLayout(this).apply { setBackgroundColor(Color.BLACK); visibility = View.GONE }
        photoA = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        photoB = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
        photoLayer.addView(photoA, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        photoLayer.addView(photoB, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        photoClock = Ui.text(this, "", 64f, Color.WHITE, Ui.THIN).apply {
            setShadowLayer(dp(10).toFloat(), 0f, 0f, Color.parseColor("#AA000000")); setPadding(dp(36), 0, 0, dp(28))
        }
        photoLayer.addView(photoClock, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START))
        root.addView(photoLayer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // night: just a dim clock; a touch wakes the hub for a minute
        night = Ui.text(this, "", 120f, Color.parseColor("#8A5E3E"), Ui.THIN).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            setOnClickListener { awakeUntil = System.currentTimeMillis() + 60_000; applyNight() }
        }
        root.addView(night, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.setOnClickListener { awakeUntil = System.currentTimeMillis() + 60_000 }

        setContentView(root)
        setVoice(LiveSession.current?.presentationState ?: "idle")
        refreshLink()
    }

    // ── clock & night mode ───────────────────────────────────────────────────
    private val tick = object : Runnable {
        override fun run() {
            val now = Date()
            val t = SimpleDateFormat("h:mm", Locale.getDefault()).format(now)
            clock.text = t
            night.text = t
            date.text = dateLine(now)
            photoClock.text = t + "   " + tempText.text
            if (person != null && System.currentTimeMillis() > personUntil) forgetPerson()
            if(::hubPages.isInitialized && LiveSession.current==null && hasWindowFocus())
                hubPages.returnHomeIfIdle(android.os.SystemClock.elapsedRealtime()-lastActivity,HubWidgetSettings.seconds(this@HubActivity))
            maybeGhostSaver()
            maybePhotos()
            applyNight()
            ui.postDelayed(this, 10_000)
        }
    }

    private fun minutes(hhmm: String): Int = hhmm.split(":").let { (it[0].toIntOrNull() ?: 0) * 60 + (it.getOrNull(1)?.toIntOrNull() ?: 0) }

    private fun isNight(): Boolean {
        if (!HubPrefs.nightMode(this)) return false
        val c = Calendar.getInstance()
        val m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        val s = minutes(HubPrefs.nightStart(this)); val e = minutes(HubPrefs.nightEnd(this))
        return if (s > e) m >= s || m < e else m in s until e
    }

    private fun applyNight() {
        val cameras=doorHome                               // at night it's two cameras, whoever is in the room or talking to him
        val dark = isNight() && System.currentTimeMillis() > awakeUntil && cameras?.full != true && (cameras != null || LiveSession.current == null) &&
                (cameras != null || !(roomPresent==true && presence?.fresh==true)) && !(::hubPages.isInitialized && hubPages.mediaBusy) &&
                banner.visibility != View.VISIBLE && ringCard.visibility != View.VISIBLE
        if(dark) stopGhostSaver()
        night.visibility = if (dark && cameras==null) View.VISIBLE else View.GONE
        if(cameras!=null && ::hubPages.isInitialized)hubPages.camerasOnly=dark || cameras.full
        if(cameras!=null && ::hubPages.isInitialized && cameras.night!=dark) {
            cameras.night(dark)
            if(dark) {
                presence?.close();presence=null;roomPresent=null      // nothing else runs overnight
                GalaxyPanel.closeNow();hubPages.hideNavigation()
                if(hubNavigation.page!=HubNavigation.Page.HOME)hubPages.select(HubNavigation.Page.HOME)
            }else startPresence()
        }
        syncWeatherVisibility()
        window.attributes = window.attributes.apply { screenBrightness = if (dark) (if(cameras==null)0.02f else 0.08f) else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
    }

    private fun applyKeepAwake() {
        val on = when (HubPrefs.keepAwake(this)) { "always" -> true; "charging" -> plugged; else -> false }
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    // ── dashboard data ───────────────────────────────────────────────────────
    private val refresh:Runnable = object : Runnable {
        override fun run() {
            if(dashboardRefreshing)return
            val next=this
            dashboardRefreshing=true
            lifecycleScope.launch {
                var delay=60_000L
                try {
                    val d=withContext(Dispatchers.IO) {try {ServerApi(this@HubActivity).dashboard()}catch(_:Exception){null}}
                    if(d!=null) {
                        try {
                            render(d)
                            HubPrefs.saveDashboard(this@HubActivity,d.toString())
                            hubPages.savedHome(false)
                        }catch(_:Exception) {
                            hubPages.savedHome(true)
                            newsStatus.text="Home couldn't finish updating. Tap to retry."
                        }
                        val panels=d.optJSONObject("panel_status")
                        if(panels!=null && listOf("weather","headlines").any {panels.optString(it) in setOf("loading","refreshing")})delay=10_000L
                    }else {
                        hubPages.savedHome(true)
                        newsStatus.text="Couldn't refresh Home. Tap to retry."
                        if(news.tag==null)renderNews(JSONArray(),"unavailable")
                        delay=15_000L
                    }
                }finally {
                    dashboardRefreshing=false
                    ui.removeCallbacks(next)
                    if(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))ui.postDelayed(next,delay)
                }
            }
            val now=android.os.SystemClock.elapsedRealtime()
            if(!householdRefreshing && (householdCheckedAt==0L || now-householdCheckedAt>=60_000L)) {
                householdRefreshing=true;householdCheckedAt=now
                lifecycleScope.launch {
                    try {withContext(Dispatchers.IO) {
                        val api=ServerApi(this@HubActivity)
                        if(doorHome!=null)try {val a=api.security().optJSONObject("alarm");ui.post {doorHome?.alarm(a)}}catch(_:Exception){}
                        try {House.onTimers(api.timers().optJSONArray("items") ?: JSONArray())}catch(_:Exception){}
                        try {House.onLists(api.lists().optJSONObject("lists") ?: JSONObject())}catch(_:Exception){}
                        try {House.onNotes(api.notes().optJSONArray("items") ?: JSONArray())}catch(_:Exception){}
                        try {House.onMeals(api.meals().optJSONArray("days") ?: JSONArray())}catch(_:Exception){}
                    }}finally {householdRefreshing=false}
                }
            }
        }
    }

    // "Saturday 31 October  ·  Happy Halloween 🎃"
    private fun dateLine(now: java.util.Date) = SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(now) +
        Season.greeting().let { if (it.isBlank()) "" else "  ·  $it ${Season.emoji()}".trimEnd() }
    private val seasonWatch: () -> Unit = { if (::date.isInitialized) date.text = dateLine(java.util.Date()) }   // Ghost's hat redraws by itself

    private fun render(d: JSONObject) {
        val newsState=d.optJSONObject("panel_status")?.optString("headlines","ready") ?: "ready"
        if(!hubNavigation.galaxy)renderNews(d.optJSONArray("headlines") ?: JSONArray(),newsState)      // it has its own page
        newsStatus.text=when(newsState) {
            "loading","refreshing"->"Refreshing headlines… tap to check again"
            "stale"->"Showing saved headlines · tap to retry"
            "unavailable"->"News unavailable · tap to retry"
            else->"Top stories · tap here to refresh"
        }
        d.optJSONObject("theme")?.let { Season.set(this, it) }
        d.optJSONObject("features")?.let { f ->
            val was = facesOn
            facesOn = f.optBoolean("faces")
            photoAfterMin = f.optInt("photo_frame_after", 5)
            presence?.recognise = facesOn && HubPrefs.recognise(this)
            if (!was && facesOn && presence == null) startPresence()
        }
        d.optJSONObject("weather")?.let { w ->
            sky.kind = if(w.optInt("code") in 71..77 || w.optInt("code") in 85..86) "snow" else Ui.sky(w.optInt("code"), w.optBoolean("is_day", true))
            tempText.text = "${w.optInt("temp")}°"
            descText.text = w.optString("desc").replaceFirstChar { it.uppercase() }
            cityText.text = w.optString("city")
            val reported=w.optDouble("observed_at",0.0).takeIf {it.isFinite() && it>0} ?: d.optDouble("weather_updated_at",0.0)
            weatherReport.visibility=if(reported>0)View.VISIBLE else View.GONE
            if(reported>0) {
                val age=System.currentTimeMillis()-(reported*1000).toLong()
                val saved=age>30*60_000L || d.optJSONObject("panel_status")?.optString("weather")=="stale"
                weatherReport.text=(if(saved)"Last weather report · " else "Weather report · ")+
                    SimpleDateFormat(if(age>6*60*60_000L)"EEE h:mm a" else "h:mm a",Locale.getDefault()).format(Date((reported*1000).toLong()))
            }
            skyBox.background=skyGradient(w.optBoolean("is_day", true))
            renderWeatherDetails(w)
            forecast.removeAllViews()
            val days = w.optJSONArray("days") ?: JSONArray()
            for (i in 0 until minOf(7, days.length())) {
                val x = days.getJSONObject(i)
                val label = if (i == 0) "Today" else try {
                    SimpleDateFormat("EEE", Locale.getDefault()).format(SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(x.optString("date"))!!)
                } catch (_: Exception) { "" }
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(2), dp(4), dp(2), dp(4))
                    contentDescription = "$label: ${x.optString("desc")}, ${x.optInt("min")} to ${x.optInt("max")} degrees"
                }
                fun line(t: String, size: Float, c: Int = Ui.TEXT) = tv(t, size, c).apply { maxLines = 1; gravity = Gravity.CENTER }
                cell.addView(line(label, 12f, if (i == 0) Ui.ACCENT else Ui.DIM))
                cell.addView(Ui.icon(this, Ui.weatherIcon(x.optInt("code")), 22).apply { (layoutParams as LinearLayout.LayoutParams).apply { topMargin = dp(3); bottomMargin = dp(2) } })
                cell.addView(line("${x.optInt("max")}°", 15f))
                cell.addView(line("${x.optInt("min")}°", 12f, Ui.DIM))
                forecast.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        }
        if (d.has("fire")) renderFire(d.optJSONObject("fire"))
        agenda.removeAllViews()
        val cal = d.optJSONObject("calendar") ?: JSONObject()
        if (!cal.optBoolean("connected")) agenda.addView(tv("Add a calendar link on the server admin page.", 15f, Ui.DIM).apply { setPadding(0, dp(10), 0, 0) })
        else {
            val today = cal.optJSONArray("today") ?: JSONArray()
            if (today.length() == 0) agenda.addView(tv("Nothing on today", 17f, Ui.DIM).apply { setPadding(0, dp(10), 0, 0) })
            for (i in 0 until today.length()) agenda.addView(event(today.getJSONObject(i)))
            val tmr = cal.optJSONArray("tomorrow") ?: JSONArray()
            if (tmr.length() > 0) {
                val first = tmr.getJSONObject(0)
                agenda.addView(tv("Tomorrow · ${first.optString("title")} at ${first.optString("time")}" +
                        (if (tmr.length() > 1) " (+${tmr.length() - 1} more)" else ""), 13f, Ui.DIM).apply { setPadding(0, dp(12), 0, 0) })
            }
        }
        if (person != null && personAgenda.length() > 0) {
            agenda.addView(tv("${person!!.substringBefore(' ')}'s day", 13f, Ui.ACCENT_SOFT, bold = true).apply { setPadding(0, dp(14), 0, 0) })
            for (i in 0 until personAgenda.length()) agenda.addView(event(personAgenda.getJSONObject(i)))
        }
        hubPages.updateDashboard(d)
    }

    private fun event(e: JSONObject) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, dp(10), 0, 0)
        addView(tv(e.optString("time"), 19f, Ui.ACCENT_SOFT), LinearLayout.LayoutParams(dp(72), ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(tv(e.optString("title"), 19f).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
    }

    private fun renderNews(items:JSONArray,state:String="ready") {
        val signature=state+"|"+items.toString();if(signature==news.tag)return
        news.tag=signature;news.removeAllViews()
        if(items.length()==0) {
            val message=if(state in setOf("loading","refreshing"))"Fetching headlines…" else "Headlines are unavailable. Tap the refresh line above to retry."
            news.addView(tv(message,16f,Ui.TEXT2));return
        }
        for(i in 0 until minOf(5,items.length())) {
            val item=items.getJSONObject(i);val featured=i==0
            val row=LinearLayout(this).apply {
                orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
                setPadding(dp(if(featured)10 else 0),dp(10),dp(if(featured)10 else 0),dp(10))
                if(featured)background=FrostedUi.glass(this@HubActivity,18)
            }
            val picture=ImageView(this).apply {
                scaleType=ImageView.ScaleType.CENTER_CROP
                background=FrostedUi.glass(this@HubActivity,12);clipToOutline=true
                setImageResource(R.drawable.ic_news)
                imageTintList=android.content.res.ColorStateList.valueOf(Ui.ACCENT_SOFT)
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            row.addView(picture,LinearLayout.LayoutParams(dp(if(featured)96 else 64),dp(if(featured)96 else 48)).apply {rightMargin=dp(12)})
            val words=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
            val source=item.optString("source").ifBlank {item.optString("provider","News")}
            val published=try {java.time.format.DateTimeFormatter.ofPattern("EEE HH:mm",Locale.getDefault())
                .withZone(java.time.ZoneId.systemDefault()).format(java.time.Instant.parse(item.optString("published")))}catch(_:Exception){""}
            words.addView(tv(item.optString("title"),if(featured)20f else 16f,Ui.TEXT,bold=featured).apply {
                maxLines=if(featured)4 else 2;ellipsize=TextUtils.TruncateAt.END
            })
            words.addView(tv(listOf(source,published).filter {it.isNotBlank()}.joinToString(" · "),12f,Ui.ACCENT_SOFT).apply {
                maxLines=1;ellipsize=TextUtils.TruncateAt.END;setPadding(0,dp(6),0,0)
            })
            if(featured && item.optString("summary").isNotBlank())words.addView(tv(item.optString("summary"),13f,Ui.TEXT2).apply {
                maxLines=2;ellipsize=TextUtils.TruncateAt.END;setPadding(0,dp(8),0,0)
            })
            row.addView(words,LinearLayout.LayoutParams(0,-2,1f))
            val uri=android.net.Uri.parse(item.optString("url"))
            if(uri.scheme=="https" && !uri.host.isNullOrBlank() && uri.userInfo==null) {
                row.isClickable=true;row.isFocusable=true
                row.contentDescription="${item.optString("title")}, $source. Open article."
                row.setOnClickListener {try {startActivity(Intent(Intent.ACTION_VIEW,uri))}catch(_:android.content.ActivityNotFoundException) {
                    Toast.makeText(this,"No browser available to open this article",Toast.LENGTH_SHORT).show()
                }}
            }
            news.addView(row,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(if(featured)8 else 0)})
            if(i>0)news.addView(View(this).apply {setBackgroundColor(Ui.LINE)},LinearLayout.LayoutParams(-1,dp(1)))
            NewsImages.load(this,item.optString("image"),picture)
        }
    }

    /** Two minutes of brushing teeth along with Ghost. */
    private fun showBrushing() {
        lifecycleScope.launch {
            val r=withContext(Dispatchers.IO) {try {Result.success(ServerApi(this@HubActivity).brushing())} catch(e:Exception){Result.failure(e)}}
            val path=r.getOrNull()?.optString("path").orEmpty()
            if(HubCameraLink.brushPath(path)){startActivity(BrushActivity.intent(this@HubActivity,path));return@launch}
            val why=r.exceptionOrNull()?.message.orEmpty()
            android.widget.Toast.makeText(this@HubActivity,if("404" in why || "405" in why)"Toothbrush mode arrives with the next Ghost Server update." else why.ifBlank {"Couldn't open Toothbrush mode."},android.widget.Toast.LENGTH_LONG).show()
        }
    }

    /** 📍 Swipe-down panel → where everyone is; tap a person for their live map. */
    /** Everyone at once on the live map; tapping someone there shows their details. */
    private fun showPeople() {
        lifecycleScope.launch {
            val r=withContext(Dispatchers.IO) {try {Result.success(ServerApi(this@HubActivity).familyMap())} catch(e:Exception){Result.failure(e)}}
            val path=r.getOrNull()?.optString("path").orEmpty()
            if(path.isNotBlank()){startActivity(CameraFeedActivity.intent(this@HubActivity,path,"Family"));return@launch}
            val why=r.exceptionOrNull()?.message.orEmpty()
            android.widget.Toast.makeText(this@HubActivity,if("404" in why || "405" in why)"The family map arrives with the next Ghost Server update." else why.ifBlank {"Couldn't open the family map."},android.widget.Toast.LENGTH_LONG).show()
        }
    }

    /** Daylight blue or a night sky behind the weather animation. */
    private fun skyGradient(day:Boolean)=android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
        if(day) intArrayOf(0xFF2C6CB8.toInt(),0xFF5D9AD8.toInt(),0xFF93C1EC.toInt()) else intArrayOf(0xFF05070F.toInt(),0xFF0D1530.toInt(),0xFF1B2444.toInt()))

    /** Feels like · rain · wind · humidity · UV · sunset, each only when the server sent it. */
    private fun renderWeatherDetails(w:JSONObject) {
        weatherDetails.removeAllViews()
        val today=w.optJSONArray("days")?.optJSONObject(0)
        HubWeather.details(w,today).forEachIndexed {i,item->
            val tile=LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL;setPadding(dp(10),dp(8),dp(8),dp(8))
                background=Ui.round(if(item.warn)0x29F29B38 else Ui.SURFACE2,dp(14).toFloat())
                contentDescription="${item.label} ${item.value}"
            }
            tile.addView(tv(item.label,12f,if(item.warn)0xFFFFC98A.toInt() else Ui.DIM).apply {maxLines=1})
            tile.addView(tv(item.value,17f,if(item.warn)0xFFFFE0BD.toInt() else Ui.TEXT).apply {maxLines=1;setPadding(0,dp(3),0,0)})
            weatherDetails.addView(tile,LinearLayout.LayoutParams(0,-2,1f).apply {if(i>0)leftMargin=dp(8)})
        }
        weatherDetails.visibility=if(weatherDetails.childCount==0)View.GONE else View.VISIBLE
    }

    /** Today's CFA fire danger rating / total fire ban and VicEmergency warnings near home. */
    private fun renderFire(f:JSONObject?) {
        if(!::fireBox.isInitialized)return
        fireBox.removeAllViews()
        for(line in HubWeather.fireLines(HubWeather.fireStatus(f))) {
            val row=LinearLayout(this).apply {
                orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(12),dp(9),dp(12),dp(9))
                background=Ui.round(line.fill,dp(14).toFloat(),line.edge,if(line.edge!=0)dp(1) else 0)
            }
            row.addView(Ui.icon(this,if(line.shield)R.drawable.ic_check else R.drawable.ic_alert,20,line.text))
            val words=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(10),0,0,0)}
            words.addView(tv(line.title,15f,line.text,bold=true).apply {maxLines=2;ellipsize=TextUtils.TruncateAt.END})
            if(line.detail.isNotBlank())words.addView(tv(line.detail,13f,line.text).apply {maxLines=2;ellipsize=TextUtils.TruncateAt.END;alpha=.85f})
            row.addView(words,LinearLayout.LayoutParams(0,-2,1f))
            fireBox.addView(row,LinearLayout.LayoutParams(-1,-2).apply {if(fireBox.childCount>0)topMargin=dp(6)})
        }
    }

    /** The front door, live. It streams only while it can be seen, and nothing (the night clock, photos) covers it. */
    private fun doorbellView(tapped:()->Unit):HubLiveCameras {
        lateinit var view:HubLiveCameras
        view=HubLiveCameras(this,opening="Opening the front door camera…",renew=true) {loadDoorbell(view)}.apply {
            follow=true;onTapPicture=tapped;contentDescription="Front door camera, live. Tap to open it."
        }
        doorbells+=view;return view
    }
    /** The camera that looks like the front door, opened as a short-lived link. */
    private fun loadDoorbell(view:HubLiveCameras) {
        lifecycleScope.launch {
            val result=withContext(Dispatchers.IO) {
                try {
                    val api=ServerApi(this@HubActivity)
                    val status=api.cameraStatus()
                    val cams=status.optJSONArray("cameras") ?: JSONArray()
                    // The server names the front-door camera (admin setting or the doorbell); older servers don't.
                    val name=status.optString("door").takeIf {it.isNotBlank()}
                        ?: HubWeather.doorbell((0 until cams.length()).map {cams.getJSONObject(it).optString("name")})
                    if(name==null)Result.failure(IllegalStateException("No cameras are set up yet."))
                    else Result.success(name to api.cameraView(name).getString("path"))
                } catch(e:Exception){Result.failure(e)}
            }
            val ok=result.getOrNull()
            if(ok==null){
                view.error(result.exceptionOrNull()?.message ?: "Can't reach the front door camera.")
                // Cameras can be missing for a minute (Home Assistant restarting): try again by itself.
                ui.removeCallbacksAndMessages(view)
                ui.postAtTime({if(view.isShown)loadDoorbell(view)},view,android.os.SystemClock.uptimeMillis()+60_000L);return@launch
            }
            doorbellName=ok.first
            view.show(ok.second)
        }
    }

    /** 🔥 Swipe-down panel → VicEmergency warnings and fires near home. */
    private fun showFires() {
        val content=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(8),dp(16),dp(8))}
        content.addView(tv("Checking VicEmergency…",16f,Ui.DIM))
        val dialog=android.app.AlertDialog.Builder(this).setTitle("Bushfires & warnings")
            .setView(android.widget.ScrollView(this).apply {addView(content)}).setPositiveButton("Close",null).show()
        lifecycleScope.launch {
            val r=withContext(Dispatchers.IO) {try {Result.success(ServerApi(this@HubActivity).fires())} catch(e:Exception){Result.failure(e)}}
            if(!dialog.isShowing)return@launch
            content.removeAllViews()
            val d=r.getOrNull()
            if(d==null){content.addView(tv(r.exceptionOrNull()?.message ?: "Can't reach Ghost Server.",16f,Ui.DIM));return@launch}
            val km=d.optDouble("radius_km",20.0).toInt()
            val items=d.optJSONArray("items") ?: org.json.JSONArray()
            content.addView(tv(when {
                !d.optBoolean("home_known")->"Ghost doesn't know where home is — set the household city on the server admin page."
                items.length()==0->"All clear — no fires or emergency warnings within $km km of home."
                else->"${items.length()} within $km km of home, most serious first."
            },17f,Ui.TEXT).apply {setPadding(0,0,0,dp(12))})
            for(k in 0 until items.length()) {
                val i=items.getJSONObject(k);val level=i.optInt("level")
                val colour=when {
                    i.optBoolean("covers_home") || level>=3->Color.parseColor("#E5484D")
                    level==2->Color.parseColor("#F08C2E")
                    level==1->Color.parseColor("#F2C94C")
                    i.optBoolean("planned")->Ui.DIM
                    else->Ui.ACCENT_SOFT
                }
                val card=LinearLayout(this@HubActivity).apply {
                    orientation=LinearLayout.VERTICAL;background=Ui.card(this@HubActivity,18);setPadding(dp(16),dp(12),dp(16),dp(12))
                    contentDescription=i.optString("text")
                }
                val tag=when {
                    i.optString("kind")=="warning"->i.optString("level_name").ifBlank {"Warning"}
                    i.optBoolean("planned")->"Planned burn"
                    else->"Incident"
                }
                card.addView(tv(tag.uppercase(),13f,colour,true))
                card.addView(tv("${i.optString("what")} — ${i.optString("where")}",18f,Ui.TEXT,true))
                val line=mutableListOf(if(i.optBoolean("covers_home"))"Your area is inside the warning area"
                    else "${"%.0f".format(i.optDouble("km"))} km ${i.optString("dir")} of home")
                if(i.optString("status").isNotBlank() && !i.optString("status").equals("unknown",true))line+=i.optString("status")
                if(i.optString("size").isNotBlank())line+=i.optString("size").trimEnd('.')
                card.addView(tv(line.joinToString(" · "),14f,Ui.TEXT2))
                content.addView(card,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(10)})
            }
            content.addView(tv((if(d.optBoolean("alerts_on"))"Alerts are on: Ghost tells the house about Watch and Act or Emergency Warnings within $km km and fires within ${d.optInt("alert_km",10)} km. "
                else "Automatic alerts are off. ")+"In an emergency, follow the official warning and call 000.",13f,Ui.DIM))
        }
    }

    private fun showUtilities() {
        val content=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(12),dp(16),dp(16))}
        content.addView(Ui.text(this,"Open the Spotify player  ›",16f,Ui.ACCENT_SOFT,Ui.MEDIUM).apply {
            setPadding(dp(4),dp(4),dp(4),dp(14));isClickable=true;contentDescription="Open the Spotify player"
            setOnClickListener {MusicSheet(this@HubActivity).show()}
        })
        content.addView(NowPlayingCard(this),LinearLayout.LayoutParams(-1,-2))
        (timerRow.parent as? ViewGroup)?.removeView(timerRow)
        content.addView(android.widget.HorizontalScrollView(this).apply {addView(timerRow)},LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(16)})
        drawTimers()
        android.app.AlertDialog.Builder(this).setTitle("Music & timers").setView(content).setPositiveButton("Close",null).show()
    }

    private fun tile(t: JSONObject): View {
        val on = t.optString("state") in setOf("on", "playing", "open", "unlocked", "heat", "cool", "heat_cool")
        val domain = t.optString("entity_id").substringBefore('.')
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = Ui.round(if (on) Ui.ON_BG else Ui.SURFACE, dp(20).toFloat(), if (on) Ui.ACCENT else Ui.LINE, dp(1))
            setPadding(dp(12), 0, dp(10), 0)
            contentDescription = "${t.optString("name")}, ${t.optString("state")}"
        }
        val (bg, fg) = when {
            domain == "lock" -> Color.parseColor("#13261F") to Ui.OK
            domain == "climate" -> Color.parseColor("#3A2116") to Color.parseColor("#FF9F6B")
            on -> Ui.SUN to Color.parseColor("#2A1B00")
            else -> Ui.SURFACE2 to Ui.DIM
        }
        val badge = FrameLayout(this).apply {
            background = Ui.round(bg, dp(22).toFloat())
            addView(Ui.icon(this@HubActivity, Ui.tileIcon(t.optString("entity_id"), t.optString("name")), 20, fg),
                FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        }
        box.addView(badge, LinearLayout.LayoutParams(dp(40), dp(40)))
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
        words.addView(tv(t.optString("name"), 15f, Ui.TEXT, bold = true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        words.addView(tv(t.optString("detail").ifBlank { t.optString("state") }, 13f, if (on) Ui.ACCENT_SOFT else Ui.DIM).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(2), 0, 0) })
        box.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (t.optBoolean("switchable")) {
            box.isClickable = true
            box.setOnClickListener {
                box.alpha = 0.5f
                lifecycleScope.launch {
                    val r = withContext(Dispatchers.IO) {
                        try { ServerApi(this@HubActivity).homeSwitch(t.optString("entity_id")) }
                        catch (e: Exception) { JSONObject().put("ok", false).put("error", e.message) }
                    }
                    box.alpha = 1f
                    if (r.optBoolean("ok")) { ui.removeCallbacks(refresh); refresh.run() }
                    else Toast.makeText(this@HubActivity, r.optString("error", "Didn't work"), Toast.LENGTH_SHORT).show()
                }
            }
        }
        return box
    }

    // Camera connections open on demand from the Cameras page, not on Home.
    private fun loadCameras() {
        lifecycleScope.launch {
            val (names, available) = withContext(Dispatchers.IO) {
                val st = try { ServerApi(this@HubActivity).cameraStatus() } catch (_: Exception) { null }
                val cams = st?.optJSONArray("cameras") ?: JSONArray()
                (0 until cams.length()).map { cams.getJSONObject(it).optString("name") } to (st != null)
            }
            HubPrefs.saveCameraNames(this@HubActivity, names)
            hubPages.updateCameras(names, available)
        }
    }

    private fun openCamera(name: String) {
        lifecycleScope.launch {
            val v = withContext(Dispatchers.IO) { try { ServerApi(this@HubActivity).cameraView(name) } catch (_: Exception) { null } }
            if (v != null) startActivity(CameraFeedActivity.intent(this@HubActivity, v.getString("path"), name))
        }
    }

    private fun openCameras() {
        if(openingCameras)return
        openingCameras=true
        hubPages.cameraLoading(true)
        lifecycleScope.launch {
            try {
                val r = withContext(Dispatchers.IO) {
                    try { ServerApi(this@HubActivity).cameraView("all") }
                    catch (e: Exception) { JSONObject().put("error", e.message ?: "Couldn't reach Ghost Server") }
                }
                // Don't open a late feed over Ghost, Settings or a different page.
                if(hubNavigation.page!=HubNavigation.Page.CAMERAS ||
                    !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))return@launch
                if(r.optString("path").isNotBlank())
                    hubPages.showLiveCameras(r.getString("path"))
                else hubPages.cameraError(r.optString("error","Couldn't load cameras").replace("Ghost Server error 404: ",""))
            } finally {
                openingCameras=false
                if(::hubPages.isInitialized)hubPages.cameraLoading(false)
            }
        }
    }

    private fun openYouTube(intent:Intent) {
        hubPages.openYouTubePage(intent.getStringExtra("youtube_query").orEmpty().take(200),intent.getBooleanExtra("youtube_play",false))
    }

    private fun openMarquee() {
        if(openingMarquee)return
        openingMarquee=true
        lifecycleScope.launch {
            try {
                val result=withContext(Dispatchers.IO){try {ServerApi(this@HubActivity).marqueeLaunch()} catch(_:Exception){null}}
                if((hubNavigation.page!=HubNavigation.Page.MARQUEE && !hubPages.preparingMarquee) || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))return@launch
                if(result==null)hubPages.marqueeError("Marquee couldn't connect. Check that Ghost Server is updated and online, then tap Retry.")
                else if(!result.optBoolean("configured"))hubPages.marqueeError("Add Marquee's app address on Ghost Server, then tap Retry. Sign in to Marquee here with your usual account.")
                // Closed rather than unlimited: an older Marquee can't be told what a child may see.
                else if(ChildSafe.state.limited && !result.optBoolean("limits"))hubPages.marqueeError("Child safety is on, and this Marquee can't be limited by rating yet. Update Marquee, then tap Retry.")
                else hubPages.showMarquee(result.optString("url"))
            }finally {openingMarquee=false}
        }
    }

    // ── voice & events ───────────────────────────────────────────────────────
    private fun toggleTalk() {
        awakeUntil = System.currentTimeMillis() + 60_000
        if (LiveSession.current != null) GhostService.stopTalking(this)
        else if (granted(Manifest.permission.RECORD_AUDIO)) GhostService.talk(this)
        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun openConsole(camera: Boolean = false, settings: Boolean = false) {
        startActivity(Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_CONSOLE, true)
            .putExtra(MainActivity.EXTRA_SETTINGS, settings)
            .putExtra("camera", camera))
    }

    private fun setVoice(incoming: String) {
        val s=HubNavigation.stateForSession(incoming,LiveSession.current!=null)
        if(::hubPages.isInitialized)hubPages.voice(s)
        orb.state = s
        status.text = when (s) {
            "connecting" -> "Connecting…"
            "listening" -> "Listening…"
            "thinking" -> "Thinking…"
            "speaking" -> "Speaking — talk over me any time"
            else -> if (wakeListening) (if (Prefs.bareGhost(this)) "Say “Ghost” — or tap me" else "Say “Hey Ghost” — or tap me")
                    else "Tap to talk"
        }
        if(::homeStatus.isInitialized)homeStatus.text=status.text
        if (s != "idle" && doorHome?.night!=true) { awakeUntil = System.currentTimeMillis() + 60_000; applyNight() }
    }

    /** What Ghost last said, in a bubble under Ghost on Home. */
    private fun homeSays(text:String) {
        if(!::homeSaid.isInitialized)return
        homeSaid.text=text.trim();homeSaid.visibility=if(text.isBlank())View.GONE else View.VISIBLE
    }

    private fun applyAmbientEffects() {
        val galaxy=hubNavigation.galaxy && hubNavigation.page==HubNavigation.Page.HOME
        // The margin kept clear for Android's own swipes is the colour of the sky, so the stars reach the edges.
        root.background=if(Ui.galaxy)android.graphics.drawable.ColorDrawable(GalaxyHome.SKY) else FrostedUi.backdrop()
        // These have buttons of their own along the bottom, where the bar would sit.
        val buttons=Ui.galaxy && hubNavigation.page in setOf(HubNavigation.Page.GHOST,HubNavigation.Page.CAMERAS,HubNavigation.Page.SHOPPING,HubNavigation.Page.NOTES,HubNavigation.Page.CALENDAR,HubNavigation.Page.ROOMS)
        musicBar?.visibility=if(galaxy || buttons || hubNavigation.page==HubNavigation.Page.SPOTIFY)View.GONE else View.VISIBLE
        if(::hubParticles.isInitialized)hubParticles.visibility=if(embeddedFullscreen || hubNavigation.doorFirst || (hubNavigation.page==HubNavigation.Page.HOME && CompanionPrefs.calmHome(this)))View.GONE else View.VISIBLE
    }

    private fun refreshLink(up: Boolean = GhostService.instance?.linkUp == true) {
        if(::hubPages.isInitialized){
            hubPages.linkChanged(up)
            hubPages.connectionHealth(GhostService.instance?.connectionHealth ?: ConnectionHealth(if(up)"online" else "connecting"))
            hubPages.actionFeedback()
        }
        linkDot.text = if (up) "● Home" else "○ Offline"
        linkDot.setTextColor(if (up) Ui.OK else Ui.DIM)
    }

    private fun showBanner(text: String) {
        stopGhostSaver()
        banner.text = text
        banner.visibility = View.VISIBLE
        awakeUntil = System.currentTimeMillis() + 90_000
        applyNight()
        ui.removeCallbacks(hideBanner)
        ui.postDelayed(hideBanner, 45_000)
    }
    private val hideBanner = Runnable { banner.visibility = View.GONE; applyNight() }

    private fun onBus(e: Bus.Event) {
        // These need the screen: whatever is open over it closes.
        if (e is Bus.Event.TimerRing || e is Bus.Event.Announce || e is Bus.Event.Alarm || e is Bus.Event.Camera) GalaxyPanel.closeNow()
        if (e is Bus.Event.Voice) { if (e.state == "idle") GalaxyPanel.asked = false else GalaxyPanel.closeAll() }
        when (e) {
            is Bus.Event.Link -> {refreshLink(e.up);hubPages.connectionHealth(ConnectionHealth(e.phase,e.retryAt))}
            is Bus.Event.Action -> hubPages.actionFeedback()
            is Bus.Event.Voice -> { setVoice(e.state); if (e.state != "idle") { lastActivity = android.os.SystemClock.elapsedRealtime(); stopPhotos() } }
            is Bus.Event.Wake -> { wakeListening = e.listening; if (LiveSession.current == null) setVoice("idle") }
            is Bus.Event.Level -> { orb.level = e.value; hubPages.loud(e.value) }
            is Bus.Event.Heard -> { lastHeard.text = "You: ${e.text}"; lastHeard.visibility = View.VISIBLE;hubPages.heard(e.text) }
            is Bus.Event.Said -> { lastSaid.text = e.text;hubPages.said(e.text);homeSays(e.text) }
            is Bus.Event.Door -> rung()
            is Bus.Event.Announce -> if (doorHome?.announce(e.text) != true) { stopPhotos(); showBanner(e.text) }
            is Bus.Event.Quiet -> refreshQuiet()
            is Bus.Event.Timers -> {hubPages.galaxy?.update();galaxyLists?.update();drawTimers();hubPages.timersChanged()}
            is Bus.Event.TimerRing -> showRing(e.timer, e.text)
            is Bus.Event.TimerStopped -> if (House.ringing == null) hideRing()
            is Bus.Event.Lists -> { hubPages.galaxy?.update(); galaxyLists?.update(); drawLists() }
            is Bus.Event.Notes -> drawNotes()
            is Bus.Event.Alarm -> {
                securityPage?.alarmChanged(e.msg);doorHome?.alarm(e.msg.optJSONObject("status"))
                val urgent=HubSecurity.urgent(e.msg)
                if(urgent && !alarmUrgent && hubPages.onGalaxy)hubPages.select(HubNavigation.Page.SECURITY)
                alarmUrgent=urgent
            }
            is Bus.Event.Camera -> if (e.on && hubNavigation.galaxy) startActivity(LookActivity.intent(this)) else if (e.on) startActivity(Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_CONSOLE, true).putExtra("camera", true).putExtra("front", true))
            is Bus.Event.Status -> { lastSaid.text = e.text;hubPages.said(e.text); if (!Prefs.isPaired(this)) { startActivity(Intent(this, MainActivity::class.java)); finish() } }
            is Bus.Event.Log -> {}
        }
    }

    // ── household: timers, notes, shopping ───────────────────────────────────
    private fun headingWithAdd(s: String, icon: Int, what: String, onAdd: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        addView(heading(s, icon), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(Ui.iconButton(this@HubActivity, R.drawable.ic_plus, what, 36, Ui.SURFACE2, Ui.TEXT2) { onAdd() },
            LinearLayout.LayoutParams(dp(36), dp(36)))
    }

    private fun bigButton(text: String, bg: Int, fg: Int, onTap: () -> Unit) =
        Ui.text(this, text, 22f, fg, Ui.MEDIUM).apply {
            gravity = Gravity.CENTER; minWidth = dp(150)
            background = Ui.round(bg, dp(30).toFloat())
            setPadding(dp(28), dp(16), dp(28), dp(16))
            isClickable = true; setOnClickListener { onTap() }
        }

    private fun drawHousehold() { drawTimers(); drawNotes(); drawLists() }

    private fun drawTimers() {
        if (!::timerRow.isInitialized) return
        timerRow.removeAllViews()
        val items = House.timers
        for (i in 0 until items.length()) {
            val t = items.getJSONObject(i)
            val ringing = t.optString("status") == "ringing"
            val reminder = t.optString("kind") == "reminder"
            if (reminder && !ringing && House.remaining(t) > 24 * 3600) continue      // next week's can wait
            val name = t.optString("label").ifBlank { if (t.optString("kind") == "alarm") "Alarm" else "Timer" }
            val value = when {
                ringing -> "ringing"
                reminder || t.optString("kind") == "alarm" -> SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date((t.optDouble("ends_at") * 1000).toLong()))
                else -> House.clock(House.remaining(t))
            }
            timerRow.addView(timerChip("$name  $value", ringing) { timerMenu(t) }, chipLp())
        }
        timerRow.addView(timerChip("+ Timer", false, quiet = true) { askTimer() }, chipLp())
    }

    private fun chipLp() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46)).apply { rightMargin = dp(8) }

    private fun timerChip(text: String, ringing: Boolean, quiet: Boolean = false, onTap: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = Ui.round(if (ringing) Color.parseColor("#3A1420") else if (quiet) Ui.SURFACE else Ui.ON_BG,
            dp(23).toFloat(), if (ringing) Color.parseColor("#FF6B81") else Ui.LINE, dp(1))
        setPadding(dp(14), 0, dp(16), 0)
        addView(Ui.icon(this@HubActivity, R.drawable.ic_timer, 18, if (ringing) Color.parseColor("#FF6B81") else Ui.ACCENT_SOFT))
        addView(tv(text, 16f, if (quiet) Ui.DIM else Ui.TEXT).apply { setPadding(dp(8), 0, 0, 0); maxLines = 1 })
        isClickable = true; setOnClickListener { onTap() }
    }

    /** Counts the timer chips down every second while any timer is running. */
    // ── keeping the hub quick (HubWatch) ─────────────────────────────────────
    private val watch=HubWatch()
    private var watchAt=0L
    private var watchDrawn=0
    private var watchThreads=mapOf<Int,Pair<String,Long>>()
    private val watchTick=object:Runnable {
        override fun run() {
            val now=android.os.SystemClock.elapsedRealtime()
            val drawn=if(::hubPages.isInitialized && hasWindowFocus() && LiveSession.current==null)hubPages.galaxy?.drawn else null
            if(drawn==null){watch.pause();watchAt=0L}
            else {
                if(watchAt!=0L) {
                    val frames=((drawn-watchDrawn)*1000L/(now-watchAt).coerceAtLeast(1)).toInt()
                    // Which threads were busy, so the cause can be found.
                    if(frames in 0 until HubWatch.SLOW) {
                        val after=HubWatch.threads()
                        if(watchThreads.isNotEmpty())slowNote=HubWatch.busiest(watchThreads,after).joinToString {"${it.first} ${it.second*10*1000/(now-watchAt).coerceAtLeast(1)/10}%"}
                        watchThreads=after
                    }else watchThreads=emptyMap()
                    if(frames>=0)watch.check(frames,now)?.let {restart(it,frames)}
                    watch.fixedBy?.let {HubPrefs.slowNote(this@HubActivity,HubPrefs.slowNote(this@HubActivity)+" Fixed by restarting ${it.words}.")}
                }
                watchAt=now;watchDrawn=drawn
            }
            ui.postDelayed(this,2_000)
        }
    }
    private var slowNote=""
    private fun restart(step:HubWatch.Step,frames:Int) {
        val heat=if(Build.VERSION.SDK_INT>=29)(getSystemService(POWER_SERVICE) as android.os.PowerManager).currentThermalStatus else -1
        val run=Runtime.getRuntime();val mb=(run.totalMemory()-run.freeMemory())/1048576
        if(step==HubWatch.Step.DOOR)HubPrefs.slowNote(this,"${SimpleDateFormat("EEE h:mm a",Locale.getDefault()).format(Date())}: $frames frames a second. Busy: ${slowNote.ifBlank {"nothing"}}. Heat $heat, memory $mb MB.")
        android.util.Log.w("HubWatch","slow at $frames, restarting ${step.words}; $slowNote")
        when(step) {
            HubWatch.Step.DOOR->doorbells.forEach {it.fresh()}
            HubWatch.Step.CAMERA->{presence?.close();presence=null;roomPresent=null;startPresence()}
            HubWatch.Step.GHOST->hubPages.galaxy?.again()
            HubWatch.Step.SCREEN->recreate()
        }
    }

    private val timerTick = object : Runnable {
        override fun run() {
            if (House.timers.length() > 0) drawTimers()
            ui.postDelayed(this, 1_000)
        }
    }

    private fun askTimer() {
        val mins = listOf(1, 3, 5, 10, 15, 20, 30, 45, 60)
        android.app.AlertDialog.Builder(this).setTitle("Start a timer")
            .setItems(mins.map { if (it < 60) "$it minutes" else "1 hour" }.toTypedArray()) { _, i ->
                lifecycleScope.launch(Dispatchers.IO) { try { ServerApi(this@HubActivity).setTimer(mins[i] * 60) } catch (_: Exception) { } }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun timerMenu(t: JSONObject) {
        val id = t.optString("id")
        val reminder = t.optString("kind") == "reminder"
        val alarm = reminder || t.optString("kind") == "alarm"
        val opts = if (alarm) (if (reminder) arrayOf("Remove this reminder") else arrayOf("Turn this alarm off")) +
            (if (reminder && t.optString("days").isBlank()) emptyArray() else arrayOf("Skip just this time")) else arrayOf("Stop", "Add 1 minute", "Add 5 minutes")
        android.app.AlertDialog.Builder(this).setTitle(t.optString("label").ifBlank { if (alarm) "Alarm" else "Timer" })
            .setItems(opts) { _, i ->
                lifecycleScope.launch(Dispatchers.IO) {
                    val api = ServerApi(this@HubActivity)
                    try {
                        when {
                            alarm && i == 0 -> api.timerAction(id, "cancel")
                            alarm -> api.timerAction(id, "stop")
                            i == 0 -> api.timerAction(id, "stop")
                            else -> api.timerAction(id, "add", if (i == 1) 60 else 300)
                        }
                    } catch (_: Exception) { }
                }
            }.setNegativeButton("Close", null).show()
    }

    /** Wide enough for what it says and three buttons, on any screen. */
    private fun ringWidth() = minOf(dp(580), resources.displayMetrics.widthPixels - dp(40))

    private fun showRing(t: JSONObject, text: String) {
        stopPhotos()
        ringText.text = text.ifBlank {
            val label = t.optString("label")
            if (label.isBlank()) "Time's up" else "${label.replaceFirstChar { it.uppercase() }}: time's up"
        }
        ringCard.layoutParams = ringCard.layoutParams.apply { width = ringWidth() }     // the tablet may have been turned
        ringCard.visibility = View.VISIBLE
        ringCard.tag = t.optString("id")
        awakeUntil = System.currentTimeMillis() + 120_000
        applyNight()
    }

    private fun hideRing() { ringCard.visibility = View.GONE; applyNight() }

    private fun stopRinging() {
        val id = ringCard.tag as? String ?: return
        Ringer.stop(); hideRing()
        lifecycleScope.launch(Dispatchers.IO) { try { ServerApi(this@HubActivity).timerAction(id, "stop") } catch (_: Exception) { } }
    }

    private fun ringAddTime(seconds: Int) {
        val id = ringCard.tag as? String ?: return
        val t = House.ringing
        Ringer.stop(); hideRing()
        lifecycleScope.launch(Dispatchers.IO) {
            try { ServerApi(this@HubActivity).timerAction(id, "add", seconds) }
            catch (_: Exception) {          // server away: this tablet rings again by itself
                LocalAlarms.later(applicationContext, id, t?.optString("kind").orEmpty(), t?.optString("label").orEmpty(), seconds)
            }
        }
    }

    private fun drawLists() {
        if (::shoppingBoard.isInitialized) shoppingBoard.render(House.lists.optJSONArray("shopping") ?: JSONArray())
        if (!::listBox.isInitialized) return
        listBox.removeAllViews()
        val shop = House.lists.optJSONArray("shopping") ?: JSONArray()
        val todo = House.lists.optJSONArray("to do") ?: JSONArray()
        fun open(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optInt("done") == 0 }
        val s = open(shop); val t = open(todo)
        House.tonight().takeIf { it.isNotEmpty() }?.let { dinner ->
            listBox.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = Ui.round(Ui.ON_BG, dp(14).toFloat())
                addView(tv("Tonight", 13f, Ui.ACCENT_SOFT, bold = true).apply { setPadding(0, 0, dp(12), 0) })
                addView(tv(dinner, 18f).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                contentDescription = "Dinner tonight: $dinner"
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6) })
        }
        if (s.isEmpty()) listBox.addView(tv("Nothing to buy. Try “add milk to the shopping list”.", 15f, Ui.DIM).apply { setPadding(0, dp(8), 0, 0) })
        s.take(8).forEach { listBox.addView(itemRow(it)) }
        if (s.size > 8) listBox.addView(tv("+ ${s.size - 8} more", 13f, Ui.DIM).apply { setPadding(dp(38), dp(6), 0, 0) })
        if (t.isNotEmpty()) {
            listBox.addView(tv("To do", 13f, Ui.ACCENT_SOFT, bold = true).apply { setPadding(0, dp(12), 0, 0) })
            t.take(5).forEach { listBox.addView(itemRow(it)) }
        }
    }

    private fun itemRow(item: JSONObject) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(8), 0, 0)
        val box = FrameLayout(this@HubActivity).apply { background = Ui.round(Color.TRANSPARENT, dp(13).toFloat(), Ui.ACCENT_SOFT, dp(2)) }
        addView(box, LinearLayout.LayoutParams(dp(26), dp(26)))
        addView(tv(item.optString("text"), 18f).apply { setPadding(dp(12), 0, 0, 0); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        contentDescription = "${item.optString("text")}, tap to tick off"
        isClickable = true
        setOnClickListener {
            box.background = Ui.round(Ui.ACCENT_SOFT, dp(13).toFloat())
            box.addView(Ui.icon(this@HubActivity, R.drawable.ic_check, 18, Ui.BG), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
            alpha = 0.5f
            lifecycleScope.launch(Dispatchers.IO) { try { ServerApi(this@HubActivity).listItem(item.optInt("id"), true) } catch (_: Exception) { } }
        }
    }

    private fun askListItem() = shoppingComposer(HubComposer.Mode.TYPE)

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    private fun interacted() {
        lastActivity = android.os.SystemClock.elapsedRealtime(); awakeUntil = System.currentTimeMillis() + 60_000
        stopPhotos()
    }

    // ── shopping: type, say, write (pen/finger), pantry ─────────────────────
    private fun shoppingComposer(mode: HubComposer.Mode, list: String = "shopping") {
        interacted()
        val todo = list != "shopping"
        HubComposer(this, "Add to the $list list", forNote = false, names = emptyList(), start = mode,
            example = if (todo) "Book the car in…" else "Milk, eggs, bread…") { r ->
            if (r.ink != null) readShoppingHandwriting(r.ink, list)
            else addShopping(if (todo) r.text.lines().map { it.trim() }.filter { it.isNotEmpty() } else HubNotes.items(r.text), list)
        }.show()
    }

    private fun addShopping(items: List<String>, list: String = "shopping") {
        if (items.isEmpty()) return
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try { ServerApi(this@HubActivity).addToList(list, items.joinToString("\n")); null } catch (e: Exception) { e.message }
            }
            toast(ok ?: "Added ${items.size} to the $list list")
        }
    }

    /** Ghost reads the handwriting; the person confirms which lines to add. */
    private fun readShoppingHandwriting(png: ByteArray, list: String) {
        toast("Reading your writing…")
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                try { Result.success(ServerApi(this@HubActivity).handwriting(png, "list")) } catch (e: Exception) { Result.failure(e) }
            }
            val items = r.getOrNull()?.optJSONArray("items")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
            if (items.isEmpty()) { toast(r.exceptionOrNull()?.message ?: "Couldn't read that — try writing a bit bigger, or type it."); return@launch }
            val keep = BooleanArray(items.size) { true }
            android.app.AlertDialog.Builder(this@HubActivity).setTitle("Add these?")
                .setMultiChoiceItems(items.toTypedArray(), keep) { _, i, on -> keep[i] = on }
                .setPositiveButton("Add") { _, _ -> addShopping(items.filterIndexed { i, _ -> keep[i] }, list) }
                .setNeutralButton("Write again") { _, _ -> shoppingComposer(HubComposer.Mode.WRITE, list) }
                .setNegativeButton("Cancel", null).show()
        }
    }

    private fun openPantry() {
        interacted()
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { try { Result.success(ServerApi(this@HubActivity).pantry()) } catch (e: Exception) { Result.failure(e) } }
            val data = r.getOrNull() ?: run { toast(r.exceptionOrNull()?.message ?: "Couldn't open the pantry."); return@launch }
            val shop = House.lists.optJSONArray("shopping") ?: JSONArray()
            val onList = (0 until shop.length()).map { shop.getJSONObject(it) }.filter { it.optInt("done") == 0 }
                .map { it.optString("text").lowercase() }.toSet()
            HubPantry(this@HubActivity, data, onList, addItems = { addShopping(it) }, addCustom = { name, cat ->
                lifecycleScope.launch(Dispatchers.IO) { try { ServerApi(this@HubActivity).addPantryItem(name, cat) } catch (_: Exception) { } }
            }).show()
        }
    }

    private fun listItem(id: Int, done: Boolean, delete: Boolean = false) {
        lifecycleScope.launch(Dispatchers.IO) { try { ServerApi(this@HubActivity).listItem(id, done, delete) } catch (_: Exception) { } }
    }

    private fun drawNotes() {
        if (::notesBoard.isInitialized) notesBoard.render(House.notes, person)
        if (!::notesBox.isInitialized) return
        notesBox.removeAllViews()
        val who = person?.lowercase()?.substringBefore(' ')
        val all = (0 until House.notes.length()).map { House.notes.getJSONObject(it) }
        val shown = all.filter { n ->
            val to = n.optString("to_name").lowercase()
            to.isBlank() || who == null || to.substringBefore(' ') == who
        }.sortedByDescending { n -> if (who != null && n.optString("to_name").lowercase().startsWith(who)) 1 else 0 }
        if (shown.isEmpty()) {
            notesBox.addView(tv("No notes. Try “leave a note for everyone: pizza night Friday”.", 15f, Ui.DIM).apply { setPadding(0, dp(8), 0, 0) })
            return
        }
        shown.take(4).forEach { n ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = Ui.round(Ui.SURFACE2, dp(16).toFloat()); setPadding(dp(14), dp(10), dp(8), dp(10))
            }
            val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val meta = listOfNotNull(n.optString("from_name").takeIf { it.isNotBlank() }?.let { "From $it" },
                n.optString("to_name").takeIf { it.isNotBlank() }?.let { "for $it" } ?: "for everyone").joinToString(" · ")
            words.addView(tv(meta, 12f, Ui.ACCENT_SOFT))
            words.addView(tv(n.optString("text"), 17f).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(2), 0, 0) })
            row.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(Ui.iconButton(this, R.drawable.ic_check, "Mark as read", 40, Ui.SURFACE, Ui.TEXT2) {
                row.alpha = 0.4f
                lifecycleScope.launch(Dispatchers.IO) { try { ServerApi(this@HubActivity).noteDone(n.optInt("id")) } catch (_: Exception) { } }
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
            notesBox.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        }
        if (shown.size > 4) notesBox.addView(tv("+ ${shown.size - 4} more — ask Ghost to read them", 13f, Ui.DIM).apply { setPadding(0, dp(6), 0, 0) })
    }

    private fun askNote() = noteComposer(HubComposer.Mode.TYPE)

    // ── notes: type, say, write (pen/finger) ────────────────────────────────
    private fun noteComposer(mode: HubComposer.Mode) {
        interacted()
        // "For" choices: whoever is in front of the tablet and everyone who has left or received notes.
        val names = (listOfNotNull(person?.substringBefore(' ')) + (0 until House.notes.length()).flatMap {
            House.notes.getJSONObject(it).let { n -> listOf(n.optString("from_name"), n.optString("to_name")) }
        }).map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }.take(6)
        HubComposer(this, "Leave a note", forNote = true, names = names, start = mode) { r ->
            lifecycleScope.launch {
                val err = withContext(Dispatchers.IO) {
                    try { ServerApi(this@HubActivity).addNote(r.text, r.to, person ?: "", r.ink, r.color); null } catch (e: Exception) { e.message }
                }
                toast(err ?: "Note left${if (r.to.isBlank()) " for everyone" else " for ${r.to}"}")
            }
        }.show()
    }

    private fun noteDone(id: Int) {
        lifecycleScope.launch(Dispatchers.IO) { try { ServerApi(this@HubActivity).noteDone(id) } catch (_: Exception) { } }
    }

    /** A handwritten note's drawing, cached so the board doesn't fetch it again on every redraw. */
    private fun loadInk(name: String, show: (android.graphics.Bitmap?) -> Unit) {
        inkCache.get(name)?.let { show(it); return }
        lifecycleScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                try { ServerApi(this@HubActivity).noteInk(name).let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) } } catch (_: Exception) { null }
            }
            if (bmp != null) inkCache.put(name, bmp)
            show(bmp)
        }
    }

    /** Pages, Marquee and the headlines follow what child safety allows here. */
    private val childWatch:(ChildSafe.State)->Unit={if(::hubPages.isInitialized)hubPages.childSafety(it)}

    // ── presence & Visual ID ─────────────────────────────────────────────────
    private fun startPresence() {
        if (presence != null || doorHome?.night==true || !HubPrefs.presence(this) || !granted(Manifest.permission.CAMERA)) return
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return
        presence = Presence(this, this, onArrive = { someoneArrived() }, onFace = { identify(it) },
            onPresenceChanged = { value ->
                roomPresent=value
                if(value!=null) { stopPhotos();hubPages.roomPresence(value) }
                applyNight()
            }).also {
            it.recognise = facesOn && HubPrefs.recognise(this)
            it.start { msg -> roomPresent=null;lastSaid.text = msg }
        }
    }

    private fun someoneArrived() {
        lastActivity = android.os.SystemClock.elapsedRealtime()
        stopPhotos()
        awakeUntil = System.currentTimeMillis() + 60_000
        applyNight()
        orb.post { orb.acknowledgeArrival() }
    }

    /** Runs on the camera's worker thread. */
    private fun identify(jpeg: ByteArray) {
        val r = try { ServerApi(this).identify(jpeg) } catch (_: Exception) { return }
        if (r.optBoolean("disabled")) { facesOn = false; presence?.recognise = false; return }
        presence?.known = r.optString("for").isNotBlank()
        val who = r.optString("for").takeIf { it.isNotBlank() } ?: return
        ui.post {
            val changed = !who.equals(person, ignoreCase = true)
            person = who
            personUntil = System.currentTimeMillis() + 5 * 60_000
            personAgenda = r.optJSONArray("agenda") ?: JSONArray()
            val mine = (r.optJSONArray("notes") ?: JSONArray()).let { a ->
                (0 until a.length()).count { a.getJSONObject(it).optString("to_name").isNotBlank() }
            }
            val greet = r.optString("greet")
            greetLbl.text = (greet.ifBlank { "Hi ${who.substringBefore(' ')}" }) +
                    if (mine > 0) "  ·  $mine note${if (mine == 1) "" else "s"} for you" else ""
            greetLbl.visibility = View.VISIBLE
            if (changed) { drawNotes(); HubPrefs.lastDashboard(this)?.let { try { render(JSONObject(it));hubPages.savedHome(true) } catch (_: Exception) { } } }
            if (greet.isNotBlank() && HubPrefs.sayHello(this) && LiveSession.current == null && !isNight())
                speak(greet + if (mine > 0) ". You've got $mine note${if (mine == 1) "" else "s"}." else ".")
        }
    }

    private fun forgetPerson() {
        person = null; personAgenda = JSONArray()
        greetLbl.visibility = View.GONE
        drawNotes()
        HubPrefs.lastDashboard(this)?.let { try { render(JSONObject(it));hubPages.savedHome(true) } catch (_: Exception) { } }
    }

    private fun speak(text: String) {
        val t = tts
        if (t != null) { t.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "greet"); return }
        tts = android.speech.tts.TextToSpeech(this) { ok ->
            if (ok == android.speech.tts.TextToSpeech.SUCCESS) tts?.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "greet")
        }
    }

    // ── photo frame ──────────────────────────────────────────────────────────
    private fun presencePagesActive()=HubPrefs.presence(this) && roomPresent!=null && presence?.fresh==true

    private fun maybeGhostSaver() {
        if(::hubPages.isInitialized && hubPages.mediaBusy){stopGhostSaver();return}
        if(presencePagesActive() || hubPages.onGalaxy || hubNavigation.doorFirst) { stopGhostSaver();return }     // Ghost already has the Galaxy screen
        if(ghostSaver.visibility==View.VISIBLE) return
        val allowed=GhostIdlePolicy.shouldStart(HubPrefs.ghostSaver(this),
            android.os.SystemClock.elapsedRealtime()-lastActivity,HubPrefs.ghostDelay(this),
            LiveSession.current!=null,isNight(),
            banner.visibility==View.VISIBLE || ringCard.visibility==View.VISIBLE || photoLayer.visibility==View.VISIBLE)
        if(allowed) {
            main.visibility=View.INVISIBLE
            hubParticles.visibility=View.INVISIBLE
            ghostSaver.setActive(true)
        }
    }

    private fun stopGhostSaver() {
        if(!::ghostSaver.isInitialized || ghostSaver.visibility!=View.VISIBLE) return
        ghostSaver.setActive(false)
        main.visibility=View.VISIBLE
        hubParticles.visibility=if(embeddedFullscreen || hubNavigation.doorFirst)View.GONE else View.VISIBLE
        lastActivity=android.os.SystemClock.elapsedRealtime()
    }

    private fun maybePhotos() {
        if(hubNavigation.doorFirst)return
        if(::hubPages.isInitialized && hubPages.mediaBusy)return
        if (presencePagesActive() || HubPrefs.ghostSaver(this) || photoLayer.visibility == View.VISIBLE || photoAfterMin <= 0 || !HubPrefs.photoFrame(this)) return
        val idle = android.os.SystemClock.elapsedRealtime() - lastActivity > photoAfterMin * 60_000L
        if (idle && !isNight() && LiveSession.current == null && banner.visibility != View.VISIBLE &&
            ringCard.visibility != View.VISIBLE) startPhotos()
    }

    private fun startPhotos() {
        lifecycleScope.launch {
            if (photoIds.length() == 0 || System.currentTimeMillis() - photoIdsAt > 30 * 60_000L) {
                val r = withContext(Dispatchers.IO) { try { ServerApi(this@HubActivity).photos() } catch (_: Exception) { null } }
                photoIds = r?.optJSONArray("photos") ?: JSONArray()
                photoIdsAt = System.currentTimeMillis()
            }
            if (photoIds.length() == 0) return@launch      // no photo folder set up: stay on the hub
            // A photo fetch may finish after a touch, conversation or mode change.
            if((::hubPages.isInitialized && hubPages.mediaBusy) || presencePagesActive() || HubPrefs.ghostSaver(this@HubActivity) || !HubPrefs.photoFrame(this@HubActivity) ||
                LiveSession.current!=null || isNight() ||
                android.os.SystemClock.elapsedRealtime()-lastActivity<=photoAfterMin*60_000L) return@launch
            photoLayer.visibility = View.VISIBLE
            syncWeatherVisibility()
            ui.removeCallbacks(photoTick)
            photoTick.run()
        }
    }

    private fun syncWeatherVisibility() {
        val covered=(::night.isInitialized && night.visibility==View.VISIBLE) ||
            (::photoLayer.isInitialized && photoLayer.visibility==View.VISIBLE)
        if(::sky.isInitialized)sky.covered=covered
        doorbells.forEach {it.covered=covered}
        if(::hubPages.isInitialized){hubPages.galaxy?.covered=covered;hubPages.ghostPage?.covered=covered;galaxyCameras?.covered=covered;galaxyLists?.covered=covered}
    }

    private fun stopPhotos() {
        stopGhostSaver()
        if (!::photoLayer.isInitialized) return
        ui.removeCallbacks(photoTick)
        if (photoLayer.visibility == View.VISIBLE) {
            photoLayer.visibility = View.GONE
            syncWeatherVisibility()
            lastActivity = android.os.SystemClock.elapsedRealtime()
        }
    }

    private val photoTick = object : Runnable {
        override fun run() {
            if (photoLayer.visibility != View.VISIBLE || photoIds.length() == 0) return
            val n = photoIds.optInt(photoIndex % photoIds.length()); photoIndex++
            val width = maxOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
            lifecycleScope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    try {
                        ServerApi.HTTP.newCall(okhttp3.Request.Builder().url(ServerApi(this@HubActivity).photoUrl(n, width)).build())
                            .execute().use { r -> if (r.isSuccessful) r.body?.bytes()?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) } else null }
                    } catch (_: Exception) { null }
                }
                if (bmp != null && photoLayer.visibility == View.VISIBLE) {
                    val (show, hide) = if (photoShowingA) photoB to photoA else photoA to photoB
                    show.setImageBitmap(bmp)
                    show.animate().alpha(1f).setDuration(1200).start()
                    hide.animate().alpha(0f).setDuration(1200).start()
                    photoShowingA = !photoShowingA
                }
            }
            ui.postDelayed(this, 20_000)
        }
    }

    companion object {
        /** Which page to open: see [HubPageNames]. */
        const val OPEN_PAGE="open_page"
    }
}
