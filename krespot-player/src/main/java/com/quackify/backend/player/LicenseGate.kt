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

package com.quackify.backend.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.quackify.backend.core.log.Logs
import kotlin.random.Random

private val log = Logs.of(Logs.Module.DRM)

private const val GATE_BASE_MS = 2_000L

private const val GATE_MAX_MS = 60_000L

private const val GATE_STEPS = 5

private const val GATE_MAX_STRIKES = 4

private const val GATE_SERVER_CAP_MS = 10 * 60_000L

/**
 * How long a 429 keeps counting. Inside this window a fresh user pick does
 * not reset the escalation, and speculative licence requests (the gapless
 * pre-queue) stay off the endpoint.
 */
private const val STRIKE_DECAY_MS = 90_000L

internal object LicenseGate {

    @Volatile
    private var until = 0L

    @Volatile
    private var strikes = 0

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var timer: Job? = null

    @Volatile
    var onOpen: (() -> Unit)? = null

    /** Fired every time the licence endpoint answers 429, so the app can
     * tell the listener why playback is stalling instead of failing quietly. */
    @Volatile
    var onRateLimited: (() -> Unit)? = null

    @Volatile
    var rateLimited = false

    @Volatile
    var lastStatus = 0

    @Volatile
    private var lastRateLimitAt = 0L

    fun remainingMs(): Long = (until - System.currentTimeMillis()).coerceAtLeast(0L)

    fun hold(status: Int = 429, millis: Long = 0L) {
        strikes++
        lastStatus = status
        rateLimited = status == 429
        if (rateLimited) {
            lastRateLimitAt = System.currentTimeMillis()
            onRateLimited?.invoke()
        }
        log.w("licence refused $status, strike $strikes")
        val escalated = (GATE_BASE_MS shl (strikes - 1).coerceAtMost(GATE_STEPS))
            .coerceAtMost(GATE_MAX_MS)
        val server = millis.coerceIn(0L, GATE_SERVER_CAP_MS)
        val base = maxOf(escalated, server)
        val wait = base + Random.nextLong(0L, (base / 4L).coerceAtLeast(250L))
        val target = System.currentTimeMillis() + wait
        if (target > until) until = target
        log.w("licence gate closed for ${wait / 1000}s (strike $strikes)")
        timer?.cancel()
        if (strikes >= GATE_MAX_STRIKES) {
            log.w("licence keeps being refused, the user has to ask again")
            return
        }
        timer = scope.launch {
            delay(wait + 250L)
            if (remainingMs() > 0L) return@launch
            log.i("licence gate open, asking for the track that was refused")
            onOpen?.invoke()
        }
    }

    /**
     * True while a recent 429 makes a speculative licence request (a pre-queue
     * or prefetch nobody is waiting on yet) likely to be refused again and to
     * push the endpoint's limit further out.
     */
    fun cooling(): Boolean =
        remainingMs() > 0L || System.currentTimeMillis() - lastRateLimitAt < STRIKE_DECAY_MS

    fun resetStrikes() {
        if (strikes == 0) return
        rateLimited = false
        // Every user pick used to zero the strikes, which bought each tap a
        // fresh 2-4-8-16 s auto-retry ladder: four licence requests per tap,
        // 23 licence 429s in three minutes in a field log. Inside the decay window
        // the pick still goes through once, but a refusal keeps escalating
        // (past GATE_MAX_STRIKES nothing retries on its own).
        if (System.currentTimeMillis() - lastRateLimitAt < STRIKE_DECAY_MS) return
        strikes = 0
    }

    fun clear() {
        timer?.cancel()
        timer = null
        rateLimited = false
        lastRateLimitAt = 0L
        if (until == 0L && strikes == 0) return
        until = 0L
        strikes = 0
        log.i("licence gate open")
    }
}
