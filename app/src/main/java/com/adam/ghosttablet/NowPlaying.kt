package com.adam.ghosttablet

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Finds the music app that's playing on this tablet (Spotify, YouTube Music…). Needs notification access. */
object NowPlayingSource {
    fun controllers(ctx: Context): List<MediaController> {
        if (!GhostNotificationListener.enabled(ctx)) return emptyList()
        return try {
            val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            msm.getActiveSessions(ComponentName(ctx, GhostNotificationListener::class.java))
                .filter { it.packageName != ctx.packageName }
        } catch (_: SecurityException) { emptyList() }
    }

    fun active(ctx: Context): MediaController? {
        val all = controllers(ctx)
        return all.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: all.firstOrNull()
    }

    fun isPlaying(ctx: Context, pkg: String? = null) = controllers(ctx).any {
        it.playbackState?.state == PlaybackState.STATE_PLAYING && (pkg == null || it.packageName == pkg)
    }

    fun appName(ctx: Context, pkg: String) = try {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }
}

/**
 * The hub's "Now playing" card: album art, song, artist, a progress line, and
 * previous / play-pause / next plus volume — so music can be run from the hub
 * (or by asking Ghost) without ever leaving the hub screen.
 */
class NowPlayingCard(ctx: Context) : LinearLayout(ctx) {
    private fun dp(v: Int) = Ui.dp(context, v)
    private val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val ui = Handler(Looper.getMainLooper())

    private val art = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val artIcon = Ui.icon(ctx, R.drawable.ic_music, 30, Ui.ACCENT_SOFT)
    private val title = Ui.text(ctx, "", 18f, Ui.TEXT, Ui.MEDIUM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val artist = Ui.text(ctx, "", 15f, Ui.DIM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(4), 0, 0) }
    private val app = Ui.text(ctx, "", 12f, Ui.OK).apply { setPadding(0, dp(6), 0, 0) }
    private val bar = View(ctx).apply { background = Ui.round(Ui.ACCENT, dp(2).toFloat()) }
    private val track = FrameLayout(ctx).apply { background = Ui.round(Ui.SURFACE2, dp(2).toFloat()) }
    private val pos = Ui.text(ctx, "", 12f, Ui.FAINT)
    private val len = Ui.text(ctx, "", 12f, Ui.FAINT)
    private val vol = Ui.text(ctx, "", 12f, Ui.FAINT).apply { setPadding(dp(10), dp(6), 0, 0) }
    private lateinit var playBtn: FrameLayout
    private val full = LinearLayout(ctx).apply { orientation = VERTICAL }
    private val empty = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val emptyText = Ui.text(ctx, "", 14f, Ui.DIM).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
    private var lastKey = ""
    private var lastPlaying: Boolean? = null

