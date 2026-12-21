/*
 *  _   __                          _
 * | | / /                         | |
 * | |/ / _ __ ___  ___ _ __   ___ | |_
 * |    \| '__| _ \/ __| '_ \ / _ \| __|
 * |\  \ | |  __/\__ \ |_) | (_) | |_
 * \_| \_/_|  \___||___/ .__/ \___/ \__|
 *                     | |
 *                     |_|
 *
 * Copyright (c) 2026 23fpsz (Quackify). All Rights Reserved.
 * Original repository: https://github.com/23fpsz/Quackify
 *
 * PROPRIETARY / SOURCE-AVAILABLE MODULE:
 * You may view and audit this source code for personal or educational inspection.
 * Copying, modifying, distributing, or integrating this module (in whole or in part)
 * into any other software or project is strictly prohibited without prior written
 * permission from the author (23fpsz).
 */

package com.quackify.backend.connect.zeroconf

import android.util.Base64
import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The crypto of the ZeroConf `addUser` login, the same handshake the
 * official clients seal their credentials with.
 *
 * Two layers, the way Spotify designed it:
 *  - an inner credential (username, auth type, auth data) padded to blocks,
 *    whitened and AES-ECB encrypted under a key derived from the target
 *    device's id — this is the "stored credentials" blob a device re-logs
 *    itself in with;
 *  - an outer envelope sealed under a Diffie-Hellman shared secret:
 *    iv || AES-128-CTR(credential blob) || HMAC-SHA1 checksum, so the
 *    credentials never cross the LAN in the clear.
 */
internal object ZeroconfCrypto {

    /** The auth type of a Spotify access token, what the session login mints. */
    const val AUTH_TYPE_SPOTIFY_TOKEN = 3

    private const val GENERATOR = 2

    /** RFC 3526 group 2 (1024-bit) — the modulus every Connect device shares. */
    private val PRIME = BigInteger(1, byteArrayOf(
        0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(),
        0xc9.toByte(), 0x0f.toByte(), 0xda.toByte(), 0xa2.toByte(), 0x21.toByte(), 0x68.toByte(), 0xc2.toByte(), 0x34.toByte(),
        0xc4.toByte(), 0xc6.toByte(), 0x62.toByte(), 0x8b.toByte(), 0x80.toByte(), 0xdc.toByte(), 0x1c.toByte(), 0xd1.toByte(),
        0x29.toByte(), 0x02.toByte(), 0x4e.toByte(), 0x08.toByte(), 0x8a.toByte(), 0x67.toByte(), 0xcc.toByte(), 0x74.toByte(),
        0x02.toByte(), 0x0b.toByte(), 0xbe.toByte(), 0xa6.toByte(), 0x3b.toByte(), 0x13.toByte(), 0x9b.toByte(), 0x22.toByte(),
        0x51.toByte(), 0x4a.toByte(), 0x08.toByte(), 0x79.toByte(), 0x8e.toByte(), 0x34.toByte(), 0x04.toByte(), 0xdd.toByte(),
        0xef.toByte(), 0x95.toByte(), 0x19.toByte(), 0xb3.toByte(), 0xcd.toByte(), 0x3a.toByte(), 0x43.toByte(), 0x1b.toByte(),
        0x30.toByte(), 0x2b.toByte(), 0x0a.toByte(), 0x6d.toByte(), 0xf2.toByte(), 0x5f.toByte(), 0x14.toByte(), 0x37.toByte(),
        0x4f.toByte(), 0xe1.toByte(), 0x35.toByte(), 0x6d.toByte(), 0x6d.toByte(), 0x51.toByte(), 0xc2.toByte(), 0x45.toByte(),
        0xe4.toByte(), 0x85.toByte(), 0xb5.toByte(), 0x76.toByte(), 0x62.toByte(), 0x5e.toByte(), 0x7e.toByte(), 0xc6.toByte(),
        0xf4.toByte(), 0x4c.toByte(), 0x42.toByte(), 0xe9.toByte(), 0xa6.toByte(), 0x3a.toByte(), 0x36.toByte(), 0x20.toByte(),
        0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(),
    ))

    private const val PRIVATE_BITS = 95 * 8

    private val random = SecureRandom()

    /** A fresh client keypair for one addUser handshake. */
    class KeyPair(private val privateKey: BigInteger, publicKey: BigInteger) {
        val clientKeyBase64: String = Base64.encodeToString(minimalBytes(publicKey), Base64.NO_WRAP)

        internal fun sharedSecretWith(remotePublicKeyBase64: String): BigInteger {
            val remote = BigInteger(1, Base64.decode(remotePublicKeyBase64, Base64.NO_WRAP))
            return remote.modPow(privateKey, PRIME)
        }
    }

    fun keyPair(): KeyPair {
        val bytes = ByteArray(PRIVATE_BITS / 8)
        random.nextBytes(bytes)
        val private = BigInteger(1, bytes)
        return KeyPair(private, BigInteger.valueOf(GENERATOR.toLong()).modPow(private, PRIME))
    }

