package com.adam.ghosttablet

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** The Weather page: now, hour by hour, ten days, and every detail there is. */
internal object GalaxyWeather {
    fun uv(n:Int)=when {n>=11->"$n, extreme";n>=8->"$n, very high";n>=6->"$n, high";n>=3->"$n, moderate";else->"$n, low"}
    fun air(aqi:Int)=when {aqi<=50->"$aqi, good";aqi<=100->"$aqi, fair";aqi<=150->"$aqi, poor";else->"$aqi, very poor"}
    /** "20:42" to "8:42 pm"; "2026-12-25T15:00" to "3 pm". */
    fun clock(t:String):String {
        val m=Regex("(\\d{2}):(\\d{2})$").find(t) ?: return ""
        val h=m.groupValues[1].toInt();val past=m.groupValues[2]
        return "${if(h%12==0)12 else h%12}${if(past=="00")"" else ":$past"} ${if(h<12)"am" else "pm"}"
    }
    /** What people actually want to know: will it rain? */
    fun rain(hours:List<JSONObject>):String {
        val next=hours.take(12);if(next.none {it.has("rain")})return ""
        val wet=next.indexOfFirst {it.optInt("rain")>=50}
        if(wet<0)return if(next.maxOf {it.optInt("rain")}<20)"Dry for the next 12 hours" else "Probably dry for the next 12 hours"
        if(wet>0)return "Rain likely from about ${clock(next[wet].optString("time"))}"
        val dry=next.indexOfFirst {it.optInt("rain")<30}
        return if(dry<0)"Rain on and off for the next 12 hours" else "Rain likely until about ${clock(next[dry].optString("time"))}"
    }
    private fun rows(a:JSONArray?)=(0 until (a?.length() ?: 0)).mapNotNull {a?.optJSONObject(it)}
    fun details(now:JSONObject,today:JSONObject?,air:JSONObject?):List<Pair<String,String>> {
        val out=ArrayList<Pair<String,String>>()
        fun add(name:String,o:JSONObject?,key:String,say:(Int)->String){if(o!=null && o.has(key))out+=name to say(o.optInt(key))}
        add("Feels like",now,"feels"){"$it°"};add("Humidity",now,"humidity"){"$it%"};add("Dew point",now,"dew_point"){"$it°"}
        add("Wind",now,"wind"){"$it km/h ${now.optString("wind_dir")}".trim()};add("Gusts",now,"gusts"){"$it km/h"}
        add("UV today",today,"uv"){uv(it)};add("Chance of rain",today,"rain"){"$it%"}
        if(today?.has("mm")==true)out+="Rain today" to today.optDouble("mm").let {if(it<=0)"None" else "$it mm"}
        add("Cloud",now,"cloud"){"$it%"};add("Pressure",now,"pressure"){"$it hPa"};add("Visibility",now,"visibility_km"){"$it km"}
        add("Air quality",air,"aqi"){air(it)};add("Fine dust (PM2.5)",air,"pm25"){"$it µg/m³"}
        today?.optString("sunrise")?.takeIf {it.isNotBlank()}?.let {out+="Sunrise" to clock(it)}
        today?.optString("sunset")?.takeIf {it.isNotBlank()}?.let {out+="Sunset" to clock(it)}
        return out
    }
    private fun icon(o:JSONObject)=if(o.optInt("code",3) in 0..1 && !o.optBoolean("is_day",true))R.drawable.ic_wx_moon else Ui.weatherIcon(o.optInt("code",3))

