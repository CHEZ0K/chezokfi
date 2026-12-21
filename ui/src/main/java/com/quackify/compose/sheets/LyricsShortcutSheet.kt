package com.quackify.compose.sheets

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import com.quackify.compose.components.animatedNavigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quackify.backend.core.store.StreamSource
import com.quackify.backend.library.lyrics.translationLanguageName
import com.quackify.compose.R
import com.quackify.compose.player.LyricsAlignment
import com.quackify.compose.player.LyricsOptions
import com.quackify.compose.player.LYRICS_OFFSET_TENTHS_MAX
import com.quackify.compose.player.LYRICS_OFFSET_TENTHS_MIN
import com.quackify.compose.player.TRANSLATION_DEVICE_LANGUAGE
import com.quackify.compose.theme.EncoreAnimation
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreTheme
import java.util.Locale

/**
 * Lyrics shortcuts while reading them fullscreen: the share action that used
 * to live on the top bar, plus every lyrics setting the reader might want to
 * flip without leaving the screen. Each entry applies immediately through
 * [LyricsOptions]; changing a translation or source setting re-fetches the
 * current track's lyrics on its own.
 *
 * [coolReading] is the CoolLyrics borrow: while the reader under this sheet
 * is reading in CoolLyrics, the mode keeps the screen on by itself and the
 * "Keep screen on" row waits greyed out, because the stored switch is only
 * borrowed — never written — and flipping it would lie about what the mode
 * will hand back when it leaves.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsShortcutSheet(
    streamSource: String = "",
    wordSynced: Boolean,
    coolReading: Boolean = false,
    onDismiss: () -> Unit,
    onShareClick: () -> Unit,
    onOpenTranslationLanguage: () -> Unit,
    onOpenLyricsSources: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val appLocale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val translationEnabled = LyricsOptions.translationEnabled
    val translationLanguage = LyricsOptions.translationLanguage
    val prioritizeWordSynced = LyricsOptions.prioritizeWordSynced
    val keepScreenOn = LyricsOptions.keepScreenOn
    val deepFeelEnabled = LyricsOptions.deepFeelEnabled
    val coolLyricsEnabled = LyricsOptions.coolLyricsEnabled
    val nextTrackPeek = LyricsOptions.nextTrackPeek
    val offsetTenths = LyricsOptions.offsetTenths
    val activeStream = StreamSource.entries.firstOrNull { it.key == streamSource }
    val providerOrder = LyricsOptions.providerOrderFor(activeStream ?: StreamSource.SPOTIFY)
    val offsetLabel = remember(offsetTenths) {
        String.format(Locale.US, "%+.1f s", offsetTenths / 10f)
    }
    var fineTuneOpen by remember { mutableStateOf(false) }
    val deviceLanguageName = remember(appLocale) {
        appLocale.displayLanguage.takeIf { it.isNotBlank() && !it.equals(appLocale.language, ignoreCase = true) }
            ?: appLocale.getDisplayLanguage(appLocale)
    }
    val deviceLanguageTemplate = stringResource(R.string.lyrics_translation_device_language, deviceLanguageName)
    val translationLanguageLabel = if (translationLanguage == TRANSLATION_DEVICE_LANGUAGE) {
        deviceLanguageTemplate
    } else {
        remember(translationLanguage, appLocale) {
            translationLanguageName(translationLanguage, appLocale)
        }
    }

    EncoreModalBottomSheet(
        onDismissRequest = onDismiss,
        properties = BackNotDismissSheet,
        sheetState = sheetState,
        containerColor = EncoreColors.Card,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.3f))
            )
        }
    ) {
        BackHandler {
            if (fineTuneOpen) fineTuneOpen = false else onDismiss()
        }
        AnimatedContent(
            targetState = fineTuneOpen,
            transitionSpec = {
                if (targetState) {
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
            label = "lyricsFineTunePage"
        ) { showFineTune ->
            if (showFineTune) {
                FineTuneSliderPage(
                    title = stringResource(R.string.lyrics_offset),
                    subtitle = stringResource(R.string.fine_tune_subtitle),
                    value = offsetTenths,
                    minValue = LYRICS_OFFSET_TENTHS_MIN,
                    maxValue = LYRICS_OFFSET_TENTHS_MAX,
                    step = 1,
                    formatValue = { tenths ->
                        String.format(Locale.US, "%+.1f s", tenths / 10f)
                    },
                    onValueChange = { tenths ->
                        LyricsOptions.setOffsetTenths(context, tenths)
                    },
                    onReset = {
                        LyricsOptions.setOffsetTenths(context, 0)
                    },
                    onBack = { fineTuneOpen = false },
                )
            } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .animatedNavigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = stringResource(R.string.lyrics_menu),
                style = EncoreTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                ),
                modifier = Modifier.padding(bottom = 8.dp)
            )

            // The list runs alphabetically, A-Z, the way the Settings pages
            // and the track options sheet sort: every row below sits where
            // its label spells — with one deliberate exception: Share
            // Lyrics stands at the very top, the sheet's one action and
            // the reason many open it at all, before the wall of switches.
            ShortcutActionRow(
                title = stringResource(R.string.share_lyrics),
                subtitle = stringResource(R.string.share_lyrics_desc),
                iconRes = R.drawable.encore_icon_share_android_24,
                onClick = {
                    onDismiss()
                    onShareClick()
                }
            )

            // CoolLyrics draws one word-sung line at a time on a landscape
            // canvas: with line-synced lyrics it has no word timings to
            // reveal and never takes over the reader, so the row only reads
            // while the current lyrics actually carry them.
            if (wordSynced) {
                ShortcutToggleRow(
                    title = stringResource(R.string.lyrics_cool),
                    subtitle = stringResource(R.string.lyrics_cool_desc),
                    isChecked = coolLyricsEnabled,
                    onCheckedChange = { on ->
                        onDismiss()
                        LyricsOptions.setCoolLyricsEnabled(context, on)
                    }
                )
            }

            ShortcutToggleRow(
                title = stringResource(R.string.lyrics_deepfeel),
                subtitle = stringResource(
                    if (coolReading) R.string.lyrics_deepfeel_locked
                    else R.string.lyrics_deepfeel_desc
                ),
                isChecked = deepFeelEnabled,
                enabled = !coolReading,
                onCheckedChange = { on ->
                    onDismiss()
                    LyricsOptions.setDeepFeelEnabled(context, on)
                }
            )

            // While CoolLyrics reads, the mode holds the screen on by
            // itself and the stored switch is only borrowed: the row waits
            // greyed out until the borrow ends, and the subtitle says who is
            // holding it. The thumb reads on either way — that is what the
            // reader is doing to the window right now.
            ShortcutToggleRow(
                title = stringResource(R.string.lyrics_keep_screen_on),
                subtitle = stringResource(
                    if (coolReading) R.string.lyrics_keep_screen_on_locked
                    else R.string.lyrics_keep_screen_on_desc
                ),
                isChecked = keepScreenOn || coolReading,
                enabled = !coolReading,
                onCheckedChange = { on ->
                    onDismiss()
                    LyricsOptions.setKeepScreenOn(context, on)
                }
            )

            ShortcutAlignmentRow(
                selected = LyricsOptions.alignment,
                onPick = { choice ->
                    LyricsOptions.setAlignment(context, choice)
                }
            )

            ShortcutOffsetRow(
                offsetTenths = offsetTenths,
                offsetLabel = offsetLabel,
                onOffsetChange = { tenths ->
                    LyricsOptions.setOffsetTenths(context, tenths)
                },
                onLongPress = { fineTuneOpen = true }
            )

            ShortcutValueRow(
                title = stringResource(R.string.lyrics_source),
                value = providerOrder.firstOrNull()?.label.orEmpty(),
                iconRes = R.drawable.encore_icon_check_24,
                onClick = {
                    onDismiss()
                    onOpenLyricsSources()
                }
            )

            ShortcutToggleRow(
                title = stringResource(R.string.lyrics_next_up),
                subtitle = stringResource(R.string.lyrics_next_up_desc),
                isChecked = nextTrackPeek,
                onCheckedChange = { on ->
                    onDismiss()
                    LyricsOptions.setNextTrackPeek(context, on)
                }
            )

            ShortcutToggleRow(
                title = stringResource(R.string.lyrics_prioritize_word_synced),
                subtitle = stringResource(R.string.lyrics_prioritize_word_synced_desc),
                isChecked = prioritizeWordSynced,
                onCheckedChange = { on ->
                    onDismiss()
                    LyricsOptions.setPrioritizeWordSynced(context, on)
                }
            )

            ShortcutToggleRow(
                title = stringResource(R.string.lyrics_translation),
                subtitle = stringResource(R.string.lyrics_translation_desc),
                isChecked = translationEnabled,
                onCheckedChange = { on ->
                    onDismiss()
                    LyricsOptions.setTranslationEnabled(context, on)
                }
            )

            ShortcutValueRow(
                title = stringResource(R.string.lyrics_translation_language),
                value = translationLanguageLabel,
                enabled = translationEnabled,
                iconRes = R.drawable.encore_icon_globe_24,
                onClick = {
                    onDismiss()
                    onOpenTranslationLanguage()
                }
            )

            Spacer(modifier = Modifier.height(16.dp))
        }
            }
        }
    }
}

@Composable
private fun ShortcutActionRow(
    title: String,
    subtitle: String,
    iconRes: Int,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = null,
            tint = EncoreColors.TextPrimary,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Medium,
                    color = EncoreColors.TextPrimary
                )
            )
            Text(
                text = subtitle,
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
            )
        }
    }
}

@Composable
private fun ShortcutToggleRow(
    title: String,
    subtitle: String,
    isChecked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
            Text(
                text = title,
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Medium,
                    color = if (enabled) EncoreColors.TextPrimary
                    else EncoreColors.TextSecondary
                )
            )
            Text(
                text = subtitle,
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
            )
        }
        Switch(
            checked = isChecked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = EncoreColors.Green,
                uncheckedThumbColor = EncoreColors.TextSecondary,
                uncheckedTrackColor = EncoreColors.Card
            )
        )
    }
}

/**
 * The lyrics offset, adjustable without leaving the reader: positive means
 * the lyrics feel late, so the sweep is shifted earlier by that much.
 * Applies live — the open reader retimes on the next frame.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShortcutOffsetRow(
    offsetTenths: Int,
    offsetLabel: String,
    onOffsetChange: (Int) -> Unit,
    onLongPress: () -> Unit,
) {
    Column(modifier = Modifier
        .fillMaxWidth()
        .padding(vertical = 10.dp)
        .combinedClickable(
            onClick = {},
            onLongClick = onLongPress
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.lyrics_offset),
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Medium,
                    color = EncoreColors.TextPrimary
                ),
                modifier = Modifier.weight(1f)
            )
            Text(
                text = offsetLabel,
                style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.Green)
            )
        }
        Text(
            text = stringResource(R.string.lyrics_offset_desc),
            style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
        )
        val offsetSliderState = rememberSliderState(
            value = (offsetTenths + LYRICS_OFFSET_TENTHS_MAX).toFloat(),
            steps = LYRICS_OFFSET_TENTHS_MAX * 2 - 1,
            trackRange = 0f..(LYRICS_OFFSET_TENTHS_MAX * 2).toFloat()
        )
        // Keep the thumb honest when the offset is changed outside this
        // sheet — the settings screen writes the same preference.
        LaunchedEffect(offsetTenths) {
            offsetSliderState.value = (offsetTenths + LYRICS_OFFSET_TENTHS_MAX).toFloat()
        }
        Slider(
            state = offsetSliderState,
            onValueChange = { raw ->
                onOffsetChange((raw.toInt() - LYRICS_OFFSET_TENTHS_MAX).coerceIn(
                    LYRICS_OFFSET_TENTHS_MIN,
                    LYRICS_OFFSET_TENTHS_MAX,
                ))
            },
            colors = SliderDefaults.colors(
                thumbColor = EncoreColors.Green,
                activeTrackColor = EncoreColors.Green,
                inactiveTrackColor = EncoreColors.Card
            )
        )
    }
}

@Composable
private fun ShortcutValueRow(
    title: String,
    value: String,
    enabled: Boolean = true,
    iconRes: Int,
    onClick: () -> Unit
) {    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = EncoreTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                color = if (enabled) EncoreColors.TextPrimary else EncoreColors.TextSecondary
            ),
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = EncoreTheme.typography.bodySmallBold.copy(
                color = if (enabled) EncoreColors.Green else EncoreColors.TextSecondary
            )
        )
    }
}


/**
 * Where the reading column sits: one row of three picks — left, centre,
 * right — applying the moment one is tapped. The reader behind this sheet
 * reflows immediately, since it reads the same option.
 */
