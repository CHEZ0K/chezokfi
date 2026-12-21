package com.quackify.compose.screens

import android.app.Activity
import android.content.ContextWrapper
import android.os.Build
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.quackify.compose.theme.EncoreColors
import com.quackify.backend.core.util.runSuspendCatching

enum class SystemBarsMode(val raw: Int) {
    BOTH(0),
    STATUS_BAR_ONLY(1),
    NAV_BAR_ONLY(2),
    NONE(3);

    fun next(): SystemBarsMode = when (this) {
        BOTH -> STATUS_BAR_ONLY
        STATUS_BAR_ONLY -> NAV_BAR_ONLY
        NAV_BAR_ONLY -> NONE
        NONE -> BOTH
    }

    companion object {
        fun fromRaw(raw: Int): SystemBarsMode = entries.firstOrNull { it.raw == raw } ?: BOTH
    }
}

val LocalSystemBarsMode = staticCompositionLocalOf { SystemBarsMode.BOTH }
val LocalIsSplitPane = staticCompositionLocalOf { false }

fun findDialogWindow(view: View): Window? {
    var parent = view.parent
    while (parent != null) {
        if (parent is DialogWindowProvider) {
            return parent.window
        }
        parent = parent.parent
    }
    var ctx = view.context
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx.window
        ctx = ctx.baseContext
    }
    return null
}

/** Windows that already had edge-to-edge applied; weak, so a closed sheet's window is not kept alive. */
private val edgeToEdgeWindows: MutableSet<Window> =
    java.util.Collections.newSetFromMap(java.util.WeakHashMap())

fun applySystemBars(window: Window, view: View, mode: SystemBarsMode) {
    if (edgeToEdgeWindows.add(window)) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
        window.attributes.layoutInDisplayCutoutMode !=
        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    ) {
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }
    val targetView = runSuspendCatching { window.decorView }.getOrNull() ?: view
    val controller = WindowCompat.getInsetsController(window, targetView)
    if (controller.systemBarsBehavior != WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE) {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
    when (mode) {
        SystemBarsMode.BOTH -> controller.show(WindowInsetsCompat.Type.systemBars())
        SystemBarsMode.STATUS_BAR_ONLY -> {
            controller.show(WindowInsetsCompat.Type.statusBars())
            controller.hide(WindowInsetsCompat.Type.navigationBars())
        }
        SystemBarsMode.NAV_BAR_ONLY -> {
            controller.hide(WindowInsetsCompat.Type.statusBars())
            controller.show(WindowInsetsCompat.Type.navigationBars())
        }
        SystemBarsMode.NONE -> controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}

@Composable
fun SyncDialogSystemBars(mode: SystemBarsMode = LocalSystemBarsMode.current) {
    val view = LocalView.current
    DisposableEffect(view, mode) {
        fun sync() {
            val window = findDialogWindow(view) ?: return
            applySystemBars(window, view, mode)
        }

        sync()

        val preDrawListener = ViewTreeObserver.OnPreDrawListener {
            sync()
            true
        }
        view.viewTreeObserver.addOnPreDrawListener(preDrawListener)

        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                sync()
            }
            override fun onViewDetachedFromWindow(v: View) {}
        }
        view.addOnAttachStateChangeListener(attachListener)

        onDispose {
            view.removeOnAttachStateChangeListener(attachListener)
            if (view.viewTreeObserver.isAlive) {
                view.viewTreeObserver.removeOnPreDrawListener(preDrawListener)
            }
        }
    }
}

@Composable
fun SystemBarsIcon(
    mode: SystemBarsMode,
    modifier: Modifier = Modifier,
    color: Color = EncoreColors.TextPrimary
) {
    Canvas(
        modifier = modifier.size(width = 20.dp, height = 30.dp)
    ) {
        val strokeWidth = 1.5.dp.toPx()
        val cornerRadius = 3.5.dp.toPx()

        // Outer phone frame
        drawRoundRect(
            color = color,
            topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f),
            size = Size(size.width - strokeWidth, size.height - strokeWidth),
            cornerRadius = CornerRadius(cornerRadius, cornerRadius),
            style = Stroke(width = strokeWidth)
        )

        // Top bar (Status bar)
        if (mode == SystemBarsMode.BOTH || mode == SystemBarsMode.STATUS_BAR_ONLY) {
            val barHeight = 2.dp.toPx()
            val barMarginX = 3.dp.toPx()
            val barTop = 3.5.dp.toPx()
            drawRoundRect(
                color = color,
                topLeft = Offset(barMarginX, barTop),
                size = Size(size.width - (barMarginX * 2), barHeight),
                cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                style = Fill
            )
        }

        // Bottom bar (Navigation bar)
        if (mode == SystemBarsMode.BOTH || mode == SystemBarsMode.NAV_BAR_ONLY) {
            val barHeight = 2.dp.toPx()
            val barMarginX = 4.5.dp.toPx()
            val barTop = size.height - 5.5.dp.toPx()
            drawRoundRect(
                color = color,
                topLeft = Offset(barMarginX, barTop),
                size = Size(size.width - (barMarginX * 2), barHeight),
                cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                style = Fill
            )
        }
    }
}
