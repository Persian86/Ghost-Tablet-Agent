package com.adam.ghosttablet

/**
 * Notices when the hub slows to a crawl and says what to restart, mildest first. Leaving the app and coming back
 * restarts all of these at once; this does it without anybody having to. Only a hub that has been quick before is
 * helped, so a tablet that is simply slow isn't restarted over and over.
 */
internal class HubWatch {
    enum class Step(val words:String) {DOOR("the front door picture"),CAMERA("the room camera"),GHOST("Ghost's drawing"),SCREEN("the whole screen")}
    private var quick=false
    private var slow=0
    private var good=0
    private var next=0
    private var waitUntil=0L
    private var tried:Step?=null
    /** What brought the speed back, once it has. */
    var fixedBy:Step?=null;private set

    /** Something else was on the screen: start counting again. */
    fun pause() {slow=0;good=0}
    /** Every couple of seconds: [frames] a second really drawn. Returns what to restart now, or null. */
    fun check(frames:Int,now:Long):Step? {
        fixedBy=null
        if(frames>=QUICK) {
            quick=true;slow=0;good++
            if(good==STEADY){fixedBy=tried;tried=null}
            if(good>=LONG)next=0
            return null
        }
        if(frames>=SLOW || !quick){slow=0;return null}
        good=0
        if(now<waitUntil)return null
        if(++slow<TIMES)return null
        slow=0
        val step=Step.values()[next]
        tried=step
        waitUntil=now+if(step==Step.SCREEN)LAST_WAIT else WAIT
        next=(next+1)%Step.values().size
        return step
    }
    companion object {
        const val QUICK=25;const val SLOW=14
        private const val TIMES=4;private const val STEADY=5;private const val LONG=150
        private const val WAIT=12_000L;private const val LAST_WAIT=10*60_000L

        /** The busiest threads between two looks at /proc: name to ticks used. */
        fun busiest(before:Map<Int,Pair<String,Long>>,after:Map<Int,Pair<String,Long>>)=after.map {(id,v)->v.first to v.second-(before[id]?.second ?: 0L)}
            .filter {it.second>0}.sortedByDescending {it.second}.take(5)
        /** Name and time used, from one line of /proc/self/task/N/stat. The name may hold spaces and brackets. */
        fun thread(line:String):Pair<String,Long>? {
            val a=line.indexOf('(');val b=line.lastIndexOf(')');if(a<0 || b<a)return null
            val rest=line.substring(b+1).trim().split(' ')
            val used=(rest.getOrNull(11)?.toLongOrNull() ?: return null)+(rest.getOrNull(12)?.toLongOrNull() ?: return null)
            return line.substring(a+1,b) to used
        }
        fun threads():Map<Int,Pair<String,Long>> = java.io.File("/proc/self/task").listFiles().orEmpty().mapNotNull {f->
            val id=f.name.toIntOrNull() ?: return@mapNotNull null
            try {thread(java.io.File(f,"stat").readText())?.let {id to it}}catch(_:Exception){null}
        }.toMap()
    }
}
