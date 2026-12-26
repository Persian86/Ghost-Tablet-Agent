package com.adam.ghosttablet

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Ghost's own page: ask him for a trick, or talk to him. */
@SuppressLint("ViewConstructor")
internal class GalaxyGhost(ctx:Context,keys:List<GalaxyKey>,go:(String)->Unit,private val host:Host):
    GalaxyPage(ctx,"Ghost",GalaxySpot(330f,370f,1.45f,195f,270f,.82f),keys,"ghost",go) {
    interface Host {
        /** Starts talking, or stops when he already is. */
        fun talk()
        fun touched()
        /** The hat for today, as on the home screen. */
        fun hat():String
    }
    private var state="idle"
    private var said=""
    private var line:TextView?=null
    private var talk:TextView?=null
    private val tricks=ArrayList<TextView>()

    override fun furnish() {
        tricks.clear()
        val columns=if(wide)3 else 2;val gap=px(12f)
        val rows=LinearLayout(context).apply {orientation=LinearLayout.VERTICAL}
        for(some in GhostTricks.ALL.entries.chunked(columns))rows.addView(LinearLayout(context).apply {
            for(n in 0 until columns) {
                val t=some.getOrNull(n)
                val v=if(t==null)android.view.View(context) else pill(t.value,if(wide)19f else 16f,radius=28f) {host.touched();if(!talking)field.perform(t.key)}.apply {
                    gravity=Gravity.CENTER;setPadding(px(8f),0,px(8f),0);ellipsize=TextUtils.TruncateAt.END;tricks+=this
                }
                addView(v,LinearLayout.LayoutParams(0,px(if(wide)62f else 52f),1f).apply {if(n>0)leftMargin=gap})
            }
        },LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=gap})
        val scroll=ScrollView(context).apply {isVerticalScrollBarEnabled=false;isVerticalFadingEdgeEnabled=true;setFadingEdgeLength(px(24f));addView(rows)}
        val ask=words("Ask him for a trick",if(wide)24f else 18f,Color.WHITE,true)
        line=words("",if(wide)21f else 16f,SOFT).apply {gravity=Gravity.CENTER;maxLines=if(wide)3 else 2;ellipsize=TextUtils.TruncateAt.END}
        talk=words("",if(wide)21f else 17f,Color.rgb(11,10,28),true).apply {
            gravity=Gravity.CENTER;background=GalaxyStrip.colours().apply {cornerRadius=32*s};isFocusable=true;setOnClickListener {host.talk()}
        }
        if(wide) {
            put(ask,660f,72f,460f,-2f);put(scroll,660f,120f,w-660f-150f,h-120f-48f)
            put(line!!,56f,598f,560f,84f);put(talk!!,206f,h-110f,260f,64f)
        }else {
            put(line!!,24f,398f,w-48f,46f);put(talk!!,(w-220f)/2,452f,220f,54f)
            put(ask,24f,528f,w-48f,-2f);put(scroll,24f,562f,w-48f,h-562f-112f)
        }
        render()
    }
    override fun shown(){render()}

    private val talking get()=state!="idle"
    fun voice(now:String) {
        if(now==state)return
        if(state=="idle")said=""
        state=now;render()
    }
    fun loud(level:Float){if(showing)field.loud(level)}
    fun say(text:String){if(text.isNotBlank()){said=text.trim();line?.text=said}}

    private fun render() {
        val (doing,light)=when(state) {
            "listening"->"LISTENING" to GalaxyShape.GHOST
            "connecting","thinking","processing"->"THINKING" to GalaxyShape.GHOST
            "speaking"->"SPEAKING" to GalaxyShape.GHOST
            else->"IDLE" to GalaxyShape.GHOST
        }
        field.state(doing);field.show(light);field.around(host.hat(),"",Season.id(),false)
        if(state!="speaking")field.loud(0f)
        talk?.text=if(talking)"Stop talking" else "Talk to Ghost"
        for(t in tricks){t.alpha=if(talking).4f else 1f;t.isEnabled=!talking}
        line?.text=said.ifBlank {when(state){"idle"->"Say “Hey Ghost”, or tap him for a tickle";"listening","connecting"->"Go ahead, he's listening";"speaking"->"";else->"Thinking"}}
    }
}

/** Everything he can do when he's asked, with no Android in it so it can be tested. */
internal object GhostTricks {
    val ALL=linkedMapOf("swoop" to "Swoop","twirl" to "Twirl","flip" to "Flip","bounce" to "Bounce","wiggle" to "Wiggle","juggle" to "Juggle",
        "teleport" to "Vanish","fall" to "Fall over","peek" to "Peek","wave" to "Wave","cheer" to "Cheer","giggle" to "Giggle","kiss" to "Blow a kiss",
        "read" to "Read a book","stretch" to "Stretch","think" to "Think","shy" to "Act shy","proud" to "Look proud")
}
