package com.quackify.compose.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import com.quackify.compose.bans.ArtistBans
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.ThemeOptions
import com.quackify.backend.model.ActivityNotification
import com.quackify.backend.model.AlbumDetail
import com.quackify.backend.model.ArtistDetail
import com.quackify.backend.model.BrowseCard
import com.quackify.backend.model.BrowsePage
import com.quackify.backend.model.CollectionDetail
import com.quackify.backend.model.SuggestedPlaylist
import com.quackify.backend.model.EpisodeDetail
import com.quackify.backend.model.FriendActivityEntry
import com.quackify.backend.model.HomeChip
import com.quackify.backend.model.PlaylistPermissions
import com.quackify.backend.model.RecentItem
import com.quackify.backend.model.RecentItemKind
import com.quackify.backend.model.ProfileTopContent
import com.quackify.backend.model.SearchHit
import com.quackify.backend.model.SearchKind
import com.quackify.backend.model.SearchResults
import com.quackify.backend.model.ShowDetail
import com.quackify.backend.model.UserProfile
import com.quackify.compose.home.HomeShelf
import com.quackify.compose.home.QuickAccessItem
import com.quackify.compose.home.RecommendationCard
import com.quackify.compose.library.EncoreLibraryScreen
import com.quackify.compose.library.LibraryItem
import com.quackify.compose.library.LibraryItemType
import com.quackify.compose.playlist.TrackItem
import com.quackify.compose.screens.ArtistRelease
import com.quackify.compose.screens.CategoryShelf
import com.quackify.compose.screens.EncoreCategoryScreen
import com.quackify.compose.screens.EncoreNotification
import com.quackify.compose.screens.HistoryStats
import com.quackify.compose.screens.LocalFilesScreen
import com.quackify.compose.screens.PopularTrack
import com.quackify.compose.screens.ProfileContextCard
import com.quackify.compose.screens.SettingsLocks
import com.quackify.compose.screens.SettingsSwitches
import com.quackify.compose.screens.getCategoryColor
import com.quackify.compose.screens.toTrackItem
import com.quackify.compose.search.SearchHistoryItem
import com.quackify.compose.sheets.LibrarySortOption
import com.quackify.compose.sheets.SortDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import com.quackify.compose.R
import com.quackify.compose.components.QuackifyToastState
import com.quackify.compose.components.ShuffleMode
import com.quackify.compose.components.matchesCurrentContext

internal class ShellRouteEnv(
    val active: ShellActiveEntity,
    val flags: ShellUiFlags,
    val local: ShellLocalState,
    val navController: ShellNavController,
    val actions: ShellActions,
    val shellScope: CoroutineScope,
    val playbackState: ComposePlaybackState?,
    val progressState: PlaybackProgress? = null,
    val playerListener: ComposePlayerListener?,
    val currentTrackTitle: String,
    val currentArtist: String,
    val isPlaying: Boolean,
    val currentSortOption: LibrarySortOption,
    val currentSortDirection: SortDirection,
    val searchFieldFocusRequester: FocusRequester,
    val userDisplayName: String,
    val userAvatarUrl: String,
    val userColorHex: String,
    val handleBack: () -> Unit,
    val handlePlayPause: () -> Unit,
    val handleTrackPlay: (TrackItem) -> Unit,
    val handleTrackOptions: (TrackItem) -> Unit,
    val handleTrackAddToQueue: (TrackItem) -> Unit,
    val handleOpenSettings: () -> Unit,
    val handleOpenLogcat: () -> Unit,
    val handlePodcastOpen: (String, String) -> Unit,
    val openArtist: (String, String) -> Unit,
    val openAlbum: (String, String, String) -> Unit,
    val openPlaylist: (String, String, String?) -> Unit,
    val openShow: (String) -> Unit,
    val openEpisode: (String) -> Unit,
    val openUserProfile: (String, String) -> Unit,
    val openProfileDrawer: () -> Unit,
    val handleLibraryLongPress: (LibraryItem) -> Unit,
    val handleFolderClick: (LibraryItem) -> Unit,
    val shareEntity: (String) -> Unit,
    val toastState: QuackifyToastState? = null,
)

@Composable
internal fun ShellHomeRoute(
    env: ShellRouteEnv,
    quickAccessItems: List<QuickAccessItem>?,
    recommendations: List<RecommendationCard>?,
    shelves: List<HomeShelf>?,
    chips: List<HomeChip>,
    selectedFacet: String,
    greeting: String,
    loading: Boolean,
    libraryItems: List<LibraryItem>?,
    notifications: List<EncoreNotification>,
    onHomeFacetSelected: (String) -> Unit,
    onOpenHistory: (() -> Unit)?,
) {
    ShellHomePane(
        quickAccessItems = quickAccessItems,
        recommendations = recommendations,
        shelves = shelves,
        chips = chips,
        selectedFacet = selectedFacet,
        greeting = greeting,
        loading = loading,
        libraryItems = libraryItems,
        notifications = notifications,
        userDisplayName = env.userDisplayName,
        userAvatarUrl = env.userAvatarUrl,
        userColorHex = env.userColorHex,
        arrangeMode = env.flags.isHomeArrangeMode,
        onArrangeModeChange = { arrange -> env.flags.isHomeArrangeMode = arrange },
        onFacetSelected = onHomeFacetSelected,
        onOpenNotifications = {
            env.navController.pushCurrentState()
            env.navController.currentScreen = ShellScreen.NOTIFICATIONS
        },
        onOpenHistory = {
            env.navController.pushCurrentState()
            env.navController.currentScreen = ShellScreen.HISTORY
            onOpenHistory?.invoke()
        },
        onOpenSettings = env.handleOpenSettings,
        onOpenProfile = env.openProfileDrawer,
        onArtistClick = env.openArtist,
        onCoverResolved = { cover ->
            env.active.playlistCoverUrl = cover
            env.active.albumCoverUrl = cover
        },
        onPlayTrackShortcut = { uri, title -> env.actions.playUriShortcut(uri, title) },
        onOpenAlbum = env.openAlbum,
        onOpenShow = env.openShow,
        onOpenEpisode = env.openEpisode,
        onOpenPlaylist = env.openPlaylist,
        listState = env.navController.nav.homeListState,
    )
}

