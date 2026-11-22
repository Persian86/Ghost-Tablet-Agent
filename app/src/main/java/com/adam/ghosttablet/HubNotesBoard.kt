package com.adam.ghosttablet

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Notes page: the family's notes as sticky notes on a fridge door.
 * Handwritten notes show exactly as drawn; typed and spoken ones in a handwritten-style
 * font. Tap a note to read it big; ✓ marks it read. Add with Type, Say or Write.
 */
internal class HubNotesBoard(
    context: Context,
    private val add: (HubComposer.Mode) -> Unit,
    private val done: (Int) -> Unit,
    private val loadInk: (String, (Bitmap?) -> Unit) -> Unit,
) : LinearLayout(context) {
    private fun dp(v: Number) = Ui.dp(context, v)
    private val grid = GridLayout(context).apply { useDefaultMargins = false }
    private val empty = Ui.text(context, "No notes yet. Write one with the pen, type it, or just say it.", 20f, Ui.TEXT2).apply {
        gravity = Gravity.CENTER; setPadding(dp(24), dp(60), dp(24), dp(60))
    }
    private var items = listOf<JSONObject>()
    private var who: String? = null
    private var columns = 0

    init {
        orientation = VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(4))
        val head = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Ui.text(context, "Notes", 30f, Ui.TEXT, Ui.LIGHT), LayoutParams(0, -2, 1f))
        HubComposer.Mode.values().forEach { m ->
            head.addView(Ui.text(context, m.label, 18f, Ui.TEXT).apply {
                gravity = Gravity.CENTER; setPadding(dp(20), 0, dp(20), 0); isClickable = true; isFocusable = true
                background = FrostedUi.glass(context, 26); contentDescription = "Add a note: ${m.name.lowercase()}"
                setOnClickListener { add(m) }
            }, LayoutParams(-2, dp(56)).apply { leftMargin = dp(10) })
        }
        addView(head, LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        val body = FrameLayout(context)
        body.addView(grid, FrameLayout.LayoutParams(-1, -2))
        body.addView(empty, FrameLayout.LayoutParams(-1, -2))
        addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; addView(body) }, LayoutParams(-1, 0, 1f))
    }

    /** Draw the board: everyone's notes, with notes for the person in front of the tablet first. */
    fun render(notes: JSONArray, person: String?) {
        who = person?.lowercase()?.substringBefore(' ')
        items = (0 until notes.length()).map { notes.getJSONObject(it) }
            .sortedWith(compareByDescending<JSONObject> { n -> who != null && n.optString("to_name").lowercase().startsWith(who!!) }
                .thenByDescending { it.optDouble("at") })
        build()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val cols = (w / dp(280)).coerceIn(2, 5)
        if (cols != columns) post { build() }
    }

    private fun build() {
        columns = (width / dp(280)).coerceIn(2, 5)
        grid.removeAllViews(); grid.columnCount = columns
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        items.forEach { n ->
            grid.addView(sticky(n), GridLayout.LayoutParams().apply {
                width = 0; height = dp(250); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(10), dp(10), dp(10), dp(10))
            })
        }
    }

    private fun meta(n: JSONObject): String {
        val from = n.optString("from_name").takeIf { it.isNotBlank() }
        val to = n.optString("to_name").takeIf { it.isNotBlank() } ?: "everyone"
        return listOfNotNull(from?.let { "$it → $to" } ?: "For $to", ago(n.optDouble("at"))).joinToString(" · ")
    }

    private fun sticky(n: JSONObject): View {
        val id = n.optInt("id")
        val card = LinearLayout(context).apply {
            orientation = VERTICAL; setPadding(dp(16), dp(14), dp(10), dp(10))
            background = Ui.round(HubNotes.colour(n.optString("color"), id), dp(6).toFloat())
            elevation = dp(4).toFloat(); rotation = HubNotes.tilt(id)
            isClickable = true; isFocusable = true
            contentDescription = "Note ${meta(n)}: ${n.optString("text")}. Tap to open."
            setOnClickListener { open(n) }
        }
        card.addView(content(n, 22f, 6), LayoutParams(-1, 0, 1f))
        val foot = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        foot.addView(Ui.text(context, meta(n), 13f, Color.parseColor("#55506B")).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
            LayoutParams(0, -2, 1f))
        foot.addView(Ui.iconButton(context, R.drawable.ic_check, "Mark as read", 40, Color.parseColor("#33FFFFFF"), HubNotes.INK) {
            card.animate().alpha(0f).scaleX(.9f).scaleY(.9f).setDuration(220).start(); done(id)
        }, LayoutParams(dp(40), dp(40)))
        card.addView(foot)
        return card
    }

    /** A handwritten note as drawn, otherwise its words in the handwriting font. */
    private fun content(n: JSONObject, size: Float, lines: Int): View {
        val inkName = n.optString("ink")
        if (inkName.isNotBlank()) {
            val img = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER; adjustViewBounds = true
                contentDescription = "Handwritten: ${n.optString("text")}"
            }
            loadInk(inkName) { bmp -> if (bmp != null) img.setImageBitmap(bmp) }
            return img
        }
        return TextView(context).apply {
            text = n.optString("text"); textSize = size; setTextColor(HubNotes.INK); typeface = HubNotes.HAND
            maxLines = lines; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.05f)
        }
    }

    private fun open(n: JSONObject) {
        val d = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = FrameLayout(context).apply { setBackgroundColor(Color.parseColor("#CC0B0A12")); setOnClickListener { d.dismiss() } }
        val card = LinearLayout(context).apply {
            orientation = VERTICAL; setPadding(dp(36), dp(32), dp(36), dp(24)); isClickable = true
            background = Ui.round(HubNotes.colour(n.optString("color"), n.optInt("id")), dp(10).toFloat())
            elevation = dp(10).toFloat()
        }
        card.addView(Ui.text(context, meta(n), 16f, Color.parseColor("#55506B")), LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        card.addView(content(n, 38f, 14), LayoutParams(-1, 0, 1f))
        val actions = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.END }
        fun action(text: String, click: () -> Unit) = Ui.text(context, text, 20f, HubNotes.INK).apply {
            gravity = Gravity.CENTER; setPadding(dp(24), 0, dp(24), 0); isClickable = true; isFocusable = true
            background = Ui.round(Color.parseColor("#33FFFFFF"), dp(26).toFloat(), Color.parseColor("#331B1B2F"), dp(1))
            setOnClickListener { click() }
        }
        actions.addView(action("Close") { d.dismiss() }, LayoutParams(-2, dp(56)).apply { rightMargin = dp(12) })
        actions.addView(action("✓  Done") { done(n.optInt("id")); d.dismiss() }, LayoutParams(-2, dp(56)))
        card.addView(actions, LayoutParams(-1, -2).apply { topMargin = dp(16) })
        root.addView(card, FrameLayout.LayoutParams(Math.min(dp(900), (resources.displayMetrics.widthPixels * .86f).toInt()),
            (resources.displayMetrics.heightPixels * .78f).toInt(), Gravity.CENTER))
        d.setContentView(root); d.show()
    }

    companion object {
        fun ago(at: Double): String? {
            if (at <= 0) return null
            val s = (System.currentTimeMillis() / 1000.0 - at).toLong()
            return when {
                s < 90 -> "just now"
                s < 3600 -> "${s / 60} min ago"
                s < 86400 -> "${s / 3600} h ago"
                else -> "${s / 86400} d ago"
            }
        }
    }
}
