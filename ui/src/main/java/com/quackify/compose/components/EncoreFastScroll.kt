package com.quackify.compose.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import my.nanihadesuka.compose.InternalLazyColumnScrollbar
import my.nanihadesuka.compose.ScrollbarSelectionActionable
import my.nanihadesuka.compose.ScrollbarSelectionMode
import my.nanihadesuka.compose.ScrollbarSettings

@Composable
fun EncoreFastScroll(
    listState: LazyListState,
    topInset: Dp = 0.dp,
    bottomInset: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        content()
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(top = topInset, bottom = bottomInset)
        ) {
            InternalLazyColumnScrollbar(
                state = listState,
                settings = ScrollbarSettings(
                    thumbThickness = 6.dp,
                    scrollbarPadding = 3.dp,
                    thumbMinLength = 0.14f,
                    thumbMaxLength = 0.25f,
                    thumbUnselectedColor = Color.White.copy(alpha = 0.30f),
                    thumbSelectedColor = Color.White.copy(alpha = 0.55f),
                    selectionMode = ScrollbarSelectionMode.Full,
                    selectionActionable = ScrollbarSelectionActionable.WhenVisible,
                    hideDelayMillis = 1000,
                    hideDisplacement = 0.dp,
                    durationAnimationMillis = 250,
                )
            )
        }
    }
}
