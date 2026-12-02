package com.adam.ghosttablet

import kotlin.math.*

/** Original sheet geometry, matching the desktop Blender generator (Y-up). */
internal data class GhostMesh(val vertices: FloatArray, val indices: ShortArray) {
    companion object {
        fun surface(rows: Int, columns: Int, point: (Float, Float) -> FloatArray): GhostMesh {
            val positions = Array((rows + 1) * (columns + 1)) { i ->
                point((i / (columns + 1)).toFloat() / rows, (i % (columns + 1)).toFloat() / columns)
            }
            val indices = ArrayList<Short>()
            for (j in 0 until rows) for (i in 0 until columns) {
                val a = j * (columns + 1) + i; val b = a + columns + 1
                listOf(a, b, b + 1, a, b + 1, a + 1).forEach { indices += it.toShort() }
            }
            val normals = Array(positions.size) { FloatArray(3) }
            for (i in indices.indices step 3) {
                val ids = (0..2).map { indices[i + it].toInt() and 0xffff }
                val a = positions[ids[0]]; val b = positions[ids[1]]; val c = positions[ids[2]]
                val u = FloatArray(3) { b[it] - a[it] }; val v = FloatArray(3) { c[it] - a[it] }
                val n = floatArrayOf(u[1]*v[2]-u[2]*v[1], u[2]*v[0]-u[0]*v[2], u[0]*v[1]-u[1]*v[0])
                ids.forEach { id -> for (k in 0..2) normals[id][k] += n[k] }
            }
            // Share seam normals so the stitched sheet has no hard vertical seam.
            for (j in 0..rows) {
                val a = j*(columns+1); val b = a+columns
                for (k in 0..2) { val n = normals[a][k]+normals[b][k]; normals[a][k]=n; normals[b][k]=n }
            }
            val vertices = FloatArray(positions.size * 6)
            for (i in positions.indices) {
                val n = normals[i]; val len = sqrt(n.sumOf { (it*it).toDouble() }).toFloat().coerceAtLeast(.00001f)
                for (k in 0..2) { vertices[i*6+k]=positions[i][k]; vertices[i*6+3+k]=n[k]/len }
            }
            return GhostMesh(vertices, indices.toShortArray())
        }
        private fun smooth(a:Float,b:Float,x:Float):Float {val t=((x-a)/(b-a)).coerceIn(0f,1f);return t*t*(3-2*t)}
        /** Approved long Ghost with integrated cloth arms, converted to Y-up. */
        fun sheetPoint(u:Float,a:Float):FloatArray {
            if(u<.38f){val h=u/.38f*(PI/2).toFloat();return floatArrayOf(.86f*sin(h)*cos(a),.55f+.94f*cos(h),-.6536f*sin(h)*sin(a))}
            val v=(u-.38f)/.62f
            val ripple=(.165f*cos(7*a+.65f*v)+.045f*cos(11*a-.8f*v))*smooth(.06f,.72f,v)
            var radius=.86f+.14f*smooth(0f,.9f,v)+ripple
            val side=abs(cos(a)).pow(10)*smooth(0f,.12f,v)
            val arm=.52f*exp(-((v-.16f)/.115f).pow(2))*side
            val thumb=.13f*exp(-((v-.255f)/.045f).pow(2))*side
            val wing=arm+thumb
            val roll=smooth(.83f,1f,v)
            radius+=wing-.13f*(1-cos(roll*(PI/2).toFloat()))
            val y=.55f-2.45f*v+(.13f*cos(7*a+.65f)+.035f*cos(3*a))*smooth(.35f,1f,v)+.14f*sin(roll*(PI/2).toFloat())+arm*(if(cos(a)<0).64f else .50f)+thumb*.25f
            return floatArrayOf(radius*cos(a)+.035f*v*v*sin(a+.4f),y,-radius*.76f*sin(a))
        }
        fun cloth() = surface(96,192) {u,v->sheetPoint(u,v*(PI*2).toFloat())}
        fun sphere() = surface(16, 24) { u, v ->
            val p=u*PI.toFloat(); val a=v*(PI*2).toFloat()
            floatArrayOf(sin(p)*cos(a), cos(p), -sin(p)*sin(a))
        }
        fun mouth() = surface(1,1) { u,v -> floatArrayOf(v*2-1,u*2-1,0f) }
        fun cone() = surface(12, 32) { u, v ->
            val a=v*(PI*2).toFloat()
            floatArrayOf((1-u)*cos(a),u,-(1-u)*sin(a))
        }
    }
}


