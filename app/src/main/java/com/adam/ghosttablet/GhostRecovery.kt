package com.adam.ghosttablet
/** At most three retries. A briefly visible frame does not reset a failure loop. */
internal class GhostRecovery {
    private var failures=0;private var next=Long.MAX_VALUE;private var visibleAt:Long?=null
    fun hidden(){visibleAt=null}
    fun visible(now:Long){if(visibleAt==null)visibleAt=now}
    fun failed(now:Long):Long? {
        if(visibleAt?.let{now-it>=60000}==true)failures=0
        visibleAt=null;failures++
        val delay=when(failures){1->2000L;2->5000L;3->15000L;else->null}
        next=if(delay==null)Long.MAX_VALUE else now+delay;return delay
    }
    fun allowed(now:Long)=now>=next
}
