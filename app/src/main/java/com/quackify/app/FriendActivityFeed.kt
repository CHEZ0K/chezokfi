package com.quackify.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.quackify.backend.api.FriendActivity
import com.quackify.backend.core.auth.AccountEpoch
import com.quackify.backend.core.log.Logs
import com.quackify.backend.model.FriendActivityEntry
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val log = Logs.of(Logs.Module.MAIN)

class FriendActivityFeedController(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private var entries by mutableStateOf<List<FriendActivityEntry>>(emptyList())
    private var entriesEpoch = AccountEpoch.current()

    val feed: List<FriendActivityEntry>
        get() = if (entriesEpoch == AccountEpoch.current()) entries else emptyList()
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var fetchTick by mutableStateOf(0)
        private set

    private val loadGate = Mutex()

    fun open() {
        fetchTick++
    }

    suspend fun load() {
        loadGate.withLock {
            loading = true
            failed = false
            val epoch = AccountEpoch.current()
            val result = try {
                FriendActivity.feed(context)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Throwable) {
                null
            }
            if (epoch != AccountEpoch.current()) {
                loading = false
                return
            }
            if (result != null) {
                entriesEpoch = epoch
                entries = result.entries
            }
            failed = result == null
            loading = false
            log.i("friend feed loaded items=${result?.entries?.size ?: 0} failed=${result == null}")
        }
    }

    fun refreshSilently() {
        scope.launch {
            val epoch = AccountEpoch.current()
            val result = try {
                FriendActivity.feed(context)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Throwable) {
                null
            } ?: return@launch
            if (epoch != AccountEpoch.current()) return@launch
            entriesEpoch = epoch
            entries = result.entries
            log.i("friend feed refreshed items=${result.entries.size}")
        }
    }
}
