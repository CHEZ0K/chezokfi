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
 * You may view and audit this source code for personal and educational inspection.
 * Copying, modifying, distributing, or integrating this module (in whole or in part)
 * into any other software or project is strictly prohibited without prior written
 * permission from the author (23fpsz).
 */

package com.quackify.compose.sheets

import com.quackify.backend.model.DeviceKind
import com.quackify.compose.R

/**
 * One place that turns a device kind into its icon, so the mini player's
 * connect button, the connect sheet's rows and its "Listening on" header
 * stop disagreeing about what a thing looks like. Every kind that means
 * "sound comes out of a box you wear" maps to the headset; every kind
 * that means "sound comes out of a box you don't wear" maps to the
 * speaker; a car is a car.
 */
object DeviceIcons {

    fun of(kind: DeviceKind?): Int = when (kind) {
        DeviceKind.COMPUTER, DeviceKind.CONSOLE, DeviceKind.UNKNOWN, null ->
            R.drawable.encore_icon_device_computer_24
        DeviceKind.SPEAKER -> R.drawable.encore_icon_device_speaker_24
        DeviceKind.TV, DeviceKind.STICK, DeviceKind.RECEIVER, DeviceKind.DONGLE ->
            R.drawable.encore_icon_device_tv_24
        DeviceKind.PHONE -> R.drawable.encore_icon_device_mobile_24
        DeviceKind.TABLET -> R.drawable.encore_icon_device_tablet_24
        DeviceKind.CAR -> R.drawable.encore_icon_device_car_24
        DeviceKind.CAST -> R.drawable.encore_icon_chromecast_connected_24
        DeviceKind.HEADPHONES -> R.drawable.encore_icon_device_headphones_24
    }

    /**
     * The icon of the device the stream actually lands on: a remote Connect
     * target wears its kind's shape, while local playback rides the sink it
     * plays through — a bluetooth sink wears its own shape (headphones read
     * as headphones, a car as a car) and the bare phone falls back to its
     * glyph. A forced debug glyph answers for every shape at once.
     */
    fun activeDeviceIcon(kind: DeviceKind?, isLocal: Boolean, bluetoothIcon: Int? = null): Int {
        DeviceIconOptions.forcedIcon()?.let { return it }
        return when {
            isLocal && bluetoothIcon != null -> bluetoothIcon
            isLocal -> R.drawable.encore_icon_device_mobile_24
            else -> of(kind)
        }
    }
}
