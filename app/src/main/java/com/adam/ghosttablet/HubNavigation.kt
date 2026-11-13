package com.adam.ghosttablet

/** Presentation only: navigation never starts/stops a microphone or a voice session. */
internal class HubNavigation {
    enum class Page(val title:String) { HOME("Home"), GHOST("Ghost"), CAMERAS("Cameras"), ROOMS("Rooms"), CALENDAR("Calendar") }
    var page=Page.HOME;private set
    var talking=false;private set
    fun select(value:Page){page=value}
    fun restore(value:String?){page=Page.values().firstOrNull{it.name==value} ?: Page.HOME}
    fun voice(state:String):Boolean {
        val active=state in setOf("connecting","listening","thinking","speaking","processing")
        val started=active && !talking
        if(started)page=Page.GHOST
        else if(!active && talking)page=Page.HOME
        talking=active
        return started
    }
}