@Composable
private fun ShortcutAlignmentRow(
    selected: LyricsAlignment,
    onPick: (LyricsAlignment) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(
            text = stringResource(R.string.lyrics_alignment),
            style = EncoreTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                color = EncoreColors.TextPrimary
            )
        )
        Text(
            text = stringResource(R.string.lyrics_alignment_desc),
            style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AlignmentPick(
                label = stringResource(R.string.lyrics_alignment_left),
                active = selected == LyricsAlignment.LEFT,
                onClick = { onPick(LyricsAlignment.LEFT) },
                modifier = Modifier.weight(1f),
            )
            AlignmentPick(
                label = stringResource(R.string.lyrics_alignment_center),
                active = selected == LyricsAlignment.CENTER,
                onClick = { onPick(LyricsAlignment.CENTER) },
                modifier = Modifier.weight(1f),
            )
            AlignmentPick(
                label = stringResource(R.string.lyrics_alignment_right),
                active = selected == LyricsAlignment.RIGHT,
                onClick = { onPick(LyricsAlignment.RIGHT) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun AlignmentPick(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) EncoreColors.Green else EncoreColors.Background)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = EncoreTheme.typography.bodySmallBold.copy(
                color = if (active) Color.Black else EncoreColors.TextPrimary
            )
        )
    }
}
