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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/** Tablet page shell. One avatar stays attached while its viewport changes size. */
/** How faint the corner ⌂ ☰ buttons are until touched. */
private const val QUIET_ALPHA=.32f

internal class HubPages(
    context:Context, private val navigation:HubNavigation,
    dashboard:View, private val bar:LinearLayout, private val ghost:GhostFace,
    private val talk:()->Unit, private val endTalk:()->Unit, private val settings:()->Unit,
    private val camera:(String)->Unit, private val allCameras:()->Unit, private val refreshCameras:()->Unit,
    private val makeTile:(JSONObject)->View, private val interacted:()->Unit, private val homeGhost:View?=null,
    private val utilities:()->Unit={},private val editWidgets:()->Unit={},
    private val people:()->Unit={},private val fires:()->Unit={},
    private val notesPage:View?=null,private val shoppingPage:View?=null,private val calendarPage:HubCalendar?=null,
    private val fullscreenChanged:(Boolean)->Unit={},private val openMarquee:()->Unit={},private val retryConnection:()->Unit={}
):FrameLayout(context) {
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
    private fun label(s:String,size:Float=18f)=Ui.text(context,s,size,Ui.TEXT,Ui.REGULAR)
    private val roomPrefs=context.getSharedPreferences("ghost_hub_rooms",Context.MODE_PRIVATE)
    private var movieFullscreen=false
    private val indicators=HubPageIndicators(context,{select(it)},{swipePage(it)})
    private val health=HubHealthPanel(context,retryConnection,settings)
    private val host=FrameLayout(context)
    private val dock=FrameLayout(context)
    private val quietNav=LinearLayout(context).apply {orientation=LinearLayout.HORIZONTAL;alpha=QUIET_ALPHA;setPadding(dp(3),dp(3),dp(3),dp(3))
        background=Ui.round(0x33000000,dp(25).toFloat())}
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
    private val liveCameras=HubLiveCameras(context,allCameras)
    private val marquee=HubMarquee(context,openMarquee) {full->
        movieFullscreen=full;indicators.visibility=View.GONE;quietNav.visibility=if(full || navigation.page==HubNavigation.Page.HOME)View.GONE else View.VISIBLE
        health.playback=full
        requestLayout()
    }.apply {onPlaybackStarted={if(navigation.talking)endTalk()}}
    val mediaBusy:Boolean get()=navigation.page==HubNavigation.Page.MARQUEE && marquee.busy
    fun openMarqueePage(){hideNavigation();interacted();marquee.openLibrary();navigation.openMarquee();renderPage()}
    val mediaFullscreen:Boolean get()=movieFullscreen
    fun pageNavigationTouch(x:Float,y:Float):Boolean {
        if(indicators.visibility!=View.VISIBLE)return false
        val rect=Rect();return indicators.getGlobalVisibleRect(rect) && rect.contains(x.toInt(),y.toInt())
    }
    fun marqueeBack()=navigation.page==HubNavigation.Page.MARQUEE && marquee.back()
    val preparingMarquee:Boolean get()=marquee.preparing
    fun handleMarqueeVoice(request:MarqueeVoiceBridge.Request) {
        if(navigation.page !in setOf(HubNavigation.Page.GHOST,HubNavigation.Page.MARQUEE) || !navigation.talking){request.fail("Stay on Ghost while requesting tablet playback.");return}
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
        pages[HubNavigation.Page.HOME]=dashboard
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
        pages[HubNavigation.Page.GHOST]=conversation
        pages[HubNavigation.Page.CAMERAS]=liveCameras
        pages[HubNavigation.Page.MARQUEE]=marquee
        pages[HubNavigation.Page.ROOMS]=floorPlan
        pages[HubNavigation.Page.CALENDAR]=calendarPage ?: scroll(calendarRows)
        pages[HubNavigation.Page.NOTES]=notesPage ?: scroll(LinearLayout(context))
        pages[HubNavigation.Page.SHOPPING]=shoppingPage ?: scroll(LinearLayout(context))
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
        HubNavigation.Page.values().forEach { page ->
            val button=label(page.title,14f)
            decorate(button) { select(page) }
            val icon=when(page) {
                HubNavigation.Page.HOME->R.drawable.ic_house;HubNavigation.Page.GHOST->R.drawable.ic_ghost_line
                HubNavigation.Page.CAMERAS->R.drawable.ic_camera;HubNavigation.Page.ROOMS->R.drawable.ic_layers
                HubNavigation.Page.CALENDAR->R.drawable.ic_calendar
                HubNavigation.Page.MARQUEE->R.drawable.ic_play
                HubNavigation.Page.NOTES->R.drawable.ic_note
                HubNavigation.Page.SHOPPING->R.drawable.ic_cart
            }
            navigationIcon(button,icon)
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
        extra.addView(label("Edit Home widgets",16f).also {decorate(it){hideNavigation();interacted();editWidgets()}},LinearLayout.LayoutParams(0,dp(56),1f).apply {setMargins(dp(4),dp(8),dp(4),0)})
        panel.addView(extra)
        val family=LinearLayout(context).apply {orientation=LinearLayout.HORIZONTAL}
        family.addView(label("📍 Family locations",16f).also {decorate(it){hideNavigation();interacted();people()};it.contentDescription="Family locations: where everyone is, live on a map"},
            LinearLayout.LayoutParams(0,dp(56),1f).apply {setMargins(dp(4),dp(8),dp(4),0)})
        family.addView(label("🔥 Bushfires & warnings",16f).also {decorate(it){hideNavigation();interacted();fires()};it.contentDescription="Bushfires and emergency warnings near home"},
            LinearLayout.LayoutParams(0,dp(56),1f).apply {setMargins(dp(4),dp(8),dp(4),0)})
        panel.addView(family)
        panel.addView(label("Apps & tablet controls",16f).also {decorate(it){
            hideNavigation();interacted();(context as? android.app.Activity)?.let {activity->GhostHome.controls(activity)}
        }},LinearLayout.LayoutParams(-1,dp(56)))
        drawer.addView(panel,LayoutParams(-1,-2,Gravity.TOP).apply {setMargins(dp(8),dp(8),dp(8),0)})
        // A small, quiet way out of every page (Home Assistant and Marquee take the swipes): ⌂ goes Home,
        // ☰ opens all the pages. Faint until touched, so it doesn't draw the eye.
        quietNav.addView(quietButton("⌂","Go to Home") {select(HubNavigation.Page.HOME)},LinearLayout.LayoutParams(dp(44),dp(44)))
        quietNav.addView(quietButton("☰","Show all pages") {showNavigation()},LinearLayout.LayoutParams(dp(44),dp(44)).apply {leftMargin=dp(2)})
        addView(quietNav,LayoutParams(-2,-2,Gravity.TOP or Gravity.START).apply {setMargins(dp(6),dp(6),0,0)})
        addView(drawer,LayoutParams(-1,-1))
        updateCameras(emptyList(),null)
        drawRooms();drawCalendar();renderPage()
    }

    fun pauseEmbeddedPages(){floorPlan.setActive(false);liveCameras.setActive(false);marquee.setActive(false)}
    fun launcherHome(hasSession:Boolean) {navigation.home(hasSession);hideNavigation();interacted();renderPage()}
    fun showNavigation() {interacted();drawer.visibility=View.VISIBLE;drawer.bringToFront();drawer.announceForAccessibility("Page buttons")}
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

    private fun quietButton(text:String,description:String,click:()->Unit)=Ui.text(context,text,20f,Ui.TEXT).apply {
        gravity=Gravity.CENTER;isClickable=true;isFocusable=true;contentDescription=description
        setOnTouchListener {_,e->
            when(e.actionMasked){android.view.MotionEvent.ACTION_DOWN->quietNav.animate().alpha(1f).setDuration(80).start()
                android.view.MotionEvent.ACTION_UP,android.view.MotionEvent.ACTION_CANCEL->quietNav.animate().alpha(QUIET_ALPHA).setStartDelay(1200).setDuration(400).start()}
            false
        }
        setOnClickListener {interacted();click()}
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
    fun select(page:HubNavigation.Page) {
        val alreadyCameras=navigation.page==HubNavigation.Page.CAMERAS
        hideNavigation();interacted();navigation.select(page);renderPage()
        if(page==HubNavigation.Page.CAMERAS) {refreshCameras();if(alreadyCameras)liveCameras.reload()}
    }
    private fun renderPage() {
        health.page(navigation.page==HubNavigation.Page.HOME)
        indicators.show(navigation.page)
        pages.forEach { (page,view)->view.visibility=if(page==navigation.page)View.VISIBLE else View.GONE }
        // Home keeps its space for the dashboard; talk still opens the full Ghost page.
        bar.visibility=View.GONE
        updateCaptions()
        if(!CompanionPrefs.cards(context))response.clear()
        val floorPlanPage=navigation.page==HubNavigation.Page.ROOMS
        val cameraPage=navigation.page==HubNavigation.Page.CAMERAS
        val mediaPage=navigation.page==HubNavigation.Page.MARQUEE
        fullscreenChanged(floorPlanPage || cameraPage || mediaPage || navigation.page==HubNavigation.Page.GHOST)
        floorPlan.setActive(floorPlanPage)
        liveCameras.setActive(cameraPage)
        marquee.setActive(mediaPage,navigation.talking && navigation.page==HubNavigation.Page.GHOST)
        ghost.visibility=View.VISIBLE
        quietNav.visibility=if(navigation.page==HubNavigation.Page.HOME || movieFullscreen)View.GONE else View.VISIBLE
        quietNav.bringToFront();if(navigationOpen)drawer.bringToFront()
        if(navigation.page==HubNavigation.Page.CALENDAR)calendarPage?.refresh()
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
    }
    override fun onLayout(changed:Boolean,left:Int,top:Int,right:Int,bottom:Int) {
        super.onLayout(changed,left,top,right,bottom)
        val target=when(navigation.page) {
            HubNavigation.Page.GHOST->viewport
            HubNavigation.Page.HOME->if(attachedToPages(homeGhost))homeGhost!! else dock
            else->dock
        }
        ghost.visibility=if(navigation.page !in setOf(HubNavigation.Page.HOME,HubNavigation.Page.GHOST) || (navigation.page==HubNavigation.Page.HOME && !attachedToPages(homeGhost)))View.GONE else View.VISIBLE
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
            "connecting"->"Connecting to Ghost…";"listening"->"Ghost is listening";"thinking","processing"->"Ghost is thinking"
            "speaking"->"Ghost is speaking";else->"Ghost"
        }
        gestures.visibility=if(navigation.talking)View.GONE else View.VISIBLE
        action.text=if(navigation.talking)"End conversation" else "Talk to Ghost"
        ghost.contentDescription=if(navigation.talking)"Ghost — tap to end the conversation" else "Ghost — tap to talk"
        renderPage()
        if(wasTalking && !navigation.talking)marquee.voiceEnded()
    }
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
        if(topic!=null && CompanionPrefs.cards(context) && navigation.page==HubNavigation.Page.GHOST){
            response.focus(topic);ghost.attendTo(if(conversationStage.sideBySide).7f else 0f,if(conversationStage.sideBySide)0f else -.6f)
        }else if(topic==null){response.clear();ghost.attendTo(0f,0f)}
    }
    fun linkChanged(up:Boolean){response.link(up)}
    fun connectionHealth(value:ConnectionHealth){health.connection(value)}
    fun savedHome(value:Boolean){health.home(value)}
    fun actionFeedback(){health.render()}
    fun timersChanged(){response.timersChanged()}
    fun said(text:String){said.text=text;updateCaptions()}
    fun updateDashboard(data:JSONObject){dashboardData=data;response.update(data);drawCalendar();drawRooms()}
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
