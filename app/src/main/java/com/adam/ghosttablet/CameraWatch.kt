package com.adam.ghosttablet

/**
 * Notices that a camera was started but sends no picture, or only a black one, so a screen that needs it can start it
 * again and, if that doesn't help, say what's wrong. No Android in it, so it can be tested.
 */
internal class CameraWatch(private val tries:Int=3,private val patience:Long=4_000L) {
    enum class Do {NOTHING,AGAIN,GIVE_UP}
    private var since=0L
    private var attempt=0
    private var darkSince=0L
    private var over=false
    /** What the camera itself last said was wrong (CameraX's number), 0 for nothing. */
    @Volatile var error=0

    fun begin(now:Long) {since=now;attempt=1;darkSince=0;over=false;error=0}
    fun rebound(now:Long) {since=now}
    /** One picture came. [brightest] of a few points across it, 0 to 1. */
    @Synchronized fun picture(now:Long,brightest:Float) {
        since=now
        if(brightest>BLACK){darkSince=0;attempt=1;over=false;error=0} else if(darkSince==0L)darkSince=now
    }
    @Synchronized fun check(now:Long):Do {
        if(over || attempt==0)return Do.NOTHING
        if(black(now)){over=true;return Do.GIVE_UP}
        if(now-since<patience)return Do.NOTHING
        if(attempt>=tries){over=true;return Do.GIVE_UP}
        attempt++;since=now
        return Do.AGAIN
    }
    private fun black(now:Long)=darkSince!=0L && now-darkSince>=patience
    @Synchronized fun words(now:Long)=when {
        black(now)->BLOCKED
        error==1 || error==2->"Another app is using the camera. Close it, then tap Try again."
        error==5->BLOCKED
        error==7->"Do Not Disturb is stopping the camera. Turn it off on the tablet, then tap Try again."
        else->"The camera isn't sending a picture. Restart the tablet, then try again."+if(error>0)" (camera error $error)" else ""
    }
    companion object {
        /** Even a dark room has some noise in it; a camera that's switched off sends pure black. */
        private const val BLACK=.035f
        const val BLOCKED="The camera is blocked. Swipe down from the top of the tablet and turn Camera access on, and check nothing covers the lens."
    }
}
