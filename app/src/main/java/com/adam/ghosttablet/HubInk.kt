package com.adam.ghosttablet

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * A writing pad for the Lenovo Tab Pen (or any stylus) and fingers.
 *  - The pen's pressure changes the line width.
 *  - Once a pen has touched the pad, fingers and palms are ignored for a while
 *    (palm rejection); with no pen, a finger draws.
 *  - The pen's eraser end, or the eraser tool, rubs out whole strokes.
 *  - Exported as a transparent PNG cropped to what was written.
 */
internal class HubInk(context: Context) : View(context) {
    internal data class Stroke(val color: Int, val width: Float, val points: MutableList<FloatArray> = mutableListOf()) {
        val path = Path()
        fun bounds(): RectF {
            val r = RectF(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            points.forEach { r.union(it[0], it[1]) }
            return r
        }
    }

    private val strokes = mutableListOf<Stroke>()
    private var current: Stroke? = null
    private var lastStylus = 0L
    var color = Color.parseColor("#1B1B2F")
    var eraser = false
    /** Base line width in dp; pen pressure varies it from about half to one and a half times. */
    var widthDp = 4f
    /** Called whenever the drawing changes (to enable Save, for example). */
    var onChange: () -> Unit = {}
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val density = resources.displayMetrics.density

    init { contentDescription = "Writing pad. Write with the pen or your finger." }

    val isEmpty: Boolean get() = strokes.isEmpty()

    fun undo() { if (strokes.isNotEmpty()) { strokes.removeAt(strokes.size - 1); invalidate(); onChange() } }
    fun clear() { strokes.clear(); current = null; invalidate(); onChange() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (s in strokes) drawStroke(canvas, s)
        current?.let { drawStroke(canvas, it) }
    }

    private fun drawStroke(canvas: Canvas, s: Stroke) {
        paint.color = s.color; paint.strokeWidth = s.width
        if (s.points.size == 1) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(s.points[0][0], s.points[0][1], s.width / 2, paint)
            paint.style = Paint.Style.STROKE
        } else canvas.drawPath(s.path, paint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val tool = e.getToolType(0)
        val pen = tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER
        if (pen) lastStylus = System.currentTimeMillis()
        // Palm rejection: while a pen is in use, ignore fingers and palms.
        if (!pen && System.currentTimeMillis() - lastStylus < PALM_WINDOW_MS) return true
        val rubbing = eraser || tool == MotionEvent.TOOL_TYPE_ERASER ||
            (pen && (e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0)
        parent?.requestDisallowInterceptTouchEvent(true)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (rubbing) { erase(e.x, e.y); return true }
                val w = widthDp * density * (if (pen) pressure(e.pressure) else 1f)
                current = Stroke(color, w).also { it.points.add(floatArrayOf(e.x, e.y)); it.path.moveTo(e.x, e.y) }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (rubbing) { for (i in 0 until e.historySize) erase(e.getHistoricalX(i), e.getHistoricalY(i)); erase(e.x, e.y); return true }
                val s = current ?: return true
                for (i in 0 until e.historySize) addPoint(s, e.getHistoricalX(i), e.getHistoricalY(i))
                addPoint(s, e.x, e.y)
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                current?.let { strokes.add(it); onChange() }
                current = null; invalidate()
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_CANCEL -> { current = null; invalidate(); parent?.requestDisallowInterceptTouchEvent(false) }
        }
        return true
    }

    private fun addPoint(s: Stroke, x: Float, y: Float) {
        val last = s.points.last()
        val mx = (last[0] + x) / 2; val my = (last[1] + y) / 2
        s.path.quadTo(last[0], last[1], mx, my)      // smooth curves through the samples
        s.points.add(floatArrayOf(x, y))
    }

    private fun erase(x: Float, y: Float) {
        val r = 14 * density
        val hit = strokes.indexOfLast { s -> s.points.any { (it[0] - x) * (it[0] - x) + (it[1] - y) * (it[1] - y) < r * r } }
        if (hit >= 0) { strokes.removeAt(hit); invalidate(); onChange() }
    }

    /** The drawing as a transparent PNG cropped to the ink (plus a margin), at most [maxSide] px. */
    fun toPng(maxSide: Int = 1400): ByteArray? {
        if (strokes.isEmpty()) return null
        val b = RectF(strokes[0].bounds()); strokes.forEach { s -> b.union(s.bounds()) }
        val pad = 16 * density + strokes.maxOf { it.width }
        b.inset(-pad, -pad)
        b.intersect(0f, 0f, width.toFloat().coerceAtLeast(1f), height.toFloat().coerceAtLeast(1f))
        val scale = min(1f, maxSide / max(b.width(), b.height()))
        val bmp = Bitmap.createBitmap(max(1, (b.width() * scale).toInt()), max(1, (b.height() * scale).toInt()), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(scale, scale); c.translate(-b.left, -b.top)
        strokes.forEach { drawStroke(c, it) }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    companion object {
        const val PALM_WINDOW_MS = 1500L
        /** Pen pressure (0..1, often ~0.3 for light writing) → width factor 0.5..1.5. */
        fun pressure(p: Float) = (0.5f + p.coerceIn(0f, 1f) * 1.2f).coerceIn(0.5f, 1.5f)
    }
}
