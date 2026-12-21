package com.quackify.compose.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.ui.res.painterResource
import com.quackify.backend.connect.presence.LinkedAccount
import com.quackify.backend.connect.presence.PresenceApi
import com.quackify.backend.connect.presence.PresenceLinkStore
import com.quackify.backend.connect.presence.PresencePhase
import com.quackify.backend.connect.presence.RichPresenceLink
import com.quackify.compose.R
import com.quackify.compose.shell.ComposePlaybackState
import com.quackify.compose.shell.PlaybackProgress
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreTheme
import com.quackify.compose.theme.encoreCardSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The "Listening activity" pane of settings: link a chat account — by
 * signing in, or by pasting a session credential when sign-in refuses to
 * cooperate — see who is linked, and drop the link.
 *
 * The link is per-install rather than per-streaming-account on purpose — see
 * [PresenceLinkStore] for the reasoning — so this pane never mentions which
 * streaming account is active, and the card keeps its target across account
 * switches.
 *
 * The pane also carries a live preview of the profile card: the same shape
 * the linked account's friends see while music plays, drawn from the same
 * fields the publisher sends, so what you see here is what shows up there.
 */
@Composable
internal fun PresenceSettingsPane(
    onLinkAccount: () -> Unit,
    playbackState: ComposePlaybackState? = null,
    progressState: PlaybackProgress? = null,
    toastState: com.quackify.compose.components.QuackifyToastState? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Reactive on purpose: linking and unlinking move this state the moment
    // they land, so the pane swaps its two halves in place — no exit and
    // re-entry needed to see the account that was just linked or dropped.
    val linked by PresenceLinkStore.linkFlow(context).collectAsState()
    var account by remember { mutableStateOf<LinkedAccount?>(null) }
    // Which token the account row above was looked up for, so a re-link in
    // the same pane reuses the lookup the link itself already paid for.
    var accountForToken by remember { mutableStateOf<String?>(null) }
    val checking = linked != null && account == null
    // Whether the gateway session behind the link is up: the honest answer
    // to "did linking do anything" while a track plays.
    val phase by RichPresenceLink.phase.collectAsState()

    // Manual paste lane: the field, its lookup state, and what the lookup
    // found. Shown only while nothing is linked; once an account is in, the
    // lane is noise, and the linked view above is the feedback itself.
    var manualToken by remember { mutableStateOf("") }
    var manualBusy by remember { mutableStateOf(false) }
    var manualError by remember { mutableStateOf(false) }

    // A manual redial runs while the phase dips: busy covers the whole
    // round trip, and the outcome lands as a toast so the row answers the
    // tap even when the phase was already down and cannot visibly move.
    var reconnectBusy by remember { mutableStateOf(false) }
    var reconnectAttempt by remember { mutableStateOf(0) }
    val reconnectingText = stringResource(R.string.presence_reconnect_started)
    val reconnectedText = stringResource(R.string.presence_reconnected)
    val reconnectFailedText = stringResource(R.string.presence_reconnect_failed)
    LaunchedEffect(reconnectAttempt) {
        if (reconnectAttempt == 0) return@LaunchedEffect
        toastState?.show(reconnectingText)
        RichPresenceLink.reconnect()
        reconnectBusy = true
        val settled = kotlinx.coroutines.withTimeoutOrNull(20_000L) {
            RichPresenceLink.phase.first { it == PresencePhase.Live }
        }
        reconnectBusy = false
        if (settled != null) {
            toastState?.show(reconnectedText)
        } else {
            toastState?.show(reconnectFailedText)
        }
    }

    // Confirm the stored session is still alive: a revoked login should show
    // here as unlinked, not as a card that silently never updates.
    LaunchedEffect(linked?.token) {
        val token = linked?.token ?: return@LaunchedEffect
        if (accountForToken == token) return@LaunchedEffect
        account = null
        val who = withContext(Dispatchers.IO) { PresenceApi.account(token) }
        if (who == null) {
            RichPresenceLink.unlink(context)
        } else {
            account = who
            accountForToken = token
        }
    }

    /** Looks a pasted credential up and links it when it checks out. */
    fun linkWithToken(token: String) {
        if (token.isBlank() || manualBusy) return
        manualBusy = true
        manualError = false
        scope.launch {
            val who = withContext(Dispatchers.IO) { PresenceApi.account(token) }
            manualBusy = false
            if (who == null) {
                manualError = true
            } else {
                RichPresenceLink.retarget(context, token)
                PresenceLinkStore.save(context, token, who.displayName, who.avatarUrl)
                account = who
                accountForToken = token
                manualToken = ""
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        PaneHeader(text = stringResource(R.string.listening_activity))

        if (linked == null) {
            SettingsInfoText(text = stringResource(R.string.presence_explainer))
            Spacer(modifier = Modifier.height(8.dp))
            SettingsActionCard(
                title = stringResource(R.string.presence_link_account),
                subtitle = stringResource(R.string.presence_link_subtitle),
                onClick = onLinkAccount
            )

            // The paste lane only exists while nothing is linked: sign-in on
            // this device can refuse to finish (passkey flows in an embedded
            // view are the usual suspect), and a credential lifted from a
            // signed-in browser is a full recovery path that needs no page.
            Spacer(modifier = Modifier.height(12.dp))
            SettingsInfoText(text = stringResource(R.string.presence_manual_hint))
            Spacer(modifier = Modifier.height(6.dp))
            TokenPasteField(
                value = manualToken,
                onValueChange = { manualToken = it },
                placeholder = stringResource(R.string.presence_manual_placeholder),
                error = manualError,
            )
            if (manualError) {
                Spacer(modifier = Modifier.height(4.dp))
                SettingsInfoText(text = stringResource(R.string.presence_manual_invalid))
            }
            Spacer(modifier = Modifier.height(6.dp))
            SettingsActionCard(
                title = if (manualBusy) {
                    stringResource(R.string.presence_manual_checking)
                } else {
                    stringResource(R.string.presence_manual_link)
                },
                subtitle = stringResource(R.string.presence_manual_subtitle),
                onClick = { linkWithToken(manualToken.trim()) },
                enabled = manualToken.isNotBlank() && !manualBusy,
            )
        } else if (checking) {
            SettingsActionCard(
                title = stringResource(R.string.presence_checking),
                subtitle = "",
                onClick = {},
                enabled = false
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .encoreCardSurface(RoundedCornerShape(12.dp))
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = account?.avatarUrl?.takeIf { it.isNotBlank() },
                    contentDescription = null,
                    error = painterResource(R.drawable.ic_discord_default_avatar),
                    fallback = painterResource(R.drawable.ic_discord_default_avatar),
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    BasicText(
                        text = account?.displayName
                            ?: stringResource(R.string.presence_linked_account),
                        style = EncoreTheme.typography.bodyMedium.copy(
                            color = EncoreColors.TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    if (!account?.username.isNullOrBlank()) {
                        BasicText(
                            text = "@${account!!.username}",
                            style = EncoreTheme.typography.marginal.copy(
                                color = EncoreColors.TextSecondary
                            )
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // The live state of the gateway session, not a guess: the dot
            // turns green the moment the service accepts the link, so a
            // session that keeps rejecting its credential says so here.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (phase == PresencePhase.Live) {
                                EncoreColors.GreenLight
                            } else {
                                EncoreColors.TextSecondary.copy(alpha = 0.5f)
                            }
                        )
                )
                Spacer(modifier = Modifier.width(6.dp))
                BasicText(
                    text = stringResource(
                        if (phase == PresencePhase.Live) {
                            R.string.presence_status_live
                        } else {
                            R.string.presence_status_connecting
                        }
                    ),
                    style = EncoreTheme.typography.marginal.copy(
                        color = EncoreColors.TextSecondary,
                        fontSize = 11.sp
                    )
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // A manual cure for a wedged session: the socket is dropped and
            // redialed on tap, keeping the resume bookkeeping so the card
            // survives the hop. Only a linked account can have a gateway to
            // reconnect, so the row exists only inside this branch. Enabled
            // even while the phase reads Live — a session that reports
            // healthy but no longer carries frames is the wedged case this
            // row is for — and disabled only while a redial it started is
            // still in flight.
            SettingsActionCard(
                title = stringResource(
                    if (reconnectBusy) R.string.presence_reconnect_started
                    else R.string.presence_reconnect
                ),
                subtitle = stringResource(R.string.presence_reconnect_subtitle),
                onClick = { reconnectAttempt++ },
                enabled = !reconnectBusy
            )

            Spacer(modifier = Modifier.height(8.dp))

            // What the linked account's friends see while a track plays: the
            // same listening card the link publishes, drawn from the same
            // fields, in this app's own skin — and fed by the playback this
            // device is running right now, so play, pause, skip or stop and
            // the preview follows along instead of quoting a sample.
            val live = playbackState?.takeIf { it.title.isNotBlank() || it.artist.isNotBlank() }
            PresenceCardPreview(
                name = account?.displayName?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.presence_preview_name),
                avatarUrl = account?.avatarUrl,
                online = phase == PresencePhase.Live,
                details = live?.title ?: stringResource(R.string.presence_preview_idle),
                state = live?.artist.orEmpty(),
                artworkUrl = live?.coverUrl?.takeIf { it.isNotBlank() },
                positionMs = if (live != null) (progressState?.positionMs ?: 0L) else 0L,
                durationMs = if (live != null) (progressState?.durationMs ?: 0L) else 0L,
                playing = live != null && live.isPlaying && !live.isBuffering,
                primaryLabel = live?.let { stringResource(R.string.presence_preview_button) },
                secondaryLabel = stringResource(R.string.presence_preview_button_get),
            )

            Spacer(modifier = Modifier.height(8.dp))

            SettingsActionCard(
                title = stringResource(R.string.presence_unlink),
                subtitle = stringResource(R.string.presence_unlink_subtitle),
                onClick = { RichPresenceLink.unlink(context) },
                destructive = true
            )
        }
    }
}

/**
 * The listening card as the linked service draws it on a profile, in that
 * service's own geometry rather than this app's row idiom: the member's
 * avatar with their presence dot beside their name, the artwork beside
 * both text lines with the song in white and the artist under it, a flat
 * progress rule with the clock on either end, and each action button a
 * full-width row of its own. Blank lines fold away, so an idle preview
 * shows one honest sentence instead of empty placeholders.
 */
@Composable
private fun PresenceCardPreview(
    name: String,
    avatarUrl: String?,
    online: Boolean,
    details: String,
    state: String,
    artworkUrl: String?,
    positionMs: Long,
    durationMs: Long,
    playing: Boolean,
    primaryLabel: String?,
    secondaryLabel: String,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .encoreCardSurface(RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        BasicText(
            text = stringResource(R.string.presence_preview_caption),
            style = EncoreTheme.typography.marginal.copy(
                color = EncoreColors.TextSecondary,
                fontSize = 11.sp
            )
        )
        Spacer(modifier = Modifier.height(8.dp))

        // The card body: a dark inner slab so it reads as "the card inside
        // the app", not as another settings row.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF11101A))
                .padding(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(36.dp)) {
                    AsyncImage(
                        model = avatarUrl?.takeIf { it.isNotBlank() },
                        contentDescription = null,
                        error = painterResource(R.drawable.ic_discord_default_avatar),
                        fallback = painterResource(R.drawable.ic_discord_default_avatar),
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                    )
                    // The presence dot, ringed in the slab's own colour so it
                    // reads as punched out of the avatar rather than on it.
                    Box(
                        modifier = Modifier
                            .size(13.dp)
                            .align(Alignment.BottomEnd)
                            .border(
                                width = 2.5.dp,
                                color = Color(0xFF11101A),
                                shape = CircleShape
                            )
                            .padding(2.dp)
                            .clip(CircleShape)
                            .background(
                                if (online) EncoreColors.GreenLight
                                else EncoreColors.TextSecondary.copy(alpha = 0.5f)
                            )
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                BasicText(
                    text = name,
                    style = EncoreTheme.typography.bodyMedium.copy(
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // The artwork beside both text lines, the way the service lays
            // it out, with the hairline the dark theme gives it.
            val artShape = RoundedCornerShape(6.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (artworkUrl != null) {
                    AsyncImage(
                        model = artworkUrl,
                        contentDescription = null,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(artShape)
                            .border(
                                width = 1.dp,
                                color = Color.White.copy(alpha = 0.12f),
                                shape = artShape,
                            ),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(artShape)
                            .background(EncoreColors.GreenLight.copy(alpha = 0.30f))
                            .border(
                                width = 1.dp,
                                color = Color.White.copy(alpha = 0.12f),
                                shape = artShape,
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        BasicText(
                            text = "\u266B",
                            style = EncoreTheme.typography.titleMedium.copy(
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    BasicText(
                        text = details,
                        style = EncoreTheme.typography.bodyMedium.copy(
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        ),
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    if (state.isNotBlank()) {
                        Spacer(modifier = Modifier.height(3.dp))
                        BasicText(
                            text = state,
                            style = EncoreTheme.typography.bodyMedium.copy(
                                color = EncoreColors.TextSecondary,
                                fontSize = 13.sp
                            ),
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // A flat rule with the clock either side — the service's own
            // progress idiom, not this app's seek bar. Only while something
            // plays; an idle preview has no rule to draw.
            if (playing && durationMs > 0L) {
                Spacer(modifier = Modifier.height(10.dp))
                val fraction = (positionMs.toFloat() / durationMs.toFloat())
                    .coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(EncoreColors.TextSecondary.copy(alpha = 0.35f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .height(4.dp)
                            .background(EncoreColors.GreenLight)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    BasicText(
                        text = presenceTime(positionMs),
                        style = EncoreTheme.typography.marginal.copy(
                            color = EncoreColors.TextSecondary,
                            fontSize = 10.sp
                        )
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    BasicText(
                        text = presenceTime(durationMs),
                        style = EncoreTheme.typography.marginal.copy(
                            color = EncoreColors.TextSecondary,
                            fontSize = 10.sp
                        )
                    )
                }
            }

            // Every button its own full-width row, the way the service lays
            // its actions out — a grey slab, centred label, one per line.
            primaryLabel?.let { label ->
                Spacer(modifier = Modifier.height(12.dp))
                PreviewActionSlab(label = label)
            }
            Spacer(modifier = Modifier.height(8.dp))
            PreviewActionSlab(label = secondaryLabel)
        }
    }
}

/** One full-width action row on the preview card: grey slab, centred label. */
@Composable
private fun PreviewActionSlab(label: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(EncoreColors.TextSecondary.copy(alpha = 0.30f))
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            text = label,
            style = EncoreTheme.typography.bodyMedium.copy(
                color = Color.White,
                fontSize = 13.sp
            ),
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }
}

/** Single-line credential field with a paste-friendly size and error tint. */
@Composable
private fun TokenPasteField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    error: Boolean,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(
            color = EncoreColors.TextPrimary,
            fontSize = 13.sp,
        ),
        cursorBrush = Brush.verticalGradient(
            listOf(EncoreColors.GreenLight, EncoreColors.GreenLight)
        ),
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .encoreCardSurface(RoundedCornerShape(10.dp))
                    .border(
                        width = 1.dp,
                        color = when {
                            error -> EncoreColors.Error
                            value.isNotBlank() -> EncoreColors.GreenLight.copy(alpha = 0.6f)
                            else -> EncoreColors.TextSecondary.copy(alpha = 0.2f)
                        },
                        shape = RoundedCornerShape(10.dp),
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                if (value.isBlank()) {
                    BasicText(
                        text = placeholder,
                        style = EncoreTheme.typography.bodyMedium.copy(
                            color = EncoreColors.TextSecondary.copy(alpha = 0.6f),
                            fontSize = 13.sp
                        )
                    )
                }
                inner()
            }
        }
    )
}

/** Position over duration, the same clock the card's countdown runs on. */
private fun presenceClock(progress: PlaybackProgress?): String {
    val position = progress?.positionMs ?: 0L
    val duration = progress?.durationMs ?: 0L
    if (duration <= 0L) return presenceTime(position)
    return "${presenceTime(position)} / ${presenceTime(duration)}"
}

private fun presenceTime(ms: Long): String {
    val totalSeconds = (ms / 1000L).toInt().coerceAtLeast(0)
    val seconds = totalSeconds % 60
    val minutes = totalSeconds / 60 % 60
    val hours = totalSeconds / 3600
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

@Composable
private fun PaneHeader(text: String) {
    BasicText(
        text = text,
        style = EncoreTheme.typography.titleMedium.copy(
            fontWeight = FontWeight.Bold,
            color = Color.White
        ),
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp)
    )
}

/** A tappable card in this pane: title, subtitle, chevron-free. */
@Composable
private fun SettingsActionCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .encoreCardSurface(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(16.dp)
    ) {
        BasicText(
            text = title,
            style = EncoreTheme.typography.bodyMedium.copy(
                color = if (destructive) EncoreColors.Error else EncoreColors.TextPrimary,
                fontWeight = FontWeight.SemiBold
            )
        )
        if (subtitle.isNotBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            BasicText(
                text = subtitle,
                style = EncoreTheme.typography.marginal.copy(
                    color = EncoreColors.TextSecondary,
                    fontSize = 12.sp
                )
            )
        }
    }
}

@Composable
private fun SettingsInfoText(text: String) {
    BasicText(
        text = text,
        style = EncoreTheme.typography.bodyMedium.copy(
            color = EncoreColors.TextSecondary,
            fontSize = 13.sp
        ),
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
    )
}
