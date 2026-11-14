package com.adam.ghosttablet

import java.net.URI

/** Only a server-issued camera-view path can be loaded by the embedded grid. */
internal object HubCameraLink {
    fun resolve(base:String,path:String):String? = try {
        val origin=URI(base)
        if(origin.scheme !in listOf("http","https") || origin.host.isNullOrBlank() || origin.rawUserInfo!=null || origin.rawQuery!=null || origin.rawFragment!=null ||
            !Regex("^/cam/[A-Za-z0-9_-]+$").matches(path))null else base.trimEnd('/')+path
    }catch(_:Exception){null}
    fun sameOrigin(base:String,url:String):Boolean = try {
        val a=URI(base);val b=URI(url)
        fun port(u:URI)=if(u.port>=0)u.port else if(u.scheme.equals("https",true))443 else 80
        a.scheme.equals(b.scheme,true) && a.host.equals(b.host,true) && port(a)==port(b) && b.rawUserInfo==null
    }catch(_:Exception){false}
}
