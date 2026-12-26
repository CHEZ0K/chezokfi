package com.quackify.compose.player

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import com.quackify.compose.components.animatedNavigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import com.quackify.compose.components.animatedStatusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.quackify.backend.core.store.StreamSource
import com.quackify.backend.library.lyrics.translationLanguageName
import com.quackify.compose.R
import com.quackify.compose.components.CanvasVideoPlayer
import com.quackify.compose.components.EncoreArtworkImage
import com.quackify.compose.components.ShimmerBlock
import com.quackify.compose.components.ShimmerHost
import com.quackify.compose.components.EncoreExplicitTag
import com.quackify.compose.components.EncoreHeartButton
import com.quackify.compose.components.EncoreIconButton
import com.quackify.compose.components.EncoreMenu
import com.quackify.compose.components.EncoreMenuItem
import com.quackify.compose.components.EncorePlayButton
import com.quackify.compose.components.EncoreRepeatButton
import com.quackify.compose.components.EncoreSmartShuffleButton
import com.quackify.compose.components.MusicVideoSurface
import com.quackify.compose.components.QuackifyToastHost
import com.quackify.compose.components.RepeatMode
import com.quackify.compose.components.ShuffleMode
import com.quackify.compose.components.rememberQuackifyToastState
import com.quackify.compose.playlist.TrackItem
import com.quackify.compose.sheets.DarkSystemBarsSheet
import com.quackify.compose.sheets.BackNotDismissSheet
import com.quackify.compose.sheets.EncoreModalBottomSheet
import com.quackify.compose.sheets.FineTuneSliderPage
import com.quackify.compose.sheets.LyricsProviderSheet
import com.quackify.compose.sheets.LyricsShortcutSheet
import com.quackify.compose.sheets.TranslationLanguageSheet
import com.quackify.compose.shell.ChapterMarker
import com.quackify.compose.theme.EncoreAnimation
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreCornerRadii
import com.quackify.compose.theme.EncoreSpacers
import com.quackify.compose.theme.EncoreTheme
import com.quackify.compose.theme.encoreCardSurface
import com.quackify.compose.util.KeepScreenOnWindow
import com.quackify.compose.util.rememberDominantColor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue
import kotlin.time.Duration.Companion.milliseconds

private const val LANDSCAPE_ARTWORK_PANE_WEIGHT = 0.40f
private const val LANDSCAPE_CONTROLS_PANE_WEIGHT = 0.60f
private const val TABLET_FULLSCREEN_MIN_WIDTH_DP = 600
private const val TABLET_ARTWORK_PANE_WEIGHT = 0.44f
private const val TABLET_CONTENT_PANE_WEIGHT = 0.56f

// A weight of exactly zero reads as unweighted in a Row, so a pane that folds
// away animates down to this hair above it and stays a weighted slot that
// never pops out of the row in a single frame.
private const val TABLET_CONTENT_PANE_FLOOR_WEIGHT = 0.001f
// The yield test only: how far the drag must lean sideways (or upward)
// before the vertical claim gives up on this gesture. The vertical claim
// itself waits for the platform's touch slop, so a scrollable child wins
// the drag when it wants it — the nested half of the dismiss takes over
// from the child's edge instead.
private const val DRAG_AXIS_SLOP_PX = 6f
private const val SNAP_BACK_FLING_VELOCITY = -100f
// A release only counts as a dismiss fling when the finger was really
// moving: a measured pull that eases off under this speed must fall back
// to the distance it pulled, not collapse off its own release speed.
private const val DISMISS_FLING_VELOCITY = 500f
private const val DISMISS_THRESHOLD_DP = 64f
private const val AXIS_UNDECIDED = 0
private const val AXIS_VERTICAL = 2
private const val AXIS_YIELD = 3

/** Reveal choreography: the artwork lands first, then the rest follows. */
private const val REVEAL_MS = 420

/**
 * Ambient Focus: how long the fullscreen player waits for a quiet hand
 * before it steps aside, and how long the stepping takes.
 */
private const val AMBIENT_IDLE_MS = 10_000L
private const val AMBIENT_IDLE_FADE_MS = 350

/**
 * Canvas Focus on arrival: how long the column has to sit parked at its
 * very top — still, past the fling — before the canvas takes the stage on
 * its own. With Idle mode behind it, the canvas now waits the same quiet
 * ten seconds the ambient hand does: a settle that reads as deliberate
 * without ever racing the reader for the chrome, and the tap that opened
 * the player still owns its full window of controls.
 */
private const val CANVAS_TOP_FOCUS_SETTLE_MS = 10_000L

/**
 * How long a fullscreen reader's entrance runs before the player it
 * covers stops drawing. The slide-in still needs the player visible
 * beneath it, so the settle only flips once the reader has fully
 * claimed the screen — and any dismissal flips it back the same frame
 * the exit begins.
 */
private const val READER_SETTLE_MS = 340L
private const val REVEAL_ARTWORK_DELAY_MS = 0
private const val REVEAL_INFO_DELAY_MS = 90
private const val REVEAL_CONTROLS_DELAY_MS = 160
private const val REVEAL_REST_DELAY_MS = 220
private const val REVEAL_RISE_FRACTION = 0.06f

/**
 * Track-change handover: the incoming artwork fades in (from a hair above
 * 1:1) while the outgoing one fades out with the faintest settle-down; the
 * track info rows slide half their height, exactly as the tablet's already
 * do, so every arrangement hands a skip over in one motion language.
 */
private const val NPV_TRACK_CHANGE_IN_MS = 320
private const val NPV_TRACK_CHANGE_OUT_MS = 180

/** Canvas banners are glued to the status bar and zoomed to hide the seam. */
private const val CANVAS_ZOOM = 1.06f
private val HEADER_ROW_HEIGHT = 60.dp
private val PEEK_HEIGHT = 44.dp

/** Episode comments render at most this many rows before the thread scrolls. */
private const val MAX_VISIBLE_COMMENTS = 5

/** Height cap for the scrollable thread: MAX_VISIBLE_COMMENTS rows. */
private val COMMENT_THREAD_MAX_HEIGHT = 380.dp

private val LANDSCAPE_LYRICS_PEEK_HEIGHT = 200.dp

private val TABLET_LYRICS_PEEK_HEIGHT = 260.dp
private val TABLET_LYRICS_EXPANDED_HEIGHT = 560.dp

private val TABLET_CONTROL_WIDE_MIN_WIDTH_DP = 640.dp

private val InkDark = Color(0xFF191414)

/**
 * The lyrics panels and the header row sit straight on the album's dominant
 * color, so white content disappears on light covers (and dark content on
 * dark ones). Pick the ink from the background's luminance.
 */
private fun contrastInk(background: Color): Color =
    if (background.luminance() > 0.4f) InkDark else Color.White

/**
 * Staggered entrance for the player's blocks: each one rises a little and
 * fades in, in the order the eye should follow them - artwork, track info,
 * controls, then everything below. Driven off one shared progress value so
 * the whole reveal reads as a single motion rather than four animations.
 */
@Composable
private fun Modifier.revealAt(
    progress: Float,
    delayFraction: Float
): Modifier {
    val local = ((progress - delayFraction) / (1f - delayFraction)).coerceIn(0f, 1f)
    return this
        .graphicsLayer {
            alpha = local
            translationY = (1f - local) * size.height * REVEAL_RISE_FRACTION
        }
}

@Composable
private fun rememberRevealProgress(): Float {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = REVEAL_MS, easing = EncoreAnimation.DecelerateInterpolator)
        )
    }
    return progress.value
}

