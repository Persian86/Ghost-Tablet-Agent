package com.adam.ghosttablet

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * This device's own copy of its timers and alarms, so a wake-up alarm still rings when Ghost Server,
 * the Wi-Fi or the internet is down, or after this device restarts.
 *
 * Ghost Server stays in charge: every timers snapshot replaces this copy, and normally the server says
 * "ring" first, which removes the timer from here. Only if that hasn't happened [GRACE_MS] after a timer
 * is due does the device ring by itself. It remembers doing so, and when the server comes back it says
 * the timer is finished instead of ringing a second time.
 *
 * The same file is in the phone, kitchen tablet and bedroom hub apps; only the first lines and [ringNow] differ.
 */
object LocalAlarms {
    const val GRACE_MS = 6_000L                  // the server gets this long to ring first
    const val LATE_MS = 10 * 60_000L             // older than this (device was off): too late to ring
    const val LATE_REMINDER_MS = 12 * 3_600_000L // a reminder is still worth hearing later the same day
    const val HANDLED_MS = 13 * 3_600_000L       // how long "I already rang that one" is remembered
    private const val FILE = "ghost_local_alarms"
    private const val LATER = "~later"           // +1 min pressed while the server was away
    private const val REQUEST = 4810

    data class Entry(val key: String, val kind: String, val label: String, val days: String, val endsAt: Long) {
        val id get() = key.removeSuffix(LATER)
        fun json(): JSONObject = JSONObject().put("id", key).put("kind", kind).put("label", label)
            .put("days", days).put("ends", endsAt)
        /** As the server describes a timer, for the ringing screens. */
        fun timer(): JSONObject = JSONObject().put("id", id).put("kind", kind).put("label", label)
            .put("days", days).put("ends_at", endsAt / 1000.0).put("remaining", 0).put("status", "ringing")
        fun text(): String = if (kind == "reminder") "Reminder: $label." else (if (label.isBlank()) "Your $kind" else "Your $label $kind") +
            (if (kind == "alarm") " is going off." else " is done.")
    }

    /** What one snapshot from the server means for this device. */
    data class Plan(val entries: List<Entry>, val finished: List<String>, val forget: List<String>)

    // ── the rules (no Android in here, so they're unit tested) ───────────────
    fun plan(items: JSONArray, me: String, now: Long, kept: List<Entry>, handled: Map<String, Long>, ringing: String): Plan {
        val entries = kept.filter { it.key.endsWith(LATER) }.toMutableList()
        val finished = mutableListOf<String>(); val forget = mutableListOf<String>()
        for (i in 0 until items.length()) {
            val t = items.optJSONObject(i) ?: continue
            val id = t.optString("id")
            if (id.isEmpty() || me.isEmpty() || t.optString("device_id") != me) continue
            val left = t.optLong("remaining")
            if (t.optString("status") == "running" && left > 0) {
                entries += Entry(id, t.optString("kind", "timer"), t.optString("label"), t.optString("days"), now + left * 1000)
                forget += id                      // more time was added, or it's the next day's alarm
            } else if (recent(handled[id], now) && ringing != id) finished += id
        }
        return Plan(entries, finished, forget)
    }

    fun recent(at: Long?, now: Long): Boolean = at != null && now - at in 0..HANDLED_MS

