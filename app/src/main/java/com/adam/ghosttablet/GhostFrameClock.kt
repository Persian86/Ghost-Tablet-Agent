package com.adam.ghosttablet

import android.view.Choreographer

/** One cancellable display pulse. The render worker still keeps at most one frame queued. */
internal class GhostFrameClock(private val frame:()->Unit) {
    private val clock=Choreographer.getInstance()
    private val cadence=GhostFrameCadence()
    private val pulse=object:Choreographer.FrameCallback {
        override fun doFrame(time:Long) {
            if(cadence.due(time))frame() else clock.postFrameCallback(this)
        }
    }
    fun cancel(){clock.removeFrameCallback(pulse);cadence.reset()}
    fun schedule(delay:Long) {
        clock.removeFrameCallback(pulse)
        cadence.request(delay)
        if(delay<=16L)clock.postFrameCallback(pulse)
        else clock.postFrameCallbackDelayed(pulse,(delay-8L).coerceAtLeast(0L))
    }
}
