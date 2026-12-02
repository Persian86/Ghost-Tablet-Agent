package com.adam.ghosttablet

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import com.adam.ghosttablet.Decls.Companion.e
import com.adam.ghosttablet.Decls.Companion.i
import com.adam.ghosttablet.Decls.Companion.s
import org.json.JSONObject

/**
 * Section 2 — music and phone modes.
 *   media              play / pause / next / previous / stop whatever is playing
 *   whats_playing      song, artist, app
 *   play_music         "play some Powderfinger on Spotify"
 *   do_not_disturb     on / off, optionally for N minutes
 *   ringer_mode        normal / vibrate / silent
 *   set_volume         media, ring, alarm or call volume
 *   screen_brightness  0-100 or auto
 */
class MediaModes(private val ctx: Context) : PhoneSkill {
    private val am get() = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val nm get() = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override fun declare(d: Decls) {
        d.add("media", "Control music/podcasts/video playing on this phone (Spotify, YouTube Music, podcasts…).",
            "action" to e("What to do", "play", "pause", "next", "previous", "stop"), required = listOf("action"))
        d.add("whats_playing", "What's playing on this phone right now: song, artist, app, and whether it's paused.")
        d.add("play_music", "Play music: a song, artist, album, playlist, radio or podcast. Plays on SPOTIFY unless the user names another app. Use this for any 'play some music / play X' request (not Marquee).",
            "query" to s("What to play, e.g. 'Powderfinger', 'chill playlist', 'Triple J'; 'some music' if nothing specific"),
            "app" to s("Only if the user names another app, e.g. YouTube Music. Empty = Spotify"), required = listOf("query"))
        d.add("do_not_disturb", "Turn Do Not Disturb on or off on this phone, optionally for a number of minutes.",
            "on" to Decls.b("true = on"), "minutes" to i("Optional: turn off again after this many minutes"),
            required = listOf("on"))
        d.add("ringer_mode", "Set this phone's ringer to normal, vibrate or silent.",
            "mode" to e("Ringer mode", "normal", "vibrate", "silent"), required = listOf("mode"))
        d.add("set_volume", "Set one of this phone's volumes, 0-100.",
            "stream" to e("Which volume", "media", "ring", "alarm", "call", "notification"),
            "level" to i("0-100"), required = listOf("stream", "level"))
        d.add("screen_brightness", "Set this phone's screen brightness 0-100, or 'auto'.",
            "level" to s("0-100 or 'auto'"), required = listOf("level"))
    }

    override fun run(name: String, args: JSONObject): String? = when (name) {
        "media" -> media(args.optString("action"))
        "whats_playing" -> whatsPlaying()
        "play_music" -> playMusic(args.optString("query"), args.optString("app"))
        "do_not_disturb" -> dnd(args.optBoolean("on", true), args.optInt("minutes", 0))
        "ringer_mode" -> ringer(args.optString("mode"))
        "set_volume" -> volume(args.optString("stream"), args.optInt("level", 50))
        "screen_brightness" -> brightness(args.optString("level"))
        else -> null
    }

    // ── media sessions (needs notification access) ───────────────────────────
    private fun controllers(): List<MediaController> {
        if (!GhostNotificationListener.enabled(ctx)) return emptyList()
        return try {
            val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            msm.getActiveSessions(ComponentName(ctx, GhostNotificationListener::class.java))
                .filter { it.packageName != ctx.packageName }
        } catch (_: SecurityException) { emptyList() }
    }

    /** The session that's playing, else the most recent one. */
    private fun active(): MediaController? {
        val all = controllers()
        return all.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: all.firstOrNull()
    }

    private fun installed(pkg: String) = try { ctx.packageManager.getPackageInfo(pkg, 0); true } catch (_: Exception) { false }

    private fun appName(pkg: String) = try {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }

