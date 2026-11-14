package com.adam.ghosttablet

import kotlin.math.sin

/** Visible motion even when the report is cloudy and has no falling rain. */
internal object WeatherMotion {
    fun frontX(seconds:Float,width:Float)=sin(seconds*.55f)*width*.045f
    fun frontY(seconds:Float,height:Float)=sin(seconds*.8f)*height*.015f
    fun backX(seconds:Float,width:Float)=sin(seconds*.28f+1.4f)*width*.07f
    fun sunAngle(seconds:Float)=seconds*8f%360f
}
