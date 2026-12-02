package com.adam.ghosttablet

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import okhttp3.Request
import okhttp3.WebSocket
import okio.ByteString
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WakeClaimTest {
    private class FakeSocket(val ok: Boolean = true) : WebSocket {
        val sent = mutableListOf<String>()
        override fun request(): Request = Request.Builder().url("http://localhost/").build()
        override fun queueSize() = 0L
        override fun send(text: String): Boolean { sent += text; return ok }
        override fun send(bytes: ByteString) = ok
        override fun close(code: Int, reason: String?) = true
        override fun cancel() {}
    }

    @Test fun answersWhenTheServerCantBeAsked() = runBlocking {
        assertTrue(WakeClaim.mine(null, 12f))
        assertTrue(WakeClaim.mine(FakeSocket(ok = false), 12f))
        assertTrue("no reply in time: answer anyway", WakeClaim.mine(FakeSocket(), 12f, waitMs = 50))
    }

    @Test fun followsTheServersDecision() = runBlocking {
        for (go in listOf(true, false)) {
            val socket = FakeSocket()
            val claim = async { WakeClaim.mine(socket, 21.5f, waitMs = 2_000) }
            while (socket.sent.isEmpty()) yield()
            val sent = JSONObject(socket.sent.single())
            assertEquals("wake_claim", sent.getString("type"))
            assertEquals(21.5, sent.getDouble("score"), .01)
            WakeClaim.result(JSONObject().put("type", "wake_result").put("id", sent.getString("id")).put("go", go))
            assertEquals(go, claim.await())
        }
    }
}
