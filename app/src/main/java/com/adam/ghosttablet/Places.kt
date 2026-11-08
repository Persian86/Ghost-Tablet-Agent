package com.adam.ghosttablet

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import com.adam.ghosttablet.Decls.Companion.b
import com.adam.ghosttablet.Decls.Companion.s
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Section 3 — location and home.
 *   where_am_i            address, distance from home, rough drive time
 *   share_location        "tell Hayley where I am" (reply in her chat, or SMS) — confirmed first
 *   set_home_here         this spot is home (also learned automatically while on the home Wi-Fi)
 *   remind_at_place       "remind me to get milk when I get to Coles"
 *   place_reminders       list / cancel them
 * And, in the background: leaving home, ~2 km from home, and arriving home are
 * reported to Ghost Server, which runs the household's automations
 * (admin page → Phone presence) through Home Assistant.
 *
 * Uses Android's own location service (no Google Play Services needed).
 */
class Places(private val ctx: Context) : PhoneSkill {

    override fun declare(d: Decls) {
        d.add("where_am_i", "Where this phone is right now: street address, how far from home, and a rough drive time home.")
        d.add("share_location", "Send the user's current location (address + map link, and rough time to home) to someone, " +
                "in their chat if there's a recent one, otherwise by SMS. Confirm with the user first.",
            "to" to s("Who to send it to"), "note" to s("Optional extra words, e.g. 'see you soon'"),
            "confirmed" to b("true only after the user said yes"), required = listOf("to", "confirmed"))
        d.add("set_home_here", "Save where this phone is now as home (used for 'leaving / arriving home' and distances).")
        d.add("remind_at_place", "Remind the user of something when they arrive at a place.",
            "place" to s("A place or address, e.g. 'Coles Brunswick', 'work', 'Mum's place'"),
            "text" to s("What to remind them"), required = listOf("place", "text"))
        d.add("place_reminders", "List the place reminders, or cancel one.",
            "cancel" to s("Optional: words from the reminder to cancel, or 'all'"))
    }

    override fun run(name: String, args: JSONObject): String? = when (name) {
        "where_am_i" -> whereAmI()
        "share_location" -> share(args)
        "set_home_here" -> setHomeHere()
        "remind_at_place" -> remindAt(args.optString("place"), args.optString("text"))
        "place_reminders" -> reminders(args.optString("cancel"))
        else -> null
    }

    // ── location ─────────────────────────────────────────────────────────────
    private fun hasFine() = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    private val noPermission = "Ghost doesn't have location access (Ghost ⚙ → Location & home)."

    /** A fresh fix if one comes within ~10 s, else the newest cached one. */
    @SuppressLint("MissingPermission")
    fun here(): Location? {
        if (!hasFine()) return null
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = lm.getProviders(true)
        if (Build.VERSION.SDK_INT >= 30) {
            val provider = when {
                LocationManager.FUSED_PROVIDER in providers -> LocationManager.FUSED_PROVIDER
                LocationManager.GPS_PROVIDER in providers -> LocationManager.GPS_PROVIDER
                LocationManager.NETWORK_PROVIDER in providers -> LocationManager.NETWORK_PROVIDER
                else -> null
            }
            if (provider != null) {
                var got: Location? = null
                val latch = CountDownLatch(1)
                lm.getCurrentLocation(provider, CancellationSignal(), ctx.mainExecutor) { got = it; latch.countDown() }
                latch.await(10, TimeUnit.SECONDS)
                got?.let { return it }
            }
        }
        return providers.mapNotNull { try { lm.getLastKnownLocation(it) } catch (_: Exception) { null } }
            .maxByOrNull { it.time }
    }

