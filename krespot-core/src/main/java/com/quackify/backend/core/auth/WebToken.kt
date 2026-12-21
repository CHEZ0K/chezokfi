/*
 *  _   __                          _   
 * | | / /                         | |  
 * | |/ / _ __ ___  ___ _ __   ___ | |_ 
 * |    \| '__/ _ \/ __| '_ \ / _ \| __|
 * | |\  \ | |  __/\__ \ |_) | (_) | |_ 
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

package com.quackify.backend.core.auth

import android.content.Context
import com.quackify.backend.core.webview.cookieManagerOrNull
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.net.Net
import org.json.JSONObject

private val log = Logs.of(Logs.Module.AUTH)

object WebToken {

    /** How an api/token mint attempt ended. A null token alone cannot tell
     *  a refused cookie from an endpoint that never answered, and callers
     *  that run the transport fallback afterwards need exactly that
     *  distinction when the fallback is the one that cannot answer. */
    sealed interface MintOutcome {
        data class Minted(val token: String, val expiresAtMs: Long) : MintOutcome

        /** The server answered and refused the cookie: 401 with an error
         *  body. The session behind it is dead regardless of what any
         *  fallback endpoint later manages to return. */
        data object Refused : MintOutcome

        /** No verdict: unreachable, not-json, or an anonymous token. */
        data object NoVerdict : MintOutcome
    }

    private const val ENDPOINT = "https://open.spotify.com/api/token"
    private const val SERVER_TIME = "https://open.spotify.com/api/server-time"
    private const val ORIGIN = "https://open.spotify.com"

    private const val SECRET = ",7/*F(\"rLJ2oxaKL^f+E1xvP@N"
    private const val VERSION = 61
    private const val PERIOD_SECONDS = 30L
    private const val MODULUS = 1_000_000

    suspend fun mint(context: Context, spDc: String = ""): String? =
        (attempt(context, spDc) as? MintOutcome.Minted)?.token

    /** The mint behind [mint] with the verdict kept: callers that only need
     *  a token keep seeing it through [mint], while verdict-aware callers
     *  learn whether the server itself refused the cookie. */
    suspend fun attempt(context: Context, spDc: String = ""): MintOutcome {
        val cookie = cookieHeader(context, spDc.ifBlank { EncoreAuth.spDc(context) })
        if (cookie.isBlank()) {
            log.w("api/token skipped, there is no sp_dc to mint with")
            return MintOutcome.NoVerdict
        }
        return when (val minted = mintWith(cookie)) {
            is MintOutcome.Minted -> {
                val previous = EncoreAuth.token(context)
                EncoreAuth.saveToken(context, minted.token, minted.expiresAtMs)
                val ttl = if (minted.expiresAtMs > 0L) {
                    "${(minted.expiresAtMs - System.currentTimeMillis()) / 1000L}s"
                } else {
                    "?"
                }
                log.i("api/token ${minted.token.length}B ttl=$ttl changed=${previous != minted.token}")
                minted
            }
            MintOutcome.Refused, MintOutcome.NoVerdict -> minted
        }
    }

    /**
     * Mints a web token for a sp_dc without touching the stored session: the
     * account it belongs to is on its way out, so its token must not
     * overwrite the active account's. Returns the token and its expiry.
     */
    suspend fun peek(context: Context, spDc: String): Pair<String, Long>? {
        if (spDc.isBlank()) {
            log.w("api/token peek skipped, there is no sp_dc")
            return null
        }
        return when (val minted = mintWith("sp_dc=$spDc")) {
            is MintOutcome.Minted -> minted.token to minted.expiresAtMs
            MintOutcome.Refused, MintOutcome.NoVerdict -> null
        }
    }

    private suspend fun mintWith(cookie: String): MintOutcome {
        val server = serverSeconds(cookie)
        val totp = code(System.currentTimeMillis())
        val totpServer = if (server > 0L) code(server * 1000L) else "unavailable"
        val url = "$ENDPOINT?reason=init&productType=web-player" +
                "&totp=$totp&totpServer=$totpServer&totpVer=$VERSION"
        val response = Net.get(url, headers(cookie), tag = "api-token")
        val json = response?.json()
        if (json == null) {
            log.w("api/token ${response?.code ?: "no response"} not-json")
            return MintOutcome.NoVerdict
        }
        if (json.optBoolean("isAnonymous", false)) {
            log.w("api/token ${response.code} came back anonymous")
            return MintOutcome.NoVerdict
        }
        val token = json.optString("accessToken")
        if (token.isBlank()) {
            val refused = response.code == 401 && json.optJSONObject("error") != null
            log.w("api/token ${response.code} no accessToken ${response.body.take(160)}")
            return if (refused) MintOutcome.Refused else MintOutcome.NoVerdict
        }
        return MintOutcome.Minted(
            token,
            json.optLong("accessTokenExpirationTimestampMs", 0L),
        )
    }

    fun code(millis: Long): String {
        val counter = millis / 1000L / PERIOD_SECONDS
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(key(), "HmacSHA1"))
        val message = ByteArray(8)
        var value = counter
        for (index in 7 downTo 0) {
            message[index] = (value and 0xff).toByte()
            value = value shr 8
        }
        val digest = mac.doFinal(message)
        val offset = digest[19].toInt() and 0x0f
        val binary = ((digest[offset].toInt() and 0x7f) shl 24) or
                ((digest[offset + 1].toInt() and 0xff) shl 16) or
                ((digest[offset + 2].toInt() and 0xff) shl 8) or
                (digest[offset + 3].toInt() and 0xff)
        return (binary % MODULUS).toString().padStart(6, '0')
    }

    private fun key(): ByteArray {
        val joined = SECRET.mapIndexed { index, char ->
            (char.code xor (index % 33 + 9)).toString()
        }.joinToString("")
        return joined.toByteArray(Charsets.UTF_8)
    }

    private fun cookieHeader(context: Context, spDc: String): String {
        if (spDc.isNotBlank()) return "sp_dc=$spDc"
        return cookieManagerOrNull()?.getCookie(ORIGIN).orEmpty()
    }

    private suspend fun serverSeconds(cookie: String): Long {
        val response = Net.get(
            SERVER_TIME,
            mapOf(
                "Cookie" to cookie,
                "User-Agent" to EncoreAuth.DESKTOP_UA,
                "Accept" to "application/json, text/plain, */*",
                "Referer" to "$ORIGIN/",
                "Origin" to ORIGIN,
            ),
            tag = "server-time",
        )
        val json: JSONObject = response?.takeIf { it.ok }?.json() ?: return 0L
        return json.optLong("serverTime", 0L)
    }

    private fun headers(cookie: String): Map<String, String> = mapOf(
        "Cookie" to cookie,
        "User-Agent" to EncoreAuth.DESKTOP_UA,
        "Accept" to "application/json, text/plain, */*",
        "Accept-Language" to "en-US,en;q=0.9",
        "Referer" to "$ORIGIN/",
        "Origin" to ORIGIN,
        "Sec-Fetch-Dest" to "empty",
        "Sec-Fetch-Mode" to "cors",
        "Sec-Fetch-Site" to "same-origin",
        "app-platform" to "WebPlayer",
    )
}
