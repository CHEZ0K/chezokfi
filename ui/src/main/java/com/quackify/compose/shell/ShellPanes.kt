package com.quackify.compose.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import com.quackify.compose.components.animatedNavigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.quackify.compose.components.animatedStatusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quackify.backend.api.Search
import com.quackify.backend.model.AlbumDetail
import com.quackify.backend.model.ArtistDetail
import com.quackify.backend.model.BrowseCard
import com.quackify.backend.model.BrowsePage
import com.quackify.backend.model.ChapterSpan
import com.quackify.backend.model.CollectionDetail
import com.quackify.backend.model.EpisodeDetail
import com.quackify.backend.model.EpisodeRow
import com.quackify.backend.model.SuggestedPlaylist
import com.quackify.backend.model.HomeChip
import com.quackify.backend.model.PlaylistMember
import com.quackify.backend.model.ProfileTopContent
import com.quackify.backend.model.ProfileTopTrack
import com.quackify.backend.model.RecentItem
import com.quackify.backend.model.ActivityNotification
import com.quackify.backend.model.FriendActivityEntry
import com.quackify.backend.model.UserProfile
import com.quackify.backend.model.SearchHit
import com.quackify.backend.model.SearchKind
import com.quackify.backend.model.SearchResults
import com.quackify.backend.model.ShowDetail
import com.quackify.backend.model.collectionDuration
import com.quackify.backend.model.collectionDurationIsEstimate
import com.quackify.compose.R
import com.quackify.compose.components.DetailPageSkeleton
import com.quackify.compose.components.EncoreChip
import com.quackify.compose.components.ShuffleMode
import com.quackify.compose.components.EncoreIconButton
import com.quackify.compose.components.EncoreArtworkImage
import com.quackify.compose.components.QuackifyToastState
import com.quackify.compose.components.TrackListSkeleton
import com.quackify.compose.format.parseHexColor
import com.quackify.compose.home.HomeShelf
import com.quackify.compose.home.QuickAccessItem
import com.quackify.compose.home.RecommendationCard
import com.quackify.compose.home.EncoreHomeScreen
import com.quackify.compose.home.toArtistRelease
import com.quackify.compose.library.LibraryItem
import com.quackify.compose.library.EncoreLibraryScreen
import com.quackify.compose.playlist.EncorePlaylistScreen
import com.quackify.compose.playlist.TrackItem
import com.quackify.compose.screens.ActivityScreen
import com.quackify.compose.screens.ArtistRelease
import com.quackify.compose.screens.FriendActivityScreen
import com.quackify.compose.screens.CategoryShelf
import com.quackify.compose.screens.HistoryStats
import com.quackify.compose.screens.HistoryScreen
import com.quackify.compose.screens.NotificationsScreen
import com.quackify.compose.screens.PopularTrack
import com.quackify.compose.screens.SettingsLocks
import com.quackify.compose.screens.SettingsScreen
import com.quackify.compose.screens.SettingsSwitches
import com.quackify.compose.screens.EncoreAlbumScreen
import com.quackify.compose.screens.EncoreArtistScreen
import com.quackify.compose.screens.EncoreBrowseScreen
import com.quackify.compose.screens.EncoreEpisodeScreen
import com.quackify.compose.screens.EncoreNotification
import com.quackify.compose.screens.EncoreProfileScreen
import com.quackify.compose.screens.EncoreShowScreen
import com.quackify.compose.screens.ProfileContextCard
import com.quackify.compose.screens.getCategoryColor
import com.quackify.compose.search.CategoryCard
import com.quackify.compose.search.SearchHistoryItem
import com.quackify.compose.search.EncoreSearchScreen
import com.quackify.compose.sheets.EditPlaylistSheet
import com.quackify.compose.sheets.LibrarySortOption
import com.quackify.compose.sheets.SortDirection
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreAppTheme
import com.quackify.compose.theme.EncoreTheme
import com.quackify.compose.theme.encoreCardSurface
import com.quackify.compose.util.rememberDominantColor
import com.quackify.compose.util.rememberIsOffline
import com.quackify.backend.player.OfflineSongs
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource

internal data class PlayerIdentity(
    val trackLoaded: Boolean,
    val title: String,
    val artist: String,
)

@Composable
internal fun playerIdentityOf(
    title: String,
    artist: String,
    trackUri: String?,
    localTitle: String,
): PlayerIdentity = PlayerIdentity(
    trackLoaded = title.isNotBlank() ||
        trackUri?.isNotBlank() == true ||
        (trackUri == null && localTitle.isNotBlank()),
    title = title.ifBlank { stringResource(R.string.no_track) },
    artist = artist.ifBlank { stringResource(R.string.no_artist) },
)

@Composable
internal fun nowPlayingContext(
    trackLoaded: Boolean,
    origin: PlaybackOrigin?,
    contextUri: String?,
    contextLabel: String,
): Pair<String, String> {
    @Composable
    fun searchSub(query: String): String {
        val q = query.trim()
        return if (q.isBlank() || q.startsWith("spotify:")) stringResource(R.string.search) else "$q in Search"
    }
    @Composable
    fun playlistContext(label: String): Pair<String, String> =
        if (label.isBlank() || label.startsWith("spotify:")) stringResource(R.string.playing_from_queue) to stringResource(R.string.next_up)
        else stringResource(R.string.playing_from_playlist) to label
    val uri = contextUri.orEmpty()
    return when {
        !trackLoaded -> stringResource(R.string.nothing_playing) to stringResource(R.string.pick_a_song_to_get_started)
        uri.startsWith("spotify:search:") -> {
            val query = Search.queryOfSearchUri(uri)
            val sub = searchSub(query.ifBlank { if (origin?.screen == ShellScreen.SEARCH) origin.label else contextLabel })
            stringResource(R.string.playing_from_search) to sub
        }
        uri.startsWith("spotify:album:") -> stringResource(R.string.playing_from_album) to contextLabel.ifBlank { if (origin?.screen == ShellScreen.ALBUM) origin.label else "" }
        uri.startsWith("spotify:artist:") -> stringResource(R.string.playing_from_artist) to contextLabel.ifBlank { if (origin?.screen == ShellScreen.ARTIST) origin.label else "" }
        uri.startsWith("spotify:show:") -> stringResource(R.string.playing_from_show) to contextLabel.takeUnless { it.startsWith("spotify:") }.orEmpty()
        origin != null && (
            uri.isBlank() ||
            uri.startsWith("spotify:track:") ||
            uri.startsWith("spotify:episode:") ||
            (origin.screen == ShellScreen.SEARCH &&
                !uri.startsWith("spotify:playlist:") &&
                !uri.startsWith("spotify:album:") &&
                !uri.startsWith("spotify:artist:") &&
                !uri.startsWith("spotify:collection:") &&
                !uri.startsWith("spotify:show:")) ||
            (origin.screen == ShellScreen.PLAYLIST && (uri.startsWith("spotify:playlist:") || uri.startsWith("spotify:collection:"))) ||
            (origin.screen == ShellScreen.ALBUM && uri.startsWith("spotify:album:")) ||
            (origin.screen == ShellScreen.ARTIST && uri.startsWith("spotify:artist:"))
        ) -> when (origin.screen) {
            ShellScreen.SEARCH -> stringResource(R.string.playing_from_search) to searchSub(origin.label)
            ShellScreen.ALBUM -> stringResource(R.string.playing_from_album) to origin.label
            ShellScreen.ARTIST -> stringResource(R.string.playing_from_artist) to origin.label
            ShellScreen.HOME -> stringResource(R.string.playing_from_home) to origin.label
            else -> playlistContext(origin.label)
        }
        else -> playlistContext(contextLabel)
    }
}

@Composable
internal fun ShellLoadingState(loading: Boolean, onRetry: () -> Unit) {
    if (loading) {
        DetailPageSkeleton(
            modifier = Modifier
                .fillMaxSize()
                .background(EncoreColors.Background)
                .animatedStatusBarsPadding()
        )
        return
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(EncoreColors.Background)
            .animatedStatusBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(R.string.couldnt_load),
                style = EncoreTheme.typography.titleMedium,
                color = EncoreColors.TextPrimary
            )
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(onClick = onRetry) {
                Text(text = stringResource(R.string.try_again), color = EncoreColors.Green)
            }
        }
    }
}

