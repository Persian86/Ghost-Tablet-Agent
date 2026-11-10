package com.adam.ghosttablet

import kotlin.math.*

/** Visual reactions use monotonic time. Mouth motion remains owned by audio playback. */
internal class GhostMotion {
    var trick=""; private set
    private var started=0f
    private var next=3f
    private var greeted=false
    private var last=0f
    private var sleeping=0f
    private var thinking=0f
    private var listening=0f
    private var previousState=""
    private var reaction=""
    private var reactionStarted= -100f
    private var cancelledAt= -1f
    fun startTrick(name:String,t:Float,state:String="idle",seasonalId:String=""):Boolean {
        if(trick.isNotEmpty() || state !in setOf("idle", "ready") || seasonalId=="anzac" ||
            name !in setOf("wave","twirl","flip","bounce","peek","wiggle"))return false
        trick=name;greeted=true;started=t;cancelledAt= -1f
        next=t+30+(Math.random()*25).toFloat()
        return true
    }
    data class Pose(val x:Float,val y:Float,val pitch:Float,val yaw:Float,
                    val roll:Float,val blink:Float,val squash:Float,val wave:Float,
                    val gazeX:Float=0f,val gazeY:Float=0f,
                    val eyeWidth:Float=1f,val smile:Float=.07f,val cheek:Float=1f)
    fun frame(t:Float,state:String,seasonalId:String):Pose {
        val dt=(t-last).coerceIn(0f,.1f);last=t
        val rest=state in setOf("sleeping","muted","asleep")
        val busy=state in setOf("thinking","connecting","processing")
        val attentive=rest || busy || state in setOf("speaking","listening") || seasonalId=="anzac"
        if(state!=previousState) {
            reaction=when {
                previousState=="speaking" && state in setOf("listening","idle") -> "nod"
                state=="listening" -> "curious"
                else -> ""
            }
            reactionStarted=t;previousState=state
        }
        val r=((t-reactionStarted)/1.5f).coerceIn(0f,1f)
        val envelope=sin(r*PI.toFloat()).coerceAtLeast(0f)
        val warmth=if(reaction=="nod")envelope else 0f
        val nod=if(reaction=="nod")sin(r*PI.toFloat()*2)*envelope*5 else 0f
        val tilt=if(reaction=="curious")-6*envelope else 0f
        val blend=1-exp(-dt*4)
        sleeping+=((if(rest)1f else 0f)-sleeping)*blend
        thinking+=((if(busy)1f else 0f)-thinking)*blend
        listening+=((if(state=="listening")1f else 0f)-listening)*blend
        if(trick.isNotEmpty() && attentive && cancelledAt<0f){cancelledAt=t;next=t+30f}
        if(trick.isEmpty() && t>=next && !attentive) {
            startTrick(if(!greeted)"wave" else listOf("wave","twirl","flip","bounce","peek","wiggle").random(),t,state,seasonalId)
        }
        val p=((t-started)/2.6f).coerceIn(0f,1f)
        val fade=if(cancelledAt>=0f)(1-(t-cancelledAt)/.4f).coerceIn(0f,1f) else 1f
        // Smoothstep avoids a velocity snap at either end of an interrupted gesture.
        val weight=fade*fade*(3-2*fade)
        if(p>=1 || weight<=0f){trick="";cancelledAt= -1f}
        val eased=(1-cos(p*PI.toFloat()))/2
        val arc=sin(p*PI.toFloat()).coerceAtLeast(0f)*weight
        val lift=if(trick=="bounce")sin(p*PI.toFloat()*3).pow(2)*.17f*weight else if(trick.isNotEmpty())arc*.10f else 0f
        val peek=if(trick=="peek")arc else 0f
        val wiggle=if(trick=="wiggle")sin(p*PI.toFloat()*6)*arc else 0f
        val blinkPhase=((t%5.4f)-5.08f)/.28f
        val blink=if(blinkPhase in 0f..1f)sin(blinkPhase*PI.toFloat()).pow(2) else 0f
        val calm=1-sleeping*.45f
        return Pose(
            sin(t*.72f)*.016f*calm+peek*.045f,
            (sin(t*1.35f)*.032f+sin(t*.63f)*.013f)*calm+lift,
            sin(t*.95f)*1.2f+nod+(if(trick=="flip")360*eased*weight else 0f),
            sin(t*.5f)*(2+listening*3)+(if(trick=="twirl")360*eased*weight else 0f)+peek*9,
            -7*sleeping+4*thinking+sin(t*.8f)*2.1f+tilt-peek*9+wiggle*7,
            1-.92f*max(sleeping,blink),
            if(trick=="bounce")sin(p*PI.toFloat()*6)*arc else 0f,
            (if(trick=="wave")sin(p*PI.toFloat()*6)*arc else wiggle*.6f),
            sin(t*.32f)*.004f+listening*sin(t*.7f)*.005f+peek*.006f,
            thinking*.016f,
            1+listening*.06f-thinking*.06f,
            .07f-listening*.04f+warmth*.025f,
            1+warmth*.16f)
    }
}
