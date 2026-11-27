package com.adam.ghosttablet

import android.content.Context
import android.content.Intent
import java.security.SecureRandom

/**
 * Ghost's screens are "exported" (the launcher has to open them), so any app on the device could
 * also send them "start talking" or "turn the camera on". Ghost's own shortcuts, tile, widget and
 * camera requests carry a secret only this app knows; anything without it just opens Ghost.
 */
object IntentGuard {
    private const val EXTRA = "com.adam.ghost.intent_token"
    @Volatile private var cached: String? = null

    private fun token(ctx: Context): String = cached ?: synchronized(this) {
        val sp = ctx.applicationContext.getSharedPreferences("ghost_intent_guard", Context.MODE_PRIVATE)
        sp.getString("token", null) ?: ByteArray(24).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }.also { sp.edit().putString("token", it).apply() }
    }.also { cached = it }

    /** Marks an intent as Ghost's own. */
    fun stamp(ctx: Context, i: Intent): Intent = i.putExtra(EXTRA, token(ctx))

    /** True only for intents Ghost made itself. */
    fun trusted(ctx: Context, i: Intent?): Boolean {
        val got = try { i?.getStringExtra(EXTRA) } catch (_: Exception) { null } ?: return false
        return java.security.MessageDigest.isEqual(got.toByteArray(), token(ctx).toByteArray())
    }
}
