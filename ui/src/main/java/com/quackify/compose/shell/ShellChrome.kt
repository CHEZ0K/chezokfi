package com.quackify.compose.shell

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quackify.backend.model.DeviceKind
import com.quackify.compose.R
import com.quackify.compose.player.EncoreMiniPlayer
import com.quackify.compose.theme.EncoreAnimation
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreTheme
import com.quackify.compose.theme.encoreCardSurface
import com.quackify.compose.util.rememberIsOffline
import androidx.compose.ui.res.stringResource

private const val NAV_BAR_TOP_ALPHA = 0.70f

private val NAV_BAR_FADE = Brush.verticalGradient(
    0.0f to EncoreColors.PureBlack.copy(alpha = NAV_BAR_TOP_ALPHA),
    0.55f to EncoreColors.PureBlack.copy(alpha = 0.88f),
    1.0f to EncoreColors.PureBlack
)

@Composable
internal fun ShellBottomBar(
    title: String,
    artist: String,
    isPlaying: Boolean,
    isBuffering: Boolean = false,
    progress: Float,
    isLiked: Boolean,
    coverUrl: String,
    coverColor: Color,
    isExplicit: Boolean = false,
    /** The playing track came in through a smart-shuffle recommendation. */
    isSmartShuffle: Boolean = false,
    connectedDevice: String?,
    connectedDeviceKind: DeviceKind? = null,
    /** The resolved icon of the device the stream lands on, when known. */
    connectedDeviceIconRes: Int? = null,
    isBluetoothDevice: Boolean = false,
    isRemoteDevice: Boolean = false,
    canSkipNext: Boolean = true,
    navItems: List<NavItem>,
    currentNavIndex: Int,
    onNavSelect: (Int) -> Unit,
    onSearchDoubleTap: (() -> Unit)? = null,
    onPlayPause: () -> Unit,
    onLike: () -> Unit,
    onLikeLongClick: (() -> Unit)? = null,
    onDeviceClick: () -> Unit,
    onBarClick: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekFraction: ((Float) -> Unit)? = null,
    hasTrack: Boolean = true,
    showMiniPlayer: Boolean = true,
    /** Whether the navigation items respond; home arranging turns them inert. */
    navEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val isOffline = rememberIsOffline().value
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = false) {}
    ) {
        AnimatedVisibility(
            visible = isOffline,
            enter = fadeIn(animationSpec = tween(EncoreAnimation.ButtonDuration)) +
                    expandVertically(animationSpec = tween(EncoreAnimation.ButtonDuration)),
            exit = fadeOut(animationSpec = tween(EncoreAnimation.ButtonDuration)) +
                    shrinkVertically(animationSpec = tween(EncoreAnimation.ButtonDuration))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .encoreCardSurface(RoundedCornerShape(8.dp), elevated = true)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.encore_icon_cloud_off_24),
                    contentDescription = null,
                    tint = EncoreColors.TextPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.you_re_offline_check_your_internet_connection),
                    style = EncoreTheme.typography.bodySmall.copy(
                        color = EncoreColors.TextPrimary,
                        fontWeight = FontWeight.Medium
                    ),
                    maxLines = 1
                )
            }
        }

        AnimatedVisibility(
            visible = showMiniPlayer,
            enter = fadeIn(animationSpec = tween(EncoreAnimation.ButtonDuration)) +
                    expandVertically(animationSpec = tween(EncoreAnimation.ButtonDuration)),
            exit = fadeOut(animationSpec = tween(EncoreAnimation.ButtonDuration)) +
                    shrinkVertically(animationSpec = tween(EncoreAnimation.ButtonDuration))
        ) {
            EncoreMiniPlayer(
                title = title,
                artist = artist,
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                progress = progress,
                isLiked = isLiked,
                coverUrl = coverUrl,
                coverColor = coverColor,
                isExplicit = isExplicit,
                isSmartShuffle = isSmartShuffle,
                connectedDeviceName = connectedDevice,
                connectedDeviceKind = connectedDeviceKind,
                connectedDeviceIconRes = connectedDeviceIconRes,
                isBluetoothDevice = isBluetoothDevice,
                isRemoteDevice = isRemoteDevice,
                onPlayPauseClick = onPlayPause,
                onLikeClick = onLike,
                onLikeLongClick = onLikeLongClick,
                onDeviceClick = onDeviceClick,
                onBarClick = onBarClick,
                onSkipNextClick = onSkipNext,
                onSkipPreviousClick = onSkipPrevious,
                canSkipNext = canSkipNext,
                onSeekFraction = onSeekFraction,
                hasTrack = hasTrack
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(NAV_BAR_FADE)
                .animatedNavigationBarsPadding()
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            navItems.forEachIndexed { index, item ->
                EncoreBottomNavItem(
                    item = item,
                    isSelected = currentNavIndex == index,
                    enabled = navEnabled,
                    dimmed = index == 1 && isOffline,
                    onClick = { onNavSelect(index) },
                    onDoubleTap = if (item.title == "Search") onSearchDoubleTap else null,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun EncoreBottomNavItem(
    item: NavItem,
    isSelected: Boolean,
    enabled: Boolean = true,
    dimmed: Boolean = false,
    onClick: () -> Unit,
    onDoubleTap: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val doubleTapTimeoutMillis = LocalViewConfiguration.current.doubleTapTimeoutMillis
    var lastTapAtMillis by remember { mutableLongStateOf(0L) }
    Column(
        modifier = modifier
            .alpha(if (enabled && !dimmed) 1f else 0.4f)
            .clickable(enabled = enabled) {
                val now = SystemClock.elapsedRealtime()
                val isDoubleTap = now - lastTapAtMillis <= doubleTapTimeoutMillis
                lastTapAtMillis = now
                if (isDoubleTap) onDoubleTap?.invoke()
                onClick()
            }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        androidx.compose.material3.Icon(
            painter = androidx.compose.ui.res.painterResource(
                if (isSelected) item.activeIconRes else item.iconRes
            ),
            contentDescription = item.title,
            tint = if (isSelected) EncoreColors.TextPrimary else EncoreColors.TextSecondary,
            modifier = Modifier.size(24.dp)
        )
        Text(
            text = item.title,
            style = EncoreTheme.typography.tagLabel.copy(fontSize = 10.sp),
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
            color = if (isSelected) EncoreColors.TextPrimary else EncoreColors.TextSecondary
        )
    }
}
