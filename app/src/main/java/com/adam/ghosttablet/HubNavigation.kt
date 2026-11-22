package com.adam.ghosttablet

/** Presentation only: navigation never starts/stops a microphone or a voice session. */
internal class HubNavigation {
    enum class Page(val title:String) { HOME("Home"), ROOMS("Home Assistant"), GHOST("Ghost"), CAMERAS("Cameras"), MARQUEE("Marquee"), CALENDAR("Calendar"), NOTES("Notes"), SHOPPING("Shopping") }
    var page=Page.HOME;private set
    var talking=false;private set
    private var roomPresent:Boolean?=null
    private var voiceReturn:Page?=null
    fun returnToMarquee():Boolean {
        if(!talking || page !in setOf(Page.GHOST,Page.MARQUEE))return false
        voiceReturn=Page.MARQUEE;return true
    }
    fun openMarquee(){page=Page.MARQUEE;voiceReturn=if(talking)Page.MARQUEE else null}
    fun select(value:Page){page=value;if(value!=Page.GHOST)voiceReturn=null}
    fun home(hasSession:Boolean) {voiceReturn=null;page=if(hasSession)Page.GHOST else Page.HOME}
    fun swipe(direction:Int) {
        if(direction==0)return
        page=neighbour(direction)
        voiceReturn=null
    }
    /** The page a swipe in [direction] would land on (negative = forward), without moving. */
    fun neighbour(direction:Int):Page {
        val pages=Page.values();val offset=if(direction<0)1 else -1
        return pages[(page.ordinal+offset+pages.size)%pages.size]
    }
    fun idle(elapsed:Long,timeoutSeconds:Int,mediaPlaying:Boolean=false):Boolean {
        if(talking || (page==Page.MARQUEE && mediaPlaying) || page==Page.HOME || timeoutSeconds<=0 || elapsed<timeoutSeconds*1000L)return false
        page=Page.HOME;return true
    }
    fun restore(value:String?){page=Page.values().firstOrNull{it.name==value} ?: Page.HOME}
    fun presence(present:Boolean?,mediaPlaying:Boolean=false):Boolean {
        if(present==null || present==roomPresent)return false
        roomPresent=present
        if(talking || (page==Page.MARQUEE && mediaPlaying))return false
        page=if(present)Page.HOME else Page.GHOST
        return true
    }
    fun voice(state:String):Boolean {
        val active=state in ACTIVE
        val started=active && !talking
        if(started){voiceReturn=if(page==Page.MARQUEE)Page.MARQUEE else null;page=Page.GHOST}
        else if(!active && talking){page=voiceReturn ?: if(roomPresent==false)Page.GHOST else Page.HOME;voiceReturn=null}
        talking=active
        return started
    }
    companion object {
        private val ACTIVE=setOf("connecting","listening","thinking","speaking","processing")
        fun stateForSession(state:String,hasSession:Boolean)=if(!hasSession && state in ACTIVE)"idle" else state
    }
}
