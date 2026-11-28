package com.adam.ghosttablet

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Ghost's look (approved on the canvas, 24 Nov 2026): pure black ground, amber accent,
 * deeper orange for camera alerts. Sora/Inter in the mockups → the system's
 * light/regular sans here, so no font files ship with the app.
 */
object Ui {
    val BG = Color.parseColor("#000000")
    val SURFACE = Color.parseColor("#0E0E11")
    val SURFACE2 = Color.parseColor("#17171C")
    val LINE = Color.parseColor("#1F1F25")
    val TEXT = Color.parseColor("#F2F2F5")
    val TEXT2 = Color.parseColor("#C8C8D0")
    val DIM = Color.parseColor("#A8A8B3")
    val FAINT = Color.parseColor("#8E8E99")
    val ACCENT = Color.parseColor("#FFB347")
    val ACCENT_SOFT = Color.parseColor("#FFC77A")
    val ON_BG = Color.parseColor("#2B1E0C")
    val OK = Color.parseColor("#6FDDB0")
    val AMBER = Color.parseColor("#FF9457")
    val SUN = Color.parseColor("#FFD46B")
    val END = Color.parseColor("#FF8F7A")
    val RAIN = Color.parseColor("#9CC8FF")

    val LIGHT: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    val THIN: Typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    val REGULAR: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    fun dp(ctx: Context, v: Number) = (v.toFloat() * ctx.resources.displayMetrics.density).toInt()

    fun round(color: Int, radiusPx: Float, stroke: Int = 0, strokePx: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = radiusPx
        if (strokePx > 0) setStroke(strokePx, stroke)
    }

    fun card(ctx: Context, radius: Int = 20, color: Int = SURFACE) =
        round(color, dp(ctx, radius).toFloat(), LINE, dp(ctx, 1))

    fun text(ctx: Context, s: String, size: Float, color: Int = TEXT, face: Typeface = REGULAR) = TextView(ctx).apply {
        text = s; textSize = size; setTextColor(color); typeface = face; includeFontPadding = false
        setLineSpacing(0f, 1.15f)
    }

