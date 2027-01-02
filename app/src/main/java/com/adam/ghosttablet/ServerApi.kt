package com.adam.ghosttablet

import android.content.Context
import android.os.Build
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Saved pairing: which server, and this phone's device key. */
object Prefs {
    private const val FILE = "ghost_agent"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun server(ctx: Context): String {
        Tls.load(ctx)                  // the pinned HTTPS certificate, before any request goes out
        return sp(ctx).getString("server", null) ?: BuildConfig.DEFAULT_SERVER
    }
    fun setServer(ctx: Context, url: String) { sp(ctx).edit().putString("server", url).apply() }

    // the device key is sealed with the Android Keystore (KeyVault); kept in memory once opened
    @Volatile private var cachedKey: String? = null
    fun key(ctx: Context): String = cachedKey ?: KeyVault.get(sp(ctx), "device_key").also { cachedKey = it }
    fun saveKey(ctx: Context, key: String) {
        KeyVault.put(sp(ctx), "device_key", key)
        cachedKey = key
        sp(ctx).edit().putLong("key_renewed_at", System.currentTimeMillis()).apply()
    }
    /** Last time we asked the server whether the key is due for renewal (once a day is plenty). */
    fun keyCheckedAt(ctx: Context): Long = sp(ctx).getLong("key_checked_at", 0L)
    fun setKeyCheckedAt(ctx: Context, t: Long) { sp(ctx).edit().putLong("key_checked_at", t).apply() }
    fun deviceId(ctx: Context): String = sp(ctx).getString("device_id", "") ?: ""
    fun isPaired(ctx: Context): Boolean = key(ctx).isNotEmpty()

    fun savePairing(ctx: Context, server: String, key: String, id: String) {
        sp(ctx).edit().putString("server", server).putString("device_id", id).putLong("key_checked_at", 0L).apply()
        saveKey(ctx, key)
    }

    /** "Hey Ghost" hands-free listening. On by default. */
    fun wakeWord(ctx: Context): Boolean = sp(ctx).getBoolean("wake_word", true)
    fun setWakeWord(ctx: Context, on: Boolean) { sp(ctx).edit().putBoolean("wake_word", on).apply() }

    /** Say "Jane is calling" when a call comes in. */
    fun announceCalls(ctx: Context): Boolean = sp(ctx).getBoolean("announce_calls", false)

    /** Read new messages aloud — only while headphones or the car are connected. */
    fun announceMessages(ctx: Context): Boolean = sp(ctx).getBoolean("announce_messages", false)

    /** Morning briefing when the first alarm of the morning is dismissed. */
    fun morningBriefing(ctx: Context): Boolean = sp(ctx).getBoolean("morning_briefing", false)
    fun lastBriefingDay(ctx: Context): String = sp(ctx).getString("briefing_day", "") ?: ""
    fun setLastBriefingDay(ctx: Context, d: String) { sp(ctx).edit().putString("briefing_day", d).apply() }

    /** Also wake on the single word "Ghost" (quicker, more false wakes). */
    fun wakeSensitivity(ctx:Context)=WakeSensitivity.normalise(sp(ctx).getString("wake_sensitivity","high"))
    fun setWakeSensitivity(ctx:Context,value:String){sp(ctx).edit().putString("wake_sensitivity",WakeSensitivity.normalise(value)).apply()}
    fun bareGhost(ctx: Context): Boolean = sp(ctx).getBoolean("bare_ghost", true)
    fun setBareGhost(ctx: Context, on: Boolean) { sp(ctx).edit().putBoolean("bare_ghost", on).apply() }

    fun forget(ctx: Context) {
        KeyVault.remove(sp(ctx).edit(), "device_key").remove("device_id").commit()
        LocalAlarms.clear(ctx)
        cachedKey = null
    }
}

class GhostServerException(message: String, val unauthorized: Boolean = false) : Exception(message)

/** The Ghost Server HTTP API (see PROTOCOL.md in the server repo). Blocking calls — use off the main thread. */
class ServerApi(private val ctx: Context) {
    private val json = "application/json; charset=utf-8".toMediaType()

    val base: String get() = Prefs.server(ctx).trimEnd('/')

    private fun auth(b: Request.Builder): Request.Builder =
        b.header("Authorization", "Bearer " + Prefs.key(ctx))

    private fun exec(req: Request, client: OkHttpClient = HTTP): JSONObject {
        client.newCall(req).execute().use { return answer(it) }
    }

