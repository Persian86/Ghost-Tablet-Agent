package com.adam.ghosttablet

/** Presentation only: navigation never starts/stops a microphone or a voice session. */
internal class HubNavigation {
    enum class Page(val title:String) { HOME("Home"), ROOMS("Home Assistant"), GHOST("Ghost"), CAMERAS("Cameras"), MARQUEE("Marquee"), YOUTUBE("YouTube"), CALENDAR("Calendar"), NOTES("Notes"), SHOPPING("Shopping"), SECURITY("Security") }
    var page=Page.HOME;private set
    var talking=false;private set
    private var roomPresent:Boolean?=null
    private var voiceReturn:Page?=null
    fun returnToMarquee():Boolean {
        if(!talking || page !in setOf(Page.GHOST,Page.MARQUEE))return false
        voiceReturn=Page.MARQUEE;return true
    }
    fun openMarquee(){page=Page.MARQUEE;voiceReturn=if(talking)Page.MARQUEE else null}
    fun openYouTube(){page=Page.YOUTUBE;voiceReturn=if(talking)Page.YOUTUBE else null}
    fun select(value:Page){page=value;if(value!=Page.GHOST)voiceReturn=null}
    fun home(hasSession:Boolean) {voiceReturn=null;page=if(hasSession)Page.GHOST else Page.HOME}
    fun swipe(direction:Int) {
        if(direction==0)return
        page=neighbour(direction)
        voiceReturn=null
    }
    /** The page a swipe in [direction] would land on (negative = forward), without moving. */
    fun neighbour(direction:Int):Page {
        val pages=RING;val offset=if(direction<0)1 else -1
        // Security opens from the pages panel; swiping off it continues from Home.
        val at=pages.indexOf(if(page in pages)page else Page.HOME)
        return pages[(at+offset+pages.size)%pages.size]
    }
    fun idle(elapsed:Long,timeoutSeconds:Int,mediaPlaying:Boolean=false):Boolean {
        if(talking || (page in MEDIA && mediaPlaying) || page==Page.HOME || timeoutSeconds<=0 || elapsed<timeoutSeconds*1000L)return false
        page=Page.HOME;return true
    }
    fun restore(value:String?){page=Page.values().firstOrNull{it.name==value} ?: Page.HOME}
    fun presence(present:Boolean?,mediaPlaying:Boolean=false):Boolean {
        if(present==null || present==roomPresent)return false
        roomPresent=present
        if(talking || (page in MEDIA && mediaPlaying))return false
        page=if(present)Page.HOME else Page.GHOST
        return true
    }
    fun voice(state:String):Boolean {
        val active=state in ACTIVE
        val started=active && !talking
        if(started){voiceReturn=if(page in MEDIA)page else null;page=Page.GHOST}
        else if(!active && talking){page=voiceReturn ?: if(roomPresent==false)Page.GHOST else Page.HOME;voiceReturn=null}
        talking=active
        return started
    }
    companion object {
        /** Pages that play video: they stay put while something is playing. */
        val MEDIA=setOf(Page.MARQUEE,Page.YOUTUBE)
        /** The swipe ring, in the order asked for. Security is opened from the pages panel only. */
        val RING=Page.values().filter {it!=Page.SECURITY}
        private val ACTIVE=setOf("connecting","listening","thinking","speaking","processing")
        fun stateForSession(state:String,hasSession:Boolean)=if(!hasSession && state in ACTIVE)"idle" else state
    }
}
