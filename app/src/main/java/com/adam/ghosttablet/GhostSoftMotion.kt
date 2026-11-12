package com.adam.ghosttablet
import kotlin.math.*
/** Independent critically damped head/drape/cloth controls. Never owns audio. */
internal class GhostSoftMotion {
    private class Spring { var x=0f;var v=0f
        fun step(target:Float,speed:Float,dt:Float):Float {
            val d=x-target;val j=v+speed*d;val e=exp(-speed*dt)
            x=target+(d+j*dt)*e;v=(v-speed*j*dt)*e;return x
        }
    }
    private val turn=Spring();private val tilt=Spring();private val pitch=Spring()
    private val left=Spring();private val right=Spring();private val lagX=Spring();private val lagZ=Spring()
    data class Pose(val turn:Float,val tilt:Float,val pitch:Float,val left:Float,val right:Float,val lagX:Float,val lagZ:Float)
    fun frame(t:Float,dt:Float,x:Float,y:Float,rest:Float,listen:Float,think:Float,wave:Float,nod:Float=0f):Pose {
        val d=dt.coerceIn(0f,.1f);val tx=x.coerceIn(-1f,1f);val ty=y.coerceIn(-1f,1f);val awake=1-rest*.8f
        return Pose(turn.step((sin(t*.47f)*2+think*7+tx*7)*awake,7f,d),
            tilt.step((sin(t*.81f+.5f)*1.8f-listen*3-tx*3.5f)*awake,6f,d),
            pitch.step(sin(t*.91f+1)*1.1f*awake+rest*5+ty*3+nod,9f,d),
            left.step(-sin(t*1.65f+.8f)*.038f*awake-listen*.025f+ty*.035f,8f,d),
            right.step(sin(t*1.65f+1.8f)*.038f*awake+wave*.62f+listen*.025f-ty*.035f,9f,d),
            lagX.step(-tx*.15f,4f,d),lagZ.step(ty*.105f,3.5f,d))
    }
}
