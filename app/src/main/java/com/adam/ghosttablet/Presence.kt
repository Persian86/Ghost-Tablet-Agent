package com.adam.ghosttablet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/**
 * Notices someone walking up to the hub, using the front camera at low resolution.
 *
 * Spotting a face happens here on the tablet (ML Kit, offline, nothing leaves the
 * tablet). Only when Visual ID is on does it send one small cropped photo of the
 * face to Ghost Server, which works out who it is. That happens at most every few
 * seconds, and photos are never stored.
 *
 * Runs only while the hub screen is open; it stops when you open the console (which
 * has its own camera) or leave the app.
 */
class Presence(
    private val owner: LifecycleOwner,
    private val ctx: Context,
    private val onArrive: () -> Unit,              // main thread: someone just stepped up
    private val onFace: (ByteArray) -> Unit,       // worker thread: a cropped face to identify
    private val onPresenceChanged:(Boolean?)->Unit = {},
) {
    private val worker = Executors.newSingleThreadExecutor()
    private val room=RoomPresenceFilter()
    @Volatile private var runId=0
    @Volatile private var closed=false
    @Volatile private var starting=false
    @Volatile private var lastValidFrame= -1L
    private var delivered:RoomPresenceFilter.State?=null
    val fresh:Boolean get()=running && lastValidFrame>=0 &&
        android.os.SystemClock.elapsedRealtime()-lastValidFrame<=RoomPresenceFilter.STALE_MS
    private var provider: ProcessCameraProvider? = null
    private var useCase: ImageAnalysis? = null
    private val detector = FaceDetection.getClient(FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
        .setMinFaceSize(0.1f)
        .build())
    @Volatile private var lastCheck = 0L
    @Volatile private var lastSeen = 0L
    @Volatile private var lastSent = 0L
    @Volatile var recognise = true
    /** Whether the last face sent was matched. Until it is, look again sooner, but not for ever. */
    @Volatile var known = false
    @Volatile private var tries = 0
    @Volatile var running = false
        private set

    fun start(onError: (String) -> Unit = {}) {
        if (running || starting || closed) return
        starting=true
        val ticket=++runId
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            if(closed || ticket!=runId)return@addListener
            try {
                val p = future.get()
                provider = p
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder()
                        .setResolutionStrategy(ResolutionStrategy(Size(1280, 960),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(worker) { img ->
                    if(closed || ticket!=runId) { img.close();return@setAnalyzer }
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastCheck < 700) { img.close(); return@setAnalyzer }
                    lastCheck = now
                    val bitmap=try { img.toBitmap() } catch(_:Exception) { null }
                    val rotation=img.imageInfo.rotationDegrees
                    img.close()
                    if(bitmap!=null) {
                        val frame=try { upright(bitmap,rotation) } catch(_:Exception) { bitmap.recycle();null }
                        if(frame!=null) {
                            if(frame!==bitmap)bitmap.recycle()
                            try { look(frame,ticket) } finally { frame.recycle() }
                        }
                    }
                }
                useCase = analysis
                p.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
                running = true
                starting=false
            } catch (e: Exception) {
                running = false;starting=false;lastValidFrame= -1
                onPresenceChanged(null)
                onError("Presence camera couldn't start: ${e.message ?: e.javaClass.simpleName}")
            }
        }, ContextCompat.getMainExecutor(ctx))
    }

    fun stop() {
        runId++;running = false;starting=false;lastValidFrame= -1;room.reset();delivered=null
        // only our own feed: the console and "Add a person" have their own cameras
        try { useCase?.clearAnalyzer();useCase?.let { provider?.unbind(it) } } catch (_: Exception) { }
        useCase = null
    }

    fun close() {
        if(closed)return
        closed=true;stop()
        detector.close();worker.shutdown()
    }

    private fun post(ticket:Int,action:()->Unit) {
        ContextCompat.getMainExecutor(ctx).execute { if(!closed && running && ticket==runId)action() }
    }
    private fun look(frame: Bitmap,ticket:Int) {
        val faces=try { Tasks.await(detector.process(InputImage.fromBitmap(frame,0))) }
        catch(_:Exception) { room.reset();lastValidFrame= -1;delivered=null;post(ticket){onPresenceChanged(null)};return }
        if(closed || ticket!=runId)return
        val now=android.os.SystemClock.elapsedRealtime();lastValidFrame=now
        val state=room.observe(faces.isNotEmpty(),now)
        if(state!=delivered) { delivered=state;post(ticket){onPresenceChanged(state.present)} }
        val face=faces.maxByOrNull { it.boundingBox.width()*it.boundingBox.height() } ?: return
        if(now-lastSeen>20_000){known=false;tries=0;post(ticket){onArrive()}}
        lastSeen=now
        if(recognise && now-lastSent>if(!known && tries<8)1_500 else 6_000) {
            lastSent=now;tries=if(known)0 else tries+1
            crop(frame,face.boundingBox)?.let { if(!closed && ticket==runId)onFace(it) }
        }
    }

    /** The face with some room around it, as a JPEG no bigger than 480 px. */
    private fun crop(src: Bitmap, box: Rect): ByteArray? {
        val pad = (max(box.width(), box.height()) * 0.45f).toInt()
        val l = max(0, box.left - pad); val t = max(0, box.top - pad)
        val r = min(src.width, box.right + pad); val b = min(src.height, box.bottom + pad)
        if (r - l < 48 || b - t < 48) return null
        val crop=Bitmap.createBitmap(src,l,t,r-l,b-t)
        val scale=480f/max(crop.width,crop.height)
        val bmp=if(scale<1f)Bitmap.createScaledBitmap(crop,(crop.width*scale).toInt(),(crop.height*scale).toInt(),true) else crop
        return try {
            val out=ByteArrayOutputStream();bmp.compress(Bitmap.CompressFormat.JPEG,88,out);out.toByteArray()
        } finally {
            if(bmp!==src)bmp.recycle()
            if(crop!==src && crop!==bmp)crop.recycle()
        }
    }

    companion object {
        fun upright(src: Bitmap, rotation: Int): Bitmap =
            if (rotation == 0) src else Bitmap.createBitmap(src, 0, 0, src.width, src.height,
                Matrix().apply { postRotate(rotation.toFloat()) }, true)
    }
}
