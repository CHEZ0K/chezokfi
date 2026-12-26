package com.quackify.app.uieditor

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

enum class EditorMode(val label: String) {
    BROWSE("Обычный"),
    DELETE("Удалить"),
    EDIT("Править")
}

enum class EditItemType {
    DELETE,
    EDIT
}

data class NodeRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)

    fun contains(x: Float, y: Float): Boolean =
        x >= left && x <= right && y >= top && y <= bottom

    fun area(): Long = width.toLong() * height.toLong()

    fun toJson(): JSONObject = JSONObject().apply {
        put("left", left)
        put("top", top)
        put("right", right)
        put("bottom", bottom)
    }

    companion object {
        fun fromJson(obj: JSONObject?): NodeRect {
            if (obj == null) return NodeRect(0, 0, 0, 0)
            return NodeRect(
                left = obj.optInt("left", 0),
                top = obj.optInt("top", 0),
                right = obj.optInt("right", 0),
                bottom = obj.optInt("bottom", 0)
            )
        }
    }
}

data class InspectedNodeInfo(
    val rect: NodeRect,
    val className: String,
    val text: String,
    val contentDescription: String,
    val resourceId: String,
    val isClickable: Boolean,
    val isScrollable: Boolean,
    val depth: Int,
    val parentChain: String,
    val screenHint: String,
    val sourceFileHint: String
) {
    val shortClass: String
        get() = className.substringAfterLast('.').ifBlank { "Node" }

    val displayLabel: String
        get() = when {
            text.isNotBlank() -> text.take(40)
            contentDescription.isNotBlank() -> contentDescription.take(40)
            resourceId.isNotBlank() -> resourceId.substringAfterLast('/').take(40)
            else -> shortClass
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("rect", rect.toJson())
        put("className", className)
        put("text", text)
        put("contentDescription", contentDescription)
        put("resourceId", resourceId)
        put("isClickable", isClickable)
        put("isScrollable", isScrollable)
        put("depth", depth)
        put("parentChain", parentChain)
        put("screenHint", screenHint)
        put("sourceFileHint", sourceFileHint)
    }

    companion object {
        fun fromJson(obj: JSONObject): InspectedNodeInfo = InspectedNodeInfo(
            rect = NodeRect.fromJson(obj.optJSONObject("rect")),
            className = obj.optString("className", ""),
            text = obj.optString("text", ""),
            contentDescription = obj.optString("contentDescription", ""),
            resourceId = obj.optString("resourceId", ""),
            isClickable = obj.optBoolean("isClickable", false),
            isScrollable = obj.optBoolean("isScrollable", false),
            depth = obj.optInt("depth", 0),
            parentChain = obj.optString("parentChain", ""),
            screenHint = obj.optString("screenHint", ""),
            sourceFileHint = obj.optString("sourceFileHint", "")
        )
    }
}

data class UiEditItem(
    val id: String,
    val type: EditItemType,
    val node: InspectedNodeInfo,
    val note: String = "",
    val maskColorArgb: Int = 0xFF000000.toInt(),
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("type", type.name)
        put("node", node.toJson())
        put("note", note)
        put("maskColorArgb", maskColorArgb)
        put("createdAt", createdAt)
    }

    companion object {
        fun fromJson(obj: JSONObject): UiEditItem? {
            val nodeObj = obj.optJSONObject("node") ?: return null
            val type = runCatching {
                EditItemType.valueOf(obj.optString("type", EditItemType.DELETE.name))
            }.getOrDefault(EditItemType.DELETE)
            return UiEditItem(
                id = obj.optString("id", System.currentTimeMillis().toString()),
                type = type,
                node = InspectedNodeInfo.fromJson(nodeObj),
                note = obj.optString("note", ""),
                maskColorArgb = obj.optInt("maskColorArgb", 0xFF000000.toInt()),
                createdAt = obj.optLong("createdAt", System.currentTimeMillis())
            )
        }
    }
}

data class GitHubSyncConfig(
    val repo: String = "",
    val branch: String = "main",
    val workflowFile: String = "build.yml",
    val token: String = "",
    val triggerWorkflow: Boolean = true
)

data class ExportPart(
    val index: Int,
    val total: Int,
    val fileName: String,
    val markdown: String,
    val shareUri: Uri?,
    val savedToDownloads: Boolean,
    val editCount: Int
)

data class LocalExportResult(
    val fileName: String,
    val markdown: String,
    val shareUri: Uri?,
    val savedToDownloads: Boolean,
    val message: String,
    val parts: List<ExportPart> = emptyList()
)

data class GitHubPushResult(
    val success: Boolean,
    val message: String,
    val fileUrl: String = "",
    val actionsUrl: String = ""
)

fun List<UiEditItem>.toJsonString(): String {
    val arr = JSONArray()
    forEach { arr.put(it.toJson()) }
    return arr.toString()
}

fun parseEditItemsJson(raw: String?): List<UiEditItem> {
    if (raw.isNullOrBlank()) return emptyList()
    return try {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                UiEditItem.fromJson(obj)?.let { add(it) }
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}
