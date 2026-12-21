package com.quackify.compose.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import com.quackify.compose.components.animatedNavigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.quackify.compose.components.animatedStatusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quackify.compose.R
import com.quackify.backend.model.HomeChip
import com.quackify.backend.model.PlaylistChoice
import com.quackify.compose.components.EncoreChip
import com.quackify.compose.components.EncoreProfileAvatar
import com.quackify.compose.components.ShimmerBlock
import com.quackify.compose.components.ShimmerHost
import com.quackify.compose.settings.HomeLayoutStore
import com.quackify.compose.components.EncorePlayButton
import com.quackify.compose.components.EncorePlayIndicator
import com.quackify.compose.components.HomeFeedSkeleton
import com.quackify.compose.components.EncoreArtworkImage
import com.quackify.compose.components.rememberSmoothColor
import com.quackify.compose.playlist.ReorderHandleIcon
import com.quackify.compose.playlist.ReorderableLazyListState
import com.quackify.compose.playlist.rememberReorderableLazyListState
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreAppTheme
import com.quackify.compose.theme.EncoreTheme
import com.quackify.compose.theme.rememberBottomPadding
import com.quackify.compose.theme.encoreCardSurface
import java.util.Calendar
import androidx.compose.ui.res.stringResource

data class QuickAccessItem(
    val title: String,
    val coverColor: Color,
    val uri: String = "",
    val imageUrl: String? = null,
    val isPlaying: Boolean = false,
    val hasFreshnessBadge: Boolean = false,
    val progress: Float? = null
)

data class RecommendationCard(
    val title: String,
    val subtitle: String,
    val coverColor: Color,
    val uri: String = "",
    val imageUrl: String? = null,
    val tag: String = "",
    val caption: String = "",
    /** The heard share of an episode, drawn as a thin line; null hides it. */
    val progress: Float? = null
)

private const val TINT_WEIGHT = 0.55f
private const val HEADER_HOLD = 0.16f
private const val SURFACE_RED = 0x12 / 255f
private const val SURFACE_GREEN = 0x12 / 255f
private const val SURFACE_BLUE = 0x12 / 255f

/**
 * One of the home screen's arrangeable sections, as the arrangement keys
 * it: the shortcut grid under its fixed key, every shelf under its id.
 */
private sealed interface HomeBlock {
    val key: String

    /** The shortcut grid, arranged under the store's fixed key. */
    data object Shortcuts : HomeBlock {
        override val key: String get() = HomeLayoutStore.SHORTCUTS_KEY
    }

    /** A shelf of cards or artists, arranged under the shelf's own id. */
    data class Shelf(val shelf: HomeShelf) : HomeBlock {
        override val key: String get() = shelf.id
    }
}

/**
 * The blocks in the arrangement's order: arranged keys first, in the
 * order they were left, then the blocks the arrangement has never seen in
 * the feed's own order — a fresh shelf lands below the arranged ones
 * instead of scattering them, and an empty arrangement leaves the feed's
 * own order standing.
 */
private fun applySectionOrder(blocks: List<HomeBlock>, order: List<String>): List<HomeBlock> {
    if (order.isEmpty()) return blocks
    val byKey = HashMap<String, HomeBlock>(blocks.size)
    for (block in blocks) byKey[block.key] = block
    val seen = HashSet<String>(order.size)
    val out = ArrayList<HomeBlock>(blocks.size)
    for (key in order) {
        val block = byKey[key] ?: continue
        out += block
        seen += key
    }
    for (block in blocks) if (block.key !in seen) out += block
    return out
}

data class ArtistCardItem(
    val name: String,
    val color: Color,
    val uri: String = "",
    val imageUrl: String? = null,
    val imagePending: Boolean = false
)

