package com.adam.ghosttablet

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Spotify inside Ghost: the Now Playing bar (shown whenever a song is loaded) and the full
 * player behind it — art, progress, controls, volume, search, your playlists and "Play on"
 * for every speaker Spotify can reach (Echos, Alexa groups, phones, tablets, PCs).
 * Everything goes through Ghost Server, so the Spotify app never opens over Ghost.
 */
internal object MusicLive {
    private val io = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<(MusicState) -> Unit>()
    @Volatile var state: MusicState = Music.NOT_CONNECTED
        private set
    private var lastFetch = 0L
    private var polling = false
    private var appCtx: Context? = null

    fun <T> background(work: () -> T, done: (Result<T>) -> Unit) {
        io.execute { val r = runCatching(work); main.post { done(r) } }
    }

    fun watch(ctx: Context, l: (MusicState) -> Unit) {
        appCtx = ctx.applicationContext
        listeners += l; l(state)
        if (!polling) { polling = true; main.post(poll) }
    }

    fun unwatch(l: (MusicState) -> Unit) {
        listeners -= l
        if (listeners.isEmpty()) { polling = false; main.removeCallbacks(poll) }
    }

    private val poll = object : Runnable {
        override fun run() {
            if (!polling) return
            refresh()
            // every 3 s while something's loaded, every 20 s otherwise (or when Spotify isn't connected)
            main.postDelayed(this, if (state.showBar) 3_000 else 20_000)
        }
    }

    fun refresh() {
        val ctx = appCtx ?: return
        if (!Prefs.isPaired(ctx) || SystemClock.elapsedRealtime() - lastFetch < 900) return
        lastFetch = SystemClock.elapsedRealtime()
        background({ ServerApi(ctx).music() }) { r -> r.getOrNull()?.let { set(Music.state(it, SystemClock.elapsedRealtime())) } }
    }

    fun set(s: MusicState) { state = s; listeners.toList().forEach { it(s) } }

    /** Send a control; the server answers with the new state. onError gets a sentence to show. */
    fun control(ctx: Context, body: JSONObject, onError: (String) -> Unit = {}) {
        background({ ServerApi(ctx).musicControl(body) }) { r ->
            r.onSuccess { j ->
                j.optJSONObject("state")?.let { set(Music.state(it, SystemClock.elapsedRealtime())) }
                // Music started from the player mid-conversation: Ghost stops listening so the song isn't heard as talk.
                if (body.optString("action") in setOf("play", "resume")) LiveSession.current?.musicStarted()
            }
                .onFailure { e -> onError(friendly(e)) }
        }
    }

    fun friendly(e: Throwable): String {
        val m = e.message.orEmpty()
        return m.substringAfter(": ", m).ifBlank { "Couldn't reach Ghost Server." }
    }

    /** Names Spotify might give this device's own speaker. */
    fun hereNames(ctx: Context): List<String> = listOfNotNull(
        try { Settings.Global.getString(ctx.contentResolver, "device_name") } catch (_: Exception) { null },
        Build.MODEL, "${Build.MANUFACTURER} ${Build.MODEL}")
}

/** Album art from Spotify's image server, cached. */
internal object MusicArt {
    private val cache = LruCache<String, Bitmap>(40)
    fun into(view: ImageView, url: String, placeholder: View? = null) {
        view.tag = url
        if (url.isBlank()) { view.setImageDrawable(null); placeholder?.visibility = View.VISIBLE; return }
        cache.get(url)?.let { view.setImageBitmap(it); placeholder?.visibility = View.GONE; return }
        MusicLive.background({
            (URL(url).openConnection() as HttpURLConnection).run {
                connectTimeout = 6000; readTimeout = 8000
                try { inputStream.use { BitmapFactory.decodeStream(it) } } finally { disconnect() }
            }
        }) { r ->
            val bmp = r.getOrNull() ?: return@background
            cache.put(url, bmp)
            if (view.tag == url) { view.setImageBitmap(bmp); placeholder?.visibility = View.GONE }
        }
    }
}

