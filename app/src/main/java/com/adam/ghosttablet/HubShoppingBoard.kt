package com.adam.ghosttablet

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Shopping page: the list grouped by aisle with a picture for each item.
 * Add with Type, Say, Write (pen or finger — Ghost reads the handwriting) or the
 * Pantry picker. Tap an item to tick it off; hold to remove it.
 */
internal class HubShoppingBoard(
    context: Context,
    private val add: (HubComposer.Mode) -> Unit,
    private val pantry: () -> Unit,
    private val tick: (Int) -> Unit,
    private val remove: (Int) -> Unit,
) : LinearLayout(context) {
    private fun dp(v: Number) = Ui.dp(context, v)
    private val grid = GridLayout(context)
    private val empty = Ui.text(context, "The list is empty. Open the Pantry, write it with the pen, or just say it.", 20f, Ui.TEXT2).apply {
        gravity = Gravity.CENTER; setPadding(dp(24), dp(60), dp(24), dp(60))
    }
    private var items = listOf<JSONObject>()
    private var columns = 0

    init {
        orientation = VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(4))
        val head = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Ui.text(context, "Shopping", 30f, Ui.TEXT, Ui.LIGHT), LayoutParams(0, -2, 1f))
        fun button(label: String, description: String, click: () -> Unit) = Ui.text(context, label, 18f, Ui.TEXT).apply {
            gravity = Gravity.CENTER; setPadding(dp(20), 0, dp(20), 0); isClickable = true; isFocusable = true
            background = FrostedUi.glass(context, 26); contentDescription = description; setOnClickListener { click() }
        }
        head.addView(button("🥫  Pantry", "Open the pantry to pick items with pictures") { pantry() }, LayoutParams(-2, dp(56)).apply { leftMargin = dp(10) })
        HubComposer.Mode.values().forEach { m ->
            head.addView(button(m.label, "Add items: ${m.name.lowercase()}") { add(m) }, LayoutParams(-2, dp(56)).apply { leftMargin = dp(10) })
        }
        addView(head, LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        val body = FrameLayout(context)
        body.addView(grid, FrameLayout.LayoutParams(-1, -2))
        body.addView(empty, FrameLayout.LayoutParams(-1, -2))
        addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(body) }, LayoutParams(-1, 0, 1f))
    }

    fun render(shopping: JSONArray) {
        items = (0 until shopping.length()).map { shopping.getJSONObject(it) }.filter { it.optInt("done") == 0 }
        build()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if ((w / dp(380)).coerceIn(1, 3) != columns) post { build() }
    }

    private fun build() {
        columns = (width / dp(380)).coerceIn(1, 3)
        grid.removeAllViews(); grid.columnCount = columns
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        val aisles = items.groupBy { it.optString("category").ifBlank { "Other" } }
            .toSortedMap(compareBy<String> { HubPantry.ORDER.indexOf(it).let { i -> if (i < 0) 99 else i } }.thenBy { it })
        aisles.forEach { (aisle, rows) ->
            val card = LinearLayout(context).apply {
                orientation = VERTICAL; background = FrostedUi.glass(context, 22); setPadding(dp(18), dp(14), dp(18), dp(10))
            }
            card.addView(Ui.text(context, "${HubPantry.aisleEmoji(aisle)}  $aisle", 16f, Ui.ACCENT_SOFT, Ui.MEDIUM),
                LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
            rows.forEach { card.addView(row(it)) }
            grid.addView(card, GridLayout.LayoutParams().apply {
                width = 0; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); setMargins(dp(8), dp(8), dp(8), dp(8))
            })
        }
    }

    private fun row(item: JSONObject): View {
        val id = item.optInt("id")
        val line = LinearLayout(context).apply {
            orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(60)
            isClickable = true; isFocusable = true
            contentDescription = "${item.optString("text")}. Tap to tick off, hold to remove."
        }
        line.addView(Ui.text(context, item.optString("emoji").ifBlank { "🛒" }, 30f, Ui.TEXT).apply { gravity = Gravity.CENTER },
            LayoutParams(dp(48), -2))
        line.addView(Ui.text(context, item.optString("text"), 22f, Ui.TEXT).apply {
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(10), 0, dp(8), 0)
        }, LayoutParams(0, -2, 1f))
        val box = FrameLayout(context).apply { background = Ui.round(Color.TRANSPARENT, dp(16).toFloat(), Ui.ACCENT_SOFT, dp(2)) }
        line.addView(box, LayoutParams(dp(32), dp(32)))
        line.setOnClickListener {
            box.background = Ui.round(Ui.ACCENT_SOFT, dp(16).toFloat())
            box.addView(Ui.icon(context, R.drawable.ic_check, 20, Ui.BG), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            line.animate().alpha(.35f).setDuration(200).start(); tick(id)
        }
        line.setOnLongClickListener { line.animate().alpha(0f).setDuration(200).start(); remove(id); true }
        return line
    }
}

