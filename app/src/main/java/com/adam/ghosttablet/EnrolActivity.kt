package com.adam.ghosttablet

import android.graphics.Bitmap
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max

/**
 * Visual ID → Add a person. Takes five photos with the front camera and sends each
 * to Ghost Server, which keeps only the face print (not the photo). Needs the
 * server's admin password, so a visitor can't teach Ghost to call them by your name.
 */
class EnrolActivity : AppCompatActivity() {

    private val shots = 5
    private var taken = 0
    private var name = ""
    private var password = ""
    private var code = ""          // two-step code, if the server has two-step login on
    private var ticket = ""        // after the first photo is accepted, the server trusts the rest for 10 minutes
    private var voiceTicket=""
    private var voiceEnrolled=false
    private var capture: ImageCapture? = null
    private lateinit var preview: PreviewView
    private lateinit var title: TextView
    private lateinit var hint: TextView
    private lateinit var button: TextView

    private val prompts = listOf("Look straight at the camera", "Turn your head a little to the left",
        "Now a little to the right", "Tilt your chin up slightly", "One more, with a smile")

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Ui.BG); setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        title = Ui.text(this, "Add a person", 30f, Ui.TEXT, Ui.LIGHT)
        hint = Ui.text(this, "", 18f, Ui.DIM).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(16)) }
        root.addView(title); root.addView(hint)
        val frame = FrameLayout(this).apply {
            background = Ui.round(Ui.SURFACE, dp(28).toFloat(), Ui.LINE, dp(1))
            clipToOutline = true; outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        preview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        frame.addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(frame, LinearLayout.LayoutParams(dp(420), dp(420)))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(20), 0, 0) }
        button = pill("Take photo 1 of $shots", Ui.ACCENT, Ui.BG) { snap() }
        row.addView(button)
        row.addView(pill("Cancel", Ui.SURFACE2, Ui.TEXT) { finish() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(12) })
        root.addView(row)
        setContentView(root)
        askDetails()
    }

    private fun pill(text: String, bg: Int, fg: Int, onTap: () -> Unit) = Ui.text(this, text, 18f, fg, Ui.MEDIUM).apply {
        gravity = Gravity.CENTER; background = Ui.round(bg, dp(26).toFloat())
        setPadding(dp(26), dp(14), dp(26), dp(14)); isClickable = true; setOnClickListener { onTap() }
    }

    private fun askDetails() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val n = EditText(this).apply { hint = "Their name (as Ghost should say it)"; setSingleLine() }
        val pw = EditText(this).apply {
            hint = "Ghost Server admin password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val tfa = EditText(this).apply {
            hint = "6-digit code (only if two-step login is on)"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        box.addView(n); box.addView(pw); box.addView(tfa)
        android.app.AlertDialog.Builder(this).setTitle("Who are we adding?").setView(box).setCancelable(false)
            .setPositiveButton("Next") { _, _ ->
                name = n.text.toString().trim(); password = pw.text.toString(); code = tfa.text.toString().trim(); ticket = ""
                if (name.isEmpty() || password.isEmpty()) { finish(); return@setPositiveButton }
                title.text = "Adding $name"
                hint.text = prompts[0]
                startCamera()
            }.setNegativeButton("Cancel") { _, _ -> finish() }.show()
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val p = future.get()
                val pv = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                p.unbindAll()
                p.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, pv, capture)
            } catch (e: Exception) {
                hint.text = "The camera couldn't start: ${e.message}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun snap() {
        val c = capture ?: return
        button.isEnabled = false; button.alpha = 0.5f
        c.takePicture(ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val jpeg = try { shrink(Presence.upright(image.toBitmap(), image.imageInfo.rotationDegrees)) } catch (_: Exception) { null }
                image.close()
                if (jpeg != null) send(jpeg) else done(false, "That photo didn't work. Try again.")
            }
            override fun onError(e: ImageCaptureException) = done(false, "That photo didn't work: ${e.message}")
        })
    }

    private fun shrink(src: Bitmap): ByteArray {
        val scale = 960f / max(src.width, src.height)
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true) else src
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    private fun send(jpeg: ByteArray) {
        hint.text = "Checking…"
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                try { ServerApi(this@EnrolActivity).enroll(name, jpeg, password, code, ticket).also {
                    ticket = it.optString("ticket", ticket)
                    voiceTicket=it.optString("voice_ticket",voiceTicket)
                    voiceEnrolled=it.optBoolean("voice_enrolled")
                } }
                catch (e: Exception) { org.json.JSONObject().put("ok", false).put("error", e.message?.replace(Regex("^Ghost Server error \\d+: "), "")) }
            }
            if (r.optBoolean("ok")) done(true, "") else done(false, r.optString("error", "That didn't work."))
        }
    }

    private fun done(ok: Boolean, error: String) {
        button.isEnabled = true; button.alpha = 1f
        if (!ok) {
            hint.text = error
            if (error.contains("admin password")) { password = ""; ticket = ""; askDetails() }
            return
        }
        taken++
        if (taken >= shots) {
            title.text = "$name is set up"
            hint.text = "Ghost will greet ${name.substringBefore(' ')} by name on the hub. Turn Visual ID off any time in Settings."
            button.text = "Done"
            button.setOnClickListener { finish() }
            if(voiceTicket.isNotBlank() && !voiceEnrolled) {
                android.app.AlertDialog.Builder(this).setTitle("Learn $name’s voice too?")
                    .setMessage("Ghost can ask four short phrases to link their voice to this profile. They can skip and do this later in Settings.")
                    .setPositiveButton("Learn voice"){_,_->
                        startActivity(android.content.Intent(this,VoiceEnrolActivity::class.java)
                            .putExtra("person",name).putExtra("voice_ticket",voiceTicket))
                        finish()
                    }.setNegativeButton("Not now",null).show()
            }
            return
        }
        hint.text = prompts[taken.coerceAtMost(prompts.size - 1)]
        button.text = "Take photo ${taken + 1} of $shots"
    }
}

