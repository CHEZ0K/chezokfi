/*
 *  _   __                          _
 * | | / /                         | |
 * | |/ / _ __ ___  ___ _ __   ___ | |_
 * |    \| '__| _ \/ __| '_ \ / _ \| __|
 * |\  \ | |  __/\__ \ |_) | (_) | |_
 * \_| \_/_|  \___||___/ .__/ \___/ \__|
 *                     |_|
 *                     |_|
 *
 * Copyright (c) 2026 23fpsz (Quackify). All Rights Reserved.
 * Original repository: https://github.com/23fpsz/Quackify
 *
 * PROPRIETARY / SOURCE-AVAILABLE MODULE:
 * You may view and audit this source code for personal and educational inspection.
 * Copying, modifying, distributing, or integrating this module (in whole or in part)
 * into any other software or project is strictly prohibited without prior written
 * permission from the author (23fpsz).
 */

package com.quackify.backend.player

import android.content.Context
import com.quackify.backend.player.loudness.LoudnessCache

/**
 * The player's own analysis caches behind one public door: the loudness
 * answers and the automix beat grids both sit in module-internal stores,
 * and a sweep that runs outside the module has nowhere else to reach them
 * from. Clearing leaves every cut unmeasured again, so the next play pays
 * the analysis once more and the corrections rebuild themselves.
 */
object PlayerCaches {

    fun clear(context: Context) {
        LoudnessCache.clear(context)
        GridCache.clear(context)
    }
}
