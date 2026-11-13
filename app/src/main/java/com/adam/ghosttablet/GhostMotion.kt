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
    private val mind=GhostMind()
    private val soft=GhostSoftMotion()
    private val face=GhostFaceMotion()
    private var blinkAt= -10f
    private var nextBlink=2.4f
    private var blinkCount=0
    fun resetTransient() { trick="";cancelledAt= -1f;next=max(next,last+3f);face.reset() }
    fun startTrick(name:String,t:Float,state:String="idle",seasonalId:String=""):Boolean {
        if(trick.isNotEmpty() || state !in setOf("idle", "ready") || seasonalId=="anzac" ||
            !GhostGestures.supports(name))return false
        trick=name;greeted=true;started=t;cancelledAt= -1f
        mind.record(name)
        next=t+30+(Math.random()*25).toFloat()
        return true
    }
    data class Pose(val x:Float,val y:Float,val pitch:Float,val yaw:Float,
                    val roll:Float,val blink:Float,val squash:Float,val wave:Float,
                    val gazeX:Float=0f,val gazeY:Float=0f,
                    val eyeWidth:Float=1f,val smile:Float=.07f,val cheek:Float=1f,
                    val soft:GhostSoftMotion.Pose=GhostSoftMotion.Pose(0f,0f,0f,0f,0f,0f,0f),
                    val presence:Float=1f,val expression:Int=0,
                    val face:GhostFaceMotion.Pose=GhostFaceMotion.Pose(),
                    val fit:Float=1f,val stretch:Float=0f,val notice:Float=0f,val attentionGaze:Float=0f,val attentionHead:Float=0f,val listening:Float=0f,val cover:Float=0f,val clap:Float=0f,val point:Float=0f)
    fun frame(t:Float,state:String,seasonalId:String,travelX:Float=0f,travelY:Float=0f,temperament:String="playful",level:Float=0f):Pose {
        val dt=(t-last).coerceIn(0f,.1f);last=t
        val attention=mind.frame(t,dt,if(state in setOf("idle","ready") && (abs(travelX)+abs(travelY)>.1f || trick=="swoop"))"travelling" else if(trick.isNotEmpty() && state in setOf("idle","ready"))"performing" else state,temperament,Math.random().toFloat(),level,seasonalId!="anzac")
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
        val envelope=sin(r*PI.toFloat()).coerceAtLeast(0f).pow(2)
        val warmth=if(reaction=="nod")envelope else 0f
        val nod=if(reaction=="nod")sin(r*PI.toFloat()*2)*envelope*5 else 0f
        val tilt=if(reaction=="curious")-6*envelope else 0f
        sleeping=attention.rest;thinking=attention.think;listening=attention.listen
        if(trick.isNotEmpty() && attentive && cancelledAt<0f){cancelledAt=t;next=t+30f}
        if(trick.isEmpty() && t>=next && !attentive && temperament!="quiet") {
            val names=GhostGestures.labels.keys.filter {it!="teleport" || abs(travelX)+abs(travelY)>.1f}
            val chosen=if(!greeted)"wave" else mind.choose(names,temperament,Math.random().toFloat())
            if(chosen!=null && startTrick(chosen,t,state,seasonalId) && temperament=="calm")next+=35f
        }
        val p=((t-started)/GhostGestures.duration(trick)).coerceIn(0f,1f)
        val fade=if(cancelledAt>=0f)(1-(t-cancelledAt)/.4f).coerceIn(0f,1f) else 1f
        // Smoothstep avoids a velocity snap at either end of an interrupted gesture.
        val weight=fade*fade*(3-2*fade)
        if(p>=1 || weight<=0f){trick="";cancelledAt= -1f}
        val eased=(1-cos(p*PI.toFloat()))/2
        val arc=sin(p*PI.toFloat()).coerceAtLeast(0f)*weight
        val lift=if(trick=="bounce")sin(p*PI.toFloat()*3).pow(2)*.17f*weight else if(trick.isNotEmpty() && trick!="swoop")arc*.10f else 0f
        val peek=if(trick=="peek")arc else 0f
        val wiggle=if(trick=="wiggle")sin(p*PI.toFloat()*6)*arc else 0f
        if(!rest && t>=nextBlink) {
            blinkAt=t;blinkCount++
            nextBlink=t+if(blinkCount%5==0).32f else 3.8f+(Math.random()*3.4).toFloat()
        }
        val blinkPhase=(t-blinkAt)/.22f
        val blink=GhostSoftMotion.blinkClosure(blinkPhase)
        fun smooth(a:Float,b:Float,x:Float):Float { val u=((x-a)/(b-a)).coerceIn(0f,1f);return u*u*(3-2*u) }
        val fall=if(trick=="fall")smooth(.08f,.30f,p)*(1-smooth(.58f,.96f,p))*weight else 0f
        val giggle=if(trick=="giggle")sin(p*PI.toFloat()*12)*arc else 0f
        val presence=if(trick in setOf("vanish","teleport"))1-smooth(0f,.36f,p)*(1-smooth(.62f,1f,p))*weight else 1f
        fun window(a:Float,b:Float,c:Float,d:Float)=smooth(a,b,p)*(1-smooth(c,d,p))*weight
        val acting=if(trick=="swoop")GhostActing.sample(p) else GhostActing.Pose()
        val actingWeight=if(trick=="swoop")weight else 0f
        val notice=if(trick=="swoop")window(.02f,.10f,.20f,.28f) else 0f
        val startle=if(trick=="swoop")window(.20f,.28f,.39f,.56f) else 0f
        val relief=if(trick=="swoop")window(.76f,.85f,.94f,1f) else 0f
        val fit=1-(if(trick=="swoop")window(0f,.12f,.90f,1f) else 0f)*.16f
        val gesture=GhostGestures.pose(trick,p,weight)
        val expression=when { busy || trick=="think" -> 1; startle>.15f -> 5; relief>.1f -> 3; notice>.1f -> 2; trick=="fall" -> 5; trick in setOf("cheer","giggle","proud") -> 3;trick=="kiss" -> 4;else -> 0 }
        val wave=(if(trick=="wave")sin(p*PI.toFloat()*6)*arc else wiggle*.6f)
        val base=soft.frame(t,dt,travelX+acting.vx*actingWeight,travelY+acting.vy*actingWeight,sleeping,listening,thinking,wave,attention.nod,attention.micro)
        val secondary=base.copy(turn=base.turn+gesture.shy*8,pitch=base.pitch+gesture.shy*8-gesture.stretch*4,
            left=base.left-gesture.stretch*.38f+gesture.shy*.12f-gesture.proud*.12f-gesture.cover-gesture.clap*.8f,
            right=base.right+gesture.stretch*.38f-gesture.shy*.12f+gesture.proud*.12f+gesture.cover+gesture.clap*.8f+gesture.point*.85f)
        val facePose=face.frame(dt,
            (if(trick=="cheer")arc else 0f)+abs(giggle)+warmth*.5f+relief+abs(attention.micro)*.1f+gesture.proud*.65f,
            listening*.7f+thinking*.8f+(if(trick=="think")arc else 0f)+notice+gesture.shy*.25f,
            max(fall,startle),max(fall*.85f,startle),sleeping,expression)
        val calm=1-sleeping*.45f
        return Pose(
            sin(t*.72f)*.016f*calm*attention.energy+peek*.045f+acting.x*actingWeight,
            (sin(t*1.35f)*.032f*attention.energy+sin(t*.63f)*.013f)*calm+lift-fall*.1f+giggle*.02f+acting.y*actingWeight+gesture.stretch*.03f+gesture.proud*.05f,
            sin(t*.95f)*1.2f+nod+(if(trick=="flip")360*eased*weight else 0f),
            sin(t*.5f)*(2+listening*3)+(if(trick=="twirl")360*eased*weight else 0f)+peek*9+acting.yaw*actingWeight,
            -7*sleeping+4*thinking+sin(t*.8f)*2.1f+tilt-peek*9+wiggle*7+fall*82+giggle*2+acting.roll*actingWeight,
            1-.92f*max(max(sleeping,blink),gesture.cover),
            if(trick=="bounce")sin(p*PI.toFloat()*6)*arc else 0f,
            wave,
            sin(t*.32f)*.0035f+listening*sin(t*.7f)*.002f+peek*.006f+travelX*.018f,
            thinking*.016f,
            1+listening*.06f-thinking*.06f,
            .07f-listening*.04f+warmth*.025f,
            1+warmth*.16f,secondary,presence,expression,facePose,fit,acting.stretch*actingWeight,notice,attention.gaze,attention.head,listening,gesture.cover,gesture.clap,gesture.point)
    }
}