@Composable
internal fun ShellSearchRoute(
    env: ShellRouteEnv,
    searchResults: List<TrackItem>?,
    searchData: SearchResults?,
    searchRecent: List<SearchHistoryItem>,
    searchSuggestions: List<TrackItem>,
    searchSuggestionHits: List<SearchHit>,
    searchLoading: Boolean,
    searchFailed: Boolean,
    searchSavedOverrides: Map<String, Boolean>,
    browseCategories: List<BrowseCard>?,
    searchQuery: String,
    onSearchQueryChange: ((String) -> Unit)?,
    onSearchSubmit: ((String) -> Unit)?,
    onRetrySearch: (() -> Unit)?,
    onClearRecentSearches: (() -> Unit)?,
    onRemoveRecentSearch: ((SearchHistoryItem) -> Unit)?,
    onPromoteRecentSearch: ((SearchHistoryItem) -> Unit)?,
    onRecordRecentSearch: ((SearchHit) -> Unit)?,
    onToggleSaved: ((String, Boolean) -> Unit)?,
    onLoadSearchSection: (suspend (SearchKind, Int) -> List<SearchHit>)?,
    onOpenBrowse: ((String) -> Unit)?,
    onOpenCategory: ((String) -> Unit)?,
) {
    ShellSearchPane(
        searchResults = searchResults,
        searchData = searchData,
        searchRecent = searchRecent,
        searchSuggestions = searchSuggestions,
        searchSuggestionHits = searchSuggestionHits,
        searchLoading = searchLoading,
        searchFailed = searchFailed,
        searchSavedOverrides = searchSavedOverrides,
        browseCategories = browseCategories,
        userDisplayName = env.userDisplayName,
        userAvatarUrl = env.userAvatarUrl,
        userColorHex = env.userColorHex,
        currentTrackTitle = env.currentTrackTitle,
        currentTrackUri = env.playbackState?.trackUri.orEmpty(),
        isPlaying = env.isPlaying,
        searchFieldFocusRequester = env.searchFieldFocusRequester,
        initialQuery = searchQuery,
        playerListener = env.playerListener,
        onSearchQueryChange = onSearchQueryChange,
        onSearchSubmit = onSearchSubmit,
        onRetrySearch = { onRetrySearch?.invoke() },
        onClearRecentSearches = { onClearRecentSearches?.invoke() },
        onRemoveRecentSearch = { item -> onRemoveRecentSearch?.invoke(item) },
        onPromoteRecentSearch = { item -> onPromoteRecentSearch?.invoke(item) },
        onRecordRecentSearch = { hit -> onRecordRecentSearch?.invoke(hit) },
        onToggleSaved = { uri, currentlySaved -> onToggleSaved?.invoke(uri, currentlySaved) },
        onTrackHeart = { track -> env.actions.heartTap(track, track.saved == true) },
        onTrackHeartLong = { track -> env.actions.heartLongPress(track) },
        onLoadSearchSection = onLoadSearchSection,
        onCategoryClick = { category ->
            env.navController.pushCurrentState()
            env.active.categoryTitle = category.title
            env.active.categoryUri = category.uri
            env.active.categoryColor = category.color
            if (category.uri.startsWith("spotify:page:")) {
                env.navController.currentScreen = ShellScreen.BROWSE
                onOpenBrowse?.invoke(category.uri)
            } else {
                env.navController.currentScreen = ShellScreen.CATEGORY
                onOpenCategory?.invoke(category.uri)
            }
        },
        onAlbumClick = env.openAlbum,
        onArtistClick = env.openArtist,
        onPodcastClick = env.handlePodcastOpen,
        onOpenEpisode = env.openEpisode,
        onOpenShow = env.openShow,
        onOpenPlaylist = env.openPlaylist,
        onUserClick = env.openUserProfile,
        onTrackSelect = env.handleTrackPlay,
        onTrackOptionsClick = env.handleTrackOptions,
        onTrackAddToQueue = env.handleTrackAddToQueue,
        onProfileClick = env.openProfileDrawer,
    )
}

@Composable
internal fun ShellLibraryRoute(
    env: ShellRouteEnv,
    libraryItems: List<LibraryItem>?,
    libraryLoading: Boolean,
) {
    EncoreLibraryScreen(
        onItemClick = { itemTitle, itemUri ->
            val foundItem = libraryItems?.find { it.uri == itemUri || it.title == itemTitle }
            env.openPlaylist(itemTitle, itemUri, foundItem?.imageUrl)
        },
        onItemLongPress = env.handleLibraryLongPress,
        onFolderClick = env.handleFolderClick,
        onAlbumClick = env.openAlbum,
        onPodcastClick = env.handlePodcastOpen,
        onArtistClick = env.openArtist,
        items = libraryItems,
        loading = libraryLoading,
        userDisplayName = env.userDisplayName,
        userAvatarUrl = env.userAvatarUrl,
        userColorHex = env.userColorHex,
        onProfileClick = env.openProfileDrawer,
        onPlusClick = { env.flags.isCreateSheetOpen = true },
        onSortClick = { env.flags.isSortSheetOpen = true },
        onLocalFilesClick = { env.navController.openLocalFiles() },
        currentSort = env.currentSortOption,
        sortDirection = env.currentSortDirection
    )
}

@Composable
internal fun ShellLocalFilesRoute(env: ShellRouteEnv) {
    LocalFilesScreen(
        onBackClick = env.handleBack,
        playerListener = env.playerListener,
        playbackState = env.playbackState,
        progressState = env.progressState,
    )
}