@Composable
internal fun ShellSettingsPane(
    onBackClick: () -> Unit,
    onLogout: () -> Unit,
    onArrangeHomeLayout: (() -> Unit)? = null,
    openCategoryDirect: Int? = null,
    openStreamSourcesDirect: Boolean = false,
    switches: SettingsSwitches,
    locks: SettingsLocks,
    product: String,
    country: String,
    loading: Boolean,
    onToggleSetting: ((String, Boolean) -> Unit)?,
    onAppIconChange: (String) -> Unit = {},
    onOpenLogcat: () -> Unit = {},
    onSpDcSignedIn: () -> Unit = {},
    updateChecking: Boolean = false,
    updateChecked: Boolean = false,
    updateError: String? = null,
    updateVersion: String? = null,
    onCheckUpdates: () -> Unit = {},
    toastState: QuackifyToastState? = null,
    onNoticePreviewChange: ((Boolean) -> Unit)? = null,
    activeStreamKey: String = "",
    playbackState: ComposePlaybackState? = null,
    progressState: PlaybackProgress? = null,
    lastFmSection: (@Composable () -> Unit)? = null,
    systemBarsMode: com.quackify.compose.screens.SystemBarsMode = com.quackify.compose.screens.SystemBarsMode.BOTH,
    onSystemBarsModeChange: (com.quackify.compose.screens.SystemBarsMode) -> Unit = {},
    onOpenArtist: ((String, String) -> Unit)? = null,
    onBroadcastNameChange: () -> Unit = {},
) {
    SettingsScreen(
        onBackClick = onBackClick,
        onLogout = onLogout,
        onArrangeHomeLayout = onArrangeHomeLayout,
        openCategoryDirect = openCategoryDirect,
        openStreamSourcesDirect = openStreamSourcesDirect,
        switches = switches,
        locks = locks,
        product = product,
        country = country,
        loading = loading,
        onToggleMusicVideos = { onToggleSetting?.invoke("musicVideoDisabled", !it) },
        onToggleStartupNotice = { onToggleSetting?.invoke("startupNoticeEnabled", it) },
        onToggleCanvas = { onToggleSetting?.invoke("canvasDisabled", !it) },
        onToggleOtherVideos = { onToggleSetting?.invoke("otherVideoDisabled", !it) },
        onToggleShowFollows = { onToggleSetting?.invoke("showFollows", !it) },
        onToggleShowPlaylists = { onToggleSetting?.invoke("showPublishedPlaylists", !it) },
        onAppIconChange = onAppIconChange,
        onOpenLogcat = onOpenLogcat,
        onSpDcSignedIn = onSpDcSignedIn,
        updateChecking = updateChecking,
        updateChecked = updateChecked,
        updateError = updateError,
        updateVersion = updateVersion,
        onCheckUpdates = onCheckUpdates,
        toastState = toastState,
        onNoticePreviewChange = onNoticePreviewChange,
        activeStreamKey = activeStreamKey,
        playbackState = playbackState,
        progressState = progressState,
        lastFmSection = lastFmSection,
        systemBarsMode = systemBarsMode,
        onSystemBarsModeChange = onSystemBarsModeChange,
        onOpenArtist = onOpenArtist,
        onBroadcastNameChange = onBroadcastNameChange,
    )
}

@Composable
internal fun ShellNotificationsPane(
    onBackClick: () -> Unit,
    notifications: List<EncoreNotification>,
    loading: Boolean,
    loadFailed: Boolean,
    hasMore: Boolean = false,
    loadingMore: Boolean = false,
    onRetry: () -> Unit,
    onPlay: (EncoreNotification) -> Unit,
    onLoadMore: () -> Unit = {},
    onPlayAll: (() -> Unit)? = null,
    playAllInProgress: Boolean = false,
    onLeave: () -> Unit = {},
) {
    val leave by rememberUpdatedState(onLeave)
    DisposableEffect(Unit) {
        onDispose { leave() }
    }
    NotificationsScreen(
        onBackClick = onBackClick,
        notifications = notifications,
        loading = loading,
        loadFailed = loadFailed,
        hasMore = hasMore,
        loadingMore = loadingMore,
        onRetry = onRetry,
        onLoadMore = onLoadMore,
        onPlayClick = onPlay,
        onPlayAllClick = onPlayAll,
        playAllInProgress = playAllInProgress
    )
}

@Composable
internal fun ShellActivityPane(
    onBackClick: () -> Unit,
    notifications: List<ActivityNotification>,
    loading: Boolean,
    loadFailed: Boolean,
    hasMore: Boolean = false,
    loadingMore: Boolean = false,
    onRetry: () -> Unit,
    onOpenNotification: (ActivityNotification) -> Unit,
    onLoadMore: () -> Unit = {},
    onLeave: () -> Unit = {}
) {
    /** Leaving the screen — back, row tap, anything — resets the server-side
     * read cursor the way the web player does when the panel closes. */
    val leave by rememberUpdatedState(onLeave)
    DisposableEffect(Unit) {
        onDispose { leave() }
    }
    ActivityScreen(
        onBackClick = onBackClick,
        notifications = notifications,
        loading = loading,
        loadFailed = loadFailed,
        hasMore = hasMore,
        loadingMore = loadingMore,
        onRetry = onRetry,
        onOpenNotification = onOpenNotification,
        onLoadMore = onLoadMore
    )
}

@Composable
internal fun ShellFriendActivityPane(
    onBackClick: () -> Unit,
    friends: List<FriendActivityEntry>,
    loading: Boolean,
    loadFailed: Boolean,
    onRetry: () -> Unit,
    onSilentRefresh: () -> Unit,
    onOpenFriend: (FriendActivityEntry) -> Unit,
    onOpenFriendProfile: (FriendActivityEntry) -> Unit,
) {
    FriendActivityScreen(
        onBackClick = onBackClick,
        friends = friends,
        loading = loading,
        loadFailed = loadFailed,
        onRetry = onRetry,
        onSilentRefresh = onSilentRefresh,
        onOpenFriend = onOpenFriend,
        onOpenFriendProfile = onOpenFriendProfile
    )
}

@Composable
internal fun ShellProfilePane(
    profile: UserProfile?,
    topContent: ProfileTopContent?,
    topContentUnavailable: Boolean,
    contexts: List<ProfileContextCard>,
    loading: Boolean,
    loadFailed: Boolean,
    isFollowingUser: Boolean = false,
    isFollowBusy: Boolean = false,
    followsYou: Boolean = false,
    onFollowUserClick: (() -> Unit)? = null,
    onEditProfileClick: (() -> Unit)? = null,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    currentTrackUri: String,
    isPlaying: Boolean,
    onFollowStatsClick: () -> Unit,
    onArtistClick: (String, String) -> Unit,
    onTrackSelect: (ProfileTopTrack) -> Unit,
    onTrackOptionsClick: (ProfileTopTrack) -> Unit,
    onTrackAddToQueue: ((ProfileTopTrack) -> Unit)? = null,
    onContextClick: (ProfileContextCard) -> Unit,
    contextsTitle: String,
    fallbackName: String,
    avatarUrl: String,
) {
    EncoreProfileScreen(
        profile = profile,
        topContent = topContent,
        topContentUnavailable = topContentUnavailable,
        contexts = contexts,
        loading = loading,
        loadFailed = loadFailed,
        isFollowingUser = isFollowingUser,
        isFollowBusy = isFollowBusy,
        followsYou = followsYou,
        onFollowUserClick = onFollowUserClick,
        onEditProfileClick = onEditProfileClick,
        onRetry = onRetry,
        onBackClick = onBack,
        currentTrackUri = currentTrackUri,
        isPlaying = isPlaying,
        onFollowStatsClick = onFollowStatsClick,
        onArtistClick = onArtistClick,
        onTrackSelect = onTrackSelect,
        onTrackOptionsClick = onTrackOptionsClick,
        onTrackAddToQueue = onTrackAddToQueue,
        onContextClick = onContextClick,
        contextsTitle = contextsTitle,
        fallbackName = fallbackName,
        avatarUrl = avatarUrl
    )
}

@Composable
internal fun ShellAlbumPane(
    activeAlbumTitle: String,
    activeAlbumArtist: String,
    activeAlbumUri: String,
    activeAlbumCoverUrl: String?,
    activeAlbumYear: String,
    activeAlbumReleaseDate: String,
    activeAlbumColor: Color,
    albumDetail: AlbumDetail?,
    albumTracks: List<TrackItem>?,
    albumLoading: Boolean,
    albumFailed: Boolean,
    albumHasMore: Boolean,
    albumLoadingMore: Boolean,
    onLoadMoreAlbumTracks: (() -> Unit)?,
    onRetryAlbum: (() -> Unit)?,
    currentTrackTitle: String,
    currentTrackUri: String,
    isPlaying: Boolean,
    shuffleMode: ShuffleMode = ShuffleMode.OFF,
    currentContextUri: String = "",
    playerListener: ComposePlayerListener?,
    handleBack: () -> Unit,
    handlePlayPause: () -> Unit,
    handleTrackOptions: (TrackItem) -> Unit,
    onTrackLikeToggle: ((TrackItem) -> Unit)? = null,
    onTrackLikeLongPress: ((TrackItem) -> Unit)? = null,
    onTrackAddToQueue: ((TrackItem) -> Unit)? = null,
    openArtist: (String, String) -> Unit,
    openAlbum: (String, String, String) -> Unit,
    onAlbumOptions: () -> Unit,
    albumSaved: Boolean = false,
    onAlbumLikeToggle: () -> Unit = {},
    onPlaybackOrigin: (PlaybackOrigin?) -> Unit = {},
    /** Returns true (and fires the offline toast) when a play tap must be
     * refused because there is no internet. */
    offlineBlocked: () -> Boolean = { false },
) {
    androidx.compose.runtime.key(activeAlbumTitle, activeAlbumArtist) {
        val albumDominantColor by rememberDominantColor(
            imageUrl = activeAlbumCoverUrl ?: albumDetail?.imageUrl?.takeIf { it.isNotBlank() },
            fallbackSeed = activeAlbumTitle,
            defaultColor = activeAlbumColor
        )
        LaunchedEffect(albumTracks, activeAlbumUri) {
            if (!albumTracks.isNullOrEmpty()) {
                playerListener?.onListRendered(albumTracks.map { it.uri })
            }
        }
        EncoreAlbumScreen(
            albumTitle = albumDetail?.title?.takeIf { it.isNotBlank() } ?: activeAlbumTitle,
            artistName = albumDetail?.artists?.takeIf { it.isNotBlank() } ?: activeAlbumArtist,
            releaseYear = albumDetail?.year ?: activeAlbumYear,
            releaseDate = albumDetail?.releaseDate ?: activeAlbumReleaseDate,
            coverColor = albumDetail?.colorHex?.let { parseHexColor(it) } ?: albumDominantColor,
            tracks = albumTracks ?: emptyList(),
            copyrightNotice = albumDetail?.copyright.orEmpty(),
            phonographicNotice = albumDetail?.phonographic.orEmpty(),
            currentTrackTitle = currentTrackTitle,
            currentTrackUri = currentTrackUri,
            isPlaying = isPlaying,
            contextUri = activeAlbumUri,
            currentContextUri = currentContextUri,
            isLoading = albumLoading,
            loadFailed = albumFailed,
            hasMore = albumHasMore,
            loadingMore = albumLoadingMore,
            onLoadMore = { onLoadMoreAlbumTracks?.invoke() },
            onRetry = { onRetryAlbum?.invoke() },
            coverUrl = activeAlbumCoverUrl ?: albumDetail?.imageUrl?.takeIf { it.isNotBlank() },
            artistImageUrl = albumDetail?.artistImageUrl?.takeIf { it.isNotBlank() },
            moreByArtist = remember(albumDetail) {
                albumDetail?.moreByArtist?.map { it.toArtistRelease() }.orEmpty()
            },
            onBackClick = handleBack,
            onPlayPauseClick = {
                val first = albumTracks.orEmpty().firstOrNull { it.uri.isNotEmpty() }
                if (!isPlaying && first != null && activeAlbumUri.startsWith("spotify:album:") && playerListener != null) {
                    onPlaybackOrigin(PlaybackOrigin(ShellScreen.ALBUM, activeAlbumTitle))
                    if (shuffleMode == ShuffleMode.SHUFFLE) {
                        playerListener.onShufflePlay(activeAlbumUri, first.uri)
                    } else {
                        playerListener.onPlayTrack(first.uri, activeAlbumUri, 0)
                    }
                } else {
                    handlePlayPause()
                }
            },
            onTrackSelect = { track ->
                if (!offlineBlocked()) {
                    onPlaybackOrigin(PlaybackOrigin(ShellScreen.ALBUM, activeAlbumTitle))
                    if (playerListener != null) {
                        if (track.uri.isNotEmpty()) {
                            val index = albumTracks.orEmpty().indexOfFirst { it.uri == track.uri }
                            if (index >= 0 && activeAlbumUri.startsWith("spotify:album:")) {
                                playerListener.onPlayTrack(track.uri, activeAlbumUri, index)
                            } else {
                                playerListener.onPlayUri(track.uri)
                            }
                        } else {
                            playerListener.onTrackSelect(track.title, track.artist)
                        }
                    }
                }
            },
            onTrackOptionsClick = handleTrackOptions,
            onTrackLikeToggle = { onTrackLikeToggle?.invoke(it) },
            onTrackLikeLongPress = { onTrackLikeLongPress?.invoke(it) },
            onTrackAddToQueue = onTrackAddToQueue,
            onAlbumOptionsClick = onAlbumOptions,
            isSaved = albumSaved,
            onLikeToggle = onAlbumLikeToggle,
            onArtistClick = { artist -> openArtist(artist, albumDetail?.artistUri.orEmpty()) },
            onAlbumClick = { release -> openAlbum(release.title, activeAlbumArtist, release.uri) }
        )
    }
}

