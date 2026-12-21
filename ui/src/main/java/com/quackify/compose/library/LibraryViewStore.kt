/*
 *  _   __                          _
 * | | / /                         | |
 * | |/ / _ __ ___  ___ _ __   ___ | |_
 * |    \| '__| _ \/ __| '_ \ / _ \| __|
 * |\  \ | |  __/\__ \ |_) | (_) | |_
 * \_| \/_|  \___||___/ .__/ \___/ \__|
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

package com.quackify.compose.library

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.quackify.backend.core.store.AppPrefs

/**
 * The library's list/grid toggle. One process-wide flag backed by the client
 * store: the tab and every folder pane read the same object, so they flip
 * together, and the choice survives leaving the screen, switching tabs and
 * restarting the app.
 */
object LibraryViewStore {

    private const val PREFS = "quackify.client"

    private const val KEY_GRID = "libraryGridView"

    /** The library's default skin, as it always was. */
    const val DEFAULT_GRID = false

    var gridView by mutableStateOf(DEFAULT_GRID)
        private set

    /** Reads the stored choice into the live flag; call once from onCreate. */
    fun load(context: Context) {
        gridView = AppPrefs.prefs(context, PREFS).getBoolean(KEY_GRID, DEFAULT_GRID)
    }

    fun setGridView(context: Context, value: Boolean) {
        gridView = value
        AppPrefs.prefs(context, PREFS).edit().putBoolean(KEY_GRID, value).apply()
    }
}
