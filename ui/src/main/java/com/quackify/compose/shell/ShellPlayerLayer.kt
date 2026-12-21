package com.quackify.compose.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.quackify.backend.model.EpisodeComment
import com.quackify.backend.model.ShowDetail
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.components.RepeatMode
import com.quackify.compose.components.ShuffleMode
import com.quackify.compose.player.LyricsOptions
import com.quackify.compose.player.TimeSyncedLyric
import com.quackify.compose.player.TranscriptLine
import com.quackify.compose.playlist.TrackItem
import com.quackify.compose.sheets.BluetoothAudio
import com.quackify.compose.sheets.DeviceIcons
import com.quackify.compose.util.rememberDominantColor
import com.quackify.compose.util.rememberIsOffline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import com.quackify.backend.core.util.runSuspendCatching


internal class ShellPlayerEnv(
    val flags: ShellUiFlags,
    val local: ShellLocalState,
    val navController: ShellNavController,
    val playbackState: ComposePlaybackState?,
    val progressState: PlaybackProgress?,
    val playerListener: ComposePlayerListener?,
    val shellScope: CoroutineScope,
    val currentScreen: ShellScreen,
    val isPlayerExpanded: Boolean,
    val setIsPlayerExpanded: (Boolean) -> Unit,
    val setCurrentScreen: (ShellScreen) -> Unit,
    val pushCurrentState: () -> Unit,
    val navBackStack: SnapshotStateList<BackStackItem>,
    val selectedNavIndex: Int,
    val setSelectedNavIndex: (Int) -> Unit,
    val searchFieldFocusRequester: FocusRequester,
    val navItems: List<NavItem>,
    val playerIdentity: PlayerIdentity,
    val currentTrackTitle: String,
    val currentArtist: String,
    val isPlaying: Boolean,
    val isBuffering: Boolean,
    val isLiked: Boolean,
    val currentCoverUrl: String,
    val currentShuffleMode: ShuffleMode,
    val currentRepeatMode: RepeatMode,
    val connectedDevice: String,
    val resolvedAlbumUri: String,
    val resolvedArtistUri: String,
    val currentAlbumName: String,
    val nowPlayingMonthlyListeners: String,
    val nowPlayingArtistBio: String,
    val nowPlayingArtistImageUrl: String?,
    val nowPlayingArtistLoading: Boolean = false,
    val nowPlayingArtistFollowed: Boolean?,
    val nowPlayingShow: ShowDetail? = null,
    val nowPlayingComments: List<EpisodeComment> = emptyList(),
    val onCommentsRefresh: (() -> Unit)? = null,
    val onEpisodeComment: (suspend (String) -> Boolean)? = null,
    val onLoadCommentReplies: (suspend (String, String?) -> com.quackify.backend.model.EpisodeCommentReplies?)? = null,
    val onCommentReaction: (suspend (String, String) -> Boolean)? = null,
    val onRemoveCommentReaction: (suspend (String) -> Boolean)? = null,
    val onLoadCommentReactions: (suspend (String) -> com.quackify.backend.model.EpisodeCommentReactions?)? = null,
    val selfUserUri: String = "",
    val onDeleteComment: (suspend (String) -> Boolean)? = null,
    val nowPlayingLyrics: List<TimeSyncedLyric>,
    val nextTrackLyrics: List<TimeSyncedLyric> = emptyList(),
    val nowPlayingTranscript: List<TranscriptLine>,
    val lyricsProviderName: String = "",
    val lyricsBackgroundColor: Int? = null,
    val lyricsTextColor: Int? = null,
    val lyricsHighlightTextColor: Int? = null,
    val canvasFilePath: String?,
    val isCanvasAllowed: Boolean,
    val isCanvasEnabled: Boolean,
    val videoFullscreen: Boolean,
    val playbackOrigin: PlaybackOrigin?,
    val handlePlayPause: () -> Unit,
    val handleSkipNext: () -> Unit,
    val handleSkipPrevious: () -> Unit,
    val handleSkipToPreviousTrack: () -> Unit,
    val handlePreviousSwipe: () -> Unit,
    val onOfflineBlocked: () -> Unit = {},
    val onCanvasToggle: ((Boolean) -> Unit)?,
    val onToggleVideoFullscreen: ((Boolean) -> Unit)?,
    val onArtistFollowToggle: ((String, Boolean) -> Unit)?,
    val onShowFollowToggle: ((String, Boolean) -> Unit)? = null,
    val onAddToPlaylist: ((TrackItem) -> Unit)?,
    val onHeartTap: ((TrackItem, Boolean) -> Unit)? = null,
    val onHeartLongPress: ((TrackItem) -> Unit)? = null,
    val openAlbum: (String, String, String) -> Unit,
    val openArtist: (String, String) -> Unit,
    val openPlaylist: (String, String, String?) -> Unit = { _, _, _ -> },
    val openShow: (String) -> Unit,
    val shareEntity: (String) -> Unit,
    val copyTrackTitle: (String) -> Unit = {},
)

