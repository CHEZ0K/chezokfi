package com.quackify.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.setValue
import com.quackify.backend.api.Notifications
import com.quackify.backend.core.log.Logs
import com.quackify.backend.model.ActivityNotification
import com.quackify.backend.model.SelfProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import com.quackify.backend.core.util.runSuspendCatching

private val log = Logs.of(Logs.Module.MAIN)

class ActivityFeedController(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    var feed by mutableStateOf<List<ActivityNotification>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var unread by mutableStateOf(false)
        private set
    var self by mutableStateOf<SelfProfile?>(null)
        private set
    var loadingMore by mutableStateOf(false)
        private set

    val readIds = mutableStateSetOf<String>()

    val hasMore: Boolean get() = forwardCursor.isNotBlank()

    /** Latest read cursor of the last successful feed load. */
    private var cursor = ""

    private var forwardCursor = ""

    /** Bumped by open(); MainActivity's effect reloads on every change. */
    var fetchTick by mutableStateOf(0)
        private set

    /** Opens (or re-opens) the feed: bumps the loader. */
    fun open() {
        fetchTick++
    }

    suspend fun load() {
        loading = true
        failed = false
        coroutineScope {
            val feedJob = async { runSuspendCatching { Notifications.feed(context) }.getOrNull() }
            val selfJob = async { runSuspendCatching { Notifications.selfProfile(context) }.getOrNull() }
            val result = feedJob.await()
            self = selfJob.await()
            if (result != null) {
                feed = result.items
                cursor = result.latestCursor
                forwardCursor = result.forwardCursor
                readIds.clear()
            }
            failed = result == null
            loading = false
            log.i("activity feed loaded items=${result?.items?.size ?: 0} " +
                    "new=${result?.items?.count { it.isNew } ?: 0} failed=${result == null}"
            )
        }
    }

    fun loadMore() {
        if (loadingMore || loading || forwardCursor.isBlank()) return
        scope.launch {
            loadingMore = true
            val next = runSuspendCatching { Notifications.feed(context, forwardCursor) }.getOrNull()
            if (next != null) {
                val known = feed.mapTo(HashSet()) { it.id }
                feed = feed + next.items.filter { it.id !in known }
                cursor = next.latestCursor.ifBlank { cursor }
                forwardCursor = next.forwardCursor
            }
            loadingMore = false
            log.i("activity feed more ${next?.items?.size ?: 0} item(s) ok=${next != null}"
            )
        }
    }

    /** Marks the feed as read, mirroring the web player leaving the panel. */
    fun leave() {
        scope.launch {
            val pending = cursor
            if (pending.isNotBlank()) {
                val ok = runSuspendCatching { Notifications.resetCursor(context, pending) }.getOrDefault(false)
                log.i("activity resetCursor ok=$ok")
            }
            unread = false
        }
    }

    fun markRead(id: String) {
        if (id.isNotBlank()) readIds.add(id)
    }

    /** Refreshes the unread dot; called when the profile drawer opens. */
    fun refreshUnread() {
        scope.launch {
            unread = runSuspendCatching { Notifications.hasUnread(context) }.getOrDefault(false)
        }
    }
}
