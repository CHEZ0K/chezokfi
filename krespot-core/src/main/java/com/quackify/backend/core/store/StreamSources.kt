package com.quackify.backend.core.store

import android.content.Context

enum class StreamSource(val key: String) {
    SPOTIFY("spotify"),
    YT_MUSIC("ytmusic"),
}

object StreamSources {

    const val STORE = "quackify.client"

    const val ORDER_KEY = "streamSourceOrder"

    const val LOCK_KEY = "streamSourceLocked"

    private val DEFAULT_ORDER = listOf(StreamSource.SPOTIFY, StreamSource.YT_MUSIC)

    fun order(context: Context): List<StreamSource> {
        val saved = AppPrefs.prefs(context, STORE).getString(ORDER_KEY, "").orEmpty()
        val parsed = saved.split(',').mapNotNull { token ->
            StreamSource.entries.firstOrNull { it.key == token.trim() }
        }.distinct()
        if (parsed.isEmpty()) return DEFAULT_ORDER
        return parsed + DEFAULT_ORDER.filterNot { it in parsed }
    }

    fun save(context: Context, order: List<StreamSource>) {
        val keys = order.distinct().joinToString(",") { it.key }
        AppPrefs.edit(context, STORE).putString(ORDER_KEY, keys).apply()
    }

    /**
     * The one source a lock has pinned, if any. A lock means business: the
     * locked source rides first and nothing else is ever reached for, so a
     * dying stream surfaces its failure instead of quietly switching.
     */
    fun locked(context: Context): StreamSource? {
        val saved = AppPrefs.prefs(context, STORE).getString(LOCK_KEY, "").orEmpty()
        return StreamSource.entries.firstOrNull { it.key == saved }
    }

    /**
     * Locks [source]: it becomes the primary, and only it is used whatever
     * happens. The source that held the top before — the locked one, if a
     * lock already stood there — steps down exactly one tier; the rest keep
     * their relative order. Only one lock exists at a time.
     */
    fun lock(context: Context, source: StreamSource) {
        val next = order(context).toMutableList()
        next.remove(source)
        next.add(0, source)
        save(context, next)
        AppPrefs.edit(context, STORE).putString(LOCK_KEY, source.key).apply()
    }

    /** Lifts the lock, leaving the order as the lock left it standing. */
    fun unlock(context: Context) {
        AppPrefs.edit(context, STORE).remove(LOCK_KEY).apply()
    }

    /**
     * The sources playback may actually reach: the locked one alone, or
     * the whole order when no lock stands.
     */
    fun stack(context: Context): List<StreamSource> {
        val lock = locked(context) ?: return order(context)
        return listOf(lock)
    }

    fun after(context: Context, source: StreamSource): List<StreamSource> {
        // The locked source stands alone: whatever the order below it says,
        // nothing follows it, so no failure ever hands the track over.
        if (locked(context) == source) return emptyList()
        val order = order(context)
        val index = order.indexOf(source)
        if (index < 0) return emptyList()
        return order.subList(index + 1, order.size)
    }
}
