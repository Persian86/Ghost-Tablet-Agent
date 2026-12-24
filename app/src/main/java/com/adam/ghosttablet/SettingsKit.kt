package com.adam.ghosttablet

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat

/**
 * The settings screen: Ghost and how much he moves on the left, everything you can change on the right, in clear glass
 * cards with real on/off switches, permission rows whose switch shows whether Android has allowed it, choices and links.
 * On a narrow screen it's one column. Call refresh() when the screen comes back (e.g. from Android's own settings) so
 * every switch shows the truth.
 */
class SettingsPage(private val ctx: Context, title: String, onBack: () -> Unit) {
    private fun dp(v: Int) = Ui.dp(ctx, v)
    private val refreshers = mutableListOf<() -> Unit>()
    private val categories=title=="Settings"
    private val wide=ctx.resources.displayMetrics.let {it.widthPixels>it.heightPixels && it.widthPixels>=Ui.dp(ctx,840)}
    private val categoryList=LinearLayout(ctx).apply {orientation=LinearLayout.VERTICAL}
    private val menu=LinearLayout(ctx).apply {orientation=LinearLayout.VERTICAL;background=glass();setPadding(dp(20),dp(6),dp(20),dp(6))}
    private var activeCategory:View?=null
    private val headerTitle=Ui.text(ctx,title,if(wide)40f else 30f,Color.WHITE,Ui.MEDIUM).apply {letterSpacing=-.04f}
    private fun glass()=GalaxyGlass.of(dp(28).toFloat())

