package com.adam.ghosttablet

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Setting up a face the way a phone does: look straight, then move your head in a slow circle while a ring fills in.
 * This decides what to say and when to take a picture, from what the face tracker sees. No Android in it, so it can be tested.
 */
internal class FaceScan {
    /**
     * One camera frame. [x] [y] = the middle of the face in the round preview, 0 to 1. [size] = face width against the
     * preview's. [right] and [up] = which way the face points on the (mirrored) screen, in degrees. [light] 0 to 1.
     */
    data class Look(val faces:Int,val x:Float=.5f,val y:Float=.5f,val size:Float=.5f,val right:Float=0f,val up:Float=0f,val eyes:Float?=null,val light:Float=.5f)
    /** [shot] = keep this frame, for this part of the ring ([STRAIGHT] for the first). */
    data class Step(val hint:String,val shot:Int?=null,val aim:Int?=null)

    private val lit=BooleanArray(PARTS)
    var straight=false;private set
    private var steadySince=0L
    private var turningSince=0L
    private var shotAt=0L
    private var gainAt=0L
    private var last:Look?=null
    private var lastAt=0L

    val ring get()=lit.copyOf()
    val taken get()=lit.count {it}+if(straight)1 else 0
    /** Somebody who can't look every way (a small child, a stiff neck) still gets there: most of the ring is enough after a while. */
    fun done(now:Long):Boolean {
        val n=lit.count {it}
        return straight && (n==PARTS || (turningSince>0 && ((n>=6 && now-turningSince>12_000) || (n>=4 && now-turningSince>20_000))))
    }
    /** That picture wasn't any good: take that part again. */
    fun undo(part:Int) {if(part==STRAIGHT){straight=false;turningSince=0} else if(part in lit.indices)lit[part]=false}
    fun restart() {lit.fill(false);straight=false;steadySince=0;turningSince=0;shotAt=0;last=null}

    fun see(l:Look,now:Long):Step {
        val before=last?.takeIf {now-lastAt in 1..600};val gap=now-lastAt
        last=l;lastAt=now
        val problem=when {
            l.faces==0->"Look at the tablet"
            l.faces>1->"Just one person at a time"
            l.light<.16f->"It's too dark. Turn a light on"
            l.size<.26f->"Come a little closer"
            l.size>.86f->"Move back a little"
            abs(l.x-.5f)>.24f || abs(l.y-.5f)>.26f->"Put your face in the circle"
            else->null
        }
        if(problem!=null){steadySince=0;return Step(problem)}
        // a moving face makes a blurred picture
        val speed=if(before==null || gap<=0)999f else hypot(l.right-before.right,l.up-before.up)*1000f/gap
        if(!straight) {
            val ahead=abs(l.right)<9f && abs(l.up)<12f && (l.eyes ?: 1f)>.35f
            if(!ahead || speed>40f){steadySince=0;return Step("Look straight at the tablet")}
            if(steadySince==0L)steadySince=now
            if(now-steadySince<HOLD)return Step("Hold still")
            straight=true;turningSince=now;gainAt=now;shotAt=now
            return Step(CIRCLE,STRAIGHT)
        }
        if(turningSince==0L){turningSince=now;gainAt=now}
        val turn=hypot(l.right/15f,l.up/if(l.up>0)9f else 8f)
        val part=part(l.right,l.up*1.5f)
        val missing=lit.indices.filter {!lit[it]}
        val nudge=if(now-gainAt>5_000 && missing.isNotEmpty())"Now look ${WAY[missing.minByOrNull {if(it%2==0)it else it+PARTS}!!]}" else CIRCLE
        if(turn<1f)return Step(nudge)
        if(lit[part])return Step(nudge,aim=part)
        if(speed>75f)return Step("A little slower",aim=part)
        if(now-shotAt<GAP)return Step(nudge,aim=part)
        lit[part]=true;shotAt=now;gainAt=now
        return Step(CIRCLE,part,part)
    }

    companion object {
        const val PARTS=8
        const val STRAIGHT=8
        const val CIRCLE="Move your head slowly in a circle"
        private const val HOLD=500L
        private const val GAP=220L
        /** From your right, going round through up. */
        private val WAY=listOf("to your right","up to your right","up","up to your left","to your left","down to your left","down","down to your right")
        fun part(right:Float,up:Float)=((atan2(up,right)/(PI/4)).roundToInt()+PARTS)%PARTS
    }
}
