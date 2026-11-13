package com.adam.ghosttablet
import kotlin.math.*
/** Local intent/attention only: no transcripts, identity or new sensors. */
internal class GhostMind {
    data class Pose(val gaze:Float=0f,val head:Float=0f,val nod:Float=0f,val energy:Float=1f,val micro:Float=0f,val rest:Float=0f,val listen:Float=0f,val think:Float=0f)
    private var phase="";private var nextLook=0f;private var look=0f
    private var lookAt=0f;private var micro=0f;private var microAt= -100f;private var nextMicro=9f;private var microSide=1f
    private class Blend {var x=0f;var v=0f
        fun step(target:Float,speed:Float,dt:Float):Float {
            val delta=x-target;val impulse=v+speed*delta;val decay=exp(-speed*dt)
            x=target+(delta+impulse*dt)*decay;v=(v-speed*impulse*dt)*decay
            return x.coerceIn(0f,1f)
        }
    }
    private val restBlend=Blend();private val listenBlend=Blend();private val thinkBlend=Blend()
    private var gaze=0f;private var head=0f;private var energy=1f
    private var heard=false;private var silenceAt=0f;private var nodAt= -100f
    private val history=ArrayDeque<String>()
    fun record(name:String){history.addLast(name);if(history.size>3)history.removeFirst()}
    fun choose(names:List<String>,mode:String,random:Float):String? {
        if(mode=="quiet")return null
        val choices=names.filter{it !in history && (mode!="calm" || it in SMALL)}
        return if(choices.isEmpty())null else choices[(random.coerceIn(0f,.999999f)*choices.size).toInt()]
    }
    fun frame(t:Float,dt:Float,value:String,mode:String,random:Float,level:Float=0f,allowMicro:Boolean=true):Pose {
        val d=dt.coerceIn(0f,.1f);val attentive=value in ATTENTIVE
        val resting=value in setOf("sleeping","muted","asleep");val idle=value in setOf("idle","ready")
        val rng=random.coerceIn(0f,.999999f)
        if(value!=phase){
            phase=value;nextLook=t+.8f;heard=false;nodAt= -100f
            look=0f;lookAt=t;microAt= -100f;nextMicro=t+5+rng*8
        }
        if(!resting && t>=nextLook){
            look=if(attentive)0f else (rng-.5f)*3*(if(mode=="quiet").2f else if(mode=="calm").65f else 1f)
            lookAt=t;nextLook=t+2.5f+rng*4
        }
        val target=when(mode){"quiet"->.15f;"calm"->.45f;else->1f}
        energy+=(target-energy)*(1-exp(-d*1.5f))
        gaze+=((if(attentive || resting)0f else look)-gaze)*(1-exp(-d*18))
        if(attentive || resting || t-lookAt>=.12f)head+=(gaze*.8f-head)*(1-exp(-d*5))
        if(allowMicro && idle && mode!="quiet" && t>=nextMicro){
            microAt=t;microSide=if(rng<.5f)-1f else 1f;nextMicro=t+9+rng*8
        }
        val m=(t-microAt)/2.4f
        val microTarget=if(allowMicro && idle && mode!="quiet" && m>=0 && m<1)sin(m*PI.toFloat()).pow(2)*microSide*(if(mode=="calm").45f else 1f) else 0f
        micro+=(microTarget-micro)*(1-exp(-d*7))
        if(value=="listening"){
            if(level>.08f){heard=true;silenceAt=t}
            if(heard && t-silenceAt>.32f && t-nodAt>2){nodAt=t;heard=false}
        }
        val n=(t-nodAt)/.8f
        val nod=if(value=="listening" && n>0 && n<1)sin(n*PI.toFloat()*2)*sin(n*PI.toFloat())*2 else 0f
        return Pose(gaze,head,nod,energy,micro,restBlend.step(if(resting)1f else 0f,5f,d),
            listenBlend.step(if(value=="listening")1f else 0f,8f,d),
            thinkBlend.step(if(value in setOf("thinking","processing","connecting"))1f else 0f,6f,d))
    }
    companion object {
        private val SMALL=setOf("wave","peek","think","wiggle","stretch","shy")
        private val ATTENTIVE=setOf("listening","thinking","processing","speaking","connecting","travelling","performing")
    }
}
