package com.adam.ghosttablet

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.provider.ContactsContract
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject

/**
 * Ghost's Do Not Disturb on this device. The server decides when it's on (switch,
 * voice, schedule) and holds announcements; this keeps a copy of that state and:
 *  - only lets calls / messages through from favourites or with emergency words
 *  - mirrors it into Android's own Do Not Disturb (starred contacts still ring),
 *    and the other way round when you switch Android's on or off yourself
 *  - shows urgent things on a channel that breaks through Do Not Disturb
 */
object Quiet {
    private const val FILE = "ghost_quiet"
    const val CH_URGENT = "ghost_urgent"
    const val CH_SAFETY = "ghost_safety"
    @Volatile private var cache: JSONObject? = null
    /** Changes we make to Android's Do Not Disturb echo back as broadcasts; ignore those. */
    @Volatile var ignoreFilterUntil = 0L

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun snap(ctx: Context): JSONObject {
        cache?.let { return it }
        val s = try { JSONObject(sp(ctx).getString("snap", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        cache = s
        return s
    }

    fun active(ctx: Context) = snap(ctx).optBoolean("active")
    fun meActive(ctx: Context) = snap(ctx).optJSONObject("me")?.optBoolean("active") ?: false
    fun houseActive(ctx: Context) = snap(ctx).optJSONObject("house")?.optBoolean("active") ?: false
    fun androidSync(ctx: Context) = snap(ctx).optBoolean("android_sync", true)

    /** "Do Not Disturb · until 7am" — or null when off. */
    fun label(ctx: Context): String? {
        val s = snap(ctx)
        if (!s.optBoolean("active")) return null
        val me = s.optJSONObject("me")
        val house = s.optJSONObject("house")
        return if (house?.optBoolean("active") == true) "House quiet · " + house.optString("until_text")
        else "Do Not Disturb · " + (me?.optString("until_text") ?: "")
    }

    fun untilText(scope: JSONObject?): String =
        if (scope?.optBoolean("active") == true) scope.optString("until_text").replaceFirstChar { it.uppercase() } else "Off"

    private fun list(a: JSONArray?): List<String> = (0 until (a?.length() ?: 0)).map { a!!.optString(it) }.filter { it.isNotBlank() }
    fun favourites(ctx: Context) = list(snap(ctx).optJSONArray("favourites"))
    fun words(ctx: Context) = list(snap(ctx).optJSONArray("words"))

    fun isFavourite(ctx: Context, who: String): Boolean {
        val w = who.lowercase()
        if (w.isBlank()) return false
        return favourites(ctx).any { f ->
            val fl = f.lowercase()
            Regex("\\b${Regex.escape(fl)}\\b").containsMatchIn(w) || Regex("\\b${Regex.escape(w)}\\b").containsMatchIn(fl)
        }
    }

    fun hasEmergencyWords(ctx: Context, text: String): Boolean {
        val t = " " + text.lowercase().replace(Regex("\\s+"), " ") + " "
        return words(ctx).any { Regex("(?<![a-z0-9])${Regex.escape(it.lowercase())}(?![a-z0-9])").containsMatchIn(t) }
    }

    fun breaksThrough(ctx: Context, from: String, text: String) = isFavourite(ctx, from) || hasEmergencyWords(ctx, text)

    /** A "quiet" message from the server (or the answer to GET/POST /api/v1/quiet). */
    fun apply(ctx: Context, msg: JSONObject) {
        cache = msg
        sp(ctx).edit().putString("snap", msg.toString()).apply()
        Bus.post(Bus.Event.Quiet(msg.optBoolean("active"), label(ctx)))
        syncAndroid(ctx)
    }

    // ── Android's own Do Not Disturb ─────────────────────────────────────────
    fun policyAccess(ctx: Context) =
        (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).isNotificationPolicyAccessGranted

    /** Ghost's personal Do Not Disturb → Android's: priority only, starred contacts can call and message, alarms ring. */
    fun syncAndroid(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted || !androidSync(ctx)) return
        if (!snap(ctx).optBoolean("applies_to_me", true) && !sp(ctx).getBoolean("android_by_ghost", false)) return
        val p = sp(ctx)
        val want = active(ctx)
        val ghostSet = p.getBoolean("android_by_ghost", false)
        try {
            if (want && nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL) {
                val old = nm.notificationPolicy
                p.edit().putInt("old_cat", old.priorityCategories).putInt("old_calls", old.priorityCallSenders)
                    .putInt("old_msgs", old.priorityMessageSenders).putBoolean("android_by_ghost", true).apply()
                var cats = NotificationManager.Policy.PRIORITY_CATEGORY_CALLS or
                        NotificationManager.Policy.PRIORITY_CATEGORY_MESSAGES or
                        NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS
                if (Build.VERSION.SDK_INT >= 30) cats = cats or NotificationManager.Policy.PRIORITY_CATEGORY_CONVERSATIONS
                nm.notificationPolicy = NotificationManager.Policy(cats,
                    NotificationManager.Policy.PRIORITY_SENDERS_STARRED, NotificationManager.Policy.PRIORITY_SENDERS_STARRED)
                ignoreFilterUntil = System.currentTimeMillis() + 5_000
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            } else if (!want && ghostSet) {
                nm.notificationPolicy = NotificationManager.Policy(p.getInt("old_cat", 0),
                    p.getInt("old_calls", NotificationManager.Policy.PRIORITY_SENDERS_ANY),
                    p.getInt("old_msgs", NotificationManager.Policy.PRIORITY_SENDERS_ANY))
                ignoreFilterUntil = System.currentTimeMillis() + 5_000
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                p.edit().putBoolean("android_by_ghost", false).apply()
            }
        } catch (_: SecurityException) { }
    }

    /**
     * Android's Do Not Disturb was switched by the user (quick settings, a routine…):
     * returns the Ghost change to make — true (turn on), false (off) — or null for none.
     */
    fun androidChanged(ctx: Context): Boolean? {
        if (System.currentTimeMillis() < ignoreFilterUntil || !androidSync(ctx)) return null
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val androidOn = nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        if (!androidOn) sp(ctx).edit().putBoolean("android_by_ghost", false).apply()
        return if (androidOn != meActive(ctx)) androidOn else null
    }

    // ── things that get through ──────────────────────────────────────────────
    private fun channels(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH_URGENT, "Urgent — gets through Do Not Disturb",
            NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Favourite people, emergency messages and urgent camera alerts while Do Not Disturb is on"
            setBypassDnd(true)
        })
        nm.createNotificationChannel(NotificationChannel(CH_SAFETY, "Safety alarms",
            NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Smoke, gas, water leaks and the house alarm"
            setBypassDnd(true)
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 600, 300, 600, 300, 600)
        })
    }

    fun urgentNotify(ctx: Context, title: String, text: String, safety: Boolean = false, tap: PendingIntent? = null) {
        channels(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val open = tap ?: PendingIntent.getActivity(ctx, 7, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, if (safety) CH_SAFETY else CH_URGENT)
            .setSmallIcon(R.drawable.ic_stat_ghost)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(if (safety) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try { nm.notify((System.currentTimeMillis() % 100000).toInt() + 500_000, n) } catch (_: SecurityException) { }
    }

    /** The phone's starred contacts — they're favourites too (Android lets them ring through). */
    fun starredContacts(ctx: Context): List<String> {
        return try {
            ctx.contentResolver.query(ContactsContract.Contacts.CONTENT_URI,
                arrayOf(ContactsContract.Contacts.DISPLAY_NAME), "${ContactsContract.Contacts.STARRED}=1", null, null)
                ?.use { c -> buildList { while (c.moveToNext()) c.getString(0)?.let { if (it.isNotBlank()) add(it) } } }
                ?: emptyList()
        } catch (_: SecurityException) { emptyList() }
    }
}
