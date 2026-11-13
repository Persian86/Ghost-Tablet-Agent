package com.adam.ghosttablet

/** One owner for the opening/setup deadlines. No microphone, credentials or tool replay. */
internal class VoiceSetupAttempt {
    enum class Phase { OPENING, SETUP, READY, TIMED_OUT, STOPPED }
    private var generation=0
    private var phase=Phase.STOPPED
    private var deadline=0L
    private var retried=false
    @Synchronized fun begin(now:Long):Int {
        generation++;phase=Phase.OPENING;deadline=now+OPEN_MS
        return generation
    }
    @Synchronized fun current(id:Int)=id==generation && phase in setOf(Phase.OPENING,Phase.SETUP,Phase.READY)
    @Synchronized fun opened(id:Int,now:Long):Boolean {
        if(id!=generation || phase!=Phase.OPENING)return false
        phase=Phase.SETUP;deadline=now+SETUP_MS;return true
    }
    @Synchronized fun ready(id:Int):Boolean {
        if(id!=generation || phase!=Phase.SETUP)return false
        phase=Phase.READY;return true
    }
    @Synchronized fun remaining(id:Int,now:Long):Long? =
        if(id==generation && phase in setOf(Phase.OPENING,Phase.SETUP))(deadline-now).coerceAtLeast(0L) else null
    @Synchronized fun expire(id:Int,now:Long):Phase? {
        if(remaining(id,now)!=0L)return null
        val failed=phase;phase=Phase.TIMED_OUT;return failed
    }
    @Synchronized fun retry():Boolean {
        if(phase!=Phase.TIMED_OUT || retried)return false
        retried=true;return true
    }
    @Synchronized fun stop(){generation++;phase=Phase.STOPPED}
    companion object { const val OPEN_MS=15_000L;const val SETUP_MS=20_000L }
}