/**
 * - Context header ("PLAYING FROM PLAYLIST" with chevron collapse)
 * - 1:1 Album Artwork with swipe-to-skip gesture
 * - Scrubber slider with elapsed and remaining timestamps
 * - 64dp Play/Pause button with Shuffle & Repeat indicators
 * - Connect Device bar with Share & Queue buttons
 * - Lyrics Peek Card with fullscreen expansion
 * - "About the Artist" Card with Verified Artist badge and Follow button
 * - Landscape: two-pane layout with artwork/canvas on the left pane and
 *   scrollable controls, lyrics and artist info on the right pane
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EncoreNowPlayingScreen(
    title: String,
    artist: String,
    albumOrPlaylistContext: String,
    isPlaying: Boolean,
    progress: Float, // 0.0f to 1.0f
    durationMs: Long,
    currentPositionMs: Long,
    isLiked: Boolean,
    isShuffle: Boolean = false,
    isRepeat: Boolean = false,
    canShuffle: Boolean = true,
    canSmartShuffle: Boolean = false,
    canRepeat: Boolean = true,
    canSkipPrevious: Boolean = true,
    canSkipNext: Boolean = true,
    canSeek: Boolean = true,
    connectedDeviceName: String,
    onCollapseClick: () -> Unit,
    onExpandPlayerClick: () -> Unit = {},
    onPlayPauseClick: () -> Unit,
    onSkipNextClick: () -> Unit,
    onSkipPreviousClick: () -> Unit,
    onSwipePreviousClick: () -> Unit = onSkipPreviousClick,
    docked: Boolean = false,
    landscapeDual: Boolean = false,
    onLikeClick: () -> Unit,
    onLikeLongClick: (() -> Unit)? = null,
    onShuffleClick: () -> Unit,
    onShuffleLongClick: (() -> Unit)? = null,
    onRepeatClick: () -> Unit,
    onSeek: (Float) -> Unit,
    onMoreClick: () -> Unit,
    onQueueClick: () -> Unit,
    onDeviceClick: () -> Unit,
    onShareClick: () -> Unit = {},
    onTitleClick: () -> Unit = {},
    onTitleLongClick: (() -> Unit)? = null,
    onArtistClick: (() -> Unit)? = null,
    onArtistLongClick: (() -> Unit)? = null,
    onContextClick: (() -> Unit)? = null,
    canvasFilePath: String? = null,
    isCanvasAllowed: Boolean = true,
    isCanvasEnabled: Boolean = false,
    onCanvasToggle: (Boolean) -> Unit = {},
    musicVideoAvailable: Boolean = false,
    videoActive: Boolean = false,
    streamSource: String = "",
    videoQualities: List<Int> = emptyList(),
    videoSwitching: Boolean = false,
    onSwitchVideo: (Boolean) -> Unit = {},
    videoFullscreen: Boolean = false,
    onToggleVideoFullscreen: (Boolean) -> Unit = {},
    onVideoQuality: (Int) -> Unit = {},
    onVideoSurface: (android.view.Surface?) -> Unit = {},
    isEpisode: Boolean = false,
    playbackSpeed: Float = 1f,
    chapters: List<ChapterMarker> = emptyList(),
    onPlaybackSpeed: (Float) -> Unit = {},
    onSkipSeek: (Long) -> Unit = {},
    modifier: Modifier = Modifier,
    onBanClick: (() -> Unit)? = null,
    contextHeaderTitle: String? = null,
    isExplicit: Boolean = false,
    isEnhancedTrack: Boolean = false,
    shuffleMode: ShuffleMode = if (isShuffle) ShuffleMode.SHUFFLE else ShuffleMode.OFF,
    repeatMode: RepeatMode = if (isRepeat) RepeatMode.REPEAT_ALL else RepeatMode.OFF,
    dominantColor: Color = Color(0xFF432371),
    coverUrl: String? = null,
    isLoading: Boolean = false,
    monthlyListeners: String = "",
    artistBio: String = "",
    artistImageUrl: String? = null,
    artistImageLoading: Boolean = false,
    isArtistFollowing: Boolean = false,
    onArtistFollowToggle: (Boolean) -> Unit = {},
    nowPlayingShow: com.quackify.backend.model.ShowDetail? = null,
    nowPlayingComments: List<com.quackify.backend.model.EpisodeComment> = emptyList(),
    onCommentsRefresh: () -> Unit = {},
    onEpisodeComment: suspend (String) -> Boolean = { false },
    onLoadCommentReplies: suspend (String, String?) -> com.quackify.backend.model.EpisodeCommentReplies? = { _, _ -> null },
    onCommentReaction: suspend (String, String) -> Boolean = { _, _ -> false },
    onRemoveCommentReaction: suspend (String) -> Boolean = { false },
    onLoadCommentReactions: suspend (String) -> com.quackify.backend.model.EpisodeCommentReactions? = { null },
    selfUserUri: String = "",
    onDeleteComment: suspend (String) -> Boolean = { false },
    lyrics: List<TimeSyncedLyric> = emptyList(),
    nextTrackLyrics: List<TimeSyncedLyric> = emptyList(),
    transcript: List<TranscriptLine> = emptyList(),
    lyricsProviderName: String = "",
    lyricsBackgroundColor: Int? = null,
    lyricsTextColor: Int? = null,
    lyricsHighlightTextColor: Int? = null,
    showLyricsPreview: Boolean = true,
    showLyricsCard: Boolean = true,
    previousTrack: TrackItem? = null,
    nextTrack: TrackItem? = null,
    /** Whether autoplay seeds more once the queue runs dry — the swipe gates
     *  read it so an empty queue still answers a swipe. */
    autoplayOnEnd: Boolean = false,
    onSkipToPreviousClick: () -> Unit = {},
    lyricsFullscreenState: androidx.compose.runtime.MutableState<Boolean> = remember { mutableStateOf(false) },
) {
    var isLyricsFullscreen by lyricsFullscreenState
    var isLyricsShareOpen by remember { mutableStateOf(false) }
    var isLyricsMenuOpen by remember { mutableStateOf(false) }
    var isTranslationLanguageSheetOpen by remember { mutableStateOf(false) }
    var isLyricsProviderSheetOpen by remember { mutableStateOf(false) }
    var isTranscriptFullscreen by remember { mutableStateOf(false) }

    BackHandler(enabled = isLyricsFullscreen) { isLyricsFullscreen = false }
    BackHandler(enabled = isTranscriptFullscreen) { isTranscriptFullscreen = false }

    val view = LocalView.current
    val videoKeepContext = LocalContext.current
    DisposableEffect(videoActive) {
        // The video canvas holds the keep-awake like every other owner —
        // through the shared counter — so its disposes can never clear the
        // window flag out from under a hold the reader or the idle stage
        // still carries.
        val window = (videoKeepContext as? Activity)?.window
        val handle = if (videoActive && window != null) KeepScreenOnWindow.acquire(window) else null
        onDispose { handle?.release() }
    }

    val appContext = LocalContext.current.applicationContext
    val realLandscape = view.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val onToggleViewLayout: (() -> Unit)? = if (realLandscape) {
        {
            val dual = PlayerViewOptions.landscapeDualView
            PlayerViewOptions.setLandscapeDualView(appContext, !dual)
            if (dual && docked) onExpandPlayerClick()
        }
    } else {
        null
    }

    if (videoFullscreen && videoActive) {
        Dialog(
            onDismissRequest = { onToggleVideoFullscreen(false) },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            val dialogView = LocalView.current
            LaunchedEffect(dialogView) {
                val window = (dialogView.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
                val controller = WindowCompat.getInsetsController(window, dialogView)
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
            VideoFullscreenLayout(
                title = title,
                transcript = transcript,
                videoQualities = videoQualities,
                onVideoQuality = onVideoQuality,
                onVideoSurface = onVideoSurface,
                progress = progress,
                durationMs = durationMs,
                currentPositionMs = currentPositionMs,
                onSeek = onSeek,
                onSkipSeek = onSkipSeek,
                isLoading = isLoading,
                canSeek = canSeek,
                chapters = chapters,
                isPlaying = isPlaying,
                canSkipPrevious = canSkipPrevious,
                canSkipNext = canSkipNext,
                playbackSpeed = playbackSpeed,
                onPlaybackSpeed = onPlaybackSpeed,
                onPlayPause = onPlayPauseClick,
                onSkipPrevious = onSkipToPreviousClick,
                onSkipNext = onSkipNextClick,
                onExit = { onToggleVideoFullscreen(false) }
            )
        }
        return
    }

    val canvasActive = isCanvasAllowed && isCanvasEnabled && canvasFilePath != null

    val coroutineScope = rememberCoroutineScope()
    val playerOffsetY = remember { Animatable(0f) }
    val scrollState = rememberScrollState()
    val reveal = rememberRevealProgress()

    val activeLyricIndex = remember(currentPositionMs, lyrics) {
        lyrics.indexOfLast { currentPositionMs >= it.startTimeMs }.coerceAtLeast(0)
    }
    val activeLyricLine = lyrics.getOrNull(activeLyricIndex)
    val activeLyricText = activeLyricLine?.text.orEmpty()
    // One frame-ticking clock for every place lyrics render on this screen:
    // the one-line preview strip under the artwork, the peek card and the
    // fullscreen view. Each renderer reads the same State from its draw
    // phase, so they all sweep in lock-step without recomposing per frame.
    // The strips sit under the fullscreen readers: while one is open, these
    // clocks park with the reader's own clock doing the sweeping — the mesh
    // and the waves already starve the same way, and the covered strips
    // stop repainting underneath the overlay for an audience they lack.
    val readersCoverPlayer = isLyricsFullscreen || isTranscriptFullscreen
    // A settled reader owns every pixel on the screen, and the player it
    // covers stops drawing underneath it — the gradient, the cards and the
    // canvas all sit out every frame the reader animates instead of
    // compositing behind its back. The settle waits the entrance out before
    // flipping, and hands the screen back the moment a reader starts
    // leaving; only the raster work stops, so layout, state and input carry
    // on untouched and the player returns exactly as it left.
    var readersSettled by remember { mutableStateOf(false) }
    LaunchedEffect(readersCoverPlayer) {
        if (!readersCoverPlayer) {
            readersSettled = false
        } else {
            delay(READER_SETTLE_MS)
            if (readersCoverPlayer) readersSettled = true
        }
    }
    val lyricClock = rememberLyricClock(
        reportedPositionMs = { currentPositionMs },
        isPlaying = isPlaying && lyrics.isNotEmpty(),
        trackKey = lyrics.firstOrNull()?.startTimeMs,
        ticking = !readersCoverPlayer,
    )
    // The transcript preview strip and the peek card sweep against the same
    // frame clock as the fullscreen view, with the transcript's own offset
    // rather than the lyrics one, so the spoken words travel smoothly in all
    // three surfaces instead of jumping a word per position report.
    val transcriptClock = rememberLyricClock(
        reportedPositionMs = { currentPositionMs },
        isPlaying = isPlaying && transcript.isNotEmpty(),
        trackKey = transcript.firstOrNull()?.startMs,
        offsetMs = { LyricsOptions.transcriptOffsetMs },
        ticking = !readersCoverPlayer,
    )

    val activeTranscriptIndex = remember(currentPositionMs, transcript) {
        transcript.indexOfLast { currentPositionMs >= it.startMs }.coerceAtLeast(0)
    }
    val activeTranscriptRow = transcript.getOrNull(activeTranscriptIndex)
    val previewTranscriptRow = if (activeTranscriptRow?.speaker == true) {
        transcript.getOrNull(activeTranscriptIndex + 1) ?: activeTranscriptRow
    } else {
        activeTranscriptRow
    }

    val effectiveMonthlyListeners = if (isEpisode) {
        nowPlayingShow?.let { show ->
            val rating = if (show.rating > 0.0) "★ %.1f".format(show.rating) else ""
            listOfNotNull(
                rating.takeIf { it.isNotBlank() },
                show.topics.firstOrNull(),
            ).joinToString(" • ").takeIf { it.isNotBlank() }
        }.orEmpty()
    } else {
        monthlyListeners
    }
    val effectiveArtistBio = if (isEpisode) {
        nowPlayingShow?.description.orEmpty()
    } else {
        artistBio.ifBlank {
            if (artist.isNotBlank()) "Listen to $artist. Discover top songs and upcoming releases." else ""
        }
    }
    val effectiveArtistImageUrl = if (isEpisode) {
        nowPlayingShow?.imageUrl?.takeIf { it.isNotBlank() } ?: artistImageUrl
    } else {
        artistImageUrl
    }
    val effectiveArtistName = if (isEpisode) (nowPlayingShow?.publisher ?: artist) else artist
    val effectiveIsFollowing = if (isEpisode) (nowPlayingShow?.saved == true) else isArtistFollowing
    val effectiveOnFollowToggle: (Boolean) -> Unit = if (isEpisode) {
        { onArtistFollowToggle(it) }
    } else {
        { onArtistFollowToggle(it) }
    }
    val showAboutArtist = if (isEpisode) {
        effectiveArtistName.isNotBlank()
    } else {
        artist.isNotBlank()
    }
    var commentsRefreshTick by remember(nowPlayingComments) { mutableStateOf(0) }
    LaunchedEffect(commentsRefreshTick) {
        if (commentsRefreshTick > 0) onCommentsRefresh()
    }

    val effectiveIsLoading = isLoading
    val lyricsAvailable = lyrics.isNotEmpty() && activeLyricText.isNotBlank()
    val effectiveLyricsVisible = lyricsAvailable
    val previewLyricVisible = effectiveLyricsVisible && showLyricsPreview
    val transcriptAvailable = transcript.isNotEmpty()
    val previewTranscriptVisible = transcriptAvailable && showLyricsPreview
    val previewLineVisible = previewLyricVisible || previewTranscriptVisible

    val lyricLineHeight by animateDpAsState(
        targetValue = if (previewLyricVisible) 44.dp else 0.dp,
        animationSpec = tween(
            durationMillis = 350,
            easing = EncoreAnimation.DecelerateInterpolator
        ),
        label = "lyricLineHeight"
    )
    val transcriptLineHeight by animateDpAsState(
        targetValue = when {
            !previewTranscriptVisible -> 0.dp
            previewTranscriptRow?.translation?.isNotBlank() == true -> 62.dp
            else -> 44.dp
        },
        animationSpec = tween(
            durationMillis = 350,
            easing = EncoreAnimation.DecelerateInterpolator
        ),
        label = "transcriptLineHeight"
    )

    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val isLandscape = !docked && !landscapeDual &&
        configuration.screenWidthDp > configuration.screenHeightDp
    // smallestScreenWidthDp is the device's short edge, so a phone rotated to
    // landscape still reports its portrait width (~400dp) and keeps the phone
    // layout; only real tablets (>=600dp short edge) take the fullscreen
    // tablet arrangement. The debug override can force either arrangement.
    val isTabletFullscreen = isLandscape && when (PlayerViewOptions.fullscreenLayout) {
        PlayerViewOptions.FullscreenLayout.TABLET -> true
        PlayerViewOptions.FullscreenLayout.PHONE -> false
        PlayerViewOptions.FullscreenLayout.AUTO ->
            configuration.smallestScreenWidthDp >= TABLET_FULLSCREEN_MIN_WIDTH_DP
    }
    val canvasImmersive = canvasActive && !videoActive && !isLandscape
    var canvasControlsRevealed by remember { mutableStateOf(true) }
    val canvasControlsShown = !canvasImmersive || canvasControlsRevealed
    var prevCanvasEnabled by remember { mutableStateOf(isCanvasEnabled) }

    LaunchedEffect(canvasImmersive) {
        if (!canvasImmersive) canvasControlsRevealed = true
    }
    LaunchedEffect(isCanvasEnabled, PlayerViewOptions.idleMode) {
        if (isCanvasEnabled && !prevCanvasEnabled && !PlayerViewOptions.idleMode) {
            canvasControlsRevealed = false
        }
        prevCanvasEnabled = isCanvasEnabled
    }
    // Ambient Focus: after AMBIENT_IDLE_MS without a touch, the fullscreen
    // player steps aside — the chrome fades, the timeline thins — and any
    // touch brings it back. The canvas video keeps its own minimal mode
    // exactly as it is: the quiet hand only presses its button, it never
    // stages a second state over it.
    var ambientIdle by remember { mutableStateOf(false) }
    var idleTick by remember { mutableStateOf(0) }
    // The phone arrangements step aside only from the top of their scroll:
    // the essentials move to the floor of the screen, which would answer
    // nobody reading the lyrics or the about cards halfway down. The tablet
    // keeps the plain timer — its content column scrolls, but the art and
    // the control card hold their places wherever the reader left them.
    val scrollAtTop by remember { derivedStateOf { scrollState.value == 0 } }
    val idleArmed = PlayerViewOptions.idleMode && !docked && !landscapeDual &&
        !videoActive && !isLyricsFullscreen && !isTranscriptFullscreen &&
        (isTabletFullscreen || scrollAtTop)
    LaunchedEffect(idleTick, idleArmed, canvasImmersive) {
        if (!idleArmed) {
            ambientIdle = false
            return@LaunchedEffect
        }
        ambientIdle = false
        delay(AMBIENT_IDLE_MS)
        if (canvasImmersive) canvasControlsRevealed = false else ambientIdle = true
    }
    // The quiet hand parks the essentials on the floor and dims the chrome —
    // an ambient stage that answers nobody once the screen sleeps under it.
    // While the idle holds the fullscreen player the window holds the screen,
    // and the moment a touch wakes the room the flag comes off with the idle,
    // handing the window straight back to what held it before. The canvas
    // holds the screen the whole time it loops in the fullscreen player:
    // the quiet hand pressing its button (chrome aside, canvas on) must not
    // drop the flag the loop was holding. The readers (lyrics, transcript)
    // govern their own windows whenever they are the ones open — the idle
    // never arms under them, so the hands never fight over the same window.
    val idleKeepsScreen = ambientIdle || (!docked && canvasImmersive)
    val idleContext = LocalContext.current
    DisposableEffect(idleKeepsScreen) {
        // The idle stage holds the keep-awake through the shared counter, so
        // disarming it (or leaving the screen) releases only its own hold:
        // a disarm under a reader that still wants the screen awake no
        // longer clears the flag out from under that reader — the exact way
        // CoolLyrics used to lose its keep-awake on re-entry.
        val window = (idleContext as? Activity)?.window
        val handle = if (idleKeepsScreen && window != null) KeepScreenOnWindow.acquire(window) else null
        onDispose { handle?.release() }
    }
    // Canvas Focus on arrival: with Idle mode on and the canvas in charge,
    // parking the player's column back at its very top is the reader
    // settling in front of the loop, so the chrome steps aside by itself
    // once the column sits still — no tap on the canvas needed. It fires
    // once per arrival: while parked at the top, a tap keeps the chrome up
    // until the next arrival (or the quiet hand's own ten seconds), so the
    // door never fights the reader for the controls. The scroll position is
    // watched from a coroutine, not a composition key: keying the effect on
    // it would recompose this whole screen for every frame of a fling.
    var canvasTopFocusFired by remember { mutableStateOf(false) }
    LaunchedEffect(idleArmed, canvasImmersive) {
        if (!idleArmed || !canvasImmersive) {
            canvasTopFocusFired = false
            return@LaunchedEffect
        }
        snapshotFlow { scrollState.value to scrollState.isScrollInProgress }
            .collectLatest { (value, scrolling) ->
                if (value > 0) {
                    // Left the top: the next arrival may take the stage again.
                    canvasTopFocusFired = false
                } else if (!scrolling && !canvasTopFocusFired) {
                    // A fling through the top is not a stop: the latest
                    // emission cancels the wait, and only a column that is
                    // still parked when the settle runs out takes the stage.
                    delay(CANVAS_TOP_FOCUS_SETTLE_MS)
                    if (scrollState.value == 0 && !scrollState.isScrollInProgress) {
                        canvasTopFocusFired = true
                        canvasControlsRevealed = false
                    }
                }
            }
    }
    val idleChromeAlpha by animateFloatAsState(
        targetValue = if (ambientIdle) 0f else 1f,
        animationSpec = tween(AMBIENT_IDLE_FADE_MS, easing = EncoreAnimation.DecelerateInterpolator),
        label = "idleChromeAlpha"
    )
    // The idle's own light: while the quiet hand holds the player, a wash
    // of the track's backdrop color — the same color the mesh shimmer and
    // the plain gradient wear — breathes around the artwork's edges, so
    // the dimmed room keeps a breath of the track around the cover while
    // the chrome sleeps. Where the idle itself does not
    // hold (the portrait canvas owns the whole screen there), the light
    // stays off.
    val idleArtworkGlowAlpha by animateFloatAsState(
        targetValue = if (ambientIdle) 1f else 0f,
        animationSpec = tween(AMBIENT_IDLE_FADE_MS, easing = EncoreAnimation.DecelerateInterpolator),
        label = "idleArtworkGlowAlpha"
    )
    val screenHeightPx = with(density) { configuration.screenHeightDp.dp.toPx() }
    val dismissThresholdPx = with(density) { DISMISS_THRESHOLD_DP.dp.toPx() }
    val videoTopHeight = (configuration.screenWidthDp * 9f / 16f).dp
    val artworkSide = minOf(
        configuration.screenWidthDp - 48,
        (configuration.screenHeightDp * 0.55f).toInt()
    ).coerceAtLeast(120).dp
    val mediaTransition = tween<Dp>(350, easing = EncoreAnimation.DecelerateInterpolator)
    val animatedMediaHeight by animateDpAsState(
        targetValue = if (videoActive) videoTopHeight else artworkSide,
        animationSpec = mediaTransition,
        label = "mediaHeight"
    )
    val animatedMediaPadding by animateDpAsState(
        targetValue = if (videoActive) 0.dp else 24.dp,
        animationSpec = mediaTransition,
        label = "mediaPadding"
    )
    // The canvas focus mode hides the same stretch of content the video
    // mode does: the weighted spacers below absorb the column's leftover
    // height, and with the controls hidden the leftover grew by everything
    // focus removes — a quarter of it landing between the lyric strip and
    // the title — so entering focus floated the lyrics far above the title,
    // and every tap changed the gap again as the reveal changed the
    // leftover. The spacers fold flat for focus the way they already do
    // for video: the lyrics sit tight above the title whatever the reveal
    // does.
    val focusHidesContent = canvasImmersive && !canvasControlsShown
    val topSpacerWeight by animateFloatAsState(
        targetValue = if (videoActive || focusHidesContent || ambientIdle) 0f else 1f,
        animationSpec = tween(350, easing = EncoreAnimation.DecelerateInterpolator),
        label = "topSpacerWeight"
    )
    val bottomSpacerWeight by animateFloatAsState(
        targetValue = if (videoActive || focusHidesContent || ambientIdle) 0f else 1f,
        animationSpec = tween(350, easing = EncoreAnimation.DecelerateInterpolator),
        label = "bottomSpacerWeight"
    )
    // Ambient idle parks the essentials on the floor: the sky between the
    // artwork and the lyric line swallows every leftover the chrome
    // vacates, so the strip, the track info and the timeline settle
    // together at the bottom of the screen while the artwork keeps its
    // place above them. The canvas focus parks the same way — its chrome
    // hides too, and without the sky every leftover the focus vacates
    // landed on the lyric strip's tiny leases alone, floating the strip
    // far above the title it answers. Folded flat while awake.
    val idleSkyWeight by animateFloatAsState(
        targetValue = if (ambientIdle || focusHidesContent) 1f else 0f,
        animationSpec = tween(AMBIENT_IDLE_FADE_MS, easing = EncoreAnimation.DecelerateInterpolator),
        label = "idleSkyWeight"
    )

    LaunchedEffect(Unit) {
        playerOffsetY.snapTo(0f)
    }

    val dismissPlayer: () -> Unit = {
        coroutineScope.launch {
            playerOffsetY.animateTo(
                targetValue = screenHeightPx + 500f,
                animationSpec = tween(
                    durationMillis = EncoreAnimation.NowPlayingExitDuration,
                    easing = EncoreAnimation.DecelerateInterpolator
                )
            )
            onCollapseClick()
        }
    }

    val snapBackPlayer: () -> Unit = {
        coroutineScope.launch {
            playerOffsetY.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = EncoreAnimation.NowPlayingExitDuration,
                    easing = EncoreAnimation.DecelerateInterpolator
                )
            )
        }
    }

    val artworkSwipeModifier = npvSwipeToSkip(
        canSwipePrevious = canSkipPrevious,
        canSwipeNext = canSkipNext && (nextTrack != null || autoplayOnEnd),
        onSwipePrevious = onSkipToPreviousClick,
        onSwipeNext = onSkipNextClick
    )

    // One dismiss gesture owns the whole content area. It sits on the
    // wrapper below (backdrop + canvas + layouts), above the fullscreen
    // overlays: the lyrics and transcript views manage their own exits.
    val contentDismissModifier = Modifier.npvContentDismissGesture(
        coroutineScope = coroutineScope,
        playerOffsetY = playerOffsetY,
        dismissThresholdPx = dismissThresholdPx,
        dismissEnabled = !docked,
        onDismiss = dismissPlayer,
        onSnapBack = snapBackPlayer
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(canvasImmersive) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var consumed = false
                    var dragDistance = 0f
                    var dragX = 0f
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed) consumed = true
                        val delta = change.positionChangeIgnoreConsumed()
                        dragDistance += delta.getDistance()
                        dragX += delta.x
                        if (canvasImmersive && !canvasControlsRevealed && dragDistance > viewConfiguration.touchSlop) {
                            canvasControlsRevealed = true
                        }
                        if (!change.pressed) break
                    }
                    val swipeThreshold = size.width.toFloat() * SWIPE_COMMIT_FRACTION
                    if (canvasImmersive && !consumed && dragX < -swipeThreshold && canSkipNext && (nextTrack != null || autoplayOnEnd)) {
                        onSkipNextClick()
                    } else if (canvasImmersive && !consumed && dragX > swipeThreshold && canSkipPrevious) {
                        onSkipToPreviousClick()
                    } else if (canvasImmersive && !consumed && dragDistance <= viewConfiguration.touchSlop) {
                        canvasControlsRevealed = !canvasControlsRevealed
                    }
                }
            }
            .pointerInput(Unit) {
                // Every touch winds the quiet hand back, wherever it lands
                // and whoever consumes it: the idle watch stands at the
                // Initial pass, before the children have their say. While
                // the chrome has stepped aside, the wake must be the whole
                // answer: the first gesture is swallowed here too, or the
                // invisible button under the finger answers it as well.
                awaitPointerEventScope {
                    var swallowing = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        idleTick++
                        if (ambientIdle && event.changes.any { it.pressed }) swallowing = true
                        if (swallowing) {
                            event.changes.forEach { it.consume() }
                            if (event.changes.none { it.pressed }) swallowing = false
                        }
                    }
                }
            }
    ) {
        val viewportHeight = maxHeight
        val dynamicArtworkColor by rememberDominantColor(
            imageUrl = coverUrl,
            fallbackSeed = title + artist,
            defaultColor = dominantColor
        )

        val animatedDominantColor by animateColorAsState(
            targetValue = if (videoActive) Color(0xFF121212) else dynamicArtworkColor,
            animationSpec = tween(durationMillis = 600, easing = EncoreAnimation.DecelerateInterpolator),
            label = "npvDominantColorTransition"
        )

        // The tablet arrangement trades its flat gradient for a living
        // shoreline: the artwork colour still washes left to right, but the
        // dark right edge is replaced by palette-tinted waves that roll,
        // blur into the wash from ~75% across, and catch a light bloom under
        // the crest. The phone arrangement keeps its top-down wash but gains
        // the same mesh gradient shimmer, its light pass running downward.
        // Video keeps the flat dark, as before; so does the docked dual pane.
        val backdropPalette = rememberDeepFeelPalette(dynamicArtworkColor)
        // The idle room: while the quiet hand holds the fullscreen player
        // the backdrop dims dark — not every gradient stop pushed dark, but
        // one dark veil drawn over the whole backdrop layer, whatever the
        // arrangement shows behind the cards (the plain wash, the mesh
        // shimmer, the tablet shore), so the shimmer that is playing keeps
        // playing under the dim. The veil fades in and out on the idle's
        // own clock — 600ms each way, the same breath as the dominant
        // colour's transition — so the room never snaps dark, never snaps
        // back, and never dims anywhere the idle itself does not hold.
        val backdropDim by animateFloatAsState(
            targetValue = if (ambientIdle) 1f else 0f,
            animationSpec = tween(durationMillis = 600, easing = EncoreAnimation.DecelerateInterpolator),
            label = "backdropDim"
        )
        // The wave sheets are baked once per palette + screen size, so the
        // view's pixel size has to be known before they can exist.
        var waveViewSize by remember { mutableStateOf(IntSize.Zero) }
        // The lyrics reader covers the player whole while it is open: the
        // shore and the mesh starve underneath it instead of drawing for an
        // audience they do not have.
        val tabletWavePhases = if (isTabletFullscreen && !videoActive && !isLyricsFullscreen && AmbientOptions.tabletNpvAmbience) {
            rememberTabletWavePhases(
                palette = backdropPalette,
                viewWidthPx = waveViewSize.width,
                viewHeightPx = waveViewSize.height,
            )
        } else {
            null
        }
        // The phone mesh clock: the Personalization toggle starves the
        // phone-layout backdrop of its clock, while the tablet fullscreen
        // arrangement below answers its own ambience toggle the same way.
        val phoneMeshClock = if (!isTabletFullscreen && !docked && !videoActive && !canvasImmersive && !isLyricsFullscreen && AmbientOptions.npvMeshShimmer) {
            rememberNpvBackdropClock("phoneMesh", running = isPlaying)
        } else {
            null
        }
        // The dismiss wrapper: everything the finger can pull on (backdrop,
        // canvas, all three layout arrangements) lives inside it, while the
        // fullscreen overlays below stay outside so their own gestures
        // never feed the collapse. The translating layer sits below the
        // gesture in the chain, so the drag and the release velocity track
        // the finger's own frame — a tracker inside a layer that rides the
        // pull reads the finger as half its true speed, which is what made
        // the collapse ask for twice the swipe of every other player.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(contentDismissModifier)
                .graphicsLayer {
                    translationY = playerOffsetY.value.coerceAtLeast(0f)
                }
                // The settled reader's floor: while one is fully arrived the
                // content below declines to draw at all, which takes the
                // covered player — its wash, its cards, everything the
                // reader's DeepFeel clocks would otherwise composite over —
                // out of every frame's render pass.
                .drawWithContent { if (!readersSettled) drawContent() }
        ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    if (isTabletFullscreen) {
                        Brush.horizontalGradient(
                            0.0f to animatedDominantColor,
                            0.55f to lerp(animatedDominantColor, Color(0xFF121212), 0.45f),
                            1.0f to Color(0xFF121212)
                        )
                    } else {
                        Brush.verticalGradient(
                            0.0f to animatedDominantColor,
                            0.45f to lerp(animatedDominantColor, Color(0xFF121212), 0.35f),
                            0.80f to lerp(animatedDominantColor, Color(0xFF121212), 0.75f),
                            1.0f to Color(0xFF121212)
                        )
                    }
                )
                .onSizeChanged { waveViewSize = it }
                .then(
                    when {
                        isTabletFullscreen && !videoActive && AmbientOptions.tabletNpvAmbience -> Modifier.tabletWaveBackdrop(
                            dominantColor = animatedDominantColor,
                            palette = backdropPalette,
                            phases = tabletWavePhases
                        )
                        phoneMeshClock != null -> Modifier.npvMeshShimmerBackdrop(
                            dominantColor = animatedDominantColor,
                            palette = backdropPalette,
                            clock = phoneMeshClock
                        )
                        else -> Modifier
                    }
                )
                // The idle's dark veil, drawn over whatever the backdrop
                // layer just drew — the wash, the mesh shimmer, the tablet
                // waves — so the whole background dims as one piece while
                // the arrangement underneath keeps its own look, dark-
                // dominated but still breathing through the veil.
                .drawWithContent {
                    drawContent()
                    if (backdropDim > 0.005f) {
                        drawRect(color = Color(0xFF050507), alpha = 0.78f * backdropDim)
                    }
                }
        )

        if (canvasActive && !videoActive && !isLandscape) {
            CanvasVideoPlayer(
                filePath = canvasFilePath,
                zoom = CANVAS_ZOOM,
                paused = readersCoverPlayer,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.28f))
            )
        }

        CompositionLocalProvider(
            LocalOverscrollFactory provides null
        ) {
            val resolvedContextTitle = contextHeaderTitle ?: when {
                albumOrPlaylistContext.isBlank() || albumOrPlaylistContext.equals("Recommended for you", ignoreCase = true) -> stringResource(R.string.recommended_for_you)
                else -> stringResource(R.string.playing_from_playlist)
            }
            val hasSubtitle = albumOrPlaylistContext.isNotBlank() && !albumOrPlaylistContext.equals("Recommended for you", ignoreCase = true)

            val isScrollEnabled = !effectiveIsLoading

            if (isTabletFullscreen) {
                TabletFullscreenNowPlaying(
                    title = title,
                    artist = artist,
                    ambient = !isLyricsFullscreen,
                    idle = ambientIdle,
                    isExplicit = isExplicit,
                    isLiked = isLiked,
                    isEnhancedTrack = isEnhancedTrack,
                    isPlaying = isPlaying,
                    isLoading = effectiveIsLoading,
                    progress = progress,
                    durationMs = durationMs,
                    currentPositionMs = currentPositionMs,
                    isEpisode = isEpisode,
                    playbackSpeed = playbackSpeed,
                    chapters = chapters,
                    shuffleMode = shuffleMode,
                    repeatMode = repeatMode,
                    canShuffle = canShuffle,
                    canSmartShuffle = canSmartShuffle,
                    canRepeat = canRepeat,
                    canSkipPrevious = canSkipPrevious,
                    canSkipNext = canSkipNext,
                    canSeek = canSeek,
                    connectedDeviceName = connectedDeviceName,
                    coverUrl = coverUrl,
                    canvasFilePath = canvasFilePath,
                    canvasActive = canvasActive,
                    canvasPaused = readersCoverPlayer,
                    videoActive = videoActive,
                    musicVideoAvailable = musicVideoAvailable,
                    videoSwitching = videoSwitching,
                    videoQualities = videoQualities,
                    lyrics = lyrics,
                    activeLyricIndex = activeLyricIndex,
                    activeLyricLine = activeLyricLine,
                    lyricClock = lyricClock,
                    transcript = transcript,
                    activeTranscriptIndex = activeTranscriptIndex,
                    previewTranscriptRow = previewTranscriptRow,
                    transcriptClock = transcriptClock,
                    lyricsAvailable = lyricsAvailable,
                    lyricsCardVisible = lyricsAvailable && showLyricsCard,
                    transcriptAvailable = transcriptAvailable,
                    previewLyricVisible = previewLyricVisible,
                    previewTranscriptVisible = previewTranscriptVisible,
                    showAboutArtist = showAboutArtist,
                    artistName = effectiveArtistName,
                    monthlyListeners = effectiveMonthlyListeners,
                    artistBio = effectiveArtistBio,
                    artistImageUrl = effectiveArtistImageUrl,
                    artistImageLoading = artistImageLoading,
                    isFollowingArtist = effectiveIsFollowing,
                    onFollowToggle = effectiveOnFollowToggle,
                    nowPlayingComments = nowPlayingComments,
                    selfUserUri = selfUserUri,
                    onRefreshComments = { commentsRefreshTick++ },
                    onEpisodeComment = onEpisodeComment,
                    onLoadCommentReplies = onLoadCommentReplies,
                    onCommentReaction = onCommentReaction,
                    onRemoveCommentReaction = onRemoveCommentReaction,
                    onLoadCommentReactions = onLoadCommentReactions,
                    onDeleteComment = onDeleteComment,
                    previousTrack = previousTrack,
                    nextTrack = nextTrack,
                    autoplayOnEnd = autoplayOnEnd,
                    reveal = reveal,
                    scrollState = scrollState,
                    artworkSwipeModifier = artworkSwipeModifier,
                    resolvedContextTitle = resolvedContextTitle,
                    contextSubtitle = if (hasSubtitle) albumOrPlaylistContext else null,
                    dominantColor = animatedDominantColor,
                    dynamicArtworkColor = dynamicArtworkColor,
                    onCollapseClick = onCollapseClick,
                    onMoreClick = onMoreClick,
                    onToggleViewLayout = onToggleViewLayout,
                    onPlayPauseClick = onPlayPauseClick,
                    onSkipNextClick = onSkipNextClick,
                    onSkipPreviousClick = onSkipPreviousClick,
                    onSkipToPreviousClick = onSkipToPreviousClick,
                    onLikeClick = onLikeClick,
                    onLikeLongClick = onLikeLongClick,
                    onShuffleClick = onShuffleClick,
                    onShuffleLongClick = onShuffleLongClick,
                    onRepeatClick = onRepeatClick,
                    onSeek = onSeek,
                    onQueueClick = onQueueClick,
                    onDeviceClick = onDeviceClick,
                    onShareClick = onShareClick,
                    onTitleClick = onTitleClick,
                    onTitleLongClick = onTitleLongClick,
                    onArtistClick = onArtistClick,
                    onArtistLongClick = onArtistLongClick,
                    onContextClick = onContextClick,
                    onBanClick = onBanClick,
                    onSwitchVideo = onSwitchVideo,
                    onToggleVideoFullscreen = onToggleVideoFullscreen,
                    onVideoQuality = onVideoQuality,
                    onVideoSurface = onVideoSurface,
                    onPlaybackSpeed = onPlaybackSpeed,
                    onSkipSeek = onSkipSeek,
                    onOpenLyrics = { isLyricsFullscreen = true },
                    onOpenTranscript = { isTranscriptFullscreen = true },
                    onShareLyrics = { isLyricsShareOpen = true }
                )
            } else if (isLandscape) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .animatedStatusBarsPadding()
                        .animatedNavigationBarsPadding()
                ) {
                    Box(
                        modifier = Modifier
                            .weight(LANDSCAPE_ARTWORK_PANE_WEIGHT)
                            .fillMaxHeight()
                    ) {
                        if (videoActive || canvasActive) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(start = 24.dp, top = 8.dp, end = 16.dp, bottom = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                NowPlayingArtworkCard(
                                    title = title,
                                    coverUrl = coverUrl,
                                    dominantColor = dynamicArtworkColor,
                                    backgroundColor = animatedDominantColor,
                                    canvasFilePath = canvasFilePath,
                                    isCanvasEnabled = canvasActive,
                                    canvasPaused = readersCoverPlayer,
                                    videoActive = videoActive,
                                    gestureModifier = if (canvasActive && !videoActive) artworkSwipeModifier else Modifier,
                                    videoQualities = videoQualities,
                                    onVideoQuality = onVideoQuality,
                                    onVideoSurface = onVideoSurface,
                                    onToggleVideoFullscreen = { onToggleVideoFullscreen(true) },
                                    modifier = Modifier
                                        .aspectRatio(if (videoActive) 16f / 9f else 1.0f)
                                        .idleArtworkGlow(animatedDominantColor) { idleArtworkGlowAlpha }
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(start = 24.dp, top = 8.dp, end = 16.dp, bottom = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                SwipableTrackArtwork(
                                    currentTitle = title,
                                    currentCoverUrl = coverUrl,
                                    currentDominantColor = dynamicArtworkColor,
                                    cardBackgroundColor = animatedDominantColor,
                                    previousTrack = previousTrack,
                                    nextTrack = nextTrack,
                                    autoplayOnEnd = autoplayOnEnd,
                                    canSwipePrevious = canSkipPrevious,
                                    canSwipeNext = canSkipNext,
                                    onSwipePrevious = onSkipToPreviousClick,
                                    onSwipeNext = onSkipNextClick,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .idleArtworkGlow(animatedDominantColor) { idleArtworkGlowAlpha }
                                )
                            }
                        }
                    }

                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(LANDSCAPE_CONTROLS_PANE_WEIGHT)
                            .fillMaxHeight()
                    ) {
                        val paneHeight = maxHeight
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(state = scrollState)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = paneHeight),
                                // Ambient idle parks the essentials on the floor of the
                                // pane: with the header and the footer folded away,
                                // SpaceBetween would leave them floating mid-air.
                                verticalArrangement = if (ambientIdle) Arrangement.Bottom else Arrangement.SpaceBetween
                            ) {
                                // Ambient idle folds the header away; while awake it
                                // keeps its place and only dims.
                                AnimatedVisibility(
                                    visible = !ambientIdle,
                                    enter = fadeIn(tween(200)) + expandVertically(tween(300, easing = EncoreAnimation.DecelerateInterpolator)),
                                    exit = fadeOut(tween(200)) + shrinkVertically(tween(300))
                                ) {
                                Box(modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha }) {
                                    NowPlayingHeaderRow(
                                        resolvedContextTitle = resolvedContextTitle,
                                        contextSubtitle = if (hasSubtitle) albumOrPlaylistContext else null,
                                        showCollapse = !docked,
                                        onCollapseClick = onCollapseClick,
                                        onMoreClick = onMoreClick,
                                        dominantColor = animatedDominantColor,
                                        onToggleViewLayout = onToggleViewLayout,
                                        onContextClick = onContextClick
                                    )
                                }
                                }

                                Column(
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (previewLineVisible) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                    }

                                    NowPlayingSyncedLyricLine(
                                        lyricLine = activeLyricLine,
                                        clockMs = lyricClock,
                                        visible = previewLyricVisible,
                                        height = if (previewLyricVisible) 44.dp else 0.dp,
                                        onOpenLyrics = { isLyricsFullscreen = true },
                                        // The preview strip leans where the
                                        // reader asked it to: the line above
                                        // the title follows Lyrics preview
                                        // layout, translations included.
                                        alignment = LyricsOptions.previewAlignment
                                    )

                                    NowPlayingTranscriptLine(
                                        line = previewTranscriptRow,
                                        clockMs = transcriptClock,
                                        ink = contrastInk(dynamicArtworkColor),
                                        visible = previewTranscriptVisible,
                                        height = if (previewTranscriptVisible) {
                                            if (previewTranscriptRow?.translation?.isNotBlank() == true) 62.dp else 44.dp
                                        } else {
                                            0.dp
                                        },
                                        onOpenTranscript = { isTranscriptFullscreen = true }
                                    )

                                    // Idle folds the switch away with the rest
                                    // of the chrome above the essentials.
                                    AnimatedVisibility(
                                        visible = !ambientIdle,
                                        enter = fadeIn(tween(200)) + expandVertically(tween(300, easing = EncoreAnimation.DecelerateInterpolator)),
                                        exit = fadeOut(tween(200)) + shrinkVertically(tween(300))
                                    ) {
                                        Box(modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha }) {
                                            MusicVideoSwitchRow(
                                                available = musicVideoAvailable,
                                                active = videoActive,
                                                switching = videoSwitching,
                                                onSwitch = onSwitchVideo
                                            )
                                        }
                                    }

                                    if (previewLineVisible) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                    }

                                    NowPlayingTrackInfoRow(
                                        title = title,
                                        artist = artist,
                                        isExplicit = isExplicit,
                                        isLiked = isLiked,
                                        showSmartShuffleBadge = isEnhancedTrack,
                                        onTitleClick = onTitleClick,
                                        onTitleLongClick = onTitleLongClick,
                                        onArtistClick = onArtistClick,
                                        onArtistLongClick = onArtistLongClick,
                                        onLikeClick = onLikeClick,
                                        onLikeLongClick = onLikeLongClick,
                                        onBanClick = onBanClick
                                    )

                                    Spacer(modifier = Modifier.height(16.dp))

                                    NowPlayingSeekBarSection(
                                        progress = progress,
                                        durationMs = durationMs,
                                        currentPositionMs = currentPositionMs,
                                        onSeek = onSeek,
                                        isLoading = effectiveIsLoading,
                                        canSeek = canSeek,
                                        markers = chapterFractions(chapters, durationMs),
                                        minimal = ambientIdle
                                    )

                                    Spacer(modifier = Modifier.height(16.dp))

                                    if (!isEpisode) {
                                        // Idle folds the pill away with the
                                        // chrome below the essentials.
                                        AnimatedVisibility(
                                            visible = !ambientIdle,
                                            modifier = Modifier.align(Alignment.CenterHorizontally),
                                            enter = fadeIn(tween(200)) + expandVertically(tween(300, easing = EncoreAnimation.DecelerateInterpolator)),
                                            exit = fadeOut(tween(200)) + shrinkVertically(tween(300))
                                        ) {
                                            SongHighlightPill(
                                                lyrics = lyrics,
                                                durationMs = durationMs,
                                                currentPositionMs = currentPositionMs,
                                                onSeek = onSeek,
                                                modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha }
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(12.dp))
                                    }

                                    // Idle folds the transport row away; the
                                    // essentials above it own the floor.
                                    AnimatedVisibility(
                                        visible = !ambientIdle,
                                        enter = fadeIn(tween(200)) + expandVertically(tween(300, easing = EncoreAnimation.DecelerateInterpolator)),
                                        exit = fadeOut(tween(200)) + shrinkVertically(tween(300))
                                    ) {
                                        if (isEpisode) {
                                            EpisodeControlsRow(
                                                playbackSpeed = playbackSpeed,
                                                isPlaying = isPlaying,
                                                isLoading = effectiveIsLoading,
                                                onPlaybackSpeed = onPlaybackSpeed,
                                                onSkipSeek = onSkipSeek,
                                                onSkipPreviousClick = onSkipPreviousClick,
                                                onPlayPauseClick = onPlayPauseClick,
                                                onSkipNextClick = onSkipNextClick,
                                                canSkipNext = canSkipNext,
                                                modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha }
                                            )
                                        } else {
                                            NowPlayingControlsRow(
                                                shuffleMode = shuffleMode,
                                                repeatMode = repeatMode,
                                                isPlaying = isPlaying,
                                                isLoading = effectiveIsLoading,
                                                canShuffle = canShuffle,
                                                canSmartShuffle = canSmartShuffle,
                                                canRepeat = canRepeat,
                                                canSkipPrevious = canSkipPrevious,
                                                canSkipNext = canSkipNext,
                                                onShuffleClick = onShuffleClick,
                                                onShuffleLongClick = onShuffleLongClick,
                                                onSkipPreviousClick = onSkipPreviousClick,
                                                onPlayPauseClick = onPlayPauseClick,
                                                onSkipNextClick = onSkipNextClick,
                                                onRepeatClick = onRepeatClick,
                                                modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha }
                                            )
                                        }
                                    }
                                }

                                // Idle folds the footer away with the chrome.
                                AnimatedVisibility(
                                    visible = !ambientIdle,
                                    enter = fadeIn(tween(200)) + expandVertically(tween(300, easing = EncoreAnimation.DecelerateInterpolator)),
                                    exit = fadeOut(tween(200)) + shrinkVertically(tween(300))
                                ) {
                                    NowPlayingFooterRow(
                                        connectedDeviceName = connectedDeviceName,
                                        onDeviceClick = onDeviceClick,
                                        onQueueClick = onQueueClick,
                                        onShareClick = onShareClick,
                                        modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha }
                                    )
                                }
                            }

                        Spacer(modifier = Modifier.height(12.dp))

                        NowPlayingLyricsCard(
                            visible = lyricsAvailable && showLyricsCard,
                            lyrics = lyrics,
                            activeIndex = activeLyricIndex,
                            clockMs = lyricClock,
                            dominantColor = dynamicArtworkColor,
                            peekHeight = LANDSCAPE_LYRICS_PEEK_HEIGHT,
                            alignment = LyricsOptions.cardAlignment,
                            onOpenLyrics = { isLyricsFullscreen = true },
                            onShareLyrics = { isLyricsShareOpen = true },
                            modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha }
                        )

                        NowPlayingTranscriptCard(
                            // The card obeys its own switch — the podcast
                            // sibling of "Turn on/off lyrics under the
                            // player" in the three-dot sheet.
                            visible = transcriptAvailable && LyricsOptions.transcriptCard,
                            lines = transcript,
                            activeIndex = activeTranscriptIndex,
                            clockMs = transcriptClock,
                            dominantColor = dynamicArtworkColor,
                            peekHeight = LANDSCAPE_LYRICS_PEEK_HEIGHT,
                            onOpenTranscript = { isTranscriptFullscreen = true },
                            modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha }
                        )

                        if (!effectiveIsLoading && showAboutArtist) {
                            if (lyricsAvailable && showLyricsCard ||
                                transcriptAvailable && LyricsOptions.transcriptCard
                            ) {
                                Spacer(modifier = Modifier.height(EncoreSpacers.Base))
                            }

                            NowPlayingAboutArtistCard(
                                artist = effectiveArtistName,
                                monthlyListeners = effectiveMonthlyListeners,
                                artistBio = effectiveArtistBio,
                                artistImageUrl = effectiveArtistImageUrl,
                                imageLoading = artistImageLoading && effectiveArtistImageUrl.isNullOrBlank(),
                                isFollowingArtist = effectiveIsFollowing,
                                onFollowToggle = { effectiveOnFollowToggle(!effectiveIsFollowing) },
                                onArtistClick = onArtistClick,
                                isPodcastPublisher = isEpisode,
                                modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha }
                            )

                            if (isEpisode) {
                                Spacer(modifier = Modifier.height(EncoreSpacers.Base))
                                NowPlayingEpisodeCommentsCard(
                                    comments = nowPlayingComments,
                                    onRefresh = { commentsRefreshTick++ },
                                    onPostComment = onEpisodeComment,
                                    onLoadReplies = onLoadCommentReplies,
                                    onReact = onCommentReaction,
                                    onRemoveReaction = onRemoveCommentReaction,
                                    onLoadReactions = onLoadCommentReactions,
                                    selfUserUri = selfUserUri,
                                    onDeleteComment = onDeleteComment,
                                    modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha }
                                )
                            }

                            Spacer(modifier = Modifier.height(EncoreSpacers.Looser3))
                        }
                    }
                }
            }
        } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(state = scrollState, enabled = isScrollEnabled),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (canvasImmersive) artworkSwipeModifier else Modifier)
                            .heightIn(min = viewportHeight - PEEK_HEIGHT),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (!docked) Modifier.animatedStatusBarsPadding() else Modifier)
                                    // Idle keeps the header's place — the artwork
                                    // must not move — and only dims it.
                                    .graphicsLayer { alpha = idleChromeAlpha }
                            ) {
                                NowPlayingHeaderRow(
                                    resolvedContextTitle = resolvedContextTitle,
                                    contextSubtitle = if (hasSubtitle) albumOrPlaylistContext else null,
                                    showCollapse = !docked,
                                    onCollapseClick = onCollapseClick,
                                    onMoreClick = onMoreClick,
                                    dominantColor = animatedDominantColor,
                                    onToggleViewLayout = onToggleViewLayout,
                                    onContextClick = onContextClick
                                )
                            }

                        val isCompactHeight = configuration.screenHeightDp < 600 || docked
                        val topClearance = if (isCompactHeight) 14.dp else 16.dp
                        Spacer(modifier = Modifier.height(topClearance))
                        if (!isCompactHeight) {
                            Spacer(modifier = Modifier.weight(topSpacerWeight.coerceAtLeast(0.01f)))
                        }

                        Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .revealAt(reveal, REVEAL_ARTWORK_DELAY_MS / REVEAL_MS.toFloat()),
                                contentAlignment = Alignment.Center
                            ) {
                                if (canvasActive && !videoActive) {
                                    Spacer(
                                        modifier = Modifier
                                            .padding(horizontal = animatedMediaPadding)
                                            .fillMaxWidth()
                                            .aspectRatio(1.0f)
                                    )
                                } else if (videoActive) {
                                    NowPlayingArtworkCard(
                                        title = title,
                                        coverUrl = coverUrl,
                                        dominantColor = dynamicArtworkColor,
                                        backgroundColor = animatedDominantColor,
                                        canvasFilePath = canvasFilePath,
                                        isCanvasEnabled = canvasActive,
                                        videoActive = true,
                                        videoFullBleed = true,
                                        videoQualities = videoQualities,
                                        onVideoQuality = onVideoQuality,
                                        onVideoSurface = onVideoSurface,
                                        onToggleVideoFullscreen = { onToggleVideoFullscreen(true) },
                                        modifier = Modifier
                                            .padding(horizontal = animatedMediaPadding)
                                            .fillMaxWidth()
                                            .height(animatedMediaHeight)
                                    )
                                } else {
                                    SwipableTrackArtwork(
                                        currentTitle = title,
                                        currentCoverUrl = coverUrl,
                                        currentDominantColor = dynamicArtworkColor,
                                        cardBackgroundColor = animatedDominantColor,
                                        previousTrack = previousTrack,
                                        nextTrack = nextTrack,
                                        autoplayOnEnd = autoplayOnEnd,
                                        canSwipePrevious = canSkipPrevious,
                                        canSwipeNext = canSkipNext,
                                        onSwipePrevious = onSkipToPreviousClick,
                                        onSwipeNext = onSkipNextClick,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(animatedMediaHeight)
                                            .idleArtworkGlow(animatedDominantColor) { idleArtworkGlowAlpha }
                                    )
                                }
                            }

                        // The idle sky: while awake it folds flat; when the
                        // quiet hand steps in, it swallows the slack the
                        // chrome vacates and drops the essentials to the
                        // floor of the screen. It settles on exactly zero
                        // while awake — a weight must stay above it, the
                        // same lease its sibling spacers hold — or the fold
                        // trips the column the moment it lands.
                        Spacer(modifier = Modifier.weight(idleSkyWeight.coerceAtLeast(0.01f)))

                        if (!videoActive && previewLineVisible) {
                            val lyricGap = if (isCompactHeight) 8.dp else 8.dp

                            Spacer(modifier = Modifier.height(lyricGap))
                            if (!isCompactHeight) {
                                Spacer(modifier = Modifier.weight((bottomSpacerWeight * 0.5f).coerceAtLeast(0.01f)))
                            }

                            NowPlayingSyncedLyricLine(
                                lyricLine = activeLyricLine,
                                clockMs = lyricClock,
                                visible = previewLyricVisible,
                                height = lyricLineHeight,
                                onOpenLyrics = { isLyricsFullscreen = true },
                                alignment = LyricsOptions.previewAlignment
                            )
                            NowPlayingTranscriptLine(
                                line = previewTranscriptRow,
                                clockMs = transcriptClock,
                                ink = contrastInk(dynamicArtworkColor),
                                visible = previewTranscriptVisible,
                                height = transcriptLineHeight,
                                onOpenTranscript = { isTranscriptFullscreen = true }
                            )

                            Spacer(modifier = Modifier.height(lyricGap))
                            if (!isCompactHeight) {
                                Spacer(modifier = Modifier.weight((bottomSpacerWeight * 0.5f).coerceAtLeast(0.01f)))
                            }
                        } else {
                            val noLyricsGap = if (isCompactHeight) 20.dp else 20.dp
                            Spacer(modifier = Modifier.height(noLyricsGap))
                            if (!isCompactHeight) {
                                Spacer(modifier = Modifier.weight(bottomSpacerWeight.coerceAtLeast(0.01f)))
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {

                            AnimatedVisibility(
                                visible = canvasControlsShown && !ambientIdle,
                                modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha },
                                enter = fadeIn(tween(200)) + expandVertically(tween(300, easing = EncoreAnimation.DecelerateInterpolator)),
                                exit = fadeOut(tween(200)) + shrinkVertically(tween(300))
                            ) {
                                MusicVideoSwitchRow(
                                    available = musicVideoAvailable,
                                    active = videoActive,
                                    switching = videoSwitching,
                                    onSwitch = onSwitchVideo
                                )
                            }

                            NowPlayingTrackInfoRow(
                                title = title,
                                artist = artist,
                                isExplicit = isExplicit,
                                isLiked = isLiked,
                                showSmartShuffleBadge = isEnhancedTrack,
                                onTitleClick = onTitleClick,
                                onTitleLongClick = onTitleLongClick,
                                onArtistClick = onArtistClick,
                                onArtistLongClick = onArtistLongClick,
                                onLikeClick = onLikeClick,
                                onLikeLongClick = onLikeLongClick,
                                onBanClick = onBanClick,
                                coverUrl = if (canvasImmersive) coverUrl else null
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            NowPlayingSeekBarSection(
                                progress = progress,
                                durationMs = durationMs,
                                currentPositionMs = currentPositionMs,
                                onSeek = onSeek,
                                isLoading = effectiveIsLoading,
                                canSeek = canSeek,
                                markers = chapterFractions(chapters, durationMs),
                                minimal = ambientIdle
                            )

                            if (!isEpisode) {
                                // Idle folds the pill away — the essentials
                                // own the floor alone. The canvas focus folds
                                // it too: the loop owns the stage alone.
                                AnimatedVisibility(
                                    visible = canvasControlsShown && !ambientIdle,
                                    enter = fadeIn(tween(200)) + expandVertically(tween(300, easing = EncoreAnimation.DecelerateInterpolator)),
                                    exit = fadeOut(tween(200)) + shrinkVertically(tween(300))
                                ) {
                                    SongHighlightPill(
                                        lyrics = lyrics,
                                        durationMs = durationMs,
                                        currentPositionMs = currentPositionMs,
                                        onSeek = onSeek,
                                        modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha }
                                    )
                                }
                            }

                            AnimatedVisibility(
                                visible = canvasControlsShown && !ambientIdle,
                                modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha },
                                enter = fadeIn(tween(200)) + expandVertically(tween(300, easing = EncoreAnimation.DecelerateInterpolator)),
                                exit = fadeOut(tween(200)) + shrinkVertically(tween(300))
                            ) {
                                Column {
                                    Spacer(modifier = Modifier.height(20.dp))

                                    if (isEpisode) {
                                        EpisodeControlsRow(
                                            playbackSpeed = playbackSpeed,
                                            isPlaying = isPlaying,
                                            isLoading = effectiveIsLoading,
                                            onPlaybackSpeed = onPlaybackSpeed,
                                            onSkipSeek = onSkipSeek,
                                            onSkipPreviousClick = onSkipPreviousClick,
                                            onPlayPauseClick = onPlayPauseClick,
                                            onSkipNextClick = onSkipNextClick,
                                            canSkipNext = canSkipNext,
                                            modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha }
                                        )
                                    } else {
                                        NowPlayingControlsRow(
                                            shuffleMode = shuffleMode,
                                            repeatMode = repeatMode,
                                            isPlaying = isPlaying,
                                            isLoading = effectiveIsLoading,
                                            canShuffle = canShuffle,
                                            canSmartShuffle = canSmartShuffle,
                                            canRepeat = canRepeat,
                                            canSkipPrevious = canSkipPrevious,
                                            canSkipNext = canSkipNext,
                                            onShuffleClick = onShuffleClick,
                                            onShuffleLongClick = onShuffleLongClick,
                                            onSkipPreviousClick = onSkipPreviousClick,
                                            onPlayPauseClick = onPlayPauseClick,
                                            onSkipNextClick = onSkipNextClick,
                                            onRepeatClick = onRepeatClick,
                                            modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha }
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(16.dp))

                                    NowPlayingFooterRow(
                                        connectedDeviceName = connectedDeviceName,
                                        onDeviceClick = onDeviceClick,
                                        onQueueClick = onQueueClick,
                                        onShareClick = onShareClick,
                                        modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha }
                                    )
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .revealAt(reveal, REVEAL_REST_DELAY_MS / REVEAL_MS.toFloat())
                            // Two graphicsLayer alphas stack multiplicatively:
                            // the entrance keeps its own, idle dims on top.
                            .graphicsLayer { alpha = idleChromeAlpha }
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            NowPlayingLyricsCard(
                                visible = lyricsAvailable && canvasControlsShown && showLyricsCard,
                                lyrics = lyrics,
                                activeIndex = activeLyricIndex,
                                clockMs = lyricClock,
                                dominantColor = dynamicArtworkColor,
                                alignment = LyricsOptions.cardAlignment,
                                onOpenLyrics = { isLyricsFullscreen = true },
                                onShareLyrics = { isLyricsShareOpen = true }
                            )

                            NowPlayingTranscriptCard(
                                // Same switch as the portrait card above; the
                                // canvas overlay hides it along with the rest.
                                visible = transcriptAvailable && canvasControlsShown &&
                                    LyricsOptions.transcriptCard,
                                lines = transcript,
                                activeIndex = activeTranscriptIndex,
                                clockMs = transcriptClock,
                                dominantColor = dynamicArtworkColor,
                                onOpenTranscript = { isTranscriptFullscreen = true }
                            )

                            if (!effectiveIsLoading && showAboutArtist) {
                                AnimatedVisibility(
                                    visible = canvasControlsShown && !ambientIdle,
                                    enter = fadeIn(tween(200)) + expandVertically(tween(300, easing = EncoreAnimation.DecelerateInterpolator)),
                                    exit = fadeOut(tween(200)) + shrinkVertically(tween(300))
                                ) {
                                    Column {
                                        if (lyricsAvailable && showLyricsCard ||
                                            transcriptAvailable && LyricsOptions.transcriptCard
                                        ) {
                                            Spacer(modifier = Modifier.height(EncoreSpacers.Base))
                                        }

                                        NowPlayingAboutArtistCard(
                                            artist = effectiveArtistName,
                                            monthlyListeners = effectiveMonthlyListeners,
                                            artistBio = effectiveArtistBio,
                                            artistImageUrl = effectiveArtistImageUrl,
                                            imageLoading = artistImageLoading && effectiveArtistImageUrl.isNullOrBlank(),
                                            isFollowingArtist = effectiveIsFollowing,
                                            onFollowToggle = { effectiveOnFollowToggle(!effectiveIsFollowing) },
                                            onArtistClick = onArtistClick,
                                            isPodcastPublisher = isEpisode
                                        )

                                        if (isEpisode) {
                                            Spacer(modifier = Modifier.height(EncoreSpacers.Base))
                                            NowPlayingEpisodeCommentsCard(
                                                comments = nowPlayingComments,
                                                onRefresh = { commentsRefreshTick++ },
                                                onPostComment = onEpisodeComment,
                                                onLoadReplies = onLoadCommentReplies,
                                                onReact = onCommentReaction,
                                                onRemoveReaction = onRemoveCommentReaction,
                                                onLoadReactions = onLoadCommentReactions,
                                                selfUserUri = selfUserUri,
                                                onDeleteComment = onDeleteComment
                                            )
                                        }

                                        Spacer(modifier = Modifier.height(48.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }

        AnimatedVisibility(
            visible = isLyricsFullscreen,
            enter = slideInVertically(
                initialOffsetY = { it },
                animationSpec = tween(durationMillis = 280)
            ),
            exit = slideOutVertically(
                targetOffsetY = { it },
                animationSpec = tween(durationMillis = 220)
            )
        ) {
            FullscreenLyricsView(
                title = title,
                artist = artist,
                currentPositionMs = currentPositionMs,
                isPlaying = isPlaying,
                dominantColor = dominantColor,
                artworkColor = dynamicArtworkColor,
                isExplicit = isExplicit,
                lyrics = lyrics,
                nextTrack = nextTrack,
                nextTrackLyrics = nextTrackLyrics,
                lyricsProviderName = lyricsProviderName,
                lyricsBackgroundColor = lyricsBackgroundColor,
                lyricsTextColor = lyricsTextColor,
                lyricsHighlightTextColor = lyricsHighlightTextColor,
                onSeekMs = { targetMs -> if (durationMs > 0L) onSeek(targetMs.toFloat() / durationMs.toFloat()) },
                onShareClick = { isLyricsShareOpen = true },
                onLyricsMenuClick = { isLyricsMenuOpen = true },
                onClose = { isLyricsFullscreen = false }
            )
        }

        AnimatedVisibility(
            visible = isTranscriptFullscreen,
            enter = slideInVertically(
                initialOffsetY = { it },
                animationSpec = tween(durationMillis = 280)
            ),
            exit = slideOutVertically(
                targetOffsetY = { it },
                animationSpec = tween(durationMillis = 220)
            )
        ) {
            FullscreenTranscriptView(
                title = title,
                artist = artist,
                currentPositionMs = currentPositionMs,
                isPlaying = isPlaying,
                dominantColor = dominantColor,
                lines = transcript,
                onSeekMs = { targetMs -> if (durationMs > 0L) onSeek(targetMs.toFloat() / durationMs.toFloat()) },
                onOpenTranslationLanguage = { isTranslationLanguageSheetOpen = true },
                onClose = { isTranscriptFullscreen = false }
            )
        }

        AnimatedVisibility(
            visible = isLyricsShareOpen,
            enter = slideInVertically(
                initialOffsetY = { it },
                animationSpec = tween(durationMillis = 280)
            ),
            exit = slideOutVertically(
                targetOffsetY = { it },
                animationSpec = tween(durationMillis = 220)
            )
        ) {
            LyricsShareDialog(
                title = title,
                artist = artist,
                lyrics = lyrics,
                initialDominantColor = dominantColor,
                onDismiss = { isLyricsShareOpen = false },
                onShareConfirm = { _, _, _ -> isLyricsShareOpen = false }
            )
        }

        if (isLyricsMenuOpen) {
            LyricsShortcutSheet(
                streamSource = streamSource,
                wordSynced = lyrics.any { it.isWordSynced },
                coolReading = isLyricsFullscreen &&
                    LyricsOptions.coolLyricsEnabled && lyrics.any { it.isWordSynced },
                onDismiss = { isLyricsMenuOpen = false },
                onShareClick = { isLyricsShareOpen = true },
                onOpenTranslationLanguage = { isTranslationLanguageSheetOpen = true },
                onOpenLyricsSources = { isLyricsProviderSheetOpen = true }
            )
        }
        if (isTranslationLanguageSheetOpen) {
            val context = LocalContext.current
            TranslationLanguageSheet(
                selectedCode = LyricsOptions.translationLanguage,
                onLanguageSelected = { code ->
                    LyricsOptions.setTranslationLanguage(context, code)
                },
                onDismiss = { isTranslationLanguageSheetOpen = false }
            )
        }
        if (isLyricsProviderSheetOpen) {
            val activeStream = streamSource
                .let { key -> StreamSource.entries.firstOrNull { it.key == key } }
            LyricsProviderSheet(
                activeStream = activeStream,
                onDismiss = { isLyricsProviderSheetOpen = false }
            )
        }
    }
}

/**
 * Drag-to-dismiss for the whole fullscreen player: one gesture on the
 * content root instead of one handler per surface, built the way a modal
 * sheet is built — a nested-scroll parent plus a direct drag detector.
 *
 * The direct half claims only over ground no child wants: every child that
 * can meaningfully take the drag — the scrollable page, the lyrics and
 * comment lists, the seek bar, the artwork carousel — consumes it first,
 * and both halves claim at the platform's own touch slop, so a child that
 * wants the drag wins it outright. There is no race to win anymore: the
 * old 6 px early claim only beat the scrollables on drags that happened to
 * creep, which is why a swipe that started fast sometimes went dead and a
 * hold-then-swipe (a creep, by nature) usually worked.
 *
 * The nested half is what makes the swipe reliable everywhere else: when a
 * scrollable child owns the finger and then runs out of room — the queue
 * pulled past its top, or content that fits the screen — the unspent pull
 * is handed up here and becomes the collapse, 1:1 with the finger. A pull
 * over a list that still has room keeps scrolling that list, exactly as
 * before, and pushing up returns the player to rest before the content
 * scrolls again.
 *
 * The player offset tracks the finger exactly — no multiplier, no
 * velocity feed — so a slow pull moves the player exactly as far as the
 * finger traveled. Velocity is only consulted at release, to fling home
 * a decisive swipe; a measured pull decides by distance alone.
 *
 * The modifier must sit above the translating layer in its chain: pointer
 * positions are local to the node, so a tracker on the inside of a layer
 * that rides its own pull watches the finger in a moving frame and reads
 * about half its true speed — the pull halves too, and the collapse ends
 * up asking for twice the swipe it was tuned for.
 */
private fun Modifier.npvContentDismissGesture(
    coroutineScope: CoroutineScope,
    playerOffsetY: Animatable<Float, AnimationVector1D>,
    dismissThresholdPx: Float,
    dismissEnabled: Boolean,
    onDismiss: () -> Unit,
    onSnapBack: () -> Unit
): Modifier {
    // The nested half: a scrollable child that owns the drag dispatches
    // what it cannot spend. Downward leftover (the child at its top edge)
    // pulls the player; once the player is pulled, every delta is ours
    // until it is pushed back to rest.
    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (!dismissEnabled || source != NestedScrollSource.UserInput) return Offset.Zero
            val pulled = playerOffsetY.value
            if (pulled <= 0f) return Offset.Zero
            val drag = available.y
            if (drag >= 0f) {
                // The player is already pulled: the pull keeps moving it.
                coroutineScope.launch {
                    playerOffsetY.snapTo((playerOffsetY.value + drag).coerceAtLeast(0f))
                }
                return available
            }
            // Pushing up settles the player back to rest before the
            // content underneath scrolls again.
            val giveBack = (-drag).coerceAtMost(pulled)
            coroutineScope.launch {
                playerOffsetY.snapTo((playerOffsetY.value - giveBack).coerceAtLeast(0f))
            }
            return Offset(0f, -giveBack)
        }

        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource
        ): Offset {
            if (!dismissEnabled || source != NestedScrollSource.UserInput) return Offset.Zero
            val leftover = available.y
            if (leftover > 0f) {
                // The child spent what it could and still the finger pulls:
                // the rest moves the player.
                coroutineScope.launch {
                    playerOffsetY.snapTo((playerOffsetY.value + leftover).coerceAtLeast(0f))
                }
                return Offset(0f, leftover)
            }
            return Offset.Zero
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!dismissEnabled || playerOffsetY.value <= 0f) return Velocity.Zero
            // The player is mid-pull on release: swallow the fling so the
            // content behind does not scroll while the release decision
            // settles the player.
            return available
        }
    }

    return nestedScroll(connection).pointerInput(dismissThresholdPx, dismissEnabled) {
        if (!dismissEnabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var axis = AXIS_UNDECIDED
            var totalDragX = 0f
            var totalDragY = 0f
            val velocityTracker = VelocityTracker()
            velocityTracker.resetTracking()
            velocityTracker.addPosition(down.uptimeMillis, down.position)

            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break

                val delta = change.positionChangeIgnoreConsumed()
                totalDragX += delta.x
                totalDragY += delta.y
                // The tracker follows the finger from down to up, not just once
                // the axis is claimed: a drag that first scrolls a list back to
                // its top still carries its real release speed, so the collapse
                // decision never asks for a second, faster swipe.
                velocityTracker.addPosition(change.uptimeMillis, change.position)

                // A child that consumed the movement owns this gesture; the
                // claim is only ever made on the leftover.
                val childOwnsIt = change.isConsumed
                val verticalBias = totalDragY.absoluteValue > totalDragX.absoluteValue
                if (axis == AXIS_UNDECIDED || axis == AXIS_YIELD) {
                    // Claim at the platform's touch slop — the same moment a
                    // scrollable child claims its own drag. Over a child that
                    // wants the gesture the child wins (it sees the event
                    // first) and the nested half above takes over from its
                    // edge; over plain ground there is nothing to lose to, so
                    // the parent claims as soon as the drag declares itself.
                    if (!childOwnsIt && totalDragY > viewConfiguration.touchSlop && verticalBias) {
                        axis = AXIS_VERTICAL
                    } else if (totalDragY < -DRAG_AXIS_SLOP_PX ||
                        totalDragX.absoluteValue > DRAG_AXIS_SLOP_PX && !verticalBias
                    ) {
                        axis = AXIS_YIELD
                    }
                }

                when (axis) {
                    AXIS_VERTICAL -> {
                        change.consume()
                        coroutineScope.launch {
                            playerOffsetY.snapTo((playerOffsetY.value + delta.y).coerceAtLeast(0f))
                        }
                    }
                    AXIS_YIELD -> Unit
                }
            }

            val velocity = velocityTracker.calculateVelocity()
            coroutineScope.launch {
                // The settle runs whenever this gesture moved the player:
                // because the direct drag owned it, or because a scrollable
                // child owned the finger and the nested half took the pull.
                if (axis == AXIS_VERTICAL || playerOffsetY.value > 0f) {
                    when {
                        velocity.y < SNAP_BACK_FLING_VELOCITY -> onSnapBack()
                        velocity.y > DISMISS_FLING_VELOCITY -> onDismiss()
                        playerOffsetY.value > dismissThresholdPx -> onDismiss()
                        else -> onSnapBack()
                    }
                }
            }
        }
    }
}

