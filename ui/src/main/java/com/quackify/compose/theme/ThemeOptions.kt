package com.quackify.compose.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.quackify.backend.core.store.AppPrefs

/**
 * Appearance switches that live below the theme: [pureBlack] swaps the dark
 * gray background for a true #000000 so AMOLED panels switch those pixels
 * off entirely. Held as live state so every surface reading the theme
 * colors flips the moment the toggle moves, without a restart.
 */
object ThemeOptions {

    private const val PREFS = "quackify.client"

    private const val KEY_PURE_BLACK = "pureBlackBackground"

    var pureBlack by mutableStateOf(false)
        private set

    fun load(context: Context) {
        pureBlack = AppPrefs.prefs(context, PREFS).getBoolean(KEY_PURE_BLACK, false)
    }

    fun setPureBlack(context: Context, value: Boolean) {
        pureBlack = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_PURE_BLACK, value).apply()
    }
}
