package com.adam.ghosttablet

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import com.adam.ghosttablet.Decls.Companion.e
import com.adam.ghosttablet.Decls.Companion.s
import org.json.JSONObject

/**
 * Section 4 — camera and sending things to the PC.
 *   look             open Ghost's camera so it can see what you're pointing at (Gemini Live video)
 *   send_to_device   send the latest photo or screenshot to another Ghost device (it saves and opens it)
 */
class Vision(private val ctx: Context) : PhoneSkill {

    override fun declare(d: Decls) {
        d.add("look", "Turn on this tablet's FRONT camera so you can SEE who you're talking to and what they hold up " +
                "to the screen (a label, a plant, a drawing…). Use it for 'can you see me', 'look at this', 'what am I holding'. For 'who am I' or 'who's here' use " +
                "who_is_here instead: pictures alone can't tell you who somebody is. " +
                "Frames start arriving a second later. Turn it off when done. (The tablet is wall-mounted, so its back " +
                "camera is never used.)",
            "on" to Decls.b("true = camera on, false = off"), required = listOf("on"))
        d.add("send_to_device", "Send this phone's latest photo or screenshot to another Ghost device (e.g. the office PC), " +
                "which saves it in Downloads\\Ghost and opens it.",
            "device" to s("Which device, e.g. 'office PC', 'desktop'"),
            "what" to e("What to send", "last_photo", "last_screenshot"), required = listOf("device"))
    }

    override fun run(name: String, args: JSONObject): String? = when (name) {
        "look" -> look(args.optBoolean("on", true), true)     // front camera only: the hub faces the room
        "send_to_device" -> send(args.optString("device"), args.optString("what", "last_photo"))
        else -> null
    }

    /** Said along with the picture, so the picture is never used to work out who somebody is. */
    private fun visualId(): String = try { ServerApi(ctx).faceNow() } catch (_: Exception) { "" }
        .let { if (it.isBlank()) "" else " Who it is comes from Visual ID, never from the picture: $it" }

    private fun look(on: Boolean, front: Boolean): String {
        if (ctx.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED && on) {
            return Capabilities(ctx).launchFor(IntentGuard.stamp(ctx, Intent(ctx, MainActivity::class.java)).putExtra("camera", true)
                .putExtra("front", front), "Allow Ghost's camera") +
                    " — the user needs to allow the camera on the Ghost screen first."
        }
        if (!on) { Bus.post(Bus.Event.Camera(false, front)); return "camera off" }
        if (HubPrefs.galaxy(ctx)) Capabilities(ctx).launchFor(LookActivity.intent(ctx), "Open Ghost's camera").let {
            return if (it == "done" && !ChildSafe.sees) "camera view open: they can see themselves on this tablet. Child safety is on and no grown-up has been " +
                    "recognised yet, so its pictures are NOT shared with you: never describe or guess what's there. Say Visual ID is checking who it is, and that " +
                    "you can look once it knows a grown-up is there." + visualId()
            else if (it == "done") "camera on — frames arriving shortly." + visualId() else "$it. Ask the user to open Ghost (Android only allows the camera with Ghost on screen)."
        }
        if (AppState.inForeground) { Bus.post(Bus.Event.Camera(true, front)); return "camera on — frames arriving shortly" }
        // Android only lets the camera run with Ghost on screen.
        val r = Capabilities(ctx).launchFor(IntentGuard.stamp(ctx, Intent(ctx, MainActivity::class.java)).putExtra("camera", true)
            .putExtra("front", front), "Open Ghost's camera")
        return if (r == "done") "opening Ghost's camera — frames arriving shortly"
        else "$r. Ask the user to open Ghost (Android only allows the camera with Ghost on screen)."
    }

    // ── latest photo / screenshot ────────────────────────────────────────────
    private fun hasPhotos() = ctx.checkSelfPermission(
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
    ) == PackageManager.PERMISSION_GRANTED ||
            (Build.VERSION.SDK_INT >= 34 &&
                    ctx.checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED)

    private fun latest(screenshot: Boolean): Pair<android.net.Uri, String>? {
        val bucket = MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME
        val cols = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, bucket)
        val where = if (screenshot) "$bucket LIKE ?" else "($bucket IS NULL OR $bucket NOT LIKE ?)"
        ctx.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cols, where, arrayOf("%Screenshot%"),
            "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { c ->
            if (c.moveToFirst()) {
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0))
                return uri to (c.getString(1) ?: "photo.jpg")
            }
        }
        return null
    }

    private fun send(device: String, what: String): String {
        if (!hasPhotos()) return "Ghost can't see your photos yet (Ghost ⚙ → Camera & send to PC)."
        if (device.isBlank()) return "Which device should it go to?"
        val shot = what == "last_screenshot"
        val (uri, name) = latest(shot) ?: return if (shot) "No screenshots on this phone." else "No photos on this phone."
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return "Couldn't read that image."
        val api = ServerApi(ctx)
        val up = try { api.uploadFile(name, bytes) } catch (e: Exception) {
            return "Couldn't upload it to Ghost Server (${e.message}) — sending needs the phone at home or the server reachable."
        }
        val r = api.callTool("device_action", JSONObject().put("device", device).put("action", "receive_file")
            .put("args", JSONObject().put("path", up.getString("path")).put("name", name)))
        return "Sent ${if (shot) "the latest screenshot" else "the latest photo"} ($name, ${bytes.size / 1024} KB): $r"
    }

    companion object {
        val PRIVATE = setOf("send_to_device")
        fun photoPermissions(): Array<String> = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
}
