package com.adam.ghosttablet

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min

/** The devices, scenes and routines someone has pinned on this device: one card on the Galaxy screen, and the panel it opens. */
internal object GalaxyFavourites {
    private var tiles=JSONArray()

    private fun prefs(c:Context)=c.getSharedPreferences("ghost_ui",Context.MODE_PRIVATE)
    fun ids(c:Context)=prefs(c).getString("home_favs","").orEmpty().split(",").filter {it.contains(".")}
    private fun save(c:Context,ids:List<String>) {prefs(c).edit().putString("home_favs",ids.joinToString(",")).apply()}
    fun card(c:Context)=GalaxyCards.favourites(ids(c).size,tiles)

    /** Fetch what they're doing now. False when the house can't be reached: what was known before stays. */
    suspend fun load(c:Context):Boolean {
        val want=ids(c)
        if(want.isEmpty()){tiles=JSONArray();return true}
        val r=withContext(Dispatchers.IO) {try {ServerApi(c).homeTiles(want)}catch(_:Exception){null}}
        if(r?.optBoolean("connected")!=true)return false
        if(want==ids(c))tiles=r.optJSONArray("tiles") ?: JSONArray()
        return true
    }

    private fun replace(now:JSONObject) {
        for(i in 0 until tiles.length())if(tiles.optJSONObject(i)?.optString("entity_id")==now.optString("entity_id"))tiles.put(i,now)
    }