    /** The same time on the next of its days; null for a one-off. Uses the clock on the wall, so daylight saving is right. */
    fun nextTime(e: Entry, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val days = e.days.split(",").map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
        if (days.isEmpty()) return null
        var at = Instant.ofEpochMilli(e.endsAt).atZone(zone)
        repeat(400) {
            at = at.plusDays(1)
            val name = at.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).take(3).lowercase(Locale.ROOT)
            if (at.toInstant().toEpochMilli() > now && name in days) return at.toInstant().toEpochMilli()
        }
        return null
    }

    /** → (what should ring now, what stays scheduled). */
    fun due(entries: List<Entry>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Pair<List<Entry>, List<Entry>> {
        val ring = mutableListOf<Entry>(); val keep = mutableListOf<Entry>()
        for (e in entries) {
            if (now < e.endsAt + GRACE_MS) { keep += e; continue }
            if (now - e.endsAt <= (if (e.kind == "reminder") LATE_REMINDER_MS else LATE_MS)) ring += e
            nextTime(e, now, zone)?.let { keep += e.copy(endsAt = it) }
        }
        return ring to keep
    }

    // ── from the live link ───────────────────────────────────────────────────
    @Synchronized fun onTimers(ctx: Context, items: JSONArray) {
        val now = System.currentTimeMillis()
        val handled = handled(ctx)
        val p = plan(items, Prefs.deviceId(ctx), now, load(ctx), handled, ringingId())
        save(ctx, p.entries, handled.filter { (id, at) -> id !in p.forget && recent(at, now) })
        schedule(ctx, p.entries)
        p.finished.forEach { tellFinished(ctx, it) }
    }

    /** The server says ring: false when this device already rang (or is ringing) for that one. */
    @Synchronized fun shouldRing(ctx: Context, id: String): Boolean {
        if (id.isNotEmpty() && ringingId() == id) return false
        if (!recent(handled(ctx)[id], System.currentTimeMillis())) return true
        tellFinished(ctx, id)
        return false
    }

    /** "+1 min" when the server can't be reached: ring again from here. */
    @Synchronized fun later(ctx: Context, id: String, kind: String, label: String, seconds: Int) {
        if (id.isEmpty()) return
        val now = System.currentTimeMillis()
        val e = Entry(id + LATER, kind.ifBlank { "timer" }, label, "", now + seconds * 1000L - GRACE_MS)
        val all = load(ctx).filter { it.key != e.key } + e
        save(ctx, all, handled(ctx) + (id to now)); schedule(ctx, all)
    }

    /** After a restart, an app update, or when the system alarm goes off. */
    @Synchronized fun check(ctx: Context) {
        val now = System.currentTimeMillis()
        val (all, rest) = due(load(ctx), now)
        // one at a time: anything due together rings a minute later, so none is hidden by another
        val ring = all.take(1)
        val keep = rest + all.drop(1).map { it.copy(key = it.id + LATER, days = "", endsAt = now + 60_000 - GRACE_MS) }
        save(ctx, keep, handled(ctx).filterValues { recent(it, now) } + all.associate { it.id to now })
        schedule(ctx, keep)
        ring.firstOrNull()?.let { if (ringingId() != it.id) ringNow(ctx, it.timer(), it.text()) }
    }

    @Synchronized fun clear(ctx: Context) { save(ctx, emptyList(), emptyMap()); schedule(ctx, emptyList()) }

    // ── storage and the system alarm ─────────────────────────────────────────
    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun load(ctx: Context): List<Entry> = try {
        val a = JSONArray(sp(ctx).getString("entries", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }
            .map { Entry(it.getString("id"), it.optString("kind"), it.optString("label"), it.optString("days"), it.getLong("ends")) }
    } catch (_: Exception) { emptyList() }

    private fun handled(ctx: Context): Map<String, Long> = try {
        val o = JSONObject(sp(ctx).getString("handled", "{}") ?: "{}")
        o.keys().asSequence().associateWith { o.getLong(it) }
    } catch (_: Exception) { emptyMap() }

    private fun save(ctx: Context, entries: List<Entry>, handled: Map<String, Long>) {
        val a = JSONArray(); entries.forEach { a.put(it.json()) }
        val h = JSONObject(); handled.forEach { (k, v) -> h.put(k, v) }
        sp(ctx).edit().putString("entries", a.toString()).putString("handled", h.toString()).commit()
    }

    /** One system alarm, for the soonest entry. setAlarmClock wakes a sleeping device on time. */
    private fun schedule(ctx: Context, entries: List<Entry>) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val fire = PendingIntent.getBroadcast(ctx, REQUEST, Intent(ctx, LocalAlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val next = entries.minByOrNull { it.endsAt }
        if (next == null) { am.cancel(fire); return }
        val at = next.endsAt + GRACE_MS
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                val open = PendingIntent.getActivity(ctx, REQUEST, Intent(ctx, HubActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
                am.setAlarmClock(AlarmManager.AlarmClockInfo(at, open), fire)
            } else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fire)
        } catch (_: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fire) }
    }

    private fun tellFinished(ctx: Context, id: String) {
        val app = ctx.applicationContext
        Thread { try { ServerApi(app).timerAction(id, "stop") } catch (_: Exception) { } }.start()
    }

    // ── this app's ringing ───────────────────────────────────────────────────
    private fun ringingId(): String = House.ringing?.optString("id").orEmpty()
    private fun ringNow(ctx: Context, t: JSONObject, text: String) = GhostService.ringTimer(ctx, t, text)
}

class LocalAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // the connection service keeps this process alive while it rings
        try { if (Prefs.isPaired(context)) GhostService.start(context) } catch (_: Exception) { }
        LocalAlarms.check(context.applicationContext)
    }
}