/** The Now Playing bar: a highlighted pill that appears whenever music is on. Tap it for the player. */
internal class MusicBar(ctx: Context, private val compact: Boolean = false) : LinearLayout(ctx) {
    private fun dp(v: Int) = Ui.dp(context, v)
    private val art = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val note = Ui.icon(ctx, R.drawable.ic_music, 20, Ui.ACCENT_SOFT)
    private val title = Ui.text(ctx, "", if (compact) 14f else 16f, Ui.TEXT, Ui.MEDIUM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val sub = Ui.text(ctx, "", 12f, Ui.DIM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(3), 0, 0) }
    private val progress = View(ctx).apply { background = Ui.round(Ui.ACCENT, dp(2).toFloat()) }
    private val track = FrameLayout(ctx)
    private lateinit var play: FrameLayout
    private val ui = Handler(Looper.getMainLooper())
    private val listener: (MusicState) -> Unit = { show(it) }

    init {
        orientation = VERTICAL
        visibility = GONE
        isClickable = true
        contentDescription = "Now playing — open the music player"
        setOnClickListener { MusicSheet(context).show() }
        val row = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val box = FrameLayout(ctx).apply {
            background = Ui.round(Ui.ON_BG, dp(10).toFloat())
            clipToOutline = true; outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            addView(note, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            addView(art, FrameLayout.LayoutParams(-1, -1))
        }
        val size = if (compact) 40 else 46
        row.addView(box, LayoutParams(dp(size), dp(size)))
        val words = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
        words.addView(title); words.addView(sub)
        row.addView(words, LayoutParams(0, -2, 1f))
        play = Ui.iconButton(ctx, R.drawable.ic_play, "Play", 44, Ui.ACCENT, Color.parseColor("#1A1430"), border = false) { toggle() }
        row.addView(play)
        row.addView(Ui.iconButton(ctx, R.drawable.ic_next, "Next song", 44, Color.TRANSPARENT, Ui.TEXT2, border = false) {
            MusicLive.control(context, JSONObject().put("action", "next"))
        }, LayoutParams(dp(44), dp(44)).apply { leftMargin = dp(4) })
        addView(row)
        track.background = Ui.round(Ui.SURFACE2, dp(2).toFloat())
        track.addView(progress, FrameLayout.LayoutParams(0, -1))
        addView(track, LayoutParams(-1, dp(3)).apply { topMargin = dp(8) })
        setPadding(dp(10), dp(8), dp(10), dp(8))
    }

    private fun toggle() {
        val st = MusicLive.state
        MusicLive.control(context, JSONObject().put("action", if (st.playing) "pause" else "resume"))
        MusicLive.set(st.copy(playing = !st.playing, progressMs = st.progressAt(SystemClock.elapsedRealtime()),
            fetchedAt = SystemClock.elapsedRealtime()))
    }

    private fun show(st: MusicState) {
        visibility = if (st.showBar) VISIBLE else GONE
        val item = st.item ?: return
        title.text = item.title
        sub.text = listOf(item.subtitle, st.device?.name?.let { "on $it" }).filter { !it.isNullOrBlank() }.joinToString("  ·  ")
        MusicArt.into(art, item.art, note)
        (play.getChildAt(0) as? ImageView)?.setImageResource(if (st.playing) R.drawable.ic_pause else R.drawable.ic_play)
        play.contentDescription = if (st.playing) "Pause" else "Play"
        // highlighted while playing: an accent outline and a soft glow
        background = Ui.round(Color.parseColor(if (st.playing) "#E61C1626" else "#E6121216"), dp(22).toFloat(),
            if (st.playing) Ui.ACCENT else Ui.LINE, dp(if (st.playing) 2 else 1))
        elevation = dp(if (st.playing) 10 else 4).toFloat()
        tickProgress()
    }

    private val tick = object : Runnable {
        override fun run() { tickProgress(); if (MusicLive.state.playing) ui.postDelayed(this, 500) }
    }

    private fun tickProgress() {
        val st = MusicLive.state
        val dur = st.item?.durationMs ?: 0
        val w = track.width
        val far = if (dur > 0 && w > 0) (w * st.progressAt(SystemClock.elapsedRealtime()) / dur).toInt() else progress.layoutParams.width
        if (far != progress.layoutParams.width) { progress.layoutParams.width = far; progress.requestLayout() }
        ui.removeCallbacks(tick)
        // Behind another page it waits: measuring the whole screen twice a second for a hidden bar is a waste.
        if (st.playing && isShown) ui.postDelayed(tick, 500)
    }
    override fun onVisibilityAggregated(isVisible: Boolean) { super.onVisibilityAggregated(isVisible); if (isVisible) tickProgress() else ui.removeCallbacks(tick) }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); MusicLive.watch(context, listener) }
    override fun onDetachedFromWindow() { ui.removeCallbacks(tick); MusicLive.unwatch(listener); super.onDetachedFromWindow() }
}

