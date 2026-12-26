package com.adam.ghosttablet

import android.view.View
import org.json.JSONObject

/** What the hub needs from its home screen, whichever one it has. */
internal interface HubHome {
    val view:View
    /** Something else covers the whole screen, so there's no point drawing. */
    var covered:Boolean
    /** Pictures drawn so far, or null while nothing is being drawn. */
    val drawn:Int?
    fun voice(state:String)
    fun loud(level:Float)
    fun say(text:String)
    fun data(d:JSONObject)
    fun cameras(count:Int?)
    fun focus(id:String)
    fun update()
    fun arrange()
    fun again()
}

/** The Galaxy home screen, with its ring of cards. */
internal class GalaxyHub(private val home:GalaxyHome):HubHome {
    override val view get()=home
    override var covered get()=home.covered
        set(value){home.covered=value}
    override val drawn get()=home.drawn
    override fun voice(state:String)=home.voice(state)
    override fun loud(level:Float)=home.loud(level)
    override fun say(text:String)=home.say(text)
    override fun data(d:JSONObject)=home.data(d)
    override fun cameras(count:Int?)=home.cameras(count)
    override fun focus(id:String)=home.focus(id)
    override fun update()=home.update()
    override fun arrange()=home.arrange()
    override fun again()=home.again()
}
