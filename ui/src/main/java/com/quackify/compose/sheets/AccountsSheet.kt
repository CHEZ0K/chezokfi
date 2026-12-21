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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.compose.R
import com.quackify.compose.components.EncoreProfileAvatar
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreAppTheme
import com.quackify.compose.theme.EncoreTheme
import androidx.compose.ui.res.stringResource

/**
 * Account switcher sheet opened from the profile drawer: lists every account
 * saved on this device, marks the active one, offers adding another account
 * and deleting the saved ones. Deleting mirrors the Settings logout one for
 * one — the account is signed out everywhere and dropped from this device,
 * and deleting the last one lands on the login screen — so every delete
 * first asks for confirmation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsSheet(
    isOpen: Boolean,
    onDismiss: () -> Unit,
    accounts: List<EncoreAuth.Account>,
    activeAccountId: String,
    onSwitchAccount: (String) -> Unit,
    onAddAccount: () -> Unit,
    onRemoveAccount: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!isOpen) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var removeAsk by remember { mutableStateOf<EncoreAuth.Account?>(null) }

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
            Text(
                text = stringResource(R.string.accounts),
                style = EncoreTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                ),
                modifier = Modifier.padding(vertical = 8.dp)
            )

            accounts.forEach { account ->
                val isActive = account.id == activeAccountId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !isActive) {
                            onDismiss()
                            onSwitchAccount(account.id)
                        }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EncoreProfileAvatar(
                        userDisplayName = account.name,
                        avatarUrl = account.imageUrl.takeIf { it.isNotBlank() },
                        onClick = {
                            if (!isActive) {
                                onDismiss()
                                onSwitchAccount(account.id)
                            }
                        },
                        size = 44.dp,
                        colorHex = account.colorHex
                    )

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = account.name.ifBlank { stringResource(R.string.listener) },
                            style = EncoreTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold
                            )
                        )
                        if (account.email.isNotBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = account.email,
                                style = EncoreTheme.typography.bodySmall.copy(
                                    color = EncoreColors.TextSecondary
                                )
                            )
                        } else if (isActive) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.current_account),
                                style = EncoreTheme.typography.bodySmall.copy(
                                    color = EncoreColors.TextSecondary
                                )
                            )
                        }
                    }

                    if (isActive) {
                        Icon(
                            painter = painterResource(id = R.drawable.encore_icon_check_24),
                            contentDescription = stringResource(R.string.current_account),
                            tint = EncoreColors.Green,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    if (isActive) {
                        Spacer(modifier = Modifier.width(12.dp))
                    }
                    Icon(
                        painter = painterResource(id = R.drawable.encore_icon_trash_24),
                        contentDescription = "Delete ${account.name}",
                        tint = EncoreColors.TextSecondary,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable {
                                removeAsk = account
                            }
                            .padding(3.dp)
                    )
                }
            }

            HorizontalDivider(
                color = EncoreColors.PureBlack.copy(alpha = 0.5f),
                thickness = 1.dp,
                modifier = Modifier.padding(vertical = 8.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onDismiss()
                        onAddAccount()
                    }
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.encore_icon_plus_24),
                    contentDescription = null,
                    tint = EncoreColors.TextPrimary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = stringResource(R.string.add_account),
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 16.sp
                    )
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    removeAsk?.let { account ->
        DeleteConfirmDialog(
            title = stringResource(R.string.remove_account_title),
            message = "\"" +
                account.name.ifBlank { stringResource(R.string.listener) } +
                "\"" +
                stringResource(R.string.remove_account_message_suffix),
            confirmLabel = stringResource(R.string.remove),
            onConfirm = { onRemoveAccount(account.id) },
            onDismiss = { removeAsk = null }
        )
    }
}