    private fun answer(r: okhttp3.Response): JSONObject {
        val text = r.body?.string().orEmpty()
        if (r.code == 403 && text.contains("approval")) throw GhostServerException(
            "Waiting for approval — approve this tablet on the Ghost Server admin page (Security).")
        if (r.code == 401) throw GhostServerException("Ghost Server doesn't recognise this phone — pair it again.", true)
        if (!r.isSuccessful) {
            val detail = try { JSONObject(text).optString("detail", text) } catch (e: Exception) { text }
            throw GhostServerException("Ghost Server error ${r.code}: ${detail.take(200)}")
        }
        return if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    fun pair(server: String, code: String): JSONObject = pair(server, code, "")

    /** Ghost Hub: everything for the always-on screen (weather, calendar, home tiles, headlines). */
    fun dashboard(): JSONObject = exec(auth(Request.Builder().url("$base/api/v1/dashboard?partial=true")).get().build())
    fun marqueeLaunch():JSONObject = exec(auth(Request.Builder().url("$base/api/v1/marquee/launch")).get().build())

    /** Everything that can be a favourite, and what the chosen ones are doing now. */
    fun weatherPage(): JSONObject = get("/api/v1/weather")
    fun news(section: String): JSONObject = get("/api/v1/news?section=" + java.net.URLEncoder.encode(section, "UTF-8"))
    fun houseHealth(fresh: Boolean): JSONObject = get("/api/v1/house-health" + if (fresh) "?fresh=1" else "")
    fun homeEntities(): JSONObject = get("/api/v1/home/entities")
    fun homeTiles(ids: List<String>): JSONObject =
        get("/api/v1/home/tiles?ids=" + java.net.URLEncoder.encode(ids.joinToString(","), "UTF-8"))

    /** A tap on a home tile. Returns {ok, tile} or {ok:false, error}. */
    fun homeSwitch(entityId: String, action: String = "toggle"): JSONObject {
        val body = JSONObject().put("entity_id", entityId).put("action", action).toString().toRequestBody(json)
        return exec(auth(Request.Builder().url("$base/api/v1/home/switch")).post(body).build())
    }

    fun pair(server: String, code: String, deviceName: String): JSONObject {
        var url = server.trim().trimEnd('/')
        if (!url.startsWith("http")) url = "http://$url"
        url = Tls.upgrade(ctx, url)          // pair over HTTPS when the server has it: the key never crosses Wi-Fi in clear
        val body = JSONObject()
            .put("code", code.trim())
            .put("name", deviceName.trim().ifEmpty { "Kitchen tablet" })
            .put("kind", "tablet")
            .put("info", JSONObject().put("platform", "Android ${Build.VERSION.RELEASE}")
                .put("model", "${Build.MANUFACTURER} ${Build.MODEL}").put("app", "Ghost Hub"))
        val req = Request.Builder().url("$url/api/v1/pair").post(body.toString().toRequestBody(json)).build()
        val d = try { exec(req) } catch (e: GhostServerException) {
            throw GhostServerException(e.message?.replace("Ghost Server error 400: ", "") ?: "Pairing failed")
        } catch (e: Exception) {
            throw GhostServerException("Couldn't reach Ghost Server at $url — are you on the home Wi-Fi?")
        }
        Prefs.savePairing(ctx, url, d.getString("device_key"), d.getString("device_id"))
        return d
    }

    // ── device key renewal ──────────────────────────────────────────────────
    /** {"rotate_days": 30, "age_days": 12.5} */
    fun keyInfo(): JSONObject = exec(auth(Request.Builder().url("$base/api/v1/key")).get().build(), QUICK)

    /** Swap this device's key for a fresh one; the new key is saved (sealed) before it's returned.
     *  The server keeps the old key working for a day, so a lost reply can't lock us out. */
    fun rotateKey(): String {
        val d = exec(auth(Request.Builder().url("$base/api/v1/key/rotate")).post("{}".toRequestBody(json)).build())
        val key = d.getString("device_key")
        Prefs.saveKey(ctx, key)
        return key
    }

    /** Called when the live link connects: renew the key if the server says it's old. Quiet on errors. */
    fun renewKeyIfDue(): Boolean {
        val now = System.currentTimeMillis()
        if (now - Prefs.keyCheckedAt(ctx) < 20 * 3600_000L) return false
        return try {
            val k = keyInfo()
            Prefs.setKeyCheckedAt(ctx, now)
            if (k.optDouble("age_days", 0.0) >= k.optInt("rotate_days", 30).coerceAtLeast(1)) { rotateKey(); true } else false
        } catch (e: Exception) { false }
    }

    /** Instruction, server tools and Gemini credentials for ONE voice session. */
    fun session(quick: Boolean = false): JSONObject =
        exec(auth(Request.Builder().url("$base/api/v1/session")).get().build(), if (quick) QUICK else HTTP)

    fun callTool(name: String, args: JSONObject, requestId: String = "", feedback: (JSONObject?) -> Unit = {}): String = try {
        val body = JSONObject().put("name", name).put("args", args).put("request_id", requestId).toString().toRequestBody(json)
        // A tool POST may already have changed a device when its response is lost.
        val once=SLOW.newBuilder().retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()
        val response=exec(auth(Request.Builder().url("$base/api/v1/tools/call")).post(body).build(), once)
        feedback(response.optJSONObject("feedback"))
        response.optString("result", "The server returned no result. The outcome is unconfirmed.")
    } catch (e: Exception) {
        "Ghost Server didn't confirm the outcome for $name. The request may have run; don't retry automatically. Check the device or its status first."
    }

    fun chat(text: String): JSONObject {
        val body = JSONObject().put("text", text).toString().toRequestBody(json)
        return exec(auth(Request.Builder().url("$base/api/v1/chat")).post(body).build(), SLOW)
    }

    /** A spoken command for the AI PC to hear and do when Gemini can't be reached: 16 kHz mono PCM in. */
    /** [part] gets {heard}, then each piece of the spoken answer as soon as it's ready; what it all came to is returned. */
    fun localCommand(pcm: ByteArray, part: (JSONObject) -> Unit): JSONObject {
        // it may already have switched something when a reply is lost, so it is never sent twice
        val once = HTTP.newBuilder().retryOnConnectionFailure(false)
            .connectionPool(okhttp3.ConnectionPool(0, 1, TimeUnit.SECONDS)).build()      // and never down an old line that may be closing
        val req = auth(Request.Builder().url("$base/api/v1/local/command?stream=1"))
            .post(pcm.toRequestBody("application/octet-stream".toMediaType())).build()
        once.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return answer(r)
            return LocalVoice.parts(generateSequence { r.body?.source()?.readUtf8Line() }, part)
        }
    }

