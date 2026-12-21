/*
 *  _   __                          _
 * | | / /                         | |
 * |/ / _ __ ___  ___ _ __   ___ | |_
 *    \| '__/ _ \/ __| '_ \ / _ \| __|
 * |\ \ | |  __/\__ \ |_) | (_) | |_
 * \_| \_|  \___||___/ .__/ \___/ \__|
 *                     | |
 *                     |_|
 *
 * Copyright (c) 2026 23fpsz (Quackify). All Rights Reserved.
 * Original repository: https://github.com/23fpsz/Quackify
 *
 * PROPRIETARY / SOURCE-AVAILABLE MODULE:
 * You may view and audit this source code for personal and educational inspection.
 * Copying, modifying, distributing, or integrating this module (in whole or in part)
 * into any other software or project is strictly prohibited without prior written
 * permission from the author (23fpsz).
 */

package com.quackify.backend.core.store

import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.quackify.backend.core.log.Logs
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The prefs' own crypto: AES/GCM under an Android Keystore key, for the
 * stores that hold credentials — the Spotify session cookies (sp_dc, the
 * custom sp_dc included), access tokens and the chat presence token. The
 * key never leaves the Keystore; only the ciphertext and its IV ride in
 * the database, shaped as `v1:<iv>:<ciphertext>` (Base64, no wrap).
 *
 * A value that does not carry the `v1:` prefix is plaintext and is handed
 * back untouched, so a store's pre-encryption rows stay readable while
 * they wait to be re-put encrypted.
 */
object PrefCrypto {

    private const val KEY_ALIAS = "quackify.prefs"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_LENGTH_BITS = 128
    private const val PREFIX = "v1:"

    /** After a transient Keystore failure, how long callers fall back to
     *  plaintext before the daemon is asked again. */
    private const val TRANSIENT_RETRY_MS = 30_000L

    private val log = Logs.of(Logs.Module.STORE)

    @Volatile
    private var transientFailureAt = 0L

    private var cachedKey: SecretKey? = null

    /** Whether the stored string is one of ours (as opposed to plaintext). */
    fun isEncrypted(value: String): Boolean = value.startsWith(PREFIX)

    /** The value as it must sit in the database: `v1:…` ciphertext, or null
     *  when the Keystore will not answer — the caller then stores the
     *  plaintext rather than lose the write, and the next pass migrates it. */
    @Synchronized
    fun encrypt(value: String): String? {
        if (isEncrypted(value)) return value
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
            val ct = Base64.encodeToString(cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
            "$PREFIX$iv:$ct"
        } catch (e: Exception) {
            transientFailure()
            log.w("prefs crypto: encrypt fell back to plaintext (${e.javaClass.simpleName}: ${e.message})")
            null
        }
    }

    /**
     * The stored value as the app reads it: `v1:…` decrypts, plaintext
     * comes back as it sits, and ciphertext the key can no longer open
     * answers null — the caller treats it as absent, the same policy the
     * Last.fm store keeps: a credential that cannot be read again is gone.
     */
    @Synchronized
    fun decrypt(stored: String): String? {
        if (!isEncrypted(stored)) return stored
        // A busy or restarting Keystore is answered with null until the
        // retry window passes, so the reader sees "no value" for now
        // without wiping anything.
        if (transientFailureAt != 0L &&
            SystemClock.elapsedRealtime() - transientFailureAt < TRANSIENT_RETRY_MS
        ) return null
        return try {
            val sep = stored.indexOf(':', PREFIX.length)
            if (sep < 0) return null
            val iv = Base64.decode(stored.substring(PREFIX.length, sep), Base64.NO_WRAP)
            val ct = Base64.decode(stored.substring(sep + 1), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (e: AEADBadTagException) {
            log.w("prefs crypto: a stored value no longer opens, dropping it")
            null
        } catch (e: Exception) {
            transientFailure()
            log.w("prefs crypto: decrypt unavailable (${e.javaClass.simpleName}: ${e.message})")
            null
        }
    }

    private fun transientFailure() {
        transientFailureAt = SystemClock.elapsedRealtime()
    }

    private fun key(): SecretKey {
        cachedKey?.let { return it }
        val keyStore = KeyStore.getInstance(KEYSTORE)
        keyStore.load(null)
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let {
            cachedKey = it
            return it
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey().also { cachedKey = it }
    }
}