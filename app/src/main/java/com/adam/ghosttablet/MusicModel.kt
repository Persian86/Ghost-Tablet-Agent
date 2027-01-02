package com.adam.ghosttablet

import org.json.JSONArray
import org.json.JSONObject

/**
 * Spotify through Ghost Server (/api/v1/music): what's playing, search results and speakers.
 * Plain data and rules only, so it's tested without a screen.
 */
internal data class MusicItem(val uri: String, val kind: String, val title: String, val subtitle: String,
                              val art: String, val durationMs: Long)

internal data class Speaker(val id: String, val name: String, val type: String, val active: Boolean,
                            val volume: Int?, val canVolume: Boolean)

internal data class MusicState(val connected: Boolean, val playing: Boolean, val item: MusicItem?,
                               val progressMs: Long, val device: Speaker?, val shuffle: Boolean,
                               val fetchedAt: Long) {
    /** Where the song is now: the server's reading moved on by the time since, while playing. */
    fun progressAt(nowMs: Long): Long {
        val dur = item?.durationMs ?: 0L
        val p = progressMs + if (playing) (nowMs - fetchedAt).coerceAtLeast(0) else 0
        return if (dur > 0) p.coerceIn(0, dur) else p.coerceAtLeast(0)
    }
    /** The bar shows while something is loaded in Spotify (playing, or paused on a song). */
    val showBar get() = connected && item != null
}

internal data class SearchResults(val tracks: List<MusicItem>, val artists: List<MusicItem>,
                                  val albums: List<MusicItem>, val playlists: List<MusicItem>) {
    val isEmpty get() = tracks.isEmpty() && artists.isEmpty() && albums.isEmpty() && playlists.isEmpty()
}

internal object Music {
    val NOT_CONNECTED = MusicState(false, false, null, 0, null, false, 0)

    fun item(o: JSONObject?): MusicItem? = o?.let {
        MusicItem(it.optString("uri"), it.optString("kind"), it.optString("title"), it.optString("subtitle"),
            it.optString("art"), it.optLong("duration_ms"))
    }?.takeIf { it.uri.isNotEmpty() }

    fun speaker(o: JSONObject?): Speaker? = o?.let {
        Speaker(it.optString("id"), it.optString("name"), it.optString("type"), it.optBoolean("active"),
            if (it.isNull("volume") || !it.has("volume")) null else it.optInt("volume"), it.optBoolean("can_volume", true))
    }?.takeIf { it.name.isNotEmpty() }

    fun state(o: JSONObject, nowMs: Long): MusicState {
        if (!o.optBoolean("connected")) return NOT_CONNECTED
        return MusicState(true, o.optBoolean("playing"), item(o.optJSONObject("item")), o.optLong("progress_ms"),
            speaker(o.optJSONObject("device")), o.optBoolean("shuffle"), nowMs)
    }

    private fun items(a: JSONArray?): List<MusicItem> =
        (0 until (a?.length() ?: 0)).mapNotNull { item(a!!.optJSONObject(it)) }

    fun results(o: JSONObject) = SearchResults(items(o.optJSONArray("tracks")), items(o.optJSONArray("artists")),
        items(o.optJSONArray("albums")), items(o.optJSONArray("playlists")))

    fun playlists(o: JSONObject) = items(o.optJSONArray("items"))

    fun speakers(o: JSONObject): List<Speaker> {
        val a = o.optJSONArray("devices") ?: return emptyList()
        return (0 until a.length()).mapNotNull { speaker(a.optJSONObject(it)) }
            .sortedWith(compareBy({ !it.active }, { it.name.lowercase() }))
    }

    /** Is this Spotify speaker the device Ghost is running on? Spotify names it after the device. */
    fun isHere(s: Speaker, deviceNames: List<String>): Boolean {
        val n = s.name.trim().lowercase()
        return n.isNotEmpty() && deviceNames.any { it.isNotBlank() && it.trim().lowercase() == n }
    }

    /** Where Play plays: the speaker picked on this screen while that choice lasts, otherwise here. Null: this device has to join Spotify first. */
    fun target(all: List<Speaker>, picked: String?, here: List<String>): Speaker? =
        all.firstOrNull { it.id.isNotEmpty() && it.id == picked } ?: all.firstOrNull { it.id.isNotEmpty() && isHere(it, here) }

    /** This device just opened Spotify: which speaker is it? By name, or the one phone or tablet that wasn't there [before]. */
    fun justJoined(all: List<Speaker>, before: Set<String>, here: List<String>): Speaker? =
        all.firstOrNull { it.id.isNotEmpty() && isHere(it, here) }
            ?: all.filter { it.id.isNotEmpty() && it.id !in before && it.type.lowercase() in setOf("tablet", "smartphone") }.singleOrNull()

    /** What to send so [to] plays [uri], or carries on with what was on. */
    fun playBody(uri: String?, to: Speaker, now: MusicState): JSONObject = JSONObject().put("device_id", to.id).apply {
        when {
            uri != null -> put("action", "play").put("uri", uri)
            now.item != null && now.device?.id != to.id -> put("action", "transfer")
            else -> put("action", "resume")
        }
    }

    /** What "play <query>" most likely means: an exact artist, playlist or album name, else the top song. */
    fun best(r: SearchResults, query: String): MusicItem? {
        val q = query.trim().lowercase().split(Regex("\\s+")).joinToString(" ")
        for (list in listOf(r.artists, r.playlists, r.albums)) list.firstOrNull { it.title.lowercase() == q }?.let { return it }
        return r.tracks.firstOrNull() ?: r.playlists.firstOrNull() ?: r.albums.firstOrNull() ?: r.artists.firstOrNull()
    }

    fun mmss(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "${s / 60}:${"%02d".format(s % 60)}" }

    /** What to say under the title: "Playing on Kitchen Echo" / "Paused · Kitchen Echo". */
    fun where(st: MusicState): String {
        val on = st.device?.name ?: return if (st.playing) "Playing" else "Paused"
        return if (st.playing) "Playing on $on" else "Paused · $on"
    }

    fun kindLabel(kind: String) = when (kind) {
        "track" -> "Song"; "album" -> "Album"; "playlist" -> "Playlist"; "artist" -> "Artist"; else -> ""
    }

    fun speakerKind(type: String) = when (type.lowercase()) {
        "smartphone" -> "Phone"; "tablet" -> "Tablet"; "computer" -> "Computer"; "tv" -> "TV"
        "castaudio", "castvideo" -> "Group"; "speaker" -> "Speaker"; "avr", "stb", "audiodongle" -> "Speaker"
        else -> "Speaker"
    }
}