    /** How long someone waited for Ghost. Times only. */
    fun voiceTiming(times: JSONObject) { try { post("/api/v1/voice-timing", times, QUICK) } catch (_: Exception) { } }

    fun logTurns(user: String, assistant: String) {
        val turns = JSONArray()
        if (user.isNotBlank()) turns.put(JSONObject().put("role", "user").put("text", user))
        if (assistant.isNotBlank()) turns.put(JSONObject().put("role", "assistant").put("text", assistant))
        if (turns.length() == 0) return
        try {
            exec(auth(Request.Builder().url("$base/api/v1/turns"))
                .post(JSONObject().put("turns", turns).toString().toRequestBody(json)).build())
        } catch (_: Exception) { }
    }

    fun event(type: String, data: JSONObject) {
        try {
            exec(auth(Request.Builder().url("$base/api/v1/events"))
                .post(JSONObject().put("type", type).put("data", data).toString().toRequestBody(json)).build())
        } catch (_: Exception) { }
    }

    /** Share a file (photo…) through the server. Returns {id, name, path:"/files/<id>", bytes}. */
    fun uploadFile(name: String, bytes: ByteArray): JSONObject {
        val type = if (name.lowercase().endsWith(".png")) "image/png" else "application/octet-stream"
        val url = "$base/api/v1/files?name=" + java.net.URLEncoder.encode(name, "UTF-8")
        return exec(auth(Request.Builder().url(url)).post(bytes.toRequestBody(type.toMediaType())).build(), SLOW)
    }

    /** Which cameras exist and what Ghost is watching: {cameras:[{name,...}], watching:[...], alerts:[...]}. */
    /** Do Not Disturb state for this device. */
    fun quiet(): JSONObject = exec(auth(Request.Builder().url("$base/api/v1/quiet")).get().build())

    /** Change Do Not Disturb: {"scope":"house","on":true} and/or settings — returns the new state. */
    /** Household modes: Security Guard. */
    fun modes(): JSONObject = exec(auth(Request.Builder().url("$base/api/v1/modes")).get().build())
    fun setModes(body: JSONObject): JSONObject =
        exec(auth(Request.Builder().url("$base/api/v1/modes")).post(body.toString().toRequestBody(json)).build())

