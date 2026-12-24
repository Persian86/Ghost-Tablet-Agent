package com.adam.ghosttablet

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min

/** Is everything working? The house's own check, problems first, each with what to do about it. */
internal object GalaxyHealth {
    fun headline(problems:Int)=when(problems){0->"Everything's working";1->"1 thing needs a look";else->"$problems things need a look"}
    fun ago(seconds:Long)=when {seconds<60->"just now";seconds<3600->"${seconds/60} min ago";else->"${seconds/3600} h ago"}

    fun show(a:AppCompatActivity) {
        fun dp(v:Int)=Ui.dp(a,v)
        val dialog=Dialog(a).apply {requestWindowFeature(Window.FEATURE_NO_TITLE)}
        val title=Ui.text(a,"Checking…",22f,Ui.TEXT,Ui.MEDIUM);val at=Ui.text(a,"",13f,Ui.DIM).apply {setPadding(0,dp(3),0,0)}
        val rows=LinearLayout(a).apply {orientation=LinearLayout.VERTICAL}
        var opened=setOf<String>();var report:JSONObject?=null;var asking=false

        fun line(ok:Boolean,name:String,detail:String,fix:String,size:Float)=LinearLayout(a).apply {
            orientation=LinearLayout.HORIZONTAL;setPadding(dp(8),dp(10),dp(8),dp(10))
            addView(View(a).apply {background=Ui.round(if(ok)GalaxyCards.GREEN else GalaxyCards.CORAL,dp(6).toFloat())},LinearLayout.LayoutParams(dp(12),dp(12)).apply {topMargin=dp(4);rightMargin=dp(14)})
            addView(LinearLayout(a).apply {
                orientation=LinearLayout.VERTICAL
                addView(Ui.text(a,name,size,Ui.TEXT,Ui.MEDIUM))
                if(detail.isNotBlank())addView(Ui.text(a,detail.replaceFirstChar {it.uppercase()},14f,Ui.TEXT2).apply {setPadding(0,dp(3),0,0)})
                if(fix.isNotBlank())addView(Ui.text(a,fix,14f,GalaxyCards.AMBER).apply {setPadding(0,dp(3),0,0)})
            },LinearLayout.LayoutParams(0,-2,1f))
            contentDescription="$name, ${if(ok)"working" else "needs a look"}. $detail $fix"
        }
        fun draw() {
            rows.removeAllViews()
            val r=report
            if(r==null) {
                title.text="Ghost Server isn't answering";at.text=""
                rows.addView(line(false,"Ghost Server","This device can't reach it.","Check this device is on the home Wi-Fi and the AI PC is switched on. The rest can't be checked until it's back.",16f));return
            }
            title.text=headline(r.optInt("problems"));at.text="Checked "+ago((System.currentTimeMillis()/1000-r.optLong("at")).coerceAtLeast(0))
            val checks=r.optJSONArray("checks") ?: JSONArray()
            rows.addView(line(true,"Ghost Server","answering","",16f))
            for(i in 0 until checks.length()) {
                val c=checks.optJSONObject(i) ?: continue;val name=c.optString("name");val inside=c.optJSONArray("items")
                rows.addView(line(c.optBoolean("ok"),name,c.optString("detail")+(if(inside!=null && name !in opened)" · tap to see each one" else ""),c.optString("fix"),16f).apply {
                    if(inside!=null){isFocusable=true;setOnClickListener {opened=if(name in opened)opened-name else opened+name;draw()}}
                })
                if(inside!=null && name in opened)for(k in 0 until inside.length())inside.optJSONObject(k)?.let {
                    rows.addView(line(it.optBoolean("ok"),it.optString("name"),it.optString("detail"),"",15f).apply {setPadding(dp(34),dp(6),dp(8),dp(6))})
                }
            }
        }
        fun ask(fresh:Boolean) {
            if(asking)return
            asking=true;title.text="Checking…"
            a.lifecycleScope.launch {
                val r=withContext(Dispatchers.IO) {try {ServerApi(a).houseHealth(fresh)}catch(e:Exception){if(e.message.orEmpty().contains("404"))JSONObject().put("old",true) else null}}
                asking=false
                if(!dialog.isShowing)return@launch
                if(r?.optBoolean("old")==true){title.text="Ghost Server needs its update";at.text="Health arrives with the next server update.";return@launch}
                report=r;draw()
            }
        }
        val head=LinearLayout(a).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(6),0,0,dp(10))}
        head.addView(Ui.icon(a,R.drawable.ic_heart,24,GalaxyCards.CORAL))
        head.addView(LinearLayout(a).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(12),0,dp(8),0);addView(title);addView(at)},LinearLayout.LayoutParams(0,-2,1f))
        head.addView(Ui.text(a,"Check again",15f,Ui.TEXT,Ui.MEDIUM).apply {
            gravity=Gravity.CENTER;minHeight=dp(44);setPadding(dp(16),0,dp(16),0);background=Ui.round(Ui.SURFACE2,dp(22).toFloat(),Ui.LINE,dp(1));isFocusable=true;setOnClickListener {ask(true)}
        })
        head.addView(Ui.iconButton(a,R.drawable.ic_close,"Close",44,Ui.SURFACE2,Ui.TEXT2,border=false) {dialog.dismiss()},LinearLayout.LayoutParams(dp(44),dp(44)).apply {leftMargin=dp(8)})
        dialog.setContentView(LinearLayout(a).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(16),dp(16),dp(16));background=Ui.round(Color.rgb(12,12,32),dp(28).toFloat(),0x33FFFFFF,dp(1))
            addView(head);addView(ScrollView(a).apply {isVerticalScrollBarEnabled=false;addView(rows)},LinearLayout.LayoutParams(-1,-2,1f))
        })
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(min((a.resources.displayMetrics.widthPixels*.94f).toInt(),dp(640)),-2)
        dialog.show();ask(false)
    }
}
