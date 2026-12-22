package com.walsoup.gemwallet.ai

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.ProviderException
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** Shows the proxy that a question comes from this app on a real phone. */
interface Proof {
    /** Headers for a question. Blocks on the network the first time, and when asked for a [fresh] proof. */
    fun headers(client: OkHttpClient, base: String, body: ByteArray, fresh: Boolean): Map<String, String>
}

/**
 * Android key attestation. The secure hardware makes a signing key and vouches, under Google's root,
 * for which app holds it and that the system is locked and unmodified. The proxy checks that once
 * and hands back a token good for a week; after that each question is just signed.
 */
class DeviceProof(private val context: Context) : Proof {
    private val sp = context.getSharedPreferences("gem_proof", Context.MODE_PRIVATE)

    @Synchronized
    override fun headers(client: OkHttpClient, base: String, body: ByteArray, fresh: Boolean): Map<String, String> = try {
        val saved = if (fresh || sp.getString(BASE, null) != base) null else sp.getString(TOKEN, null)
        val token = saved?.takeIf { key() != null } ?: attest(client, base)
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(key())
            update("gemwallet ask v1\n".toByteArray())
            update(body)
            sign()
        }
        mapOf("X-Attest-Token" to token, "X-Attest-Signature" to signature.base64())
    } catch (e: GeneralSecurityException) {
        throw AiException(UNSUPPORTED)
    } catch (e: ProviderException) {
        throw AiException(UNSUPPORTED)
    }

    private fun attest(client: OkHttpClient, base: String): String {
        val url = "$base/v1/attest"
        val challenge = client.json(Request.Builder().url(url).build()).getString("challenge")
        val device = deviceId()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, STORE).run {
            initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setAttestationChallenge(sha256("$challenge\n$device"))
                    .build()
            )
            generateKeyPair()
        }
        val chain = store().getCertificateChain(ALIAS).orEmpty()
        val body = JSONObject().put("challenge", challenge).put("device", device)
            .put("chain", JSONArray().apply { chain.forEach { put(it.encoded.base64()) } })
        val token = client.json(Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType())).build()).getString("token")
        sp.edit { putString(TOKEN, token).putString(BASE, base) }
        return token
    }

    private fun OkHttpClient.json(request: Request): JSONObject = newCall(request).execute().use { response ->
        val text = response.body.string()
        if (!response.isSuccessful) throw AiException(proxyProblem(response.code, text))
        runCatching { JSONObject(text) }.getOrElse { throw IOException("Not JSON") }
    }

    private fun store() = KeyStore.getInstance(STORE).apply { load(null) }
    private fun key() = store().getKey(ALIAS, null) as? PrivateKey

    /**
     * Stays the same when the app is reinstalled, so that doesn't refill the daily questions. Android
     * gives every developer a different one, and only its hash is sent.
     */
    @SuppressLint("HardwareIds")
    private fun deviceId(): String =
        sha256("gemwallet:" + Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)).joinToString("") { "%02x".format(it) }

    private fun sha256(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
    private fun ByteArray.base64() = Base64.encodeToString(this, Base64.NO_WRAP)

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val ALIAS = "gem_proof"
        const val TOKEN = "token"
        const val BASE = "base"
        const val UNSUPPORTED = "This phone can't prove it's running the real app, so the included assistant won't answer. You can add your own key in Settings."
    }
}

/** The proxy writes its errors for people to read. */
internal fun proxyProblem(code: Int, body: String): String =
    runCatching { JSONObject(body).getJSONObject("error").getString("message") }.getOrNull()
        ?: "The assistant service isn't answering right now (error $code)."
