package com.adam.ghosttablet

/** Per-phrase scores in the keyword assets override the engine-wide defaults. */
internal object WakeSensitivity {
    val options=listOf("low" to "Low · fewer accidental wakes", "balanced" to "Balanced", "high" to "High · easier to wake")
    fun normalise(value:String?)=value?.takeIf {it in setOf("low","balanced","high")} ?: "balanced"
    /** How many guesses the listener keeps while it decides: more hears better across a room. */
    fun paths(level:String)=if(normalise(level)=="high")16 else 10
    fun file(bare:Boolean,level:String):String {
        val suffix=when(normalise(level)){"low"->"_low";"high"->"_high";else->""}
        return "kws/keywords"+(if(bare)"_plus_ghost" else "")+suffix+".txt"
    }
}
