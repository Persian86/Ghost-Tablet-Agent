package com.adam.ghosttablet

import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * Ghost's eyes: a camera preview on the main screen that feeds Gemini Live
 * about one picture a second (JPEG, longest side 768 px) while it's on.
 * Android only allows this with Ghost on screen, so it stops when Ghost is closed.
 */
class CameraPane(private val owner: LifecycleOwner, val view: PreviewView) {
    private val worker = Executors.newSingleThreadExecutor()
    private var provider: ProcessCameraProvider? = null
    @Volatile private var lastSent = 0L
    private var bound = emptyArray<androidx.camera.core.UseCase>()
    var isOn = false
        private set
    var front = false
        private set

    fun start(useFront: Boolean, onError: (String) -> Unit) {
        front = useFront
        val ctx = view.context
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            try {
                val p = future.get()
                provider = p
                p.unbindAll()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder()
                        .setResolutionStrategy(ResolutionStrategy(Size(960, 720),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(worker) { img ->
                    try {
                        val now = System.currentTimeMillis()
                        val live = LiveSession.current
                        if (live != null && ChildSafe.sees && now - lastSent >= 1_000) {
                            lastSent = now
                            live.sendFrame(jpeg(img.toBitmap(), img.imageInfo.rotationDegrees))
                        }
                    } catch (_: Exception) {
                    } finally {
                        img.close()
                    }
                }
                val selector = if (useFront) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                p.bindToLifecycle(owner, selector, preview, analysis)
                bound = arrayOf(preview, analysis)
                isOn = true
            } catch (e: Exception) {
                isOn = false
                onError("Camera couldn't start: ${e.message ?: e.javaClass.simpleName}")
            }
        }, ContextCompat.getMainExecutor(ctx))
    }

    fun stop() {
        isOn = false
        // Only this camera view: the hub may already have the camera back for noticing faces.
        try { if (bound.isNotEmpty()) provider?.unbind(*bound) } catch (_: Exception) { }
        bound = emptyArray()
    }

    companion object {
    /** What Gemini is sent: upright, longest side 768 px. */
    fun jpeg(src: Bitmap, rotation: Int): ByteArray {
        val scale = 768f / max(src.width, src.height)
        val m = Matrix().apply {
            if (scale < 1f) postScale(scale, scale)
            if (rotation != 0) postRotate(rotation.toFloat())
        }
        val bmp = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 65, out)
        if (bmp !== src) bmp.recycle()
        return out.toByteArray()
    }
    }
}
