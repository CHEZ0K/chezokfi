package com.quackify.compose.player

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.quackify.backend.core.store.AppPrefs

/**
 * Player niceties that live outside the lyric options: small, optional jumps
 * and flourishes the now-playing screen offers on top of plain playback.
 *
 * Same shape as [LyricsOptions]: compose state that the UI reads directly, a
 * one-time [load] from the shared store, and setters that write through so
 * nothing else has to know where the values live.
 */
object PlayerExtras {

    private const val PREFS = "quackify.client"

    private const val KEY_HIGHLIGHT_JUMP = "songHighlightJumpEnabled"

    /** Whether the player offers a jump to a song's most replayed stretch. */
    var highlightJumpEnabled by mutableStateOf(true)
        private set

    fun load(context: Context) {
        val prefs = AppPrefs.prefs(context, PREFS)
        highlightJumpEnabled = prefs.getBoolean(KEY_HIGHLIGHT_JUMP, true)
    }

    fun setHighlightJumpEnabled(context: Context, value: Boolean) {
        highlightJumpEnabled = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_HIGHLIGHT_JUMP, value).apply()
    }
}
