package com.quackify.app.uieditor

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToInt

private val AmoledBlack = Color(0xFF000000)
private val AmoledSurface = Color(0xFF0D0D10)
private val AmoledCard = Color(0xFF16161B)
private val AmoledBorder = Color(0x2EFFFFFF)
private val SpotifyGreen = Color(0xFF1ED760)
private val DeleteRed = Color(0xFFFF453A)
private val EditBlue = Color(0xFF0A84FF)
private val RevertAmber = Color(0xFFFF9F0A)
private val TextPrimary = Color(0xFFF5F5F7)
private val TextSecondary = Color(0xFF9E9EA8)

private val MASK_PRESET_COLORS = listOf(
    0xFF000000.toInt(),
    0xFF121212.toInt(),
    0xFF1E1E1E.toInt(),
    0xFF282828.toInt()
)

private enum class EditorDialog {
    NONE,
    EDIT_NOTE,
    QUEUE,
    EXPORT_RESULT,
    GITHUB_SYNC,
    PASTE_PATCH,
    REVERT_PATCH,
    HELP_GUIDE,
    POST_UPDATE_CLEANUP
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun QuackifyUiEditorOverlay(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val store = remember(context) { UiEditorStore(context) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val snackbarHostState = remember { SnackbarHostState() }

    var mode by remember { mutableStateOf(EditorMode.BROWSE) }
    var panelExpanded by remember { mutableStateOf(false) }
    var activeDialog by remember { mutableStateOf(EditorDialog.NONE) }
    var showMasks by remember { mutableStateOf(store.isShowMasks()) }
    var selectedMaskColor by remember { mutableIntStateOf(store.getMaskColor()) }
    var autoSampleColor by remember { mutableStateOf(true) }

    val queue = remember { mutableStateListOf<UiEditItem>().apply { addAll(store.loadQueue()) } }
    var selectedNode by remember { mutableStateOf<TreeNode?>(null) }
    val downStack = remember { mutableStateListOf<TreeNode>() }

    LaunchedEffect(Unit) {
        if (store.checkAndMarkAppUpdated(context, queue.isNotEmpty())) {
            showMasks = false
            store.setShowMasks(false)
            activeDialog = EditorDialog.POST_UPDATE_CLEANUP
        }
    }

    var exportResult by remember { mutableStateOf<LocalExportResult?>(null) }
    var editTarget by remember { mutableStateOf<InspectedNodeInfo?>(null) }
    var exporting by remember { mutableStateOf(false) }

    fun persistQueue() {
        store.saveQueue(queue.toList())
    }

    fun showToast(msg: String) {
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    fun clearSelection() {
        selectedNode = null
        downStack.clear()
    }

    fun enterMode(newMode: EditorMode) {
        mode = newMode
        panelExpanded = false
        clearSelection()
        if (newMode != EditorMode.BROWSE && activity != null) {
            showToast(
                if (newMode == EditorMode.DELETE) "Тапните по элементу, чтобы скрыть его"
                else "Тапните по элементу, чтобы описать правку"
            )
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .semantics { contentDescription = NativeNodeInspector.EDITOR_TAG_PREFIX }
    ) {
        val parentWidthPx = with(density) { maxWidth.toPx() }
        val parentHeightPx = with(density) { maxHeight.toPx() }
        val rootArea = (parentWidthPx * parentHeightPx).toLong().coerceAtLeast(1L)

        // 1. Live background-colored preview masks for all queued [DEL] items
        if (showMasks) {
            val maxMaskArea = (rootArea * 0.90f).toLong()
            queue.filter { it.type == EditItemType.DELETE }.forEach { item ->
                val r = item.node.rect
                if (r.width > 0 && r.height > 0 && r.area() < maxMaskArea) {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(r.left, r.top) }
                            .size(
                                width = with(density) { r.width.toDp() },
                                height = with(density) { r.height.toDp() }
                            )
                            .background(Color(item.maskColorArgb))
                            .semantics { contentDescription = NativeNodeInspector.EDITOR_TAG_PREFIX }
                    )
                }
            }
        }

        // 2. Tap-to-pick capture layer (active only in DELETE / EDIT modes)
        if (mode != EditorMode.BROWSE) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.04f))
                    .pointerInput(mode, activity, rootArea) {
                        detectTapGestures { offset ->
                            val act = activity ?: return@detectTapGestures
                            val nodes = NativeNodeInspector.captureTree(act)
                            val hit = NativeNodeInspector.hitTest(nodes, offset.x, offset.y, rootArea)
                            if (hit != null) {
                                downStack.clear()
                                selectedNode = hit
                            } else {
                                showToast("Не найден элемент в этой точке")
                            }
                        }
                    }
                    .semantics { contentDescription = NativeNodeInspector.EDITOR_TAG_PREFIX }
            )
        }

                // 3. Selected node border + label overlay
        val sel = selectedNode
        if (mode != EditorMode.BROWSE && sel != null) {
            val r = sel.info.rect
            val accent = if (mode == EditorMode.DELETE) DeleteRed else EditBlue
            Box(
                modifier = Modifier
                    .offset { IntOffset(r.left, r.top) }
                    .size(
                        width = with(density) { r.width.coerceAtLeast(4).toDp() },
                        height = with(density) { r.height.coerceAtLeast(4).toDp() }
                    )
                    .background(accent.copy(alpha = 0.22f), RoundedCornerShape(4.dp))
                    .border(2.dp, accent, RoundedCornerShape(4.dp))
                    .semantics { contentDescription = NativeNodeInspector.EDITOR_TAG_PREFIX }
            )
            val badgeY = if (r.top > 56) r.top - 52 else (r.bottom + 6).coerceAtMost((parentHeightPx - 52).toInt())
            Box(
                modifier = Modifier
                    .offset { IntOffset(r.left.coerceIn(8, (parentWidthPx - 200).toInt().coerceAtLeast(8)), badgeY.coerceAtLeast(8)) }
                    .background(accent.copy(alpha = 0.94f), RoundedCornerShape(5.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .semantics { contentDescription = NativeNodeInspector.EDITOR_TAG_PREFIX }
            ) {
                Text(
                    text = "${sel.info.displayLabel} · ${with(density) { r.width.toDp().value.toInt() }}×${with(density) { r.height.toDp().value.toInt() }}",
                    color = Color.White,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // 4. Inner chrome padded away from system bars
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
        ) {
            val innerW = with(density) { maxWidth.toPx() }
            val innerH = with(density) { maxHeight.toPx() }
            val pillSizePx = with(density) { 46.dp.toPx() }
            val marginPx = with(density) { 10.dp.toPx() }
            val minX = marginPx
            val maxX = (innerW - pillSizePx - marginPx).coerceAtLeast(minX)
            val minY = marginPx
            val maxY = (innerH - pillSizePx - marginPx).coerceAtLeast(minY)

            var onRight by remember { mutableStateOf(store.isPillOnRight()) }
            var yFrac by remember { mutableFloatStateOf(store.getPillYFraction()) }
            var isDragging by remember { mutableStateOf(false) }

            val animX = remember { Animatable(if (onRight) maxX else minX) }
            val animY = remember { Animatable((innerH * yFrac).coerceIn(minY, maxY)) }

            LaunchedEffect(innerW, innerH) {
                if (!isDragging) {
                    animX.snapTo(if (onRight) maxX else minX)
                    animY.snapTo((innerH * yFrac).coerceIn(minY, maxY))
                }
            }

            if (panelExpanded) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.28f))
                        .clickable { panelExpanded = false }
                )
            }

            // Control panel
            AnimatedVisibility(
                visible = panelExpanded,
                enter = fadeIn() + scaleIn(initialScale = 0.92f),
                exit = fadeOut() + scaleOut(targetScale = 0.92f),
                modifier = Modifier
                    .align(if (onRight) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(horizontal = 14.dp)
            ) {
                EditorControlPanel(
                    mode = mode,
                    queueCount = queue.size,
                    showMasks = showMasks,
                    onSelectMode = { enterMode(it) },
                    onToggleMasks = {
                        showMasks = !showMasks
                        store.setShowMasks(showMasks)
                    },
                    onOpenQueue = {
                        panelExpanded = false
                        activeDialog = EditorDialog.QUEUE
                    },
                    onExportLocal = {
                        panelExpanded = false
                        if (!exporting) {
                            exporting = true
                            showToast("Подгружаю реальный Kotlin-код с GitHub...")
                            scope.launch {
                                val parts = UiSpecExporter.buildMarkdownPartsWithRealCode(
                                    context = context,
                                    items = queue.toList(),
                                    repoConfig = store.loadGitHubConfig(),
                                    screenWidthPx = parentWidthPx.toInt(),
                                    screenHeightPx = parentHeightPx.toInt(),
                                    density = density.density
                                )
                                exportResult = UiSpecExporter.exportPartsLocally(context, parts)
                                exporting = false
                                activeDialog = EditorDialog.EXPORT_RESULT
                            }
                        }
                    },
                    onOpenPastePatch = {
                        panelExpanded = false
                        activeDialog = EditorDialog.PASTE_PATCH
                    },
                    onOpenGitHub = {
                        panelExpanded = false
                        activeDialog = EditorDialog.GITHUB_SYNC
                    },
                    onOpenRevert = {
                        panelExpanded = false
                        activeDialog = EditorDialog.REVERT_PATCH
                    },
                    onRepairLastError = {
                        panelExpanded = false
                        if (!exporting) {
                            exporting = true
                            val cfg = store.loadGitHubConfig()
                            showToast("Проверяю ошибки в ${cfg.repo}...")
                            scope.launch {
                                val errMd = UiSpecExporter.fetchLastErrorMarkdown(cfg.repo, cfg.branch)
                                exporting = false
                                if (errMd == null) {
                                    showToast("В ${cfg.repo} ошибок нет — последняя сборка чистая (или укажите ваш UI-форк).")
                                } else {
                                    exportResult = UiSpecExporter.exportLocally(context, errMd)
                                    activeDialog = EditorDialog.EXPORT_RESULT
                                }
                            }
                        }
                    },
                    onOpenHelp = {
                        panelExpanded = false
                        activeDialog = EditorDialog.HELP_GUIDE
                    },
                    onClearMasks = {
                        panelExpanded = false
                        queue.clear()
                        persistQueue()
                        clearSelection()
                        showToast("Все маски и очередь очищены")
                    },
                    onClose = { panelExpanded = false }
                )
            }

            // Floating pill
            val accentColor = when (mode) {
                EditorMode.BROWSE -> Color.White.copy(alpha = 0.72f)
                EditorMode.DELETE -> DeleteRed
                EditorMode.EDIT -> EditBlue
            }
            val pillAlpha = if (mode == EditorMode.BROWSE && !panelExpanded && !isDragging) 0.38f else 0.96f

            Surface(
                modifier = Modifier
                    .offset { IntOffset(animX.value.roundToInt(), animY.value.roundToInt()) }
                    .alpha(pillAlpha)
                    .pointerInput(innerW, innerH) {
                        detectDragGestures(
                            onDragStart = { isDragging = true },
                            onDragEnd = {
                                isDragging = false
                                val snapRight = animX.value + pillSizePx / 2f >= innerW / 2f
                                val targetX = if (snapRight) maxX else minX
                                val clampedY = animY.value.coerceIn(minY, maxY)
                                val newFrac = if (innerH > 0f) (clampedY / innerH).coerceIn(0.05f, 0.88f) else yFrac
                                onRight = snapRight
                                yFrac = newFrac
                                store.savePillPosition(newFrac, snapRight)
                                scope.launch {
                                    animX.animateTo(
                                        targetX,
                                        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)
                                    )
                                }
                                scope.launch { animY.animateTo(clampedY) }
                            },
                            onDragCancel = { isDragging = false },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val nx = (animX.value + dragAmount.x).coerceIn(minX, maxX)
                                val ny = (animY.value + dragAmount.y).coerceIn(minY, maxY)
                                scope.launch {
                                    animX.snapTo(nx)
                                    animY.snapTo(ny)
                                }
                            }
                        )
                    }
                    .clip(CircleShape)
                    .clickable { panelExpanded = !panelExpanded }
                    .semantics { contentDescription = NativeNodeInspector.EDITOR_TAG_PREFIX },
                shape = CircleShape,
                color = when (mode) {
                    EditorMode.BROWSE -> AmoledBlack.copy(alpha = 0.88f)
                    EditorMode.DELETE -> Color(0xFF280909)
                    EditorMode.EDIT -> Color(0xFF071A32)
                },
                border = BorderStroke(1.2.dp, accentColor.copy(alpha = if (mode == EditorMode.BROWSE) 0.55f else 0.95f)),
                shadowElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier
                        .height(44.dp)
                        .padding(horizontal = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    SlidersGlyph(
                        tint = if (mode == EditorMode.BROWSE) TextPrimary else accentColor,
                        modifier = Modifier.size(20.dp)
                    )
                    if (queue.isNotEmpty()) {
                        Spacer(Modifier.width(5.dp))
                        Box(
                            modifier = Modifier
                                .background(
                                    color = when (mode) {
                                        EditorMode.DELETE -> DeleteRed
                                        EditorMode.EDIT -> EditBlue
                                        EditorMode.BROWSE -> SpotifyGreen
                                    },
                                    shape = CircleShape
                                )
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = queue.size.toString(),
                                color = if (mode == EditorMode.BROWSE) AmoledBlack else Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Bottom Selection Mini-Bar
            AnimatedVisibility(
                visible = mode != EditorMode.BROWSE && sel != null,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(10.dp)
            ) {
                sel?.let { current ->
                    SelectionBar(
                        node = current,
                        mode = mode,
                        canGoUp = current.parent != null,
                        canGoDown = downStack.isNotEmpty() || current.children.isNotEmpty(),
                        canUndo = queue.isNotEmpty(),
                        autoSampleColor = autoSampleColor,
                        selectedMaskColor = selectedMaskColor,
                        onSelectMaskColor = { argb ->
                            autoSampleColor = false
                            selectedMaskColor = argb
                            store.setMaskColor(argb)
                        },
                        onToggleAutoColor = { autoSampleColor = true },
                        onGoUp = {
                            current.parent?.let { p ->
                                downStack.add(current)
                                selectedNode = p
                            }
                        },
                        onGoDown = {
                            val next = if (downStack.isNotEmpty()) {
                                downStack.removeAt(downStack.lastIndex)
                            } else {
                                current.children.firstOrNull()
                            }
                            if (next != null) selectedNode = next
                        },
                        onPrimaryAction = {
                            if (mode == EditorMode.DELETE) {
                                val act = activity
                                val info = current.info
                                if (info.rect.area() >= (rootArea * 0.90f).toLong()) {
                                    showToast("Нельзя скрыть весь экран целиком — нажмите «↓ Вглубь» или выберите элемент поменьше")
                                } else {
                                    val commitMask: (Int) -> Unit = { colorArgb ->
                                        queue.add(
                                            UiEditItem(
                                                id = UUID.randomUUID().toString(),
                                                type = EditItemType.DELETE,
                                                node = info,
                                                maskColorArgb = colorArgb
                                            )
                                        )
                                        persistQueue()
                                        showMasks = true
                                        store.setShowMasks(true)
                                        clearSelection()
                                        showToast("Элемент закрыт маской и добавлен в очередь")
                                    }
                                    if (autoSampleColor && act != null) {
                                        NativeNodeInspector.sampleSurroundingColor(
                                            activity = act,
                                            rect = info.rect,
                                            fallbackArgb = selectedMaskColor,
                                            onResult = commitMask
                                        )
                                    } else {
                                        commitMask(selectedMaskColor)
                                    }
                                }
                            } else {
                                editTarget = current.info
                                activeDialog = EditorDialog.EDIT_NOTE
                            }
                        },
                        onUndo = {
                            if (queue.isNotEmpty()) {
                                val removed = queue.removeAt(queue.lastIndex)
                                persistQueue()
                                showToast("Отменено: ${removed.node.displayLabel}")
                            }
                        },
                        onCancel = { clearSelection() }
                    )
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (mode != EditorMode.BROWSE && sel != null) 180.dp else 16.dp)
            )
        }
    }

    // Dialogs
    when (activeDialog) {
        EditorDialog.NONE -> Unit

        EditorDialog.EDIT_NOTE -> {
            val target = editTarget
            if (target != null) {
                EditNoteDialog(
                    node = target,
                    onDismiss = {
                        editTarget = null
                        activeDialog = EditorDialog.NONE
                    },
                    onSave = { note ->
                        queue.add(
                            UiEditItem(
                                id = UUID.randomUUID().toString(),
                                type = EditItemType.EDIT,
                                node = target,
                                note = note
                            )
                        )
                        persistQueue()
                        clearSelection()
                        editTarget = null
                        activeDialog = EditorDialog.NONE
                        showToast("Правка сохранена в очередь")
                    }
                )
            }
        }

        EditorDialog.QUEUE -> {
            QueueDialog(
                queue = queue,
                onRemove = { id ->
                    queue.removeAll { it.id == id }
                    persistQueue()
                },
                onClear = {
                    queue.clear()
                    persistQueue()
                    activeDialog = EditorDialog.NONE
                },
                onDismiss = { activeDialog = EditorDialog.NONE }
            )
        }

        EditorDialog.EXPORT_RESULT -> {
            val res = exportResult
            if (res != null) {
                ExportDialog(
                    result = res,
                    onCopyPart = { part ->
                        UiSpecExporter.copyToClipboard(context, part.fileName, part.markdown)
                        showToast("Скопирована часть ${part.index}/${part.total}")
                    },
                    onSharePart = { part ->
                        val uri = part.shareUri ?: return@ExportDialog
                        context.startActivity(
                            Intent.createChooser(
                                UiSpecExporter.createShareIntent(uri, part.fileName),
                                "Отправить часть ${part.index}/${part.total}"
                            )
                        )
                    },
                    onShare = {
                        val uri = res.shareUri ?: return@ExportDialog
                        context.startActivity(
                            Intent.createChooser(
                                UiSpecExporter.createShareIntent(uri, res.fileName),
                                "Поделиться UI-спекой"
                            )
                        )
                    },
                    onDismiss = { activeDialog = EditorDialog.NONE }
                )
            }
        }

        EditorDialog.GITHUB_SYNC -> {
            GitHubSyncDialog(
                initialConfig = store.loadGitHubConfig(),
                queueCount = queue.size,
                onSaveAndPush = { cfg, onDone ->
                    store.saveGitHubConfig(cfg)
                    scope.launch {
                        val md = UiSpecExporter.buildMarkdownWithRealCode(
                            context = context,
                            items = queue.toList(),
                            repoConfig = cfg,
                            screenWidthPx = context.resources.displayMetrics.widthPixels,
                            screenHeightPx = context.resources.displayMetrics.heightPixels,
                            density = context.resources.displayMetrics.density
                        )
                        onDone(UiSpecExporter.pushSpecToGitHub(cfg, md))
                    }
                },
                onOpenUrl = { url ->
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                },
                onDismiss = { activeDialog = EditorDialog.NONE }
            )
        }

        EditorDialog.PASTE_PATCH -> {
            val clipboard = remember(context) {
                context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            }
            val readClipboard: () -> String = {
                clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            }
            val initialClip = remember { readClipboard() }
            val initialAutoPatch = remember(initialClip) {
                UiSpecExporter.extractCleanPatchForAutoPaste(initialClip)
            }
            val initialClipHint = remember(initialClip, initialAutoPatch) {
                when {
                    initialAutoPatch != null -> ""
                    initialClip.isBlank() -> ""
                    UiSpecExporter.looksLikeGitHubToken(initialClip) ->
                        "В буфере сейчас GitHub-токен — он не подставлен в поле патча."
                    initialClip.trimStart().startsWith("# ИНСТРУКЦИЯ") ->
                        "В буфере всё ещё .md-инструкция — сначала скопируйте JSON-ответ нейросети."
                    else ->
                        "В буфере не найден JSON-патч — поле оставлено пустым."
                }
            }
            PasteAiPatchDialog(
                initialConfig = store.loadGitHubConfig(),
                initialText = initialAutoPatch?.normalizedJson.orEmpty(),
                initialHint = initialClipHint,
                onReadSmartPatch = {
                    val clip = readClipboard()
                    UiSpecExporter.extractCleanPatchForAutoPaste(clip)
                },
                onOpenBrowserPatch = { repo, branch, normalizedJson ->
                    val current = store.loadGitHubConfig()
                    store.saveGitHubConfig(current.copy(repo = repo, branch = branch))
                    UiSpecExporter.copyToClipboard(context, "chezokfi_patch.json", normalizedJson)
                    showToast("Чистый JSON скопирован — вставьте его в GitHub и нажмите Commit!")
                    runCatching {
                        val url = UiSpecExporter.buildGitHubNewPatchUrl(repo, branch)
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                },
                onSaveJsonAndUpload = { repo, branch, normalizedJson ->
                    val current = store.loadGitHubConfig()
                    store.saveGitHubConfig(current.copy(repo = repo, branch = branch))
                    val savedName = UiSpecExporter.savePatchJsonToDownloads(context, normalizedJson)
                    UiSpecExporter.copyToClipboard(context, "chezokfi_patch.json", normalizedJson)
                    if (savedName != null) {
                        showToast("Сохранено в Downloads/$savedName — нажмите Choose your files → выберите файл → Commit!")
                    } else {
                        showToast("Не удалось сохранить файл — JSON скопирован в буфер.")
                    }
                    runCatching {
                        val url = UiSpecExporter.buildGitHubUploadUrl(repo, branch)
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                },
                onOpenHelp = { activeDialog = EditorDialog.HELP_GUIDE },
                onApplyAndPush = { cfg, rawText, onDone ->
                    store.saveGitHubConfig(cfg)
                    when (val validated = UiSpecExporter.parseAndValidatePatch(rawText)) {
                        is PatchValidationResult.Invalid -> {
                            onDone(GitHubPushResult(success = false, message = validated.error))
                        }
                        is PatchValidationResult.Valid -> {
                            scope.launch {
                                onDone(
                                    UiSpecExporter.pushPatchToGitHub(
                                        config = cfg,
                                        normalizedPatchJson = validated.normalizedJson,
                                        summary = validated.summary
                                    )
                                )
                            }
                        }
                    }
                },
                onOpenUrl = { url ->
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                },
                onDismiss = { activeDialog = EditorDialog.NONE }
            )
        }

        EditorDialog.REVERT_PATCH -> {
            RevertPatchDialog(
                initialConfig = store.loadGitHubConfig(),
                onRevert = { cfg, onDone ->
                    store.saveGitHubConfig(cfg)
                    scope.launch {
                        onDone(UiSpecExporter.revertLastPatch(cfg))
                    }
                },
                onOpenUrl = { url ->
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                },
                onDismiss = { activeDialog = EditorDialog.NONE }
            )
        }

        EditorDialog.HELP_GUIDE -> {
            HelpGuideDialog(
                repo = store.loadGitHubConfig().repo.ifBlank { "CHEZ0K/chezokfi" },
                onOpenUrl = { url ->
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                },
                onDismiss = { activeDialog = EditorDialog.NONE }
            )
        }

        EditorDialog.POST_UPDATE_CLEANUP -> {
            PostUpdateCleanupDialog(
                queueCount = queue.size,
                onClearOld = {
                    queue.clear()
                    persistQueue()
                    clearSelection()
                    showMasks = false
                    store.setShowMasks(false)
                    activeDialog = EditorDialog.NONE
                    showToast("Старые маски и очередь удалены")
                },
                onKeep = {
                    showMasks = false
                    store.setShowMasks(false)
                    activeDialog = EditorDialog.NONE
                    showToast("Очередь сохранена, маски скрыты")
                }
            )
        }
    }
}

@Composable
private fun EditorControlPanel(
    mode: EditorMode,
    queueCount: Int,
    showMasks: Boolean,
    onSelectMode: (EditorMode) -> Unit,
    onToggleMasks: () -> Unit,
    onOpenQueue: () -> Unit,
    onExportLocal: () -> Unit,
    onOpenPastePatch: () -> Unit,
    onOpenGitHub: () -> Unit,
    onOpenRevert: () -> Unit,
    onRepairLastError: () -> Unit,
    onOpenHelp: () -> Unit,
    onClearMasks: () -> Unit,
    onClose: () -> Unit
) {
    Surface(
        modifier = Modifier.widthIn(min = 252.dp, max = 290.dp),
        shape = RoundedCornerShape(20.dp),
        color = Color(0xF00A0A0D),
        border = BorderStroke(1.dp, AmoledBorder),
        shadowElevation = 12.dp
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("chezokfi UI Editor", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "✕",
                    color = TextSecondary,
                    fontSize = 16.sp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onClose)
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ModePill("Обычный", mode == EditorMode.BROWSE, SpotifyGreen, Modifier.weight(1f)) {
                    onSelectMode(EditorMode.BROWSE)
                }
                ModePill("Удалить", mode == EditorMode.DELETE, DeleteRed, Modifier.weight(1f)) {
                    onSelectMode(EditorMode.DELETE)
                }
                ModePill("Править", mode == EditorMode.EDIT, EditBlue, Modifier.weight(1f)) {
                    onSelectMode(EditorMode.EDIT)
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = AmoledBorder)
            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onToggleMasks)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Превью-маски удаления", color = TextPrimary, fontSize = 13.sp)
                Switch(
                    checked = showMasks,
                    onCheckedChange = { onToggleMasks() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = AmoledBlack,
                        checkedTrackColor = SpotifyGreen
                    )
                )
            }

            ActionRow("Очередь правок ($queueCount)", if (queueCount > 0) SpotifyGreen else TextPrimary, onOpenQueue)
            ActionRow("Экспорт .md (с реальным кодом)", TextPrimary, onExportLocal)
            ActionRow("Применить ответ ИИ (JSON → GitHub)", SpotifyGreen, onOpenPastePatch)
            ActionRow("Отправить .md на GitHub", EditBlue, onOpenGitHub)
            ActionRow("Починить ошибку с ИИ", RevertAmber, onRepairLastError)
            ActionRow("Откатить последний патч", RevertAmber, onOpenRevert)
            ActionRow("Как собрать? (гид)", TextSecondary, onOpenHelp)
            ActionRow("Сбросить маски и очередь", DeleteRed, onClearMasks)
        }
    }
}