/**
 * Top Navigation Bar (Collapse Chevron, Context Header, More Options).
 * Reference: context_header.xml & revised_template_overlay.xml (@id/player_overlay_header)
 */
@Composable
private fun NowPlayingHeaderRow(
    resolvedContextTitle: String,
    contextSubtitle: String?,
    showCollapse: Boolean = true,
    onCollapseClick: () -> Unit,
    onMoreClick: () -> Unit,
    dominantColor: Color,
    onToggleViewLayout: (() -> Unit)? = null,
    onContextClick: (() -> Unit)? = null
) {
    val ink = contrastInk(dominantColor)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showCollapse) {
                EncoreIconButton(
                    iconRes = R.drawable.encore_icon_chevron_down_24,
                    contentDescription = stringResource(R.string.collapse_player),
                    onClick = onCollapseClick,
                    tint = ink,
                    size = 48.dp,
                    iconSize = 24.dp
                )
            }

            if (onToggleViewLayout != null) {
                EncoreIconButton(
                    iconRes = if (PlayerViewOptions.landscapeDualView) R.drawable.encore_icon_list_view_24
                    else R.drawable.encore_icon_grid_view_24,
                    contentDescription = stringResource(
                        if (PlayerViewOptions.landscapeDualView) R.string.switch_to_full_view
                        else R.string.switch_to_dual_view
                    ),
                    onClick = onToggleViewLayout,
                    tint = ink,
                    size = 48.dp,
                    iconSize = 24.dp
                )
            } else if (!showCollapse) {
                Spacer(modifier = Modifier.size(48.dp))
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
                .then(if (onContextClick != null) Modifier.clickable(onClick = onContextClick) else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = resolvedContextTitle,
                style = EncoreTheme.typography.marginal.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Normal,
                    color = ink
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (contextSubtitle != null) {
                Text(
                    text = contextSubtitle,
                    style = EncoreTheme.typography.bodySmallBold.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = ink
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        EncoreIconButton(
            iconRes = R.drawable.encore_icon_more_android_24,
            contentDescription = stringResource(R.string.more_options),
            onClick = onMoreClick,
            tint = ink,
            size = 48.dp,
            iconSize = 24.dp
        )
    }
}

/**
 * Large 1:1 Album Artwork with 8dp rounded corners, the real looping canvas
 * video (when the track has one) and the CANVAS toggle pill.
 * Reference: revised_template_page_layout.xml (@id/track_carousel) -> bounds [63,308][1017,1262] (24dp margins)
 */
/**
 * Ambient Focus's own light: while the quiet hand holds the player, the
 * track's backdrop color — the same color the mesh shimmer and the plain
 * gradient wear — breathes around the cover on every side. The halo is
 * stacked from many thin layered rounds whose brightness falls off on a
 * continuous curve, so there is no ring edge for the eye to catch, and
 * each layer's corner rounds grow with its reach so the light keeps the
 * cover's own soft shape instead of reading as a box. A gentle rim rides
 * just inside the cover's edge, tinted in the same way over its own short
 * band. The layers track the centered square cover itself wherever it
 * sits inside the box it is handed.
 */
private fun Modifier.idleArtworkGlow(
    color: Color,
    glow: () -> Float,
): Modifier = drawWithContent {
    val alpha = glow()
    if (alpha <= 0.005f) {
        drawContent()
        return@drawWithContent
    }
    val side = minOf(size.width, size.height)
    val left = (size.width - side) / 2f
    val top = (size.height - side) / 2f
    val cornerPx = 8.dp.toPx()
    val reachPx = 30.dp.toPx()
    val steps = 26
    val peak = 0.5f
    for (step in steps downTo 1) {
        val t = step.toFloat() / steps
        val grow = reachPx * t
        drawRoundRect(
            color = color.copy(alpha = 2f * peak * (1f - t) / steps * alpha),
            topLeft = Offset(left - grow, top - grow),
            size = Size(side + 2f * grow, side + 2f * grow),
            cornerRadius = CornerRadius(cornerPx + grow),
        )
    }
    drawContent()
    val rimReachPx = 10.dp.toPx()
    val rimSteps = 10
    val rimPeak = 0.34f
    val rimWidth = rimReachPx / rimSteps
    for (step in 0 until rimSteps) {
        val inset = rimWidth * (step + 0.5f)
        val t = (step + 0.5f) / rimSteps
        drawRoundRect(
            color = color.copy(alpha = 2f * rimPeak * (1f - t) / rimSteps * alpha),
            topLeft = Offset(left + inset, top + inset),
            size = Size(side - 2f * inset, side - 2f * inset),
            cornerRadius = CornerRadius((cornerPx - inset).coerceAtLeast(0f)),
            style = Stroke(rimWidth),
        )
    }
}

@Composable
private fun NowPlayingArtworkCard(
    title: String,
    coverUrl: String?,
    dominantColor: Color,
    backgroundColor: Color,
    canvasFilePath: String?,
    isCanvasEnabled: Boolean,
    /** Whether the canvas loop stops pushing frames: a fullscreen reader
     *  covering the player whole would have it decode for no one. */
    canvasPaused: Boolean = false,
    gestureModifier: Modifier = Modifier,
    videoActive: Boolean = false,
    videoFullBleed: Boolean = false,
    videoOverlayVisible: Boolean? = null,
    onVideoOverlayTap: (() -> Unit)? = null,
    onDoubleTapSeek: ((Long) -> Unit)? = null,
    videoQualities: List<Int> = emptyList(),
    onVideoQuality: (Int) -> Unit = {},
    onVideoSurface: (android.view.Surface?) -> Unit = {},
    onToggleVideoFullscreen: () -> Unit = {},
    hideOverlayActions: Boolean = false,
    modifier: Modifier = Modifier
) {
    val corner = when {
        videoActive || videoFullBleed -> 0.dp
        else -> EncoreCornerRadii.Larger2
    }
    val canvasActive = isCanvasEnabled && canvasFilePath != null
    val surfaceModifier = if (canvasActive || videoActive) {
        Modifier
    } else {
        Modifier.background(backgroundColor)
    }
    Box(
        modifier = modifier
            .shadow(elevation = if (videoActive || videoFullBleed) 0.dp else 16.dp, shape = RoundedCornerShape(corner))
            .then(gestureModifier)
            .clip(RoundedCornerShape(corner))
            .then(surfaceModifier),
        contentAlignment = Alignment.Center
    ) {
        when {
            videoActive -> {
                var internalOverlay by remember { mutableStateOf(false) }
                var seekHint by remember { mutableStateOf<Int?>(null) }
                val currentDoubleTapSeek by rememberUpdatedState(onDoubleTapSeek)
                val overlayVisible = videoOverlayVisible ?: internalOverlay
                if (videoOverlayVisible == null) {
                    LaunchedEffect(internalOverlay) {
                        if (internalOverlay) {
                            delay(3000.milliseconds)
                            internalOverlay = false
                        }
                    }
                }
                LaunchedEffect(seekHint) {
                    if (seekHint != null) {
                        delay(650.milliseconds)
                        seekHint = null
                    }
                }
                Box(
                    modifier = Modifier
                        .then(
                            if (videoFullBleed) Modifier.fillMaxSize()
                            else Modifier.fillMaxWidth(0.8f).aspectRatio(16f / 9f)
                        )
                        .clip(if (videoFullBleed) RectangleShape else RoundedCornerShape(16.dp))
                        .pointerInput(onDoubleTapSeek != null) {
                            if (onDoubleTapSeek != null) {
                                detectTapGestures(
                                    onDoubleTap = { offset ->
                                        val seek = currentDoubleTapSeek
                                        if (seek != null) {
                                            val forward = offset.x >= size.width / 2f
                                            seekHint = if (forward) 1 else -1
                                            seek(if (forward) 15_000L else -15_000L)
                                        }
                                    },
                                    onTap = {
                                        if (videoOverlayVisible != null) onVideoOverlayTap?.invoke()
                                        else internalOverlay = !internalOverlay
                                    }
                                )
                            } else {
                                detectTapGestures {
                                    if (videoOverlayVisible != null) onVideoOverlayTap?.invoke()
                                    else internalOverlay = !internalOverlay
                                }
                            }
                        }
                ) {
                    MusicVideoSurface(
                        onSurface = onVideoSurface,
                        modifier = Modifier.fillMaxSize(),
                        sessionKey = title
                    )
                    AnimatedVisibility(
                        visible = seekHint != null,
                        enter = fadeIn(tween(durationMillis = 120)),
                        exit = fadeOut(tween(durationMillis = 280))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.horizontalGradient(
                                        colors = if (seekHint == 1) {
                                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f))
                                        } else {
                                            listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent)
                                        }
                                    )
                                ),
                            contentAlignment = if (seekHint == 1) Alignment.CenterEnd else Alignment.CenterStart
                        ) {
                            Icon(
                                painter = painterResource(
                                    if (seekHint == 1) R.drawable.encore_icon_seek_forward_15
                                    else R.drawable.encore_icon_seek_back_15
                                ),
                                contentDescription = stringResource(
                                    if (seekHint == 1) R.string.forward_15_seconds
                                    else R.string.back_15_seconds
                                ),
                                tint = Color.White,
                                modifier = Modifier
                                    .padding(horizontal = 40.dp)
                                    .size(38.dp)
                            )
                        }
                    }
                    AnimatedVisibility(
                        visible = overlayVisible,
                        enter = fadeIn(tween(durationMillis = 250)),
                        exit = fadeOut(tween(durationMillis = 250))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.25f))
                        ) {
                            if (!hideOverlayActions) {
                                var settingsSheetOpen by remember { mutableStateOf(false) }
                                if (settingsSheetOpen) {
                                    VideoSettingsSheet(
                                        onDismiss = { settingsSheetOpen = false },
                                        hasTranscript = false,
                                        transcriptShown = false,
                                        onTranscriptToggle = {},
                                        translationEnabled = false,
                                        onTranslationToggle = {},
                                        translationLanguageLabel = "",
                                        onPickTranslationLanguage = {},
                                        videoQualities = videoQualities,
                                        selectedQuality = 0,
                                        onVideoQuality = { height ->
                                            onVideoQuality(height)
                                            settingsSheetOpen = false
                                        }
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(Color.Black.copy(alpha = 0.45f))
                                            .clickable { onToggleVideoFullscreen() }
                                            .padding(7.dp)
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.encore_icon_fullscreen_24),
                                            contentDescription = stringResource(R.string.toggle_fullscreen_video),
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Box {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(Color.Black.copy(alpha = 0.45f))
                                                .clickable { settingsSheetOpen = true }
                                                .padding(7.dp)
                                        ) {
                                            Icon(
                                                painter = painterResource(R.drawable.encore_icon_settings_24),
                                                contentDescription = stringResource(R.string.video_settings),
                                                tint = Color.White,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            canvasActive -> {
                CanvasVideoPlayer(
                    filePath = canvasFilePath,
                    paused = canvasPaused,
                    modifier = Modifier.fillMaxSize()
                )
            }
            else -> {
                EncoreArtworkImage(
                    imageUrl = coverUrl,
                    contentDescription = title,
                    fallbackColor = dominantColor,
                    requestSize = 640,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

private const val SWIPE_COMMIT_FRACTION = 0.3f
private const val SWIPE_SETTLE_MS = 240

@Composable
private fun npvSwipeToSkip(
    canSwipePrevious: Boolean,
    canSwipeNext: Boolean,
    onSwipePrevious: () -> Unit,
    onSwipeNext: () -> Unit
): Modifier {
    val haptics = LocalHapticFeedback.current
    return Modifier.pointerInput(canSwipePrevious, canSwipeNext) {
        val threshold = (size.width * SWIPE_COMMIT_FRACTION).coerceAtLeast(40f)
        val flick = size.width * 1.5f
        val tracker = VelocityTracker()
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = {
                total = 0f
                tracker.resetTracking()
            },
            onDragCancel = { total = 0f },
            onHorizontalDrag = { change, amount ->
                change.consume()
                tracker.addPosition(change.uptimeMillis, change.position)
                total += amount
            },
            onDragEnd = {
                val velocity = tracker.calculateVelocity().x
                tracker.resetTracking()
                val next = canSwipeNext && total < 0f && (total < -threshold || velocity < -flick)
                val previous = canSwipePrevious && total > 0f && (total > threshold || velocity > flick)
                if (next || previous) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    if (next) onSwipeNext() else onSwipePrevious()
                }
                total = 0f
            }
        )
    }
}

@Composable
private fun SwipableTrackArtwork(
    currentTitle: String,
    currentCoverUrl: String?,
    currentDominantColor: Color,
    cardBackgroundColor: Color,
    previousTrack: TrackItem?,
    nextTrack: TrackItem?,
    autoplayOnEnd: Boolean = false,
    canSwipePrevious: Boolean,
    canSwipeNext: Boolean = true,
    onSwipePrevious: () -> Unit,
    onSwipeNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hasPrev = canSwipePrevious && previousTrack != null
    val hasNext = canSwipeNext && (nextTrack != null || autoplayOnEnd)
    val drag = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(currentCoverUrl, currentTitle) {
        drag.snapTo(0f)
    }

    BoxWithConstraints(
        modifier = modifier
            .clipToBounds()
            .pointerInput(hasPrev, hasNext) {
                val cardWidthPx = size.width.toFloat()
                val flickVelocity = cardWidthPx * 1.5f
                val commitDistancePx = cardWidthPx * SWIPE_COMMIT_FRACTION
                val tracker = VelocityTracker()
                var tickedNext = false
                var tickedPrev = false
                detectHorizontalDragGestures(
                    onDragStart = {
                        tracker.resetTracking()
                        tickedNext = false
                        tickedPrev = false
                    },
                    onDragEnd = {
                        val velocity = tracker.calculateVelocity().x
                        tracker.resetTracking()
                        val offset = drag.value
                        val commitNext = hasNext && offset < 0f &&
                            (offset < -cardWidthPx * SWIPE_COMMIT_FRACTION || velocity < -flickVelocity)
                        val commitPrev = hasPrev && offset > 0f &&
                            (offset > cardWidthPx * SWIPE_COMMIT_FRACTION || velocity > flickVelocity)
                        if ((commitNext && !tickedNext) || (commitPrev && !tickedPrev)) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        }
                        if (commitNext) onSwipeNext()
                        if (commitPrev) onSwipePrevious()
                        scope.launch {
                            drag.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(
                                    durationMillis = SWIPE_SETTLE_MS,
                                    easing = FastOutSlowInEasing
                                )
                            )
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            drag.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(
                                    durationMillis = SWIPE_SETTLE_MS,
                                    easing = FastOutSlowInEasing
                                )
                            )
                        }
                    },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        val raw = drag.value + amount
                        val clamped = when {
                            raw > 0f && !hasPrev -> 0f
                            raw < 0f && !hasNext -> 0f
                            raw > cardWidthPx -> cardWidthPx
                            raw < -cardWidthPx -> -cardWidthPx
                            else -> raw
                        }
                        if (hasNext && clamped <= -commitDistancePx) {
                            if (!tickedNext) {
                                tickedNext = true
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            }
                        } else {
                            tickedNext = false
                        }
                        if (hasPrev && clamped >= commitDistancePx) {
                            if (!tickedPrev) {
                                tickedPrev = true
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            }
                        } else {
                            tickedPrev = false
                        }
                        scope.launch { drag.snapTo(clamped) }
                    }
                )
            }
    ) {
        val pageWidth = maxWidth
        // A track change swaps the whole carousel: the outgoing cover fades
        // with the faintest settle-down while the incoming one fades in from
        // a hair above 1:1, so the skip lands as one soft breath instead of
        // a hard cut. The same track info rows already hand over this way on
        // the tablet; this keeps every arrangement in one motion language.
        // A swipe that commits a skip settles through the same crossfade -
        // the carousel re-keys as the row snaps home, so the fade reads as
        // the settle of the swipe itself.
        AnimatedContent(
            targetState = currentCoverUrl to currentTitle,
            transitionSpec = {
                (fadeIn(
                    tween(NPV_TRACK_CHANGE_IN_MS, easing = EncoreAnimation.DecelerateInterpolator)
                ) + scaleIn(
                    initialScale = 1.04f,
                    animationSpec = tween(NPV_TRACK_CHANGE_IN_MS, easing = EncoreAnimation.DecelerateInterpolator)
                )).togetherWith(
                    fadeOut(
                        tween(NPV_TRACK_CHANGE_OUT_MS, easing = EncoreAnimation.DecelerateInterpolator)
                    ) + scaleOut(
                        targetScale = 0.985f,
                        animationSpec = tween(NPV_TRACK_CHANGE_OUT_MS, easing = EncoreAnimation.DecelerateInterpolator)
                    )
                )
            },
            contentAlignment = Alignment.TopStart,
            label = "npvArtworkTrackChange",
            modifier = Modifier.fillMaxSize()
        ) { (trackCoverUrl, trackTitle) ->
            Row(
                modifier = Modifier
                    .requiredWidth(pageWidth * 3)
                    .fillMaxHeight()
                    .graphicsLayer { translationX = drag.value }
            ) {
                SwipeTrackArtworkSlot(
                    title = previousTrack?.title.orEmpty(),
                    coverUrl = previousTrack?.imageUrl,
                    dominantColor = currentDominantColor,
                    backgroundColor = cardBackgroundColor,
                    modifier = Modifier
                        .width(pageWidth)
                        .fillMaxHeight()
                )
                SwipeTrackArtworkSlot(
                    title = trackTitle,
                    coverUrl = trackCoverUrl,
                    dominantColor = currentDominantColor,
                    backgroundColor = cardBackgroundColor,
                    modifier = Modifier
                        .width(pageWidth)
                        .fillMaxHeight()
                )
                SwipeTrackArtworkSlot(
                    title = nextTrack?.title.orEmpty(),
                    coverUrl = nextTrack?.imageUrl,
                    dominantColor = currentDominantColor,
                    backgroundColor = cardBackgroundColor,
                    modifier = Modifier
                        .width(pageWidth)
                        .fillMaxHeight()
                )
            }
        }
    }
}

@Composable
private fun SwipeTrackArtworkSlot(
    title: String,
    coverUrl: String?,
    dominantColor: Color,
    backgroundColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .aspectRatio(1f)
                .shadow(elevation = 16.dp, shape = RoundedCornerShape(EncoreCornerRadii.Larger2))
                .clip(RoundedCornerShape(EncoreCornerRadii.Larger2))
                .background(backgroundColor),
            contentAlignment = Alignment.Center
        ) {
            EncoreArtworkImage(
                imageUrl = coverUrl,
                contentDescription = title.ifBlank { null },
                fallbackColor = dominantColor,
                requestSize = 640,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun VideoFullscreenLayout(
    title: String,
    transcript: List<TranscriptLine>,
    videoQualities: List<Int>,
    onVideoQuality: (Int) -> Unit,
    onVideoSurface: (android.view.Surface?) -> Unit,
    progress: Float,
    durationMs: Long,
    currentPositionMs: Long,
    onSeek: (Float) -> Unit,
    onSkipSeek: (Long) -> Unit,
    isLoading: Boolean,
    canSeek: Boolean,
    chapters: List<ChapterMarker>,
    isPlaying: Boolean,
    canSkipPrevious: Boolean,
    canSkipNext: Boolean = true,
    playbackSpeed: Float = 1f,
    onPlaybackSpeed: (Float) -> Unit = {},
    onPlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    var overlayVisible by remember { mutableStateOf(true) }
    var transcriptShown by remember { mutableStateOf(false) }
    var settingsSheetOpen by remember { mutableStateOf(false) }
    var languageSheetOpen by remember { mutableStateOf(false) }
    val appLocale = LocalConfiguration.current.locales[0] ?: java.util.Locale.getDefault()
    val translationLanguage = LyricsOptions.translationLanguage
    val deviceLanguageName = remember(appLocale) {
        appLocale.displayLanguage.takeIf { it.isNotBlank() && !it.equals(appLocale.language, ignoreCase = true) }
            ?: appLocale.getDisplayLanguage(appLocale)
    }
    val deviceLanguageTemplate = stringResource(R.string.lyrics_translation_device_language, deviceLanguageName)
    val translationLanguageValue = if (translationLanguage == TRANSLATION_DEVICE_LANGUAGE) {
        deviceLanguageTemplate
    } else {
        remember(translationLanguage, appLocale) {
            translationLanguageName(translationLanguage, appLocale)
        }
    }
    LaunchedEffect(overlayVisible, settingsSheetOpen) {
        if (overlayVisible && !settingsSheetOpen) {
            delay(3000.milliseconds)
            overlayVisible = false
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        NowPlayingArtworkCard(
            title = title,
            coverUrl = null,
            dominantColor = Color.Black,
            backgroundColor = Color.Black,
            canvasFilePath = null,
            isCanvasEnabled = false,
            videoActive = true,
            videoFullBleed = true,
            videoOverlayVisible = overlayVisible,
            videoQualities = videoQualities,
            onVideoQuality = onVideoQuality,
            onVideoSurface = onVideoSurface,
            onToggleVideoFullscreen = onExit,
            hideOverlayActions = true,
            onVideoOverlayTap = { overlayVisible = !overlayVisible },
            onDoubleTapSeek = onSkipSeek,
            modifier = Modifier.fillMaxSize()
        )
        if (transcriptShown && transcript.isNotEmpty()) {
            val transcriptBottomPadding by animateDpAsState(
                targetValue = if (overlayVisible) 140.dp else 28.dp,
                animationSpec = tween(durationMillis = 250),
                label = "videoTranscriptBottomPadding"
            )
            VideoTranscriptOverlay(
                lines = transcript,
                currentPositionMs = currentPositionMs,
                bottomPadding = transcriptBottomPadding,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
        AnimatedVisibility(
            visible = overlayVisible,
            enter = fadeIn(tween(durationMillis = 250)),
            exit = fadeOut(tween(durationMillis = 250)),
            modifier = Modifier.align(Alignment.TopStart)
        ) {
            Box(
                modifier = Modifier
                    .padding(10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(onClick = onExit)
                    .padding(7.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.encore_icon_chevron_down_24),
                    contentDescription = stringResource(R.string.exit_fullscreen_video),
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        AnimatedVisibility(
            visible = overlayVisible,
            enter = fadeIn(tween(durationMillis = 250)),
            exit = fadeOut(tween(durationMillis = 250)),
            modifier = Modifier.align(Alignment.TopEnd)
        ) {
            Box {
                Box(
                    modifier = Modifier
                        .padding(10.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable { settingsSheetOpen = true }
                        .padding(7.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.encore_icon_more_android_24),
                        contentDescription = stringResource(R.string.more_options),
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }

            }
        }
        AnimatedVisibility(
            visible = overlayVisible,
            enter = fadeIn(tween(durationMillis = 250)),
            exit = fadeOut(tween(durationMillis = 250)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier.padding(bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(28.dp)
                ) {
                    EncoreIconButton(
                        iconRes = R.drawable.encore_icon_skip_back_24,
                        contentDescription = stringResource(R.string.previous),
                        onClick = onSkipPrevious,
                        tint = Color.White,
                        size = 48.dp,
                        iconSize = 30.dp,
                        enabled = canSkipPrevious
                    )
                    EncorePlayButton(
                        isPlaying = isPlaying,
                        onClick = onPlayPause,
                        size = 64.dp,
                        iconSize = 32.dp,
                        backgroundColor = Color.White,
                        iconColor = EncoreColors.PureBlack,
                        isLoading = isLoading
                    )
                    EncoreIconButton(
                        iconRes = R.drawable.encore_icon_skip_forward_24,
                        contentDescription = stringResource(R.string.next),
                        onClick = onSkipNext,
                        tint = Color.White,
                        size = 48.dp,
                        iconSize = 30.dp,
                        enabled = canSkipNext
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                NowPlayingSeekBarSection(
                    progress = progress,
                    durationMs = durationMs,
                    currentPositionMs = currentPositionMs,
                    onSeek = onSeek,
                    isLoading = isLoading,
                    canSeek = canSeek,
                    markers = chapterFractions(chapters, durationMs)
                )
            }
        }
        if (settingsSheetOpen) {
            VideoSettingsSheet(
                onDismiss = { settingsSheetOpen = false },
                hasTranscript = transcript.isNotEmpty(),
                transcriptShown = transcriptShown,
                onTranscriptToggle = { show ->
                    transcriptShown = show
                    settingsSheetOpen = false
                },
                translationEnabled = LyricsOptions.transcriptTranslationEnabled,
                onTranslationToggle = { on ->
                    LyricsOptions.setTranscriptTranslationEnabled(context, on)
                },
                translationLanguageLabel = translationLanguageValue,
                onPickTranslationLanguage = {
                    settingsSheetOpen = false
                    languageSheetOpen = true
                },
                videoQualities = videoQualities,
                selectedQuality = 0,
                onVideoQuality = { height ->
                    onVideoQuality(height)
                    settingsSheetOpen = false
                },
                playbackSpeed = playbackSpeed,
                onPlaybackSpeed = onPlaybackSpeed
            )
        }
        if (languageSheetOpen) {
            TranslationLanguageSheet(
                selectedCode = LyricsOptions.translationLanguage,
                onLanguageSelected = { code ->
                    LyricsOptions.setTranslationLanguage(context, code)
                },
                onDismiss = { languageSheetOpen = false }
            )
        }
    }
}

@Composable
private fun VideoTranscriptOverlay(
    lines: List<TranscriptLine>,
    currentPositionMs: Long,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val activeIndex = remember(currentPositionMs, lines) {
        lines.indexOfLast { currentPositionMs >= it.startMs }.coerceAtLeast(0)
    }
    val activeRow = lines.getOrNull(activeIndex)
    val row = if (activeRow?.speaker == true) lines.getOrNull(activeIndex + 1) ?: activeRow else activeRow
    if (row == null || row.speaker) return
    val translationOn = LyricsOptions.transcriptTranslationEnabled
    val text = if (translationOn) row.translation.ifBlank { row.text } else row.text
    Box(
        modifier = modifier
            .padding(bottom = bottomPadding)
            .padding(horizontal = 40.dp)
    ) {
        AnimatedContent(
            targetState = text,
            transitionSpec = {
                (fadeIn(tween(durationMillis = 200)) + slideInVertically { it / 6 })
                    .togetherWith(fadeOut(tween(durationMillis = 150)) + slideOutVertically { -it / 6 })
            },
            label = "videoTranscriptOverlay"
        ) { value ->
            Text(
                text = value,
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    textAlign = TextAlign.Center
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun MusicVideoSwitchRow(
    available: Boolean,
    active: Boolean,
    switching: Boolean,
    onSwitch: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!available && !active) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
    ) {
        MusicVideoSwitchPill(
            label = if (active) stringResource(R.string.audio) else stringResource(R.string.music_video),
            iconRes = if (active) R.drawable.encore_icon_audio_24 else R.drawable.encore_icon_video_24,
            switching = switching,
            onClick = { onSwitch(!active) }
        )
    }
}

@Composable
private fun MusicVideoSwitchPill(
    label: String,
    iconRes: Int,
    switching: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.2f))
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (switching) {
            CircularProgressIndicator(
                strokeWidth = 2.dp,
                modifier = Modifier.size(14.dp)
            )
        } else {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(14.dp)
            )
        }
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            style = EncoreTheme.typography.bodySmall,
            color = Color.White
        )
    }
}

/**
 * Real-time synchronized lyrics element, up to 2 lines with ellipsis.
 * Reference: revised_template_overlay.xml (@id/lyrics_element)
 * Constant 44dp height container ensures track title and controls below NEVER shift position!
 */
@Composable
private fun NowPlayingSyncedLyricLine(
    lyricLine: TimeSyncedLyric?,
    clockMs: State<Long>,
    visible: Boolean,
    height: Dp,
    onOpenLyrics: () -> Unit,
    alignment: LyricsAlignment = LyricsAlignment.LEFT,
    modifier: Modifier = Modifier
) {
    if (height <= 0.dp && !visible) return

    // The strip leans the way the reader asked: start, middle or end of
    // the width it spans. The karaoke sweep and the plain line share it.
    val textAlign = when (alignment) {
        LyricsAlignment.LEFT -> TextAlign.Start
        LyricsAlignment.CENTER -> TextAlign.Center
        LyricsAlignment.RIGHT -> TextAlign.End
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .padding(horizontal = 24.dp),
        contentAlignment = when (alignment) {
            LyricsAlignment.LEFT -> Alignment.CenterStart
            LyricsAlignment.CENTER -> Alignment.Center
            LyricsAlignment.RIGHT -> Alignment.CenterEnd
        }
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(300)) + slideInVertically(tween(350, easing = EncoreAnimation.DecelerateInterpolator)) { it },
            exit = fadeOut(tween(200)) + slideOutVertically(tween(200, easing = EncoreAnimation.DecelerateInterpolator)) { it }
        ) {
            AnimatedContent(
                targetState = lyricLine,
                transitionSpec = {
                    (slideInVertically(
                        animationSpec = tween(350, easing = EncoreAnimation.DecelerateInterpolator)
                    ) { fullHeight -> fullHeight } + fadeIn(tween(250)))
                        .togetherWith(
                            slideOutVertically(
                                animationSpec = tween(300, easing = EncoreAnimation.DecelerateInterpolator)
                            ) { fullHeight -> -fullHeight } + fadeOut(tween(200))
                        )
                },
                label = "1LineLyricsContent"
            ) { line ->
                if (line != null && line.isWordSynced) {
                    // The picked word-sync effect on the one-line strip too:
                    // same frame clock as the fullscreen view.
                    WordSyncedLyricText(
                        lyric = line,
                        positionMs = clockMs,
                        sungColor = Color.White,
                        unsungColor = Color.White.copy(alpha = 0.45f),
                        style = EncoreTheme.typography.titleMedium.copy(
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = textAlign
                        ),
                        maxLines = 2,
                        // The standalone lean drives the sweep and the word
                        // flow; without it both fall back to their Left
                        // default and the picked layout never reaches the
                        // word-synced strip.
                        textAlign = textAlign,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenLyrics() }
                    )
                } else {
                    Text(
                        text = line?.text.orEmpty(),
                        style = EncoreTheme.typography.titleMedium.copy(
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            textAlign = textAlign
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenLyrics() }
                    )
                }
            }
        }
    }
}

/**
 * Track Title, Artist & Feedback Buttons Row.
 * Tapping the title opens the album, tapping the artist opens the artist page.
 * Reference: track_info_nowplaying_view.xml & revised_template_overlay.xml (@id/track_info_feedback_container)
 * Live dump: track_info_view_title [63, 1598], feedback_buttons_container [765, 1596][1038, 1722]
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NowPlayingTrackInfoRow(
    title: String,
    artist: String,
    isExplicit: Boolean,
    isLiked: Boolean,
    showSmartShuffleBadge: Boolean,
    onTitleClick: () -> Unit,
    onTitleLongClick: (() -> Unit)? = null,
    onArtistClick: (() -> Unit)? = null,
    onArtistLongClick: (() -> Unit)? = null,
    onLikeClick: () -> Unit,
    onLikeLongClick: (() -> Unit)? = null,
    onBanClick: (() -> Unit)? = null,
    coverUrl: String? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (coverUrl != null) {
            EncoreArtworkImage(
                imageUrl = coverUrl,
                contentDescription = null,
                cornerRadius = 8.dp,
                requestSize = 128,
                modifier = Modifier.size(48.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            // The title and artist hand over with the same half-height slide
            // the tablet's track info already uses, so a skip reads as one
            // motion everywhere: the artwork breathes over, the text lifts.
            AnimatedContent(
                targetState = title,
                transitionSpec = {
                    (slideInVertically { it / 2 } + fadeIn(tween(200)))
                        .togetherWith(slideOutVertically { -it / 2 } + fadeOut(tween(150)))
                },
                label = "npvTrackTitle"
            ) { currentTitle ->
                Text(
                    text = currentTitle,
                    style = EncoreTheme.typography.titleLarge.copy(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.combinedClickable(
                        onClick = onTitleClick,
                        onLongClick = onTitleLongClick
                    )
                )
            }
            Spacer(modifier = Modifier.height(EncoreSpacers.Tighter4))
            AnimatedContent(
                targetState = artist,
                transitionSpec = {
                    (slideInVertically { it / 2 } + fadeIn(tween(200)))
                        .togetherWith(slideOutVertically { -it / 2 } + fadeOut(tween(150)))
                },
                label = "npvTrackArtist"
            ) { currentArtist ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isExplicit) {
                        EncoreExplicitTag(
                            modifier = Modifier.padding(end = 8.dp),
                            size = 16.dp,
                            cornerRadius = 3.dp,
                            fontSize = 10.sp
                        )
                    }
                    if (showSmartShuffleBadge) {
                        Icon(
                            painter = painterResource(id = R.drawable.encore_icon_enhance_badge_16),
                            contentDescription = stringResource(R.string.smart_shuffle_on),
                            tint = EncoreColors.Green,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(14.dp)
                        )
                    }
                    Text(
                        text = currentArtist,
                        style = EncoreTheme.typography.bodyMedium.copy(color = Color.White.copy(alpha = 0.70f)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (onArtistClick != null) {
                            Modifier.combinedClickable(
                                onClick = onArtistClick,
                                onLongClick = onArtistLongClick
                            )
                        } else {
                            Modifier
                        }
                    )
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBanClick != null) {
                EncoreIconButton(
                    iconRes = R.drawable.encore_icon_ban_24,
                    contentDescription = stringResource(R.string.don_t_play_this),
                    onClick = onBanClick,
                    tint = Color.White.copy(alpha = 0.70f),
                    size = 48.dp,
                    iconSize = 24.dp
                )
            }
            EncoreHeartButton(
                isLiked = isLiked,
                onLikeToggle = onLikeClick,
                onLikeLongClick = onLikeLongClick,
                size = 48.dp,
                iconSize = 28.dp
            )
        }
    }
}

/**
 * Horizontal padding 24dp aligns perfectly with timestamps, track title, and album artwork.
 * Live dump bounds: position [63, 1809], duration [948, 1809] (24dp screen margins)
 */
@Composable
private fun NowPlayingSeekBarSection(
    progress: Float,
    durationMs: Long,
    currentPositionMs: Long,
    onSeek: (Float) -> Unit,
    isLoading: Boolean,
    canSeek: Boolean = true,
    markers: List<Float> = emptyList(),
    /** Ambient Focus: the timeline thins and its marks go quiet. */
    minimal: Boolean = false,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        EncoreSeekBar(
            progress = progress,
            durationMs = durationMs,
            onSeek = onSeek,
            isLoading = isLoading,
            enabled = canSeek,
            markers = markers,
            minimal = minimal,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = formatTimeMs(currentPositionMs),
                style = EncoreTheme.typography.marginal.copy(
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = if (minimal) 0.45f else 0.70f),
                    fontFeatureSettings = "tnum"
                ),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = formatTimeMs(durationMs),
                style = EncoreTheme.typography.marginal.copy(
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = if (minimal) 0.45f else 0.70f),
                    fontFeatureSettings = "tnum"
                ),
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/**
 * Podcast controls: speed pill, skip 15s, previous, play/pause, next.
 * Reference: web player control-button-seek-back-15 / control-button-playback-speed.
 */
private val EPISODE_SPEED_OPTIONS = listOf(0.5f, 0.8f, 1f, 1.2f, 1.5f, 2f, 2.5f, 3f, 3.5f)

private fun chapterFractions(chapters: List<ChapterMarker>, durationMs: Long): List<Float> {
    if (durationMs <= 0L) return emptyList()
    return chapters.map { it.startMs / durationMs.toFloat() }
}

@Composable
private fun EpisodeControlsRow(
    playbackSpeed: Float,
    isPlaying: Boolean,
    isLoading: Boolean,
    onPlaybackSpeed: (Float) -> Unit,
    onSkipSeek: (Long) -> Unit,
    onSkipPreviousClick: () -> Unit,
    onPlayPauseClick: () -> Unit,
    onSkipNextClick: () -> Unit,
    canSkipNext: Boolean = true,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        SpeedPill(
            speed = playbackSpeed,
            onSelect = onPlaybackSpeed
        )

        EncoreIconButton(
            iconRes = R.drawable.encore_icon_seek_back_15,
            contentDescription = stringResource(R.string.back_15_seconds),
            onClick = { onSkipSeek(-15_000L) },
            tint = EncoreColors.TextPrimary,
            size = 48.dp,
            iconSize = 26.dp
        )

        EncoreIconButton(
            iconRes = R.drawable.encore_icon_skip_back_24,
            contentDescription = stringResource(R.string.previous),
            onClick = onSkipPreviousClick,
            tint = EncoreColors.TextPrimary,
            size = 44.dp,
            iconSize = 26.dp
        )

        EncorePlayButton(
            isPlaying = isPlaying,
            onClick = onPlayPauseClick,
            size = 64.dp,
            iconSize = 32.dp,
            backgroundColor = Color.White,
            iconColor = EncoreColors.PureBlack,
            isLoading = isLoading
        )

        EncoreIconButton(
            iconRes = R.drawable.encore_icon_skip_forward_24,
            contentDescription = stringResource(R.string.next),
            onClick = onSkipNextClick,
            tint = EncoreColors.TextPrimary,
            size = 48.dp,
            iconSize = 30.dp,
            enabled = canSkipNext
        )

        EncoreIconButton(
            iconRes = R.drawable.encore_icon_seek_forward_15,
            contentDescription = stringResource(R.string.forward_15_seconds),
            onClick = { onSkipSeek(15_000L) },
            tint = EncoreColors.TextPrimary,
            size = 48.dp,
            iconSize = 26.dp
        )
    }
}

@Composable
private fun SpeedPill(
    speed: Float,
    onSelect: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f))
                .clickable { expanded = true }
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = if (speed == 1f) "1" else String.format(java.util.Locale.US, "%.1f", speed),
                style = EncoreTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                color = Color.White
            )
            Text(
                text = "×",
                style = EncoreTheme.typography.marginal.copy(
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White,
                modifier = Modifier.padding(start = 1.dp)
            )
        }
        EncoreMenu(
            expanded = expanded,
            onDismiss = { expanded = false }
        ) {
            EPISODE_SPEED_OPTIONS.forEach { option ->
                EncoreMenuItem(
                    label = if (option == 1f) "1x" else String.format(java.util.Locale.US, "%.1fx", option),
                    selected = kotlin.math.abs(option - speed) < 0.01f,
                    onClick = {
                        expanded = false
                        onSelect(option)
                    }
                )
            }
        }
    }
}

/**
 * Playback Controls (Shuffle, Previous, Play/Pause, Next, Repeat).
 * Reference: revised_template_overlay.xml (@id/playback_controls_container) -> paddingHorizontal 16dp
 */
/**
 * A small pill above the music controls that jumps straight to the stretch of
 * the song listeners replay the most. Music only: a podcast has no chorus.
 *
 * The jump target is derived from what is already on screen — the time-synced
 * lyrics — plus the track's duration, so there is nothing to fetch and the
 * pill can appear the moment lyrics land. Songs without synced lyrics fall
 * back to a fixed share of the duration, which still beats "somewhere in the
 * middle" for the common case of a long intro.
 *
 * [asTile] stretches it into the tablet shortcut row's tile metrics — full
 * width, the tiles' corner radius, tint and paddings — so the row of action
 * tiles and the full-width jump button below read as one group.
 */
@Composable
private fun SongHighlightPill(
    lyrics: List<TimeSyncedLyric>,
    durationMs: Long,
    currentPositionMs: Long,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    asTile: Boolean = false
) {
    if (!PlayerExtras.highlightJumpEnabled) return
    if (durationMs <= 0L) return
    val highlight = remember(lyrics, durationMs) {
        SongHighlights.locate(curve = null, lines = lyrics, durationMs = durationMs)
    }
    // Already inside the highlight: offering the jump again would be noise.
    val withinHighlight = currentPositionMs >= highlight.startMs &&
        currentPositionMs < highlight.startMs + 30_000L
    if (withinHighlight) return

    val ink = if (asTile) Color.White.copy(alpha = 0.85f) else EncoreColors.TextPrimary
    Row(
        modifier = modifier
            .then(if (asTile) Modifier.fillMaxWidth() else Modifier)
            .clip(
                if (asTile) RoundedCornerShape(EncoreCornerRadii.Larger3)
                else RoundedCornerShape(999.dp)
            )
            .background(Color.White.copy(alpha = if (asTile) 0.08f else 0.10f))
            .clickable {
                onSeek(highlight.startMs.toFloat() / durationMs.toFloat())
            }
            .padding(
                horizontal = if (asTile) 16.dp else 12.dp,
                vertical = if (asTile) 14.dp else 6.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (asTile) 10.dp else 6.dp)
    ) {
        Icon(
            painter = painterResource(R.drawable.encore_icon_deepfeel_24),
            contentDescription = null,
            tint = ink,
            modifier = Modifier.size(if (asTile) 20.dp else 14.dp)
        )
        Text(
            text = stringResource(R.string.jump_to_best_part),
            style = if (asTile) {
                EncoreTheme.typography.bodyMedium.copy(color = ink)
            } else {
                EncoreTheme.typography.marginal.copy(color = ink)
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun NowPlayingControlsRow(
    shuffleMode: ShuffleMode,
    repeatMode: RepeatMode,
    isPlaying: Boolean,
    isLoading: Boolean,
    canShuffle: Boolean,
    canSmartShuffle: Boolean,
    canRepeat: Boolean,
    canSkipPrevious: Boolean = true,
    canSkipNext: Boolean = true,
    onShuffleClick: () -> Unit,
    onShuffleLongClick: (() -> Unit)? = null,
    onSkipPreviousClick: () -> Unit,
    onPlayPauseClick: () -> Unit,
    onSkipNextClick: () -> Unit,
    onRepeatClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        EncoreSmartShuffleButton(
            mode = shuffleMode,
            onClick = onShuffleClick,
            onLongClick = onShuffleLongClick,
            size = 48.dp,
            enabled = canShuffle
        )

        EncoreIconButton(
            iconRes = R.drawable.encore_icon_skip_back_24,
            contentDescription = stringResource(R.string.previous),
            onClick = onSkipPreviousClick,
            tint = EncoreColors.TextPrimary,
            size = 48.dp,
            iconSize = 30.dp,
            enabled = canSkipPrevious
        )

        EncorePlayButton(
            isPlaying = isPlaying,
            onClick = onPlayPauseClick,
            size = 64.dp,
            iconSize = 32.dp,
            backgroundColor = Color.White,
            iconColor = EncoreColors.PureBlack,
            isLoading = isLoading
        )

        EncoreIconButton(
            iconRes = R.drawable.encore_icon_skip_forward_24,
            contentDescription = stringResource(R.string.next),
            onClick = onSkipNextClick,
            tint = EncoreColors.TextPrimary,
            size = 48.dp,
            iconSize = 30.dp,
            enabled = canSkipNext
        )

        EncoreRepeatButton(
            mode = repeatMode,
            onClick = onRepeatClick,
            size = 48.dp,
            enabled = canRepeat
        )
    }
}

/**
 * Bottom Device & Share / Queue Row.
 * Reference: revised_template_overlay_footer.xml -> marginStart/End 8dp (@dimen/footer_button_margin)
 */
@Composable
private fun NowPlayingFooterRow(
    connectedDeviceName: String,
    onDeviceClick: () -> Unit,
    onQueueClick: () -> Unit,
    onShareClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onDeviceClick)
                .padding(vertical = EncoreSpacers.Tighter4, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EncoreIconButton(
                iconRes = R.drawable.encore_icon_devices_24,
                contentDescription = stringResource(R.string.connected_devices),
                onClick = onDeviceClick,
                tint = if (connectedDeviceName.isNotBlank()) EncoreColors.Green else EncoreColors.TextPrimary,
                size = 32.dp,
                iconSize = 20.dp
            )
            if (connectedDeviceName.isNotBlank()) {
                Text(
                    text = connectedDeviceName,
                    style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.Green),
                    modifier = Modifier.padding(start = 2.dp)
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            EncoreIconButton(
                iconRes = R.drawable.encore_icon_share_android_24,
                contentDescription = stringResource(R.string.share),
                onClick = onShareClick,
                tint = Color.White.copy(alpha = 0.70f),
                size = 40.dp,
                iconSize = 20.dp
            )
            EncoreIconButton(
                iconRes = R.drawable.encore_icon_queue_24,
                contentDescription = stringResource(R.string.queue),
                onClick = onQueueClick,
                tint = Color.White.copy(alpha = 0.70f),
                size = 40.dp,
                iconSize = 22.dp
            )
        }
    }
}

@Composable
private fun TabletFullscreenNowPlaying(
    title: String,
    artist: String,
    isExplicit: Boolean,
    isLiked: Boolean,
    isEnhancedTrack: Boolean,
    isPlaying: Boolean,
    isLoading: Boolean,
    progress: Float,
    durationMs: Long,
    currentPositionMs: Long,
    isEpisode: Boolean,
    playbackSpeed: Float,
    chapters: List<ChapterMarker>,
    shuffleMode: ShuffleMode,
    repeatMode: RepeatMode,
    canShuffle: Boolean,
    canSmartShuffle: Boolean,
    canRepeat: Boolean,
    canSkipPrevious: Boolean,
    canSkipNext: Boolean = true,
    canSeek: Boolean,
    connectedDeviceName: String,
    coverUrl: String?,
    canvasFilePath: String?,
    canvasActive: Boolean,
    /** Whether the canvas loop stops pushing frames: a fullscreen reader
     *  covering the player whole would have it decode for no one. */
    canvasPaused: Boolean = false,
    videoActive: Boolean,
    musicVideoAvailable: Boolean,
    videoSwitching: Boolean,
    videoQualities: List<Int>,
    lyrics: List<TimeSyncedLyric>,
    activeLyricIndex: Int,
    activeLyricLine: TimeSyncedLyric?,
    lyricClock: State<Long>,
    transcript: List<TranscriptLine>,
    activeTranscriptIndex: Int,
    previewTranscriptRow: TranscriptLine?,
    transcriptClock: State<Long>,
    lyricsAvailable: Boolean,
    lyricsCardVisible: Boolean,
    transcriptAvailable: Boolean,
    previewLyricVisible: Boolean,
    previewTranscriptVisible: Boolean,
    showAboutArtist: Boolean,
    artistName: String,
    monthlyListeners: String,
    artistBio: String,
    artistImageUrl: String?,
    artistImageLoading: Boolean,
    isFollowingArtist: Boolean,
    onFollowToggle: (Boolean) -> Unit,
    nowPlayingComments: List<com.quackify.backend.model.EpisodeComment>,
    selfUserUri: String,
    onRefreshComments: () -> Unit,
    onEpisodeComment: suspend (String) -> Boolean,
    onLoadCommentReplies: suspend (String, String?) -> com.quackify.backend.model.EpisodeCommentReplies?,
    onCommentReaction: suspend (String, String) -> Boolean,
    onRemoveCommentReaction: suspend (String) -> Boolean,
    onLoadCommentReactions: suspend (String) -> com.quackify.backend.model.EpisodeCommentReactions?,
    onDeleteComment: suspend (String) -> Boolean,
    previousTrack: TrackItem?,
    nextTrack: TrackItem?,
    autoplayOnEnd: Boolean = false,
    reveal: Float,
    scrollState: ScrollState,
    artworkSwipeModifier: Modifier,
    resolvedContextTitle: String,
    contextSubtitle: String?,
    dominantColor: Color,
    dynamicArtworkColor: Color,
    onCollapseClick: () -> Unit,
    onMoreClick: () -> Unit,
    onToggleViewLayout: (() -> Unit)?,
    onPlayPauseClick: () -> Unit,
    onSkipNextClick: () -> Unit,
    onSkipPreviousClick: () -> Unit,
    onSkipToPreviousClick: () -> Unit,
    onLikeClick: () -> Unit,
    onLikeLongClick: (() -> Unit)? = null,
    onShuffleClick: () -> Unit,
    onShuffleLongClick: (() -> Unit)? = null,
    onRepeatClick: () -> Unit,
    onSeek: (Float) -> Unit,
    onQueueClick: () -> Unit,
    onDeviceClick: () -> Unit,
    onShareClick: () -> Unit,
    onTitleClick: () -> Unit,
    onTitleLongClick: (() -> Unit)?,
    onArtistClick: (() -> Unit)? = null,
    onArtistLongClick: (() -> Unit)?,
    onContextClick: (() -> Unit)? = null,
    onBanClick: (() -> Unit)?,
    onSwitchVideo: (Boolean) -> Unit,
    onToggleVideoFullscreen: (Boolean) -> Unit,
    onVideoQuality: (Int) -> Unit,
    onVideoSurface: (android.view.Surface?) -> Unit,
    onPlaybackSpeed: (Float) -> Unit,
    onSkipSeek: (Long) -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenTranscript: () -> Unit,
    onShareLyrics: () -> Unit,
    /** Whether the blob wash underneath the controls animates: the lyrics
     *  reader covers the card whole while it is open, so it starves. */
    ambient: Boolean = true,
    /** Ambient Focus: whether the quiet hand has stepped the chrome aside. */
    idle: Boolean = false
) {
    val idleChromeAlpha by animateFloatAsState(
        targetValue = if (idle) 0f else 1f,
        animationSpec = tween(AMBIENT_IDLE_FADE_MS, easing = EncoreAnimation.DecelerateInterpolator),
        label = "tabletIdleChromeAlpha"
    )
    // The idle's own light under the cover: the tablet's art pane keeps the
    // track's backdrop color glowing under the artwork while the quiet hand
    // holds the arrangement.
    val idleGlowAlpha by animateFloatAsState(
        targetValue = if (idle) 1f else 0f,
        animationSpec = tween(AMBIENT_IDLE_FADE_MS, easing = EncoreAnimation.DecelerateInterpolator),
        label = "tabletIdleGlowAlpha"
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .animatedStatusBarsPadding()
            .animatedNavigationBarsPadding()
    ) {
        // Idle keeps the header's place and only dims it.
        Box(modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha }) {
            NowPlayingHeaderRow(
                resolvedContextTitle = resolvedContextTitle,
                contextSubtitle = contextSubtitle,
                showCollapse = true,
                onCollapseClick = onCollapseClick,
                onMoreClick = onMoreClick,
                dominantColor = dominantColor,
                onToggleViewLayout = onToggleViewLayout,
                onContextClick = onContextClick
            )
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        ) {
            // Ambient idle frees the content pane and the art takes the whole
            // row: the cover and the line under it settle dead-centre of the
            // screen instead of leaning left of the cards. Both panes hand the
            // space over on the same clock, so the row's split glides the whole
            // way instead of jumping at either end.
            val artPaneWeight by animateFloatAsState(
                targetValue = if (idle) 1f else TABLET_ARTWORK_PANE_WEIGHT,
                animationSpec = tween(AMBIENT_IDLE_FADE_MS, easing = EncoreAnimation.DecelerateInterpolator),
                label = "tabletArtPaneWeight"
            )
            val contentPaneWeight by animateFloatAsState(
                targetValue = if (idle) TABLET_CONTENT_PANE_FLOOR_WEIGHT else TABLET_CONTENT_PANE_WEIGHT,
                animationSpec = tween(AMBIENT_IDLE_FADE_MS, easing = EncoreAnimation.DecelerateInterpolator),
                label = "tabletContentPaneWeight"
            )
            Column(
                modifier = Modifier
                    .weight(artPaneWeight)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .revealAt(reveal, REVEAL_ARTWORK_DELAY_MS / REVEAL_MS.toFloat()),
                    contentAlignment = Alignment.Center
                ) {
                    if (videoActive || canvasActive) {
                        NowPlayingArtworkCard(
                            title = title,
                            coverUrl = coverUrl,
                            dominantColor = dynamicArtworkColor,
                            backgroundColor = dominantColor,
                            canvasFilePath = canvasFilePath,
                            isCanvasEnabled = canvasActive,
                            canvasPaused = canvasPaused,
                            videoActive = videoActive,
                            gestureModifier = if (canvasActive && !videoActive) artworkSwipeModifier else Modifier,
                            videoQualities = videoQualities,
                            onVideoQuality = onVideoQuality,
                            onVideoSurface = onVideoSurface,
                            onToggleVideoFullscreen = { onToggleVideoFullscreen(true) },
                            modifier = Modifier
                                .aspectRatio(if (videoActive) 16f / 9f else 1.0f)
                                .idleArtworkGlow(dominantColor) { idleGlowAlpha }
                        )
                    } else {
                        SwipableTrackArtwork(
                            currentTitle = title,
                            currentCoverUrl = coverUrl,
                            currentDominantColor = dynamicArtworkColor,
                            cardBackgroundColor = dominantColor,
                            previousTrack = previousTrack,
                            nextTrack = nextTrack,
                            autoplayOnEnd = autoplayOnEnd,
                            canSwipePrevious = canSkipPrevious,
                            canSwipeNext = canSkipNext,
                            onSwipePrevious = onSkipToPreviousClick,
                            onSwipeNext = onSkipNextClick,
                            modifier = Modifier
                                .fillMaxSize()
                                .idleArtworkGlow(dominantColor) { idleGlowAlpha }
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .revealAt(reveal, REVEAL_INFO_DELAY_MS / REVEAL_MS.toFloat())
                ) {
                    NowPlayingSyncedLyricLine(
                        lyricLine = activeLyricLine,
                        clockMs = lyricClock,
                        visible = previewLyricVisible,
                        height = if (previewLyricVisible) 44.dp else 0.dp,
                        onOpenLyrics = onOpenLyrics,
                        // The tablet's strip sits under the cover art; its
                        // lean is its own setting, so the reader can keep
                        // the phone's title-line left while the tablet's
                        // under-cover line centres.
                        alignment = LyricsOptions.underCoverAlignment
                    )
                    NowPlayingTranscriptLine(
                        line = previewTranscriptRow,
                        clockMs = transcriptClock,
                        ink = contrastInk(dynamicArtworkColor),
                        visible = previewTranscriptVisible,
                        height = if (previewTranscriptVisible) {
                            if (previewTranscriptRow?.translation?.isNotBlank() == true) 62.dp else 44.dp
                        } else {
                            0.dp
                        },
                        onOpenTranscript = onOpenTranscript,
                        // The transcript under the cover is not a lyrics
                        // surface: neither lyrics layout setting reaches it.
                        // It keeps its own fixed centre lean.
                        alignment = LyricsAlignment.CENTER
                    )
                    Box(modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha }) {
                        MusicVideoSwitchRow(
                            available = musicVideoAvailable,
                            active = videoActive,
                            switching = videoSwitching,
                            onSwitch = onSwitchVideo
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }

            // Ambient idle folds the reading pane away — the lyrics and about
            // cards fade with the rest of the chrome anyway, and their slot is
            // what the freed artwork weight claims. The pane's own weight
            // animates on the art's clock down to a hair above zero: a fixed
            // weight made the slot pop out in one frame when the visibility
            // dropped its node at the exit's end, and pop back in at full size
            // on the wake — the artwork snapped the last stretch to the centre
            // instead of gliding there, and jumped the same way on the way out.
            AnimatedVisibility(
                visible = !idle,
                modifier = Modifier.weight(contentPaneWeight),
                enter = fadeIn(tween(200)) + expandHorizontally(tween(AMBIENT_IDLE_FADE_MS, easing = EncoreAnimation.DecelerateInterpolator)),
                exit = fadeOut(tween(200)) + shrinkHorizontally(tween(AMBIENT_IDLE_FADE_MS, easing = EncoreAnimation.DecelerateInterpolator))
            ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(start = 24.dp)
                    .verticalScroll(state = scrollState)
            ) {
                NowPlayingLyricsCard(
                    visible = lyricsCardVisible,
                    lyrics = lyrics,
                    activeIndex = activeLyricIndex,
                    clockMs = lyricClock,
                    dominantColor = dynamicArtworkColor,
                    onOpenLyrics = onOpenLyrics,
                    onShareLyrics = onShareLyrics,
                    peekHeight = TABLET_LYRICS_PEEK_HEIGHT,
                    expandedHeight = TABLET_LYRICS_EXPANDED_HEIGHT,
                    expandable = true,
                    alignment = LyricsOptions.cardAlignment,
                    modifier = Modifier.revealAt(reveal, REVEAL_INFO_DELAY_MS / REVEAL_MS.toFloat())
                        .graphicsLayer { alpha = idleChromeAlpha }
                )

                NowPlayingTranscriptCard(
                    // Same switch as the phone layouts: the tablet's card
                    // follows the three-dot toggle too.
                    visible = transcriptAvailable && LyricsOptions.transcriptCard,
                    lines = transcript,
                    activeIndex = activeTranscriptIndex,
                    clockMs = transcriptClock,
                    dominantColor = dynamicArtworkColor,
                    onOpenTranscript = onOpenTranscript,
                    peekHeight = TABLET_LYRICS_PEEK_HEIGHT,
                    modifier = Modifier.revealAt(reveal, REVEAL_INFO_DELAY_MS / REVEAL_MS.toFloat())
                        .graphicsLayer { alpha = idleChromeAlpha }
                )

                // The action row sits between the lyrics preview and the
                // About card: the shortcuts (queue, share, listening on and
                // the Best part pill under them) are what the hand reaches
                // for mid-song, the artist bio is the deeper dive.
                Spacer(modifier = Modifier.height(EncoreSpacers.Base))

                TabletShortcutRow(
                    connectedDeviceName = connectedDeviceName,
                    onQueueClick = onQueueClick,
                    onShareClick = onShareClick,
                    onDeviceClick = onDeviceClick,
                    bestPart = {
                        if (!isEpisode) {
                            Spacer(modifier = Modifier.height(12.dp))
                            SongHighlightPill(
                                lyrics = lyrics,
                                durationMs = durationMs,
                                currentPositionMs = currentPositionMs,
                                onSeek = onSeek,
                                asTile = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .revealAt(reveal, REVEAL_REST_DELAY_MS / REVEAL_MS.toFloat())
                        .graphicsLayer { alpha = idleChromeAlpha }
                )

                if (!isLoading && showAboutArtist) {
                    Spacer(modifier = Modifier.height(EncoreSpacers.Base))

                    NowPlayingAboutArtistCard(
                        artist = artistName,
                        monthlyListeners = monthlyListeners,
                        artistBio = artistBio,
                        artistImageUrl = artistImageUrl,
                        imageLoading = artistImageLoading && artistImageUrl.isNullOrBlank(),
                        isFollowingArtist = isFollowingArtist,
                        onFollowToggle = { onFollowToggle(!isFollowingArtist) },
                        onArtistClick = onArtistClick,
                        isPodcastPublisher = isEpisode,
                        modifier = Modifier.revealAt(reveal, REVEAL_CONTROLS_DELAY_MS / REVEAL_MS.toFloat())
                            .graphicsLayer { alpha = idleChromeAlpha }
                    )

                    if (isEpisode) {
                        Spacer(modifier = Modifier.height(EncoreSpacers.Base))

                        NowPlayingEpisodeCommentsCard(
                            comments = nowPlayingComments,
                            onRefresh = onRefreshComments,
                            onPostComment = onEpisodeComment,
                            onLoadReplies = onLoadCommentReplies,
                            onReact = onCommentReaction,
                            onRemoveReaction = onRemoveCommentReaction,
                            onLoadReactions = onLoadCommentReactions,
                            selfUserUri = selfUserUri,
                            onDeleteComment = onDeleteComment,
                            modifier = Modifier.revealAt(reveal, REVEAL_CONTROLS_DELAY_MS / REVEAL_MS.toFloat())
                                .graphicsLayer { alpha = idleChromeAlpha }
                        )
                    }
                }

            }
            }
        }

        TabletControlCard(
            title = title,
            artist = artist,
            isExplicit = isExplicit,
            isLiked = isLiked,
            isEnhancedTrack = isEnhancedTrack,
            isPlaying = isPlaying,
            isLoading = isLoading,
            progress = progress,
            durationMs = durationMs,
            currentPositionMs = currentPositionMs,
            isEpisode = isEpisode,
            playbackSpeed = playbackSpeed,
            chapters = chapters,
            shuffleMode = shuffleMode,
            repeatMode = repeatMode,
            canShuffle = canShuffle,
            canSmartShuffle = canSmartShuffle,
            canRepeat = canRepeat,
            canSkipPrevious = canSkipPrevious,
            canSkipNext = canSkipNext,
            canSeek = canSeek,
            dominantColor = dominantColor,
            onTitleClick = onTitleClick,
            onTitleLongClick = onTitleLongClick,
            onArtistClick = onArtistClick,
            onArtistLongClick = onArtistLongClick,
            onLikeClick = onLikeClick,
            onLikeLongClick = onLikeLongClick,
            onBanClick = onBanClick,
            onShuffleClick = onShuffleClick,
            onShuffleLongClick = onShuffleLongClick,
            onSkipPreviousClick = onSkipPreviousClick,
            onPlayPauseClick = onPlayPauseClick,
            onSkipNextClick = onSkipNextClick,
            onRepeatClick = onRepeatClick,
            onSeek = onSeek,
            onPlaybackSpeed = onPlaybackSpeed,
            onSkipSeek = onSkipSeek,
            ambient = ambient,
            idle = idle,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .revealAt(reveal, REVEAL_CONTROLS_DELAY_MS / REVEAL_MS.toFloat())
        )
    }
}

@Composable
private fun TabletControlCard(
    title: String,
    artist: String,
    isExplicit: Boolean,
    isLiked: Boolean,
    isEnhancedTrack: Boolean,
    isPlaying: Boolean,
    isLoading: Boolean,
    progress: Float,
    durationMs: Long,
    currentPositionMs: Long,
    isEpisode: Boolean,
    playbackSpeed: Float,
    chapters: List<ChapterMarker>,
    shuffleMode: ShuffleMode,
    repeatMode: RepeatMode,
    canShuffle: Boolean,
    canSmartShuffle: Boolean,
    canRepeat: Boolean,
    canSkipPrevious: Boolean,
    canSkipNext: Boolean = true,
    canSeek: Boolean,
    dominantColor: Color,
    onTitleClick: () -> Unit,
    onTitleLongClick: (() -> Unit)?,
    onArtistClick: (() -> Unit)? = null,
    onArtistLongClick: (() -> Unit)?,
    onContextClick: (() -> Unit)? = null,
    onLikeClick: () -> Unit,
    onLikeLongClick: (() -> Unit)? = null,
    onBanClick: (() -> Unit)?,
    onShuffleClick: () -> Unit,
    onShuffleLongClick: (() -> Unit)? = null,
    onSkipPreviousClick: () -> Unit,
    onPlayPauseClick: () -> Unit,
    onSkipNextClick: () -> Unit,
    onRepeatClick: () -> Unit,
    onSeek: (Float) -> Unit,
    onPlaybackSpeed: (Float) -> Unit,
    onSkipSeek: (Long) -> Unit,
    /** Whether the blob wash underneath the controls animates: the lyrics
     *  reader covers the card whole while it is open, so it starves. */
    ambient: Boolean = true,
    /** Ambient Focus: whether the quiet hand has dimmed the transport row. */
    idle: Boolean = false,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier) {
        val wide = !isEpisode && maxWidth >= TABLET_CONTROL_WIDE_MIN_WIDTH_DP
        // Ambient Focus thins the card and folds the transport slot: the
        // quiet card is a single slimmer row — the title holds the left
        // edge, the heart and the timeline ride the right one together.
        val idleChromeAlpha by animateFloatAsState(
            targetValue = if (idle) 0f else 1f,
            animationSpec = tween(AMBIENT_IDLE_FADE_MS, easing = EncoreAnimation.DecelerateInterpolator),
            label = "controlCardIdleChromeAlpha"
        )
        val idleVerticalPadding by animateDpAsState(
            targetValue = if (idle) 8.dp else 16.dp,
            animationSpec = tween(AMBIENT_IDLE_FADE_MS, easing = EncoreAnimation.DecelerateInterpolator),
            label = "controlCardIdlePadding"
        )
        val shape = RoundedCornerShape(EncoreCornerRadii.Larger3)
        // The card rides on the same dimmed-black animated wash as the
        // DeepFeel lyrics background: a gradient steeped in the artwork color
        // with slowly drifting color blobs breathing underneath the controls.
        // Idle leans the same wash into its darkest register, so the quiet
        // card reads as a dark surface whatever the artwork underneath it.
        val artworkPalette = rememberDeepFeelPalette(dominantColor)
        val idlePalette = remember(artworkPalette) {
            DeepFeelPalette(
                base = lerp(artworkPalette.base, Color(0xFF06060A), 0.88f),
                accent = lerp(artworkPalette.accent, Color(0xFF08080E), 0.9f),
                glow = lerp(artworkPalette.glow, Color(0xFF08080E), 0.92f),
                deepTop = lerp(artworkPalette.deepTop, Color(0xFF040408), 0.8f),
                deepBottom = Color(0xFF020205),
            )
        }
        val idleColorSpec = tween<Color>(
            durationMillis = AMBIENT_IDLE_FADE_MS,
            easing = EncoreAnimation.DecelerateInterpolator
        )
        val idleCardBase by animateColorAsState(
            targetValue = if (idle) idlePalette.base else artworkPalette.base,
            animationSpec = idleColorSpec,
            label = "idleCardBase"
        )
        val idleCardAccent by animateColorAsState(
            targetValue = if (idle) idlePalette.accent else artworkPalette.accent,
            animationSpec = idleColorSpec,
            label = "idleCardAccent"
        )
        val idleCardGlow by animateColorAsState(
            targetValue = if (idle) idlePalette.glow else artworkPalette.glow,
            animationSpec = idleColorSpec,
            label = "idleCardGlow"
        )
        val idleCardTop by animateColorAsState(
            targetValue = if (idle) idlePalette.deepTop else artworkPalette.deepTop,
            animationSpec = idleColorSpec,
            label = "idleCardTop"
        )
        val idleCardBottom by animateColorAsState(
            targetValue = if (idle) idlePalette.deepBottom else artworkPalette.deepBottom,
            animationSpec = idleColorSpec,
            label = "idleCardBottom"
        )
        val deepFeelPalette = DeepFeelPalette(
            base = idleCardBase,
            accent = idleCardAccent,
            glow = idleCardGlow,
            deepTop = idleCardTop,
            deepBottom = idleCardBottom
        )
        val flowPhases = if (ambient) rememberDeepFeelFlowPhases() else null
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(elevation = 16.dp, shape = shape)
                .clip(shape)
                .deepFeelBackdrop(
                    topColor = deepFeelPalette.deepTop,
                    bottomColor = deepFeelPalette.deepBottom,
                    palette = deepFeelPalette,
                    phases = flowPhases,
                    flowReveal = 1f
                )
                .border(0.6.dp, Color.White.copy(alpha = 0.08f), shape)
                .padding(horizontal = 20.dp, vertical = idleVerticalPadding)
        ) {
            if (wide) {
                // The quiet card: the title holds the left edge; the heart
                // and the timeline ride the right one together. The handover
                // rides the ambient clock: the heart, the timeline and the
                // transport trade their places in one crossfade, never a
                // jump cut.
                AnimatedContent(
                    targetState = idle,
                    transitionSpec = {
                        fadeIn(tween(AMBIENT_IDLE_FADE_MS, easing = EncoreAnimation.DecelerateInterpolator))
                            .togetherWith(
                                fadeOut(tween(AMBIENT_IDLE_FADE_MS, easing = EncoreAnimation.DecelerateInterpolator))
                            )
                    },
                    label = "wideControlCardIdleHandover"
                ) { quiet ->
                if (quiet) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        TabletTrackInfo(
                            title = title,
                            artist = artist,
                            isExplicit = isExplicit,
                            isEnhancedTrack = isEnhancedTrack,
                            isLiked = isLiked,
                            showHeart = false,
                            onTitleClick = onTitleClick,
                            onTitleLongClick = onTitleLongClick,
                            onArtistClick = onArtistClick,
                            onArtistLongClick = onArtistLongClick,
                            onLikeClick = onLikeClick,
                            onLikeLongClick = onLikeLongClick,
                            onBanClick = onBanClick,
                            modifier = Modifier.weight(1f)
                        )
                        EncoreHeartButton(
                            isLiked = isLiked,
                            onLikeToggle = onLikeClick,
                            onLikeLongClick = onLikeLongClick,
                            size = 44.dp,
                            iconSize = 26.dp
                        )
                        Column(modifier = Modifier.weight(1.15f)) {
                            TabletSeekSection(
                                progress = progress,
                                durationMs = durationMs,
                                currentPositionMs = currentPositionMs,
                                onSeek = onSeek,
                                isLoading = isLoading,
                                canSeek = canSeek,
                                markers = chapterFractions(chapters, durationMs),
                                minimal = true
                            )
                        }
                    }
                } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    TabletTrackInfo(
                        title = title,
                        artist = artist,
                        isExplicit = isExplicit,
                        isEnhancedTrack = isEnhancedTrack,
                        isLiked = isLiked,
                        onTitleClick = onTitleClick,
                        onTitleLongClick = onTitleLongClick,
                        onArtistClick = onArtistClick,
                        onArtistLongClick = onArtistLongClick,
                        onLikeClick = onLikeClick,
                        onLikeLongClick = onLikeLongClick,
                        onBanClick = onBanClick,
                        modifier = Modifier.weight(1f)
                    )

                    Column(modifier = Modifier.weight(1.15f)) {
                        TabletSeekSection(
                            progress = progress,
                            durationMs = durationMs,
                            currentPositionMs = currentPositionMs,
                            onSeek = onSeek,
                            isLoading = isLoading,
                            canSeek = canSeek,
                            markers = chapterFractions(chapters, durationMs),
                            minimal = quiet
                        )
                    }

                    // The transport row rides in a slot the track info's
                    // weight mirrors, aligned to its far edge: with the two
                    // outer slots equal, the seek bar between them sits
                    // dead-center of the card at every width — a fixed-width
                    // row here left the bar leaning toward the controls.
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .graphicsLayer { alpha = idleChromeAlpha },
                        horizontalArrangement = Arrangement.End
                    ) {
                        TabletTransportControls(
                            shuffleMode = shuffleMode,
                            repeatMode = repeatMode,
                            isPlaying = isPlaying,
                            isLoading = isLoading,
                            canShuffle = canShuffle,
                            canRepeat = canRepeat,
                            canSkipPrevious = canSkipPrevious,
                            canSkipNext = canSkipNext,
                            onShuffleClick = onShuffleClick,
                            onShuffleLongClick = onShuffleLongClick,
                            onSkipPreviousClick = onSkipPreviousClick,
                            onPlayPauseClick = onPlayPauseClick,
                            onSkipNextClick = onSkipNextClick,
                            onRepeatClick = onRepeatClick
                        )
                    }
                }
                }
                }
            } else {
                // The narrow quiet card: the heart sits beside the timeline,
                // the transport folds away, the row reads one thought thin.
                // The same ambient crossfade hands the thin card over.
                AnimatedContent(
                    targetState = idle,
                    transitionSpec = {
                        fadeIn(tween(AMBIENT_IDLE_FADE_MS, easing = EncoreAnimation.DecelerateInterpolator))
                            .togetherWith(
                                fadeOut(tween(AMBIENT_IDLE_FADE_MS, easing = EncoreAnimation.DecelerateInterpolator))
                            )
                    },
                    label = "narrowControlCardIdleHandover"
                ) { quiet ->
                if (quiet) {
                    TabletTrackInfo(
                        title = title,
                        artist = artist,
                        isExplicit = isExplicit,
                        isEnhancedTrack = isEnhancedTrack,
                        isLiked = isLiked,
                        showHeart = false,
                        onTitleClick = onTitleClick,
                        onTitleLongClick = onTitleLongClick,
                        onArtistClick = onArtistClick,
                        onArtistLongClick = onArtistLongClick,
                        onLikeClick = onLikeClick,
                        onLikeLongClick = onLikeLongClick,
                        onBanClick = onBanClick,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EncoreHeartButton(
                            isLiked = isLiked,
                            onLikeToggle = onLikeClick,
                            onLikeLongClick = onLikeLongClick,
                            size = 44.dp,
                            iconSize = 26.dp
                        )
                        TabletSeekSection(
                            progress = progress,
                            durationMs = durationMs,
                            currentPositionMs = currentPositionMs,
                            onSeek = onSeek,
                            isLoading = isLoading,
                            canSeek = canSeek,
                            markers = chapterFractions(chapters, durationMs),
                            minimal = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                TabletTrackInfo(
                    title = title,
                    artist = artist,
                    isExplicit = isExplicit,
                    isEnhancedTrack = isEnhancedTrack,
                    isLiked = isLiked,
                    onTitleClick = onTitleClick,
                    onTitleLongClick = onTitleLongClick,
                    onArtistClick = onArtistClick,
                    onArtistLongClick = onArtistLongClick,
                    onContextClick = onContextClick,
                    onLikeClick = onLikeClick,
                    onLikeLongClick = onLikeLongClick,
                    onBanClick = onBanClick,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(12.dp))

                TabletSeekSection(
                    progress = progress,
                    durationMs = durationMs,
                    currentPositionMs = currentPositionMs,
                    onSeek = onSeek,
                    isLoading = isLoading,
                    canSeek = canSeek,
                    markers = chapterFractions(chapters, durationMs),
                    minimal = quiet
                )

                Spacer(modifier = Modifier.height(8.dp))

                if (isEpisode) {
                    EpisodeControlsRow(
                        playbackSpeed = playbackSpeed,
                        isPlaying = isPlaying,
                        isLoading = isLoading,
                        onPlaybackSpeed = onPlaybackSpeed,
                        onSkipSeek = onSkipSeek,
                        onSkipPreviousClick = onSkipPreviousClick,
                        onPlayPauseClick = onPlayPauseClick,
                        onSkipNextClick = onSkipNextClick,
                        canSkipNext = canSkipNext,
                        modifier = Modifier.graphicsLayer { alpha = idleChromeAlpha }
                    )
                } else {
                    NowPlayingControlsRow(
                        shuffleMode = shuffleMode,
                        repeatMode = repeatMode,
                        isPlaying = isPlaying,
                        isLoading = isLoading,
                        canShuffle = canShuffle,
                        canSmartShuffle = canSmartShuffle,
                        canRepeat = canRepeat,
                        canSkipPrevious = canSkipPrevious,
                        canSkipNext = canSkipNext,
                        onShuffleClick = onShuffleClick,
                        onShuffleLongClick = onShuffleLongClick,
                        onSkipPreviousClick = onSkipPreviousClick,
                        onPlayPauseClick = onPlayPauseClick,
                        onSkipNextClick = onSkipNextClick,
                        onRepeatClick = onRepeatClick,
                        modifier = Modifier.fillMaxWidth()
                            .graphicsLayer { alpha = idleChromeAlpha }
                    )
                }
                }
            }
        }
    }
}
}

@Composable
private fun TabletTrackInfo(
    title: String,
    artist: String,
    isExplicit: Boolean,
    isEnhancedTrack: Boolean,
    isLiked: Boolean,
    onTitleClick: () -> Unit,
    onTitleLongClick: (() -> Unit)?,
    onArtistClick: (() -> Unit)? = null,
    onArtistLongClick: (() -> Unit)?,
    onContextClick: (() -> Unit)? = null,
    onLikeClick: () -> Unit,
    onLikeLongClick: (() -> Unit)? = null,
    onBanClick: (() -> Unit)?,
    /** Ambient Focus: the quiet card moves the heart beside the timeline,
     *  so the trailing heart and ban fold out of the info row. */
    showHeart: Boolean = true,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            AnimatedContent(
                targetState = title,
                transitionSpec = {
                    (slideInVertically { it / 2 } + fadeIn(tween(200)))
                        .togetherWith(slideOutVertically { -it / 2 } + fadeOut(tween(150)))
                },
                label = "tabletTrackTitle"
            ) { currentTitle ->
                Text(
                    text = currentTitle,
                    style = EncoreTheme.typography.titleLarge.copy(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.combinedClickable(
                        onClick = onTitleClick,
                        onLongClick = onTitleLongClick
                    )
                )
            }

            Spacer(modifier = Modifier.height(EncoreSpacers.Tighter4))

            AnimatedContent(
                targetState = artist,
                transitionSpec = {
                    (slideInVertically { it / 2 } + fadeIn(tween(200)))
                        .togetherWith(slideOutVertically { -it / 2 } + fadeOut(tween(150)))
                },
                label = "tabletTrackArtist"
            ) { currentArtist ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isExplicit) {
                        EncoreExplicitTag(
                            modifier = Modifier.padding(end = 8.dp),
                            size = 16.dp,
                            cornerRadius = 3.dp,
                            fontSize = 10.sp
                        )
                    }
                    if (isEnhancedTrack) {
                        Icon(
                            painter = painterResource(id = R.drawable.encore_icon_enhance_badge_16),
                            contentDescription = stringResource(R.string.smart_shuffle_on),
                            tint = EncoreColors.Green,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(14.dp)
                        )
                    }
                    Text(
                        text = currentArtist,
                        style = EncoreTheme.typography.bodyMedium.copy(color = Color.White.copy(alpha = 0.70f)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (onArtistClick != null) {
                            Modifier.combinedClickable(
                                onClick = onArtistClick,
                                onLongClick = onArtistLongClick
                            )
                        } else {
                            Modifier
                        }
                    )
                }
            }
        }

        // The quiet card folds both trailing buttons out of the row — the
        // heart rides beside the timeline instead.
        if (showHeart) {
            if (onBanClick != null) {
                EncoreIconButton(
                    iconRes = R.drawable.encore_icon_ban_24,
                    contentDescription = stringResource(R.string.don_t_play_this),
                    onClick = onBanClick,
                    tint = Color.White.copy(alpha = 0.70f),
                    size = 44.dp,
                    iconSize = 22.dp
                )
            }

            EncoreHeartButton(
                isLiked = isLiked,
                onLikeToggle = onLikeClick,
                onLikeLongClick = onLikeLongClick,
                size = 44.dp,
                iconSize = 26.dp
            )
        }
    }
}

