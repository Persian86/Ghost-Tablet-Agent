package com.adam.ghosttablet
import kotlin.math.exp
/** Visual expressions share the desktop critically damped timing; never reads audio. */
internal class GhostFaceMotion {
    data class Pose(val joy:Float=0f,val curious:Float=0f,val worried:Float=0f,val surprise:Float=0f,val rest:Float=0f)
    private class Spring { var x=0f;var v=0f
        fun step(target:Float,speed:Float,dt:Float):Float {
            val d=x-target.coerceIn(0f,1f);val j=v+speed*d;val e=exp(-speed*dt)
            x=target.coerceIn(0f,1f)+(d+j*dt)*e;v=(v-speed*j*dt)*e;return x
        }
    }
    private var joy=Spring();private var curious=Spring();private var worried=Spring();private var surprise=Spring()
    fun reset(){joy=Spring();curious=Spring();worried=Spring();surprise=Spring()}
    fun frame(dt:Float,j:Float,c:Float,w:Float,s:Float,rest:Float):Pose {
        val d=dt.coerceIn(0f,.1f)
        return Pose(joy.step(j,16f,d),curious.step(c,13f,d),worried.step(w,16f,d),surprise.step(s,18f,d),rest.coerceIn(0f,1f))
    }
}
