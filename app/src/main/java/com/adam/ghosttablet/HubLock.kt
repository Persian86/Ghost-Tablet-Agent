package com.adam.ghosttablet

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Settings lock for the shared hub: anyone in the house can use Ghost Hub, but Settings (unpair, away
 * mode keys, Visual ID, cameras) needs the hub PIN — or a fingerprint enrolled on this tablet.
 * The PIN is stored only as a salted PBKDF2 hash. 5 wrong PINs lock Settings for 5 minutes.
 */
object HubLock {
    private const val FILE = "ghost_hub_lock"
    private const val TRIES = 5
    private const val LOCK_MS = 5 * 60_000L
    private const val STAY_UNLOCKED_MS = 5 * 60_000L

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun hasPin(ctx: Context) = !sp(ctx).getString("pin", null).isNullOrEmpty()
    fun fingerprint(ctx: Context) = sp(ctx).getBoolean("fingerprint", false)
    fun setFingerprint(ctx: Context, on: Boolean) { sp(ctx).edit().putBoolean("fingerprint", on).apply() }
    fun fingerprintAvailable(ctx: Context) =
        BiometricManager.from(ctx).canAuthenticate(BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS

    @Volatile private var unlockedUntil = 0L
    fun relock() { unlockedUntil = 0L }

    // ── PIN storage ──────────────────────────────────────────────────────────
    private fun hash(pin: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, 120_000, 256)).encoded

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun unhex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    fun setPin(ctx: Context, pin: String) {
        if (pin.isEmpty()) { sp(ctx).edit().remove("pin").putBoolean("fingerprint", false).apply(); return }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        sp(ctx).edit().putString("pin", hex(salt) + "$" + hex(hash(pin, salt))).apply()
    }

    private fun pinOk(ctx: Context, pin: String): Boolean {
        val stored = sp(ctx).getString("pin", null) ?: return true
        val (salt, h) = stored.split("$").let { it[0] to it.getOrElse(1) { "" } }
        return MessageDigest.isEqual(hash(pin, unhex(salt)), unhex(h))
    }

    private fun lockedLeftMs(ctx: Context) = (sp(ctx).getLong("locked_until", 0L) - System.currentTimeMillis()).coerceAtLeast(0L)

    private fun wrong(ctx: Context) {
        val n = sp(ctx).getInt("fails", 0) + 1
        if (n >= TRIES) sp(ctx).edit().putInt("fails", 0).putLong("locked_until", System.currentTimeMillis() + LOCK_MS).apply()
        else sp(ctx).edit().putInt("fails", n).apply()
    }

    private fun right(ctx: Context) {
        sp(ctx).edit().putInt("fails", 0).putLong("locked_until", 0L).apply()
        unlockedUntil = System.currentTimeMillis() + STAY_UNLOCKED_MS
    }

    // ── asking ───────────────────────────────────────────────────────────────
    /** Run [ok] if there's no PIN, Settings was unlocked a moment ago, or the PIN/fingerprint is right. */
    fun guard(activity: FragmentActivity, ok: () -> Unit, cancelled: () -> Unit = {}) {
        if (!hasPin(activity) || System.currentTimeMillis() < unlockedUntil) { ok(); return }
        if (fingerprint(activity) && fingerprintAvailable(activity) && lockedLeftMs(activity) == 0L) {
            BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { right(activity); ok() }
                override fun onAuthenticationError(code: Int, msg: CharSequence) {
                    // "Use PIN" (negative button) or cancel: fall back to the PIN pad
                    if (code == BiometricPrompt.ERROR_NEGATIVE_BUTTON) askPin(activity, ok, cancelled) else cancelled()
                }
            }).authenticate(BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Settings")
                .setSubtitle("Ghost Hub")
                .setNegativeButtonText("Use PIN")
                .setAllowedAuthenticators(BIOMETRIC_WEAK)
                .build())
        } else askPin(activity, ok, cancelled)
    }

    private fun askPin(activity: FragmentActivity, ok: () -> Unit, cancelled: () -> Unit, error: String? = null) {
        val left = lockedLeftMs(activity)
        if (left > 0) {
            val mins = ((left + 59_999) / 60_000).toInt()
            AlertDialog.Builder(activity).setTitle("Settings locked")
                .setMessage("Too many wrong PINs. Try again in $mins minute${if (mins == 1) "" else "s"}.")
                .setPositiveButton("OK") { _, _ -> cancelled() }.setOnCancelListener { cancelled() }.show()
            return
        }
        val dp = { v: Int -> Ui.dp(activity, v) }
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), 0) }
        if (error != null) box.addView(Ui.text(activity, error, 14f, Ui.END).apply { setPadding(0, 0, 0, dp(8)) })
        val pin = EditText(activity).apply {
            hint = "Hub PIN"; gravity = Gravity.CENTER; textSize = 26f; letterSpacing = 0.3f
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        box.addView(pin)
        val d = AlertDialog.Builder(activity).setTitle("Unlock Settings").setView(box)
            .setPositiveButton("Unlock") { _, _ ->
                if (pinOk(activity, pin.text.toString())) { right(activity); ok() }
                else {
                    wrong(activity)
                    val n = TRIES - sp(activity).getInt("fails", 0)
                    askPin(activity, ok, cancelled, if (lockedLeftMs(activity) > 0) null
                        else "That PIN isn't right — $n tr${if (n == 1) "y" else "ies"} left")
                }
            }
            .setNegativeButton("Cancel") { _, _ -> cancelled() }
            .setOnCancelListener { cancelled() }
            .create()
        d.show()
        pin.requestFocus()
    }

    /** Set, change or remove the PIN (the caller is already inside unlocked Settings). */
    fun editPin(activity: FragmentActivity, done: () -> Unit) {
        val dp = { v: Int -> Ui.dp(activity, v) }
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), 0) }
        fun field(h: String) = EditText(activity).apply {
            hint = h; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        val a = field("New PIN (4–8 digits)"); val b = field("Same PIN again")
        box.addView(a); box.addView(b)
        val dlg = AlertDialog.Builder(activity).setTitle(if (hasPin(activity)) "Change the hub PIN" else "Set a hub PIN")
            .setMessage("Settings will ask for it. The rest of the hub stays open to everyone.")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val p = a.text.toString()
                if (p.length !in 4..8 || p != b.text.toString()) {
                    AlertDialog.Builder(activity).setMessage("The PINs need to match and be 4–8 digits.")
                        .setPositiveButton("OK", null).show()
                } else { setPin(activity, p); right(activity); done() }
            }
            .setNegativeButton("Cancel", null)
        if (hasPin(activity)) dlg.setNeutralButton("Remove PIN") { _, _ -> setPin(activity, ""); done() }
        dlg.show()
    }
}