/** The player over whatever is showing, or as the whole Spotify page. */
internal class MusicSheet(private val ctx: Context) {
    fun show() = open(false)
    fun page() = open(true)
    private fun open(whole: Boolean) {
        val panel = GalaxyPanel(ctx, whole)
        panel.open(MusicView(ctx, whole) { panel.dismiss() }, 560)
    }
}

/**
 * The full player: art, progress, controls, volume, Play on…, search and playlists. As a [page] it fills the screen, with
 * the player on one side and the music on the other when there's room, and covers instead of rows.
 */
@android.annotation.SuppressLint("ViewConstructor")
internal class MusicView(private val ctx: Context, private val page: Boolean, private val close: (() -> Unit)?) : FrameLayout(ctx) {
    private fun dp(v: Int) = Ui.dp(ctx, v)
    private val wide = page && ctx.resources.displayMetrics.let { it.widthPixels > it.heightPixels && it.widthPixels > dp(700) }
    /** Beside the playlists, the picture leaves room for the buttons under it, however short the screen. */
    private val artSize = if (wide) ctx.resources.displayMetrics.let { (it.heightPixels / it.density).toInt() - 440 }.coerceIn(140, 290) else 210
    private val ui = Handler(Looper.getMainLooper())
    private val art = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val note = Ui.icon(ctx, R.drawable.ic_music, 54, Ui.ACCENT_SOFT)
    private val title = Ui.text(ctx, "", 22f, Ui.TEXT, Ui.MEDIUM).apply { gravity = Gravity.CENTER; maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
    private val sub = Ui.text(ctx, "", 15f, Ui.DIM).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(6), 0, 0) }
    private val seek = SeekBar(ctx).apply { max = 1000 }
    private val pos = Ui.text(ctx, "0:00", 12f, Ui.FAINT)
    private val len = Ui.text(ctx, "0:00", 12f, Ui.FAINT)
    private val volume = SeekBar(ctx).apply { max = 100 }
    private val volumeRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val playOn = Ui.text(ctx, "", 15f, Ui.ACCENT_SOFT, Ui.MEDIUM).apply { gravity = Gravity.CENTER_VERTICAL }
    private val speakerList = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
    private val message = Ui.text(ctx, "", 14f, Ui.END).apply { gravity = Gravity.CENTER; visibility = View.GONE; setPadding(0, dp(8), 0, 0) }
    private val notConnected = Ui.text(ctx, "Spotify isn't connected yet. Connect it on the Ghost Server admin page, under Music — Spotify.", 16f, Ui.TEXT2)
        .apply { gravity = Gravity.CENTER; setPadding(dp(8), dp(30), dp(8), dp(30)) }
    private val playerBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
    private val searchBox = EditText(ctx)
    private val results = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private lateinit var play: FrameLayout
    private lateinit var shuffle: FrameLayout
    private var dragging = false
    private var searchSeq = 0
    private var pendingPlay: JSONObject? = null
    private val listener: (MusicState) -> Unit = { show(it) }

    init { build() }

    private fun build() {
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Ui.icon(ctx, R.drawable.ic_music, if (page) 26 else 20, if (page) GalaxyCards.GREEN else Ui.ACCENT))
        head.addView(Ui.text(ctx, if (page) "Spotify" else "Music", if (page) 24f else 18f, Ui.TEXT, Ui.MEDIUM).apply { setPadding(dp(10), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        close?.let { head.addView(Ui.iconButton(ctx, R.drawable.ic_close, "Close", 44, Ui.SURFACE2, Ui.TEXT2, border = false, onClick = it)) }

        // ── now playing ──
        val artBox = FrameLayout(ctx).apply {
            background = Ui.round(Ui.ON_BG, dp(22).toFloat())
            clipToOutline = true; outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            addView(note, FrameLayout.LayoutParams(dp(54), dp(54), Gravity.CENTER))
            addView(art, FrameLayout.LayoutParams(-1, -1))
        }
        playerBox.addView(artBox, LinearLayout.LayoutParams(dp(artSize), dp(artSize)).apply { topMargin = dp(10) })
        playerBox.addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        playerBox.addView(sub, LinearLayout.LayoutParams(-1, -2))
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                if (fromUser) pos.text = Music.mmss((MusicLive.state.item?.durationMs ?: 0) * p / 1000)
            }
            override fun onStartTrackingTouch(s: SeekBar) { dragging = true }
            override fun onStopTrackingTouch(s: SeekBar) {
                dragging = false
                val st = MusicLive.state
                val to = (st.item?.durationMs ?: 0) * s.progress / 1000
                MusicLive.set(st.copy(progressMs = to, fetchedAt = SystemClock.elapsedRealtime()))
                MusicLive.control(ctx, JSONObject().put("action", "seek").put("position_ms", to), ::say)
            }
        })
        playerBox.addView(seek, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        val times = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(16), 0, dp(16), 0) }
        times.addView(pos, LinearLayout.LayoutParams(0, -2, 1f)); times.addView(len)
        playerBox.addView(times, LinearLayout.LayoutParams(-1, -2))

        val controls = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        shuffle = small(R.drawable.ic_m_shuffle, "Shuffle") { act("shuffle") }
        controls.addView(shuffle)
        controls.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        controls.addView(small(R.drawable.ic_prev, "Previous song") { act("previous") })
        play = Ui.iconButton(ctx, R.drawable.ic_play, "Play", 64, Ui.ACCENT, Color.parseColor("#1A1430"), border = false) { toggle() }
        controls.addView(play, LinearLayout.LayoutParams(dp(64), dp(64)).apply { leftMargin = dp(14); rightMargin = dp(14) })
        controls.addView(small(R.drawable.ic_next, "Next song") { act("next") })
        controls.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        controls.addView(small(R.drawable.ic_m_speaker, "Play on another speaker") { toggleSpeakers() })
        playerBox.addView(controls, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        volumeRow.addView(Ui.icon(ctx, R.drawable.ic_vol_down, 20, Ui.DIM))
        volumeRow.addView(volume, LinearLayout.LayoutParams(0, -2, 1f))
        volumeRow.addView(Ui.icon(ctx, R.drawable.ic_vol_up, 20, Ui.DIM))
        volume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {}
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {
                MusicLive.control(ctx, JSONObject().put("action", "volume").put("volume", s.progress)
                    .put("device_id", MusicLive.state.device?.id ?: ""), ::say)
            }
        })
        playerBox.addView(volumeRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        val playOnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            background = Ui.round(Ui.SURFACE2, dp(20).toFloat()); setPadding(dp(16), dp(10), dp(16), dp(10))
            isClickable = true; contentDescription = "Choose a speaker"; setOnClickListener { toggleSpeakers() }
            addView(Ui.icon(ctx, R.drawable.ic_m_speaker, 18, Ui.ACCENT_SOFT))
            addView(playOn.apply { setPadding(dp(8), 0, 0, 0) })
        }
        playerBox.addView(playOnRow, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12) })
        playerBox.addView(speakerList, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        playerBox.addView(message, LinearLayout.LayoutParams(-1, -2))

        // ── search & playlists ──
        searchBox.apply {
            hint = "Search songs, artists, albums, playlists"
            setHintTextColor(Ui.FAINT); setTextColor(Ui.TEXT); textSize = 16f; isSingleLine = true
            background = Ui.round(Ui.SURFACE2, dp(22).toFloat()); setPadding(dp(18), dp(12), dp(18), dp(12))
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, id, ev ->
                if (id == EditorInfo.IME_ACTION_SEARCH || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { search(text.toString()); hideKeyboard(); true } else false
            }
        }
        notConnected.visibility = View.GONE
        if (wide) {
            val left = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, dp(28), 0); addView(playerBox); addView(notConnected) }
            val right = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL; addView(searchBox, LinearLayout.LayoutParams(-1, -2))
                addView(ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(results) }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6) })
            }
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(26), dp(30), dp(26), dp(34))      // clear of the page dots
                addView(head)
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(left) }, LinearLayout.LayoutParams(0, -1, 2f))
                    addView(right, LinearLayout.LayoutParams(0, -1, 3f))
                }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(10) })
            }, LayoutParams(-1, -1))
        } else addView(ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(14), dp(20), dp(20))
                addView(head); addView(playerBox); addView(notConnected)
                addView(searchBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
                addView(results, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            })
        }, LayoutParams(-1, if (page) -1 else -2))
        if (page) setBackgroundColor(GalaxyHome.SKY)
        else background = Ui.round(Color.parseColor("#F20C0B12"), dp(28).toFloat(), Ui.LINE, dp(1))
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); MusicLive.watch(ctx, listener) }
    override fun onDetachedFromWindow() { ui.removeCallbacksAndMessages(null); MusicLive.unwatch(listener); super.onDetachedFromWindow() }
    /** A page that's kept but not showing does nothing until it's looked at. */
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) { ui.removeCallbacks(tick); return }
        MusicLive.refresh(); tick.run()
        if (searchBox.text.isBlank()) loadPlaylists()
    }

    private fun small(res: Int, label: String, onClick: () -> Unit) =
        Ui.iconButton(ctx, res, label, 48, Ui.SURFACE2, Ui.TEXT2, border = false, onClick = onClick)

    private fun act(action: String) = MusicLive.control(ctx, JSONObject().put("action", action), ::say)

    private fun toggle() {
        val st = MusicLive.state
        MusicLive.control(ctx, JSONObject().put("action", if (st.playing) "pause" else "resume"), ::say)
        MusicLive.set(st.copy(playing = !st.playing, progressMs = st.progressAt(SystemClock.elapsedRealtime()),
            fetchedAt = SystemClock.elapsedRealtime()))
    }

    private fun say(text: String) {
        message.text = text; message.visibility = View.VISIBLE
        if (text.contains("pick one", true) || text.contains("speaker", true)) openSpeakers()
        ui.removeCallbacks(hideMessage); ui.postDelayed(hideMessage, 6000)
    }
    private val hideMessage = Runnable { message.visibility = View.GONE }

    private fun show(st: MusicState) {
        playerBox.visibility = if (st.connected) View.VISIBLE else View.GONE
        notConnected.visibility = if (st.connected) View.GONE else View.VISIBLE
        searchBox.visibility = if (st.connected) View.VISIBLE else View.GONE
        val item = st.item
        title.text = item?.title ?: "Nothing playing"
        sub.text = item?.subtitle ?: "Search below, or pick one of your playlists"
        MusicArt.into(art, item?.art ?: "", note)
        len.text = Music.mmss(item?.durationMs ?: 0)
        (play.getChildAt(0) as? ImageView)?.setImageResource(if (st.playing) R.drawable.ic_pause else R.drawable.ic_play)
        play.contentDescription = if (st.playing) "Pause" else "Play"
        shuffle.background = Ui.round(if (st.shuffle) Ui.ON_BG else Ui.SURFACE2, dp(24).toFloat())
        (shuffle.getChildAt(0) as? ImageView)?.imageTintList = android.content.res.ColorStateList.valueOf(if (st.shuffle) Ui.ACCENT else Ui.TEXT2)
        playOn.text = st.device?.let { "Playing on ${it.name}" } ?: "Choose a speaker"
        val dev = st.device
        volumeRow.visibility = if (dev != null && dev.canVolume && dev.volume != null) View.VISIBLE else View.GONE
        if (dev?.volume != null) volume.progress = dev.volume
        tick.run()
    }

    private val tick = object : Runnable {
        override fun run() {
            val st = MusicLive.state
            val dur = st.item?.durationMs ?: 0
            val now = st.progressAt(SystemClock.elapsedRealtime())
            if (!dragging) {
                seek.progress = if (dur > 0) (now * 1000 / dur).toInt() else 0
                pos.text = Music.mmss(now)
            }
            ui.removeCallbacks(this)
            if (st.playing && isShown) ui.postDelayed(this, 500)
        }
    }

    // ── speakers ──
    private fun toggleSpeakers() { if (speakerList.visibility == View.VISIBLE) speakerList.visibility = View.GONE else openSpeakers() }

    private fun openSpeakers() {
        speakerList.visibility = View.VISIBLE
        speakerList.removeAllViews()
        speakerList.addView(Ui.text(ctx, "Looking for speakers…", 14f, Ui.DIM).apply { setPadding(dp(6), dp(8), 0, dp(8)) })
        MusicLive.background({ Music.speakers(ServerApi(ctx).musicDevices()) }) { r ->
            speakerList.removeAllViews()
            r.onFailure { speakerList.addView(Ui.text(ctx, MusicLive.friendly(it), 14f, Ui.END)) }
            val list = r.getOrNull() ?: return@background
            val here = MusicLive.hereNames(ctx)
            list.forEach { s -> speakerList.addView(speakerRow(s.name, Music.speakerKind(s.type) + if (Music.isHere(s, here)) " · this device" else "", s.active) { moveTo(s) }) }
            if (list.none { Music.isHere(it, here) }) {
                speakerList.addView(speakerRow("This device", "Opens Spotify here for a moment so it can join", false) { wakeSpotifyHere() })
            }
            if (list.isEmpty()) speakerList.addView(Ui.text(ctx, "No speakers found. Open Spotify on a device, or make sure your Echos are linked to Spotify in the Alexa app.", 13f, Ui.DIM)
                .apply { setPadding(dp(6), dp(8), dp(6), 0) })
        }
    }

    private fun speakerRow(name: String, detail: String, active: Boolean, onClick: () -> Unit) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = Ui.round(if (active) Ui.ON_BG else Ui.SURFACE, dp(16).toFloat(), if (active) Ui.ACCENT else Ui.LINE, dp(1))
        setPadding(dp(14), dp(10), dp(14), dp(10)); isClickable = true; contentDescription = "Play on $name"
        setOnClickListener { onClick() }
        addView(Ui.icon(ctx, R.drawable.ic_m_speaker, 22, if (active) Ui.ACCENT else Ui.TEXT2))
        val words = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        words.addView(Ui.text(ctx, name, 16f, Ui.TEXT, Ui.MEDIUM))
        if (detail.isNotBlank()) words.addView(Ui.text(ctx, detail, 12f, Ui.DIM).apply { setPadding(0, dp(2), 0, 0) })
        addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        if (active) addView(Ui.icon(ctx, R.drawable.ic_check, 20, Ui.ACCENT))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }
    }

    private fun moveTo(s: Speaker) {
        val waiting = pendingPlay
        pendingPlay = null
        val body = if (waiting != null) waiting.put("device_id", s.id) else JSONObject().put("action", "transfer").put("device_id", s.id)
        MusicLive.control(ctx, body, ::say)
        speakerList.visibility = View.GONE
        playOn.text = "Playing on ${s.name}"
    }

    /** This phone/tablet only appears to Spotify while its app runs: start it, come straight back, then move here. */
    private fun wakeSpotifyHere() {
        val launch = ctx.packageManager.getLaunchIntentForPackage("com.spotify.music")
        if (launch == null) { say("Spotify isn't installed on this device."); return }
        try { ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { say("Couldn't open Spotify here."); return }
        val back = Intent(ctx, ctx.javaClass).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NEW_TASK)
        ui.postDelayed({ try { ctx.startActivity(back) } catch (_: Exception) {} }, 2500)
        var tries = 0
        val here = MusicLive.hereNames(ctx)
        val look = object : Runnable {
            override fun run() {
                MusicLive.background({ Music.speakers(ServerApi(ctx).musicDevices()) }) { r ->
                    val mine = r.getOrNull()?.firstOrNull { Music.isHere(it, here) }
                    when {
                        mine != null -> moveTo(mine)
                        ++tries < 8 -> ui.postDelayed(this, 1500)
                        else -> say("Spotify didn't show this device yet. Try again in a moment.")
                    }
                }
            }
        }
        ui.postDelayed(look, 3000)
    }

    // ── search & playlists ──
    private fun loadPlaylists() {
        val seq = ++searchSeq
        MusicLive.background({ Music.playlists(ServerApi(ctx).musicPlaylists()) }) { r ->
            if (seq != searchSeq) return@background
            results.removeAllViews()
            val list = r.getOrNull().orEmpty()
            if (list.isNotEmpty()) section("Your playlists", list)
        }
    }

    private fun search(q: String) {
        if (q.isBlank()) { loadPlaylists(); return }
        val seq = ++searchSeq
        results.removeAllViews()
        results.addView(Ui.text(ctx, "Searching…", 14f, Ui.DIM).apply { setPadding(dp(6), dp(10), 0, 0) })
        MusicLive.background({ Music.results(ServerApi(ctx).musicSearch(q)) }) { r ->
            if (seq != searchSeq) return@background
            results.removeAllViews()
            r.onFailure { results.addView(Ui.text(ctx, MusicLive.friendly(it), 14f, Ui.END)) }
            val found = r.getOrNull() ?: return@background
            if (found.isEmpty) results.addView(Ui.text(ctx, "Nothing found for “$q”.", 14f, Ui.DIM).apply { setPadding(dp(6), dp(10), 0, 0) })
            if (found.tracks.isNotEmpty()) section("Songs", found.tracks)
            if (found.artists.isNotEmpty()) section("Artists", found.artists)
            if (found.albums.isNotEmpty()) section("Albums", found.albums)
            if (found.playlists.isNotEmpty()) section("Playlists", found.playlists)
        }
    }

    private fun section(name: String, items: List<MusicItem>) {
        results.addView(Ui.text(ctx, name.uppercase(), 12f, Ui.FAINT, Ui.MEDIUM).apply { setPadding(dp(6), dp(14), 0, dp(6)) })
        if (!page || items.all { it.kind == "track" }) { items.forEach { results.addView(row(it)) }; return }
        val across = if (wide) 4 else 3
        items.chunked(across).forEach { line -> results.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            for (k in 0 until across) addView(line.getOrNull(k)?.let { cover(it) } ?: View(ctx), LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, -2)) }
    }

    /** A playlist, album or artist as its picture. */
    private fun cover(item: MusicItem) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(6), dp(6), dp(6), dp(10)); isClickable = true; isFocusable = true
        contentDescription = "Play ${item.title}"
        val img = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        addView(object : FrameLayout(ctx) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)          // square, whatever the width
        }.apply {
            background = Ui.round(Ui.ON_BG, dp(14).toFloat()); clipToOutline = true; outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            addView(img, FrameLayout.LayoutParams(-1, -1))
        }, LinearLayout.LayoutParams(-1, -2))
        MusicArt.into(img, item.art)
        addView(Ui.text(ctx, item.title, 14f, Ui.TEXT, Ui.MEDIUM).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(2), dp(8), 0, 0) })
        setOnClickListener { playItem(item) }
    }

    private fun row(item: MusicItem) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(6), dp(6), dp(6), dp(6)); isClickable = true
        background = Ui.round(Color.TRANSPARENT, dp(12).toFloat())
        contentDescription = "Play ${item.title}"
        val img = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val box = FrameLayout(ctx).apply {
            background = Ui.round(Ui.ON_BG, dp(if (item.kind == "artist") 24 else 8).toFloat())
            clipToOutline = true; outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            addView(img, FrameLayout.LayoutParams(-1, -1))
        }
        MusicArt.into(img, item.art)
        addView(box, LinearLayout.LayoutParams(dp(48), dp(48)))
        val words = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
        words.addView(Ui.text(ctx, item.title, 15f, Ui.TEXT, Ui.MEDIUM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        val detail = listOf(Music.kindLabel(item.kind), item.subtitle).filter { it.isNotBlank() }.joinToString(" · ")
        words.addView(Ui.text(ctx, detail, 12f, Ui.DIM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(2), 0, 0) })
        addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        addView(Ui.icon(ctx, R.drawable.ic_play, 20, Ui.ACCENT_SOFT))
        setOnClickListener { playItem(item) }
    }

    private fun playItem(item: MusicItem) {
        val body = JSONObject().put("action", "play").put("uri", item.uri)
        val dev = MusicLive.state.device
        if (dev != null) body.put("device_id", dev.id)
        MusicLive.control(ctx, body) { err ->
            // Nothing is active: remember the choice and ask where to play it.
            if (err.contains("pick one", true)) { pendingPlay = body; say("Where should it play? Pick a speaker.") } else say(err)
        }
        title.text = item.title; sub.text = item.subtitle
        MusicArt.into(art, item.art, note)
    }

    private fun hideKeyboard() {
        (ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(searchBox.windowToken, 0)
    }
}
