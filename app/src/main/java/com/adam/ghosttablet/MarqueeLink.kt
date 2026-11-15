package com.adam.ghosttablet

import java.net.URI

/** A normal Marquee app address, never an assistant key or credential-bearing URL. */
internal object MarqueeLink {
    fun valid(value:String):Boolean = try {
        val u=URI(value)
        u.scheme in listOf("http","https") && !u.host.isNullOrBlank() && u.rawUserInfo==null &&
            u.rawQuery==null && u.rawFragment==null
    }catch(_:Exception){false}
    fun sameOrigin(base:String,target:String):Boolean = try {
        val a=URI(base);val b=URI(target)
        fun port(u:URI)=if(u.port>=0)u.port else if(u.scheme.equals("https",true))443 else 80
        valid(base) && a.scheme.equals(b.scheme,true) && a.host.equals(b.host,true) && port(a)==port(b) && b.rawUserInfo==null
    }catch(_:Exception){false}
}