@Composable
internal fun ShellPlaylistRoute(
    env: ShellRouteEnv,
    playlistDetail: CollectionDetail?,
    playlistTracks: List<TrackItem>?,
    playlistLoading: Boolean,
    playlistHasMore: Boolean,
    playlistLoadingMore: Boolean,
    onLoadMorePlaylistTracks: (() -> Unit)?,
    onRetryPlaylist: (() -> Unit)?,
    playlistSaved: Boolean?,
    playlistRecommendations: List<TrackItem>,
    playlistSuggestions: List<SuggestedPlaylist>,
    recommendationsLoading: Boolean,
    onRefreshRecommendations: (() -> Unit)?,
    onAddRecommended: ((TrackItem) -> Unit)?,
    onSavePlaylistOrder: ((String, List<TrackItem>) -> Unit)?,
    onEditPlaylistDetails: (suspend (String, String, String, ByteArray?, Boolean) -> Boolean)?,
    onDeletePlaylist: (suspend (String) -> Boolean)?,
    onTogglePlaylistSaved: ((String, Boolean) -> Unit)?,
    playlistPermissions: PlaylistPermissions?,
    onLoadPlaylistContributors: (() -> Unit)?,
    onEditPlaylist: ((String) -> Unit)?,
    onAddTracksOpen: (() -> Unit)?,
) {
    val playlistLoadFailed = !playlistLoading && playlistTracks == null
    val context = LocalContext.current
    // The suggested-playlist watchdog: a "You might also like" card is a
    // stranger's shelf, so when the playlist it opens turns out to carry
    // tracks by a banned artist the user hears about it — the dimmed rows
    // alone do not explain why half the list refuses to play. The open
    // leaves its mark in the nav state (see onOpenSuggested below); this
    // consumes it the moment the playlist's own track list lands.
    val bannedInSuggestedLabel = stringResource(R.string.suggested_playlist_banned)
    LaunchedEffect(env.navController.suggestedPlaylistOpening, playlistLoading, playlistTracks) {
        val opened = env.navController.suggestedPlaylistOpening ?: return@LaunchedEffect
        val tracks = playlistTracks ?: return@LaunchedEffect
        if (playlistLoading) return@LaunchedEffect
        if (env.navController.active.playlistUri != opened) return@LaunchedEffect
        env.navController.consumeSuggestedPlaylistOpening(opened)
        val carriesBanned = tracks.any { item ->
            item.artistUris.ifEmpty { listOf(item.artistUri) }.any { ArtistBans.isBanned(it) }
        }
        if (carriesBanned) env.toastState?.show(bannedInSuggestedLabel)
    }
    ShellPlaylistPane(
        activePlaylistTitle = env.active.playlistTitle,
        activePlaylistUri = env.active.playlistUri,
        activePlaylistCoverUrl = env.active.playlistCoverUrl,
        playlistDetail = playlistDetail,
        playlistTracks = playlistTracks,
        playlistLoading = playlistLoading,
        playlistHasMore = playlistHasMore,
        playlistLoadingMore = playlistLoadingMore,
        onLoadMorePlaylistTracks = onLoadMorePlaylistTracks,
        playlistLoadFailed = playlistLoadFailed,
        onRetryPlaylist = onRetryPlaylist,
        currentTrackTitle = env.currentTrackTitle,
        currentTrackUri = env.playbackState?.trackUri.orEmpty(),
        isPlaying = env.isPlaying && matchesCurrentContext(
            env.playbackState?.contextUri.orEmpty(),
            env.active.playlistUri
        ),
        shuffleMode = env.playbackState?.shuffleMode ?: ShuffleMode.OFF,
        currentContextUri = env.playbackState?.contextUri.orEmpty(),
        userDisplayName = env.userDisplayName,
        playerListener = env.playerListener,
        playlistSaved = playlistSaved,
        playlistRecommendations = playlistRecommendations,
        playlistSuggestions = playlistSuggestions,
        onOpenSuggested = { title, uri, coverUrl ->
            // The open goes through the nav controller so it can carry the
            // suggested-open mark the watchdog above reads; a miss falls
            // back to the plain funnel so the failure still speaks.
            if (!env.navController.openPlaylist(title, uri, coverUrl, fromSuggestion = true)) {
                env.openPlaylist(title, uri, coverUrl)
            }
        },
        recommendationsLoading = recommendationsLoading,
        onRefreshRecommendations = onRefreshRecommendations,
        onAddRecommended = onAddRecommended,
        onSavePlaylistOrder = onSavePlaylistOrder,
        onEditPlaylistDetails = onEditPlaylistDetails,
        onDeletePlaylist = { uri ->
            env.shellScope.launch {
                val ok = onDeletePlaylist?.invoke(uri) ?: false
                if (ok) env.handleBack()
            }
        },
        onTogglePlaylistSaved = onTogglePlaylistSaved,
        playlistMembers = playlistPermissions?.members ?: playlistDetail?.members.orEmpty(),
        onOpenContributors = {
            env.flags.isContributorsOpen = true
            onLoadPlaylistContributors?.invoke()
        },
        onTrackLikeToggle = { env.actions.heartTap(it, it.saved == true) },
        onTrackLikeLongPress = { env.actions.heartLongPress(it) },
        onTrackAddToQueue = env.handleTrackAddToQueue,
        handleBack = env.handleBack,
        handleTrackOptions = env.handleTrackOptions,
        shareEntity = env.shareEntity,
        onLocalPlayPause = { env.local.isPlaying = !env.local.isPlaying },
        onLocalTrack = { track -> env.actions.localPlay(track) },
        onPlaylistOptions = { env.flags.isPlaylistOptionsOpen = true },
        onEditModeChange = { isEditing -> env.flags.isPlaylistEditMode = isEditing },
        onChangeTitle = { env.flags.isRenamePlaylistDialogOpen = true },
        onAddTracksClick = {
            env.navController.openAddTracks()
            onAddTracksOpen?.invoke()
        },
        onEditCoverClick = {
            val uri = env.active.playlistUri
            if (uri.startsWith("spotify:playlist:") && playlistDetail?.editable == true) {
                onEditPlaylist?.invoke(uri)
            } else {
                env.flags.isPlaylistOptionsOpen = true
            }
        },
        onPlaybackOrigin = { env.local.playbackOrigin = it },
        onOfflineBlocked = { env.actions.blockedOffline() }
    )
}

