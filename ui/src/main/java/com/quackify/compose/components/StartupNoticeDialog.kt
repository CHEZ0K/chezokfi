package com.quackify.compose.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.quackify.compose.R
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreTheme
import com.quackify.compose.theme.encoreCardSurface

/** One preview row of the startup notice popup. */
data class StartupNoticeItem(
    val title: String,
    val subtitle: String,
    val imageUrl: String = "",
)

/**
 * The startup notice, redrawn as a floating top pill.
 *
 * The pill slides in under the status bar and floats over the library: a
 * bell, one line that says what arrived (two at most, ellipsized), and an
 * expand chevron. Expanded, the detail sections (releases open,
 * notifications folded) grow beneath the summary inside the same pill. A
 * horizontal swipe — either way — or the chevron's neighbour (tap on the
 * summary) dismisses it with the same slide it arrived on.
 *
 * Width follows the orientation: full width with margins in portrait, a
 * wrapped card capped at 480dp in landscape so it never spans a widescreen.
 */
@Composable
fun StartupNoticeDialog(
    releases: List<StartupNoticeItem>,
    activityItems: List<StartupNoticeItem>,
    onViewWhatsNew: () -> Unit,
    onViewActivity: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isLandscape = LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE
    var expanded by remember { mutableStateOf(false) }

    // While the pill sits folded — just the summary line — it is a
    // notification, and notifications leave on their own: five seconds and
    // it dismisses itself. Expanding it is the reader saying "I'm looking",
    // which cancels the timer until it is folded again.
    androidx.compose.runtime.LaunchedEffect(expanded) {
        if (!expanded) {
            kotlinx.coroutines.delay(5_000)
            onDismiss()
        }
    }

    // The swipe-to-dismiss: the pill follows the finger horizontally, and
    // passing a fingertip's worth of travel either way finishes the dismiss
    // on release. The drag resets whenever the pill is re-created, so a
    // second showing starts centered again.
    var dragX by remember { mutableStateOf(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) { dragX = 0f }
    val dragAnim by animateFloatAsState(
        targetValue = dragX,
        animationSpec = spring(dampingRatio = 0.72f),
        label = "noticePillDrag"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(60f)
            .animatedStatusBarsPadding()
            .padding(horizontal = if (isLandscape) 24.dp else 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .then(
                    if (isLandscape) Modifier.widthIn(max = 480.dp)
                    else Modifier.fillMaxWidth()
                )
                .graphicsLayer {
                    translationX = dragAnim
                    val gone = kotlin.math.abs(dragAnim) > 240f
                    alpha = if (gone) 0f else 1f
                }
                .clip(RoundedCornerShape(18.dp))
                .encoreCardSurface(RoundedCornerShape(18.dp), elevated = true)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            dragX += amount
                        },
                        onDragEnd = {
                            if (kotlin.math.abs(dragX) > 160f) {
                                onDismiss()
                            } else {
                                dragX = 0f
                            }
                        },
                        onDragCancel = { dragX = 0f }
                    )
                }
        ) {
            // The summary row: bell, headline (2 lines max), chevron.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(EncoreColors.Green.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.encore_icon_notification_new_24),
                        contentDescription = null,
                        tint = EncoreColors.Green,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = when {
                        releases.isNotEmpty() && activityItems.isNotEmpty() ->
                            stringResource(R.string.startup_notice_pill_both)
                        releases.isNotEmpty() ->
                            stringResource(R.string.startup_notice_pill_releases)
                        else -> stringResource(R.string.startup_notice_pill_activity)
                    },
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = EncoreColors.TextPrimary
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(10.dp))
                val chevronSpin by animateFloatAsState(
                    targetValue = if (expanded) 180f else 0f,
                    animationSpec = tween(durationMillis = 220),
                    label = "noticePillChevron"
                )
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .encoreCardSurface(CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.encore_icon_chevron_down_24),
                        contentDescription = stringResource(R.string.startup_notice_view),
                        tint = EncoreColors.TextSecondary,
                        modifier = Modifier
                            .size(16.dp)
                            .rotate(chevronSpin)
                    )
                }
            }

            // The detail: both sections, releases open, notifications
            // folded. Everything scrolls inside a bounded height so a busy
            // feed cannot push the pill off the screen.
            // Section fold state lives here, above the detail container, so
            // collapsing and re-expanding the whole pill does not reset
            // which sections the reader had opened.
            var releasesExpanded by remember { mutableStateOf(true) }
            var activityExpanded by remember { mutableStateOf(false) }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(
                    animationSpec = tween(durationMillis = 260)
                ) + fadeIn(animationSpec = tween(durationMillis = 260)),
                exit = shrinkVertically(
                    animationSpec = tween(durationMillis = 200)
                ) + fadeOut(animationSpec = tween(durationMillis = 200))
            ) {
                Column(
                    modifier = Modifier
                        // Landscape screens are short: the full panel plus the
                        // summary would run past the mini player's top edge, so
                        // the cap shrinks to the space a wide screen has.
                        .heightIn(max = if (isLandscape) 200.dp else 340.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp)
                        .padding(bottom = 10.dp)
                ) {
                    if (releases.isNotEmpty()) {
                        StartupNoticeSection(
                            title = stringResource(R.string.startup_notice_new_releases, releases.size),
                            items = releases,
                            expanded = releasesExpanded,
                            onToggle = { releasesExpanded = !releasesExpanded },
                            onRowClick = onViewWhatsNew
                        )
                    }
                    if (activityItems.isNotEmpty()) {
                        if (releases.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        StartupNoticeSection(
                            title = stringResource(R.string.startup_notice_new_activity, activityItems.size),
                            items = activityItems,
                            expanded = activityExpanded,
                            onToggle = { activityExpanded = !activityExpanded },
                            onRowClick = onViewActivity
                        )
                    }
                }
            }
        }
    }
}

