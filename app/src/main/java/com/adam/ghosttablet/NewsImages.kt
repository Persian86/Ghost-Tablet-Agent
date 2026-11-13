package com.adam.ghosttablet

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.ImageView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.URI
import javax.net.ssl.HttpsURLConnection

/** Publisher pictures use system HTTPS trust and never carry the Ghost server key. */
internal object NewsImages {
    private val slots=Semaphore(2)
    private val cache=object:LruCache<String,Bitmap>(8*1024*1024) {
        override fun sizeOf(key:String,value:Bitmap)=value.byteCount
    }
    fun load(owner:LifecycleOwner,url:String,view:ImageView) {
        if(!NewsImagePolicy.allowed(url))return
        view.tag=url
        cache.get(url)?.let {view.imageTintList=null;view.setImageBitmap(it);return}
        owner.lifecycleScope.launch {
            val bitmap=withContext(Dispatchers.IO) { slots.withPermit {cache.get(url) ?: fetch(url)?.also {cache.put(url,it)}} }
            if(bitmap!=null && view.tag==url) {
                view.imageTintList=null;view.setImageBitmap(bitmap)
            }
        }
    }
    private fun fetch(url:String,redirects:Int=0):Bitmap? {
        var connection:HttpsURLConnection?=null
        return try {
            connection=URI(url).toURL().openConnection() as HttpsURLConnection
            connection.connectTimeout=6000;connection.readTimeout=6000
            connection.instanceFollowRedirects=false
            val status=connection.responseCode
            if(status in listOf(301,302,303,307,308) && redirects<2) {
                val next=URI(url).resolve(connection.getHeaderField("Location") ?: return null).toString()
                connection.disconnect();connection=null
                return if(NewsImagePolicy.allowed(next))fetch(next,redirects+1) else null
            }
            if(status!=200 || !connection.contentType.orEmpty().startsWith("image/") || connection.contentLengthLong>NewsImagePolicy.MAX_BYTES)return null
            val bytes=connection.inputStream.use {input ->
                val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
                while(out.size()<=NewsImagePolicy.MAX_BYTES) {
                    val n=input.read(buffer,0,minOf(buffer.size,NewsImagePolicy.MAX_BYTES+1-out.size()))
                    if(n<0)break
                    out.write(buffer,0,n)
                }
                out.toByteArray()
            }
            if(bytes.size>NewsImagePolicy.MAX_BYTES)return null
            val bounds=BitmapFactory.Options().apply {inJustDecodeBounds=true}
            BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
            if(bounds.outWidth<=0 || bounds.outHeight<=0 || bounds.outWidth.toLong()*bounds.outHeight>40_000_000)return null
            val options=BitmapFactory.Options().apply {
                inSampleSize=NewsImagePolicy.sample(bounds.outWidth,bounds.outHeight)
                inPreferredConfig=Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
        } catch(_:Exception) {null} finally {connection?.disconnect()}
    }
}