    fun setQuiet(body: JSONObject): JSONObject =
        exec(auth(Request.Builder().url("$base/api/v1/quiet")).post(body.toString().toRequestBody(json)).build())

    fun cameraStatus(): JSONObject = try {
        exec(auth(Request.Builder().url("$base/api/v1/cameras/status")).get().build())
    } catch (e: Exception) {
        // older server without /cameras/status: the plain camera list still works
        if (e.message?.contains("404") != true) throw e
        val list = exec(auth(Request.Builder().url("$base/api/v1/cameras")).get().build())
        JSONObject().put("cameras", list.optJSONArray("cameras") ?: org.json.JSONArray())
            .put("watching", org.json.JSONArray()).put("alerts", org.json.JSONArray())
    }

    /** A short-lived live view link for a camera name, or "all". Returns {path, title, count}. */
    fun cameraView(camera: String = "all"): JSONObject {
        val body = JSONObject().put("camera", camera).toString().toRequestBody(json)
        return exec(auth(Request.Builder().url("$base/api/v1/cameras/view")).post(body).build(), SLOW)
    }

    /** The front door: {camera, talk, hear, replies, items}. */
    fun door(): JSONObject = get("/api/v1/door")
    /** Says a short recording (WAV) through the doorbell. */
    fun doorTalk(wav: ByteArray): JSONObject =
        exec(auth(Request.Builder().url("$base/api/v1/door/talk")).post(wav.toRequestBody("audio/wav".toMediaType())).build(), SLOW)
    /** Ghost says [text] at the door, or plays one of the doorbell's own quick replies. */
    fun doorSay(text: String = "", reply: String = ""): JSONObject =
        post("/api/v1/door/say", JSONObject().apply { if (reply.isBlank()) put("text", text) else put("reply", reply) }, SLOW)
    /** One camera's picture now, from a link that shows them all. */
    fun cameraPicture(path: String, index: Int): ByteArray =
        HTTP.newCall(Request.Builder().url(cameraLink(path) + "/snap/$index").get().build())
            .execute().use { r -> if (!r.isSuccessful) throw GhostServerException("Ghost Server error ${r.code}"); r.body!!.bytes() }
    /** "recordings/0" starts a clip and "recording/<id>/stop" ends it. */
    fun cameraRecord(path: String, what: String): JSONObject =
        exec(Request.Builder().url(cameraLink(path) + "/" + what).header("X-Ghost-Camera", "1").post(ByteArray(0).toRequestBody(null)).build(), SLOW)
    private fun cameraLink(path: String) = HubCameraLink.resolve(base, path) ?: throw GhostServerException("That camera link isn't right")

    /** Family members' locations from Home Assistant (where, moving, distance and drive time home). */
    /** A link to brush along with Ghost. */
    fun brushing(): JSONObject = post("/api/v1/brushing", JSONObject())
    /** A live map link with everyone on it. */
    fun familyMap(): JSONObject = post("/api/v1/people/map", JSONObject())
    /** VicEmergency warnings and fires near home, most serious first. */
    fun fires(): JSONObject = exec(auth(Request.Builder().url("$base/api/v1/fires")).get().build(), SLOW)

    // ── household: timers, lists, notes ─────────────────────────────────────
    private fun post(path: String, body: JSONObject, client: OkHttpClient = HTTP): JSONObject =
        exec(auth(Request.Builder().url("$base$path")).post(body.toString().toRequestBody(json)).build(), client)
    // ── music: Spotify through Ghost Server (see MusicPlayer) ───────────────
    fun music(): JSONObject = exec(auth(Request.Builder().url("$base/api/v1/music")).get().build(), QUICK)
    fun musicDevices(): JSONObject = get("/api/v1/music/devices")
    fun musicSearch(q: String): JSONObject = get("/api/v1/music/search?q=" + java.net.URLEncoder.encode(q, "UTF-8"))
    fun musicPlaylists(): JSONObject = get("/api/v1/music/playlists")
    fun musicControl(body: JSONObject): JSONObject = post("/api/v1/music", body)

    private fun get(path: String): JSONObject = exec(auth(Request.Builder().url("$base$path")).get().build())