    // ── the panel ────────────────────────────────────────────────────────────
    fun show(a:AppCompatActivity,changed:()->Unit) {
        fun dp(v:Int)=Ui.dp(a,v)
        val wide=a.resources.displayMetrics.widthPixels
        val columns=if(wide>dp(700))3 else 2
        val dialog=Dialog(a).apply {requestWindowFeature(Window.FEATURE_NO_TITLE)}
        val grid=LinearLayout(a).apply {orientation=LinearLayout.VERTICAL}
        val note=Ui.text(a,"",15f,Ui.TEXT2).apply {gravity=Gravity.CENTER;setPadding(dp(10),dp(28),dp(10),dp(28))}
        var busy:String?=null
        var draw={}

        fun switch(id:String) {
            if(busy!=null)return
            busy=id;draw()
            a.lifecycleScope.launch {
                val r=withContext(Dispatchers.IO) {try {ServerApi(a).homeSwitch(id)}catch(e:Exception){JSONObject().put("ok",false).put("error",e.message)}}
                busy=null
                val now=r.optJSONObject("tile")
                if(!r.optBoolean("ok"))Toast.makeText(a,r.optString("error").ifBlank {"Didn't work"},Toast.LENGTH_SHORT).show()
                else if(now!=null)replace(now)
                draw();changed()
            }
        }
        fun finer(t:JSONObject)=GalaxyControls.show(a,t){replace(it);draw();changed()}
        fun tile(t:JSONObject):View {
            val id=t.optString("entity_id");val kind=id.substringBefore('.');val on=GalaxyCards.on(t)
            val gone=t.optString("state")=="unavailable"
            val says=when {
                busy==id->"One moment…";gone->"Not responding";kind=="scene" || kind=="script"->"Tap to run"
                kind=="light" && on && t.has("brightness")->"On, ${t.optInt("brightness")}%"
                kind=="climate"->GalaxyControls.says(t)
                else->t.optString("state").replace('_',' ').replaceFirstChar {it.uppercase()}
            }
            val icon=when(kind){"light"->R.drawable.ic_bulb;"fan"->R.drawable.ic_fan;"scene","script"->R.drawable.ic_scene;"media_player"->R.drawable.ic_tv;"climate"->R.drawable.ic_thermo;else->R.drawable.ic_power}
            return LinearLayout(a).apply {
                orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(14),dp(16),dp(14));alpha=if(gone).5f else 1f
                background=GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    if(on)intArrayOf(Color.rgb(112,88,38),Color.rgb(48,38,40)) else intArrayOf(Color.rgb(32,31,58),Color.rgb(20,19,42))).apply {
                    cornerRadius=dp(22).toFloat();setStroke(dp(1),if(on)GalaxyCards.YELLOW else 0x33FFFFFF)}
                addView(Ui.icon(a,icon,26,if(on)GalaxyCards.YELLOW else Ui.TEXT2),LinearLayout.LayoutParams(dp(26),dp(26)))
                addView(View(a),LinearLayout.LayoutParams(0,0,1f))
                addView(Ui.text(a,t.optString("name"),15f,Ui.TEXT,Ui.MEDIUM).apply {maxLines=2;ellipsize=TextUtils.TruncateAt.END})
                addView(Ui.text(a,says,13f,if(on)Color.WHITE else Ui.TEXT2).apply {setPadding(0,dp(4),0,0);maxLines=1;ellipsize=TextUtils.TruncateAt.END})
                contentDescription="${t.optString("name")}, $says"
                isFocusable=true;setOnClickListener {if(gone)Toast.makeText(a,"It isn't responding to Home Assistant.",Toast.LENGTH_SHORT).show() else if(kind=="climate")finer(t) else switch(id)}
                if(t.optBoolean("dimmable") && !gone)setOnLongClickListener {finer(t);true}
            }
        }
        draw={
            grid.removeAllViews()
            val list=(0 until tiles.length()).mapNotNull {tiles.optJSONObject(it)}
            note.text=if(ids(a).isEmpty())"Nothing here yet. Tap Add or remove and pick the lights, switches, heaters, scenes and TVs you use most." else "Can't reach the house right now."
            note.visibility=if(list.isEmpty())View.VISIBLE else View.GONE
            for(row in list.chunked(columns))grid.addView(LinearLayout(a).apply {
                orientation=LinearLayout.HORIZONTAL
                for(k in 0 until columns)addView(row.getOrNull(k)?.let {tile(it)} ?: View(a),
                    LinearLayout.LayoutParams(0,dp(124),1f).apply {setMargins(dp(5),dp(5),dp(5),dp(5))})
            },LinearLayout.LayoutParams(-1,-2))
            if(list.any {it.optBoolean("dimmable")})grid.addView(Ui.text(a,"Hold a light to dim it.",13f,Ui.DIM).apply {setPadding(dp(8),dp(8),0,0)})
        }

        val head=LinearLayout(a).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(6),0,0,dp(10))}
        head.addView(Ui.icon(a,R.drawable.ic_star,24,GalaxyCards.YELLOW))
        head.addView(Ui.text(a,"Favourites",22f,Ui.TEXT,Ui.MEDIUM).apply {setPadding(dp(10),0,0,0)},LinearLayout.LayoutParams(0,-2,1f))
        head.addView(Ui.text(a,"Add or remove",15f,Ui.TEXT,Ui.MEDIUM).apply {
            gravity=Gravity.CENTER;minHeight=dp(44);setPadding(dp(16),0,dp(16),0);background=Ui.round(Ui.SURFACE2,dp(22).toFloat(),Ui.LINE,dp(1));isFocusable=true
            setOnClickListener {pick(a) {a.lifecycleScope.launch {load(a);draw();changed()}}}
        })
        head.addView(Ui.iconButton(a,R.drawable.ic_close,"Close",44,Ui.SURFACE2,Ui.TEXT2,border=false) {dialog.dismiss()},
            LinearLayout.LayoutParams(dp(44),dp(44)).apply {leftMargin=dp(8)})
        val content=LinearLayout(a).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(16),dp(16),dp(16))
            background=Ui.round(Color.rgb(12,12,32),dp(28).toFloat(),0x33FFFFFF,dp(1))
            addView(head);addView(note)
            addView(ScrollView(a).apply {isVerticalScrollBarEnabled=false;addView(grid)},LinearLayout.LayoutParams(-1,-2,1f))
        }
        dialog.setContentView(content)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(min((wide*.94f).toInt(),dp(760)),-2)
        draw()
        val watching:Job=a.lifecycleScope.launch {while(isActive){if(busy==null && load(a) && busy==null){draw();changed()};delay(5_000)}}
        dialog.setOnDismissListener {watching.cancel();changed()}
        dialog.show()
    }

    // ── choosing ─────────────────────────────────────────────────────────────
    /** Everything that can be pinned, with a search box; what's already chosen comes first. */
    fun pick(a:AppCompatActivity,done:()->Unit) {
        fun dp(v:Int)=Ui.dp(a,v)
        a.lifecycleScope.launch {
            val r=withContext(Dispatchers.IO) {try {ServerApi(a).homeEntities()}catch(_:Exception){null}}
            val all=r?.optJSONArray("entities")
            if(all==null || all.length()==0){Toast.makeText(a,"Couldn't load the house's devices from Home Assistant.",Toast.LENGTH_LONG).show();return@launch}
            val chosen=ids(a).toMutableList();val before=chosen.toSet()
            val every=(0 until all.length()).mapNotNull {all.optJSONObject(it)}.map {it.optString("entity_id") to "${it.optString("name")}  ·  ${kind(it.optString("domain"))}"}
                .sortedBy {it.first !in before}
            var shown=every
            val list=ListView(a).apply {choiceMode=ListView.CHOICE_MODE_MULTIPLE;divider=null}
            fun fill(words:String) {
                shown=find(every,words)
                list.adapter=ArrayAdapter(a,android.R.layout.simple_list_item_multiple_choice,shown.map {it.second})
                shown.forEachIndexed {i,e->list.setItemChecked(i,e.first in chosen)}
            }
            list.setOnItemClickListener {_,_,i,_->val id=shown[i].first;if(!chosen.remove(id))chosen+=id}
            val search=EditText(a).apply {
                hint="Search: heater, lounge, TV…";setHintTextColor(Ui.DIM);setTextColor(Ui.TEXT);maxLines=1;isSingleLine=true
                addTextChangedListener(object:TextWatcher {
                    override fun beforeTextChanged(s:CharSequence?,b:Int,c:Int,d:Int){}
                    override fun onTextChanged(s:CharSequence?,b:Int,c:Int,d:Int){}
                    override fun afterTextChanged(s:Editable?){fill(s?.toString().orEmpty())}
                })
            }
            fill("")
            val body=LinearLayout(a).apply {
                orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),0)
                addView(search,LinearLayout.LayoutParams(-1,-2));addView(list,LinearLayout.LayoutParams(-1,min(dp(420),(a.resources.displayMetrics.heightPixels*.5f).toInt())))
            }
            AlertDialog.Builder(a).setTitle("Choose favourites").setView(body)
                .setPositiveButton("Save") {_,_->save(a,chosen);done()}
                .setNeutralButton("Remove all") {_,_->save(a,emptyList());done()}
                .setNegativeButton("Cancel",null).show().window?.setBackgroundDrawable(
                    android.graphics.drawable.InsetDrawable(Ui.round(Color.rgb(20,19,42),dp(28).toFloat(),0x33FFFFFF,dp(1)),dp(16)))
        }
    }
    private fun kind(domain:String)=when(domain){"light"->"Light";"fan"->"Fan";"scene"->"Scene";"script"->"Routine";"media_player"->"Speaker or TV";"climate"->"Heater or aircon";else->"Switch"}
    /** Every word has to be in the name somewhere, in any order. */
    fun find(all:List<Pair<String,String>>,words:String):List<Pair<String,String>> {
        val want=words.lowercase().split(' ').filter {it.isNotBlank()}
        return all.filter {(id,name)->want.all {it in name.lowercase() || it in id.lowercase()}}
    }
}