@Composable
internal fun ShellAlbumRoute(
    env: ShellRouteEnv,
    albumDetail: AlbumDetail?,
    albumTracks: List<TrackItem>?,
    albumLoading: Boolean,
    albumFailed: Boolean,
    albumHasMore: Boolean,
    albumLoadingMore: Boolean,
    onLoadMoreAlbumTracks: (() -> Unit)?,
    onRetryAlbum: (() -> Unit)?,
    albumSaved: Boolean? = null,
    onAlbumSavedToggle: ((String, Boolean) -> Unit)? = null,
) {
    ShellAlbumPane(
        activeAlbumTitle = env.active.albumTitle,
        activeAlbumArtist = env.active.albumArtist,
        activeAlbumUri = env.active.albumUri,
        activeAlbumCoverUrl = env.active.albumCoverUrl,
        activeAlbumYear = env.active.albumYear,
        activeAlbumReleaseDate = env.active.albumReleaseDate,
        activeAlbumColor = if (ThemeOptions.pureBlack) EncoreColors.PureBlack else env.active.albumColor,
        albumDetail = albumDetail,
        albumTracks = albumTracks,
        albumLoading = albumLoading,
        albumFailed = albumFailed,
        albumHasMore = albumHasMore,
        albumLoadingMore = albumLoadingMore,
        onLoadMoreAlbumTracks = onLoadMoreAlbumTracks,
        onRetryAlbum = onRetryAlbum,
        currentTrackTitle = env.currentTrackTitle,
        currentTrackUri = env.playbackState?.trackUri.orEmpty(),
        isPlaying = env.isPlaying && matchesCurrentContext(
            env.playbackState?.contextUri.orEmpty(),
            env.active.albumUri
        ),
        shuffleMode = env.playbackState?.shuffleMode ?: ShuffleMode.OFF,
        currentContextUri = env.playbackState?.contextUri.orEmpty(),
        playerListener = env.playerListener,
        handleBack = env.handleBack,
        handlePlayPause = env.handlePlayPause,
        handleTrackOptions = env.handleTrackOptions,
        onTrackLikeToggle = { env.actions.heartTap(it, it.saved == true) },
        onTrackLikeLongPress = { env.actions.heartLongPress(it) },
        onTrackAddToQueue = env.handleTrackAddToQueue,
        openArtist = env.openArtist,
        openAlbum = env.openAlbum,
        onAlbumOptions = { env.flags.isAlbumOptionsOpen = true },
        albumSaved = albumSaved == true,
        onAlbumLikeToggle = {
            val uri = env.active.albumUri.ifBlank { albumDetail?.uri.orEmpty() }
            if (uri.startsWith("spotify:album:")) {
                onAlbumSavedToggle?.invoke(uri, albumSaved != true)
            }
        },
        onPlaybackOrigin = { env.local.playbackOrigin = it },
        offlineBlocked = { env.actions.blockedOffline() }
    )
}

@Composable
internal fun ShellArtistRoute(
    env: ShellRouteEnv,
    artistDetail: ArtistDetail?,
    artistTracks: List<PopularTrack>?,
    artistReleases: List<ArtistRelease>?,
    artistMonthlyListeners: String?,
    artistLoading: Boolean,
    artistFailed: Boolean,
    onRetryArtist: (() -> Unit)?,
    artistFollowed: Boolean?,
    artistBanned: Boolean? = null,
    onArtistUnban: ((String) -> Unit)? = null,
    onArtistFollowToggle: ((String, Boolean) -> Unit)?,
    onPlayAll: ((String, Boolean) -> Unit)? = null,
    playAllInProgress: Boolean = false,
) {
    ShellArtistPane(
        artistName = env.active.artistName,
        artistAvatarUrl = env.active.artistAvatarUrl,
        artistUri = env.active.artistUri,
        artistDetail = artistDetail,
        artistTracks = artistTracks,
        artistReleases = artistReleases,
        artistMonthlyListeners = artistMonthlyListeners,
        artistLoading = artistLoading,
        artistFailed = artistFailed,
        onRetryArtist = onRetryArtist,
        playerListener = env.playerListener,
        artistFollowed = artistFollowed,
        artistBanned = artistBanned,
        onArtistUnban = onArtistUnban,
        currentTrackTitle = env.currentTrackTitle,
        currentTrackUri = env.playbackState?.trackUri.orEmpty(),
        isPlaying = env.isPlaying && matchesCurrentContext(
            env.playbackState?.contextUri.orEmpty(),
            env.active.artistUri
        ),
        shuffleMode = env.playbackState?.shuffleMode ?: ShuffleMode.OFF,
        currentContextUri = env.playbackState?.contextUri.orEmpty(),
        onBackClick = env.handleBack,
        onPlayPauseClick = env.handlePlayPause,
        onPlayFirst = {
            val first = artistTracks?.firstOrNull { it.track.uri.isNotEmpty() }?.track
            if (first != null) {
                if (env.playbackState?.shuffleMode == ShuffleMode.SHUFFLE) {
                    env.playerListener?.onShufflePlay(env.active.artistUri, first.uri)
                } else {
                    env.playerListener?.onPlayTrack(first.uri, env.active.artistUri, 0)
                }
            }
        },
        onTrackSelect = env.handleTrackPlay,
        onTrackOptionsClick = env.handleTrackOptions,
        onTrackLikeToggle = { env.actions.heartTap(it, it.saved == true) },
        onTrackLikeLongPress = { env.actions.heartLongPress(it) },
        onTrackAddToQueue = env.handleTrackAddToQueue,
        onFollowToggle = { uri, follow ->
            onArtistFollowToggle?.invoke(uri, follow)
        },
        onReleaseClick = { release ->
            env.openAlbum(release.title, env.active.artistName, release.uri)
        },
        onArtistClick = { name, uri -> env.openArtist(name, uri) },
        onShelfClick = { title, uri ->
            if (uri.startsWith("spotify:album:")) {
                env.openAlbum(title, "", uri)
            } else {
                env.openPlaylist(title, uri, null)
            }
        },
        onAboutClick = { env.flags.isArtistAboutOpen = true },
        onDiscographyClick = { env.flags.isDiscographyOpen = true },
        onOptionsClick = { env.flags.isArtistOptionsOpen = true },
        onPlayAllClick = { newestFirst ->
            if (env.active.artistUri.startsWith("spotify:artist:")) {
                onPlayAll?.invoke(env.active.artistUri, newestFirst)
            }
        },
        playAllInProgress = playAllInProgress
    )
}

