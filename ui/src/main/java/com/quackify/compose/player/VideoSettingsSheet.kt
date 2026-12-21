package com.quackify.compose.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import com.quackify.compose.components.animatedNavigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicText
import com.quackify.compose.R
import com.quackify.compose.theme.EncoreAnimation
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreTheme

/** The speeds the video sheet offers, matching the podcast controls. */
internal val VIDEO_SPEED_OPTIONS = listOf(0.5f, 0.8f, 1f, 1.2f, 1.5f, 2f, 2.5f, 3f, 3.5f)

/** Which sub-page of the video settings sheet is showing, if any. */
internal enum class VideoSettingsPage { SPEED, QUALITY }

/**
 * The video player's settings, as a bottom sheet instead of a cramped corner
 * menu: one row per choice, the current pick highlighted, and the transcript
 * toggles only present when an episode actually has one.
 *
 * Both entry points open this same sheet — the gear on the inline video card
 * (which only used to offer quality) and the three-dot in fullscreen (which
 * crammed transcript, translation, language and quality into a dropdown) —
 * so the two no longer teach different models of the same player.
 *
 * [showSpeed] is set for the fullscreen entry, where the transport row has
 * no speed pill of its own; the inline card sits next to the podcast
 * controls that already carry one.
 *
 * The speed and quality lists grew past what one panel should hold, so they
 * live behind their own rows now: tapping either swaps the panel for a
 * sub-page inside the same sheet, rising from the bottom edge with the same
 * slide-and-fade the connect sheet uses for its status page — and back
 * retracts it the same way instead of snapping.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoSettingsSheet(
    onDismiss: () -> Unit,
    hasTranscript: Boolean,
    transcriptShown: Boolean,
    onTranscriptToggle: (Boolean) -> Unit,
    translationEnabled: Boolean,
    onTranslationToggle: (Boolean) -> Unit,
    translationLanguageLabel: String,
    onPickTranslationLanguage: () -> Unit,
    videoQualities: List<Int>,
    selectedQuality: Int,
    onVideoQuality: (Int) -> Unit,
    playbackSpeed: Float = 1f,
    onPlaybackSpeed: ((Float) -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    var page by remember { mutableStateOf<VideoSettingsPage?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = EncoreColors.Card
    ) {
        BackHandler(enabled = page != null) { page = null }
        // The sub-pages swap in with the same rhythm as the sheet itself:
        // they rise from the bottom edge like nested sheets and retract the
        // same way on back, instead of appearing in one frame.
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                if (targetState != null) {
                    (slideInVertically(
                        tween(EncoreAnimation.ScreenEnterDuration, easing = EncoreAnimation.BoxInterpolator)
                    ) { it } + fadeIn(tween(EncoreAnimation.ScreenEnterDuration))) togetherWith
                        (slideOutVertically(
                            tween(EncoreAnimation.ScreenExitDuration, easing = EncoreAnimation.BoxInterpolator)
                        ) { -it / 5 } + fadeOut(tween(EncoreAnimation.ScreenExitDuration)))
                } else {
                    (slideInVertically(
                        tween(EncoreAnimation.ScreenEnterDuration, easing = EncoreAnimation.BoxInterpolator)
                    ) { -it / 5 } + fadeIn(tween(EncoreAnimation.ScreenEnterDuration))) togetherWith
                        (slideOutVertically(
                            tween(EncoreAnimation.ScreenExitDuration, easing = EncoreAnimation.BoxInterpolator)
                        ) { it } + fadeOut(tween(EncoreAnimation.ScreenExitDuration)))
                }
            },
            label = "videoSettingsPage"
        ) { showing ->
            when (showing) {
                VideoSettingsPage.SPEED -> VideoSubPage(
                    title = stringResource(R.string.playback_speed),
                    onBack = { page = null },
                ) {
                    VIDEO_SPEED_OPTIONS.forEach { speed ->
                        SheetPickRow(
                            title = speedLabel(speed),
                            selected = playbackSpeed == speed,
                            onClick = {
                                onPlaybackSpeed?.invoke(speed)
                                page = null
                            }
                        )
                    }
                }

                VideoSettingsPage.QUALITY -> VideoSubPage(
                    title = stringResource(R.string.video_quality),
                    onBack = { page = null },
                ) {
                    SheetPickRow(
                        title = stringResource(R.string.auto),
                        selected = selectedQuality == 0,
                        onClick = {
                            onVideoQuality(0)
                            page = null
                        }
                    )
                    videoQualities.forEach { height ->
                        SheetPickRow(
                            title = "${height}p",
                            selected = selectedQuality == height,
                            onClick = {
                                onVideoQuality(height)
                                page = null
                            }
                        )
                    }
                }

                null -> LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 24.dp)
                ) {
                    item {
                        SheetTitle(text = stringResource(R.string.video_settings))
                    }
                    if (hasTranscript) {
                        item {
                            SheetLabel(text = stringResource(R.string.transcript))
                            SheetSwitchRow(
                                title = if (transcriptShown) {
                                    stringResource(R.string.hide_transcript)
                                } else {
                                    stringResource(R.string.show_transcript)
                                },
                                checked = transcriptShown,
                                onChange = onTranscriptToggle
                            )
                            if (transcriptShown) {
                                SheetSwitchRow(
                                    title = stringResource(R.string.transcript_translation),
                                    checked = translationEnabled,
                                    onChange = onTranslationToggle
                                )
                                SheetPickRow(
                                    title = stringResource(R.string.lyrics_translation_language),
                                    value = translationLanguageLabel,
                                    onClick = onPickTranslationLanguage
                                )
                            }
                        }
                    }
                    if (onPlaybackSpeed != null) {
                        item {
                            SheetLabel(text = stringResource(R.string.playback))
                            SheetPickRow(
                                title = stringResource(R.string.playback_speed),
                                value = speedLabel(playbackSpeed),
                                onClick = { page = VideoSettingsPage.SPEED }
                            )
                        }
                    }
                    item {
                        SheetLabel(text = stringResource(R.string.playback))
                        val autoLabel = stringResource(R.string.auto)
                        val qualityValue = if (selectedQuality > 0) "${selectedQuality}p" else autoLabel
                        SheetPickRow(
                            title = stringResource(R.string.video_quality),
                            value = qualityValue,
                            onClick = { page = VideoSettingsPage.QUALITY }
                        )
                    }
                }
            }
        }
    }
}

/**
 * A sub-page inside the sheet: a back row with the page title, then the
 * rows the page exists to show. Same column rhythm as the main panel so
 * the swap between them reads as one sheet re-papering itself.
 */