    private val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(if(wide)40 else 8), 0, dp(36)) }
    private val scroll = ScrollView(ctx).apply { addView(body); isVerticalScrollBarEnabled = false }
    /** Ghost stands beside the settings, or up in the corner when there's no room for that. */
    private val stars = GalaxyStars(ctx, GalaxySpot(246f, 370f, 1.05f, 335f, 84f, .3f))
    val root = FrameLayout(ctx).apply { setBackgroundColor(GalaxyHome.SKY); addView(stars, FrameLayout.LayoutParams(-1, -1)) }

    init {
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Ui.iconButton(ctx, R.drawable.ic_back, "Back", 48, GalaxyGlass.FILL, Color.WHITE) { if(!backToCategories())onBack() })
        head.addView(headerTitle,LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f).apply {leftMargin=dp(14)})
        val movement=if(!categories)null else LinearLayout(ctx).apply {
            orientation=LinearLayout.VERTICAL
            addView(Ui.text(ctx,"Movement",17f,Color.WHITE,Ui.MEDIUM).apply {setPadding(dp(4),0,0,dp(10))})
            addView(segments("Movement",GalaxyMotion.CHOICES,{GalaxyMotion.get(ctx)}) {GalaxyMotion.set(ctx,it);stars.field.motion(GalaxyMotion.speed(ctx))})
        }
        if(categories)body.addView(categoryList)
        if(wide) {
            val across=ctx.resources.displayMetrics.widthPixels;val left=(across*.4f).toInt()
            root.addView(head,FrameLayout.LayoutParams(left-dp(56),-2).apply {setMargins(dp(36),dp(36),0,0)})
            movement?.let {root.addView(it,FrameLayout.LayoutParams(left-dp(100),-2,Gravity.BOTTOM or Gravity.START).apply {setMargins(dp(44),0,0,dp(44))})}
            root.addView(scroll,FrameLayout.LayoutParams(-1,-1).apply {setMargins(left,0,dp(44),0)})
        }else {
            val column=LinearLayout(ctx).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(18),dp(40),dp(18),0)}
            column.addView(head,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(18);rightMargin=dp(96)})
            movement?.let {categoryList.addView(it,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(18)})}
            column.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            root.addView(column,FrameLayout.LayoutParams(-1,-1))
        }
        if(categories)categoryList.addView(menu)
    }

    fun refresh() = refreshers.forEach { it() }
    fun backToCategories():Boolean {
        val active=activeCategory ?: return false
        active.visibility=View.GONE;activeCategory=null;categoryList.visibility=View.VISIBLE
        headerTitle.text="Settings";scroll.scrollTo(0,0);return true
    }

    /** A few things people change often, above everything else. */
    fun quick(build:Group.()->Unit) {
        val card=LinearLayout(ctx).apply {orientation=LinearLayout.VERTICAL;background=glass();setPadding(dp(4),dp(6),dp(4),dp(6))}
        Group(card).build()
        categoryList.addView(card,categoryList.indexOfChild(menu),LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(20)})
    }

    /** A titled card of rows; [hint] is a short line under the card ("Try: …"). [value] shows beside its name in the list. */
    fun section(title: String, hint: String? = null, value: (() -> String?)? = null, build: Group.() -> Unit) {
        val content=LinearLayout(ctx).apply {orientation=LinearLayout.VERTICAL}
        // Opened from the list, the name is already at the top of the page.
        if(!categories)content.addView(Ui.text(ctx,title,17f,Color.WHITE,Ui.MEDIUM).apply {setPadding(dp(6),dp(20),0,dp(10))})
        val card=LinearLayout(ctx).apply {orientation=LinearLayout.VERTICAL;background=glass();setPadding(dp(4),dp(6),dp(4),dp(6))}
        content.addView(card);val group=Group(card).apply(build)
        if(hint!=null)content.addView(Ui.text(ctx,hint,14f,Ui.TEXT2).apply {setPadding(dp(20),dp(12),dp(20),0)})
        body.addView(content)
        if(categories) {
            content.visibility=View.GONE
            val now=Ui.text(ctx,"",15f,Ui.TEXT2).apply {maxLines=1;ellipsize=TextUtils.TruncateAt.END;gravity=Gravity.END}
            menu.addView(LinearLayout(ctx).apply {
                orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;minimumHeight=dp(58);isClickable=true;isFocusable=true
                addView(Ui.icon(ctx,group.picture ?: R.drawable.ic_settings,22,GalaxyCards.VIOLET),LinearLayout.LayoutParams(dp(22),dp(22)).apply {rightMargin=dp(16)})
                addView(Ui.text(ctx,title,18f,Color.WHITE,Ui.MEDIUM))
                addView(now,LinearLayout.LayoutParams(0,-2,1f).apply {leftMargin=dp(16);rightMargin=dp(10)})
                addView(Ui.icon(ctx,R.drawable.ic_chevron,18,Ui.TEXT2))
                val say={contentDescription="$title settings"+(value?.invoke()?.let {", $it"} ?: "")}
                refreshers+={now.text=value?.invoke().orEmpty();say()};refreshers.last()()
                setOnClickListener {
                    activeCategory?.visibility=View.GONE;activeCategory=content
                    categoryList.visibility=View.GONE;content.visibility=View.VISIBLE;headerTitle.text=title
                    scroll.scrollTo(0,0);refresh();headerTitle.announceForAccessibility(title+" settings")
                }
            })
        }
    }

    /** One of a few values, side by side. */
    private fun segments(title:String,options:List<Pair<String,String>>,get:()->String,set:(String)->Unit):View {
        val seg = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GalaxyGlass.of(dp(26).toFloat())
            setPadding(dp(5), dp(5), dp(5), dp(5))
        }
        val buttons = options.map { (value, label) ->
            TextView(ctx).apply {
                text = label; textSize = 15f; gravity = Gravity.CENTER; typeface = Ui.MEDIUM; maxLines = 2
                isClickable = true; isFocusable = true
                setOnClickListener { set(value); refresh() }
                seg.addView(this, LinearLayout.LayoutParams(0, dp(44), 1f))
            }
        }
        refreshers += {
            val cur = get()
            options.forEachIndexed { i, (value, label) ->
                val on = value == cur
                buttons[i].background = if (on) Ui.round(Color.WHITE, dp(22).toFloat()) else null
                buttons[i].setTextColor(if (on) Color.rgb(11, 10, 28) else Color.WHITE)
                buttons[i].contentDescription = "$title: $label" + if (on) ", selected" else ""
            }
        }
        refreshers.last()()
        return seg
    }

    inner class Group(private val card: LinearLayout) {
        /** Its first row's picture stands for the whole group in the list. */
        internal var picture: Int? = null
            private set

        private fun row(icon: Int?, title: String, danger: Boolean = false): Triple<LinearLayout, TextView, TextView> {
            if (picture == null) picture = icon
            val r = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(64)
                setPadding(dp(16), dp(10), dp(14), dp(10))
                isClickable = true; isFocusable = true
                background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(Color.parseColor("#22B8A6FF")), null,
                    android.graphics.drawable.ColorDrawable(Color.WHITE))
            }
            if (icon != null) r.addView(Ui.icon(ctx, icon, 22, if (danger) Ui.END else GalaxyCards.VIOLET),
                LinearLayout.LayoutParams(dp(22), dp(22)).apply { rightMargin = dp(18) })
            val words = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            val t = Ui.text(ctx, title, 17f, if (danger) Ui.END else Ui.TEXT, Ui.REGULAR)
            val sub = Ui.text(ctx, "", 13f, Ui.DIM).apply { setPadding(0, dp(4), 0, 0); visibility = View.GONE }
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
            trackTintList = ColorStateList(states, intArrayOf(Color.parseColor("#2A2639"), Color.parseColor("#8E7BFF"), Color.parseColor("#3A3B52")))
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
            r.addView(segments(title, options, get, set), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12); leftMargin = dp(40) })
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
