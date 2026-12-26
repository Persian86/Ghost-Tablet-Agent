package com.adam.ghosttablet

import android.app.AlertDialog
import android.content.Context
import android.graphics.Rect
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/** Tablet page shell. One avatar stays attached while its viewport changes size. */
/** The icon shown for a page in the page list, the edge hints and the peek card. */
internal fun hubPageIcon(page:HubNavigation.Page)=when(page) {
    HubNavigation.Page.HOME->R.drawable.ic_house;HubNavigation.Page.GHOST->R.drawable.ic_ghost_line
    HubNavigation.Page.DOOR->R.drawable.ic_bell;HubNavigation.Page.CAMERAS->R.drawable.ic_camera;HubNavigation.Page.ROOMS->R.drawable.ic_layers
    HubNavigation.Page.CALENDAR->R.drawable.ic_calendar
    HubNavigation.Page.MARQUEE->R.drawable.ic_play
    HubNavigation.Page.YOUTUBE->R.drawable.ic_screen_play
    HubNavigation.Page.SPOTIFY->R.drawable.ic_music
    HubNavigation.Page.NOTES->R.drawable.ic_note
    HubNavigation.Page.SHOPPING->R.drawable.ic_cart
    HubNavigation.Page.SECURITY->R.drawable.ic_lock
}
/** How faint the edge hints and page dots sit while nobody is navigating. */
private const val HINT_ALPHA=.55f
private const val DOTS_ALPHA=.5f

