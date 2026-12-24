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
    /** The Galaxy colours, or the black and amber ones that go with the classic home screen. */
    @Volatile var galaxy = true
    private class Shade(stars: String, classic: String) {
        private val stars = Color.parseColor(stars)
        private val classic = Color.parseColor(classic)
        val now get() = if (galaxy) stars else classic
    }
    private val bg = Shade("#04050F", "#000000")
    val BG get() = bg.now
    private val surface = Shade("#0F1020", "#0E0E11")
    val SURFACE get() = surface.now
    private val surface2 = Shade("#191A30", "#17171C")
    val SURFACE2 get() = surface2.now
    private val line = Shade("#272940", "#1F1F25")
    val LINE get() = line.now
    private val text = Shade("#FFFFFF", "#F2F2F5")
    val TEXT get() = text.now
    private val text2 = Shade("#C6C8E0", "#C8C8D0")
    val TEXT2 get() = text2.now
    private val dim = Shade("#A9ACC8", "#A8A8B3")
    val DIM get() = dim.now
    private val faint = Shade("#8F92B0", "#8E8E99")
    val FAINT get() = faint.now
    private val accent = Shade("#8E7BFF", "#FFB347")
    val ACCENT get() = accent.now
    private val accent_soft = Shade("#B9A6FF", "#FFC77A")
    val ACCENT_SOFT get() = accent_soft.now
    private val on_bg = Shade("#201C46", "#2B1E0C")
    val ON_BG get() = on_bg.now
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

    /** The name of a page, at the top of it. */
    fun heading(ctx: Context, s: String) = if (galaxy) text(ctx, s, 38f, TEXT, MEDIUM).apply { letterSpacing = -.04f } else text(ctx, s, 30f, TEXT, LIGHT)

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



