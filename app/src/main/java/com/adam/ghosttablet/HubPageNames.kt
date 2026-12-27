package com.adam.ghosttablet

/** What people call the pages built in to this tablet, so "show Spotify" means Ghost's own page and not the app. */
internal object HubPageNames {
    private val NAMES=linkedMapOf(
        "home" to listOf("home","homescreen","mainscreen"),
        "spotify" to listOf("spotify","music","musicplayer"),
        "youtube" to listOf("youtube","youtubevideos"),
        "fires" to listOf("fires","fire","bushfires","firemap","warnings"),
        "marquee" to listOf("marquee","movies","films","tvshows","moviesandtv"),
        "cameras" to listOf("cameras","securitycameras","allcameras"),
        "frontdoor" to listOf("frontdoor","doorbell","frontdoorcamera"),
        "rooms" to listOf("rooms","homeassistant","smarthome","floorplan"),
        "shopping" to listOf("shopping","shoppinglist","lists","todolist","todo"),
        "calendar" to listOf("calendar"),
        "notes" to listOf("notes","familynotes"),
        "people" to listOf("people","family","map","maps","familymap","livemap","locationmap","trackingmap","mapofeveryone","location","locations","familylocation","familylocations","everyone","whereeveryoneis","life360"),
        "security" to listOf("security","alarm","housealarm"),
        "weather" to listOf("weather","forecast","weatherforecast"),
        "news" to listOf("news","headlines"),
        "ghost" to listOf("ghost","tricks"))
    val ids get()=NAMES.keys.toList()
    /** The page meant by [said], or null when it isn't one of ours. Whole names only: "Spotify Kids" is another app. */
    fun match(said:String):String? {
        val plain=said.lowercase().replace(Regex("[^a-z0-9]"),"")
        val short=plain.removePrefix("the").removePrefix("my").removeSuffix("app").removeSuffix("page").removeSuffix("card").removeSuffix("screen")
        return NAMES.entries.firstOrNull {plain==it.key || plain in it.value || short==it.key || short in it.value}?.key
    }
}
