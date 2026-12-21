/*
 *  _   __                          _   
 * | | / /                         | |  
 * | |/ / _ __ ___  ___ _ __   ___ | |_ 
 * |    \| '__/ _ \/ __| '_ \ / _ \| __|
 * | |\  \ | |  __/\__ \ |_) | (_) | |_ 
 * \_| \_/_|  \___||___/ .__/ \___/ \__|
 *                     | |              
 *                     |_|              
 *
 * Copyright (c) 2026 23fpsz (Quackify). All Rights Reserved.
 * Original repository: https://github.com/23fpsz/Quackify
 *
 * PROPRIETARY / SOURCE-AVAILABLE MODULE:
 * You may view and audit this source code for personal or educational inspection.
 * Copying, modifying, distributing, or integrating this module (in whole or in part)
 * into any other software or project is strictly prohibited without prior written
 * permission from the author (23fpsz).
 */

package com.quackify.backend.core.store

import android.content.Context
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.util.runSuspendCatching

object AppPrefs {

    @Volatile
    private var caches: MutableMap<String, MutableMap<String, AppPrefEntry>>? = null

    private val lock = Any()

    /**
     * The stores that hold credentials — the Spotify sessions (sp_dc, the
     * custom sp_dc included) and access tokens under `quackify_secure`, the
     * chat presence token under `quackify.presence` — never sit in the
     * database as plaintext: their string values ride [PrefCrypto]'s
     * Keystore-backed AES/GCM on every write, and a load that finds a
     * plaintext row (from before the crypto, or written during a Keystore
     * outage) re-puts it encrypted on the spot. Plain settings stores keep
     * their readable rows: nothing in them is a secret, and encrypting
     * every toggle would only cost the reads.
     */
    private val SENSITIVE_STORES = setOf("quackify_secure", "quackify.presence")

    fun prefs(context: Context, store: String): Prefs = Prefs(context.applicationContext, store)

    fun edit(context: Context, store: String): Editor = Editor(context.applicationContext, store)

    fun getString(context: Context, store: String, key: String, default: String? = null): String? {
        val entry = ensure(context, store)[key] ?: return default
        return entry.stringValue ?: default
    }

    fun getLong(context: Context, store: String, key: String, default: Long = 0L): Long {
        val entry = ensure(context, store)[key] ?: return default
        return entry.longValue ?: default
    }

    fun getInt(context: Context, store: String, key: String, default: Int = 0): Int {
        val entry = ensure(context, store)[key] ?: return default
        return entry.longValue?.toInt() ?: default
    }

    fun getBoolean(context: Context, store: String, key: String, default: Boolean = false): Boolean {
        val entry = ensure(context, store)[key] ?: return default
        entry.longValue?.let { return it != 0L }
        entry.stringValue?.let { return it == "true" }
        return default
    }

    fun putString(context: Context, store: String, key: String, value: String?) {
        if (value == null) {
            remove(context, store, key)
            return
        }
        put(context, AppPrefEntry(store = store, key = key, stringValue = value))
    }

    fun putLong(context: Context, store: String, key: String, value: Long) {
        put(context, AppPrefEntry(store = store, key = key, longValue = value))
    }

    fun putInt(context: Context, store: String, key: String, value: Int) {
        put(context, AppPrefEntry(store = store, key = key, longValue = value.toLong()))
    }

    fun putBoolean(context: Context, store: String, key: String, value: Boolean) {
        put(context, AppPrefEntry(store = store, key = key, longValue = if (value) 1L else 0L))
    }

    fun remove(context: Context, store: String, key: String) {
        synchronized(lock) {
            ensure(context, store).remove(key)
            runSuspendCatching { db(context).dao().remove(store, key) }
                .onFailure { Logs.of(Logs.Module.STORE).w("prefs remove '$key' failed: ${it.message}") }
        }
    }

    fun contains(context: Context, store: String, key: String): Boolean =
        ensure(context, store).containsKey(key)

    fun all(context: Context, store: String): Map<String, *> {
        val map = LinkedHashMap<String, Any?>()
        for ([k, e] in ensure(context, store)) {
            when {
                e.stringValue != null -> map[k] = e.stringValue
                e.longValue != null -> map[k] = e.longValue
            }
        }
        return map
    }

    private fun put(context: Context, entry: AppPrefEntry) {
        synchronized(lock) {
            ensure(context, entry.store)[entry.key] = entry
            // A sensitive store's strings land as ciphertext; a Keystore
            // that will not answer falls back to the plaintext write
            // rather than lose the value, and the next load migrates it.
            var stored = entry
            if (entry.store in SENSITIVE_STORES) {
                entry.stringValue?.let { plain ->
                    PrefCrypto.encrypt(plain)?.let { sealed ->
                        stored = entry.copy(stringValue = sealed)
                    }
                }
            }
            // A store write must never take the process down: a corrupted
            // database would otherwise crash on every settings toggle, and
            // the in-memory copy above still carries this session's value.
            runSuspendCatching { db(context).dao().put(stored) }
                .onFailure { Logs.of(Logs.Module.STORE).w("prefs write '${entry.key}' failed: ${it.message}") }
        }
    }

    private fun db(context: Context): AppPrefsDb = AppPrefsDb.get(context.applicationContext)

