package com.adam.ghosttablet

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Away mode: what the phone does when it can't reach Ghost Server (out of the
 * house, server down, Wi-Fi off).
 *
 *  • While at home, every voice session saves a copy of Ghost's instruction
 *    (who Ghost is, the household's memory and rules), plus a Gemini key if
 *    "Away mode" is ticked on the server admin page. The key can also be pasted
 *    into the phone's settings.
 *  • Away, voice and typed chat go straight to Gemini with that key. Ghost
 *    keeps its personality and memory, the phone's own tools and Google Search.
 *    Home Assistant, Marquee and other devices need the server, so they wait.
 *  • Anything Ghost is asked to remember, and the conversation itself, is
 *    queued on the phone and handed to the server when the phone is back home.
 */
object Offline {
    private const val FILE = "ghost_offline"
    // newest-first; the next one is tried if Google retires a name
    private val TEXT_MODELS = listOf("gemini-flash-latest", "gemini-3.8-flash", "gemini-2.5-flash")
    const val REMEMBER_TOOL = "remember"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // ── what's kept from the last session at home ────────────────────────────
    fun saveFromSession(ctx: Context, s: JSONObject) {
        val e = sp(ctx).edit()
            .putString("instruction", s.optString("system_instruction"))
            .putString("assistant", s.optString("assistant_name", "Ghost"))
            .putLong("saved_at", System.currentTimeMillis())
        s.optJSONObject("gemini")?.let { g ->
            if (g.optString("model").isNotEmpty()) e.putString("model", g.optString("model"))
            if (g.optString("voice").isNotEmpty()) e.putString("voice", g.optString("voice"))
        }
        val off = s.optJSONObject("offline")
        if (off != null && off.optString("api_key").isNotEmpty()) {
            e.apply()
            KeyVault.put(sp(ctx), "server_key", off.getString("api_key"))
        } else {
            KeyVault.remove(e, "server_key").apply()     // admin switched away mode off → drop the server's copy
        }
    }

    fun setOwnKey(ctx: Context, key: String) {
        KeyVault.put(sp(ctx), "own_key", key.trim())
    }

    fun ownKey(ctx: Context) = KeyVault.get(sp(ctx), "own_key")

    /** Pasted key wins; otherwise the copy the server handed over. */
    fun key(ctx: Context): String = ownKey(ctx).ifEmpty { KeyVault.get(sp(ctx), "server_key") }
    fun available(ctx: Context) = key(ctx).isNotEmpty()
    fun keySource(ctx: Context) = when {
        ownKey(ctx).isNotEmpty() -> "your own key"
        available(ctx) -> "from Ghost Server"
        else -> "not set up"
    }

    /** Set once Gemini has refused Google Search on this key (free tier) — don't ask for it again. */
    fun searchBlocked(ctx: Context) = sp(ctx).getBoolean("search_blocked_" + key(ctx).takeLast(6), false)
    fun setSearchBlocked(ctx: Context, v: Boolean) {
        sp(ctx).edit().putBoolean("search_blocked_" + key(ctx).takeLast(6), v).apply()
    }

    fun liveModel(ctx: Context) = sp(ctx).getString("model", null) ?: GeminiModel.LIVE
    fun voice(ctx: Context) = sp(ctx).getString("voice", null) ?: "Fenrir"

    fun instruction(ctx: Context): String {
        val saved = sp(ctx).getString("instruction", "") ?: ""
        val base = saved.ifEmpty {
            "You are Ghost, a warm, quick-witted personal assistant for the household. Speak naturally and briefly."
        }
        val now = SimpleDateFormat("EEEE d MMMM yyyy, h:mm a", Locale.getDefault()).format(Date())
        val age = sp(ctx).getLong("saved_at", 0L)
        val ageNote = if (age > 0) {
            val hours = (System.currentTimeMillis() - age) / 3_600_000
            if (hours < 1) "less than an hour ago" else "$hours hours ago"
        } else "never"
        return base + "\n\n[AWAY MODE — IMPORTANT]\n" +
                "Right now it is $now on the user's phone. The phone can't reach the home server, so you're " +
                "running from the phone alone. What you know about the household was last updated $ageNote.\n" +
                "Available: this phone's own tools, ${if (searchBlocked(ctx)) "" else "Google Search, "}and '$REMEMBER_TOOL' (saved on the phone and " +
                "synced to every Ghost device when the phone is back home).\n" +
                "Not available until the phone is home again: Home Assistant / smart home, Marquee, the PC and other " +
                "devices, announcements, documents, background tasks and deep thinking. If asked, say so briefly " +
                "and offer to do it when they're back.\n" +
                "Ignore any instruction above that tells you to call a tool you don't have now."
    }

    // ── the phone's own memory queue (synced when home) ──────────────────────
    private fun queueFile(ctx: Context) = File(ctx.filesDir, "offline_queue.json")

    @Synchronized
    private fun queue(ctx: Context): JSONArray = try {
        JSONArray(queueFile(ctx).readText())
    } catch (_: Exception) { JSONArray() }

    @Synchronized
    private fun push(ctx: Context, item: JSONObject) {
        val q = queue(ctx)
        q.put(item.put("at", System.currentTimeMillis()))
        while (q.length() > 500) q.remove(0)
        queueFile(ctx).writeText(q.toString())
    }

    fun remember(ctx: Context, fact: String, section: String?): String {
        if (fact.isBlank()) return "Nothing to remember."
        push(ctx, JSONObject().put("kind", "remember").put("fact", fact).put("section", section ?: ""))
        return "Saved on the phone. It'll sync to the other Ghost devices when you're back home."
    }

    fun logTurns(ctx: Context, user: String, assistant: String) {
        if (user.isBlank() && assistant.isBlank()) return
        push(ctx, JSONObject().put("kind", "turns").put("user", user).put("assistant", assistant))
    }

    fun pending(ctx: Context): Int = queue(ctx).length()

    /** Called when the link to the server comes back. Returns how many items were handed over. */
    @Synchronized
    fun sync(ctx: Context, api: ServerApi): Int {
        val q = queue(ctx)
        if (q.length() == 0) return 0
        var done = 0
        for (i in 0 until q.length()) {
            val it = q.getJSONObject(i)
            try {
                when (it.optString("kind")) {
                    "remember" -> {
                        val args = JSONObject().put("fact", it.optString("fact"))
                        if (it.optString("section").isNotEmpty()) args.put("section", it.optString("section"))
                        val r = api.callTool("remember", args)
                        if (r.startsWith("Couldn't reach")) break
                    }
                    "turns" -> api.logTurns("(away) " + it.optString("user"), it.optString("assistant"))
                }
                done++
            } catch (_: Exception) { break }
        }
        val rest = JSONArray()
        for (i in done until q.length()) rest.put(q.get(i))
        queueFile(ctx).writeText(rest.toString())
        return done
    }

    // ── tools Ghost has while away ───────────────────────────────────────────
    fun rememberDeclaration(): JSONObject = JSONObject()
        .put("name", REMEMBER_TOOL)
        .put("description", "Save a durable fact about the user or household (a preference, a person, a date, " +
                "a plan). Kept on the phone and shared with every Ghost device when the phone is back home.")
        .put("parameters", JSONObject().put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("fact", JSONObject().put("type", "STRING").put("description", "The fact, in one sentence"))
                .put("section", JSONObject().put("type", "STRING").put("description", "Optional: People, Preferences, Home, Plans…")))
            .put("required", JSONArray().put("fact")))

    // ── typed chat while away (Gemini text, with the phone's tools) ──────────
    private val JSON = "application/json".toMediaType()

    fun chat(ctx: Context, caps: Capabilities, history: MutableList<JSONObject>, text: String): String {
        val key = key(ctx)
        if (key.isEmpty()) return "I can't reach Ghost Server, and away mode isn't set up. " +
                "Turn on Away mode on the server admin page (while you're home), or paste a Gemini key in ⚙."
        history.add(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", text))))
        while (history.size > 30) history.removeAt(0)

        val decls = JSONArray()
        val own = caps.declarations()
        for (i in 0 until own.length()) decls.put(own.get(i))
        decls.put(rememberDeclaration())

        var withSearch = !searchBlocked(ctx)
        var m = 0
        repeat(8) {
            val tools = JSONArray().put(JSONObject().put("functionDeclarations", decls))
            if (withSearch) tools.put(JSONObject().put("googleSearch", JSONObject()))
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text",
                    instruction(ctx) + "\n\nThe user is typing, not talking. Reply in short plain text."))))
                .put("contents", JSONArray(history))
                .put("tools", tools)
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/${TEXT_MODELS[m]}:generateContent")
                .header("x-goog-api-key", key)
                .post(body.toString().toRequestBody(JSON)).build()
            val (code, raw) = try {
                ServerApi.SLOW.newCall(req).execute().use { it.code to (it.body?.string() ?: "") }
            } catch (e: Exception) {
                history.removeAt(history.size - 1)
                return "No internet connection right now (${e.javaClass.simpleName})."
            }
            if (code == 404 && m < TEXT_MODELS.size - 1) { m++; return@repeat }   // model name retired
            if ((code == 400 || code == 429) && withSearch) {      // can't mix search + tools, or no search quota (free key)
                withSearch = false
                if (code == 429) setSearchBlocked(ctx, true)
                return@repeat
            }
            if (code !in 200..299) {
                history.removeAt(history.size - 1)
                val msg = try { JSONObject(raw).getJSONObject("error").optString("message") } catch (_: Exception) { raw.take(160) }
                return "Gemini error $code: $msg"
            }
            val cand = JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
                ?: return "Gemini didn't answer that one."
            val parts = cand.optJSONArray("parts") ?: JSONArray()
            history.add(JSONObject().put("role", "model").put("parts", parts))
            val calls = (0 until parts.length()).mapNotNull { parts.getJSONObject(it).optJSONObject("functionCall") }
            if (calls.isEmpty()) {
                return (0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") }.trim()
                    .ifEmpty { "Done." }
            }
            val replies = JSONArray()
            for (fc in calls) {
                val name = fc.optString("name")
                val args = fc.optJSONObject("args") ?: JSONObject()
                val result = if (name == REMEMBER_TOOL) remember(ctx, args.optString("fact"), args.optString("section"))
                             else caps.run(name, args)
                Bus.post(Bus.Event.Log("⚙ $name → ${result.take(140)}"))
                replies.put(JSONObject().put("functionResponse", JSONObject().put("name", name)
                    .put("response", JSONObject().put("result", result))))
            }
            history.add(JSONObject().put("role", "user").put("parts", replies))
        }
        return "That took too many steps — try asking a simpler way."
    }
}
