package com.adam.ghosttablet

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Only the foreground hub and the owning live tool call can prepare a player. */
internal object MarqueeVoiceBridge {
    private val ui=Handler(Looper.getMainLooper())
    @Volatile private var host:((Request)->Unit)?=null
    @Volatile private var cancelHost:((List<String>)->Unit)?=null
    class Request(val args:JSONObject,val owner:LiveSession,val hostOwner:(Request)->Unit) {
        val token=args.optString("voice_call_id")
        private val done=AtomicBoolean(false)
        val latch=CountDownLatch(1)
        @Volatile var result=JSONObject().put("ok",false).put("error","The player request timed out.")
        fun valid()=!done.get() && host===hostOwner && owner.mediaCallActive(token)
        fun finish(value:JSONObject){if(done.compareAndSet(false,true)){result=value;latch.countDown()}}
        fun fail(text:String)=finish(JSONObject().put("ok",false).put("error",text))
    }
    fun attach(handler:(Request)->Unit,cancel:(List<String>)->Unit){host=handler;cancelHost=cancel}
    fun detach(){host=null;cancelHost=null}
    fun cancel(tokens:List<String>){ui.post {cancelHost?.invoke(tokens)}}
    fun call(args:JSONObject):String {
        if(Looper.myLooper()==Looper.getMainLooper())return failure("Player requests must run off the UI thread.")
        val owner=LiveSession.current ?: return failure("Start voice in the tablet's Ghost screen first.")
        val token=args.optString("voice_call_id")
        if(!owner.ownsMediaToken(token))return failure("This voice request has ended.")
        if(args.optString("action")=="cancel") {cancel(listOf(token));return JSONObject().put("ok",true).toString()}
        val target=host ?: return failure("Open Ghost on this tablet and sign into its Marquee page first.")
        val request=Request(args,owner,target)
        ui.post {if(request.valid())target(request) else request.fail("This voice request has ended.")}
        try {request.latch.await(if(args.optString("action")=="prepare")11 else 4,TimeUnit.SECONDS)}
        catch(_:InterruptedException){Thread.currentThread().interrupt()}
        if(request.latch.count>0){request.fail("Marquee isn't ready. Open its page, sign in, and try again.");cancel(listOf(token))}
        return request.result.toString()
    }
    private fun failure(text:String)=JSONObject().put("ok",false).put("error",text).toString()
}
