package com.adam.ghosttablet
import kotlin.math.*
/** Shared gesture catalogue and soft cloth-arm poses; speech remains audio-owned. */
internal object GhostGestures {
    val labels=linkedMapOf("swoop" to "Ghost swoop & surprise","wave" to "Wave","peek" to "Peek",
        "wiggle" to "Wiggle","twirl" to "Twirl","flip" to "Flip","bounce" to "Bounce",
        "peekaboo" to "Peek-a-boo","clap" to "Clap","giggle" to "Giggle","think" to "Think",
        "cheer" to "Cheer","kiss" to "Blow a kiss","fall" to "Fall over & get up","point" to "Point",
        "teleport" to "Vanish & reappear","stretch" to "Gentle stretch","shy" to "Shy smile","proud" to "Proud little pose")
    fun supports(name:String)=name in labels || name=="vanish"
    fun duration(name:String)=when(name){"swoop"->7.6f;"fall"->3.6f;"peekaboo","think","stretch","shy"->3.2f;else->2.6f}
    data class Pose(val cover:Float=0f,val clap:Float=0f,val point:Float=0f,val stretch:Float=0f,val shy:Float=0f,val proud:Float=0f)
    fun pose(name:String,p:Float,weight:Float):Pose {
        val t=p.coerceIn(0f,1f);val w=weight.coerceIn(0f,1f)
        fun ease(a:Float,b:Float):Float {val x=((t-a)/(b-a)).coerceIn(0f,1f);return x*x*(3-2*x)}
        fun window(a:Float,b:Float,c:Float,d:Float)=ease(a,b)*(1-ease(c,d))*w
        return when(name) {
            "peekaboo"->Pose(cover=window(.05f,.24f,.65f,.90f))
            "clap"->Pose(clap=window(.08f,.20f,.76f,.92f)*(.5f+.5f*cos(t*PI.toFloat()*12)))
            "point"->Pose(point=window(.05f,.22f,.72f,.94f))
            "stretch"->Pose(stretch=window(.08f,.34f,.63f,.96f))
            "shy"->Pose(shy=window(.06f,.30f,.65f,.95f))
            "proud"->Pose(proud=window(.08f,.32f,.63f,.94f))
            else->Pose()
        }
    }
}
