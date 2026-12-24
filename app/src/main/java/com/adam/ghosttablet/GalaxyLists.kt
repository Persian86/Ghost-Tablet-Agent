package com.adam.ghosttablet

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** One line of a list. [id] is what the server calls it; [note] is the small print at the end of the line. */
internal data class GalaxyLine(val id:String,val text:String,val note:String="",val done:Boolean=false,val repeats:Boolean=false)

/** What each list shows. Kept apart from the screen so it can be tested. */
internal object GalaxyListModel {
    enum class Tab(val title:String,val empty:String) {
        SHOPPING("Shopping","Nothing to buy"),TODO("To do","Nothing to do"),REMINDERS("Reminders","No reminders on this device"),NOTES("Notes","")
    }
    private fun objects(a:JSONArray?)=(0 until (a?.length() ?: 0)).mapNotNull {a?.optJSONObject(it)}
    private fun done(o:JSONObject)=o.optBoolean("done") || o.optInt("done")!=0

    /** What's still to get, and whatever was ticked while the page has been open, each kept where it was. */
    fun items(list:JSONArray?,ticked:Set<String>,aisles:List<String> = emptyList()):List<GalaxyLine> {
        val all=objects(list).filter {!done(it) || it.optString("id") in ticked}
        val order={o:JSONObject->aisles.indexOf(o.optString("category")).let {if(it<0)aisles.size else it}}
        return all.sortedWith(compareBy(order,{it.optString("id").toIntOrNull() ?: 0})).map {
            GalaxyLine(it.optString("id"),listOf(it.optString("emoji"),it.optString("text")).filter {t->t.isNotBlank()}.joinToString("  "),it.optString("category"),done(it) || it.optString("id") in ticked)
        }
    }

    fun reminders(timers:JSONArray?,now:Long):List<GalaxyLine> =objects(timers).filter {it.optString("kind")=="reminder"}.sortedBy {it.optDouble("ends_at")}.map {
        val days=it.optString("days").takeIf {d->d!="null"}.orEmpty()
        GalaxyLine(it.optString("id"),it.optString("label").ifBlank {"Reminder"}.replaceFirstChar {c->c.uppercase()},due((it.optDouble("ends_at",0.0)*1000).toLong(),now)+if(days.isBlank())"" else ", repeats",repeats=days.isNotBlank())
    }

    /** "6:00 pm" today, "Tomorrow 9:00 am", "Tue 9:00 am", then the date. */
    fun due(at:Long,now:Long):String {
        fun day(t:Long)=Calendar.getInstance().apply {timeInMillis=t;set(Calendar.HOUR_OF_DAY,12);set(Calendar.MINUTE,0);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0)}.timeInMillis
        val apart=Math.round((day(at)-day(now))/86_400_000.0).toInt()
        val time=SimpleDateFormat("h:mm a",Locale.getDefault()).format(Date(at)).lowercase(Locale.getDefault())
        return when {apart<=0->time;apart==1->"Tomorrow $time";apart<7->SimpleDateFormat("EEE",Locale.getDefault()).format(Date(at))+" "+time
            else->SimpleDateFormat("d MMM",Locale.getDefault()).format(Date(at))+" "+time}
    }

    /** What the light makes: how many are left, a tick when that was the last one, and Ghost himself when there was nothing to begin with. */
    fun picture(lines:List<GalaxyLine>):Pair<GalaxyShape,String> {
        val left=lines.count {!it.done}
        return if(lines.isEmpty())GalaxyShape.GHOST to "" else if(left==0)GalaxyShape.TICK to "" else GalaxyShape.TEXT to left.toString()
    }
}

