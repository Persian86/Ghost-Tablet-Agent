package com.adam.ghosttablet

import java.net.URI

/** Only a server-issued camera-view path can be loaded by the embedded grid. */
internal object HubCameraLink {
    /** [bare]: the viewer's picture-only mode (no buttons or captions), for Home's doorbell panel. */
    fun resolve(base:String,path:String,bare:Boolean=false):String? = try {
        val origin=URI(base)
        if(origin.scheme !in listOf("http","https") || origin.host.isNullOrBlank() || origin.rawUserInfo!=null || origin.rawQuery!=null || origin.rawFragment!=null ||
            !Regex("^/cam/[A-Za-z0-9_-]+$").matches(path))null else base.trimEnd('/')+path+(if(bare)"?bare=1" else "")
    }catch(_:Exception){null}
    fun sameOrigin(base:String,url:String):Boolean = try {
        val a=URI(base);val b=URI(url)
        fun port(u:URI)=if(u.port>=0)u.port else if(u.scheme.equals("https",true))443 else 80
        a.scheme.equals(b.scheme,true) && a.host.equals(b.host,true) && port(a)==port(b) && b.rawUserInfo==null
    }catch(_:Exception){false}
    /** Paths the full-screen viewer may open: a camera view or a family-location map. */
    fun viewerPath(path:String)=Regex("^/(cam|track|family)/[A-Za-z0-9_-]+$").matches(path)
    /** Toothbrush mode's page (BrushActivity). */
    fun brushPath(path:String)=Regex("^/brush/[A-Za-z0-9_-]{16,64}$").matches(path)
    fun isMap(path:String)=path.startsWith("/track/") || path.startsWith("/family/")
    /** The live map's "Open in Google Maps" / "Directions" buttons open the Maps app; nothing else leaves the viewer. */
    fun isGoogleMaps(url:String):Boolean = try {
        val u=URI(url)
        u.scheme.equals("https",true) && u.rawUserInfo==null && (u.host.equals("www.google.com",true) ||
            u.host.equals("google.com",true) || u.host.equals("maps.google.com",true)) && (u.rawPath?:"").startsWith("/maps")
    }catch(_:Exception){false}
}
