package com.quackify.compose.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quackify.compose.R
import com.quackify.compose.components.EncoreProfileAvatar
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreAppTheme
import com.quackify.compose.theme.EncoreTheme
import androidx.compose.ui.res.stringResource

/**
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileDrawerSheet(
    isOpen: Boolean,
    onDismiss: () -> Unit,
    onAccountsClick: () -> Unit,
    onProfileClick: () -> Unit,
    onWhatsNewClick: () -> Unit,
    onListeningHistoryClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onNotificationsClick: (() -> Unit)? = null,
    notificationsUnread: Boolean = false,
    whatsNewUnread: Boolean = false,
    onFriendActivityClick: (() -> Unit)? = null,
    accountsLocked: Boolean = false,
    /** A Debug sp_dc session has no diary to show: the row is greyed out. */
    listeningHistoryEnabled: Boolean = true,
    userDisplayName: String = "Duck User",
    userAvatarUrl: String = "",
    userColorHex: String = "",
    modifier: Modifier = Modifier
) {
    if (!isOpen) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    EncoreModalBottomSheet(
        onDismissRequest = onDismiss,
        properties = DarkSystemBarsSheet,
        sheetState = sheetState,
        containerColor = EncoreColors.Card,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(EncoreColors.TextSecondary.copy(alpha = 0.5f))
            )
        },
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .animatedNavigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (accountsLocked) 0.45f else 1f)
                    .clickable(enabled = !accountsLocked) {
                        onDismiss()
                        onAccountsClick()
                    }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                EncoreProfileAvatar(
                    userDisplayName = userDisplayName,
                    avatarUrl = userAvatarUrl.ifBlank { null },
                    onClick = {
                        if (!accountsLocked) {
                            onDismiss()
                            onAccountsClick()
                        }
                    },
                    size = 54.dp,
                    colorHex = userColorHex
                )

                Spacer(modifier = Modifier.width(16.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = userDisplayName.ifEmpty { "Duck User" },
                        style = EncoreTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp
                        )
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.switch_account),
                        style = EncoreTheme.typography.bodySmall.copy(
                            color = EncoreColors.TextSecondary
                        )
                    )
                }

                Icon(
                    painter = painterResource(id = R.drawable.encore_icon_chevron_right_24),
                    contentDescription = null,
                    tint = EncoreColors.TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.1f),
                thickness = 1.dp,
                modifier = Modifier.padding(vertical = 8.dp)
            )

            if (onNotificationsClick != null) {
                ProfileDrawerItem(
                    title = stringResource(R.string.notification),
                    iconRes = R.drawable.encore_icon_notifications_active_24,
                    onClick = {
                        onDismiss()
                        onNotificationsClick()
                    },
                    showUnreadDot = notificationsUnread
                )
            }

            ProfileDrawerItem(
                title = stringResource(R.string.my_profile),
                iconRes = R.drawable.encore_icon_user_24,
                onClick = {
                    onDismiss()
                    onProfileClick()
                }
            )

            if (onFriendActivityClick != null) {
                ProfileDrawerItem(
                    title = stringResource(R.string.friend_activity),
                    iconRes = R.drawable.encore_icon_people_24,
                    onClick = {
                        onDismiss()
                        onFriendActivityClick()
                    }
                )
            }

            ProfileDrawerItem(
                title = stringResource(R.string.whats_new_lowercase),
                iconRes = R.drawable.encore_icon_notification_new_24,
                onClick = {
                    onDismiss()
                    onWhatsNewClick()
                },
                showUnreadDot = whatsNewUnread
            )

            ProfileDrawerItem(
                title = stringResource(R.string.listening_history_lowercase),
                iconRes = R.drawable.encore_icon_recently_played_24,
                enabled = listeningHistoryEnabled,
                onClick = {
                    onDismiss()
                    onListeningHistoryClick()
                }
            )

            ProfileDrawerItem(
                title = stringResource(R.string.settings_and_privacy),
                iconRes = R.drawable.encore_icon_tune_24,
                onClick = {
                    onDismiss()
                    onSettingsClick()
                }
            )

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ProfileDrawerItem(
    title: String,
    iconRes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showUnreadDot: Boolean = false,
    destructive: Boolean = false,
    enabled: Boolean = true
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = title,
            tint = if (destructive) EncoreColors.Error else EncoreColors.TextPrimary,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = title,
            style = EncoreTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 16.sp,
                color = if (destructive) EncoreColors.Error else EncoreColors.TextPrimary
            ),
            modifier = Modifier.weight(1f)
        )
        if (showUnreadDot) {
            Box(
                modifier = Modifier
                    .padding(end = 4.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF3D91F4))
            )
        }
    }
}
