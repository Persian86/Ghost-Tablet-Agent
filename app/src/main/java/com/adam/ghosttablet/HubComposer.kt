package com.adam.ghosttablet

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Full-screen "add" sheet for notes and the shopping list: Type, Say (voice typing)
 * or Write (Lenovo pen or finger). Notes also pick who they're for and a colour.
 */
internal class HubComposer(
    private val ctx: Context,
    private val title: String,
    private val forNote: Boolean,
    private val names: List<String>,
    start: Mode,
    example: String = "Milk, eggs, bread…",
    private val onSave: (Result) -> Unit,
) {
    enum class Mode(val label: String) { TYPE("⌨  Type"), SAY("🎤  Say"), WRITE("✍  Write") }
    data class Result(val text: String, val ink: ByteArray?, val to: String, val color: String)

    private val dialog = Dialog(ctx, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
    private var mode = start
    private var to = ""
    private var colour = HubNotes.COLOURS.keys.first()
    private val modeChips = linkedMapOf<Mode, TextView>()
    private val toChips = mutableListOf<Pair<String, TextView>>()
    private val colourDots = mutableListOf<Pair<String, View>>()
    private val inkColours = listOf("#1B1B2F", "#2F5BD3", "#D33A3A", "#1F8A4C")
    private val inkDots = mutableListOf<Pair<Int, View>>()
    private fun dp(v: Number) = Ui.dp(ctx, v)

    private val box = EditText(ctx).apply {
        textSize = 26f; setTextColor(Color.parseColor("#1B1B2F")); setHintTextColor(Color.parseColor("#8A8799"))
        hint = if (forNote) "Write your note…" else example
        gravity = Gravity.TOP or Gravity.START
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        typeface = HubNotes.HAND
        background = null; setPadding(dp(20), dp(18), dp(20), dp(18))
    }
    private val ink = HubInk(ctx).apply { onChange = { refreshSave() } }
    private val paper = FrameLayout(ctx)
    private val sayRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val sayStatus = Ui.text(ctx, "", 18f, Ui.TEXT2)
    private val micButton = chip("🎤  Tap and talk", 20f)
    private val inkTools = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val eraser = chip("Eraser", 16f)
    private val save = chip("Save", 20f)
    private val dictation = HubDictation(ctx,
        partial = { box.setText(base + it); box.setSelection(box.text.length) },
        done = { text, error ->
            if (text != null) { box.setText(base + text); box.setSelection(box.text.length) }
            listening(false, error)
        })
    private var base = ""

    fun show() {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.BG); setPadding(dp(28), dp(20), dp(28), dp(20))
        }
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Ui.heading(ctx, title), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(chip("Cancel", 20f).apply { setOnClickListener { close() } }, LinearLayout.LayoutParams(-2, dp(56)).apply { rightMargin = dp(10) })
        save.setOnClickListener { finish() }
        head.addView(save, LinearLayout.LayoutParams(-2, dp(56)))
        root.addView(head)

        val modes = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(16), 0, dp(8)) }
        Mode.values().forEach { m ->
            val c = chip(m.label, 20f).apply { setOnClickListener { setMode(m) } }
            modeChips[m] = c; modes.addView(c, LinearLayout.LayoutParams(-2, dp(56)).apply { rightMargin = dp(10) })
        }
        root.addView(modes)

        if (forNote) {
            val who = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            who.addView(Ui.text(ctx, "For", 16f, Ui.TEXT2).apply { setPadding(0, 0, dp(10), 0) })
            (listOf("") + names).distinctBy { it.lowercase() }.forEach { n ->
                val c = chip(if (n.isBlank()) "Everyone" else n, 16f).apply { setOnClickListener { to = n; refreshChips() } }
                toChips += n to c; who.addView(c, LinearLayout.LayoutParams(-2, dp(46)).apply { rightMargin = dp(8) })
            }
            who.addView(Ui.text(ctx, "Colour", 16f, Ui.TEXT2).apply { setPadding(dp(18), 0, dp(10), 0) })
            HubNotes.COLOURS.forEach { (name, c) ->
                val dot = View(ctx).apply {
                    contentDescription = "$name note"; isClickable = true; isFocusable = true
                    setOnClickListener { colour = name; refreshChips() }
                }
                colourDots += name to dot; who.addView(dot, LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(8) })
                dot.tag = c
            }
            root.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(who) },
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }

        paper.addView(box, FrameLayout.LayoutParams(-1, -1))
        paper.addView(ink, FrameLayout.LayoutParams(-1, -1))
        root.addView(paper, LinearLayout.LayoutParams(-1, 0, 1f))

        micButton.setOnClickListener { if (HubDictation.active) { dictation.stop(); listening(false, null) } else listen() }
        sayRow.addView(micButton, LinearLayout.LayoutParams(-2, dp(64)))
        sayRow.addView(sayStatus, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(16) })
        root.addView(sayRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        inkColours.forEach { hex ->
            val c = Color.parseColor(hex)
            val dot = View(ctx).apply {
                contentDescription = "Pen colour"; isClickable = true; isFocusable = true
                setOnClickListener { ink.color = c; ink.eraser = false; refreshChips() }
            }
            inkDots += c to dot; inkTools.addView(dot, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(10) })
        }
        listOf("Fine" to 3f, "Thick" to 6f).forEach { (label, w) ->
            inkTools.addView(chip(label, 16f).apply { setOnClickListener { ink.widthDp = w; ink.eraser = false; refreshChips() } },
                LinearLayout.LayoutParams(-2, dp(48)).apply { rightMargin = dp(8) })
        }
        eraser.setOnClickListener { ink.eraser = !ink.eraser; refreshChips() }
        inkTools.addView(eraser, LinearLayout.LayoutParams(-2, dp(48)).apply { rightMargin = dp(8) })
        inkTools.addView(chip("Undo", 16f).apply { setOnClickListener { ink.undo() } }, LinearLayout.LayoutParams(-2, dp(48)).apply { rightMargin = dp(8) })
        inkTools.addView(chip("Clear", 16f).apply { setOnClickListener { ink.clear() } }, LinearLayout.LayoutParams(-2, dp(48)))
        root.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(inkTools) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        box.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) = refreshSave()
        })
        dialog.setContentView(root)
        dialog.setOnDismissListener { dictation.stop() }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.show()
        setMode(mode)
    }

    private fun setMode(m: Mode) {
        if (m != Mode.SAY && HubDictation.active) dictation.stop()
        mode = m
        val writing = m == Mode.WRITE
        ink.visibility = if (writing) View.VISIBLE else View.GONE
        box.visibility = if (writing) View.GONE else View.VISIBLE
        sayRow.visibility = if (m == Mode.SAY) View.VISIBLE else View.GONE
        inkTools.visibility = if (writing) View.VISIBLE else View.GONE
        box.isFocusableInTouchMode = m == Mode.TYPE
        val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        if (m == Mode.TYPE) { box.requestFocus(); box.post { imm.showSoftInput(box, 0) } }
        else imm.hideSoftInputFromWindow(box.windowToken, 0)
        if (m == Mode.SAY) listen()
        refreshChips()
    }

    private fun listen() {
        base = box.text.toString().let { if (it.isBlank()) "" else "$it " }
        if (dictation.start()) listening(true, null)
    }

    private fun listening(on: Boolean, error: String?) {
        micButton.text = if (on) "■  Stop" else "🎤  Tap and talk"
        sayStatus.text = error ?: if (on) "Listening… just talk" else if (box.text.isBlank()) "" else "Tap Save, or talk again to add more."
        refreshChips()
    }

    private fun refreshChips() {
        modeChips.forEach { (m, c) -> styleChip(c, m == mode) }
        toChips.forEach { (n, c) -> styleChip(c, n == to) }
        colourDots.forEach { (name, v) ->
            v.background = Ui.round(v.tag as Int, dp(20).toFloat(), if (name == colour) Ui.ACCENT else Color.TRANSPARENT, dp(3))
        }
        inkDots.forEach { (c, v) ->
            v.background = Ui.round(c, dp(22).toFloat(), if (!ink.eraser && ink.color == c) Ui.ACCENT else Ui.LINE, dp(3))
        }
        styleChip(eraser, ink.eraser)
        paper.background = Ui.round(if (forNote) HubNotes.COLOURS[colour] ?: Color.WHITE else Color.parseColor("#FBFAF6"), dp(22).toFloat())
        refreshSave()
    }

    private fun refreshSave() {
        val ready = box.text.isNotBlank() || (mode == Mode.WRITE && !ink.isEmpty)
        save.isEnabled = ready; save.alpha = if (ready) 1f else .45f
        save.background = Ui.round(if (ready) Ui.ACCENT else Ui.SURFACE2, dp(28).toFloat())
        save.setTextColor(if (ready) Ui.BG else Ui.TEXT2)
    }

    private fun finish() {
        val png = if (mode == Mode.WRITE) ink.toPng() else null
        val text = if (mode == Mode.WRITE) "" else box.text.toString().trim()
        if (text.isEmpty() && png == null) { Toast.makeText(ctx, "Nothing to save yet.", Toast.LENGTH_SHORT).show(); return }
        onSave(Result(text, png, to, colour))
        close()
    }

    private fun close() { dictation.stop(); dialog.dismiss() }

    private fun chip(text: String, size: Float) = Ui.text(ctx, text, size, Ui.TEXT).apply {
        gravity = Gravity.CENTER; setPadding(dp(22), 0, dp(22), 0); isClickable = true; isFocusable = true
        background = Ui.round(Ui.SURFACE2, dp(28).toFloat())
    }

    private fun styleChip(c: TextView, on: Boolean) {
        c.background = Ui.round(if (on) Ui.ON_BG else Ui.SURFACE2, dp(28).toFloat(), if (on) Ui.ACCENT else Color.TRANSPARENT, dp(2))
        c.setTextColor(if (on) Ui.ACCENT else Ui.TEXT)
    }
}

