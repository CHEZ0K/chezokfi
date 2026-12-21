package com.quackify.backend.connect.presence

import android.content.Context
import com.quackify.backend.core.store.AppPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The stored link between this install and one chat-account session.
 *
 * Deliberately *not* keyed by the streaming account: a household often shares
 * one login for the music and each member keeps their own chat profile, and
 * the reverse happens too. Whichever app account is active, the presence
 * publishes to the one chat session the user linked here, so switching
 * streaming accounts mid-session does not silently re-target the card — or
 * blank it.
 *
 * The token is the chat account's own credential, which is the only kind that
 * can set a presence at all. It stays in the private store and is only ever
 * sent back to the service it came from.
 */
object PresenceLinkStore {

    private const val PREFS = "quackify.presence"

    private const val KEY_TOKEN = "sessionToken"
    private const val KEY_NAME = "userName"
    private const val KEY_AVATAR = "userAvatar"
    private const val KEY_STATUS = "statusOverride"

    data class Linked(
        val token: String,
        val userName: String,
        val userAvatarUrl: String?,
        val statusOverride: String,
    )

    private val linkMirror = MutableStateFlow<Linked?>(null)
    private var seeded = false

    /**
     * The stored link as observable state: [save] and [clear] move it the
     * moment they land, so a screen showing the link swaps in place instead
     * of waiting for a re-entry to read the store again.
     */
    fun linkFlow(context: Context): StateFlow<Linked?> {
        synchronized(linkMirror) {
            if (!seeded) {
                seeded = true
                linkMirror.value = read(context)
            }
        }
        return linkMirror
    }

    fun linked(context: Context): Linked? = read(context)

    private fun read(context: Context): Linked? {
        val prefs = AppPrefs.prefs(context, PREFS)
        val token = prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() } ?: return null
        return Linked(
            token = token,
            userName = prefs.getString(KEY_NAME, null).orEmpty(),
            userAvatarUrl = prefs.getString(KEY_AVATAR, null)?.takeIf { it.isNotBlank() },
            statusOverride = prefs.getString(KEY_STATUS, null) ?: "online",
        )
    }

    fun save(context: Context, token: String, userName: String, avatarUrl: String?) {
        AppPrefs.edit(context, PREFS)
            .putString(KEY_TOKEN, token)
            .putString(KEY_NAME, userName)
            .putString(KEY_AVATAR, avatarUrl.orEmpty())
            .apply()
        linkMirror.value = read(context)
    }

    /** The dot Discord draws on the avatar, when the user wants it overridden. */
    fun setStatus(context: Context, status: String) {
        AppPrefs.edit(context, PREFS).putString(KEY_STATUS, status).apply()
        linkMirror.value = read(context)
    }

    fun clear(context: Context) {
        AppPrefs.edit(context, PREFS).clear().apply()
        linkMirror.value = null
    }
}
