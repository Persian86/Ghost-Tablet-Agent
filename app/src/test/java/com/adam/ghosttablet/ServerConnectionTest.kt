package com.adam.ghosttablet

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import okhttp3.*
import okio.ByteString
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ServerConnectionTest {
    @Test fun handshakeAuthenticationFailuresUseApprovalAndRevocationPolicy()=runTest {
        for ((http,expected) in listOf(401 to 4401,403 to 4403)) {
            val attempts=mutableListOf<Attempt>();val codes=mutableListOf<Int>();val delays=mutableListOf<Long>()
            val c=ServerConnection(backgroundScope,{l->Socket().also{attempts+=Attempt(l,it)}},{},{_,_->},{},{codes+=it;it!=4401},retrying={delays+=it},random={.5})
            c.restart();runCurrent();val attempt=attempts.last()
            val response=Response.Builder().request(attempt.socket.request()).protocol(Protocol.HTTP_1_1).code(http).message("Denied").build()
            attempt.listener.onFailure(attempt.socket,RuntimeException("handshake"),response);runCurrent()
            assertEquals(listOf(expected),codes)
            assertEquals(if(http==403)listOf(30000L) else emptyList<Long>(),delays)
            c.stop()
        }
    }
    @Test fun connectingNotificationsBelongOnlyToTheCurrentAttempt()=runTest {
        val attempts=mutableListOf<Attempt>();var connecting=0
        val c=ServerConnection(backgroundScope,{l->Socket().also{attempts+=Attempt(l,it)}},{},{_,_->},{},{true},connecting={connecting++},random={.5})
        c.restart();runCurrent();val old=attempts.last();c.restart();runCurrent()
        assertEquals(2,connecting);old.fail();runCurrent();assertEquals(2,connecting)
        c.stop();advanceTimeBy(60000);runCurrent();assertEquals(2,connecting)
    }
    private class Socket:WebSocket {
        var cancelled=false
        override fun request()=Request.Builder().url("https://ghost.local").build()
        override fun queueSize()=0L
        override fun send(text:String)=true
        override fun send(bytes:ByteString)=true
        override fun close(code:Int,reason:String?)=true
        override fun cancel(){cancelled=true}
    }
    private data class Attempt(val listener:WebSocketListener,val socket:Socket){
        fun open()=listener.onOpen(socket,Response.Builder().request(socket.request()).protocol(Protocol.HTTP_1_1).code(101).message("Switching").build())
        fun fail()=listener.onFailure(socket,RuntimeException("offline"),null)
        fun close(code:Int)=listener.onClosed(socket,code,"")
    }
    @Test fun handoffRejectsStaleOpenMessageAndClose()=runTest {
        val attempts=mutableListOf<Attempt>();val messages=mutableListOf<String>();var opens=0;var downs=0
        val c=ServerConnection(backgroundScope,{l->Socket().also{attempts+=Attempt(l,it)}},{opens++},{_,t->messages+=t},{downs++},{true},now={testScheduler.currentTime},random={.5})
        c.restart();runCurrent();val old=attempts.last();old.open()
        c.restart();runCurrent();val fresh=attempts.last();val before=downs
        old.open();old.listener.onMessage(old.socket,"stale");old.close(4401)
        fresh.open();fresh.listener.onMessage(fresh.socket,"current")
        assertEquals(2,opens);assertEquals(listOf("current"),messages);assertEquals(before,downs);assertTrue(old.socket.cancelled)
        c.stop();runCurrent();assertTrue(fresh.socket.cancelled)
    }
    @Test fun synchronousConnectFailureRetriesAndStopInterruptsBackoff()=runTest {
        var calls=0;val delays=mutableListOf<Long>()
        val c=ServerConnection(backgroundScope,{calls++;throw RuntimeException("offline")},{},{_,_->},{},{true},retrying={delays+=it},random={.5})
        c.restart();runCurrent();assertEquals(1,calls);assertEquals(listOf(1000L),delays)
        advanceTimeBy(1000);runCurrent();assertEquals(2,calls)
        c.stop();advanceTimeBy(60_000);runCurrent();assertEquals(2,calls)
    }
    @Test fun approvalWaitsAndRevocationDoesNotRetry()=runTest {
        val attempts=mutableListOf<Attempt>();val delays=mutableListOf<Long>();val codes=mutableListOf<Int>()
        val c=ServerConnection(backgroundScope,{l->Socket().also{attempts+=Attempt(l,it)}},{},{_,_->},{},{codes+=it;it!=4401},retrying={delays+=it},random={.5})
        c.restart();runCurrent();attempts.last().close(4403);runCurrent()
        assertEquals(listOf(30_000L),delays)
        advanceTimeBy(30_000);runCurrent();assertEquals(2,attempts.size)
        attempts.last().close(4401);runCurrent();advanceTimeBy(60_000);runCurrent()
        assertEquals(listOf(4403,4401),codes);assertEquals(2,attempts.size);c.stop()
    }
    @Test fun flappingConnectionsBackOffButStableConnectionResets()=runTest {
        val attempts=mutableListOf<Attempt>();val delays=mutableListOf<Long>()
        val c=ServerConnection(backgroundScope,{l->Socket().also{attempts+=Attempt(l,it)}},{},{_,_->},{},{true},retrying={delays+=it},now={testScheduler.currentTime},random={.5})
        c.restart();runCurrent();attempts.last().open();attempts.last().fail();runCurrent()
        advanceTimeBy(1000);runCurrent();attempts.last().open();attempts.last().fail();runCurrent()
        advanceTimeBy(2000);runCurrent();attempts.last().open();advanceTimeBy(15_000);attempts.last().fail();runCurrent()
        assertEquals(listOf(1000L,2000L,1000L),delays);c.stop()
    }
    @Test fun restartCancelsPendingConnectWithoutOpeningOldSocket()=runTest {
        var created=0
        val c=ServerConnection(backgroundScope,{delay(5000);created++;Socket()},{},{_,_->},{},{true})
        c.restart();runCurrent();advanceTimeBy(1000);c.restart();runCurrent()
        advanceTimeBy(4000);runCurrent();assertEquals(0,created)
        advanceTimeBy(1000);runCurrent();assertEquals(1,created);c.stop()
    }
    @Test fun badMessageAndDuplicateTerminalCallbacksDoNotBreakOwnership()=runTest {
        val attempts=mutableListOf<Attempt>();val messages=mutableListOf<String>();var closed=0
        val c=ServerConnection(backgroundScope,{l->Socket().also{attempts+=Attempt(l,it)}},{},{_,t->if(t=="bad")error("invalid");messages+=t},{},{closed++;true},random={.5})
        c.restart();runCurrent();val a=attempts.last();a.open()
        a.listener.onMessage(a.socket,"bad");a.listener.onMessage(a.socket,"good")
        a.listener.onClosing(a.socket,1000,"");a.close(1000);a.fail();runCurrent()
        assertEquals(listOf("good"),messages);assertEquals(1,closed);c.stop()
    }
}
