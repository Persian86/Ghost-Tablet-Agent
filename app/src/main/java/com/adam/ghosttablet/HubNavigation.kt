package com.adam.ghosttablet

/** Presentation only: navigation never starts/stops a microphone or a voice session. */
internal class HubNavigation {
    enum class Page(val title:String) { HOME("Home"), DOOR("Front door"), ROOMS("Home Assistant"), GHOST("Ghost"), CAMERAS("Cameras"), MARQUEE("Marquee"), YOUTUBE("YouTube"), SPOTIFY("Spotify"), CALENDAR("Calendar"), NOTES("Notes"), SHOPPING("Shopping"), SECURITY("Security") }
    /** Home is the Galaxy screen, where Ghost listens and talks, and the front door has a page of its own. */
    var galaxy=false
    /** The home screen is the front door (DoorHome), with only these pages either side. */
    var doorFirst=false
    val ring get()=if(doorFirst)DOOR_FIRST else if(galaxy)listOf(Page.HOME,Page.DOOR)+RING.drop(1) else RING
    /** Ghost himself is on the screen, so a conversation can happen right here. */
    val withGhost get()=page==Page.GHOST || (galaxy && page==Page.HOME)
    private val ghostPage get()=if(galaxy)Page.HOME else Page.GHOST
    var page=Page.HOME;private set
    var talking=false;private set
    private var roomPresent:Boolean?=null
    private var voiceReturn:Page?=null
    fun returnToMarquee():Boolean {
        if(!talking || (!withGhost && page!=Page.MARQUEE))return false
        voiceReturn=Page.MARQUEE;return true
    }
    fun openMarquee(){page=Page.MARQUEE;voiceReturn=if(talking)Page.MARQUEE else null}
    fun openYouTube(){page=Page.YOUTUBE;voiceReturn=if(talking)Page.YOUTUBE else null}
    /** Asked for out loud: it stays up when the conversation ends. */
    fun asked(value:Page){select(value);voiceReturn=if(talking && value!=Page.HOME)value else null}
    fun select(value:Page){page=if(value==Page.DOOR && (!galaxy || doorFirst))Page.HOME else value;if(value!=Page.GHOST)voiceReturn=null}
    fun home(hasSession:Boolean) {voiceReturn=null;page=if(hasSession)ghostPage else Page.HOME}
    fun swipe(direction:Int) {
        if(direction==0)return
        page=neighbour(direction)
        voiceReturn=null
    }
    /** The page a swipe in [direction] would land on (negative = forward), without moving. */
    fun neighbour(direction:Int):Page {
        val pages=ring;val offset=if(direction<0)1 else -1
        // Security opens from the pages panel; swiping off it continues from Home.
        val at=pages.indexOf(if(page in pages)page else Page.HOME)
        return pages[(at+offset+pages.size)%pages.size]
    }
    fun idle(elapsed:Long,timeoutSeconds:Int,mediaPlaying:Boolean=false):Boolean {
        if(talking || (page in MEDIA && mediaPlaying) || page==Page.HOME || timeoutSeconds<=0 || elapsed<timeoutSeconds*1000L)return false
        page=Page.HOME;return true
    }
    fun restore(value:String?){page=(ring+Page.SECURITY).firstOrNull{it.name==value} ?: Page.HOME}
    fun presence(present:Boolean?,mediaPlaying:Boolean=false):Boolean {
        if(present==null || present==roomPresent)return false
        roomPresent=present
        if(talking || (page in MEDIA && mediaPlaying))return false
        page=if(present)Page.HOME else ghostPage
        return true
    }
    fun voice(state:String):Boolean {
        val active=state in ACTIVE
        val started=active && !talking
        if(started){voiceReturn=if(page in MEDIA)page else null;if(!withGhost)page=ghostPage}
        else if(!active && talking){page=voiceReturn ?: if(roomPresent==false)ghostPage else Page.HOME;voiceReturn=null}
        talking=active
        return started
    }
    companion object {
        val DOOR_FIRST=listOf(Page.HOME,Page.CAMERAS,Page.ROOMS)
        /** Pages that play video: they stay put while something is playing. */
        val MEDIA=setOf(Page.MARQUEE,Page.YOUTUBE)
        /** The swipe ring, in the order asked for. Security is opened from the pages panel only. */
        val RING=Page.values().filter {it!=Page.SECURITY && it!=Page.DOOR}
        private val ACTIVE=setOf("connecting","listening","thinking","speaking","processing")
        fun stateForSession(state:String,hasSession:Boolean)=if(!hasSession && state in ACTIVE)"idle" else state
    }
}
