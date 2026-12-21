package com.quackify.compose.shell

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.quackify.backend.model.ActivityNotification
import com.quackify.backend.model.ConnectDevice
import com.quackify.backend.model.FriendActivityEntry
import com.quackify.backend.model.SelfProfile
import com.quackify.compose.components.RepeatMode
import com.quackify.backend.model.AlbumDetail
import com.quackify.backend.model.ArtistDetail
import com.quackify.compose.screens.ArtistRelease
import com.quackify.compose.screens.PopularTrack
import com.quackify.compose.screens.ProfileContextCard
import com.quackify.backend.model.ProfileTopContent
import com.quackify.backend.model.ProfileUser
import com.quackify.backend.model.UserProfile
import com.quackify.compose.components.ShuffleMode
import com.quackify.compose.downloads.TrackDownloads
import com.quackify.compose.library.LibraryItem
import com.quackify.compose.playlist.TrackItem
import com.quackify.compose.sheets.EntityOptions
import com.quackify.compose.sheets.LibrarySortOption
import com.quackify.compose.sheets.SortDirection
import com.quackify.compose.sheets.SleepTimerOption
import com.quackify.compose.theme.EncoreColors
import com.quackify.backend.core.util.runSuspendCatching

enum class ShellScreen {
    HOME,
    SEARCH,
    LIBRARY,
    PLAYLIST,
    ALBUM,
    ARTIST,
    CATEGORY,
    SETTINGS,
    NOTIFICATIONS,
    ACTIVITY,
    FRIEND_ACTIVITY,
    HISTORY,
    FOLDER,
    SHOW,
    EPISODE,
    BROWSE,
    ADD_TRACKS,
    PROFILE,
    LOCAL_FILES
}

data class PlaylistEditDraft(
    val uri: String,
    val name: String,
    val description: String,
    val coverUrl: String?,
    val canRemoveCover: Boolean,
)

data class NavItem(
    val title: String,
    val iconRes: Int,
    val activeIconRes: Int = iconRes
)

data class ActivityFeedState(
    val feed: List<ActivityNotification> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    val self: SelfProfile? = null,
    val unread: Boolean = false,
    val hasMore: Boolean = false,
    val loadingMore: Boolean = false,
    val onOpen: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onLeave: () -> Unit = {},
    val onLoadMore: () -> Unit = {},
    val onMarkRead: (String) -> Unit = {},
    val onDrawerOpened: () -> Unit = {},
)

/**
 * The profile screen's inputs, bundled.
 *
 * Not a convenience: [EncoreAppShell] grew past the point where its call can
 * be encoded — a DEX invoke instruction counts its arguments in a single
 * byte, and once parameters plus the Compose compiler's synthetic slots
 * passed 255 the count silently wrapped (260 and 256 both read as 4), which
 * the verifier rejects with a VerifyError at class load. Bundling whole
 * feature areas into one parameter each keeps the call inside the limit with
 * room to spare.
 */
data class ShellProfileState(
    val profile: UserProfile? = null,
    val top: ProfileTopContent? = null,
    val topUnavailable: Boolean = false,
    val contexts: List<ProfileContextCard> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    val isFollowing: Boolean = false,
    val followBusy: Boolean = false,
    val followsYou: Boolean = false,
    val followers: List<ProfileUser> = emptyList(),
    val following: List<ProfileUser> = emptyList(),
    val followLoading: Boolean = false,
    val onLoadFollows: () -> Unit = {},
    val onToggleFollow: (() -> Unit)? = null,
    val onLoad: (() -> Unit)? = null,
    val onRetry: (() -> Unit)? = null,
    val onEditProfile: (() -> Unit)? = null,
)

/** The artist page's inputs, bundled for the same reason as [ShellProfileState]. */
data class ShellArtistState(
    val detail: ArtistDetail? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val tracks: List<PopularTrack>? = null,
    val releases: List<ArtistRelease>? = null,
    val monthlyListeners: String? = null,
    val followed: Boolean? = null,
    val banned: Boolean? = null,
    val onUnban: ((String) -> Unit)? = null,
    val onBanChanged: ((String, Boolean) -> Unit)? = null,
    val onFollowToggle: ((artistUri: String, follow: Boolean) -> Unit)? = null,
    val onFollowed: (suspend (artistUri: String) -> Boolean?)? = null,
    val onImage: (suspend (artistUri: String) -> String?)? = null,
    val onRadio: (suspend (artistUri: String) -> String?)? = null,
    val onRetry: (() -> Unit)? = null,
    /** Plays the artist's whole discography through the queue; the Boolean
     *  picks newest-first (true) or most-popular (false) ordering. */
    val onPlayAll: ((artistUri: String, newestFirst: Boolean) -> Unit)? = null,
    val playAllInProgress: Boolean = false,
)