/**
 * The mini-player bar and the expanded now-playing screen, extracted from
 * EncoreAppShell so that composable stays under the JIT method-size limit.
 */
@Composable
internal fun BoxScope.ShellPlayerLayer(
    env: ShellPlayerEnv,
    docked: Boolean = false,
    landscapeDual: Boolean = false,
) {
    val bottomBarModifier = Modifier.align(Alignment.BottomCenter)
    val offlineState = rememberIsOffline()
    val androidContext = LocalContext.current
    val playbackState = env.playbackState
    val progressState = env.progressState
    val currentProgress = progressState?.progress ?: env.local.progress
    val currentPositionMs = progressState?.positionMs ?: env.local.positionMs
    val durationMs = progressState?.durationMs ?: 0L

    val nowPlayingDominantColor by rememberDominantColor(
        imageUrl = env.currentCoverUrl,
        fallbackSeed = env.currentTrackTitle + env.currentArtist,
        defaultColor = Color(0xFF432371)
    )

    val effectiveConnectedDevice = playbackState?.connectedDevice?.takeIf { it.isNotBlank() }
    val activeDevice = playbackState?.devices?.firstOrNull { it.active || it.id == playbackState.activeDeviceId }
        ?: playbackState?.devices?.firstOrNull { it.name == effectiveConnectedDevice }
    val activeDeviceKind = activeDevice?.kind
    val activeDeviceLocal = activeDevice?.local ?: true
    // The button asks the connect sheet's own question — what shape does the
    // sink the sound rides on have — so a classic A2DP headphone reads as
    // headphones here too, instead of falling back to the local row's
    // coarse speaker kind. The remember re-reads whenever the connected
    // label moves, which is exactly when the sink changed.
    val bluetoothIcon = if (activeDeviceLocal) {
        remember(effectiveConnectedDevice, activeDeviceLocal) {
            BluetoothAudio.connectedStatus(androidContext)
        }?.iconRes
    } else {
        null
    }
    val activeDeviceIconRes = DeviceIcons.activeDeviceIcon(
        activeDeviceKind, activeDeviceLocal, bluetoothIcon
    )

    if (!env.flags.isPlaylistEditMode && env.currentScreen != ShellScreen.ADD_TRACKS &&
        !env.flags.isLogcatOpen && !landscapeDual
    ) {
        ShellBottomBar(
            title = env.playerIdentity.title,
            artist = env.playerIdentity.artist,
            isPlaying = env.isPlaying,
            isBuffering = env.isBuffering,
            progress = currentProgress,
            isLiked = env.isLiked,
            coverUrl = env.currentCoverUrl,
            coverColor = nowPlayingDominantColor,
            isExplicit = playbackState?.explicit ?: false,
            isSmartShuffle = playbackState?.isEnhanced ?: false,
            connectedDevice = effectiveConnectedDevice,
            connectedDeviceKind = activeDeviceKind,
            connectedDeviceIconRes = activeDeviceIconRes,
            isBluetoothDevice = playbackState?.isBluetoothOutput == true,
            isRemoteDevice = playbackState?.controllingRemote == true,
            canSkipNext = playbackState?.canSkipNext ?: true,
            navItems = env.navItems,
            currentNavIndex = env.selectedNavIndex,
            onNavSelect = { index ->
                if (index == 1 && offlineState.value) {
                    env.onOfflineBlocked()
                } else {
                    env.setSelectedNavIndex(index)
                    when (index) {
                        0 -> if (env.currentScreen != ShellScreen.HOME) {
                            env.navBackStack.clear()
                            env.setCurrentScreen(ShellScreen.HOME)
                        } else {
                            env.shellScope.launch { env.navController.nav.homeListState.animateScrollToItem(0) }
                        }
                        1 -> if (env.currentScreen != ShellScreen.SEARCH) {
                            env.navBackStack.clear()
                            env.setCurrentScreen(ShellScreen.SEARCH)
                        } else {
                            runSuspendCatching { env.searchFieldFocusRequester.requestFocus() }
                        }
                        2 -> if (env.currentScreen != ShellScreen.LIBRARY) {
                            env.navBackStack.clear()
                            env.setCurrentScreen(ShellScreen.LIBRARY)
                        } else {
                            env.shellScope.launch { env.navController.nav.libraryListState.animateScrollToItem(0) }
                        }
                    }
                }
            },
            onSearchDoubleTap = {
                runSuspendCatching { env.searchFieldFocusRequester.requestFocus() }
            },
            onPlayPause = env.handlePlayPause,
            onLike = {
                val playingUri = playbackState?.trackUri.orEmpty()
                val playingTrack = TrackItem(
                    title = env.currentTrackTitle,
                    artist = env.currentArtist,
                    uri = playingUri,
                    imageUrl = env.currentCoverUrl.takeIf { it.isNotBlank() },
                    saved = env.isLiked
                )
                env.onHeartTap?.invoke(playingTrack, env.isLiked)
            },
            onLikeLongClick = {
                val playingUri = playbackState?.trackUri.orEmpty()
                val playingTrack = TrackItem(
                    title = env.currentTrackTitle,
                    artist = env.currentArtist,
                    uri = playingUri,
                    imageUrl = env.currentCoverUrl.takeIf { it.isNotBlank() },
                    saved = env.isLiked
                )
                env.onHeartLongPress?.invoke(playingTrack)
            },
            onDeviceClick = { env.flags.isDeviceSheetOpen = true },
            onBarClick = { env.setIsPlayerExpanded(true) },
            onSkipNext = env.handleSkipNext,
            onSkipPrevious = env.handleSkipPrevious,
            onSeekFraction = { fraction ->
                // The drag moves the thumb only; the engine follows once the
                // finger lifts, the same moment the expanded screen seeks.
                if (durationMs > 0L) {
                    if (env.playerListener != null) {
                        env.playerListener.onSeek((fraction * durationMs).toLong())
                    } else {
                        env.local.progress = fraction
                        env.local.positionMs = (fraction * durationMs).toLong()
                    }
                }
            },
            hasTrack = env.playerIdentity.trackLoaded,
            // Arranging hides the player outright — its Done pill once had
            // to climb over it — while the navigation bar stays, inert.
            showMiniPlayer = env.playerIdentity.trackLoaded && !docked &&
                // Arranging hides the player outright, and so does expanding
                // it: the full screen covers the bar whole, and its mesh
                // kept ticking underneath for no one.
                !env.flags.isHomeArrangeMode && !env.isPlayerExpanded,
            navEnabled = !env.flags.isHomeArrangeMode,
            modifier = bottomBarModifier
        )
    }

    if (!docked) {
        // Conditional composition, not `enabled = ...`: the back dispatcher
        // is LIFO by the moment a callback is ADDED, and BackHandler adds its
        // callback once, on first composition. A callback registered here at
        // app start loses to any screen-level handler added later (Settings'
        // category, a playlist's search mode), so the first back press
        // navigated the screen hidden under the player and only the second
        // one collapsed it. Composing the handler only while the player is
        // actually expanded re-adds it at that moment, making it the newest
        // callback - it then wins over those screen handlers. Handlers inside
        // the player content (lyrics fullscreen) and the sheets/overlays
        // hosts compose after this one, so they stay newer and still win.
        // landscapeDual keeps the player as a persistent side pane rather
        // than an overlay, so back there must keep navigating the content.
        if (!landscapeDual && env.isPlayerExpanded && !env.flags.isLogcatOpen) {
            BackHandler {
                env.setIsPlayerExpanded(false)
            }
        }
        NowPlayingScreenLayer(
            env = env,
            visible = env.isPlayerExpanded && !env.flags.isLogcatOpen,
            docked = false,
            landscapeDual = landscapeDual,
            modifier = Modifier
        )
    }
}