/**
 * - funkis_home.xml & funkis_filter_chips_header.xml (collapsing sticky filter bar, avatar shortcut, 12dp fade gradient)
 * - shortcut_card.xml (56dp height, 4dp radius, opacity_white_10 background, equalizer bar, 8dp blue freshness dot)
 * - artist_pick_main_card.xml (220dp hero height, artist comment bubble, EncoreListRow)
 * - live_event_card_home.xml (310dp width, 8dp corner radius, calendar badge with month and day)
 * - encore_card.xml & actions_medium_card_default_bar.xml (148dp card width, 4dp artwork radius, quick play)
 * - episode_card_layout.xml & actions_medium_card_episode_bar.xml (vertical podcast episodes feed with action bar)
 * - watchfeedentrypointvideo_card_layout.xml (9:16 portrait video clips preview carousel)

 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun EncoreHomeScreen(
    onPlaylistClick: (String, String) -> Unit,
    onProfileClick: () -> Unit,
    onNotificationsClick: () -> Unit,
    onHistoryClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    userDisplayName: String = "Duck User",
    userAvatarUrl: String = "",
    userColorHex: String = "",
    whatsNewCount: Int = 0,
    shelves: List<HomeShelf>? = null,
    loading: Boolean = false,
    quickAccessItems: List<QuickAccessItem>? = null,
    recommendations: List<RecommendationCard>? = null,
    chips: List<HomeChip> = emptyList(),
    selectedFacet: String = "",
    onFacetSelected: (String) -> Unit = {},
    greeting: String = "",
    arrangeMode: Boolean = false,
    onArrangeModeChange: (Boolean) -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    val bottomPadding = rememberBottomPadding()

    // The page's own layout knobs, read from the store so the settings
    // screen's changes land on the next recomposition without a restart.
    val context = LocalContext.current
    var greetingVisible by remember { mutableStateOf(HomeLayoutStore.greetingVisible(context)) }
    var shortcutLimit by remember { mutableStateOf(HomeLayoutStore.shortcutCount(context)) }

    val quickItems = remember(quickAccessItems, shortcutLimit) {
        quickAccessItems.orEmpty().take(shortcutLimit)
    }

    val allChipLabel = stringResource(R.string.all)
    // The music-only switch drops the "Podcasts" chip by its own label:
    // the id is backend-driven and never promised, while the label is what
    // the listener reads.
    val filterChips = remember(chips, com.quackify.compose.PodcastOptions.hidden) {
        buildList {
            add(HomeChip(id = "", label = allChipLabel))
            addAll(
                chips.filterNot {
                    com.quackify.compose.PodcastOptions.hidden &&
                        it.label.contains("podcast", ignoreCase = true)
                }
            )
        }
    }

    val shelfSections = remember(shelves) {
        shelves.orEmpty().filter { it.cards.isNotEmpty() || it.artists.isNotEmpty() }
    }

    // The page's sections as the arrangement holds them: the shortcut grid
    // and every shelf, in the order the store has. While arranging, this
    // list itself is the truth — every move lands in the store at once, so
    // the arrangement survives leaving at any moment, not only a Done.
    val naturalBlocks = remember(shelfSections, quickItems, selectedFacet) {
        buildList {
            if (selectedFacet.isEmpty() && quickItems.isNotEmpty()) add(HomeBlock.Shortcuts)
            shelfSections.distinctBy { it.id }.forEach { add(HomeBlock.Shelf(it)) }
        }
    }
    val blocks = remember(naturalBlocks) {
        mutableStateListOf<HomeBlock>().apply {
            addAll(applySectionOrder(naturalBlocks, HomeLayoutStore.sectionOrder(context)))
        }
    }

    val haptic = LocalHapticFeedback.current
    val reorderState = rememberReorderableLazyListState(
        listState = listState,
        onMove = { fromIndex, toIndex ->
            // The list carries more than blocks — the header, the greeting —
            // so a move arrives as list indices; translated through the
            // item keys, which name blocks alone.
            val visible = listState.layoutInfo.visibleItemsInfo
            val fromKey = visible.firstOrNull { it.index == fromIndex }?.key
            val toKey = visible.firstOrNull { it.index == toIndex }?.key
            val from = blocks.indexOfFirst { it.key == fromKey }
            val to = blocks.indexOfFirst { it.key == toKey }
            if (from >= 0 && to >= 0 && from != to) {
                val moved = blocks.removeAt(from)
                blocks.add(to, moved)
                HomeLayoutStore.setSectionOrder(context, blocks.map { it.key })
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
    )

    if (arrangeMode) {
        BackHandler { onArrangeModeChange(false) }
    }

    val tintSeed = quickItems.firstOrNull()?.coverColor
    val fallbackTint = EncoreColors.Background
    val resolvedTint = remember(tintSeed, fallbackTint) {
        if (tintSeed == null) {
            fallbackTint
        } else {
            Color(
                red = tintSeed.red * TINT_WEIGHT + SURFACE_RED * (1f - TINT_WEIGHT),
                green = tintSeed.green * TINT_WEIGHT + SURFACE_GREEN * (1f - TINT_WEIGHT),
                blue = tintSeed.blue * TINT_WEIGHT + SURFACE_BLUE * (1f - TINT_WEIGHT),
            )
        }
    }
    val heroTint by rememberSmoothColor(target = resolvedTint)
    val heroBackdropBrush = remember(heroTint, fallbackTint) {
        Brush.verticalGradient(
            0f to heroTint,
            HEADER_HOLD to heroTint,
            0.55f to fallbackTint,
            1f to fallbackTint
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(heroBackdropBrush)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomPadding)
        ) {
        stickyHeader {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(heroTint)
                    .animatedStatusBarsPadding()
                    .padding(vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EncoreProfileAvatar(
                        userDisplayName = userDisplayName,
                        avatarUrl = userAvatarUrl.ifBlank { null },
                        // Arranging holds the whole page: the drawer stays
                        // shut until it is done, like the facet chips.
                        onClick = { if (!arrangeMode) onProfileClick() },
                        colorHex = userColorHex,
                        modifier = Modifier.padding(start = 16.dp)
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        LazyRow(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 12.dp, end = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            items(filterChips, key = { it.id }) { chip ->
                                EncoreChip(
                                    text = chip.label,
                                    isSelected = selectedFacet == chip.id,
                                    onClick = {
                                        // Arranging trades the section list itself
                                        // in and out with the facet; a switch
                                        // mid-gesture would drop the drag.
                                        if (!arrangeMode) {
                                            onFacetSelected(
                                                if (selectedFacet == chip.id) "" else chip.id
                                            )
                                        }
                                    }
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .width(12.dp)
                                .fillMaxHeight()
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            heroTint,
                                            Color.Transparent
                                        )
                                    )
                                )
                        )
                    }
                }
            }
        }

        if (selectedFacet.isEmpty() && !(loading && quickItems.isEmpty())) {
            item(key = "home_greeting") {
                // The greeting carries no trailing air of its own: the first
                // section below brings the same top gap from its slot as
                // every other section, so the gap under the greeting is the
                // gap between sections.
                if (greetingVisible) {
                    Text(
                        text = getGreeting(userDisplayName, greeting),
                        style = EncoreTheme.typography.headlineMedium.copy(
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            color = EncoreColors.TextPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 10.dp)
                    )
                }
            }
        }
        if (arrangeMode) {
            item(key = "home_arrange_hint") {
                Text(
                    text = stringResource(R.string.arrange_home_hint),
                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp)
                )
            }
        }
        if (quickItems.isEmpty() && shelfSections.isEmpty()) {
            item(key = "home_feed_status") {
                if (loading) {
                    HomeFeedSkeleton(
                        modifier = Modifier.padding(top = 4.dp)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 64.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.couldn_t_load_your_feed),
                            style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary)
                        )
                    }
                }
            }
        }

        items(blocks, key = { it.key }) { block ->
            Box(
                modifier = Modifier
                    // The slot owns the air between sections, not the
                    // section: every section carries the same top gap from
                    // wherever it lands, so any arrangement spaces out the
                    // same way — swapping sections swaps nothing about the
                    // spacing, and no section ever sticks to another.
                    .padding(top = 16.dp)
                    .then(if (arrangeMode) Modifier.animateItem() else Modifier)
            ) {
                ArrangeableBlock(
                    arrangeMode = arrangeMode,
                    reorderState = reorderState,
                    blockKey = block.key
                ) {
                    when (block) {
                        HomeBlock.Shortcuts -> ShortcutsGrid(
                            quickItems = quickItems,
                            onPlaylistClick = onPlaylistClick,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp)
                        )
                        is HomeBlock.Shelf -> when {
                            block.shelf.artists.isNotEmpty() -> ArtistShelfSection(
                                title = block.shelf.title,
                                artists = block.shelf.artists,
                                onArtistClick = onArtistClick
                            )
                            block.shelf.grid -> BaselineGridSection(
                                cards = block.shelf.cards,
                                onCardClick = onPlaylistClick
                            )
                            else -> ShelfSection(
                                title = block.shelf.title,
                                subtitle = "",
                                cards = block.shelf.cards,
                                onCardClick = onPlaylistClick
                            )
                        }
                    }
                }
            }
        }
        }

        if (arrangeMode) {
            // The way out of arranging, always at hand: a pill above the
            // navigation bar — the player hides while arranging — the same
            // green the play button wears. The order is already saved with
            // every move, so leaving is all that's left. Beside it, once a
            // custom arrangement stands, the way back to the feed's own.
            val customOrder by remember(blocks, naturalBlocks) {
                derivedStateOf { blocks.toList() != naturalBlocks }
            }
            val resetLayout = {
                HomeLayoutStore.clearSectionOrder(context)
                blocks.clear()
                blocks.addAll(naturalBlocks)
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .animatedNavigationBarsPadding()
                    .padding(bottom = 72.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (customOrder) {
                        Row(
                            modifier = Modifier
                                .shadow(elevation = 12.dp, shape = RoundedCornerShape(24.dp))
                                .clip(RoundedCornerShape(24.dp))
                                .encoreCardSurface(RoundedCornerShape(24.dp), elevated = true)
                                .clickable { resetLayout() }
                                .padding(horizontal = 28.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.reset),
                                style = EncoreTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = EncoreColors.TextPrimary
                                )
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .shadow(elevation = 12.dp, shape = RoundedCornerShape(24.dp))
                            .clip(RoundedCornerShape(24.dp))
                            .background(EncoreColors.Green)
                            .clickable { onArrangeModeChange(false) }
                            .padding(horizontal = 28.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.done),
                            style = EncoreTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = EncoreColors.PureBlack
                            )
                        )
                    }
                }
            }
        }
    }
}

/**
 * A home section wearing its arrange-mode dress: the content itself
 * unchanged, the drag handle standing beside it. Out of arrange mode the
 * block renders bare — the handle is arrange mode's whole costume.
 */
