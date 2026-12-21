package com.quackify.compose.util

import android.view.Window
import android.view.WindowManager

/**
 * Reference counting for the window's keep-awake flag. The flag is a single
 * bit on the window, but the now-playing screen has several independent
 * owners for it: the video canvas, the ambient idle stage, the lyrics
 * reader (the stored setting plus CoolLyrics' own borrow) and the transcript
 * view. Letting any one of them clear the bit outright lets a disarm clobber
 * a hold another owner still needs — the exact way CoolLyrics lost its
 * keep-awake the moment the reader was left and re-entered: the idle stage
 * armed while away, disarmed on the way back in, and its unconditional
 * clear wiped the flag the reader had set and would not re-set, because its
 * own key had never changed.
 *
 * Each owner acquires a [Handle] while it wants the screen awake and
 * releases exactly that handle on dispose. The flag itself is only ever
 * raised on the first acquire and only dropped on the last release, so
 * holds overlap freely and the bit always reflects the union of the
 * owners' intents. The counter is keyed per window, so a split-pane or
 * dialog window never fights the activity's own.
 */
internal object KeepScreenOnWindow {

    private val holds = HashMap<Window, Int>()

    internal class Handle internal constructor(private val window: Window) {
        fun release() = releaseHold(window)
    }

    fun acquire(window: Window): Handle {
        val held = holds[window] ?: 0
        holds[window] = held + 1
        if (held == 0) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        return Handle(window)
    }

    private fun releaseHold(window: Window) {
        val remaining = (holds[window] ?: 1) - 1
        if (remaining > 0) {
            holds[window] = remaining
        } else {
            holds.remove(window)
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}
