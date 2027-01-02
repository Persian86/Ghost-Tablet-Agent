package com.adam.ghosttablet

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.LinkedBlockingQueue
import kotlin.math.sqrt

/**
 * One Gemini Live voice conversation, straight from the phone to Google.
 *
 *   1. GET /api/v1/session from Ghost Server → system instruction (who Ghost
 *      is, the household's memory and rules, the other devices), the server
 *      tools, and a single-use Gemini token. The Gemini key never touches the phone.
 *   2. Open the Live WebSocket with that token; tools = server tools + this
 *      phone's capabilities.
 *   3. Stream the mic (16 kHz PCM) up, play Ghost's voice (24 kHz PCM) back.
 *   4. Tool calls: this phone's own → run here; anything else → Ghost Server.
 *   5. Each finished exchange is posted to the server so other devices can
 *      pick up the thread.
 *
 * Ends when stop() is called, when the user says goodbye (the stop_listening
 * tool), or after idleMs with nobody speaking.
 */
class LiveSession(
    private val ctx: Context,
    private val api: ServerApi,
    private val caps: Capabilities,
    private val idleMs: Long = IDLE_MS,
    private val onEnded: () -> Unit,
) {
    companion object {
        /** Dropped for the rest of the app's life if a model refuses the English hint. */
        @Volatile var languageHint = true
        /** Speech after "Hey Ghost", heard while the server picked which device answers. */
        @Volatile var carryIn: ByteArray? = null
        @Volatile var current: LiveSession? = null
            private set
        private val ownerLock=Any()
        private const val IN_RATE = 16_000
        private const val OUT_RATE = 24_000
        private const val IDLE_MS = 90_000L
        private const val STOP_TOOL = "stop_listening"
        private const val HOST = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage"
    }

    private val setupAttempt=VoiceSetupAttempt()
    private val turnFlow=VoiceTurnFlow()
    private val toolGate=VoiceToolGate()
    private val mediaNonce=java.util.UUID.randomUUID().toString()+":"
    private fun mediaToken(id:String)=mediaNonce+id
    internal fun ownsMediaToken(token:String)=token.startsWith(mediaNonce) && token.length>mediaNonce.length
    internal fun mediaCallActive(token:String)=!ended && current===this && ownsMediaToken(token) && toolGate.running(token.removePrefix(mediaNonce))
    private val transcript=VoiceTurnTranscript()
    private var ws: WebSocket? = null
    private var recorder: AudioRecord? = null
    private var track: AudioTrack? = null
    @Volatile private var mouth: GhostAudioMouth? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private data class PlaybackPacket(val pcm:ByteArray,val generation:Int)
    private val playQ = LinkedBlockingQueue<PlaybackPacket>()
    private val audioEpoch=VoiceAudioEpoch()
    private val audioGeneration:Int get()=audioEpoch.generation
    private val jobs = java.util.concurrent.CopyOnWriteArrayList<Job>()
    @Volatile private var liveScope: CoroutineScope? = null
    @Volatile private var endingForMusic = false
    private var ownTools = setOf<String>()
    /** How much this conversation was allowed when its rules were given (ChildSafe.State.rank). */
    @Volatile internal var safeRank = 0
        private set
    @Volatile private var ready = false
    @Volatile private var ended = false
    @Volatile private var lastActivity = android.os.SystemClock.elapsedRealtime()
    @Volatile private var speakingUntil = 0L
    private var audioRoute:VoiceAudioRoute?=null
    // Listen from the wake word: speech before Gemini is ready is kept here and sent first.
    private val early=EarlyAudio()
    @Volatile private var earlyJob:Job?=null
    private val speakerProbeDelegate=lazy { VoiceIdentityProbe(ctx) { who ->
        if(!ended && current===this) {
            val label=who?.let { JSONObject.quote(it) } ?: "unknown"
            Bus.post(Bus.Event.Log("Voice match: ${who ?: "unknown"}"))
            injectText("[SPEAKER PERSONALISATION] Recent voice match: $label. This is uncertain personalisation, not authentication or permission. Never use it to unlock or reveal private data. If uncertain or corrected, ask who is speaking.")
        }
    } }
    private val speakerProbe by speakerProbeDelegate

    fun start(scope: CoroutineScope) {
        MusicHandoff.sessionStarting(ctx)
        synchronized(ownerLock) {
            if(ended || current!=null)return
            current=this
        }
        lastActivity = android.os.SystemClock.elapsedRealtime()
        startedAt = lastActivity
        liveScope = scope
        postSession(Bus.Event.Voice("connecting"))
        beginEarlyListening(scope)
        jobs += scope.launch { watchForMusic() }
        jobs += scope.launch {
            try {
                val s = try {
                    api.session(quick = GhostService.instance?.linkUp != true)
                } catch (e: GhostServerException) {
                    if (e.unauthorized) throw e
                    null
                } catch (e: Exception) {
                    null                                   // can't reach the server
                }
                if(ended || current!==this@LiveSession)return@launch
                if (s != null) Offline.saveFromSession(ctx, s)
                localOk = s?.optBoolean("local_commands") == true
                val g = s?.optJSONObject("gemini")
                ownPc = g?.optBoolean("local") == true
                if (s != null && g != null && !g.has("error")) {
                    connect(s, g, scope)
                } else if (goLocal(scope)) {
                    return@launch
                } else if (Offline.available(ctx)) {
                    away = true
                    Bus.post(Bus.Event.Status(
                        if (s == null) "Can't reach Ghost Server, so Ghost is running on the phone (away mode)."
                        else "Server voice isn't working (${g?.optString("error")}), so Ghost is using away mode."))
                    connect(awaySession(), awayGemini(), scope)
                } else {
                    throw GhostServerException(g?.optString("error")?.takeIf { it.isNotEmpty() }
                        ?: ("Can't reach Ghost Server. To use Ghost away from home, turn on Away mode on the " +
                            "server admin page while you're home, or paste a Gemini key in ⚙."))
                }
            } catch (e: Exception) {
                if(ended || current!==this@LiveSession)return@launch
                Bus.post(Bus.Event.Status(e.message ?: "Couldn't start talking"))
                stop()
            }
        }
    }

    // ── when Gemini can't be reached: the AI PC does the basics (LocalVoice.kt) ──
    @Volatile private var localOk = false
    @Volatile private var localUsed = false
    /** This device is set to talk to the AI on the family's own PC: nothing is broken, and it's a conversation. */
    @Volatile private var ownPc = false
    private val clock = VoiceClock()
    @Volatile private var startedAt = 0L

    private fun timing(kind: String, ms: Long) {
        if (away || ms <= 0) return
        Thread { api.voiceTiming(JSONObject().put(kind + "_ms", ms)) }.start()
    }

    /** True when the home server can take over this request. Only before Gemini has ever connected. */
    private fun goLocal(scope: CoroutineScope): Boolean {
        if (!localOk || localUsed || away || setupDone || earlyJob == null || ended) return false
        localUsed = true
        setupAttempt.stop()
        try { ws?.cancel() } catch (_: Exception) { }
        jobs += scope.launch(kotlinx.coroutines.Dispatchers.IO) { runLocal() }
        return true
    }

    private suspend fun runLocal() {
        fun going() = !ended && current===this
        try {
            if (!ownPc) Bus.post(Bus.Event.Status(LocalVoice.HELLO))
            var first = true
            do {
                postSession(Bus.Event.Voice("listening"))
                val ear = if (!ownPc) EndOfSpeech() else if (first) EndOfSpeech(quietMs = 700) else EndOfSpeech(quietMs = 700, giveUpMs = 5_000)
                while (going() && ear.state != EndOfSpeech.State.DONE && ear.state != EndOfSpeech.State.NOTHING) {
                    val blocks = early.drain()
                    if (blocks.isEmpty()) { delay(30); continue }
                    for (b in blocks) {
                        val level = rms(b, b.size)
                        postSession(Bus.Event.Level(level))
                        ear.add(b, level)
                    }
                }
                if (!going()) return
                if (ear.state == EndOfSpeech.State.NOTHING) {
                    if (first) Bus.post(Bus.Event.Status("Went quiet, so Ghost stopped listening."))
                    stop(); return
                }
                val asked = android.os.SystemClock.elapsedRealtime()
                postSession(Bus.Event.Level(0f)); postSession(Bus.Event.Voice("thinking"))
                val voice = LocalVoice.Speaker(::going) { postSession(Bus.Event.Level(it)) }
                var spoke = false
                val r = try {
                    api.localCommand(ear.audio()) { p ->
                        if (!going()) throw kotlinx.coroutines.CancellationException("stopped")
                        p.optString("heard").takeIf { it.isNotBlank() }?.let { postSession(Bus.Event.Heard(it)) }
                        if (p.optString("audio").isNotEmpty()) {
                            if (!spoke) {
                                spoke = true
                                postSession(Bus.Event.Voice("speaking"))
                                timing("local", android.os.SystemClock.elapsedRealtime() - asked)
                            }
                            p.optString("say").takeIf { it.isNotBlank() }?.let { postSession(Bus.Event.Said(it)) }
                            voice.add(p)
                        }
                    }
                } finally { voice.finish() }
                if (!going()) return
                if (!first && r.optString("heard").isBlank()) { stop(); return }      // a noise, not a question
                postSession(Bus.Event.Said(r.optString("text")))       // all of it, to read
                if (!spoke) delay(2_500)                      // no voice: leave the words up to read
                if (!ownPc || !going() || r.optBoolean("over")) break
                first = false
                delay(250); early.drain()                     // the end of his own voice isn't a question
            } while (going())
            if (going()) stop()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) {
            if (going()) { Bus.post(Bus.Event.Status(if (e is java.io.IOException) "Lost the connection for a moment. Ask me again." else e.message ?: "Ghost couldn't do that just now.")); stop() }
        }
    }

    // ── away mode: straight to Gemini with the phone's copy of the key ─────────
    @Volatile private var away = false

    /** Something for Ghost to say as soon as it's connected (car briefing, morning briefing…). */
    @Volatile var firstPrompt: String? = null

    private fun awaySession(): JSONObject = JSONObject()
        // Nobody can say who's here without the server, so the shared tablet goes to G until it's back.
        .put("child_safety", if (ChildSafe.state.on) JSONObject().put("on", true).put("level", "G").put("why", "unsure")
            .put("blocked", JSONArray(ChildSafe.asleep("").blocked.toList())).put("away_rules", ChildSafe.state.awayRules) else JSONObject().put("on", false))
        .put("system_instruction", Offline.instruction(ctx))
        .put("server_tools", JSONArray().put(Offline.rememberDeclaration()))

    private fun awayGemini(): JSONObject = JSONObject()
        .put("api_key", Offline.key(ctx))
        .put("model", Offline.liveModel(ctx))
        .put("voice", Offline.voice(ctx))
        .put("api_version", "v1alpha")      // same API version as the (working) home path

    // ── connect & set up ─────────────────────────────────────────────────────
    private fun connect(s: JSONObject, g: JSONObject, scope: CoroutineScope) {
        if(ended || current !== this)return
        setupDone=false
        val version = g.optString("api_version", "v1alpha")
        val token = g.optString("token")
        val req = if (token.isNotEmpty()) {
            Request.Builder()
                .url("$HOST.$version.GenerativeService.BidiGenerateContentConstrained")
                .header("Authorization", "Token $token").build()
        } else {
            Request.Builder()
                .url("$HOST.$version.GenerativeService.BidiGenerateContent?key=" + g.getString("api_key")).build()
        }

        s.optJSONObject("child_safety")?.let { ChildSafe.apply(ctx, it) }
        val safe = ChildSafe.state
        safeRank = safe.rank
        val every = caps.declarations()
        val own = JSONArray()
        for (i in 0 until every.length()) every.getJSONObject(i).let { if (!ChildSafe.blocks(it.optString("name"))) own.put(it) }
        ownTools = (0 until own.length()).map { own.getJSONObject(it).getString("name") }.toSet()
        val decls = JSONArray()
        val server = s.optJSONArray("server_tools") ?: JSONArray()
        for (i in 0 until server.length()) decls.put(server.get(i))
        for (i in 0 until own.length()) decls.put(own.get(i))
        decls.put(JSONObject().put("name", STOP_TOOL).put("description",
            "End this voice conversation and go back to waiting for 'Hey Ghost'. Call it when the user says " +
                    "goodbye, thanks that's all, never mind, stop listening, or otherwise signals they're done. " +
                    "Say a very short sign-off first."))

        var model = g.optString("model", GeminiModel.LIVE)
        if (!model.startsWith("models/")) model = "models/$model"
        // Ghost must not say "the lights are on" before they are: from 3.8 on each tool has to ask to be waited for
        if (GeminiModel.waitsNot(model)) for (i in 0 until decls.length()) decls.getJSONObject(i).put("behavior", "BLOCKING")
        val instruction = s.optString("system_instruction") +
                "\n\n[THIS DEVICE]\nYou are talking through the household's shared Ghost Hub tablet. Tools that are not server tools " +
                "act on THIS tablet. Keep spoken answers brief and conversational. When interrupted, focus on the user's new request. " +
                "For follow-ups such as 'make it brighter', use the device and successful tool result already established in this conversation; " +
                "ask which device if the reference is ambiguous. Never say a device action succeeded before its tool result confirms success. " +
                "When they're done, call $STOP_TOOL. If they want you to see something, call look(on=true); " +
                "camera pictures then arrive about once a second — describe what you actually see, and say so if it's unclear." +
                // the server's own instruction ends with these rules; away from it, and after the lines above, say them again
                (if (safe.limited && safe.awayRules.isNotBlank() && (away || safe.level == "G")) "\n\n" + safe.awayRules else "")
        val setup = JSONObject().put("setup", JSONObject()
            .put("model", model)
            .put("generationConfig", JSONObject()
                .put("responseModalities", JSONArray().put("AUDIO"))
                .put("speechConfig", JSONObject().put("voiceConfig", JSONObject()
                    .put("prebuiltVoiceConfig", JSONObject().put("voiceName", g.optString("voice", "Fenrir"))))))
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", instruction))))
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", decls)).also {
                if (away && useSearch && !safe.on) it.put(JSONObject().put("googleSearch", JSONObject()))   // stands in for the server's web tools
            })
            // Hint the transcript toward English so short phrases aren't heard as another language.
            .put("inputAudioTranscription", if (languageHint) JSONObject().put("languageCodes", JSONArray().put("en-AU").put("en-US")) else JSONObject())
            .put("outputAudioTranscription", JSONObject()))

        val attempt = setupAttempt.begin(android.os.SystemClock.elapsedRealtime())
        ws = ServerApi.HTTP.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if(ended || current !== this@LiveSession || !setupAttempt.opened(attempt,android.os.SystemClock.elapsedRealtime())) {
                    webSocket.cancel();return
                }
                Bus.post(Bus.Event.Log("voice: secure Gemini connection opened; waiting for setup confirmation"))
                if(!webSocket.send(setup.toString()))dropped("Couldn't send the voice setup request",s,g,scope)
            }

            override fun onMessage(webSocket: WebSocket, text: String) = safely(text, scope, attempt)
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) = safely(bytes.utf8(), scope, attempt)

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (ended || !setupAttempt.current(attempt)) return
                val http = response?.let { r ->
                    val body = try { r.body?.string()?.take(200) } catch (_: Exception) { null }
                    " (HTTP ${r.code}${if (body.isNullOrBlank()) "" else ": $body"})"
                } ?: ""
                dropped("${t.message ?: t.javaClass.simpleName}$http", s, g, scope)
            }

            // Gemini closes the socket itself when it rejects the setup — that arrives
            // here, with the reason. (Without this the session sat on "Connecting…".)
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                if (ended || !setupAttempt.current(attempt)) return
                if (code == 1000 && setupDone) stop() else dropped("closed ($code) $reason".trim(), s, g, scope)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (ended || !setupAttempt.current(attempt)) return
                if (code == 1000 && setupDone) stop() else dropped("closed ($code) $reason".trim(), s, g, scope)
            }
        })
        // Opening the secure connection and Gemini setup have separate deadlines.
        jobs += scope.launch {
            while(isActive && !ended) {
                val remaining=setupAttempt.remaining(attempt,android.os.SystemClock.elapsedRealtime()) ?: return@launch
                if(remaining>0)delay(remaining)
                else {
                    val phase=setupAttempt.expire(attempt,android.os.SystemClock.elapsedRealtime()) ?: continue
                    setupTimedOut(phase,scope)
                    return@launch
                }
            }
        }
    }

    private fun setupTimedOut(phase:VoiceSetupAttempt.Phase,scope:CoroutineScope) {
        if(ended || current !== this)return
        val reason=if(phase==VoiceSetupAttempt.Phase.OPENING)
            "Tablet couldn't open the secure Gemini connection within 15 s"
        else "Gemini opened the connection but didn't confirm voice setup within 20 s"
        try { ws?.cancel() } catch(_:Exception) {}
        if(setupAttempt.retry()) {
            Bus.post(Bus.Event.Status("$reason. Retrying voice once…"))
            jobs += scope.launch {
                try {
                    if(ended || current !== this@LiveSession)return@launch
                    // Home tokens are single-use: never replay a timed-out token.
                    val fresh=if(away)null else api.session(quick=true)
                    val credentials=if(away)awayGemini() else fresh?.optJSONObject("gemini")
                    if(ended || current !== this@LiveSession)return@launch
                    if((credentials==null || credentials.has("error")) && goLocal(scope))return@launch
                    if(credentials==null || credentials.has("error"))throw GhostServerException("Couldn't obtain a fresh voice session")
                    connect(fresh ?: awaySession(),credentials,scope)
                } catch(e:Exception) {
                    if(!ended) { Bus.post(Bus.Event.Status("Voice retry couldn't start. Check the tablet's server connection and try again."));stop() }
                }
            }
        } else if(!goLocal(scope)) {
            Bus.post(Bus.Event.Status("$reason after one retry. Tap Talk to try again."))
            stop()
        }
    }

    @Volatile private var setupDone = false
    @Volatile private var useSearch = !Offline.searchBlocked(ctx)

    /** The connection failed or was refused. Away mode retries once without Google Search, then gives up with the reason. */
    @Synchronized
    private fun dropped(why: String, s: JSONObject, g: JSONObject, scope: CoroutineScope) {
        if (ended) return
        if (!setupDone && languageHint && ("language" in why.lowercase() || "transcription" in why.lowercase())) {
            languageHint = false   // this model doesn't take the hint: reconnect with automatic language detection
            setupAttempt.stop()
            try { ws?.cancel() } catch (_: Exception) { }
            connect(s, g, scope)
            return
        }
        val quota = "quota" in why.lowercase() || "exhausted" in why.lowercase()
        if (!setupDone && away && useSearch) {
            // Free Gemini keys get no Google Search allowance with the newer Live models; Gemini
            // reports that as "exceeded your current quota". Retry without search and remember.
            useSearch = false
            if (quota) Offline.setSearchBlocked(ctx, true)
            Bus.post(Bus.Event.Log("voice: Gemini refused web search on this key — continuing without it"))
            try { ws?.cancel() } catch (_: Exception) { }
            connect(s, g, scope)
            return
        }
        if (quota) {
            Bus.post(Bus.Event.Status("Gemini says this key is out of quota — " +
                    (if (away) "away mode is using ${Offline.keySource(ctx)}. " else "") +
                    "Check billing / limits for that key in Google AI Studio (aistudio.google.com)."))
            stop()
            return
        }
        if (goLocal(scope)) return
        val where = if (away) "Away mode voice" else "Voice"
        Bus.post(Bus.Event.Status(if (setupDone) "$where connection dropped: $why" else "$where couldn't connect to Gemini: $why"))
        stop()
    }

    // ── messages from Gemini ─────────────────────────────────────────────────
    private fun safely(raw: String, scope: CoroutineScope, attempt:Int) {
        if(ended || current !== this || !setupAttempt.current(attempt))return
        try { onServer(JSONObject(raw), scope, attempt) }
        catch (e: Exception) { Bus.post(Bus.Event.Log("voice: skipped a message (${e.javaClass.simpleName})")) }
    }

    private fun onServer(m: JSONObject, scope: CoroutineScope, attempt:Int) {
        if(ended || current !== this || !setupAttempt.current(attempt))return
        if (m.has("setupComplete")) {
            if(!setupAttempt.ready(attempt))return
            setupDone = true
            timing("connect", android.os.SystemClock.elapsedRealtime() - startedAt)
            try {
                startAudio(scope)
                if(ended || current!==this)return
                ready = true
                turnFlow.ready()
                firstPrompt?.let { firstPrompt = null; injectText(it) }
                presentVoice()
            } catch(_:Exception) {
                if(!ended)Bus.post(Bus.Event.Status("The tablet couldn't start its microphone or speaker. Check microphone permission and try Talk again."))
                stop()
            }
            return
        }
        if(!setupDone)return // Never process tools or audio before setup confirmation.
        m.optJSONObject("toolCallCancellation")?.optJSONArray("ids")?.let {ids->
            val cancelled=(0 until ids.length()).map {ids.optString(it)}
            toolGate.cancel(cancelled)
            MarqueeVoiceBridge.cancel(cancelled.map {mediaToken(it)})
            if(CompanionActions.state.cancel(cancelled.map {mediaToken(it)},android.os.SystemClock.elapsedRealtime()))Bus.post(Bus.Event.Action())
        }
        m.optJSONObject("serverContent")?.let { sc ->
            val interrupted=sc.optBoolean("interrupted")
            if(interrupted) {
                audioEpoch.clear()
                playQ.clear()
                mouth?.interrupt()
                speakingUntil=0
                turnFlow.interrupted()
                postSession(Bus.Event.Level(0f))
                presentVoice()
            }
            sc.optJSONObject("inputTranscription")?.optString("text")?.also { GhostMood.fromWords(it) }?.let {
                if (it.isNotBlank()) { transcript.input(it); lastActivity = android.os.SystemClock.elapsedRealtime() }
            }
            sc.optJSONObject("outputTranscription")?.optString("text")?.also { GhostMood.fromWords(it) }?.let { if (it.isNotBlank()) transcript.output(it) }
            sc.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
                for (i in 0 until (if(interrupted)0 else parts.length())) {
                    val data = parts.getJSONObject(i).optJSONObject("inlineData")?.optString("data") ?: continue
                    val pcm = Base64.decode(data, Base64.DEFAULT)
                    clock.answered(android.os.SystemClock.elapsedRealtime())?.let { timing("reply", it) }
                    playQ.offer(PlaybackPacket(pcm,audioEpoch.queued()))
                    lastActivity = android.os.SystemClock.elapsedRealtime()
                    presentVoice()
                }
            }
            if (sc.optBoolean("turnComplete")) finishTurn(scope)
        }
        m.optJSONObject("toolCall")?.optJSONArray("functionCalls")?.let { calls ->
            for(i in 0 until calls.length())toolGate.register(calls.getJSONObject(i).optString("id"))
            turnFlow.processing();presentVoice()
            jobs += scope.launch { answerTools(calls) }
        }
        if (m.has("goAway")) Bus.post(Bus.Event.Status("Voice session ending soon — tap again if it drops."))
    }

    private suspend fun answerTools(calls: JSONArray) {
        val responses = JSONArray()
        for (i in 0 until calls.length()) {
            val fc = calls.getJSONObject(i)
            val id=fc.optString("id")
            if(ended || current!==this || !toolGate.claim(id))continue
            val name = fc.optString("name")
            val args = fc.optJSONObject("args") ?: JSONObject()
            if (name == STOP_TOOL) {
                if(!toolGate.finish(id))continue
                responses.put(JSONObject().put("id", id).put("name", name)
                    .put("response", JSONObject().put("result", "ok")))
                sendToolResponses(responses)
                hangUpAfterSpeaking(id,audioGeneration)
                return
            }
            val tracked=!away && (name=="device_action" || (name=="home_assistant" && args.optString("action") !in setOf("status","list")))
            val token=mediaToken(id)
            val label=if(name=="home_assistant")"Home action" else "Device action"
            var receipt:JSONObject?=null
            val stillActive=synchronized(this) {
                if(ended || current!==this || !toolGate.running(id))false
                else {if(tracked){CompanionActions.state.begin(token,label,android.os.SystemClock.elapsedRealtime());Bus.post(Bus.Event.Action())};true}
            }
            if(!stillActive)continue
            val result = try {when {
                name in ownTools -> caps.run(name, args)
                away && name == Offline.REMEMBER_TOOL -> Offline.remember(ctx, args.optString("fact"), args.optString("section"))
                away -> "That needs the home server, which this phone can't reach right now."
                else -> api.callTool(name, args, token) {receipt=it}
            }}catch(_:kotlinx.coroutines.CancellationException){return}
            catch(_:Exception){"That action couldn't finish. Check the device or server connection before trying again."}
            if (MusicHandoff.startsMusic(name, args, result)) MusicHandoff.musicStarted()
            if(ended || current!==this || !toolGate.finish(id))continue
            if(tracked){
                CompanionActions.state.finish(token,receipt?.optString("phase") ?: "unconfirmed",label,
                    receipt?.optString("detail") ?: "No confirmation was received. The action may have run; check before trying again.",android.os.SystemClock.elapsedRealtime())
                Bus.postIf(Bus.Event.Action()){!ended && current===this}
            }
            Bus.post(Bus.Event.Log("⚙ $name → ${result.take(140)}"))
            responses.put(JSONObject().put("id", fc.optString("id")).put("name", name)
                .put("response", JSONObject().put("result", result)))
        }
        lastActivity = android.os.SystemClock.elapsedRealtime()
        sendToolResponses(responses)
    }

    private fun sendToolResponses(responses:JSONArray) {
        if(ended || current!==this)return
        val allowed=JSONArray()
        for(i in 0 until responses.length())responses.optJSONObject(i)?.let {if(toolGate.respond(it.optString("id")))allowed.put(it)}
        if(allowed.length()>0)ws?.send(JSONObject().put("toolResponse",JSONObject().put("functionResponses",allowed)).toString())
    }

    /** Let the sign-off finish playing, then end. */
    private suspend fun hangUpAfterSpeaking(id:String,generation:Int) {
        delay(1_200)
        val deadline = android.os.SystemClock.elapsedRealtime() + 6_000
        while ((playQ.isNotEmpty() || android.os.SystemClock.elapsedRealtime() < speakingUntil || mouth?.hasPendingAudio()==true || audioEpoch.pending()) && android.os.SystemClock.elapsedRealtime() < deadline) {
            if(ended || current!==this || generation!=audioGeneration || !toolGate.respond(id))return
            delay(100)
        }
        delay(500)
        if(!ended && current===this && generation==audioGeneration && toolGate.respond(id))stop()
    }

    /**
     * Music started that Ghost didn't start in this turn (the player, the Spotify app): stop
     * listening, so he doesn't take the song for someone talking. If he's mid-answer, after it.
     */
    fun musicStarted() {
        if (ended || current !== this || endingForMusic) return
        if (MusicHandoff.hangUpPending() || toolGate.pendingIds().isNotEmpty()) { MusicHandoff.musicStarted(); return }
        val s = liveScope ?: return
        jobs += s.launch { endAfterSpeaking() }
    }

    private suspend fun watchForMusic() {
        while (!ended) {
            delay(1_500)
            if (ended || current !== this) return
            if (MusicHandoff.startedPlayingHere(ctx)) musicStarted()
        }
    }

    /** Music just started: stop listening once Ghost has said so (see MusicHandoff). */
    private suspend fun endAfterSpeaking() {
        if (endingForMusic) return
        endingForMusic = true
        delay(800)
        val deadline = android.os.SystemClock.elapsedRealtime() + 6_000
        while ((playQ.isNotEmpty() || android.os.SystemClock.elapsedRealtime() < speakingUntil || mouth?.hasPendingAudio()==true || audioEpoch.pending()) && android.os.SystemClock.elapsedRealtime() < deadline) {
            if(ended || current!==this)return
            delay(100)
        }
        delay(400)
        if(!ended && current===this)stop()
    }

    private fun finishTurn(scope: CoroutineScope) {
        if (MusicHandoff.takeHangUp()) jobs += scope.launch { endAfterSpeaking() }
        if(ended || current!==this)return
        val turn=transcript.take()
        val u=turn.user;val a=turn.assistant
        MusicHandoff.heard(u)
        if (u.isNotEmpty()) postSession(Bus.Event.Heard(u))
        if (a.isNotEmpty()) postSession(Bus.Event.Said(a))
        if (u.isNotEmpty() || a.isNotEmpty()) jobs += scope.launch { log(u, a) }
        turnFlow.completed();presentVoice()
    }

    private fun log(u: String, a: String) {
        try {if (away) Offline.logTurns(ctx, u, a) else api.logTurns(u, a)}
        catch(_:Exception){android.util.Log.w("GhostVoice","The conversation transcript could not be saved")}
    }

    /** A camera frame (JPEG) for Gemini to see. Sent ~1 per second while Ghost's camera is on. */
    fun sendFrame(jpeg: ByteArray) {
        if (!ready || ended || current!==this) return
        val b64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)
        ws?.send("{\"realtimeInput\":{\"video\":{\"data\":\"$b64\",\"mimeType\":\"image/jpeg\"}}}")
        lastActivity = android.os.SystemClock.elapsedRealtime()
    }

    /** Messages from the server ("dinner's ready") are fed in as a user turn. */
    fun injectText(text: String) {
        if (!ready || ended || current!==this) return
        turnFlow.processing();presentVoice()
        ws?.send(JSONObject().put("clientContent", JSONObject()
            .put("turns", JSONArray().put(JSONObject().put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", text)))))
            .put("turnComplete", true)).toString())
    }

    // ── audio ────────────────────────────────────────────────────────────────
    /** Call-mode audio route + the voice microphone (echo cancelling on), recording. */
    @SuppressLint("MissingPermission")   // checked by MainActivity before talking starts
    @Synchronized
    private fun openMic():AudioRecord {
        recorder?.let { return it }
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val route=VoiceAudioRoute(object:VoiceRouteOutput {
            override var mode:Int
                get()=am.mode
                set(value){am.mode=value}
            @Suppress("DEPRECATION")
            override var speaker:Boolean
                get()=am.isSpeakerphoneOn
                set(value){am.isSpeakerphoneOn=value}
        })
        audioRoute=route
        route.acquire(AudioManager.MODE_IN_COMMUNICATION)

        val inMin = AudioRecord.getMinBufferSize(IN_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(inMin>0) {"Microphone PCM format unavailable"}
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, IN_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(inMin, 3200) * 2)
        recorder = rec
        check(rec.state==AudioRecord.STATE_INITIALIZED) {"Microphone unavailable"}
        if (AcousticEchoCanceler.isAvailable()) aec = AcousticEchoCanceler.create(rec.audioSessionId)?.also { it.enabled = true }
        if (NoiseSuppressor.isAvailable()) ns = NoiseSuppressor.create(rec.audioSessionId)?.also { it.enabled = true }
        rec.startRecording()
        check(rec.recordingState==AudioRecord.RECORDSTATE_RECORDING) {"Microphone didn't start"}
        return rec
    }

    /** Start the microphone on the wake word and keep what's said until Gemini is ready. */
    private fun beginEarlyListening(scope: CoroutineScope) {
        if(ended || current!==this)return
        carryIn?.let { held -> carryIn = null; var k = 0; while (k < held.size) { early.add(held.copyOfRange(k, minOf(held.size, k + 1280))); k += 1280 } }
        val rec=try {openMic()} catch(_:Exception) {releaseEarlyMic();return}   // falls back to listening once ready
        earlyJob=scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val buf=ByteArray(1280)
            try {
                while(isActive && !ended) {
                    val n=rec.read(buf,0,buf.size)
                    if(n<0)break
                    if(n>0)early.add(buf.copyOf(n))
                }
            } catch(_:Exception) {}
        }.also {jobs+=it}
    }

    /** Give the microphone back without having used it (a failed start). */
    private fun releaseEarlyMic() {
        earlyJob?.cancel();earlyJob=null
        early.drain()
        try {recorder?.stop()}catch(_:Exception){}
        try {recorder?.release()}catch(_:Exception){};recorder=null
        try {aec?.release()}catch(_:Exception){};aec=null
        try {ns?.release()}catch(_:Exception){};ns=null
        try {audioRoute?.release()}catch(_:Exception){};audioRoute=null
    }

    @Synchronized
    private fun startAudio(scope: CoroutineScope) {
        if(ended || current!==this)return
        val rec = openMic()            // already running if it started on the wake word

        val outMin = AudioTrack.getMinBufferSize(OUT_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(outMin>0) {"Speaker PCM format unavailable"}
        val trk = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(OUT_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(outMin, OUT_RATE))   // ~0.5 s
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = trk
        check(trk.state==AudioTrack.STATE_INITIALIZED) {"Speaker unavailable"}
        val mouthDriver = GhostAudioMouth(trk) {
            if(!ended && current===this@LiveSession){Bus.post(Bus.Event.Status("The speaker stopped. Tap Talk to reconnect."));stop()}
        }
        mouth = mouthDriver
        trk.play()

        // mic → Gemini, 40 ms blocks; same PCM format and capture buffer.
        jobs += scope.launch {
            val buf = ByteArray(1280)
            try {
            // What was said while connecting goes first, in order, then the live microphone.
            earlyJob?.cancelAndJoin();earlyJob=null
            val held=early.drain()
            if(held.isNotEmpty())Bus.post(Bus.Event.Log("voice: sent ${held.sumOf {it.size}/32} ms said while connecting"))
            var behind=held.sumOf {it.size}/32L
            for(block in held) {
                behind-=block.size/32
                clock.mic(rms(block,block.size),android.os.SystemClock.elapsedRealtime()-behind)
                if(!isActive || ended || current!==this@LiveSession)break
                probeAudio(block,block.size,false)
                ws?.send("{\"realtimeInput\":{\"audio\":{\"data\":\"${Base64.encodeToString(block,Base64.NO_WRAP)}\",\"mimeType\":\"audio/pcm;rate=16000\"}}}")
            }
            while (isActive && !ended) {
                val n = rec.read(buf, 0, buf.size)
                if (n < 0)throw IllegalStateException("Microphone read failed")
                if (n == 0)continue
                if(!isActive || ended || current!==this@LiveSession)break
                probeAudio(buf,n,android.os.SystemClock.elapsedRealtime()<speakingUntil)
                val level = rms(buf, n)
                if (android.os.SystemClock.elapsedRealtime() > speakingUntil) { postSession(Bus.Event.Level(level)); clock.mic(level, android.os.SystemClock.elapsedRealtime()) }
                val b64 = Base64.encodeToString(buf, 0, n, Base64.NO_WRAP)
                ws?.send("{\"realtimeInput\":{\"audio\":{\"data\":\"$b64\",\"mimeType\":\"audio/pcm;rate=16000\"}}}")
            }
            } catch(_:Exception) {
                if(!ended && current===this@LiveSession){Bus.post(Bus.Event.Status("The microphone stopped. Tap Talk to reconnect."));stop()}
            }
        }
        // Gemini → speaker
        jobs += scope.launch {
            try {
            while (isActive && !ended) {
                val packet = playQ.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                if(packet.generation!=audioGeneration){audioEpoch.completed(packet.generation);continue}
                try {mouthDriver.write(packet.pcm) { isActive && !ended && packet.generation==audioGeneration }}
                finally {audioEpoch.completed(packet.generation)}
            }
            }catch(_:Exception) {
                if(!ended && current===this@LiveSession){Bus.post(Bus.Event.Status("The speaker stopped. Tap Talk to reconnect."));stop()}
            }
        }
        // Drive the face from samples actually reaching playback, not queue arrival.
        jobs += scope.launch {
            var wasActive = false
            while (isActive && !ended) {
                val shape = mouthDriver.sample()
                if (shape.active) {
                    lastActivity=android.os.SystemClock.elapsedRealtime()
                    speakingUntil = lastActivity + 100
                    postSession(Bus.Event.Level(shape.level))
                } else if (wasActive) postSession(Bus.Event.Level(0f))
                wasActive = shape.active
                presentVoice()
                delay(20)
            }
        }
        // hang up after a quiet stretch
        jobs += scope.launch {
            while (isActive && !ended) {
                delay(5_000)
                if (android.os.SystemClock.elapsedRealtime() - lastActivity > idleMs && !audioEpoch.pending() && mouth?.hasPendingAudio()!=true) {
                    Bus.post(Bus.Event.Status("Went quiet, so Ghost stopped listening."))
                    stop()
                }
            }
        }
    }

    @Synchronized
    private fun presentVoice() {
        if(ended || current!==this)return
        val pending=audioEpoch.pending() || mouth?.hasPendingAudio()==true
        turnFlow.next(pending,toolGate.pending())?.let {postSession(Bus.Event.Voice(it))}
    }

    /** A returning screen must not infer "listening" merely because a session exists. */
    val presentationState:String
        @Synchronized get()=if(ended || current!==this)"idle" else turnFlow.state(
            audioEpoch.pending() || mouth?.hasPendingAudio()==true,toolGate.pending())

    private fun postSession(event:Bus.Event)=Bus.postIf(event){!ended && current===this}

    @Synchronized
    private fun probeAudio(pcm:ByteArray,count:Int,speaking:Boolean) {
        if(!ended && current===this)speakerProbe.accept(pcm,count,speaking)
    }

    private fun rms(b: ByteArray, n: Int): Float {
        var sum = 0.0
        var count = 0
        var i = 0
        while (i + 1 < n) {
            val s = ((b[i + 1].toInt() shl 8) or (b[i].toInt() and 0xff)).toShort().toDouble()
            sum += s * s; count++; i += 2
        }
        if (count == 0) return 0f
        return (sqrt(sum / count) / 4000.0).toFloat().coerceIn(0f, 1f)
    }


    @Synchronized
    fun stop() {
        if (ended) return
        ended = true
        setupAttempt.stop()
        val pendingActions=toolGate.pendingIds().map {mediaToken(it)}
        MarqueeVoiceBridge.cancel(pendingActions)
        if(CompanionActions.state.cancel(pendingActions,android.os.SystemClock.elapsedRealtime()))Bus.post(Bus.Event.Action())
        toolGate.stop()
        turnFlow.stop()
        if(speakerProbeDelegate.isInitialized())try {speakerProbe.close()}catch(_:Exception){}
        ready = false
        audioEpoch.clear();playQ.clear()
        val turn=transcript.take();val u=turn.user;val a=turn.assistant
        if (u.isNotEmpty() || a.isNotEmpty()) Thread { log(u, a) }.start()
        jobs.forEach { it.cancel() }
        try { ws?.close(1000, "bye") } catch (_: Exception) { }
        try { recorder?.stop() } catch (_: Exception) { }
        try {recorder?.release()}catch(_:Exception){};recorder = null
        try {aec?.release()}catch(_:Exception){};aec=null
        try {ns?.release()}catch(_:Exception){};ns=null
        val driver=mouth
        if(driver!=null) driver.close() else {
            try { track?.stop() } catch (_:Exception) {}
            try {track?.release()}catch(_:Exception){}
        }
        mouth = null
        track = null
        synchronized(ownerLock) {
            if(current===this) {
                audioRoute?.release();audioRoute=null
                current=null
                Bus.postIf(Bus.Event.Voice("idle")){current==null}
                Bus.postIf(Bus.Event.Level(0f)){current==null}
            }
        }
        MusicHandoff.sessionEnded(ctx)
        onEnded()
    }
}