@Composable
private fun TabletSeekSection(
    progress: Float,
    durationMs: Long,
    currentPositionMs: Long,
    onSeek: (Float) -> Unit,
    isLoading: Boolean,
    canSeek: Boolean,
    markers: List<Float>,
    /** Ambient Focus: the timeline thins and its marks go quiet. */
    minimal: Boolean = false,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        EncoreSeekBar(
            progress = progress,
            durationMs = durationMs,
            onSeek = onSeek,
            isLoading = isLoading,
            enabled = canSeek,
            markers = markers,
            minimal = minimal,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = formatTimeMs(currentPositionMs),
                style = EncoreTheme.typography.marginal.copy(
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = if (minimal) 0.45f else 0.70f),
                    fontFeatureSettings = "tnum"
                ),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = formatTimeMs(durationMs),
                style = EncoreTheme.typography.marginal.copy(
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = if (minimal) 0.45f else 0.70f),
                    fontFeatureSettings = "tnum"
                ),
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun TabletTransportControls(
    shuffleMode: ShuffleMode,
    repeatMode: RepeatMode,
    isPlaying: Boolean,
    isLoading: Boolean,
    canShuffle: Boolean,
    canRepeat: Boolean,
    canSkipPrevious: Boolean,
    canSkipNext: Boolean = true,
    onShuffleClick: () -> Unit,
    onShuffleLongClick: (() -> Unit)? = null,
    onSkipPreviousClick: () -> Unit,
    onPlayPauseClick: () -> Unit,
    onSkipNextClick: () -> Unit,
    onRepeatClick: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        EncoreSmartShuffleButton(
            mode = shuffleMode,
            onClick = onShuffleClick,
            onLongClick = onShuffleLongClick,
            size = 44.dp,
            enabled = canShuffle
        )

        EncoreIconButton(
            iconRes = R.drawable.encore_icon_skip_back_24,
            contentDescription = stringResource(R.string.previous),
            onClick = onSkipPreviousClick,
            tint = EncoreColors.TextPrimary,
            size = 44.dp,
            iconSize = 28.dp,
            enabled = canSkipPrevious
        )

        EncorePlayButton(
            isPlaying = isPlaying,
            onClick = onPlayPauseClick,
            size = 56.dp,
            iconSize = 28.dp,
            backgroundColor = Color.White,
            iconColor = EncoreColors.PureBlack,
            isLoading = isLoading
        )

        EncoreIconButton(
            iconRes = R.drawable.encore_icon_skip_forward_24,
            contentDescription = stringResource(R.string.next),
            onClick = onSkipNextClick,
            tint = EncoreColors.TextPrimary,
            size = 44.dp,
            iconSize = 28.dp,
            enabled = canSkipNext
        )

        EncoreRepeatButton(
            mode = repeatMode,
            onClick = onRepeatClick,
            size = 44.dp,
            enabled = canRepeat
        )
    }
}