@Composable
private fun ArrangeableBlock(
    arrangeMode: Boolean,
    reorderState: ReorderableLazyListState,
    blockKey: String,
    content: @Composable () -> Unit
) {
    if (!arrangeMode) {
        content()
        return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.weight(1f)) {
            content()
            // While arranging the sections read as shapes: the cards
            // underneath stay inert, so nothing opens mid-drag.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .pointerInput(Unit) { detectTapGestures { } }
            )
        }
        ReorderHandleIcon(
            state = reorderState,
            key = blockKey,
            contentDescription = stringResource(R.string.reorder)
        )
    }
}

/** The shortcut grid as its own block, so the arrangement can place it anywhere. */
@Composable
private fun ShortcutsGrid(
    quickItems: List<QuickAccessItem>,
    onPlaylistClick: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (i in quickItems.indices step 2) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickAccessCard(
                    item = quickItems[i],
                    onClick = { onPlaylistClick(quickItems[i].title, quickItems[i].uri) },
                    modifier = Modifier.weight(1f)
                )
                if (i + 1 < quickItems.size) {
                    QuickAccessCard(
                        item = quickItems[i + 1],
                        onClick = { onPlaylistClick(quickItems[i + 1].title, quickItems[i + 1].uri) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/**
 * Artist Pick Spotlight Card matching `artist_pick_main_card.xml`:
 * - 220dp height hero card with 4dp corner radius
 * - Top-left comment bubble with artist avatar
 * - Dark gradient overlay
 * - Embedded bottom list row with play button
 */
@Composable
private fun QuickAccessCard(
    item: QuickAccessItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Color.White.copy(alpha = 0.10f))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp))
                    .background(item.coverColor),
                contentAlignment = Alignment.Center
            ) {
                if (item.imageUrl != null) {
                    EncoreArtworkImage(
                        imageUrl = item.imageUrl,
                        contentDescription = item.title,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = 0.dp
                    )
                } else if (item.uri == PlaylistChoice.LIKED_SONGS_URI) {
                    Icon(
                        painter = painterResource(id = R.drawable.encore_icon_heart_active_24),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Text(
                        text = "♫",
                        color = Color.White,
                        fontSize = 20.sp
                    )
                }
            }

            Text(
                text = item.title,
                style = EncoreTheme.typography.bodySmallBold.copy(color = Color.White),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .weight(1f)
            )

            if (item.isPlaying) {
                EncorePlayIndicator(
                    isPlaying = true,
                    color = EncoreColors.Green,
                    size = 12.dp,
                    modifier = Modifier.padding(end = 8.dp)
                )
            } else if (item.hasFreshnessBadge) {
                Box(
                    modifier = Modifier
                        .padding(end = 10.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF4687D6))
                )
            }
        }

        if (item.progress != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 64.dp, end = 8.dp, bottom = 4.dp)
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(Color.White.copy(alpha = 0.2f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fraction = item.progress.coerceIn(0f, 1f))
                        .background(EncoreColors.Green)
                )
            }
        }
    }
}

