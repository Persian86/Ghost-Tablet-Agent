package com.adam.ghosttablet

/** Reject transparent or black frames before hiding the white Ghost preview. */
internal object GhostFrameCheck {
    fun hasCharacter(pixels: IntArray): Boolean = pixels.count {
        val alpha=it ushr 24
        val r=(it ushr 16) and 255; val g=(it ushr 8) and 255; val b=it and 255
        alpha>=64 && r+g+b>=180
    } >= 4
}

