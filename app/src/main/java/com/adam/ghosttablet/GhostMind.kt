package com.adam.ghosttablet
import kotlin.math.*
/** Local intent/attention only: no transcripts, identity or new sensors. */
internal class GhostMind {
    data class Pose(val gaze:Float=0f,val head:Float=0f,val nod:Float=0f,val energy:Float=1f)
    private var phase="";private var nextLook=0f;private var look=0f
    private var gaze=0f;private var head=0f;private var energy=1f
    private var heard=false;private var silenceAt=0f;private var nodAt= -100f
    private val history=ArrayDeque<String>()
    fun record(name:String){history.addLast(name);if(history.size>3)history.removeFirst()}
    fun choose(names:List<String>,mode:String,random:Float):String? {
        if(mode=="quiet")return null
        val choices=names.filter{it !in history && (mode!="calm" || it in SMALL)}
        return if(choices.isEmpty())null else choices[(random.coerceIn(0f,.999999f)*choices.size).toInt()]
    }
    fun frame(t:Float,dt:Float,value:String,mode:String,random:Float,level:Float=0f):Pose {
        val d=dt.coerceIn(0f,.1f);val attentive=value in ATTENTIVE
        if(value!=phase){phase=value;nextLook=t+.8f;heard=false;nodAt= -100f}
        if(t>=nextLook){look=if(attentive)0f else (random-.5f)*3;nextLook=t+2.5f+random*4}
        val target=when(mode){"quiet"->.15f;"calm"->.45f;else->1f}
        energy+=(target-energy)*(1-exp(-d*1.5f))
        gaze+=((if(attentive)0f else look)-gaze)*(1-exp(-d*18))
        head+=(gaze*.8f-head)*(1-exp(-d*5))
        if(value=="listening"){
            if(level>.08f){heard=true;silenceAt=t}
            if(heard && t-silenceAt>.32f && t-nodAt>2){nodAt=t;heard=false}
        }
        val n=(t-nodAt)/.8f
        val nod=if(value=="listening" && n>0 && n<1)sin(n*PI.toFloat()*2)*sin(n*PI.toFloat())*2 else 0f
        return Pose(gaze,head,nod,energy)
    }
    companion object {
        private val SMALL=setOf("wave","peek","think","wiggle")
        private val ATTENTIVE=setOf("listening","thinking","processing","speaking","connecting","travelling")
    }
}