    private fun address(lat: Double, lng: Double): String = try {
        @Suppress("DEPRECATION")
        val a = Geocoder(ctx, Locale.getDefault()).getFromLocation(lat, lng, 1)?.firstOrNull()
        if (a == null) "%.5f, %.5f".format(lat, lng)
        else listOfNotNull(
            listOfNotNull(a.subThoroughfare, a.thoroughfare).joinToString(" ").ifBlank { null },
            a.locality ?: a.subLocality).joinToString(", ").ifBlank { a.getAddressLine(0) ?: "%.5f, %.5f".format(lat, lng) }
    } catch (_: Exception) { "%.5f, %.5f".format(lat, lng) }

    private fun mapLink(l: Location) = "https://maps.google.com/?q=%.6f,%.6f".format(Locale.US, l.latitude, l.longitude)

    /** "6.4 km from home, roughly 12 min drive" — straight line × 1.3 for roads, ~40 km/h around town. */
    private fun fromHome(l: Location): String? {
        val h = home(ctx) ?: return null
        val km = FloatArray(1).also { Location.distanceBetween(l.latitude, l.longitude, h.first, h.second, it) }[0] / 1000f
        if (km < 0.15f) return "at home"
        val mins = (km * 1.3f / 40f * 60f).roundToInt().coerceAtLeast(2)
        return "%.1f km from home, roughly %d min drive".format(km, mins)
    }

    private fun whereAmI(): String {
        if (!hasFine()) return noPermission
        val l = here() ?: return "Couldn't get a location fix — is location turned on?"
        val parts = mutableListOf(address(l.latitude, l.longitude))
        fromHome(l)?.let { parts += it }
        if (l.hasAccuracy() && l.accuracy > 200) parts += "(rough — accurate to about ${l.accuracy.roundToInt()} m)"
        return parts.joinToString("; ") + "\nMap: ${mapLink(l)}"
    }

    private fun share(args: JSONObject): String {
        if (!hasFine()) return noPermission
        val l = here() ?: return "Couldn't get a location fix — is location turned on?"
        val eta = fromHome(l)?.takeIf { it != "at home" }
        val text = listOfNotNull(
            "I'm at ${address(l.latitude, l.longitude)}" + (eta?.let { " ($it)" } ?: ""),
            args.optString("note").ifBlank { null },
            mapLink(l)).joinToString(" — ")
        val to = args.optString("to")
        val msg = Messaging(ctx)
        val a = JSONObject().put("to", to).put("text", text).put("confirmed", args.optBoolean("confirmed"))
        val viaChat = msg.run("reply_to_message", a) ?: ""
        if (!viaChat.startsWith("There's no recent message") && !viaChat.startsWith("Notification access")) return viaChat
        return msg.run("send_text", a) ?: "Couldn't send it."
    }

    private fun setHomeHere(): String {
        if (!hasFine()) return noPermission
        val l = here() ?: return "Couldn't get a location fix — is location turned on?"
        saveHome(ctx, l.latitude, l.longitude)
        return "Home saved: ${address(l.latitude, l.longitude)}. Ghost will notice when you leave and get back."
    }

    // ── place reminders ──────────────────────────────────────────────────────
    private fun remindAt(place: String, text: String): String {
        if (!hasFine()) return noPermission
        if (place.isBlank() || text.isBlank()) return "Which place, and what should I remind you?"
        val lower = place.trim().lowercase()
        val target: Pair<Double, Double> = when {
            lower == "home" -> home(ctx) ?: return "I don't know where home is yet — say 'this is home' when you're there."
            else -> {
                val near = here()
                val found = try {
                    @Suppress("DEPRECATION")
                    val g = Geocoder(ctx, Locale.getDefault())
                    @Suppress("DEPRECATION")
                    val list = if (near != null) g.getFromLocationName(place, 5,
                        near.latitude - 0.5, near.longitude - 0.5, near.latitude + 0.5, near.longitude + 0.5)
                    else g.getFromLocationName(place, 5)
                    @Suppress("DEPRECATION")
                    (list?.takeIf { it.isNotEmpty() } ?: g.getFromLocationName(place, 5))
                        ?.minByOrNull { a ->
                            if (near == null) 0f
                            else FloatArray(1).also { Location.distanceBetween(near.latitude, near.longitude, a.latitude, a.longitude, it) }[0]
                        }
                } catch (_: Exception) { null } ?: return "Couldn't find \"$place\" on the map. Try a fuller name or address."
                found.latitude to found.longitude
            }
        }
        val list = loadReminders(ctx)
        val id = (System.currentTimeMillis() % 1_000_000).toInt()
        list.put(JSONObject().put("id", id).put("place", place).put("text", text)
            .put("lat", target.first).put("lng", target.second))
        saveReminders(ctx, list)
        registerAll(ctx)
        return "OK — I'll remind you to $text when you get to ${address(target.first, target.second)}."
    }

