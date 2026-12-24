package com.adam.ghosttablet

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.min

/** Which tiles go round on the Galaxy screen, and in what order. Kept on this device. */
internal object GalaxyArrange {
    private fun prefs(c:Context)=c.getSharedPreferences("ghost_ui",Context.MODE_PRIVATE)
    private fun words(c:Context,key:String)=prefs(c).getString(key,"").orEmpty().split(",").filter {it.isNotBlank()}
    private fun save(c:Context,order:List<String>,hidden:Set<String>) {
        prefs(c).edit().putString("galaxy_order",order.joinToString(",")).putString("galaxy_hidden",hidden.joinToString(",")).apply()
    }
    fun apply(c:Context,cards:List<GalaxyCard>)=GalaxyCards.arrange(cards,words(c,"galaxy_order"),words(c,"galaxy_hidden").toSet())

    fun show(a:AppCompatActivity,all:List<GalaxyCard>,changed:()->Unit) {
        fun dp(v:Int)=Ui.dp(a,v)
        val dialog=Dialog(a).apply {requestWindowFeature(Window.FEATURE_NO_TITLE)}
        val rows=LinearLayout(a).apply {orientation=LinearLayout.VERTICAL}
        var order=all.map {it.id};var hidden=setOf<String>();var draw={}
        fun read() {val mine=words(a,"galaxy_order");order=mine.filter {id->all.any {it.id==id}}+all.map {it.id}.filter {it !in mine};hidden=words(a,"galaxy_hidden").toSet()}
        fun keep(o:List<String>,h:Set<String>) {order=o;hidden=h;save(a,o,h);draw();changed()}
        fun button(text:String,says:String,on:Boolean=true,go:()->Unit)=Ui.text(a,text,15f,if(on)Ui.TEXT else Ui.DIM,Ui.MEDIUM).apply {
            gravity=Gravity.CENTER;minWidth=dp(48);minHeight=dp(48);setPadding(dp(12),0,dp(12),0)
            background=Ui.round(Ui.SURFACE2,dp(24).toFloat(),Ui.LINE,dp(1));contentDescription=says;isEnabled=on;alpha=if(on)1f else .35f;isFocusable=on
            if(on)setOnClickListener {go()}
        }
        draw={
            rows.removeAllViews()
            order.forEachIndexed {i,id->
                val card=all.first {it.id==id};val off=id in hidden;val name=if(id=="notes")"Notes" else card.value
                fun move(by:Int)=keep(order.toMutableList().apply {add(i+by,removeAt(i))},hidden)
                rows.addView(LinearLayout(a).apply {
                    orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(4),dp(4),dp(4),dp(4))
                    addView(Ui.icon(a,card.icon,24,card.color).apply {alpha=if(off).35f else 1f},LinearLayout.LayoutParams(dp(24),dp(24)))
                    addView(Ui.text(a,name,17f,if(off)Ui.DIM else Ui.TEXT).apply {setPadding(dp(14),0,dp(8),0)},LinearLayout.LayoutParams(0,-2,1f))
                    val gap={LinearLayout.LayoutParams(-2,dp(48)).apply {leftMargin=dp(6)}}
                    addView(button(if(off)"Show" else "Hide",if(off)"Show $name" else "Hide $name",off || order.count {it !in hidden}>1){keep(order,if(off)hidden-id else hidden+id)},gap())
                    addView(button("▲","Move $name earlier",i>0){move(-1)},gap());addView(button("▼","Move $name later",i<order.lastIndex){move(1)},gap())
                })
            }
        }
        val head=LinearLayout(a).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(6),0,0,dp(10))}
        head.addView(Ui.text(a,"Arrange tiles",22f,Ui.TEXT,Ui.MEDIUM),LinearLayout.LayoutParams(0,-2,1f))
        head.addView(button("Reset","Put every tile back where it was"){save(a,emptyList(),emptySet());read();draw();changed()})
        head.addView(Ui.iconButton(a,R.drawable.ic_close,"Close",44,Ui.SURFACE2,Ui.TEXT2,border=false) {dialog.dismiss()},LinearLayout.LayoutParams(dp(44),dp(44)).apply {leftMargin=dp(8)})
        dialog.setContentView(LinearLayout(a).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(16),dp(16),dp(16));background=Ui.round(Color.rgb(12,12,32),dp(28).toFloat(),0x33FFFFFF,dp(1))
            addView(head);addView(ScrollView(a).apply {isVerticalScrollBarEnabled=false;addView(rows)},LinearLayout.LayoutParams(-1,-2,1f))
        })
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(min((a.resources.displayMetrics.widthPixels*.94f).toInt(),dp(600)),-2)
        read();draw();dialog.show()
    }
}
