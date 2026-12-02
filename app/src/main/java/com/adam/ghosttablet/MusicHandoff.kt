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
 *  - when Ghost starts music on this device, he hangs up straight after saying so;
 *  - when a conversation ends, music that was playing here (or that Ghost started) carries on,
 *    unless you asked him to pause or stop it.
 */
internal object MusicHandoff {
    @Volatile private var resume = false
    @Volatile private var hangUp = false
    private val STOP_WORDS = Regex("""(?i)\b(pause|stop|quiet|shush|silence|turn (it )?off|turn (the )?music off|enough)\b""")

    fun pure(): Triple<Boolean, Boolean, Regex> = Triple(resume, hangUp, STOP_WORDS)   // for tests

    /** A voice conversation is starting: remember whether music was playing here. */
    fun sessionStarting(ctx: Context) {
        resume = playingHere(ctx) != null
        hangUp = false
    }

    /** Ghost just started music on this device. */
    fun startedHere() { resume = true; hangUp = true }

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