@Composable
private fun TabletShortcutRow(
    connectedDeviceName: String,
    onQueueClick: () -> Unit,
    onShareClick: () -> Unit,
    onDeviceClick: () -> Unit,
    bestPart: @Composable () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val listeningLabel = stringResource(R.string.listening_on)
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TabletShortcutTile(
                iconRes = R.drawable.encore_icon_queue_24,
                label = stringResource(R.string.queue),
                onClick = onQueueClick,
                modifier = Modifier.weight(1f)
            )

            TabletShortcutTile(
                iconRes = R.drawable.encore_icon_share_android_24,
                label = stringResource(R.string.share),
                onClick = onShareClick,
                modifier = Modifier.weight(1f)
            )

            TabletShortcutTile(
                iconRes = R.drawable.encore_icon_devices_24,
                label = connectedDeviceName.ifBlank { listeningLabel },
                onClick = onDeviceClick,
                active = connectedDeviceName.isNotBlank(),
                modifier = Modifier.weight(1f)
            )
        }

        bestPart()
    }
}

@Composable
private fun TabletShortcutTile(
    iconRes: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) EncoreAnimation.PressedScale else EncoreAnimation.DefaultScale,
        animationSpec = tween(
            durationMillis = EncoreAnimation.ButtonDuration,
            easing = EncoreAnimation.ButtonInterpolator
        ),
        label = "tabletShortcutScale"
    )
    val tint = if (active) EncoreColors.Green else Color.White.copy(alpha = 0.85f)
    val shape = RoundedCornerShape(EncoreCornerRadii.Larger3)

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(Color.White.copy(alpha = 0.08f))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = EncoreTheme.typography.bodyMedium.copy(color = tint),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Lyrics Peek Card (16dp rounded corner, dominant color background, horizontal margin 16dp).
 * Fixed peek height: the card keeps its layout size while the synced lyrics fill it
 * and scroll inside, auto-following the active line.
 * Reference: live dump [42, 2269][1038, 2400]
 */
