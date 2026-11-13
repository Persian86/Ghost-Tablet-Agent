package com.adam.ghosttablet
import org.junit.Assert.*
import org.junit.Test

class RoomPresenceFilterTest {
    @Test fun arrivalNeedsTwoSuccessfulFaceObservations() {
        val filter=RoomPresenceFilter()
        assertEquals(RoomPresenceFilter.State.UNKNOWN,filter.observe(true,0))
        assertEquals(RoomPresenceFilter.State.PRESENT,filter.observe(true,700))
    }
    @Test fun briefLookAwayDoesNotDeclareTheRoomEmpty() {
        val filter=RoomPresenceFilter();filter.observe(true,0);filter.observe(true,700)
        for(t in 1400L..28_700L step 700)assertEquals(RoomPresenceFilter.State.PRESENT,filter.observe(false,t))
        assertEquals(RoomPresenceFilter.State.PRESENT,filter.observe(true,29_400))
    }
    @Test fun sustainedSuccessfulEmptyFramesSwitchAndArrivalRecovers() {
        val filter=RoomPresenceFilter()
        for(t in 0L..30_000L step 1000)filter.observe(false,t)
        assertEquals(RoomPresenceFilter.State.ABSENT,filter.state)
        filter.observe(true,30_700);assertEquals(RoomPresenceFilter.State.PRESENT,filter.observe(true,31_400))
    }
    @Test fun cameraGapDoesNotCountAsThirtySecondsOfEmptyRoom() {
        val filter=RoomPresenceFilter();filter.observe(false,0)
        assertEquals(RoomPresenceFilter.State.UNKNOWN,filter.observe(false,40_000))
        filter.observe(true,40_700);filter.observe(true,41_400)
        assertEquals(RoomPresenceFilter.State.UNKNOWN,filter.observe(false,100_000))
    }
    @Test fun resetAndClockDiscontinuityReturnToUnknown() {
        val filter=RoomPresenceFilter();filter.observe(true,1000);filter.observe(true,1700)
        filter.reset();assertEquals(RoomPresenceFilter.State.UNKNOWN,filter.state)
        filter.observe(true,2000);filter.observe(true,2700)
        assertEquals(RoomPresenceFilter.State.UNKNOWN,filter.observe(false,10))
    }
}
