package com.adam.ghosttablet

import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Security page: the house alarm with "turn on" buttons, then smoke alarms, SOS buttons,
 * door sensors and low batteries (GET /api/v1/security), problems first.
 *
 * The tablet can only turn the alarm ON (away, or at home for the night), like the phone; turning it
 * off stays with the panel, its own app and Home Assistant. Each tap asks first, because the siren
 * goes off if someone opens the door once it's on.
 */
internal class HubSecurity(
    context: Context,
    private val load: ((JSONObject?, String?) -> Unit) -> Unit,
    private val arm: (String, (JSONObject?, String?) -> Unit) -> Unit,
    private val cameras: () -> Unit,
    private val seenToday: () -> Unit = {},
    private val interacted: () -> Unit = {},
) : ScrollView(context) {
    private fun dp(v: Number) = Ui.dp(context, v)
    private fun label(s: String, size: Float, color: Int = Ui.TEXT) = Ui.text(context, s, size, color, Ui.REGULAR)
    private val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(16)) }
    private var data: JSONObject? = null
    private var error: String? = null
    private var note: String? = null
    private var busy = false
    private var loadedAt = -10_000L

    init {
        isFillViewport = true
        addView(rows)
        draw()
    }

    /** Called when the page is shown and whenever the server says the alarm changed. */
    fun refresh(force: Boolean = false) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - loadedAt < 5_000) return          // the page redraws often; don't ask the server each time
        loadedAt = now
        load { d, e ->
            if (d != null) { data = d; error = null } else error = e ?: "Couldn't reach Ghost Server."
            draw()
        }
    }

    /** An `alarm_status` / `alarm_result` from the server. */
    fun alarmChanged(msg: JSONObject) {
        msg.optJSONObject("status")?.let { s -> data = (data ?: JSONObject()).put("alarm", s) }
        if (msg.optString("type") == "alarm_result") { busy = false; note = msg.optString("text").ifBlank { msg.optString("title") } }
        draw()
    }

    private fun button(text: String, primary: Boolean, click: () -> Unit) = label(text, 19f, if (primary) Ui.ON_BG else Ui.TEXT).apply {
        gravity = Gravity.CENTER; minHeight = dp(64); isClickable = true; isFocusable = true
        typeface = Ui.MEDIUM
        background = if (primary) Ui.round(Ui.ACCENT, dp(20).toFloat()) else Ui.round(Ui.SURFACE2, dp(20).toFloat(), Ui.LINE, dp(1))
        setOnClickListener { interacted(); click() }
    }

    private fun confirm(mode: String) {
        val words = if (mode == "home") "at home (for the night)" else "for when everyone's out"
        AlertDialog.Builder(context).setTitle("Turn the alarm on?")
            .setMessage("It turns on $words. Opening a door while it's on sets off the siren.")
            .setPositiveButton("Turn on") { _, _ ->
                busy = true; note = "Turning it on…"; draw()
                arm(mode) { r, e ->
                    if (r == null) { busy = false; note = e ?: "The alarm didn't turn on." }
                    else note = "Waiting for the panel to say it's on…"
                    draw()
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun draw() {
        rows.removeAllViews()
        rows.addView(label("Security", 28f))
        val alarm = data?.optJSONObject("alarm")
        val state = alarm?.optString("state").orEmpty()
        val on = alarm?.optBoolean("on") == true
        val people = alarm?.optJSONArray("people") ?: JSONArray()
        val home = alarm?.optInt("home") ?: 0
        val who = if (people.length() == 0) "" else if (home == people.length()) " · everyone's home" else if (home == 0) " · nobody's home" else " · $home of ${people.length()} home"
        rows.addView(label(when {
            alarm == null && error != null -> error!!
            alarm == null -> "Loading…"
            alarm.optString("panel").isEmpty() -> "No alarm panel found in Home Assistant."
            else -> "${alarm.optString("name", "Alarm")}: ${state.replace('_', ' ')}$who"
        }, 16f, Ui.DIM).apply { setPadding(0, dp(6), 0, dp(16)) })

        // the alarm card
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(18), dp(20), dp(18))
            background = Ui.round(Ui.SURFACE, dp(24).toFloat(), Ui.LINE, dp(1))
        }
        card.addView(label(if (on) "Alarm is on" else "Alarm is off", 26f, if (on) Ui.ACCENT_SOFT else Ui.TEXT).apply { typeface = Ui.MEDIUM })
        if (!on && alarm != null && alarm.optString("panel").isNotEmpty()) {
            val buttons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            buttons.addView(button("Turn on: away", true) { if (!busy) confirm("away") },
                LinearLayout.LayoutParams(0, dp(72), 1f).apply { rightMargin = dp(10) })
            buttons.addView(button("Turn on: at home", false) { if (!busy) confirm("home") },
                LinearLayout.LayoutParams(0, dp(72), 1f))
            card.addView(buttons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
            if (busy) buttons.alpha = .5f
        } else if (on) {
            card.addView(label("Turn it off with the panel, its app or Home Assistant.", 15f, Ui.DIM).apply { setPadding(0, dp(8), 0, 0) })
        }
        note?.let { card.addView(label(it, 16f, Ui.TEXT2).apply { setPadding(0, dp(12), 0, 0) }) }
        rows.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18) })

        // checks
        val checks = data?.optJSONArray("checks") ?: JSONArray()
        val low = data?.optJSONArray("low_batteries") ?: JSONArray()
        if (data != null) {
            rows.addView(label("Checks", 22f).apply { setPadding(0, dp(4), 0, dp(8)) })
            if (checks.length() == 0 && low.length() == 0)
                rows.addView(label("No smoke alarms, SOS buttons or door sensors found in Home Assistant.", 16f, Ui.DIM))
            for (i in 0 until checks.length()) {
                val c = checks.optJSONObject(i) ?: continue
                rows.addView(row(c.optString("name"), c.optString("words"), c.optBoolean("ok")), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            }
            for (i in 0 until low.length()) {
                val b = low.optJSONObject(i) ?: continue
                rows.addView(row(b.optString("name"), "Battery ${b.optString("words")}", false), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            }
        }
        val more = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        more.addView(button("Seen today", false) { seenToday() }, LinearLayout.LayoutParams(0, dp(64), 1f).apply { rightMargin = dp(10) })
        more.addView(button("Cameras", false) { cameras() }, LinearLayout.LayoutParams(0, dp(64), 1f))
        rows.addView(more, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        rows.addView(button("Refresh", false) { refresh(force = true) }, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(10) })
    }

    /** A name and a state; a problem says so in words (not only colour). */
    private fun row(name: String, words: String, ok: Boolean) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14)); minimumHeight = dp(56)
        background = Ui.round(if (ok) Ui.SURFACE else 0xFF2A1712.toInt(), dp(16).toFloat())
        addView(label(name, 18f), LinearLayout.LayoutParams(0, -2, 1f))
        addView(label(words, 17f, if (ok) Ui.OK else Ui.AMBER).apply { typeface = Ui.MEDIUM })
        contentDescription = "$name: $words"
    }

    companion object {
        /** True once the house alarm is going off, or about to. */
        fun urgent(alarm: JSONObject) = alarm.optJSONObject("status")?.optString("state") in setOf("triggered", "pending")
    }
}
