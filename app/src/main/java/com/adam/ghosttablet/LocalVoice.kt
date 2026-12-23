package com.adam.ghosttablet

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Base64
import org.json.JSONObject
import kotlin.math.sqrt

/**
 * Talking to Ghost when Gemini can't be reached. The microphone's audio goes to Ghost Server, where the
 * AI PC hears it, does the simple things it understands (lights, blinds, timers, reminders) and sends
 * back a short spoken answer. One request per wake.
 *
 * The same file is in the phone, kitchen tablet and bedroom hub apps; only the first line differs.
 */
internal object LocalVoice {
    const val RATE = 16_000
    const val HELLO = "No connection to Ghost's voice, so just the basics: lights, blinds, fans, timers and reminders."

    /** Plays the answer; returns when it has finished or [going] says to stop. */
    fun play(reply: JSONObject, going: () -> Boolean, level: (Float) -> Unit) {
        val pcm = try { Base64.decode(reply.optString("audio"), Base64.DEFAULT) } catch (_: Exception) { ByteArray(0) }
        if (pcm.size < 2) return
        val rate = reply.optInt("rate", RATE)
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(min, rate / 5)).setTransferMode(AudioTrack.MODE_STREAM).build()
        try {
            track.play()
            val step = rate / 25 * 2                          // 40 ms
            var at = 0
            while (at < pcm.size && going()) {
                val n = minOf(step, pcm.size - at)
                level(loudness(pcm, at, n))
                if (track.write(pcm, at, n) < 0) break
                at += n
            }
            track.stop()                                      // lets what's buffered finish
            val until = System.nanoTime() + 1_500_000_000L
            while (going() && track.playbackHeadPosition < at / 2 && System.nanoTime() < until) Thread.sleep(20)
        } finally {
            level(0f)
            try { track.release() } catch (_: Exception) { }
        }
    }

    fun loudness(b: ByteArray, from: Int, n: Int): Float {
        var sum = 0.0; var count = 0; var i = from
        while (i + 1 < from + n) {
            val s = ((b[i + 1].toInt() shl 8) or (b[i].toInt() and 0xff)).toShort().toDouble()
            sum += s * s; count++; i += 2
        }
        return if (count == 0) 0f else (sqrt(sum / count) / 4000.0).toFloat().coerceIn(0f, 1f)
    }
}

/** Decides when someone has finished a sentence, from loudness alone. Fed 16 kHz mono 16-bit blocks. */
internal class EndOfSpeech(
    private val quietMs: Int = 900, private val giveUpMs: Int = 8_000, private val maxMs: Int = 14_000,
) {
    enum class State { WAITING, SPEAKING, DONE, NOTHING }

    var state = State.WAITING
        private set
    private var floor = 0.02f                                 // the room's own noise; learned as it goes
    private var waited = 0; private var spoken = 0; private var quiet = 0; private var loudRun = 0
    private val lead = ArrayDeque<ByteArray>()                 // the moment before the first word
    private var leadMs = 0; private var ms = 0
    private val out = java.io.ByteArrayOutputStream()

    fun add(block: ByteArray, level: Float): State {
        if (state == State.DONE || state == State.NOTHING || block.isEmpty()) return state
        val len = maxOf(1, block.size / 32)
        val loud = level > maxOf(0.05f, floor * 2.5f)
        floor = (if (level < floor) level else floor + (level - floor) * 0.01f).coerceIn(0.005f, 0.2f)
        if (state == State.WAITING) {
            lead.addLast(block); leadMs += len
            while (leadMs > 500 && lead.size > 1) leadMs -= maxOf(1, lead.removeFirst().size / 32)
            loudRun = if (loud) loudRun + len else 0
            waited += len
            if (loudRun >= 80) {
                state = State.SPEAKING
                lead.forEach { out.write(it) }; ms = leadMs; spoken = loudRun; lead.clear()
            } else if (waited >= giveUpMs) state = State.NOTHING
            return state
        }
        out.write(block); ms += len
        if (loud) { spoken += len; quiet = 0 } else quiet += len
        if (quiet >= quietMs) {
            if (spoken >= 240) state = State.DONE
            else {                                             // a knock or a cough: keep waiting
                out.reset(); ms = 0; spoken = 0; quiet = 0; loudRun = 0; leadMs = 0; state = State.WAITING
            }
        } else if (ms >= maxMs) state = State.DONE
        return state
    }

    fun audio(): ByteArray = out.toByteArray()
}

/** Times how long someone waits: from their last word to Ghost's first sound. Holds no audio or words. */
internal class VoiceClock {
    private var lastLoud = 0L; private var loudBlocks = 0

    @Synchronized fun mic(level: Float, at: Long) { if (level > 0.06f) { lastLoud = at; loudBlocks++ } }

    /** Ghost's first sound of a reply → ms waited, or null if nobody had been speaking. */
    @Synchronized fun answered(at: Long): Long? {
        val waited = at - lastLoud; val real = loudBlocks >= 6
        loudBlocks = 0
        return waited.takeIf { real && it in 1..30_000 }
    }
}
