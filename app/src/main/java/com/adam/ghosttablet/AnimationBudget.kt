package com.adam.ghosttablet

/** Visible rest stays at 30fps; battery saver retains its reduced visual budget.
 * Conversation audio and its playback clock are untouched. */
internal object AnimationBudget {
    fun delay(active:Boolean, moving:Boolean=false, sleeping:Boolean=false, saving:Boolean=false):Long = when {
        active -> if(saving)33L else 16L
        moving -> if(saving) 66L else 16L
        saving -> 100L
        sleeping -> 33L
        else -> 33L
    }
}

