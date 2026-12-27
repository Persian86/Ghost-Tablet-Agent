package com.adam.ghosttablet

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * Announcements in Ghost's own voice when no conversation is open.
 *
 * In a conversation, alerts are said by the live Gemini voice. Without one they used to fall back to
 * Android's built-in text-to-speech, which sounds nothing like Ghost. Now the tablet asks Ghost Server for
 * the sentence as audio in the same Gemini voice (GET /api/v1/speech) and plays it; if the server can't
 * make it, Android's voice still says it, so an alert is never lost.
 */
object GhostVoice {
    private val lock = Any()
    /** Short pieces: the first one is heard sooner, and the server makes at most 600 letters at a time. */
    private const val PIECE = 300

    /**
     * Say [text] in Ghost's voice, else with [fallback]. Blocks until it has finished; call off the main thread.
     * It stops, or never starts, once [going] says no.
     */
    fun say(ctx: Context, api: ServerApi, text: String, going: () -> Boolean = { true }, fallback: (String) -> Unit) {
        val parts = pieces(text)
        if (parts.isEmpty()) return
        // The next piece is made while this one is playing.
        val made = parts.map { part -> FutureTask<ByteArray?> {
            try { if (going()) api.speech(part).takeIf { it.size >= 100 } else null } catch (_: Exception) { null }
        } }
        Thread { made.forEach { it.run() } }.start()
        synchronized(lock) {                                   // one announcement at a time, in order
            for (n in parts.indices) {
                val audio = made[n].get()
                if (!going()) return
                if (audio == null || !play(ctx, audio, going)) {
                    if (going()) fallback(parts.drop(n).joinToString(" "))
                    return
                }
            }
        }
    }

    private fun play(ctx: Context, audio: ByteArray, going: () -> Boolean): Boolean {
        val mp = MediaPlayer()
        return try {
            val f = File(ctx.cacheDir, "ghost-say.wav")
            f.writeBytes(audio)
            val done = CountDownLatch(1)
            mp.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            mp.setDataSource(f.absolutePath)
            mp.setOnCompletionListener { done.countDown() }
            mp.setOnErrorListener { _, _, _ -> done.countDown(); true }
            mp.prepare()
            mp.start()
            val until = System.nanoTime() + maxOf(5_000L, mp.duration + 3_000L) * 1_000_000
            while (going() && System.nanoTime() < until && !done.await(100, TimeUnit.MILLISECONDS)) { }
            true
        } catch (_: Exception) {
            false
        } finally {
            mp.release()
        }
    }

    /** Whole sentences together, up to [most] letters; a sentence longer than that is cut between words. */
    fun pieces(text: String, most: Int = PIECE): List<String> {
        val out = ArrayList<String>()
        var now = ""
        for (sentence in text.replace(Regex("\\s+"), " ").trim().split(Regex("(?<=[.!?]) "))) {
            var rest = sentence
            while (rest.length > most) {
                if (now.isNotEmpty()) { out += now; now = "" }
                val cut = rest.lastIndexOf(' ', most).takeIf { it > 0 } ?: most
                out += rest.substring(0, cut); rest = rest.substring(cut).trim()
            }
            if (now.isNotEmpty() && now.length + 1 + rest.length > most) { out += now; now = "" }
            now = if (now.isEmpty()) rest else "$now $rest"
        }
        if (now.isNotEmpty()) out += now
        return out
    }
}