/**
 * - Title: 20sp TitleLarge / TitleMedium
 * - Optional Subtitle: 12sp Marginal, text subdued
 * - Optional "See all" chevron action
 */
@Composable
private fun SectionHeading(
    title: String,
    subtitle: String? = null,
    onSeeAllClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onSeeAllClick != null) Modifier.clickable(onClick = onSeeAllClick) else Modifier
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = EncoreTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = EncoreColors.TextPrimary
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = EncoreTheme.typography.marginal.copy(
                        fontSize = 12.sp,
                        color = EncoreColors.TextSecondary
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (onSeeAllClick != null) {
            Icon(
                painter = painterResource(id = R.drawable.encore_icon_chevron_right_24),
                contentDescription = stringResource(R.string.see_all, title),
                tint = EncoreColors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * Reusable Shelf Section matching `encore_card.xml`:
 * - 148dp card width with 1:1 artwork (4dp corner radius from dimens.xml)
 * - Title and subtitle
 * - Floating circular quick play button matching actions_medium_card_default_bar.xml
 */
@Composable
private fun ShelfSection(
    title: String,
    cards: List<RecommendationCard>,
    onCardClick: (String, String) -> Unit,
    subtitle: String? = null,
    onSeeAllClick: (() -> Unit)? = null
) {
    Column {
        SectionHeading(
            title = title,
            subtitle = subtitle,
            onSeeAllClick = onSeeAllClick
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(cards.distinctBy { it.uri }, key = { it.uri }) { card ->
                Column(
                    modifier = Modifier
                        .width(148.dp)
                        .clickable { onCardClick(card.title, card.uri.ifEmpty { "spotify:search:${card.title}" }) }
                ) {
                    Box(
                        modifier = Modifier
                            .size(148.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(card.coverColor),
                        contentAlignment = Alignment.Center
                    ) {
                        if (card.imageUrl != null) {
                            EncoreArtworkImage(
                                imageUrl = card.imageUrl,
                                contentDescription = card.title,
                                modifier = Modifier.fillMaxSize(),
                                cornerRadius = 4.dp
                            )
                        } else {
                            Text(
                                text = "♫",
                                color = Color.White.copy(alpha = 0.5f),
                                fontSize = 44.sp
                            )
                        }

                        if (card.tag.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(8.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color.Black.copy(alpha = 0.5f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = card.tag,
                                    style = EncoreTheme.typography.tagLabel.copy(
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                )
                            }
                        }

                        EncorePlayButton(
                            isPlaying = false,
                            onClick = { onCardClick(card.title, card.uri.ifEmpty { "spotify:search:${card.title}" }) },
                            size = 36.dp,
                            iconSize = 16.dp,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp)
                                .shadow(elevation = 6.dp, shape = CircleShape)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = card.title,
                        style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.TextPrimary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = card.subtitle,
                        style = EncoreTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            color = EncoreColors.TextSecondary
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    // A half-heard episode carries its heard share under the
                    // title, the line the official client draws there.
                    if (card.progress != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(1.5.dp))
                                .background(Color.White.copy(alpha = 0.2f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(fraction = card.progress.coerceIn(0f, 1f))
                                    .background(EncoreColors.Green)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistShelfSection(
    title: String,
    artists: List<ArtistCardItem>,
    onArtistClick: (String, String) -> Unit,
    subtitle: String? = null,
    onSeeAllClick: (() -> Unit)? = null
) {
    Column {
        SectionHeading(
            title = title,
            subtitle = subtitle,
            onSeeAllClick = onSeeAllClick
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(artists.distinctBy { it.uri }, key = { it.uri }) { artist ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(130.dp)
                        .clickable { onArtistClick(artist.name, artist.uri) }
                ) {
                    Box(
                        modifier = Modifier
                            .size(130.dp)
                            .clip(CircleShape)
                            .background(artist.color),
                        contentAlignment = Alignment.Center
                    ) {
                        if (artist.imageUrl != null) {
                            EncoreArtworkImage(
                                imageUrl = artist.imageUrl,
                                contentDescription = artist.name,
                                shape = CircleShape,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else if (artist.imagePending) {
                            // The cover is still being looked up; a shimmer
                            // keeps the shelf calm instead of flashing the
                            // fallback star at every arrival.
                            ShimmerHost {
                                ShimmerBlock(
                                    modifier = Modifier.fillMaxSize(),
                                    shape = CircleShape
                                )
                            }
                        } else {
                            Text(
                                text = "★",
                                color = Color.White,
                                fontSize = 38.sp
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = artist.name,
                        style = EncoreTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.artist),
                        style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                    )
                }
            }
        }
    }
}

@Composable
private fun BaselineGridSection(
    cards: List<RecommendationCard>,
    onCardClick: (String, String) -> Unit
) {
    Column {
        cards.forEach { card ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onCardClick(card.title, card.uri.ifEmpty { "spotify:search:${card.title}" }) }
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(card.coverColor),
                    contentAlignment = Alignment.Center
                ) {
                    if (card.imageUrl != null) {
                        EncoreArtworkImage(
                            imageUrl = card.imageUrl,
                            contentDescription = card.title,
                            modifier = Modifier.fillMaxSize(),
                            cornerRadius = 4.dp
                        )
                    } else {
                        Text(text = "♫", color = Color.White.copy(alpha = 0.5f), fontSize = 24.sp)
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    if (card.caption.isNotEmpty()) {
                        Text(
                            text = card.caption,
                            style = EncoreTheme.typography.bodySmall.copy(
                                fontSize = 11.sp,
                                color = EncoreColors.TextSecondary
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                    }
                    Text(
                        text = card.title,
                        style = EncoreTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = EncoreColors.TextPrimary
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (card.subtitle.isNotEmpty() && card.subtitle != card.caption) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = card.subtitle,
                            style = EncoreTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                color = EncoreColors.TextSecondary
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun getGreeting(name: String, feedGreeting: String = ""): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val base = feedGreeting.ifBlank {
        when (hour) {
            in 5..11 -> stringResource(R.string.good_morning)
            in 12..17 -> stringResource(R.string.good_afternoon)
            else -> stringResource(R.string.good_evening)
        }
    }
    val who = name.trim()
    return if (who.isBlank()) base else "$base, $who"
}