/** The Lists page: shopping, things to do and this device's reminders, with Ghost counting what's left. */
@SuppressLint("ViewConstructor")
internal class GalaxyLists(ctx:Context,keys:List<GalaxyKey>,go:(String)->Unit,private val host:Host):
    GalaxyPage(ctx,"Lists",GalaxySpot(250f,290f,1.1f,325f,96f,.3f),keys,"shopping",go) {
    enum class How {TYPE,SAY,WRITE}
    interface Host {
        val lists:JSONObject
        val timers:JSONArray
        val aisles:List<String>
        fun add(tab:GalaxyListModel.Tab,how:How)
        fun tick(tab:GalaxyListModel.Tab,id:String,done:Boolean)
        fun remove(tab:GalaxyListModel.Tab,id:String)
        /** The picture shelf of groceries, or null where there isn't one. */
        val pantry:(()->Unit)?
        /** Opens the notes, or null where there are none. */
        val notes:(()->Unit)?
        val notesTitle get()=GalaxyListModel.Tab.NOTES.title
    }

    private var tab=GalaxyListModel.Tab.SHOPPING
    private val ticked=HashSet<String>()
    private var lines=listOf<GalaxyLine>()
    private var body:LinearLayout?=null
    private var empty:TextView?=null
    private val tabs=HashMap<GalaxyListModel.Tab,TextView>()
    private var pantry:View?=null
    private var write:View?=null
    private var adder:TextView?=null

    override fun furnish() {
        tabs.clear()
        val bar=LinearLayout(context).apply {orientation=if(wide)LinearLayout.VERTICAL else LinearLayout.HORIZONTAL}
        for(t in GalaxyListModel.Tab.values().filter {it!=GalaxyListModel.Tab.NOTES || host.notes!=null})bar.addView(words(if(t==GalaxyListModel.Tab.NOTES)host.notesTitle else t.title,if(wide)20f else 15f,Color.WHITE,true).apply {
            gravity=Gravity.CENTER_VERTICAL;val side=px(if(wide)26f else 13f);setPadding(side,0,side,0);isFocusable=true
            setOnClickListener {if(t==GalaxyListModel.Tab.NOTES)host.notes?.invoke() else if(t!=tab){tab=t;ticked.clear();render(true)}}
            tabs[t]=this
        },LinearLayout.LayoutParams(if(wide)-1 else -2,px(if(wide)58f else 44f)).apply {if(wide)bottomMargin=px(10f) else rightMargin=px(4f)})
        if(wide)put(bar,56f,480f,230f,-2f) else put(bar,16f,166f,w-32f,-2f)

        val list=LinearLayout(context).apply {orientation=LinearLayout.VERTICAL};body=list
        val left=if(wide)490f else 20f;val right=if(wide)160f else 20f;val top=if(wide)56f else 228f;val foot=if(wide)124f else 196f
        put(ScrollView(context).apply {isVerticalScrollBarEnabled=false;isVerticalFadingEdgeEnabled=true;setFadingEdgeLength(px(24f));addView(list)},left,top,w-left-right,h-top-foot)
        empty=words("",if(wide)24f else 18f,SOFT).apply {gravity=Gravity.CENTER}.also {put(it,left,top,w-left-right,h-top-foot)}

        val tall=if(wide)64f else 54f
        val foots=LinearLayout(context).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        adder=words("Add something",if(wide)20f else 17f,SOFT).apply {
            gravity=Gravity.CENTER_VERTICAL;setPadding(px(24f),0,px(24f),0);background=Ui.round(Color.rgb(11,10,28),32*s,0xB38E7BFF.toInt(),(1.5f*s).toInt().coerceAtLeast(1))
            isFocusable=true;maxLines=1;ellipsize=TextUtils.TruncateAt.END;setOnClickListener {host.add(tab,How.TYPE)}
        }
        foots.addView(adder,LinearLayout.LayoutParams(0,-1,1f))
        fun more(v:View,width:Int=-2)=v.also {foots.addView(it,LinearLayout.LayoutParams(width,-1).apply {leftMargin=px(10f)})}
        val shelf=host.pantry
        pantry=if(shelf==null)null else more(pill("Pantry",if(wide)18f else 15f,radius=32f) {shelf()})
        write=if(wide)more(pill("Write",18f,radius=32f) {host.add(tab,How.WRITE)}) else null
        more(android.widget.ImageView(context).apply {
            setImageResource(R.drawable.ic_mic);imageTintList=android.content.res.ColorStateList.valueOf(Color.rgb(11,10,28));val p=px(if(wide)19f else 16f);setPadding(p,p,p,p)
            background=GalaxyStrip.colours().apply {cornerRadius=32*s};contentDescription="Say what to add";isFocusable=true;setOnClickListener {host.add(tab,How.SAY)}
        },px(tall))
        put(foots,left,h-(if(wide)40f else 122f)-tall,w-left-right,tall)
        render(true)
    }

    override fun shown(){render(false)}
    override fun hidden(){ticked.clear()}

    /** The lists changed, here or on another screen. */
    fun update(){if(body!=null)render(false)}

    private fun render(arrive:Boolean) {
        val list=body ?: return
        for((t,v) in tabs) {
            val on=t==tab;v.isSelected=on;v.setTextColor(if(on)Color.rgb(11,10,28) else Color.WHITE)
            v.background=if(on)Ui.round(Color.WHITE,30*s) else if(wide)glass(30f) else Ui.round(Color.rgb(19,20,30),30*s)
        }
        val now=when(tab) {
            GalaxyListModel.Tab.SHOPPING->GalaxyListModel.items(host.lists.optJSONArray("shopping"),ticked,host.aisles)
            GalaxyListModel.Tab.TODO->GalaxyListModel.items(host.lists.optJSONArray("to do"),ticked)
            else->GalaxyListModel.reminders(host.timers,System.currentTimeMillis())
        }
        pantry?.visibility=if(tab==GalaxyListModel.Tab.SHOPPING)View.VISIBLE else View.GONE
        write?.visibility=if(tab==GalaxyListModel.Tab.REMINDERS)View.GONE else View.VISIBLE
        adder?.text=if(tab==GalaxyListModel.Tab.REMINDERS)"Remind me to…" else "Add something"
        empty?.text=if(now.isEmpty())tab.empty else ""
        val (shape,text)=GalaxyListModel.picture(now);field.show(shape,text)
        if(!arrive && now==lines && list.childCount==now.size)return
        lines=now;list.removeAllViews()
        now.forEachIndexed {i,l->list.addView(row(l,i,arrive),LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=px(if(wide)10f else 8f)})}
    }

    private fun row(l:GalaxyLine,i:Int,arrive:Boolean)=LinearLayout(context).apply {
        val tall=if(wide)66f else 56f;val dot=if(wide)36f else 32f;val size=if(wide)21f else 17f
        gravity=Gravity.CENTER_VERTICAL;minimumHeight=px(tall);background=glass(33f);setPadding(px(if(wide)13f else 10f),px(8f),px(20f),px(8f));isFocusable=true
        addView(FrameLayout(context).apply {
            background=if(l.done)Ui.round(GREEN,dot/2*s) else Ui.round(Color.TRANSPARENT,dot/2*s,0x80C6C8E0.toInt(),px(2f).coerceAtLeast(1))
            if(l.done)addView(Ui.icon(context,R.drawable.ic_check,20,Color.rgb(4,5,15)),FrameLayout.LayoutParams(px(dot*.6f),px(dot*.6f),Gravity.CENTER))
        },LinearLayout.LayoutParams(px(dot),px(dot)).apply {rightMargin=px(14f)})
        addView(words(l.text,size,if(l.done)DONE else Color.WHITE).apply {maxLines=2;ellipsize=TextUtils.TruncateAt.END;if(l.done)paintFlags=paintFlags or Paint.STRIKE_THRU_TEXT_FLAG},LinearLayout.LayoutParams(0,-2,1f))
        if(l.note.isNotBlank())addView(words(l.note,if(wide)17f else 14f,SOFT).apply {setPadding(px(12f),0,0,0);maxLines=1})
        contentDescription="${l.text}${if(l.note.isBlank())"" else ", ${l.note}"}${if(l.done)", done. Tap to put it back." else ". Tap to tick it off, hold to remove it."}"
        setOnClickListener {tick(l)}
        setOnLongClickListener {ask("Remove “${l.text.trim()}”?",if(l.repeats)"It won't come back on its other days either." else null,"Remove"){host.remove(tab,l.id)};true}
        if(arrive && GalaxyMotion.speed(context)>0f && i<10) {
            alpha=0f;translationY=px(22f).toFloat();animate().alpha(1f).translationY(0f).setStartDelay(i*45L).setDuration(450).setInterpolator(PathInterpolator(.2f,.8f,.2f,1f)).start()
        }
    }

    private fun tick(l:GalaxyLine) {
        if(tab==GalaxyListModel.Tab.REMINDERS) {
            // Ticking one that repeats would end every one of them, so that takes a second yes.
            if(l.repeats)ask("Stop this reminder for good?","It repeats. Nothing is needed here to keep it going.","Stop it"){host.tick(tab,l.id,true)}
            else {field.burst();host.tick(tab,l.id,true)}
            return
        }
        if(l.done)ticked-=l.id else {ticked+=l.id;field.burst()}
        host.tick(tab,l.id,!l.done)
        // Show it at once; the server's answer follows and says the same.
        host.lists.optJSONArray(if(tab==GalaxyListModel.Tab.SHOPPING)"shopping" else "to do")?.let {a->for(i in 0 until a.length())a.optJSONObject(i)?.let {if(it.optString("id")==l.id)it.put("done",if(l.done)0 else 1)}}
        render(false)
    }

    private fun ask(title:String,message:String?,yes:String,then:()->Unit) {
        AlertDialog.Builder(context).setTitle(title).setMessage(message).setPositiveButton(yes) {_,_->then()}.setNegativeButton("Keep it",null).show()
    }

    private companion object {val GREEN=Color.parseColor("#4FE6A4")}
}
