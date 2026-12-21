package com.quackify.app.lastfm

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.quackify.backend.core.store.PrefCrypto
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quackify.compose.R
import com.quackify.compose.sheets.FineTuneSliderSheet
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreTheme
import com.quackify.compose.theme.encoreCardSurface
import kotlinx.coroutines.launch

@Composable
fun LastFmSettingsSection(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var lastFmSettings by remember {
        mutableStateOf(LastFmSettings.load(context))
    }
    fun updateLastFmSettings(transform: (LastFmSettings) -> LastFmSettings) {
        val updated = transform(lastFmSettings)
        lastFmSettings = updated
        LastFmSettings.save(context, updated)
    }

    val lastFmAuthPrefs = remember {
        context.getSharedPreferences("lastfm_auth_state", Context.MODE_PRIVATE)
    }
    val lastFmAuthScope = rememberCoroutineScope()
    var lastFmConnected by remember {
        mutableStateOf(LastFmSecureStore.getSessionKey(context) != null)
    }
    var lastFmAccountName by remember {
        mutableStateOf(lastFmAuthPrefs.getString("username", "").orEmpty())
    }
    var lastFmPendingToken by remember {
        mutableStateOf(
            lastFmAuthPrefs.getString("pending_token", "")
                ?.let { PrefCrypto.decrypt(it) }.orEmpty()
        )
    }
    var lastFmAuthBusy by remember { mutableStateOf(false) }
    var lastFmAuthMessage by remember { mutableStateOf("") }
    var thresholdFineTuneOpen by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.lastfm_description),
            style = EncoreTheme.typography.bodySmall.copy(
                color = EncoreColors.TextSecondary
            ),
            modifier = Modifier.padding(bottom = 12.dp)
        )

        // The account card speaks the same language as the current-device
        // card in the Listening on sheet: an identity chip, the account
        // name, and a status line with a live dot.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF242424))
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .encoreCardSurface(RoundedCornerShape(10.dp), elevated = true),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.encore_icon_user_24),
                    contentDescription = null,
                    tint = if (lastFmConnected) EncoreColors.Green else EncoreColors.TextSecondary,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Last.fm",
                    style = EncoreTheme.typography.bodyMediumBold.copy(color = Color.White)
                )
                Spacer(modifier = Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (lastFmConnected) EncoreColors.Green else EncoreColors.TextSecondary.copy(alpha = 0.5f))
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (lastFmConnected) {
                            stringResource(
                                R.string.lastfm_connected,
                                lastFmAccountName.ifBlank { "Last.fm" }
                            )
                        } else {
                            stringResource(R.string.lastfm_not_connected)
                        },
                        style = EncoreTheme.typography.bodySmall.copy(
                            color = if (lastFmConnected) EncoreColors.Green else EncoreColors.TextSecondary
                        ),
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (!lastFmConnected) {
            Button(
                enabled = !lastFmAuthBusy &&
                    LastFmRuntime.isConfigured(
                        lastFmSettings.apiKey,
                        lastFmSettings.sharedSecret
                    ),
                onClick = {
                    lastFmAuthScope.launch {
                        lastFmAuthBusy = true
                        lastFmAuthMessage = ""
                        try {
                            if (lastFmPendingToken.isBlank()) {
                                val result = LastFmRuntime
                                    .client(lastFmSettings.apiKey, lastFmSettings.sharedSecret)
                                    .call("auth.getToken")
                                val token = result.optString("token")
                                check(token.isNotBlank()) {
                                    context.getString(R.string.lastfm_token_missing)
                                }

                                lastFmPendingToken = token
                                lastFmAuthPrefs.edit()
                                    .putString("pending_token", PrefCrypto.encrypt(token) ?: token)
                                    .apply()

                                val url = LastFmRuntime
                                    .authorizationUrl(token, lastFmSettings.apiKey)
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                                lastFmAuthMessage = context.getString(
                                    R.string.lastfm_browser_authorization_instructions
                                )
                            } else {
                                val session = LastFmRuntime
                                    .client(lastFmSettings.apiKey, lastFmSettings.sharedSecret)
                                    .call(
                                        "auth.getSession",
                                        mapOf("token" to lastFmPendingToken)
                                    )
                                val sessionNode = session.optJSONObject("session")
                                val key = sessionNode?.optString("key").orEmpty()
                                val name = sessionNode?.optString("name").orEmpty()

                                check(key.isNotBlank()) {
                                    context.getString(R.string.lastfm_auth_failed)
                                }

                                LastFmSecureStore.saveSessionKey(context, key)
                                lastFmAuthPrefs.edit()
                                    .putString("username", name)
                                    .remove("pending_token")
                                    .apply()

                                lastFmConnected = true
                                lastFmAccountName = name
                                lastFmPendingToken = ""
                                updateLastFmSettings {
                                    it.copy(scrobblingEnabled = true)
                                }
                                lastFmAuthMessage = context.getString(R.string.lastfm_auth_success)
                            }
                        } catch (e: Exception) {
                            lastFmAuthMessage = e.message
                                ?: context.getString(R.string.lastfm_auth_failed)
                        } finally {
                            lastFmAuthBusy = false
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = EncoreColors.Green,
                    contentColor = Color.Black,
                    disabledContainerColor = EncoreColors.Green.copy(alpha = 0.3f),
                    disabledContentColor = Color.Black.copy(alpha = 0.6f)
                ),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                Text(
                    when {
                        lastFmAuthBusy -> stringResource(R.string.lastfm_connecting)
                        lastFmPendingToken.isNotBlank() -> stringResource(R.string.lastfm_finish_connection)
                        else -> stringResource(R.string.lastfm_connect)
                    },
                    style = EncoreTheme.typography.bodyMediumBold
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .encoreCardSurface(RoundedCornerShape(24.dp))
                    .border(1.dp, EncoreColors.Error.copy(alpha = 0.35f), RoundedCornerShape(24.dp))
                    .clickable {
                        LastFmSecureStore.clearSessionKey(context)
                        lastFmAuthPrefs.edit().clear().apply()
                        lastFmConnected = false
                        lastFmAccountName = ""
                        lastFmPendingToken = ""
                        updateLastFmSettings {
                            it.copy(
                                scrobblingEnabled = false,
                                syncLikesEnabled = false
                            )
                        }
                        lastFmAuthMessage = context.getString(R.string.lastfm_disconnected_message)
                    }
                    .padding(horizontal = 20.dp, vertical = 13.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.lastfm_disconnect),
                    style = EncoreTheme.typography.bodyMediumBold.copy(
                        color = EncoreColors.Error
                    )
                )
            }
        }

        if (!LastFmRuntime.isConfigured(
                lastFmSettings.apiKey,
                lastFmSettings.sharedSecret
            )
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.lastfm_api_credentials_unavailable),
                style = EncoreTheme.typography.bodySmall.copy(
                    color = EncoreColors.TextSecondary
                ),
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        if (lastFmAuthMessage.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = lastFmAuthMessage,
                style = EncoreTheme.typography.bodySmall.copy(
                    color = EncoreColors.TextSecondary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .encoreCardSurface(RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            )
        }

        // API credentials
        LastFmSectionHeader(title = stringResource(R.string.lastfm_api_credentials_header))
        LastFmCredentialField(
            label = stringResource(R.string.lastfm_api_key),
            value = lastFmSettings.apiKey,
            onValueChange = { value ->
                updateLastFmSettings { it.copy(apiKey = value) }
            },
            modifier = Modifier.padding(bottom = 10.dp)
        )
        LastFmCredentialField(
            label = stringResource(R.string.lastfm_shared_secret),
            value = lastFmSettings.sharedSecret,
            secret = true,
            onValueChange = { value ->
                updateLastFmSettings { it.copy(sharedSecret = value) }
            }
        )

        // Toggles
        LastFmSectionHeader(title = stringResource(R.string.lastfm_scrobbling_sync_header))
        LastFmToggleItem(
            title = stringResource(R.string.lastfm_scrobbling),
            subtitle = stringResource(R.string.lastfm_scrobbling_description),
            isChecked = lastFmSettings.scrobblingEnabled,
            enabled = lastFmConnected,
            onCheckedChange = { enabled ->
                updateLastFmSettings { it.copy(scrobblingEnabled = enabled) }
            }
        )

        LastFmToggleItem(
            title = stringResource(R.string.lastfm_now_playing),
            subtitle = stringResource(R.string.lastfm_now_playing_description),
            isChecked = lastFmSettings.nowPlayingEnabled,
            enabled = lastFmSettings.scrobblingEnabled,
            onCheckedChange = { enabled ->
                updateLastFmSettings { it.copy(nowPlayingEnabled = enabled) }
            }
        )

        LastFmToggleItem(
            title = stringResource(R.string.lastfm_sync_likes),
            subtitle = stringResource(R.string.lastfm_sync_likes_description),
            isChecked = lastFmSettings.syncLikesEnabled,
            enabled = lastFmConnected,
            onCheckedChange = { enabled ->
                updateLastFmSettings { it.copy(syncLikesEnabled = enabled) }
            }
        )

        // Threshold Slider
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp)
                .combinedClickable(
                    onClick = {},
                    onLongClick = { thresholdFineTuneOpen = true }
                )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.lastfm_scrobble_threshold),
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium,
                        color = EncoreColors.TextPrimary
                    )
                )
                Text(
                    text = "${lastFmSettings.thresholdPercent}%",
                    style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary)
                )
            }
            Text(
                text = stringResource(R.string.lastfm_scrobble_threshold_description),
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
            )
            Slider(
                value = lastFmSettings.thresholdPercent.toFloat(),
                onValueChange = { percent ->
                    updateLastFmSettings {
                        it.copy(thresholdPercent = percent.toInt().coerceIn(1, 100))
                    }
                },
                valueRange = 1f..100f,
                colors = SliderDefaults.colors(
                    thumbColor = EncoreColors.Green,
                    activeTrackColor = EncoreColors.Green,
                    inactiveTrackColor = EncoreColors.Card
                )
            )
        }

        if (thresholdFineTuneOpen) {
            FineTuneSliderSheet(
                title = stringResource(R.string.lastfm_scrobble_threshold),
                subtitle = stringResource(R.string.fine_tune_subtitle),
                value = lastFmSettings.thresholdPercent,
                minValue = 1,
                maxValue = 100,
                step = 1,
                formatValue = { percent -> "$percent%" },
                onValueChange = { percent ->
                    updateLastFmSettings { it.copy(thresholdPercent = percent.coerceIn(1, 100)) }
                },
                onReset = {
                    updateLastFmSettings { it.copy(thresholdPercent = 50) }
                },
                onDismiss = { thresholdFineTuneOpen = false },
            )
        }
    }
}

