package com.adam.ghosttablet

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Something the house saw, and when. */
internal class GalaxySeen(val text:String,val time:String) {
    companion object {
        /** The latest few, newest first. */
        fun from(items:JSONArray?)=(0 until (items?.length() ?: 0)).mapNotNull {items?.optJSONObject(it)}.filter {it.optString("text").isNotBlank()}.take(6)
            .map {GalaxySeen(it.optString("text"),SimpleDateFormat("h:mm a",Locale.getDefault()).format(Date((it.optDouble("at",0.0)*1000).toLong())).lowercase(Locale.getDefault()))}
    }
}

/**
 * The Cameras page: one camera big and live, the others beside it as still pictures, and what was seen today.
 * Only the big picture streams; the small ones are looked at again once a minute while the page is open.
 */
@SuppressLint("ViewConstructor")
internal class GalaxyCameras(private val a:AppCompatActivity,keys:List<GalaxyKey>,go:(String)->Unit,private val host:Host):
    GalaxyPage(a,"Cameras",GalaxySpot(1010f,84f,.3f,340f,74f,.2f),keys,"cameras",go) {
    interface Host {
        /** A live picture that asks [pick] which camera to show each time it opens. */
        fun live(pick:()->String?):View
        fun reload(live:View)
        /** Full screen: one camera with all its controls, or every camera at once when there's no name. */
        fun open(camera:String?)
        fun seenToday()
        fun speak()
        /** Having Ghost watch a camera, and what he noticed; null where that isn't offered. */
        val watch:(()->Unit)? get()=null
    }
    private var names=listOf<String>()
    private var door=""
    private var talk=false
    private var picked:String?=null
    private var seen=listOf<GalaxySeen>()
    private var asked=false
    private val live=host.live {picked}.apply {
        clipToOutline=true;outlineProvider=ViewOutlineProvider.BACKGROUND;contentDescription="The camera, live. Tap for the whole screen."
    }
    private val pictures=HashMap<String,android.graphics.Bitmap>()
    private var tiles=listOf<Triple<String,View,ImageView>>()
    private var edge:GalaxyEdge?=null
    private var chip:TextView?=null
    private var speak:View?=null
    private var save:TextView?=null
    private var note:TextView?=null
    private var rows:LinearLayout?=null
    private var looking:Job?=null
    private var clip:Job?=null
    private var stop=false

    override fun furnish() {
        (live.parent as? FrameLayout)?.removeView(live)
        val left=if(wide)56f else 18f;val top=if(wide)140f else 118f
        val width=if(wide)w-540f else w-36f;val height=if(wide)h-344f else 232f
        val radius=if(wide)34f else 28f;val room=if(wide)20f else 14f
        edge=GalaxyEdge(context,s,radius*s,room*s).also {put(it,left-room,top-room,width+room*2,height+room*2)}
        live.background=Ui.round(Color.rgb(18,18,42),radius*s);put(live,left,top,width,height)
        chip=words("",if(wide)17f else 14f,Color.WHITE,true).apply {
            gravity=Gravity.CENTER_VERTICAL;background=Ui.round(GalaxyHome.SKY,16*s);setPadding(px(13f),px(7f),px(13f),px(7f))
            val dot=android.graphics.drawable.GradientDrawable().apply {shape=android.graphics.drawable.GradientDrawable.OVAL;setColor(Color.parseColor("#FF4D6D"));setSize(px(9f),px(9f))}
            setCompoundDrawablesWithIntrinsicBounds(dot,null,null,null);compoundDrawablePadding=px(8f);maxLines=1;ellipsize=TextUtils.TruncateAt.END
        }.also {put(it,left+14,top+14,-2f,-2f);(it.layoutParams as LayoutParams).rightMargin=0;it.maxWidth=px(width-28)}

        val under=top+height+16
        val buttons=LinearLayout(context).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        fun add(v:View)=buttons.addView(v,LinearLayout.LayoutParams(-2,px(48f)).apply {rightMargin=px(10f)})
        speak=pill("Speak",icon=R.drawable.ic_mic) {host.speak()}.also(::add)
        save=pill("Save clip",icon=R.drawable.ic_play) {saveClip()}.also(::add)
        host.watch?.let {go->add(pill("Watch",icon=R.drawable.ic_eye) {go()})}
        put(buttons,left,under,-2f,48f)
        note=words("",15f,SOFT).apply {maxLines=3;accessibilityLiveRegion=ACCESSIBILITY_LIVE_REGION_POLITE}
        rows=LinearLayout(context).apply {orientation=LinearLayout.VERTICAL}
        if(wide) {
            put(note!!,left,under+60,330f,-2f)
            put(rows!!,left+364,under-6,width-364,-2f)
            put(ScrollView(context).apply {isVerticalScrollBarEnabled=false;addView(small())},w-460f,140f,312f,h-180f)
        }else {
            put(HorizontalScrollView(context).apply {isHorizontalScrollBarEnabled=false;addView(small())},18f,432f,w-36f,84f)
            put(note!!,24f,520f,w-48f,-2f)
            put(words("Seen today",18f,Color.WHITE,true),24f,548f,-2f,-2f)
            put(rows!!,24f,574f,w-48f,-2f)
        }
        draw()
    }

    /** The other cameras, and one more for all of them together. */
    private fun small()=LinearLayout(context).apply {
        orientation=if(wide)LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        val tall=if(wide)144f else 84f;val across=if(wide)312f else 84f;val r=if(wide)24f else 18f
        fun place(v:View,big:Float)=addView(v,LinearLayout.LayoutParams(px(across),px(big)).apply {if(wide)bottomMargin=px(16f) else rightMargin=px(8f)})
        tiles=names.map {name->
            val picture=ImageView(context).apply {scaleType=ImageView.ScaleType.CENTER_CROP;pictures[name]?.let {setImageBitmap(it)};importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
            val box=FrameLayout(context).apply {
                background=Ui.round(Color.rgb(18,18,42),r*s);clipToOutline=true;outlineProvider=ViewOutlineProvider.BACKGROUND
                addView(picture,LayoutParams(-1,-1))
                addView(words(name,if(wide)16f else 11.5f,Color.WHITE,true).apply {
                    maxLines=1;ellipsize=TextUtils.TruncateAt.END;background=Ui.round(GalaxyHome.SKY,12*s)
                    if(wide)setPadding(px(12f),px(6f),px(12f),px(6f)) else setPadding(px(6f),px(3f),px(6f),px(3f))
                },LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.START).apply {val m=px(if(wide)12f else 6f);setMargins(m,m,m,m)})
                isFocusable=true;contentDescription="Show $name";setOnClickListener {pick(name)}
            }
            place(box,tall);Triple(name,box as View,picture)
        }
        if(names.size>1)place(words(if(wide)"Every camera at once" else "All live",if(wide)18f else 13f,Color.WHITE,true).apply {
            gravity=Gravity.CENTER;background=glass(r);isFocusable=true;setOnClickListener {host.open(null)}
        },if(wide)72f else tall)
    }

    private fun draw() {
        val name=picked
        chip?.text=if(name!=null)"Live, $name" else if(asked)"No cameras yet" else "Opening…"
        for((n,box,_) in tiles){box.alpha=if(n==name)1f else .62f;box.isSelected=n==name}
        speak?.visibility=if(talk && name!=null && name==door)View.VISIBLE else View.GONE
        save?.visibility=if(name==null)View.GONE else View.VISIBLE
        rows?.let {list->
            list.removeAllViews();val size=if(wide)18f else 16f
            if(seen.isEmpty()){if(asked)list.addView(words("Nothing seen yet today",size,SOFT).apply {gravity=Gravity.CENTER_VERTICAL},LinearLayout.LayoutParams(-1,px(52f)));return}
            for(one in seen.take(if(wide)((h-606)/52).toInt().coerceIn(2,6) else 3))list.addView(LinearLayout(context).apply {
                gravity=Gravity.CENTER_VERTICAL;isFocusable=true;contentDescription="${one.text}, ${one.time}. Opens everything seen today.";setOnClickListener {host.seenToday()}
                addView(words(one.text,size).apply {maxLines=1;ellipsize=TextUtils.TruncateAt.END},LinearLayout.LayoutParams(0,-2,1f))
                addView(words(one.time,size,SOFT).apply {setPadding(px(14f),0,0,0)})
            },LinearLayout.LayoutParams(-1,px(if(wide)52f else 48f)))
        }
    }

    private fun pick(name:String) {
        if(name==picked)return host.open(name)
        picked=name;edge?.flare();field.poke();host.reload(live);draw()
    }

    override fun shown() {
        looking?.cancel()
        looking=a.lifecycleScope.launch {
            while(true) {
                look();delay(60_000)
            }
        }
    }
    override fun hidden(){looking?.cancel();stop=true}

    private suspend fun look() {
        val api=ServerApi(a)
        val status=withContext(Dispatchers.IO) {try {api.cameraStatus()}catch(_:Exception){null}}
        if(status!=null) {
            val cams=status.optJSONArray("cameras") ?: JSONArray()
            val now=(0 until cams.length()).mapNotNull {cams.optJSONObject(it)?.optString("name")?.takeIf {n->n.isNotBlank()}}
            door=status.optString("door");asked=true
            val fresh=now!=names;names=now
            val moved=picked !in now
            if(moved)picked=now.firstOrNull {it==door} ?: now.firstOrNull()
            // Laying the page out again reopens the live picture by itself.
            if(fresh && width>0)onSizeChanged(width,height,width,height) else {if(moved)host.reload(live);draw()}
        }
        val (can,today)=withContext(Dispatchers.IO) {
            (try {api.door()}catch(_:Exception){JSONObject()}) to (try {api.today()}catch(_:Exception){null})
        }
        talk=can.optBoolean("talk");if(talk && can.optString("camera").isNotBlank())door=can.optString("camera")
        if(today!=null)seen=GalaxySeen.from(today.optJSONArray("items"))
        draw()
        // One link shows them all, in the order they're listed. A camera that doesn't answer keeps its last picture.
        val path=withContext(Dispatchers.IO) {try {api.cameraView("all").optString("path")}catch(_:Exception){""}}
        if(path.isBlank())return
        names.forEachIndexed {i,name->
            if(name==picked && pictures[name]!=null)return@forEachIndexed
            val b=withContext(Dispatchers.IO) {try {small(api.cameraPicture(path,i))}catch(_:Exception){null}} ?: return@forEachIndexed
            pictures[name]=b;tiles.firstOrNull {it.first==name}?.third?.setImageBitmap(b)
        }
    }
    /** Read at about the size it's shown, so a wall of 4K cameras doesn't fill the memory. */
    private fun small(jpeg:ByteArray):android.graphics.Bitmap? {
        val o=BitmapFactory.Options().apply {inJustDecodeBounds=true};BitmapFactory.decodeByteArray(jpeg,0,jpeg.size,o)
        val want=px(312f).coerceAtLeast(1);var k=1;while(o.outWidth/(k*2)>=want)k*=2
        return BitmapFactory.decodeByteArray(jpeg,0,jpeg.size,BitmapFactory.Options().apply {inSampleSize=k})
    }

    /** Records what the camera sees until it's tapped again, for half a minute at most. */
    private fun saveClip() {
        val name=picked ?: return
        if(clip?.isActive==true){stop=true;return}
        stop=false
        clip=a.lifecycleScope.launch {
            save?.text="Stop";note?.text="Recording $name…"
            val api=ServerApi(a)
            val said=try {
                val path=withContext(Dispatchers.IO) {api.cameraView(name).getString("path")}
                val id=withContext(Dispatchers.IO) {api.cameraRecord(path,"recordings/0").getString("id")}
                for(i in 0 until CLIP){if(stop)break;delay(1000)}
                note?.text="Saving…"
                val done=withContext(Dispatchers.IO) {api.cameraRecord(path,"recording/$id/stop")}
                if(done.optString("state")=="saved")"Saved. Tap the picture to find it." else "That clip didn't save. Try again."
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){e.message?.substringAfter(": ") ?: "That clip didn't save. Try again."}
            save?.text="Save clip";note?.text=said;delay(8000);if(note?.text==said)note?.text=""
        }
    }

    private companion object {const val CLIP=30}
}
