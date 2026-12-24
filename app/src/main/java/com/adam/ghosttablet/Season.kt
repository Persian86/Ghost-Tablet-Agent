package com.adam.ghosttablet

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.View
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Seasonal themes. Ghost Server decides what today is (Halloween, Christmas, Easter, a family
 * birthday, or just the season) and sends {"type":"theme", ...}. This keeps the latest one, and
 * this phone's own switches: themes on/off and the falling effects on/off.
 */
object Season {
    private const val PREFS = "ghost_season"
    @Volatile private var cur = JSONObject()
    @Volatile private var onHere = true
    @Volatile private var effectsHere = true
    private val listeners = mutableListOf<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        cur = try { JSONObject(p.getString("theme", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        onHere = p.getBoolean("on", true)
        effectsHere = p.getBoolean("effects", true)
    }

    fun set(ctx: Context, t: JSONObject) {
        if (t.toString() == cur.toString()) return
        cur = t
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("theme", t.toString()).apply()
        changed()
    }

    fun enabled() = onHere
    fun effectsEnabled() = effectsHere
    fun setEnabled(ctx: Context, on: Boolean) {
        onHere = on; ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("on", on).apply(); changed()
    }
    fun setEffects(ctx: Context, on: Boolean) {
        effectsHere = on; ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("effects", on).apply(); changed()
    }

    fun watch(l: () -> Unit) { synchronized(listeners) { if (l !in listeners) listeners += l } }
    fun unwatch(l: () -> Unit) { synchronized(listeners) { listeners -= l } }
    private fun changed() {
        val ls = synchronized(listeners) { listeners.toList() }
        main.post { ls.forEach { try { it() } catch (_: Exception) { } } }
    }

    /** "" when there's no theme today (or themes are off on this phone). */
    fun id(): String = if (onHere) cur.optString("id") else ""
    fun active() = id().isNotEmpty()
    fun name() = if (active()) cur.optString("name") else ""
    fun emoji() = if (active()) cur.optString("emoji") else ""
    fun greeting() = if (active()) cur.optString("greeting") else ""
    /** a birthday greeting already has the name in it ("Happy birthday, Zoey") */
    fun greetingHasName() = id() == "birthday" && cur.optString("for").isNotBlank()
    fun accessory() = if (active()) cur.optString("accessory", "none") else "none"
    fun particles(): String =
        if (active() && effectsHere && cur.optBoolean("effects", true)) cur.optString("particles", "none") else "none"
    fun accent(fallback: Int): Int = colour(cur.optString("accent"), fallback)
    fun soft(fallback: Int): Int = colour(cur.optString("soft"), fallback)
    /** Ghost's body colours for the idle orb: hi, mid, lo, deep — null = the normal purple */
    fun orb(): List<Int>? {
        if (!active()) return null
        val a = cur.optJSONArray("orb") ?: return null
        if (a.length() != 4) return null
        return try { (0 until 4).map { Color.parseColor(a.getString(it)) } } catch (_: Exception) { null }
    }
    private fun colour(s: String, fallback: Int) =
        if (!active() || s.isBlank()) fallback else try { Color.parseColor(s) } catch (_: Exception) { fallback }

    /** The greeting line: "Happy Halloween, Adam 🎃" on the day, else the normal one. */
    fun greet(normal: String, name: String): String {
        val g = greeting()
        if (g.isBlank()) return normal
        val who = if (greetingHasName() || name.isBlank()) "" else ", $name"
        return "$g$who ${emoji()}".trim()
    }

    // ── Ghost's accessory ─────────────────────────────────────────────────────────────
    private val ap = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    // shared little shapes (accessories and falling particles)
    fun heart(c: Canvas, x: Float, y: Float, s: Float, color: Int) {
        ap.color = color; ap.style = Paint.Style.FILL
        path.reset()
        path.moveTo(x, y + s * 0.9f)
        path.cubicTo(x - s * 1.4f, y - s * 0.1f, x - s * 0.6f, y - s * 1.1f, x, y - s * 0.35f)
        path.cubicTo(x + s * 0.6f, y - s * 1.1f, x + s * 1.4f, y - s * 0.1f, x, y + s * 0.9f)
        c.drawPath(path, ap)
    }
    fun clover(c: Canvas, x: Float, y: Float, s: Float, color: Int) {
        heart(c, x, y - s * 0.6f, s * 0.6f, color)
        c.save(); c.rotate(120f, x, y); heart(c, x, y - s * 0.6f, s * 0.6f, color); c.restore()
        c.save(); c.rotate(240f, x, y); heart(c, x, y - s * 0.6f, s * 0.6f, color); c.restore()
    }
    fun flower(c: Canvas, x: Float, y: Float, s: Float, petal: Int, middle: Int, t: Float) {
        ap.color = petal; ap.style = Paint.Style.FILL
        for (k in 0 until 5) {
            val a = Math.toRadians((k * 72.0) + t * 10)
            c.drawCircle(x + cos(a).toFloat() * s * 0.75f, y + sin(a).toFloat() * s * 0.75f, s * 0.55f, ap)
        }
        ap.color = middle; c.drawCircle(x, y, s * 0.42f, ap)
    }
}

/**
 * Something gently falling (or flying) across the screen for the season: bats at Halloween,
 * snow at Christmas, hearts, eggs, confetti, petals, leaves… Never takes touches — it sits on
 * top of the page purely to look at.
 */
class SeasonParticles(ctx: Context) : View(ctx) {
    private data class Bit(var x: Float, var y: Float, val speed: Float, val size: Float, val phase: Float, val colour: Int, val spin: Float)
    private val bits = mutableListOf<Bit>()
    private var made = ""
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rnd = java.util.Random()
    private var last = System.currentTimeMillis()
    private val t0 = last

    init { isClickable = false; isFocusable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    private fun palette(kind: String): IntArray = when (kind) {
        "bats" -> intArrayOf(Color.parseColor("#1A1326"), Color.parseColor("#2A1E3A"))
        "snow", "snow_light" -> intArrayOf(Color.argb(220, 255, 255, 255), Color.argb(160, 230, 236, 255))
        "hearts" -> intArrayOf(Color.parseColor("#FF6B9A"), Color.parseColor("#FFB3CB"), Color.parseColor("#C2386B"))
        "eggs" -> intArrayOf(Color.parseColor("#F9C9E6"), Color.parseColor("#BDE8C9"), Color.parseColor("#B5D9FF"), Color.parseColor("#FFE7A8"))
        "confetti" -> intArrayOf(Color.parseColor("#FFD46B"), Color.parseColor("#FF6B9A"), Color.parseColor("#6FB7FF"), Color.parseColor("#7EE0B5"), Color.parseColor("#B8A6FF"))
        "lanterns" -> intArrayOf(Color.parseColor("#E8505B"), Color.parseColor("#FF8A6B"))
        "clovers" -> intArrayOf(Color.parseColor("#3FBF6F"), Color.parseColor("#7BE3A4"))
        "petals" -> intArrayOf(Color.parseColor("#F9C9E6"), Color.parseColor("#FFE8F0"), Color.parseColor("#F7A8D8"))
        "leaves" -> intArrayOf(Color.parseColor("#E08A4B"), Color.parseColor("#C8602E"), Color.parseColor("#E8B04B"))
        "stars", "sparkles" -> intArrayOf(Color.parseColor("#FFE7A8"), Color.argb(200, 255, 255, 255))
        else -> intArrayOf(Color.WHITE)
    }

    private fun make(kind: String) {
        bits.clear(); made = "$kind:$width:$height"
        if (kind == "none" || width == 0) return
        val n = when (kind) { "snow" -> 34; "confetti" -> 30; "snow_light", "sparkles" -> 14; "bats" -> 7; "lanterns" -> 6; else -> 16 }
        val pal = palette(kind)
        val d = resources.displayMetrics.density
        repeat(n) {
            val size = d * when (kind) {
                "snow" -> 2f + rnd.nextFloat() * 3.5f; "snow_light" -> 1.5f + rnd.nextFloat() * 2f
                "bats" -> 10f + rnd.nextFloat() * 8f; "lanterns" -> 9f + rnd.nextFloat() * 5f
                "confetti" -> 3f + rnd.nextFloat() * 3f; "sparkles", "stars" -> 2f + rnd.nextFloat() * 3f
                else -> 6f + rnd.nextFloat() * 5f
            }
            bits += Bit(rnd.nextFloat() * width, rnd.nextFloat() * height,
                d * (if (kind == "bats") 40f + rnd.nextFloat() * 30f else if (kind == "lanterns") 14f + rnd.nextFloat() * 10f else 18f + rnd.nextFloat() * 34f),
                size, rnd.nextFloat() * 6.28f, pal[rnd.nextInt(pal.size)], (rnd.nextFloat() - 0.5f) * 120f)
        }
    }

    override fun onDraw(c: Canvas) {
        val kind = Season.particles()
        if ("$kind:$width:$height" != made) make(kind)
        val now = System.currentTimeMillis()
        val dt = min(0.1f, (now - last) / 1000f); last = now
        val t = (now - t0) / 1000f
        if (bits.isEmpty()) { postInvalidateDelayed(2000); return }   // checks again now and then (theme may change)
        for (b in bits) {
            when (kind) {
                "bats" -> {                                               // fly across, bobbing
                    b.x += b.speed * dt
                    if (b.x > width + b.size * 3) { b.x = -b.size * 3; b.y = rnd.nextFloat() * height * 0.6f }
                    bat(c, b.x, b.y + sin(t * 2f + b.phase) * b.size, b.size, b.colour, t * 14f + b.phase)
                }
                "lanterns", "sparkles", "stars" -> {                      // rise / twinkle gently
                    b.y -= b.speed * dt * (if (kind == "lanterns") 1f else 0.3f)
                    if (b.y < -b.size * 4) { b.y = height + b.size * 4; b.x = rnd.nextFloat() * width }
                    if (kind == "lanterns") lantern(c, b.x + sin(t + b.phase) * b.size, b.y, b.size, b.colour)
                    else { p.color = b.colour; p.alpha = (120 + 120 * sin(t * 3f + b.phase)).toInt().coerceIn(20, 255); star(c, b.x, b.y, b.size) }
                }
                else -> {                                                  // fall with a sway
                    b.y += b.speed * dt
                    if (b.y > height + b.size * 3) { b.y = -b.size * 3; b.x = rnd.nextFloat() * width }
                    val x = b.x + sin(t * 1.3f + b.phase) * b.size * 2.5f
                    val rot = t * b.spin + b.phase * 57f
                    when (kind) {
                        "snow", "snow_light" -> { p.color = b.colour; c.drawCircle(x, b.y, b.size, p) }
                        "hearts" -> Season.heart(c, x, b.y, b.size, b.colour)
                        "clovers" -> Season.clover(c, x, b.y, b.size, b.colour)
                        "eggs" -> { c.save(); c.rotate(rot * 0.3f, x, b.y); p.color = b.colour
                            c.drawOval(RectF(x - b.size * 0.75f, b.y - b.size, x + b.size * 0.75f, b.y + b.size), p)
                            p.color = Color.argb(150, 255, 255, 255); c.drawRect(x - b.size * 0.7f, b.y - b.size * 0.12f, x + b.size * 0.7f, b.y + b.size * 0.12f, p); c.restore() }
                        "confetti" -> { c.save(); c.rotate(rot, x, b.y); p.color = b.colour
                            c.drawRect(x - b.size, b.y - b.size * 0.45f, x + b.size, b.y + b.size * 0.45f, p); c.restore() }
                        "petals", "leaves" -> { c.save(); c.rotate(rot, x, b.y); p.color = b.colour
                            c.drawOval(RectF(x - b.size, b.y - b.size * 0.45f, x + b.size, b.y + b.size * 0.45f), p); c.restore() }
                    }
                }
            }
        }
        postInvalidateDelayed(40)                                         // ~25 fps — light on the battery
    }

    private val path = Path()
    private fun bat(c: Canvas, x: Float, y: Float, s: Float, colour: Int, flap: Float) {
        p.color = colour
        val w = sin(flap) * 0.5f + 0.5f                                   // 0..1 wing position
        path.reset()
        path.moveTo(x, y)
        path.quadTo(x - s * 0.6f, y - s * (0.2f + w * 0.8f), x - s * 1.4f, y - s * (0.1f + w * 0.5f))
        path.quadTo(x - s * 1.0f, y + s * 0.1f, x - s * 0.9f, y + s * 0.35f)
        path.quadTo(x - s * 0.5f, y + s * 0.05f, x, y + s * 0.3f)
        path.quadTo(x + s * 0.5f, y + s * 0.05f, x + s * 0.9f, y + s * 0.35f)
        path.quadTo(x + s * 1.0f, y + s * 0.1f, x + s * 1.4f, y - s * (0.1f + w * 0.5f))
        path.quadTo(x + s * 0.6f, y - s * (0.2f + w * 0.8f), x, y)
        c.drawPath(path, p)
        c.drawCircle(x, y + s * 0.05f, s * 0.28f, p)
    }
    private fun lantern(c: Canvas, x: Float, y: Float, s: Float, colour: Int) {
        p.color = Color.argb(60, 255, 200, 120); c.drawCircle(x, y, s * 1.6f, p)
        p.color = colour; c.drawRoundRect(RectF(x - s * 0.8f, y - s, x + s * 0.8f, y + s), s * 0.6f, s * 0.6f, p)
        p.color = Color.parseColor("#FFD46B"); c.drawRect(x - s * 0.5f, y - s * 1.15f, x + s * 0.5f, y - s * 0.9f, p)
        c.drawRect(x - s * 0.5f, y + s * 0.9f, x + s * 0.5f, y + s * 1.15f, p)
    }
    private fun star(c: Canvas, x: Float, y: Float, s: Float) {
        path.reset()
        path.moveTo(x, y - s * 2); path.lineTo(x + s * 0.45f, y - s * 0.45f); path.lineTo(x + s * 2, y)
        path.lineTo(x + s * 0.45f, y + s * 0.45f); path.lineTo(x, y + s * 2); path.lineTo(x - s * 0.45f, y + s * 0.45f)
        path.lineTo(x - s * 2, y); path.lineTo(x - s * 0.45f, y - s * 0.45f); path.close()
        c.drawPath(path, p)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); last = System.currentTimeMillis(); invalidate() }
}
