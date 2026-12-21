package com.quackify.compose.sheets

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.quackify.backend.core.store.AppPrefs
import com.quackify.compose.R

/**
 * The debug override for the connect glyph: while it is not [Force.AUTO],
 * the mini player's Listening on button, the connect sheet's active card and
 * its device rows all wear the picked shape regardless of what the devices
 * themselves answer — the toy the icon mapping gets eyeballed with when a
 * device's kind renders wrong.
 */
object DeviceIconOptions {

    private const val PREFS = "quackify.client"

    private const val KEY_FORCE = "forceDeviceIcon"

    /** The glyph every connect surface wears; AUTO leaves the devices to speak. */
    enum class Force {
        AUTO,
        PHONE,
        TABLET,
        COMPUTER,
        TV,
        SPEAKER,
        CAST,
        CAR,
        HEADPHONES;

        companion object {
            fun fromName(name: String?): Force =
                entries.firstOrNull { it.name == name } ?: AUTO
        }
    }

    var force by mutableStateOf(Force.AUTO)
        private set

    fun load(context: Context) {
        force = Force.fromName(AppPrefs.prefs(context, PREFS).getString(KEY_FORCE, null))
    }

    fun setForce(context: Context, value: Force) {
        force = value
        AppPrefs.edit(context, PREFS).putString(KEY_FORCE, value.name).apply()
    }

    /** The forced glyph, null while the override is off. */
    fun forcedIcon(): Int? = when (force) {
        Force.AUTO -> null
        Force.PHONE -> R.drawable.encore_icon_device_mobile_24
        Force.TABLET -> R.drawable.encore_icon_device_tablet_24
        Force.COMPUTER -> R.drawable.encore_icon_device_computer_24
        Force.TV -> R.drawable.encore_icon_device_tv_24
        Force.SPEAKER -> R.drawable.encore_icon_device_speaker_24
        Force.CAST -> R.drawable.encore_icon_chromecast_connected_24
        Force.CAR -> R.drawable.encore_icon_device_car_24
        Force.HEADPHONES -> R.drawable.encore_icon_device_headphones_24
    }
}
