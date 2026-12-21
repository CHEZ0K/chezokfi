package com.quackify.backend.api

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.sync.Mutex
import com.quackify.backend.core.auth.AccountEpoch
import com.quackify.backend.core.util.runSuspendCatching

object ArtistBanStore {
    private var uris: Set<String> = emptySet()
    private var fetchedAt = 0L
    private val TTL_MS = 5 * 60 * 1000L
    private var lastRefreshOk = false
    private var epoch = 0L
    private val refreshGate = Mutex()

    /** True when the cached set still belongs to the signed-in account. A
     * stale set belongs to whoever was signed in before and is dropped, not
     * served: one account's bans must not leak into the next. */
    private fun epochFresh(): Boolean {
        val now = AccountEpoch.current()
        if (epoch == now) return true
        uris = emptySet()
        fetchedAt = 0L
        epoch = now
        return false
    }

    suspend fun banned(context: Context, artistUri: String): Boolean {
        if (!artistUri.startsWith("spotify:artist:")) return false
        if (!epochFresh()) {
            warm(context)
            return artistUri in uris
        }
        if (artistUri in uris) {
            val fresh = runSuspendCatching { Collection2.contains(context, Collection2.ARTIST_BAN, listOf(artistUri)) }.getOrNull()
            if (fresh != null) {
                uris = if (artistUri in fresh) uris + artistUri else uris - artistUri
                fetchedAt = SystemClock.elapsedRealtime()
            }
            return artistUri in uris
        }
        warm(context)
        return artistUri in uris
    }

    suspend fun warm(context: Context) {
        // A stale epoch drops the set; falling through to the fetch below
        // is what reloads it for the account signed in now.
        if (epochFresh() && SystemClock.elapsedRealtime() - fetchedAt <= TTL_MS) return
        if (!refreshGate.tryLock()) {
            // A concurrent warm is already fetching the set; wait for its
            // result instead of posting a duplicate paging request.
            refreshGate.lock()
            refreshGate.unlock()
            return
        }
        try {
            if (SystemClock.elapsedRealtime() - fetchedAt <= TTL_MS) return
            refresh(context)
        } finally {
            refreshGate.unlock()
        }
    }

    suspend fun forceRefresh(context: Context): Boolean {
        if (!refreshGate.tryLock()) {
            refreshGate.lock()
            refreshGate.unlock()
            return lastRefreshOk
        }
        try {
            return refresh(context)
        } finally {
            refreshGate.unlock()
        }
    }

    private suspend fun refresh(context: Context): Boolean {
        val fresh = runSuspendCatching { Collection2.items(context, Collection2.ARTIST_BAN).toSet() }.getOrNull()
        lastRefreshOk = fresh != null
        if (fresh == null) return false
        uris = fresh
        fetchedAt = SystemClock.elapsedRealtime()
        return true
    }

    fun bannedCached(artistUri: String): Boolean =
        epochFresh() && artistUri.startsWith("spotify:artist:") && artistUri in uris

    fun snapshot(): Set<String> = if (epochFresh()) uris else emptySet()

    fun invalidate() {
        uris = emptySet()
        fetchedAt = 0L
    }
}
