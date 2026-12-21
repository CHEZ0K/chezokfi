package com.quackify.compose.sheets

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.SecureFlagPolicy
import com.quackify.compose.components.LocalSheetToastState
import com.quackify.compose.components.SheetToastPopup
import com.quackify.compose.screens.SyncDialogSystemBars

/**
 * A modal sheet is its own window, so the Activity's edge-to-edge setup does
 * not reach it: the sheet falls back to a light dialog theme and repaints the
 * status and navigation bars with light icons while it is open. These flags
 * pin the bars to light icons on dark, matching the rest of the app.
 */
@OptIn(ExperimentalMaterial3Api::class)
internal val DarkSystemBarsSheet = ModalBottomSheetProperties(
    isAppearanceLightStatusBars = false,
    isAppearanceLightNavigationBars = false
)

@OptIn(ExperimentalMaterial3Api::class)
internal val BackNotDismissSheet = ModalBottomSheetProperties(
    shouldDismissOnBackPress = false,
    shouldDismissOnClickOutside = true,
    securePolicy = SecureFlagPolicy.Inherit,
    isAppearanceLightStatusBars = false,
    isAppearanceLightNavigationBars = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EncoreModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    sheetMaxWidth: Dp = BottomSheetDefaults.SheetMaxWidth,
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    contentColor: Color = contentColorFor(containerColor),
    tonalElevation: Dp = BottomSheetDefaults.Elevation,
    scrimColor: Color = BottomSheetDefaults.ScrimColor,
    dragHandle: @Composable (() -> Unit)? = { BottomSheetDefaults.DragHandle() },
    contentWindowInsets: @Composable () -> WindowInsets = { WindowInsets(0, 0, 0, 0) },
    properties: ModalBottomSheetProperties = DarkSystemBarsSheet,
    content: @Composable ColumnScope.() -> Unit,
) {
    SyncDialogSystemBars()

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        sheetMaxWidth = sheetMaxWidth,
        shape = shape,
        containerColor = containerColor,
        contentColor = contentColor,
        tonalElevation = tonalElevation,
        scrimColor = scrimColor,
        dragHandle = dragHandle,
        contentWindowInsets = contentWindowInsets,
        properties = properties,
    ) {
        SyncDialogSystemBars()
        // The sheet is its own window above the activity: without this, a
        // toast fired underneath lands behind its surface and scrim. The
        // popup rides the sheet's window instead, above both, pinned to the
        // window's own bottom so the bars show wherever the sheet itself
        // stands. The popup stands down (and the base layer takes the toast
        // back with its remaining stay) the moment the sheet starts hiding —
        // the hidden target flips before the slide itself finishes, so the
        // bars exit while the sheet is still on screen and the handoff is
        // animated on both ends instead of a blink.
        LocalSheetToastState.current?.let { sheetToast ->
            SheetToastPopup(
                state = sheetToast,
                sheetVisible = sheetState.targetValue != SheetValue.Hidden,
            )
        }
        content()
    }
}