@Composable
internal fun ShellCategoryRoute(
    env: ShellRouteEnv,
    categoryShelves: List<CategoryShelf>?,
    homeQuickAccessItems: List<QuickAccessItem>?,
    homeRecommendations: List<RecommendationCard>?,
    libraryItems: List<LibraryItem>?,
) {
    EncoreCategoryScreen(
        categoryTitle = env.active.categoryTitle,
        categoryUri = env.active.categoryUri,
        categoryColor = env.active.categoryColor,
        onBackClick = env.handleBack,
        onPlaylistClick = { title, uri ->
            if (uri.startsWith("spotify:show:")) {
                env.openShow(uri)
                return@EncoreCategoryScreen
            }
            val foundItem = homeQuickAccessItems?.find { it.uri == uri || it.title == title }
            val foundRec = homeRecommendations?.find { it.uri == uri || it.title == title }
            val foundLib = libraryItems?.find { it.uri == uri || it.title == title }
            env.openPlaylist(title, uri, foundItem?.imageUrl ?: foundRec?.imageUrl ?: foundLib?.imageUrl)
        },
        onAlbumClick = { title, artist, uri ->
            env.openAlbum(title, artist, uri)
        },
        onArtistClick = { artist, uri ->
            env.openArtist(artist, uri)
        },
        onSubcategoryClick = { subcategory ->
            env.navController.pushCurrentState()
            env.active.categoryTitle = subcategory
            env.active.categoryUri = ""
            env.active.categoryColor = getCategoryColor(subcategory)
            env.navController.currentScreen = ShellScreen.CATEGORY
        },
        onTrackSelect = env.handleTrackPlay,
        shelves = categoryShelves
    )
}

@Composable
internal fun ShellSettingsRoute(
    env: ShellRouteEnv,
    switches: SettingsSwitches,
    locks: SettingsLocks,
    product: String,
    country: String,
    loading: Boolean,
    onToggleSetting: ((String, Boolean) -> Unit)?,
    onAppIconChange: ((String) -> Unit)?,
    updateChecking: Boolean,
    updateChecked: Boolean,
    updateError: String?,
    updateVersion: String?,
    onCheckUpdates: (() -> Unit)?,
    onLogout: (() -> Unit)?,
    onSpDcSignedIn: (() -> Unit)? = null,
    lastFmSection: (@Composable () -> Unit)? = null,
    systemBarsMode: com.quackify.compose.screens.SystemBarsMode = com.quackify.compose.screens.SystemBarsMode.BOTH,
    onSystemBarsModeChange: ((com.quackify.compose.screens.SystemBarsMode) -> Unit)? = null,
) {
    // The locked stream's failure toast lands the settings screen on More
    // with the stream sources sheet already open; the one-shots clear the
    // moment the settings screen has taken them, so the next visit opens
    // on its own feet.
    val directCategory = env.flags.settingsDirectCategory
    val directStreamSources = env.flags.isStreamSourcesDirectOpen
    LaunchedEffect(directCategory, directStreamSources) {
        if (directCategory != null) env.flags.settingsDirectCategory = null
        if (directStreamSources) env.flags.isStreamSourcesDirectOpen = false
    }
    ShellSettingsPane(
        onBackClick = env.handleBack,
        onLogout = { onLogout?.invoke() },
        onArrangeHomeLayout = { env.navController.openHomeArrange() },
        openCategoryDirect = directCategory,
        openStreamSourcesDirect = directStreamSources,
        switches = switches,
        locks = locks,
        product = product,
        country = country,
        loading = loading,
        onToggleSetting = onToggleSetting,
        onAppIconChange = { onAppIconChange?.invoke(it) },
        onOpenLogcat = env.handleOpenLogcat,
        onSpDcSignedIn = { onSpDcSignedIn?.invoke() },
        updateChecking = updateChecking,
        updateChecked = updateChecked,
        updateError = updateError,
        updateVersion = updateVersion,
        onCheckUpdates = { onCheckUpdates?.invoke() },
        toastState = env.toastState,
        onNoticePreviewChange = { open -> env.flags.isNoticePreviewOpen = open },
        activeStreamKey = env.playbackState?.streamSource.orEmpty(),
        playbackState = env.playbackState,
        progressState = env.progressState,
        lastFmSection = lastFmSection,
        systemBarsMode = systemBarsMode,
        onSystemBarsModeChange = { onSystemBarsModeChange?.invoke(it) },
        onOpenArtist = env.openArtist,
        onBroadcastNameChange = { env.playerListener?.onBroadcastNameChanged() },
    )
}