/** A collapsible section of the notice detail, as a true accordion: folded
 *  shows only the header row, open grows the item list beneath it inside
 *  the same animated container, so the toggle visibly adds and removes
 *  rows instead of swapping between two similar lists. */
@Composable
private fun StartupNoticeSection(
    title: String,
    items: List<StartupNoticeItem>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onRowClick: () -> Unit,
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onToggle)
                .padding(vertical = 6.dp, horizontal = 4.dp)
        ) {
            Text(
                text = title,
                style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.TextSecondary),
                modifier = Modifier.weight(1f)
            )
            val chevronSpin by animateFloatAsState(
                targetValue = if (expanded) 180f else 0f,
                label = "noticeSectionChevron"
            )
            Icon(
                painter = painterResource(R.drawable.encore_icon_chevron_down_24),
                contentDescription = null,
                tint = EncoreColors.TextSecondary,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(chevronSpin)
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(
                animationSpec = tween(durationMillis = 240)
            ) + fadeIn(animationSpec = tween(durationMillis = 240)),
            exit = shrinkVertically(
                animationSpec = tween(durationMillis = 180)
            ) + fadeOut(animationSpec = tween(durationMillis = 180))
        ) {
            Column {
                items.forEach { item ->
                    StartupNoticeRow(item = item, onClick = onRowClick)
                }
                if (items.size > PREVIEW_ROWS) {
                    Text(
                        text = stringResource(R.string.startup_notice_more, items.size - PREVIEW_ROWS),
                        style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.Green),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onRowClick)
                            .padding(horizontal = 6.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

private const val PREVIEW_ROWS = 3

@Composable
private fun StartupNoticeRow(
    item: StartupNoticeItem,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (item.imageUrl.isNotBlank()) {
            AsyncImage(
                model = item.imageUrl,
                contentDescription = null,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(8.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(EncoreColors.Green.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.encore_icon_notification_new_24),
                    contentDescription = null,
                    tint = EncoreColors.Green,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(modifier = Modifier.padding(start = 12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = EncoreColors.TextPrimary
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.subtitle.isNotBlank()) {
                Text(
                    text = item.subtitle,
                    style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
