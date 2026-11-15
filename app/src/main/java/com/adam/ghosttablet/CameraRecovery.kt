package com.adam.ghosttablet

/** Retries only within the user's original visible viewing session. */
internal class CameraRecovery {
    private var deadline=0L
    private var attempts=0
    fun begin(now:Long){deadline=now+SESSION_MS;attempts=0}
    fun remaining(now:Long)=(deadline-now).coerceIn(0,SESSION_MS)
    fun next(now:Long):Long? {
        val delay=listOf(2_000L,5_000L,15_000L).getOrNull(attempts) ?: return null
        if(remaining(now)<=delay)return null
        attempts++;return delay
    }
    companion object {
        const val SESSION_MS=10*60_000L
        fun retryHttp(status:Int)=status in 500..599
    }
}
