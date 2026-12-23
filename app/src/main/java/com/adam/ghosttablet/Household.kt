package com.adam.ghosttablet

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * The household's shared timers, lists and notes, as the server last sent them.
 * The server pushes a fresh snapshot over the live link whenever anything changes
 * (from any device, by voice or by touch), so the hub just redraws from here.
 */
object House {
    @Volatile var timers: JSONArray = JSONArray()
    @Volatile var timersAt: Long = 0L            // when the snapshot arrived (for local countdowns)
    @Volatile var lists: JSONObject = JSONObject()
    @Volatile var notes: JSONArray = JSONArray()
    @Volatile var ringing: JSONObject? = null
    @Volatile var meals: JSONArray = JSONArray()          // the coming week's dinners, today first

    fun onTimers(items: JSONArray) { timers = items; timersAt = System.currentTimeMillis(); Bus.post(Bus.Event.Timers(items)) }
    fun onLists(l: JSONObject) { lists = l; Bus.post(Bus.Event.Lists(l)) }
    fun onNotes(items: JSONArray) { notes = items; Bus.post(Bus.Event.Notes(items)) }
    // tonight's dinner sits above the shopping list, so a meals change redraws the lists card
    fun onMeals(days: JSONArray) { meals = days; Bus.post(Bus.Event.Lists(lists)) }

    /** "Beef tacos" for today, or "" if nothing's planned. */
    fun tonight(): String = meals.optJSONObject(0)?.optString("title").orEmpty()

    /** Seconds left on a running timer, counting down locally between snapshots. */
    fun remaining(t: JSONObject): Int {
        val gone = ((System.currentTimeMillis() - timersAt) / 1000).toInt()
        return (t.optInt("remaining") - gone).coerceAtLeast(0)
    }

    fun clock(seconds: Int): String {
        val h = seconds / 3600; val m = (seconds % 3600) / 60; val s = seconds % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}

/** The alarm sound for a timer that went off. Plays on the alarm stream, loops until stopped. */
object Ringer {
    private var player: MediaPlayer? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val giveUp = Runnable {
        val id = House.ringing?.optString("id").orEmpty()
        stop(); Bus.post(Bus.Event.TimerStopped(id))
    }

    /** A reminder sounds for a minute; its card stays up until someone answers. */
    private val hush = Runnable { silence() }

    private fun silence() {
        try { player?.stop(); player?.release() } catch (_: Exception) { }
        player = null
    }

    fun start(ctx: Context, timer: JSONObject) {
        stop()
        House.ringing = timer
        main.postDelayed(giveUp, 10 * 60_000L)         // the server normally says stop; it may be unreachable
        if (timer.optString("kind") == "reminder") main.postDelayed(hush, 60_000L)
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) ?: return
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(ctx.applicationContext, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (_: Exception) { player = null }
    }

    fun stop(id: String? = null) {
        if (id != null && House.ringing?.optString("id") != id) return
        House.ringing = null
        main.removeCallbacks(giveUp); main.removeCallbacks(hush)
        silence()
    }
}
