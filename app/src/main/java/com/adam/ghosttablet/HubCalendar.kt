package com.adam.ghosttablet

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * The family calendar page, like a family planner on the fridge:
 *  - Day, Week and Month views; ‹ Today › to move; weeks start on Monday.
 *  - Everyone has a colour (Family, then each person with their own calendar);
 *    tap a name to show or hide their events.
 *  - Week: seven columns with coloured event cards. Month: a grid with coloured
 *    pills; tap a day to open it.
 */
internal class HubCalendar(
    context: Context,
    private val load: (LocalDate, Int, (JSONObject?, String?) -> Unit) -> Unit,
) : LinearLayout(context) {
    enum class View3 { DAY, WEEK, MONTH }

    private fun dp(v: Number) = Ui.dp(context, v)
    private var mode = View3.WEEK
    private var anchor = LocalDate.now()
    private val hidden = mutableSetOf<String>()
    private var data: JSONObject? = null
    private var loadedKey = ""
    private var members = listOf<Pair<String, Int>>()
    private val title = Ui.text(context, "", 30f, Ui.TEXT, Ui.LIGHT)
    private val modeChips = linkedMapOf<View3, TextView>()
    private val memberRow = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val body = FrameLayout(context)
    private val status = Ui.text(context, "", 18f, Ui.TEXT2).apply { gravity = Gravity.CENTER; setPadding(dp(20), dp(40), dp(20), dp(40)) }

    init {
        orientation = VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(4))
        val head = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(title, LayoutParams(0, -2, 1f))
        head.addView(chip("‹") { move(-1) }.apply { contentDescription = "Previous" }, LayoutParams(dp(56), dp(52)).apply { rightMargin = dp(6) })
        head.addView(chip("Today") { anchor = LocalDate.now(); refresh() }, LayoutParams(-2, dp(52)).apply { rightMargin = dp(6) })
        head.addView(chip("›") { move(1) }.apply { contentDescription = "Next" }, LayoutParams(dp(56), dp(52)).apply { rightMargin = dp(16) })
        View3.values().forEach { m ->
            val c = chip(m.name.lowercase().replaceFirstChar { it.uppercase() }) { mode = m; refresh() }
            modeChips[m] = c; head.addView(c, LayoutParams(-2, dp(52)).apply { leftMargin = dp(6) })
        }
        addView(head)
        addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(memberRow) },
            LayoutParams(-1, -2).apply { topMargin = dp(10); bottomMargin = dp(10) })
        addView(body, LayoutParams(-1, 0, 1f))
    }

    private fun move(step: Int) {
        anchor = when (mode) { View3.DAY -> anchor.plusDays(step.toLong()); View3.WEEK -> anchor.plusWeeks(step.toLong()); View3.MONTH -> anchor.plusMonths(step.toLong()) }
        refresh()
    }

    /** First day shown and how many days, for the current view. */
    private fun range(): Pair<LocalDate, Int> = when (mode) {
        View3.DAY -> anchor to 1
        View3.WEEK -> CalendarMath.monday(anchor) to 7
        View3.MONTH -> CalendarMath.monday(anchor.withDayOfMonth(1)) to 42
    }

    fun refresh() {
        val (start, count) = range()
        title.text = when (mode) {
            View3.DAY -> "${anchor.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${anchor.dayOfMonth} ${month(anchor)}"
            View3.WEEK -> CalendarMath.weekTitle(start)
            View3.MONTH -> "${month(anchor)} ${anchor.year}"
        }
        modeChips.forEach { (m, c) -> style(c, m == mode) }
        val key = "$start/$count"
        if (key == loadedKey && data != null) { draw(); return }
        if (data == null) showStatus("Loading the calendar…")
        load(start, count) { d, error ->
            if ("$start/$count" != range().let { "${it.first}/${it.second}" }) return@load   // the view moved on meanwhile
            if (d == null) { showStatus(error ?: "Couldn't load the calendar."); return@load }
            data = d; loadedKey = key; draw()
        }
    }

    private fun showStatus(text: String) {
        body.removeAllViews(); status.text = text; body.addView(status, FrameLayout.LayoutParams(-1, -2))
    }

    private fun draw() {
        val d = data ?: return
        if (!d.optBoolean("connected")) { memberRow.removeAllViews(); showStatus("Add a calendar on the Ghost Server admin page (Calendars, or a person's own calendar link)."); return }
        members = (d.optJSONArray("members") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            .map { it.optString("name") to colour(it.optString("colour")) }
        drawMembers()
        val days = (d.optJSONArray("days") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        body.removeAllViews()
        body.addView(when (mode) { View3.DAY -> dayView(days.firstOrNull()); View3.WEEK -> weekView(days); View3.MONTH -> monthView(days) },
            FrameLayout.LayoutParams(-1, -1))
    }

    private fun drawMembers() {
        memberRow.removeAllViews()
        members.forEach { (name, c) ->
            val on = name !in hidden
            val chip = LinearLayout(context).apply {
                orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), 0, dp(18), 0)
                background = Ui.round(if (on) Ui.SURFACE2 else Ui.SURFACE, dp(24).toFloat(), if (on) c else Ui.LINE, dp(2))
                isClickable = true; isFocusable = true; alpha = if (on) 1f else .5f
                contentDescription = "$name's events, ${if (on) "shown" else "hidden"}. Tap to ${if (on) "hide" else "show"}."
                setOnClickListener { if (!hidden.add(name)) hidden.remove(name); draw() }
            }
            chip.addView(Ui.text(context, name.take(1).uppercase(), 16f, Color.WHITE, Ui.MEDIUM).apply {
                gravity = Gravity.CENTER; background = Ui.round(c, dp(16).toFloat())
            }, LayoutParams(dp(32), dp(32)))
            chip.addView(Ui.text(context, name, 17f, Ui.TEXT).apply { setPadding(dp(10), 0, 0, 0) })
            memberRow.addView(chip, LayoutParams(-2, dp(48)).apply { rightMargin = dp(10) })
        }
    }

    private fun events(day: JSONObject?): List<JSONObject> =
        (day?.optJSONArray("events") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            .filter { it.optString("who") !in hidden }

    // ── week: seven columns ────────────────────────────────────────────────
    private fun weekView(days: List<JSONObject>): View {
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        val today = LocalDate.now()
        days.forEach { day ->
            val date = LocalDate.parse(day.optString("date"))
            val col = LinearLayout(context).apply {
                orientation = VERTICAL; setPadding(dp(6), dp(8), dp(6), dp(8))
                background = Ui.round(if (date == today) Ui.ON_BG else Ui.SURFACE, dp(18).toFloat())
                isClickable = true; setOnClickListener { anchor = date; mode = View3.DAY; refresh() }
            }
            col.addView(dayHeader(date, today), LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            val list = LinearLayout(context).apply { orientation = VERTICAL }
            val evs = events(day)
            if (evs.isEmpty()) list.addView(Ui.text(context, "—", 16f, Ui.DIM).apply { gravity = Gravity.CENTER })
            evs.forEach { list.addView(card(it, compact = true), LayoutParams(-1, -2).apply { bottomMargin = dp(6) }) }
            col.addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(list) }, LayoutParams(-1, 0, 1f))
            row.addView(col, LayoutParams(0, -1, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        return row
    }

    private fun dayHeader(date: LocalDate, today: LocalDate): View {
        val h = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        h.addView(Ui.text(context, date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).uppercase(), 13f,
            if (date == today) Ui.ACCENT else Ui.TEXT2, Ui.MEDIUM))
        h.addView(Ui.text(context, date.dayOfMonth.toString(), 24f, if (date == today) Ui.BG else Ui.TEXT, Ui.MEDIUM).apply {
            gravity = Gravity.CENTER
            if (date == today) background = Ui.round(Ui.ACCENT, dp(22).toFloat())
        }, LayoutParams(dp(44), dp(44)))
        return h
    }

    /** An event: a colour stripe for whose it is, the time, the title. All-day events are solid pills. */
    private fun card(e: JSONObject, compact: Boolean): View {
        val c = colour(e.optString("colour"))
        val allDay = e.optBoolean("all_day")
        val box = LinearLayout(context).apply {
            orientation = HORIZONTAL
            background = Ui.round(if (allDay) c else tint(c), dp(10).toFloat())
            contentDescription = "${if (allDay) "All day" else e.optString("time")}, ${e.optString("title")}, ${e.optString("who")}"
        }
        if (!allDay) box.addView(View(context).apply { background = Ui.round(c, dp(3).toFloat()) }, LayoutParams(dp(5), -1))
        val words = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(10), dp(8), dp(8), dp(8)) }
        if (!allDay) words.addView(Ui.text(context, CalendarMath.time12(e.optString("time")), if (compact) 12f else 15f, Ui.TEXT2, Ui.MEDIUM))
        words.addView(Ui.text(context, e.optString("title"), if (compact) 15f else 20f, if (allDay) Color.WHITE else Ui.TEXT).apply {
            maxLines = if (compact) 3 else 2; ellipsize = TextUtils.TruncateAt.END
        })
        if (!compact) words.addView(Ui.text(context, e.optString("who"), 13f, c))
        box.addView(words, LayoutParams(0, -2, 1f))
        return box
    }

    // ── day: one big list ──────────────────────────────────────────────────
    private fun dayView(day: JSONObject?): View {
        val list = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(8), 0, dp(8), dp(8)) }
        val evs = events(day)
        if (evs.isEmpty()) list.addView(Ui.text(context, "Nothing on today. Enjoy it!", 22f, Ui.TEXT2).apply { setPadding(0, dp(30), 0, 0) })
        evs.forEach { e ->
            val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.TOP }
            row.addView(Ui.text(context, if (e.optBoolean("all_day")) "All day" else CalendarMath.time12(e.optString("time")), 18f, Ui.TEXT2, Ui.MEDIUM).apply {
                setPadding(0, dp(12), dp(14), 0)
            }, LayoutParams(dp(110), -2))
            row.addView(card(e, compact = false), LayoutParams(0, -2, 1f))
            list.addView(row, LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
        return ScrollView(context).apply { addView(list) }
    }

    // ── month: a grid with coloured pills ──────────────────────────────────
    private fun monthView(days: List<JSONObject>): View {
        val wrap = LinearLayout(context).apply { orientation = VERTICAL }
        val names = GridLayout(context).apply { columnCount = 7 }
        CalendarMath.weekdays().forEach { n ->
            names.addView(Ui.text(context, n, 13f, Ui.TEXT2, Ui.MEDIUM).apply { gravity = Gravity.CENTER },
                GridLayout.LayoutParams().apply { width = 0; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f) })
        }
        wrap.addView(names, LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        val grid = GridLayout(context).apply { columnCount = 7; rowCount = 6 }
        val today = LocalDate.now()
        days.take(42).forEach { day ->
            val date = LocalDate.parse(day.optString("date"))
            val inMonth = date.month == anchor.month
            val cell = LinearLayout(context).apply {
                orientation = VERTICAL; setPadding(dp(6), dp(4), dp(6), dp(4))
                background = Ui.round(if (date == today) Ui.ON_BG else Ui.SURFACE, dp(12).toFloat(), if (date == today) Ui.ACCENT else Color.TRANSPARENT, dp(2))
                alpha = if (inMonth) 1f else .45f; isClickable = true
                setOnClickListener { anchor = date; mode = View3.DAY; refresh() }
            }
            cell.addView(Ui.text(context, date.dayOfMonth.toString(), 16f, if (date == today) Ui.ACCENT else Ui.TEXT, Ui.MEDIUM))
            val evs = events(day)
            evs.take(3).forEach { e ->
                val c = colour(e.optString("colour"))
                cell.addView(Ui.text(context, e.optString("title"), 12f, if (e.optBoolean("all_day")) Color.WHITE else Ui.TEXT).apply {
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(6), dp(1), dp(4), dp(1))
                    background = Ui.round(if (e.optBoolean("all_day")) c else tint(c), dp(6).toFloat())
                }, LayoutParams(-1, -2).apply { topMargin = dp(2) })
            }
            if (evs.size > 3) cell.addView(Ui.text(context, "+${evs.size - 3} more", 11f, Ui.TEXT2))
            grid.addView(cell, GridLayout.LayoutParams().apply {
                width = 0; height = 0
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); rowSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
        wrap.addView(grid, LayoutParams(-1, 0, 1f))
        return wrap
    }

    private fun month(d: LocalDate) = d.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
    private fun colour(hex: String) = try { Color.parseColor(hex) } catch (_: Exception) { Ui.ACCENT }
    /** A soft version of a person's colour for event backgrounds on the dark theme. */
    private fun tint(c: Int) = Color.argb(70, Color.red(c), Color.green(c), Color.blue(c))

    private fun chip(text: String, click: () -> Unit) = Ui.text(context, text, 18f, Ui.TEXT).apply {
        gravity = Gravity.CENTER; setPadding(dp(18), 0, dp(18), 0); isClickable = true; isFocusable = true
        background = FrostedUi.glass(context, 26); setOnClickListener { click() }
    }

    private fun style(t: TextView, on: Boolean) {
        t.background = if (on) Ui.round(Ui.ON_BG, dp(26).toFloat(), Ui.ACCENT, dp(2)) else FrostedUi.glass(context, 26)
        t.setTextColor(if (on) Ui.ACCENT else Ui.TEXT)
    }
}

/** Date helpers kept free of Android classes so they can be unit-tested. */
internal object CalendarMath {
    fun monday(d: LocalDate): LocalDate = d.minusDays((d.dayOfWeek.value - 1).toLong())
    fun weekdays() = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
    fun weekTitle(start: LocalDate): String {
        val end = start.plusDays(6)
        fun m(d: LocalDate) = d.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
        return if (start.month == end.month) "${start.dayOfMonth} – ${end.dayOfMonth} ${m(end)} ${end.year}"
        else "${start.dayOfMonth} ${m(start)} – ${end.dayOfMonth} ${m(end)} ${end.year}"
    }
    /** "17:30" → "5:30 pm"; anything else is returned as it came. */
    fun time12(hhmm: String): String {
        val p = hhmm.split(":"); val h = p.getOrNull(0)?.toIntOrNull() ?: return hhmm; val m = p.getOrNull(1) ?: return hhmm
        return "${if (h % 12 == 0) 12 else h % 12}:$m ${if (h < 12) "am" else "pm"}"
    }
}