@Composable
internal fun ShellSearchPane(
    searchResults: List<TrackItem>?,
    searchData: SearchResults?,
    searchRecent: List<SearchHistoryItem>,
    searchSuggestions: List<TrackItem>,
    searchSuggestionHits: List<SearchHit>,
    searchLoading: Boolean,
    searchFailed: Boolean,
    searchSavedOverrides: Map<String, Boolean>,
    browseCategories: List<BrowseCard>?,
    userDisplayName: String,
    userAvatarUrl: String,
    userColorHex: String = "",
    currentTrackTitle: String,
    currentTrackUri: String,
    isPlaying: Boolean,
    searchFieldFocusRequester: FocusRequester,
    initialQuery: String,
    playerListener: ComposePlayerListener?,
    onSearchQueryChange: ((String) -> Unit)?,
    onSearchSubmit: ((String) -> Unit)?,
    onRetrySearch: () -> Unit,
    onClearRecentSearches: () -> Unit,
    onRemoveRecentSearch: (SearchHistoryItem) -> Unit,
    onPromoteRecentSearch: (SearchHistoryItem) -> Unit,
    onRecordRecentSearch: (SearchHit) -> Unit,
    onToggleSaved: (String, Boolean) -> Unit,
    onTrackHeart: ((TrackItem) -> Unit)? = null,
    onTrackHeartLong: ((TrackItem) -> Unit)? = null,
    onLoadSearchSection: (suspend (SearchKind, Int) -> List<SearchHit>)?,
    onCategoryClick: (CategoryCard) -> Unit,
    onAlbumClick: (String, String, String) -> Unit,
    onArtistClick: (String, String) -> Unit,
    onPodcastClick: (String, String) -> Unit,
    onOpenEpisode: (String) -> Unit,
    onOpenShow: (String) -> Unit,
    onOpenPlaylist: (String, String, String?) -> Unit,
    onUserClick: (String, String) -> Unit,
    onTrackSelect: (TrackItem) -> Unit,
    onTrackOptionsClick: (TrackItem) -> Unit,
    onTrackAddToQueue: ((TrackItem) -> Unit)? = null,
    onProfileClick: () -> Unit,
) {
    EncoreSearchScreen(
        onCategoryClick = onCategoryClick,
        onAlbumClick = onAlbumClick,
        onArtistClick = onArtistClick,
        onPodcastClick = onPodcastClick,
        onEpisodeClick = { _, uri -> if (uri.isNotEmpty()) onOpenEpisode(uri) },
        onShowClick = { _, uri -> if (uri.isNotEmpty()) onOpenShow(uri) },
        onUserClick = onUserClick,
        onPlaylistClick = { title, uri -> onOpenPlaylist(title, uri, null) },
        onTrackSelect = onTrackSelect,
        onTrackOptionsClick = onTrackOptionsClick,
        onTrackAddToQueue = onTrackAddToQueue,
        onProfileClick = onProfileClick,
        searchFieldFocusRequester = searchFieldFocusRequester,
        initialQuery = initialQuery,
        searchResults = searchResults,
        searchData = searchData,
        onSearchQueryChange = { query ->
            onSearchQueryChange?.invoke(query) ?: playerListener?.onSearch(query)
        },
        onSearchSubmit = { query -> onSearchSubmit?.invoke(query) },
        recentSearches = searchRecent,
        suggestions = searchSuggestions,
        suggestionHits = searchSuggestionHits,
        loading = searchLoading,
        loadFailed = searchFailed,
        onRetry = onRetrySearch,
        onClearRecent = onClearRecentSearches,
        onRemoveRecent = onRemoveRecentSearch,
        onPromoteRecent = onPromoteRecentSearch,
        onRecordRecent = onRecordRecentSearch,
        onToggleSaved = onToggleSaved,
        onTrackHeart = onTrackHeart,
        onTrackHeartLong = onTrackHeartLong,
        savedOverrides = searchSavedOverrides,
        onLoadSection = onLoadSearchSection,
        browseCategories = remember(browseCategories, com.quackify.compose.PodcastOptions.hidden) {
            browseCategories.orEmpty()
                // The music-only switch drops the Podcasts category card
                // from the browse grid, by the title the grid sorts by.
                .filterNot {
                    com.quackify.compose.PodcastOptions.hidden &&
                        it.title.contains("podcast", ignoreCase = true)
                }
                .map { card ->
                    CategoryCard(
                        title = card.title,
                        color = parseHexColor(card.colorHex) ?: getCategoryColor(card.title),
                        uri = card.uri,
                        imageUrl = card.imageUrl.takeIf { it.isNotBlank() },
                        subtitle = card.subtitle
                    )
                }
        },
        userDisplayName = userDisplayName,
        userAvatarUrl = userAvatarUrl,
        userColorHex = userColorHex,
        currentTrackTitle = currentTrackTitle,
        currentTrackUri = currentTrackUri,
        isPlaying = isPlaying
    )
}

