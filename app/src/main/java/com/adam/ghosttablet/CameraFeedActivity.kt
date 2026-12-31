package com.adam.ghosttablet

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Full-screen live security camera view. Ghost Server hands out a short-lived
 * link (/cam/<token>); this page streams the camera(s) from the server — no
 * camera passwords or Home Assistant token ever reach this device.
 * Tap a camera in the grid to see just that one; ✕ or Back closes it.
 * Closes itself after 10 minutes so a forgotten feed doesn't stream all night.
 * Also shows Ghost Server's live family-location map (/family/<token>, or /track/<token> for one person) for up to an hour.
 */
class CameraFeedActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private lateinit var close: TextView
    private lateinit var speak: GalaxyDoor.Bar
    private val ui = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        web = WebView(this).apply {
            settings.javaScriptEnabled = true            // the page reconnects dropped feeds and handles taps
            settings.mediaPlaybackRequiresUserGesture = false
            settings.allowFileAccess = false; settings.allowContentAccess = false
            setBackgroundColor(Color.BLACK)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                    val url = request.url.toString()
                    if (HubCameraLink.sameOrigin(Prefs.server(this@CameraFeedActivity), url)) return false
                    if (HubCameraLink.isGoogleMaps(url)) try {
                        startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                    } catch (_: Exception) {}
                    return true
                }
                // Ghost Server's own HTTPS certificate: accept it only if it's the pinned one (Tls.kt)
                override fun onReceivedSslError(view: WebView, handler: android.webkit.SslErrorHandler,
                                                error: android.net.http.SslError) {
                    val x = if (Build.VERSION.SDK_INT >= 29) error.certificate.x509Certificate else null
                    if (x != null && Tls.on() && Tls.sha256(x) == Tls.pin &&
                        HubCameraLink.sameOrigin(Prefs.server(this@CameraFeedActivity), error.url)) handler.proceed() else handler.cancel()
                }
            }
        }
        // The front door has its Speak bar under the picture, never over it.
        speak = GalaxyDoor.Bar(this)
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(speak.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val d = resources.displayMetrics.density
        // a map has its list along the bottom, so its ✕ is at the top
        val map = HubCameraLink.isMap(intent.getStringExtra(EXTRA_PATH).orEmpty())
        close = TextView(this).apply {
            text = "✕"; contentDescription = "Close"; textSize = 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#99000000")) }
            setOnClickListener { finish() }
        }
        root.addView(close, FrameLayout.LayoutParams((52 * d).toInt(), (52 * d).toInt(), (if (map) Gravity.TOP else Gravity.BOTTOM) or Gravity.END).apply {
            setMargins(0, (16 * d).toInt(), (16 * d).toInt(), (20 * d).toInt())
        })
        setContentView(root)
        open = java.lang.ref.WeakReference(this)
        load(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        load(intent)
    }

    private fun load(i: Intent) {
        val path = i.getStringExtra(EXTRA_PATH) ?: return finish()
        if (!HubCameraLink.viewerPath(path)) return finish()
        title = i.getStringExtra(EXTRA_TITLE) ?: "Cameras"
        val door = i.getBooleanExtra(EXTRA_DOOR, false) && path.startsWith("/cam/")
        speak.view.visibility = if (door) View.VISIBLE else View.GONE
        // out of the way of the bar
        (close.layoutParams as FrameLayout.LayoutParams).let {
            it.gravity = (if (door || HubCameraLink.isMap(path)) Gravity.TOP else Gravity.BOTTOM) or Gravity.END
            close.layoutParams = it
        }
        web.loadUrl(Prefs.server(this).trimEnd('/') + path)
        ui.removeCallbacksAndMessages(null)
        // camera feeds close after 10 minutes; a family-location map stays for its hour
        ui.postDelayed({ finish() }, if (HubCameraLink.isMap(path)) 60 * 60_000L else 10 * 60_000L)
    }

    override fun onStop() { speak.stop(); super.onStop() }

    override fun onDestroy() {
        if (open?.get() === this) open = null
        ui.removeCallbacksAndMessages(null)
        web.loadUrl("about:blank")                      // stop the streams straight away
        web.destroy()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PATH = "path"
        const val EXTRA_TITLE = "title"
        const val EXTRA_DOOR = "door"
        private var open: java.lang.ref.WeakReference<CameraFeedActivity>? = null
        /** From any thread. The hub is about to show the front door itself. */
        fun closeNow() { Handler(Looper.getMainLooper()).post { open?.get()?.finish() } }

        fun intent(ctx: Context, path: String, title: String, door: Boolean = false): Intent =
            Intent(ctx, CameraFeedActivity::class.java)
                .putExtra(EXTRA_PATH, path).putExtra(EXTRA_TITLE, title).putExtra(EXTRA_DOOR, door)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
