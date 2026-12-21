/*
 *  _   __                          _
 * | | / /                         | |
 * |/ / _ __ ___  ___ _ __   ___ | |_
 *    \| '__/ _ \/ __| '_ \ / _ \| __|
 * |\  \ | |  __/\__ \ |_) | (_) | |_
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

package com.quackify.backend.library

import android.content.Context
import android.util.LruCache
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.net.Pathfinder
import org.json.JSONArray
import org.json.JSONObject

private val log = Logs.of(Logs.Module.PATHFINDER)

object ExtractedColorsSource {

    private const val OP_EXTRACTED = "fetchExtractedColors"
    private const val OP_DYNAMIC = "getDynamicColorsByUris"
    private const val CACHE_LIMIT = 64

    data class ExtractedColor(
        val colorDark: String,
        val colorLight: String,
        val colorRaw: String,
    )

    data class DynamicColor(
        val backgroundBase: Int,
        val backgroundTintedBase: Int,
        val textBase: Int,
        val textSubdued: Int,
    )

    private val extractedCache = LruCache<String, ExtractedColor>(CACHE_LIMIT)
    private val dynamicCache = LruCache<String, DynamicColor>(CACHE_LIMIT)

    suspend fun extracted(context: Context, imageUrl: String): ExtractedColor? {
        if (imageUrl.isBlank()) return null
        extractedCache.get(imageUrl)?.let { return it }
        val token = EncoreAuth.token(context)
        if (token.isBlank()) return null
        val variables = JSONObject().put("imageUris", JSONArray().put(imageUrl)).toString()
        val data = Pathfinder.queryPost(context, token, OP_EXTRACTED, variables) ?: run {
            return null
        }
        val node = data.optJSONObject("data")
            ?.optJSONArray("extractedColors")
            ?.optJSONObject(0)
        val color = node?.let { parseExtracted(it) }
        if (color != null) extractedCache.put(imageUrl, color)
        if (color == null) log.w("extracted colors: none for $imageUrl")
        return color
    }

    suspend fun dynamic(context: Context, imageUrl: String): DynamicColor? {
        if (imageUrl.isBlank()) return null
        dynamicCache.get(imageUrl)?.let { return it }
        val token = EncoreAuth.token(context)
        if (token.isBlank()) return null
        val variables = JSONObject().put("imageUris", JSONArray().put(imageUrl)).toString()
        val data = Pathfinder.queryPost(context, token, OP_DYNAMIC, variables) ?: run {
            return null
        }
        val dark = data.optJSONObject("data")
            ?.optJSONArray("dynamicColors")
            ?.optJSONObject(0)
            ?.optJSONObject("dark")
        val color = dark?.let { parseDynamic(it) }
        if (color != null) dynamicCache.put(imageUrl, color)
        if (color == null) log.w("dynamic colors: none for $imageUrl")
        return color
    }

    private fun parseExtracted(node: JSONObject): ExtractedColor? {
        val dark = node.optJSONObject("colorDark") ?: return null
        if (dark.optBoolean("isFallback", false)) return null
        val darkHex = dark.optString("hex")
        if (!darkHex.startsWith("#") || darkHex.length != 7) return null
        val lightHex = node.optJSONObject("colorLight")?.optString("hex").orEmpty()
        val rawHex = node.optJSONObject("colorRaw")?.optString("hex").orEmpty()
        return ExtractedColor(
            colorDark = darkHex,
            colorLight = lightHex.takeIf { it.startsWith("#") && it.length == 7 }.orEmpty(),
            colorRaw = rawHex.takeIf { it.startsWith("#") && it.length == 7 }.orEmpty(),
        )
    }

    private fun parseDynamic(dark: JSONObject): DynamicColor? {
        val high = dark.optJSONObject("highContrast") ?: return null
        val base = high.optJSONObject("backgroundBase") ?: return null
        val tinted = high.optJSONObject("backgroundTintedBase") ?: return null
        val text = high.optJSONObject("textBase") ?: return null
        val subdued = high.optJSONObject("textSubdued") ?: return null
        return DynamicColor(
            backgroundBase = rgbOf(base),
            backgroundTintedBase = rgbOf(tinted),
            textBase = rgbOf(text),
            textSubdued = rgbOf(subdued),
        )
    }

    private fun rgbOf(node: JSONObject): Int =
        (node.optInt("alpha", 255) shl 24) or
            (node.optInt("red") shl 16) or
            (node.optInt("green") shl 8) or
            node.optInt("blue")
}
