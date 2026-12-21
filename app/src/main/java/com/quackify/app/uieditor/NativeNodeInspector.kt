package com.quackify.app.uieditor

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider

/**
 * Snapshot of one live Android / Jetpack Compose UI node for tap-to-inspect editing.
 */
class TreeNode(
    val info: InspectedNodeInfo,
    val parent: TreeNode?
) {
    val children: MutableList<TreeNode> = mutableListOf()
}

object NativeNodeInspector {

    const val EDITOR_TAG_PREFIX = "QUI_EDITOR_OVERLAY"
    private const val MAX_NODES = 1200
    private const val MAX_DEPTH = 40

    fun captureTree(activity: Activity): List<TreeNode> {
        val decor = activity.window?.decorView ?: return emptyList()
        val rootLoc = IntArray(2)
        decor.getLocationOnScreen(rootLoc)
        val offsetX = rootLoc[0]
        val offsetY = rootLoc[1]
        val screenW = decor.width.takeIf { it > 0 } ?: 1080
        val screenH = decor.height.takeIf { it > 0 } ?: 2400

        val allNodes = mutableListOf<TreeNode>()
        val visibleTexts = mutableListOf<String>()
        val visitedCount = IntArray(1)

        fun walkView(view: View, parent: TreeNode?, depth: Int) {
            if (visitedCount[0] >= MAX_NODES || depth > MAX_DEPTH) return
            if (view.visibility != View.VISIBLE || view.alpha <= 0.01f) return
            val cd = view.contentDescription?.toString().orEmpty()
            if (cd.startsWith(EDITOR_TAG_PREFIX)) return

            val provider = view.accessibilityNodeProvider
            if (provider != null) {
                walkVirtualNode(
                    provider = provider,
                    nodeId = AccessibilityNodeProvider.HOST_VIEW_ID,
                    parent = parent,
                    depth = depth,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    screenW = screenW,
                    screenH = screenH,
                    visitedCount = visitedCount,
                    allNodes = allNodes,
                    visibleTexts = visibleTexts,
                    visitedIds = HashSet()
                )
                return
            }

            val rect = Rect()
            if (!view.getGlobalVisibleRect(rect)) return
            val nodeRect = NodeRect(
                left = rect.left.coerceIn(0, screenW),
                top = rect.top.coerceIn(0, screenH),
                right = rect.right.coerceIn(0, screenW),
                bottom = rect.bottom.coerceIn(0, screenH)
            )
            if (nodeRect.width <= 1 || nodeRect.height <= 1) return

            val text = ""
            val resId = runCatching {
                if (view.id != View.NO_ID) view.resources.getResourceEntryName(view.id) else ""
            }.getOrDefault("")
            if (cd.isNotBlank()) visibleTexts.add(cd)

            visitedCount[0]++
            val treeNode = TreeNode(
                info = InspectedNodeInfo(
                    rect = nodeRect,
                    className = view.javaClass.name,
                    text = text,
                    contentDescription = cd,
                    resourceId = resId,
                    isClickable = view.isClickable,
                    isScrollable = view.canScrollVertically(1) || view.canScrollVertically(-1),
                    depth = depth,
                    parentChain = "",
                    screenHint = "",
                    sourceFileHint = ""
                ),
                parent = parent
            )
            parent?.children?.add(treeNode)
            allNodes.add(treeNode)

            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    walkView(view.getChildAt(i), treeNode, depth + 1)
                }
            }
        }

        walkView(decor, null, 0)

        val screenHint = detectScreenHint(visibleTexts)
        val sourceHint = guessSourceFileHint(screenHint, visibleTexts)

        // Enrich parentChain & screen hints while preserving exact parent/children graph
        val rebuiltMap = HashMap<TreeNode, TreeNode>(allNodes.size)
        val result = ArrayList<TreeNode>(allNodes.size)
        for (orig in allNodes) {
            val chain = buildParentChain(orig)
            val nodeSourceHint = guessSourceFileHint(
                screenHint,
                listOf(orig.info.text, orig.info.contentDescription) + visibleTexts
            )
            val enriched = orig.info.copy(
                parentChain = chain,
                screenHint = screenHint,
                sourceFileHint = nodeSourceHint.ifBlank { sourceHint }
            )
            val newParent = orig.parent?.let { rebuiltMap[it] }
            val rebuilt = TreeNode(enriched, newParent)
            newParent?.children?.add(rebuilt)
            rebuiltMap[orig] = rebuilt
            result.add(rebuilt)
        }
        return result
    }

    private fun walkVirtualNode(
        provider: AccessibilityNodeProvider,
        nodeId: Int,
        parent: TreeNode?,
        depth: Int,
        offsetX: Int,
        offsetY: Int,
        screenW: Int,
        screenH: Int,
        visitedCount: IntArray,
        allNodes: MutableList<TreeNode>,
        visibleTexts: MutableList<String>,
        visitedIds: MutableSet<Int>
    ) {
        if (visitedCount[0] >= MAX_NODES || depth > MAX_DEPTH) return
        if (!visitedIds.add(nodeId)) return

        val a11y: AccessibilityNodeInfo = try {
            provider.createAccessibilityNodeInfo(nodeId)
        } catch (_: Throwable) {
            null
        } ?: return

        try {
            val cd = a11y.contentDescription?.toString()?.trim().orEmpty()
            val text = a11y.text?.toString()?.trim().orEmpty()
            if (cd.startsWith(EDITOR_TAG_PREFIX) || text.startsWith(EDITOR_TAG_PREFIX)) {
                return
            }

            val screenBounds = Rect()
            a11y.getBoundsInScreen(screenBounds)
            val nodeRect = NodeRect(
                left = (screenBounds.left - offsetX).coerceIn(0, screenW),
                top = (screenBounds.top - offsetY).coerceIn(0, screenH),
                right = (screenBounds.right - offsetX).coerceIn(0, screenW),
                bottom = (screenBounds.bottom - offsetY).coerceIn(0, screenH)
            )

            val resId = a11y.viewIdResourceName?.trim().orEmpty()
            val className = a11y.className?.toString().orEmpty()

            if (text.isNotBlank()) visibleTexts.add(text)
            if (cd.isNotBlank()) visibleTexts.add(cd)

            var currentParent = parent
            if (a11y.isVisibleToUser && nodeRect.width > 1 && nodeRect.height > 1) {
                visitedCount[0]++
                val treeNode = TreeNode(
                    info = InspectedNodeInfo(
                        rect = nodeRect,
                        className = className,
                        text = text,
                        contentDescription = cd,
                        resourceId = resId,
                        isClickable = a11y.isClickable,
                        isScrollable = a11y.isScrollable,
                        depth = depth,
                        parentChain = "",
                        screenHint = "",
                        sourceFileHint = ""
                    ),
                    parent = parent
                )
                parent?.children?.add(treeNode)
                allNodes.add(treeNode)
                currentParent = treeNode
            }

            // Traverse virtual children via extras/reflection (safe across API levels)
            val childCount = a11y.childCount
            if (childCount > 0) {
                for (i in 0 until childCount) {
                    val childId = extractVirtualChildId(a11y, i) ?: continue
                    walkVirtualNode(
                        provider = provider,
                        nodeId = childId,
                        parent = currentParent,
                        depth = depth + 1,
                        offsetX = offsetX,
                        offsetY = offsetY,
                        screenW = screenW,
                        screenH = screenH,
                        visitedCount = visitedCount,
                        allNodes = allNodes,
                        visibleTexts = visibleTexts,
                        visitedIds = visitedIds
                    )
                }
            }
        } finally {
            @Suppress("DEPRECATION")
            runCatching { a11y.recycle() }
        }
    }

    private fun extractVirtualChildId(info: AccessibilityNodeInfo, index: Int): Int? {
        return try {
            val method = AccessibilityNodeInfo::class.java.getMethod("getChildId", Int::class.javaPrimitiveType)
            val packed = method.invoke(info, index) as? Long ?: return null
            // Android packs virtualDescendantId in the upper 32 bits of the long node id.
            val virtualId = (packed ushr 32).toInt()
            virtualId
        } catch (_: Throwable) {
            null
        }
    }

    fun hitTest(nodes: List<TreeNode>, x: Float, y: Float, rootArea: Long): TreeNode? {
        val candidates = nodes.filter { node ->
            val r = node.info.rect
            r.width >= 6 && r.height >= 6 && r.contains(x, y) && r.area() < (rootArea * 0.98f).toLong()
        }
        if (candidates.isEmpty()) return nodes.firstOrNull { it.info.rect.contains(x, y) }

        // Prefer smallest meaningful node, breaking ties by deeper nesting and text/clickable info.
        return candidates.minWithOrNull(
            compareBy<TreeNode>(
                { it.info.rect.area() },
                { if (it.info.text.isNotBlank() || it.info.contentDescription.isNotBlank() || it.info.isClickable) 0 else 1 },
                { -it.info.depth }
            )
        )
    }

    private fun buildParentChain(node: TreeNode): String {
        val parts = mutableListOf<String>()
        var cur: TreeNode? = node.parent
        while (cur != null && parts.size < 5) {
            parts.add(cur.info.displayLabel)
            cur = cur.parent
        }
        return parts.joinToString(" <- ")
    }

    private fun detectScreenHint(texts: List<String>): String {
        val joined = texts.joinToString(" ").lowercase()
        return when {
            joined.contains("logcat") -> "LogcatScreen"
            joined.contains("settings") || joined.contains("настройки") || joined.contains("appearance") -> "SettingsScreen"
            joined.contains("your library") || joined.contains("медиатека") || joined.contains("liked songs") || joined.contains("любимые") -> "Library / Home"
            joined.contains("friend activity") || joined.contains("активность друзей") -> "FriendActivityScreen"
            joined.contains("local files") || joined.contains("локальные файлы") -> "LocalFilesScreen"
            joined.contains("history") || joined.contains("история") -> "HistoryScreen"
            joined.contains("profile") || joined.contains("профиль") -> "ProfileScreen"
            joined.contains("browse") || joined.contains("search") || joined.contains("поиск") || joined.contains("обзор") -> "Search / Browse"
            joined.contains("lyrics") || joined.contains("текст") || joined.contains("queue") || joined.contains("очередь") -> "NowPlaying / Lyrics"
            joined.contains("discord") || joined.contains("presence") -> "PresenceSettings"
            joined.contains("log in") || joined.contains("sign in") || joined.contains("войти") -> "LoginScreen"
            else -> "Main / Shell"
        }
    }

    private fun guessSourceFileHint(screenHint: String, texts: List<String>): String {
        val joined = texts.joinToString(" ").lowercase()
        return when {
            screenHint.contains("Settings") -> "ui/src/main/java/com/quackify/compose/screens/SettingsScreen.kt"
            screenHint.contains("Logcat") -> "ui/src/main/java/com/quackify/compose/screens/LogcatScreen.kt"
            screenHint.contains("FriendActivity") -> "ui/src/main/java/com/quackify/compose/screens/FriendActivityScreen.kt"
            screenHint.contains("LocalFiles") -> "ui/src/main/java/com/quackify/compose/screens/LocalFilesScreen.kt"
            screenHint.contains("History") -> "ui/src/main/java/com/quackify/compose/screens/HistoryScreen.kt"
            screenHint.contains("Profile") -> "ui/src/main/java/com/quackify/compose/screens/ProfileScreen.kt"
            screenHint.contains("Login") -> "ui/src/main/java/com/quackify/compose/screens/LoginScreen.kt"
            screenHint.contains("Presence") -> "ui/src/main/java/com/quackify/compose/screens/PresenceSettingsPane.kt"
            screenHint.contains("Search") -> "ui/src/main/java/com/quackify/compose/screens/EncoreBrowseScreen.kt"
            joined.contains("album") || joined.contains("альбом") -> "ui/src/main/java/com/quackify/compose/screens/EncoreAlbumScreen.kt"
            joined.contains("artist") || joined.contains("исполнител") -> "ui/src/main/java/com/quackify/compose/screens/EncoreArtistScreen.kt"
            joined.contains("podcast") || joined.contains("подкаст") || joined.contains("episode") -> "ui/src/main/java/com/quackify/compose/screens/EncoreShowScreen.kt"
            else -> "app/src/main/java/com/quackify/app/MainActivity.kt & app/src/main/java/com/quackify/app/ShellHostSections.kt"
        }
    }

    /**
     * Samples the average pixel color just outside the target rect so deleted-item preview masks
     * blend smoothly into the real background behind the removed element.
     */
    fun sampleSurroundingColor(
        activity: Activity,
        rect: NodeRect,
        fallbackArgb: Int,
        onResult: (Int) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            onResult(fallbackArgb)
            return
        }
        val window = activity.window ?: run {
            onResult(fallbackArgb)
            return
        }
        val decor = window.decorView
        val w = decor.width
        val h = decor.height
        if (w <= 0 || h <= 0) {
            onResult(fallbackArgb)
            return
        }

        val sampleX = (rect.left - 4).coerceIn(0, w - 1)
        val sampleY = (rect.top - 4).coerceIn(0, h - 1)
        val altX = (rect.right + 4).coerceIn(0, w - 1)
        val altY = (rect.bottom + 4).coerceIn(0, h - 1)

        val srcRect = Rect(0, 0, w, h)
        val bitmap = try {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            onResult(fallbackArgb)
            return
        }

        try {
            PixelCopy.request(
                window,
                srcRect,
                bitmap,
                { copyResult ->
                    val color = if (copyResult == PixelCopy.SUCCESS) {
                        val c1 = bitmap.getPixel(sampleX, sampleY)
                        val c2 = bitmap.getPixel(altX, altY)
                        if (c1 == c2) c1 else averageRgb(c1, c2)
                    } else {
                        fallbackArgb
                    }
                    bitmap.recycle()
                    onResult(color)
                },
                Handler(Looper.getMainLooper())
            )
        } catch (_: Throwable) {
            bitmap.recycle()
            onResult(fallbackArgb)
        }
    }

    private fun averageRgb(c1: Int, c2: Int): Int {
        val r = (((c1 shr 16) and 0xFF) + ((c2 shr 16) and 0xFF)) / 2
        val g = (((c1 shr 8) and 0xFF) + ((c2 shr 8) and 0xFF)) / 2
        val b = ((c1 and 0xFF) + (c2 and 0xFF)) / 2
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
