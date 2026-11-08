package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class GhostIdlePolicyTest {
    private fun allowed(elapsed:Long=120_000,enabled:Boolean=true,voice:Boolean=false,
                        night:Boolean=false,alert:Boolean=false,delay:Int=2)=
        GhostIdlePolicy.shouldStart(enabled,elapsed,delay,voice,night,alert)
    @Test fun startsAtConfiguredDelayNotBefore() {
        assertFalse(allowed(119_999)); assertTrue(allowed(120_000))
        assertFalse(allowed(120_000,delay=5)); assertTrue(allowed(300_000,delay=5))
    }
    @Test fun voiceNightAndAlertsAlwaysTakePriority() {
        assertFalse(allowed(999_999,voice=true))
        assertFalse(allowed(999_999,night=true))
        assertFalse(allowed(999_999,alert=true))
    }
    @Test fun disabledAndResetIdleDoNotStart() {
        assertFalse(allowed(999_999,enabled=false)); assertFalse(allowed(0)); assertFalse(allowed(-1))
    }
    @Test fun invalidDelayIsBounded() {
        assertFalse(allowed(59_999,delay=0)); assertTrue(allowed(60_000,delay=0))
        assertFalse(allowed(1_799_999,delay=999)); assertTrue(allowed(1_800_000,delay=999))
    }
}

