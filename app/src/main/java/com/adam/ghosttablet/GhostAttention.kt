package com.adam.ghosttablet

import kotlin.math.exp
import kotlin.math.sin

/** Small attention movements on the existing avatar clock, independent of lip sync. */
internal class GhostAttention {
    data class Pose(val yaw:Float=0f,val pitch:Float=0f)
    private var targetX=0f
    private var targetY=0f
    private var until=0L
    private var previous= -1L
    private var yaw=0f
    private var pitch=0f
    private var listeningSince= -1L
    private var nodAt= -10000L

    fun focus(x:Float,y:Float,now:Long) {
        targetX=if(x.isFinite())x.coerceIn(-1f,1f) else 0f
        targetY=if(y.isFinite())y.coerceIn(-1f,1f) else 0f
        until=now+7000
    }
    fun acknowledge(now:Long) {if(now-nodAt>=4000)nodAt=now}
    fun sample(now:Long,state:String):Pose {
        val dt=if(previous<0)0f else ((now-previous).coerceIn(0,100)/1000f)
        previous=now
        val resting=state in setOf("sleeping","asleep","muted")
        if(state=="listening") {
            if(listeningSince<0)listeningSince=now
            if(now-listeningSince>=1800 && now-nodAt>=8500)acknowledge(now)
        }else listeningSince= -1
        val attentive=!resting && now<until
        val nodProgress=(now-nodAt)/1300f
        val nod=if(!resting && nodProgress in 0f..1f)(sin(nodProgress*Math.PI)*sin(nodProgress*Math.PI)*2.4).toFloat() else 0f
        val wantedYaw=if(attentive)targetX*5f else 0f
        val wantedPitch=(if(attentive)-targetY*2.5f else 0f)+nod
        val blend=1f-exp(-dt/0.32f)
        yaw+=(wantedYaw-yaw)*blend;pitch+=(wantedPitch-pitch)*blend
        return Pose(yaw,pitch)
    }
}
