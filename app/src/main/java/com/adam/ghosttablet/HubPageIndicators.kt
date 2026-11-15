package com.adam.ghosttablet

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/** A safe place to tap or swipe, above Android's reserved Home-gesture area. */
internal class HubPageIndicators(context:Context,private val select:(HubNavigation.Page)->Unit,
                                  private val step:(Int)->Unit):LinearLayout(context) {
    private val title=Ui.text(context,"",12f,Ui.TEXT2).apply {gravity=Gravity.CENTER}
    private val dots=linkedMapOf<HubNavigation.Page,TextView>()
    init {
        orientation=VERTICAL;gravity=Gravity.CENTER
        background=FrostedUi.glass(context,18)
        addView(title,LayoutParams(-1,-2))
        val row=LinearLayout(context).apply {gravity=Gravity.CENTER_VERTICAL}
        fun button(text:String,description:String,click:()->Unit)=Ui.text(context,text,20f,Ui.TEXT2).apply {
            gravity=Gravity.CENTER;isClickable=true;isFocusable=true;contentDescription=description
            setOnClickListener {click()}
        }
        row.addView(button("‹","Previous page"){step(1)},LayoutParams(Ui.dp(context,48),Ui.dp(context,48)))
        HubNavigation.Page.values().forEachIndexed {i,page->
            val dot=button("○","${page.title}, page ${i+1} of ${HubNavigation.Page.values().size}"){select(page)}
            dots[page]=dot;row.addView(dot,LayoutParams(0,Ui.dp(context,48),1f))
        }
        row.addView(button("›","Next page"){step(-1)},LayoutParams(Ui.dp(context,48),Ui.dp(context,48)))
        addView(row,LayoutParams(-1,-2))
    }
    fun show(page:HubNavigation.Page){
        title.text="${page.title} · ${page.ordinal+1} / ${dots.size}"
        dots.forEach {(p,v)->v.isSelected=p==page;v.text=if(p==page)"●" else "○";v.setTextColor(if(p==page)Ui.ACCENT_SOFT else Ui.DIM)}
    }
}
