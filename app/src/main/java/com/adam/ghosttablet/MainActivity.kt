package com.adam.ghosttablet

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.method.LinkMovementMethod
import android.text.util.Linkify
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min

/**
 * The phone's Ghost screen.
 *   • Not paired → server address + 6-digit code from the Ghost Server admin page.
 *   • Paired → the orb (tap to talk, tap again to stop), a running transcript,
 *     and a text box that chats through Ghost Server (Claude) when you can't talk.
 * Hands-free: say "Hey Ghost" any time (screen off is fine) once the wake word
 * is on. Long-pressing the home button / assistant gesture also works if Ghost
 * is set as the phone's assistant app.
 */
class MainActivity : AppCompatActivity() {

    private val BG = Color.parseColor("#07060D")
    private val PANEL = Color.parseColor("#14111F")
    private val ACCENT = Ui.ACCENT
    private val TEXT = Color.parseColor("#E6E0FF")
    private val DIM = Color.parseColor("#8A82A8")

    private lateinit var orb: GhostFace
    private lateinit var stateLabel: TextView
    private lateinit var linkLabel: TextView
    private lateinit var log: LinearLayout
    private lateinit var logScroll: ScrollView
    private var talkAfterPermission = false
    private var wakeListening = false
    private val awayHistory = mutableListOf<org.json.JSONObject>()   // typed chat while away from home