    fun icon(ctx: Context, res: Int, sizeDp: Int, tint: Int? = null) = ImageView(ctx).apply {
        setImageResource(res)
        if (tint != null) imageTintList = ColorStateList.valueOf(tint)
        layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Round icon button (≥44dp touch target) with a spoken label for accessibility. */
    fun iconButton(ctx: Context, res: Int, label: String, sizeDp: Int = 44, bg: Int = SURFACE, tint: Int = DIM,
                   border: Boolean = true, onClick: () -> Unit) = FrameLayout(ctx).apply {
        background = if (border) round(bg, dp(ctx, sizeDp / 2f).toFloat(), LINE, dp(ctx, 1)) else round(bg, dp(ctx, sizeDp / 2f).toFloat())
        contentDescription = label
        isClickable = true; isFocusable = true
        setOnClickListener { onClick() }
        addView(icon(ctx, res, (sizeDp * 0.45f).toInt().coerceAtLeast(18), tint),
            FrameLayout.LayoutParams(dp(ctx, (sizeDp * 0.45f).toInt().coerceAtLeast(18)),
                dp(ctx, (sizeDp * 0.45f).toInt().coerceAtLeast(18)), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
    }

    /** Small rounded label, e.g. "● Home · connected". */
    fun chip(ctx: Context, s: String, dot: Int? = null) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = round(SURFACE, dp(ctx, 14).toFloat(), LINE, dp(ctx, 1))
        setPadding(dp(ctx, 12), 0, dp(ctx, 12), 0)
        minimumHeight = dp(ctx, 28)
        if (dot != null) addView(View(ctx).apply { background = round(dot, dp(ctx, 4).toFloat()) },
            LinearLayout.LayoutParams(dp(ctx, 7), dp(ctx, 7)).apply { rightMargin = dp(ctx, 6) })
        addView(text(ctx, s, 12f, Color.parseColor("#CFC9E6")))
    }

    // ── weather ──────────────────────────────────────────────────────────────
    /** WMO weather code (+ day/night) → the animated sky to show. */
    fun sky(code: Int, isDay: Boolean): String = when (code) {
        in 95..99 -> "storm"
        in 51..67, in 80..82 -> "rain"
        in 71..77, in 85..86 -> "cloudy"
        2, 3, 45, 48 -> if (isDay) "cloudy" else "night"
        else -> if (isDay) "clear" else "night"
    }

    fun weatherIcon(code: Int): Int = when (code) {
        0 -> R.drawable.ic_wx_sun
        1, 2 -> R.drawable.ic_wx_partly
        in 95..99 -> R.drawable.ic_wx_storm
        in 51..67, in 80..82 -> R.drawable.ic_wx_rain
        else -> R.drawable.ic_wx_cloud
    }

    /** Icon for a Home Assistant tile, from its domain and name. */
    fun tileIcon(entityId: String, name: String): Int {
        val d = entityId.substringBefore('.')
        val n = name.lowercase()
        return when {
            d == "lock" -> R.drawable.ic_lock
            d == "climate" || "heat" in n || "aircon" in n || "thermo" in n -> R.drawable.ic_thermo
            d == "media_player" || "tv" in n -> R.drawable.ic_tv
            d == "fan" || "fan" in n -> R.drawable.ic_fan
            d == "scene" || d == "script" -> R.drawable.ic_scene
            d == "camera" -> R.drawable.ic_camera
            "porch" in n || "garden" in n || "outside" in n || "front" in n || "yard" in n -> R.drawable.ic_house
            d == "light" -> R.drawable.ic_bulb
            else -> R.drawable.ic_power
        }
    }
}

/**
 * Canvas fallback for tiny views and unavailable 3D contexts. The eyes blink; the mouth
 * smiles when idle, makes a small "o" while thinking, and opens and closes with
 * Ghost's voice while speaking. Pulses gently with the mic or voice level.
 */
class LegacyGhostFace(ctx: Context) : BudgetAnimationView(ctx) {
    var state = "idle"
        set(v) { field = v; invalidate() }
    var level = 0f
        set(v) { field = field * 0.55f + v.coerceIn(0f, 1f) * 0.45f; invalidate() }
    /** false = just the orb and face, no outer glow rings (small sizes). */
    var rings = true
    /** false = never wear the seasonal hat / ears (e.g. a tiny icon) */
    var dressUp = true

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val t0 = System.currentTimeMillis()
    private val face = Color.parseColor("#0B0A12")

    override fun onDraw(c: Canvas) {
        val t = (System.currentTimeMillis() - t0) / 1000f
        val cx = width / 2f
        // seasonal hat / ears: make room above Ghost
        val acc = if (dressUp) GhostStyle.accessory(context, Season.accessory()) else "none"
        val tall = when (acc) { "witch_hat", "party_hat", "bunny_ears", "santa_hat" -> true; else -> false }
        val sz = min(width, height).toFloat()
        val cy = height / 2f + (if (tall) sz * (if (rings) 0.11f else 0.18f) else 0f)
        val base = sz * (if (rings) (if (tall) 0.27f else 0.30f) else (if (tall) 0.30f else if (acc != "none") 0.40f else 0.46f))
        val edge = min(sz / 2f, min(cy, height - cy)) - 1f       // never draw past the view (it gets clipped)
        val breathe = 1f + sin(t * 1.6f) * 0.015f
        val r = base * breathe * (1f + level * 0.10f)

        val listening = state == "listening" || state == "speaking"
        if (rings) {
            p.shader = null
            p.color = Color.argb(if (listening) 34 else 20, 184, 166, 255)
            c.drawCircle(cx, cy, min(edge, r * 1.30f + level * r * 0.12f), p)
            p.color = Color.argb(if (listening) 18 else 10, 184, 166, 255)
            c.drawCircle(cx, cy, min(edge, r * 1.60f + level * r * 0.2f), p)
        }
        // body: lit from the top left
        val (hi, mid, lo, deep) = when (state) {
            "speaking" -> listOf("#F1ECFF", "#C4B5FF", "#6A53DB", "#2A1E66")
            "thinking", "connecting" -> listOf("#DCD3FF", "#A895F5", "#4E3BB5", "#1E1650")
            else -> listOf("#E6DEFF", "#B8A6FF", "#5B45C9", "#241A57")
        }.map { Color.parseColor(it) }.let { normal -> if (state == "idle") Season.orb() ?: normal else normal }
        p.color = Color.WHITE                                   // full opacity — the glow colour above was see-through
        p.shader = RadialGradient(cx - r * 0.24f, cy - r * 0.36f, r * 1.45f,
            intArrayOf(hi, mid, lo, deep), floatArrayOf(0f, 0.34f, 0.72f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, p)
        p.shader = null

        // eyes (blink every ~4.6 s, plus a quick double-blink now and then)
        p.color = face
        val phase = t % 4.6f
        val blink = when {
            phase in 4.30f..4.42f -> 0.12f
            (t % 13f) in 6.0f..6.10f -> 0.15f
            else -> 1f
        }
        val ew = r * 0.21f
        val eh = r * 0.29f * blink
        val ex = r * 0.29f
        val ey = cy - r * 0.10f
        c.drawRoundRect(RectF(cx - ex - ew / 2, ey - eh / 2, cx - ex + ew / 2, ey + eh / 2), ew / 2, ew / 2, p)
        c.drawRoundRect(RectF(cx + ex - ew / 2, ey - eh / 2, cx + ex + ew / 2, ey + eh / 2), ew / 2, ew / 2, p)

        // mouth
        val my = cy + r * 0.30f
        when (state) {
            "speaking" -> {
                val open = level.coerceIn(0f, 1f)
                val mw = r * 0.26f
                val mh = r * 0.22f * open
                c.drawRoundRect(RectF(cx - mw / 2, my - mh * 0.3f, cx + mw / 2, my + mh * 0.7f), mw / 2, mh / 2, p)
            }
            "thinking", "connecting" -> c.drawCircle(cx, my + r * 0.03f, r * 0.07f, p)
            "listening" -> {
                stroke.color = face; stroke.strokeWidth = r * 0.065f
                c.drawLine(cx - r * 0.12f, my + r * 0.02f, cx + r * 0.12f, my + r * 0.02f, stroke)
            }
            else -> {                                        // a gentle smile
                stroke.color = face; stroke.strokeWidth = r * 0.07f
                val w = r * 0.21f
                c.drawArc(RectF(cx - w, my - w * 0.85f, cx + w, my + w * 0.55f), 25f, 130f, false, stroke)
            }
        }
        if (acc != "none") Season.drawAccessory(c, cx, cy, r, t, acc)
        if (state == "thinking" || state == "connecting") {
            stroke.color = Ui.ACCENT; stroke.strokeWidth = r * 0.045f
            val a = (t * 240f) % 360f
            val rr = min(edge - stroke.strokeWidth, r * 1.18f)
            c.drawArc(RectF(cx - rr, cy - rr, cx + rr, cy + rr), a, 70f, false, stroke)
        }
        nextFrame(AnimationBudget.delay(state in setOf("speaking","listening","thinking","connecting","processing"),
            sleeping=state in setOf("sleeping","muted","asleep"),saving=powerSaving()))
    }
}

/**
 * The tablet's live sky: sun with turning rays, drifting clouds, rain, a lightning
 * flash, or stars and a moon at night — following the real weather.
 */
class WeatherSky(ctx: Context) : BudgetAnimationView(ctx) {
    var kind = "clear"
        set(v) { field = v; invalidate() }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val t0 = System.currentTimeMillis()
    private val clip = Path()

    private fun grad(a: String, b: String, cc: String) = intArrayOf(Color.parseColor(a), Color.parseColor(b), Color.parseColor(cc))

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val t = (System.currentTimeMillis() - t0) / 1000f
        val d = resources.displayMetrics.density
        clip.reset(); clip.addRoundRect(RectF(0f, 0f, w, h), 26 * d, 26 * d, Path.Direction.CW)
        c.save(); c.clipPath(clip)

        val colors = when (kind) {
            "cloudy" -> grad("#3A4256", "#59627A", "#7C849A")
            "rain" -> grad("#222B3D", "#35415A", "#4A5670")
            "storm" -> grad("#15182A", "#262B45", "#363C5C")
            "night" -> grad("#0A0F2A", "#18204A", "#26306A")
            else -> grad("#2D5BA8", "#4E86CF", "#8FB6E6")
        }
        p.shader = LinearGradient(0f, 0f, w * 0.5f, h, colors, floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null

        val sx = w - 92 * d; val sy = 88 * d
        when (kind) {
            "clear" -> {
                val glow = 0.55f + 0.35f * (0.5f + 0.5f * sin(t * 2 * PI.toFloat() / 6f))
                p.shader = RadialGradient(sx, sy, 95 * d, intArrayOf(Color.argb((glow * 110).toInt(), 255, 212, 107), Color.TRANSPARENT),
                    null, Shader.TileMode.CLAMP)
                c.drawCircle(sx, sy, 95 * d, p); p.shader = null
                line.color = Ui.SUN; line.strokeWidth = 5 * d
                val rot = t * 2 * PI.toFloat() / 40f
                for (i in 0 until 8) {
                    val a = rot + i * PI.toFloat() / 4f
                    c.drawLine(sx + cos(a) * 44 * d, sy + sin(a) * 44 * d, sx + cos(a) * 58 * d, sy + sin(a) * 58 * d, line)
                }
                p.color = Ui.SUN; c.drawCircle(sx, sy, 30 * d, p)
            }
            "night" -> {
                val stars = floatArrayOf(40f, 30f, 120f, 70f, 200f, 26f, 80f, 120f, 260f, 96f, 320f, 40f, 170f, 140f)
                for (i in stars.indices step 2) {
                    val a = 0.25f + 0.75f * (0.5f + 0.5f * sin(t * 2.1f + i))
                    p.color = Color.argb((a * 255).toInt(), 255, 255, 255)
                    c.drawCircle(stars[i] * d, stars[i + 1] * d, (if (i % 4 == 0) 2f else 1.5f) * d, p)
                }
                p.shader = RadialGradient(sx + 10 * d, sy - 6 * d, 46 * d,
                    intArrayOf(Color.parseColor("#F4F1FF"), Color.parseColor("#CFC7F2"), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.6f, 0.75f), Shader.TileMode.CLAMP)
                c.drawCircle(sx, sy, 46 * d, p); p.shader = null
            }
        }
        if (kind == "cloudy" || kind == "rain" || kind == "storm") {
            val cloud = if (kind == "cloudy") Color.parseColor("#E6E9F2") else Color.parseColor("#7D869E")
            val drift = sin(t * 2 * PI.toFloat() / 28f) * 30 * d
            val drift2 = -sin(t * 2 * PI.toFloat() / 36f) * 24 * d
            p.color = cloud
            c.drawRoundRect(RectF(w - 230 * d + drift, 34 * d, w - 60 * d + drift, 98 * d), 32 * d, 32 * d, p)
            c.drawRoundRect(RectF(w - 200 * d + drift, 12 * d, w - 110 * d + drift, 88 * d), 45 * d, 45 * d, p)
            p.alpha = 180
            c.drawRoundRect(RectF(w - 320 * d + drift2, 70 * d, w - 190 * d + drift2, 116 * d), 23 * d, 23 * d, p)
            p.alpha = 255
        }
        if (kind == "rain" || kind == "storm") {
            line.color = Ui.RAIN; line.strokeWidth = 2 * d
            for (i in 0 until 22) {
                val x = (14 + i * 19) * d
                if (x > w) break
                val ph = ((t + i * 0.37f) % 1.1f) / 1.1f
                val y = 80 * d + ph * (h * 0.55f)
                line.alpha = (220 * (1f - ph)).toInt()
                c.drawLine(x, y, x - 2 * d, y + 14 * d, line)
            }
            line.alpha = 255
        }
        if (kind == "storm") {
            val ph = t % 7f
            val flash = when { ph in 6.50f..6.58f -> 0.8f; ph in 6.66f..6.72f -> 0.55f; else -> 0f }
            if (flash > 0f) { p.color = Color.argb((flash * 200).toInt(), 233, 228, 255); c.drawRect(0f, 0f, w, h, p) }
        }
        c.restore()
        nextFrame(if(powerSaving())100L else 50L)
    }
}

/**
 * Lays its child out at a full-size tablet canvas (1280×800 dp landscape, 800×1280
 * portrait) and shrinks it evenly to fit smaller screens — so a smaller tablet shows
 * the same hub, just smaller, instead of squashing buttons and cards. On screens at
 * least that big it does nothing.
 */
class FitFrame(ctx: Context) : android.widget.FrameLayout(ctx) {
    private var s = 1f
    var scaleToCanvas=true
        set(value){if(field!=value){field=value;requestLayout()}}

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val d = resources.displayMetrics.density
        val (dw, dh) = if (w >= h) 1280f to 800f else 800f to 1280f
        s = if(scaleToCanvas)minOf(1f, w / (dw * d), h / (dh * d)).coerceAtLeast(0.5f) else 1f
        val cw = (w / s).toInt(); val ch = (h / s).toInt()
        for (i in 0 until childCount) getChildAt(i).measure(
            MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY))
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            c.layout(0, 0, c.measuredWidth, c.measuredHeight)
            c.pivotX = 0f; c.pivotY = 0f
            c.scaleX = s; c.scaleY = s
        }
    }
}