    fun timers(): JSONObject = get("/api/v1/timers")
    /** The Security page: {alarm, checks, low_batteries, problems}. */
    fun security(): JSONObject = get("/api/v1/security")
    /** "Seen today": {path: a one-hour /cam/today-… link, summary}. */
    fun today(): JSONObject = get("/api/v1/today")
    /** Turn the house alarm on: mode "away" or "home". The tablet can't turn it off. */
    fun armAlarm(mode: String): JSONObject = post("/api/v1/alarm/arm", JSONObject().put("mode", mode))
    fun setTimer(seconds: Int, label: String = ""): JSONObject =
        post("/api/v1/timers", JSONObject().put("seconds", seconds).put("label", label))
    /** action: stop | cancel | add (seconds). */
    fun timerAction(id: String, action: String, seconds: Int = 60): JSONObject =
        post("/api/v1/timers/$id", JSONObject().put("action", action).put("seconds", seconds))

    fun lists(): JSONObject = get("/api/v1/lists")
    fun addToList(list: String, text: String): JSONObject =
        post("/api/v1/lists", JSONObject().put("list", list).put("text", text).put("items", org.json.JSONArray(text.lines().filter { it.isNotBlank() })))
    fun listItem(id: Int, done: Boolean, delete: Boolean = false): JSONObject =
        post("/api/v1/lists/item/$id", JSONObject().put("done", done).put("delete", delete))

    fun notes(who: String = ""): JSONObject =
        get("/api/v1/notes?who=" + java.net.URLEncoder.encode(who, "UTF-8"))
    fun addNote(text: String, to: String, from: String, ink: ByteArray? = null, color: String = ""): JSONObject =
        post("/api/v1/notes", JSONObject().put("text", text).put("to", to).put("from", from).put("color", color).apply {
            if (ink != null) put("ink", android.util.Base64.encodeToString(ink, android.util.Base64.NO_WRAP))
        }, SLOW)
    /** A handwritten note's drawing (PNG bytes). */
    fun noteInk(name: String): ByteArray =
        HTTP.newCall(auth(Request.Builder().url("$base/api/v1/notes/ink/" + java.net.URLEncoder.encode(name, "UTF-8"))).get().build())
            .execute().use { r -> if (!r.isSuccessful) throw GhostServerException("Ghost Server error ${r.code}"); r.body!!.bytes() }
    /** An announcement as audio (WAV) in Ghost's own voice, for when no conversation is open. */
    fun speech(text: String): ByteArray =
        HTTP.newCall(auth(Request.Builder().url("$base/api/v1/speech?text=" + java.net.URLEncoder.encode(text, "UTF-8"))).get().build())
            .execute().use { r -> if (!r.isSuccessful) throw GhostServerException("Ghost Server error ${r.code}"); r.body!!.bytes() }
    /** Read handwriting; mode "list" also returns one item per line. */
    fun handwriting(png: ByteArray, mode: String): JSONObject = post("/api/v1/handwriting", JSONObject()
        .put("png", android.util.Base64.encodeToString(png, android.util.Base64.NO_WRAP)).put("mode", mode), SLOW)
    fun pantry(): JSONObject = get("/api/v1/pantry")
    /** The family calendar: days from [start] (YYYY-MM-DD), each with coloured events per person. */
    fun calendar(start: String, days: Int): JSONObject = exec(auth(Request.Builder()
        .url("$base/api/v1/calendar?start=$start&days=$days")).get().build(), SLOW)
    fun addPantryItem(name: String, category: String): JSONObject =
        post("/api/v1/pantry", JSONObject().put("name", name).put("category", category))
    fun noteDone(id: Int): JSONObject = post("/api/v1/notes/$id", JSONObject())

