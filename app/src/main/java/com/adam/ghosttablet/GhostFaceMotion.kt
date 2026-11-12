package com.adam.ghosttablet
import kotlin.math.exp
/** Visual expressions share the desktop critically damped timing; never reads audio. */
internal class GhostFaceMotion {
    data class Pose(val joy:Float=0f,val curious:Float=0f,val worried:Float=0f,val surprise:Float=0f,val rest:Float=0f,val mouth:FloatArray=floatArrayOf(.57f,.055f,.17f,-.08f,0f,0f))
    private class Spring { var x=0f;var v=0f
        fun step(target:Float,speed:Float,dt:Float):Float {
            val d=x-target.coerceIn(0f,1f);val j=v+speed*d;val e=exp(-speed*dt)
            x=target.coerceIn(0f,1f)+(d+j*dt)*e;v=(v-speed*j*dt)*e;return x
        }
    }
    private var joy=Spring();private var curious=Spring();private var worried=Spring();private var surprise=Spring()
    private var mouth=floatArrayOf(.57f,.055f,.17f,-.08f,0f,0f)
    fun reset(){mouth=floatArrayOf(.57f,.055f,.17f,-.08f,0f,0f);joy=Spring();curious=Spring();worried=Spring();surprise=Spring()}
    fun frame(dt:Float,j:Float,c:Float,w:Float,s:Float,rest:Float,expression:Int=0):Pose {
        val d=dt.coerceIn(0f,.1f)
        val target=FORMS[expression.coerceIn(0,5)]
        val blend=1-exp(-d*18)
        for(i in mouth.indices)mouth[i]+=(target[i]-mouth[i])*blend
        return Pose(joy.step(j,16f,d),curious.step(c,13f,d),worried.step(w,16f,d),surprise.step(s,18f,d),rest.coerceIn(0f,1f),mouth.copyOf())
    }
    companion object {
        private val FORMS=arrayOf(floatArrayOf(.57f,.055f,.17f,-.08f,0f,0f),floatArrayOf(.23f,.36f,0f,0f,0f,0f),
            floatArrayOf(.57f,.055f,-.17f,.08f,0f,0f),floatArrayOf(.65f,.21f,.12f,-.06f,1f,0f),
            floatArrayOf(.13f,.19f,0f,0f,0f,1f),floatArrayOf(.42f,.68f,0f,0f,0f,0f))
    }
}
