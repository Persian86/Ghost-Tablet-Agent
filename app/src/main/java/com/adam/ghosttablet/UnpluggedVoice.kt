package com.adam.ghosttablet

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * When does a spoken turn end? Pure logic, so it can be tested without a microphone.
 * Speech starts when the level crosses [speech]; the turn ends after [silenceMs] of quiet
 * once speech was heard, after [maxMs] in all, or after [nothingMs] if nobody spoke at all.
 */
class UnpluggedTurn(private val speech: Float = 0.08f, private val silenceMs: Long = 900,
                    private val maxMs: Long = 18_000, private val nothingMs: Long = 7_000) {
    private var started = -1L
    private var heard = false
    private var quietSince = -1L
    fun reset(now: Long) { started = now; heard = false; quietSince = -1L }
    val spoke: Boolean get() = heard
    /** True when the recording should stop now. */
    fun feed(level: Float, now: Long): Boolean {
        if (started < 0) started = now
        if (level >= speech) { heard = true; quietSince = -1L }
        else if (heard && quietSince < 0) quietSince = now
        return (heard && quietSince >= 0 && now - quietSince >= silenceMs) ||
            now - started >= maxMs || (!heard && now - started >= nothingMs)
    }
}

/**
 * Ghost Unplugged on this device: no Gemini. The microphone streams to Ghost Server's
 * room-voice connection, where Whisper hears it, the local model answers (with Ghost's
 * server tools) and Piper speaks; the reply comes back as 16 kHz audio and is played here.
 * Turn-taking is local: talk, pause, Ghost answers, then it listens again.
 */
class UnpluggedVoice(private val ctx: Context, private val base: String, private val key: String,
                     private val onEnded: () -> Unit) {
    companion object { private const val RATE = 16_000 }

    private var ws: WebSocket? = null
    private var rec: AudioRecord? = null
    private var track: AudioTrack? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private val playQ = LinkedBlockingQueue<ByteArray>()
    private val jobs = java.util.concurrent.CopyOnWriteArrayList<Job>()
    private val turn = UnpluggedTurn()
    @Volatile private var recording = false
    @Volatile private var ended = false
    @Volatile private var audioStarted = false
    @Volatile private var lastPlayed = 0L
    @Volatile var muted = false

    fun start(scope: CoroutineScope) {
        val req = Request.Builder()
            .url(base.replaceFirst("http", "ws") + "/api/v1/room-voice?continuous=true")
            .header("Authorization", "Bearer $key").build()
        Bus.post(Bus.Event.Voice("connecting"))
        ws = ServerApi.HTTP.newWebSocket(req, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                try { onEvent(JSONObject(text), scope) } catch (_: Exception) { }
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (!ended) playQ.offer(bytes.toByteArray())
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!ended) Bus.post(Bus.Event.Status("Unplugged voice couldn't reach Ghost Server: ${t.message ?: t.javaClass.simpleName}"))
                stop()
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!ended && code != 1000 && reason.isNotBlank()) Bus.post(Bus.Event.Status("Unplugged voice: $reason"))
                stop()
            }
        })
    }

    private fun onEvent(m: JSONObject, scope: CoroutineScope) {
        if (ended) return
        when (m.optString("type")) {
            "ready" -> {
                if (!audioStarted) { audioStarted = true; startAudio(scope)
                    Bus.post(Bus.Event.Status("Ghost is unplugged — listening, thinking and speaking on the AI PC.")) }
                turn.reset(System.currentTimeMillis())
                recording = true
                Bus.post(Bus.Event.Voice("listening"))
            }
            "thinking" -> Bus.post(Bus.Event.Voice("thinking"))
            "speaking" -> Bus.post(Bus.Event.Voice("speaking"))
            "done" -> jobs += scope.launch {
                // let the reply finish playing before listening (or hanging up)
                delay(300)
                while (!ended && (playQ.isNotEmpty() || System.currentTimeMillis() - lastPlayed < 400)) delay(100)
                if (ended) return@launch
                if (m.optBoolean("follow_up")) ws?.send("{\"type\":\"start\"}") else stop()
            }
            "error" -> { Bus.post(Bus.Event.Status(m.optString("message", "Unplugged voice stopped."))); stop() }
        }
    }

    private fun startAudio(scope: CoroutineScope) {
        val inMin = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val r = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(inMin, 3200) * 2)
        } catch (e: SecurityException) { Bus.post(Bus.Event.Status("Ghost needs the microphone.")); stop(); return }
        rec = r
        if (AcousticEchoCanceler.isAvailable()) aec = AcousticEchoCanceler.create(r.audioSessionId)?.also { it.enabled = true }
        if (NoiseSuppressor.isAvailable()) ns = NoiseSuppressor.create(r.audioSessionId)?.also { it.enabled = true }
        val outMin = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(outMin, RATE)).setTransferMode(AudioTrack.MODE_STREAM).build()
        track = t
        t.play()
        // microphone → server, 100 ms blocks, only while it's our turn to listen
        jobs += scope.launch {
            val buf = ByteArray(3200)
            r.startRecording()
            while (isActive && !ended) {
                val n = r.read(buf, 0, buf.size)
                if (n <= 0) continue
                if (!recording) continue
                if (muted) java.util.Arrays.fill(buf, 0, n, 0.toByte())
                val level = rms(buf, n)
                Bus.post(Bus.Event.Level(level))
                ws?.send(buf.toByteString(0, n))
                if (turn.feed(if (muted) 0f else level, System.currentTimeMillis())) {
                    recording = false
                    ws?.send("{\"type\":\"stop\"}")
                }
            }
        }
        // server → speaker
        jobs += scope.launch {
            while (isActive && !ended) {
                val pcm = playQ.poll(200, TimeUnit.MILLISECONDS) ?: continue
                var off = 0
                while (off < pcm.size && !ended) {
                    val w = t.write(pcm, off, pcm.size - off)
                    if (w <= 0) break
                    off += w
                }
                Bus.post(Bus.Event.Level(rms(pcm, pcm.size)))
                lastPlayed = System.currentTimeMillis()
            }
        }
    }

    private fun rms(b: ByteArray, n: Int): Float {
        var sum = 0.0; var count = 0; var i = 0
        while (i + 1 < n) {
            val s = ((b[i + 1].toInt() shl 8) or (b[i].toInt() and 0xff)).toShort().toDouble()
            sum += s * s; count++; i += 2
        }
        return if (count == 0) 0f else (sqrt(sum / count) / 4000.0).toFloat().coerceIn(0f, 1f)
    }

    @Synchronized
    fun stop() {
        if (ended) return
        ended = true
        recording = false
        jobs.forEach { it.cancel() }
        try { ws?.close(1000, "bye") } catch (_: Exception) { }
        try { rec?.stop() } catch (_: Exception) { }
        rec?.release(); rec = null
        aec?.release(); ns?.release()
        try { track?.stop() } catch (_: Exception) { }
        track?.release(); track = null
        playQ.clear()
        Bus.post(Bus.Event.Voice("idle"))
        onEnded()
    }
}
