package com.adam.ghosttablet

/** Testable idle rule; callers supply monotonic elapsed time. */
internal object GhostIdlePolicy {
    fun shouldStart(enabled: Boolean, elapsedMs: Long, delayMinutes: Int,
                    voiceActive: Boolean, night: Boolean, alertVisible: Boolean): Boolean =
        enabled && !voiceActive && !night && !alertVisible &&
            elapsedMs >= delayMinutes.coerceIn(1, 30) * 60_000L
}

