package com.adam.ghosttablet

import kotlin.math.*

/** Continuous wide swoops, with analytic velocity for smooth banking. */
internal object GhostFlight {
    data class Pose(val x:Float,val y:Float,val bank:Float,val pitch:Float,val yaw:Float,val scale:Float)
    fun frame(seconds:Float):Pose {
        val t=seconds.coerceAtLeast(0f)
        val phase=t*.26f+.22f*sin(t*.11f)
        val phaseSpeed=.26f+.0242f*cos(t*.11f)
        val x=.5f+.36f*sin(phase)+.08f*sin(t*.73f+.8f)
        val y=.5f+.32f*sin(phase*1.7f+.6f)+.09f*sin(t*.57f)
        val vx=.36f*cos(phase)*phaseSpeed+.0584f*cos(t*.73f+.8f)
        val vy=.544f*cos(phase*1.7f+.6f)*phaseSpeed+.0513f*cos(t*.57f)
        return Pose(x.coerceIn(0f,1f),y.coerceIn(0f,1f),
            (-vx*110).coerceIn(-18f,18f),(vy*45).coerceIn(-9f,9f),
            (vx*85).coerceIn(-14f,14f),.92f+.08f*sin(t*.19f+.5f))
    }
}

