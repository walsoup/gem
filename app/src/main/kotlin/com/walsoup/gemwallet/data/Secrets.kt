package com.walsoup.gemwallet.data

import android.content.Context
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Encrypts short strings. Swapped out in tests, where there is no Android Keystore. */
interface Box {
    fun seal(plain: ByteArray): ByteArray
    fun open(sealed: ByteArray): ByteArray
}

/** AES-GCM with a key that never leaves the Android Keystore. */
class KeystoreBox(private val alias: String = "gemwallet") : Box {
    @Volatile private var cachedKey: SecretKey? = null

    private fun key(): SecretKey {
        cachedKey?.let { return it }
        return synchronized(this) {
            cachedKey?.let { return@synchronized it }
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val resolved = (store.getKey(alias, null) as? SecretKey)
                ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                    init(
                        KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .setKeySize(256)
                            .build()
                    )
                    generateKey()
                }
            cachedKey = resolved
            resolved
        }
    }

    override fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, IV_BYTES))
        return cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
    }

    private companion object {
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}

sealed interface PinResult {
    data object Correct : PinResult
    data class Wrong(val waitMillis: Long) : PinResult
}

/** The PIN (as a salted hash) and the assistant's API key, both encrypted at rest. */
class Secrets(context: Context, private val box: Box = KeystoreBox()) {
    private val sp = context.getSharedPreferences("gem_secrets", Context.MODE_PRIVATE)
    private val pinState = MutableStateFlow(sp.contains(PIN))
    private val keyState = MutableStateFlow(sp.contains(API_KEY))

    val hasPin: StateFlow<Boolean> = pinState.asStateFlow()
    val hasApiKey: StateFlow<Boolean> = keyState.asStateFlow()

    suspend fun setPin(pin: String) = withContext(Dispatchers.Default) {
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        write(PIN, salt + hash(pin, salt))
        sp.edit { remove(FAILS).remove(LOCKED_UNTIL).remove(LOCKED_AT) }
        pinState.value = true
    }

    fun clearPin() {
        sp.edit { remove(PIN).remove(FAILS).remove(LOCKED_UNTIL).remove(LOCKED_AT) }
        pinState.value = false
    }

    /** After five wrong tries each further one doubles the wait, from 30 seconds up to 15 minutes. */
    suspend fun checkPin(pin: String): PinResult = withContext(Dispatchers.Default) {
        waitMillis().let { if (it > 0) return@withContext PinResult.Wrong(it) }
        val stored = read(PIN)
        val ok = stored != null && stored.size > SALT_BYTES && MessageDigest.isEqual(
            hash(pin, stored.copyOf(SALT_BYTES)),
            stored.copyOfRange(SALT_BYTES, stored.size),
        )
        if (ok) {
            sp.edit { remove(FAILS).remove(LOCKED_UNTIL).remove(LOCKED_AT) }
            PinResult.Correct
        } else {
            val fails = sp.getInt(FAILS, 0) + 1
            val wait = if (fails < 5) 0L else (30_000L shl (fails - 5).coerceAtMost(5)).coerceAtMost(900_000L)
            val now = SystemClock.elapsedRealtime()
            sp.edit(commit = true) {
                putInt(FAILS, fails)
                putLong(LOCKED_AT, now)
                putLong(LOCKED_UNTIL, now + wait)
            }
            PinResult.Wrong(wait)
        }
    }

    /** Uses the uptime clock so changing the date doesn't help; a reboot restarts the wait. */
    fun waitMillis(): Long {
        val until = sp.getLong(LOCKED_UNTIL, 0)
        val at = sp.getLong(LOCKED_AT, 0)
        val now = SystemClock.elapsedRealtime()
        return if (now < at) until - at else (until - now).coerceAtLeast(0)
    }

    suspend fun setApiKey(key: String) = withContext(Dispatchers.IO) {
        if (key.isBlank()) sp.edit { remove(API_KEY) } else write(API_KEY, key.trim().toByteArray())
        keyState.value = key.isNotBlank()
    }

    suspend fun apiKey(): String? = withContext(Dispatchers.IO) { read(API_KEY)?.decodeToString() }

    fun clear() {
        sp.edit { clear() }
        pinState.value = false
        keyState.value = false
    }

    private fun write(name: String, value: ByteArray) =
        sp.edit(commit = true) { putString(name, Base64.encodeToString(box.seal(value), Base64.NO_WRAP)) }

    private fun read(name: String): ByteArray? =
        sp.getString(name, null)?.let { runCatching { box.open(Base64.decode(it, Base64.NO_WRAP)) }.getOrNull() }

    private fun hash(pin: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)).encoded

    private companion object {
        const val PIN = "pin"
        const val API_KEY = "apiKey"
        const val FAILS = "fails"
        const val LOCKED_UNTIL = "lockedUntil"
        const val LOCKED_AT = "lockedAt"
        const val SALT_BYTES = 16
        const val ITERATIONS = 120_000
    }
}