@Composable
private fun ModePill(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else AmoledCard)
            .border(1.dp, if (selected) accent else AmoledBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else TextSecondary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun ActionRow(label: String, accent: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(accent, CircleShape)
        )
        Spacer(Modifier.width(10.dp))
        Text(label, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SelectionBar(
    node: TreeNode,
    mode: EditorMode,
    canGoUp: Boolean,
    canGoDown: Boolean,
    canUndo: Boolean,
    autoSampleColor: Boolean,
    selectedMaskColor: Int,
    onSelectMaskColor: (Int) -> Unit,
    onToggleAutoColor: () -> Unit,
    onGoUp: () -> Unit,
    onGoDown: () -> Unit,
    onPrimaryAction: () -> Unit,
    onUndo: () -> Unit,
    onCancel: () -> Unit
) {
    val accent = if (mode == EditorMode.DELETE) DeleteRed else EditBlue
    val r = node.info.rect

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xF50A0A0D),
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.8f)),
        shadowElevation = 12.dp
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = node.info.displayLabel,
                    modifier = Modifier.weight(1f),
                    color = accent,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${r.width}×${r.height}px",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }

            if (mode == EditorMode.DELETE) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Заливка:", color = TextSecondary, fontSize = 11.sp)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (autoSampleColor) SpotifyGreen.copy(alpha = 0.2f) else AmoledCard)
                            .border(1.dp, if (autoSampleColor) SpotifyGreen else AmoledBorder, RoundedCornerShape(8.dp))
                            .clickable(onClick = onToggleAutoColor)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text("Авто", color = TextPrimary, fontSize = 10.sp)
                    }
                    MASK_PRESET_COLORS.forEach { c ->
                        val active = !autoSampleColor && selectedMaskColor == c
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .border(if (active) 2.dp else 1.dp, if (active) SpotifyGreen else AmoledBorder, CircleShape)
                                .clickable { onSelectMaskColor(c) }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = onGoUp,
                    enabled = canGoUp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, AmoledBorder),
                    modifier = Modifier.height(36.dp)
                ) {
                    Text("↑ Выше", fontSize = 11.sp, color = if (canGoUp) TextPrimary else TextSecondary)
                }
                OutlinedButton(
                    onClick = onGoDown,
                    enabled = canGoDown,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, AmoledBorder),
                    modifier = Modifier.height(36.dp)
                ) {
                    Text("↓ Вглубь", fontSize = 11.sp, color = if (canGoDown) TextPrimary else TextSecondary)
                }
                Button(
                    onClick = onPrimaryAction,
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                ) {
                    Text(
                        text = if (mode == EditorMode.DELETE) "Скрыть" else "Описать",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                OutlinedButton(
                    onClick = onUndo,
                    enabled = canUndo,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, AmoledBorder),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text("Undo", fontSize = 11.sp)
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onCancel,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, AmoledBorder),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text("Отмена", fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun EditNoteDialog(
    node: InspectedNodeInfo,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AmoledSurface,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = { Text("Описать правку", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${node.displayLabel} · ${node.screenHint}",
                    color = EditBlue,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    placeholder = { Text("Например: сделай крупнее, убери рамку, добавь блюр") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(note.trim()) },
                enabled = note.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = EditBlue, contentColor = Color.White)
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена", color = TextSecondary) }
        }
    )
}

@Composable
private fun QueueDialog(
    queue: List<UiEditItem>,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val delNumbers = remember(queue) {
        var n = 0
        queue.associate { it.id to if (it.type == EditItemType.DELETE) ++n else 0 }
    }
    val editNumbers = remember(queue) {
        var n = 0
        queue.associate { it.id to if (it.type == EditItemType.EDIT) ++n else 0 }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .heightIn(max = 540.dp),
            shape = RoundedCornerShape(20.dp),
            color = AmoledSurface,
            border = BorderStroke(1.dp, AmoledBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Очередь правок (${queue.size})", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                if (queue.isEmpty()) {
                    Text("Очередь пуста.", color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(vertical = 24.dp))
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(queue, key = { it.id }) { item ->
                            val isDel = item.type == EditItemType.DELETE
                            val badgeColor = if (isDel) DeleteRed else EditBlue
                            val badge = if (isDel) "DEL-${delNumbers[item.id] ?: 1}" else "EDIT-${editNumbers[item.id] ?: 1}"
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(AmoledCard)
                                    .padding(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .background(badgeColor.copy(alpha = 0.2f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(badge, color = badgeColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.node.displayLabel, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    Text(item.node.screenHint, color = TextSecondary, fontSize = 10.sp)
                                    if (item.note.isNotBlank()) {
                                        Text(item.note, color = TextSecondary, fontSize = 11.sp)
                                    }
                                }
                                Text(
                                    "✕",
                                    color = TextSecondary,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { onRemove(item.id) }
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        OutlinedButton(onClick = onClear, border = BorderStroke(1.dp, DeleteRed.copy(alpha = 0.6f))) {
                            Text("Очистить", color = DeleteRed)
                        }
                        Button(
                            onClick = onDismiss,
                            colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = AmoledBlack)
                        ) {
                            Text("Готово")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportDialog(
    result: LocalExportResult,
    onCopyPart: (ExportPart) -> Unit,
    onSharePart: (ExportPart) -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit
) {
    if (result.parts.size > 1) {
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .heightIn(max = 600.dp),
                shape = RoundedCornerShape(20.dp),
                color = AmoledSurface,
                border = BorderStroke(1.dp, AmoledBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Разбито на ${result.parts.size} части",
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(result.message, color = TextSecondary, fontSize = 12.sp)
                    LazyColumn(
                        modifier = Modifier.weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(result.parts, key = { it.index }) { part ->
                            val kb = part.markdown.toByteArray(Charsets.UTF_8).size / 1024
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(AmoledCard)
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Часть ${part.index}/${part.total}",
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "${part.editCount} правок · ~${kb} КБ",
                                        color = TextSecondary,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(
                                        onClick = { onCopyPart(part) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.height(32.dp)
                                    ) {
                                        Text("Копия", fontSize = 11.sp)
                                    }
                                    if (part.shareUri != null) {
                                        Button(
                                            onClick = { onSharePart(part) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            modifier = Modifier.height(32.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = SpotifyGreen,
                                                contentColor = AmoledBlack
                                            )
                                        ) {
                                            Text("Отпр.", fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Text(
                        "Совет: отправляйте части в DeepSeek по очереди, а ответы складывайте в «Применить ответ ИИ → + В сборку».",
                        color = SpotifyGreen,
                        fontSize = 11.sp
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Button(
                            onClick = onDismiss,
                            colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = AmoledBlack)
                        ) {
                            Text("Готово")
                        }
                    }
                }
            }
        }
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AmoledSurface,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = { Text("Спецификация готова", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(result.message, color = TextPrimary, fontSize = 13.sp)
                Text("${result.fileName} (${result.markdown.length} симв.)", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
        },
        confirmButton = {
            if (result.shareUri != null) {
                Button(
                    onClick = onShare,
                    colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = AmoledBlack)
                ) {
                    Text("Поделиться")
                }
            } else {
                Button(onClick = onDismiss) { Text("ОК") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть", color = TextSecondary) }
        }
    )
}

@Composable
private fun GitHubSyncDialog(
    initialConfig: GitHubSyncConfig,
    queueCount: Int,
    onSaveAndPush: (GitHubSyncConfig, (GitHubPushResult) -> Unit) -> Unit,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var repo by remember { mutableStateOf(initialConfig.repo) }
    var branch by remember { mutableStateOf(initialConfig.branch) }
    var workflow by remember { mutableStateOf(initialConfig.workflowFile) }
    var token by remember { mutableStateOf(initialConfig.token) }
    var trigger by remember { mutableStateOf(initialConfig.triggerWorkflow) }
    var sending by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<GitHubPushResult?>(null) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .heightIn(max = 600.dp),
            shape = RoundedCornerShape(20.dp),
            color = AmoledSurface,
            border = BorderStroke(1.dp, AmoledBorder)
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Отправка правок на GitHub ($queueCount)", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Коммитит ui_edits/ui_spec_*.md прямо в репозиторий и при желании сразу запускает сборку нового APK.",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = repo,
                    onValueChange = { repo = it },
                    label = { Text("Репозиторий (owner/repo)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = branch,
                        onValueChange = { branch = it },
                        label = { Text("Ветка") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = workflow,
                        onValueChange = { workflow = it },
                        label = { Text("Workflow") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("GitHub Token (contents/actions: write)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Запустить сборку APK сразу", color = TextPrimary, fontSize = 13.sp)
                    Switch(
                        checked = trigger,
                        onCheckedChange = { trigger = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = AmoledBlack, checkedTrackColor = SpotifyGreen)
                    )
                }

                result?.let { r ->
                    Text(
                        text = r.message,
                        color = if (r.success) SpotifyGreen else DeleteRed,
                        fontSize = 12.sp
                    )
                    if (r.actionsUrl.isNotBlank() || r.fileUrl.isNotBlank()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (r.fileUrl.isNotBlank()) {
                                OutlinedButton(onClick = { onOpenUrl(r.fileUrl) }) { Text("Открыть файл", fontSize = 11.sp) }
                            }
                            if (r.actionsUrl.isNotBlank()) {
                                OutlinedButton(onClick = { onOpenUrl(r.actionsUrl) }) { Text("Открыть Actions", fontSize = 11.sp) }
                            }
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Закрыть", color = TextSecondary) }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = !sending && token.isNotBlank(),
                        onClick = {
                            sending = true
                            result = null
                            onSaveAndPush(
                                GitHubSyncConfig(repo, branch, workflow, token, trigger)
                            ) { pushRes ->
                                sending = false
                                result = pushRes
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = AmoledBlack)
                    ) {
                        if (sending) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = AmoledBlack)
                        } else {
                            Text("Отправить")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PasteAiPatchDialog(
    initialConfig: GitHubSyncConfig,
    initialText: String,
    initialHint: String,
    onReadSmartPatch: () -> PatchValidationResult.Valid?,
    onOpenBrowserPatch: (String, String, String) -> Unit,
    onSaveJsonAndUpload: (String, String, String) -> Unit,
    onOpenHelp: () -> Unit,
    onApplyAndPush: (GitHubSyncConfig, String, (GitHubPushResult) -> Unit) -> Unit,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var repo by remember { mutableStateOf(initialConfig.repo) }
    var branch by remember { mutableStateOf(initialConfig.branch) }
    var token by remember { mutableStateOf(initialConfig.token) }
    var patchText by remember { mutableStateOf(initialText) }
    var clipHint by remember { mutableStateOf(initialHint) }
    val collectedParts = remember { mutableStateListOf<PatchValidationResult.Valid>() }
    var sending by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<GitHubPushResult?>(null) }

    val validation = remember(patchText) {
        if (patchText.isBlank()) null else UiSpecExporter.parseAndValidatePatch(patchText)
    }
    val combinedValid = remember(collectedParts.toList(), validation) {
        val all = buildList {
            addAll(collectedParts)
            if (validation is PatchValidationResult.Valid) add(validation)
        }
        UiSpecExporter.mergeValidPatches(all)
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(20.dp),
            color = AmoledSurface,
            border = BorderStroke(1.dp, AmoledBorder)
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Применить ответ ИИ",
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(onClick = onOpenHelp, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Text("Гид ?", color = EditBlue, fontSize = 12.sp)
                    }
                }
                Text(
                    "Подставляется автоматически ТОЛЬКО чистый JSON-патч (инструкция и токены игнорируются).",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
                OutlinedTextField(
                    value = patchText,
                    onValueChange = {
                        patchText = it
                        clipHint = ""
                    },
                    label = { Text("JSON-ответ ИИ") },
                    placeholder = { Text("{\"summary\": ..., \"patches\": [...]}") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val found = onReadSmartPatch()
                            if (found != null) {
                                patchText = found.normalizedJson
                                clipHint = ""
                            } else {
                                clipHint = "В буфере пока нет валидного JSON-патча."
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("Вставить JSON", fontSize = 11.sp)
                    }
                    OutlinedButton(
                        enabled = validation is PatchValidationResult.Valid,
                        onClick = {
                            val v = validation as? PatchValidationResult.Valid ?: return@OutlinedButton
                            collectedParts.add(v)
                            patchText = ""
                            clipHint = "Часть #${collectedParts.size} добавлена (${v.patchCount} правок). Вставьте следующий ответ ИИ или отправляйте всё разом!"
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        border = BorderStroke(
                            1.dp,
                            if (validation is PatchValidationResult.Valid) SpotifyGreen else AmoledBorder
                        ),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text(
                            "+ В сборку",
                            fontSize = 11.sp,
                            color = if (validation is PatchValidationResult.Valid) SpotifyGreen else TextSecondary
                        )
                    }
                    if (patchText.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { patchText = ""; result = null },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("Очистить", fontSize = 11.sp, color = TextSecondary)
                        }
                    }
                }

                if (collectedParts.isNotEmpty()) {
                    val totalCollected = collectedParts.sumOf { it.patchCount }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(AmoledCard)
                            .border(1.dp, SpotifyGreen.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "Накоплено частей: ${collectedParts.size} · Всего правок: $totalCollected",
                            color = SpotifyGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        collectedParts.forEachIndexed { idx, part ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "#${idx + 1}: ${part.patchCount} правок — ${part.summary.take(36)}",
                                    color = TextSecondary,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    "✕",
                                    color = TextSecondary,
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { collectedParts.removeAt(idx) }
                                        .padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }

                when (val v = validation) {
                    is PatchValidationResult.Valid -> Text(
                        "✓ Валидный патч (${v.patchCount} правок): ${v.summary}",
                        color = SpotifyGreen,
                        fontSize = 11.sp
                    )
                    is PatchValidationResult.Invalid -> Text(
                        "✗ ${v.error}",
                        color = DeleteRed,
                        fontSize = 11.sp
                    )
                    null -> if (clipHint.isNotBlank()) {
                        Text(clipHint, color = RevertAmber, fontSize = 11.sp)
                    }
                }

                HorizontalDivider(color = AmoledBorder)
                Text(
                    "Способ 1 (проще, БЕЗ токена): откроется ваш GitHub в браузере прямо на создании ui_edits/patch_*.json — просто вставьте JSON и нажмите Commit.",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = repo,
                        onValueChange = { repo = it },
                        label = { Text("Форк (ник/chezokfi)") },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f)
                    )
                    OutlinedTextField(
                        value = branch,
                        onValueChange = { branch = it },
                        label = { Text("Ветка") },
                        singleLine = true,
                        modifier = Modifier.weight(0.8f)
                    )
                }
                val isTooBigForPaste =
                    combinedValid != null && combinedValid.normalizedJson.length > UiSpecExporter.SAFE_PASTE_CHAR_LIMIT

                if (isTooBigForPaste && combinedValid != null) {
                    Text(
                        "⚠ Большой патч (${combinedValid.normalizedJson.length} симв.) — телефон может обрезать вставку текста на 20 000! Рекомендуем загрузить файлом .json (лимита нет).",
                        color = RevertAmber,
                        fontSize = 11.sp
                    )
                    Button(
                        onClick = { onSaveJsonAndUpload(repo, branch, combinedValid.normalizedJson) },
                        colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = AmoledBlack),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Сохранить .json + Upload (${combinedValid.patchCount} правок)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    OutlinedButton(
                        onClick = { onOpenBrowserPatch(repo, branch, combinedValid.normalizedJson) },
                        border = BorderStroke(1.dp, AmoledBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Всё равно скопировать и открыть текст",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                } else {
                    OutlinedButton(
                        enabled = combinedValid != null,
                        onClick = {
                            val valid = combinedValid ?: return@OutlinedButton
                            onOpenBrowserPatch(repo, branch, valid.normalizedJson)
                        },
                        border = BorderStroke(
                            1.dp,
                            if (combinedValid != null) SpotifyGreen else AmoledBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val label = if (combinedValid != null && collectedParts.isNotEmpty()) {
                            "Открыть GitHub (БЕЗ токена · ${combinedValid.patchCount} правок)"
                        } else {
                            "Открыть GitHub в браузере (БЕЗ токена)"
                        }
                        Text(
                            label,
                            color = if (combinedValid != null) SpotifyGreen else TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (combinedValid != null) {
                        TextButton(
                            onClick = { onSaveJsonAndUpload(repo, branch, combinedValid.normalizedJson) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text("Или сохранить файлом .json + Upload", color = EditBlue, fontSize = 11.sp)
                        }
                    }
                }

                HorizontalDivider(color = AmoledBorder)
                Text(
                    "Способ 2 (в 1 тап прямо из приложения): нужен токен только для вашего форка.",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("GitHub Token (не для JSON!)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = { onOpenUrl("https://github.com/CHEZ0K/chezokfi/fork") },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("1. Сделать форк", color = EditBlue, fontSize = 11.sp)
                    }
                    TextButton(
                        onClick = { onOpenUrl("https://github.com/settings/personal-access-tokens/new") },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("2. Создать токен", color = EditBlue, fontSize = 11.sp)
                    }
                }

                result?.let { r ->
                    Text(
                        text = r.message,
                        color = if (r.success) SpotifyGreen else DeleteRed,
                        fontSize = 12.sp
                    )
                    if (r.actionsUrl.isNotBlank() || r.fileUrl.isNotBlank()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (r.fileUrl.isNotBlank()) {
                                OutlinedButton(onClick = { onOpenUrl(r.fileUrl) }) { Text("Файл", fontSize = 11.sp) }
                            }
                            if (r.actionsUrl.isNotBlank()) {
                                OutlinedButton(onClick = { onOpenUrl(r.actionsUrl) }) { Text("Actions", fontSize = 11.sp) }
                            }
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Закрыть", color = TextSecondary) }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = !sending && combinedValid != null && token.isNotBlank(),
                        onClick = {
                            val payload = combinedValid ?: return@Button
                            sending = true
                            result = null
                            onApplyAndPush(
                                GitHubSyncConfig(repo, branch, initialConfig.workflowFile, token, false),
                                payload.normalizedJson
                            ) { pushRes ->
                                sending = false
                                result = pushRes
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = AmoledBlack)
                    ) {
                        if (sending) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = AmoledBlack)
                        } else {
                            Text(
                                if (combinedValid != null && collectedParts.isNotEmpty())
                                    "Отправить (${combinedValid.patchCount})"
                                else
                                    "Отправить (токен)"
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HelpGuideDialog(
    repo: String,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .heightIn(max = 640.dp),
            shape = RoundedCornerShape(20.dp),
            color = AmoledSurface,
            border = BorderStroke(1.dp, AmoledBorder)
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Как менять дизайн (для новичков)", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("Программирование, ПК и платные API не нужны. Всё работает через бесплатный GitHub и любую нейросеть (DeepSeek / Gemini / ChatGPT).", color = TextSecondary, fontSize = 12.sp)

                GuideStep("1", "Выберите элементы", "Включите «Удалить» или «Править», тапайте по кнопкам/тексту на экране и опишите, что поменять.")
                GuideStep("2", "Отправьте файл нейросети", "Нажмите «Экспорт .md» → «Поделиться» и скиньте файл в бесплатный DeepSeek / Gemini / ChatGPT. В файле уже есть готовая инструкция и реальный код.")
                GuideStep("3", "Скопируйте JSON-ответ ИИ", "Нейросеть вернёт блок с кодом JSON. Нажмите «Копировать» рядом с ним.")
                GuideStep("4", "Сделайте свою копию (Fork) — 1 раз", "Откройте CHEZ0K/chezokfi на GitHub и нажмите Fork — у вас появится бесплатная личная копия вида ваш_ник/chezokfi. Вкладка Actions → зелёная кнопка «I understand... Enable them».")
                GuideStep("5", "Соберите свой APK (2 варианта)", "• Без токена: в окне «Применить ответ ИИ» нажмите «Открыть GitHub в браузере» → вставьте скопированный JSON → нажмите Commit changes.\n• В 1 тап из приложения: 1 раз создайте fine-grained токен только для своего форка (права Contents: Read and write, Actions: Read and write) и сохраните его в окне патча.")
                GuideStep("6", "Скачайте готовый APK", "GitHub сам проверит код (если ИИ ошибся — основной код НЕ сломается!) и через ~7 минут положит новый APK во вкладку Releases вашего форка.")
                GuideStep("7", "Обновление базы и откат", "• Когда выйдет новая версия базы CHEZ0K/chezokfi — запустите «Sync Base & Replay My UI» в Actions, чтобы обновить приложение и сохранить все свои UI-патчи.\n• Если патч сломал компиляцию — нажмите «Починить ошибку с ИИ» и скиньте готовый файл в DeepSeek.\n• Для отмены — «Откатить последний патч» (работает и БЕЗ токена в браузере!).")

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onOpenUrl("https://github.com/CHEZ0K/chezokfi/fork") }, modifier = Modifier.weight(1f)) {
                        Text("Fork", fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = { onOpenUrl(UiSpecExporter.buildSyncWorkflowUrl(repo)) }, modifier = Modifier.weight(1f)) {
                        Text("Sync UI", fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = { onOpenUrl("https://github.com/$repo/releases") }, modifier = Modifier.weight(1f)) {
                        Text("Releases", fontSize = 11.sp)
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = AmoledBlack)
                    ) {
                        Text("Понятно")
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideStep(number: String, title: String, body: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AmoledCard)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(SpotifyGreen.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center
        ) {
            Text(number, color = SpotifyGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(body, color = TextSecondary, fontSize = 11.sp)
        }
    }
}

@Composable
private fun RevertPatchDialog(
    initialConfig: GitHubSyncConfig,
    onRevert: (GitHubSyncConfig, (GitHubPushResult) -> Unit) -> Unit,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var repo by remember { mutableStateOf(initialConfig.repo) }
    var branch by remember { mutableStateOf(initialConfig.branch) }
    var token by remember { mutableStateOf(initialConfig.token) }
    var sending by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<GitHubPushResult?>(null) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .heightIn(max = 560.dp),
            shape = RoundedCornerShape(20.dp),
            color = AmoledSurface,
            border = BorderStroke(1.dp, AmoledBorder)
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Откатить последний патч", color = RevertAmber, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "GitHub Actions отменит последний коммит ui-patch: и пересоберёт APK с той же подписью — обновление встанет поверх без потери входа в Spotify.",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = repo,
                    onValueChange = { repo = it },
                    label = { Text("Репозиторий (owner/repo)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = branch,
                    onValueChange = { branch = it },
                    label = { Text("Ветка") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { onOpenUrl(UiSpecExporter.buildRevertWorkflowUrl(repo)) },
                    border = BorderStroke(1.dp, RevertAmber),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Откатить в браузере (БЕЗ токена · Run workflow)",
                        color = RevertAmber,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                HorizontalDivider(color = AmoledBorder)
                Text(
                    "Или в 1 тап прямо из приложения (нужен токен):",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("GitHub Token (contents/actions: write)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                result?.let { r ->
                    Text(
                        text = r.message,
                        color = if (r.success) SpotifyGreen else DeleteRed,
                        fontSize = 12.sp
                    )
                    if (r.actionsUrl.isNotBlank()) {
                        OutlinedButton(onClick = { onOpenUrl(r.actionsUrl) }) {
                            Text("Открыть Actions", fontSize = 11.sp)
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Закрыть", color = TextSecondary) }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = !sending && token.isNotBlank(),
                        onClick = {
                            sending = true
                            result = null
                            onRevert(
                                GitHubSyncConfig(repo, branch, initialConfig.workflowFile, token, false)
                            ) { pushRes ->
                                sending = false
                                result = pushRes
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = RevertAmber, contentColor = AmoledBlack)
                    ) {
                        if (sending) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = AmoledBlack)
                        } else {
                            Text("Откатить")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PostUpdateCleanupDialog(
    queueCount: Int,
    onClearOld: () -> Unit,
    onKeep: () -> Unit
) {
    val delCountText = "$queueCount шт."
    AlertDialog(
        onDismissRequest = onKeep,
        containerColor = AmoledSurface,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = { Text("Приложение обновилось", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Превью-маски автоматически скрыты, чтобы не закрывать новый интерфейс.",
                    color = TextPrimary,
                    fontSize = 13.sp
                )
                Text(
                    "Удалить старые задачи и правки из очереди ($delCountText) или оставить на случай, если что-то из них ещё нужно? Включить маски обратно или посмотреть список можно в меню редактора.",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onClearOld,
                colors = ButtonDefaults.buttonColors(containerColor = DeleteRed, contentColor = Color.White)
            ) {
                Text("Удалить старые")
            }
        },
        dismissButton = {
            TextButton(onClick = onKeep) {
                Text("Оставить", color = TextPrimary)
            }
        }
    )
}

@Composable
private fun SlidersGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.1f
        val y1 = h * 0.28f
        val y2 = h * 0.50f
        val y3 = h * 0.72f
        drawLine(tint, Offset(w * 0.12f, y1), Offset(w * 0.88f, y1), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.12f, y2), Offset(w * 0.88f, y2), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.12f, y3), Offset(w * 0.88f, y3), strokeWidth = stroke, cap = StrokeCap.Round)
        drawCircle(tint, radius = stroke * 1.15f, center = Offset(w * 0.34f, y1))
        drawCircle(tint, radius = stroke * 1.15f, center = Offset(w * 0.68f, y2))
        drawCircle(tint, radius = stroke * 1.15f, center = Offset(w * 0.42f, y3))
    }
}
