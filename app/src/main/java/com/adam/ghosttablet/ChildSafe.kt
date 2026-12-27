package com.adam.ghosttablet

import android.content.Context
import org.json.JSONObject

/**
 * Child safety as Ghost Server last described it for this tablet (server: childsafe.py). The server decides who
 * is here and what's allowed; the tablet carries it out: which pages open, which abilities run, how Marquee is
 * limited. Remembered across restarts, so a tablet that can't reach the server starts at the safe level.
 */
internal object ChildSafe {
    data class State(val on:Boolean=false,val level:String="all",val why:String="off",val until:Long=0,
                     val blocked:Set<String> =emptySet(),val youtube:Boolean=true,val rating:Int?=null,val awayRules:String="") {
        /** 0 = G, 1 = PG, 2 = no limit. */
        val rank get()=when(level){"G"->0;"PG"->1;else->2}
        val limited get()=on && rank<2
    }
    fun parse(m:JSONObject):State {
        val on=m.optBoolean("on");if(!on)return State()
        // A level this app doesn't know is treated as G, never as no limit.
        val level=m.optString("level").takeIf {it in setOf("G","PG","all")} ?: "G"
        val list=m.optJSONArray("blocked")
        return State(true,level,m.optString("why"),(m.optDouble("until",0.0)*1000).toLong(),
            (0 until (list?.length() ?: 0)).map {list!!.optString(it)}.toSet(),
            if(level=="all")true else level=="PG" && m.optBoolean("youtube"),
            if(level=="all")null else m.optInt("rating",0).coerceIn(0,1),m.optString("away_rules"))
    }
    /** What to assume before the server has said anything since the app started. */
    fun asleep(rules:String)=State(true,"G","unsure",0,setOf("youtube","open_app","open_link","look"),false,0,rules)

    @Volatile var state=State();private set
    @Volatile private var loaded=false
    /** On the main thread, after every change. */
    val watchers=java.util.concurrent.CopyOnWriteArraySet<(State)->Unit>()
    private val ui by lazy {android.os.Handler(android.os.Looper.getMainLooper())}
    private fun sp(c:Context)=c.applicationContext.getSharedPreferences("ghost_child_safety",Context.MODE_PRIVATE)

    fun load(c:Context) {
        if(loaded)return
        loaded=true
        if(sp(c).getBoolean("on",false))state=asleep(sp(c).getString("rules","").orEmpty())
    }
    /** Takes in the server's word. Returns true when it's stricter than before. */
    fun apply(c:Context,m:JSONObject):Boolean {
        val old=state;val new=parse(m)
        loaded=true;state=new
        if(old.on!=new.on || old.awayRules!=new.awayRules)sp(c).edit().putBoolean("on",new.on).putString("rules",new.awayRules).apply()
        if(old!=new)ui.post {watchers.forEach {it(new)}}
        return new.rank<old.rank
    }
    /**
     * The camera view itself may always open: it only shows people themselves, and it's how a grown-up gets recognised.
     * What [sees] stops is the pictures going to the assistant.
     */
    fun blocks(name:String)=blocks(state,name)
    fun blocks(s:State,name:String)=s.limited && name in s.blocked && name!="look"
    /** Whether the assistant may be sent pictures from the camera. */
    val sees get()=sees(state)
    fun sees(s:State)=!s.limited || "look" !in s.blocked
    const val REFUSED="Child safety is on at this tablet, so that wasn't done. A grown-up there can allow it."

    /** One line for the pages panel. */
    fun line(s:State,now:Long)=when {
        !s.on->""
        s.level=="PG"->"PG is allowed for ${(((s.until-now)/60000L)+1).coerceIn(1,30)} more min. Tap to go back to G"
        s.level=="G"->"Rated G right now. Grown-ups: tap here"
        else->""
    }
}
