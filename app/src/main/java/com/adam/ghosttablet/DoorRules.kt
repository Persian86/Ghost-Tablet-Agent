package com.adam.ghosttablet

import org.json.JSONObject

/** The rules behind the door-first home screen, with no Android in them so they can be tested. */
internal object DoorRules {
    /** Pages a door-first hub doesn't show. Ghost answers out loud instead. */
    val LEFT_OUT=setOf("marquee","youtube","shopping","calendar","notes","news")
    /** How long the door fills the screen when nobody touches it: after a ring, and when somebody opened it. */
    const val RING_FOR=30_000L
    const val OPEN_FOR=60_000L
    /** A press of the bell this long ago still opens the door screen (the tablet may have had to start the app). */
    const val FRESH=25_000L

    /** Was that the bell, and not a parcel or somebody walking past? */
    fun bell(kind:String)=kind !in setOf("delivery","visitor","parcel","")
    fun frames(busy:Boolean)=if(busy)60 else 30
    /** Whether this turn of the screen draws Ghost. [quick] = how long since he was last drawn, in nanoseconds. */
    fun due(since:Long,frames:Int)=since>=1_000_000_000L/frames-4_000_000L

    fun rooms(dash:JSONObject?):String {
        val t=dash?.optJSONObject("home")?.optJSONArray("tiles") ?: return "Open"
        if(t.length()==0)return "Open"
        val on=(0 until t.length()).count {t.optJSONObject(it)?.optString("state")=="on"}
        return if(on==0)"All off" else "$on on"
    }
    fun family(alarm:JSONObject?):String {
        val all=alarm?.optJSONArray("people")?.length() ?: 0
        if(all==0)return "See map"
        val home=alarm!!.optInt("home")
        return if(home>=all)"All home" else if(home<=0)"All out" else "$home of $all home"
    }
    fun security(alarm:JSONObject?)=when(alarm?.optString("state").orEmpty()) {
        "disarmed"->"Alarm off";"armed_home","armed_night"->"On, home";"armed_away","armed_vacation"->"On, away"
        "arming"->"Turning on";"pending","triggered"->"Alarm!";else->"Open"
    }
    fun weather(dash:JSONObject?):Pair<String,String>? {
        val w=dash?.optJSONObject("weather")?.takeIf {it.has("temp")} ?: return null
        val high=w.optJSONArray("days")?.optJSONObject(0)?.takeIf {it.has("max")}?.optInt("max")
        return (high?.let {"High $it°"} ?: "Weather") to "${w.optInt("temp")}°"
    }
    /** The camera meant by [wanted]: its exact name, or the first that has it in its name. */
    fun camera(wanted:String,names:List<String>):String? {
        val w=wanted.trim();if(w.isEmpty())return null
        return names.firstOrNull {it.equals(w,true)} ?: names.firstOrNull {it.contains(w,true)}
    }
}

/**
 * Notices a camera picture that has stopped. Every [EVERY] the picture's page is asked how it's going: a video says how
 * far it has played, a page of still pictures says what it tells the viewer, and one that has seized up says nothing.
 */
internal class DoorWatch {
    private var last="";private var bad=0;private var restartedAt=-GAP
    var live=false;private set
    fun fresh() {last="";bad=0;live=false}
    /** True when the picture should be opened again from scratch. */
    fun heard(answer:String?,now:Long):Boolean {
        val stuck=answer==null || answer=="i" || answer=="null" || (answer.startsWith("v") && answer==last) || answer.contains("onnecting") || answer.contains("expired")
        last=answer.orEmpty()
        if(!stuck){bad=0;live=true;return false}
        live=false
        if(++bad<TIMES || now-restartedAt<GAP)return false
        bad=0;last="";restartedAt=now;return true
    }
    companion object {
        const val EVERY=8_000L
        private const val TIMES=3;private const val GAP=60_000L
        /** Asks the camera page how it's going. */
        const val ASK="(function(){var v=document.querySelector('video:not([hidden])');if(v)return 'v'+((v.getVideoPlaybackQuality&&v.getVideoPlaybackQuality().totalVideoFrames)||v.currentTime);var c=document.querySelector('figcaption');return 'i'+(c?c.textContent:'')})()"
    }
}
