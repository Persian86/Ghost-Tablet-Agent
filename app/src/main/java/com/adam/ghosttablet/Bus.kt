package com.adam.ghosttablet

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

/** Tiny event bus from the service / voice session to whatever screen is open. Always delivers on the main thread. */
object Bus {
    sealed class Event {
        data class Link(val up: Boolean, val phase:String=if(up)"online" else "retrying", val retryAt:Long=0L) : Event()
        data class Action(val changed:Boolean=true) : Event()
        data class Voice(val state: String) : Event()
        data class Wake(val listening: Boolean) : Event()
        data class Camera(val on: Boolean, val front: Boolean) : Event()   // Ghost asked to look / stop looking        // "Hey Ghost" listening or not          // idle | connecting | listening | thinking | speaking
        /** The doorbell was pressed. */
        data class Door(val camera:String) : Event()
        data class Level(val value: Float) : Event()            // 0..1, mic or voice loudness for the orb
        data class Heard(val text: String) : Event()            // what the user said (final for the turn)
        data class Said(val text: String) : Event()             // what Ghost said (final for the turn)
        data class Log(val text: String) : Event()
        data class Status(val text: String) : Event()
        data class Announce(val text: String) : Event()      // a message for the room — shown big on the hub
        data class Quiet(val active: Boolean, val label: String?) : Event()   // Do Not Disturb changed
        data class Timers(val items: org.json.JSONArray) : Event()            // every running timer / alarm in the house
        data class TimerRing(val timer: org.json.JSONObject, val text: String) : Event()   // one of ours went off
        data class TimerStopped(val id: String) : Event()
        data class Lists(val lists: org.json.JSONObject) : Event()            // shopping, to do, …
        data class Notes(val items: org.json.JSONArray) : Event()             // notes the family left each other
        data class Alarm(val msg: org.json.JSONObject) : Event()              // the house alarm changed (alarm_status / alarm_result)
    }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<(Event) -> Unit>()

    fun listen(l: (Event) -> Unit) { listeners.add(l) }
    fun unlisten(l: (Event) -> Unit) { listeners.remove(l) }
    fun post(e: Event) { main.post { listeners.forEach { it(e) } } }
    /** Recheck session ownership when an asynchronous UI event is actually delivered. */
    fun postIf(e:Event,allowed:()->Boolean) {main.post {if(allowed())listeners.forEach {it(e)}}}
}
