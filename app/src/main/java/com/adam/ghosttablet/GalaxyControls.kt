package com.adam.ghosttablet

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.Window
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.min

/** The finer controls behind a favourite: the temperature and mode of a heater or aircon, or how bright a light is. */
internal object GalaxyControls {
    fun degrees(v:Double)=if(v.isNaN())"–" else if(v==Math.rint(v))"${v.toInt()}°" else "$v°"
    /** One step warmer or cooler, stopping at the unit's own limits. */
    fun step(now:Double,by:Int,c:JSONObject):Double {
        val least=c.optDouble("min",7.0);val most=c.optDouble("max",35.0)
        val from=if(now.isNaN())c.optDouble("current",21.0).let {if(it.isNaN())21.0 else Math.rint(it)} else now
        return (from+by*c.optDouble("step",1.0)).coerceIn(least,most)
    }
    private fun mode(m:String)=when(m){"off"->"Off";"heat"->"Heat";"cool"->"Cool";"heat_cool","auto"->"Auto";"dry"->"Dry";"fan_only"->"Fan";else->m.replace('_',' ')}
    /** "Heat to 22°, room 24.5°" */
    fun says(t:JSONObject):String {
        val c=t.optJSONObject("climate") ?: return mode(t.optString("state"))
        val room=c.optDouble("current").let {if(it.isNaN())"" else ", room ${degrees(it)}"}
        val state=t.optString("state")
        return mode(state)+(if(state=="off" || c.optDouble("target").isNaN())"" else " to ${degrees(c.optDouble("target"))}")+room
    }

    fun show(a:AppCompatActivity,start:JSONObject,changed:(JSONObject)->Unit) {
        fun dp(v:Int)=Ui.dp(a,v)
        var tile=start;val id=start.optString("entity_id");val name=start.optString("name")
        val dialog=Dialog(a).apply {requestWindowFeature(Window.FEATURE_NO_TITLE)}
        val body=LinearLayout(a).apply {orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_HORIZONTAL}
        var draw={};var waiting:Job?=null
        fun send(action:String)=a.lifecycleScope.launch {
            val r=withContext(Dispatchers.IO) {try {ServerApi(a).homeSwitch(id,action)}catch(e:Exception){JSONObject().put("ok",false).put("error",e.message)}}
            if(!r.optBoolean("ok"))Toast.makeText(a,r.optString("error").ifBlank {"Didn't work"},Toast.LENGTH_SHORT).show()
            r.optJSONObject("tile")?.let {
                // A unit can take a few seconds to report back: show what was asked for, not what it was before.
                if(action.startsWith("temp:"))it.optJSONObject("climate")?.put("target",action.drop(5).toDouble())
                if(action.startsWith("mode:"))it.put("state",action.drop(5))
                if(waiting?.isActive!=true)tile=it
                changed(it)
            }
            draw()
        }
        fun button(text:String,on:Boolean,size:Float,says:String,go:()->Unit)=Ui.text(a,text,size,if(on)Color.rgb(24,20,40) else Ui.TEXT,Ui.MEDIUM).apply {
            gravity=Gravity.CENTER;background=Ui.round(if(on)GalaxyCards.YELLOW else Ui.SURFACE2,dp(28).toFloat(),Ui.LINE,dp(1));isFocusable=true;contentDescription=says;isSelected=on
            setOnClickListener {go()}
        }
        fun big(words:String)=Ui.text(a,words,44f,Color.WHITE,Ui.MEDIUM).apply {gravity=Gravity.CENTER}
        val climate=start.optJSONObject("climate")
        if(climate==null) {
            var level=start.optInt("brightness",if(start.optString("state")=="on")100 else 0);val bright=big("$level%")
            body.addView(bright,LinearLayout.LayoutParams(-1,-2))
            body.addView(SeekBar(a).apply {
                max=100;progress=level;contentDescription="Brightness of $name"
                setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s:SeekBar,v:Int,mine:Boolean){level=v;bright.text=if(v==0)"Off" else "$v%"}
                    override fun onStartTrackingTouch(s:SeekBar){}
                    override fun onStopTrackingTouch(s:SeekBar){send("dim:$level")}
                })
            },LinearLayout.LayoutParams(-1,dp(56)).apply {topMargin=dp(10)})
        }else draw={
            body.removeAllViews()
            val c=tile.optJSONObject("climate") ?: climate;val now=c.optDouble("target")
            fun nudge(by:Int) {
                val want=step(now,by,c);tile=JSONObject(tile.toString()).put("climate",JSONObject(c.toString()).put("target",want))
                waiting?.cancel();waiting=a.lifecycleScope.launch {delay(700);waiting=null;send("temp:$want")};draw()       // several quick taps are one change
            }
            body.addView(LinearLayout(a).apply {
                orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER
                addView(button("−",false,30f,"Cooler"){nudge(-1)},LinearLayout.LayoutParams(dp(64),dp(64)))
                addView(big(degrees(now)),LinearLayout.LayoutParams(dp(150),-2))
                addView(button("+",false,30f,"Warmer"){nudge(1)},LinearLayout.LayoutParams(dp(64),dp(64)))
            })
            c.optDouble("current").let {if(!it.isNaN())body.addView(Ui.text(a,"The room is ${degrees(it)}",15f,Ui.TEXT2).apply {gravity=Gravity.CENTER;setPadding(0,dp(10),0,0)},LinearLayout.LayoutParams(-1,-2))}
            val modes=c.optJSONArray("modes");val every=(0 until (modes?.length() ?: 0)).map {modes!!.optString(it)}
            for(row in every.chunked(4))body.addView(LinearLayout(a).apply {
                orientation=LinearLayout.HORIZONTAL
                for(m in row)addView(button(mode(m),m==tile.optString("state"),15f,"${mode(m)}, $name"){send("mode:$m")},LinearLayout.LayoutParams(0,dp(52),1f).apply {setMargins(dp(4),0,dp(4),0)})
            },LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(16)})
        }
        val head=LinearLayout(a).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(4),0,0,dp(16))}
        head.addView(Ui.icon(a,if(climate==null)R.drawable.ic_bulb else R.drawable.ic_thermo,24,GalaxyCards.YELLOW))
        head.addView(Ui.text(a,name,20f,Ui.TEXT,Ui.MEDIUM).apply {setPadding(dp(10),0,dp(8),0);maxLines=2},LinearLayout.LayoutParams(0,-2,1f))
        head.addView(Ui.iconButton(a,R.drawable.ic_close,"Close",44,Ui.SURFACE2,Ui.TEXT2,border=false) {dialog.dismiss()},LinearLayout.LayoutParams(dp(44),dp(44)))
        dialog.setContentView(LinearLayout(a).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(18),dp(18),dp(18),dp(20));background=Ui.round(Color.rgb(20,19,42),dp(28).toFloat(),0x33FFFFFF,dp(1))
            addView(head);addView(body)
        })
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(min((a.resources.displayMetrics.widthPixels*.94f).toInt(),dp(440)),-2)
        draw();dialog.show()
    }
}
