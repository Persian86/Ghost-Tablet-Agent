package com.adam.ghosttablet

/** Successful local face observations only. Missing/failed frames never mean an empty room. */
internal class RoomPresenceFilter {
    enum class State(val present:Boolean?) { UNKNOWN(null), PRESENT(true), ABSENT(false) }
    @Volatile var state=State.UNKNOWN;private set
    private var lastSample= -1L
    private var emptySince= -1L
    private var faces=0
    @Synchronized fun reset(){state=State.UNKNOWN;lastSample= -1;emptySince= -1;faces=0}
    @Synchronized fun observe(face:Boolean,now:Long):State {
        if(lastSample>=0 && (now<lastSample || now-lastSample>STALE_MS))reset()
        lastSample=now
        if(face) {
            emptySince= -1;faces=minOf(2,faces+1)
            if(faces>=2)state=State.PRESENT
        } else {
            faces=0
            if(emptySince<0)emptySince=now
            if(now-emptySince>=ABSENT_MS)state=State.ABSENT
        }
        return state
    }
    companion object {const val ABSENT_MS=30_000L;const val STALE_MS=5_000L}
}
