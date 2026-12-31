package com.adam.ghosttablet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.media.ToneGenerator
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject

/**
 * Keeps this phone on the house network of Ghost devices:
 *  - the live link (WebSocket) to Ghost Server, so other devices and tasks can
 *    use this phone's capabilities and send it things to say,
 *  - a status report (battery, charging) every few minutes,
 *  - the "Hey Ghost" wake word (on-device), so you can talk hands-free,
 *  - and it hosts the voice session while one is running, so it keeps going
 *    with the screen off.
 *
 * Microphone rule: Android only lets a service use the mic if it became a
 * microphone service while Ghost was on screen. So once the wake word is on,
 * the service keeps the microphone type the whole time (never drops and
 * re-adds it), and the voice session reuses it.
 */
class GhostService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var caps: Capabilities
    private lateinit var api: ServerApi
    private var connection: ServerConnection? = null
    @Volatile private var stopping = false
    private var wake: WakeWord? = null
    @Volatile private var micHeld = false        // currently a microphone-type foreground service
    /** True when Ghost can start listening without being on screen (the "Hey Ghost" mic is held). */
    val holdsMic: Boolean get() = micHeld
    @Volatile private var wakeBlocked = false    // Android refused the mic from the background

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ChildSafe.load(this)
        instance = this
        Season.load(this)
        caps = Capabilities(this)
        api = ServerApi(this)
        goForeground(withMic = false)
        startLink()
        watchNetwork()
        // (no car mode or location alerts on the shared tablet)
        syncWake(fromForeground = false)
        scope.launch(Dispatchers.IO) {          // over-the-air updates: checks every 30 minutes
            delay(2 * 60_000L)
            while (isActive) { AppUpdater.check(this@GhostService); delay(10 * 60_000L) }
        }
        scope.launch {
            while (isActive) {
                api.event("status", caps.status())
                delay(5 * 60_000L)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_RECONNECT -> if(reconnectGate.allow(android.os.SystemClock.elapsedRealtime()))startLink()
            ACTION_TALK -> startVoice(idleMs = 90_000L)
            ACTION_STOP_TALK -> LiveSession.current?.stop()
            ACTION_BRIEFING -> morningBriefing()
            ACTION_SYNC_WAKE -> {
                if (intent.getBooleanExtra("restart", false)) wake?.stop()   // wake phrases changed
                syncWake(fromForeground = true)
                // Ghost was just opened: if we're home, top up the away-mode kit
                if (linkUp) scope.launch { refreshAwayKit(maxAgeMs = 10 * 60_000L) }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopping = true
        LiveSession.current?.stop()
        wake?.stop()
        netCallback?.let { try { (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(it) } catch (_: Exception) { } }
        connection?.stop()
        scope.cancel()
        instance = null
        super.onDestroy()
    }

    // ── foreground notification ──────────────────────────────────────────────
    private fun notification(text: String): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH_LINK, "Ghost connection", NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CH_LINK)
            .setSmallIcon(R.drawable.ic_stat_ghost)
            .setContentTitle("Ghost")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    /** withMic = the caller needs the mic. Once held, the mic type is kept while the wake word is on. */
    private fun goForeground(withMic: Boolean) {
        val mic = withMic || (micHeld && Prefs.wakeWord(this))
        val type = if (Build.VERSION.SDK_INT >= 34) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                    (if (mic) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
        } else if (Build.VERSION.SDK_INT >= 30 && mic) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else 0
        val text = when {
            LiveSession.current != null -> "Listening"
            wake?.isRunning == true -> if (linkUp) "Say “Hey Ghost” · connected to your home" else "Say “Hey Ghost” · connecting…"
            wakeBlocked && Prefs.wakeWord(this) -> "Tap to turn on “Hey Ghost”"
            linkUp -> "Connected to your home"
            else -> "Connecting to your home…"
        }
        ServiceCompat.startForeground(this, NOTIF_ID, notification(text), type)
        micHeld = mic
    }

    private fun safeForeground() {
        try { goForeground(false) } catch (_: Exception) { }
    }

    // ── wake word ────────────────────────────────────────────────────────────
    /**
     * Turns "Hey Ghost" on or off to match the setting. Safe to call any time.
     * fromForeground = called because Ghost's screen is open (the only time
     * Android lets us pick up the microphone).
     */
    @Synchronized
    private fun syncWake(fromForeground: Boolean) {
        if(VoiceIdSettings.enrolling || HubDictation.active) { wake?.stop(); return }   // the mic is busy elsewhere
        val want = Prefs.wakeWord(this) && Prefs.isPaired(this) && LiveSession.current == null &&
                checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!want) {
            if (wake?.isRunning == true) wake?.stop()
            if (!Prefs.wakeWord(this)) { micHeld = false; wakeBlocked = false; safeForeground() }
            Bus.post(Bus.Event.Wake(false))
            return
        }
        if (wake?.isRunning == true) { Bus.post(Bus.Event.Wake(true)); return }
        // On a phone call the mic belongs to the call — try again in a little while.
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_RINGTONE) {
            scope.launch { delay(20_000); syncWake(fromForeground = false) }
            return
        }
        if (!micHeld || (fromForeground && wakeBlocked)) {
            try {
                goForeground(withMic = true)
            } catch (e: Exception) {
                // e.g. just after a reboot: Android won't hand out the mic until Ghost is opened once
                wakeBlocked = true
                safeForeground()
                Bus.post(Bus.Event.Wake(false))
                return
            }
        }
        val w = wake ?: WakeWord(this, onSilenced = {
            scope.launch {
                wake?.stop()
                wakeBlocked = true
                safeForeground()                     // notification now says "Tap to turn on “Hey Ghost”"
                Bus.post(Bus.Event.Wake(false))
            }
        }) { phrase -> onWake(phrase) }.also { wake = it }
        if (w.start()) {
            wakeBlocked = false
            safeForeground()
            Bus.post(Bus.Event.Wake(true))
        } else {
            if(w.isStopping){scope.launch {delay(600);if(!stopping)syncWake(fromForeground=false)};return}
            wakeBlocked = !fromForeground
            safeForeground()
            Bus.post(Bus.Event.Wake(false))
            Bus.post(Bus.Event.Status("“Hey Ghost” couldn't start: ${WakeWord.lastError ?: "unknown error"}"))
        }
    }

    private fun onWake(phrase: String) {
        if (LiveSession.current != null) return
        if (claiming) return                         // already asking the server about this "Hey Ghost"
        claiming = true
        val heard = wake
        // Several devices may have heard the same "Hey Ghost": the server picks the one that heard it
        // most clearly. Keep listening meanwhile so nothing said after the wake word is lost.
        scope.launch {
            val mine = try { WakeClaim.mine(linkSocket, heard?.lastScore ?: 0f) } finally { claiming = false }
            if (!mine) {
                heard?.dropCapture()
                Bus.post(Bus.Event.Log("🤫 heard “$phrase” — a device nearer you is answering"))
                return@launch
            }
            if (LiveSession.current != null) { heard?.dropCapture(); return@launch }
            LiveSession.carryIn = heard?.takeCapture()?.takeIf { it.isNotEmpty() }
            answerWake(phrase)
        }
    }

    private fun answerWake(phrase: String) {
        wake?.stop()                                 // hand the mic to the voice session
        Bus.post(Bus.Event.Log("👂 heard “$phrase”"))
        chime()
        startVoice(idleMs = 30_000L)                 // hands-free: hang up sooner after a quiet spell
        if(AppState.inForeground && LiveSession.current!=null) {
            try {
                startActivity(Intent(this,HubActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra("ghost_mode",true))
            } catch(_:Exception) { Bus.post(Bus.Event.Log("Open Ghost to see the conversation")) }
        }
    }

    private fun chime() {
        try {
            val t = ToneGenerator(AudioManager.STREAM_MUSIC, 60)
            t.startTone(ToneGenerator.TONE_PROP_ACK, 150)
            Thread.sleep(170)
            t.release()
        } catch (_: Exception) { }
    }

    // ── voice ────────────────────────────────────────────────────────────────
    private fun startVoice(idleMs: Long, firstPrompt: String? = null) {
        if(VoiceIdSettings.enrolling) return
        if (LiveSession.current != null) return
        wake?.stop()                                 // one microphone user at a time
        try {
            goForeground(withMic = true)
        } catch (e: Exception) {
            if (!micHeld) {
                // Android refuses a microphone service unless the app is on screen.
                Bus.post(Bus.Event.Status("Open Ghost to talk — Android won't let it listen from the background."))
                syncWake(fromForeground = false)
                return
            }
        }
        val session = LiveSession(this, api, caps, idleMs) {
            safeForeground()
            // give the audio system a moment to leave call mode, then listen for "Hey Ghost" again
            scope.launch { delay(400); syncWake(fromForeground = false) }
        }
        session.firstPrompt = firstPrompt
        session.start(scope)
    }

    /**
     * What's allowed here changed. A conversation that started with more freedom than there is now ends and starts
     * again with the new rules, because rules given at the start can't be taken back halfway.
     */
    private fun childSafety(msg: JSONObject) {
        ChildSafe.apply(this, msg)
        val live = LiveSession.current ?: return
        if (ChildSafe.state.rank >= live.safeRank) return
        live.stop()
        scope.launch {
            delay(700)
            startVoice(90_000L, "[The conversation started again. In a few friendly words say you're listening, and ask them to say that once more.]")
        }
    }

    fun pauseForVoiceEnrol() { LiveSession.current?.stop(); wake?.stop() }

    // ── morning briefing ─────────────────────────────────────────────────────
    /**
     * The morning alarm was just dismissed (seen by the notification listener). Ghost
     * says good morning with the briefing: Melbourne weather, Australian + Melbourne
     * news, today's calendar. As a conversation if it can listen, else read aloud.
     */
    fun morningBriefing() {
        if (LiveSession.current != null) return
        val prompt = "[MORNING — the user just turned off their alarm. Say good morning by name and give the morning " +
                "briefing using the briefing tool: weather, today's calendar, then 2-3 headlines (Australia and Melbourne). " +
                "Warm, under 45 seconds, then wait — they may ask about something.]"
        if (micHeld) {
            startVoice(idleMs = 40_000L, firstPrompt = prompt)
            return
        }
        scope.launch {
            val text = try { api.callTool("briefing", org.json.JSONObject()) } catch (_: Exception) { "" }
            if (text.isBlank() || text.startsWith("Couldn't reach")) return@launch
            caps.notify("Good morning", text)
            caps.speak("Good morning. " + text.take(1200))
        }
    }

    // ── car mode ─────────────────────────────────────────────────────────────

    /**
     * When the phone changes network (Wi-Fi off, leaving the house) drop the link
     * straight away, rather than waiting ~30 s for a ping to time out. The UI then
     * switches to away mode immediately and the reconnect loop tries the new network.
     */
    private var netCallback: ConnectivityManager.NetworkCallback? = null

    private fun watchNetwork() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        var current: Network? = null
        var first = true                       // the callback fires once on register; the link is already starting
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val switched = current != null && current != network
                current = network
                if (first) { first = false; return }
                if (switched || !linkUp) { startLink() }    // retry on the new network now
            }
            override fun onLost(network: Network) {
                if (network == current) { current = null; connection?.disconnect() }
            }
        }
        try { cm.registerDefaultNetworkCallback(cb); netCallback = cb } catch (_: Exception) { }
    }

    // ── live link ────────────────────────────────────────────────────────────
    private val reconnectGate=ConnectionRetry()
    @Volatile internal var connectionHealth=ConnectionHealth()
        private set
    private fun publishConnection(phase:String,retryAfter:Long=0L) {
        connectionHealth=ConnectionHealth(phase,if(retryAfter>0)android.os.SystemClock.elapsedRealtime()+retryAfter else 0L)
        Bus.post(Bus.Event.Link(phase=="online",phase,connectionHealth.retryAt))
    }
    @Volatile private var linkSocket: WebSocket? = null
    @Volatile private var claiming = false
    @Volatile var linkUp = false
        private set

    @Synchronized
    private fun startLink() {
        if(stopping)return
        if(connection==null)connection=ServerConnection(scope,
            connect={ listener ->
                // move to HTTPS (pinned certificate) as soon as the server offers it
                Prefs.server(this@GhostService).let { cur ->
                    if (!cur.startsWith("https://")) {
                        val up = Tls.upgrade(this@GhostService, cur)
                        if (up != cur) {
                            Prefs.setServer(this@GhostService, up)
                            Bus.post(Bus.Event.Log("🔒 Now talking to Ghost Server over HTTPS"))
                        }
                    }
                }
                val url = api.base.replaceFirst("http", "ws") + "/api/v1/agent"
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                ServerApi.LINK.newWebSocket(Request.Builder().url(url).header("Authorization","Bearer "+Prefs.key(this@GhostService)).build(),listener)
            },
            opened={webSocket ->
                val capsArr = JSONArray()
                val all = caps.declarations(forModel = false)
                for (i in 0 until all.length()) {
                    val d = all.getJSONObject(i)
                    if (d.getString("name") !in Capabilities.NOT_REMOTE) capsArr.put(d)
                }
                webSocket.send(JSONObject().put("type", "hello").put("capabilities", capsArr)
                    .put("info", JSONObject().put("app", "Ghost Android Agent").put("child_safety", 1)).toString())
                linkUp = true
                publishConnection("online")
                if (LiveSession.current == null) safeForeground()
                scope.launch { backHome() }
                scope.launch(Dispatchers.IO) {
                    if (api.renewKeyIfDue()) Bus.post(Bus.Event.Log("🔑 Renewed this device's key with Ghost Server"))
                }
                scope.launch(Dispatchers.IO) { delay(30_000); AppUpdater.check(this@GhostService) }
            },
            message={socket,text ->linkSocket=socket;handle(socket,JSONObject(text))},
            disconnected={
                linkSocket=null
                linkUp=false
                if(connectionHealth.phase !in setOf("approval","signin"))publishConnection("connecting")
                if(!stopping && LiveSession.current==null)safeForeground()
            },
            closed={code ->
                if(code==4403)publishConnection("approval")
                if(code==4403)Bus.post(Bus.Event.Status("Waiting for approval — approve this tablet on the Ghost Server admin page (Security)."))
                if(code==4401){
                    publishConnection("signin")
                    Bus.post(Bus.Event.Status("Ghost Server removed this tablet — pair it again in Settings."))
                    Prefs.forget(this@GhostService);stopSelf()
                }
                code!=4401 && !stopping
            },
            retrying={ms ->
                if(connectionHealth.phase!="approval")publishConnection("retrying",ms)
            },
            connecting={if(connectionHealth.phase!="approval")publishConnection("connecting")})
        connection?.restart()
    }

    private fun handle(socket: WebSocket, msg: JSONObject) {
        when (msg.optString("type")) {
            "call" -> scope.launch {
                val name = msg.optString("tool")
                val reply = JSONObject().put("type", "result").put("id", msg.optString("id"))
                if (name in Capabilities.NOT_REMOTE) {
                    reply.put("ok", false).put("error", "this phone doesn't share '$name' with other devices")
                } else {
                    val result = caps.run(name, msg.optJSONObject("args") ?: JSONObject())
                    val failed = result.startsWith("failed:") || result.startsWith("This phone has no")
                    reply.put("ok", !failed)
                    if (failed) reply.put("error", result) else reply.put("result", result)
                    Bus.post(Bus.Event.Log("↪ another device used this phone: $name → $result"))
                }
                socket.send(reply.toString())
            }
            "wake_result" -> WakeClaim.result(msg)
            // what this device just "heard" was another Ghost in the room, not a person
            "hush" -> LiveSession.current?.stop()
            "quiet" -> Quiet.apply(this, msg)
            // security alerts and other server notices: always shown, Do Not Disturb or not
            "notify" -> {
                if (msg.optString("level") == "health") caps.notify(msg.optString("title", "Ghost"), msg.optString("text"))
                else Quiet.urgentNotify(this, msg.optString("title", "Ghost"), msg.optString("text"))
                Bus.post(Bus.Event.Log("🔒 " + msg.optString("text")))
            }
            "door_ring" -> doorRing(msg.optString("camera").ifBlank { "Front door" }, "bell", first = true)
            "say" -> if (msg.optBoolean("safety")) safetyAlert(msg)
                else if (msg.has("camera")) cameraAlert(msg)
                else deliver("[MESSAGE FROM ${msg.optString("from", "the home server").uppercase()} — say it to the user naturally] " +
                    msg.optString("text"), msg.optString("text"))
            "task_done" -> deliver("[BACKGROUND TASK ${msg.optString("status", "done").uppercase()} — tell the user briefly] " +
                    msg.optString("text"), msg.optString("text"))
            "timers" -> (msg.optJSONArray("items") ?: org.json.JSONArray()).let { House.onTimers(it); LocalAlarms.onTimers(this, it) }
            "lists" -> House.onLists(msg.optJSONObject("lists") ?: JSONObject())
            "notes" -> House.onNotes(msg.optJSONArray("items") ?: org.json.JSONArray())
            "meals" -> House.onMeals(msg.optJSONArray("days") ?: org.json.JSONArray())
            "theme" -> Season.set(this, msg)
            "modes" -> GhostModes.set(msg)
            "child_safety" -> childSafety(msg)
            "child_check" -> {
                LiveSession.current?.stop()
                caps.launchFor(GrownUpActivity.intent(this, msg.optString("what")), "Grown-up check")
            }
            // Ghost Server says an update for this app was just approved: get it now, not at the next 30-minute check
            "app_update" -> if (msg.optString("package") == packageName) scope.launch(Dispatchers.IO) { AppUpdater.check(this@GhostService, force = true) }
            "timer" -> timerEvent(msg)
            // the house alarm (Security page); "everyone has left" prompts are for phones, not wall tablets
            "alarm_status", "alarm_result" -> {
                Bus.post(Bus.Event.Alarm(msg))
                if (msg.optString("type") == "alarm_result") Bus.post(Bus.Event.Log("🔒 " + msg.optString("text")))
            }
        }
    }

    /**
     * Back in touch with the server: hand over anything saved in away mode, and
     * refresh the away-mode kit (memory snapshot + key) every few hours, so it's
     * current when the phone next leaves the house.
     */
    private fun backHome() {
        val n = Offline.sync(this, api)
        if (n > 0) Bus.post(Bus.Event.Log("☁ synced $n thing${if (n == 1) "" else "s"} from away mode"))
        refreshAwayKit(maxAgeMs = 6 * 3_600_000L)
    }

    /**
     * Fetch a fresh away-mode kit (memory snapshot + key) from the server if the one on
     * the phone is older than maxAgeMs — or if the phone has no key yet, e.g. Away mode
     * was only just ticked on the admin page.
     */
    private fun refreshAwayKit(maxAgeMs: Long) {
        val prefs = getSharedPreferences("ghost_offline", Context.MODE_PRIVATE)
        val age = System.currentTimeMillis() - prefs.getLong("saved_at", 0L)
        if (age < maxAgeMs && Offline.available(this)) return
        try {
            val had = Offline.available(this)
            Offline.saveFromSession(this, api.session())
            if (!had && Offline.available(this)) Bus.post(Bus.Event.Log("◐ away mode ready — Ghost will keep working when you leave home"))
            Bus.post(Bus.Event.Link(linkUp,connectionHealth.phase,connectionHealth.retryAt))
        } catch (_: Exception) { }
    }

    /** A timer or alarm set on this tablet went off (rings even in Do Not Disturb), or was stopped somewhere else. */
    private fun timerEvent(msg: JSONObject) {
        val t = msg.optJSONObject("timer") ?: return
        when (msg.optString("event")) {
            "ring" -> if (LocalAlarms.shouldRing(this, t.optString("id"))) ringTimer(this, t, msg.optString("text", "Your timer is done."))
            "stopped" -> { Ringer.stop(t.optString("id")); Bus.post(Bus.Event.TimerStopped(t.optString("id"))) }
        }
    }

    /** Into the conversation if one is running; otherwise spoken + shown. */
    /** Ghost is watching a camera and saw something: say it, and a tap on the notification shows the picture. */
    private fun cameraAlert(msg: JSONObject) {
        val text = msg.optString("text")
        val camera = msg.optString("camera", "camera")
        val pic = msg.optString("picture")
        val live = LiveSession.current
        if (live != null) {
            live.injectText("[CAMERA ALERT from the $camera camera — tell the user right away, in a sentence] $text")
        } else {
            scope.launch(Dispatchers.IO) { GhostVoice.say(this@GhostService, api, text) { caps.plainVoice(it) } }
        }
        val tap = if (pic.startsWith("/files/")) PendingIntent.getActivity(this, (System.currentTimeMillis() % 100000).toInt(),
            Intent(Intent.ACTION_VIEW, android.net.Uri.parse(api.fileUrl(pic))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE) else null
        if (msg.optBoolean("urgent")) Quiet.urgentNotify(this, "📷 $camera", text, tap = tap)
        else caps.notify("📷 $camera", text, tap, high = true)
        if(msg.has("door"))doorRing(camera,msg.optString("door"))
        Bus.post(Bus.Event.Log("📷 $camera: $text"))
        Bus.post(Bus.Event.Announce("📷 $text"))
    }

    /** Someone's at the door. The first word of a ring comes ahead of who it is, and must not count as a second one. */
    private fun doorRing(camera: String, kind: String, first: Boolean = false) {
        val before = GalaxyMoments.door
        val again = !first && DoorRules.bell(kind) && before != null && DoorRules.bell(before.kind) && System.currentTimeMillis() - before.at < 60_000
        if (again) return
        // "someone's walking up" can arrive after they pressed: the bell stays the one that counts
        if (!DoorRules.bell(kind) && before != null && DoorRules.bell(before.kind) && System.currentTimeMillis() - before.at < 60_000) return
        GalaxyMoments.door = GalaxyMoments.Door(kind, camera, System.currentTimeMillis())
        if (!DoorRules.bell(kind) || !HubPrefs.doorFirst(this)) return
        CameraFeedActivity.closeNow()          // opened as they walked up: it would sit over the door and its Speak button
        Bus.post(Bus.Event.Door(camera))
        if (!AppState.hub) caps.launchFor(Intent(this, HubActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), "Front door")
    }

    /** Smoke, gas, a leak or the house alarm: alarm sound through Do Not Disturb, said out loud, shown big on the hub. */
    private fun safetyAlert(msg: JSONObject) {
        val text = msg.optString("text")
        Quiet.urgentNotify(this, "⚠ Safety alert", text, safety = true)
        val live = LiveSession.current
        if (live != null) live.injectText("[SAFETY ALERT — tell everyone in the room immediately and clearly] $text")
        else scope.launch(Dispatchers.IO) { GhostVoice.say(this@GhostService, api, "Safety alert. $text") { caps.plainVoice(it) } }
        Bus.post(Bus.Event.Log("⚠ $text"))
        Bus.post(Bus.Event.Announce("⚠ $text"))
    }

    private fun deliver(prompt: String, plain: String) {
        val live = LiveSession.current
        if (live != null) {
            live.injectText(prompt)
        } else {
            scope.launch(Dispatchers.IO) { GhostVoice.say(this@GhostService, api, plain) { caps.plainVoice(it) } }
            caps.notify("Ghost", plain)
        }
        Bus.post(Bus.Event.Log("📣 $plain"))
        Bus.post(Bus.Event.Announce(plain))
    }

    companion object {
        private const val CH_LINK = "ghost_link"
        private const val NOTIF_ID = 7
        const val ACTION_RECONNECT = "com.adam.ghosttablet.RECONNECT"
        fun reconnect(ctx:Context) {ContextCompat.startForegroundService(ctx,Intent(ctx,GhostService::class.java).setAction(ACTION_RECONNECT))}
        const val ACTION_TALK = "com.adam.ghosttablet.TALK"
        const val ACTION_STOP_TALK = "com.adam.ghosttablet.STOP_TALK"
        const val ACTION_SYNC_WAKE = "com.adam.ghosttablet.SYNC_WAKE"
        const val ACTION_BRIEFING = "com.adam.ghosttablet.BRIEFING"
        @Volatile var instance: GhostService? = null

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, GhostService::class.java))
        }

        /** Ring here: told to by the server, or by LocalAlarms when the server can't be reached. */
        fun ringTimer(ctx: Context, t: JSONObject, text: String) {
            Ringer.start(ctx, t)
            LiveSession.current?.injectText("[A TIMER JUST WENT OFF — tell the user in a few words] $text")
            Bus.post(Bus.Event.TimerRing(t, text))
            if (!AppState.inForeground) {
                val open = PendingIntent.getActivity(ctx, 7, Intent(ctx, HubActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
                Capabilities(ctx).notify("⏰ " + (t.optString("label").ifBlank { t.optString("kind", "timer") }), text, open, high = true)
            }
        }

        fun talk(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, GhostService::class.java).setAction(ACTION_TALK))
        }

        /** Call while Ghost is on screen: (re)starts or stops "Hey Ghost" to match the setting. */
        fun syncWake(ctx: Context, restart: Boolean = false) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, GhostService::class.java)
                .setAction(ACTION_SYNC_WAKE).putExtra("restart", restart))
        }

        fun stopTalking(ctx: Context) {
            ctx.startService(Intent(ctx, GhostService::class.java).setAction(ACTION_STOP_TALK))
        }
    }
}


