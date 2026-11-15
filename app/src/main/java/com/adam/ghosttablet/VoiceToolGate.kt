package com.adam.ghosttablet

/** Cancel queued work and suppress late responses. Already-running external effects cannot be undone here. */
internal class VoiceToolGate {
    private enum class State { QUEUED, RUNNING, FINISHED, CANCELLED }
    private val calls=HashMap<String,State>()
    private var stopped=false
    @Synchronized fun register(id:String):Boolean {
        if(stopped || id.isBlank() || id in calls || calls.size>=4096)return false
        calls[id]=State.QUEUED;return true
    }
    @Synchronized fun claim(id:String):Boolean {
        if(stopped || calls[id]!=State.QUEUED)return false
        calls[id]=State.RUNNING;return true
    }
    @Synchronized fun finish(id:String):Boolean {
        if(stopped || calls[id]!=State.RUNNING)return false
        calls[id]=State.FINISHED;return true
    }
    @Synchronized fun respond(id:String)=!stopped && calls[id]==State.FINISHED
    @Synchronized fun running(id:String)=!stopped && calls[id]==State.RUNNING
    @Synchronized fun pendingIds()=calls.filterValues {it==State.QUEUED || it==State.RUNNING}.keys.toList()
    @Synchronized fun pending()=!stopped && calls.values.any {it==State.QUEUED || it==State.RUNNING}
    @Synchronized fun cancel(ids:List<String>) {
        // Keep cancellations which arrive just before the corresponding queued callback too.
        for(id in ids)if(id.isNotBlank() && (id in calls || calls.size<4096))calls[id]=State.CANCELLED
    }
    @Synchronized fun stop(){stopped=true;calls.clear()}
}
