/*
 *  _   __                          _
 * | | / /                         | |
 * | |/ / _ __ ___  ___ _ __   ___ | |_
 * |    \| '__| _ \/ __| '_ \ / _ \| __|
 * |\  \ | |  __/\__ \ |_) | (_) | |_
 * \_| \_/_|  \___||___/ .__/ \___/ \__|
 *                     |_|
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

package com.quackify.backend.player.loudness

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.tanh

/**
 * The real-time half of the volume normalizer: every decoded frame rides
 * through this processor on its way to the device, scaled by the target
 * gain. The gain never steps — it walks linearly over [RAMP_MS] from
 * wherever it stood to wherever it was asked to go, spread across
 * whatever frames arrive — and a soft knee above -1 dBFS catches
 * whatever the gain pushes past the ceiling, so a positive correction
 * cannot buy its loudness with clipping.
 */
internal class GainProcessor : BaseAudioProcessor() {

    @Volatile
    private var targetLinear = 1f

    private var currentLinear = 1f

    private var rampFramesLeft = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    /**
     * The gain the chain should settle at, as decibels. The walk takes
     * about [RAMP_MS] regardless of the jump's size, so a correction that
     * lands mid-song fades in instead of popping.
     */
    fun setTargetDb(db: Double) {
        targetLinear = 10.0.pow(db / 20.0).toFloat().coerceIn(MIN_LINEAR, MAX_LINEAR)
    }

    fun resetGain() {
        targetLinear = 1f
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val floatEncoding = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (floatEncoding) 4 else 2
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val frameBytes = bytesPerSample * channels
        val frames = if (frameBytes > 0) inputBuffer.remaining() / frameBytes else 0
        if (rampFramesLeft <= 0L && abs(targetLinear - currentLinear) > 1e-5f) {
            val rate = inputAudioFormat.sampleRate
            rampFramesLeft = if (rate > 0) rate.toLong() * RAMP_MS / 1000L else frames.toLong().coerceAtLeast(1L)
        }
        val step = if (rampFramesLeft > 0L) (targetLinear - currentLinear) / rampFramesLeft else 0f
        val replaced = replaceOutputBuffer(inputBuffer.remaining())
        // The walk advances once per frame, not once per sample: a frame's
        // channels share one gain so the image never tilts, and a stereo
        // ramp keeps its whole [RAMP_MS] instead of halving it.
        var walked = 0
        if (floatEncoding) {
            while (inputBuffer.remaining() >= frameBytes) {
                val frameGain = currentLinear
                for (channel in 0 until channels) {
                    val sample = inputBuffer.float
                    replaced.putFloat(limit(sample * frameGain))
                }
                currentLinear += step
                ++walked
            }
            while (inputBuffer.hasRemaining()) {
                val sample = inputBuffer.float
                replaced.putFloat(limit(sample * currentLinear))
            }
        } else {
            while (inputBuffer.remaining() >= frameBytes) {
                val frameGain = currentLinear
                for (channel in 0 until channels) {
                    val sample = inputBuffer.short / 32768f
                    val limited = limit(sample * frameGain)
                    val bits = (limited * 32767f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    replaced.putShort(bits.toShort())
                }
                currentLinear += step
                ++walked
            }
            while (inputBuffer.hasRemaining()) {
                val sample = inputBuffer.short / 32768f
                val limited = limit(sample * currentLinear)
                val bits = (limited * 32767f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                replaced.putShort(bits.toShort())
            }
        }
        rampFramesLeft = (rampFramesLeft - walked).coerceAtLeast(0L)
        if (rampFramesLeft == 0L) currentLinear = targetLinear
        replaced.flip()
    }

    /**
     * The soft ceiling: untouched below [KNEE_START], then a tanh curve
     * that leans toward full scale without ever crossing it. A -1 dBFS
     * input still lands under the ceiling, and anything the gain pushed
     * above it is bent rather than cut.
     */
    private fun limit(sample: Float): Float {
        val magnitude = abs(sample)
        if (magnitude <= KNEE_START) return sample
        val over = (magnitude - KNEE_START) / (1f - KNEE_START)
        val bent = KNEE_START + (1f - KNEE_START) * tanh(over)
        return bent * sign(sample)
    }

    private companion object {
        const val RAMP_MS = 100L
        const val KNEE_START = 0.89f
        const val MIN_LINEAR = 0.0631f
        const val MAX_LINEAR = 3.9811f
    }
}
