package com.adam.ghosttablet

import java.net.URI

/** Open the paired server's dashboard without passing pairing keys or URL credentials. */
internal object PrivacyLinks {
    fun transport(base:String,pinned:Boolean,paired:Boolean):String {
        if(!paired)return "Not paired"
        val url=dashboard(base)?:return "Server address invalid"
        return if(url.startsWith("https://")) {
            if(pinned)"HTTPS configured · certificate pinned" else "HTTPS configured · system certificate trust"
        } else "HTTP configured · not encrypted"
    }
    fun dashboard(base:String):String? = try {
        val uri=URI(base.trim())
        if(uri.scheme?.lowercase() !in setOf("http","https") || uri.host.isNullOrBlank()) null
        else URI(uri.scheme.lowercase(),null,uri.host,uri.port,"/",null,null).toASCIIString()
    } catch(_:Exception){null}
}
