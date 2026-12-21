package com.quackify.compose

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.quackify.backend.core.store.AppPrefs

private const val CLIENT_STORE = "quackify.client"
private const val HIDDEN_PREF = "hidePodcasts"

/**
 * The music-only switch: some listeners never touch a podcast, and the app
 * stops showing them one — home shelves and chips, search tabs and results,
 * the library's podcast rows, What's New and the browse categories all read
 * this one flag. Episode and show pages themselves stay reachable for
 * anything that still links to them; what hides is the browsing surface
 * that offers podcasts unprompted.
 */
object PodcastOptions {

    var hidden by mutableStateOf(false)
        private set

    fun load(context: Context) {
        hidden = AppPrefs.prefs(context, CLIENT_STORE).getBoolean(HIDDEN_PREF, false)
    }

    fun setHidden(context: Context, on: Boolean) {
        hidden = on
        AppPrefs.prefs(context, CLIENT_STORE).edit().putBoolean(HIDDEN_PREF, on).apply()
    }
}