@Composable
private fun VideoSubPage(
    title: String,
    onBack: () -> Unit,
    rows: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animatedNavigationBarsPadding()
            .padding(bottom = 24.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onBack)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(R.drawable.encore_icon_arrow_left_24),
                contentDescription = stringResource(R.string.back),
                tint = EncoreColors.TextPrimary,
                modifier = Modifier.padding(4.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            BasicText(
                text = title,
                style = EncoreTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = EncoreColors.TextPrimary
                )
            )
        }
        Column(modifier = Modifier.fillMaxWidth()) {
            rows()
        }
    }
}

internal fun speedLabel(speed: Float): String =
    if (speed == 1f) "1x" else "${speed}x"

@Composable
private fun SheetTitle(text: String) {
    BasicText(
        text = text,
        style = EncoreTheme.typography.titleMedium.copy(
            fontWeight = FontWeight.Bold,
            color = EncoreColors.TextPrimary
        ),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

@Composable
private fun SheetLabel(text: String) {
    BasicText(
        text = text,
        style = EncoreTheme.typography.marginal.copy(
            color = EncoreColors.TextSecondary,
            fontSize = 12.sp
        ),
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun SheetSwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(
            text = title,
            style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextPrimary),
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = EncoreColors.Green,
                checkedThumbColor = EncoreColors.PureBlack,
                uncheckedTrackColor = EncoreColors.Card,
                uncheckedThumbColor = EncoreColors.TextSecondary
            )
        )
    }
}

@Composable
private fun SheetPickRow(
    title: String,
    value: String? = null,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BasicText(
            text = title,
            style = EncoreTheme.typography.bodyMedium.copy(
                color = if (selected) EncoreColors.Green else EncoreColors.TextPrimary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
            ),
            modifier = Modifier.weight(1f)
        )
        if (value != null) {
            BasicText(
                text = value,
                style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary)
            )
        }
        if (selected) {
            Icon(
                painter = androidx.compose.ui.res.painterResource(R.drawable.encore_icon_check_24),
                contentDescription = null,
                tint = EncoreColors.Green,
                modifier = Modifier.padding(end = 4.dp)
            )
        }
    }
}
