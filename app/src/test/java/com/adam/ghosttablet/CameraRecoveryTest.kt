package com.adam.ghosttablet
import org.junit.Assert.*
import org.junit.Test

class CameraRecoveryTest {
    @Test fun automaticRetriesAreBoundedAndBackOff() {
        val r=CameraRecovery();r.begin(1000)
        assertEquals(2000L,r.next(1000));assertEquals(5000L,r.next(4000));assertEquals(15000L,r.next(10000))
        assertNull(r.next(30000))
    }
    @Test fun retriesDoNotRenewTheOriginalViewingDeadline() {
        val r=CameraRecovery();r.begin(1000)
        assertEquals(2000L,r.next(500000))
        assertEquals(1000L,r.remaining(600000));assertNull(r.next(600000))
        assertEquals(0L,r.remaining(601000));assertNull(r.next(700000))
    }
    @Test fun anExplicitNewViewingSessionCanTryAgain() {
        val r=CameraRecovery();r.begin(0);repeat(3){r.next(0)};assertNull(r.next(0))
        r.begin(700000);assertEquals(2000L,r.next(700000));assertEquals(600000L,r.remaining(700000))
    }
    @Test fun declinedOrExpiredLinksAreNotAutomaticallyRetried() {
        for(code in listOf(400,401,403,404,410,429))assertFalse(CameraRecovery.retryHttp(code))
        assertTrue(CameraRecovery.retryHttp(503))
    }
}
