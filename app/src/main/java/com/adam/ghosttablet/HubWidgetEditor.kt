package com.adam.ghosttablet

import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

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
            body.addView(Ui.text(context,"Choose widgets, change their size and move them up or down. Changes apply when you tap Save.",14f,Ui.TEXT2))
            widgets.forEachIndexed {i,w->
                val row=LinearLayout(context).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(0,dp(8),0,0)}
                val title=HubWidgetLayout.titles[w.id].orEmpty()
                row.addView(CheckBox(context).apply {text=title;setTextColor(Ui.TEXT);isChecked=w.enabled
                    setOnCheckedChangeListener {_,on->widgets[i]=widgets[i].copy(enabled=on)}},LinearLayout.LayoutParams(0,-2,1f))
                row.addView(button(w.size.name.lowercase().replaceFirstChar {it.uppercase()},"Size for $title") {
                    val sizes=HubWidgetLayout.Size.values()
                    AlertDialog.Builder(context).setTitle("$title size").setItems(arrayOf("Compact","Tall","Wide")) {_,which->widgets[i]=widgets[i].copy(size=sizes[which]);draw()}.show()
                })
                row.addView(button("↑","Move $title earlier") {if(i>0){val item=widgets.removeAt(i);widgets.add(i-1,item);draw()}}.apply {isEnabled=i>0})
                row.addView(button("↓","Move $title later") {if(i<widgets.lastIndex){val item=widgets.removeAt(i);widgets.add(i+1,item);draw()}}.apply {isEnabled=i<widgets.lastIndex})
                body.addView(row)
            }
            val ghostValues=intArrayOf(96,124,156,188,216)
            val ghostLabels=arrayOf("Small","Standard","Large","Extra large","Largest")
            body.addView(button("Ghost size: "+ghostLabels[ghostValues.indexOf(ghostSize)],"Change Home Ghost size") {
                AlertDialog.Builder(context).setTitle("Home Ghost size").setItems(ghostLabels) {_,which->ghostSize=ghostValues[which];draw()}.show()
            },LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(16)})
            body.addView(button("Return Home: "+if(seconds==0)"Never" else "$seconds seconds","Change idle return time") {
                val values=intArrayOf(30,60,120,300,0)
                AlertDialog.Builder(context).setTitle("Return Home when idle").setItems(arrayOf("30 seconds","1 minute","2 minutes","5 minutes","Never")) {_,which->seconds=values[which];draw()}.show()
            },LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(16)})
        }
        draw()
        AlertDialog.Builder(context).setTitle("Home widgets & layout").setView(ScrollView(context).apply {addView(body)})
            .setPositiveButton("Save") {_,_->HubWidgetSettings.save(context,widgets,seconds,ghostSize);changed()}
            .setNeutralButton("Reset") {_,_->HubWidgetSettings.save(context,HubWidgetLayout.defaults,60,124);changed()}
            .setNegativeButton("Cancel",null).show()
    }
}
