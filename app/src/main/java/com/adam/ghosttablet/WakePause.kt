package com.adam.ghosttablet

/**
 * "Ghost" said on its own. The listener nearly always loses the G and hears "host", "most" or "boast", so those
 * count as well, but only as one short word with a pause on both sides: people say "most" all day in the middle of
 * a sentence. Fed the loudness of every 100 ms. Measured in Ghost-Tablet-Agent, tools/wake/README.md.
 */
internal class WakePause {
    private val db=FloatArray(20) {-90f}
    private var at=0
    private var waiting=0
    fun reset() {db.fill(-90f);waiting=0}
    /** The listener heard one of the words "Ghost" gets mistaken for. */
    fun alike() {waiting=WAIT}
    fun clear() {waiting=0}
    /** The next 100 ms. True when the word just heard turns out to have been said on its own. */
    fun next(level:Float):Boolean {
        db[at++%db.size]=level
        if(waiting==0)return false
        val quiet=(1..PEAK).maxOf(::back)-DROP
        var i=1
        while(i<=db.size && back(i)<quiet)i++
        if(i-1<AFTER) {waiting--;return false}
        waiting=0
        var word=0;while(i<=db.size && back(i)>=quiet) {i++;word++}
        var before=0;while(i<=db.size && back(i)<quiet) {i++;before++}
        val alone=word in 2..LONGEST && before>=BEFORE
        if(alone)reset()                                          // the same word doesn't count twice
        return alone
    }
    /** 1 = the newest. */
    private fun back(n:Int)=db[Math.floorMod(at-n,db.size)]
    companion object {
        const val ALIKE="ALIKE"
        private const val WAIT=6;private const val PEAK=12;private const val DROP=14f
        private const val AFTER=2;private const val BEFORE=4;private const val LONGEST=7
    }
}
