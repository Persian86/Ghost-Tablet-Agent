package com.adam.ghosttablet

import java.net.URI

internal object NewsImagePolicy {
    const val MAX_BYTES=3*1024*1024
    fun allowed(url:String):Boolean=try {
        val u=URI(url);val host=u.host.orEmpty().lowercase()
        u.scheme=="https" && u.userInfo==null && (u.port==-1 || u.port==443) &&
            host.contains('.') && !host.endsWith(".local") && !host.endsWith(".localhost") &&
            host!="localhost" && host.any {it.isLetter()} && !host.contains(':')
    }catch(_:Exception){false}
    fun sample(width:Int,height:Int):Int {
        var n=1
        while(width/n>1024 || height/n>1024)n*=2
        return n
    }
}