@Composable
internal fun ShellArtistPane(
    artistName: String,
    artistAvatarUrl: String?,
    artistUri: String,
    artistDetail: ArtistDetail?,
    artistTracks: List<PopularTrack>?,
    artistReleases: List<ArtistRelease>?,
    artistMonthlyListeners: String?,
    artistLoading: Boolean,
    artistFailed: Boolean,
    onRetryArtist: (() -> Unit)?,
    playerListener: ComposePlayerListener? = null,
    artistFollowed: Boolean?,
    artistBanned: Boolean? = null,
    onArtistUnban: ((String) -> Unit)? = null,
    currentTrackTitle: String,
    currentTrackUri: String,
    isPlaying: Boolean,
    shuffleMode: ShuffleMode = ShuffleMode.OFF,
    currentContextUri: String,
    onBackClick: () -> Unit,
    onPlayPauseClick: () -> Unit,
    onPlayFirst: (() -> Unit)? = null,
    onTrackSelect: (TrackItem) -> Unit,
    onTrackOptionsClick: (TrackItem) -> Unit,
    onTrackLikeToggle: (TrackItem) -> Unit,
    onTrackLikeLongPress: ((TrackItem) -> Unit)? = null,
    onTrackAddToQueue: ((TrackItem) -> Unit)? = null,
    onFollowToggle: (String, Boolean) -> Unit,
    onReleaseClick: (ArtistRelease) -> Unit,
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    onShelfClick: (String, String) -> Unit = { _, _ -> },
    onAboutClick: () -> Unit,
    onDiscographyClick: () -> Unit,
    onOptionsClick: () -> Unit,
    onPlayAllClick: ((Boolean) -> Unit)? = null,
    playAllInProgress: Boolean = false,
) {
    androidx.compose.runtime.key(artistName) {
        EncoreArtistScreen(
            artistName = artistName,
            monthlyListeners = artistMonthlyListeners?.takeIf { it.isNotBlank() }.orEmpty(),
            heroColor = artistDetail?.colorHex?.let { parseHexColor(it) } ?: EncoreColors.Card,
            headerImageUrl = artistDetail?.headerImageUrl?.takeIf { it.isNotBlank() }
                ?: artistDetail?.imageUrl?.takeIf { it.isNotBlank() }
                ?: artistAvatarUrl,
            popularTracks = artistTracks.orEmpty(),
            releases = artistReleases.orEmpty(),
            albums = artistDetail?.albums.orEmpty().map { it.toArtistRelease() },
            singles = artistDetail?.singles.orEmpty().map { it.toArtistRelease() },
            relatedArtists = artistDetail?.relatedArtists.orEmpty(),
            appearsOn = artistDetail?.appearsOn.orEmpty(),
            featuring = artistDetail?.featuring.orEmpty(),
            discoveredOn = artistDetail?.discoveredOn.orEmpty(),
            artistPick = artistDetail?.pinned,
            artistPickComment = artistDetail?.pinnedComment.orEmpty(),
            currentTrackTitle = currentTrackTitle,
            currentTrackUri = currentTrackUri,
            isPlaying = isPlaying,
            shuffleMode = shuffleMode,
            onShuffleToggleClick = playerListener?.let { listener -> { listener.onShuffleToggle() } },
            contextUri = artistUri,
            currentContextUri = currentContextUri,
            biography = artistDetail?.biography.orEmpty(),
            verified = artistDetail?.verified == true,
            followers = artistDetail?.followers ?: 0L,
            worldRank = artistDetail?.worldRank ?: 0,
            topCities = artistDetail?.topCities.orEmpty(),
            gallery = artistDetail?.gallery.orEmpty(),
            isLoading = artistLoading,
            loadFailed = artistFailed,
            onRetry = { onRetryArtist?.invoke() },
            onBackClick = onBackClick,
            onPlayPauseClick = {
                if (!isPlaying && onPlayFirst != null) {
                    onPlayFirst()
                } else {
                    onPlayPauseClick()
                }
            },
            onTrackSelect = onTrackSelect,
            onTrackOptionsClick = onTrackOptionsClick,
            onTrackLikeToggle = onTrackLikeToggle,
            onTrackLikeLongPress = onTrackLikeLongPress,
            onTrackAddToQueue = onTrackAddToQueue,
            onArtistOptionsClick = onOptionsClick,
            isFollowing = artistFollowed == true,
            isBanned = artistBanned == true,
            onUnbanClick = {
                if (artistUri.startsWith("spotify:artist:")) onArtistUnban?.invoke(artistUri)
            },
            onFollowToggle = { follow ->
                if (artistUri.startsWith("spotify:artist:")) {
                    onFollowToggle(artistUri, follow)
                }
            },
            onReleaseClick = onReleaseClick,
            onArtistClick = onArtistClick,
            onShelfClick = onShelfClick,
            onAboutClick = onAboutClick,
            onDiscographyClick = onDiscographyClick,
            onPlayAllClick = { newestFirst ->
                onPlayAllClick?.invoke(newestFirst)
            },
            playAllInProgress = playAllInProgress
        )
    }
}

@Composable
internal fun ShellHomePane(
    quickAccessItems: List<QuickAccessItem>?,
    recommendations: List<RecommendationCard>?,
    shelves: List<HomeShelf>?,
    chips: List<HomeChip>,
    selectedFacet: String,
    greeting: String,
    loading: Boolean,
    libraryItems: List<LibraryItem>?,
    notifications: List<EncoreNotification>,
    userDisplayName: String,
    userAvatarUrl: String,
    userColorHex: String = "",
    arrangeMode: Boolean = false,
    onArrangeModeChange: (Boolean) -> Unit = {},
    onFacetSelected: (String) -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenProfile: () -> Unit,
    onArtistClick: (String, String) -> Unit,
    onCoverResolved: (String?) -> Unit,
    onPlayTrackShortcut: (String, String) -> Unit,
    onOpenAlbum: (String, String, String) -> Unit,
    onOpenShow: (String) -> Unit,
    onOpenEpisode: (String) -> Unit,
    onOpenPlaylist: (String, String, String?) -> Unit,
    listState: LazyListState = rememberLazyListState(),
) {
    EncoreHomeScreen(
        onPlaylistClick = { playlist, uri ->
            val foundItem = quickAccessItems?.find { it.uri == uri || it.title == playlist }
            val foundRec = recommendations?.find { it.uri == uri || it.title == playlist }
            val foundLib = libraryItems?.find { it.uri == uri || it.title == playlist }
            onCoverResolved(foundItem?.imageUrl ?: foundRec?.imageUrl ?: foundLib?.imageUrl)
            if (uri.startsWith("spotify:album:")) {
                onOpenAlbum(playlist, "", uri)
            } else if (uri.startsWith("spotify:show:")) {
                onOpenShow(uri)
            } else if (uri.startsWith("spotify:episode:")) {
                onOpenEpisode(uri)
            } else if (uri.startsWith("spotify:artist:")) {
                onArtistClick(foundItem?.title ?: playlist, uri)
            } else if (uri.startsWith("spotify:track:")) {
                onPlayTrackShortcut(uri, foundItem?.title ?: playlist)
            } else {
                onOpenPlaylist(playlist, uri, foundItem?.imageUrl ?: foundRec?.imageUrl ?: foundLib?.imageUrl)
            }
        },
        onProfileClick = onOpenProfile,
        onNotificationsClick = onOpenNotifications,
        onHistoryClick = onOpenHistory,
        onSettingsClick = onOpenSettings,
        quickAccessItems = quickAccessItems,
        recommendations = recommendations,
        shelves = shelves,
        loading = loading,
        chips = chips,
        selectedFacet = selectedFacet,
        onFacetSelected = onFacetSelected,
        greeting = greeting,
        whatsNewCount = notifications.count { it.isNew },
        onArtistClick = onArtistClick,
        userDisplayName = userDisplayName,
        userAvatarUrl = userAvatarUrl,
        userColorHex = userColorHex,
        arrangeMode = arrangeMode,
        onArrangeModeChange = onArrangeModeChange,
        listState = listState
    )
}

