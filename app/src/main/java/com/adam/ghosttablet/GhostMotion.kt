package com.adam.ghosttablet

import kotlin.math.*

/** Monotonic animation state; audio is supplied separately, never synthesized. */
internal class GhostMotion {
    var trick = ""; private set
    private var started = 0f
    private var next = 3f
    private var greeted = false
    private var last = 0f
    private var sleeping = 0f
    private var thinking = 0f
    data class Pose(val x: Float, val y: Float, val pitch: Float, val yaw: Float,
                    val roll: Float, val blink: Float, val squash: Float, val wave: Float)
    fun frame(t: Float, state: String, seasonalId: String): Pose {
        val dt=(t-last).coerceIn(0f,.1f); last=t
        val rest=state in setOf("sleeping","muted","asleep")
        val busy=state in setOf("thinking","connecting","processing")
        sleeping += ((if(rest) 1f else 0f)-sleeping)*(1-exp(-dt*4))
        thinking += ((if(busy) 1f else 0f)-thinking)*(1-exp(-dt*4))
        if (trick.isEmpty() && t>=next && !rest && !busy && state !in setOf("speaking","listening") && seasonalId!="anzac") {
            trick=if(!greeted) "wave" else listOf("wave","twirl","flip","bounce").random()
            greeted=true; started=t; next=t+30+(Math.random()*25).toFloat()
        }
        val p=((t-started)/2.6f).coerceIn(0f,1f)
        if(p>=1) trick=""
        val eased=(1-cos(p*PI.toFloat()))/2
        val lift=if(trick=="bounce") sin(p*PI.toFloat()*3).pow(2)*.17f else if(trick.isNotEmpty()) sin(p*PI.toFloat())*.10f else 0f
        val blinkPhase=((t%5.4f)-5.08f)/.28f
        val blink=if(blinkPhase in 0f..1f) sin(blinkPhase*PI.toFloat()).pow(2) else 0f
        return Pose(sin(t*.72f)*.016f, sin(t*1.35f)*.032f+sin(t*.63f)*.013f+lift,
            sin(t*.95f)*1.2f+(if(trick=="flip") 360*eased else 0f),
            sin(t*.5f)*(if(state=="listening") 5 else 2)+(if(trick=="twirl") 360*eased else 0f),
            -7*sleeping+4*thinking+sin(t*.8f)*2.1f,
            1-.92f*max(sleeping,blink),
            if(trick=="bounce") sin(p*PI.toFloat()*6)*sin(p*PI.toFloat()) else 0f,
            if(trick=="wave") sin(p*PI.toFloat())*sin(p*PI.toFloat()*6) else 0f)
    }
}

