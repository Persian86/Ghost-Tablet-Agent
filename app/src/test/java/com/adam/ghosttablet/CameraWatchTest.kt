package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class CameraWatchTest {
    private val nothing=CameraWatch.Do.NOTHING
    @Test fun a_camera_that_sends_nothing_is_started_again_then_given_up() {
        val w=CameraWatch();w.begin(1_000)
        assertEquals(nothing,w.check(4_000));assertEquals(CameraWatch.Do.AGAIN,w.check(5_000));assertEquals(nothing,w.check(6_000))
        assertEquals(CameraWatch.Do.AGAIN,w.check(9_000));assertEquals(CameraWatch.Do.GIVE_UP,w.check(13_000));assertEquals(nothing,w.check(99_000))
        assertTrue(w.words(13_000).contains("Restart"));w.error=2;assertTrue(w.words(13_000).contains("Another app"))
        w.begin(100_000);assertEquals(nothing,w.check(101_000));assertEquals(CameraWatch.Do.AGAIN,w.check(104_000))
    }
    @Test fun a_working_camera_is_left_alone_even_in_the_dark() {
        val w=CameraWatch();w.begin(1_000)
        for(t in 1_500L..60_000L step 500){w.picture(t,.06f);assertEquals(nothing,w.check(t))}
        assertEquals(CameraWatch.Do.AGAIN,w.check(64_000))      // it stopped later on
    }
    @Test fun pure_black_pictures_mean_it_is_blocked_and_it_recovers() {
        val w=CameraWatch();w.begin(1_000)
        for(t in 1_500L..5_000L step 500){w.picture(t,0f);assertEquals(nothing,w.check(t))}
        w.picture(5_500,0f);assertEquals(CameraWatch.Do.GIVE_UP,w.check(5_500));assertEquals(CameraWatch.BLOCKED,w.words(5_500))
        w.picture(6_000,.4f);assertEquals(nothing,w.check(6_000));assertEquals(CameraWatch.Do.AGAIN,w.check(10_000))
    }
}