@Composable
internal fun ShellNotificationsRoute(
    env: ShellRouteEnv,
    notifications: List<EncoreNotification>,
    loading: Boolean,
    loadFailed: Boolean,
    hasMore: Boolean = false,
    loadingMore: Boolean = false,
    onRefresh: (() -> Unit)?,
    onLoadPlaylist: ((String) -> Unit)?,
    onOpenEpisode: ((String) -> Unit)?,
    onPlayAll: (() -> Unit)? = null,
    playAllInProgress: Boolean = false,
    onLoadMore: (() -> Unit)? = null,
    onLeave: (() -> Unit)? = null,
) {
    ShellNotificationsPane(
        onBackClick = env.handleBack,
        notifications = notifications,
        loading = loading,
        loadFailed = loadFailed,
        hasMore = hasMore,
        loadingMore = loadingMore,
        onRetry = { onRefresh?.invoke() },
        onLoadMore = { onLoadMore?.invoke() },
        onLeave = { onLeave?.invoke() },
        onPlay = { item ->
            when {
                item.uri.startsWith("spotify:album:") -> env.openAlbum(item.title, "", item.uri)
                item.uri.startsWith("spotify:episode:") -> {
                    env.navController.pushCurrentState()
                    env.active.episodeUri = item.uri
                    env.navController.currentScreen = ShellScreen.EPISODE
                    onOpenEpisode?.invoke(item.uri)
                }
                item.uri.isNotEmpty() -> {
                    env.navController.pushCurrentState()
                    env.active.playlistTitle = item.title
                    env.active.playlistUri = item.uri
                    env.navController.currentScreen = ShellScreen.PLAYLIST
                    if (onLoadPlaylist != null) onLoadPlaylist?.invoke(item.uri) else env.playerListener?.onLoadPlaylist(item.uri)
                }
            }
        },
        onPlayAll = onPlayAll,
        playAllInProgress = playAllInProgress
    )
}

@Composable
internal fun ShellActivityRoute(
    env: ShellRouteEnv,
    notifications: List<ActivityNotification>,
    loading: Boolean,
    loadFailed: Boolean,
    hasMore: Boolean = false,
    loadingMore: Boolean = false,
    onRetry: (() -> Unit)?,
    onLeave: (() -> Unit)?,
    onLoadMore: (() -> Unit)? = null,
    onMarkRead: ((String) -> Unit)? = null,
) {
    ShellActivityPane(
        onBackClick = env.handleBack,
        notifications = notifications,
        loading = loading,
        loadFailed = loadFailed,
        hasMore = hasMore,
        loadingMore = loadingMore,
        onRetry = { onRetry?.invoke() },
        onLoadMore = { onLoadMore?.invoke() },
        onOpenNotification = { item ->
            onMarkRead?.invoke(item.id)
            when {
                item.actionUri.startsWith("spotify:playlist:") ->
                    env.openPlaylist(item.title, item.actionUri, item.entityImageUrl.takeIf { it.isNotBlank() })
                item.actionUri.startsWith("spotify:user:") ->
                    env.openUserProfile(item.actionUri, item.primaryActor.ifBlank { item.title })
                item.actionUri.startsWith("spotify:artist:") ->
                    env.openArtist(item.primaryActor.ifBlank { item.title }, item.actionUri)
                item.actionUri.startsWith("spotify:album:") ->
                    env.openAlbum(item.title, "", item.actionUri)
            }
        },
        onLeave = { onLeave?.invoke() }
    )
}

@Composable
internal fun ShellFriendActivityRoute(
    env: ShellRouteEnv,
    friends: List<FriendActivityEntry>,
    loading: Boolean,
    loadFailed: Boolean,
    onRetry: (() -> Unit)?,
    onSilentRefresh: (() -> Unit)?,
) {
    ShellFriendActivityPane(
        onBackClick = env.handleBack,
        friends = friends,
        loading = loading,
        loadFailed = loadFailed,
        onRetry = { onRetry?.invoke() },
        onSilentRefresh = { onSilentRefresh?.invoke() },
        onOpenFriend = { friend ->
            when {
                friend.trackUri.startsWith("spotify:episode:") ->
                    env.openEpisode(friend.trackUri)
                friend.albumUri.startsWith("spotify:album:") ->
                    env.openAlbum(friend.albumName.ifBlank { friend.trackName }, friend.artistLine, friend.albumUri)
                friend.primaryArtistUri.startsWith("spotify:artist:") ->
                    env.openArtist(friend.primaryArtistName.ifBlank { friend.artistLine }, friend.primaryArtistUri)
            }
        },
        onOpenFriendProfile = { friend ->
            env.openUserProfile(friend.userUri, friend.userName)
        }
    )
}

@Composable
internal fun ShellHistoryRoute(
    env: ShellRouteEnv,
    todayTracks: List<TrackItem>,
    yesterdayTracks: List<TrackItem>,
    earlierTracks: List<TrackItem>,
    stats: HistoryStats?,
    loading: Boolean,
    onClearHistory: (() -> Unit)? = null,
    recentlyPlayed: List<RecentItem> = emptyList(),
    recentlyPlayedLoading: Boolean = false,
    recentlyPlayedFailed: Boolean = false,
    onLoadRecentlyPlayed: (() -> Unit)? = null,
) {
    ShellHistoryPane(
        onBackClick = env.handleBack,
        onTrackSelect = { track -> env.actions.onTrackPlay(track) },
        onTrackOptionsClick = { track -> env.actions.openTrackOptions(track) },
        onTrackAddToQueue = env.handleTrackAddToQueue,
        todayTracks = todayTracks,
        yesterdayTracks = yesterdayTracks,
        earlierTracks = earlierTracks,
        stats = stats,
        loading = loading,
        currentTrackTitle = env.currentTrackTitle,
        currentTrackUri = env.playbackState?.trackUri.orEmpty(),
        isPlaying = env.isPlaying,
        onClearHistory = onClearHistory,
        recentlyPlayed = recentlyPlayed,
        recentlyPlayedLoading = recentlyPlayedLoading,
        recentlyPlayedFailed = recentlyPlayedFailed,
        onLoadRecentlyPlayed = onLoadRecentlyPlayed,
        onRecentlyPlayedSelect = { item ->
            when (item.kind) {
                RecentItemKind.TRACK -> env.actions.onTrackPlay(item.toTrackItem())
                RecentItemKind.PLAYLIST -> env.openPlaylist(item.title, item.uri, item.imageUrl.takeIf { it.isNotBlank() })
                RecentItemKind.ARTIST -> env.openArtist(item.title, item.uri)
            }
        }
    )
}

