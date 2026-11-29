package com.adam.ghosttablet

/** Which music app "play X" goes to: the one named, otherwise Spotify (when it's installed). */
internal object MusicApp {
    const val SPOTIFY = "com.spotify.music"
    fun choose(app: String, installed: (String) -> Boolean): String {
        val named = app.lowercase().replace(" ", "")
        if (named.isNotEmpty()) return named
        return if (installed(SPOTIFY)) "spotify" else ""
    }
}
