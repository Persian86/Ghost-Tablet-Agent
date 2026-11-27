package com.adam.ghosttablet

import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView

internal object HubWidgetEditor {
    fun show(context:Context,changed:()->Unit) {
        fun dp(n:Int)=Ui.dp(context,n)
        val widgets=HubWidgetSettings.widgets(context).toMutableList()
        var seconds=HubWidgetSettings.seconds(context)
        var ghostSize=HubWidgetSettings.ghostDp(context)
        val body=LinearLayout(context).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(8),dp(16),dp(16))}
        fun button(text:String,description:String,action:()->Unit)=Ui.text(context,text,15f,Ui.TEXT).apply {
            gravity=Gravity.CENTER;minHeight=dp(48);setPadding(dp(12),0,dp(12),0);background=FrostedUi.glass(context,12)
            isClickable=true;isFocusable=true;contentDescription=description;setOnClickListener {action()}
        }
        fun draw() {
            body.removeAllViews()
            body.addView(Ui.text(context,"Home shows Ghost, the weather and fire warnings, news and the front door camera. Notes, Shopping and the calendar have their own pages: swipe in from the edge or just ask Ghost.",14f,Ui.TEXT2))
            body.addView(button("Return Home: "+if(seconds==0)"Never" else "$seconds seconds","Change idle return time") {
                val values=intArrayOf(30,60,120,300,0)
                AlertDialog.Builder(context).setTitle("Return Home when idle").setItems(arrayOf("30 seconds","1 minute","2 minutes","5 minutes","Never")) {_,which->seconds=values[which];draw()}.show()
            },LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(16)})
        }
        draw()
        AlertDialog.Builder(context).setTitle("Home screen").setView(ScrollView(context).apply {addView(body)})
            .setPositiveButton("Save") {_,_->HubWidgetSettings.save(context,widgets,seconds,ghostSize);changed()}
            .setNeutralButton("Reset") {_,_->HubWidgetSettings.save(context,HubWidgetLayout.defaults,60,124);changed()}
            .setNegativeButton("Cancel",null).show()
    }
}
