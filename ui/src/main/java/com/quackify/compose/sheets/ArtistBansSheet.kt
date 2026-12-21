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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quackify.backend.api.ArtistBanStore
import com.quackify.backend.api.Collection2
import com.quackify.backend.library.Krespot
import com.quackify.compose.R
import com.quackify.compose.bans.ArtistBans
import com.quackify.compose.components.EncoreProfileAvatar
import com.quackify.compose.components.InlineLoadingDots
import com.quackify.compose.components.QuackifyToastState
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreTheme
import kotlinx.coroutines.launch
import com.quackify.backend.core.util.runSuspendCatching

/** One banned artist as the sheet knows it: the uri always, the name and
 *  avatar once the artist page has answered for it. */
private data class BannedArtistRow(
    val uri: String,
    val name: String? = null,
    val imageUrl: String? = null,
)

/** The name to draw before the artist page answers: the uri's own id, so
 *  the row is honest about who it stands for instead of blank. */
private fun BannedArtistRow.displayName(): String =
    name?.takeIf { it.isNotBlank() } ?: uri.substringAfterLast(':')

/**
 * The account's banned-artists list, opened from Settings > General. The
 * collection itself holds nothing but uris, so the sheet refreshes it from
 * the account and then resolves each artist's name and avatar one by one —
 * rows grow their names as the answers land rather than waiting for the
 * whole set. Unbanning here is the same call the artist page's banner
 * makes: the collection drops the artist, the local state follows, and the
 * Spotify-style toast confirms it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistBansSheet(
    onDismiss: () -> Unit,
    toastState: QuackifyToastState?,
    onOpenArtist: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // null while the collection is being read; empty list once it has.
    var rows by remember { mutableStateOf<List<BannedArtistRow>?>(null) }
    var removing by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(Unit) {
        // The list is the account's own, so it is read fresh — the store's
        // cache can hold a stale moment after a ban elsewhere.
        val ok = runSuspendCatching { ArtistBanStore.forceRefresh(context) }.getOrDefault(false)
        val banned = (if (ok) ArtistBanStore.snapshot() else ArtistBans.uris).toList()
        rows = banned.map { BannedArtistRow(it) }
        banned.forEach { uri ->
            val detail = runSuspendCatching { Krespot.artists.artist(context, uri) }.getOrNull()
            if (detail != null) {
                rows = rows.orEmpty().map {
                    if (it.uri == uri) it.copy(name = detail.name, imageUrl = detail.imageUrl) else it
                }
            }
        }
    }

    fun unban(uri: String) {
        if (uri in removing) return
        scope.launch {
            removing += uri
            val ok = runSuspendCatching {
                Collection2.setArtistBanned(context, uri, false)
            }.getOrDefault(false)
            if (ok) {
                ArtistBanStore.invalidate()
                ArtistBans.setBanned(uri, false)
                rows = rows?.filterNot { it.uri == uri }
                toastState?.show(context.getString(R.string.artist_unblocked))
            }
            removing -= uri
        }
    }

    EncoreModalBottomSheet(
        onDismissRequest = onDismiss,
        properties = DarkSystemBarsSheet,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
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
                text = stringResource(R.string.artist_banned_in_this_account),
                style = EncoreTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                ),
                modifier = Modifier.padding(vertical = 8.dp)
            )

            val currentRows = rows
            when {
                currentRows == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        InlineLoadingDots(color = EncoreColors.TextSecondary)
                    }
                }

                currentRows.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.banned_artists_empty),
                        style = EncoreTheme.typography.bodyMedium.copy(
                            color = EncoreColors.TextSecondary
                        ),
                        modifier = Modifier.padding(vertical = 20.dp)
                    )
                }

                else -> {
                    currentRows.forEach { row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onOpenArtist(row.displayName(), row.uri) }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            EncoreProfileAvatar(
                                userDisplayName = row.displayName(),
                                onClick = { onOpenArtist(row.displayName(), row.uri) },
                                avatarUrl = row.imageUrl?.takeIf { it.isNotBlank() },
                                size = 44.dp
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = row.displayName(),
                                    style = EncoreTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                            }
                            Icon(
                                painter = painterResource(id = R.drawable.encore_icon_trash_24),
                                contentDescription = stringResource(R.string.remove),
                                tint = if (row.uri in removing) {
                                    EncoreColors.TextSecondary.copy(alpha = 0.4f)
                                } else {
                                    EncoreColors.TextSecondary
                                },
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(enabled = row.uri !in removing) { unban(row.uri) }
                                    .padding(3.dp)
                            )
                        }
                        HorizontalDivider(
                            color = EncoreColors.PureBlack.copy(alpha = 0.5f),
                            thickness = 1.dp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
