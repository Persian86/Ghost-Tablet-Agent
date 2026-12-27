package com.adam.ghosttablet

/** Monotonic times only; reconnecting never stores or replays an action. */
internal data class ConnectionHealth(val phase:String="connecting",val retryAt:Long=0L) {
    fun message(now:Long):String=when(phase) {
        "online"->"Connected to Ghost Server"
        "approval"->"Waiting for approval on Ghost Server · Security"
        "signin"->"This tablet needs pairing again in Settings"
        "retrying"->if(retryAt<=now)"Ghost Server unavailable · reconnecting…" else "Ghost Server unavailable · retrying in ${(retryAt-now+999)/1000}s"
        else->"Connecting to Ghost Server…"
    }
}

internal class ConnectionRetry(private val gap:Long=5000L) {
    private var last:Long?=null
    @Synchronized fun allow(now:Long):Boolean {
        if(last?.let {now-it<gap}==true)return false
        last=now;return true
    }
}

/** Whether Home is showing information that couldn't be refreshed. One missed refresh isn't worth a message: it tries again in seconds. */
internal class SavedHome {
    private var since:Long?=null
    fun set(saved:Boolean,now:Long) {since=if(saved)since ?: now else null}
    /** What to show, or null while there's nothing worth saying. */
    fun message(now:Long):String? {
        val minutes=(now-(since ?: return null))/60_000L
        return if(minutes<QUIET_MINUTES)null else "Home hasn't updated for $minutes minutes. Still trying."
    }
    private companion object {const val QUIET_MINUTES=3L}
}

/** One transient receipt, without arguments or raw tool text. Nothing is written to disk. */
internal class ActionFeedback {
    data class Receipt(val id:String,val phase:String,val label:String,val detail:String,val at:Long) {
        val title:String get()=when(phase) {
            "working"->"Waiting for confirmation"
            "confirmed"->"State confirmed"
            "accepted"->"Request acknowledged"
            "blocked"->"Approval or permission needed"
            "failed"->"Request not completed"
            else->"Outcome uncertain"
        }
    }
    private var receipt:Receipt?=null
    @Synchronized fun begin(id:String,label:String,now:Long){receipt=Receipt(id,"working",label,"Waiting for a reply. Actions are never automatically retried.",now)}
    @Synchronized fun finish(id:String,phase:String,label:String,detail:String,now:Long):Boolean {
        val old=receipt ?: return false
        if(old.id!=id || old.phase!="working")return false
        val safe=if(phase in setOf("confirmed","accepted","unconfirmed","failed","blocked"))phase else "unconfirmed"
        receipt=Receipt(id,safe,label.take(80),detail.replace('\n',' ').take(240),now);return true
    }
    @Synchronized fun cancel(ids:List<String>,now:Long):Boolean {
        val old=receipt ?: return false
        if(old.id !in ids || old.phase!="working")return false
        receipt=old.copy(phase="unconfirmed",detail="The conversation ended before confirmation. The action may have run; check before trying again.",at=now);return true
    }
    @Synchronized fun snapshot(now:Long):Receipt? {
        val old=receipt ?: return null
        if(old.phase!="working" && now-old.at>=45_000L){receipt=null;return null}
        return old
    }
    @Synchronized fun dismiss(){receipt=null}
}

internal object CompanionActions { val state=ActionFeedback() }
