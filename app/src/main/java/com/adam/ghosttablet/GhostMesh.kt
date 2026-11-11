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
        fun cloth() = surface(48, 96) { u, v ->
            val a = v * (PI*2).toFloat()
            val fall = ((u-.42f)/.58f).coerceIn(0f,1f)
            val radius: Float; val y: Float
            if (u < .48f) { val t = u/.48f*(PI/2).toFloat(); radius=max(.0001f,.76f*sin(t)); y=.32f+.78f*cos(t) }
            else { val t=(u-.48f)/.52f; radius=.76f+.10f*t*t; y=.32f-1.26f*t }
            val arm=.36f*exp(-((u-.70f)/.16f).pow(2))*abs(cos(a)).pow(12)
            val r=radius+.075f*fall.pow(1.6f)*cos(10*a+.35f*fall)
            // Reverse angular direction for outward-facing normals.
            floatArrayOf((r+arm)*cos(a), y+.065f*fall.pow(5)*cos(8*a)+.10f*arm, -r*.72f*sin(a))
        }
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