@Composable
internal fun ShellPlaylistPane(
    activePlaylistTitle: String,
    activePlaylistUri: String,
    activePlaylistCoverUrl: String?,
    playlistDetail: CollectionDetail?,
    playlistTracks: List<TrackItem>?,
    playlistLoading: Boolean,
    playlistHasMore: Boolean,
    playlistLoadingMore: Boolean,
    onLoadMorePlaylistTracks: (() -> Unit)?,
    playlistLoadFailed: Boolean,
    onRetryPlaylist: (() -> Unit)?,
    currentTrackTitle: String,
    currentTrackUri: String,
    isPlaying: Boolean,
    shuffleMode: ShuffleMode = ShuffleMode.OFF,
    currentContextUri: String,
    userDisplayName: String,
    playerListener: ComposePlayerListener?,
    playlistSaved: Boolean?,
    playlistMembers: List<PlaylistMember> = emptyList(),
    onOpenContributors: (() -> Unit)? = null,
    playlistRecommendations: List<TrackItem>,
    playlistSuggestions: List<SuggestedPlaylist> = emptyList(),
    onOpenSuggested: ((title: String, uri: String, coverUrl: String?) -> Unit)? = null,
    recommendationsLoading: Boolean,
    onRefreshRecommendations: (() -> Unit)?,
    onAddRecommended: ((TrackItem) -> Unit)?,
    onSavePlaylistOrder: ((String, List<TrackItem>) -> Unit)?,
    onEditPlaylistDetails: (suspend (String, String, String, ByteArray?, Boolean) -> Boolean)?,
    onDeletePlaylist: ((String) -> Unit)?,
    onTogglePlaylistSaved: ((String, Boolean) -> Unit)?,
    onTrackLikeToggle: ((TrackItem) -> Unit)? = null,
    onTrackLikeLongPress: ((TrackItem) -> Unit)? = null,
    onTrackAddToQueue: ((TrackItem) -> Unit)? = null,
    handleBack: () -> Unit,
    handleTrackOptions: (TrackItem) -> Unit,
    shareEntity: (String) -> Unit,
    onLocalPlayPause: () -> Unit,
    onLocalTrack: (TrackItem) -> Unit,
    onPlaylistOptions: () -> Unit,
    onEditModeChange: (Boolean) -> Unit = {},
    onChangeTitle: (() -> Unit)? = null,
    onAddTracksClick: (() -> Unit)? = null,
    onEditCoverClick: (() -> Unit)? = null,
    onPlaybackOrigin: (PlaybackOrigin?) -> Unit = {},
    onOfflineBlocked: () -> Unit = {}
) {
    androidx.compose.runtime.key(activePlaylistUri.ifEmpty { activePlaylistTitle }) {
        val offlineState = rememberIsOffline()
        val gateContext = LocalContext.current
        var sortedOrder by remember { mutableStateOf<List<TrackItem>>(emptyList()) }
        val renderedTracks = sortedOrder.ifEmpty { playlistTracks.orEmpty() }
        // the play queue follows the order the screen renders, sort included
        LaunchedEffect(renderedTracks, activePlaylistUri) {
            if (renderedTracks.isNotEmpty()) {
                playerListener?.onListRendered(renderedTracks.map { it.uri })
            }
        }
        val resolvedPlaylistCover = activePlaylistCoverUrl ?: playlistTracks?.firstOrNull { !it.imageUrl.isNullOrBlank() }?.imageUrl
        val playlistTotal = playlistDetail?.total ?: 0
        val playlistDurations = remember(playlistTracks) {
            playlistTracks.orEmpty().map { it.durationMs }
        }
        val playlistDurationMs = remember(playlistDurations, playlistTotal) {
            collectionDuration(playlistDurations, playlistTotal)
        }
        val playlistDurationIsEstimate = remember(playlistDurations, playlistTotal) {
            collectionDurationIsEstimate(playlistDurations, playlistTotal)
        }
        val playlistDominantColor by rememberDominantColor(
            imageUrl = resolvedPlaylistCover,
            fallbackSeed = activePlaylistTitle,
            defaultColor = Color(0xFF144D3F)
        )
        EncorePlaylistScreen(
            sortKey = activePlaylistUri,
            onSortedOrderChange = { sortedOrder = it },
            title = playlistDetail?.title?.takeIf { it.isNotBlank() } ?: activePlaylistTitle,
            description = playlistDetail?.description.orEmpty(),
            creator = playlistDetail?.creator?.takeIf { it.isNotBlank() } ?: if (activePlaylistUri.startsWith("quackify:local:playlist:") || activePlaylistUri.isEmpty()) userDisplayName else "",
            creatorAvatarUrl = playlistDetail?.creatorAvatarUrl.orEmpty(),
            saveCount = playlistDetail?.saveCount.orEmpty(),
            isPrivate = playlistDetail?.isPrivate == true,
            totalDurationMs = playlistDurationMs,
            totalIsEstimate = playlistDurationIsEstimate,
            tracks = playlistTracks ?: emptyList(),
            loading = playlistLoading,
            hasMore = playlistHasMore,
            loadingMore = playlistLoadingMore,
            onLoadMore = { onLoadMorePlaylistTracks?.invoke() },
            loadFailed = playlistLoadFailed,
            onRetry = { onRetryPlaylist?.invoke() },
            currentTrackTitle = currentTrackTitle,
            currentTrackUri = currentTrackUri,
            isPlaying = isPlaying,
            shuffleMode = shuffleMode,
            onShuffleToggleClick = playerListener?.let { listener -> { listener.onShuffleToggle() } },
            contextUri = activePlaylistUri,
            currentContextUri = currentContextUri,
            headerColor = playlistDetail?.colorHex?.let { parseHexColor(it) } ?: playlistDominantColor,
            coverUrl = activePlaylistCoverUrl
                ?: playlistDetail?.imageUrl?.takeIf { it.isNotBlank() }
                ?: playlistTracks?.firstOrNull { !it.imageUrl.isNullOrBlank() }?.imageUrl,
            contributors = playlistMembers,
            // The contributors sheet loads its members from the playlist-permission
            // API, so it only makes sense for real Spotify playlists — local ones
            // keep a static author row instead of a dead tap.
            onContributorsClick = if (activePlaylistUri.startsWith("spotify:playlist:")) {
                { onOpenContributors?.invoke() }
            } else {
                null
            },
            onBackClick = handleBack,
            onPlayPauseClick = {
                if (playerListener != null) {
                    if (activePlaylistUri.isNotEmpty() && !isPlaying) {
                        onPlaybackOrigin(PlaybackOrigin(ShellScreen.PLAYLIST, activePlaylistTitle))
                        val firstTrack = renderedTracks.firstOrNull { it.uri.startsWith("spotify:track:") }
                        if (offlineState.value && (firstTrack == null || !OfflineSongs.has(gateContext, firstTrack.uri))) {
                            onOfflineBlocked()
                        } else if (firstTrack != null &&
                            (activePlaylistUri.startsWith("spotify:playlist:") || isCollectionUri(activePlaylistUri))
                        ) {
                            if (shuffleMode == ShuffleMode.SHUFFLE) {
                                playerListener.onShufflePlay(activePlaylistUri, firstTrack.uri)
                            } else {
                                playerListener.onPlayTrack(firstTrack.uri, activePlaylistUri, 0)
                            }
                        } else {
                            playerListener.onPlayUri(activePlaylistUri)
                        }
                    } else {
                        playerListener.onPlayPause()
                    }
                } else {
                    onPlaybackOrigin(PlaybackOrigin(ShellScreen.PLAYLIST, activePlaylistTitle))
                    onLocalPlayPause()
                }
            },
            onTrackSelect = { track ->
                if (playerListener != null && offlineState.value && !OfflineSongs.has(gateContext, track.uri)) {
                    onOfflineBlocked()
                } else {
                    onPlaybackOrigin(PlaybackOrigin(ShellScreen.PLAYLIST, activePlaylistTitle))
                    if (playerListener != null) {
                        if (track.uri.isNotEmpty()) {
                            val index = renderedTracks.indexOfFirst { it.uri == track.uri }
                            if (index >= 0 &&
                                (activePlaylistUri.startsWith("spotify:playlist:") || isCollectionUri(activePlaylistUri))
                            ) {
                                playerListener.onPlayTrack(track.uri, activePlaylistUri, index)
                            } else {
                                playerListener.onPlayUri(track.uri)
                            }
                        } else {
                            playerListener.onTrackSelect(track.title, track.artist)
                        }
                    } else {
                        onLocalTrack(track)
                    }
                }
            },
            onTrackOptionsClick = handleTrackOptions,
            onTrackLikeToggle = { onTrackLikeToggle?.invoke(it) },
            onTrackLikeLongPress = { onTrackLikeLongPress?.invoke(it) },
            onTrackAddToQueue = onTrackAddToQueue,
            onPlaylistOptionsClick = onPlaylistOptions,
            onShareClick = {
                if (activePlaylistUri.isNotEmpty()) shareEntity(activePlaylistUri)
            },
            isSaved = playlistSaved,
            onSaveToggle = {
                if (activePlaylistUri.startsWith("spotify:playlist:") && activePlaylistUri.isNotEmpty()) {
                    onTogglePlaylistSaved?.invoke(activePlaylistUri, !(playlistSaved ?: false))
                }
            },
            recommendedTracks = playlistRecommendations,
            recommendationsLoading = recommendationsLoading,
            onRecommendRefresh = { onRefreshRecommendations?.invoke() },
            onAddRecommended = { track -> onAddRecommended?.invoke(track) },
            suggestedPlaylists = playlistSuggestions,
            onOpenSuggested = onOpenSuggested,
            madeFor = playlistDetail?.madeFor,
            onChangeTitle = onChangeTitle,
            onAddTracksClick = onAddTracksClick,
            onEditCoverClick = onEditCoverClick,
            onEditModeChange = onEditModeChange,
            onSaveOrder = { order -> onSavePlaylistOrder?.invoke(activePlaylistUri, order) },
            onEditDetails = { name, description, cover, clearCover ->
                onEditPlaylistDetails?.invoke(activePlaylistUri, name, description, cover, clearCover)
            },
            onDeletePlaylist = { onDeletePlaylist?.invoke(activePlaylistUri) },
            isEditable = playlistDetail?.editable == true,
            canAddTracks = playlistDetail?.editable == true || activePlaylistUri.startsWith("spotify:collection:")
        )
    }
}

@Composable
internal fun ShellHistoryPane(
    onBackClick: () -> Unit,
    onTrackSelect: (TrackItem) -> Unit,
    onTrackOptionsClick: (TrackItem) -> Unit,
    onTrackAddToQueue: (TrackItem) -> Unit = {},
    todayTracks: List<TrackItem>,
    yesterdayTracks: List<TrackItem>,
    earlierTracks: List<TrackItem>,
    stats: HistoryStats? = null,
    loading: Boolean,
    currentTrackTitle: String,
    currentTrackUri: String,
    isPlaying: Boolean,
    onClearHistory: (() -> Unit)? = null,
    recentlyPlayed: List<RecentItem> = emptyList(),
    recentlyPlayedLoading: Boolean = false,
    recentlyPlayedFailed: Boolean = false,
    onLoadRecentlyPlayed: (() -> Unit)? = null,
    onRecentlyPlayedSelect: (RecentItem) -> Unit = {}
) {
    HistoryScreen(
        onBackClick = onBackClick,
        onTrackSelect = onTrackSelect,
        onTrackOptionsClick = onTrackOptionsClick,
        onTrackAddToQueue = onTrackAddToQueue,
        todayTracks = todayTracks,
        yesterdayTracks = yesterdayTracks,
        earlierTracks = earlierTracks,
        stats = stats,
        loading = loading,
        currentTrackTitle = currentTrackTitle,
        currentTrackUri = currentTrackUri,
        isPlaying = isPlaying,
        onClearHistory = onClearHistory,
        recentlyPlayed = recentlyPlayed,
        recentlyPlayedLoading = recentlyPlayedLoading,
        recentlyPlayedFailed = recentlyPlayedFailed,
        onLoadRecentlyPlayed = onLoadRecentlyPlayed,
        onRecentlyPlayedSelect = onRecentlyPlayedSelect
    )
}

@Composable
internal fun ShellBrowsePane(
    page: BrowsePage?,
    fallbackTitle: String,
    onBack: () -> Unit,
    onOpenBrowse: (String, String) -> Unit,
    onOpenShow: (String) -> Unit,
    onOpenAlbum: (String, String) -> Unit,
    onOpenPlaylist: (String, String, String?) -> Unit,
    onLoadMore: () -> Unit,
    loadingMore: Boolean = false
) {
    if (page == null) {
        EncoreBrowseScreen(
            title = fallbackTitle,
            subtitle = "",
            colorHex = "",
            sections = emptyList(),
            isLoading = true,
            isLoadingMore = loadingMore,
            hasMore = false,
            onBackClick = onBack,
            onCardClick = { _, _ -> },
            onLoadMore = {}
        )
    } else {
        EncoreBrowseScreen(
            title = page.title.ifBlank { fallbackTitle },
            subtitle = page.subtitle,
            colorHex = page.colorHex,
            sections = page.sections,
            isLoading = false,
            isLoadingMore = loadingMore,
            hasMore = page.nextOffset != null,
            onBackClick = onBack,
            onCardClick = { title, uri ->
                when {
                    uri.startsWith("spotify:show:") -> onOpenShow(uri)
                    uri.startsWith("spotify:page:") -> onOpenBrowse(uri, title)
                    uri.startsWith("spotify:album:") -> onOpenAlbum(title, uri)
                    uri.startsWith("spotify:") -> onOpenPlaylist(title, uri, null)
                    else -> Unit
                }
            },
            onLoadMore = onLoadMore
        )
    }
}