internal class HubPages(
    context:Context, private val navigation:HubNavigation,
    dashboard:View, private val bar:LinearLayout, private val ghost:GhostFace,
    private val talk:()->Unit, private val endTalk:()->Unit, private val settings:()->Unit,
    private val camera:(String)->Unit, private val allCameras:()->Unit, private val refreshCameras:()->Unit,
    private val makeTile:(JSONObject)->View, private val interacted:()->Unit, private val homeGhost:View?=null,
    private val utilities:()->Unit={},private val editWidgets:()->Unit={},
    private val people:()->Unit={},private val fires:()->Unit={},
    private val notesPage:View?=null,private val shoppingPage:View?=null,private val calendarPage:HubCalendar?=null,private val securityPage:HubSecurity?=null,
    private val fullscreenChanged:(Boolean)->Unit={},private val openMarquee:()->Unit={},private val retryConnection:()->Unit={},
    /** The Galaxy home screen; without it Home is the classic [dashboard]. */
    val galaxy:HubHome?=null,private val doorPage:View?=null,
    /** With Galaxy on: its own Cameras page, and the margins and buttons it gives to ordinary pages. */
    private val camerasPage:GalaxyPage?=null,private val framed:(View,String)->View={page,_->page},
    /** With Galaxy on: Ghost's own page, instead of [conversation] and the classic character. */
    val ghostPage:GalaxyGhost?=null
):FrameLayout(context) {
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
    private fun label(s:String,size:Float=18f)=Ui.text(context,s,size,Ui.TEXT,Ui.REGULAR)
    private val roomPrefs=context.getSharedPreferences("ghost_hub_rooms",Context.MODE_PRIVATE)
    private var movieFullscreen=false
    /** Ghost is already flying about on the Galaxy screen. */
    val onGalaxy get()=galaxy!=null && navigation.page==HubNavigation.Page.HOME
    private val indicators=HubPageIndicators(context,{select(it)},{swipePage(it)})
    private val health=HubHealthPanel(context,retryConnection,settings)
    private val host=FrameLayout(context)
    private val dock=FrameLayout(context)
    private val childLine=label("",16f)
    // Navigation option F: edge swipes with a peek card, faint edge hints, page dots, a top grab handle.
    private val peekIcon=ImageView(context)
    private val peekTitle=Ui.text(context,"",24f,Ui.TEXT).apply {gravity=Gravity.CENTER}
    private val peek=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;visibility=View.GONE
        background=FrostedUi.glass(context,28);elevation=dp(12).toFloat()
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val leftHint=edgeHint();private val rightHint=edgeHint()
    private val dots=LinearLayout(context).apply {
        orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;alpha=DOTS_ALPHA
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }
    private val pageName=Ui.text(context,"",15f,Ui.TEXT2).apply {
        gravity=Gravity.CENTER;alpha=0f;setPadding(dp(16),dp(6),dp(16),dp(6))
        background=Ui.round(0x99000000.toInt(),dp(16).toFloat())
    }
    private val grab=FrameLayout(context).apply {
        isClickable=true;isFocusable=true;contentDescription="Show all pages. You can also swipe down from the top."
        addView(View(context).apply {background=Ui.round(0x66A39DBB,dp(3).toFloat())},LayoutParams(dp(64),dp(6),Gravity.CENTER))
    }
    private var shownPage:HubNavigation.Page?=null
    private val viewport=FrameLayout(context)
    private val response=HubResponseCard(context) {ghost.attendTo(0f,0f);requestLayout()}
    private val conversationStage=ConversationStage(context,viewport,response) {side->
        if(navigation.page==HubNavigation.Page.GHOST && response.topic!=null)ghost.attendTo(if(side).7f else 0f,if(side)0f else -.6f)
    }
    private val captionBox=LinearLayout(context).apply {orientation=LinearLayout.VERTICAL}
    private val ghostTitle=label("Ghost",24f)
    private val heard=label("",16f)
    private val said=label("Say “Ghost” or tap Talk to begin.",18f)
    private val action=label("Talk to Ghost",18f)
    private val gestures=label("Gestures",18f)
    private val cameraRows=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
    private val roomRows=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
    private val floorPlan=HubFloorPlan(context,settings)
    private val liveCameras=HubLiveCameras(context,request=allCameras)
    private val marquee=HubMarquee(context,openMarquee) {full->
        movieFullscreen=full;indicators.visibility=View.GONE;edgeChrome()
        strip()
        requestLayout()
    }.apply {onPlaybackStarted={if(navigation.talking)endTalk()}}
    private val youtube=HubYouTube(context) {full->
        movieFullscreen=full;indicators.visibility=View.GONE;edgeChrome()
        strip()
        requestLayout()
    }.apply {onPlaybackStarted={if(navigation.talking)endTalk()}}
    val mediaBusy:Boolean get()=(navigation.page==HubNavigation.Page.MARQUEE && marquee.busy) ||
        (navigation.page==HubNavigation.Page.YOUTUBE && youtube.busy)
    /** "Put cat videos on YouTube": open the YouTube page, search, and with [play] start the first video. */
    fun openYouTubePage(query:String="",play:Boolean=false){
        hideNavigation();interacted();navigation.openYouTube();renderPage()
        if(query.isNotBlank())youtube.search(query,play)
    }
    fun youtubeBack()=navigation.page==HubNavigation.Page.YOUTUBE && youtube.back()
    fun openMarqueePage(){hideNavigation();interacted();marquee.openLibrary();navigation.openMarquee();renderPage()}
    val mediaFullscreen:Boolean get()=movieFullscreen
    /** Only cameras on the screen (the bell, or night): no connection strip over them. */
    var camerasOnly=false
        set(value){if(field!=value){field=value;strip()}}
    private fun strip(){health.playback=movieFullscreen || (camerasOnly && navigation.page==HubNavigation.Page.HOME)}
    fun pageNavigationTouch(x:Float,y:Float):Boolean {
        if(indicators.visibility!=View.VISIBLE)return false
        val rect=Rect();return indicators.getGlobalVisibleRect(rect) && rect.contains(x.toInt(),y.toInt())
    }
    fun marqueeBack()=navigation.page==HubNavigation.Page.MARQUEE && marquee.back()
    val preparingMarquee:Boolean get()=marquee.preparing
    fun handleMarqueeVoice(request:MarqueeVoiceBridge.Request) {
        if((!navigation.withGhost && navigation.page!=HubNavigation.Page.MARQUEE) || !navigation.talking){request.fail("Stay on Ghost while requesting tablet playback.");return}
        if(request.args.optString("action")=="open"){
            if(!request.valid()){request.fail("The request ended.");return}
            openMarqueePage();request.finish(JSONObject().put("ok",true));return
        }
        marquee.voiceRequest(request) {navigation.returnToMarquee()}
    }
    fun cancelMarqueeVoice(tokens:List<String>)=marquee.cancelVoice(tokens)
    fun showMarquee(url:String)=marquee.show(url)
    fun marqueeError(text:String)=marquee.error(text)
    private val calendarRows=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
    private val pages=linkedMapOf<HubNavigation.Page,View>()
    private val buttons=linkedMapOf<HubNavigation.Page,TextView>()
    private val drawer=FrameLayout(context).apply {visibility=View.GONE;setBackgroundColor(0x66000000);isClickable=true}
    private var drawerUpY=0f
    val navigationOpen:Boolean get()=drawer.visibility==View.VISIBLE
    private var dashboardData=JSONObject()
    private var selectedRoom:String?=null
    private var openingAll=false
    private var allCameraButton:TextView?=null

    init {
        val column=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
        column.addView(health,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(6)})
        column.addView(host,LinearLayout.LayoutParams(-1,0,1f))
        // No page strip along the bottom: Ghost is the tablet's main screen, so pages change by swiping
        // left/right or from the swipe-down panel. (The strip stays built for accessibility tests only.)
        indicators.visibility=View.GONE
        val slot=bar.indexOfChild(ghost);val params=ghost.layoutParams
        bar.removeView(ghost);bar.addView(dock,slot,params)
        column.addView(bar,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(8) })
        pages[HubNavigation.Page.HOME]=galaxy?.view ?: dashboard
        doorPage?.let {pages[HubNavigation.Page.DOOR]=it}
        // In portrait Home scrolls; keep the single overlaid avatar on its card.
        if(dashboard is ScrollView)dashboard.setOnScrollChangeListener { _,_,_,_,_ ->
            if(navigation.page==HubNavigation.Page.HOME)requestLayout()
        }
        val conversation=LinearLayout(context).apply {
            orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_HORIZONTAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
        }
        ghostTitle.gravity=Gravity.CENTER
        ghostTitle.textSize=18f;ghostTitle.setTextColor(Ui.TEXT2);ghostTitle.setPadding(0,dp(4),0,dp(4))
        conversation.addView(ghostTitle,LinearLayout.LayoutParams(-1,-2))
        conversation.addView(conversationStage,LinearLayout.LayoutParams(-1,0,1f))
        heard.apply { gravity=Gravity.CENTER;maxLines=2;setTextColor(Ui.DIM) }
        said.apply { gravity=Gravity.CENTER;maxLines=3 }
        captionBox.setPadding(dp(14),dp(4),dp(14),dp(4))
        captionBox.background=Ui.round(0x66191a2c,dp(18).toFloat())
        captionBox.addView(heard,LinearLayout.LayoutParams(-1,-2))
        captionBox.addView(said,LinearLayout.LayoutParams(-1,-2))
        captionBox.isClickable=true;captionBox.isFocusable=true;captionBox.contentDescription="Read full current captions"
        captionBox.setOnClickListener {
            AlertDialog.Builder(context).setTitle("Current captions").setMessage(listOf(heard.text,said.text).filter {it.isNotBlank()}.joinToString("\n\n"))
                .setPositiveButton("Close",null).show()
        }
        conversation.addView(captionBox,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(10);topMargin=dp(8)})
        decorate(action) { if(navigation.talking)endTalk() else talk() }
        val actions=LinearLayout(context).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER}
        actions.addView(action,LinearLayout.LayoutParams(-2,dp(52)))
        decorate(gestures) { interacted();ghost.showGestures(gestures) }
        actions.addView(gestures,LinearLayout.LayoutParams(-2,dp(52)).apply {leftMargin=dp(10)})
        conversation.addView(actions,LinearLayout.LayoutParams(-1,-2))
        pages[HubNavigation.Page.GHOST]=ghostPage ?: conversation
        pages[HubNavigation.Page.CAMERAS]=camerasPage ?: liveCameras
        pages[HubNavigation.Page.MARQUEE]=marquee
        pages[HubNavigation.Page.YOUTUBE]=youtube
        pages[HubNavigation.Page.SPOTIFY]=MusicView(context,page=true,close=null)
        pages[HubNavigation.Page.ROOMS]=framed(floorPlan,"rooms")
        pages[HubNavigation.Page.CALENDAR]=calendarPage?.let {framed(it,"calendar")} ?: scroll(calendarRows)
        pages[HubNavigation.Page.NOTES]=notesPage?.let {framed(it,"shopping")} ?: scroll(LinearLayout(context))
        pages[HubNavigation.Page.SHOPPING]=shoppingPage ?: scroll(LinearLayout(context))
        pages[HubNavigation.Page.SECURITY]=securityPage ?: scroll(LinearLayout(context))
        pages.values.forEach { host.addView(it,LayoutParams(-1,-1)) }
        val nav=GridLayout(context).apply {
            columnCount=7;setPadding(dp(5),dp(5),dp(5),dp(5))
            background=FrostedUi.glass(context,24)
        }
        fun navigationParams()=GridLayout.LayoutParams().apply {
            width=0;height=dp(88);columnSpec=GridLayout.spec(GridLayout.UNDEFINED,1f)
            setMargins(dp(2),dp(2),dp(2),dp(2))
        }
        nav.addOnLayoutChangeListener { _,left,_,right,_,_,_,_,_->
            val count=if(right-left<dp(900))4 else 7
            if(nav.columnCount!=count){
                val children=(0 until nav.childCount).map {nav.getChildAt(it)}
                nav.removeAllViews();nav.columnCount=count
                children.forEach {nav.addView(it,navigationParams())}
            }
        }
        (navigation.ring+HubNavigation.Page.SECURITY).forEach { page ->
            val button=label(page.title,14f)
            decorate(button) { select(page) }
            navigationIcon(button,hubPageIcon(page))
            buttons[page]=button
            nav.addView(button,navigationParams())
        }
        nav.addView(label("Settings",14f).also { decorate(it) { hideNavigation();interacted();settings() };navigationIcon(it,R.drawable.ic_settings) },
            navigationParams())
        addView(column,LayoutParams(-1,-1))
        // This is the same GhostFace from the status bar. Never detach it on page switches.
        addView(ghost,LayoutParams(1,1))
        drawer.setOnClickListener {hideNavigation()}
        val panel=LinearLayout(context).apply {orientation=LinearLayout.VERTICAL;background=FrostedUi.glass(context,24);setPadding(dp(12),dp(8),dp(12),dp(12));isClickable=true}
        val header=LinearLayout(context).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        header.addView(label("Pages · swipe up to close",17f).apply {
            setOnTouchListener {v,event->
                when(event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN->drawerUpY=event.y
                    android.view.MotionEvent.ACTION_UP->{if(event.y-drawerUpY < -dp(24))hideNavigation() else v.performClick()}
                };true
            }
            setOnClickListener {hideNavigation()};isFocusable=true;contentDescription="Close page buttons"
        },LinearLayout.LayoutParams(0,dp(48),1f))
        header.addView(label("Close",16f).also {decorate(it){hideNavigation()}},LinearLayout.LayoutParams(dp(80),dp(48)))
        panel.addView(header);panel.addView(nav,LinearLayout.LayoutParams(-1,-2))
        val extra=LinearLayout(context).apply {orientation=LinearLayout.HORIZONTAL}
        extra.addView(label("Music & timers",16f).also {decorate(it){hideNavigation();interacted();utilities()}},LinearLayout.LayoutParams(0,dp(56),1f).apply {setMargins(dp(4),dp(8),dp(4),0)})
        extra.addView(label("Home screen settings",16f).also {decorate(it){hideNavigation();interacted();editWidgets()}},LinearLayout.LayoutParams(0,dp(56),1f).apply {setMargins(dp(4),dp(8),dp(4),0)})
        panel.addView(extra)
        val family=LinearLayout(context).apply {orientation=LinearLayout.HORIZONTAL}
        family.addView(label("📍 Family locations",16f).also {decorate(it){hideNavigation();interacted();people()};it.contentDescription="Family locations: where everyone is, live on a map"},
            LinearLayout.LayoutParams(0,dp(56),1f).apply {setMargins(dp(4),dp(8),dp(4),0)})
        family.addView(label("🔥 Bushfires & warnings",16f).also {decorate(it){hideNavigation();interacted();fires()};it.contentDescription="Bushfires and emergency warnings near home"},
            LinearLayout.LayoutParams(0,dp(56),1f).apply {setMargins(dp(4),dp(8),dp(4),0)})
        panel.addView(family)
        panel.addView(label("Apps & tablet controls",16f).also {decorate(it){
            hideNavigation();interacted()
            // Other apps know nothing of the limit, so while there is one a grown-up opens them.
            if(ChildSafe.state.limited)GrownUpActivity.open(context,"other apps") else (context as? android.app.Activity)?.let {activity->GhostHome.controls(activity)}
        }},LinearLayout.LayoutParams(-1,dp(56)))
        panel.addView(childLine.also {decorate(it){
            hideNavigation();interacted()
            if(ChildSafe.state.level=="PG")Thread {try {ServerApi(context).childEnd()}catch(_:Exception){}}.start() else GrownUpActivity.open(context,"")
        };it.visibility=View.GONE},LinearLayout.LayoutParams(-1,dp(56)).apply {setMargins(dp(4),dp(8),dp(4),0)})
        drawer.addView(panel,LayoutParams(-1,-2,Gravity.TOP).apply {setMargins(dp(8),dp(8),dp(8),0)})
        // Option F: no buttons. Swipe in from either edge (works on every page), the next page peeks in
        // with its name; small dots show where you are; pull down from the top (or tap the handle) for all.
        navigation.ring.forEach {_->dots.addView(View(context),LinearLayout.LayoutParams(dp(8),dp(8)).apply {setMargins(dp(4),0,dp(4),0)})}
        addView(leftHint,LayoutParams(dp(84),-2,Gravity.START or Gravity.CENTER_VERTICAL))
        addView(rightHint,LayoutParams(dp(84),-2,Gravity.END or Gravity.CENTER_VERTICAL))
        addView(dots,LayoutParams(-2,dp(12),Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {bottomMargin=dp(10)})
        addView(pageName,LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {bottomMargin=dp(30)})
        grab.setOnClickListener {interacted();showNavigation()}
        addView(grab,LayoutParams(dp(120),dp(28),Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        peek.addView(peekIcon,LinearLayout.LayoutParams(dp(56),dp(56)).apply {bottomMargin=dp(14)})
        peek.addView(peekTitle,LinearLayout.LayoutParams(-1,-2))
        addView(peek,LayoutParams(dp(PEEK_WIDTH),-1).apply {setMargins(0,dp(24),0,dp(24))})
        addView(drawer,LayoutParams(-1,-1))
        updateCameras(emptyList(),null)
        drawRooms();drawCalendar();renderPage()
    }

    private fun showChildLine() {
        val line=ChildSafe.line(ChildSafe.state,System.currentTimeMillis())
        childLine.text=line;childLine.visibility=if(line.isEmpty())View.GONE else View.VISIBLE
    }
    fun childSafety(s:ChildSafe.State) {showChildLine();marquee.childSafety(s);youtube.childSafety(s)}
    fun swapFloorPlan()=floorPlan.swap()
    fun pauseEmbeddedPages(){floorPlan.setActive(false);liveCameras.setActive(false);marquee.setActive(false);youtube.setActive(false)}
    fun launcherHome(hasSession:Boolean) {navigation.home(hasSession);hideNavigation();interacted();renderPage()}
    fun showNavigation() {interacted();showChildLine();drawer.visibility=View.VISIBLE;drawer.bringToFront();drawer.announceForAccessibility("Page buttons")}
    fun hideNavigation():Boolean {val open=navigationOpen;drawer.visibility=View.GONE;return open}
    fun returnHomeIfIdle(elapsed:Long,seconds:Int) {if(navigation.idle(elapsed,seconds,mediaBusy)){hideNavigation();renderPage()}}
    fun swipePage(direction:Int) {
        if(direction==0 || navigationOpen)return
        navigation.swipe(direction);hideNavigation();interacted();renderPage()
        if(navigation.page==HubNavigation.Page.CAMERAS)refreshCameras()
    }
    private fun attachedToPages(view:View?):Boolean {
        var parent=view?.parent
        while(parent!=null){if(parent===this)return true;parent=parent.parent}
        return false
    }

    private fun edgeHint()=Ui.text(context,"",13f,Ui.TEXT2).apply {
        gravity=Gravity.CENTER;alpha=0f;compoundDrawablePadding=dp(6)
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private fun iconOf(page:HubNavigation.Page,size:Int,tint:Int)=context.getDrawable(hubPageIcon(page))?.mutate()?.apply {
        setTint(tint);setBounds(0,0,dp(size),dp(size))
    }

    /** Follow an edge drag: the page in [direction] slides in from that side by [distance] px. */
    fun peek(direction:Int,distance:Float) {
        if(navigationOpen || movieFullscreen)return
        val next=navigation.neighbour(direction)
        val width=dp(PEEK_WIDTH).toFloat()
        if(peek.visibility!=View.VISIBLE || peekTitle.text!=next.title) {
            peekTitle.text=next.title
            peekIcon.setImageDrawable(context.getDrawable(hubPageIcon(next))?.mutate()?.apply {setTint(Ui.ACCENT_SOFT)})
            (peek.layoutParams as LayoutParams).gravity=if(direction<0)Gravity.END else Gravity.START
            peek.animate().cancel();peek.alpha=1f;peek.visibility=View.VISIBLE;peek.bringToFront();peek.requestLayout()
            leftHint.animate().alpha(0f).setDuration(120).start();rightHint.animate().alpha(0f).setDuration(120).start()
        }
        val shown=distance.coerceIn(0f,width)
        peek.translationX=if(direction<0)width-shown else shown-width
    }

    /** The finger lifted: change page if [commit], otherwise slide the peek back out. */
    fun endPeek(direction:Int,commit:Boolean) {
        if(peek.visibility!=View.VISIBLE){if(commit)swipePage(direction);return}
        val width=dp(PEEK_WIDTH).toFloat()
        if(commit) {
            peek.animate().translationX(0f).setDuration(110).withEndAction {
                swipePage(direction)
                peek.animate().alpha(0f).setDuration(220).withEndAction {peek.visibility=View.GONE;peek.alpha=1f}.start()
            }.start()
        } else {
            peek.animate().translationX(if(direction<0)width else -width).setDuration(180).withEndAction {peek.visibility=View.GONE}.start()
        }
    }

    /** Dots, hints and handle follow the page; hidden while a film plays full screen. */
    private fun edgeChrome() {
        val hidden=movieFullscreen || (navigation.doorFirst && navigation.page==HubNavigation.Page.HOME)
        dots.visibility=if(hidden)View.GONE else View.VISIBLE
        grab.visibility=if(hidden)View.GONE else View.VISIBLE
        if(hidden){leftHint.alpha=0f;rightHint.alpha=0f;pageName.alpha=0f;return}
        val current=navigation.page
        navigation.ring.forEachIndexed {i,page->
            val dot=dots.getChildAt(i) ?: return@forEachIndexed
            val on=page==current
            dot.background=Ui.round(if(on)Ui.ACCENT_SOFT else 0xFF33333B.toInt(),dp(4).toFloat())
            (dot.layoutParams as LinearLayout.LayoutParams).width=dp(if(on)22 else 8)
        }
        dots.requestLayout()
        val back=navigation.neighbour(1);val forward=navigation.neighbour(-1)
        leftHint.text="‹ ${back.title}";leftHint.setCompoundDrawables(null,iconOf(back,26,Ui.TEXT2),null,null)
        rightHint.text="${forward.title} ›";rightHint.setCompoundDrawables(null,iconOf(forward,26,Ui.TEXT2),null,null)
        if(shownPage!=current) {
            shownPage=current
            // Briefly say where you are and what's either side, then get out of the way.
            pageName.text=current.title
            listOf(pageName to 1f,leftHint to HINT_ALPHA,rightHint to HINT_ALPHA).forEach {(v,a)->
                v.animate().cancel();v.alpha=a
                v.animate().alpha(0f).setStartDelay(2200).setDuration(600).start()
            }
            announceForAccessibility(current.title)
        }
    }
    private fun navigationIcon(view:TextView,res:Int) {
        val icon=context.getDrawable(res)?.mutate() ?: return
        icon.setTint(Ui.TEXT2);icon.setBounds(0,0,dp(23),dp(23))
        view.setCompoundDrawables(null,icon,null,null);view.compoundDrawablePadding=dp(4)
        view.background=FrostedUi.glass(context,17)
    }
    private fun decorate(view:TextView,clicked:()->Unit) {
        view.gravity=Gravity.CENTER;view.minHeight=dp(48);view.isClickable=true;view.isFocusable=true
        view.setPadding(dp(10),dp(8),dp(10),dp(8))
        view.background=Ui.round(Ui.SURFACE2,dp(16).toFloat())
        view.setOnClickListener { clicked() }
    }
    private fun scroll(content:LinearLayout)=ScrollView(context).apply {
        isFillViewport=true;content.setPadding(dp(16),dp(12),dp(16),dp(12));addView(content)
    }
    private fun heading(content:LinearLayout,title:String,description:String) {
        content.addView(label(title,28f))
        content.addView(label(description,15f).apply { setTextColor(Ui.DIM);setPadding(0,dp(6),0,dp(16)) })
    }
    /** Somebody asked Ghost for this page, so it stays when he has finished talking. */
    fun asked(page:HubNavigation.Page)=select(page,true)
    fun select(page:HubNavigation.Page,asked:Boolean=false) {
        val alreadyCameras=navigation.page==HubNavigation.Page.CAMERAS
        hideNavigation();interacted();if(asked)navigation.asked(page) else navigation.select(page);renderPage()
        if(page==HubNavigation.Page.CAMERAS) {refreshCameras();if(alreadyCameras)liveCameras.reload()}
    }
    private fun renderPage() {
        health.page(navigation.page==HubNavigation.Page.HOME)
        strip()
        indicators.show(navigation.page)
        pages.forEach { (page,view)->view.visibility=if(page==navigation.page)View.VISIBLE else View.GONE }
        // Home keeps its space for the dashboard; talk still opens the full Ghost page.
        bar.visibility=View.GONE
        updateCaptions()
        if(!CompanionPrefs.cards(context))response.clear()
        val floorPlanPage=navigation.page==HubNavigation.Page.ROOMS
        val cameraPage=navigation.page==HubNavigation.Page.CAMERAS
        val mediaPage=navigation.page==HubNavigation.Page.MARQUEE
        val youtubePage=navigation.page==HubNavigation.Page.YOUTUBE
        val planning=galaxy!=null && navigation.page in setOf(HubNavigation.Page.SHOPPING,HubNavigation.Page.NOTES,HubNavigation.Page.CALENDAR)
        fullscreenChanged(planning || floorPlanPage || cameraPage || mediaPage || youtubePage || navigation.page==HubNavigation.Page.SPOTIFY || navigation.page==HubNavigation.Page.DOOR || navigation.withGhost)
        floorPlan.setActive(floorPlanPage)
        liveCameras.setActive(cameraPage && camerasPage==null)
        marquee.setActive(mediaPage,navigation.talking && navigation.withGhost)
        youtube.setActive(youtubePage)
        ghost.visibility=View.VISIBLE
        edgeChrome()
        listOf(leftHint,rightHint,dots,pageName,grab).forEach {it.bringToFront()}
        if(peek.visibility==View.VISIBLE)peek.bringToFront()
        if(navigationOpen)drawer.bringToFront()
        if(navigation.page==HubNavigation.Page.CALENDAR)calendarPage?.refresh()
        if(navigation.page==HubNavigation.Page.SECURITY)securityPage?.refresh()
        buttons.forEach { (page,view)->
            view.isSelected=page==navigation.page
            view.setTextColor(if(view.isSelected)Ui.ACCENT_SOFT else Ui.TEXT)
            view.background=FrostedUi.glass(context,17,view.isSelected)
            view.compoundDrawables[1]?.setTint(if(view.isSelected)Ui.ACCENT_SOFT else Ui.TEXT2)
            view.contentDescription=page.title+if(view.isSelected)", selected" else ", open page"
        }
        requestLayout()
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        super.onSizeChanged(w,h,oldw,oldh);updateCaptions()
        // Android's back gesture also lives on the side edges. Claim a band in the middle of each edge
        // (Android allows up to 200dp per edge) so a page swipe there isn't taken as "back".
        if(android.os.Build.VERSION.SDK_INT>=29 && w>0 && h>0) {
            val band=dp(EDGE_BAND);val tall=dp(200).coerceAtMost(h);val top=(h-tall)/2
            systemGestureExclusionRects=listOf(Rect(0,top,band,top+tall),Rect(w-band,top,w,top+tall))
        }
    }
    override fun onLayout(changed:Boolean,left:Int,top:Int,right:Int,bottom:Int) {
        super.onLayout(changed,left,top,right,bottom)
        val target=when(navigation.page) {
            HubNavigation.Page.GHOST->if(ghostPage==null)viewport else dock
            HubNavigation.Page.HOME->if(attachedToPages(homeGhost))homeGhost!! else dock
            else->dock
        }
        ghost.visibility=if((navigation.page!=HubNavigation.Page.GHOST || ghostPage!=null) && (navigation.page!=HubNavigation.Page.HOME || !attachedToPages(homeGhost)))View.GONE else View.VISIBLE
        val bounds=Rect(0,0,target.width,target.height)
        offsetDescendantRectToMyCoords(target,bounds)
        // Keep FrameLayout's next pass at the real size too, avoiding a 1px
        // intermediate layout that would hide/recreate the avatar texture.
        (ghost.layoutParams as LayoutParams).apply {
            width=bounds.width();height=bounds.height();leftMargin=bounds.left;topMargin=bounds.top
            gravity=Gravity.TOP or Gravity.LEFT
        }
        ghost.measure(View.MeasureSpec.makeMeasureSpec(bounds.width(),View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(bounds.height(),View.MeasureSpec.EXACTLY))
        ghost.layout(bounds.left,bounds.top,bounds.right,bounds.bottom)
    }
    fun voice(state:String) {
        val wasTalking=navigation.talking
        val started=navigation.voice(state)
        if(started) { hideNavigation();heard.text="";said.text="";response.clear() }
        if(wasTalking && !navigation.talking && navigation.page==HubNavigation.Page.GHOST) { heard.text="";said.text="Say “Ghost” to talk." }
        if(started || (wasTalking && !navigation.talking))interacted()
        ghostTitle.text=when(state) {
            "connecting"->"Go ahead — Ghost is listening…";"listening"->"Ghost is listening";"thinking","processing"->"Ghost is thinking"
            "speaking"->"Ghost is speaking";else->"Ghost"
        }
        gestures.visibility=if(navigation.talking)View.GONE else View.VISIBLE
        action.text=if(navigation.talking)"End conversation" else "Talk to Ghost"
        ghost.contentDescription=if(navigation.talking)"Ghost — tap to end the conversation" else "Ghost — tap to talk"
        galaxy?.voice(state);ghostPage?.voice(state)
        renderPage()
        if(wasTalking && !navigation.talking)marquee.voiceEnded()
    }
    /** "Hey Ghost" was heard: show him, unless he's on the screen already. */
    fun conversation(){if(galaxy==null)select(HubNavigation.Page.GHOST) else if(!onGalaxy && navigation.page!=HubNavigation.Page.GHOST)select(HubNavigation.Page.HOME)}
    fun loud(level:Float){galaxy?.loud(level);ghostPage?.loud(level)}
    fun roomPresence(present:Boolean?) {
        if(navigation.presence(present,mediaBusy)) {
            if(present==false) { heard.text="";said.text="Say “Ghost” to talk." }
            interacted();renderPage()
        }
    }
    private fun updateCaptions() {
        val show=CompanionPrefs.captions(context)
        heard.visibility=if(show && heard.text.isNotBlank())View.VISIBLE else View.GONE
        said.visibility=if(show && said.text.isNotBlank())View.VISIBLE else View.GONE
        captionBox.visibility=if(show && (heard.text.isNotBlank() || said.text.isNotBlank()))View.VISIBLE else View.GONE
        val lines=ConversationLayout.captionLines((height/resources.displayMetrics.density).toInt(),resources.configuration.fontScale)
        if(heard.maxLines!=1)heard.maxLines=1
        if(said.maxLines!=lines)said.maxLines=lines
        heard.ellipsize=android.text.TextUtils.TruncateAt.END;said.ellipsize=android.text.TextUtils.TruncateAt.END
    }
    fun heard(text:String){
        heard.text="You: $text";updateCaptions();ghost.acknowledgeSpeech()
        val topic=ResponseTopic.from(text)
        galaxyWords(text)
        when(topic) {
            ResponseTopic.Topic.WEATHER->galaxy?.focus("weather");ResponseTopic.Topic.TIMERS->galaxy?.focus("timer")
            ResponseTopic.Topic.CALENDAR->galaxy?.focus("calendar");null->{}
        }
        if(topic!=null && CompanionPrefs.cards(context) && navigation.page==HubNavigation.Page.GHOST){
            response.focus(topic);ghost.attendTo(if(conversationStage.sideBySide).7f else 0f,if(conversationStage.sideBySide)0f else -.6f)
        }else if(topic==null){response.clear();ghost.attendTo(0f,0f)}
    }
    fun linkChanged(up:Boolean){response.link(up)}
    fun connectionHealth(value:ConnectionHealth){health.connection(value)}
    fun savedHome(value:Boolean){health.home(value)}
    fun actionFeedback(){health.render()}
    fun timersChanged(){response.timersChanged()}
    fun said(text:String){said.text=text;updateCaptions();galaxyWords(text)}
    private fun galaxyWords(text:String){if(CompanionPrefs.captions(context)){galaxy?.say(text);ghostPage?.say(text)}}
    fun updateDashboard(data:JSONObject){dashboardData=data;galaxy?.data(data);response.update(data);drawCalendar();drawRooms()}
    fun showLiveCameras(path:String){liveCameras.show(path)}
    fun cameraError(text:String){liveCameras.error(text)}
    fun cameraLoading(loading:Boolean) {
        if(loading)liveCameras.loading()
        openingAll=loading
        allCameraButton?.apply {
            text=if(loading)"Opening live cameras…" else "View all cameras live"
            isEnabled=!loading;alpha=if(loading).6f else 1f
        }
    }
    fun updateCameras(names:List<String>,available:Boolean?) {
        galaxy?.cameras(if(available==true)names.size else null)
        cameraRows.removeAllViews();heading(cameraRows,"Cameras","Open all live feeds or choose a camera below. Swipe Ghost to change pages.")
        if(names.isEmpty())cameraRows.addView(label(when(available){true->"No cameras configured on Ghost Server.";false->"Couldn’t load cameras. Check Ghost Server and refresh.";else->"Loading cameras…"}))
        allCameraButton=label("View all cameras live",20f).also { decorate(it) { interacted();allCameras() } }
        cameraRows.addView(allCameraButton,LinearLayout.LayoutParams(-1,dp(64)).apply { bottomMargin=dp(12) })
        cameraLoading(openingAll)
        names.forEach { name ->
            cameraRows.addView(label(name,21f).also { decorate(it) { interacted();camera(name) } },
                LinearLayout.LayoutParams(-1,dp(72)).apply { bottomMargin=dp(10) })
        }
        cameraRows.addView(label("Refresh cameras",16f).also { decorate(it) { refreshCameras() } },LinearLayout.LayoutParams(-1,dp(52)))
    }
    private fun drawCalendar() {
        calendarRows.removeAllViews();heading(calendarRows,"Calendar","Your household’s upcoming plans")
        val calendar=dashboardData.optJSONObject("calendar")
        if(calendar?.optBoolean("connected")!=true) {
            calendarRows.addView(label("Connect your calendar on the Ghost Server admin page."));return
        }
        for((key,title) in listOf("today" to "Today","tomorrow" to "Tomorrow")) {
            calendarRows.addView(label(title,22f).apply { setPadding(0,dp(12),0,dp(8)) })
            val events=calendar.optJSONArray(key) ?: JSONArray()
            if(events.length()==0)calendarRows.addView(label("Nothing scheduled",17f).apply { setTextColor(Ui.DIM) })
            for(i in 0 until events.length()) {
                val event=events.optJSONObject(i) ?: continue
                calendarRows.addView(label("${event.optString("time")}  ·  ${event.optString("title")}",21f).apply {
                    setPadding(dp(14),dp(16),dp(14),dp(16));background=Ui.round(Ui.SURFACE,dp(16).toFloat())
                },LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(8) })
            }
        }
    }
    private fun room(tile:JSONObject)=roomPrefs.getString(tile.optString("entity_id"),"").orEmpty().ifBlank { "Unassigned" }
    private fun drawRooms() {
        roomRows.removeAllViews();heading(roomRows,"Rooms","Your Home Assistant controls. Hold a control to assign its room on this tablet.")
        val home=dashboardData.optJSONObject("home")
        if(home?.optBoolean("connected")!=true) { roomRows.addView(label("Connect Home Assistant on the Ghost Server admin page."));return }
        val raw=home.optJSONArray("tiles") ?: JSONArray()
        val controls=(0 until raw.length()).mapNotNull { raw.optJSONObject(it) }
        val rooms=controls.map { room(it) }.distinct().sorted()
        if(selectedRoom !in rooms)selectedRoom=null
        val filter=LinearLayout(context).apply { orientation=LinearLayout.HORIZONTAL }
        for(name in listOf<String?>(null)+rooms) {
            filter.addView(label(name ?: "All rooms",16f).also { button ->
                decorate(button) { selectedRoom=name;drawRooms() }
                if(name==selectedRoom)button.setTextColor(Ui.ACCENT_SOFT)
            },LinearLayout.LayoutParams(-2,dp(52)).apply { rightMargin=dp(8) })
        }
        roomRows.addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled=false;addView(filter) })
        if(controls.isEmpty())roomRows.addView(label("Add tablet controls on the Ghost Server admin page."))
        for(name in rooms.filter { selectedRoom==null || selectedRoom==it }) {
            roomRows.addView(label(name,22f).apply { setPadding(0,dp(20),0,dp(8)) })
            controls.filter { room(it)==name }.forEach { control ->
                val view=makeTile(control)
                view.setOnLongClickListener { interacted();assignRoom(control,rooms);true }
                roomRows.addView(view,LinearLayout.LayoutParams(-1,dp(84)).apply { bottomMargin=dp(10) })
            }
        }
    }
    private fun assignRoom(tile:JSONObject,rooms:List<String>) {
        val choices=listOf("Unassigned")+rooms.filter { it!="Unassigned" }+"Add a room…"
        fun save(name:String) {
            val cleaned=name.trim().replace(Regex("\\s+")," ").take(60)
            roomPrefs.edit().putString(tile.optString("entity_id"),if(cleaned=="Unassigned")"" else cleaned).apply()
            drawRooms()
        }
        AlertDialog.Builder(context).setTitle("Room for ${tile.optString("name")}")
            .setItems(choices.toTypedArray()) { _,index ->
                if(index==choices.lastIndex) {
                    val input=EditText(context).apply { hint="Room name";maxLines=1;filters=arrayOf(InputFilter.LengthFilter(60)) }
                    AlertDialog.Builder(context).setTitle("Add a room").setView(input)
                        .setPositiveButton("Save") { _,_->if(input.text.toString().isNotBlank())save(input.text.toString()) }
                        .setNegativeButton("Cancel",null).show()
                } else save(choices[index])
            }.setNegativeButton("Cancel",null).show()
    }
}

/** Width of the card that slides in from an edge, and of the edge band that starts a page swipe. */
internal const val PEEK_WIDTH=300
internal const val EDGE_BAND=36