@Composable
internal fun ShellDockedPlayer(env: ShellPlayerEnv, modifier: Modifier = Modifier) {
    if (!env.playerIdentity.trackLoaded) return
    NowPlayingScreenLayer(
        env = env,
        visible = !env.flags.isLogcatOpen,
        docked = true,
        modifier = modifier.fillMaxSize()
    )
}

@Composable
private fun NowPlayingScreenLayer(
    env: ShellPlayerEnv,
    visible: Boolean,
    docked: Boolean,
    landscapeDual: Boolean = false,
    modifier: Modifier
) {
    val androidContext = LocalContext.current
    val playbackState = env.playbackState
    val progressState = env.progressState
    val currentProgress = progressState?.progress ?: env.local.progress
    val currentPositionMs = progressState?.positionMs ?: env.local.positionMs
    val durationMs = progressState?.durationMs ?: 0L
    val isLocalFileTrack = playbackState?.trackUri.orEmpty().startsWith("local:")
    val nowPlayingDominantColor by rememberDominantColor(
        imageUrl = env.currentCoverUrl,
        fallbackSeed = env.currentTrackTitle + env.currentArtist,
        defaultColor = Color(0xFF432371)
    )
    val bridgeContextLabel = playbackState?.queueContextLabel?.takeIf { it.isNotBlank() }
        ?: playbackState?.contextLabel?.takeIf { it.isNotBlank() }
        ?: ""
    val (contextHeader, contextSub) = nowPlayingContext(
        trackLoaded = env.playerIdentity.trackLoaded,
        origin = env.playbackOrigin,
        contextUri = playbackState?.contextUri,
        contextLabel = bridgeContextLabel,
    )
    val remoteCtl = playbackState?.controllingRemote == true
    val effectiveCanShuffle = if (remoteCtl) playbackState?.remoteCanShuffle ?: true else playbackState?.canShuffle ?: true
    val effectiveCanRepeat = if (remoteCtl) playbackState?.remoteCanRepeat ?: true else playbackState?.canRepeat ?: true
    val effectiveCanSkipPrevious = if (remoteCtl) playbackState?.remoteCanSkipPrev ?: true else true
    val effectiveCanSkipNext = playbackState?.canSkipNext ?: true
    val effectiveCanSeek = if (remoteCtl) playbackState?.remoteCanSeek ?: true else true

    LaunchedEffect(visible, docked, landscapeDual) {
        if (!visible && !docked && !landscapeDual) env.local.lyricsFullscreen.value = false
    }
    ShellNowPlaying(
        visible = visible,
        docked = docked,
        landscapeDual = landscapeDual,
        modifier = modifier,
        lyricsFullscreenState = env.local.lyricsFullscreen,
        title = env.playerIdentity.title,
        artist = env.playerIdentity.artist,
        contextHeader = contextHeader,
        contextSub = contextSub,
        isPlaying = env.isPlaying,
        isBuffering = env.isBuffering,
        progress = currentProgress,
        durationMs = durationMs,
        positionMs = currentPositionMs,
        dominantColor = nowPlayingDominantColor,
        isLiked = env.isLiked,
        isExplicit = playbackState?.explicit ?: false,
        monthlyListeners = env.nowPlayingMonthlyListeners,
        artistBio = env.nowPlayingArtistBio,
        artistImageUrl = env.nowPlayingArtistImageUrl,
        artistImageLoading = env.nowPlayingArtistLoading,
        isArtistFollowing = env.nowPlayingArtistFollowed == true,
        nowPlayingShow = env.nowPlayingShow,
        nowPlayingComments = env.nowPlayingComments,
        onCommentsRefresh = { env.onCommentsRefresh?.invoke() },
        onEpisodeComment = { text -> env.onEpisodeComment?.invoke(text) ?: false },
        onLoadCommentReplies = { commentUri, pageToken ->
            env.onLoadCommentReplies?.invoke(commentUri, pageToken)
        },
        onCommentReaction = { commentUri, emoji ->
            env.onCommentReaction?.invoke(commentUri, emoji) ?: false
        },
        onRemoveCommentReaction = { commentUri ->
            env.onRemoveCommentReaction?.invoke(commentUri) ?: false
        },
        onLoadCommentReactions = { commentUri ->
            env.onLoadCommentReactions?.invoke(commentUri)
        },
        selfUserUri = env.selfUserUri,
        onDeleteComment = { commentUri ->
            env.onDeleteComment?.invoke(commentUri) ?: false
        },
        onArtistFollowToggle = { follow ->
            if (playbackState?.trackUri.orEmpty().startsWith("spotify:episode:")) {
                val showUri = env.nowPlayingShow?.uri.orEmpty()
                if (showUri.startsWith("spotify:show:")) {
                    env.onShowFollowToggle?.invoke(showUri, follow)
                }
            } else if (env.resolvedArtistUri.startsWith("spotify:artist:")) {
                env.onArtistFollowToggle?.invoke(env.resolvedArtistUri, follow)
            }
        },
        // The master switch gates the lyrics list itself; the under-cover
        // toggle only hides the preview line, and both read live state so a
        // Settings change applies to the open player without a reopen.
        lyrics = if (LyricsOptions.enabled) env.nowPlayingLyrics else emptyList(),
        nextTrackLyrics = if (LyricsOptions.enabled) env.nextTrackLyrics else emptyList(),
        transcript = env.nowPlayingTranscript,
        lyricsProviderName = if (LyricsOptions.enabled) env.lyricsProviderName else "",
        lyricsBackgroundColor = if (LyricsOptions.enabled) env.lyricsBackgroundColor else null,
        lyricsTextColor = if (LyricsOptions.enabled) env.lyricsTextColor else null,
        lyricsHighlightTextColor = if (LyricsOptions.enabled) env.lyricsHighlightTextColor else null,
        lyricsPreview = LyricsOptions.preview,
        lyricsCard = LyricsOptions.card,
        previousTrack = playbackState?.previousTrack,
        nextTrack = playbackState?.nextTrack,
        autoplayOnEnd = playbackState?.autoplayOnEnd ?: false,
        canvasFilePath = env.canvasFilePath,
        isCanvasAllowed = env.isCanvasAllowed,
        isCanvasEnabled = env.isCanvasEnabled,
        onCanvasToggle = { on -> env.onCanvasToggle?.invoke(on) },
        musicVideoAvailable = playbackState?.musicVideoAvailable ?: false,
        videoActive = playbackState?.videoActive ?: false,
        streamSource = playbackState?.streamSource.orEmpty(),
        videoQualities = playbackState?.videoQualities.orEmpty(),
        videoSwitching = playbackState?.videoSwitching ?: false,
        onSwitchVideo = { to -> env.playerListener?.onSwitchVideo(to) },
        videoFullscreen = env.videoFullscreen,
        onToggleVideoFullscreen = { on -> env.onToggleVideoFullscreen?.invoke(on) },
        onVideoQuality = { height -> env.playerListener?.onVideoQuality(height) },
        onVideoSurface = { surface -> env.playerListener?.onVideoSurface(surface) },
        isEpisode = playbackState?.trackUri.orEmpty().startsWith("spotify:episode:"),
        playbackSpeed = playbackState?.playbackSpeed ?: 1f,
        chapters = playbackState?.chapters.orEmpty(),
        onPlaybackSpeed = { speed -> env.playerListener?.onPlaybackSpeed(speed) },
        onSkipSeek = { delta -> env.playerListener?.onSkipSeek(delta) },
        isEnhancedTrack = playbackState?.isEnhanced ?: false,
        shuffleMode = env.currentShuffleMode,
        repeatMode = env.currentRepeatMode,
        canShuffle = effectiveCanShuffle,
        canSmartShuffle = playbackState?.canSmartShuffle ?: false,
        canRepeat = effectiveCanRepeat,
        canSkipPrevious = effectiveCanSkipPrevious,
        canSkipNext = effectiveCanSkipNext,
        canSeek = effectiveCanSeek,
        connectedDevice = env.connectedDevice,
        coverUrl = env.currentCoverUrl,
        onCollapse = { env.setIsPlayerExpanded(false) },
        onExpandPlayer = { env.setIsPlayerExpanded(true) },
        onPlayPause = env.handlePlayPause,
        onSkipNext = env.handleSkipNext,
        onSkipPrevious = env.handleSkipPrevious,
        onSkipToPreviousClick = env.handleSkipToPreviousTrack,
        onPreviousSwipe = env.handlePreviousSwipe,
        onLike = {
            val playingTrack = TrackItem(
                title = env.currentTrackTitle,
                artist = env.currentArtist,
                uri = playbackState?.trackUri.orEmpty(),
                imageUrl = env.currentCoverUrl.takeIf { it.isNotBlank() },
                saved = env.isLiked
            )
            env.onHeartTap?.invoke(playingTrack, env.isLiked)
        },
        onLikeLongClick = {
            val playingTrack = TrackItem(
                title = env.currentTrackTitle,
                artist = env.currentArtist,
                uri = playbackState?.trackUri.orEmpty(),
                imageUrl = env.currentCoverUrl.takeIf { it.isNotBlank() },
                saved = env.isLiked
            )
            env.onHeartLongPress?.invoke(playingTrack)
        },
        onShuffle = { if (env.playerListener != null) env.playerListener.onShuffleToggle() else env.local.shuffleMode = env.local.shuffleMode.next() },
        onShuffleSmart = { env.playerListener?.onShuffleSmartToggle() },
        onRepeat = { if (env.playerListener != null) env.playerListener.onRepeatToggle() else env.local.repeatMode = env.local.repeatMode.next() },
        onSeek = { p -> if (env.playerListener != null) env.playerListener.onSeek((p * durationMs).toLong()) else { env.local.progress = p; env.local.positionMs = (p * durationMs).toLong() } },
        onMore = {
            env.local.trackForOptions = TrackItem(
                title = env.currentTrackTitle,
                artist = env.currentArtist,
                isExplicit = playbackState?.explicit ?: false,
                uri = playbackState?.trackUri.orEmpty(),
                imageUrl = env.currentCoverUrl.takeIf { it.isNotBlank() },
                saved = env.isLiked,
                albumUri = env.resolvedAlbumUri,
                albumName = env.currentAlbumName,
                artistUri = env.resolvedArtistUri,
                artistUris = playbackState?.artistUris.orEmpty(),
            )
            env.local.trackOptionsPlaybackPlaylist = playbackState?.contextUri.orEmpty()
                .takeIf { it.startsWith("spotify:playlist:") }.orEmpty()
            env.flags.isTrackOptionsFromPlayer = true
            env.flags.isTrackOptionsOpen = true
        },
        onQueue = { env.flags.isQueueSheetOpen = true },
        onDevice = { env.flags.isDeviceSheetOpen = true },
        onShare = { playbackState?.trackUri?.takeIf { it.isNotBlank() }?.let { uri -> env.shareEntity(uri) } },
        onTitleClick = {
            env.setIsPlayerExpanded(false)
            env.openAlbum(env.currentTrackTitle, env.currentArtist, env.resolvedAlbumUri)
        },
        onTitleLongClick = { env.copyTrackTitle(env.currentTrackTitle) },
        onArtistClick = if (isLocalFileTrack) null else ({
            // A tap jumps straight into the artist page when the track names
            // one artist; two or more credited artists open the picker sheet
            // so each artist has their own row instead. Podcast episodes
            // credit a show rather than artists, so the tap opens the show.
            val showUri = env.nowPlayingShow?.uri.orEmpty()
                .takeIf { it.startsWith("spotify:show:") }
            val uris = env.playbackState?.artistUris.orEmpty()
                .filter { it.startsWith("spotify:artist:") }
            when {
                showUri != null && uris.isEmpty() -> {
                    env.setIsPlayerExpanded(false)
                    env.openShow(showUri)
                }
                uris.size > 1 -> {
                    env.local.artistListTrack = null
                    env.flags.isArtistListOpen = true
                }
                else -> {
                    env.setIsPlayerExpanded(false)
                    env.openArtist(env.currentArtist, env.resolvedArtistUri)
                }
            }
        }),
        onArtistLongClick = if (isLocalFileTrack) null else ({
            // Long-press mirrors the tap: the picker for a multi-artist
            // credit, the follow / ban / radio / share options sheet for one.
            // Episodes have no artist image, so the show cover stands in.
            val uris = env.playbackState?.artistUris.orEmpty()
                .filter { it.startsWith("spotify:artist:") }
            if (uris.size > 1) {
                env.local.artistListTrack = null
                env.flags.isArtistListOpen = true
            } else {
                env.local.artistOptionsName = env.currentArtist
                env.local.artistOptionsUri = env.resolvedArtistUri
                env.local.artistOptionsAvatarUrl = env.nowPlayingArtistImageUrl
                    ?: env.nowPlayingShow?.imageUrl?.takeIf { it.isNotBlank() }
                env.local.artistOptionsFollowed = env.nowPlayingArtistFollowed
                env.flags.isArtistOptionsFromPlayer = true
                env.flags.isArtistOptionsOpen = true
            }
        }),
        onContextClick = playbackState?.contextUri
            ?.takeIf {
                it.startsWith("spotify:playlist:") ||
                    it.startsWith("spotify:album:") ||
                    it.startsWith("spotify:artist:") ||
                    it.startsWith("spotify:show:") ||
                    it == "spotify:collection:tracks" ||
                    (it.startsWith("spotify:user:") && it.endsWith(":collection")) ||
                    it.startsWith("local:")
            }
            ?.let { rawUri ->
                {
                    val ctxName = contextSub
                    val normalizedUri = if (rawUri.startsWith("spotify:user:") && rawUri.endsWith(":collection")) {
                        "spotify:collection:tracks"
                    } else {
                        rawUri
                    }
                    env.setIsPlayerExpanded(false)
                    when {
                        normalizedUri.startsWith("spotify:album:") ->
                            env.openAlbum(ctxName.ifBlank { env.currentAlbumName }, env.currentArtist, normalizedUri)
                        normalizedUri.startsWith("spotify:artist:") ->
                            env.openArtist(ctxName.ifBlank { env.currentArtist }, normalizedUri)
                        normalizedUri.startsWith("spotify:show:") ->
                            env.openShow(normalizedUri)
                        else ->
                            env.openPlaylist(ctxName, normalizedUri, null)
                    }
                }
            }
    )
}
