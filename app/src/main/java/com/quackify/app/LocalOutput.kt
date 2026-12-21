package com.quackify.app

import android.app.UiModeManager
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.content.res.Configuration

object LocalOutput {
    fun label(context: Context): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return ""
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return when {
            am.isBluetoothA2dpOn -> outputs.firstOrNull { isBluetooth(it.type) }
            am.isWiredHeadsetOn -> outputs.firstOrNull { isWired(it.type) }
            else -> null
        }?.productName?.toString().orEmpty()
    }

    fun isBluetoothActive(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return am.isBluetoothA2dpOn && am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { isBluetooth(it.type) }
    }

    fun isBluetooth(type: Int) = type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
            type == AudioDeviceInfo.TYPE_BLE_SPEAKER

    fun isWired(type: Int) = type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            type == AudioDeviceInfo.TYPE_USB_ACCESSORY

    /**
     * Whether the current output is something the user wears on their head
     * (a Bluetooth headset, a wired pair or a USB headset), as opposed to a
     * loudspeaker they don't. Drives the local row's icon: a headset gets
     * the headset glyph, a Bluetooth or wired speaker gets the speaker one.
     */
    fun isHeadsetWorn(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val current = when {
            am.isBluetoothA2dpOn -> outputs.firstOrNull { isBluetooth(it.type) }
            am.isWiredHeadsetOn -> outputs.firstOrNull { isWired(it.type) }
            else -> null
        } ?: return false
        val type = current.type
        return type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                type == AudioDeviceInfo.TYPE_USB_HEADSET
    }

    /**
     * Whether the phone is currently docked into a car's head unit, so the
     * local device row can wear the car glyph instead of a phone's. Reading
     * the UI mode needs no permission and follows the same signal Android
     * Auto itself uses.
     */
    fun isCarDocked(context: Context): Boolean {
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
            ?: return false
        return uiModeManager.currentModeType == Configuration.UI_MODE_TYPE_CAR
    }
}
