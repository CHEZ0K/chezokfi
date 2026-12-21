package com.quackify.compose.bans

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.quackify.backend.api.ArtistBanStore
import com.quackify.backend.core.auth.AccountEpoch
import com.quackify.backend.core.store.AppPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object ArtistBans {
    var uris by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Whether banned artists' rows leave their lists instead of dimming;
     *  loaded once at startup, flipped from Settings. */
    var hideBlocked by mutableStateOf(false)
        private set
    private var loaded = false
    private var lastRefreshAt = 0L
    private var epoch = 0L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        scope.launch {
            var ok = ArtistBanStore.forceRefresh(context)
            var attempt = 0
            while (!ok && attempt < 3) {
                attempt++
                delay(1500L * attempt)
                ok = ArtistBanStore.forceRefresh(context)
            }
            if (ok) uris = ArtistBanStore.snapshot()
        }
    }

    fun refresh(context: Context) {
        val now = SystemClock.elapsedRealtime()
        // The throttle exists for repeated ON_STARTs; a changed account
        // bypasses it so the previous account's bans do not linger for the
        // whole 30s window right after a switch.
        val accountChanged = epoch != AccountEpoch.current()
        if (!accountChanged && now - lastRefreshAt < REFRESH_THROTTLE_MS) return
        epoch = AccountEpoch.current()
        lastRefreshAt = now
        scope.launch {
            if (ArtistBanStore.forceRefresh(context)) uris = ArtistBanStore.snapshot()
        }
    }

    fun setBanned(artistUri: String, banned: Boolean) {
        uris = if (banned) uris + artistUri else uris - artistUri
    }

    fun isBanned(artistUri: String): Boolean =
        artistUri.startsWith("spotify:artist:") && artistUri in uris

    /** True when the artist is banned and the user chose hiding over
     *  dimming — the rows reading it stop emitting entirely. */
    fun isHidden(artistUri: String): Boolean = hideBlocked && isBanned(artistUri)

    fun load(context: Context) {
        hideBlocked = AppPrefs.prefs(context, CLIENT_PREFS).getBoolean(HIDE_BLOCKED_PREF, false)
    }

    fun setHideBlocked(context: Context, value: Boolean) {
        hideBlocked = value
        AppPrefs.edit(context, CLIENT_PREFS).putBoolean(HIDE_BLOCKED_PREF, value).apply()
    }

    private const val REFRESH_THROTTLE_MS = 30_000L
    private const val CLIENT_PREFS = "quackify.client"
    private const val HIDE_BLOCKED_PREF = "hideBlockedArtists"
}