private fun RecentItem.toTrackItem(): TrackItem = TrackItem(
    title = title,
    artist = subtitle,
    uri = uri,
    imageUrl = imageUrl.takeIf { it.isNotBlank() },
    albumUri = albumUri,
    artistUri = artistUris.firstOrNull().orEmpty(),
    artistUris = artistUris,
    isExplicit = explicit,
    durationMs = durationMs,
)

@Composable
internal fun ShellAddTracksRoute(
    env: ShellRouteEnv,
    songs: List<TrackItem>,
    episodes: List<TrackItem>,
    recent: List<TrackItem>,
    liked: List<TrackItem>,
    loading: Boolean,
    onAddTrack: (suspend (String) -> Boolean)?,
    searchData: SearchResults? = null,
    searchLoading: Boolean = false,
    onSearchQueryChange: ((String) -> Unit)? = null,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    ShellAddTracksPane(
        targetTitle = env.active.playlistTitle,
        songs = songs,
        episodes = episodes,
        recent = recent,
        liked = liked,
        loading = loading,
        onBack = env.handleBack,
        onAdd = { uri -> onAddTrack?.invoke(uri) ?: false },
        searchData = searchData,
        searchLoading = searchLoading,
        onSearchQueryChange = onSearchQueryChange,
        onOpenAlbum = { uri, title, artist -> env.openAlbum(title, artist, uri) },
        onOpenArtist = { uri, name -> env.openArtist(name, uri) },
        onOpenPlaylist = { uri, title -> env.openPlaylist(title, uri, null) },
        onOpenShow = { uri -> env.navController.openShow(uri) },
        onOpenEpisode = { uri -> env.navController.openEpisode(uri) },
    )
}

@Composable
internal fun ShellBrowseRoute(
    env: ShellRouteEnv,
    page: BrowsePage?,
    onOpenBrowse: ((String) -> Unit)?,
    onOpenShow: ((String) -> Unit)?,
    onLoadMore: (() -> Unit)?,
    loadingMore: Boolean = false,
) {
    ShellBrowsePane(
        page = page,
        fallbackTitle = env.active.categoryTitle,
        onBack = env.handleBack,
        onOpenBrowse = { uri, title ->
            env.active.categoryTitle = title
            onOpenBrowse?.invoke(uri)
        },
        onOpenShow = { uri -> onOpenShow?.invoke(uri) },
        onOpenAlbum = { title, uri -> env.openAlbum(title, "", uri) },
        onOpenPlaylist = env.openPlaylist,
        onLoadMore = { onLoadMore?.invoke() },
        loadingMore = loadingMore
    )
}

@Composable
internal fun ShellShowRoute(
    env: ShellRouteEnv,
    show: ShowDetail?,
    loading: Boolean,
    onOpenShow: ((String) -> Unit)?,
    onLoadMore: (() -> Unit)?,
    onShowFollowToggle: ((String, Boolean) -> Unit)? = null,
) {
    ShellShowPane(
        show = show,
        loading = loading,
        retryUri = env.active.showUri,
        isPlaying = env.isPlaying && matchesCurrentContext(
            env.playbackState?.contextUri.orEmpty(),
            env.active.showUri
        ),
        currentTrackTitle = env.currentTrackTitle,
        currentTrackUri = env.playbackState?.trackUri.orEmpty(),
        currentContextUri = env.playbackState?.contextUri.orEmpty(),
        onBack = env.handleBack,
        onRetry = { uri -> onOpenShow?.invoke(uri) },
        onEpisodeClick = env.openEpisode,
        onEpisodeMoreClick = { episode ->
            env.local.libraryItemOptions = com.quackify.compose.sheets.EntityOptions(
                title = episode.title,
                subtitle = episode.showName,
                imageUrl = episode.wideImageUrl.ifBlank { episode.imageUrl }.takeIf { it.isNotBlank() },
                uri = episode.uri,
            )
            env.flags.isEpisodeOptionsOpen = true
        },
        onPlayEpisode = { episode ->
            // The context must be the show this screen is showing, not
            // whichever one the nav state last recorded: a stale one makes
            // the server resolve the row against the wrong show and a
            // different episode starts.
            val showUri = show?.uri?.takeIf { it.isNotBlank() } ?: env.active.showUri
            env.playerListener?.onPlayEpisode(episode.uri, showUri, episode.video)
        },
        onPlayPause = env.handlePlayPause,
        onLoadMore = { onLoadMore?.invoke() },
        onFollowToggle = {
            val uri = show?.uri.orEmpty().ifBlank { env.active.showUri }
            if (uri.startsWith("spotify:show:")) {
                onShowFollowToggle?.invoke(uri, show?.saved != true)
            }
        },
        onMoreClick = { env.flags.isShowOptionsOpen = true },
        onRelatedShow = { uri -> onOpenShow?.invoke(uri) }
    )
}

