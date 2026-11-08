package com.adam.ghosttablet

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Secrets at rest (the Ghost Server device key, Gemini keys) are sealed with AES-256-GCM using a key
 * that lives in the Android Keystore — it never leaves the phone's secure hardware, so a copy of the
 * app's files (backup, rooted file browser, stolen storage) is useless without this exact phone.
 *
 * Values written before this existed are plain text; they're sealed the first time they're read.
 * If the Keystore ever fails (rare OEM bugs), we fall back to plain text rather than lose pairing.
 */
object KeyVault {
    private const val ALIAS = "ghost_secrets_v1"
    private const val PREFIX = "v1:"
    private const val SEALED = "_sealed"

    @Synchronized
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build())
        return gen.generateKey()
    }

    fun seal(plain: String): String? = try {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        PREFIX + Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    } catch (e: Exception) { null }

    fun open(sealed: String): String? = try {
        if (!sealed.startsWith(PREFIX)) null else {
            val all = Base64.decode(sealed.removePrefix(PREFIX), Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12))
            String(c.doFinal(all, 12, all.size - 12), Charsets.UTF_8)
        }
    } catch (e: Exception) { null }

    /** Read a secret saved with [put]; plain-text values from older versions are sealed on the way. */
    fun get(sp: SharedPreferences, name: String): String {
        sp.getString(name + SEALED, null)?.let { return open(it) ?: "" }
        val plain = sp.getString(name, "") ?: ""
        if (plain.isNotEmpty()) seal(plain)?.let { sp.edit().putString(name + SEALED, it).remove(name).commit() }
        return plain
    }

    /** Save (sealed when possible). Uses commit(): a renewed device key must be on disk before it's used. */
    fun put(sp: SharedPreferences, name: String, value: String) {
        val e = sp.edit()
        if (value.isEmpty()) { e.remove(name).remove(name + SEALED).commit(); return }
        val s = seal(value)
        if (s != null) e.putString(name + SEALED, s).remove(name) else e.putString(name, value).remove(name + SEALED)
        e.commit()
    }

    fun remove(e: SharedPreferences.Editor, name: String): SharedPreferences.Editor = e.remove(name).remove(name + SEALED)
}
