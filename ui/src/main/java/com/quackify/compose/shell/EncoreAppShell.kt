package com.quackify.compose.shell

import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.Configuration
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import com.quackify.compose.screens.LocalIsSplitPane
import com.quackify.backend.api.Collection2
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.backend.core.net.Pathfinder
import com.quackify.backend.model.AlbumDetail
import com.quackify.backend.model.ArtistDetail
import com.quackify.backend.model.BrowseCard
import com.quackify.backend.model.BrowsePage
import com.quackify.backend.model.CollectionDetail
import com.quackify.backend.model.Credits
import com.quackify.backend.model.EpisodeDetail
import com.quackify.backend.model.EpisodeComment
import com.quackify.backend.model.RecentItem
import com.quackify.backend.model.HomeChip
import com.quackify.backend.model.PlaylistChoice
import com.quackify.backend.model.PlaylistPermissions
import com.quackify.backend.model.ProfileTopContent
import com.quackify.backend.model.ProfileUser
import com.quackify.backend.model.SuggestedPlaylist
import com.quackify.backend.model.SearchHit
import com.quackify.backend.model.SearchKind
import com.quackify.backend.model.SearchResults
import com.quackify.backend.model.ShowDetail
import com.quackify.backend.model.UserProfile
import com.quackify.compose.R
import com.quackify.compose.components.LocalSheetToastState
import com.quackify.compose.components.QuackifyToastHost
import com.quackify.compose.components.QuackifyToastState
import com.quackify.compose.util.rememberIsOffline
import com.quackify.compose.home.HomeShelf
import com.quackify.compose.home.QuickAccessItem
import com.quackify.compose.home.RecommendationCard
import com.quackify.compose.library.LibraryItem
import com.quackify.compose.library.LibraryItemType
import com.quackify.compose.player.TimeSyncedLyric
import com.quackify.compose.player.TranscriptLine
import com.quackify.compose.playlist.TrackItem
import com.quackify.compose.screens.ArtistRelease
import com.quackify.compose.screens.CategoryShelf
import com.quackify.compose.screens.EncoreNotification
import com.quackify.compose.screens.HistoryStats
import com.quackify.compose.screens.PopularTrack
import com.quackify.compose.screens.ProfileContextCard
import com.quackify.compose.screens.SettingsLocks
import com.quackify.compose.screens.SettingsSwitches
import com.quackify.compose.search.SearchHistoryItem
import com.quackify.compose.theme.EncoreAnimation
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.rememberBottomPadding
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource

private const val SPLIT_PLAYER_MIN_WIDTH_DP = 600

internal const val SPLIT_PLAYER_GAP_FRACTION = 0.009f

private const val SPLIT_PLAYER_CORNER_DP = 14

private const val SPLIT_PLAYER_PANE_WIDTH_DP = 340

private const val SPLIT_PLAYER_MIN_FRACTION = 0.3f

private const val SPLIT_PLAYER_MAX_FRACTION = 0.46f

/**
 * Any landscape window wide enough for two columns can keep the now playing
 * screen docked as a side pane next to the app instead of collapsing it into
 * a mini player; the landscape dual view preference turns that off.
 */
@Composable
internal fun isSplitPlayerLayout(): Boolean {
    val configuration = LocalConfiguration.current
    return configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
        configuration.screenWidthDp >= SPLIT_PLAYER_MIN_WIDTH_DP
}

/**
 * The pane keeps a readable width on phones (where 30% would be too narrow)
 * while staying at 30% on tablets.
 */
@Composable
internal fun splitPlayerWidthFraction(): Float {
    val width = LocalConfiguration.current.screenWidthDp.coerceAtLeast(1)
    return (SPLIT_PLAYER_PANE_WIDTH_DP.toFloat() / width)
        .coerceIn(SPLIT_PLAYER_MIN_FRACTION, SPLIT_PLAYER_MAX_FRACTION)
}

@Composable
internal fun ShellScreenSlot(
    screen: ShellScreen,
    screenKey: String,
    saveableStateHolder: SaveableStateHolder,
    content: @Composable (ShellScreen) -> Unit
) {
    AnimatedContent(
        targetState = screen to screenKey,
        transitionSpec = {
            (
                fadeIn(tween(EncoreAnimation.ScreenEnterDuration, easing = EncoreAnimation.BoxInterpolator)) +
                    slideInVertically(
                        tween(EncoreAnimation.ScreenEnterDuration, easing = EncoreAnimation.BoxInterpolator)
                    ) { it / 32 }
                ) togetherWith fadeOut(tween(EncoreAnimation.ScreenExitDuration))
        },
        label = "ShellScreenTransition"
    ) { (targetScreen, targetKey) ->
        saveableStateHolder.SaveableStateProvider(key = targetKey) {
            content(targetScreen)
        }
    }
}

@Composable
internal fun ShellOverlaySlot(content: @Composable () -> Unit) {
    content()
}


class ShellRouteData(
    val homeQuickAccessItems: List<QuickAccessItem>?,
    val homeRecommendations: List<RecommendationCard>? = null,
    val homeShelves: List<HomeShelf>?,
    val homeChips: List<HomeChip>,
    val homeFacet: String,
    val homeGreeting: String,
    val homeLoading: Boolean,
    val libraryItems: List<LibraryItem>?,
    val notifications: List<EncoreNotification>,
    val onHomeFacetSelected: (String) -> Unit,
    val onOpenHistory: (() -> Unit)? = null,
    val searchResults: List<TrackItem>?,
    val searchData: SearchResults?,
    val searchRecent: List<SearchHistoryItem> = emptyList(),
    val searchSuggestions: List<TrackItem>,
    val searchSuggestionHits: List<SearchHit>,
    val searchLoading: Boolean = false,
    val searchFailed: Boolean,
    val searchSavedOverrides: Map<String, Boolean>,
    val browseCategories: List<BrowseCard>?,
    val searchQuery: String,
    val onSearchQueryChange: ((String) -> Unit)? = null,
    val onRetrySearch: (() -> Unit)?,
    val onClearRecentSearches: (() -> Unit)?,
    val onRemoveRecentSearch: ((SearchHistoryItem) -> Unit)?,
    val onPromoteRecentSearch: ((SearchHistoryItem) -> Unit)?,
    val onRecordRecentSearch: ((SearchHit) -> Unit)?,
    val onToggleSaved: ((uri: String, currentlySaved: Boolean) -> Unit)?,
    val onLoadSearchSection: (suspend (SearchKind, Int) -> List<SearchHit>)?,
    val onOpenBrowse: ((String) -> Unit)?,
    val onOpenCategory: ((String) -> Unit)?,
    val libraryLoading: Boolean,
    val playlistDetail: CollectionDetail?,
    val playlistTracks: List<TrackItem>?,
    val playlistLoading: Boolean,
    val playlistHasMore: Boolean,
    val playlistLoadingMore: Boolean,
    val onLoadMorePlaylistTracks: (() -> Unit)?,
    val onRetryPlaylist: (() -> Unit)?,
    val playlistSaved: Boolean?,
    val playlistRecommendations: List<TrackItem>,
    val playlistSuggestions: List<SuggestedPlaylist>,
    val recommendationsLoading: Boolean,
    val onRefreshRecommendations: (() -> Unit)?,
    val onAddRecommended: ((TrackItem) -> Unit)?,
    val onSavePlaylistOrder: ((String, List<TrackItem>) -> Unit)?,
    val onEditPlaylistDetails: (suspend (uri: String, name: String, description: String, cover: ByteArray?, clearCover: Boolean) -> Boolean)?,
    val onDeletePlaylist: (suspend (uri: String) -> Boolean)?,
    val onTogglePlaylistSaved: ((uri: String, saved: Boolean) -> Unit)?,
    val playlistPermissions: PlaylistPermissions?,
    val onLoadPlaylistContributors: (() -> Unit)?,
    val onEditPlaylist: ((uri: String) -> Unit)?,
    val onAddTracksOpen: (() -> Unit)?,
    val categoryShelves: List<CategoryShelf>?,
    val settingsSwitches: SettingsSwitches,
    val settingsLocks: SettingsLocks,
    val settingsProduct: String,
    val settingsCountry: String,
    val settingsLoading: Boolean,
    val onToggleSetting: ((String, Boolean) -> Unit)?,
    val onAppIconChange: ((String) -> Unit)?,
    val systemBarsMode: com.quackify.compose.screens.SystemBarsMode,
    val onSystemBarsModeChange: ((com.quackify.compose.screens.SystemBarsMode) -> Unit)?,
    val updateChecking: Boolean,
    val updateChecked: Boolean,
    val updateError: String?,
    val updateVersion: String?,
    val onCheckUpdates: (() -> Unit)?,
    val onLogout: (() -> Unit)?,
    val onSpDcSignedIn: (() -> Unit)? = null,
    val lastFmSection: (@Composable () -> Unit)?,
    val notificationsLoading: Boolean,
    val notificationsFailed: Boolean,
    val notificationsHasMore: Boolean,
    val notificationsLoadingMore: Boolean,
    val onRefreshWhatsNew: (() -> Unit)?,
    val onLoadPlaylist: ((String) -> Unit)?,
    val onOpenEpisode: ((String) -> Unit)?,
    val onPlayAllWhatsNew: (() -> Unit)?,
    val notificationsPlayAllInProgress: Boolean,
    val onLoadMoreWhatsNew: (() -> Unit)?,
    val onLeaveWhatsNew: (() -> Unit)?,
    val historyToday: List<TrackItem>,
    val historyYesterday: List<TrackItem>,
    val historyEarlier: List<TrackItem>,
    val historyStats: HistoryStats?,
    val historyLoading: Boolean,
    val onClearHistory: (() -> Unit)?,
    val recentlyPlayed: List<RecentItem>,
    val recentlyPlayedLoading: Boolean,
    val recentlyPlayedFailed: Boolean,
    val onLoadRecentlyPlayed: (() -> Unit)?,
    val addTracksSongs: List<TrackItem>,
    val addTracksEpisodes: List<TrackItem>,
    val addTracksRecent: List<TrackItem>,
    val addTracksLiked: List<TrackItem>,
    val addTracksLoading: Boolean,
    val onAddTrack: (suspend (String) -> Boolean)?,
    val browsePage: BrowsePage?,
    val onOpenShow: ((String) -> Unit)?,
    val onLoadMoreBrowse: (() -> Unit)?,
    val browseLoadingMore: Boolean,
    val showDetail: ShowDetail?,
    val showLoading: Boolean,
    val onLoadMoreEpisodes: (() -> Unit)? = null,
    val onShowFollowToggle: ((showUri: String, follow: Boolean) -> Unit)?,
    val episodeDetail: EpisodeDetail?,
    val episodeLoading: Boolean,
    val folderItems: List<LibraryItem>?,
    val folderLoading: Boolean,
    val onFolderPlayAll: ((playlists: List<LibraryItem>, title: String) -> Unit)? = null,
)