    private val busListener: (Bus.Event) -> Unit = { e -> onBus(e) }

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        settingsPage?.refresh()
        if (ok && talkAfterPermission) GhostService.talk(this)
        else if (ok) GhostService.syncWake(this)
        else toast("Ghost needs the microphone to hear you.")
        talkAfterPermission = false
        askStartupPermissions()       // one dialog at a time: notifications come after the mic
    }
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { settingsPage?.refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        // Ghost Hub: once paired, the always-on hub screen is home. This screen is the console
        // (settings, permissions, camera, a transcript) opened from the hub's ⚙ or 👁.
        if (Prefs.isPaired(this) && intent?.getBooleanExtra(EXTRA_CONSOLE, false) != true &&
            intent?.getBooleanExtra("camera", false) != true && intent?.action != Shortcuts.ACTION_LOOK) {
            startActivity(Intent(this, HubActivity::class.java))
            finish()
            return
        }
        if (Prefs.isPaired(this)) showMain() else showPairing()
        handleIntent(intent)
        if (intent?.getBooleanExtra(EXTRA_SETTINGS, false) == true) window.decorView.post { showSettings() }
    }

    companion object {
        const val EXTRA_CONSOLE = "console"
        const val EXTRA_SETTINGS = "settings"
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
        if (intent.getBooleanExtra(EXTRA_SETTINGS, false) && Prefs.isPaired(this)) showSettings()
    }

    private fun handleIntent(i: Intent?) {
        if ((i?.action == Intent.ACTION_ASSIST || i?.action == Shortcuts.ACTION_TALK) && Prefs.isPaired(this)) startTalking()
        if (i?.action == Shortcuts.ACTION_LOOK && Prefs.isPaired(this)) window.decorView.post { setCamera(true, true) }
        if (i?.getBooleanExtra("camera", false) == true && Prefs.isPaired(this)) {
            window.decorView.post { setCamera(true, true) }      // the hub only uses its front camera
        }
    }

    override fun onResume() {
        super.onResume()
        AppState.inForeground = true
        Bus.listen(busListener)
        if (::orb.isInitialized) {
            refreshLink()
            setVoiceState(LiveSession.current?.presentationState ?: "idle")
        }
        // The screen is open, so this is when Android lets Ghost pick up the mic for "Hey Ghost".
        if (Prefs.isPaired(this)) GhostService.syncWake(this)
        // Server may have un-paired us while we were away.
        if (!Prefs.isPaired(this) && ::orb.isInitialized) showPairing()
        settingsPage?.refresh()
    }

    override fun onPause() {
        super.onPause()
        if (camera?.isOn == true) setCamera(false, false)     // Android won't keep the camera off-screen
        AppState.inForeground = false
        Bus.unlisten(busListener)
    }

    // ── pairing screen ───────────────────────────────────────────────────────
    private fun showPairing() {
        val root = column().apply { setPadding(dp(28), dp(56), dp(28), dp(28)) }
        root.addView(title("Ghost"))
        root.addView(text("Connect this tablet to Ghost Server. Open the admin page on your server, " +
                "tap “Pair a device” and type the 6-digit code here.", DIM, 15f).apply { setPadding(0, dp(8), 0, dp(24)) })

        root.addView(text("Server address", DIM, 13f))
        val server = input(Prefs.server(this).ifEmpty { BuildConfig.DEFAULT_SERVER }, InputType.TYPE_TEXT_VARIATION_URI)
        root.addView(server)
        root.addView(space(16))
        root.addView(text("Pairing code", DIM, 13f))
        val code = input("", InputType.TYPE_CLASS_NUMBER).apply {
            hint = "123456"; textSize = 26f; letterSpacing = 0.3f; gravity = Gravity.CENTER
        }
        root.addView(code)
        root.addView(space(16))
        root.addView(text("Name this tablet (Ghost uses it: “show it on the kitchen tablet”)", DIM, 13f))
        val tabletName = input("Kitchen tablet", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        root.addView(tabletName)
        root.addView(space(24))
        val status = text("", ACCENT, 14f)
        val pair = button("Pair") {
            val c = code.text.toString().filter { it.isDigit() }
            if (c.length != 6) { status.text = "The code is 6 digits."; return@button }
            status.text = "Pairing…"
            it.isEnabled = false
            lifecycleScope.launch {
                val err = withContext(Dispatchers.IO) {
                    try { ServerApi(this@MainActivity).pair(server.text.toString(), c, tabletName.text.toString()); null }
                    catch (e: Exception) { e.message ?: "Pairing failed" }
                }
                it.isEnabled = true
                if (err != null) status.text = err
                else {
                    GhostService.start(this@MainActivity)
                    startActivity(Intent(this@MainActivity, HubActivity::class.java))   // the hub asks for the mic
                    finish()
                }
            }
        }
        root.addView(pair)
        root.addView(space(12))
        root.addView(status)
        root.addView(button("Tablet controls") { GhostHome.controls(this) })
        setContentView(ScrollView(this).apply { setBackgroundColor(BG); addView(root) })
    }

    // ── main screen ──────────────────────────────────────────────────────────
    private fun showMain() {
        GhostService.start(this)
        val root = column().apply { setPadding(dp(18), dp(36), dp(18), dp(12)) }

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(title("Ghost").apply { textSize = 26f }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        linkLabel = text("", DIM, 13f)
        top.addView(linkLabel)
        top.addView(TextView(this).apply {
            text = "  📷"; textSize = 20f; setTextColor(DIM); setPadding(dp(10), dp(4), dp(4), dp(4))
            setOnClickListener { openCameras() }
        })
        top.addView(TextView(this).apply {
            text = "  👁"; textSize = 20f; setTextColor(DIM); setPadding(dp(10), dp(4), dp(4), dp(4))
            setOnClickListener { toggleCamera(front = true) }
        })
        top.addView(TextView(this).apply {
            text = "  ⚙"; textSize = 22f; setTextColor(DIM); setPadding(dp(10), dp(4), dp(4), dp(4))
            setOnClickListener { showSettings() }
        })
        root.addView(top)

        orb = GhostFace(this).apply { setOnClickListener { toggleTalk() } }
        // Ghost's camera sits in the same spot as the orb and replaces it while it's on.
        // Front camera only (the hub faces the room). Show the whole picture, letterboxed, never cropped or
        // stretched: on a wide tablet a cropped strip cut off the face of whoever Ghost is talking to.
        val preview = androidx.camera.view.PreviewView(this).apply {
            visibility = View.GONE
            scaleType = androidx.camera.view.PreviewView.ScaleType.FIT_CENTER
            setBackgroundColor(android.graphics.Color.BLACK)
            contentDescription = "Ghost's view through the front camera. Tap to turn it off."
            setOnClickListener { setCamera(false, true) }
        }
        camera = CameraPane(this, preview)
        val stage = android.widget.FrameLayout(this)
        cameraStage = stage
        stage.addView(orb, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stage.addView(preview, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(stage, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(230)))
        stateLabel = text("Tap to talk", DIM, 14f).apply { gravity = Gravity.CENTER }
        root.addView(stateLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(space(10))

        log = column()
        logScroll = ScrollView(this).apply {
            addView(log)
            background = GradientDrawable().apply { setColor(PANEL); cornerRadius = dp(14).toFloat() }
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        root.addView(logScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(space(10))

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val box = input("", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES).apply {
            hint = "Type to Ghost…"; imeOptions = EditorInfo.IME_ACTION_SEND
        }
        val send = { sendText(box) }
        box.setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_SEND) { send(); true } else false }
        bar.addView(box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(button("Send") { send() }.apply { minWidth = dp(72) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8) })
        root.addView(bar)

        root.setBackgroundColor(BG)
        setContentView(root)
        refreshLink()
        if (!hasMic()) addLine("Tap the ghost to talk, or allow the microphone and just say “Hey Ghost”.", DIM)
    }

    private fun toggleTalk() {
        if (LiveSession.current != null) GhostService.stopTalking(this) else startTalking()
    }

    private fun startTalking() {
        if (hasMic()) GhostService.talk(this)
        else { talkAfterPermission = true; micPermission.launch(Manifest.permission.RECORD_AUDIO) }
    }

    private fun sendText(box: EditText) {
        val t = box.text.toString().trim()
        if (t.isEmpty()) return
        box.setText("")
        val live = LiveSession.current
        addLine("You: $t", TEXT)
        if (live != null) { live.injectText(t); return }   // mid-conversation → say it to the voice session
        setVoiceState("thinking")
        lifecycleScope.launch {
            val reply = withContext(Dispatchers.IO) {
                val ctx = this@MainActivity
                val away = { awayChat(t) }
                if (GhostService.instance?.linkUp != true && Offline.available(ctx)) away()
                else try {
                    val api = ServerApi(ctx)
                    val d = api.chat(t)
                    // turn /files/<id> links into openable URLs
                    d.optString("text").replace(Regex("(/files/[A-Za-z0-9_\\-.]+)")) { api.fileUrl(it.value) }
                } catch (e: GhostServerException) {
                    if (e.unauthorized) { Prefs.forget(ctx); "This phone was removed from Ghost Server." }
                    else e.message ?: "Ghost Server error"
                } catch (e: Exception) {
                    away()                                   // server unreachable → keep going on the phone
                }
            }
            addLine("Ghost: $reply", ACCENT, links = true)
            setVoiceState(LiveSession.current?.presentationState ?: "idle")
            if (!Prefs.isPaired(this@MainActivity)) showPairing()
        }
    }

    /** Typed chat straight to Gemini when the server can't be reached. */
    private fun awayChat(t: String): String {
        val ctx = this
        val caps = Capabilities(ctx)
        val reply = Offline.chat(ctx, caps, awayHistory, t)
        if (Offline.available(ctx)) Offline.logTurns(ctx, t, reply)
        return if (Offline.available(ctx)) "$reply  ·away" else reply
    }

    // ── events from the service / voice session ──────────────────────────────
    private fun onBus(e: Bus.Event) {
        if (!::orb.isInitialized) return
        when (e) {
            is Bus.Event.Link -> refreshLink(e.up)
            is Bus.Event.Action -> {} // Hub shows transient receipts without adding them to chat history.
            is Bus.Event.Voice -> setVoiceState(e.state)
            is Bus.Event.Camera -> setCamera(e.on, e.front)
            is Bus.Event.Announce -> {}
            is Bus.Event.Quiet -> settingsPage?.refresh()
            is Bus.Event.Wake -> { wakeListening = e.listening; if (LiveSession.current == null) setVoiceState("idle") }
            is Bus.Event.Level -> orb.level = e.value
            is Bus.Event.Heard -> addLine("You: ${e.text}", TEXT)
            is Bus.Event.Said -> addLine("Ghost: ${e.text}", ACCENT)
            is Bus.Event.Log -> addLine(e.text, DIM)
            is Bus.Event.Status -> {
                addLine(e.text, DIM)
                if (!Prefs.isPaired(this)) showPairing()
            }
            is Bus.Event.TimerRing -> {
                // the console covers the hub: offer the Stop button here too
                val id = e.timer.optString("id")
                android.app.AlertDialog.Builder(this).setTitle("⏰ " + e.text)
                    .setPositiveButton("Stop") { _, _ ->
                        Ringer.stop()
                        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            try { ServerApi(this@MainActivity).timerAction(id, "stop") } catch (_: Exception) { }
                        }
                    }.setCancelable(false).show()
            }
            else -> {}      // timers, lists and notes are shown on the hub screen
        }
    }

    private fun setVoiceState(s: String) {
        orb.state = s
        stateLabel.text = when (s) {
            "connecting" -> "Connecting…"
            "listening" -> "Listening — tap to stop"
            "thinking" -> "Thinking…"
            "speaking" -> "Speaking — talk over me any time"
            else -> if (wakeListening) (if (Prefs.bareGhost(this)) "Say “Ghost” or tap to talk" else "Say “Hey Ghost” or tap to talk") else "Tap to talk"
        }
    }

    private fun refreshLink(up: Boolean = GhostService.instance?.linkUp == true) {
        linkLabel.text = when {
            up -> "● home"
            Offline.available(this) -> "◐ away mode"
            else -> "○ offline"
        }
        linkLabel.setTextColor(if (up) ACCENT else DIM)
    }

    private fun addLine(s: String, color: Int, links: Boolean = false) {
        val tv = text(s, color, 15f).apply { setPadding(0, dp(4), 0, dp(4)); setTextIsSelectable(true) }
        if (links) { Linkify.addLinks(tv, Linkify.WEB_URLS); tv.movementMethod = LinkMovementMethod.getInstance() }
        log.addView(tv)
        while (log.childCount > 200) log.removeViewAt(0)
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    // ── settings: one proper screen with real switches ───────────────────────
    private var settingsPage: SettingsPage? = null

    /** Last known household modes (Guard, Unplugged) for the Settings switches. */
    private var modeState = org.json.JSONObject()
    private fun setMode(change: org.json.JSONObject) {
        val keys = change.keys().asSequence().toList()
        keys.forEach { modeState.put(it, change.get(it)) }          // the switch moves at once
        settingsPage?.refresh()
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { try { ServerApi(this@MainActivity).setModes(change) } catch (e: Exception) { e } }
            if (r is org.json.JSONObject) { modeState = r; GhostModes.set(r) }
            else { toast("Couldn't change that — ${(r as Exception).message}")
                   try { modeState = withContext(Dispatchers.IO) { ServerApi(this@MainActivity).modes() } } catch (_: Exception) { } }
            settingsPage?.refresh()
        }
    }
    private var settingsBackAdded = false
    private val settingsBack = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { leaveSettings() }
    }

    /** Back from settings: to the hub if that's where we came from, else to the console. */
    private var privacyOpen=false

    private fun leaveSettings() {
        if(settingsPage?.backToCategories()==true)return
        if(privacyOpen){privacyOpen=false;showSettingsUnlocked();return}
        settingsPage = null
        settingsBack.isEnabled = false
        if (intent?.getBooleanExtra(EXTRA_SETTINGS, false) == true) {
            startActivity(Intent(this, HubActivity::class.java)); finish()
        } else showMain()
    }

    /** Settings needs the hub PIN (or fingerprint) when one is set; cancelling goes back where we came from. */

    private fun showPrivacyCentre() = HubLock.guard(this, { buildPrivacyCentre() }, { showSettings() })

    private fun buildPrivacyCentre() {
        privacyOpen=true;settingsBack.isEnabled=true
        val me=this@MainActivity
        val page=PrivacyCentre.build(me,
            onBack={leaveSettings()},
            onWakeChanged={on ->
                Prefs.setWakeWord(me,on)
                if(on && !hasMic())micPermission.launch(Manifest.permission.RECORD_AUDIO)
                else GhostService.syncWake(me)
            },
            stopSession={
                setCamera(false,true)
                LiveSession.current?.stop()
                GhostService.stopTalking(me)
            },
            cameraActive={camera?.isOn==true},
            managePermissions={openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName")))},
            manageNotifications={openSettings(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))},
            manageProfiles={
                val url=if(Prefs.isPaired(me))PrivacyLinks.dashboard(Prefs.server(me)) else null
                if(url==null)toast("Pair with a valid Ghost Server first")
                else try{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}catch(_:Exception){toast("No browser is available")}
            })
        settingsPage=page
        setContentView(page.root)
    }

    private fun showSettings() = HubLock.guard(this, { showSettingsUnlocked() }, { leaveSettings() })

    private fun showSettingsUnlocked() {
        privacyOpen=false
        if (!settingsBackAdded) { onBackPressedDispatcher.addCallback(this, settingsBack); settingsBackAdded = true }
        settingsBack.isEnabled = true
        val nm = getSystemService(android.app.NotificationManager::class.java)
        val notifAccess = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        val overlay = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        val appDetails = { openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        val ctx = this@MainActivity
        val page = SettingsPage(this, "Settings") { leaveSettings() }
        settingsPage = page

        page.section("Ghost Home", "Make Ghost the tablet’s main screen. Android will ask you to choose. You can switch back to One UI Home at any time.") {
            info(R.drawable.ic_house, "Home app", {GhostHome.status(ctx)})
            link(R.drawable.ic_house, "Use Ghost as Home", {"Choose Ghost Hub in the Android prompt"}) {GhostHome.request(ctx)}
            link(R.drawable.ic_settings, "Change Home app", {"Choose One UI Home to return to Samsung’s home screen"}) {GhostHome.homeSettings(ctx)}
            link(R.drawable.ic_layers, "Apps & tablet controls", {"Open other apps or Android settings"}) {GhostHome.controls(ctx)}
        }

        page.section("Companion", "Choose how much visual detail appears during a conversation.") {
            toggle(R.drawable.ic_ghost_line, "Calmer Home", "Keep animated weather and seasonal outfits, with fewer decorations over the dashboard", isOn={CompanionPrefs.calmHome(ctx)}) {CompanionPrefs.set(ctx,"calm_home",it)}
            toggle(R.drawable.ic_ghost_line, "Visual response cards", "Weather, timers and agenda beside Ghost", isOn={CompanionPrefs.cards(ctx)}) {CompanionPrefs.set(ctx,"cards",it)}
            toggle(R.drawable.ic_ghost_line, "Attention turns", "Small turns towards response cards and final-turn acknowledgements", isOn={CompanionPrefs.attention(ctx)}) {CompanionPrefs.set(ctx,"attention",it)}
            toggle(R.drawable.ic_ghost_line, "Conversation captions", "Show what you and Ghost said; turn off for a larger, quieter character view", isOn={CompanionPrefs.captions(ctx)}) {CompanionPrefs.set(ctx,"captions",it)}
        }

        page.section("Privacy") {
            link(R.drawable.ic_settings,"Privacy Centre",{"Microphone, camera, recognition and server data"}) {showPrivacyCentre()}
        }
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { try { ServerApi(this@MainActivity).quiet() } catch (_: Exception) { null } }
            if (r != null) { Quiet.apply(this@MainActivity, r); settingsPage?.refresh() }
        }

        page.section("Modes", "Security Guard watches every camera and tells you about anyone who isn't family, following them " +
                "from camera to camera. Unplugged keeps everything on the AI PC: no Claude, no Gemini. On guard, Ghost wears a guard's cap.") {
            toggle(R.drawable.ic_camera, "Security Guard", "Watch the cameras for people who aren't family", { modeState.optBoolean("guard") }) { on ->
                setMode(org.json.JSONObject().put("guard", on))
            }
            toggle(R.drawable.ic_house, "Guard when everyone leaves", "Turns on by itself when nobody's home", { modeState.optBoolean("guard_auto", true) }) { on ->
                setMode(org.json.JSONObject().put("guard_auto", on))
            }
            toggle(R.drawable.ic_cloud_off, "Ghost Unplugged", "Local AI only — thinking, hearing and speaking on the AI PC", { modeState.optBoolean("unplugged") }) { on ->
                setMode(org.json.JSONObject().put("unplugged", on))
            }
            choice(R.drawable.ic_cloud_off, "Unplugged hat", GhostStyle.unpluggedHats, { GhostStyle.unpluggedHat(this@MainActivity) }) {
                GhostStyle.setUnpluggedHat(this@MainActivity, it)
            }
        }
        lifecycleScope.launch {
            val m = withContext(Dispatchers.IO) { try { ServerApi(this@MainActivity).modes() } catch (_: Exception) { null } }
            if (m != null) { modeState = m; GhostModes.set(m); settingsPage?.refresh() }
        }
        page.section("Home Assistant") {
            link(R.drawable.ic_layers,"Rooms dashboard address",{HubFloorPlanSettings.roomsUrl(ctx).let {if(it.isBlank())"Set the floor-plan address first" else if(HubFloorPlanSettings.roomsSet(ctx))it else "$it (automatic)"}}) {HubFloorPlanSettings.editRooms(ctx)}
            link(R.drawable.ic_layers,"Floor-plan dashboard address",{HubFloorPlanSettings.url(ctx).ifBlank {"Not configured"}}) {HubFloorPlanSettings.edit(ctx)}
        }
        page.section("Home widgets & layout") {
            link(R.drawable.ic_layers,"Arrange widgets and Ghost size",{"Show, hide, resize and reorder Home widgets"}) {HubWidgetEditor.show(ctx) {}}
        }
        page.section("Hub screen", "Pick which lights and switches show as tiles on the server admin page → Ghost Hub tablet.") {
            toggle(R.drawable.ic_moon, "Night mode", "Just a dim clock from ${HubPrefs.nightStart(ctx)} to ${HubPrefs.nightEnd(ctx)} — a touch wakes it",
                isOn = { HubPrefs.nightMode(ctx) }) { HubPrefs.setNightMode(ctx, it) }
            choice(R.drawable.ic_sun, "Keep the screen on",
                listOf("never" to "Never", "charging" to "While charging", "always" to "Always"),
                get = { HubPrefs.keepAwake(ctx) }) { HubPrefs.setKeepAwake(ctx, it) }
            toggle(R.drawable.ic_ghost_line, "Ghost screensaver when idle", "Ghost floats around with seasonal outfits and automatic tricks",
                isOn = { HubPrefs.ghostSaver(ctx) }) { HubPrefs.setGhostSaver(ctx,it); settingsPage?.refresh() }
            choice(R.drawable.ic_timer, "Start Ghost screensaver after",
                listOf("1" to "1 minute", "2" to "2 minutes", "5" to "5 minutes", "10" to "10 minutes"),
                get = { HubPrefs.ghostDelay(ctx).toString() }) { HubPrefs.setGhostDelay(ctx,it.toIntOrNull() ?: 2) }
            toggle(R.drawable.ic_lockscreen, "Show over the lock screen", "The hub stays up without unlocking",
                isOn = { HubPrefs.overLock(ctx) }) { HubPrefs.setOverLock(ctx, it) }
            toggle(R.drawable.ic_ghost_line, "Seasonal themes", "Ghost dresses up for Halloween, Christmas, Easter, birthdays… (choose them on the admin page)",
                isOn = { Season.load(ctx); Season.enabled() }) { Season.setEnabled(ctx, it) }
            toggle(R.drawable.ic_layers, "Falling effects", "Bats, snow, hearts and confetti drifting across the hub",
                isOn = { Season.effectsEnabled() }, enabled = { Season.enabled() }) { Season.setEffects(ctx, it) }
            link(R.drawable.ic_house, "Make Ghost Hub the home screen", { "Opens by itself after every restart" }) {
                openSettings(Intent(Settings.ACTION_HOME_SETTINGS)) }
        }

        page.section("Quiet", "House quiet mode silences every device, this tablet too. Safety alerts, favourite people " +
                "and emergency messages still get through. Say “house quiet mode until 7am”, or set a schedule.") {
            toggle(R.drawable.ic_moon, "House quiet mode", isOn = { Quiet.houseActive(ctx) }) { on ->
                lifecycleScope.launch { quietRequest(org.json.JSONObject().put("scope", "house").put("on", on)) }
            }
            link(R.drawable.ic_moon, "Status", { Quiet.untilText(Quiet.snap(ctx).optJSONObject("house")) }) {
                lifecycleScope.launch { quietRequest(org.json.JSONObject().put("scope", "house").put("on", !Quiet.houseActive(ctx))) }
            }
            link(R.drawable.ic_calendar, "Schedule", {
                Quiet.snap(ctx).optJSONObject("house")?.optString("schedule_text").orEmpty().ifBlank { "Off" }
            }) { pickSchedule("house") }
            toggle(R.drawable.ic_bell, "Safety alerts", "Smoke, gas, water leaks and the house alarm — on every device, always",
                isOn = { Quiet.snap(ctx).optBoolean("safety", true) }) { on ->
                lifecycleScope.launch { quietRequest(org.json.JSONObject().put("safety", on)) }
            }
        }

        page.section("Voice") {
            toggle(R.drawable.ic_mic,"Recognise household voices",
                "Opt-in: send short clips during voice chats to your Ghost Server; matches personalise replies, never unlock anything",
                isOn={ VoiceIdSettings.enabled(ctx) }) { VoiceIdSettings.setEnabled(ctx,it) }
            link(R.drawable.ic_mic,"Learn or re-record a voice",{ "Four phrases for an existing Visual ID person; owner password required" }) {
                startActivity(Intent(ctx,VoiceEnrolActivity::class.java))
            }
            toggle(R.drawable.ic_mic, "“Hey Ghost” wake word", "Anyone in the room can talk to Ghost hands-free",
                isOn = { Prefs.wakeWord(ctx) }) { on ->
                Prefs.setWakeWord(ctx, on)
                if (on && !hasMic()) micPermission.launch(Manifest.permission.RECORD_AUDIO) else GhostService.syncWake(ctx)
            }
            toggle(R.drawable.ic_ghost_line, "Also wake on just “Ghost”", "Handier, but the TV can set it off",
                isOn = { Prefs.bareGhost(ctx) }, enabled = { Prefs.wakeWord(ctx) }) { on ->
                Prefs.setBareGhost(ctx, on)
                GhostService.syncWake(ctx, restart = true)
            }
            choice(R.drawable.ic_mic,"Wake-word sensitivity",WakeSensitivity.options,
                get={Prefs.wakeSensitivity(ctx)},set={Prefs.setWakeSensitivity(ctx,it);GhostService.syncWake(ctx,restart=true)})
            info(R.drawable.ic_mic,"Sensitivity",{"High hears quieter wake phrases more easily; Low reduces accidental wakes from TV. This changes wake detection, not voice recognition."})
            permission(R.drawable.ic_mic, "Microphone", { if (hasMic()) "Allowed" else "Needed to hear you" }, { hasMic() },
                request = { micPermission.launch(Manifest.permission.RECORD_AUDIO) }, manage = appDetails)
        }

        page.section("Music", "Try: “play some jazz on Spotify”, “next song”, “turn it down”. The hub's Now Playing card has the controls.") {
            permission(R.drawable.ic_music, "Music controls on the hub", { "Notification access — see and control what's playing" },
                { GhostNotificationListener.enabled(ctx) }, request = { openSettings(notifAccess) }, manage = { openSettings(notifAccess) })
            permission(R.drawable.ic_layers, "Start Spotify & come back to the hub", { "Display over other apps" },
                { Settings.canDrawOverlays(ctx) }, request = { openSettings(overlay) }, manage = { openSettings(overlay) })
            permission(R.drawable.ic_dnd, "Do Not Disturb", { null }, { nm.isNotificationPolicyAccessGranted },
                request = { openSettings(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) },
                manage = { openSettings(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) })
            permission(R.drawable.ic_sun, "Screen brightness", { null }, { Settings.System.canWrite(ctx) },
                request = { openSettings(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))) },
                manage = { openSettings(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))) })
        }

        page.section("Visual ID & photo frame", "Faces are spotted on this tablet. Only with Visual ID on is a small photo of the face " +
                "sent to your Ghost Server to work out who it is. It's matched there and never kept. Remove people on the admin page.") {
            toggle(R.drawable.ic_eye, "Automatic room view", "Front camera: Home when someone is detected; Ghost after 30 seconds without a face. Night mode still applies.",
                isOn = { HubPrefs.presence(ctx) && granted(Manifest.permission.CAMERA) }) { on ->
                HubPrefs.setPresence(ctx, on)
                if (on && !granted(Manifest.permission.CAMERA)) cameraPermission.launch(Manifest.permission.CAMERA)
            }
            toggle(R.drawable.ic_face, "Recognise people", "Greets them by name and shows their notes and day",
                isOn = { HubPrefs.recognise(ctx) }) { on -> HubPrefs.setRecognise(ctx, on) }
            toggle(R.drawable.ic_assistant, "Say hello out loud", "“Good morning, Adam” when they walk up (not at night)",
                isOn = { HubPrefs.sayHello(ctx) }) { on -> HubPrefs.setSayHello(ctx, on) }
            link(R.drawable.ic_plus, "Add a person", { "Takes 5 photos. Needs the server's admin password" }) {
                if (!granted(Manifest.permission.CAMERA)) cameraPermission.launch(Manifest.permission.CAMERA)
                else startActivity(Intent(ctx, EnrolActivity::class.java))
            }
            toggle(R.drawable.ic_photo, "Photo frame when idle", "Photos from the folder set on the server admin page",
                isOn = { HubPrefs.photoFrame(ctx) }) { on -> HubPrefs.setPhotoFrame(ctx, on) }
        }

        page.section("Camera & photos", "Tap the eye on the hub (or say “look at this”) to let Ghost see through the tablet's camera.") {
            permission(R.drawable.ic_camera, "Camera", { null }, { granted(Manifest.permission.CAMERA) },
                request = { cameraPermission.launch(Manifest.permission.CAMERA) }, manage = appDetails)
            permission(R.drawable.ic_photo, "Photos", { "To send pictures to the PC" }, { Vision.photoPermissions().any { granted(it) } },
                request = { photoPermission.launch(Vision.photoPermissions()) }, manage = appDetails)
            permission(R.drawable.ic_bell, "Notifications", { "Camera alerts and announcements" }, { notificationsAllowed() },
                request = { if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }, manage = appDetails)
        }

        page.section("Settings lock", "Everyone can use the hub; only Settings needs the PIN. " +
                "5 wrong PINs lock Settings for 5 minutes.") {
            link(R.drawable.ic_lock, "Hub PIN", {
                if (HubLock.hasPin(ctx)) "On — Settings asks for it" else "Off — anyone can open Settings"
            }) { HubLock.editPin(ctx) { settingsPage?.refresh() } }
            toggle(R.drawable.ic_fingerprint, "Unlock with fingerprint",
                if (HubLock.fingerprintAvailable(ctx)) "Fingerprints set up on this tablet can open Settings"
                else "Add a fingerprint in the tablet's own settings first",
                isOn = { HubLock.fingerprint(ctx) },
                enabled = { HubLock.hasPin(ctx) && HubLock.fingerprintAvailable(ctx) }) { HubLock.setFingerprint(ctx, it) }
            info(R.drawable.ic_key, "Device key") {
                if (Prefs.isPaired(ctx)) "Sealed in Android Keystore · renewed automatically" else "Not paired"
            }
        }

        page.section("Connection") {
            link(R.drawable.ic_cloud_off, "Away mode", {
                "Works without the server: ${Offline.keySource(ctx)}" +
                    Offline.pending(ctx).let { if (it > 0) " · $it waiting to sync" else "" }
            }) { awaySettings() }
            info(R.drawable.ic_server, "Ghost Server") {
                "${Prefs.server(ctx)} · " + (if (Tls.on()) "🔒 HTTPS ${Tls.shortPin()}" else "not encrypted yet") +
                    " · device ${Prefs.deviceId(ctx).take(8)}" }
            link(R.drawable.ic_settings, "Open the console", { "Transcript, typing and the camera" }) {
                settingsPage = null; settingsBack.isEnabled = false; showMain() }
            danger(R.drawable.ic_unlink, "Unpair this tablet") {
                AlertDialog.Builder(ctx)
                    .setMessage("Unpair this tablet from Ghost Server? You'll need a new code to reconnect.")
                    .setPositiveButton("Unpair") { _, _ ->
                        LiveSession.current?.stop()
                        stopService(Intent(ctx, GhostService::class.java))
                        Prefs.forget(ctx)
                        settingsPage = null; settingsBack.isEnabled = false
                        showPairing()
                    }
                    .setNegativeButton("Cancel", null).show()
            }
        }
        setContentView(page.root)
    }


    /** 📷 — open every security camera live (a fresh view link from the server). */
    private fun openCameras() {
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                try { ServerApi(this@MainActivity).cameraView("all") }
                catch (e: Exception) { org.json.JSONObject().put("error", e.message ?: "Couldn't reach Ghost Server") }
            }
            if (r.has("path")) startActivity(CameraFeedActivity.intent(this@MainActivity, r.getString("path"), r.optString("title", "Cameras")))
            else Toast.makeText(this@MainActivity, r.optString("error").replace("Ghost Server error 404: ", ""), Toast.LENGTH_LONG).show()
        }
    }

    // ── section 5: tile, widget, briefing ────────────────────────────────────
    private fun shortcutsHelp() {
        val b = AlertDialog.Builder(this)
            .setTitle("One-tap Ghost")
            .setMessage("• Quick tile: pull down the notification shade, tap ✎ (edit), drag “Ghost” into your tiles. " +
                    "One tap talks; tap again to stop.\n\n• Widget: long-press the home screen → Widgets → Ghost. " +
                    "It has Talk and Look (camera) buttons.\n\n• Morning briefing: when you turn off your morning alarm, " +
                    "Ghost says good morning with the weather, your calendar and the news.")
            .setNegativeButton("Done", null)
        if (Build.VERSION.SDK_INT >= 33) {
            b.setPositiveButton("Add the tile now") { _, _ ->
                val sbm = getSystemService(android.app.StatusBarManager::class.java)
                sbm.requestAddTileService(ComponentName(this, GhostTileService::class.java), "Ghost",
                    android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_stat_ghost), mainExecutor) { }
            }
        }
        b.show()
    }

    // ── section 4: camera & send to PC ───────────────────────────────────────
    private var camera: CameraPane? = null
    private var cameraStage: android.widget.FrameLayout? = null
    /** Orb strip normally; most of the screen while the camera is on, so the person in front is fully visible. */
    private fun sizeStage(cameraOn: Boolean) {
        cameraStage?.layoutParams = if (cameraOn) LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 2.2f)
            else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(230))
    }
    private var cameraFrontPending = false
    private var cameraVisionPending = false
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        settingsPage?.refresh()
        val showPreview=cameraVisionPending
        cameraVisionPending=false
        if (ok && showPreview) setCamera(true, cameraFrontPending)
        else if(!ok) toast("Ghost needs the camera to see things.")
    }
    private val photoPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { settingsPage?.refresh() }

    private fun toggleCamera(front: Boolean) {
        val c = camera ?: return
        if (c.isOn && c.front == front) setCamera(false, front) else setCamera(true, front)
    }

    /** Camera on: preview replaces the orb, frames go to Gemini, and a voice chat starts if none is running. */
    private fun setCamera(on: Boolean, front: Boolean) {
        val c = camera ?: return
        if (!on) {
            c.stop()
            c.view.visibility = View.GONE
            orb.visibility = View.VISIBLE
            sizeStage(false)
            return
        }
        if (!granted(Manifest.permission.CAMERA)) {
            cameraFrontPending = front
            cameraVisionPending = true
            cameraPermission.launch(Manifest.permission.CAMERA)
            return
        }
        c.stop()
        c.view.visibility = View.VISIBLE
        orb.visibility = View.INVISIBLE
        sizeStage(true)
        c.start(true) { err -> toast(err); setCamera(false, true) }
        val live = LiveSession.current
        if (live == null) startTalking()
        else live.injectText("[CAMERA ON — the user is now showing you something through the phone's " +
                (if (front) "front" else "back") + " camera. Look at the frames; if they asked about it, answer.]")
    }

    // ── section 3: location, home & car ──────────────────────────────────────
    private val backgroundLocation = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) Places.registerAll(this)
        else toast("Without “Allow all the time”, Ghost can't notice you leaving or getting home.")
    }
    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            Places.registerAll(this)
            // Android asks for "all the time" separately, after the normal location permission
            AlertDialog.Builder(this)
                .setMessage("To notice when you leave and get home, Ghost needs location “Allow all the time”. " +
                        "On the next screen, choose that option.")
                .setPositiveButton("OK") { _, _ -> backgroundLocation.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }
                .setNegativeButton("Not now", null).show()
        }
    }
    private val btPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) pickCar()
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun pickCar() {
        val bt = getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
        val names = try { bt?.bondedDevices?.mapNotNull { it.name }?.sorted() } catch (_: SecurityException) { null }
        if (names.isNullOrEmpty()) { toast("No paired Bluetooth devices found."); return }
        val chosen = BooleanArray(names.size) { names[it] in Prefs.carNames(this) }
        AlertDialog.Builder(this)
            .setTitle("Which is your car?")
            .setMultiChoiceItems(names.toTypedArray(), chosen) { _, i, on -> chosen[i] = on }
            .setPositiveButton("Save") { _, _ ->
                Prefs.setCarNames(this, names.filterIndexed { i, _ -> chosen[i] }.toSet())
            }
            .setNegativeButton("Cancel", null).show()
    }

    // ── section 2: music & phone modes ───────────────────────────────────────
    // ── section 1: messages & calls ──────────────────────────────────────────
    private val multiPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        val denied = r.filterValues { !it }.keys.map { it.substringAfterLast('.').lowercase().replace('_', ' ') }
        if (denied.isNotEmpty()) toast("Not allowed: ${denied.joinToString()}. You can change this in Android Settings → Apps → Ghost.")
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private suspend fun quietRequest(body: org.json.JSONObject) {
        val r = withContext(Dispatchers.IO) {
            try { ServerApi(this@MainActivity).setQuiet(body) } catch (e: Exception) { e }
        }
        if (r is org.json.JSONObject) Quiet.apply(this, r)
        else toast("Couldn't reach Ghost Server. (${(r as Exception).message})")
        settingsPage?.refresh()
    }

    /** House quiet schedule: pick the start and end time, or turn it off. */
    private fun pickSchedule(scope: String) {
        val cur = Quiet.snap(this).optJSONObject(scope)?.optString("schedule").orEmpty()
        fun hm(s: String, dh: Int, dm: Int) = s.split(":").let { (it.getOrNull(0)?.toIntOrNull() ?: dh) to (it.getOrNull(1)?.toIntOrNull() ?: dm) }
        val (sh, sm) = hm(cur.substringBefore("-", ""), 22, 0)
        val (eh, em) = hm(cur.substringAfter("-", ""), 6, 30)
        AlertDialog.Builder(this)
            .setTitle("House quiet schedule")
            .setMessage(if (cur.isBlank()) "Not scheduled." else "Now: " + Quiet.snap(this).optJSONObject(scope)?.optString("schedule_text"))
            .setPositiveButton("Set times") { _, _ ->
                android.app.TimePickerDialog(this, { _, h1, m1 ->
                    android.app.TimePickerDialog(this, { _, h2, m2 ->
                        lifecycleScope.launch {
                            quietRequest(org.json.JSONObject().put("${scope}_schedule", "%02d:%02d-%02d:%02d".format(h1, m1, h2, m2)))
                        }
                    }, eh, em, false).apply { setTitle("Ends at") }.show()
                }, sh, sm, false).apply { setTitle("Starts at") }.show()
            }
            .setNeutralButton("Turn off") { _, _ ->
                lifecycleScope.launch { quietRequest(org.json.JSONObject().put("${scope}_schedule", "")) }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun awaySettings() {
        val box = input(Offline.ownKey(this), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD).apply {
            hint = "Gemini API key (optional)"
        }
        val pad = column().apply { setPadding(dp(20), dp(8), dp(20), 0); addView(box) }
        AlertDialog.Builder(this)
            .setTitle("Away mode")
            .setMessage("When the phone can't reach Ghost Server, Ghost keeps working here. It has its memory, " +
                    "the phone's tools and Google Search. Things you ask it to remember sync when you're back home.\n\n" +
                    "The easy way: tick “Away mode” on the server admin page, then open Ghost once while you're home. " +
                    "Or paste your own Gemini key here.\n\nNow: ${Offline.keySource(this)}.")
            .setView(pad)
            .setPositiveButton("Save") { _, _ ->
                Offline.setOwnKey(this, box.text.toString())
                refreshLink(); settingsPage?.refresh()
                toast("Away mode: ${Offline.keySource(this)}")
            }
            .setNeutralButton("Clear my key") { _, _ -> Offline.setOwnKey(this, ""); refreshLink() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askStartupPermissions() {
        if (Build.VERSION.SDK_INT >= 33 && !notificationsAllowed())
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun openSettings(i: Intent) {
        try { startActivity(i) } catch (_: Exception) {
            try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (_: Exception) { }
        }
    }

    private fun hasMic() = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun notificationsAllowed() = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    // ── tiny view helpers ────────────────────────────────────────────────────
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun space(h: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun title(s: String) = TextView(this).apply {
        text = s; textSize = 34f; setTextColor(TEXT); typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        letterSpacing = 0.08f
    }

    private fun text(s: String, color: Int, size: Float) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color); setLineSpacing(0f, 1.15f)
    }

    private fun input(value: String, type: Int) = EditText(this).apply {
        setText(value); inputType = type; setTextColor(TEXT); setHintTextColor(DIM); textSize = 16f
        background = GradientDrawable().apply { setColor(PANEL); cornerRadius = dp(12).toFloat() }
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    private fun button(label: String, onClick: (View) -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 16f; setTextColor(BG)
        background = GradientDrawable().apply { setColor(ACCENT); cornerRadius = dp(12).toFloat() }
        setOnClickListener(onClick)
    }
}

/** The breathing ghost orb. Pulses with the mic / Ghost's voice. */
class OrbView(ctx: Context) : View(ctx) {
    var state = "idle"
        set(v) { field = v; invalidate() }
    var level = 0f
        set(v) { field = field * 0.6f + v * 0.4f; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val start = System.currentTimeMillis()

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val t = (System.currentTimeMillis() - start) / 1000f
        val base = min(width, height) * 0.30f
        val breathe = (kotlin.math.sin(t * 1.6f) * 0.03f + 1f)
        val r = base * breathe * (1f + level * 0.35f)
        val (inner, outer) = when (state) {
            "listening" -> Color.parseColor("#D9CCFF") to Color.parseColor("#5B3FD9")
            "speaking" -> Color.parseColor("#FFFFFF") to Color.parseColor("#8C6BFF")
            "thinking", "connecting" -> Color.parseColor("#B8A6FF") to Color.parseColor("#2A1F55")
            else -> Color.parseColor("#6E6390") to Color.parseColor("#1A1530")
        }
        // glow
        paint.shader = RadialGradient(cx, cy, r * 1.9f, intArrayOf(Color.argb(90, Color.red(outer), Color.green(outer), Color.blue(outer)), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r * 1.9f, paint)
        // body
        paint.shader = RadialGradient(cx - r * 0.25f, cy - r * 0.3f, r * 1.2f, inner, outer, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, paint)
        // eyes
        paint.shader = null
        paint.color = Color.parseColor("#07060D")
        val blink = if ((t % 5f) < 0.12f) 0.15f else 1f
        c.drawOval(cx - r * 0.38f, cy - r * 0.18f * blink, cx - r * 0.16f, cy + r * 0.14f * blink, paint)
        c.drawOval(cx + r * 0.16f, cy - r * 0.18f * blink, cx + r * 0.38f, cy + r * 0.14f * blink, paint)
        // thinking ring
        if (state == "thinking" || state == "connecting") {
            ring.color = Color.parseColor("#B8A6FF"); ring.strokeWidth = r * 0.05f
            val a = (t * 240f) % 360f
            c.drawArc(cx - r * 1.25f, cy - r * 1.25f, cx + r * 1.25f, cy + r * 1.25f, a, 70f, false, ring)
        }
        postInvalidateDelayed(33)
    }
}






