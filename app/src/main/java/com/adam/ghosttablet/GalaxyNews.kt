package com.adam.ghosttablet

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.Duration
import java.time.Instant

/** The News page: every section, with pictures. A story opens in the browser. */
internal object GalaxyNews {
    fun ago(published:String,now:Instant):String {
        val m=try {Duration.between(Instant.parse(published),now).toMinutes()}catch(_:Exception){return ""}
        return when {m<0->"";m<60->"$m min ago";m<48*60->"${m/60} h ago";else->"${m/1440} days ago"}
    }
    /** Only a plain, secure web address opens. */
    private fun page(url:String)=Uri.parse(url).takeIf {it.scheme=="https" && !it.host.isNullOrBlank() && it.userInfo==null}

    fun show(a:AppCompatActivity) {
        fun dp(v:Int)=Ui.dp(a,v)
        val columns=if(a.resources.displayMetrics.widthPixels>dp(800))2 else 1
        val panel=GalaxyPanel(a,whole=true)
        val chips=LinearLayout(a).apply {orientation=LinearLayout.HORIZONTAL;setPadding(dp(16),0,dp(16),dp(12))}
        val list=LinearLayout(a).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(14),0,dp(14),dp(24))}
        val scroll=ScrollView(a).apply {isVerticalScrollBarEnabled=false;addView(list)}
        var job:Job?=null
        fun note(s:String) {list.removeAllViews();list.addView(Ui.text(a,s,17f,Ui.TEXT2).apply {gravity=Gravity.CENTER;setPadding(dp(20),dp(80),dp(20),0)},LinearLayout.LayoutParams(-1,-2))}

        fun story(s:JSONObject)=LinearLayout(a).apply {
            orientation=LinearLayout.HORIZONTAL;setPadding(dp(14),dp(14),dp(14),dp(14));background=Ui.round(Color.rgb(16,18,44),dp(22).toFloat(),0x26FFFFFF,dp(1))
            val picture=ImageView(a).apply {
                scaleType=ImageView.ScaleType.CENTER_CROP;clipToOutline=true;background=Ui.round(Ui.SURFACE2,dp(14).toFloat())
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            if(s.optString("image").isNotBlank()) {addView(picture,LinearLayout.LayoutParams(dp(112),dp(112)).apply {rightMargin=dp(14)});NewsImages.load(a,s.optString("image"),picture)}
            addView(LinearLayout(a).apply {
                orientation=LinearLayout.VERTICAL
                addView(Ui.text(a,s.optString("title"),17f,Ui.TEXT,Ui.MEDIUM).apply {maxLines=3;ellipsize=TextUtils.TruncateAt.END})
                addView(Ui.text(a,listOf(s.optString("source"),ago(s.optString("published"),Instant.now())).filter {it.isNotBlank()}.joinToString(", "),13f,GalaxyCards.SKY).apply {setPadding(0,dp(6),0,0);maxLines=1;ellipsize=TextUtils.TruncateAt.END})
                if(s.optString("summary").isNotBlank())addView(Ui.text(a,s.optString("summary"),14f,Ui.TEXT2).apply {setPadding(0,dp(6),0,0);maxLines=3;ellipsize=TextUtils.TruncateAt.END})
            },LinearLayout.LayoutParams(0,-2,1f))
            page(s.optString("url"))?.let {uri->
                isFocusable=true;contentDescription="${s.optString("title")}, ${s.optString("source")}. Opens the story."
                setOnClickListener {try {a.startActivity(Intent(Intent.ACTION_VIEW,uri))}catch(_:Exception){Toast.makeText(a,"There's no browser here to open it.",Toast.LENGTH_SHORT).show()}}
            }
        }
        var open:(String)->Unit={}
        fun draw(r:JSONObject) {
            val now=r.optString("section");val all=r.optJSONArray("sections")
            chips.removeAllViews()
            for(i in 0 until (all?.length() ?: 0))all?.optJSONObject(i)?.let {c->
                val on=c.optString("id")==now
                chips.addView(Ui.text(a,c.optString("title"),15f,if(on)Color.rgb(12,12,32) else Ui.TEXT,Ui.MEDIUM).apply {
                    gravity=Gravity.CENTER;minHeight=dp(44);setPadding(dp(18),0,dp(18),0);background=Ui.round(if(on)GalaxyCards.SKY else Ui.SURFACE2,dp(22).toFloat());isSelected=on;isFocusable=true
                    setOnClickListener {if(!on)open(c.optString("id"))}
                },LinearLayout.LayoutParams(-2,dp(44)).apply {rightMargin=dp(8)})
            }
            if(r.optBoolean("restricted")){note("News is for grown-ups, so it's closed while child safety is on here.");return}
            val stories=r.optJSONArray("stories");val every=(0 until (stories?.length() ?: 0)).mapNotNull {stories?.optJSONObject(it)}
            if(every.isEmpty()){note("Nothing here right now. Try another section, or come back in a while.");return}
            list.removeAllViews();scroll.scrollTo(0,0)
            for(row in every.chunked(columns))list.addView(LinearLayout(a).apply {
                orientation=LinearLayout.HORIZONTAL
                for(k in 0 until columns)addView(row.getOrNull(k)?.let {story(it)} ?: View(a),LinearLayout.LayoutParams(0,if(row.getOrNull(k)==null)1 else -1,1f).apply {setMargins(dp(6),dp(6),dp(6),dp(6))})
            },LinearLayout.LayoutParams(-1,-2))
        }
        open={id->
            job?.cancel();note("Getting the news…")
            job=a.lifecycleScope.launch {
                var old=false
                val r=withContext(Dispatchers.IO) {try {ServerApi(a).news(id)}catch(e:Exception){old=e.message.orEmpty().contains("404");null}}
                if(!panel.isShowing)return@launch
                if(r!=null)draw(r) else note(if(old)"The News page arrives with the next Ghost Server update." else "Couldn't get the news. Close this and try again in a minute.")
            }
        }
        val head=LinearLayout(a).apply {
            orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(22),dp(14),dp(16),dp(12))
            addView(Ui.text(a,"News",24f,Ui.TEXT,Ui.MEDIUM),LinearLayout.LayoutParams(0,-2,1f))
            addView(Ui.iconButton(a,R.drawable.ic_close,"Close",48,Ui.SURFACE2,Ui.TEXT2,border=false) {panel.dismiss()},LinearLayout.LayoutParams(dp(48),dp(48)))
        }
        panel.open(LinearLayout(a).apply {
            orientation=LinearLayout.VERTICAL;setBackgroundColor(GalaxyHome.SKY)
            addView(head);addView(HorizontalScrollView(a).apply {isHorizontalScrollBarEnabled=false;addView(chips)});addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        })
        open("top")
    }
}
