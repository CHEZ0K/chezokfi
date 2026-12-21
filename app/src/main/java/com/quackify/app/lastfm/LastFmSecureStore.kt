package com.quackify.app.lastfm

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import com.quackify.backend.core.util.runSuspendCatching

/**
 * Encrypted storage for the Last.fm session key.
 *
 * The AES key is generated and retained by Android Keystore.
 * Only the encrypted session key and its IV are stored in preferences.
 */
object LastFmSecureStore {

    private const val KEY_ALIAS = "quackify_lastfm_session"
    private const val PREFS_NAME = "lastfm_secure"
    private const val PREF_CIPHERTEXT = "session_ciphertext"
    private const val PREF_IV = "session_iv"

    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_LENGTH_BITS = 128

    /** After a transient Keystore failure, how long reads answer null before trying again. */
    private const val TRANSIENT_RETRY_MS = 30_000L

    /**
     * The decrypted session key once known (null = none stored), valid while
     * [cacheValid]. Decrypting goes through the Keystore daemon — a binder
     * round trip of several milliseconds — and the playback service asks for
     * the key on every position tick, on the main thread.
     */
    @Volatile private var cached: String? = null
    @Volatile private var cacheValid = false
    @Volatile private var transientFailureAt = 0L
    private var cachedSecretKey: SecretKey? = null

    @Synchronized
    fun saveSessionKey(context: Context, sessionKey: String) {
        require(sessionKey.isNotBlank()) { "Session key must not be blank" }

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())

        val encrypted = cipher.doFinal(sessionKey.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv

        preferences(context).edit()
            .putString(PREF_CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(PREF_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .apply()
        cached = sessionKey
        cacheValid = true
        transientFailureAt = 0L
    }

    @Synchronized
    fun getSessionKey(context: Context): String? {
        if (cacheValid) return cached
        if (transientFailureAt != 0L &&
            android.os.SystemClock.elapsedRealtime() - transientFailureAt < TRANSIENT_RETRY_MS
        ) return null
        val prefs = preferences(context)
        val encryptedText = prefs.getString(PREF_CIPHERTEXT, null)
        val ivText = prefs.getString(PREF_IV, null)
        if (encryptedText == null || ivText == null) {
            cached = null
            cacheValid = true
            return null
        }

        return try {
            val encrypted = Base64.decode(encryptedText, Base64.NO_WRAP)
            val iv = Base64.decode(ivText, Base64.NO_WRAP)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateSecretKey(),
                GCMParameterSpec(TAG_LENGTH_BITS, iv)
            )

            String(cipher.doFinal(encrypted), Charsets.UTF_8).also {
                cached = it
                cacheValid = true
                transientFailureAt = 0L
            }
        } catch (e: Exception) {
            if (isUnrecoverable(e)) {
                // The ciphertext can never be read again (wrong or lost key,
                // corrupted blob): drop it so the settings show signed out.
                prefs.edit()
                    .remove(PREF_CIPHERTEXT)
                    .remove(PREF_IV)
                    .apply()
                cached = null
                cacheValid = true
            } else {
                // A busy or restarting Keystore is not a reason to sign the
                // user out of Last.fm: keep the stored session and retry later.
                transientFailureAt = android.os.SystemClock.elapsedRealtime()
            }
            null
        }
    }

    /** Failures that mean the stored session can never be decrypted again. */
    private fun isUnrecoverable(e: Exception): Boolean =
        e is javax.crypto.AEADBadTagException ||
            e is android.security.keystore.KeyPermanentlyInvalidatedException ||
            e is java.security.UnrecoverableKeyException ||
            e is IllegalArgumentException

    @Synchronized
    fun clearSessionKey(context: Context) {
        preferences(context).edit()
            .remove(PREF_CIPHERTEXT)
            .remove(PREF_IV)
            .apply()
        cached = null
        cacheValid = true
        transientFailureAt = 0L
        cachedSecretKey = null

        runSuspendCatching {
            val keyStore = KeyStore.getInstance("AndroidKeyStore")
            keyStore.load(null)
            keyStore.deleteEntry(KEY_ALIAS)
        }
    }

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )

    private fun getOrCreateSecretKey(): SecretKey {
        cachedSecretKey?.let { return it }

        val keyStore = KeyStore.getInstance("AndroidKeyStore")
        keyStore.load(null)

        val existingKey = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existingKey != null) {
            cachedSecretKey = existingKey
            return existingKey
        }

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )

        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )

        val generated = generator.generateKey()
        cachedSecretKey = generated
        return generated
    }
}