    private fun media(action: String): String {
        val c = active()
        if (c != null) {
            val t = c.transportControls
            when (action) {
                "play" -> t.play(); "pause" -> t.pause(); "next" -> t.skipToNext()
                "previous" -> t.skipToPrevious(); "stop" -> t.stop()
                else -> return "Unknown media action '$action'."
            }
            return "$action on ${appName(c.packageName)}"
        }
        // No notification access — a media key still works for whatever app last played.
        val key = when (action) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY; "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT; "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP; else -> return "Unknown media action '$action'."
        }
        val now = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0))
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, key, 0))
        return "sent $action"
    }

    private fun whatsPlaying(): String {
        if (!GhostNotificationListener.enabled(ctx))
            return "Ghost needs notification access to see what's playing (Ghost ⚙ → Read notifications)."
        val c = active() ?: return "Nothing is playing."
        val md = c.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty()
        val album = md?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
        val state = when (c.playbackState?.state) {
            PlaybackState.STATE_PLAYING -> "playing"; PlaybackState.STATE_PAUSED -> "paused"; else -> "stopped"
        }
        if (title.isEmpty()) return "${appName(c.packageName)} is $state."
        return "\"$title\"" + (if (artist.isNotEmpty()) " by $artist" else "") +
                (if (album.isNotEmpty()) " ($album)" else "") + " — $state on ${appName(c.packageName)}"
    }

    /**
     * Spotify connected on Ghost Server: play through it and never open the Spotify app.
     * Here if this device is a Spotify speaker, else wherever Spotify is already playing,
     * else ask which speaker. Null only when Spotify isn't connected (or the server can't be reached).
     */
    private fun spotifyHere(query: String): String? = try {
        val api = ServerApi(ctx)
        val now = api.music()
        if (!now.optBoolean("connected")) null else {
            val here = Music.speakers(api.musicDevices()).firstOrNull { Music.isHere(it, MusicLive.hereNames(ctx)) }
            val target = here ?: Music.state(now, 0).device
            val item = Music.best(Music.results(api.musicSearch(query)), query)
            when {
                item == null -> "I couldn't find $query on Spotify."
                target == null -> "Nothing is playing Spotify right now. Which speaker should it play on — " +
                    "for example the kitchen Echo, or everywhere? (Use speaker_music with where set to that speaker.)"
                else -> {
                    api.musicControl(JSONObject().put("action", "play").put("uri", item.uri).put("device_id", target.id))
                    MusicLive.refresh()
                    if (here != null) MusicHandoff.startedHere()
                    val by = if (item.kind == "track" || item.kind == "album") item.subtitle.takeIf { it.isNotBlank() }?.let { " by $it" } ?: "" else ""
                    "Playing ${item.title}$by " + (if (here != null) "here." else "on ${target.name}.")
                }
            }
        }
    } catch (_: Exception) { null }

    private fun playMusic(query: String, app: String): String {
        if (query.isBlank()) return "What should I play?"
        // Spotify is the household's music app: it's the default unless another app is named.
        val wanted = MusicApp.choose(app, installed = { pkg -> installed(pkg) })
        // 0) Spotify connected on Ghost Server and this device is a Spotify speaker: play here, no app popping up
        if (wanted.isEmpty() || wanted.contains("spotify")) spotifyHere(query)?.let { return it }
        val extras = Bundle().apply { putString(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*") }
        // 1) an app that's already running — works with the phone in your pocket
        val c = controllers().firstOrNull { wanted.isEmpty() || appName(it.packageName).lowercase().replace(" ", "").contains(wanted) }
        if (c != null && (c.playbackState?.actions ?: 0L) and PlaybackState.ACTION_PLAY_FROM_SEARCH != 0L) {
            c.transportControls.playFromSearch(query, extras)
            MusicHandoff.startedHere()
            return "Playing \"$query\" on ${appName(c.packageName)} — controls are on the hub screen."
        }
        // 2) Android's "play from search" — starts the app (needs Ghost on screen or the overlay permission)
        val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .putExtra(android.app.SearchManager.QUERY, query)
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
        val pkg = when {
            wanted.contains("spotify") -> "com.spotify.music"
            wanted.contains("youtube") -> "com.google.android.apps.youtube.music"
            else -> null
        }
        if (pkg != null) intent.setPackage(pkg)
        val r = Capabilities(ctx).launchFor(intent, "Play $query")
        if (r == "done") backToHub()
        return if (r == "done") "Started \"$query\"${if (pkg != null) " on " + appName(pkg) else ""} — the hub is showing the controls." else r
    }

    /**
     * Starting a music app from cold opens its screen. As soon as it's playing (or after
     * ~8s) bring the hub back to the front — the hub's Now Playing card has the controls.
     */
    private fun backToHub() {
        val h = Handler(Looper.getMainLooper())
        val started = SystemClock.uptimeMillis()
        h.postDelayed(object : Runnable {
            override fun run() {
                val waited = SystemClock.uptimeMillis() - started
                if (NowPlayingSource.isPlaying(ctx) || waited > 8_000) {
                    h.postDelayed({
                        try {
                            ctx.startActivity(Intent(ctx, HubActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                        } catch (_: Exception) {
                            try { ctx.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
                        }
                    }, 1_200)      // let the app settle into playback first
                } else h.postDelayed(this, 700)
            }
        }, 1_500)
    }

    // ── modes ────────────────────────────────────────────────────────────────
    private fun policyAccess() = nm.isNotificationPolicyAccessGranted
    private val noPolicy = "Ghost isn't allowed to change Do Not Disturb yet (Ghost ⚙ → Music & phone modes)."

    private fun dnd(on: Boolean, minutes: Int): String {
        if (!policyAccess()) return noPolicy
        nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
        if (on && minutes > 0) {
            Handler(Looper.getMainLooper()).postDelayed({
                try { nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL) } catch (_: Exception) { }
            }, minutes * 60_000L)
            return "Do Not Disturb on for $minutes minutes"
        }
        return if (on) "Do Not Disturb on" else "Do Not Disturb off"
    }

    private fun ringer(mode: String): String {
        val m = when (mode) {
            "silent" -> AudioManager.RINGER_MODE_SILENT
            "vibrate" -> AudioManager.RINGER_MODE_VIBRATE
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        return try { am.ringerMode = m; "ringer $mode" }
        catch (_: SecurityException) { noPolicy }
    }

    private fun volume(stream: String, level: Int): String {
        val s = when (stream) {
            "ring" -> AudioManager.STREAM_RING; "alarm" -> AudioManager.STREAM_ALARM
            "call" -> AudioManager.STREAM_VOICE_CALL; "notification" -> AudioManager.STREAM_NOTIFICATION
            else -> AudioManager.STREAM_MUSIC
        }
        val max = am.getStreamMaxVolume(s)
        return try {
            am.setStreamVolume(s, level.coerceIn(0, 100) * max / 100, 0); "$stream volume ${level.coerceIn(0, 100)}%"
        } catch (_: SecurityException) { noPolicy }
    }

    private fun brightness(level: String): String {
        if (!Settings.System.canWrite(ctx))
            return "Ghost isn't allowed to change brightness yet (Ghost ⚙ → Music & phone modes)."
        val cr = ctx.contentResolver
        if (level.trim().lowercase() == "auto") {
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
            return "brightness on auto"
        }
        val pct = level.filter { it.isDigit() }.toIntOrNull()?.coerceIn(0, 100) ?: return "Brightness should be 0-100 or auto."
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (pct * 255 / 100).coerceAtLeast(1))
        return "brightness $pct%"
    }
}
