package com.adam.ghosttablet

/** Presentation only: navigation never starts/stops a microphone or a voice session. */
internal class HubNavigation {
    enum class Page(val title:String) { HOME("Home"), ROOMS("Home Assistant"), GHOST("Ghost"), CAMERAS("Cameras"), CALENDAR("Calendar") }
    var page=Page.HOME;private set
    var talking=false;private set
    private var roomPresent:Boolean?=null
    fun select(value:Page){page=value}
    fun swipe(direction:Int) {
        if(direction==0)return
        val pages=Page.values();val offset=if(direction<0)1 else -1
        page=pages[(page.ordinal+offset+pages.size)%pages.size]
    }
    fun idle(elapsed:Long,timeoutSeconds:Int):Boolean {
        if(talking || page==Page.HOME || timeoutSeconds<=0 || elapsed<timeoutSeconds*1000L)return false
        page=Page.HOME;return true
    }
    fun restore(value:String?){page=Page.values().firstOrNull{it.name==value} ?: Page.HOME}
    fun presence(present:Boolean?):Boolean {
        if(present==null || present==roomPresent)return false
        roomPresent=present
        if(talking)return false
        page=if(present)Page.HOME else Page.GHOST
        return true
    }
    fun voice(state:String):Boolean {
        val active=state in ACTIVE
        val started=active && !talking
        if(started)page=Page.GHOST
        else if(!active && talking)page=if(roomPresent==false)Page.GHOST else Page.HOME
        talking=active
        return started
    }
    companion object {
        private val ACTIVE=setOf("connecting","listening","thinking","speaking","processing")
        fun stateForSession(state:String,hasSession:Boolean)=if(!hasSession && state in ACTIVE)"idle" else state
    }
}
