package com.quackify.compose.player

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.quackify.backend.core.store.AppPrefs

/**
 * Layout choices for the now playing screen. The landscape dual view keeps
 * the app content beside the player as a side pane; turning it off makes the
 * expanded player cover the whole screen instead.
 */
object PlayerViewOptions {

    private const val PREFS = "quackify.client"

    private const val KEY_LANDSCAPE_DUAL = "landscapeDualViewEnabled"

    private const val KEY_FULLSCREEN_LAYOUT = "fullscreenLandscapeLayout"

    private const val KEY_IDLE_MODE = "npvIdleModeEnabled"

    /**
     * Which arrangement the landscape fullscreen player uses. [FullscreenLayout.AUTO]
     * follows the device class (tablets take the tablet arrangement, phones the
     * two-pane one); the other two force one arrangement regardless of the device.
     */
    enum class FullscreenLayout {
        AUTO,
        TABLET,
        PHONE;

        companion object {
            fun fromName(name: String?): FullscreenLayout =
                entries.firstOrNull { it.name == name } ?: AUTO
        }
    }

    var landscapeDualView by mutableStateOf(true)
        private set

    var fullscreenLayout by mutableStateOf(FullscreenLayout.AUTO)
        private set

    /**
     * Ambient Focus: after ten quiet seconds the fullscreen player steps
     * aside — the chrome fades, the timeline thins — and any touch brings
     * it back. Off by default: the quiet step is the listener's call.
     */
    var idleMode by mutableStateOf(false)
        private set

    fun load(context: Context) {
        val prefs = AppPrefs.prefs(context, PREFS)
        landscapeDualView = prefs.getBoolean(KEY_LANDSCAPE_DUAL, true)
        fullscreenLayout = FullscreenLayout.fromName(prefs.getString(KEY_FULLSCREEN_LAYOUT, null))
        idleMode = prefs.getBoolean(KEY_IDLE_MODE, false)
    }

    fun setLandscapeDualView(context: Context, value: Boolean) {
        landscapeDualView = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_LANDSCAPE_DUAL, value).apply()
    }

    fun setFullscreenLayout(context: Context, value: FullscreenLayout) {
        fullscreenLayout = value
        AppPrefs.edit(context, PREFS).putString(KEY_FULLSCREEN_LAYOUT, value.name).apply()
    }

    fun setIdleMode(context: Context, value: Boolean) {
        idleMode = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_IDLE_MODE, value).apply()
    }
}
