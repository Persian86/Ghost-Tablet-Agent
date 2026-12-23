package com.adam.ghosttablet

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Context beside the avatar, using the same dashboard/household snapshots as Home. */
internal class HubResponseCard(context:Context,private val closed:()->Unit):LinearLayout(context) {
    private fun dp(value:Int)=Ui.dp(context,value)
    private fun text(value:String,size:Float,color:Int=Ui.TEXT)=Ui.text(context,value,size,color)
    var topic:ResponseTopic.Topic?=null;private set
    private var dashboard=JSONObject()
    private var connected=false
    private val title=text("",20f)
    private val content=LinearLayout(context).apply {orientation=VERTICAL}
    private var compact=false
    private val details=text("Details",14f,Ui.ACCENT_SOFT)
    private val bodyScroll=ScrollView(context).apply {isFillViewport=false;addView(content)}
    private val tick=object:Runnable {
        override fun run(){if(isShown && topic==ResponseTopic.Topic.TIMERS){draw();postDelayed(this,1000)}}
    }
    init {
        orientation=VERTICAL;background=FrostedUi.glass(context,22)
        setPadding(dp(18),dp(12),dp(18),dp(12));visibility=GONE
        val header=LinearLayout(context).apply {orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        header.addView(title,LayoutParams(0,-2,1f))
        header.addView(text("Close",14f,Ui.ACCENT_SOFT).apply {
            gravity=Gravity.CENTER;minHeight=dp(48);minWidth=dp(60);isClickable=true;isFocusable=true
            contentDescription="Close response card";setOnClickListener {clear();closed()}
        })
        details.apply {
            gravity=Gravity.CENTER;minHeight=dp(48);minWidth=dp(60);isClickable=true;isFocusable=true;visibility=GONE
            contentDescription="Read full response details";setOnClickListener {showDetails()}
        }
        header.addView(details,1)
        addView(header,LayoutParams(-1,-2))
        addView(bodyScroll,LayoutParams(-1,0,1f))
    }
    fun setCompact(value:Boolean) {
        if(compact==value)return
        compact=value;bodyScroll.visibility=if(value)GONE else VISIBLE;details.visibility=if(value)VISIBLE else GONE
        setPadding(dp(14),dp(if(value)8 else 12),dp(14),dp(if(value)8 else 12))
        title.maxLines=if(value)1 else 2;title.ellipsize=android.text.TextUtils.TruncateAt.END
        gravity=if(value)Gravity.CENTER_VERTICAL else Gravity.TOP
    }
    private fun showDetails() {
        val lines=(0 until content.childCount).mapNotNull {(content.getChildAt(it) as? TextView)?.text?.toString()}.filter {it.isNotBlank()}
        android.app.AlertDialog.Builder(context).setTitle(title.text.toString()+" · snapshot")
            .setMessage(lines.joinToString("\n\n")).setPositiveButton("Close",null).show()
    }
    fun focus(value:ResponseTopic.Topic) {topic=value;visibility=VISIBLE;draw();schedule()}
    fun clear(){topic=null;visibility=GONE;removeCallbacks(tick)}
    fun update(data:JSONObject){dashboard=data;if(topic!=null)draw()}
    fun link(up:Boolean){connected=up;if(topic!=null)draw()}
    fun timersChanged(){if(topic==ResponseTopic.Topic.TIMERS)draw()}
    private fun schedule(){removeCallbacks(tick);if(isShown && topic==ResponseTopic.Topic.TIMERS)postDelayed(tick,1000)}
    override fun onAttachedToWindow(){super.onAttachedToWindow();schedule()}
    override fun onDetachedFromWindow(){removeCallbacks(tick);super.onDetachedFromWindow()}
    override fun onVisibilityChanged(changedView:View,visibility:Int){super.onVisibilityChanged(changedView,visibility);if(isShown)schedule() else removeCallbacks(tick)}
    private fun line(value:String,size:Float=18f,color:Int=Ui.TEXT) {
        content.addView(text(value,size,color).apply {setPadding(0,dp(5),0,dp(5))},LayoutParams(-1,-2))
    }
    private fun stamp(time:Double)=SimpleDateFormat("EEE h:mm a",Locale.getDefault()).format(Date((time*1000).toLong()))
    private fun draw() {
        content.removeAllViews()
        when(topic) {
            ResponseTopic.Topic.WEATHER->{
                title.text="Weather"
                val weather=dashboard.optJSONObject("weather")
                if(weather==null || weather.isNull("temp")){line("Weather hasn't arrived yet.");line("Ghost will update this card when the dashboard refreshes.",14f,Ui.DIM);return}
                line(weather.optString("city").ifBlank {"Your weather"},16f,Ui.ACCENT_SOFT)
                line("${weather.optInt("temp")}°",44f)
                line(weather.optString("desc"),19f)
                val observed=weather.optDouble("observed_at",0.0).takeIf {it.isFinite() && it>0} ?: dashboard.optDouble("weather_updated_at",0.0)
                if(observed.isFinite() && observed>0)line("Report · ${stamp(observed)}",13f,Ui.DIM)
                if(!connected || dashboard.optJSONObject("panel_status")?.optString("weather")=="stale")line("Saved report · awaiting refresh",13f,Ui.DIM)
                val days=weather.optJSONArray("days")
                for(i in 0 until minOf(3,days?.length() ?: 0)) {
                    val day=days?.optJSONObject(i) ?: continue
                    val name=if(i==0)"Today" else day.optString("date")
                    val rain=if(day.isNull("rain"))"" else " · rain ${day.optInt("rain")}%"
                    line("$name · ${day.optInt("min")}–${day.optInt("max")}°$rain",14f)
                }
            }
            ResponseTopic.Topic.TIMERS->{
                title.text="Timers, alarms & reminders"
                if(House.timersAt<=0){line("Waiting for a timer update.");return}
                if(!connected)line("Saved timers · connection unavailable",13f,Ui.DIM)
                val items=House.timers
                if(items.length()==0)line("No active timers or alarms in the last update.",16f)
                for(i in 0 until items.length()) {
                    val timer=items.optJSONObject(i) ?: continue
                    val alarm=timer.optString("kind") in setOf("alarm","reminder")
                    line(timer.optString("label").ifBlank {if(alarm)"Alarm" else "Timer"},16f,Ui.ACCENT_SOFT)
                    val value=when {
                        timer.optString("status")=="ringing"->"Ringing"
                        alarm->timer.optDouble("ends_at",0.0).let {if(it.isFinite() && it>0)stamp(it) else "Scheduled"}
                        else->House.clock(House.remaining(timer))
                    }
                    line(value,if(items.length()==1)40f else 28f)
                }
                line("Updates here confirm the server's timer state.",12f,Ui.DIM)
            }
            ResponseTopic.Topic.CALENDAR->{
                title.text="Today"
                val calendar=dashboard.optJSONObject("calendar")
                if(calendar?.optBoolean("connected")!=true){line("Connect a calendar on Ghost Server to show your agenda.",16f);return}
                if(!connected)line("Saved agenda · awaiting connection",13f,Ui.DIM)
                val events=calendar.optJSONArray("today")
                if(events==null || events.length()==0)line("No events in the latest agenda.",17f)
                for(i in 0 until (events?.length() ?: 0)) {
                    val event=events?.optJSONObject(i) ?: continue
                    line(event.optString("summary").ifBlank {event.optString("title").ifBlank {"Event"}},18f)
                    val time=event.optString("time").ifBlank {event.optString("start")}
                    if(time.isNotBlank())line(time,14f,Ui.DIM)
                }
            }
            null->{}
        }
    }
}