/** Shared look for notes: sticky-note colours and a handwritten-style font. */
internal object HubNotes {
    // Plain ARGB values (not Color.parseColor) so this works in JVM unit tests too.
    val COLOURS = linkedMapOf(
        "yellow" to 0xFFFFF1A8.toInt(), "pink" to 0xFFFFD1DC.toInt(), "blue" to 0xFFCDE7FF.toInt(),
        "green" to 0xFFD4F5C9.toInt(), "orange" to 0xFFFFD9B0.toInt(), "purple" to 0xFFE6D6FF.toInt())
    val INK = 0xFF1B1B2F.toInt()
    val HAND: Typeface by lazy { Typeface.create("casual", Typeface.NORMAL) }
    /** A note's colour: the one it was saved with, or a steady pick from its id. */
    fun colour(name: String?, id: Int): Int = COLOURS[name ?: ""] ?: COLOURS.values.elementAt(Math.floorMod(id, COLOURS.size))
    /** A slight, steady tilt so the board looks like notes stuck on a fridge (degrees). */
    fun tilt(id: Int): Float = (Math.floorMod(id * 37, 5) - 2) * 0.7f
    /** Splits typed or dictated shopping text into items ("milk, eggs and bread"). */
    fun items(text: String): List<String> = text.split(Regex(",|\\n|\\band\\b|;"))
        .map { it.trim().trimStart('-', '•', '*').trim() }.filter { it.isNotEmpty() }
        .distinctBy { it.lowercase() }.take(40)
}
