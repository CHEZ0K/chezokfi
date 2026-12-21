package com.quackify.app

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.quackify.backend.core.log.Logs
import com.quackify.backend.library.Krespot
import com.quackify.backend.model.PlaylistMember
import com.quackify.backend.model.PlaylistPermissions
import com.quackify.compose.components.QuackifyToastState
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private val log = Logs.of(Logs.Module.MAIN)

class PlaylistContributorController(
    private val context: Context,
    private val playlistUri: String,
    private val scope: CoroutineScope,
    private val toast: QuackifyToastState? = null,
) {
    var permissions by mutableStateOf<PlaylistPermissions?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var busyIds by mutableStateOf<Set<String>>(emptySet())
        private set

    fun refresh() {
        if (!playlistUri.startsWith("spotify:playlist:")) return
        scope.launch {
            loading = true
            val result = try {
                Krespot.playlists.permissions(context, playlistUri)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Throwable) {
                null
            }
            permissions = result
            loading = false
            log.i("contributors '$playlistUri' -> ${result?.members?.size ?: 0} member(s) " +
                    "admin=${result?.canAdministratePermissions == true}"
            )
        }
    }

    private fun mutate(userId: String, label: String, errorRes: Int, block: suspend () -> Boolean) {
        scope.launch {
            busyIds = busyIds + userId
            try {
                val ok = try {
                    block()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (failure: Throwable) {
                    false
                }
                log.i("$label $userId on '$playlistUri' ok=$ok")
                if (ok) {
                    refresh()
                } else {
                    toast?.show(context.getString(errorRes))
                }
            } finally {
                busyIds = busyIds - userId
            }
        }
    }

    fun add(userId: String) = mutate(userId, "add contributor", R.string.couldnt_add_contributor) {
        Krespot.playlists.setMemberPermission(context, playlistUri, userId, PlaylistMember.PERMISSION_CONTRIBUTOR)
    }

    fun removeAsContributor(userId: String) = mutate(userId, "remove contributor", R.string.couldnt_remove_contributor) {
        Krespot.playlists.setMemberPermission(context, playlistUri, userId, PlaylistMember.PERMISSION_VIEWER)
    }

    fun removeFromPlaylist(userId: String) = mutate(userId, "remove member", R.string.couldnt_remove_from_playlist) {
        Krespot.playlists.removeMember(context, playlistUri, userId)
    }
}

/** One controller per open playlist; switching playlists starts from a clean state. */
@Composable
fun rememberPlaylistContributorController(
    context: Context,
    playlistUri: String,
    toast: QuackifyToastState? = null,
): PlaylistContributorController {
    val scope = rememberCoroutineScope()
    return remember(playlistUri, toast) {
        PlaylistContributorController(context.applicationContext, playlistUri, scope, toast)
    }
}