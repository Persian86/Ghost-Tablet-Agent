package com.adam.ghosttablet

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout

/** What a page shows instead of itself while it's above the limit here. */
internal class ChildLock(context:Context,title:String,text:String,what:String):LinearLayout(context) {
    init {
        orientation=VERTICAL;gravity=Gravity.CENTER;setBackgroundColor(GalaxyHome.SKY);isClickable=true
        setPadding(Ui.dp(context,32),Ui.dp(context,32),Ui.dp(context,32),Ui.dp(context,32))
        addView(Ui.icon(context,R.drawable.ic_lock,56,Ui.ACCENT_SOFT))
        addView(Ui.text(context,title,28f,Ui.TEXT,Ui.MEDIUM).apply {gravity=Gravity.CENTER;setPadding(0,Ui.dp(context,18),0,Ui.dp(context,8))})
        addView(Ui.text(context,text,18f,Ui.TEXT2).apply {gravity=Gravity.CENTER;setPadding(0,0,0,Ui.dp(context,26))})
        addView(Ui.text(context,"I'm a grown-up",18f,Ui.BG,Ui.MEDIUM).apply {
            gravity=Gravity.CENTER;minHeight=Ui.dp(context,56);background=Ui.round(Ui.ACCENT,Ui.dp(context,28).toFloat())
            setPadding(Ui.dp(context,32),0,Ui.dp(context,32),0);isClickable=true;isFocusable=true
            setOnClickListener {GrownUpActivity.open(context,what)}
        },LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT))
    }
}
