package com.adam.ghosttablet

/** Whichever screen has the front camera right now, so a careful face scan can be asked for while someone is talking. */
internal object FaceEyes {
    /** Blocking: looks for up to the given time, sends the sharpest face to Visual ID, and says whether there was one. */
    @Volatile var scanner:((Long)->Boolean)?=null
    fun scan():String {
        val look=scanner ?: return "failed: the front camera isn't on"
        return if(look(3_000))"scanned a face" else "no face seen"
    }
}

/** The sharpest of a few quick pictures. A moving head or a dim room makes most of them soft. */
internal class SharpestFace(private val until:Long) {
    private var best:ByteArray?=null
    private var score=-1.0
    private var seen=0
    fun add(sharpness:Double,picture:()->ByteArray?) {
        seen++
        if(sharpness>score)picture()?.let {best=it;score=sharpness}
    }
    /** Enough good looks, or out of time. */
    fun done(now:Long)=seen>=ENOUGH || now>=until
    fun take()=best
    companion object {
        const val ENOUGH=6
        /** How much detail a small grey picture holds: edges stand out in a sharp one and are smeared in a soft one. */
        fun sharpness(grey:IntArray,width:Int):Double {
            val height=if(width>0)grey.size/width else 0
            if(width<3 || height<3)return 0.0
            var sum=0.0;var squares=0.0;var n=0
            for(y in 1 until height-1)for(x in 1 until width-1) {
                val i=y*width+x
                val d=(4*grey[i]-grey[i-1]-grey[i+1]-grey[i-width]-grey[i+width]).toDouble()
                sum+=d;squares+=d*d;n++
            }
            return squares/n-(sum/n)*(sum/n)
        }
    }
}
