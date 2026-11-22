package com.adam.ghosttablet

import kotlin.math.abs
import kotlin.math.max

/**
 * Navigation option F: drag in from the left or right edge and the next page peeks in with its name.
 * The edges work on every page — including Home Assistant, Cameras and Marquee, whose middles keep
 * their own drags — so there is always a way off a page.
 */
internal object HubEdge {
    /** -1 = left edge, 1 = right edge, 0 = not on an edge. */
    fun side(x:Float,width:Float,band:Float):Int = when {
        width<=band*4 -> 0
        x<=band -> -1
        x>=width-band -> 1
        else -> 0
    }
    /** Pulling from the right edge goes forward (HubNavigation.swipe(-1)); from the left goes back. */
    fun direction(side:Int)=if(side>0)-1 else if(side<0)1 else 0
}

/** Tracks one edge drag. Pure maths so it can be unit tested. */
internal class HubEdgeDrag(private val slop:Float,private val flingPerMs:Float) {
    var side=0;private set
    var dragging=false;private set
    var distance=0f;private set
    private var x0=0f;private var y0=0f
    private var lastInward=0f;private var lastT=0L;private var speed=0f

    fun down(x:Float,y:Float,side:Int,timeMs:Long) {
        this.side=side;x0=x;y0=y;dragging=false;distance=0f;lastInward=0f;lastT=timeMs;speed=0f
    }

    /** True while this drag owns the touch (the page underneath should get a cancel). */
    fun move(x:Float,y:Float,pointers:Int,timeMs:Long):Boolean {
        if(side==0)return false
        if(pointers!=1){if(!dragging)side=0;return dragging}
        val inward=(x-x0)*-side
        val cross=abs(y-y0)
        if(!dragging) {
            if(cross>slop && cross>abs(inward)){side=0;return false}
            if(inward<slop)return false
            dragging=true
        }
        val dt=(timeMs-lastT).coerceAtLeast(1L)
        speed=(inward-lastInward)/dt
        lastInward=inward;lastT=timeMs
        distance=max(0f,inward)
        return true
    }

    /** On lift: whether the page should change. Resets the drag either way. */
    fun end(width:Float):Boolean {
        val go=dragging && (distance>width*.22f || (distance>slop*2 && speed>flingPerMs))
        side=0;dragging=false;distance=0f
        return go
    }
}
