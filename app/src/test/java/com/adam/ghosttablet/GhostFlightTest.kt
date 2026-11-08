package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class GhostFlightTest {
    @Test fun staysOnScreenAndDoesNotOverscale() {
        for(i in 0..36000) {
            val p=GhostFlight.frame(i/30f)
            assertTrue(p.x in 0f..1f && p.y in 0f..1f)
            assertTrue(p.scale in .839f..1.001f)
            assertTrue(abs(p.bank)<=18f && abs(p.pitch)<=9f && abs(p.yaw)<=14f)
        }
    }
    @Test fun coversTheScreenAndFliesInBothDirections() {
        val poses=(0..1800).map { GhostFlight.frame(it/30f) }
        assertTrue(poses.maxOf { it.x }-poses.minOf { it.x }>.75f)
        assertTrue(poses.maxOf { it.y }-poses.minOf { it.y }>.70f)
        assertTrue(poses.any { it.bank>8 } && poses.any { it.bank< -8 })
    }
    @Test fun hasNoSuddenDirectionOrPoseJumps() {
        var old=GhostFlight.frame(0f)
        for(i in 1..18000) {
            val p=GhostFlight.frame(i/30f)
            assertTrue(abs(p.x-old.x)<.008f && abs(p.y-old.y)<.008f)
            assertTrue(abs(p.bank-old.bank)<1f && abs(p.pitch-old.pitch)<1f)
            old=p
        }
    }
}

