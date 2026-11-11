package com.adam.ghosttablet
/** Same authored timing/keys as desktop Acting.js; positions convert to Android units. */
internal object GhostActing {
    data class Pose(val x:Float=0f,val y:Float=0f,val roll:Float=0f,val yaw:Float=0f,val stretch:Float=0f,val vx:Float=0f,val vy:Float=0f)
    private val keys=arrayOf(
        floatArrayOf(0.0f,0.0f,0.0f,0.0f,0.0f,0.0f),
        floatArrayOf(0.13f,-3.0f,2.0f,3.0f,-9.0f,0.0f),
        floatArrayOf(0.22f,-5.0f,-9.0f,7.0f,-12.0f,-0.055f),
        floatArrayOf(0.3f,10.0f,14.0f,-14.0f,12.0f,0.09f),
        floatArrayOf(0.39f,5.0f,8.0f,-8.0f,18.0f,-0.075f),
        floatArrayOf(0.54f,-34.0f,25.0f,22.0f,-29.0f,0.13f),
        floatArrayOf(0.67f,30.0f,-14.0f,-23.0f,31.0f,0.08f),
        floatArrayOf(0.77f,36.0f,-6.0f,-12.0f,18.0f,-0.065f),
        floatArrayOf(0.85f,-10.0f,7.0f,8.0f,-8.0f,0.025f),
        floatArrayOf(0.94f,2.0f,-2.0f,-2.0f,2.0f,-0.008f),
        floatArrayOf(1.0f,0.0f,0.0f,0.0f,0.0f,0.0f)
    )
    fun sample(progress:Float):Pose {
        val p=progress.coerceIn(0f,1f);var i=0
        while(i<keys.size-2 && p>keys[i+1][0])i++
        val a=keys[i];val b=keys[i+1];val span=b[0]-a[0];val u=(p-a[0])/span
        val prev=keys[(i-1).coerceAtLeast(0)];val next=keys[(i+2).coerceAtMost(keys.lastIndex)]
        val result=FloatArray(5);val velocity=FloatArray(5)
        for(c in 1..5){
            val m0=if(i==0)0f else (b[c]-prev[c])/(b[0]-prev[0])
            val m1=if(i==keys.size-2)0f else (next[c]-a[c])/(next[0]-a[0])
            result[c-1]=(2*u*u*u-3*u*u+1)*a[c]+(u*u*u-2*u*u+u)*span*m0+(-2*u*u*u+3*u*u)*b[c]+(u*u*u-u*u)*span*m1
            velocity[c-1]=((6*u*u-6*u)*a[c]+(3*u*u-4*u+1)*span*m0+(-6*u*u+6*u)*b[c]+(3*u*u-2*u)*span*m1)/span
        }
        return Pose(result[0]/100,result[1]/100,result[2],result[3],result[4],velocity[0]/220,velocity[1]/220)
    }
}