/** The album page's inputs, bundled for the same reason as [ShellProfileState]. */
data class ShellAlbumState(
    val tracks: List<TrackItem>? = null,
    val detail: AlbumDetail? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val hasMore: Boolean = false,
    val loadingMore: Boolean = false,
    val saved: Boolean? = null,
    val onSavedToggle: ((uri: String, saved: Boolean) -> Unit)? = null,
    val onLoadMore: (() -> Unit)? = null,
    val onRetry: (() -> Unit)? = null,
)

data class FriendActivityState(
    val feed: List<FriendActivityEntry> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    val onOpen: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onSilentRefresh: () -> Unit = {},
)

data class BackStackItem(
    val key: String = "",
    val screen: ShellScreen,
    val categoryTitle: String = "",
    val categoryUri: String = "",
    val playlistTitle: String = "",
    val playlistUri: String = "",
    val playlistCoverUrl: String? = null,
    val albumTitle: String = "",
    val albumArtist: String = "",
    val albumUri: String = "",
    val albumCoverUrl: String? = null,
    val artistName: String = "",
    val artistUri: String = "",
    val artistAvatarUrl: String? = null,
    val showUri: String = "",
    val searchQuery: String = ""
)

@Stable
class PlaybackProgress {
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    val progress: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    fun set(positionMs: Long, durationMs: Long) {
        this.positionMs = positionMs.coerceIn(0L, durationMs.takeIf { it > 0L } ?: positionMs)
        if (durationMs > 0L) this.durationMs = durationMs
        runSuspendCatching { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
    }

    fun reset() {
        positionMs = 0L
        durationMs = 0L
        runSuspendCatching { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
    }
}

data class ComposePlaybackState(
    val title: String = "",
    val artist: String = "",
    val coverUrl: String = "",
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isLiked: Boolean = false,
    val isShuffle: Boolean = false,
    val isRepeat: Boolean = false,
    val shuffleMode: ShuffleMode = if (isShuffle) ShuffleMode.SHUFFLE else ShuffleMode.OFF,
    val repeatMode: RepeatMode = if (isRepeat) RepeatMode.REPEAT_ALL else RepeatMode.OFF,
    val canShuffle: Boolean = true,
    val canSmartShuffle: Boolean = false,
    val canRepeat: Boolean = true,
    val canSkipNext: Boolean = true,
    val isEnhanced: Boolean = false,
    val connectedDevice: String = "",
    val isBluetoothOutput: Boolean = false,
    val trackUri: String = "",
    /** Which catalogue is serving the audio right now, as a [com.quackify.backend.core.store.StreamSource] key. */
    val streamSource: String = "",
    /** The YouTube video the audio streams from, when the source is YouTube Music. */
    val videoId: String = "",
    /** The live audio pipeline as the bridge last read it off the player. */
    val pipeline: PipelineInfo = PipelineInfo(),
    val artistUri: String = "",
    /** Every credited artist's uri on the playing track, in display order. */
    val artistUris: List<String> = emptyList(),
    /** Names paired with [artistUris]; blank until the credits answer lands. */
    val artistNames: List<String> = emptyList(),
    val albumUri: String = "",
    /** The playing track's album name; blank until a source that carries it lands. */
    val albumName: String = "",
    val activeDeviceName: String = "",
    val activeDeviceId: String = "",
    val controllingRemote: Boolean = false,
    val remoteCanSeek: Boolean = true,
    val remoteCanSkipPrev: Boolean = true,
    val remoteCanShuffle: Boolean = true,
    val remoteCanRepeat: Boolean = true,
    val devices: List<ConnectDevice> = emptyList(),
    val queue: List<TrackItem> = emptyList(),
    val queueFromContext: List<TrackItem> = emptyList(),
    val queueBusy: Boolean = false,
    val previousTrack: TrackItem? = null,
    val nextTrack: TrackItem? = null,
    /** Whether autoplay will seed more when the upcoming queue runs dry —
     *  the next gates read it so an empty queue still answers a skip. */
    val autoplayOnEnd: Boolean = false,
    val queueContext: String = "",
    val queueContextLabel: String = "",
    val contextUri: String = "",
    val contextLabel: String = "",
    val explicit: Boolean = false,
    val musicVideoAvailable: Boolean = false,
    val videoActive: Boolean = false,
    val videoQualities: List<Int> = emptyList(),
    val videoSwitching: Boolean = false,
    val playbackSpeed: Float = 1f,
    val chapters: List<ChapterMarker> = emptyList(),
    val sleepTimer: SleepTimerOption? = null,
    val sleepTimerEndsAtMs: Long = 0L,
)

data class ChapterMarker(
    val title: String,
    val startMs: Long,
    val endMs: Long,
)

/**
 * The audio pipeline for the now-playing sheet: what the decoder reports
 * (measured) and what the serving source declared, in display-ready fields.
 * Zero and blank mean "not stated" — the sheet leaves those lines out.
 */
data class PipelineInfo(
    val sourceKey: String = "",
    val mimeType: String = "",
    val codecs: String = "",
    val sampleRateHz: Int = 0,
    val channels: Int = 0,
    val bitDepth: Int = 0,
    val decoderBitrateBps: Int = 0,
    val declaredBitrateBps: Int = 0,
    val declaredQuality: String = "",
    val fileId: String = "",
    val videoId: String = "",
    val hasDecoder: Boolean = false,
)

enum class QueueEditKind { REMOVE, REORDER, CLEAR, CLEAR_FAILED, BUSY }

data class QueueEditResult(
    val id: Int = 0,
    val kind: QueueEditKind = QueueEditKind.REMOVE,
)

/** One target-loudness pick's answer on the live player: whether the new
 *  correction landed on the buffers at once or waits for the measurement
 *  still running, bumped by its id so the shell toasts it once. */
data class LoudnessTargetFeedback(
    val id: Int = 0,
    val pending: Boolean = false,
)

interface ComposePlayerListener {
    fun onPlayPause() {}
    fun onSkipNext() {}
    fun onSkipPrevious() {}
    fun onSkipToPreviousTrack() {}

    /** Swiping back always lands on the previous track, never restarts the current one. */
    fun onPreviousSwipe() { onSkipPrevious() }
    fun onSeek(positionMs: Long) {}
    fun onLikeToggle() {}
    /** Sets the playing track's liked flag without writing the library: the
     * caller already saved there and only needs the hearts to catch up. */
    fun onLikeSet(liked: Boolean) {}
    fun onShuffleToggle() {}
    /** The shuffle button's long-press: Smart Shuffle alone — on from plain
     *  shuffle, off back to it. The plain tap never passes through here;
     *  see PlaybackBridge.toggleShuffle for why it must stay two-way. */
    fun onShuffleSmartToggle() {}
    fun onRepeatToggle() {}
    fun onTrackSelect(title: String, artist: String) {}
    fun onPlayUri(uri: String) {}
    fun onPlayTrack(uri: String, contextUri: String, index: Int) { onPlayUri(uri) }
    fun onPlayLocalQueue(entries: List<TrackDownloads.LocalFileEntry>, startIndex: Int): Boolean = false
    fun onShufflePlay(contextUri: String, firstUri: String) { onPlayTrack(firstUri, contextUri, 0) }
    fun onListRendered(uris: List<String>) {}
    fun onQueueAdd(uri: String) {}
    fun onQueueAddNext(uri: String) {}
    fun onQueueHideRecommendation(uri: String) {}
    fun onSelectDevice(deviceId: String) {}
    fun onVolumeChange(deviceId: String, level: Float) {}
    fun onBroadcastNameChanged() {}
    fun onDeviceSheetVisible(visible: Boolean) {}
    fun onScanLocalNetworkDevices() {}
    fun onQueueSet(uris: List<String>) {}
    fun onQueueClear() {}
    fun onSearch(query: String) {}
    fun onLoadPlaylist(uri: String) {}
    fun onLoadAlbum(uri: String, albumName: String = "", artist: String = "") {}
    fun onLoadArtist(uri: String, artistName: String = "") {}
    fun onRefreshLibrary() {}
    fun onRefreshHome() {}
    fun onSwitchVideo(toVideo: Boolean) {}
    fun onVideoQuality(height: Int) {}
    fun onVideoSurface(surface: android.view.Surface?) {}
    fun onPlaybackSpeed(speed: Float) {}
    fun onSkipSeek(deltaMs: Long) {}
    fun onPlayEpisode(uri: String, contextUri: String, hasVideo: Boolean) {}
    /** Starts the episode (or seeks it, when it is already the playing one) at [positionMs]. */
    fun onPlayEpisodeAtPosition(uri: String, contextUri: String, hasVideo: Boolean, positionMs: Long) {
        onPlayEpisode(uri, contextUri, hasVideo)
    }
    fun onSleepTimer(option: SleepTimerOption) {}
}

internal enum class FolderMode { CREATE, RENAME, PICKER }

internal data class FolderDraft(
    val mode: FolderMode,
    val folderUri: String = "",
    val title: String = "",
    val folders: List<Pair<String, String>> = emptyList(),
)

data class DeleteAsk(
    val title: String,
    val message: String,
    val onConfirm: () -> Unit,
)

internal data class PlaybackOrigin(
    val screen: ShellScreen,
    val label: String,
)

internal class ShellUiFlags {
    var isProfileDrawerOpen by mutableStateOf(false)
    var isProfileFollowOpen by mutableStateOf(false)
    var isAccountsSheetOpen by mutableStateOf(false)
    var isTrackOptionsOpen by mutableStateOf(false)
    var isTrackOptionsFromPlayer by mutableStateOf(false)
    var isPlaylistOptionsOpen by mutableStateOf(false)
    var isPlaylistEditMode by mutableStateOf(false)
    var isAlbumOptionsOpen by mutableStateOf(false)
    var isArtistOptionsOpen by mutableStateOf(false)
    var isShowOptionsOpen by mutableStateOf(false)
    var isEpisodeOptionsOpen by mutableStateOf(false)
    var isArtistOptionsFromPlayer by mutableStateOf(false)
    var isArtistOptionsFromList by mutableStateOf(false)
    var isSortSheetOpen by mutableStateOf(false)
    var isCreateSheetOpen by mutableStateOf(false)
    var isDeviceSheetOpen by mutableStateOf(false)
    var isQueueSheetOpen by mutableStateOf(false)
    var isSleepTimerOpen by mutableStateOf(false)
    var isCanvasResolutionSheetOpen by mutableStateOf(false)
    var isAudioPipelineSheetOpen by mutableStateOf(false)
    var isLyricsProviderSheetOpen by mutableStateOf(false)
    var isArtistAboutOpen by mutableStateOf(false)
    var isDiscographyOpen by mutableStateOf(false)
    var isCreditsOpen by mutableStateOf(false)
    var isAddToPlaylistOpen by mutableStateOf(false)
    var isRenamePlaylistDialogOpen by mutableStateOf(false)
    var isCreatePlaylistOpen by mutableStateOf(false)
    var isContributorsOpen by mutableStateOf(false)
    var isLogcatOpen by mutableStateOf(false)
    var isArtistListOpen by mutableStateOf(false)

    /** The home screen's arrange mode, entered from Settings and left with
     *  its Done pill or the back gesture — the home screen itself is the
     *  arrangement's live preview. */
    var isHomeArrangeMode by mutableStateOf(false)

    /** The locked stream's failure toast asks for Settings > More with the
     *  stream sources sheet already open; these one-shots carry that ask
     *  into the settings screen, and clear the moment it takes them. */
    var settingsDirectCategory by mutableStateOf<Int?>(null)
    var isStreamSourcesDirectOpen by mutableStateOf(false)

    /** The settings' "test startup notice" preview. Lives here, above every
     *  screen, so the expanded pill floats over the mini player instead of
     *  being covered by it — the same defect the real notice had. */
    var isNoticePreviewOpen by mutableStateOf(false)
}

internal class ShellActiveEntity {
    var playlistTitle by mutableStateOf("")
    var playlistUri by mutableStateOf("")
    var playlistCoverUrl by mutableStateOf<String?>(null)
    var albumCoverUrl by mutableStateOf<String?>(null)
    var albumUri by mutableStateOf("")
    var albumTitle by mutableStateOf("")
    var albumArtist by mutableStateOf("")
    var albumYear by mutableStateOf("")
    var albumReleaseDate by mutableStateOf("")
    var albumColor by mutableStateOf(EncoreColors.CardGray)
    var artistName by mutableStateOf("")
    var artistUri by mutableStateOf("")
    var artistAvatarUrl by mutableStateOf<String?>(null)
    var categoryTitle by mutableStateOf("")
    var categoryUri by mutableStateOf("")
    var categoryColor by mutableStateOf(Color(0xFF148A08))
    var showUri by mutableStateOf("")
    var episodeUri by mutableStateOf("")
    var folderUri by mutableStateOf("")
    var folderTitle by mutableStateOf("")
}

internal class ShellNavState {
    private var _currentScreen by mutableStateOf(ShellScreen.HOME)
    var currentScreenKey by mutableStateOf("root_home")
        private set
    private var keyCounter = 0L

    var currentScreen: ShellScreen
        get() = _currentScreen
        set(value) {
            if (_currentScreen != value) {
                currentScreenKey = when (value) {
                    ShellScreen.HOME -> "root_home"
                    ShellScreen.SEARCH -> "root_search"
                    ShellScreen.LIBRARY -> "root_library"
                    else -> "${value.name}_${++keyCounter}"
                }
                _currentScreen = value
            }
        }

    fun openScreen(screen: ShellScreen, entityKey: String) {
        currentScreenKey = "${entityKey}_${++keyCounter}"
        _currentScreen = screen
    }

    fun restoreScreen(screen: ShellScreen, key: String) {
        currentScreenKey = key.ifBlank {
            when (screen) {
                ShellScreen.HOME -> "root_home"
                ShellScreen.SEARCH -> "root_search"
                ShellScreen.LIBRARY -> "root_library"
                else -> "${screen.name}_${++keyCounter}"
            }
        }
        _currentScreen = screen
    }

    var selectedNavIndex by mutableIntStateOf(0)
    var isPlayerExpanded by mutableStateOf(false)
    val backStack = mutableStateListOf<BackStackItem>()
    val homeListState = LazyListState()
    val libraryListState = LazyListState()
    val searchListState = LazyListState()
}

internal class ShellLocalState {
    var isPlaying by mutableStateOf(false)
    var trackTitle by mutableStateOf("")
    var artist by mutableStateOf("")
    val lyricsFullscreen = mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)
    var positionMs by mutableLongStateOf(0L)
    var isLiked by mutableStateOf(false)
    var shuffleMode by mutableStateOf(ShuffleMode.OFF)
    var repeatMode by mutableStateOf(RepeatMode.OFF)
    var device by mutableStateOf("")
    var trackForOptions by mutableStateOf<TrackItem?>(null)
    var trackOptionsPlaybackPlaylist by mutableStateOf("")
    var trackTasteExcluded by mutableStateOf<Boolean?>(null)
    var trackOptionsPlays by mutableStateOf<Long?>(null)
    var artistOptionsName by mutableStateOf("")
    var artistOptionsUri by mutableStateOf("")
    var artistOptionsAvatarUrl by mutableStateOf<String?>(null)
    var artistOptionsFollowed by mutableStateOf<Boolean?>(null)
    var sortOption by mutableStateOf(LibrarySortOption.RECENTS)
    var sortDirection by mutableStateOf(SortDirection.DESCENDING)
    var playbackOrigin by mutableStateOf<PlaybackOrigin?>(null)
    var libraryItemOptions by mutableStateOf<EntityOptions?>(null)
    var activeFolderOptionsItem by mutableStateOf<LibraryItem?>(null)
    var activeFolderOptionsNested by mutableStateOf(false)
    var activeEntityInsideFolder by mutableStateOf(false)
    var deleteAsk by mutableStateOf<DeleteAsk?>(null)
    var folderDraft by mutableStateOf<FolderDraft?>(null)
    var playlistCreateName by mutableStateOf("My Playlist")
    var creditsTrack by mutableStateOf<TrackItem?>(null)
    var artistListTrack by mutableStateOf<TrackItem?>(null)
    var addTrackTarget by mutableStateOf<TrackItem?>(null)
    var sleepTimer by mutableStateOf<SleepTimerOption?>(null)
    var sleepTimerEndsAtMs by mutableLongStateOf(0L)
}


internal fun entityUrl(uri: String): String? {
    if (!uri.startsWith("spotify:")) return null
    val type = uri.removePrefix("spotify:").substringBefore(":")
    val id = uri.substringAfterLast(":")
    return if (type.isNotBlank() && id.isNotBlank()) "https://open.spotify.com/$type/$id" else null
}

internal fun isCollectionUri(uri: String): Boolean =
    uri.startsWith("spotify:collection:") ||
        uri.endsWith(":collection") ||
        uri == "spotify:user:@:collection"

data class ShellDeepLink(
    val kind: String,
    val uri: String,
    val query: String = "",
)
