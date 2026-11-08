package com.adam.ghosttablet

import android.content.Context
import android.net.Uri
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * HTTPS to Ghost Server with certificate pinning (see the server's tls.py).
 *
 * The server makes its own certificate. This tablet fetches it once from GET /api/v1/tls, saves it, and
 * from then on talks to https://…:8781 accepting ONLY that certificate for the server — so traffic on
 * the Wi-Fi can't be read, and nothing else can pretend to be Ghost Server. Every other site (Google's
 * Gemini, weather…) is checked the normal way.
 */
object Tls {
    private const val FILE = "ghost_agent"
    @Volatile var pin: String = ""          // SHA-256 of the server certificate, upper-case hex
        private set
    @Volatile private var pem: String = ""
    @Volatile private var loaded = false

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        if (loaded) return
        pem = sp(ctx).getString("tls_pem", "").orEmpty()
        pin = sp(ctx).getString("tls_pin", "").orEmpty()
        loaded = true
        ServerApi.rebuildClients()
    }

    fun on(): Boolean = pin.isNotEmpty()

    /** "A385 3C92 115C FB38" — to compare with the admin page. */
    fun shortPin(): String = pin.take(16).chunked(4).joinToString(" ")

    private fun cert(p: String): X509Certificate =
        CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(p.toByteArray())) as X509Certificate

    fun sha256(c: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(c.encoded).joinToString("") { "%02X".format(it) }

    private fun save(ctx: Context, newPem: String, newPin: String) {
        sp(ctx).edit().putString("tls_pem", newPem).putString("tls_pin", newPin).commit()
        pem = newPem; pin = newPin; loaded = true
        ServerApi.rebuildClients()
    }

    fun forget(ctx: Context) {
        sp(ctx).edit().remove("tls_pem").remove("tls_pin").commit()
        pem = ""; pin = ""
        ServerApi.rebuildClients()
    }

    /** OkHttp set up to trust the pinned server certificate as well as the normal ones. */
    fun apply(b: OkHttpClient.Builder): OkHttpClient.Builder {
        if (pem.isEmpty()) return b
        return try {
            val system = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                .apply { init(null as KeyStore?) }.trustManagers.filterIsInstance<X509TrustManager>().first()
            val pinned = pin
            val tm = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
                    system.checkClientTrusted(chain, authType)
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                    if (chain.isNotEmpty() && sha256(chain[0]) == pinned) return     // it's our Ghost Server
                    system.checkServerTrusted(chain, authType)
                }
                override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers
            }
            val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), null) }
            val normal = HttpsURLConnection.getDefaultHostnameVerifier()
            b.sslSocketFactory(ssl.socketFactory, tm)
                .hostnameVerifier { host, session ->
                    // the pinned certificate is enough for the server, whatever address the NAS has today
                    val peer = try { session.peerCertificates.firstOrNull() as? X509Certificate } catch (e: Exception) { null }
                    (peer != null && sha256(peer) == pinned) || normal.verify(host, session)
                }
        } catch (e: Exception) { b }
    }

    /**
     * Move to HTTPS if the server offers it: fetch and pin the certificate, switch the saved address.
     * Returns the address to use (unchanged if the server has no HTTPS yet). Blocking.
     */
    fun upgrade(ctx: Context, address: String): String {
        load(ctx)
        val url = address.trim().trimEnd('/')
        if (url.startsWith("https://") && on()) return url
        val plain = url.replaceFirst("https://", "http://")
        return try {
            val client = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).build()
            val info = client.newCall(Request.Builder().url("$plain/api/v1/tls").build()).execute().use {
                if (!it.isSuccessful) return url
                JSONObject(it.body?.string().orEmpty())
            }
            val p = info.optString("pem")
            if (!info.optBoolean("enabled") || p.isBlank()) return url
            val actual = sha256(cert(p))
            if (info.optString("sha256").isNotEmpty() && !info.optString("sha256").equals(actual, true)) return url
            save(ctx, p, actual)
            val host = Uri.parse(plain).host ?: return url
            "https://$host:${info.optInt("port", 8781)}"
        } catch (e: Exception) { url }
    }
}