@Composable
private fun LastFmSectionHeader(title: String) {
    Text(
        text = title,
        style = EncoreTheme.typography.titleMedium.copy(
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White
        ),
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp)
    )
}

/** One credential field: a quiet label above a dark card that takes the
 *  text, with a green stroke while focused so the active field is obvious
 *  without Material's outlined fill. */
@Composable
private fun LastFmCredentialField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    secret: Boolean = false
) {
    var focused by remember { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
            modifier = Modifier.padding(bottom = 6.dp)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF242424))
                .border(
                    width = 1.dp,
                    color = if (focused) EncoreColors.Green.copy(alpha = 0.6f) else Color.Transparent,
                    shape = RoundedCornerShape(10.dp)
                )
                .padding(horizontal = 14.dp, vertical = 13.dp)
        ) {
            if (value.isEmpty()) {
                Text(
                    text = label,
                    style = EncoreTheme.typography.bodyMedium.copy(
                        color = EncoreColors.TextSecondary.copy(alpha = 0.5f)
                    )
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                textStyle = EncoreTheme.typography.bodyMedium.copy(color = Color.White),
                singleLine = true,
                cursorBrush = SolidColor(EncoreColors.Green),
                visualTransformation = if (secret) PasswordVisualTransformation()
                else VisualTransformation.None,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
            )
        }
    }
}

@Composable
private fun LastFmToggleItem(
    title: String,
    subtitle: String,
    isChecked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!isChecked) }
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
            Text(
                text = title,
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Medium,
                    color = if (enabled) EncoreColors.TextPrimary else EncoreColors.TextSecondary
                )
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = EncoreTheme.typography.bodySmall.copy(
                        color = EncoreColors.TextSecondary
                    ),
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        Switch(
            checked = isChecked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = EncoreColors.Green,
                uncheckedThumbColor = EncoreColors.TextSecondary,
                uncheckedTrackColor = EncoreColors.Card
            )
        )
    }
}