    init {
        orientation = VERTICAL
        background = Ui.card(ctx, 26)
        setPadding(dp(16), dp(14), dp(16), dp(14))

        // ── playing ──
        val top = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val artBox = FrameLayout(ctx).apply {
            background = Ui.round(Ui.ON_BG, dp(14).toFloat())
            clipToOutline = true; outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            addView(artIcon, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER))
            addView(art, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        top.addView(artBox, LayoutParams(dp(68), dp(68)))
        val words = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(dp(14), 0, 0, 0) }
        val appRow = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        appRow.addView(app); appRow.addView(vol)
        words.addView(title); words.addView(artist); words.addView(appRow)
        top.addView(words, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        full.addView(top)

        track.addView(bar, FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
        full.addView(track, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)).apply { topMargin = dp(14) })
        val times = LinearLayout(ctx).apply { orientation = HORIZONTAL; setPadding(0, dp(5), 0, 0) }
        times.addView(pos, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        times.addView(len)
        full.addView(times)

        // [vol−]   [◀◀] [▶] [▶▶]   [vol+] — the middle three always stay centred
        val controls = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        controls.addView(small(R.drawable.ic_vol_down, "Volume down", 40) { volume(-1) })
        controls.addView(View(ctx), LayoutParams(0, 1, 1f))
        controls.addView(small(R.drawable.ic_prev, "Previous song", 46) { act { it.skipToPrevious() } })
        playBtn = Ui.iconButton(ctx, R.drawable.ic_play, "Play", 58, Ui.ACCENT, Color.parseColor("#1A1430"), border = false) {
            act { t -> if (lastPlaying == true) t.pause() else t.play() }
        }
        controls.addView(playBtn, LayoutParams(dp(58), dp(58)).apply { leftMargin = dp(10); rightMargin = dp(10) })
        controls.addView(small(R.drawable.ic_next, "Next song", 46) { act { it.skipToNext() } })
        controls.addView(View(ctx), LayoutParams(0, 1, 1f))
        controls.addView(small(R.drawable.ic_vol_up, "Volume up", 40) { volume(+1) })
        full.addView(controls, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        addView(full)

        // ── nothing playing ──
        val badge = FrameLayout(ctx).apply {
            background = Ui.round(Ui.ON_BG, dp(22).toFloat())
            addView(Ui.icon(ctx, R.drawable.ic_music, 22, Ui.ACCENT_SOFT), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        }
        empty.addView(badge, LayoutParams(dp(44), dp(44)))
        empty.addView(emptyText.apply { setPadding(dp(14), 0, dp(8), 0) }, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        empty.addView(Ui.iconButton(ctx, R.drawable.ic_play, "Resume music", 48, Ui.SURFACE2, Ui.TEXT2) { resume() })
        addView(empty)

        refresh()
    }

    private fun small(res: Int, label: String, size: Int, onClick: () -> Unit) =
        Ui.iconButton(context, res, label, size, Ui.SURFACE2, Ui.TEXT2, border = false, onClick = onClick).apply {
            layoutParams = LayoutParams(dp(size), dp(size))
        }

    private fun act(f: (MediaController.TransportControls) -> Unit) {
        val c = NowPlayingSource.active(context) ?: return resume()
        f(c.transportControls)
        ui.postDelayed({ refresh() }, 350)
    }

    /** Nothing in a session yet — a media key wakes the app that played last. */
    private fun resume() {
        if (!GhostNotificationListener.enabled(context)) {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val now = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_PLAY, 0))
        am.dispatchMediaKeyEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_MEDIA_PLAY, 0))
        ui.postDelayed({ refresh() }, 800)
    }

    private fun volume(dir: Int) {
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (dir > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0)
        showVolume()
    }

    private fun showVolume() {
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        vol.text = "· volume ${am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max}%"
    }

    private fun mmss(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "${s / 60}:${"%02d".format(s % 60)}" }

    fun refresh() {
        if (!GhostNotificationListener.enabled(context)) {
            full.visibility = GONE; empty.visibility = VISIBLE
            emptyText.text = "Tap ▶ to let the hub see and control your music (notification access)."
            return
        }
        val c = NowPlayingSource.active(context)
        val md = c?.metadata
        val name = md?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        if (c == null || md == null || name.isEmpty()) {
            full.visibility = GONE; empty.visibility = VISIBLE
            emptyText.text = "Nothing playing — say “Hey Ghost, play some …”"
            lastKey = ""
            return
        }
        full.visibility = VISIBLE; empty.visibility = GONE
        val by = md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty()
        val key = c.packageName + name + by
        if (key != lastKey) {
            lastKey = key
            title.text = name
            artist.text = listOfNotNull(by.ifBlank { null }, md.getString(MediaMetadata.METADATA_KEY_ALBUM)?.ifBlank { null }).joinToString(" · ")
            app.text = "● " + NowPlayingSource.appName(context, c.packageName)
            val bmp: Bitmap? = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            art.setImageBitmap(bmp); art.visibility = if (bmp != null) VISIBLE else GONE
        }
        val st = c.playbackState
        val playing = st?.state == PlaybackState.STATE_PLAYING || st?.state == PlaybackState.STATE_BUFFERING
        if (playing != lastPlaying) {
            lastPlaying = playing
            val icon = playBtn.getChildAt(0) as ImageView
            icon.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            playBtn.contentDescription = if (playing) "Pause" else "Play"
        }
        val dur = md.getLong(MediaMetadata.METADATA_KEY_DURATION)
        var at = st?.position ?: 0L
        if (playing && st != null && st.lastPositionUpdateTime > 0)
            at += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
        if (dur > 0) {
            at = at.coerceIn(0, dur)
            pos.text = mmss(at); len.text = mmss(dur)
            val w = track.width
            if (w > 0) bar.layoutParams = (bar.layoutParams as FrameLayout.LayoutParams).apply { width = (w * at / dur).toInt() }
            bar.requestLayout()
            track.visibility = VISIBLE
        } else { pos.text = ""; len.text = ""; track.visibility = INVISIBLE }
        showVolume()
    }

    private val tick = object : Runnable {
        override fun run() { refresh(); ui.postDelayed(this, 1000) }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); ui.removeCallbacks(tick); tick.run() }
    override fun onDetachedFromWindow() { ui.removeCallbacks(tick); super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(v: Int) {
        super.onWindowVisibilityChanged(v)
        ui.removeCallbacks(tick)
        if (v == VISIBLE && isAttachedToWindow) tick.run()
    }
}