@Composable
internal fun ShellShowPane(
    show: ShowDetail?,
    loading: Boolean,
    retryUri: String,
    isPlaying: Boolean,
    currentTrackTitle: String,
    currentTrackUri: String = "",
    currentContextUri: String = "",
    onBack: () -> Unit,
    onRetry: (String) -> Unit,
    onEpisodeClick: (String) -> Unit,
    onEpisodeMoreClick: ((EpisodeRow) -> Unit)? = null,
    onPlayEpisode: (EpisodeRow) -> Unit = {},
    onPlayPause: () -> Unit,
    onLoadMore: () -> Unit,
    onFollowToggle: () -> Unit = {},
    onMoreClick: (() -> Unit)? = null,
    onRelatedShow: (String) -> Unit = {}
) {
    if (show == null) {
        ShellLoadingState(
            loading = loading,
            onRetry = { onRetry(retryUri) }
        )
    } else {
        EncoreShowScreen(
            showName = show.name,
            publisher = show.publisher,
            description = show.description,
            imageUrl = show.imageUrl.takeIf { it.isNotBlank() },
            headerColor = parseHexColor(show.colorHex) ?: EncoreColors.Card,
            rating = show.rating,
            ratingCount = show.ratingCount,
            topics = show.topics,
            isFollowing = show.saved,
            onFollowToggle = onFollowToggle,
            episodes = show.episodes,
            total = show.total,
            related = show.related,
            isPlaying = isPlaying,
            currentTrackTitle = currentTrackTitle,
            currentTrackUri = currentTrackUri,
            contextUri = show.uri,
            currentContextUri = currentContextUri,
            onEpisodeClick = { episode -> onEpisodeClick(episode.uri) },
            onEpisodeMoreClick = onEpisodeMoreClick,
            onPlayEpisode = onPlayEpisode,
            onBackClick = onBack,
            onPlayPauseClick = {
                val first = show.episodes.firstOrNull()
                if (!isPlaying && first != null) {
                    onEpisodeClick(first.uri)
                } else {
                    onPlayPause()
                }
            },
            onLoadMore = onLoadMore,
            onMoreClick = onMoreClick,
            onRelatedClick = { card -> onRelatedShow(card.uri) }
        )
    }
}

@Composable
internal fun ShellEpisodePane(
    episode: EpisodeDetail?,
    loading: Boolean,
    retryUri: String,
    isPlaying: Boolean,
    isCurrent: Boolean,
    onBack: () -> Unit,
    onRetry: (String) -> Unit,
    onPlayPause: () -> Unit,
    onPlay: () -> Unit = {},
    onChapterClick: ((EpisodeDetail, ChapterSpan) -> Unit)? = null,
    onShowClick: (String) -> Unit
) {
    if (episode == null) {
        ShellLoadingState(
            loading = loading,
            onRetry = { onRetry(retryUri) }
        )
    } else {
        EncoreEpisodeScreen(
            title = episode.title,
            showName = episode.showName,
            description = episode.description,
            imageUrl = episode.imageUrl.takeIf { it.isNotBlank() },
            wideImageUrl = episode.wideImageUrl.takeIf { it.isNotBlank() },
            headerColor = parseHexColor(episode.colorHex) ?: EncoreColors.Card,
            metaLabel = episode.releaseDate,
            durationMs = episode.durationMs,
            positionMs = episode.positionMs,
            isVideo = episode.video,
            chapters = episode.chapters,
            isPlaying = isPlaying,
            isCurrent = isCurrent,
            onBackClick = onBack,
            onPlayPauseClick = onPlayPause,
            onPlayClick = onPlay,
            onChapterClick = onChapterClick?.let { handler -> { chapter -> handler(episode, chapter) } },
            onShowClick = { onShowClick(episode.showUri) }
        )
    }
}

@Composable
internal fun ShellFolderPane(
    items: List<LibraryItem>?,
    loading: Boolean,
    title: String,
    userDisplayName: String,
    userAvatarUrl: String,
    userColorHex: String = "",
    onItemClick: (String, String) -> Unit,
    onItemLongPress: (LibraryItem) -> Unit,
    onFolderClick: (LibraryItem) -> Unit,
    onAlbumClick: (String, String, String) -> Unit = { _, _, _ -> },
    onPodcastClick: (String, String) -> Unit = { _, _ -> },
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    onProfileClick: () -> Unit,
    onPlusClick: () -> Unit = {},
    onSortClick: () -> Unit = {},
    currentSort: LibrarySortOption = LibrarySortOption.RECENTS,
    sortDirection: SortDirection = SortDirection.DESCENDING,
    onBackClick: () -> Unit = {},
    onFolderOptionsClick: () -> Unit = {},
    onPlayClick: () -> Unit = {}
) {
    EncoreLibraryScreen(
        onItemClick = onItemClick,
        onItemLongPress = onItemLongPress,
        onFolderClick = onFolderClick,
        onAlbumClick = onAlbumClick,
        onPodcastClick = onPodcastClick,
        onArtistClick = onArtistClick,
        items = items,
        loading = loading,
        title = title,
        userDisplayName = userDisplayName,
        userAvatarUrl = userAvatarUrl,
        userColorHex = userColorHex,
        onProfileClick = onProfileClick,
        onPlusClick = onPlusClick,
        onSortClick = onSortClick,
        currentSort = currentSort,
        sortDirection = sortDirection,
        isFolder = true,
        onBackClick = onBackClick,
        onFolderOptionsClick = onFolderOptionsClick,
        onPlayClick = onPlayClick
    )
}

@Composable
internal fun ShellPlaylistEditSheets(
    editDraft: PlaylistEditDraft?,
    onEditSave: (suspend (String, String, String, ByteArray?, Boolean) -> Boolean)?,
    onDismissEdit: () -> Unit,
    onDeletePlaylist: (suspend (String) -> Boolean)?,
    onDeleteAsk: (String, String, () -> Unit) -> Unit
) {
    val scope = rememberCoroutineScope()
    val editDeleteTitle = stringResource(R.string.delete_playlist_title)
    val editDeleteSuffix = stringResource(R.string.will_be_deleted_followers_lose_access)
    if (editDraft != null) {
        EditPlaylistSheet(
            isOpen = true,
            initialName = editDraft.name,
            initialDescription = editDraft.description,
            coverUrl = editDraft.coverUrl,
            canRemoveCover = editDraft.canRemoveCover,
            onSave = { name, description, cover, clearCover ->
                val uri = editDraft.uri
                scope.launch {
                    val ok = onEditSave?.invoke(uri, name, description, cover, clearCover) ?: false
                    if (ok) onDismissEdit()
                }
            },
            onDeletePlaylist = {
                onDismissEdit()
                onDeleteAsk(
                    editDeleteTitle,
                    "\"${editDraft.name}\"" + editDeleteSuffix,
                ) { scope.launch { onDeletePlaylist?.invoke(editDraft.uri) } }
            },
            onDismiss = onDismissEdit
        )
    }
}

private enum class AddTracksFilter(val labelRes: Int) {
    SONGS(R.string.songs),
    EPISODES(R.string.episodes),
    RECENT(R.string.recently_played),
    LIKED(R.string.from_your_liked_songs)
}

private enum class AssistedSearchCategory(val labelRes: Int) {
    SONGS(R.string.songs),
    ALBUMS(R.string.albums),
    PLAYLISTS(R.string.playlists),
    ARTISTS(R.string.artists),
    EPISODES(R.string.episodes),
    PODCASTS(R.string.podcasts)
}