/**
 * - 3-tab Bottom Navigation (Home, Search, Your Library)
 * - Persistent floating Mini-Player
 * - Animated Full Now Playing Player expansion
 * - Profile side sheet, Track context options sheet, Library create sheet, and Sort sheet
 * - Sub-screens: Settings, What's New notifications, Listening History, and Playlist view
 */
@Composable
fun EncoreAppShell(
    modifier: Modifier = Modifier,
    playbackState: ComposePlaybackState? = null,
    progressState: PlaybackProgress? = null,
    playerListener: ComposePlayerListener? = null,
    expandPlayerSignal: Int = 0,
    openLocalFilesSignal: Int = 0,
    queueEditResult: QueueEditResult = QueueEditResult(),
    loudnessTargetFeedback: LoudnessTargetFeedback = LoudnessTargetFeedback(),
    licenceRateLimitedSignal: Int = 0,
    lockedStreamFailedSignal: Int = 0,
    automixBenchmark: com.quackify.backend.player.AutomixBenchmarkResult? = null,
    onAutomixBenchmarkDismissed: () -> Unit = {},
    playAllBuildingSignal: Int = 0,
    playAllEmptySignal: Int = 0,
    pinUpdateFailedSignal: Int = 0,
    shuffleFallbackNoticeSignal: Int = 0,
    isComposeUiEnabled: Boolean = true,
    onToggleComposeUi: (Boolean) -> Unit = {},
    onOpenQuackifySettings: (() -> Unit)? = null,
    routeData: ShellRouteData,
    onSearchSubmit: ((String) -> Unit)? = null,
    videoFullscreen: Boolean = false,
    videoAutoExitSignal: Int = 0,
    heartLikeSignal: Int = 0,
    onToggleVideoFullscreen: ((Boolean) -> Unit)? = null,
    onHomeEntered: () -> Unit = {},
    whatsNewUnread: Boolean = false,
    activityState: ActivityFeedState? = null,
    friendActivityState: FriendActivityState? = null,
    savedAccounts: List<com.quackify.backend.core.auth.EncoreAuth.Account> = emptyList(),
    activeAccountId: String = "",
    onSwitchAccount: ((String) -> Unit)? = null,
    onAddAccount: (() -> Unit)? = null,
    onRemoveAccount: ((String) -> Unit)? = null,
    onOpenFolder: ((String) -> Unit)? = null,
    onLoadAlbum: ((String, String) -> Unit)? = null,
    onLoadArtist: ((String, String) -> Unit)? = null,
    deeplink: ShellDeepLink? = null,
    onDeeplinkConsumed: () -> Unit = {},
    onDeeplinkSearch: ((String) -> Unit)? = null,
    nowPlayingArtistBio: String = "",
    nowPlayingArtistLoading: Boolean = false,
    nowPlayingMonthlyListeners: String = "",
    nowPlayingArtistImageUrl: String? = null,
    nowPlayingArtistFollowed: Boolean? = null,
    nowPlayingShow: ShowDetail? = null,
    nowPlayingComments: List<EpisodeComment> = emptyList(),
    onCommentsRefresh: (() -> Unit)? = null,
    onEpisodeComment: (suspend (String) -> Boolean)? = null,
    onLoadCommentReplies: (suspend (String, String?) -> com.quackify.backend.model.EpisodeCommentReplies?)? = null,
    onCommentReaction: (suspend (String, String) -> Boolean)? = null,
    onRemoveCommentReaction: (suspend (String) -> Boolean)? = null,
    onLoadCommentReactions: (suspend (String) -> com.quackify.backend.model.EpisodeCommentReactions?)? = null,
    onDeleteComment: (suspend (String) -> Boolean)? = null,
    onAddEpisodeComment: ((String) -> Unit)? = null,
    nowPlayingLyrics: List<TimeSyncedLyric> = emptyList(),
    nextTrackLyrics: List<TimeSyncedLyric> = emptyList(),
    nowPlayingTranscript: List<TranscriptLine> = emptyList(),
    lyricsProviderName: String = "",
    lyricsBackgroundColor: Int? = null,
    lyricsTextColor: Int? = null,
    lyricsHighlightTextColor: Int? = null,
    canvasFilePath: String? = null,
    isCanvasAllowed: Boolean = true,
    isCanvasEnabled: Boolean = false,
    onCanvasToggle: ((Boolean) -> Unit)? = null,
    canvasResolution: Int = 1080,
    onCanvasResolution: ((Int) -> Unit)? = null,
    trackCredits: Credits? = null,
    trackCreditsFailed: Boolean = false,
    addToPlaylistChoices: List<PlaylistChoice>? = null,
    onShowCredits: ((String) -> Unit)? = null,
    onAddToPlaylist: ((TrackItem) -> Unit)? = null,
    onHeartLike: ((TrackItem) -> Unit)? = null,
    onPickPlaylist: ((PlaylistChoice, TrackItem) -> Unit)? = null,
    onTogglePlaylist: ((PlaylistChoice, TrackItem, Boolean) -> Unit)? = null,
    onCreatePlaylistWith: ((TrackItem) -> Unit)? = null,
    onLoadPlaylistFolder: (suspend (trackUri: String, folderUri: String) -> List<PlaylistChoice>)? = null,
    onLoadTrackCount: (suspend (playlistUri: String) -> Int)? = null,
    onPlaylistDefaultName: (suspend () -> String)? = null,
    onCreatePlaylist: (suspend (name: String, description: String, cover: ByteArray?) -> String?)? = null,
    contributorsLoading: Boolean = false,
    contributorBusyIds: Set<String> = emptySet(),
    onSearchUsers: (suspend (String) -> List<SearchHit>)? = null,
    onAddPlaylistContributor: ((String) -> Unit)? = null,
    onRemovePlaylistContributor: ((String) -> Unit)? = null,
    onRemovePlaylistMember: ((String) -> Unit)? = null,
    playlistEditDraft: PlaylistEditDraft? = null,
    editablePlaylistUris: Set<String> = emptySet(),
    onDismissEditPlaylist: () -> Unit = {},
    onRemoveTrackFromPlaylist: ((playlistUri: String, trackUri: String) -> Unit)? = null,
    onPlaylistPrivacyChanged: ((playlistUri: String, isPrivate: Boolean) -> Unit)? = null,
    onRemoveLibraryItem: ((uri: String) -> Unit)? = null,
    onSetLibraryItemPinned: ((uri: String, pinned: Boolean) -> Unit)? = null,
    onCreateFolder: (suspend (name: String) -> String?)? = null,
    onRenameFolder: ((uri: String, name: String) -> Unit)? = null,
    onDeleteFolder: ((uri: String) -> Unit)? = null,
    onMoveToFolder: ((playlistUri: String, folderUri: String) -> Unit)? = null,
    profileState: ShellProfileState? = null,
    artistState: ShellArtistState? = null,
    albumState: ShellAlbumState? = null,
    onOpenUserProfile: ((String, String) -> Unit)? = null,
    userDisplayName: String = "Duck User",
    userAvatarUrl: String = "",
    userProfileColorHex: String = "",
) {
    // Feature bundles, unrolled back into the names the body was written
    // against. The bundles exist to keep this call inside a DEX invoke's
    // 255-argument limit; nothing below this block needs to know that.
    val profile = profileState?.profile
    val profileTop = profileState?.top
    val profileTopUnavailable = profileState?.topUnavailable == true
    val profileContexts: List<ProfileContextCard> = profileState?.contexts.orEmpty()
    val profileLoading = profileState?.loading == true
    val profileFailed = profileState?.failed == true
    val profileIsFollowing = profileState?.isFollowing == true
    val profileFollowBusy = profileState?.followBusy == true
    val profileFollowsYou = profileState?.followsYou == true
    val profileFollowers: List<ProfileUser> = profileState?.followers.orEmpty()
    val profileFollowing: List<ProfileUser> = profileState?.following.orEmpty()
    val profileFollowLoading = profileState?.followLoading == true
    val onLoadProfileFollows = profileState?.onLoadFollows
    val onToggleProfileFollow = profileState?.onToggleFollow
    val onLoadProfile = profileState?.onLoad
    val onRetryProfile = profileState?.onRetry
    val onEditProfile = profileState?.onEditProfile
    val artistDetail = artistState?.detail
    val artistLoading = artistState?.loading == true
    val artistFailed = artistState?.failed == true
    val artistTracks = artistState?.tracks
    val artistReleases = artistState?.releases
    val artistMonthlyListeners = artistState?.monthlyListeners
    val artistFollowed = artistState?.followed
    val artistBanned = artistState?.banned
    val onArtistUnban = artistState?.onUnban
    val onArtistBanChanged = artistState?.onBanChanged
    val onArtistFollowToggle = artistState?.onFollowToggle
    val onArtistFollowed = artistState?.onFollowed
    val onArtistImage = artistState?.onImage
    val onArtistRadio = artistState?.onRadio
    val onRetryArtist = artistState?.onRetry
    val onArtistPlayAll = artistState?.onPlayAll
    val artistPlayAllInProgress = artistState?.playAllInProgress == true
    val albumTracks = albumState?.tracks
    val albumDetail = albumState?.detail
    val albumLoading = albumState?.loading == true
    val albumFailed = albumState?.failed == true
    val albumHasMore = albumState?.hasMore == true
    val albumLoadingMore = albumState?.loadingMore == true
    val albumSaved = albumState?.saved
    val onAlbumSavedToggle = albumState?.onSavedToggle
    val onLoadMoreAlbumTracks = albumState?.onLoadMore
    val onRetryAlbum = albumState?.onRetry

    val flags = remember { ShellUiFlags() }
    val active = remember { ShellActiveEntity() }
    val navState = remember { ShellNavState() }
    val local = remember { ShellLocalState() }
    val saveableStateHolder = rememberSaveableStateHolder()
    val activityFeed = activityState?.feed.orEmpty()
    val activityLoading = activityState?.loading == true
    val activityFailed = activityState?.failed == true
    val activityUnread = activityState?.unread == true
    val activityHasMore = activityState?.hasMore == true
    val activityLoadingMore = activityState?.loadingMore == true
    val onOpenActivity = activityState?.onOpen
    val onRetryActivity = activityState?.onRetry
    val onLeaveActivity = activityState?.onLeave
    val onLoadMoreActivity = activityState?.onLoadMore
    val onMarkReadActivity = activityState?.onMarkRead
    val onProfileDrawerOpened = activityState?.onDrawerOpened
    val friendActivityFeed = friendActivityState?.feed.orEmpty()
    val friendActivityLoading = friendActivityState?.loading == true
    val friendActivityFailed = friendActivityState?.failed == true
    val onOpenFriendActivity = friendActivityState?.onOpen
    val onRetryFriendActivity = friendActivityState?.onRetry
    val onSilentRefreshFriendActivity = friendActivityState?.onSilentRefresh
    val searchQueryNow = routeData.searchQuery
    val navController = remember(
        searchQueryNow,
        routeData.onSearchQueryChange,
        playerListener,
        routeData.onLoadPlaylist,
        onLoadAlbum,
        onLoadArtist,
        routeData.onOpenShow,
        routeData.onOpenEpisode,
        onOpenUserProfile,
        routeData.onRetryPlaylist,
        routeData.libraryItems,
        routeData.searchData,
        nowPlayingArtistImageUrl,
        playbackState?.coverUrl
    ) {
        ShellNavController(
            nav = navState,
            active = active,
            flags = flags,
            searchQuery = { searchQueryNow },
            onSearchQueryChange = routeData.onSearchQueryChange,
            playerListener = playerListener,
            onLoadPlaylist = routeData.onLoadPlaylist,
            onLoadAlbum = onLoadAlbum,
            onLoadArtist = onLoadArtist,
            onOpenShow = routeData.onOpenShow,
            onOpenEpisode = routeData.onOpenEpisode,
            onOpenUserProfile = onOpenUserProfile,
            onAddTracksClosed = { routeData.onRetryPlaylist?.invoke() },
            onScreenPopped = { leavingKey ->
                if (!leavingKey.startsWith("root_")) {
                    saveableStateHolder.removeState(leavingKey)
                }
            },
            libraryItems = routeData.libraryItems,
            searchData = routeData.searchData,
            nowPlayingArtistImageUrl = nowPlayingArtistImageUrl,
            currentArtist = { playbackState?.artist ?: local.artist },
            nowPlayingCoverUrl = playbackState?.coverUrl?.takeIf { it.isNotBlank() },
            nowPlayingAlbumUri = {
                playbackState?.albumUri?.takeIf { it.isNotBlank() }
                    ?: (playbackState?.queue.orEmpty() + playbackState?.queueFromContext.orEmpty())
                        .firstOrNull { it.uri == playbackState?.trackUri }?.albumUri.orEmpty()
            },
        )
    }

    var currentScreen by navController.nav::currentScreen

    var selectedNavIndex by navController.nav::selectedNavIndex

    var isPlayerExpanded by navController.nav::isPlayerExpanded

    var trackTasteExcluded by local::trackTasteExcluded

    val tasteExclusionCache = remember { mutableMapOf<String, Boolean>() }

    var currentSortOption by local::sortOption

    var currentSortDirection by local::sortDirection

    var playbackOrigin by local::playbackOrigin

    val shellScope = rememberCoroutineScope()

    val navBackStack = navController.nav.backStack

    val context = LocalContext.current

    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    val toast = remember { QuackifyToastState() }

    val offlineNow = rememberIsOffline().value

    val noInternetLabel = stringResource(R.string.no_internet_connection)

    val offlineBlockedToast: () -> Unit = { toast.show(noInternetLabel) }

    val actions = ShellActions(
        flags = flags,
        local = local,
        navController = navController,
        playerListener = playerListener,
        playlistTracks = routeData.playlistTracks,
        albumTracks = albumTracks,
        artistTracks = artistTracks,
        searchQuery = { searchQueryNow },
        clipboard = clipboard,
        offlineGate = { offlineNow },
        onBlocked = offlineBlockedToast,
        onAddToPlaylist = onAddToPlaylist,
        onHeartLike = onHeartLike,
    )

    val pushCurrentState: () -> Unit = { navController.pushCurrentState() }

    val handleBack: () -> Unit = { navController.handleBack() }

    val handleOpenSettings: () -> Unit = {
        if (onOpenQuackifySettings != null) {
            onOpenQuackifySettings()
        } else {
            pushCurrentState()
            currentScreen = ShellScreen.SETTINGS
        }
    }

    val handleOpenLogcat: () -> Unit = {
        flags.isLogcatOpen = true
    }

    var localIsPlaying by local::isPlaying

    var localTrackTitle by local::trackTitle

    var localArtist by local::artist

    var localIsLiked by local::isLiked

    var localShuffleMode by local::shuffleMode

    var localRepeatMode by local::repeatMode

    var localDevice by local::device

    val currentTrackTitle = playbackState?.title ?: localTrackTitle

    val currentArtist = playbackState?.artist ?: localArtist

    val isPlaying = playbackState?.isPlaying ?: localIsPlaying

    val isBuffering = playbackState?.isBuffering ?: false

    val isLiked = playbackState?.isLiked ?: localIsLiked

    val currentShuffleMode = playbackState?.shuffleMode ?: localShuffleMode

    val currentRepeatMode = playbackState?.repeatMode ?: localRepeatMode

    val connectedDevice = playbackState?.connectedDevice.orEmpty()

    val currentCoverUrl = playbackState?.coverUrl ?: ""

    val playerIdentity = playerIdentityOf(
        title = currentTrackTitle,
        artist = currentArtist,
        trackUri = playbackState?.trackUri,
        localTitle = localTrackTitle,
    )

    val currentQueueRow =
        remember(playbackState?.trackUri, playbackState?.queue, playbackState?.queueFromContext) {
            (playbackState?.queue.orEmpty() + playbackState?.queueFromContext.orEmpty())
                .firstOrNull { it.uri == playbackState?.trackUri }
        }

    val resolvedAlbumUri = playbackState?.albumUri?.takeIf { it.isNotBlank() }
        ?: currentQueueRow?.albumUri.orEmpty()

    val resolvedArtistUri = playbackState?.artistUri?.takeIf { it.isNotBlank() }
        ?: currentQueueRow?.artistUri.orEmpty()

    val currentAlbumName = currentQueueRow?.albumName.orEmpty()

    val openAlbum: (String, String, String) -> Unit = { title, artist, uri ->
        if (!navController.openAlbum(title, artist, uri)) {
            toast.show(context.getString(R.string.couldnt_open, title))
        }
    }

    val openShow: (String) -> Unit = { uri -> navController.openShow(uri) }

    val openPlaylist: (String, String, String?) -> Unit = { title, uri, coverUrl ->
        if (!navController.openPlaylist(title, uri, coverUrl)) {
            toast.show(context.getString(R.string.couldnt_open, title))
        }
    }

    val openEpisode: (String) -> Unit = { uri -> navController.openEpisode(uri) }

    val handleTrackPlay: (TrackItem) -> Unit = { track -> actions.onTrackPlay(track) }

    val handlePlayPause: () -> Unit = { actions.playPause() }

    val handleTrackOptions: (TrackItem) -> Unit = { track -> actions.openTrackOptions(track) }

    val addedToQueueLabel = stringResource(R.string.add_to_queue)

    val queueAddFailedLabel = stringResource(R.string.queue_add_failed)

    val playingNextLabel = stringResource(R.string.play_next)

    val queueToastLabel = stringResource(R.string.queue)

    val openQueueFromToast: () -> Unit = {
        isPlayerExpanded = true
        shellScope.launch {
            // Let the player's reveal animation finish before the queue
            // sheet slides in on top of it.
            delay(440L)
            if (isPlayerExpanded) flags.isQueueSheetOpen = true
        }
    }

    /** Single funnel for every "add to queue" action so they all fire the
     * Spotify-style confirmation toast from one place. */

    /** The same network watchdog that drives the offline banner: user actions
     * that would need to dial out (play, search, queue, skip) are refused at
     * the funnel and answered with the Spotify toast instead. */
    val handleQueueAdd: (String) -> Unit = { uri ->
        if (offlineNow) {
            offlineBlockedToast()
        } else {
            playerListener?.onQueueAdd(uri)
            toast.show(addedToQueueLabel, queueToastLabel, openQueueFromToast)
        }
    }

    val handleQueueAddNext: (String) -> Unit = { uri ->
        if (offlineNow) {
            offlineBlockedToast()
        } else {
            playerListener?.onQueueAddNext(uri)
            toast.show(playingNextLabel, queueToastLabel, openQueueFromToast)
        }
    }

    // The track-row leg of the funnel: the swipe and the row's own "Add to
    // queue" carry the whole track, so the guards the options sheet's
    // button answers with — the playing track, a row already queued, a
    // banned artist — are answered here too, with the same failure toast
    // instead of a silent drop or a success that never happened.
    val handleTrackAddToQueue: (TrackItem) -> Unit = { track ->
        val refused = track.uri == playbackState?.trackUri ||
            playbackState?.queue.orEmpty().any { it.uri == track.uri } ||
            com.quackify.compose.bans.ArtistBans.isBanned(track.artistUri)
        if (offlineNow) {
            offlineBlockedToast()
        } else if (refused) {
            toast.show(queueAddFailedLabel)
        } else {
            playerListener?.onQueueAdd(track.uri)
            toast.show(addedToQueueLabel, queueToastLabel, openQueueFromToast)
        }
    }

    val handlePodcastOpen: (String, String) -> Unit = { _, uri ->
        if (uri.isNotEmpty()) openShow(uri)
    }

    val openProfileDrawer: () -> Unit = {
        navController.openProfileDrawer()
        onProfileDrawerOpened?.invoke()
    }

    val openUserProfile: (String, String) -> Unit = { uri, name ->
        if (!navController.openUserProfile(uri, name)) {
            toast.show(context.getString(R.string.couldnt_open, name))
        }
    }

    val openArtist: (String, String) -> Unit = { artist, uri ->
        if (!navController.openArtist(artist, uri)) {
            toast.show(context.getString(R.string.couldnt_open, artist))
        }
    }

    val handleSkipNext: () -> Unit = { actions.skipNext() }

    val handleSkipPrevious: () -> Unit = { actions.skipPrevious() }

    val handleSkipToPreviousTrack: () -> Unit = { actions.skipToPreviousTrack() }

    val handlePreviousSwipe: () -> Unit = { actions.previousSwipe() }

    val homeLabel = stringResource(R.string.home)

    val searchLabel = stringResource(R.string.search)

    val yourLibraryLabel = stringResource(R.string.your_library)

    val navItems = remember(homeLabel, searchLabel, yourLibraryLabel) {
        listOf(
            NavItem(homeLabel, R.drawable.encore_icon_home_24, R.drawable.encore_icon_home_active_24),
            NavItem(searchLabel, R.drawable.encore_icon_search_24, R.drawable.encore_icon_search_active_24),
            NavItem(yourLibraryLabel, R.drawable.encore_icon_your_library_24, R.drawable.encore_icon_your_library_active_24)
        )
    }

    val searchFieldFocusRequester = remember { FocusRequester() }

    val copyEntityLink: (String) -> Unit = { uri -> actions.copyEntityLink(uri) }

    val shareEntity: (String) -> Unit = { uri -> actions.shareEntity(context, uri) }

    val titleCopiedLabel = stringResource(R.string.title_copied)

    val copyTrackTitle: (String) -> Unit = { title ->
        clipboard.setPrimaryClip(ClipData.newPlainText("Track title", title))
        toast.show(titleCopiedLabel)
    }

    val libraryFolderChoices = remember(routeData.libraryItems) {
        routeData.libraryItems.orEmpty()
            .filter { it.type == LibraryItemType.FOLDER }
            .map { it.uri to it.title }
    }

    val handleLibraryLongPress: (LibraryItem) -> Unit = { item -> actions.libraryLongPress(item) }

    val handleFolderClick: (LibraryItem) -> Unit = { item ->
        navController.openFolder(item, onOpenFolder)
    }

    fun buildHosts() = ShellHosts(
            active = active,
            flags = flags,
            local = local,
            navController = navController,
            actions = actions,
            shellScope = shellScope,
            playbackState = playbackState,
            playerListener = playerListener,
            currentTrackTitle = currentTrackTitle,
            currentArtist = currentArtist,
            isPlaying = isPlaying,
            currentSortOption = currentSortOption,
            currentSortDirection = currentSortDirection,
            searchFieldFocusRequester = searchFieldFocusRequester,
            userDisplayName = userDisplayName,
            userAvatarUrl = userAvatarUrl,
            userColorHex = userProfileColorHex,
            handleBack = handleBack,
            handlePlayPause = handlePlayPause,
            handleTrackPlay = handleTrackPlay,
            handleTrackOptions = handleTrackOptions,
            handleTrackAddToQueue = handleTrackAddToQueue,
            handleOpenSettings = handleOpenSettings,
            handleOpenLogcat = handleOpenLogcat,
            handlePodcastOpen = handlePodcastOpen,
            openArtist = openArtist,
            openAlbum = openAlbum,
            openPlaylist = openPlaylist,
            openShow = openShow,
            openEpisode = openEpisode,
            openUserProfile = openUserProfile,
            openProfileDrawer = openProfileDrawer,
            handleLibraryLongPress = handleLibraryLongPress,
            handleFolderClick = handleFolderClick,
            shareEntity = shareEntity,
            copyTrackTitle = copyTrackTitle,
            progressState = progressState,
            currentScreen = currentScreen,
            isPlayerExpanded = isPlayerExpanded,
            setIsPlayerExpanded = { isPlayerExpanded = it },
            setCurrentScreen = { currentScreen = it },
            pushCurrentState = pushCurrentState,
            navBackStack = navBackStack,
            selectedNavIndex = selectedNavIndex,
            setSelectedNavIndex = { selectedNavIndex = it },
            navItems = navItems,
            playerIdentity = playerIdentity,
            isBuffering = isBuffering,
            isLiked = isLiked,
            currentCoverUrl = currentCoverUrl,
            currentShuffleMode = currentShuffleMode,
            currentRepeatMode = currentRepeatMode,
            connectedDevice = connectedDevice,
            resolvedAlbumUri = resolvedAlbumUri,
            resolvedArtistUri = resolvedArtistUri,
            currentAlbumName = currentAlbumName,
            nowPlayingMonthlyListeners = nowPlayingMonthlyListeners,
            nowPlayingArtistBio = nowPlayingArtistBio,
            nowPlayingArtistLoading = nowPlayingArtistLoading,
            nowPlayingArtistImageUrl = nowPlayingArtistImageUrl,
            nowPlayingArtistFollowed = nowPlayingArtistFollowed,
            nowPlayingShow = nowPlayingShow,
            nowPlayingComments = nowPlayingComments,
            onCommentsRefresh = onCommentsRefresh,
            onEpisodeComment = onEpisodeComment,
            onLoadCommentReplies = onLoadCommentReplies,
            onCommentReaction = onCommentReaction,
            onRemoveCommentReaction = onRemoveCommentReaction,
            onLoadCommentReactions = onLoadCommentReactions,
            onDeleteComment = onDeleteComment,
            nowPlayingLyrics = nowPlayingLyrics,
            nextTrackLyrics = nextTrackLyrics,
            nowPlayingTranscript = nowPlayingTranscript,
            lyricsProviderName = lyricsProviderName,
            lyricsBackgroundColor = lyricsBackgroundColor,
            lyricsTextColor = lyricsTextColor,
            lyricsHighlightTextColor = lyricsHighlightTextColor,
            canvasFilePath = canvasFilePath,
            isCanvasAllowed = isCanvasAllowed,
            isCanvasEnabled = isCanvasEnabled,
            videoFullscreen = videoFullscreen,
            playbackOrigin = playbackOrigin,
            handleSkipNext = handleSkipNext,
            handleSkipPrevious = handleSkipPrevious,
            handleSkipToPreviousTrack = handleSkipToPreviousTrack,
            handlePreviousSwipe = handlePreviousSwipe,
            onCanvasToggle = onCanvasToggle,
            onToggleVideoFullscreen = onToggleVideoFullscreen,
            onArtistFollowToggle = onArtistFollowToggle,
            onArtistFollowed = onArtistFollowed,
            onArtistImage = onArtistImage,
            onAddToPlaylist = onAddToPlaylist,
            context = context,
            handleQueueAdd = handleQueueAdd,
            handleQueueAddNext = handleQueueAddNext,
            toastState = toast,
            copyEntityLink = copyEntityLink,
            savedAccounts = savedAccounts,
            activeAccountId = activeAccountId,
            playlistDetail = routeData.playlistDetail,
            playlistTracks = routeData.playlistTracks,
            playlistSaved = routeData.playlistSaved,
            albumDetail = albumDetail,
            albumSaved = albumSaved,
            onAlbumSavedToggle = onAlbumSavedToggle,
            showDetail = routeData.showDetail,
            onShowFollowToggle = routeData.onShowFollowToggle,
            artistDetail = artistDetail,
            artistLoading = artistLoading,
            artistFollowed = artistFollowed,
            artistBanned = artistBanned,
            onArtistBanChanged = onArtistBanChanged,
            trackTasteExcluded = trackTasteExcluded,
            setTrackTasteExcluded = { trackTasteExcluded = it },
            tasteExclusionCache = tasteExclusionCache,
            canvasResolution = canvasResolution,
            setLocalDevice = { localDevice = it },
            onLoadProfile = onLoadProfile,
            onOpenHistory = routeData.onOpenHistory,
            onOpenActivity = onOpenActivity,
            onOpenFriendActivity = onOpenFriendActivity,
            activityUnread = activityUnread,
            whatsNewUnread = whatsNewUnread,
            onShowCredits = onShowCredits,
            onEditPlaylist = routeData.onEditPlaylist,
            onTogglePlaylistSaved = routeData.onTogglePlaylistSaved,
            onDeletePlaylist = routeData.onDeletePlaylist,
            onSwitchAccount = onSwitchAccount,
            onAddAccount = onAddAccount,
            onRemoveAccount = onRemoveAccount,
            onArtistRadio = onArtistRadio,
            onCanvasResolution = onCanvasResolution,
            onPlaylistDefaultName = onPlaylistDefaultName,
            onRemoveTrackFromPlaylist = onRemoveTrackFromPlaylist,
            onPlaylistPrivacyChanged = onPlaylistPrivacyChanged,
            profileFollowers = profileFollowers,
            profileFollowing = profileFollowing,
            profileFollowLoading = profileFollowLoading,
            playlistPermissions = routeData.playlistPermissions,
            contributorsLoading = contributorsLoading,
            contributorBusyIds = contributorBusyIds,
            onLoadPlaylistContributors = routeData.onLoadPlaylistContributors,
            onSearchUsers = onSearchUsers,
            onAddPlaylistContributor = onAddPlaylistContributor,
            onRemovePlaylistContributor = onRemovePlaylistContributor,
            onRemovePlaylistMember = onRemovePlaylistMember,
            trackCredits = trackCredits,
            trackCreditsFailed = trackCreditsFailed,
            addToPlaylistChoices = addToPlaylistChoices,
            albumTracks = albumTracks,
            onPickPlaylist = onPickPlaylist,
            onTogglePlaylist = onTogglePlaylist,
            onLoadPlaylistFolder = onLoadPlaylistFolder,
            onLoadTrackCount = onLoadTrackCount,
            onCreatePlaylistWith = onCreatePlaylistWith,
            playlistEditDraft = playlistEditDraft,
            onEditPlaylistDetails = routeData.onEditPlaylistDetails,
            onDismissEditPlaylist = onDismissEditPlaylist,
            libraryFolderChoices = libraryFolderChoices,
            editablePlaylistUris = editablePlaylistUris,
            folderItems = routeData.folderItems,
            onRemoveLibraryItem = onRemoveLibraryItem,
            onSetLibraryItemPinned = onSetLibraryItemPinned,
            onMoveToFolder = onMoveToFolder,
            onCreateFolder = onCreateFolder,
            onRenameFolder = onRenameFolder,
            onDeleteFolder = onDeleteFolder,
            onQueueAdd = handleQueueAdd,
            onLoadPlaylist = routeData.onLoadPlaylist,
            onCreatePlaylist = onCreatePlaylist,
            playlistDescription = routeData.playlistDetail?.description.orEmpty(),
        )
    val hosts = buildHosts()

    val shellPrepContent: @Composable () -> Unit = {

    val banContext = LocalContext.current
    LaunchedEffect(banContext) { com.quackify.compose.bans.ArtistBans.ensureLoaded(banContext) }
    val banLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(banLifecycleOwner) {
        val banObserver = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) {
                com.quackify.compose.bans.ArtistBans.refresh(banContext)
            }
        }
        banLifecycleOwner.lifecycle.addObserver(banObserver)
        onDispose { banLifecycleOwner.lifecycle.removeObserver(banObserver) }
    }

    LaunchedEffect(currentScreen) {
        if (currentScreen == ShellScreen.HOME) onHomeEntered()
    }

    LaunchedEffect(expandPlayerSignal) {
        if (expandPlayerSignal > 0) isPlayerExpanded = true
    }

    // The download notification's body tap: land on the Local Files page,
    // wherever in the shell the user stood. A tap while already there is
    // a no-op — the push would only stack a second copy of the screen.
    // The tap can also arrive under an open fullscreen player: the page
    // underneath would change while the overlay kept standing, so the
    // same signal collapses it — the player minimizes into its bar as
    // the Local Files page arrives.
    LaunchedEffect(openLocalFilesSignal) {
        if (openLocalFilesSignal > 0) {
            if (hosts.isPlayerExpanded) {
                hosts.setIsPlayerExpanded(false)
            }
            val env = hosts.route()
            if (env.navController.currentScreen != ShellScreen.LOCAL_FILES) {
                env.navController.openLocalFiles()
            }
        }
    }

    var trackOptionsPlays by local::trackOptionsPlays
    var libraryItemOptions by local::libraryItemOptions
    var activeFolderOptionsItem by local::activeFolderOptionsItem
    var folderDraft by local::folderDraft
    var playlistCreateName by local::playlistCreateName
    var creditsTrack by local::creditsTrack
    var addTrackTarget by local::addTrackTarget
    val selectedTrackForOptions = local.trackForOptions

    LaunchedEffect(deeplink) {
        val link = deeplink ?: return@LaunchedEffect
        onDeeplinkConsumed()
        when (link.kind) {
            "artist" -> openArtist("", link.uri)
            "album" -> openAlbum("", "", link.uri)
            "playlist" -> openPlaylist("", link.uri, null)
            "show" -> navController.openShow(link.uri)
            "episode" -> navController.openEpisode(link.uri)
            "home" -> {
                selectedNavIndex = 0
                currentScreen = ShellScreen.HOME
            }
            "library" -> {
                selectedNavIndex = 2
                currentScreen = ShellScreen.LIBRARY
            }
            "search" -> {
                selectedNavIndex = 1
                currentScreen = ShellScreen.SEARCH
                onDeeplinkSearch?.invoke(link.query)
            }
            "notifications" -> {
                navController.pushCurrentState()
                navController.currentScreen = ShellScreen.NOTIFICATIONS
            }
            "activity" -> navController.openActivity()
        }
    }

    val removedFromQueueLabel = stringResource(R.string.removed_from_queue)
    val queueReorderedLabel = stringResource(R.string.queue_reordered)
    val queueClearedLabel = stringResource(R.string.queue_cleared)
    val queueClearFailedLabel = stringResource(R.string.queue_clear_failed)
    val queueBusyLabel = stringResource(R.string.queue_is_busy)
    LaunchedEffect(queueEditResult.id) {
        if (queueEditResult.id > 0) {
            toast.show(
                when (queueEditResult.kind) {
                    QueueEditKind.REORDER -> queueReorderedLabel
                    QueueEditKind.REMOVE -> removedFromQueueLabel
                    QueueEditKind.CLEAR -> queueClearedLabel
                    QueueEditKind.CLEAR_FAILED -> queueClearFailedLabel
                    QueueEditKind.BUSY -> queueBusyLabel
                }
            )
        }
    }

    val loudnessTargetAppliedLabel = stringResource(R.string.loudness_target_applied)
    val loudnessTargetPendingLabel = stringResource(R.string.loudness_target_pending)
    LaunchedEffect(loudnessTargetFeedback.id) {
        if (loudnessTargetFeedback.id > 0) {
            toast.show(
                if (loudnessTargetFeedback.pending) loudnessTargetPendingLabel
                else loudnessTargetAppliedLabel
            )
        }
    }

    val noMusicVideoLabel = stringResource(R.string.no_music_video_for_this_track)
    LaunchedEffect(videoAutoExitSignal) {
        if (videoAutoExitSignal > 0) toast.show(noMusicVideoLabel)
    }

    val addedToLikedSongsLabel = stringResource(R.string.added_to_liked_songs)
    val likedSongsLabel = stringResource(R.string.liked_songs)
    LaunchedEffect(heartLikeSignal) {
        if (heartLikeSignal > 0) {
            toast.show(addedToLikedSongsLabel, likedSongsLabel) {
                openPlaylist(likedSongsLabel, PlaylistChoice.LIKED_SONGS_URI, null)
            }
        }
    }

    val licenseRateLimitedLabel = stringResource(R.string.license_rate_limited)
    LaunchedEffect(licenceRateLimitedSignal) {
        if (licenceRateLimitedSignal > 0) toast.show(licenseRateLimitedLabel)
    }

    val playAllBuildingLabel = stringResource(R.string.play_all_building_queue)
    LaunchedEffect(playAllBuildingSignal) {
        if (playAllBuildingSignal > 0) toast.show(playAllBuildingLabel)
    }

    val playAllEmptyLabel = stringResource(R.string.play_all_nothing_to_play)
    LaunchedEffect(playAllEmptySignal) {
        if (playAllEmptySignal > 0) toast.show(playAllEmptyLabel)
    }

    val pinUpdateFailedLabel = stringResource(R.string.couldnt_update_the_pin)
    LaunchedEffect(pinUpdateFailedSignal) {
        if (pinUpdateFailedSignal > 0) toast.show(pinUpdateFailedLabel)
    }

    val shuffleFallbackNoticeLabel = stringResource(R.string.shuffle_fallback_notice)
    LaunchedEffect(shuffleFallbackNoticeSignal) {
        if (shuffleFallbackNoticeSignal > 0) toast.show(shuffleFallbackNoticeLabel)
    }

    LaunchedEffect(flags.isTrackOptionsOpen, selectedTrackForOptions?.uri) {
        val uri = selectedTrackForOptions?.uri.orEmpty()
        if (!flags.isTrackOptionsOpen || !uri.startsWith("spotify:track:")) {
            trackTasteExcluded = null
            trackOptionsPlays = null
            return@LaunchedEffect
        }
        trackTasteExcluded = tasteExclusionCache[uri]
        trackOptionsPlays = selectedTrackForOptions?.plays?.takeIf { it > 0L }
        if (trackOptionsPlays == null) {
            val variables = org.json.JSONObject()
                .put("uri", uri)
                .put("includeVideoAssociationItems", true)
                .put("includeMusicVideoPreviews", false)
                .toString()
            val plays = Pathfinder.queryPost(context, EncoreAuth.token(context), "getTrack", variables)
                ?.optJSONObject("data")?.optJSONObject("trackUnion")
                ?.optString("playcount")?.toLongOrNull()
            if (uri == selectedTrackForOptions?.uri) trackOptionsPlays = plays
        }
        if (trackTasteExcluded == null) {
            val excluded = Collection2.excludedFromTasteProfile(context, uri)
            if (uri == selectedTrackForOptions?.uri) {
                tasteExclusionCache[uri] = excluded
                trackTasteExcluded = excluded
            }
        }
    }

    val lockedStreamFailedLabel = stringResource(R.string.locked_stream_failed)
    val streamSourcesActionLabel = stringResource(R.string.stream_sources)
    LaunchedEffect(lockedStreamFailedSignal) {
        if (lockedStreamFailedSignal > 0) toast.show(
            lockedStreamFailedLabel,
            actionLabel = streamSourcesActionLabel,
            onAction = {
                // The toast's whole point is the way out: settings open on
                // More with the stream sources sheet standing there, so the
                // lock that failed is one tap away from being lifted.
                isPlayerExpanded = false
                flags.settingsDirectCategory = 2
                flags.isStreamSourcesDirectOpen = true
                handleOpenSettings()
            }
        )
    }

    BackHandler(
        enabled = isPlayerExpanded ||
                flags.isProfileDrawerOpen ||
                flags.isProfileFollowOpen ||
                flags.isAccountsSheetOpen ||
                flags.isTrackOptionsOpen ||
                flags.isPlaylistOptionsOpen ||
                flags.isAlbumOptionsOpen ||
                flags.isArtistOptionsOpen ||
                flags.isShowOptionsOpen ||
                flags.isSortSheetOpen ||
                flags.isCreateSheetOpen ||
                flags.isCreatePlaylistOpen ||
                playlistEditDraft != null ||
                libraryItemOptions != null ||
                folderDraft != null ||
                navBackStack.isNotEmpty() ||
                currentScreen != ShellScreen.HOME
    ) {

        if (isPlayerExpanded) {
            isPlayerExpanded = false
        } else if (flags.isProfileDrawerOpen) {
            flags.isProfileDrawerOpen = false
        } else if (flags.isProfileFollowOpen) {
            flags.isProfileFollowOpen = false
        } else if (flags.isAccountsSheetOpen) {
            flags.isAccountsSheetOpen = false
        } else if (flags.isTrackOptionsOpen) {
            flags.isTrackOptionsOpen = false
        } else if (flags.isPlaylistOptionsOpen) {
            flags.isPlaylistOptionsOpen = false
        } else if (flags.isAlbumOptionsOpen) {
            flags.isAlbumOptionsOpen = false
        } else if (flags.isArtistOptionsOpen) {
            flags.isArtistOptionsOpen = false
        } else if (flags.isShowOptionsOpen) {
            flags.isShowOptionsOpen = false
        } else if (flags.isSortSheetOpen) {
            flags.isSortSheetOpen = false
        } else if (flags.isCreateSheetOpen) {
            flags.isCreateSheetOpen = false
        } else if (flags.isCreatePlaylistOpen) {
            flags.isCreatePlaylistOpen = false
        } else if (playlistEditDraft != null) {
            onDismissEditPlaylist()
        } else if (libraryItemOptions != null) {
            libraryItemOptions = null
        } else if (folderDraft != null) {
            folderDraft = null
        } else {
            handleBack()
        }
    }
    }

    // The shell body lives in a composable lambda, the effects wiring in a
    // nested one, and the hosts wiring in a local function with its inputs:
    // moving any of them back inline would push EncoreAppShell past the ART
    // JIT method limit, and the hosts call itself past the 256-register
    // ceiling a desugared lambda can pass in one DEX invoke.
    val rootContent: @Composable BoxScope.() -> Unit = {
    shellPrepContent()
        val splitPlayer = isSplitPlayerLayout() &&
            com.quackify.compose.player.PlayerViewOptions.landscapeDualView &&
            !com.quackify.compose.player.LyricsOptions.coolReaderHoldsWindow
        val splitFraction = splitPlayerWidthFraction()
        val splitGap = LocalConfiguration.current.screenWidthDp * SPLIT_PLAYER_GAP_FRACTION
        val contentFraction = if (splitPlayer) 1f - splitFraction - SPLIT_PLAYER_GAP_FRACTION else 1f
        val paneShape = RoundedCornerShape(SPLIT_PLAYER_CORNER_DP.dp)
        val landscapeDualPlayer = !splitPlayer &&
            LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE &&
            isPlayerExpanded && !flags.isLogcatOpen &&
            com.quackify.compose.player.PlayerViewOptions.landscapeDualView &&
            !com.quackify.compose.player.LyricsOptions.coolReaderHoldsWindow
        val screenHost: @Composable () -> Unit = {
            ShellScreenSlot(
                screen = currentScreen,
                screenKey = navState.currentScreenKey,
                saveableStateHolder = saveableStateHolder
            ) { screen ->
                when (screen) {
                    ShellScreen.HOME -> ShellHomeRoute(
                        env = hosts.route(),
                        quickAccessItems = routeData.homeQuickAccessItems,
                        recommendations = routeData.homeRecommendations,
                        shelves = routeData.homeShelves,
                        chips = routeData.homeChips,
                        selectedFacet = routeData.homeFacet,
                        greeting = routeData.homeGreeting,
                        loading = routeData.homeLoading,
                        libraryItems = routeData.libraryItems,
                        notifications = routeData.notifications,
                        onHomeFacetSelected = routeData.onHomeFacetSelected,
                        onOpenHistory = routeData.onOpenHistory,
                    )
    
                    ShellScreen.SEARCH -> ShellSearchRoute(
                        env = hosts.route(),
                        searchResults = routeData.searchResults,
                        searchData = routeData.searchData,
                        searchRecent = routeData.searchRecent,
                        searchSuggestions = routeData.searchSuggestions,
                        searchSuggestionHits = routeData.searchSuggestionHits,
                        searchLoading = routeData.searchLoading,
                        searchFailed = routeData.searchFailed,
                        searchSavedOverrides = routeData.searchSavedOverrides,
                        browseCategories = routeData.browseCategories,
                        searchQuery = routeData.searchQuery,
                        onSearchQueryChange = routeData.onSearchQueryChange,
                        onSearchSubmit = onSearchSubmit?.let { submit ->
                        { query ->
                            if (offlineNow) offlineBlockedToast() else submit(query)
                        }
                    },
                        onRetrySearch = routeData.onRetrySearch,
                        onClearRecentSearches = routeData.onClearRecentSearches,
                        onRemoveRecentSearch = routeData.onRemoveRecentSearch,
                        onPromoteRecentSearch = routeData.onPromoteRecentSearch,
                        onRecordRecentSearch = routeData.onRecordRecentSearch,
                        onToggleSaved = routeData.onToggleSaved,
                        onLoadSearchSection = routeData.onLoadSearchSection,
                        onOpenBrowse = routeData.onOpenBrowse,
                        onOpenCategory = routeData.onOpenCategory,
                    )
    
                    ShellScreen.LIBRARY -> ShellLibraryRoute(
                        env = hosts.route(),
                        libraryItems = routeData.libraryItems,
                        libraryLoading = routeData.libraryLoading,
                    )

                    ShellScreen.LOCAL_FILES -> ShellLocalFilesRoute(
                        env = hosts.route(),
                    )
    
                    ShellScreen.PLAYLIST -> ShellPlaylistRoute(
                        env = hosts.route(),
                        playlistDetail = routeData.playlistDetail,
                        playlistTracks = routeData.playlistTracks,
                        playlistLoading = routeData.playlistLoading,
                        playlistHasMore = routeData.playlistHasMore,
                        playlistLoadingMore = routeData.playlistLoadingMore,
                        onLoadMorePlaylistTracks = routeData.onLoadMorePlaylistTracks,
                        onRetryPlaylist = routeData.onRetryPlaylist,
                        playlistSaved = routeData.playlistSaved,
                        playlistRecommendations = routeData.playlistRecommendations,
                        playlistSuggestions = routeData.playlistSuggestions,
                        recommendationsLoading = routeData.recommendationsLoading,
                        onRefreshRecommendations = routeData.onRefreshRecommendations,
                        onAddRecommended = routeData.onAddRecommended,
                        onSavePlaylistOrder = routeData.onSavePlaylistOrder,
                        onEditPlaylistDetails = routeData.onEditPlaylistDetails,
                        onDeletePlaylist = routeData.onDeletePlaylist,
                        onTogglePlaylistSaved = routeData.onTogglePlaylistSaved,
                        playlistPermissions = routeData.playlistPermissions,
                        onLoadPlaylistContributors = routeData.onLoadPlaylistContributors,
                        onEditPlaylist = routeData.onEditPlaylist,
                        onAddTracksOpen = routeData.onAddTracksOpen,
                    )
    
                    ShellScreen.ALBUM -> ShellAlbumRoute(
                        env = hosts.route(),
                        albumDetail = albumDetail,
                        albumTracks = albumTracks,
                        albumLoading = albumLoading,
                        albumFailed = albumFailed,
                        albumHasMore = albumHasMore,
                        albumLoadingMore = albumLoadingMore,
                        onLoadMoreAlbumTracks = onLoadMoreAlbumTracks,
                        onRetryAlbum = onRetryAlbum,
                        albumSaved = albumSaved,
                        onAlbumSavedToggle = onAlbumSavedToggle,
                    )
    
                    ShellScreen.ARTIST -> ShellArtistRoute(
                        env = hosts.route(),
                        artistDetail = artistDetail,
                        artistTracks = artistTracks,
                        artistReleases = artistReleases,
                        artistMonthlyListeners = artistMonthlyListeners,
                        artistLoading = artistLoading,
                        artistFailed = artistFailed,
                        onRetryArtist = onRetryArtist,
                        artistFollowed = artistFollowed,
                        artistBanned = artistBanned,
                        onArtistUnban = onArtistUnban,
                        onArtistFollowToggle = onArtistFollowToggle,
                        onPlayAll = onArtistPlayAll,
                        playAllInProgress = artistPlayAllInProgress,
                    )
    
                    ShellScreen.CATEGORY -> ShellCategoryRoute(
                        env = hosts.route(),
                        categoryShelves = routeData.categoryShelves,
                        homeQuickAccessItems = routeData.homeQuickAccessItems,
                        homeRecommendations = routeData.homeRecommendations,
                        libraryItems = routeData.libraryItems,
                    )
    
                    ShellScreen.SETTINGS -> ShellSettingsRoute(
                        env = hosts.route(),
                        switches = routeData.settingsSwitches,
                        locks = routeData.settingsLocks,
                        product = routeData.settingsProduct,
                        country = routeData.settingsCountry,
                        loading = routeData.settingsLoading,
                        onToggleSetting = routeData.onToggleSetting,
                        onAppIconChange = routeData.onAppIconChange,
                        systemBarsMode = routeData.systemBarsMode,
                        onSystemBarsModeChange = routeData.onSystemBarsModeChange,
                        updateChecking = routeData.updateChecking,
                        updateChecked = routeData.updateChecked,
                        updateError = routeData.updateError,
                        updateVersion = routeData.updateVersion,
                        onCheckUpdates = routeData.onCheckUpdates,
                        onLogout = routeData.onLogout,
                        onSpDcSignedIn = routeData.onSpDcSignedIn,
                        lastFmSection = routeData.lastFmSection,
                    )
    
                    ShellScreen.NOTIFICATIONS -> ShellNotificationsRoute(
                        env = hosts.route(),
                        notifications = routeData.notifications,
                        loading = routeData.notificationsLoading,
                        loadFailed = routeData.notificationsFailed,
                        hasMore = routeData.notificationsHasMore,
                        loadingMore = routeData.notificationsLoadingMore,
                        onRefresh = routeData.onRefreshWhatsNew,
                        onLoadPlaylist = routeData.onLoadPlaylist,
                        onOpenEpisode = routeData.onOpenEpisode,
                        onPlayAll = routeData.onPlayAllWhatsNew,
                        playAllInProgress = routeData.notificationsPlayAllInProgress,
                        onLoadMore = routeData.onLoadMoreWhatsNew,
                        onLeave = routeData.onLeaveWhatsNew,
                    )
    
                    ShellScreen.ACTIVITY -> ShellActivityRoute(
                        env = hosts.route(),
                        notifications = activityFeed,
                        loading = activityLoading,
                        loadFailed = activityFailed,
                        hasMore = activityHasMore,
                        loadingMore = activityLoadingMore,
                        onRetry = onRetryActivity,
                        onLeave = onLeaveActivity,
                        onLoadMore = onLoadMoreActivity,
                        onMarkRead = onMarkReadActivity,
                    )

                    ShellScreen.FRIEND_ACTIVITY -> ShellFriendActivityRoute(
                        env = hosts.route(),
                        friends = friendActivityFeed,
                        loading = friendActivityLoading,
                        loadFailed = friendActivityFailed,
                        onRetry = onRetryFriendActivity,
                        onSilentRefresh = onSilentRefreshFriendActivity,
                    )
    
                    ShellScreen.HISTORY -> ShellHistoryRoute(
                        env = hosts.route(),
                        todayTracks = routeData.historyToday,
                        yesterdayTracks = routeData.historyYesterday,
                        earlierTracks = routeData.historyEarlier,
                        stats = routeData.historyStats,
                        loading = routeData.historyLoading,
                        onClearHistory = routeData.onClearHistory,
                        recentlyPlayed = routeData.recentlyPlayed,
                        recentlyPlayedLoading = routeData.recentlyPlayedLoading,
                        recentlyPlayedFailed = routeData.recentlyPlayedFailed,
                        onLoadRecentlyPlayed = routeData.onLoadRecentlyPlayed,
                    )
    
                    ShellScreen.ADD_TRACKS -> ShellAddTracksRoute(
                        env = hosts.route(),
                        songs = routeData.addTracksSongs,
                        episodes = routeData.addTracksEpisodes,
                        recent = routeData.addTracksRecent,
                        liked = routeData.addTracksLiked,
                        loading = routeData.addTracksLoading,
                        onAddTrack = routeData.onAddTrack,
                        searchData = routeData.searchData,
                        searchLoading = routeData.searchLoading,
                        onSearchQueryChange = routeData.onSearchQueryChange,
                    )
    
                    ShellScreen.BROWSE -> ShellBrowseRoute(
                        env = hosts.route(),
                        page = routeData.browsePage,
                        onOpenBrowse = routeData.onOpenBrowse,
                        onOpenShow = routeData.onOpenShow,
                        onLoadMore = routeData.onLoadMoreBrowse,
                        loadingMore = routeData.browseLoadingMore,
                    )
    
                    ShellScreen.SHOW -> ShellShowRoute(
                        env = hosts.route(),
                        show = routeData.showDetail,
                        loading = routeData.showLoading,
                        onOpenShow = routeData.onOpenShow,
                        onLoadMore = routeData.onLoadMoreEpisodes,
                        onShowFollowToggle = routeData.onShowFollowToggle,
                    )
    
                    ShellScreen.EPISODE -> ShellEpisodeRoute(
                        env = hosts.route(),
                        episode = routeData.episodeDetail,
                        loading = routeData.episodeLoading,
                        onOpenEpisode = routeData.onOpenEpisode,
                    )
    
                    ShellScreen.FOLDER -> ShellFolderRoute(
                        env = hosts.route(),
                        items = routeData.folderItems,
                        loading = routeData.folderLoading,
                        onFolderPlayAll = routeData.onFolderPlayAll,
                    )
    
                    ShellScreen.PROFILE -> ShellProfileRoute(
                        env = hosts.route(),
                        profile = profile,
                        topContent = profileTop,
                        topContentUnavailable = profileTopUnavailable,
                        contexts = profileContexts,
                        loading = profileLoading,
                        loadFailed = profileFailed,
                        isFollowingUser = profileIsFollowing,
                        isFollowBusy = profileFollowBusy,
                        followsYou = profileFollowsYou,
                        onFollowUser = onToggleProfileFollow,
                        onRetry = onRetryProfile,
                        onLoadProfileFollows = onLoadProfileFollows,
                        onEditProfile = onEditProfile,
                    )
                }
            }
        }

        if (splitPlayer) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBars)
                    .consumeWindowInsets(WindowInsets.systemBars)
            ) {
                Box(
                    modifier = Modifier
                        .weight(contentFraction)
                        .fillMaxHeight()
                        .clip(paneShape)
                        .background(EncoreColors.Background)
                ) {
                    CompositionLocalProvider(LocalIsSplitPane provides true) {
                        screenHost()
                        ShellPlayerLayer(env = hosts.player(), docked = true)
                    }
                }
                Spacer(modifier = Modifier.width(splitGap.dp))
                Box(
                    modifier = Modifier
                        .weight(splitFraction)
                        .fillMaxHeight()
                        .clip(paneShape)
                        .background(EncoreColors.Background)
                ) {
                    ShellDockedPlayer(env = hosts.player())
                }
            }
        } else if (landscapeDualPlayer) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBars)
                    .consumeWindowInsets(WindowInsets.systemBars)
            ) {
                Box(
                    modifier = Modifier
                        .weight(contentFraction)
                        .fillMaxHeight()
                        .clip(paneShape)
                        .background(EncoreColors.Background)
                ) {
                    CompositionLocalProvider(LocalIsSplitPane provides true) {
                        screenHost()
                        ShellPlayerLayer(env = hosts.player(), docked = true)
                    }
                }
                Spacer(modifier = Modifier.width(splitGap.dp))
                Box(
                    modifier = Modifier
                        .weight(splitFraction)
                        .fillMaxHeight()
                        .clip(paneShape)
                        .background(EncoreColors.Background)
                ) {
                    DualViewPlayerPane(modifier = Modifier.fillMaxSize()) {
                        ShellPlayerLayer(env = hosts.player(), landscapeDual = true)
                    }
                }
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                screenHost()
                ShellPlayerLayer(env = hosts.player())
            }
        }
        ShellSheetsHost(env = hosts.sheets())
        ShellOverlaysHost(env = hosts.overlays())

        // The armed benchmark's answer arrives whenever the fixture's run
        // lands, not when the shell composes, so the sheet hangs on the
        // result itself and leaves once it is consumed.
        automixBenchmark?.let { benchmark ->
            com.quackify.compose.sheets.AutomixBenchmarkSheet(
                result = benchmark,
                onDismiss = onAutomixBenchmarkDismissed,
            )
        }

        AnimatedVisibility(
            visible = flags.isLogcatOpen,
            enter = fadeIn(tween(EncoreAnimation.ScreenEnterDuration, easing = EncoreAnimation.BoxInterpolator)) +
                slideInVertically(tween(EncoreAnimation.ScreenEnterDuration, easing = EncoreAnimation.BoxInterpolator)) { it / 6 },
            exit = fadeOut(tween(EncoreAnimation.ScreenExitDuration, easing = EncoreAnimation.BoxInterpolator)) +
                slideOutVertically(tween(EncoreAnimation.ScreenExitDuration, easing = EncoreAnimation.BoxInterpolator)) { it / 8 }
        ) {
            com.quackify.compose.screens.LogcatScreen(
                onBackClick = { flags.isLogcatOpen = false },
                modifier = Modifier.fillMaxSize()
            )
        }

        QuackifyToastHost(
            state = toast,
            modifier = Modifier
                .align(if (splitPlayer) Alignment.BottomStart else Alignment.BottomCenter)
                .fillMaxWidth(contentFraction)
                .padding(bottom = rememberBottomPadding())
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(EncoreColors.PureBlack)
    ) {
        // The sheets opened from this tree are their own windows; the local
        // hands each of them the shell's toast so their popup layer can show
        // a toast above the sheet instead of behind it.
        CompositionLocalProvider(LocalSheetToastState provides toast) {
            this@Box.rootContent()
        }
    }
}
