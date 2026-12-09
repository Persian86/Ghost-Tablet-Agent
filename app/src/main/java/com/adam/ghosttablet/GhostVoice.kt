package com.adam.ghosttablet

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import java.io.File
import java.util.concurrent.CountDownLatch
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

    /** Say [text] in Ghost's voice, else with [fallback]. Blocks until it has finished; call off the main thread. */
    fun say(ctx: Context, api: ServerApi, text: String, fallback: (String) -> Unit) {
        val audio = try { api.speech(text) } catch (_: Exception) { null }
        if (audio == null || audio.size < 100) { fallback(text); return }
        synchronized(lock) {                                   // one announcement at a time, in order
            val f = File(ctx.cacheDir, "ghost-say.wav")
            try {
                f.writeBytes(audio)
                val done = CountDownLatch(1)
                val mp = MediaPlayer()
                mp.setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                mp.setDataSource(f.absolutePath)
                mp.setOnCompletionListener { done.countDown() }
                mp.setOnErrorListener { _, _, _ -> done.countDown(); true }
                mp.prepare()
                mp.start()
                done.await(maxOf(5_000L, mp.duration.toLong() + 3_000L), TimeUnit.MILLISECONDS)
                mp.release()
            } catch (_: Exception) {
                fallback(text)
            }
        }
    }
}
