package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class WeatherMotionTest {
    @Test fun cloudyArtworkMovesVisiblyWithoutAnyRain() {
        assertTrue(abs(WeatherMotion.frontX(1f,350f)-WeatherMotion.frontX(0f,350f))>5f)
        assertTrue(abs(WeatherMotion.frontY(1f,240f)-WeatherMotion.frontY(0f,240f))>2f)
        assertTrue(WeatherMotion.sunAngle(1f)>0f)
    }
    @Test fun motionStaysBoundedForPortraitAndLandscape() {
        for(width in listOf(240f,350f,600f))for(t in 0..600) {
            assertTrue(abs(WeatherMotion.frontX(t.toFloat(),width))<=width*.046f)
            assertTrue(abs(WeatherMotion.backX(t.toFloat(),width))<=width*.071f)
            assertTrue(WeatherMotion.frontY(t.toFloat(),width).isFinite())
        }
    }
}
