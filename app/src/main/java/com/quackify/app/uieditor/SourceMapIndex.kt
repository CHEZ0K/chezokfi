package com.quackify.app.uieditor

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SourceLocation(
    val file: String,
    val line: Int,
    val note: String = ""
)

/**
 * Resolves tapped UI nodes to exact Kotlin file paths and line numbers using the
 * bundled `assets/ui_source_map.json` index built directly from this repo's sources.
 */
object SourceMapIndex {

    private const val ASSET_NAME = "ui_source_map.json"
    private val timestampRegex = Regex("""^\d+:\d{2}(:\d{2})?(\.\d+)?$""")

    @Volatile
    private var loaded = false
    private var textsMap: Map<String, List<String>> = emptyMap()
    private var resourcesMap: Map<String, List<SourceLocation>> = emptyMap()
    private var patternMap: Map<String, List<SourceLocation>> = emptyMap()

    @Synchronized
    private fun ensureLoaded(context: Context) {
        if (loaded) return
        try {
            val raw = context.assets.open(ASSET_NAME).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(raw)

            val tMap = HashMap<String, List<String>>()
            root.optJSONObject("texts")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val arr = obj.optJSONArray(key) ?: continue
                    tMap[key] = jsonStringList(arr)
                }
            }

            val rMap = HashMap<String, List<SourceLocation>>()
            root.optJSONObject("resources")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val arr = obj.optJSONArray(key) ?: continue
                    rMap[key] = jsonLocations(arr)
                }
            }

            val pMap = HashMap<String, List<SourceLocation>>()
            root.optJSONObject("patterns")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val arr = obj.optJSONArray(key) ?: continue
                    pMap[key] = jsonLocations(arr)
                }
            }

            textsMap = tMap
            resourcesMap = rMap
            patternMap = pMap
        } catch (_: Exception) {
            // Leave maps empty if index couldn't be opened
        } finally {
            loaded = true
        }
    }

    fun resolve(context: Context, node: InspectedNodeInfo): List<SourceLocation> {
        ensureLoaded(context)
        val found = linkedMapOf<String, SourceLocation>()

        fun addLoc(loc: SourceLocation) {
            val key = "${loc.file}:${loc.line}"
            if (!found.containsKey(key)) {
                found[key] = loc
            }
        }

        val candidates = buildList {
            if (node.text.isNotBlank()) add(node.text.trim())
            if (node.contentDescription.isNotBlank()) add(node.contentDescription.trim())
            node.parentChain.split("<-").map { it.trim() }.filter { it.length >= 3 }.forEach { add(it) }
        }

        // 1. Special patterns (e.g. timestamps like "3:01" or "0:42")
        if (candidates.any { timestampRegex.matches(it) }) {
            patternMap["timestamp"].orEmpty().forEach { addLoc(it) }
        }

        // 2. Exact resource string match (EN or RU)
        for (raw in candidates) {
            val norm = raw.lowercase()
            val resNames = textsMap[norm] ?: continue
            for (resName in resNames) {
                resourcesMap[resName].orEmpty().forEach { loc ->
                    addLoc(loc.copy(note = if (loc.note.isBlank()) "R.string.$resName (\"$raw\")" else loc.note))
                }
            }
            if (found.size >= 4) break
        }

        // 3. Direct partial match for slightly decorated labels (e.g. "Об артисте • ...")
        if (found.isEmpty()) {
            val primary = node.text.ifBlank { node.contentDescription }.trim().lowercase()
            if (primary.length >= 4) {
                for ((key, resNames) in textsMap) {
                    if (key.length >= 4 && (primary.contains(key) || key.contains(primary))) {
                        for (resName in resNames) {
                            resourcesMap[resName].orEmpty().forEach { loc ->
                                addLoc(loc.copy(note = "R.string.$resName (~\"$key\")"))
                            }
                        }
                        if (found.size >= 3) break
                    }
                }
            }
        }

        // 4. Fallback to coarse screen hint
        if (found.isEmpty()) {
            val fallbackFiles = node.sourceFileHint
                .split("&")
                .map { it.trim() }
                .filter { it.endsWith(".kt") }
            fallbackFiles.forEach { addLoc(SourceLocation(it, 1, "Файл экрана (${node.screenHint})")) }
        }

        return found.values.take(4)
    }

    private fun jsonStringList(arr: JSONArray): List<String> = buildList {
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "").trim()
            if (s.isNotEmpty()) add(s)
        }
    }

    private fun jsonLocations(arr: JSONArray): List<SourceLocation> = buildList {
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val f = obj.optString("f", "").trim()
            val l = obj.optInt("l", 1).coerceAtLeast(1)
            val note = obj.optString("note", "").trim()
            if (f.isNotEmpty()) add(SourceLocation(f, l, note))
        }
    }
}
