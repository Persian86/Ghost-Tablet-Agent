package com.adam.ghosttablet

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig

/**
 * "Hey Ghost" on the phone. Same engine, model and tuning as Ghost Desktop:
 * the sherpa-onnx keyword spotter with the 3.3M-parameter GigaSpeech zipformer
 * (int8, ~5 MB, bundled in assets/kws). It runs fully on the phone: nothing is
 * sent anywhere until the phrase is heard and a Gemini Live session starts.
 *
 * Phrases (assets/kws/keywords.txt): "Hey Ghost", "OK Ghost", "Okay Ghost", "Hi Ghost".
 * With "Just 'Ghost'" on (keywords_plus_ghost.txt), the bare word "Ghost" too.
 * Said on its own it is mostly heard as "host" or "most": see [WakePause].
 * That's quicker, but it can also fire on "ghost" in conversation or on TV, or
 * on sound-alikes such as "go st(raight)".
 * How many guesses it keeps while it decides matters most in a room with an echo, where "ghost"
 * sounds like "goes" or "guest": see tools/wake/README.md for the measurements. Low/High select separate
 * per-phrase keyword assets; the setting changes detection, not speaker identity.
 */
class WakeWord(
    private val ctx: Context,
    private val onSilenced: () -> Unit = {},
    private val onWake: (String) -> Unit,
) {
    companion object {
        private const val RATE = 16_000
        private const val DIR = "kws"
        private const val STEM = "epoch-12-avg-2-chunk-16-left-64.int8.onnx"
        private var spotter: KeywordSpotter? = null
        private var spotterFile = ""
        @Volatile var lastError: String? = null
            private set

        /** Loaded once and kept: building the model takes ~0.5 s. */
        @Synchronized
        private fun spotter(ctx: Context): KeywordSpotter? {
            val file = WakeSensitivity.file(Prefs.bareGhost(ctx),Prefs.wakeSensitivity(ctx))
            if (spotterFile == file) spotter?.let { return it }
            spotter?.release(); spotter = null
            return try {
                val model = OnlineModelConfig().apply {
                    transducer = OnlineTransducerModelConfig().apply {
                        encoder = "$DIR/encoder-$STEM"
                        decoder = "$DIR/decoder-$STEM"
                        joiner = "$DIR/joiner-$STEM"
                    }
                    tokens = "$DIR/tokens.txt"
                    numThreads = 1
                    provider = "cpu"
                }
                val config = KeywordSpotterConfig().apply {
                    featConfig = FeatureConfig().apply { sampleRate = RATE; featureDim = 80 }
                    modelConfig = model
                    keywordsFile = file
                    keywordsScore = 1.0f
                    keywordsThreshold = 0.25f
                    maxActivePaths = WakeSensitivity.paths(Prefs.wakeSensitivity(ctx))
                    numTrailingBlanks = 1
                }
                KeywordSpotter(ctx.applicationContext.assets, config).also { spotter = it; spotterFile = file; lastError = null }
            } catch (e: Throwable) {
                // e.g. UnsatisfiedLinkError on an x86 emulator: the bundled engine is ARM only
                lastError = "${e.javaClass.simpleName}: ${e.message}"
                null
            }
        }
    }

    @Volatile private var running = false
    @Volatile private var thread: Thread? = null
    private var recorder: AudioRecord? = null

    val isRunning get() = running
    val isStopping get()=thread?.isAlive==true && !running

    /** Starts listening. Returns false (with [lastError] set) if it can't. */
    @SuppressLint("MissingPermission")   // the service checks RECORD_AUDIO first
    fun start(): Boolean {
        if (running) return true
        if(thread?.isAlive==true){lastError="The wake listener is still stopping";return false}
        val kws = spotter(ctx) ?: return false
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, RATE * 2 * 2))      // two seconds: nothing is lost while the screen is busy
        } catch (e: Exception) {
            lastError = "microphone: ${e.message}"; return false
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release(); lastError = "microphone is busy or not allowed"; return false
        }
        try { rec.startRecording() } catch (e: Exception) {
            rec.release(); lastError = "microphone: ${e.message}"; return false
        }
        if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            rec.release(); lastError = "Android didn't let Ghost use the microphone"; return false
        }
        recorder = rec
        running = true
        thread = Thread({ loop(kws, rec) }, "ghost-wake").apply { isDaemon = true; start() }
        return true
    }

    private fun loop(kws: KeywordSpotter, rec: AudioRecord) {
        var stream: OnlineStream? = null
        val pcm = ShortArray(1600)           // 100 ms
        val samples = FloatArray(1600)
        var heardAnything = false
        // Hearing "Hey Ghost" comes before drawing.
        try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) } catch (_: Exception) { }
        var floor = -50f                      // this mic's background noise, dBFS (tracks down fast, up slowly)
        val recent = FloatArray(12) { -90f }  // the last 1.2 s of loudness
        var at = 0
        val pause = WakePause()
        var blocks = 0
        try {
            stream=kws.createStream("")
            while (running) {
                val n = rec.read(pcm, 0, pcm.size)
                if (n <= 0) { if (n < 0) break else continue }
                for (i in 0 until n) {
                    if (pcm[i].toInt() != 0) heardAnything = true
                    samples[i] = pcm[i] / 32768f
                }
                // Android feeds pure silence (all zeros) to a service it won't let use the mic,
                // e.g. right after a reboot. Real microphones are never exactly zero for 3 s.
                if (!heardAnything && ++blocks >= 30) {
                    lastError = "Android is blocking the microphone until Ghost is opened"
                    running = false
                    onSilenced()
                    break
                }
                var sum = 0.0
                for (i in 0 until n) sum += samples[i] * samples[i]
                val db = (10 * kotlin.math.log10((sum / n).coerceAtLeast(1e-10))).toFloat()
                floor = if (db < floor) db else floor + .02f
                recent[at++ % recent.size] = db
                var alone = pause.next(db)
                if (capturing) synchronized(captured) {
                    if (capturing && captured.size() < RATE * 2 * 5) for (i in 0 until n) {
                        captured.write(pcm[i].toInt() and 0xff); captured.write(pcm[i].toInt() shr 8 and 0xff)
                    }
                }
                val s = stream ?: break
                fun fire(word: String) {
                    pause.clear()
                    var peak = -90f; for (v in recent) if (v > peak) peak = v
                    lastScore = (peak - floor).coerceIn(0f, 90f)
                    synchronized(captured) { captured.reset(); capturing = true }
                    if (running) onWake(word.replace('_', ' ').lowercase())
                }
                s.acceptWaveform(if (n == samples.size) samples else samples.copyOf(n), RATE)
                while (kws.isReady(s)) {
                    kws.decode(s)
                    val word = kws.getResult(s).keyword
                    if (word == WakePause.ALIKE) { kws.reset(s); pause.alike(); continue }
                    if (word.isNotEmpty()) {
                        alone = false
                        kws.reset(s)
                        // fresh stream so leftover audio can't double-trigger
                        s.release()
                        stream = kws.createStream("")
                        fire(word)
                        break
                    }
                }
                if (alone) fire("GHOST")
            }
        } catch (e: Throwable) {
            lastError = "${e.javaClass.simpleName}: ${e.message}"
        } finally {
            stream?.release()
            try {rec.stop()}catch(_:Exception){}
            rec.release()
            if(recorder===rec){recorder=null;running=false;thread=null}
        }
    }

    /** How clearly the last "Hey Ghost" was heard: speech peak above this mic's background noise, dB. */
    @Volatile var lastScore = 0f
        private set
    private val captured = java.io.ByteArrayOutputStream()
    @Volatile private var capturing = false

    /** What was said after the wake word while the server picked which device answers. */
    fun takeCapture(): ByteArray = synchronized(captured) { capturing = false; captured.toByteArray().also { captured.reset() } }
    fun dropCapture() { synchronized(captured) { capturing = false; captured.reset() } }

    fun stop() {
        running = false
        try { recorder?.stop() } catch (_: Exception) { }
        if (Thread.currentThread() !== thread) thread?.join(500)
        // Keep ownership until a slow native decode finishes; don't release its model underneath it.
        if(thread?.isAlive==true)return
        recorder?.release();recorder=null;thread=null
    }
}
