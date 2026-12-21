package com.quackify.compose.player

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.quackify.backend.core.store.AppPrefs

/**
 * The ambient backdrop switches: the frame cap every ambient clock obeys
 * and the three surface effects (the mini player bar, the fullscreen phone
 * player, the fullscreen tablet player's shimmer and waves). Held as live
 * state so every clock and surface flips the moment a setting moves,
 * without a restart.
 */
object AmbientOptions {

    private const val PREFS = "quackify.client"

    private const val KEY_FPS_CAP = "ambientBackdropFpsCap"

    private const val KEY_MINI_MESH = "miniMeshShimmerEnabled"

    private const val KEY_NPV_MESH = "npvMeshShimmerEnabled"

    private const val KEY_TABLET_NPV_AMBIENCE = "tabletNpvAmbienceEnabled"

    /**
     * The cap a fresh install settles on: the backdrops are slow, blurred
     * ambient motion, so 24 ticks per second read the same at a far lower
     * sustained GPU load than the full frame rate, which throttled
     * mid-range devices into idle jank.
     */
    const val DEFAULT_FPS_CAP = 24

    /** Stands in for "no cap" in [FPS_CHOICES]: follow the display rate. */
    const val FPS_DISPLAY = 0

    /**
     * The frame caps offered, in cycling order. 12 leans on the battery the
     * hardest for the slowest backdrops, 24 leans less and is the tuned
     * default, 40 reads smoother, 60 silky on high-refresh panels, and
     * [FPS_DISPLAY] uncaps to whatever the display runs at.
     */
    val FPS_CHOICES = listOf(12, 24, 30, 40, 60, FPS_DISPLAY)

    var fpsCap by mutableIntStateOf(DEFAULT_FPS_CAP)
        private set

    var miniMeshShimmer by mutableStateOf(false)
        private set

    var npvMeshShimmer by mutableStateOf(false)
        private set

    var tabletNpvAmbience by mutableStateOf(true)
        private set

    fun load(context: Context) {
        val prefs = AppPrefs.prefs(context, PREFS)
        fpsCap = prefs.getInt(KEY_FPS_CAP, DEFAULT_FPS_CAP)
        miniMeshShimmer = prefs.getBoolean(KEY_MINI_MESH, false)
        npvMeshShimmer = prefs.getBoolean(KEY_NPV_MESH, false)
        tabletNpvAmbience = prefs.getBoolean(KEY_TABLET_NPV_AMBIENCE, true)
    }

    fun setFpsCap(context: Context, value: Int) {
        fpsCap = value
        AppPrefs.edit(context, PREFS).putInt(KEY_FPS_CAP, value).apply()
    }

    fun setMiniMeshShimmer(context: Context, value: Boolean) {
        miniMeshShimmer = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_MINI_MESH, value).apply()
    }

    fun setNpvMeshShimmer(context: Context, value: Boolean) {
        npvMeshShimmer = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_NPV_MESH, value).apply()
    }

    fun setTabletNpvAmbience(context: Context, value: Boolean) {
        tabletNpvAmbience = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_TABLET_NPV_AMBIENCE, value).apply()
    }
}