@Composable
internal fun ShellAddTracksPane(
    targetTitle: String,
    songs: List<TrackItem>,
    episodes: List<TrackItem>,
    recent: List<TrackItem>,
    liked: List<TrackItem>,
    loading: Boolean,
    onBack: () -> Unit,
    onAdd: suspend (String) -> Boolean,
    searchData: SearchResults? = null,
    searchLoading: Boolean = false,
    onSearchQueryChange: ((String) -> Unit)? = null,
    onOpenAlbum: ((uri: String, title: String, artist: String) -> Unit)? = null,
    onOpenArtist: ((uri: String, name: String) -> Unit)? = null,
    onOpenPlaylist: ((uri: String, title: String) -> Unit)? = null,
    onOpenShow: ((uri: String) -> Unit)? = null,
    onOpenEpisode: ((uri: String) -> Unit)? = null,
) {
    var isSearchMode by remember { mutableStateOf(false) }
    var searchQueryText by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(AddTracksFilter.SONGS) }
    var searchCategory by remember { mutableStateOf<AssistedSearchCategory?>(null) }
    val added = remember { mutableStateListOf<String>() }
    val scope = rememberCoroutineScope()
    val searchFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    BackHandler(enabled = isSearchMode) {
        isSearchMode = false
        searchQueryText = ""
        onSearchQueryChange?.invoke("")
        keyboardController?.hide()
    }

    LaunchedEffect(isSearchMode) {
        if (isSearchMode) {
            searchFocusRequester.requestFocus()
        }
    }

    val defaultItems = when (filter) {
        AddTracksFilter.SONGS -> songs
        AddTracksFilter.EPISODES -> episodes
        AddTracksFilter.RECENT -> recent
        AddTracksFilter.LIKED -> liked
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(EncoreColors.Background)
            .animatedStatusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // TOOLBAR (56.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                EncoreIconButton(
                    iconRes = R.drawable.encore_icon_arrow_left_24,
                    contentDescription = stringResource(R.string.back),
                    onClick = {
                        if (isSearchMode) {
                            isSearchMode = false
                            searchQueryText = ""
                            onSearchQueryChange?.invoke("")
                            keyboardController?.hide()
                        } else {
                            onBack()
                        }
                    },
                    tint = EncoreColors.TextPrimary
                )
                Text(
                    text = if (isSearchMode) "Find" else stringResource(R.string.add_to_this_playlist),
                    style = EncoreTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = EncoreColors.TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 60.dp),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!isSearchMode) {
                // DEFAULT ASSISTED CURATION MODE
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AddTracksFilter.entries.forEach { option ->
                        EncoreChip(
                            text = stringResource(option.labelRes),
                            isSelected = option == filter,
                            onClick = { filter = option }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                when {
                    loading -> TrackListSkeleton(
                        rows = 9,
                        modifier = Modifier.fillMaxSize()
                    )
                    defaultItems.isEmpty() -> Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.nothing_here_yet),
                            color = EncoreColors.TextSecondary
                        )
                    }
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 80.dp)
                    ) {
                        items(defaultItems.distinctBy { it.uri }, key = { it.uri }) { item ->
                            AddTrackRow(
                                item = item,
                                added = item.uri in added,
                                onAdd = {
                                    scope.launch {
                                        if (onAdd(item.uri)) added.add(item.uri)
                                    }
                                }
                            )
                        }
                    }
                }
            } else {
                // SEARCH / FIND MODE
                if (searchQueryText.isBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .imePadding()
                            .animatedNavigationBarsPadding()
                            .padding(bottom = 68.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 32.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.find_titles_you_ll_love),
                                style = EncoreTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 22.sp,
                                    color = EncoreColors.TextPrimary
                                ),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.search_for_anything),
                                style = EncoreTheme.typography.bodyMedium.copy(
                                    color = EncoreColors.TextSecondary,
                                    fontSize = 14.sp
                                ),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    // Category filter chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AssistedSearchCategory.entries.forEach { category ->
                            EncoreChip(
                                text = stringResource(category.labelRes),
                                isSelected = category == searchCategory,
                                onClick = {
                                    searchCategory = if (searchCategory == category) null else category
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    val queryClean = searchQueryText.trim()
                    val cat = searchCategory
                    if (cat == null) {
                        // ALL / MIXED SEARCH RESULTS
                        val remoteTracks = searchData?.tracks ?: emptyList()
                        val remoteAlbums = searchData?.albums ?: emptyList()
                        val remotePlaylists = searchData?.playlists ?: emptyList()
                        val remoteArtists = searchData?.artists ?: emptyList()
                        val remoteEpisodes = searchData?.others?.filter { it.kind == SearchKind.EPISODE } ?: emptyList()
                        val remoteShows = searchData?.others?.filter { it.kind == SearchKind.SHOW } ?: emptyList()

                        val localMatches = (songs + liked + recent)
                            .distinctBy { it.uri }
                            .filter {
                                it.title.contains(queryClean, ignoreCase = true) ||
                                it.artist.contains(queryClean, ignoreCase = true)
                            }
                            .filter { local -> remoteTracks.none { it.uri == local.uri } }

                        val hasAny = remoteTracks.isNotEmpty() || remoteAlbums.isNotEmpty() ||
                            remotePlaylists.isNotEmpty() || remoteArtists.isNotEmpty() ||
                            remoteEpisodes.isNotEmpty() || remoteShows.isNotEmpty() || localMatches.isNotEmpty()

                        if (searchLoading && !hasAny) {
                            TrackListSkeleton(rows = 8, modifier = Modifier.fillMaxSize())
                        } else if (!hasAny) {
                            SearchEmptyState(query = searchQueryText)
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .imePadding(),
                                contentPadding = PaddingValues(bottom = 76.dp)
                            ) {
                                // Interleaved mixed results matching Spotify
                                items(remoteTracks.distinctBy { it.uri }, key = { it.uri }) { hit ->
                                    AssistedSearchTrackHitRow(
                                        hit = hit,
                                        added = hit.uri in added,
                                        onAdd = {
                                            scope.launch {
                                                if (onAdd(hit.uri)) added.add(hit.uri)
                                            }
                                        }
                                    )
                                }
                                items(localMatches.distinctBy { it.uri }, key = { it.uri }) { item ->
                                    AddTrackRow(
                                        item = item,
                                        added = item.uri in added,
                                        onAdd = {
                                            scope.launch {
                                                if (onAdd(item.uri)) added.add(item.uri)
                                            }
                                        }
                                    )
                                }
                                items(remoteAlbums.distinctBy { it.uri }, key = { it.uri }) { hit ->
                                    AssistedSearchNavRow(
                                        title = hit.title,
                                        subtitle = if (hit.subtitle.isNotBlank()) "Album • ${hit.subtitle}" else stringResource(R.string.album),
                                        imageUrl = hit.imageUrl,
                                        isCircular = false,
                                        onClick = { onOpenAlbum?.invoke(hit.uri, hit.title, hit.subtitle) }
                                    )
                                }
                                items(remotePlaylists.distinctBy { it.uri }, key = { it.uri }) { hit ->
                                    AssistedSearchNavRow(
                                        title = hit.title,
                                        subtitle = if (hit.subtitle.isNotBlank()) "Playlist • ${hit.subtitle}" else stringResource(R.string.playlist),
                                        imageUrl = hit.imageUrl,
                                        isCircular = false,
                                        onClick = { onOpenPlaylist?.invoke(hit.uri, hit.title) }
                                    )
                                }
                                items(remoteArtists.distinctBy { it.uri }, key = { it.uri }) { hit ->
                                    AssistedSearchNavRow(
                                        title = hit.title,
                                        subtitle = stringResource(R.string.artist),
                                        imageUrl = hit.imageUrl,
                                        isCircular = true,
                                        onClick = { onOpenArtist?.invoke(hit.uri, hit.title) }
                                    )
                                }
                                items(remoteEpisodes.distinctBy { it.uri }, key = { it.uri }) { hit ->
                                    AssistedSearchTrackHitRow(
                                        hit = hit,
                                        added = hit.uri in added,
                                        onAdd = {
                                            scope.launch {
                                                if (onAdd(hit.uri)) added.add(hit.uri)
                                            }
                                        }
                                    )
                                }
                                items(remoteShows.distinctBy { it.uri }, key = { it.uri }) { hit ->
                                    AssistedSearchNavRow(
                                        title = hit.title,
                                        subtitle = if (hit.subtitle.isNotBlank()) "Podcast • ${hit.subtitle}" else stringResource(R.string.podcast),
                                        imageUrl = hit.imageUrl,
                                        isCircular = false,
                                        onClick = { onOpenShow?.invoke(hit.uri) }
                                    )
                                }
                            }
                        }
                    } else when (cat) {
                        AssistedSearchCategory.SONGS -> {
                            val remoteHits = searchData?.tracks ?: emptyList()
                            val localMatches = (songs + liked + recent)
                                .distinctBy { it.uri }
                                .filter {
                                    it.title.contains(queryClean, ignoreCase = true) ||
                                    it.artist.contains(queryClean, ignoreCase = true)
                                }
                                .filter { local -> remoteHits.none { it.uri == local.uri } }

                            if (searchLoading && remoteHits.isEmpty() && localMatches.isEmpty()) {
                                TrackListSkeleton(rows = 8, modifier = Modifier.fillMaxSize())
                            } else if (remoteHits.isEmpty() && localMatches.isEmpty()) {
                                SearchEmptyState(query = searchQueryText)
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .imePadding(),
                                    contentPadding = PaddingValues(bottom = 76.dp)
                                ) {
                                    items(remoteHits.distinctBy { it.uri }, key = { it.uri }) { hit ->
                                        AssistedSearchTrackHitRow(
                                            hit = hit,
                                            added = hit.uri in added,
                                            onAdd = {
                                                scope.launch {
                                                    if (onAdd(hit.uri)) added.add(hit.uri)
                                                }
                                            }
                                        )
                                    }
                                    items(localMatches.distinctBy { it.uri }, key = { it.uri }) { item ->
                                        AddTrackRow(
                                            item = item,
                                            added = item.uri in added,
                                            onAdd = {
                                                scope.launch {
                                                    if (onAdd(item.uri)) added.add(item.uri)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        AssistedSearchCategory.ALBUMS -> {
                            val albums = searchData?.albums ?: emptyList()
                            if (searchLoading && albums.isEmpty()) {
                                TrackListSkeleton(rows = 8, modifier = Modifier.fillMaxSize())
                            } else if (albums.isEmpty()) {
                                SearchEmptyState(query = searchQueryText)
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .imePadding(),
                                    contentPadding = PaddingValues(bottom = 76.dp)
                                ) {
                                    items(albums.distinctBy { it.uri }, key = { it.uri }) { hit ->
                                        AssistedSearchNavRow(
                                            title = hit.title,
                                            subtitle = if (hit.subtitle.isNotBlank()) "Album • ${hit.subtitle}" else stringResource(R.string.album),
                                            imageUrl = hit.imageUrl,
                                            isCircular = false,
                                            onClick = { onOpenAlbum?.invoke(hit.uri, hit.title, hit.subtitle) }
                                        )
                                    }
                                }
                            }
                        }
                        AssistedSearchCategory.PLAYLISTS -> {
                            val playlists = searchData?.playlists ?: emptyList()
                            if (searchLoading && playlists.isEmpty()) {
                                TrackListSkeleton(rows = 8, modifier = Modifier.fillMaxSize())
                            } else if (playlists.isEmpty()) {
                                SearchEmptyState(query = searchQueryText)
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .imePadding(),
                                    contentPadding = PaddingValues(bottom = 76.dp)
                                ) {
                                    items(playlists.distinctBy { it.uri }, key = { it.uri }) { hit ->
                                        AssistedSearchNavRow(
                                            title = hit.title,
                                            subtitle = if (hit.subtitle.isNotBlank()) "Playlist • ${hit.subtitle}" else stringResource(R.string.playlist),
                                            imageUrl = hit.imageUrl,
                                            isCircular = false,
                                            onClick = { onOpenPlaylist?.invoke(hit.uri, hit.title) }
                                        )
                                    }
                                }
                            }
                        }
                        AssistedSearchCategory.ARTISTS -> {
                            val artists = searchData?.artists ?: emptyList()
                            if (searchLoading && artists.isEmpty()) {
                                TrackListSkeleton(rows = 8, modifier = Modifier.fillMaxSize())
                            } else if (artists.isEmpty()) {
                                SearchEmptyState(query = searchQueryText)
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .imePadding(),
                                    contentPadding = PaddingValues(bottom = 76.dp)
                                ) {
                                    items(artists.distinctBy { it.uri }, key = { it.uri }) { hit ->
                                        AssistedSearchNavRow(
                                            title = hit.title,
                                            subtitle = stringResource(R.string.artist),
                                            imageUrl = hit.imageUrl,
                                            isCircular = true,
                                            onClick = { onOpenArtist?.invoke(hit.uri, hit.title) }
                                        )
                                    }
                                }
                            }
                        }
                        AssistedSearchCategory.EPISODES -> {
                            val remoteEpisodes = searchData?.others?.filter { it.kind == SearchKind.EPISODE } ?: emptyList()
                            val localEpisodes = episodes.filter {
                                it.title.contains(queryClean, ignoreCase = true) ||
                                it.artist.contains(queryClean, ignoreCase = true)
                            }.filter { local -> remoteEpisodes.none { it.uri == local.uri } }

                            if (searchLoading && remoteEpisodes.isEmpty() && localEpisodes.isEmpty()) {
                                TrackListSkeleton(rows = 8, modifier = Modifier.fillMaxSize())
                            } else if (remoteEpisodes.isEmpty() && localEpisodes.isEmpty()) {
                                SearchEmptyState(query = searchQueryText)
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .imePadding(),
                                    contentPadding = PaddingValues(bottom = 76.dp)
                                ) {
                                    items(remoteEpisodes.distinctBy { it.uri }, key = { it.uri }) { hit ->
                                        AssistedSearchTrackHitRow(
                                            hit = hit,
                                            added = hit.uri in added,
                                            onAdd = {
                                                scope.launch {
                                                    if (onAdd(hit.uri)) added.add(hit.uri)
                                                }
                                            }
                                        )
                                    }
                                    items(localEpisodes.distinctBy { it.uri }, key = { it.uri }) { item ->
                                        AddTrackRow(
                                            item = item,
                                            added = item.uri in added,
                                            onAdd = {
                                                scope.launch {
                                                    if (onAdd(item.uri)) added.add(item.uri)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        AssistedSearchCategory.PODCASTS -> {
                            val podcasts = searchData?.others?.filter { it.kind == SearchKind.SHOW } ?: emptyList()
                            if (searchLoading && podcasts.isEmpty()) {
                                TrackListSkeleton(rows = 8, modifier = Modifier.fillMaxSize())
                            } else if (podcasts.isEmpty()) {
                                SearchEmptyState(query = searchQueryText)
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .imePadding(),
                                    contentPadding = PaddingValues(bottom = 76.dp)
                                ) {
                                    items(podcasts.distinctBy { it.uri }, key = { it.uri }) { hit ->
                                        AssistedSearchNavRow(
                                            title = hit.title,
                                            subtitle = if (hit.subtitle.isNotBlank()) "Podcast • ${hit.subtitle}" else stringResource(R.string.podcast),
                                            imageUrl = hit.imageUrl,
                                            isCircular = false,
                                            onClick = { onOpenShow?.invoke(hit.uri) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // FLOATING SEARCH PILL
        if (!isSearchMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .animatedNavigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 12.dp)
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(CircleShape)
                    .encoreCardSurface(CircleShape)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape)
                    .clickable { isSearchMode = true }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.encore_icon_search_24),
                        contentDescription = stringResource(R.string.search),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.what_would_you_like_to_add),
                        style = EncoreTheme.typography.bodyMedium.copy(
                            color = EncoreColors.TextSecondary,
                            fontSize = 14.sp
                        )
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .animatedNavigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 12.dp)
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(CircleShape)
                    .encoreCardSurface(CircleShape)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.encore_icon_search_24),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (searchQueryText.isEmpty()) {
                            Text(
                                text = stringResource(R.string.search),
                                style = EncoreTheme.typography.bodyMedium.copy(
                                    color = EncoreColors.TextSecondary,
                                    fontSize = 15.sp
                                )
                            )
                        }
                        BasicTextField(
                            value = searchQueryText,
                            onValueChange = {
                                searchQueryText = it
                                onSearchQueryChange?.invoke(it)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(searchFocusRequester),
                            textStyle = EncoreTheme.typography.bodyMedium.copy(
                                color = Color.White,
                                fontSize = 15.sp
                            ),
                            cursorBrush = SolidColor(EncoreColors.Green),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                keyboardController?.hide()
                            })
                        )
                    }
                    if (searchQueryText.isNotEmpty()) {
                        Icon(
                            painter = painterResource(id = R.drawable.encore_icon_x_24),
                            contentDescription = stringResource(R.string.clear_search),
                            tint = Color.White,
                            modifier = Modifier
                                .size(20.dp)
                                .clickable {
                                    searchQueryText = ""
                                    onSearchQueryChange?.invoke("")
                                }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchEmptyState(query: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .animatedNavigationBarsPadding()
            .padding(bottom = 68.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 32.dp)
        ) {
            Text(
                text = stringResource(R.string.couldnt_find_query, query),
                style = EncoreTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = EncoreColors.TextPrimary
                ),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.try_searching_again_using_a_different_spelling_o),
                style = EncoreTheme.typography.bodyMedium.copy(
                    color = EncoreColors.TextSecondary,
                    fontSize = 14.sp
                ),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun AssistedSearchTrackHitRow(
    hit: SearchHit,
    added: Boolean,
    onAdd: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(4.dp))
        ) {
            EncoreArtworkImage(
                imageUrl = hit.imageUrl,
                contentDescription = hit.title,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 4.dp
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = hit.title,
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = EncoreColors.TextPrimary
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val sub = if (hit.subtitle.isNotBlank()) "Song • ${hit.subtitle}" else stringResource(R.string.song)
            Text(
                text = sub,
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .border(
                    1.dp,
                    if (added) EncoreColors.Green else Color.White.copy(alpha = 0.35f),
                    CircleShape
                )
                .clickable { if (!added) onAdd() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(id = if (added) R.drawable.encore_icon_check_24 else R.drawable.encore_icon_plus_24),
                contentDescription = if (added) "Added" else stringResource(R.string.add),
                tint = if (added) EncoreColors.Green else Color.White,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun AssistedSearchNavRow(
    title: String,
    subtitle: String,
    imageUrl: String,
    isCircular: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(if (isCircular) CircleShape else RoundedCornerShape(4.dp))
        ) {
            EncoreArtworkImage(
                imageUrl = imageUrl,
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = if (isCircular) 24.dp else 4.dp
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = EncoreColors.TextPrimary
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            painter = painterResource(id = R.drawable.encore_icon_chevron_right_24),
            contentDescription = null,
            tint = EncoreColors.TextSecondary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun AddTrackRow(
    item: TrackItem,
    added: Boolean,
    onAdd: () -> Unit
) {
    val isBanned = com.quackify.compose.bans.ArtistBans.isBanned(item.artistUri)
    // The hide-blocked setting drops the row outright instead of dimming it.
    if (isBanned && com.quackify.compose.bans.ArtistBans.hideBlocked) return@AddTrackRow
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(4.dp))
                .graphicsLayer { alpha = if (isBanned) 0.4f else 1f }
        ) {
            EncoreArtworkImage(
                imageUrl = item.imageUrl,
                contentDescription = item.title,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 4.dp
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.encore_icon_play_16),
                    contentDescription = stringResource(R.string.preview),
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = if (isBanned) EncoreColors.TextSecondary.copy(alpha = 0.55f)
                    else EncoreColors.TextPrimary
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.artist.isNotBlank()) {
                Text(
                    text = item.artist,
                    style = EncoreTheme.typography.bodySmall.copy(
                        color = EncoreColors.TextSecondary.takeIf { !isBanned }
                            ?: EncoreColors.TextSecondary.copy(alpha = 0.55f)
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .border(
                    1.dp,
                    if (added) EncoreColors.Green else Color.White.copy(alpha = 0.35f),
                    CircleShape
                )
                .clickable { if (!added) onAdd() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(id = if (added) R.drawable.encore_icon_check_24 else R.drawable.encore_icon_plus_24),
                contentDescription = if (added) "Added" else stringResource(R.string.add),
                tint = if (added) EncoreColors.Green else Color.White,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
