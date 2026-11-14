package com.adam.ghosttablet

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat

/**
 * A proper settings screen: grouped cards with icons, real on/off switches,
 * permission rows whose switch shows whether Android has allowed it, choice
 * rows (segmented buttons) and links. Call refresh() when the screen comes
 * back (e.g. from Android's own settings) so every switch shows the truth.
 */
class SettingsPage(private val ctx: Context, title: String, onBack: () -> Unit) {
    private fun dp(v: Int) = Ui.dp(ctx, v)
    private val refreshers = mutableListOf<() -> Unit>()
    private val categories=title=="Settings"
    private val categoryList=LinearLayout(ctx).apply {orientation=LinearLayout.VERTICAL}
    private var activeCategory:View?=null
    private val headerTitle=Ui.text(ctx,title,24f,Ui.TEXT,Ui.LIGHT).apply {setPadding(dp(12),0,0,0)}

    val root: LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Ui.BG)
        setPadding(dp(18), dp(40), dp(18), 0)
    }
    private val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, dp(36)) }
    val scroll = ScrollView(ctx).apply { addView(body); isVerticalScrollBarEnabled = false }

    init {
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Ui.iconButton(ctx, R.drawable.ic_back, "Back") { if(!backToCategories())onBack() })
        head.addView(headerTitle,LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f))
        if(categories)body.addView(categoryList)
        root.addView(head)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun refresh() = refreshers.forEach { it() }
    fun backToCategories():Boolean {
        val active=activeCategory ?: return false
        active.visibility=View.GONE;activeCategory=null;categoryList.visibility=View.VISIBLE
        headerTitle.text="Settings";scroll.scrollTo(0,0);return true
    }

    /** A titled card of rows; [hint] is a short line under the card ("Try: …"). */
    fun section(title: String, hint: String? = null, build: Group.() -> Unit) {
        val content=LinearLayout(ctx).apply {orientation=LinearLayout.VERTICAL}
        content.addView(Ui.text(ctx,title.uppercase(),12f,Ui.ACCENT_SOFT,Ui.MEDIUM).apply {letterSpacing=.06f;setPadding(dp(6),dp(18),0,dp(8))})
        val card=LinearLayout(ctx).apply {orientation=LinearLayout.VERTICAL;background=Ui.card(ctx,18)}
        content.addView(card);Group(card).build()
        if(hint!=null)content.addView(Ui.text(ctx,hint,13f,Ui.FAINT).apply {setPadding(dp(8),dp(8),dp(8),0)})
        body.addView(content)
        if(categories) {
            content.visibility=View.GONE
            val category=LinearLayout(ctx).apply {
                orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;minimumHeight=dp(76)
                setPadding(dp(18),dp(12),dp(18),dp(12));background=Ui.card(ctx,18);isClickable=true;isFocusable=true
                contentDescription="$title settings, open category"
                addView(Ui.text(ctx,title,18f,Ui.TEXT,Ui.MEDIUM),LinearLayout.LayoutParams(0,-2,1f))
                addView(Ui.icon(ctx,R.drawable.ic_chevron,20,Ui.ACCENT_SOFT))
                setOnClickListener {
                    activeCategory?.visibility=View.GONE;activeCategory=content
                    categoryList.visibility=View.GONE;content.visibility=View.VISIBLE;headerTitle.text=title
                    scroll.scrollTo(0,0);refresh();headerTitle.announceForAccessibility(title+" settings")
                }
            }
            categoryList.addView(category,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(10)})
        }
    }

    inner class Group(private val card: LinearLayout) {

        private fun row(icon: Int?, title: String, danger: Boolean = false): Triple<LinearLayout, TextView, TextView> {
            if (card.childCount > 0) card.addView(View(ctx).apply { setBackgroundColor(Ui.LINE) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { leftMargin = dp(if (icon != null) 56 else 16) })
            val r = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(64)
                setPadding(dp(16), dp(10), dp(14), dp(10))
                isClickable = true; isFocusable = true
                background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(Color.parseColor("#22B8A6FF")), null,
                    android.graphics.drawable.ColorDrawable(Color.WHITE))
            }
            if (icon != null) r.addView(Ui.icon(ctx, icon, 22, if (danger) Ui.END else Ui.ACCENT_SOFT),
                LinearLayout.LayoutParams(dp(22), dp(22)).apply { rightMargin = dp(18) })
            val words = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            val t = Ui.text(ctx, title, 16f, if (danger) Ui.END else Ui.TEXT, Ui.REGULAR)
            val sub = Ui.text(ctx, "", 13f, Ui.DIM).apply { setPadding(0, dp(3), 0, 0); visibility = View.GONE }
            words.addView(t); words.addView(sub)
            r.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            return Triple(r, t, sub)
        }

        private fun setSub(sub: TextView, s: String?) {
            sub.text = s.orEmpty(); sub.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
        }

        private fun switchView() = SwitchCompat(ctx).apply {
            isClickable = false; isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val states = arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(states, intArrayOf(Color.parseColor("#4A4560"), Color.WHITE, Color.parseColor("#CFC9E6")))
            trackTintList = ColorStateList(states, intArrayOf(Color.parseColor("#2A2639"), Ui.ACCENT, Color.parseColor("#3A3550")))
        }

        /** Screen readers hear "<title>, switch, on/off". */
        private fun announceAsSwitch(row: View, sw: SwitchCompat) {
            row.accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = "android.widget.Switch"
                    info.isCheckable = true; info.isChecked = sw.isChecked
                }
            }
        }

        /** An app setting with an on/off switch. */
        fun toggle(icon: Int, title: String, subtitle: String? = null, isOn: () -> Boolean,
                   enabled: () -> Boolean = { true }, onChange: (Boolean) -> Unit) {
            val (r, t, sub) = row(icon, title)
            setSub(sub, subtitle)
            val sw = switchView()
            r.addView(sw)
            announceAsSwitch(r, sw)
            r.setOnClickListener {
                if (!enabled()) return@setOnClickListener
                val now = !isOn()
                onChange(now)
                refresh()
            }
            refreshers += {
                val en = enabled()
                sw.isChecked = isOn(); sw.isEnabled = en
                r.alpha = if (en) 1f else 0.45f
                t.setTextColor(Ui.TEXT)
            }
            refreshers.last()()
        }

        /**
         * Something Android has to allow. The switch shows whether it's allowed; tapping it
         * when it's off asks (or opens Android's page for it). Android doesn't let apps take a
         * permission back, so tapping it when it's on opens [manage] if given.
         */
        fun permission(icon: Int, title: String, subtitle: () -> String?, granted: () -> Boolean,
                       request: () -> Unit, manage: (() -> Unit)? = null) {
            val (r, _, sub) = row(icon, title)
            val sw = switchView()
            r.addView(sw)
            announceAsSwitch(r, sw)
            r.setOnClickListener { if (granted()) manage?.invoke() else request() }
            refreshers += { sw.isChecked = granted(); setSub(sub, subtitle()) }
            refreshers.last()()
        }

        /** A choice between a few values, as segmented buttons under the title. */
        fun choice(icon: Int, title: String, options: List<Pair<String, String>>, get: () -> String, set: (String) -> Unit) {
            val (r, _, _) = row(icon, title)
            r.isClickable = false
            r.orientation = LinearLayout.VERTICAL
            r.gravity = Gravity.START
            // move icon + words into a header line, segmented control under it
            val header = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            while (r.childCount > 0) { val c = r.getChildAt(0); r.removeViewAt(0); header.addView(c) }
            r.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            val seg = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                background = Ui.round(Ui.BG, dp(22).toFloat(), Ui.LINE, dp(1))
                setPadding(dp(3), dp(3), dp(3), dp(3))
            }
            val buttons = options.map { (value, label) ->
                TextView(ctx).apply {
                    text = label; textSize = 14f; gravity = Gravity.CENTER; typeface = Ui.REGULAR
                    isClickable = true; isFocusable = true
                    setOnClickListener { set(value); refresh() }
                    seg.addView(this, LinearLayout.LayoutParams(0, dp(40), 1f))
                }
            }
            r.addView(seg, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12); leftMargin = dp(40) })
            refreshers += {
                val cur = get()
                options.forEachIndexed { i, (value, label) ->
                    val on = value == cur
                    buttons[i].background = if (on) Ui.round(Ui.ON_BG, dp(19).toFloat()) else null
                    buttons[i].setTextColor(if (on) Ui.TEXT else Ui.DIM)
                    buttons[i].typeface = if (on) Ui.MEDIUM else Ui.REGULAR
                    buttons[i].contentDescription = "$title: $label" + if (on) ", selected" else ""
                }
            }
            refreshers.last()()
        }

        /** Opens something: a sub-page, a dialog or Android's own settings. Shows its current value. */
        fun link(icon: Int, title: String, value: () -> String? = { null }, onTap: () -> Unit) {
            val (r, _, sub) = row(icon, title)
            r.addView(Ui.icon(ctx, R.drawable.ic_chevron, 18, Ui.FAINT), LinearLayout.LayoutParams(dp(18), dp(18)))
            r.setOnClickListener { onTap() }
            refreshers += { setSub(sub, value()) }
            refreshers.last()()
        }

        /** Read-only information (server address, device id). */
        fun info(icon: Int, title: String, value: () -> String) {
            val (r, _, sub) = row(icon, title)
            r.isClickable = false; r.isFocusable = true
            r.background = null
            sub.maxLines = 2; sub.ellipsize = TextUtils.TruncateAt.END
            refreshers += { setSub(sub, value()) }
            refreshers.last()()
        }

        /** A red action, e.g. "Unpair this phone". */
        fun danger(icon: Int, title: String, onTap: () -> Unit) {
            val (r, _, _) = row(icon, title, danger = true)
            r.setOnClickListener { onTap() }
        }
    }
}
