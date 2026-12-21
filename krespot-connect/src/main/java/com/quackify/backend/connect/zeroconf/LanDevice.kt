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

import com.quackify.backend.model.DeviceKind

/**
 * A Spotify Connect device found on the local network through mDNS
 * (`_spotify-connect._tcp`) and interrogated over its ZeroConf HTTP api.
 *
 * The cluster the dealer mirrors only names devices that already hold a
 * backend session, so idle speakers, consoles and TVs are invisible to it
 * even though they advertise themselves on the LAN. The official clients
 * find those with the same mDNS browse this model is the result of.
 */
data class LanDevice(
    /** The deviceID of the getInfo response; doubles as the transfer target once activated. */
    val deviceId: String,
    /** remoteName — what the account's device list should display. */
    val name: String,
    val kind: DeviceKind,
    /** brandDisplayName / modelDisplayName of the getInfo response. */
    val brand: String,
    val model: String,
    /** The device's Diffie-Hellman public key (base64), needed to seal the login blob. */
    val publicKey: String,
    /** The credential flavour the device expects on addUser ("accesstoken", "default", ...). */
    val tokenType: String,
    /** clientID of the getInfo response; some devices want it instead of a DH key. */
    val clientId: String,
    /** "NOT-LOADED" while the device is still waking up its Spotify session. */
    val availability: String,
    /** mDNS host and port of the device's HTTP server. */
    val host: String,
    val port: Int,
    /** CPath TXT record; the path the ZeroConf api is served under, default "/". */
    val path: String,
    /** When the device last answered getInfo, elapsed-realtime ms. */
    val seenAtMs: Long,
    /** Devices speak HTTPS by default; some old ones answer plain HTTP. */
    val ssl: Boolean = true,
) {
    /** The url the ZeroConf [action] is served under. */
    fun url(action: String, secure: Boolean = ssl): String {
        val base = path.ifBlank { "/" }.trimEnd('/')
        val scheme = if (secure) "https" else "http"
        val suffix = if (base.isEmpty()) "" else base
        return "$scheme://$host:$port$suffix?action=$action&version=${ZeroconfClient.VERSION}"
    }
}

/** deviceType strings of the getInfo response, the same vocabulary the cluster uses. */
internal fun zeroconfKindOf(type: String): DeviceKind = when (type.uppercase()) {
    "COMPUTER" -> DeviceKind.COMPUTER
    "SMARTPHONE" -> DeviceKind.PHONE
    "TABLET" -> DeviceKind.TABLET
    "SPEAKER" -> DeviceKind.SPEAKER
    "TV" -> DeviceKind.TV
    "AUTOMOBILE" -> DeviceKind.CAR
    "GAME_CONSOLE" -> DeviceKind.CONSOLE
    "AVR" -> DeviceKind.RECEIVER
    "STB" -> DeviceKind.STICK
    "AUDIO_DONGLE" -> DeviceKind.DONGLE
    "CAST_VIDEO", "CAST_AUDIO" -> DeviceKind.CAST
    else -> DeviceKind.UNKNOWN
}
