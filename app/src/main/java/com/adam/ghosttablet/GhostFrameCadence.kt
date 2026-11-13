package com.adam.ghosttablet

/** Keep a 60fps ceiling even on 90/120Hz displays, without losing display-clock phase. */
internal class GhostFrameCadence {
    private var next=0L
    private var period=16_666_667L
    fun reset(){next=0L}
    fun request(delay:Long) {
        val value=when { delay<=16L -> 16_666_667L; delay==33L -> 33_333_333L; else -> delay*1_000_000L }
        if(value!=period){period=value;next=0L}
    }
    fun due(now:Long):Boolean {
        if(next!=0L && now+500_000L<next)return false
        next=if(next==0L || now-next>period*2)now+period else next+period
        return true
    }
}