    /**
     * Seals [username], [authType] and [authData] for [deviceId], whose
     * getInfo answered [remotePublicKeyBase64]. The result is what the
     * addUser request carries as its `blob`.
     */
    fun buildBlob(
        username: String,
        authType: Int,
        authData: ByteArray,
        deviceId: String,
        remotePublicKeyBase64: String,
        keys: KeyPair,
    ): String {
        val inner = Base64.encodeToString(encryptCredential(username, authType, authData, deviceId), Base64.NO_WRAP)
        val shared = minimalBytes(keys.sharedSecretWith(remotePublicKeyBase64))
        val baseKey = sha1(shared).copyOf(16)
        val encryptionKey = hmac(baseKey, "encryption".toByteArray()).copyOf(16)
        val checksumKey = hmac(baseKey, "checksum".toByteArray())
        val iv = ByteArray(16).also { random.nextBytes(it) }
        val encrypted = ctr(encryptionKey, iv, inner.toByteArray())
        val checksum = hmac(checksumKey, encrypted)
        val envelope = iv + encrypted + checksum
        return Base64.encodeToString(envelope, Base64.NO_WRAP)
    }

    /**
     * The inner layer: the credential itself, laid out the way the devices
     * parse it — an eye-catcher tagged stream of length-prefixed username,
     * auth type and auth data — then padded to a block, whitened with the
     * block-before-it and encrypted under a key derived from the device id.
     */
    private fun encryptCredential(
        username: String,
        authType: Int,
        authData: ByteArray,
        deviceId: String,
    ): ByteArray {
        val stream = ArrayList<Byte>(16 + username.length + authData.size)
        writeInt(authTypeEyeCatcher, stream)
        writeBytes(username.toByteArray(), stream)
        writeInt(0x50, stream)
        writeInt(authType, stream)
        writeInt(0x51, stream)
        writeBytes(authData, stream)
        val padCount = 16 - (stream.size % 16)
        repeat(padCount - 1) { stream.add(0) }
        stream.add(padCount.toByte())
        val blob = stream.toByteArray()
        for (i in 16 until blob.size) {
            blob[i] = (blob[i].toInt() xor blob[i - 16].toInt()).toByte()
        }
        val secret = sha1(deviceId.toByteArray())
        // The devices derive with the device id's hash as the password and
        // the username as the salt — the same way librespot's with_blob does.
        val derived = pbkdf2HmacSha1(secret, username.toByteArray(), 0x100, 20)
        val key = sha1(derived).copyOf(20) + byteArrayOf(0, 0, 0, 20)
        return ecb(key, blob)
    }

    /**
     * PBKDF2-HMAC-SHA1 over raw bytes, the way the protocol derives: the
     * JCE factory would force the password through a char encoding first,
     * and the devices hash the password bytes as they are.
     */
    private fun pbkdf2HmacSha1(password: ByteArray, salt: ByteArray, iterations: Int, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(password, "HmacSHA1"))
        val out = ByteArray(length)
        var offset = 0
        var block = 1
        while (offset < length) {
            mac.update(salt)
            mac.update(byteArrayOf(
                (block ushr 24).toByte(),
                (block ushr 16).toByte(),
                (block ushr 8).toByte(),
                block.toByte(),
            ))
            var u = mac.doFinal()
            val t = u.copyOf()
            repeat(iterations - 1) {
                u = mac.doFinal(u)
                for (i in t.indices) {
                    t[i] = (t[i].toInt() xor u[i].toInt()).toByte()
                }
            }
            val take = minOf(t.size, length - offset)
            System.arraycopy(t, 0, out, offset, take)
            offset += take
            block++
        }
        return out
    }

    private const val authTypeEyeCatcher = 0x49

    /** A one-or-two byte varint, the framing the credential stream speaks. */
    private fun writeInt(value: Int, out: MutableList<Byte>) {
        if (value < 0x80) {
            out.add(value.toByte())
        } else {
            out.add((0x80 or (value and 0x7f)).toByte())
            out.add((value shr 7).toByte())
        }
    }

    private fun writeBytes(bytes: ByteArray, out: MutableList<Byte>) {
        writeInt(bytes.size, out)
        bytes.forEach { out.add(it) }
    }

    private fun minimalBytes(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        return if (raw.size > 1 && raw[0] == 0.toByte()) raw.copyOfRange(1, raw.size) else raw
    }

    private fun sha1(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-1").digest(bytes)

    private fun hmac(key: ByteArray, message: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(key, "HmacSHA1")) }.doFinal(message)

    private fun ecb(key: ByteArray, padded: ByteArray): ByteArray =
        Cipher.getInstance("AES/ECB/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES")) }
            .doFinal(padded)

    private fun ctr(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray =
        Cipher.getInstance("AES/CTR/NoPadding")
            .apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv)) }
            .doFinal(data)
}
