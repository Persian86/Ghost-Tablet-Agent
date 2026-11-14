package com.adam.ghosttablet

/** Large avatars never flash a substitute character while 3D is starting. */
internal object GhostPreviewPolicy {
    enum class Mode { COMPACT, LOADING, SNAPSHOT, FALLBACK, HIDDEN }
    fun mode(large:Boolean,renderReady:Boolean,failed:Boolean,hasFrame:Boolean):Mode = when {
        !large -> Mode.COMPACT
        renderReady && !failed -> Mode.HIDDEN
        hasFrame -> Mode.SNAPSHOT
        failed -> Mode.FALLBACK
        else -> Mode.LOADING
    }
}