    // ── Visual ID ───────────────────────────────────────────────────────────
    /** {people:[{name,score,box}], guests, faces, greet?, for?, notes?, agenda?} */
    /** In words: who Visual ID says is in front of this tablet. */
    fun faceNow(): String = get("/api/v1/faces/now").optString("text")
    fun identify(jpeg: ByteArray): JSONObject = post("/api/v1/faces/identify",
        JSONObject().put("image", android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP)), QUICK)
    fun enroll(name: String, jpeg: ByteArray, adminPassword: String, code: String = "", ticket: String = ""): JSONObject =
        post("/api/v1/faces/enroll", JSONObject().put("name", name).put("admin_password", adminPassword)
            .put("admin_code", code).put("ticket", ticket)
            .put("image", android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP)), SLOW)

    // ── meal planner ────────────────────────────────────────────────────────
    fun meals(): JSONObject = get("/api/v1/meals")

    // ── photo frame ─────────────────────────────────────────────────────────
    fun photos(): JSONObject = get("/api/v1/photos")
    /** The key goes in the header, never in the address. */
    fun photo(n: Int, width: Int): Request = Request.Builder().url("$base/photos/$n?w=$width").header("Authorization", "Bearer " + Prefs.key(ctx)).build()

    // ── child safety ─────────────────────────────────────────────────────────
    fun child(request:String=""):JSONObject = get("/api/v1/childsafe"+if(request.isBlank())"" else "?request_id="+java.net.URLEncoder.encode(request,"UTF-8"))
    fun childCheckStart():JSONObject = post("/api/v1/childsafe/check/start",JSONObject())
    fun childCheck(ticket:String,pictures:List<ByteArray>,pcm:ByteArray):JSONObject {
        fun b64(b:ByteArray)=android.util.Base64.encodeToString(b,android.util.Base64.NO_WRAP)
        return post("/api/v1/childsafe/check",JSONObject().put("ticket",ticket).put("pcm",b64(pcm))
            .put("images",JSONArray().also {a->pictures.forEach {a.put(b64(it))}}),SLOW)
    }
    fun childAsk(what:String):JSONObject = post("/api/v1/childsafe/ask",JSONObject().put("what",what))
    fun childEnd():JSONObject = post("/api/v1/childsafe/end",JSONObject())

    fun startVoiceEnrol(name:String,password:String,code:String,ticket:String):JSONObject =
        post("/api/v1/voices/enroll/start",JSONObject().put("name",name).put("admin_password",password)
            .put("admin_code",code).put("ticket",ticket))
    fun sendVoiceSample(ticket:String,index:Int,pcm:ByteArray):JSONObject =
        post("/api/v1/voices/enroll/sample",JSONObject().put("ticket",ticket).put("index",index)
            .put("sample_rate",16000).put("pcm",android.util.Base64.encodeToString(pcm,android.util.Base64.NO_WRAP)))
    fun identifyVoice(pcm:ByteArray):JSONObject =
        post("/api/v1/voices/identify",JSONObject().put("sample_rate",16000)
            .put("pcm",android.util.Base64.encodeToString(pcm,android.util.Base64.NO_WRAP)),QUICK)

    /**
     * A /files/<id> link another app (the browser, a viewer) can open. It never carries this device's
     * key: it's signed for that one file and works for 15 minutes, so a link left in browser history
     * or synced to the cloud is no use to anyone later.
     */
    fun fileUrl(path: String): String {
        if (!path.startsWith("/files/")) return path
        val fid = path.removePrefix("/files/").substringBefore('?')
        val expires = System.currentTimeMillis() / 1000 + 900
        val keyHash = java.security.MessageDigest.getInstance("SHA-256").digest(Prefs.key(ctx).toByteArray())
            .joinToString("") { "%02x".format(it) }
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
            .apply { init(javax.crypto.spec.SecretKeySpec(keyHash.toByteArray(), "HmacSHA256")) }
        val sig = mac.doFinal("$fid|$expires".toByteArray()).joinToString("") { "%02x".format(it) }
        return "$base/files/$fid?d=${Prefs.deviceId(ctx)}&e=$expires&s=$sig"
    }

    companion object {
        private fun build(): OkHttpClient = Tls.apply(OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)).build()

        // rebuilt when the pinned HTTPS certificate is loaded or changes (Tls.kt)
        @Volatile var HTTP: OkHttpClient = build()
            private set
        // when the link is already down: decide fast so away mode kicks in without a long wait
        @Volatile var QUICK: OkHttpClient = HTTP.newBuilder().connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS).build()
            private set
        // Bound only the link handshake; long chat/tool requests retain their existing timeouts.
        @Volatile var LINK: OkHttpClient = HTTP.newBuilder().connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS).build()
            private set
        // think_deeply / create_document / chat can take a minute or two on the server
        @Volatile var SLOW: OkHttpClient = HTTP.newBuilder().readTimeout(210, TimeUnit.SECONDS).build()
            private set

        fun rebuildClients() {
            val h = build()
            HTTP = h
            QUICK = h.newBuilder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
            LINK = h.newBuilder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
            SLOW = h.newBuilder().readTimeout(210, TimeUnit.SECONDS).build()
        }
    }
}


