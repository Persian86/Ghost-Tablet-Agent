package com.adam.ghosttablet

import android.content.ComponentName
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import org.json.JSONObject

/**
 * Music and Ghost's voice sharing one device. A voice conversation runs in call mode (for echo
 * cancelling), and music apps pause for it as they would for a phone call. So:
 *  - when music starts (here, on an Echo, from the player, anywhere Ghost can tell), he stops
 *    listening straight after saying so, so he doesn't take the song for someone talking;
 *  - when a conversation ends, music that was playing here (or that Ghost started) carries on,
 *    unless you asked him to pause or stop it.
 */
internal object MusicHandoff {
    @Volatile private var resume = false
    @Volatile private var hangUp = false
    @Volatile private var seenPlaying = false
    private val STOP_WORDS = Regex("""(?i)\b(pause|stop|quiet|shush|silence|turn (it )?off|turn (the )?music off|enough)\b""")

    fun pure(): Triple<Boolean, Boolean, Regex> = Triple(resume, hangUp, STOP_WORDS)   // for tests

    /** A voice conversation is starting: remember whether music was playing here. */
    fun sessionStarting(ctx: Context) {
        resume = playingHere(ctx) != null
        seenPlaying = resume
        hangUp = false
    }

    /** Ghost just started music on this device. */
    fun startedHere() { resume = true; hangUp = true }

    /** Music just started somewhere Ghost can hear it (an Echo, the player): stop listening after this turn. */
    fun musicStarted() { hangUp = true }

    fun hangUpPending() = hangUp

    private val MUSIC_TOOLS = setOf("play_music", "speaker_music", "music_follow", "spotify_extra", "morning_routine", "media")
    private val NOT_STARTED = Regex("""(?i)^\s*(couldn't|could not|i couldn't|i can|no |nothing|what |which |that |sorry|spotify isn't|ghost needs|unknown)""")

    /**
     * Did this tool call start music playing? Then Ghost stops listening once he's answered.
     * Not when it paused or stopped music, or came back with a question or a problem.
     */
    fun startsMusic(name: String, args: JSONObject, result: String): Boolean {
        if (name !in MUSIC_TOOLS) return false
        val r = result.trim()
        if (r.endsWith("?") || NOT_STARTED.containsMatchIn(r)) return false
        val action = args.optString("action").trim().lowercase()
        return when (name) {
            "play_music", "morning_routine" -> true
            "speaker_music" -> action in setOf("", "play", "resume", "next", "previous")
            "media" -> action in setOf("play", "next", "previous")
            "music_follow" -> action in setOf("", "here")
            "spotify_extra" -> action == "more"
            else -> false
        }
    }

    /** Has music started playing on this device since the last look (not counting music already on)? */
    fun startedPlayingHere(ctx: Context): Boolean {
        val now = playingHere(ctx) != null
        val started = now && !seenPlaying
        seenPlaying = now
        return started
    }

    /** What the person said: asking to pause or stop means don't bring the music back. */
    fun heard(text: String) { if (STOP_WORDS.containsMatchIn(text)) resume = false }

    /** Hang up after this turn? (once) */
    fun takeHangUp(): Boolean = hangUp.also { hangUp = false }

    /** The conversation ended and call mode is over: carry on with the music. */
    fun sessionEnded(ctx: Context) {
        if (!resume) return
        resume = false; hangUp = false
        val app = ctx.applicationContext
        Handler(Looper.getMainLooper()).postDelayed({ resumeNow(app) }, 900)
    }

    private fun sessions(ctx: Context): List<MediaController> = try {
        val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        msm.getActiveSessions(ComponentName(ctx, GhostNotificationListener::class.java)).filter { it.packageName != ctx.packageName }
    } catch (_: Exception) { emptyList() }     // no notification access: fall back to Ghost Server

    private fun playingHere(ctx: Context) = sessions(ctx).firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }

    private fun resumeNow(ctx: Context) {
        val c = sessions(ctx).let { all -> all.firstOrNull { it.packageName == "com.spotify.music" } ?: all.firstOrNull() }
        if (c != null) {
            if (c.playbackState?.state != PlaybackState.STATE_PLAYING) try { c.transportControls.play() } catch (_: Exception) {}
            return
        }
        Thread {
            try { ServerApi(ctx).musicControl(JSONObject().put("action", "resume")) } catch (_: Exception) {}
        }.start()
    }
}