    private fun reminders(cancel: String): String {
        val list = loadReminders(ctx)
        if (cancel.isNotBlank()) {
            val c = cancel.lowercase()
            val keep = JSONArray()
            var removed = 0
            for (i in 0 until list.length()) {
                val r = list.getJSONObject(i)
                if (c == "all" || r.optString("text").lowercase().contains(c) || r.optString("place").lowercase().contains(c)) {
                    unregister(ctx, r.optInt("id")); removed++
                } else keep.put(r)
            }
            saveReminders(ctx, keep)
            return if (removed == 0) "No reminder matching \"$cancel\"." else "Cancelled $removed reminder${if (removed == 1) "" else "s"}."
        }
        if (list.length() == 0) return "No place reminders."
        return (0 until list.length()).joinToString("\n") {
            val r = list.getJSONObject(it); "• ${r.optString("text")} — at ${r.optString("place")}"
        }
    }

    companion object {
        private const val FILE = "ghost_places"
        private const val HOME_NEAR = 150f          // m — at home / left home
        private const val HOME_APPROACH = 2_000f    // m — "nearly home"
        private const val ID_HOME = 900_001
        private const val ID_APPROACH = 900_002
        const val ACTION_PLACE = "com.adam.ghosttablet.PLACE"
        val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        val PRIVATE = setOf("where_am_i", "share_location", "set_home_here", "remind_at_place", "place_reminders")

        private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

        fun home(ctx: Context): Pair<Double, Double>? {
            val p = sp(ctx)
            if (!p.contains("home_lat")) return null
            return p.getFloat("home_lat", 0f).toDouble() to p.getFloat("home_lng", 0f).toDouble()
        }

        fun saveHome(ctx: Context, lat: Double, lng: Double) {
            sp(ctx).edit().putFloat("home_lat", lat.toFloat()).putFloat("home_lng", lng.toFloat()).apply()
            registerAll(ctx)
        }

        /**
         * The link to the server just came up, so the phone is on the home Wi-Fi: hand over a
         * presence change that couldn't be sent, count it as "arrived" if the location alert
         * hasn't fired yet, and learn where home is the first time.
         */
        fun onHomeWifi(ctx: Context) {
            val p = lastPresence(ctx)
            if (p == "left_home" || p == "approaching_home") report(ctx, "arrived_home")
            flushPresence(ctx)
            learnHomeIfUnknown(ctx)
        }

        /** While the phone is on the home Wi-Fi (link to the server is up), learn where home is — once. */
        fun learnHomeIfUnknown(ctx: Context) {
            if (home(ctx) != null) return
            val l = Places(ctx).here() ?: return
            if (l.hasAccuracy() && l.accuracy > 100) return
            saveHome(ctx, l.latitude, l.longitude)
            Bus.post(Bus.Event.Log("🏠 home location learned — Ghost will notice when you leave and get back"))
        }

        fun loadReminders(ctx: Context): JSONArray = try {
            JSONArray(sp(ctx).getString("reminders", "[]"))
        } catch (_: Exception) { JSONArray() }

        private fun saveReminders(ctx: Context, a: JSONArray) { sp(ctx).edit().putString("reminders", a.toString()).apply() }

        fun lastPresence(ctx: Context) = sp(ctx).getString("presence", "unknown") ?: "unknown"
        fun setPresence(ctx: Context, s: String) { sp(ctx).edit().putString("presence", s).apply() }

        private fun pi(ctx: Context, id: Int, extra: Intent.() -> Unit): PendingIntent {
            val i = Intent(ctx, PlaceReceiver::class.java).setAction(ACTION_PLACE).putExtra("id", id).apply(extra)
            // mutable: Android adds "entering = true/false" when it fires
            return PendingIntent.getBroadcast(ctx, id, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        }

        @SuppressLint("MissingPermission")
        fun registerAll(ctx: Context) {
            if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            home(ctx)?.let { (lat, lng) ->
                lm.addProximityAlert(lat, lng, HOME_NEAR, -1, pi(ctx, ID_HOME) { putExtra("kind", "home") })
                lm.addProximityAlert(lat, lng, HOME_APPROACH, -1, pi(ctx, ID_APPROACH) { putExtra("kind", "approach") })
            }
            val list = loadReminders(ctx)
            for (i in 0 until list.length()) {
                val r = list.getJSONObject(i)
                lm.addProximityAlert(r.getDouble("lat"), r.getDouble("lng"), 200f, -1,
                    pi(ctx, r.getInt("id")) { putExtra("kind", "reminder") })
            }
        }

        fun unregister(ctx: Context, id: Int) {
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            try { lm.removeProximityAlert(pi(ctx, id) {}) } catch (_: Exception) { }
        }

        /** Called by PlaceReceiver when a proximity alert fires. */
        fun onAlert(ctx: Context, id: Int, kind: String, entering: Boolean) {
            when (kind) {
                "home" -> report(ctx, if (entering) "arrived_home" else "left_home")
                "approach" -> if (entering && lastPresence(ctx) == "left_home") report(ctx, "approaching_home")
                "reminder" -> if (entering) {
                    val list = loadReminders(ctx)
                    val keep = JSONArray()
                    for (i in 0 until list.length()) {
                        val r = list.getJSONObject(i)
                        if (r.optInt("id") == id) {
                            val text = r.optString("text")
                            Capabilities(ctx).notify("Reminder — ${r.optString("place")}", text)
                            val live = LiveSession.current
                            if (live != null) live.injectText("[PLACE REMINDER — tell the user now] They're at ${r.optString("place")}: $text")
                            else Thread { Capabilities(ctx).speak("Reminder: $text") }.start()
                            unregister(ctx, id)
                        } else keep.put(r)
                    }
                    saveReminders(ctx, keep)
                }
            }
        }

        /** Tell Ghost Server (which runs the automations); retried when the link comes back if it can't. */
        fun report(ctx: Context, state: String) {
            val prev = lastPresence(ctx)
            if (prev == state) return
            setPresence(ctx, state)
            // First reading after install / setting home: just note where we are, don't fire automations.
            if (prev == "unknown") return
            Bus.post(Bus.Event.Log(when (state) {
                "left_home" -> "🚗 left home"; "approaching_home" -> "🏠 nearly home"; else -> "🏠 home"
            }))
            sp(ctx).edit().putString("presence_pending", state).apply()
            Thread { flushPresence(ctx) }.start()
        }

        fun flushPresence(ctx: Context) {
            val state = sp(ctx).getString("presence_pending", null) ?: return
            try {
                ServerApi(ctx).eventOrThrow("presence", JSONObject().put("state", state).put("at", System.currentTimeMillis()))
                sp(ctx).edit().remove("presence_pending").apply()
            } catch (_: Exception) { }
        }
    }
}

/** Receives Android's proximity alerts for home and place reminders. */
class PlaceReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Places.ACTION_PLACE) return
        val entering = intent.getBooleanExtra(LocationManager.KEY_PROXIMITY_ENTERING, false)
        Places.onAlert(ctx.applicationContext, intent.getIntExtra("id", 0), intent.getStringExtra("kind") ?: "", entering)
    }
}