/**
 * The Pantry: pictures of everyday groceries by aisle (and what you buy most).
 * Tap pictures to pick several, then Add. Search finds items; "+ New item" adds your own.
 */
internal class HubPantry(
    private val ctx: Context,
    private val data: JSONObject,
    private val onList: Set<String>,
    private val addItems: (List<String>) -> Unit,
    private val addCustom: (String, String) -> Unit,
) {
    private fun dp(v: Number) = Ui.dp(ctx, v)
    private val dialog = Dialog(ctx, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
    private val picked = linkedSetOf<String>()
    private val tabs = linkedMapOf<String, TextView>()
    private val grid = GridLayout(ctx)
    private val addButton = Ui.text(ctx, "", 20f, Ui.BG).apply { gravity = Gravity.CENTER; setPadding(dp(26), 0, dp(26), 0); isClickable = true }
    private var aisle = ""
    private var query = ""
    private val aisles: LinkedHashMap<String, List<JSONObject>> = linkedMapOf<String, List<JSONObject>>().also { m ->
        data.optJSONArray("often")?.let { a -> if (a.length() > 0) m[OFTEN] = (0 until a.length()).map { a.getJSONObject(it) } }
        val cats = data.optJSONArray("categories") ?: JSONArray()
        for (i in 0 until cats.length()) cats.getJSONObject(i).let { c ->
            if (c.optString("icon").isNotBlank()) icons[c.optString("name")] = c.optString("icon")
            val its = c.optJSONArray("items") ?: JSONArray()
            m[c.optString("name")] = (0 until its.length()).map { its.getJSONObject(it) }
        }
    }

    fun show() {
        val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.BG); setPadding(dp(28), dp(20), dp(28), dp(20)) }
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Ui.text(ctx, "Pantry", 30f, Ui.TEXT, Ui.LIGHT), LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(20) })
        val search = EditText(ctx).apply {
            hint = "Search…"; textSize = 20f; setSingleLine(); setTextColor(Ui.TEXT); setHintTextColor(Ui.DIM)
            background = Ui.round(Ui.SURFACE2, dp(26).toFloat()); setPadding(dp(20), 0, dp(20), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { query = s.toString().trim().lowercase(); draw() }
            })
        }
        head.addView(search, LinearLayout.LayoutParams(0, dp(54), 1f))
        head.addView(chip("+ New item") { newItem() }, LinearLayout.LayoutParams(-2, dp(54)).apply { leftMargin = dp(10) })
        head.addView(chip("Cancel") { dialog.dismiss() }, LinearLayout.LayoutParams(-2, dp(54)).apply { leftMargin = dp(10) })
        addButton.setOnClickListener { if (picked.isNotEmpty()) { addItems(picked.toList()); dialog.dismiss() } }
        head.addView(addButton, LinearLayout.LayoutParams(-2, dp(54)).apply { leftMargin = dp(10) })
        root.addView(head)

        val tabRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(14), 0, dp(10)) }
        aisles.keys.forEach { name ->
            val t = chip("${aisleEmoji(name)}  $name") { aisle = name; query = ""; search.setText(""); draw() }
            tabs[name] = t; tabRow.addView(t, LinearLayout.LayoutParams(-2, dp(50)).apply { rightMargin = dp(8) })
        }
        root.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(tabRow) })
        root.addView(ScrollView(ctx).apply { addView(grid) }, LinearLayout.LayoutParams(-1, 0, 1f))
        aisle = aisles.keys.firstOrNull() ?: ""
        dialog.setContentView(root); dialog.show()
        root.post { draw() }
    }

    private fun draw() {
        tabs.forEach { (n, t) -> style(t, query.isEmpty() && n == aisle) }
        val shown = if (query.isNotEmpty()) aisles.filterKeys { it != OFTEN }.values.flatten()
            .filter { it.optString("name").lowercase().contains(query) }.distinctBy { it.optString("name").lowercase() }
        else aisles[aisle].orEmpty()
        grid.removeAllViews()
        grid.columnCount = ((grid.width.takeIf { it > 0 } ?: ctx.resources.displayMetrics.widthPixels) / dp(150)).coerceIn(3, 9)
        shown.forEach { grid.addView(tile(it), GridLayout.LayoutParams().apply {
            width = 0; height = dp(140); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); setMargins(dp(6), dp(6), dp(6), dp(6))
        }) }
        if (shown.isEmpty() && query.isNotEmpty()) grid.addView(Ui.text(ctx, "No “$query” — tap + New item to add it.", 18f, Ui.TEXT2))
        addButton.text = if (picked.isEmpty()) "Pick items" else "Add ${picked.size} item${if (picked.size == 1) "" else "s"}"
        addButton.background = Ui.round(if (picked.isEmpty()) Ui.SURFACE2 else Ui.ACCENT, dp(27).toFloat())
        addButton.setTextColor(if (picked.isEmpty()) Ui.TEXT2 else Ui.BG)
    }

    private fun tile(item: JSONObject): View {
        val name = item.optString("name")
        val on = picked.contains(name)
        val listed = onList.contains(name.lowercase())
        val t = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; isClickable = true; isFocusable = true
            background = Ui.round(if (on) Ui.ON_BG else Ui.SURFACE, dp(20).toFloat(), if (on) Ui.ACCENT else Ui.LINE, dp(if (on) 3 else 1))
            contentDescription = name + (if (listed) ", already on the list" else "") + if (on) ", picked" else ""
            setOnClickListener { if (!picked.add(name)) picked.remove(name); draw() }
        }
        t.addView(Ui.text(ctx, item.optString("emoji").ifBlank { "🛒" }, 44f, Ui.TEXT).apply { gravity = Gravity.CENTER })
        t.addView(Ui.text(ctx, name, 15f, Ui.TEXT).apply { gravity = Gravity.CENTER; maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(6), dp(4), dp(6), 0) })
        if (on || listed) t.addView(Ui.text(ctx, if (on) "✓ picked" else "on the list", 12f, if (on) Ui.ACCENT else Ui.DIM).apply { gravity = Gravity.CENTER })
        return t
    }

    private fun newItem() {
        val input = EditText(ctx).apply { hint = "Item name, e.g. Weet-Bix"; setSingleLine(); textSize = 20f }
        val target = if (aisle == OFTEN || aisle.isBlank()) "My items" else aisle
        android.app.AlertDialog.Builder(ctx).setTitle("New item in $target").setView(FrameLayout(ctx).apply {
            setPadding(dp(24), dp(8), dp(24), 0); addView(input)
        }).setPositiveButton("Add and pick") { _, _ ->
            val name = input.text.toString().trim()
            if (name.isNotEmpty()) { addCustom(name, target); picked.add(name); draw() }
        }.setNegativeButton("Cancel", null).show()
    }

    private fun chip(text: String, click: () -> Unit) = Ui.text(ctx, text, 17f, Ui.TEXT).apply {
        gravity = Gravity.CENTER; setPadding(dp(20), 0, dp(20), 0); isClickable = true; isFocusable = true
        background = Ui.round(Ui.SURFACE2, dp(26).toFloat()); setOnClickListener { click() }
    }

    private fun style(t: TextView, on: Boolean) {
        t.background = Ui.round(if (on) Ui.ON_BG else Ui.SURFACE2, dp(26).toFloat(), if (on) Ui.ACCENT else Color.TRANSPARENT, dp(2))
        t.setTextColor(if (on) Ui.ACCENT else Ui.TEXT)
    }

    companion object {
        const val OFTEN = "Often bought"
        val ORDER = listOf("Fruit", "Vegetables", "Bakery", "Dairy & eggs", "Cheese", "Meat", "Seafood", "Deli", "Breakfast",
            "Pasta, rice & grains", "Tins & jars", "Sauces & condiments", "Baking", "Oils, herbs & spices", "International",
            "Snacks", "Sweets", "Frozen", "Drinks", "Coffee & tea", "Alcohol", "Cleaning", "Laundry", "Paper & wraps",
            "Personal care", "Health", "Baby & kids", "Pets", "Household", "My items", "Other")
        /** Icons the server sends with the pantry (aisle → emoji), so new aisles get the right picture. */
        val icons = mutableMapOf<String, String>()
        fun aisleEmoji(name: String) = icons[name] ?: when (name) {
            OFTEN -> "⭐"; "Fruit" -> "🍎"; "Vegetables" -> "🥕"; "Dairy & eggs" -> "🥛"; "Meat" -> "🥩"; "Seafood" -> "🐟"
            "Bakery" -> "🍞"; "Frozen" -> "🧊"; "Drinks" -> "🥤"; "Snacks" -> "🍿"; "Cleaning" -> "🧽"
            "Personal care" -> "🧴"; "Pets" -> "🐾"; "Household" -> "🏠"; else -> "🛒"
        }
    }
}
