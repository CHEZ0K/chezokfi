package com.quackify.compose.sheets

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import com.quackify.compose.components.animatedNavigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quackify.compose.R
import com.quackify.compose.settings.PlayerButtonAction
import com.quackify.compose.settings.PlayerButtonsConfig
import com.quackify.compose.theme.EncoreAnimation
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreTheme
import com.quackify.compose.theme.encoreCardSurface

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerButtonsConfigSheet(
    initialConfig: PlayerButtonsConfig,
    onSave: (PlayerButtonsConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val slots = remember { mutableStateListOf<PlayerButtonAction>().apply { addAll(initialConfig.slots) } }
    var activePickerSlot by remember { mutableStateOf<Int?>(null) }

    EncoreModalBottomSheet(
        onDismissRequest = onDismiss,
        properties = DarkSystemBarsSheet,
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
        // Back closes the picker page first; with the picker closed the
        // sheet falls back to its own dismiss-on-back.
        BackHandler(enabled = activePickerSlot != null) { activePickerSlot = null }

        // The action picker rises from the bottom edge like a second sheet
        // stacked on this one — the same rise-and-retract rhythm the
        // Bluetooth status page uses inside the Listening on sheet — so a
        // slot tap opens a sheet, not a floating dialog.
        AnimatedContent(
            targetState = activePickerSlot,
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
            label = "slotActionPicker"
        ) { pickerSlot ->
            if (pickerSlot == null) {
                ConfigurePlayerButtonsPage(
                    slots = slots,
                    onSlotTap = { activePickerSlot = it },
                    onReset = {
                        slots.clear()
                        slots.addAll(PlayerButtonsConfig.DEFAULT_SLOTS)
                    },
                    onSave = {
                        val newConfig = initialConfig.copy(slots = slots.toList())
                        onSave(newConfig)
                        onDismiss()
                    },
                )
            } else {
                SlotActionPickerPage(
                    slotIndex = pickerSlot,
                    selected = slots.getOrNull(pickerSlot),
                    onPick = { action ->
                        slots[pickerSlot] = action
                        activePickerSlot = null
                    },
                    onCancel = { activePickerSlot = null },
                )
            }
        }
    }
}

@Composable
private fun ConfigurePlayerButtonsPage(
    slots: List<PlayerButtonAction>,
    onSlotTap: (Int) -> Unit,
    onReset: () -> Unit,
    onSave: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .animatedNavigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.configure_player_buttons),
            style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp),
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.configure_player_buttons_subtitle),
            style = EncoreTheme.typography.bodySmall,
            color = EncoreColors.TextSecondary,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(18.dp))

        // Visual Media Card Preview
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF1E1E1E))
                .border(1.dp, EncoreColors.Divider, RoundedCornerShape(14.dp))
                .padding(16.dp)
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .encoreCardSurface(RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.encore_icon_album_24),
                            contentDescription = null,
                            tint = EncoreColors.Green,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Dracula - JENNIE Remix",
                            style = EncoreTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            maxLines = 1,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Tame Impala",
                            style = EncoreTheme.typography.bodySmall,
                            color = EncoreColors.TextSecondary,
                            maxLines = 1,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Progress Bar Demo
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.2f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.25f)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(EncoreColors.Green)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "0:52",
                        style = EncoreTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = EncoreColors.TextSecondary,
                    )
                    Text(
                        text = "3:29",
                        style = EncoreTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = EncoreColors.TextSecondary,
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Interactive 6-Slot Button Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (i in 0 until 6) {
                        val action = slots.getOrElse(i) { PlayerButtonAction.NONE }
                        val isNone = action == PlayerButtonAction.NONE
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isNone) Color(0xFF141414) else EncoreColors.Card)
                                .border(
                                    width = 1.dp,
                                    color = if (isNone) EncoreColors.Divider else EncoreColors.Green.copy(alpha = 0.6f),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { onSlotTap(i) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(action.iconRes),
                                contentDescription = stringResource(action.labelRes),
                                tint = if (isNone) EncoreColors.TextSecondary.copy(alpha = 0.4f) else Color.White,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = stringResource(R.string.tap_button_to_customize),
            style = EncoreTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = EncoreColors.TextSecondary,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(20.dp))

        // Action Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = onReset
            ) {
                Text(
                    text = stringResource(R.string.reset_default),
                    color = EncoreColors.TextSecondary,
                    style = EncoreTheme.typography.bodyMediumBold,
                )
            }

            Button(
                onClick = onSave,
                colors = ButtonDefaults.buttonColors(
                    containerColor = EncoreColors.Green,
                    contentColor = Color.Black,
                ),
                shape = RoundedCornerShape(24.dp),
            ) {
                Text(
                    text = stringResource(R.string.save_and_apply),
                    style = EncoreTheme.typography.bodyMediumBold,
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun SlotActionPickerPage(
    slotIndex: Int,
    selected: PlayerButtonAction?,
    onPick: (PlayerButtonAction) -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.72f)
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .animatedNavigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.select_action_for_slot, slotIndex + 1),
            style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp),
            color = Color.White,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(14.dp))

        PlayerButtonAction.entries.forEach { action ->
            val isSelected = action == selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        when {
                            isSelected -> EncoreColors.Green.copy(alpha = 0.12f)
                            action == PlayerButtonAction.NONE -> Color(0xFF141414)
                            else -> Color(0xFF242424)
                        }
                    )
                    .border(
                        width = 1.dp,
                        color = if (isSelected) EncoreColors.Green.copy(alpha = 0.6f) else Color.Transparent,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable { onPick(action) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (isSelected) EncoreColors.Green.copy(alpha = 0.16f) else EncoreColors.Card
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(action.iconRes),
                            contentDescription = null,
                            tint = if (isSelected) EncoreColors.Green else Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Text(
                        text = stringResource(action.labelRes),
                        style = EncoreTheme.typography.bodyMedium.copy(
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        ),
                        color = if (isSelected) EncoreColors.Green else Color.White,
                    )
                }
                if (isSelected) {
                    Icon(
                        painter = painterResource(R.drawable.encore_icon_check_24),
                        contentDescription = null,
                        tint = EncoreColors.Green,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        TextButton(onClick = onCancel) {
            Text(
                text = stringResource(R.string.cancel),
                color = EncoreColors.TextSecondary,
                style = EncoreTheme.typography.bodyMediumBold,
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}
