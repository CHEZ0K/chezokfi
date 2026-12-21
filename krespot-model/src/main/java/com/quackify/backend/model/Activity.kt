/*
 *  _   __                          _   
 * | | / /                         | |  
 * | |/ / _ __ ___  ___ _ __   ___ | |_ 
 * |    \| '__/ _ \/ __/ '_ \ / _ \| __|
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

package com.quackify.backend.model

/** One entry of the gander notification feed (saved playlist, new collaborator, new follower...). */
data class ActivityNotification(
    val id: String,
    val title: String,
    val createdTimestamp: String,
    val actionUri: String,
    val actionType: String,
    val actorNames: List<String> = emptyList(),
    val entityImageUrl: String = "",
    val entityUri: String = "",
    val isNew: Boolean = false,
) {
    val primaryActor: String get() = actorNames.firstOrNull().orEmpty()

    // SimpleDateFormat instead of java.time.Instant — the app runs from API
    // 24, and java.time only exists from API 26: on Android 7 the old parse
    // died with a NoClassDefFoundError that read here as "no timestamp".
    private val parsedAt: Long
        get() = runCatching {
            val seconds = ISO.parse(createdTimestamp.substringBefore('.'))?.time
                ?: return@runCatching 0L
            val fraction = createdTimestamp.substringAfter('.', "")
                .take(3).padEnd(3, '0').toIntOrNull() ?: 0
            seconds + fraction
        }.getOrDefault(0L)

    val atMillis: Long get() = parsedAt

    private companion object {
        private val ISO = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
            isLenient = false
        }
    }
}

/** The parsed answer of gander/v2/GetNotifications. */
data class ActivityFeed(
    val items: List<ActivityNotification> = emptyList(),
    val latestCursor: String = "",
    val forwardCursor: String = "",
)

/** The current user as described by the profileAttributes persisted query. */
data class SelfProfile(
    val accountId: String = "",
    val name: String = "",
    val username: String = "",
    val uri: String = "",
    val avatarUrl: String = "",
    val avatarBackgroundColor: Int = 0,
    val socialHandle: String = "",
)
