package com.adam.ghosttablet

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.util.Size
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/**
 * Visual ID → Add a person. Works like setting up a face on a phone: look at the tablet, then move your head in a slow
 * circle. The pictures take themselves (FaceScan decides when) and go to Ghost Server, which keeps only the face print,
 * not the photo. Needs the server's admin password, so a visitor can't teach Ghost to call them by your name.
 */
class EnrolActivity : AppCompatActivity() {
    private class Shot(val part:Int,val jpeg:ByteArray)

    private var name = ""
    private var password = ""
    private var code = ""          // two-step code, if the server has two-step login on
    private var ticket = ""        // after the first photo is accepted, the server trusts the rest for 10 minutes
    private var voiceTicket=""
    private var voiceEnrolled=false
    private var kept=0
    private var failed=0
    private var waiting=0
    @Volatile private var scanning=false
    private var finished=false
    private val scan=FaceScan()                 // only touched on the main thread
    private val eye=CameraWatch()               // is the camera really sending pictures?
    private var watched:androidx.lifecycle.LiveData<androidx.camera.core.CameraState>?=null
    private val shots=Channel<Shot>(Channel.UNLIMITED)
    private val worker=Executors.newSingleThreadExecutor()
    private val detector=FaceDetection.getClient(FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL).setMinFaceSize(.15f).build())
    private lateinit var preview: PreviewView
    private lateinit var ring: FaceRing
    private lateinit var title: TextView
    private lateinit var hint: TextView
    private lateinit var button: TextView

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = GalaxyHome.SKY
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes=window.attributes.apply {screenBrightness=1f}       // the screen lights the face
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(GalaxyHome.SKY); setPadding(dp(24), dp(24), dp(24), dp(20))
        }
        title = Ui.heading(this, "Add a person").apply { gravity = Gravity.CENTER }
        hint = Ui.text(this, "", 24f, Ui.TEXT, Ui.MEDIUM).apply {
            gravity = Gravity.CENTER; minLines = 2; setPadding(0, dp(10), 0, 0)
            accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        preview = PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; scaleType = PreviewView.ScaleType.FILL_CENTER }
        ring = FaceRing(this, preview)
        root.addView(title)
        val space = FrameLayout(this).apply { addView(ring, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER)) }
        root.addView(space, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12) })
        root.addView(hint)
        button = pill("Cancel", Ui.SURFACE2, Ui.TEXT) { finish() }
        root.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        setContentView(root)
        lifecycleScope.launch { for (shot in shots) send(shot) }
        askDetails()
    }

    private fun pill(text: String, bg: Int, fg: Int, onTap: () -> Unit) = Ui.text(this, text, 18f, fg, Ui.MEDIUM).apply {
        gravity = Gravity.CENTER; background = Ui.round(bg, dp(26).toFloat())
        setPadding(dp(26), dp(14), dp(26), dp(14)); isClickable = true; isFocusable = true; setOnClickListener { onTap() }
    }

    private fun askDetails(problem: String = "") {
        scanning = false
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val n = EditText(this).apply { hint = "Their name (as Ghost should say it)"; setSingleLine(); setText(name) }
        val pw = EditText(this).apply {
            hint = "Ghost Server admin password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val tfa = EditText(this).apply {
            hint = "6-digit code (only if two-step login is on)"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        box.addView(n); box.addView(pw); box.addView(tfa)
        android.app.AlertDialog.Builder(this).setTitle(problem.ifBlank { "Who are we adding?" }).setView(box).setCancelable(false)
            .setPositiveButton("Next") { _, _ ->
                name = n.text.toString().trim(); password = pw.text.toString(); code = tfa.text.toString().trim(); ticket = ""
                if (name.isEmpty() || password.isEmpty()) { finish(); return@setPositiveButton }
                title.text = "Adding $name"
                begin()
            }.setNegativeButton("Cancel") { _, _ -> finish() }.show()
    }

    private fun begin() {
        kept = 0; failed = 0; scan.restart(); ring.show(scan.ring, null)
        hint.text = "Look at the tablet"
        button.text = "Cancel"; button.setOnClickListener { finish() }
        scanning = true
        eye.begin(SystemClock.elapsedRealtime()); startCamera()
        ring.removeCallbacks(eyeCheck); ring.postDelayed(eyeCheck, 1_000)
    }

    /** A camera can start and still send nothing, or only black. Start it again, then say what's wrong instead of waiting for ever. */
    private val eyeCheck = object : Runnable {
        override fun run() {
            if (finished || isFinishing || isDestroyed) return
            val now = SystemClock.elapsedRealtime()
            if (scanning) when (eye.check(now)) {
                CameraWatch.Do.AGAIN -> { hint.text = "Starting the camera again…"; startCamera(first = false) }
                CameraWatch.Do.GIVE_UP -> stuck(eye.words(now))
                CameraWatch.Do.NOTHING -> {}
            }
            ring.postDelayed(this, 1_000)
        }
    }

    private fun startCamera(first: Boolean = true) {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (isFinishing || isDestroyed) return@addListener
            try {
                val p = future.get()
                val pv = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                val watch = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                        ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build()).build()
                watch.setAnalyzer(worker) { frame -> try { look(frame) } catch (_: Exception) { } finally { frame.close() } }
                p.unbindAll()
                val bind = {
                    if (!isFinishing && !isDestroyed) try {
                        val state = p.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, pv, watch).cameraInfo.cameraState
                        watched?.removeObservers(this); watched = state
                        state.observe(this) { it.error?.let { e -> eye.error = e.code; android.util.Log.w("Enrol", "camera error ${e.code}", e.cause) } }
                        eye.rebound(SystemClock.elapsedRealtime())
                    } catch (e: Exception) { stuck("The camera couldn't start: ${e.message}") }
                }
                // Again: give whatever had it a moment to let go.
                if (first) bind() else ring.postDelayed({ bind() }, 1_200)
            } catch (e: Exception) { stuck("The camera couldn't start: ${e.message}") }
        }, ContextCompat.getMainExecutor(this))
    }

    /** One frame, off the main thread: where is the face, and which way is it looking? */
    private fun look(frame: ImageProxy) {
        if (!scanning) return
        val raw = frame.toBitmap()
        eye.picture(SystemClock.elapsedRealtime(), brightest(raw))
        val photo = Presence.upright(raw, frame.imageInfo.rotationDegrees)
        val found = Tasks.await(detector.process(InputImage.fromBitmap(photo, 0)))
        // the round preview shows the middle square of the picture, mirrored
        val side = min(photo.width, photo.height).toFloat()
        val near = found.filter { it.boundingBox.width() > side * .16f }
        val f = near.maxByOrNull { it.boundingBox.width() }
        val seen = if (f == null) FaceScan.Look(0) else FaceScan.Look(near.size,
            1f - ((f.boundingBox.exactCenterX() - photo.width / 2f) / side + .5f), (f.boundingBox.exactCenterY() - photo.height / 2f) / side + .5f,
            f.boundingBox.width() / side, -f.headEulerAngleY, f.headEulerAngleX,
            listOfNotNull(f.leftEyeOpenProbability, f.rightEyeOpenProbability).minOrNull(), light(photo, f.boundingBox))
        val at = SystemClock.elapsedRealtime()
        runOnUiThread {
            if (scanning) {
                val step = scan.see(seen, at)
                hint.text = step.hint; ring.show(scan.ring, step.aim)
                if (step.shot != null && f != null) take(step.shot, photo, f.boundingBox)
                else check()
            }
        }
    }

    private fun take(part: Int, photo: Bitmap, face: Rect) {
        waiting++
        lifecycleScope.launch {
            val jpeg = withContext(Dispatchers.Default) { try { crop(photo, face) } catch (_: Exception) { null } }
            if (jpeg == null) { waiting--; scan.undo(part) } else shots.send(Shot(part, jpeg))
        }
    }

    /** The face with room around it, so nobody else in the picture is sent. */
    private fun crop(src: Bitmap, box: Rect): ByteArray {
        val pad = (max(box.width(), box.height()) * .6f).toInt()
        val l = max(0, box.left - pad); val t = max(0, box.top - pad)
        val cut = Bitmap.createBitmap(src, l, t, min(src.width, box.right + pad) - l, min(src.height, box.bottom + pad) - t)
        val scale = 800f / max(cut.width, cut.height)
        val out = if (scale < 1f) Bitmap.createScaledBitmap(cut, (cut.width * scale).toInt(), (cut.height * scale).toInt(), true) else cut
        return ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
    }

    /** The brightest of a few points: nothing at all from a camera that's covered or switched off. */
    private fun brightest(b: Bitmap): Float {
        var most = 0
        for (i in 1..12) for (j in 1..12) {
            val c = b.getPixel(b.width * i / 13, b.height * j / 13)
            most = max(most, max(c shr 16 and 255, max(c shr 8 and 255, c and 255)))
        }
        return most / 255f
    }

    /** How bright the face is, 0 to 1, from a few points. */
    private fun light(b: Bitmap, box: Rect): Float {
        var sum = 0f; var n = 0
        for (i in 1..7) for (j in 1..7) {
            val x = box.left + box.width() * i / 8; val y = box.top + box.height() * j / 8
            if (x in 0 until b.width && y in 0 until b.height) {
                val c = b.getPixel(x, y); sum += (.3f * (c shr 16 and 255) + .59f * (c shr 8 and 255) + .11f * (c and 255)) / 255f; n++
            }
        }
        return if (n == 0) 0f else sum / n
    }

    private suspend fun send(shot: Shot) {
        if (!scanning) { waiting = max(0, waiting - 1); return }     // the password was wrong, or it's already finished
        val r = withContext(Dispatchers.IO) {
            try { ServerApi(this@EnrolActivity).enroll(name, shot.jpeg, password, code, ticket) }
            catch (e: Exception) { org.json.JSONObject().put("ok", false).put("error", e.message?.replace(Regex("^Ghost Server error \\d+: "), "")) }
        }
        waiting = max(0, waiting - 1)
        ticket = r.optString("ticket", ticket)
        if (r.optBoolean("ok")) {
            voiceTicket = r.optString("voice_ticket", voiceTicket); voiceEnrolled = r.optBoolean("voice_enrolled")
            kept++; failed = 0; check(); return
        }
        val error = r.optString("error").ifBlank { "Ghost Server didn't answer." }
        // Nothing was accepted yet, so it's the password, the code or a lockout: stop, or every picture would count as a wrong try.
        if (ticket.isBlank()) {
            scanning = false
            if (Regex("password|code", RegexOption.IGNORE_CASE).containsMatchIn(error)) { password = ""; askDetails(error) } else stuck(error)
            return
        }
        scan.undo(shot.part); ring.show(scan.ring, null)
        if (++failed >= 4) stuck(error)
    }

    private fun stuck(error: String) {
        scanning = false; hint.text = error
        button.text = "Try again"; button.setOnClickListener { begin() }
    }

    private fun check() {
        if (finished || waiting > 0 || kept < 5 || !scan.done(SystemClock.elapsedRealtime())) return
        finished = true; scanning = false; password = ""
        ring.finish()
        title.text = "$name is set up"
        hint.text = "Ghost will greet ${name.substringBefore(' ')} by name on the hub. Turn Visual ID off any time in Settings."
        button.text = "Done"; button.setOnClickListener { finish() }
        if (voiceTicket.isNotBlank() && !voiceEnrolled) lifecycleScope.launch {
            delay(1600)
            android.app.AlertDialog.Builder(this@EnrolActivity).setTitle("Learn $name’s voice too?")
                .setMessage("Ghost can ask four short phrases to link their voice to this profile. They can skip and do this later in Settings.")
                .setPositiveButton("Learn voice"){_,_->
                    startActivity(android.content.Intent(this@EnrolActivity,VoiceEnrolActivity::class.java)
                        .putExtra("person",name).putExtra("voice_ticket",voiceTicket))
                    finish()
                }.setNegativeButton("Not now",null).show()
        }
    }

    // Ghost mustn't answer, or open the camera himself, while somebody is being added
    override fun onResume() { super.onResume(); VoiceIdSettings.enrolling = true; GhostService.instance?.pauseForVoiceEnrol() }
    override fun onPause() { VoiceIdSettings.enrolling = false; GhostService.syncWake(this); super.onPause() }

    override fun onDestroy() {
        ring.removeCallbacks(eyeCheck)
        scanning = false; shots.close(); worker.execute { detector.close() }; worker.shutdown()
        super.onDestroy()
    }
}
