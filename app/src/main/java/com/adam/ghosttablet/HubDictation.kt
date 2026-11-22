package com.adam.ghosttablet

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Voice typing for notes and the shopping list: Android's own speech recogniser
 * fills the text box as you talk. "Hey Ghost" pauses while it listens (the two
 * can't share the microphone) and comes back when it stops.
 */
internal class HubDictation(private val ctx: Context,
                            private val partial: (String) -> Unit,
                            private val done: (String?, String?) -> Unit) {
    private var recogniser: SpeechRecognizer? = null

    fun start(): Boolean {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) { done(null, "Voice typing isn't available on this tablet."); return false }
        stop()
        active = true
        GhostService.syncWake(ctx)                     // release the wake-word microphone first
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        recogniser = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onPartialResults(b: Bundle?) { first(b)?.let(partial) }
            override fun onResults(b: Bundle?) { finish(first(b), null) }
            override fun onError(error: Int) {
                finish(null, when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I didn't catch that — tap the mic and try again."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Ghost needs the microphone permission for voice typing."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Voice typing needs the internet right now."
                    else -> "Voice typing stopped (error $error)."
                })
            }
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-AU")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L))
        return true
    }

    private fun first(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }

    private fun finish(text: String?, error: String?) { stop(); done(text, error) }

    fun stop() {
        recogniser?.let { try { it.cancel(); it.destroy() } catch (_: Exception) {} }
        recogniser = null
        if (active) { active = false; GhostService.syncWake(ctx) }   // "Hey Ghost" listens again
    }

    companion object {
        /** True while voice typing has the microphone (GhostService pauses the wake word). */
        @Volatile var active = false
    }
}