    fun show(a:AppCompatActivity) {
        fun dp(v:Int)=Ui.dp(a,v)
        val wide=a.resources.displayMetrics.let {it.widthPixels>it.heightPixels && it.widthPixels>dp(700)}
        val panel=GalaxyPanel(a,whole=true)
        val body=LinearLayout(a).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(20),0,dp(20),dp(24))}
        fun words(s:String,size:Float,color:Int=Ui.TEXT,bold:Boolean=false)=Ui.text(a,s,size,color,if(bold)Ui.MEDIUM else Ui.REGULAR)
        fun card()=LinearLayout(a).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(18),dp(16),dp(18),dp(16));background=Ui.round(Color.rgb(16,18,44),dp(24).toFloat(),0x26FFFFFF,dp(1))}
        fun gap(w:Int=-1,weight:Float=0f)=LinearLayout.LayoutParams(if(weight>0)0 else w,-2,weight).apply {topMargin=dp(12)}
        fun title(s:String)=words(s,16f,Ui.TEXT2,true).apply {setPadding(0,0,0,dp(10))}
        fun message(head:String,detail:String) {
            body.removeAllViews();body.addView(words(head,22f,bold=true).apply {gravity=Gravity.CENTER;setPadding(0,dp(80),0,dp(8))},LinearLayout.LayoutParams(-1,-2))
            body.addView(words(detail,15f,Ui.TEXT2).apply {gravity=Gravity.CENTER},LinearLayout.LayoutParams(-1,-2))
        }

        fun draw(w:JSONObject) {
            body.removeAllViews()
            val now=w.optJSONObject("now") ?: JSONObject();val hours=rows(w.optJSONArray("hours"));val days=rows(w.optJSONArray("days"));val today=days.firstOrNull()
            val top=LinearLayout(a).apply {orientation=if(wide)LinearLayout.HORIZONTAL else LinearLayout.VERTICAL}
            val main=card().apply {
                background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(Color.rgb(30,74,120),Color.rgb(20,28,66))).apply {cornerRadius=dp(24).toFloat()}
                addView(LinearLayout(a).apply {
                    orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
                    addView(words("${now.optInt("temp")}°",76f,bold=true));addView(View(a),LinearLayout.LayoutParams(0,1,1f))
                    addView(Ui.icon(a,icon(now),72,Color.WHITE),LinearLayout.LayoutParams(dp(72),dp(72)))
                })
                addView(words(now.optString("desc").replaceFirstChar {it.uppercase()},22f,bold=true))
                addView(words(listOfNotNull(today?.let {"High ${it.optInt("max")}°, low ${it.optInt("min")}°"},if(now.has("feels"))"feels like ${now.optInt("feels")}°" else null).joinToString(", "),16f,Color.rgb(214,226,246)).apply {setPadding(0,dp(6),0,0)})
                rain(hours).takeIf {it.isNotBlank()}?.let {addView(words(it,16f,Color.rgb(170,222,255),true).apply {setPadding(0,dp(12),0,0)})}
            }
            val facts=card().apply {
                addView(title("Details"))
                for(pair in details(now,today,w.optJSONObject("air")).chunked(if(wide)3 else 2))addView(LinearLayout(a).apply {
                    orientation=LinearLayout.HORIZONTAL
                    for(k in 0 until if(wide)3 else 2)addView(LinearLayout(a).apply {
                        orientation=LinearLayout.VERTICAL;setPadding(0,dp(6),dp(8),dp(6))
                        pair.getOrNull(k)?.let {(name,value)->addView(words(name,13f,Ui.DIM));addView(words(value,17f,bold=true).apply {setPadding(0,dp(2),0,0)});contentDescription="$name $value"}
                    },LinearLayout.LayoutParams(0,-2,1f))
                })
            }
            if(wide) {
                top.addView(main,LinearLayout.LayoutParams(0,-1,2f).apply {rightMargin=dp(12)});top.addView(facts,LinearLayout.LayoutParams(0,-2,3f))
            }else {top.addView(main,LinearLayout.LayoutParams(-1,-2));top.addView(facts,gap())}
            body.addView(top,LinearLayout.LayoutParams(-1,-2))

            w.optJSONObject("fire")?.let {f->
                val lines=ArrayList<String>()
                f.optString("rating").takeIf {it.isNotBlank()}?.let {lines+="Fire danger: $it"+f.optString("district").let {d->if(d.isBlank())"" else " in the $d district"}}
                if(f.optBoolean("total_fire_ban"))lines+="Total Fire Ban today"
                if(f.optInt("near")>0)lines+="${f.optInt("near")} emergency ${if(f.optInt("near")==1)"warning" else "warnings"} near home: ${f.optString("top")}"
                val serious=f.optBoolean("total_fire_ban") || f.optInt("near")>0
                if(lines.isNotEmpty())body.addView(card().apply {
                    if(serious)background=Ui.round(Color.rgb(74,26,28),dp(24).toFloat(),GalaxyCards.CORAL,dp(1))
                    lines.forEach {addView(words(it,16f,if(serious)Color.rgb(255,214,206) else Ui.TEXT).apply {setPadding(0,dp(2),0,dp(2))})}
                },gap())
            }
            if(hours.isNotEmpty())body.addView(card().apply {
                addView(title("Hour by hour"))
                addView(HorizontalScrollView(a).apply {
                    isHorizontalScrollBarEnabled=false
                    addView(LinearLayout(a).apply {
                        orientation=LinearLayout.HORIZONTAL
                        hours.forEachIndexed {i,h->addView(LinearLayout(a).apply {
                            orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_HORIZONTAL
                            val t=if(i==0)"Now" else clock(h.optString("time"));val chance=h.optInt("rain")
                            addView(words(t,13f,Ui.TEXT2).apply {gravity=Gravity.CENTER});addView(Ui.icon(a,icon(h),28,Color.WHITE),LinearLayout.LayoutParams(dp(28),dp(28)).apply {topMargin=dp(8);bottomMargin=dp(8)})
                            addView(words("${h.optInt("temp")}°",18f,bold=true).apply {gravity=Gravity.CENTER})
                            addView(words(if(chance>=5)"$chance%" else " ",13f,GalaxyCards.SKY).apply {gravity=Gravity.CENTER;setPadding(0,dp(6),0,0)})
                            if(h.has("wind"))addView(words("${h.optInt("wind")} km/h",11f,Ui.DIM).apply {gravity=Gravity.CENTER;setPadding(0,dp(4),0,0)})
                            contentDescription="$t, ${h.optInt("temp")} degrees, $chance percent chance of rain"
                        },LinearLayout.LayoutParams(dp(66),-2))}
                    })
                })
            },gap())
            if(days.isNotEmpty())body.addView(card().apply {
                addView(title("Next ${days.size} days"))
                val low=days.minOf {it.optInt("min")};val high=days.maxOf {it.optInt("max")};val span=(high-low).coerceAtLeast(1)
                days.forEachIndexed {i,d->addView(LinearLayout(a).apply {
                    orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(0,dp(8),0,dp(8))
                    val name=if(i==0)"Today" else try {LocalDate.parse(d.optString("date")).dayOfWeek.getDisplayName(if(wide)TextStyle.FULL else TextStyle.SHORT,Locale.getDefault())}catch(_:Exception){d.optString("date")}
                    addView(words(name,16f,bold=true),LinearLayout.LayoutParams(dp(if(wide)130 else 58),-2))
                    addView(Ui.icon(a,Ui.weatherIcon(d.optInt("code",3)),26,Color.WHITE),LinearLayout.LayoutParams(dp(26),dp(26)))
                    val wet=listOfNotNull(if(d.optInt("rain")>0)"${d.optInt("rain")}%" else null,if(d.optDouble("mm",0.0)>0)"${d.optDouble("mm")} mm" else null).joinToString(" ")
                    if(wide)addView(words(d.optString("desc").replaceFirstChar {it.uppercase()},15f,Ui.TEXT2).apply {setPadding(dp(12),0,0,0)},LinearLayout.LayoutParams(0,-2,1f))
                    addView(words(wet,13f,GalaxyCards.SKY).apply {gravity=Gravity.CENTER},LinearLayout.LayoutParams(dp(if(wide)110 else 76),-2))
                    if(wide)addView(words(listOfNotNull(if(d.has("wind"))"${d.optInt("wind")} km/h" else null,if(d.has("uv"))"UV ${d.optInt("uv")}" else null).joinToString("   "),13f,Ui.DIM),LinearLayout.LayoutParams(dp(130),-2))
                    addView(words("${d.optInt("min")}°",16f,Ui.DIM).apply {gravity=Gravity.END},LinearLayout.LayoutParams(dp(40),-2))
                    addView(LinearLayout(a).apply {                      // the day's range, on the same scale for every day
                        orientation=LinearLayout.HORIZONTAL;background=Ui.round(0x22FFFFFF,dp(4).toFloat());weightSum=span.toFloat()
                        addView(View(a),LinearLayout.LayoutParams(0,-1,(d.optInt("min")-low).toFloat()))
                        addView(View(a).apply {background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(GalaxyCards.SKY,GalaxyCards.AMBER)).apply {cornerRadius=dp(4).toFloat()}},
                            LinearLayout.LayoutParams(0,-1,(d.optInt("max")-d.optInt("min")).coerceAtLeast(1).toFloat()))
                    },LinearLayout.LayoutParams(0,dp(7),1f).apply {leftMargin=dp(10);rightMargin=dp(10)})
                    addView(words("${d.optInt("max")}°",16f,bold=true),LinearLayout.LayoutParams(dp(40),-2))
                    contentDescription="$name, ${d.optString("desc")}, ${d.optInt("min")} to ${d.optInt("max")} degrees, ${d.optInt("rain")} percent chance of rain"
                })}
            },gap())
            body.addView(words("Weather data by Open-Meteo.com",12f,Ui.DIM).apply {gravity=Gravity.CENTER;setPadding(0,dp(16),0,0)},LinearLayout.LayoutParams(-1,-2))
        }

        val place=words("Weather",24f,bold=true)
        val head=LinearLayout(a).apply {
            orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(22),dp(14),dp(16),dp(12))
            addView(place,LinearLayout.LayoutParams(0,-2,1f))
            addView(Ui.iconButton(a,R.drawable.ic_close,"Close",48,Ui.SURFACE2,Ui.TEXT2,border=false) {panel.dismiss()},LinearLayout.LayoutParams(dp(48),dp(48)))
        }
        message("Getting the weather…","")
        panel.open(LinearLayout(a).apply {
            orientation=LinearLayout.VERTICAL;setBackgroundColor(GalaxyHome.SKY)
            addView(head);addView(ScrollView(a).apply {isVerticalScrollBarEnabled=false;addView(body)},LinearLayout.LayoutParams(-1,0,1f))
        })
        a.lifecycleScope.launch {
            var old=false
            val w=withContext(Dispatchers.IO) {try {ServerApi(a).weatherPage()}catch(e:Exception){old=e.message.orEmpty().contains("404");null}}
            if(!panel.isShowing)return@launch
            if(w?.optBoolean("ok")==true) {
                place.text=w.optString("city").ifBlank {"Weather"};draw(w)
            }else if(old)message("Ghost Server needs its update","The Weather page arrives with the next server update.")
            else message("Couldn't get the weather","Close this and try again in a minute.")
        }
    }
}
