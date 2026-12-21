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

import android.os.SystemClock
import android.util.Base64
import com.quackify.backend.core.log.Logs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

private val log = Logs.of(Logs.Module.ZEROCONF)

/**
 * The ZeroConf HTTP api a Connect device serves on the LAN: `getInfo` to
 * interrogate it, `addUser` to log the account in on it, the same two
 * requests the official clients walk when they pick a device that is not
 * yet in the account's cluster.
 */
internal object ZeroconfClient {

    const val VERSION = "2.10.0"

    private const val STATUS_OK = 101

    private const val STATUS_LOGIN_FAILED = 202

    private const val STATUS_INVALID_PUBLIC_KEY = 203

    /** A waking device flips its availability within a few seconds. */
    private const val WAKE_POLL_MS = 250L

    private const val WAKE_TIMEOUT_MS = 5_000L

    private const val LOGIN_RETRIES = 5

    private const val LOGIN_RETRY_MS = 250L

    /** How often a device may rotate its key before we stop chasing it. */
    private const val KEY_ROTATIONS = 3

    /**
     * Devices serve self-signed HTTPS, so their certificates can never be
     * verified against anything; the trust manager below only ever holds
     * requests aimed at one LAN device, never at Spotify.
     */
    private val client: OkHttpClient = run {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit

            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), null) }
        OkHttpClient.Builder()
            .sslSocketFactory(ssl.socketFactory, trustAll)
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    /** What an addUser handshake ends with. */
    sealed interface Login {
        /** The device took the credentials; it is waking its session up. */
        data class Ok(val device: LanDevice) : Login

        /** The device answered, but refused the login. */
        data class Refused(val status: Int, val statusString: String) : Login

        /** The device never answered at all, or not in JSON. */
        data class Unreachable(val reason: String) : Login

        /** The device wants an OAuth token this app has no way to mint. */
        data object Unsupported : Login
    }

    /**
     * Reads one device's getInfo, over HTTPS first and plain HTTP for the
     * old boxes that never grew TLS. Returns the device as it introduced
     * itself, or null when it stayed silent.
     */
    suspend fun getInfo(host: String, port: Int, path: String): LanDevice? =
        withContext(Dispatchers.IO) {
            fetch("getInfo", host, port, path, secure = true)?.let {
                return@withContext it.copy(ssl = true)
            }
            fetch("getInfo", host, port, path, secure = false)
        }

    /** Re-reads a device already known, keeping whatever transport it last answered on. */
    suspend fun getInfo(device: LanDevice): LanDevice? {
        // The transport it answered on last time is the one it will answer on
        // again; only a device that never answered gets both tries.
        val first = fetch("getInfo", device.host, device.port, device.path, device.ssl)
        if (first != null) return first
        return fetch("getInfo", device.host, device.port, device.path, !device.ssl)
    }

    private fun fetch(action: String, host: String, port: Int, path: String, secure: Boolean): LanDevice? {
        if (host.isBlank() || port <= 0) return null
        val url = LanDevice(
            deviceId = "", name = "", kind = com.quackify.backend.model.DeviceKind.UNKNOWN,
            brand = "", model = "", publicKey = "", tokenType = "", clientId = "",
            availability = "", host = host, port = port, path = path, seenAtMs = 0L, ssl = secure,
        ).url(action, secure)
        val body = runCatching {
            client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                response.body?.string()
            }
        }.getOrNull() ?: return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (root.optInt("status", 0) != STATUS_OK) {
            log.w("getInfo $host:$port -> status ${root.optInt("status", 0)} " +
                    "'${root.optString("statusString")}'")
            return null
        }
        val deviceId = root.optString("deviceID").orEmpty()
        if (deviceId.isBlank()) return null
        return LanDevice(
            deviceId = deviceId,
            name = root.optString("remoteName")
                .ifBlank { root.optString("modelDisplayName") }
                .ifBlank { "Unknown device" },
            kind = zeroconfKindOf(root.optString("deviceType")),
            brand = root.optString("brandDisplayName").ifBlank { root.optString("brand") },
            model = root.optString("modelDisplayName").ifBlank { root.optString("model") },
            publicKey = root.optString("publicKey").orEmpty(),
            tokenType = root.optString("tokenType").orEmpty(),
            clientId = root.optString("clientID").orEmpty(),
            availability = root.optString("availability").orEmpty(),
            host = host,
            port = port,
            path = path,
            seenAtMs = SystemClock.elapsedRealtime(),
            ssl = secure,
        )
    }

    /**
     * Logs the account in on the device: the addUser handshake with its
     * wake-up round, its login retries and its rotated public key, mirroring
     * what the official clients do when a sleeping speaker is picked.
     *
     * [authData] is the account's access token — the credential a
     * session-based login can hand a device that re-logs itself in.
     */
    suspend fun addUser(device: LanDevice, username: String, authData: ByteArray): Login =
        withContext(Dispatchers.IO) {
            var info = getInfo(device) ?: return@withContext Login.Unreachable(
                "getInfo never answered on ${device.host}:${device.port}"
            )
            log.i("addUser '${info.name}' type=${info.kind} " +
                    "token=${info.tokenType.ifBlank { "default" }} available='${info.availability}'")

            // A device that is still waking answers with a placeholder key; the
            // bare addUser below asks it to load, then we wait for it to settle.
            if (info.availability.equals("NOT-LOADED", ignoreCase = true) ||
                info.publicKey.equals(INVALID_KEY, ignoreCase = true)
            ) {
                log.i("addUser: '${info.name}' is still loading, nudging it awake")
                bareAddUser(info)
                getInfo(info)?.let { info = it }
                val woke = awaitAvailable(info)
                if (woke != null) info = woke
            }

            // Some devices want an OAuth code only their own client can mint.
            if (info.tokenType.equals("authorization_code", ignoreCase = true)) {
                log.w("addUser: '${info.name}' wants an authorization code, which cannot be minted here")
                return@withContext Login.Unsupported
            }

            loginRounds(info, username, authData)
        }

    /** The addUser rounds with their wake-up retries and key rotations. */
    private suspend fun loginRounds(device: LanDevice, username: String, authData: ByteArray): Login {
        var info = device
        var attempt = 0
        var rotations = 0
        while (true) {
            when (val login = loginOnce(info, username, authData)) {
                is Login.Ok -> return login
                is Login.Refused -> {
                    // A rotated public key means the device woke between the
                    // two requests; re-read it and try again with the new one.
                    if (login.status == STATUS_INVALID_PUBLIC_KEY && rotations < KEY_ROTATIONS) {
                        rotations++
                        log.i("addUser: '${info.name}' rotated its public key (round $rotations)")
                        val fresh = getInfo(info)
                        if (fresh != null) {
                            info = fresh
                            continue
                        }
                        return Login.Unreachable("the device rotated its key and went quiet")
                    }
                    if (login.status == STATUS_LOGIN_FAILED && attempt < LOGIN_RETRIES) {
                        attempt++
                        log.w("addUser: '${info.name}' login failed (attempt $attempt), retrying")
                        delay(LOGIN_RETRY_MS)
                        continue
                    }
                    return login
                }
                is Login.Unreachable -> return login
                Login.Unsupported -> return Login.Unsupported
            }
        }
    }

    /** One full addUser round against an awake device. */
    private fun loginOnce(info: LanDevice, username: String, authData: ByteArray): Login {
        if (info.deviceId.isBlank()) return Login.Unreachable("the device named no device id")
        val usePlainToken = info.tokenType.equals("accesstoken", ignoreCase = true)
        val blob: String
        val clientKey: String
        val tokenType: String
        if (usePlainToken) {
            blob = String(authData)
            clientKey = info.clientId
            tokenType = info.tokenType
        } else {
            val keys = ZeroconfCrypto.keyPair()
            blob = ZeroconfCrypto.buildBlob(
                username = username,
                authType = ZeroconfCrypto.AUTH_TYPE_SPOTIFY_TOKEN,
                authData = authData,
                deviceId = info.deviceId,
                remotePublicKeyBase64 = info.publicKey,
                keys = keys,
            )
            clientKey = keys.clientKeyBase64
            tokenType = info.tokenType.ifBlank { "default" }
        }
        val body = FormBody.Builder()
            .add("action", "addUser")
            .add("version", VERSION)
            .add("userName", username)
            .add("loginId", username)
            .add("blob", blob)
            .add("clientKey", clientKey)
            .add("tokenType", tokenType)
            .build()
        val url = info.url("addUser")
        val answer = runCatching {
            client.newCall(Request.Builder().url(url).post(body).build()).execute().use { response ->
                response.body?.string()
            }
        }.getOrNull() ?: return Login.Unreachable("addUser never answered")
        val root = runCatching { JSONObject(answer) }.getOrNull()
            ?: return Login.Unreachable("addUser answered no JSON: ${answer.take(64)}")
        val status = root.optInt("status", 0)
        val statusString = root.optString("statusString").orEmpty()
        if (status == STATUS_OK) {
            log.i("addUser: '${info.name}' accepted the login")
            return Login.Ok(info)
        }
        log.w("addUser: '${info.name}' refused: $status '$statusString' " +
                "spotify=${root.optInt("spotifyError", 0)}")
        return Login.Refused(status, statusString)
    }

    /** The wake-up nudge: addUser with no credentials, so the device loads its session. */
    private fun bareAddUser(info: LanDevice) {
        val body = FormBody.Builder()
            .add("action", "addUser")
            .add("version", VERSION)
            .add("userName", "")
            .add("loginId", "")
            .add("blob", "")
            .add("clientKey", "")
            .add("tokenType", info.tokenType.ifBlank { "default" })
            .add("deviceName", ORIGIN_NAME)
            .add("deviceId", ORIGIN_ID)
            .build()
        runCatching {
            client.newCall(Request.Builder().url(info.url("addUser")).post(body).build())
                .execute().use { response ->
                    log.i("addUser wake nudge -> ${response.code} " +
                            "'${response.body?.string()?.take(96).orEmpty()}'")
                }
        }.onFailure { log.w("addUser wake nudge failed ${it.javaClass.simpleName}: ${it.message}") }
    }

    /** Polls getInfo until the device says it has finished loading. */
    private suspend fun awaitAvailable(info: LanDevice): LanDevice? {
        val start = SystemClock.elapsedRealtime()
        while (SystemClock.elapsedRealtime() - start < WAKE_TIMEOUT_MS) {
            delay(WAKE_POLL_MS)
            val fresh = getInfo(info) ?: continue
            if (!fresh.availability.equals("NOT-LOADED", ignoreCase = true)) return fresh
        }
        log.w("addUser: '${info.name}' never finished loading")
        return null
    }

    /** The base64 of "INVALID", what a still-sleeping device answers with. */
    private val INVALID_KEY = Base64.encodeToString(
        "INVALID".toByteArray(), Base64.NO_WRAP
    )

    /** How this phone introduces itself when a waking device asks who called. */
    private const val ORIGIN_NAME = "Quackify"

    private val ORIGIN_ID = MessageDigest.getInstance("SHA-1")
        .digest(ORIGIN_NAME.toByteArray())
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
