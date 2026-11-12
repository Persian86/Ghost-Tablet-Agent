package com.adam.ghosttablet

/** Visual-only budget. Conversation audio and its playback clock are untouched. */
internal object AnimationBudget {
    fun delay(active:Boolean, moving:Boolean=false, sleeping:Boolean=false, saving:Boolean=false):Long = when {
        active -> if(saving)33L else 16L
        moving -> if(saving) 66L else 16L
        sleeping -> 100L
        saving -> 100L
        else -> 50L
    }
}

