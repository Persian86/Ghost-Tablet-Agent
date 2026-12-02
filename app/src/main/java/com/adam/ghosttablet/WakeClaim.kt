package com.adam.ghosttablet

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.WebSocket
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * One answer per "Hey Ghost": tell Ghost Server how clearly this device heard it, and answer only
 * if it heard it best. Fails open, so Ghost always answers when the server can't be asked.
 */
internal object WakeClaim {
    private const val WAIT_MS = 700L
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    suspend fun mine(socket: WebSocket?, score: Float, waitMs: Long = WAIT_MS): Boolean {
        if (socket == null) return true
        val id = "w" + System.nanoTime()
        val answer = CompletableDeferred<Boolean>()
        pending[id] = answer
        return try {
            val sent = socket.send(JSONObject().put("type", "wake_claim").put("id", id).put("score", score.toDouble()).toString())
            if (!sent) true else withTimeoutOrNull(waitMs) { answer.await() } ?: true
        } finally { pending.remove(id) }
    }

    fun result(msg: JSONObject) {
        pending.remove(msg.optString("id"))?.complete(msg.optBoolean("go", true))
    }
}
