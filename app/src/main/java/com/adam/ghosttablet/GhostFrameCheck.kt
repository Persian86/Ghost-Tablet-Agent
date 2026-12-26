package com.adam.ghosttablet

/** Reject transparent or black frames before hiding the white Ghost preview. */
internal object GhostFrameCheck {
    /** [w] by [h] made smaller, keeping its shape, until the short side is at most [short] and the long one at most [long]. */
    fun within(w:Int,h:Int,short:Int,long:Int):Pair<Int,Int> {
        val s=minOf(1f,short/minOf(w,h).coerceAtLeast(1).toFloat(),long/maxOf(w,h).coerceAtLeast(1).toFloat())
        return (w*s).toInt().coerceAtLeast(1) to (h*s).toInt().coerceAtLeast(1)
    }
    fun hasCharacter(pixels: IntArray): Boolean = pixels.count {
        val alpha=it ushr 24
        val r=(it ushr 16) and 255; val g=(it ushr 8) and 255; val b=it and 255
        alpha>=64 && r+g+b>=180
    } >= 4
}

