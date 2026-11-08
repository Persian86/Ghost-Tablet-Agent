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
) {
    private val worker = Executors.newSingleThreadExecutor()
    private var provider: ProcessCameraProvider? = null
    private var useCase: ImageAnalysis? = null
    private val detector = FaceDetection.getClient(FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
        .setMinFaceSize(0.15f)
        .build())
    @Volatile private var lastCheck = 0L
    @Volatile private var lastSeen = 0L
    @Volatile private var lastSent = 0L
    @Volatile var recognise = true
    @Volatile var running = false
        private set

    fun start(onError: (String) -> Unit = {}) {
        if (running) return
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            try {
                val p = future.get()
                provider = p
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder()
                        .setResolutionStrategy(ResolutionStrategy(Size(640, 480),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(worker) { img ->
                    val now = System.currentTimeMillis()
                    if (now - lastCheck < 700) { img.close(); return@setAnalyzer }
                    lastCheck = now
                    val frame = try { upright(img.toBitmap(), img.imageInfo.rotationDegrees) } catch (_: Exception) { null }
                    img.close()
                    if (frame != null) look(frame, now)
                }
                useCase = analysis
                p.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
                running = true
            } catch (e: Exception) {
                running = false
                onError("Presence camera couldn't start: ${e.message ?: e.javaClass.simpleName}")
            }
        }, ContextCompat.getMainExecutor(ctx))
    }

    fun stop() {
        running = false
        // only our own feed: the console and "Add a person" have their own cameras
        try { useCase?.let { provider?.unbind(it) } } catch (_: Exception) { }
        useCase = null
    }

    private fun look(frame: Bitmap, now: Long) {
        val faces = try { Tasks.await(detector.process(InputImage.fromBitmap(frame, 0))) } catch (_: Exception) { return }
        val face = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() } ?: return
        if (now - lastSeen > 20_000) ContextCompat.getMainExecutor(ctx).execute { onArrive() }
        lastSeen = now
        if (recognise && now - lastSent > 6_000) {
            lastSent = now
            crop(frame, face.boundingBox)?.let { onFace(it) }
        }
    }

    /** The face with some room around it, as a JPEG no bigger than 480 px. */
    private fun crop(src: Bitmap, box: Rect): ByteArray? {
        val pad = (max(box.width(), box.height()) * 0.45f).toInt()
        val l = max(0, box.left - pad); val t = max(0, box.top - pad)
        val r = min(src.width, box.right + pad); val b = min(src.height, box.bottom + pad)
        if (r - l < 48 || b - t < 48) return null
        var bmp = Bitmap.createBitmap(src, l, t, r - l, b - t)
        val scale = 480f / max(bmp.width, bmp.height)
        if (scale < 1f) bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
        return out.toByteArray()
    }

    companion object {
        fun upright(src: Bitmap, rotation: Int): Bitmap =
            if (rotation == 0) src else Bitmap.createBitmap(src, 0, 0, src.width, src.height,
                Matrix().apply { postRotate(rotation.toFloat()) }, true)
    }
}