@Composable
internal fun ShellEpisodeRoute(
    env: ShellRouteEnv,
    episode: EpisodeDetail?,
    loading: Boolean,
    onOpenEpisode: ((String) -> Unit)?,
) {
    ShellEpisodePane(
        episode = episode,
        loading = loading,
        retryUri = env.active.episodeUri,
        isPlaying = env.isPlaying,
        isCurrent = env.playbackState?.trackUri == env.active.episodeUri,
        onBack = env.handleBack,
        onRetry = { uri -> onOpenEpisode?.invoke(uri) },
        onPlayPause = env.handlePlayPause,
        onPlay = {
            val current = episode
            if (current != null) {
                env.playerListener?.onPlayEpisode(current.uri, current.showUri, current.video)
            }
        },
        onChapterClick = { current, chapter ->
            // Tapping a chapter starts the episode inside it when it is not
            // the one playing; when it already is, the tap is just a seek.
            if (env.playbackState?.trackUri == current.uri) {
                env.playerListener?.onSeek(chapter.startMs)
            } else {
                env.playerListener?.onPlayEpisodeAtPosition(
                    current.uri, current.showUri, current.video, chapter.startMs,
                )
            }
        },
        onShowClick = { uri -> env.openShow(uri) }
    )
}

@Composable
internal fun ShellFolderRoute(
    env: ShellRouteEnv,
    items: List<LibraryItem>?,
    loading: Boolean,
    onFolderPlayAll: ((playlists: List<LibraryItem>, title: String) -> Unit)? = null,
) {
    ShellFolderPane(
        items = items,
        loading = loading,
        title = env.active.folderTitle.ifBlank { stringResource(R.string.your_library) },
        userDisplayName = env.userDisplayName,
        userAvatarUrl = env.userAvatarUrl,
        userColorHex = env.userColorHex,
        onItemClick = { itemTitle, itemUri ->
            val foundItem = items?.find { it.uri == itemUri || it.title == itemTitle }
            env.openPlaylist(itemTitle, itemUri, foundItem?.imageUrl)
        },
        onItemLongPress = env.handleLibraryLongPress,
        onFolderClick = env.handleFolderClick,
        onAlbumClick = env.openAlbum,
        onPodcastClick = env.handlePodcastOpen,
        onArtistClick = env.openArtist,
        onProfileClick = env.openProfileDrawer,
        onPlusClick = { env.flags.isCreateSheetOpen = true },
        onSortClick = { env.flags.isSortSheetOpen = true },
        currentSort = env.currentSortOption,
        sortDirection = env.currentSortDirection,
        onBackClick = { env.handleBack() },
        onFolderOptionsClick = {
            env.local.activeFolderOptionsNested = false
            env.local.activeFolderOptionsItem = LibraryItem(
                title = env.active.folderTitle,
                subtitle = "${items?.size ?: 0} playlists",
                type = LibraryItemType.FOLDER,
                uri = env.active.folderUri
            )
        },
        onPlayClick = {
            val playlists = items.orEmpty()
                .filter { it.type == LibraryItemType.PLAYLIST && it.uri.startsWith("spotify:playlist:") }
            if (playlists.isNotEmpty()) {
                onFolderPlayAll?.invoke(playlists, env.active.folderTitle)
            }
        }
    )
}

@Composable
internal fun ShellProfileRoute(
    env: ShellRouteEnv,
    profile: UserProfile?,
    topContent: ProfileTopContent?,
    topContentUnavailable: Boolean,
    contexts: List<ProfileContextCard>,
    loading: Boolean,
    loadFailed: Boolean,
    isFollowingUser: Boolean = false,
    isFollowBusy: Boolean = false,
    followsYou: Boolean = false,
    onFollowUser: (() -> Unit)? = null,
    onRetry: (() -> Unit)?,
    onLoadProfileFollows: (() -> Unit)?,
    onEditProfile: (() -> Unit)? = null,
) {
    // The edit sheet lives here rather than inside the screen so saving can
    // bounce the whole profile state, the same way the follow button does.
    var editOpen by remember { mutableStateOf(false) }
    if (editOpen && profile?.isCurrentUser == true) {
        com.quackify.compose.sheets.ProfileEditSheet(
            currentName = profile.name,
            currentAvatarUrl = profile.avatarUrl,
            hasAvatar = profile.avatarUrl.isNotBlank(),
            onDismiss = { editOpen = false },
            onSaved = { changed ->
                editOpen = false
                if (changed) onEditProfile?.invoke()
            },
        )
    }
    ShellProfilePane(
        profile = profile,
        topContent = topContent,
        topContentUnavailable = topContentUnavailable,
        contexts = contexts,
        loading = loading,
        loadFailed = loadFailed,
        isFollowingUser = isFollowingUser,
        isFollowBusy = isFollowBusy,
        followsYou = followsYou,
        onFollowUserClick = onFollowUser,
        onEditProfileClick = { editOpen = true },
        onRetry = { onRetry?.invoke() },
        onBack = env.handleBack,
        currentTrackUri = env.playbackState?.trackUri.orEmpty(),
        isPlaying = env.isPlaying,
        onFollowStatsClick = {
            env.flags.isProfileFollowOpen = true
            onLoadProfileFollows?.invoke()
        },
        onArtistClick = env.openArtist,
        onTrackSelect = { track -> env.actions.onTrackPlay(track.toTrackItem()) },
        onTrackOptionsClick = { track -> env.handleTrackOptions(track.toTrackItem()) },
        onTrackAddToQueue = { track -> env.handleTrackAddToQueue(track.toTrackItem()) },
        onContextClick = { card ->
            when {
                card.uri.startsWith("spotify:artist:") -> env.openArtist(card.title, card.uri)
                card.uri.startsWith("spotify:album:") -> env.openAlbum(card.title, "", card.uri)
                card.uri.startsWith("spotify:playlist:") -> env.openPlaylist(card.title, card.uri, card.imageUrl)
            }
        },
        contextsTitle = if (profile?.isCurrentUser == false) stringResource(R.string.public_playlists) else stringResource(R.string.recently_played),
        fallbackName = if (profile?.isCurrentUser == false) profile.name else env.userDisplayName,
        avatarUrl = when {
            profile == null -> env.userAvatarUrl
            profile.isCurrentUser -> profile.avatarUrl.ifBlank { env.userAvatarUrl }
            else -> profile.avatarUrl
        }
    )
}
