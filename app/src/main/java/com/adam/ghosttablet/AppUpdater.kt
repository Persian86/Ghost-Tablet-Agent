package com.adam.ghosttablet

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Over-the-air updates from Ghost Server. Ghost Server offers a newer build only after Adam has
 * approved it on the admin page (or turned on automatic updates). The app downloads it from its
 * own server with its device key, checks the size and SHA-256, and hands it to Android. Android
 * installs it only if it's signed with the same key as the app that's already installed, so a
 * build from anywhere else can't replace Ghost. Never interrupts a conversation.
 */
object AppUpdater {
    private const val EVERY_MS = 30 * 60_000L
    private val PATH = Regex("^/api/v1/apps/[a-z][a-z0-9_.]*/[0-9]+\\.apk$")
    @Volatile private var lastCheck = 0L
    @Volatile private var busy = false
    /** The last thing that stopped an update, shown on the Ghost Server admin page. */
    @Volatile var problem = ""
    /** What the last check found, for the "Check for updates" row in Settings. */
    @Volatile var status = ""

    /** Settings → "Check for updates": look right now and say what happened. Blocking. */
    fun checkNow(ctx: Context): String {
        if (!Prefs.isPaired(ctx)) return "Pair this device with Ghost Server first"
        if (!canInstall(ctx)) return "Allow \"Install unknown apps\" for Ghost first (tap here again after)"
        status = ""
        check(ctx, force = true)
        return status.ifBlank { problem.ifBlank { "Up to date" } }
    }

    /** Android's own page where "Install unknown apps" is switched on for Ghost. */
    fun unknownAppsSettings(ctx: Context): Intent =
        Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + ctx.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Android 8+: "Install unknown apps" must be allowed for Ghost once, in Android's settings. */
    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    /** Blocking; call off the main thread. Quietly does nothing when there's nothing to do. */
    fun check(ctx: Context, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (busy) { status = "Already checking or downloading an update"; return }
        if (!Prefs.isPaired(ctx) || (!force && now - lastCheck < EVERY_MS)) return
        busy = true
        try {
            lastCheck = now
            val base = Prefs.server(ctx).trimEnd('/')
            val pkg = ctx.packageName
            val can = canInstall(ctx)
            val q = "$base/api/v1/app-update?package=${URLEncoder.encode(pkg, "UTF-8")}" +
                "&version_code=${BuildConfig.VERSION_CODE}&can_install=$can" +
                "&problem=${URLEncoder.encode(problem.take(140), "UTF-8")}"
            val offer = get(ctx, q)
            val code = offer.optLong("version_code", 0L)
            if (code <= BuildConfig.VERSION_CODE || !can) { status = "Up to date (build ${BuildConfig.VERSION_CODE})"; return }
            if (LiveSession.current != null) { lastCheck = now - EVERY_MS + 5 * 60_000L; status = "Build $code is ready; it installs when the conversation ends"; return }  // mid-conversation: try again soon
            val path = offer.optString("path")
            val sha = offer.optString("sha256").lowercase()
            val size = offer.optLong("size", -1L)
            require(PATH.matches(path) && sha.matches(Regex("[0-9a-f]{64}")) && size in 1..(300L shl 20)) { "bad offer" }
            Bus.post(Bus.Event.Log("⬇️ Downloading Ghost update (build $code)"))
            val apk = File(ctx.cacheDir, "ghost-update.apk")
            download(ctx, base + path, apk, size, sha)
            if (LiveSession.current != null) { lastCheck = now - EVERY_MS + 5 * 60_000L; return }
            install(ctx, apk)
            problem = ""
            status = "Installing build $code: Ghost restarts by itself in a moment"
        } catch (e: Exception) {
            problem = "Update failed: ${e.message?.take(120)}"
            Bus.post(Bus.Event.Log(problem))
        } finally {
            busy = false
        }
    }

    private fun get(ctx: Context, url: String): JSONObject {
        val req = Request.Builder().url(url).header("Authorization", "Bearer " + Prefs.key(ctx)).get().build()
        ServerApi.QUICK.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("Ghost Server answered ${r.code}")
            val t = r.body?.string().orEmpty()
            return if (t.isBlank()) JSONObject() else JSONObject(t)
        }
    }

    private fun download(ctx: Context, url: String, dest: File, size: Long, sha: String) {
        val req = Request.Builder().url(url).header("Authorization", "Bearer " + Prefs.key(ctx)).get().build()
        ServerApi.SLOW.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("download refused (${r.code})")
            val md = MessageDigest.getInstance("SHA-256")
            var n = 0L
            r.body!!.byteStream().use { inp ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val k = inp.read(buf); if (k < 0) break
                        n += k
                        if (n > size) throw IllegalStateException("download larger than expected")
                        md.update(buf, 0, k); out.write(buf, 0, k)
                    }
                }
            }
            val got = md.digest().joinToString("") { "%02x".format(it) }
            if (n != size || got != sha) { dest.delete(); throw IllegalStateException("download didn't match its checksum") }
        }
    }

    private fun install(ctx: Context, apk: File) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("ghost.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                s.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val done = PendingIntent.getBroadcast(ctx, id, Intent(ctx, UpdateResultReceiver::class.java), flags)
            Bus.post(Bus.Event.Log("📦 Installing Ghost update — Ghost restarts by itself in a moment"))
            s.commit(done.intentSender)
        }
    }
}

/** Android's answer to an update. If it wants a tap (first update, or older Android), show its prompt. */
class UpdateResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                AppUpdater.problem = "Android wants someone to tap Update on this device (keep Ghost open on screen)"
                try { context.startActivity(confirm) } catch (_: Exception) { }
            }
            PackageInstaller.STATUS_SUCCESS -> { AppUpdater.problem = ""; File(context.cacheDir, "ghost-update.apk").delete() }
            else -> {
                File(context.cacheDir, "ghost-update.apk").delete()
                AppUpdater.problem = "Android didn't install it: " +
                    (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unknown reason").take(120)
                Bus.post(Bus.Event.Log(AppUpdater.problem))
            }
        }
    }
}