@Composable
private fun NowPlayingLyricsCard(
    visible: Boolean,
    lyrics: List<TimeSyncedLyric>,
    activeIndex: Int,
    clockMs: State<Long>,
    dominantColor: Color,
    onOpenLyrics: () -> Unit,
    onShareLyrics: () -> Unit,
    modifier: Modifier = Modifier,
    peekHeight: Dp = 360.dp,
    expandedHeight: Dp = peekHeight,
    expandable: Boolean = false,
    alignment: LyricsAlignment = LyricsAlignment.LEFT,
) {
    val ink = contrastInk(dominantColor)
    var expanded by remember { mutableStateOf(false) }
    val cardHeight by animateDpAsState(
        targetValue = if (expanded) expandedHeight else peekHeight,
        animationSpec = tween(durationMillis = 300, easing = EncoreAnimation.DecelerateInterpolator),
        label = "lyricsPeekHeight"
    )
    val textAlign = when (alignment) {
        LyricsAlignment.LEFT -> TextAlign.Left
        LyricsAlignment.CENTER -> TextAlign.Center
        LyricsAlignment.RIGHT -> TextAlign.Right
    }
    val columnAlignment = when (alignment) {
        LyricsAlignment.LEFT -> Alignment.Start
        LyricsAlignment.CENTER -> Alignment.CenterHorizontally
        LyricsAlignment.RIGHT -> Alignment.End
    }
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(
            initialOffsetY = { fullHeight -> fullHeight },
            animationSpec = tween(durationMillis = 400, easing = EncoreAnimation.DecelerateInterpolator)
        ) + fadeIn(tween(300)),
        exit = slideOutVertically(
            targetOffsetY = { fullHeight -> fullHeight },
            animationSpec = tween(durationMillis = 300)
        ) + fadeOut(tween(200)),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(cardHeight) // The lyrics fill the card; the expand toggle only grows it
                .clip(RoundedCornerShape(EncoreCornerRadii.Larger3))
                .background(dominantColor.copy(alpha = 0.65f))
                .clickable { onOpenLyrics() }
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(PEEK_HEIGHT)
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.lyrics),
                        style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = ink)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (expandable) {
                            EncoreIconButton(
                                iconRes = if (expanded) {
                                    R.drawable.encore_icon_chevron_down_24
                                } else {
                                    R.drawable.encore_icon_chevron_up_24
                                },
                                contentDescription = stringResource(
                                    if (expanded) R.string.show_fewer_lyrics else R.string.show_more_lyrics
                                ),
                                onClick = { expanded = !expanded },
                                tint = ink,
                                size = 40.dp,
                                iconSize = 20.dp
                            )
                        }
                        EncoreIconButton(
                            iconRes = R.drawable.encore_icon_share_android_24,
                            contentDescription = stringResource(R.string.share_lyrics),
                            onClick = onShareLyrics,
                            tint = ink,
                            size = 40.dp,
                            iconSize = 20.dp
                        )
                        EncoreIconButton(
                            iconRes = R.drawable.encore_icon_fullscreen_24,
                            contentDescription = stringResource(R.string.expand_lyrics),
                            onClick = onOpenLyrics,
                            tint = ink,
                            size = 40.dp,
                            iconSize = 20.dp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                val lyricsListState = rememberLazyListState()
                val lyricFontSize = 22.sp
                val lyricLineHeight = 34.sp
                LaunchedEffect(activeIndex, lyrics.size) {
                    if (lyrics.isEmpty()) return@LaunchedEffect
                    lyricsListState.animateScrollToItem((activeIndex - 1).coerceAtLeast(0))
                }
                LazyColumn(
                    state = lyricsListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .weight(1f),
                    contentPadding = PaddingValues(bottom = 12.dp)
                ) {
                    itemsIndexed(lyrics) { i, lyric ->
                        val isActive = i == activeIndex
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = columnAlignment,
                        ) {
                            if (isActive && lyric.isWordSynced) {
                                WordSyncedLyricText(
                                    lyric = lyric,
                                    positionMs = clockMs,
                                    sungColor = ink,
                                    unsungColor = ink.copy(alpha = 0.55f),
                                    style = EncoreTheme.typography.titleMedium.copy(
                                        fontSize = lyricFontSize * 1.02f,
                                        lineHeight = lyricLineHeight,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    maxLines = 2,
                                    textAlign = textAlign,
                                    modifier = Modifier.padding(bottom = 4.dp)
                                )
                            } else {
                                Text(
                                    text = lyric.text,
                                    style = EncoreTheme.typography.titleMedium.copy(
                                        fontSize = if (isActive) lyricFontSize * 1.02f else lyricFontSize,
                                        lineHeight = lyricLineHeight,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                        color = when {
                                            isActive -> ink.copy(alpha = 0.95f)
                                            i < activeIndex -> ink.copy(alpha = 0.45f)
                                            else -> ink.copy(alpha = 0.55f)
                                        }
                                    ),
                                    textAlign = textAlign,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(bottom = if (isActive && lyric.translation.isNotBlank()) 4.dp else 10.dp)
                                )
                            }
                            if (isActive && lyric.translation.isNotBlank()) {
                                Text(
                                    text = lyric.translation,
                                    style = EncoreTheme.typography.bodyMedium.copy(
                                        fontSize = 15.sp,
                                        lineHeight = 20.sp,
                                        color = ink.copy(alpha = 0.65f)
                                    ),
                                    textAlign = textAlign,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(bottom = 10.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * "About the Artist" Card (16dp rounded corner, horizontal margin 16dp)
 * with Verified Artist badge and Follow button. Podcast episodes reuse the
 * same card as "About the show" with the publisher in place of the artist
 * and no verified badge.
 */
@Composable
private fun NowPlayingAboutArtistCard(
    artist: String,
    monthlyListeners: String,
    artistBio: String,
    artistImageUrl: String?,
    isFollowingArtist: Boolean,
    onFollowToggle: () -> Unit,
    onArtistClick: (() -> Unit)? = null,
    isPodcastPublisher: Boolean = false,
    imageLoading: Boolean = false,
    modifier: Modifier = Modifier
) {
    val fallbackColor = if (isPodcastPublisher) Color(0xFF535353) else Color(0xFFE8115B)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(EncoreCornerRadii.Larger3))
            .encoreCardSurface(RoundedCornerShape(EncoreCornerRadii.Larger3))
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(PEEK_HEIGHT)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = if (isPodcastPublisher) stringResource(R.string.about_the_show) else "",
                    style = EncoreTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (onArtistClick != null) Modifier.clickable(onClick = onArtistClick) else Modifier
                        )
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!artistImageUrl.isNullOrBlank()) {
                            EncoreArtworkImage(
                                imageUrl = artistImageUrl,
                                contentDescription = artist,
                                modifier = Modifier.fillMaxSize(),
                                fallbackColor = fallbackColor
                            )
                        } else if (imageLoading) {
                            ShimmerHost {
                                ShimmerBlock(
                                    modifier = Modifier.fillMaxSize(),
                                    shape = CircleShape,
                                    base = fallbackColor.copy(alpha = 0.35f),
                                    highlight = fallbackColor.copy(alpha = 0.6f)
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(fallbackColor),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = artist.firstOrNull()?.uppercase() ?: "A",
                                    style = EncoreTheme.typography.titleMedium.copy(color = Color.White)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(EncoreSpacers.Tighter))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = artist,
                                style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (!isPodcastPublisher) {
                                Spacer(modifier = Modifier.width(EncoreSpacers.Tighter4))
                                Icon(
                                    painter = painterResource(id = R.drawable.encore_icon_verified_check_active_24),
                                    contentDescription = stringResource(R.string.verified_artist),
                                    tint = EncoreColors.Green,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        if (monthlyListeners.isNotBlank()) {
                            Text(
                                text = monthlyListeners,
                                style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(EncoreCornerRadii.FollowPill))
                        .border(
                            width = 1.dp,
                            color = if (isFollowingArtist) EncoreColors.Green else EncoreColors.TextSecondary,
                            shape = RoundedCornerShape(EncoreCornerRadii.FollowPill)
                        )
                        .clickable { onFollowToggle() }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isFollowingArtist) stringResource(R.string.following) else "Follow",
                        style = EncoreTheme.typography.bodySmallBold.copy(
                            color = if (isFollowingArtist) EncoreColors.Green else EncoreColors.TextPrimary
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            if (artistBio.isNotBlank()) {
                Text(
                    text = artistBio,
                    style = EncoreTheme.typography.bodySmall.copy(
                        color = EncoreColors.TextSecondary,
                        lineHeight = 18.sp
                    ),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
}

/**
 * - Dynamic active line calculation from current playback timestamp
 * - Tap any line to seek directly to that lyric position
 * - Smooth auto-scrolling to current line
 */
@Composable
private fun FullscreenLyricsView(
    title: String,
    artist: String,
    currentPositionMs: Long,
    isPlaying: Boolean,
    dominantColor: Color,
    artworkColor: Color,
    isExplicit: Boolean = false,
    lyrics: List<TimeSyncedLyric>,
    nextTrack: TrackItem?,
    nextTrackLyrics: List<TimeSyncedLyric>,
    lyricsProviderName: String,
    lyricsBackgroundColor: Int? = null,
    lyricsTextColor: Int? = null,
    lyricsHighlightTextColor: Int? = null,
    onSeekMs: (Long) -> Unit,
    onShareClick: () -> Unit,
    onLyricsMenuClick: () -> Unit,
    onClose: () -> Unit
) {
    // The player only reports its position twice a second; a karaoke sweep
    // needs every frame. The clock steers itself with those readings and
    // ticks smoothly in between. Kept as State: the active index is derived
    // from it, so only the lines whose active bit flips recompose, and the
    // sweep reads it straight from the draw phase.
    val clockMs = rememberLyricClock(
        reportedPositionMs = { currentPositionMs },
        isPlaying = isPlaying,
        trackKey = lyrics.firstOrNull()?.startTimeMs,
    )
    val activeIndex by rememberActiveLyricIndex(clockMs, lyrics)
    val listState = rememberLazyListState()
    val trackKey = remember(lyrics) { lyrics.firstOrNull()?.startTimeMs }

    // Swipe a line right to start picking lines: the swiped line lands in
    // the selection, every other checkbox starts off, and the header trades
    // its controls for the count + copy pair until the reader is done.
    var selectionMode by remember { mutableStateOf(false) }
    val selectedLines = remember { mutableStateListOf<Int>() }
    val context = LocalContext.current
    val lyricsToast = rememberQuackifyToastState()
    val lyricsCopiedLabel = stringResource(R.string.lyrics_copied)
    val clipboard = remember {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    }
    val density = LocalDensity.current
    val selectionSwipeThresholdPx = with(density) { 48.dp.toPx() }
    BackHandler(enabled = selectionMode) {
        selectionMode = false
    }
    LaunchedEffect(trackKey) {
        selectionMode = false
        selectedLines.clear()
    }

    // ---- The sneak peek hand-off ----------------------------------------
    // When the song ends and the next one starts while the reader is open,
    // the peek earns its keep: it is already showing the opening of what is
    // now playing, so instead of the lyrics list snapping to a new song, the
    // whole sheet — title bar, old lyrics and the peek at the bottom — is
    // carried up and out by the peek itself, and the new song's lines slide
    // in from below. The old sheet's data is held for the exit so it keeps
    // rendering what the user was just reading while it leaves.
    val deepFeel = LyricsOptions.deepFeelEnabled
    val nextPeekEnabled = LyricsOptions.nextTrackPeek
    // Where the reading column sits: the lines, the next-up peek and the
    // credit line all follow it, so the whole reader leans one way.
    val readAlignment = LyricsOptions.alignment
    val columnAlign = when (readAlignment) {
        LyricsAlignment.LEFT -> Alignment.Start
        LyricsAlignment.RIGHT -> Alignment.End
        else -> Alignment.CenterHorizontally
    }
    val lineTextAlign = when (readAlignment) {
        LyricsAlignment.LEFT -> TextAlign.Left
        LyricsAlignment.RIGHT -> TextAlign.Right
        else -> TextAlign.Center
    }
    var handoffExit by remember { mutableStateOf(false) }
    var heldTitle by remember { mutableStateOf(title) }
    var heldArtist by remember { mutableStateOf(artist) }
    var heldLyrics by remember { mutableStateOf(lyrics) }
    var heldProvider by remember { mutableStateOf(lyricsProviderName) }
    var heldPeekTrack by remember { mutableStateOf(nextTrack) }
    var heldPeekLyrics by remember { mutableStateOf(nextTrackLyrics) }
    var heldTrackKey by remember { mutableStateOf(trackKey) }
    var hasShownPeekHandoff by remember { mutableStateOf(false) }
    // Rides at the head of the exiting sheet: the peek pulls upward a touch
    // faster than the sheet itself, so the hand-off reads as the next song
    // dragging the old one away.
    val peekLead by animateFloatAsState(
        targetValue = if (handoffExit) 1f else 0f,
        animationSpec = tween(durationMillis = 460, easing = EncoreAnimation.DecelerateInterpolator),
        label = "peekLead"
    )
    LaunchedEffect(trackKey) {
        if (heldTrackKey != trackKey && hasShownPeekHandoff) {
            handoffExit = true
            // The exit runs 460ms; the entering sheet waits for it so the
            // two never overlap on screen.
            delay(460)
            handoffExit = false
        }
        hasShownPeekHandoff = true
        heldTrackKey = trackKey
        heldTitle = title
        heldArtist = artist
        heldLyrics = lyrics
        heldProvider = lyricsProviderName
        heldPeekTrack = nextTrack
        heldPeekLyrics = nextTrackLyrics
    }
    // When the old song's sheet is on its way out, the active index is
    // meaningless for it — the clock has already jumped to the new song —
    // so the held lines render as a static page while they leave.
    val sheetActiveIndex = if (handoffExit) -1 else activeIndex
    // Which data set the sheet renders: held (old song) while it exits,
    // live (new song) once it has gone.
    val sheetTitle = if (handoffExit) heldTitle else title
    val sheetArtist = if (handoffExit) heldArtist else artist
    val sheetLyrics = if (handoffExit) heldLyrics else lyrics
    val sheetProvider = if (handoffExit) heldProvider else lyricsProviderName
    val sheetPeekTrack = if (handoffExit) heldPeekTrack else nextTrack
    val sheetPeekLyrics = if (handoffExit) heldPeekLyrics else nextTrackLyrics
    val showNextPeek = nextPeekEnabled && (if (handoffExit) heldPeekTrack else nextTrack) != null &&
        (if (handoffExit) heldPeekLyrics else nextTrackLyrics).isNotEmpty()

    val deepFeelPalette = rememberDeepFeelPalette(artworkColor)
    val coolReaderActive = LyricsOptions.coolLyricsEnabled && !handoffExit &&
        sheetLyrics.any { it.isWordSynced }
    val coolReaderHolds = LyricsOptions.coolLyricsEnabled && sheetLyrics.any { it.isWordSynced }
    DisposableEffect(coolReaderHolds) {
        LyricsOptions.coolReaderHoldsWindow = coolReaderHolds
        onDispose { LyricsOptions.coolReaderHoldsWindow = false }
    }
    val deepVisuals = deepFeel || coolReaderActive
    val glowPhases = if (deepVisuals) rememberDeepFeelGlowPhases() else null
    val flowPhases = if (deepVisuals) rememberDeepFeelFlowPhases() else null
    var heldLyricIndex by remember { mutableStateOf<Int?>(null) }
    // While the reader holds a lyric down (and for a short grace window
    // after they let go), the auto-scroll that chases the active line is
    // suspended: they scrolled away on purpose to read ahead.
    var suppressAutoScroll by remember { mutableStateOf(false) }
    val flowReveal by animateFloatAsState(
        targetValue = if (deepVisuals) 1f else 0f,
        animationSpec = tween(durationMillis = 900, easing = EncoreAnimation.DecelerateInterpolator),
        label = "deepFeelFlowReveal"
    )
    val serverBackground = lyricsBackgroundColor?.let { Color(it.toULong().toLong()) }
    val serverInk = lyricsTextColor?.let { Color(it.toULong().toLong()) }
    val ink by animateColorAsState(
        targetValue = if (deepVisuals) Color.White else serverInk ?: contrastInk(dominantColor),
        animationSpec = tween(durationMillis = 600, easing = EncoreAnimation.DecelerateInterpolator),
        label = "deepFeelInk"
    )
    val backgroundTop by animateColorAsState(
        targetValue = if (deepVisuals) deepFeelPalette.deepTop else serverBackground ?: dominantColor,
        animationSpec = tween(durationMillis = 600, easing = EncoreAnimation.DecelerateInterpolator),
        label = "deepFeelBackgroundTop"
    )
    val backgroundBottom by animateColorAsState(
        targetValue = if (deepVisuals) deepFeelPalette.deepBottom else serverBackground ?: dominantColor,
        animationSpec = tween(durationMillis = 600, easing = EncoreAnimation.DecelerateInterpolator),
        label = "deepFeelBackgroundBottom"
    )
    LaunchedEffect(heldLyricIndex, selectionMode) {
        if (heldLyricIndex != null || selectionMode) {
            suppressAutoScroll = true
        } else {
            delay(2500.milliseconds)
            suppressAutoScroll = false
        }
    }
    LaunchedEffect(handoffExit, activeIndex) {
        // While the hand-off runs, the list shows the old song's held
        // sheet; jumping to the new active line mid-exit would fight the
        // sweep, so the chase waits for the entering sheet to land.
        if (handoffExit) return@LaunchedEffect
        if (!suppressAutoScroll) {
            // A fresh sheet enters scrolled to its top: snap, no animation,
            // because the sheet itself is already gliding into place.
            val entering = peekLead > 0f
            val target = (activeIndex - 1).coerceAtLeast(0)
            if (entering) listState.scrollToItem(target) else listState.animateScrollToItem(target)
        }
    }

    // Keep the screen awake while the reader is open, if the user asked for
    // it — or while CoolLyrics reads: the stage hands one word-sung line at
    // a time, and a screen that sleeps mid-line cuts the show, so the mode
    // keeps the screen on by itself. The stored setting is only borrowed,
    // never written: leaving CoolLyrics (or the reader) releases the hold,
    // and the shortcut sheet greys its row out while the borrow runs. Every
    // owner holds the window's flag through the shared counter, so the
    // keep-awake survives the idle stage and the canvas arming and
    // disarming around it — leaving and re-entering CoolLyrics can no
    // longer drop a hold the reader still carries.
    val keepScreenOn = LyricsOptions.keepScreenOn || coolReaderActive
    DisposableEffect(keepScreenOn) {
        val window = (context as? Activity)?.window ?: return@DisposableEffect onDispose { }
        val handle = if (keepScreenOn) KeepScreenOnWindow.acquire(window) else null
        onDispose { handle?.release() }
    }

    val copySelectedLyrics = {
        val picked = selectedLines.sorted()
        if (picked.isNotEmpty()) {
            val text = picked.mapNotNull { sheetLyrics.getOrNull(it)?.text }.joinToString("\n")
            clipboard?.setPrimaryClip(ClipData.newPlainText("Lyrics", text))
            lyricsToast.show(lyricsCopiedLabel)
        }
        selectionMode = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .deepFeelBackdrop(
                topColor = backgroundTop,
                bottomColor = backgroundBottom,
                palette = deepFeelPalette,
                phases = flowPhases,
                flowReveal = flowReveal
            )
            .animatedStatusBarsPadding()
            .animatedNavigationBarsPadding()
        // No horizontal padding here: the DeepFeel highlight wash runs from
        // screen edge to screen edge, so the list itself is full-bleed and
        // each line pads its own text inward.
    ) {
        // The cool reader centers on the whole screen: the stage spans the
        // sheet's full height behind the header, so the lit line lands at
        // the middle of the screen instead of the middle of whatever the
        // header left below it. The classic reader keeps its header in flow
        // above its list, exactly as before.
        if (coolReaderActive) {
            CoolLyricsStage(
                lyrics = sheetLyrics,
                clockMs = clockMs,
                activeIndex = activeIndex,
                ink = ink,
                palette = deepFeelPalette,
                glowPhases = glowPhases,
                modifier = Modifier.fillMaxSize()
            )
        }
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EncoreSpacers.Looser2)
                .padding(vertical = EncoreSpacers.Tighter2)
        ) {
            AnimatedContent(
                targetState = selectionMode,
                transitionSpec = {
                    (fadeIn(
                        animationSpec = tween(durationMillis = 220, easing = EncoreAnimation.DecelerateInterpolator)
                    ) + slideInVertically(
                        animationSpec = tween(durationMillis = 220, easing = EncoreAnimation.DecelerateInterpolator)
                    ) { it / 3 }).togetherWith(
                        fadeOut(
                            animationSpec = tween(durationMillis = 160, easing = EncoreAnimation.DecelerateInterpolator)
                        ) + slideOutVertically(
                            animationSpec = tween(durationMillis = 160, easing = EncoreAnimation.DecelerateInterpolator)
                        ) { -it / 3 }
                    )
                },
                label = "lyricsSelectionHeader"
            ) { mode ->
                if (mode) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EncoreIconButton(
                            iconRes = R.drawable.encore_icon_x_24,
                            contentDescription = stringResource(R.string.close),
                            onClick = { selectionMode = false },
                            tint = ink
                        )
                        Text(
                            text = stringResource(R.string.lyrics_selection_count, selectedLines.size),
                            style = EncoreTheme.typography.bodySmallBold.copy(color = ink),
                            maxLines = 1
                        )
                        EncoreIconButton(
                            iconRes = R.drawable.encore_icon_copy_24,
                            contentDescription = stringResource(R.string.copy_selected_lyrics),
                            onClick = copySelectedLyrics,
                            tint = ink
                        )
                    }
                } else {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            EncoreIconButton(
                                iconRes = R.drawable.encore_icon_chevron_down_24,
                                contentDescription = stringResource(R.string.close_lyrics),
                                onClick = onClose,
                                tint = ink
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                EncoreIconButton(
                                    iconRes = R.drawable.encore_icon_deepfeel_24,
                                    contentDescription = stringResource(R.string.lyrics_deepfeel),
                                    onClick = { LyricsOptions.setDeepFeelEnabled(context, !deepFeel) },
                                    tint = ink,
                                    isActive = deepFeel,
                                    activeTint = deepFeelPalette.accent,
                                    enabled = !coolReaderActive
                                )
                                EncoreIconButton(
                                    iconRes = R.drawable.encore_icon_more_android_24,
                                    contentDescription = stringResource(R.string.lyrics_menu),
                                    onClick = onLyricsMenuClick,
                                    tint = ink
                                )
                            }
                        }
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .fillMaxWidth()
                                .padding(horizontal = 96.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = sheetTitle,
                                style = EncoreTheme.typography.bodySmallBold.copy(color = ink),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (isExplicit) {
                                    EncoreExplicitTag(modifier = Modifier.padding(end = 4.dp))
                                }
                                Text(
                                    text = sheetArtist,
                                    style = EncoreTheme.typography.marginal.copy(color = ink.copy(alpha = 0.7f)),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(EncoreSpacers.Looser2))

        if (!coolReaderActive) {
            Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            // The hand-off rides the list: while the old song's sheet exits
            // upward it is translated by the exit fraction, and the new
            // song's lines start one screen below and rise in as the exit
            // finishes — one continuous upward sweep from old lyrics to new.
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (handoffExit) {
                        // Exit: the old sheet rides a full screen up, so by
                        // the time the content swaps it is already gone.
                        translationY = -peekLead * size.height
                        alpha = 1f - peekLead * 0.55f
                    } else if (peekLead > 0f) {
                        // Enter: the fraction decays back to 0 after the
                        // exit, so the new sheet starts one screen below and
                        // rises the last stretch into place.
                        translationY = peekLead * size.height
                        alpha = 1f - peekLead
                    }
                },
            contentPadding = PaddingValues(bottom = 96.dp)
        ) {
            itemsIndexed(sheetLyrics) { index, line ->
                val isCurrentLine = index == sheetActiveIndex
                val lineAlpha by animateFloatAsState(
                    targetValue = when {
                        !deepFeel -> if (isCurrentLine) 1f else 0.35f
                        isCurrentLine -> 1f
                        index < sheetActiveIndex -> 0.16f
                        else -> 0.38f
                    },
                    animationSpec = tween(durationMillis = 420, easing = EncoreAnimation.DecelerateInterpolator),
                    label = "deepFeelLineAlpha"
                )
                val lineScale by animateFloatAsState(
                    targetValue = when {
                        !deepFeel -> 1f
                        isCurrentLine -> 1f
                        index < sheetActiveIndex -> 0.82f
                        else -> 0.87f
                    },
                    animationSpec = tween(durationMillis = 420, easing = EncoreAnimation.DecelerateInterpolator),
                    label = "deepFeelLineScale"
                )
                val activation by animateFloatAsState(
                    targetValue = if (deepFeel && isCurrentLine) 1f else 0f,
                    animationSpec = tween(durationMillis = 520, easing = EncoreAnimation.DecelerateInterpolator),
                    label = "deepFeelLineActivation"
                )
                val distance = (index - sheetActiveIndex).absoluteValue
                val lineBlur by animateDpAsState(
                    targetValue = when {
                        !deepFeel -> 0.dp
                        heldLyricIndex == index -> 0.dp
                        distance >= 5 -> 9.dp
                        distance == 4 -> 6.75.dp
                        distance == 3 -> 4.5.dp
                        distance == 2 -> 2.25.dp
                        else -> 0.dp
                    },
                    animationSpec = tween(durationMillis = 420, easing = EncoreAnimation.DecelerateInterpolator),
                    label = "deepFeelLineBlur"
                )
                val lineBlurModifier = if (lineBlur > 0.dp) Modifier.blur(lineBlur) else Modifier
                val lineFont by animateFloatAsState(
                    targetValue = when {
                        !deepFeel -> if (isCurrentLine) 28f else 23f
                        isCurrentLine -> 30f
                        else -> 23f
                    },
                    animationSpec = tween(durationMillis = 420, easing = EncoreAnimation.DecelerateInterpolator),
                    label = "deepFeelLineFont"
                )
                val lineVerticalPadding by animateDpAsState(
                    targetValue = when {
                        isCurrentLine -> 12.dp
                        deepFeel -> 2.dp
                        else -> 3.dp
                    },
                    animationSpec = tween(durationMillis = 420, easing = EncoreAnimation.DecelerateInterpolator),
                    label = "deepFeelLineVerticalPadding"
                )
                val lineInteraction = remember { MutableInteractionSource() }
                val swipeDrag = remember { Animatable(0f) }
                val linePressed by lineInteraction.collectIsPressedAsState()
                val holdConsumed = remember { mutableStateOf(false) }
                // A ~360ms press means "let me read this", in DeepFeel and
                // in the plain reader alike: it peels the blur off the line
                // (if any), suspends the active-line auto-scroll and, on
                // release, does not fire the tap-to-seek.
                LaunchedEffect(linePressed) {
                    if (linePressed) {
                        delay(360.milliseconds)
                        holdConsumed.value = true
                        heldLyricIndex = index
                    } else {
                        heldLyricIndex = null
                        holdConsumed.value = false
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = lineVerticalPadding)
                        .then(lineBlurModifier)
                        .deepFeelLineGlow(
                            palette = deepFeelPalette,
                            phases = glowPhases,
                            progress = activation
                        )
                        .graphicsLayer {
                            // The drag nudge rides the swipe direction so a
                            // left swipe (right layout) leans the line left.
                            val nudge = (swipeDrag.value * 0.22f).coerceAtMost(28.dp.toPx())
                            translationX = if (readAlignment == LyricsAlignment.RIGHT) -nudge else nudge
                            scaleX = lineScale
                            scaleY = lineScale
                            alpha = lineAlpha
                            // DeepFeel shrinks the non-active lines; the
                            // pivot sits where the column sits so they shrink
                            // in place instead of leaning toward the left
                            // edge under centre/right layouts.
                            transformOrigin = TransformOrigin(
                                when (readAlignment) {
                                    LyricsAlignment.LEFT -> 0f
                                    LyricsAlignment.RIGHT -> 1f
                                    else -> 0.5f
                                },
                                0.5f
                            )
                        }
                        .pointerInput(selectionSwipeThresholdPx, deepFeel, readAlignment) {
                            // DeepFeel is about the wash and the drift; the
                            // swipe-to-copy gesture fights its full-bleed
                            // lines, so it stays a plain-reader tool. In the
                            // plain reader the swipe follows the column: a
                            // right-aligned reader swipes LEFT toward the
                            // edge its text hugs, everything else swipes
                            // right as it always has.
                            if (deepFeel) return@pointerInput
                            val swipeFromRight = readAlignment == LyricsAlignment.RIGHT
                            coroutineScope {
                                var swiped = 0f
                                detectHorizontalDragGestures(
                                    onHorizontalDrag = { change, dragAmount ->
                                        change.consume()
                                        swiped = if (swipeFromRight) {
                                            (swiped - dragAmount).coerceAtLeast(0f)
                                        } else {
                                            (swiped + dragAmount).coerceAtLeast(0f)
                                        }
                                        launch { swipeDrag.snapTo(swiped) }
                                    },
                                    onDragEnd = {
                                        if (swiped >= selectionSwipeThresholdPx) {
                                            if (!selectionMode) selectedLines.clear()
                                            selectionMode = true
                                            if (!selectedLines.remove(index)) selectedLines.add(index)
                                        }
                                        swiped = 0f
                                        launch {
                                            swipeDrag.animateTo(
                                                0f,
                                                spring(
                                                    dampingRatio = 0.75f,
                                                    stiffness = Spring.StiffnessMediumLow
                                                )
                                            )
                                        }
                                    },
                                    onDragCancel = {
                                        swiped = 0f
                                        launch {
                                            swipeDrag.animateTo(
                                                0f,
                                                spring(
                                                    dampingRatio = 0.75f,
                                                    stiffness = Spring.StiffnessMediumLow
                                                )
                                            )
                                        }
                                    }
                                )
                            }
                        }
                        .clickable(
                            interactionSource = lineInteraction,
                            indication = null
                        ) {
                            if (selectionMode) {
                                if (!selectedLines.remove(index)) selectedLines.add(index)
                            } else if (!holdConsumed.value) {
                                onSeekMs(line.startTimeMs)
                            }
                        }
                        // The wash behind the active line is full-bleed, so
                        // the horizontal inset lives on the text itself.
                        .padding(horizontal = EncoreSpacers.Looser2)
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        // The checkbox grows in from whichever edge the
                        // reader leans on: leading for left/centre, trailing
                        // for the right layout, so it always meets the text
                        // where the text sits.
                        val checkboxSlot: @Composable RowScope.() -> Unit = {
                            AnimatedVisibility(
                                visible = selectionMode,
                                enter = fadeIn(
                                    animationSpec = tween(durationMillis = 220, easing = EncoreAnimation.DecelerateInterpolator)
                                ) + expandHorizontally(
                                    expandFrom = if (readAlignment == LyricsAlignment.RIGHT) Alignment.End else Alignment.Start,
                                    animationSpec = tween(durationMillis = 220, easing = EncoreAnimation.DecelerateInterpolator)
                                ),
                                exit = fadeOut(
                                    animationSpec = tween(durationMillis = 160, easing = EncoreAnimation.DecelerateInterpolator)
                                ) + shrinkHorizontally(
                                    shrinkTowards = if (readAlignment == LyricsAlignment.RIGHT) Alignment.End else Alignment.Start,
                                    animationSpec = tween(durationMillis = 160, easing = EncoreAnimation.DecelerateInterpolator)
                                )
                            ) {
                                // Fixed rhythm on both sides of the mark: a
                                // 12dp cushion against the reading column so
                                // the mark never kisses the lyrics, and a
                                // 12dp cushion against the screen edge so it
                                // never feels glued to the bezel either.
                                Row {
                                    if (readAlignment != LyricsAlignment.RIGHT) {
                                        Spacer(modifier = Modifier.width(12.dp))
                                    }
                                    LyricSelectionCheckbox(
                                        checked = index in selectedLines,
                                        ink = ink,
                                        modifier = Modifier.padding(top = 8.dp)
                                    )
                                    if (readAlignment != LyricsAlignment.RIGHT) {
                                        Spacer(modifier = Modifier.width(12.dp))
                                    }
                                    if (readAlignment == LyricsAlignment.RIGHT) {
                                        Spacer(modifier = Modifier.width(12.dp))
                                    }
                                }
                            }
                        }
                        if (readAlignment != LyricsAlignment.RIGHT) {
                            checkboxSlot()
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                // The right layout's checkbox trails this
                                // column, and the column's own alignment
                                // (End) pushes the words right into it: the
                                // cushion belongs on the column's END — the
                                // side that faces the mark — mirroring the
                                // spacer the other layouts carry after
                                // theirs. It only exists while the marks do.
                                .padding(
                                    end = if (readAlignment == LyricsAlignment.RIGHT &&
                                        selectionMode
                                    ) 12.dp else 0.dp
                                ),
                            horizontalAlignment = columnAlign
                        ) {
                            if (isCurrentLine && line.isWordSynced) {
                                WordSyncedLyricText(
                                    lyric = line,
                                    positionMs = clockMs,
                                    sungColor = ink,
                                    unsungColor = ink.copy(alpha = if (deepFeel) 0.42f else 0.35f),
                                    style = EncoreTheme.typography.titleLarge.copy(
                                        fontSize = lineFont.sp,
                                        lineHeight = (lineFont * 1.42f).sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    textAlign = lineTextAlign,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                Text(
                                    text = line.text,
                                    style = EncoreTheme.typography.titleLarge.copy(
                                        fontSize = lineFont.sp,
                                        lineHeight = (lineFont * 1.42f).sp,
                                        fontWeight = FontWeight.Bold,
                                        color = ink,
                                        textAlign = lineTextAlign
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            AnimatedVisibility(
                                visible = isCurrentLine && line.translation.isNotBlank(),
                                enter = fadeIn(
                                    animationSpec = tween(durationMillis = 320, easing = EncoreAnimation.DecelerateInterpolator)
                                ) + expandVertically(
                                    expandFrom = Alignment.Top,
                                    animationSpec = tween(durationMillis = 320, easing = EncoreAnimation.DecelerateInterpolator)
                                ),
                                exit = fadeOut(
                                    animationSpec = tween(durationMillis = 240, easing = EncoreAnimation.DecelerateInterpolator)
                                ) + shrinkVertically(
                                    shrinkTowards = Alignment.Top,
                                    animationSpec = tween(durationMillis = 240, easing = EncoreAnimation.DecelerateInterpolator)
                                )
                            ) {
                                // The translation is part of the line it
                                // mirrors, so it leans the same way the
                                // reader column does — a centered reader
                                // centers it, a left reader keeps it left.
                                Text(
                                    text = line.translation,
                                    style = EncoreTheme.typography.bodyMedium.copy(
                                        fontSize = 15.sp,
                                        lineHeight = 21.sp,
                                        color = ink.copy(alpha = if (deepFeel) 0.5f else 0.55f),
                                        textAlign = lineTextAlign
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 3.dp)
                                )
                            }
                        }
                        if (readAlignment == LyricsAlignment.RIGHT) {
                            checkboxSlot()
                        }
                    }
                }
            }
            // The sneak peek: once the last line of this song scrolls by,
            // the opening lines of the next one surface beneath it — each
            // line blurrier than the one above, like the song is coming
            // into view through fog. Subtle on purpose: it is a whisper of
            // what is next, not a second lyric sheet.
            item(key = "nextTrackPeek") {
                NextTrackPeekReveal(
                    visible = showNextPeek,
                    nextTrack = sheetPeekTrack,
                    nextLyrics = sheetPeekLyrics,
                    ink = ink,
                    accent = if (deepFeel) deepFeelPalette.accent else ink,
                    deepFeel = deepFeel,
                    handoffExit = handoffExit,
                    peekLead = peekLead,
                    peekAlign = columnAlign,
                    peekTextAlign = lineTextAlign
                )
            }
            if (sheetProvider.isNotBlank()) {
                item {
                    // Attribution for the source these lines came from, at
                    // the very end of the scroll — where Spotify itself
                    // puts it.
                    Text(
                        text = stringResource(R.string.lyrics_provided_by, sheetProvider),
                        style = EncoreTheme.typography.marginal.copy(
                            color = ink.copy(alpha = 0.45f),
                            textAlign = lineTextAlign
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = EncoreSpacers.Looser2)
                            .padding(top = 28.dp)
                    )
                }
            }
        }
            }
        }
        }

        if (lyricsToast.entries.isNotEmpty()) {
            QuackifyToastHost(
                state = lyricsToast,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = 24.dp)
            )
        }
    }
}

/**
 * The next-track peek with its own reveal animation, in a composable of
 * its own so the peek's AnimatedVisibility resolves in a plain scope:
 * inside the reader's list the sheet's layout scopes sit behind the
 * toast's overlay Box and are not implicitly reachable there.
 */
@Composable
private fun NextTrackPeekReveal(
    visible: Boolean,
    nextTrack: TrackItem?,
    nextLyrics: List<TimeSyncedLyric>,
    ink: Color,
    accent: Color,
    deepFeel: Boolean,
    handoffExit: Boolean,
    peekLead: Float,
    peekAlign: Alignment.Horizontal = Alignment.CenterHorizontally,
    peekTextAlign: TextAlign = TextAlign.Center,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(
            animationSpec = tween(durationMillis = 320, easing = EncoreAnimation.DecelerateInterpolator)
        ) + expandVertically(
            animationSpec = tween(durationMillis = 320, easing = EncoreAnimation.DecelerateInterpolator)
        ),
        exit = fadeOut(
            animationSpec = tween(durationMillis = 240, easing = EncoreAnimation.DecelerateInterpolator)
        ) + shrinkVertically(
            animationSpec = tween(durationMillis = 240, easing = EncoreAnimation.DecelerateInterpolator)
        )
    ) {
        NextTrackPeek(
            nextTrack = nextTrack,
            nextLyrics = nextLyrics,
            peekAlign = peekAlign,
            peekTextAlign = peekTextAlign,
            ink = ink,
            // In the plain reader the backdrop IS the dominant colour, so
            // tinting the eyebrow with it made the "next up" label vanish
            // into the background; the contrast ink keeps it legible in
            // both modes.
            accent = accent,
            deepFeel = deepFeel,
            // During the hand-off the peek is the engine: it is already
            // the next song's opening, so it travels further upward than
            // the sheet carrying it and the old lines appear to be dragged
            // after it.
            leadFraction = if (handoffExit) peekLead else 0f
        )
    }
}

/**
 * The pick marker beside a lyric line while the reader is in selection mode:
 * a quiet ring that settles to the app green with a check the moment the line
 * is chosen, sized to sit beside the 28sp lyric text.
 */
@Composable
private fun LyricSelectionCheckbox(
    checked: Boolean,
    ink: Color,
    modifier: Modifier = Modifier,
) {
    val ringColor by animateColorAsState(
        targetValue = if (checked) EncoreColors.Green else ink.copy(alpha = 0.55f),
        animationSpec = tween(durationMillis = 200, easing = EncoreAnimation.DecelerateInterpolator),
        label = "lyricCheckboxRingColor"
    )
    val fillColor by animateColorAsState(
        targetValue = if (checked) EncoreColors.Green else Color.Transparent,
        animationSpec = tween(durationMillis = 200, easing = EncoreAnimation.DecelerateInterpolator),
        label = "lyricCheckboxFillColor"
    )
    val ringWidth by animateDpAsState(
        targetValue = if (checked) 0.dp else 2.dp,
        animationSpec = tween(durationMillis = 200, easing = EncoreAnimation.DecelerateInterpolator),
        label = "lyricCheckboxRingWidth"
    )
    Box(
        modifier = modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(fillColor)
            .border(
                width = ringWidth,
                color = ringColor,
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(
            visible = checked,
            enter = scaleIn(
                animationSpec = tween(durationMillis = 180, easing = EncoreAnimation.DecelerateInterpolator),
                initialScale = 0.4f
            ) + fadeIn(
                animationSpec = tween(durationMillis = 180, easing = EncoreAnimation.DecelerateInterpolator)
            ),
            exit = scaleOut(
                animationSpec = tween(durationMillis = 140, easing = EncoreAnimation.DecelerateInterpolator),
                targetScale = 0.4f
            ) + fadeOut(
                animationSpec = tween(durationMillis = 140, easing = EncoreAnimation.DecelerateInterpolator)
            )
        ) {
            Icon(
                painter = painterResource(id = R.drawable.encore_icon_check_24),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

/**
 * The tail of the fullscreen reader: a whisper of the next track. Its name
 * sits under a small "next up" eyebrow, and its opening lines fade out line
 * by line — 0%, 25%, 50%, 75%, 100% blur — so the farther down you read,
 * the more the song feels like it is still wrapped in fog. No seek, no
 * glow, no translation: it is something to glance at, not to read along
 * with, and it stays quieter than the real lyric sheet in both modes.
 */
@Composable
private fun NextTrackPeek(
    nextTrack: TrackItem?,
    nextLyrics: List<TimeSyncedLyric>,
    ink: Color,
    accent: Color,
    deepFeel: Boolean,
    leadFraction: Float = 0f,
    peekAlign: Alignment.Horizontal = Alignment.CenterHorizontally,
    peekTextAlign: TextAlign = TextAlign.Center,
) {
    if (nextTrack == null || nextLyrics.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                // The hand-off lead: the peek glides up by a sixth of the
                // screen beyond the sheet's own travel, as if it pulled the
                // finished song away behind it.
                if (leadFraction > 0f) {
                    translationY = -leadFraction * size.height * 0.16f
                }
            }
            .padding(horizontal = EncoreSpacers.Looser2)
            .padding(top = 44.dp),
        horizontalAlignment = peekAlign
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(width = 20.dp, height = 2.dp)
                    .background(accent.copy(alpha = if (deepFeel) 0.9f else 0.6f))
            )
            Text(
                text = stringResource(R.string.lyrics_next_up),
                style = EncoreTheme.typography.marginalBold.copy(
                    color = accent.copy(alpha = if (deepFeel) 0.95f else 0.8f),
                    fontSize = 11.sp,
                    letterSpacing = 1.4.sp
                )
            )
            Box(
                modifier = Modifier
                    .size(width = 20.dp, height = 2.dp)
                    .background(accent.copy(alpha = if (deepFeel) 0.9f else 0.6f))
            )
        }
        Text(
            text = stringResource(R.string.lyrics_next_track_name, nextTrack.title, nextTrack.artist),
            style = EncoreTheme.typography.bodyMedium.copy(
                color = ink.copy(alpha = if (deepFeel) 0.8f else 0.75f),
                fontWeight = FontWeight.Bold,
                textAlign = peekTextAlign
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
        )
        // Each line down the peek is blurrier than the one above it: a
        // quarter step per row, all the way to fully unreadable.
        nextLyrics.take(5).forEachIndexed { index, line ->
            val blur by animateDpAsState(
                targetValue = 1.6.dp * index,
                animationSpec = tween(durationMillis = 420, easing = EncoreAnimation.DecelerateInterpolator),
                label = "nextPeekBlur"
            )
            val lineAlpha = if (deepFeel) 0.44f else 0.5f
            Text(
                text = line.text,
                style = EncoreTheme.typography.bodyMedium.copy(
                    textAlign = peekTextAlign,
                    fontSize = 16.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = ink.copy(alpha = lineAlpha - index * 0.04f)
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .then(if (blur > 0.dp) Modifier.blur(blur) else Modifier)
            )
        }
    }
}

/**
 * The transcript highlight spans are consecutive char ranges, so the spoken
 * prefix of a sentence is the endChar of the last word whose startMs the
 * playback position has already passed.
 */
private fun spokenPrefixEnd(line: TranscriptLine, positionMs: Long): Int {
    val words = line.words
    if (words.isEmpty()) return if (positionMs >= line.startMs) line.text.length else 0
    var end = 0
    for ((startMs, _, endChar) in words) {
        if (positionMs >= startMs) end = endChar else break
    }
    return end
}

@Composable
private fun NowPlayingTranscriptLine(
    line: TranscriptLine?,
    clockMs: State<Long>,
    ink: Color,
    visible: Boolean,
    height: Dp,
    onOpenTranscript: () -> Unit,
    alignment: LyricsAlignment = LyricsAlignment.LEFT,
    modifier: Modifier = Modifier
) {
    if (height <= 0.dp && !visible) return

    // The strip and its translation lean together: whatever end the
    // reader picked, the mirrored line under it starts from the same one.
    val textAlign = when (alignment) {
        LyricsAlignment.LEFT -> TextAlign.Start
        LyricsAlignment.CENTER -> TextAlign.Center
        LyricsAlignment.RIGHT -> TextAlign.End
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .padding(horizontal = 24.dp),
        contentAlignment = when (alignment) {
            LyricsAlignment.LEFT -> Alignment.CenterStart
            LyricsAlignment.CENTER -> Alignment.Center
            LyricsAlignment.RIGHT -> Alignment.CenterEnd
        }
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(300)) + slideInVertically(tween(350, easing = EncoreAnimation.DecelerateInterpolator)) { it },
            exit = fadeOut(tween(200)) + slideOutVertically(tween(200, easing = EncoreAnimation.DecelerateInterpolator)) { it }
        ) {
            AnimatedContent(
                targetState = line,
                transitionSpec = {
                    (slideInVertically(
                        animationSpec = tween(350, easing = EncoreAnimation.DecelerateInterpolator)
                    ) { fullHeight -> fullHeight } + fadeIn(tween(250)))
                        .togetherWith(
                            slideOutVertically(
                                animationSpec = tween(300, easing = EncoreAnimation.DecelerateInterpolator)
                            ) { fullHeight -> -fullHeight } + fadeOut(tween(200))
                        )
                },
                label = "transcriptPreviewContent"
            ) { row ->
                Column {
                    // Same word-sync rendering as the fullscreen view when the
                    // smooth sweep is on or the reader picked the scale effect:
                    // the work happens against the frame clock, so the one-line
                    // strip never recomposes per frame.
                    if (row != null && row.words.isNotEmpty() &&
                        (LyricsOptions.transcriptSmoothSweep ||
                            LyricsOptions.transcriptWordSyncEffect == WordSyncEffect.SCALE)
                    ) {
                        TranscriptSyncText(
                            line = row,
                            positionMs = clockMs,
                            sungColor = ink,
                            unsungColor = ink.copy(alpha = 0.55f),
                            style = EncoreTheme.typography.titleMedium.copy(
                                fontSize = 15.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = textAlign
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenTranscript() }
                        )
                    } else {
                        val prefixEnd by remember(row) {
                            derivedStateOf { row?.let { spokenPrefixEnd(it, clockMs.value) } ?: 0 }
                        }
                        Text(
                            text = buildAnnotatedString {
                                append(row?.text.orEmpty())
                                if (prefixEnd > 0) addStyle(SpanStyle(color = ink), 0, prefixEnd)
                            },
                            style = EncoreTheme.typography.titleMedium.copy(
                                fontSize = 15.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = ink.copy(alpha = 0.55f),
                                textAlign = textAlign
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenTranscript() }
                        )
                    }
                    if (row != null && row.translation.isNotBlank()) {
                        Text(
                            text = row.translation,
                            style = EncoreTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                lineHeight = 15.sp,
                                color = ink.copy(alpha = 0.6f),
                                textAlign = textAlign
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NowPlayingTranscriptCard(
    visible: Boolean,
    lines: List<TranscriptLine>,
    activeIndex: Int,
    clockMs: State<Long>,
    dominantColor: Color,
    onOpenTranscript: () -> Unit,
    modifier: Modifier = Modifier,
    peekHeight: Dp = 360.dp
) {
    val ink = contrastInk(dominantColor)
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(
            initialOffsetY = { fullHeight -> fullHeight },
            animationSpec = tween(durationMillis = 400, easing = EncoreAnimation.DecelerateInterpolator)
        ) + fadeIn(tween(300)),
        exit = slideOutVertically(
            targetOffsetY = { fullHeight -> fullHeight },
            animationSpec = tween(durationMillis = 300)
        ) + fadeOut(tween(200)),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(peekHeight)
                .clip(RoundedCornerShape(EncoreCornerRadii.Larger3))
                .background(dominantColor.copy(alpha = 0.65f))
                .clickable { onOpenTranscript() }
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(PEEK_HEIGHT)
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.transcript),
                        style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = ink)
                    )
                    EncoreIconButton(
                        iconRes = R.drawable.encore_icon_fullscreen_24,
                        contentDescription = stringResource(R.string.expand_transcript),
                        onClick = onOpenTranscript,
                        tint = ink,
                        size = 32.dp,
                        iconSize = 18.dp
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                val transcriptListState = rememberLazyListState()
                LaunchedEffect(activeIndex, lines.size) {
                    if (lines.isEmpty()) return@LaunchedEffect
                    transcriptListState.animateScrollToItem((activeIndex - 1).coerceAtLeast(0))
                }
                LazyColumn(
                    state = transcriptListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .weight(1f)
                ) {
                    itemsIndexed(lines) { i, line ->
                        if (line.speaker) {
                            Text(
                                text = line.text.uppercase(),
                                style = EncoreTheme.typography.bodySmallBold.copy(color = ink.copy(alpha = 0.5f)),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
                            )
                        } else {
                            val isActive = i == activeIndex
                            val showsTranslation = isActive && line.translation.isNotBlank()
                            Column(modifier = Modifier.fillMaxWidth()) {
                                if (isActive && line.words.isNotEmpty() &&
                                    (LyricsOptions.transcriptSmoothSweep ||
                                        LyricsOptions.transcriptWordSyncEffect == WordSyncEffect.SCALE)
                                ) {
                                    TranscriptSyncText(
                                        line = line,
                                        positionMs = clockMs,
                                        sungColor = ink,
                                        unsungColor = ink.copy(alpha = 0.5f),
                                        style = EncoreTheme.typography.titleMedium.copy(
                                            fontSize = 17.sp,
                                            lineHeight = 26.sp,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(
                                            bottom = if (showsTranslation) 2.dp else 8.dp
                                        )
                                    )
                                } else {
                                    val prefixEnd by remember(line, isActive) {
                                        derivedStateOf { if (isActive) spokenPrefixEnd(line, clockMs.value) else 0 }
                                    }
                                    Text(
                                        text = buildAnnotatedString {
                                            append(line.text)
                                            if (prefixEnd > 0) addStyle(SpanStyle(color = ink), 0, prefixEnd)
                                        },
                                        style = EncoreTheme.typography.titleMedium.copy(
                                            fontSize = 17.sp,
                                            lineHeight = 26.sp,
                                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                            color = when {
                                                isActive -> ink.copy(alpha = 0.5f)
                                                i < activeIndex -> ink.copy(alpha = 0.45f)
                                                else -> ink.copy(alpha = 0.55f)
                                            }
                                        ),
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(
                                            bottom = if (showsTranslation) 2.dp else 8.dp
                                        )
                                    )
                                }
                                if (showsTranslation) {
                                    Text(
                                        text = line.translation,
                                        style = EncoreTheme.typography.bodyMedium.copy(
                                            fontSize = 14.sp,
                                            lineHeight = 19.sp,
                                            color = ink.copy(alpha = 0.65f)
                                        ),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(bottom = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * - Dynamic active line calculation from current playback timestamp
 * - Karaoke-style spoken-word highlighting on the active sentence
 * - Tap any sentence to seek directly to that transcript position
 * - Smooth auto-scrolling to the current line
 */
@Composable
private fun FullscreenTranscriptView(
    title: String,
    artist: String,
    currentPositionMs: Long,
    isPlaying: Boolean = true,
    dominantColor: Color,
    lines: List<TranscriptLine>,
    onSeekMs: (Long) -> Unit,
    onOpenTranslationLanguage: () -> Unit,
    onClose: () -> Unit
) {
    val clockMs = rememberLyricClock(
        reportedPositionMs = { currentPositionMs },
        isPlaying = isPlaying,
        trackKey = lines.firstOrNull()?.startMs,
        offsetMs = { LyricsOptions.transcriptOffsetMs },
    )
    val activeIndex by remember(lines, clockMs) {
        derivedStateOf { lines.indexOfLast { clockMs.value >= it.startMs }.coerceAtLeast(0) }
    }
    val listState = rememberLazyListState()
    val ink = contrastInk(dominantColor)
    var isMenuOpen by remember { mutableStateOf(false) }

    val context = LocalContext.current
    // The transcript is a reading surface: while it is open the screen
    // stays awake on its own — no toggle, no setting to flip. Closing the
    // view hands the flag back, so the reader's own keep-awake choice
    // (and the video canvas's) applies again everywhere else.
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val handle = if (window != null) KeepScreenOnWindow.acquire(window) else null
        onDispose { handle?.release() }
    }
    // The transcript column leans the same three ways the lyrics reader
    // does; the lines, their translations and the speaker labels follow.
    val readAlignment = LyricsOptions.transcriptAlignment
    val columnAlign = when (readAlignment) {
        LyricsAlignment.LEFT -> Alignment.Start
        LyricsAlignment.RIGHT -> Alignment.End
        else -> Alignment.CenterHorizontally
    }
    val lineTextAlign = when (readAlignment) {
        LyricsAlignment.LEFT -> TextAlign.Left
        LyricsAlignment.RIGHT -> TextAlign.Right
        else -> TextAlign.Center
    }

    LaunchedEffect(activeIndex) {
        if (lines.isEmpty()) return@LaunchedEffect
        listState.animateScrollToItem((activeIndex - 1).coerceAtLeast(0))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(dominantColor)
            .animatedStatusBarsPadding()
            .animatedNavigationBarsPadding()
            .padding(horizontal = EncoreSpacers.Looser2)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = EncoreSpacers.Tighter2),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            EncoreIconButton(
                iconRes = R.drawable.encore_icon_chevron_down_24,
                contentDescription = stringResource(R.string.close_transcript),
                onClick = onClose,
                tint = ink
            )

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = title,
                    style = EncoreTheme.typography.bodySmallBold.copy(color = ink),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = artist,
                    style = EncoreTheme.typography.marginal.copy(color = ink.copy(alpha = 0.7f)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            EncoreIconButton(
                iconRes = R.drawable.encore_icon_more_android_24,
                contentDescription = stringResource(R.string.transcript_menu),
                onClick = { isMenuOpen = true },
                tint = ink
            )
        }

        Spacer(modifier = Modifier.height(EncoreSpacers.Looser2))

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 96.dp)
        ) {
            itemsIndexed(lines) { index, line ->
                if (line.speaker) {
                    Text(
                        text = line.text.uppercase(),
                        style = EncoreTheme.typography.bodySmallBold.copy(
                            color = ink.copy(alpha = 0.5f),
                            textAlign = lineTextAlign
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 18.dp, bottom = 6.dp)
                    )
                } else {
                    val isCurrentLine = index == activeIndex
                    val smooth = isCurrentLine && line.words.isNotEmpty() &&
                        (LyricsOptions.transcriptSmoothSweep ||
                            LyricsOptions.transcriptWordSyncEffect == WordSyncEffect.SCALE)
                    Column(horizontalAlignment = columnAlign) {
                        if (smooth) {
                            TranscriptSyncText(
                                line = line,
                                positionMs = clockMs,
                                sungColor = ink,
                                unsungColor = ink.copy(alpha = 0.35f),
                                style = EncoreTheme.typography.titleLarge.copy(
                                    fontSize = 22.sp,
                                    lineHeight = 32.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = lineTextAlign,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSeekMs(line.startMs) }
                                    .padding(vertical = EncoreSpacers.Tighter)
                            )
                        } else {
                            val prefixEnd by remember(line, isCurrentLine) {
                                derivedStateOf { if (isCurrentLine) spokenPrefixEnd(line, clockMs.value) else 0 }
                            }
                            Text(
                                text = buildAnnotatedString {
                                    append(line.text)
                                    if (prefixEnd > 0) addStyle(SpanStyle(color = ink), 0, prefixEnd)
                                },
                                style = EncoreTheme.typography.titleLarge.copy(
                                    fontSize = 22.sp,
                                    lineHeight = 32.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isCurrentLine) ink.copy(alpha = 0.5f) else ink.copy(alpha = 0.35f),
                                    textAlign = lineTextAlign
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSeekMs(line.startMs) }
                                    .padding(vertical = EncoreSpacers.Tighter)
                            )
                        }
                        AnimatedVisibility(
                            visible = isCurrentLine && line.translation.isNotBlank(),
                            enter = fadeIn(
                                animationSpec = tween(durationMillis = 320, easing = EncoreAnimation.DecelerateInterpolator)
                            ) + expandVertically(
                                expandFrom = Alignment.Top,
                                animationSpec = tween(durationMillis = 320, easing = EncoreAnimation.DecelerateInterpolator)
                            ),
                            exit = fadeOut(
                                animationSpec = tween(durationMillis = 240, easing = EncoreAnimation.DecelerateInterpolator)
                            ) + shrinkVertically(
                                shrinkTowards = Alignment.Top,
                                animationSpec = tween(durationMillis = 240, easing = EncoreAnimation.DecelerateInterpolator)
                            )
                        ) {
                            Text(
                                text = line.translation,
                                style = EncoreTheme.typography.bodyMedium.copy(
                                    fontSize = 15.sp,
                                    lineHeight = 21.sp,
                                    color = ink.copy(alpha = 0.55f),
                                    textAlign = lineTextAlign
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 3.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (isMenuOpen) {
        TranscriptShortcutSheet(
            onDismiss = { isMenuOpen = false },
            onOpenTranslationLanguage = onOpenTranslationLanguage
        )
    }
}

/**
 * The transcript line as a karaoke sweep: same two stacked copies clipped
 * in the draw phase as the lyrics sweep, with each spoken word carrying its
 * own front through its own characters from its own start until the next
 * word begins — so two words spoken at once light together instead of
 * folding into one boundary. Both copies fill the layout width so a
 * centered style keeps them overlaid, exactly as in the lyrics sweep.
 */
@Composable
private fun TranscriptSweepText(
    line: TranscriptLine,
    positionMs: State<Long>,
    sungColor: Color,
    unsungColor: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    var layout by remember(line.text) { mutableStateOf<TextLayoutResult?>(null) }
    val fronts = remember(line) { TranscriptCharFronts(line) }
    Box(modifier = modifier.fillMaxWidth()) {
        Text(
            text = line.text,
            style = style.copy(color = unsungColor),
            maxLines = maxLines,
            overflow = overflow,
            onTextLayout = { layout = it },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = line.text,
            style = style.copy(color = sungColor),
            maxLines = maxLines,
            overflow = overflow,
            onTextLayout = { layout = it },
            modifier = Modifier
                .matchParentSize()
                .drawWithContent {
                    val measured = layout ?: return@drawWithContent
                    if (line.words.isEmpty()) {
                        if (positionMs.value >= line.startMs) drawContent()
                        return@drawWithContent
                    }
                    drawTextFronts(measured, fronts.at(positionMs.value)) { drawContent() }
                },
        )
    }
}

/** The transcript line under either word-sync effect — the karaoke sweep
 *  or the word-scale pop — picked from the transcript's three-dot menu. */
@Composable
private fun TranscriptSyncText(
    line: TranscriptLine,
    positionMs: State<Long>,
    sungColor: Color,
    unsungColor: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    if (LyricsOptions.transcriptWordSyncEffect == WordSyncEffect.SWEEP) {
        TranscriptSweepText(
            line = line,
            positionMs = positionMs,
            sungColor = sungColor,
            unsungColor = unsungColor,
            style = style,
            modifier = modifier,
            maxLines = maxLines,
            overflow = overflow,
        )
    } else {
        WordScaleFlowText(
            segments = remember(line) { transcriptScaleSegments(line) },
            positionMs = positionMs,
            sungColor = sungColor,
            unsungColor = unsungColor,
            style = style,
            modifier = modifier,
            maxLines = maxLines,
            textAlign = style.textAlign,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TranscriptShortcutSheet(
    onDismiss: () -> Unit,
    onOpenTranslationLanguage: () -> Unit,
) {
    val context = LocalContext.current
    val smooth = LyricsOptions.transcriptSmoothSweep
    val transcriptEffect = LyricsOptions.transcriptWordSyncEffect
    val offsetTenths = LyricsOptions.transcriptOffsetTenths
    val translationEnabled = LyricsOptions.transcriptTranslationEnabled
    val transcriptAlignment = LyricsOptions.transcriptAlignment
    val translationLanguage = LyricsOptions.translationLanguage
    val appLocale = LocalConfiguration.current.locales[0] ?: java.util.Locale.getDefault()
    val deviceLanguageName = remember(appLocale) {
        appLocale.displayLanguage.takeIf { it.isNotBlank() && !it.equals(appLocale.language, ignoreCase = true) }
            ?: appLocale.getDisplayLanguage(appLocale)
    }
    val deviceLanguageTemplate = stringResource(R.string.lyrics_translation_device_language, deviceLanguageName)
    val translationLanguageLabel = if (translationLanguage == TRANSLATION_DEVICE_LANGUAGE) {
        deviceLanguageTemplate
    } else {
        remember(translationLanguage, appLocale) {
            translationLanguageName(translationLanguage, appLocale)
        }
    }
    val offsetLabel = remember(offsetTenths) {
        String.format(java.util.Locale.US, "%+.1f s", offsetTenths / 10f)
    }
    var fineTuneOpen by remember { mutableStateOf(false) }
    EncoreModalBottomSheet(
        onDismissRequest = onDismiss,
        properties = BackNotDismissSheet,
        containerColor = EncoreColors.Card,
    ) {
        BackHandler {
            if (fineTuneOpen) fineTuneOpen = false else onDismiss()
        }
        AnimatedContent(
            targetState = fineTuneOpen,
            transitionSpec = {
                if (targetState) {
                    (slideInVertically(
                        tween(EncoreAnimation.ScreenEnterDuration, easing = EncoreAnimation.BoxInterpolator)
                    ) { it } + fadeIn(tween(EncoreAnimation.ScreenEnterDuration))) togetherWith
                        (slideOutVertically(
                            tween(EncoreAnimation.ScreenExitDuration, easing = EncoreAnimation.BoxInterpolator)
                        ) { -it / 5 } + fadeOut(tween(EncoreAnimation.ScreenExitDuration)))
                } else {
                    (slideInVertically(
                        tween(EncoreAnimation.ScreenEnterDuration, easing = EncoreAnimation.BoxInterpolator)
                    ) { -it / 5 } + fadeIn(tween(EncoreAnimation.ScreenEnterDuration))) togetherWith
                        (slideOutVertically(
                            tween(EncoreAnimation.ScreenExitDuration, easing = EncoreAnimation.BoxInterpolator)
                        ) { it } + fadeOut(tween(EncoreAnimation.ScreenExitDuration)))
                }
            },
            label = "transcriptFineTunePage"
        ) { showFineTune ->
            if (showFineTune) {
                FineTuneSliderPage(
                    title = stringResource(R.string.transcript_offset),
                    subtitle = stringResource(R.string.fine_tune_subtitle),
                    value = offsetTenths,
                    minValue = LYRICS_OFFSET_TENTHS_MIN,
                    maxValue = LYRICS_OFFSET_TENTHS_MAX,
                    step = 1,
                    formatValue = { tenths ->
                        String.format(java.util.Locale.US, "%+.1f s", tenths / 10f)
                    },
                    onValueChange = { tenths ->
                        LyricsOptions.setTranscriptOffsetTenths(context, tenths)
                    },
                    onReset = {
                        LyricsOptions.setTranscriptOffsetTenths(context, 0)
                    },
                    onBack = { fineTuneOpen = false },
                )
            } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .animatedNavigationBarsPadding()
        ) {
            Text(
                text = stringResource(R.string.transcript_menu),
                style = EncoreTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(bottom = 8.dp)
            )
            // Same three-way lean as the lyrics reader, scoped to the
            // transcript: the lines, their translations and the speaker
            // labels all follow it.
            Text(
                text = stringResource(R.string.transcript_layout),
                style = EncoreTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TranscriptLayoutPick(
                    label = stringResource(R.string.lyrics_alignment_left),
                    active = transcriptAlignment == LyricsAlignment.LEFT,
                    onClick = {
                        LyricsOptions.setTranscriptAlignment(context, LyricsAlignment.LEFT)
                    },
                    modifier = Modifier.weight(1f),
                )
                TranscriptLayoutPick(
                    label = stringResource(R.string.lyrics_alignment_center),
                    active = transcriptAlignment == LyricsAlignment.CENTER,
                    onClick = {
                        LyricsOptions.setTranscriptAlignment(context, LyricsAlignment.CENTER)
                    },
                    modifier = Modifier.weight(1f),
                )
                TranscriptLayoutPick(
                    label = stringResource(R.string.lyrics_alignment_right),
                    active = transcriptAlignment == LyricsAlignment.RIGHT,
                    onClick = {
                        LyricsOptions.setTranscriptAlignment(context, LyricsAlignment.RIGHT)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.smooth_transcript_animation),
                        style = EncoreTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                    )
                    Text(
                        text = stringResource(R.string.smooth_transcript_animation_desc),
                        style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                    )
                }
                Switch(checked = smooth, onCheckedChange = { on ->
                    LyricsOptions.setTranscriptSmoothSweep(context, on)
                })
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.word_sync_effect),
                style = EncoreTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TranscriptLayoutPick(
                    label = stringResource(R.string.word_sync_effect_sweep),
                    active = transcriptEffect == WordSyncEffect.SWEEP,
                    onClick = {
                        LyricsOptions.setTranscriptWordSyncEffect(context, WordSyncEffect.SWEEP)
                    },
                    modifier = Modifier.weight(1f),
                )
                TranscriptLayoutPick(
                    label = stringResource(R.string.word_sync_effect_scale),
                    active = transcriptEffect == WordSyncEffect.SCALE,
                    onClick = {
                        LyricsOptions.setTranscriptWordSyncEffect(context, WordSyncEffect.SCALE)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.transcript_translation),
                        style = EncoreTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                    )
                    Text(
                        text = stringResource(R.string.transcript_translation_desc),
                        style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                    )
                }
                Switch(checked = translationEnabled, onCheckedChange = { on ->
                    LyricsOptions.setTranscriptTranslationEnabled(context, on)
                })
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = translationEnabled) {
                        onDismiss()
                        onOpenTranslationLanguage()
                    }
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.lyrics_translation_language),
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium,
                        // Explicit colour: Color.Unspecified would fall through
                        // to LocalContentColor, which nothing sets inside the
                        // sheet, and the row title would paint itself dark.
                        color = if (translationEnabled) EncoreColors.TextPrimary
                        else EncoreColors.TextSecondary
                    ),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = translationLanguageLabel,
                    style = EncoreTheme.typography.bodySmallBold.copy(
                        color = if (translationEnabled) EncoreColors.Green else EncoreColors.TextSecondary
                    )
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {},
                        onLongClick = { fineTuneOpen = true }
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.transcript_offset),
                    style = EncoreTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = offsetLabel,
                    style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.Green)
                )
            }
            Text(
                text = stringResource(R.string.transcript_offset_desc),
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
            )
            val offsetSliderState = rememberSliderState(
                value = (offsetTenths + LYRICS_OFFSET_TENTHS_MAX).toFloat(),
                steps = LYRICS_OFFSET_TENTHS_MAX * 2 - 1,
                trackRange = 0f..(LYRICS_OFFSET_TENTHS_MAX * 2).toFloat(),
            )
            LaunchedEffect(offsetTenths) {
                offsetSliderState.value = (offsetTenths + LYRICS_OFFSET_TENTHS_MAX).toFloat()
            }
            Slider(
                state = offsetSliderState,
                onValueChange = { raw ->
                    LyricsOptions.setTranscriptOffsetTenths(
                        context,
                        (raw.toInt() - LYRICS_OFFSET_TENTHS_MAX).coerceIn(
                            LYRICS_OFFSET_TENTHS_MIN,
                            LYRICS_OFFSET_TENTHS_MAX,
                        )
                    )
                },
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
            }
        }
    }
}

/** One of the three transcript-layout pills, mirroring the lyrics
 *  alignment picker's look so the two readers feel like one family. */
@Composable
private fun TranscriptLayoutPick(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) EncoreColors.Green else EncoreColors.Background)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = EncoreTheme.typography.bodySmallBold.copy(
                color = if (active) Color.Black else EncoreColors.TextPrimary
            )
        )
    }
}

private fun formatTimeMs(ms: Long): String {
    val totalMillis = ms.coerceAtLeast(0)
    val totalSeconds = totalMillis / 1000
    val millis = (totalMillis % 1000).toInt() / 10
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0L) String.format("%d:%02d:%02d.%02d", hours, minutes, seconds, millis)
    else String.format("%d:%02d.%02d", minutes, seconds, millis)
}

private data class CommentReplyState(
    val loading: Boolean = false,
    val expanded: Boolean = false,
    val replies: List<com.quackify.backend.model.EpisodeCommentReply> = emptyList(),
    val total: Int = 0,
    val nextToken: String = "",
)

private data class ReactionViewState(
    val loading: Boolean = false,
    val expanded: Boolean = false,
    val entries: List<com.quackify.backend.model.CommentReactionEntry> = emptyList(),
)

private val QUICK_REACTIONS = listOf("❤️", "👍", "😂", "😮", "😢", "🔥")

/**
 * Episode comments under the About card: the same 16dp rounded card as the
 * rest of the now-playing extras, a composer pinned at its bottom and the
 * thread below. Posting goes through [onPostComment]; the caller refetches
 * the thread, so the list below updates on the next composition. Tapping a
 * comment's reply count expands its replies inline, fetched page by page
 * through [onLoadReplies].
 */
@Composable
private fun NowPlayingEpisodeCommentsCard(
    comments: List<com.quackify.backend.model.EpisodeComment>,
    onRefresh: () -> Unit,
    onPostComment: suspend (String) -> Boolean,
    onLoadReplies: suspend (String, String?) -> com.quackify.backend.model.EpisodeCommentReplies?,
    onReact: suspend (String, String) -> Boolean,
    onRemoveReaction: suspend (String) -> Boolean,
    onLoadReactions: suspend (String) -> com.quackify.backend.model.EpisodeCommentReactions?,
    selfUserUri: String,
    onDeleteComment: suspend (String) -> Boolean,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val draftState = rememberTextFieldState("")
    var posting by remember { mutableStateOf(false) }
    val replyStates = remember { mutableStateMapOf<String, CommentReplyState>() }
    val reactionViews = remember { mutableStateMapOf<String, ReactionViewState>() }
    var reactionPickerFor by remember { mutableStateOf<String?>(null) }
    var deleteAskFor by remember { mutableStateOf<String?>(null) }

    fun toggleReplies(commentUri: String) {
        val current = replyStates[commentUri]
        if (current != null && (current.replies.isNotEmpty() || current.expanded)) {
            replyStates[commentUri] = current.copy(expanded = !current.expanded)
            return
        }
        replyStates[commentUri] = CommentReplyState(loading = true, expanded = true)
        scope.launch {
            val page = onLoadReplies(commentUri, null)
            val state = replyStates[commentUri] ?: return@launch
            replyStates[commentUri] = state.copy(
                loading = false,
                replies = page?.replies.orEmpty(),
                total = page?.total ?: 0,
                nextToken = page?.nextToken.orEmpty(),
            )
        }
    }

    fun loadMoreReplies(commentUri: String) {
        val current = replyStates[commentUri] ?: return
        if (current.loading || current.nextToken.isBlank()) return
        replyStates[commentUri] = current.copy(loading = true)
        scope.launch {
            val page = onLoadReplies(commentUri, current.nextToken)
            val state = replyStates[commentUri] ?: return@launch
            replyStates[commentUri] = state.copy(
                loading = false,
                replies = state.replies + page?.replies.orEmpty(),
                total = page?.total ?: state.total,
                nextToken = page?.nextToken.orEmpty(),
            )
        }
    }

    fun toggleReactionPicker(commentUri: String) {
        reactionPickerFor = if (reactionPickerFor == commentUri) null else commentUri
    }

    // Picking the emoji the account already reacted with removes the reaction,
    // picking any other swaps it; the refetch brings back the new counts and
    // the caller's own reaction marker.
    fun react(commentUri: String, currentReaction: String, emoji: String) {
        reactionPickerFor = null
        scope.launch {
            if (currentReaction == emoji) {
                onRemoveReaction(commentUri)
            } else {
                onReact(commentUri, emoji)
            }
            onRefresh()
        }
    }

    fun toggleReactionsView(commentUri: String) {
        val current = reactionViews[commentUri]
        if (current != null && (current.entries.isNotEmpty() || current.expanded)) {
            reactionViews[commentUri] = current.copy(expanded = !current.expanded)
            return
        }
        reactionViews[commentUri] = ReactionViewState(loading = true, expanded = true)
        scope.launch {
            val page = onLoadReactions(commentUri)
            val state = reactionViews[commentUri] ?: return@launch
            reactionViews[commentUri] = state.copy(
                loading = false,
                entries = page?.entries.orEmpty(),
            )
        }
    }

    fun deleteComment(commentUri: String) {
        deleteAskFor = null
        scope.launch {
            onDeleteComment(commentUri)
            onRefresh()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(EncoreCornerRadii.Larger3))
            .encoreCardSurface(RoundedCornerShape(EncoreCornerRadii.Larger3))
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(PEEK_HEIGHT)
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.comments),
                    style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = Color.White)
                )
                EncoreIconButton(
                    iconRes = R.drawable.encore_icon_arrow_down_24,
                    contentDescription = stringResource(R.string.refresh_comments),
                    onClick = onRefresh,
                    tint = EncoreColors.TextSecondary,
                    size = 32.dp,
                    iconSize = 18.dp
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                // The thread is capped at roughly five comments so a long
                // episode no longer stretches the extras column (and the
                // screen behind it) to the full comment count; anything
                // beyond that scrolls inside the card instead. Replies stay
                // inside the same scroll so the composer below stays put.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (comments.size > MAX_VISIBLE_COMMENTS)
                                Modifier
                                    .heightIn(max = COMMENT_THREAD_MAX_HEIGHT)
                                    .verticalScroll(rememberScrollState())
                            else Modifier
                        )
                ) {
                comments.forEach { comment ->
                    EpisodeCommentRow(
                        comment = comment,
                        repliesExpanded = replyStates[comment.uri]?.expanded == true,
                        onToggleReplies = { toggleReplies(comment.uri) },
                        onReactClick = { toggleReactionPicker(comment.uri) },
                        onToggleReactions = { toggleReactionsView(comment.uri) },
                        isOwn = selfUserUri.isNotBlank() && comment.authorUri == selfUserUri,
                        onDeleteClick = { deleteAskFor = comment.uri }
                    )
                    if (reactionPickerFor == comment.uri) {
                        ReactionPickerRow(
                            current = comment.myReaction,
                            onPick = { emoji -> react(comment.uri, comment.myReaction, emoji) }
                        )
                    }
                    val reactionView = reactionViews[comment.uri]
                    if (reactionView?.expanded == true) {
                        ReactionEntriesList(state = reactionView)
                    }
                    val replyState = replyStates[comment.uri]
                    if (replyState?.expanded == true) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 40.dp)
                        ) {
                            if (replyState.replies.isEmpty() && replyState.loading) {
                                Text(
                                    text = stringResource(R.string.loading_replies),
                                    style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary),
                                    modifier = Modifier.padding(vertical = 4.dp)
                                )
                            }
                            replyState.replies.forEach { reply ->
                                EpisodeReplyRow(
                                    reply = reply,
                                    onReactClick = { toggleReactionPicker(reply.uri) },
                                    onToggleReactions = { toggleReactionsView(reply.uri) },
                                    isOwn = selfUserUri.isNotBlank() && reply.authorUri == selfUserUri,
                                    onDeleteClick = { deleteAskFor = reply.uri }
                                )
                                if (reactionPickerFor == reply.uri) {
                                    ReactionPickerRow(
                                        current = reply.myReaction,
                                        onPick = { emoji -> react(reply.uri, reply.myReaction, emoji) }
                                    )
                                }
                                val replyReactionView = reactionViews[reply.uri]
                                if (replyReactionView?.expanded == true) {
                                    ReactionEntriesList(state = replyReactionView)
                                }
                                Spacer(modifier = Modifier.height(EncoreSpacers.Tighter4))
                            }
                            if (replyState.nextToken.isNotBlank()) {
                                Text(
                                    text = stringResource(R.string.show_more_replies),
                                    style = EncoreTheme.typography.marginal.copy(color = EncoreColors.Green),
                                    modifier = Modifier
                                        .padding(top = 2.dp, bottom = 4.dp)
                                        .clickable(enabled = !replyState.loading) { loadMoreReplies(comment.uri) }
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(EncoreSpacers.Tighter))
                }
                if (comments.isEmpty()) {
                    Text(
                        text = stringResource(R.string.no_comments_yet),
                        style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                    )
                    Spacer(modifier = Modifier.height(EncoreSpacers.Tighter))
                }
                }

                Spacer(modifier = Modifier.height(EncoreSpacers.Tighter4))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(EncoreSpacers.Tighter4)
                ) {
                    androidx.compose.foundation.text.BasicTextField(
                        state = draftState,
                        inputTransformation = InputTransformation.maxLengthTrim(280),
                        textStyle = EncoreTheme.typography.bodyMedium.copy(color = Color.White),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(EncoreColors.Green),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(EncoreCornerRadii.Larger2))
                            .background(EncoreColors.PureBlack.copy(alpha = 0.3f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        decorator = TextFieldDecorator { inner ->
                            Box(modifier = Modifier.heightIn(min = 20.dp)) {
                                if (draftState.text.isEmpty()) {
                                    androidx.compose.material3.Text(
                                        text = stringResource(R.string.write_a_comment),
                                        style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary)
                                    )
                                } else {
                                    inner()
                                }
                            }
                        }
                    )

                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (draftState.text.isBlank() || posting) EncoreColors.PureBlack.copy(alpha = 0.3f) else EncoreColors.Green)
                            .clickable(enabled = draftState.text.isNotBlank() && !posting) {
                                val text = draftState.text.toString().trim()
                                if (text.isEmpty()) return@clickable
                                posting = true
                                scope.launch {
                                    val ok = onPostComment(text)
                                    posting = false
                                    if (ok) {
                                        draftState.clearText()
                                        onRefresh()
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (posting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        } else {
                            Icon(
                                painter = painterResource(id = R.drawable.encore_icon_arrow_up_24),
                                contentDescription = stringResource(R.string.post_comment),
                                tint = if (draftState.text.isBlank()) EncoreColors.TextSecondary else Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    deleteAskFor?.let { uri ->
        com.quackify.compose.sheets.DeleteConfirmDialog(
            title = stringResource(R.string.delete_comment_title),
            message = stringResource(R.string.delete_comment_message),
            onConfirm = { deleteComment(uri) },
            onDismiss = { deleteAskFor = null }
        )
    }
}

@Composable
private fun EpisodeCommentRow(
    comment: com.quackify.backend.model.EpisodeComment,
    repliesExpanded: Boolean = false,
    onToggleReplies: () -> Unit = {},
    onReactClick: () -> Unit = {},
    onToggleReactions: () -> Unit = {},
    isOwn: Boolean = false,
    onDeleteClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(Color(0xFF535353)),
            contentAlignment = Alignment.Center
        ) {
            if (comment.avatarUrl.isNotBlank()) {
                EncoreArtworkImage(
                    imageUrl = comment.avatarUrl,
                    contentDescription = comment.authorName,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 16.dp
                )
            } else {
                Text(
                    text = comment.authorName.firstOrNull()?.uppercase() ?: "?",
                    style = EncoreTheme.typography.bodySmallBold.copy(color = Color.White)
                )
            }
        }
        Spacer(modifier = Modifier.width(EncoreSpacers.Tighter4))
        Column {
            Text(
                text = comment.authorName,
                style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.TextPrimary)
            )
            Text(
                text = comment.text,
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(EncoreSpacers.Tighter4)
            ) {
                if (comment.reactionCount > 0) {
                    Text(
                        text = if (comment.topReaction.isNotBlank()) {
                            "${comment.topReaction} ${comment.reactionCount}"
                        } else {
                            comment.reactionCount.toString()
                        },
                        style = EncoreTheme.typography.marginal.copy(
                            color = if (comment.myReaction.isNotBlank()) EncoreColors.Green
                            else EncoreColors.TextSecondary
                        ),
                        modifier = Modifier
                            .clickable { onToggleReactions() }
                            .padding(vertical = 2.dp)
                    )
                }
                if (comment.replyCount > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clickable { onToggleReplies() }
                            .padding(vertical = 2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.comment_replies, comment.replyCount),
                            style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary)
                        )
                        Icon(
                            painter = painterResource(
                                id = if (repliesExpanded) R.drawable.encore_icon_chevron_up_24
                                else R.drawable.encore_icon_chevron_down_24
                            ),
                            contentDescription = null,
                            tint = EncoreColors.TextSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                Icon(
                    painter = painterResource(id = R.drawable.encore_icon_add_reaction_24),
                    contentDescription = stringResource(R.string.add_reaction),
                    tint = if (comment.myReaction.isNotBlank()) EncoreColors.Green else EncoreColors.TextSecondary,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable { onReactClick() }
                )
                if (isOwn) {
                    Icon(
                        painter = painterResource(id = R.drawable.encore_icon_trash_24),
                        contentDescription = stringResource(R.string.delete_comment_title),
                        tint = EncoreColors.TextSecondary,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { onDeleteClick() }
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeReplyRow(
    reply: com.quackify.backend.model.EpisodeCommentReply,
    onReactClick: () -> Unit = {},
    onToggleReactions: () -> Unit = {},
    isOwn: Boolean = false,
    onDeleteClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(Color(0xFF535353)),
            contentAlignment = Alignment.Center
        ) {
            if (reply.avatarUrl.isNotBlank()) {
                EncoreArtworkImage(
                    imageUrl = reply.avatarUrl,
                    contentDescription = reply.authorName,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 12.dp
                )
            } else {
                Text(
                    text = reply.authorName.firstOrNull()?.uppercase() ?: "?",
                    style = EncoreTheme.typography.marginal.copy(color = Color.White)
                )
            }
        }
        Spacer(modifier = Modifier.width(EncoreSpacers.Tighter4))
        Column {
            Text(
                text = reply.authorName,
                style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.TextPrimary)
            )
            Text(
                text = reply.text,
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(EncoreSpacers.Tighter4)
            ) {
                if (reply.reactionCount > 0) {
                    Text(
                        text = if (reply.topReaction.isNotBlank()) {
                            "${reply.topReaction} ${reply.reactionCount}"
                        } else {
                            reply.reactionCount.toString()
                        },
                        style = EncoreTheme.typography.marginal.copy(
                            color = if (reply.myReaction.isNotBlank()) EncoreColors.Green
                            else EncoreColors.TextSecondary
                        ),
                        modifier = Modifier
                            .clickable { onToggleReactions() }
                            .padding(vertical = 2.dp)
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Icon(
                    painter = painterResource(id = R.drawable.encore_icon_add_reaction_24),
                    contentDescription = stringResource(R.string.add_reaction),
                    tint = if (reply.myReaction.isNotBlank()) EncoreColors.Green else EncoreColors.TextSecondary,
                    modifier = Modifier
                        .size(14.dp)
                        .clickable { onReactClick() }
                )
                if (isOwn) {
                    Icon(
                        painter = painterResource(id = R.drawable.encore_icon_trash_24),
                        contentDescription = stringResource(R.string.delete_comment_title),
                        tint = EncoreColors.TextSecondary,
                        modifier = Modifier
                            .size(14.dp)
                            .clickable { onDeleteClick() }
                    )
                }
            }
        }
    }
}

@Composable
private fun ReactionPickerRow(
    current: String,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        QUICK_REACTIONS.forEach { emoji ->
            val selected = emoji == current
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(
                        if (selected) EncoreColors.Green.copy(alpha = 0.25f)
                        else EncoreColors.PureBlack.copy(alpha = 0.3f)
                    )
                    .clickable { onPick(emoji) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = emoji,
                    style = EncoreTheme.typography.bodyMedium
                )
            }
        }
    }
}

@Composable
private fun ReactionEntriesList(
    state: ReactionViewState,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        if (state.entries.isEmpty() && state.loading) {
            Text(
                text = stringResource(R.string.loading_reactions),
                style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary)
            )
        }
        state.entries.forEach { entry ->
            Text(
                text = "${entry.reactionUnicode} ${entry.authorName}",
                style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(vertical = 1.dp)
            )
        }
    }
}