    private fun ensure(context: Context, store: String): MutableMap<String, AppPrefEntry> {
        val allCaches = caches ?: synchronized(lock) {
            caches ?: mutableMapOf<String, MutableMap<String, AppPrefEntry>>().also { caches = it }
        }
        synchronized(lock) {
            allCaches[store]?.let { return it }
            val app = context.applicationContext
            // A failed preferences setup — a database that will not open, a
            // migration that cannot run — used to throw out of every prefs
            // read, which is to say out of startup itself, over and over: a
            // crash loop. The session falls back to an empty store instead,
            // which the user can still walk out of.
            val map = runSuspendCatching {
                val database = db(app)
                migrate(app, database, store)
                database.dao().all(store).associateBy { it.key }.toMutableMap()
            }.getOrElse {
                Logs.of(Logs.Module.STORE).w(
                    "prefs '$store' did not load (${it.javaClass.simpleName}: ${it.message}), " +
                        "running on an empty store for this session"
                )
                mutableMapOf()
            }
            allCaches[store] = map
            if (store in SENSITIVE_STORES) decryptAtRest(app, store, map)
            return map
        }
    }

    /**
     * What a sensitive store's load leaves behind: every ciphertext row
     * decrypted into the cache, every plaintext row re-filed encrypted (the
     * normal write path, which seals it), and rows the Keystore can no
     * longer open dropped — an unreadable credential is gone, the same
     * policy the Last.fm store keeps, so the app reads as signed out
     * instead of holding a value it can never use.
     */
    private fun decryptAtRest(context: Context, store: String, map: MutableMap<String, AppPrefEntry>) {
        var dropped = 0
        val iterator = map.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next().value
            val value = entry.stringValue ?: continue
            if (!PrefCrypto.isEncrypted(value)) continue
            val decrypted = PrefCrypto.decrypt(value)
            if (decrypted == null) {
                iterator.remove()
                dropped++
                continue
            }
            map[entry.key] = entry.copy(stringValue = decrypted)
        }
        var migrated = 0
        map.values.toList().forEach { entry ->
            val value = entry.stringValue ?: return@forEach
            if (!PrefCrypto.isEncrypted(value)) {
                put(context, entry)
                migrated++
            }
        }
        if (migrated > 0 || dropped > 0) {
            Logs.of(Logs.Module.STORE).i(
                "prefs crypto: '$store' sealed $migrated plaintext row(s), dropped $dropped unreadable"
            )
        }
    }

    private fun migrate(context: Context, database: AppPrefsDb, store: String) {
        val prefs = context.getSharedPreferences(store, Context.MODE_PRIVATE)
        val all = prefs.all
        if (all.isEmpty()) return
        val dao = database.dao()
        for ((key, value) in all) {
            val entry = when (value) {
                is String -> AppPrefEntry(store = store, key = key, stringValue = value)
                is Long -> AppPrefEntry(store = store, key = key, longValue = value)
                is Int -> AppPrefEntry(store = store, key = key, longValue = value.toLong())
                is Boolean -> AppPrefEntry(store = store, key = key, longValue = if (value) 1L else 0L)
                is Float -> AppPrefEntry(store = store, key = key, stringValue = value.toString())
                is Set<*> -> AppPrefEntry(store = store, key = key, stringValue = value.filterIsInstance<String>().joinToString("\u0001"))
                else -> null
            }
            if (entry != null) dao.put(entry)
        }
        prefs.edit().clear().apply()
    }

    class Editor(private val context: Context, private val store: String) {
        private val ops = mutableListOf<() -> Unit>()

        fun putString(key: String, value: String?): Editor {
            ops.add { putString(context, store, key, value) }
            return this
        }

        fun putLong(key: String, value: Long): Editor {
            ops.add { putLong(context, store, key, value) }
            return this
        }

        fun putInt(key: String, value: Int): Editor {
            ops.add { putInt(context, store, key, value) }
            return this
        }

        fun putBoolean(key: String, value: Boolean): Editor {
            ops.add { putBoolean(context, store, key, value) }
            return this
        }

        fun remove(key: String): Editor {
            ops.add { remove(context, store, key) }
            return this
        }

        fun clear(): Editor {
            ops.add {
                synchronized(lock) {
                    ensure(context, store).clear()
                    runSuspendCatching { db(context).dao().clear(store) }
                        .onFailure {
                            Logs.of(Logs.Module.STORE).w("prefs clear '$store' failed: ${it.message}")
                        }
                }
            }
            return this
        }

        fun apply() {
            for (op in ops) op()
        }

        fun commit(): Boolean {
            apply()
            return true
        }
    }

    class Prefs(private val context: Context, private val store: String) {
        fun getString(key: String, default: String?): String? = getString(context, store, key, default)
        fun getLong(key: String, default: Long): Long = getLong(context, store, key, default)
        fun getInt(key: String, default: Int): Int = getInt(context, store, key, default)
        fun getBoolean(key: String, default: Boolean): Boolean = getBoolean(context, store, key, default)
        fun contains(key: String): Boolean = contains(context, store, key)
        val all: Map<String, *> get() = all(context, store)
        fun edit(): Editor = edit(context, store)
    }
}
