package com.adam.ghosttablet

import kotlinx.coroutines.*
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import kotlin.math.min

/** Owns one server socket at a time. Never retries or replays conversation/tool messages. */
internal class ServerConnection(
    private val scope:CoroutineScope,
    private val connect:suspend(WebSocketListener)->WebSocket,
    private val opened:(WebSocket)->Unit,
    private val message:(WebSocket,String)->Unit,
    private val disconnected:()->Unit,
    private val closed:(Int)->Boolean,
    private val retrying:(Long)->Unit={},
    private val connecting:()->Unit={},
    private val now:()->Long={System.nanoTime()/1_000_000},
    private val random:()->Double={Math.random()},
    private val wait:suspend(Long)->Unit={delay(it)}
) {
    private var generation=0L
    private var job:Job?=null
    private var socket:WebSocket?=null
    private var active:CompletableDeferred<Int>?=null
    @Synchronized fun restart(){
        generation++
        job?.cancel();socket?.cancel();socket=null;active=null
        disconnected()
        val owner=generation
        job=scope.launch {run(owner)}
    }
    @Synchronized fun disconnect(){socket?.cancel()}
    @Synchronized fun stop(){
        generation++;job?.cancel();job=null;socket?.cancel();socket=null;active=null
        disconnected()
    }
    private fun current(owner:Long,done:CompletableDeferred<Int>)=
        owner==generation && active===done && !done.isCompleted
    private suspend fun run(owner:Long){
        var failures=0
        while(currentCoroutineContext().isActive){
            val done=CompletableDeferred<Int>()
            var mine:WebSocket?=null
            var openedAt:Long?=null
            synchronized(this){if(owner!=generation)return;active=done}
            val listener=object:WebSocketListener(){
                override fun onOpen(ws:WebSocket,response:Response){synchronized(this@ServerConnection){
                    if(!current(owner,done)){ws.cancel();return}
                    try{opened(ws);openedAt=now()}catch(_:Exception){done.complete(-1);ws.cancel()}
                }}
                override fun onMessage(ws:WebSocket,text:String){synchronized(this@ServerConnection){
                    if(current(owner,done))try{message(ws,text)}catch(_:Exception){
                        // A malformed server message must not kill the socket callback thread.
                    }
                }}
                override fun onClosing(ws:WebSocket,code:Int,reason:String){
                    ws.close(code,reason)
                    synchronized(this@ServerConnection){if(current(owner,done))done.complete(code)}
                }
                override fun onClosed(ws:WebSocket,code:Int,reason:String){synchronized(this@ServerConnection){
                    if(current(owner,done))done.complete(code)
                }}
                override fun onFailure(ws:WebSocket,t:Throwable,response:Response?){synchronized(this@ServerConnection){
                    if(current(owner,done))done.complete(when(response?.code){401->4401;403->4403;else->-1})
                }}
            }
            val code=try{
                currentCoroutineContext().ensureActive()
                synchronized(this){if(owner!=generation)return;connecting()}
                mine=connect(listener)
                synchronized(this){
                    if(owner==generation && active===done)socket=mine else mine?.cancel()
                }
                done.await()
            }catch(e:CancellationException){throw e}
            catch(_:Exception){-1}
            finally{
                mine?.cancel()
                synchronized(this){
                    if(owner==generation && active===done){socket=null;active=null;disconnected()}
                }
            }
            val retry=synchronized(this){if(owner!=generation)return;closed(code)}
            if(!retry)return
            if(openedAt?.let {now()-it>=15_000}==true)failures=0
            val delayMs=if(code==4403)30_000L else {
                val base=min(30_000L,1000L shl min(failures,5))
                (base*(.8+random().coerceIn(0.0,1.0)*.4)).toLong().coerceIn(800,30_000)
            }
            failures=min(failures+1,5)
            synchronized(this){if(owner!=generation)return;retrying(delayMs)}
            wait(delayMs)
        }
    }
}
