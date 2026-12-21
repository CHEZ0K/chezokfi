package com.quackify.compose.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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
import com.quackify.compose.components.animatedStatusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.TextButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.pm.PackageInfoCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.widget.Toast
import kotlin.math.roundToInt
import com.quackify.compose.R
import com.quackify.backend.connect.cluster.BroadcastNameMode
import com.quackify.backend.connect.cluster.Device
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.backend.core.locale.AppLocale
import com.quackify.backend.core.log.DeviceInfo
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.store.StreamSource
import com.quackify.backend.core.store.StreamSources
import com.quackify.backend.player.SongCache
import com.quackify.backend.player.loudness.migrateLegacyTargetLufs
import com.quackify.compose.bans.ArtistBans
import com.quackify.compose.components.EncoreIconButton
import com.quackify.compose.components.QuackifyToastState
import com.quackify.compose.components.StartupNoticeDialog
import com.quackify.compose.components.StartupNoticeItem
import com.quackify.compose.player.AmbientOptions
import com.quackify.compose.player.PlayerExtras
import com.quackify.compose.player.PlayerViewOptions
import com.quackify.compose.theme.EncoreAnimation
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreAppTheme
import com.quackify.compose.player.LyricsAlignment
import com.quackify.compose.player.LyricsOptions
import com.quackify.compose.player.LYRICS_OFFSET_TENTHS_MAX
import com.quackify.compose.player.LYRICS_OFFSET_TENTHS_MIN
import com.quackify.compose.player.TRANSLATION_DEVICE_LANGUAGE
import com.quackify.compose.player.WordSyncEffect
import com.quackify.compose.sheets.AppLanguageSheet
import com.quackify.compose.sheets.ArtistBansSheet
import com.quackify.compose.sheets.DarkSystemBarsSheet
import com.quackify.compose.sheets.DeleteConfirmDialog
import com.quackify.compose.sheets.DeviceIconOptions
import com.quackify.compose.sheets.EncoreModalBottomSheet
import com.quackify.compose.sheets.LyricsProviderSheet
import com.quackify.compose.sheets.PlayerButtonsConfigSheet
import com.quackify.compose.sheets.StreamSourcesSheet
import com.quackify.compose.sheets.TranslationLanguageSheet
import com.quackify.compose.settings.HomeLayoutStore
import com.quackify.compose.settings.PlayerButtonsConfig
import com.quackify.compose.settings.PlayerButtonsStore
import com.quackify.backend.library.lyrics.translationLanguageName
import java.util.Locale
import com.quackify.compose.theme.EncoreTheme
import com.quackify.compose.theme.ThemeOptions
import com.quackify.compose.theme.rememberBottomPadding
import com.quackify.compose.theme.encoreCardSurface
import androidx.compose.ui.res.stringResource
import org.json.JSONObject
import com.quackify.backend.core.util.runSuspendCatching

data class AppUpdate(
    val version: String,
    val url: String,
    val notes: String = "",
)

/** Opens the full-screen update page with sample data. The update
 *  activity answers this action; the manifest publishes the same string
 *  as its intent-filter, so the two must move together. */
const val TestUpdateAction = "com.quackify.app.action.TEST_UPDATE"

/** Opens the invalid sp_dc warning page with sample data. The activity
 *  answers this action; the manifest publishes the same string as its
 *  intent-filter, so the two must move together. */
const val TestSpDcInvalidAction = "com.quackify.app.action.TEST_SP_DC_INVALID"

data class SettingsSwitches(
    val musicVideos: Boolean = true,
    val canvas: Boolean = true,
    val otherVideos: Boolean = true,
    val showFollows: Boolean = true,
    val showPlaylists: Boolean = true,
    /** Local-only: the "While you were away" startup popup. Off by
     *  default — the quiet start is the polite default. */
    val startupNotice: Boolean = false,
)

data class SettingsLocks(
    val musicVideos: Boolean = false,
    val canvas: Boolean = false,
    val otherVideos: Boolean = false,
)

@OptIn(ExperimentalFoundationApi::class)
internal fun formatCacheSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> "%.1f GB".format(bytes / (1024f * 1024f * 1024f))
    bytes >= 1024L * 1024L -> "%.0f MB".format(bytes / (1024f * 1024f))
    bytes >= 1024L -> "%.0f KB".format(bytes / 1024f)
    else -> "$bytes B"
}

@Composable
fun SettingsScreen(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLogout: () -> Unit = {},
    onArrangeHomeLayout: (() -> Unit)? = null,
    openCategoryDirect: Int? = null,
    openStreamSourcesDirect: Boolean = false,
    switches: SettingsSwitches = SettingsSwitches(),
    locks: SettingsLocks = SettingsLocks(),
    product: String = "",
    country: String = "",
    loading: Boolean = false,
    onToggleMusicVideos: (Boolean) -> Unit = {},
    onToggleStartupNotice: (Boolean) -> Unit = {},
    onToggleCanvas: (Boolean) -> Unit = {},
    onToggleOtherVideos: (Boolean) -> Unit = {},
    onToggleShowFollows: (Boolean) -> Unit = {},
    onToggleShowPlaylists: (Boolean) -> Unit = {},
    updateChecking: Boolean = false,
    updateChecked: Boolean = false,
    updateError: String? = null,
    updateVersion: String? = null,
    onCheckUpdates: () -> Unit = {},
    onAppIconChange: (String) -> Unit = {},
    onOpenLogcat: () -> Unit = {},
    onSpDcSignedIn: () -> Unit = {},
    toastState: QuackifyToastState? = null,
    onNoticePreviewChange: ((Boolean) -> Unit)? = null,
    activeStreamKey: String = "",
    playbackState: com.quackify.compose.shell.ComposePlaybackState? = null,
    progressState: com.quackify.compose.shell.PlaybackProgress? = null,
    lastFmSection: (@Composable () -> Unit)? = null,
    systemBarsMode: SystemBarsMode = SystemBarsMode.BOTH,
    onSystemBarsModeChange: (SystemBarsMode) -> Unit = {},
    onOpenArtist: ((String, String) -> Unit)? = null,
    onBroadcastNameChange: () -> Unit = {},
) {
    val bottomPadding = rememberBottomPadding()
    val context = LocalContext.current
    // Read the live LyricsOptions state, not a one-shot copy: the fullscreen
    // player's three-dot sheet writes the same flags, and the rows here must
    // flip with them while the settings screen sits composed underneath.
    val lyricsEnabled = LyricsOptions.enabled
    val lyricsPreview = LyricsOptions.preview
    val lyricsCard = LyricsOptions.card
    val lyricsPrioritizeWordSynced = LyricsOptions.prioritizeWordSynced
    val lyricsActiveStream = StreamSource.entries.firstOrNull { it.key == activeStreamKey }
    val lyricsProviderOrder = LyricsOptions.providerOrderFor(lyricsActiveStream ?: StreamSource.SPOTIFY)
    val lyricsKeepScreenOn = LyricsOptions.keepScreenOn
    val lyricsNextTrackPeek = LyricsOptions.nextTrackPeek
    val lyricsOffsetTenths = LyricsOptions.offsetTenths + LYRICS_OFFSET_TENTHS_MAX
    val lyricsOffsetLabel = remember(LyricsOptions.offsetTenths) {
        val seconds = LyricsOptions.offsetTenths / 10f
        context.getString(R.string.lyrics_offset_value, seconds)
    }
    val lyricsTranslationEnabled = LyricsOptions.translationEnabled
    val lyricsTranslationLanguage = LyricsOptions.translationLanguage
    val translationLanguageLabel = remember(lyricsTranslationLanguage) {
        if (lyricsTranslationLanguage == TRANSLATION_DEVICE_LANGUAGE) {
            context.getString(
                R.string.lyrics_translation_device_language,
                context.resources.configuration.locales[0]?.displayLanguage
                    ?.takeIf { it.isNotBlank() } ?: Locale.getDefault().displayLanguage,
            )
        } else {
            translationLanguageName(
                lyricsTranslationLanguage,
                context.resources.configuration.locales[0] ?: Locale.getDefault(),
            )
        }
    }
    val account = remember { EncoreAuth.account(context) }
    val version = remember {
        runSuspendCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.versionName.orEmpty()} (${PackageInfoCompat.getLongVersionCode(info)})"
        }.getOrDefault("")
    }

    val clientPrefs = remember {
        com.quackify.backend.core.store.AppPrefs.prefs(context, "quackify.client")
    }
    var autoplayOnStartup by remember {
        mutableStateOf(clientPrefs.getBoolean("autoplayOnStartup", false))
    }
    var autoplayOnEnd by remember {
        mutableStateOf(clientPrefs.getBoolean("autoplayOnEnd", true))
    }
    var gapless by remember {
        mutableStateOf(clientPrefs.getBoolean("gaplessPlayback", false))
    }
    var realtimeConnectSync by remember {
        mutableStateOf(clientPrefs.getBoolean("realtimeConnectSync", false))
    }
    var broadcastNameMode by remember {
        mutableStateOf(Device.broadcastNameMode(context))
    }
    var broadcastCustomName by remember {
        mutableStateOf(Device.customBroadcastName(context))
    }
    var broadcastCustomDialogOpen by remember { mutableStateOf(false) }
    var bestPartJump by remember { mutableStateOf(PlayerExtras.highlightJumpEnabled) }
    var songCacheLimitMb by remember {
        mutableStateOf(SongCache.limitMb(context))
    }
    var songCacheEntries by remember { mutableStateOf<List<SongCache.Entry>>(emptyList()) }
    var songCacheSheetOpen by remember { mutableStateOf(false) }
    var cacheFineTuneOpen by remember { mutableStateOf(false) }
    var lyricsOffsetFineTuneOpen by remember { mutableStateOf(false) }
    var homeShortcutsFineTuneOpen by remember { mutableStateOf(false) }
    var crossfadeFineTuneOpen by remember { mutableStateOf(false) }
    // The label once answered the index's own cacheSpace, which reads zero
    // until the index's background load lands — a fresh process opening the
    // settings read "0 B" over a directory full of spans, while the sheet a
    // tap later listed them all. The size now reads the directory itself,
    // and the tick rides the sheet's edits so removals and clears land on
    // the label the moment the sheet closes, not at the next recomposition.
    var songCacheSizeTick by remember { mutableStateOf(0) }
    val songCacheSizeLabel by remember(songCacheSizeTick) {
        mutableStateOf(formatCacheSize(SongCache.sizeBytes(context)))
    }
    // The sheet's entries answer from the cache index, which only exists
    // once the cache is built — warmed here, off the main thread, so the
    // first sheet of a fresh process asks an index that has already landed.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { SongCache.warm(context) }
    }
    var crossfadeSeconds by remember {
        mutableStateOf((clientPrefs.getInt("crossfadeMs", 0) / 1000).coerceIn(0, 12))
    }
    var automix by remember {
        mutableStateOf(clientPrefs.getBoolean("automix", false))
    }
    val automixPrefs = remember {
        com.quackify.backend.core.store.AppPrefs.prefs(context, "quackify.automix")
    }
    val debuggable = remember {
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }
    var loudnessNormalize by remember {
        mutableStateOf(clientPrefs.getBoolean("loudnessNormalizeEnabled", true))
    }
    var loudnessTarget by remember {
        mutableStateOf(
            clientPrefs.getString("loudnessTargetLufs", null)?.toDoubleOrNull()
                ?.takeIf { it.isFinite() }?.let(::migrateLegacyTargetLufs) ?: -14.0
        )
    }
    var loudnessTargetSheetOpen by remember { mutableStateOf(false) }
    var clearCacheSheetOpen by remember { mutableStateOf(false) }
    // The normalizer's correction is read by the player, not the settings:
    // a fresh write alone would only be picked up when the next track
    // loads. This pokes the playback service by action string (the module
    // boundary keeps the service's class to itself), which hands the
    // refresh to the engine so the buffers already playing hear the new
    // switch position or target in the same second. A service that never
    // existed answers by leaving quietly.
    val refreshLoudness: (Boolean) -> Unit = { report ->
        runSuspendCatching {
            context.startService(
                Intent("com.quackify.app.REFRESH_LOUDNESS")
                    .setPackage(context.packageName)
                    .putExtra("com.quackify.app.LOUDNESS_REPORT", report)
            )
        }
    }
    // Same door as the loudness refresh: the automix and crossfade values
    // are read by the player at plan time, so a fresh write alone would
    // only reach the track after this one. The poke re-plans the live
    // handover while the seekbar still sits under 65%, and the service
    // declines it quietly past that point.
    val refreshTransition: () -> Unit = {
        runSuspendCatching {
            context.startService(
                Intent("com.quackify.app.REFRESH_TRANSITION")
                    .setPackage(context.packageName)
            )
        }
    }
    var pauseOnDisconnect by remember {
        mutableStateOf(clientPrefs.getBoolean("pauseOnDisconnect", true))
    }
    var resumeOnConnect by remember {
        mutableStateOf(clientPrefs.getBoolean("resumeOnConnect", false))
    }
    var resumeOnHeadphone by remember {
        mutableStateOf(clientPrefs.getBoolean("resumeOnHeadphone", false))
    }
    var appIcon by remember {
        mutableStateOf(clientPrefs.getString("appIcon", "default").orEmpty().ifBlank { "default" })
    }
    var currentSystemBarsMode by remember(systemBarsMode) {
        mutableStateOf(
            SystemBarsMode.fromRaw(clientPrefs.getInt("systemBarsMode", systemBarsMode.raw))
        )
    }
    if (clientPrefs.contains("debugLogging")) {
        Logs.floor = if (clientPrefs.getBoolean("debugLogging", false)) Logs.Level.DEBUG else Logs.Level.INFO
    }
    var debugUnlocked by remember {
        mutableStateOf(clientPrefs.getBoolean("debugUnlocked", false))
    }
    var debugLogging by remember {
        mutableStateOf(clientPrefs.getBoolean("debugLogging", false))
    }
    var fullscreenLayout by remember { mutableStateOf(PlayerViewOptions.fullscreenLayout) }
    var deviceIconForce by remember { mutableStateOf(DeviceIconOptions.force) }
    var versionTaps by remember { mutableIntStateOf(0) }
    val versionCopiedLabel = stringResource(R.string.version_copied)
    val debugUnlockedLabel = stringResource(R.string.debug_unlocked)
    val debugDisabledLabel = stringResource(R.string.debug_disabled)
    val spDcExportedLabel = stringResource(R.string.sp_dc_copied)
    val spDcExportUnavailableLabel = stringResource(R.string.sp_dc_export_unavailable)
    val spDcExportFailedLabel = stringResource(R.string.sp_dc_export_failed)
    var playerButtonsConfig by remember { mutableStateOf(PlayerButtonsStore.load(context)) }
    var playerButtonsSheetOpen by remember { mutableStateOf(false) }
    var homeGreeting by remember { mutableStateOf(HomeLayoutStore.greetingVisible(context)) }
    var homeShortcuts by remember { mutableStateOf(HomeLayoutStore.shortcutCount(context)) }
    var category by remember { mutableStateOf<Int?>(openCategoryDirect) }
    var presenceLoginOpen by remember { mutableStateOf(false) }
    var spDcDialogOpen by remember { mutableStateOf(false) }
    var spDcExportWarnOpen by remember { mutableStateOf(false) }
    var logoutConfirmOpen by remember { mutableStateOf(false) }
    // The hoisted shell flag, not a local one: the preview pill must render
    // above the mini player, and this screen sits under it in the layer
    // order. The shell reads the flag from its overlay layer.
    var noticePreviewOpen by remember { mutableStateOf(false) }
    fun setNoticePreview(open: Boolean) {
        noticePreviewOpen = open
        onNoticePreviewChange?.invoke(open)
    }
    // Holds the sp_dc that could not be checked while the user decides
    // whether to keep it anyway; blank when no decision is pending.
    var spDcUnchecked by remember { mutableStateOf<String?>(null) }
    // Bumped after a sp_dc is installed so the row's subtitle — which reads
    // prefs, not snapshot state — recomposes and picks the new length up.
    var spDcRevision by remember { mutableStateOf(0) }
    // The custom sp_dc the door installed, or blank on a web login; it gates
    // the logout row and feeds the door's prefilled field.
    val activeSpDc = remember(spDcRevision) {
        if (EncoreAuth.customSpDc(context)) EncoreAuth.spDc(context) else ""
    }
    // Any session at all — web login or custom sp_dc. A fresh install has
    // no account to log out of and no video settings to flip: those rows
    // are account-wide remote settings, so they hide until a session exists.
    val signedIn = remember(spDcRevision) { EncoreAuth.isLoggedIn(context) }
    // The export row only makes sense on a web-login session: a custom sp_dc
    // came from the user's own clipboard, and a fresh install has no session
    // to read at all.
    val spDcExportable = remember(spDcRevision) {
        EncoreAuth.isLoggedIn(context) && !EncoreAuth.customSpDc(context)
    }
    val scope = rememberCoroutineScope()
    val disableDebug: () -> Unit = {
        debugUnlocked = false
        debugLogging = false
        versionTaps = 0
        clientPrefs.edit().putBoolean("debugUnlocked", false).apply()
        clientPrefs.edit().putBoolean("debugLogging", false).apply()
        Logs.floor = Logs.Level.INFO
        clientPrefs.edit().putLong("logcatEpochMs", System.currentTimeMillis()).apply()
        if (category == 3) category = null
        toastState?.show(debugDisabledLabel)
    }
    var lyricsProviderSheetOpen by remember { mutableStateOf(false) }
    var translationLanguageSheetOpen by remember { mutableStateOf(false) }
    var appLanguageSheetOpen by remember { mutableStateOf(false) }
    var artistBansSheetOpen by remember { mutableStateOf(false) }
    var streamSources by remember { mutableStateOf(StreamSources.order(context)) }
    var streamSourcesLock by remember { mutableStateOf(StreamSources.locked(context)) }
    var streamSourcesSheetOpen by remember { mutableStateOf(openStreamSourcesDirect) }
    // The locked stream's failure toast can fire while settings already
    // stand open; the one-shots only seed the remember above on a fresh
    // open, so they also steer the live screen whenever they arrive.
    LaunchedEffect(openCategoryDirect) {
        if (openCategoryDirect != null) category = openCategoryDirect
    }
    LaunchedEffect(openStreamSourcesDirect) {
        if (openStreamSourcesDirect) streamSourcesSheetOpen = true
    }
    val streamSourcesLabel = remember(streamSources, streamSourcesLock) {
        val order = streamSources.joinToString(" → ") { source ->
            context.getString(
                when (source) {
                    StreamSource.SPOTIFY -> R.string.stream_source_spotify
                    StreamSource.YT_MUSIC -> R.string.stream_source_ytmusic
                }
            )
        }
        // A locked source is the whole stack, so the label says so instead
        // of naming fallbacks nothing can reach.
        val lock = streamSourcesLock ?: return@remember order
        context.getString(
            R.string.stream_source_locked_label,
            context.getString(
                when (lock) {
                    StreamSource.SPOTIFY -> R.string.stream_source_spotify
                    StreamSource.YT_MUSIC -> R.string.stream_source_ytmusic
                }
            )
        )
    }
    val appLanguage = remember { AppLocale.current(context) }

    val popCategory: () -> Unit = {
        category = if (category == 4) 2 else null
    }

    BackHandler(enabled = category != null, onBack = popCategory)


    Column(
        modifier = modifier
            .fillMaxSize()
            .background(EncoreColors.Background)
            .animatedStatusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EncoreIconButton(
                iconRes = R.drawable.encore_icon_arrow_left_24,
                contentDescription = stringResource(R.string.back),
                onClick = {
                    if (category == null) onBackClick() else popCategory()
                },
                tint = EncoreColors.TextPrimary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = when (category) {
                    0 -> stringResource(R.string.general)
                    1 -> stringResource(R.string.personalization)
                    2 -> stringResource(R.string.more)
                    3 -> stringResource(R.string.debug)
                    4 -> stringResource(R.string.listening_activity)
                    5 -> "Last.fm"
                    else -> stringResource(R.string.settings)
                },
                style = EncoreTheme.typography.titleLarge.copy(fontSize = 20.sp)
            )
        }

        AnimatedContent(
            targetState = category,
            transitionSpec = {
                val forward = (initialState ?: -1) < (targetState ?: -1)
                // Entering a category builds its whole first screen inside
                // the tap's own frame, and for as long as the outgoing page
                // animates, both lists stay composed and redraw — together
                // they were the "little freeze" on the way into General or
                // More (the DequeueBuffer timeouts in the logs). The
                // incoming page keeps the usual slide, but the outgoing one
                // now dissolves in a quick fade with no slide, so the heavy
                // list — the one leaving, on the way back — is let go in a
                // fraction of the time.
                (
                    fadeIn(tween(EncoreAnimation.ScreenEnterDuration, easing = EncoreAnimation.BoxInterpolator)) +
                        slideInHorizontally(
                            tween(EncoreAnimation.ScreenEnterDuration, easing = EncoreAnimation.BoxInterpolator)
                        ) { full -> if (forward) full / 6 else -full / 6 }
                    ) togetherWith fadeOut(tween(SUBPAGE_EXIT_FADE_MS))
            },
            label = "SettingsCategoryTransition"
        ) { target ->
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding)
            ) {
                if (target == null) {
                    item {
                        ProfileSummary(account)
                        HorizontalDivider(
                            color = EncoreColors.Card,
                            thickness = 1.dp,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                    item {
                        // The categories read alphabetically — General,
                        // Last.fm, More, Personalization — so the list can be
                        // scanned by name; Debug keeps its anchor at the
                        // bottom regardless of where it would sort.
                        SettingsCategoryRow(
                            title = stringResource(R.string.general),
                            description = stringResource(R.string.videos_profile_visibility_and_account),
                            onClick = { category = 0 }
                        )
                        if (lastFmSection != null) {
                            SettingsCategoryRow(
                                title = "Last.fm",
                                description = stringResource(R.string.lastfm_category_description),
                                onClick = { category = 5 }
                            )
                        }
                        SettingsCategoryRow(
                            title = stringResource(R.string.more),
                            description = stringResource(R.string.playback_and_app_information),
                            onClick = { category = 2 }
                        )
                        SettingsCategoryRow(
                            title = stringResource(R.string.personalization),
                            description = stringResource(R.string.home_layout_player_controls_and_app_icon),
                            onClick = { category = 1 }
                        )
                        if (debugUnlocked) {
                            SettingsCategoryRow(
                                title = stringResource(R.string.debug),
                                description = stringResource(R.string.developer_tools_and_diagnostics),
                                onClick = { category = 3 },
                                onLongClick = disableDebug
                            )
                        }
                    }
                }

                if (target == 0) {
                    item {
                        SettingsSectionHeader(title = stringResource(R.string.account))
                        // The account's own ban list: every artist banned
                        // through their page collects here — one tap opens
                        // the list, and the sheet lifts a ban without going
                        // back to the artist's page. No session, no list:
                        // the row waits for a login like the Log out row
                        // below. It stands at the section's very top: it is
                        // the account's own content, above the plan badge
                        // and the way out.
                        if (signedIn) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { artistBansSheetOpen = true }
                                    .padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.artist_banned_in_this_account),
                                    style = EncoreTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Medium,
                                        color = EncoreColors.TextPrimary
                                    )
                                )
                                Text(
                                    text = ArtistBans.uris.size.toString(),
                                    style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.Green)
                                )
                            }
                            if (artistBansSheetOpen) {
                                ArtistBansSheet(
                                    onDismiss = { artistBansSheetOpen = false },
                                    toastState = toastState,
                                    onOpenArtist = { name, uri ->
                                        artistBansSheetOpen = false
                                        onOpenArtist?.invoke(name, uri)
                                    }
                                )
                            }
                        }
                        val detail = listOfNotNull(
                            product.takeIf { it.isNotBlank() },
                            country.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        if (detail.isNotBlank()) {
                            SettingsInfoRow(title = stringResource(R.string.plan), value = detail)
                        }
                        // With no session there is nothing to log out of, so
                        // the row stays visible but grey and inert; a custom
                        // sp_dc stays clickable (it is how that session ends).
                        Text(
                            text = stringResource(R.string.log_out),
                            style = EncoreTheme.typography.bodyMediumBold.copy(
                                color = when {
                                    !signedIn -> EncoreColors.TextSecondary.copy(alpha = 0.5f)
                                    activeSpDc.isNotBlank() -> EncoreColors.TextSecondary
                                    else -> EncoreColors.Error
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = signedIn && activeSpDc.isBlank()) { logoutConfirmOpen = true }
                                .padding(vertical = 12.dp)
                        )
                    }

                    item {
                        SettingsSectionHeader(title = stringResource(R.string.language))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { appLanguageSheetOpen = true }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.language),
                                style = EncoreTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Medium,
                                    color = EncoreColors.TextPrimary
                                )
                            )
                            Text(
                                text = AppLocale.nativeName(appLanguage)
                                    ?: stringResource(R.string.language_system_default),
                                style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.Green)
                            )
                        }
                        if (appLanguageSheetOpen) {
                            AppLanguageSheet(
                                selected = appLanguage,
                                onLanguageSelected = { tag ->
                                    if (tag != appLanguage) {
                                        AppLocale.set(context, tag)
                                        (context as? Activity)?.recreate()
                                    }
                                },
                                onDismiss = { appLanguageSheetOpen = false }
                            )
                        }
                    }

                    // The Lyrics section shapes the playback the shell puts
                    // under it, and a signed-out install sits in the login
                    // webview with nothing playing yet: the whole section
                    // waits for a session instead of greying every row.
                    if (signedIn) {
                    item {
                        SettingsSectionHeader(title = stringResource(R.string.lyrics))
                        // The master switch and each dependent row keep their
                        // own enabled logic (the switch gates its children).
                        val lyricsAvailable = lyricsEnabled
                        SettingsToggleRow(
                            title = stringResource(R.string.lyrics_keep_screen_on),
                            subtitle = stringResource(R.string.lyrics_keep_screen_on_desc),
                            isChecked = lyricsKeepScreenOn,
                            enabled = lyricsAvailable,
                            onCheckedChange = { on ->
                                LyricsOptions.setKeepScreenOn(context, on)
                            }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.lyrics_preview),
                            subtitle = stringResource(R.string.lyrics_preview_desc),
                            isChecked = lyricsPreview,
                            enabled = lyricsAvailable,
                            onCheckedChange = { on ->
                                LyricsOptions.setPreview(context, on)
                            }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.lyrics_show),
                            subtitle = stringResource(R.string.lyrics_show_desc),
                            isChecked = lyricsEnabled,
                            enabled = true,
                            onCheckedChange = { on ->
                                LyricsOptions.setEnabled(context, on)
                            }
                        )
                        LyricsLayoutSetting(
                            title = stringResource(R.string.lyrics_alignment),
                            description = stringResource(R.string.lyrics_alignment_desc),
                            current = LyricsOptions.alignment,
                            enabled = lyricsAvailable,
                            onPick = { choice -> LyricsOptions.setAlignment(context, choice) },
                        )
                        SettingsSliderRow(
                            title = stringResource(R.string.lyrics_offset),
                            subtitle = stringResource(R.string.lyrics_offset_desc),
                            value = lyricsOffsetTenths,
                            maxValue = LYRICS_OFFSET_TENTHS_MAX * 2,
                            valueLabel = lyricsOffsetLabel,
                            onValueChange = { tenths ->
                                LyricsOptions.setOffsetTenths(
                                    context,
                                    tenths - LYRICS_OFFSET_TENTHS_MAX,
                                )
                            },
                            onLongClick = { lyricsOffsetFineTuneOpen = true },
                            enabled = lyricsAvailable
                        )
                        LyricsLayoutSetting(
                            title = stringResource(R.string.lyrics_preview_layout),
                            description = stringResource(R.string.lyrics_preview_layout_desc),
                            current = LyricsOptions.previewAlignment,
                            enabled = lyricsAvailable,
                            onPick = { choice -> LyricsOptions.setPreviewAlignment(context, choice) },
                        )
                        LyricsLayoutSetting(
                            title = stringResource(R.string.lyrics_card_layout),
                            description = stringResource(R.string.lyrics_card_layout_desc),
                            current = LyricsOptions.cardAlignment,
                            enabled = lyricsAvailable,
                            onPick = { choice -> LyricsOptions.setCardAlignment(context, choice) },
                        )
                        if (lyricsProviderSheetOpen) {
                            LyricsProviderSheet(
                                activeStream = lyricsActiveStream,
                                onDismiss = { lyricsProviderSheetOpen = false }
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = lyricsAvailable) { lyricsProviderSheetOpen = true }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                                Text(
                                    text = stringResource(R.string.lyrics_source),
                                    style = EncoreTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Medium,
                                        color = if (lyricsAvailable) EncoreColors.TextPrimary
                                        else EncoreColors.TextSecondary
                                    )
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = stringResource(R.string.lyrics_source_desc),
                                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                                )
                            }
                            Text(
                                text = lyricsProviderOrder.firstOrNull()?.label.orEmpty(),
                                style = EncoreTheme.typography.bodySmallBold.copy(
                                    color = if (lyricsAvailable) EncoreColors.Green
                                    else EncoreColors.TextSecondary
                                )
                            )
                        }
                        LyricsLayoutSetting(
                            title = stringResource(R.string.lyrics_under_cover_layout),
                            description = stringResource(R.string.lyrics_under_cover_layout_desc),
                            current = LyricsOptions.underCoverAlignment,
                            enabled = lyricsAvailable,
                            onPick = { choice -> LyricsOptions.setUnderCoverAlignment(context, choice) },
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.lyrics_card),
                            subtitle = stringResource(R.string.lyrics_card_desc),
                            isChecked = lyricsCard,
                            enabled = lyricsAvailable,
                            onCheckedChange = { on ->
                                LyricsOptions.setCard(context, on)
                            }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.lyrics_next_up),
                            subtitle = stringResource(R.string.lyrics_next_up_desc),
                            isChecked = lyricsNextTrackPeek,
                            enabled = lyricsAvailable,
                            onCheckedChange = { on ->
                                LyricsOptions.setNextTrackPeek(context, on)
                            }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.lyrics_prioritize_word_synced),
                            subtitle = stringResource(R.string.lyrics_prioritize_word_synced_desc),
                            isChecked = lyricsPrioritizeWordSynced,
                            enabled = lyricsAvailable,
                            onCheckedChange = { on ->
                                LyricsOptions.setPrioritizeWordSynced(context, on)
                            }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.lyrics_translation),
                            subtitle = stringResource(R.string.lyrics_translation_desc),
                            isChecked = lyricsTranslationEnabled,
                            enabled = lyricsAvailable,
                            onCheckedChange = { on ->
                                LyricsOptions.setTranslationEnabled(context, on)
                            }
                        )
                        if (translationLanguageSheetOpen) {
                            TranslationLanguageSheet(
                                selectedCode = lyricsTranslationLanguage,
                                onLanguageSelected = { code ->
                                    LyricsOptions.setTranslationLanguage(context, code)
                                },
                                onDismiss = { translationLanguageSheetOpen = false }
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(
                                    enabled = lyricsAvailable && lyricsTranslationEnabled
                                ) { translationLanguageSheetOpen = true }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                                Text(
                                    text = stringResource(R.string.lyrics_translation_language),
                                    style = EncoreTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Medium,
                                        color = if (lyricsAvailable && lyricsTranslationEnabled) EncoreColors.TextPrimary
                                        else EncoreColors.TextSecondary
                                    )
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = stringResource(R.string.lyrics_translation_language_desc),
                                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                                )
                            }
                            Text(
                                text = translationLanguageLabel,
                                style = EncoreTheme.typography.bodySmallBold.copy(
                                    color = if (lyricsAvailable && lyricsTranslationEnabled) EncoreColors.Green
                                    else EncoreColors.TextSecondary
                                )
                            )
                        }
                        LyricsWordEffectSetting(
                            current = LyricsOptions.wordSyncEffect,
                            enabled = lyricsAvailable,
                            onPick = { choice -> LyricsOptions.setWordSyncEffect(context, choice) },
                        )
                    }
                    }

                    if (signedIn) {
                        item {
                            SettingsSectionHeader(title = stringResource(R.string.notifications))
                            SettingsToggleRow(
                                title = stringResource(R.string.startup_notice_enabled),
                                subtitle = stringResource(R.string.startup_notice_enabled_subtitle),
                                isChecked = switches.startupNotice,
                                enabled = !loading,
                                onCheckedChange = onToggleStartupNotice
                            )
                        }
                    }

                    item {
                        SettingsSectionHeader(title = stringResource(R.string.storage))
                        // The sweep hands itself to the playback service and
                        // a clean one ends in a relaunch, so the row needs no
                        // session and no live player behind it — it works the
                        // same signed out, mid-song or idle.
                        SettingsCategoryRow(
                            title = stringResource(R.string.clear_all_app_cache),
                            description = stringResource(R.string.clear_all_app_cache_subtitle),
                            onClick = { clearCacheSheetOpen = true }
                        )
                    }

                    if (signedIn) {
                        item {
                            SettingsSectionHeader(title = stringResource(R.string.videos_and_canvas))
                            Text(
                                text = stringResource(R.string.it_may_take_some_time_for_your_experience_to_upd),
                                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                            SettingsToggleRow(
                                title = stringResource(R.string.canvas),
                                subtitle = stringResource(R.string.short_looping_visuals_when_a_song_is_playing),
                                isChecked = switches.canvas,
                                enabled = !locks.canvas && !loading,
                                onCheckedChange = onToggleCanvas
                            )
                            SettingsToggleRow(
                                title = stringResource(R.string.music_videos),
                                subtitle = stringResource(R.string.when_off_music_videos_and_live_performances_play),
                                isChecked = switches.musicVideos,
                                enabled = !locks.musicVideos && !loading,
                                onCheckedChange = onToggleMusicVideos
                            )
                            SettingsToggleRow(
                                title = stringResource(R.string.other_videos),
                                subtitle = stringResource(R.string.video_podcasts_and_videos_from_creators_video_ad),
                                isChecked = switches.otherVideos,
                                enabled = !locks.otherVideos && !loading,
                                onCheckedChange = onToggleOtherVideos
                            )
                        }
                    }

                    // Profile visibility rides on the account's remote
                    // settings, exactly like Videos and canvas above: with no
                    // session there is nothing to read or flip, so the whole
                    // section hides on a signed-out install.
                    if (signedIn) {
                        item {
                            SettingsSectionHeader(title = stringResource(R.string.what_others_can_see_on_your_profile))
                            SettingsToggleRow(
                                title = stringResource(R.string.followers_and_following),
                                subtitle = stringResource(R.string.on_your_profile_people_can_see_who_s_following_y),
                                isChecked = switches.showFollows,
                                enabled = !loading,
                                onCheckedChange = onToggleShowFollows
                            )
                            SettingsToggleRow(
                                title = stringResource(R.string.public_playlists),
                                subtitle = stringResource(R.string.people_can_see_the_playlists_you_ve_added_to_you),
                                isChecked = switches.showPlaylists,
                                enabled = !loading,
                                onCheckedChange = onToggleShowPlaylists
                            )
                        }
                    }
                }
                if (target == 1) {

                    item {
                        SettingsSectionHeader(title = stringResource(R.string.app_icon))
                        Text(
                            text = stringResource(R.string.pick_the_launcher_icon_it_can_take_a_moment_for),
                            style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            SettingsIconOption(
                                label = stringResource(R.string.default_option),
                                iconRes = R.mipmap.ic_launcher_default,
                                selected = appIcon == "default",
                                onClick = {
                                    appIcon = "default"
                                    clientPrefs.edit().putString("appIcon", "default").apply()
                                    onAppIconChange("default")
                                }
                            )
                            SettingsIconOption(
                                label = stringResource(R.string.normal),
                                iconRes = R.mipmap.ic_launcher_normal,
                                selected = appIcon == "normal",
                                onClick = {
                                    appIcon = "normal"
                                    clientPrefs.edit().putString("appIcon", "normal").apply()
                                    onAppIconChange("normal")
                                }
                            )
                        }
                    }

                    item {
                        SettingsSectionHeader(title = stringResource(R.string.display))
                        SettingsSystemBarsRow(
                            mode = currentSystemBarsMode,
                            onCycleMode = {
                                val next = currentSystemBarsMode.next()
                                currentSystemBarsMode = next
                                clientPrefs.edit().putInt("systemBarsMode", next.raw).apply()
                                onSystemBarsModeChange(next)
                            }
                        )
                    }

                    // The home and player rows shape a shell that does not
                    // exist yet on a signed-out install: the login webview
                    // has no home to arrange and no player to button, so
                    // both sections wait for a session. The App icon and
                    // Display sections above still answer — they dress the
                    // launcher and the bars, not the shell.
                    if (signedIn) {
                    item {
                        SettingsSectionHeader(title = stringResource(R.string.personalization))
                        SettingsAmbientFpsRow(
                            cap = AmbientOptions.fpsCap,
                            onCycle = {
                                val current = AmbientOptions.FPS_CHOICES.indexOf(AmbientOptions.fpsCap)
                                val next = AmbientOptions.FPS_CHOICES[(current + 1).mod(AmbientOptions.FPS_CHOICES.size)]
                                AmbientOptions.setFpsCap(context, next)
                            }
                        )
                        // The home arrangement's entry: only the shell's own
                        // settings can offer it — the login-flow settings sit
                        // above a home screen that does not exist yet.
                        if (onArrangeHomeLayout != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onArrangeHomeLayout() }
                                    .padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                                    Text(
                                        text = stringResource(R.string.arrange_home_layout),
                                        style = EncoreTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Medium,
                                            color = EncoreColors.TextPrimary
                                        )
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = stringResource(R.string.arrange_home_layout_subtitle),
                                        style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                                    )
                                }
                                Icon(
                                    painter = painterResource(R.drawable.encore_icon_chevron_right_24),
                                    contentDescription = null,
                                    tint = EncoreColors.TextSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        // The section runs alphabetically, A-Z, like the
                        // other settings lists.
                        SettingsToggleRow(
                            title = stringResource(R.string.fullscreen_mesh_shimmer),
                            subtitle = stringResource(R.string.fullscreen_mesh_shimmer_subtitle),
                            isChecked = AmbientOptions.npvMeshShimmer,
                            enabled = true,
                            onCheckedChange = { on ->
                                AmbientOptions.setNpvMeshShimmer(context, on)
                            }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.hide_blocked_artists),
                            subtitle = stringResource(R.string.hide_blocked_artists_subtitle),
                            isChecked = com.quackify.compose.bans.ArtistBans.hideBlocked,
                            enabled = true,
                            onCheckedChange = { on ->
                                com.quackify.compose.bans.ArtistBans.setHideBlocked(context, on)
                            }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.hide_podcasts),
                            subtitle = stringResource(R.string.hide_podcasts_subtitle),
                            isChecked = com.quackify.compose.PodcastOptions.hidden,
                            enabled = true,
                            onCheckedChange = { on ->
                                com.quackify.compose.PodcastOptions.setHidden(context, on)
                            }
                        )
                        SettingsSliderRow(
                            title = stringResource(R.string.home_shortcuts),
                            subtitle = stringResource(R.string.home_shortcuts_subtitle),
                            value = homeShortcuts,
                            maxValue = HomeLayoutStore.MAX_SHORTCUTS,
                            valueLabel = if (homeShortcuts == 0) {
                                stringResource(R.string.home_shortcuts_off)
                            } else {
                                homeShortcuts.toString()
                            },
                            onValueChange = { count ->
                                homeShortcuts = count
                                HomeLayoutStore.setShortcutCount(context, count)
                            },
                            onLongClick = { homeShortcutsFineTuneOpen = true }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.home_greeting),
                            subtitle = stringResource(R.string.home_greeting_subtitle),
                            isChecked = homeGreeting,
                            enabled = true,
                            onCheckedChange = { on ->
                                homeGreeting = on
                                HomeLayoutStore.setGreetingVisible(context, on)
                            }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.idle_mode),
                            subtitle = stringResource(R.string.idle_mode_subtitle),
                            isChecked = PlayerViewOptions.idleMode,
                            enabled = true,
                            onCheckedChange = { on ->
                                PlayerViewOptions.setIdleMode(context, on)
                            }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.miniplayer_mesh_shimmer),
                            subtitle = stringResource(R.string.miniplayer_mesh_shimmer_subtitle),
                            isChecked = AmbientOptions.miniMeshShimmer,
                            enabled = true,
                            onCheckedChange = { on ->
                                AmbientOptions.setMiniMeshShimmer(context, on)
                            }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.pure_black_mode),
                            subtitle = stringResource(R.string.pure_black_mode_subtitle),
                            isChecked = ThemeOptions.pureBlack,
                            enabled = true,
                            onCheckedChange = { on ->
                                ThemeOptions.setPureBlack(context, on)
                            }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.tablet_fullscreen_ambience),
                            subtitle = stringResource(R.string.tablet_fullscreen_ambience_subtitle),
                            isChecked = AmbientOptions.tabletNpvAmbience,
                            enabled = true,
                            onCheckedChange = { on ->
                                AmbientOptions.setTabletNpvAmbience(context, on)
                            }
                        )
                    }
                    }
                    if (signedIn) {
                    item {
                        SettingsSectionHeader(title = stringResource(R.string.player_controls))
                        SettingsToggleRow(
                            title = stringResource(R.string.enable_android_auto),
                            subtitle = stringResource(R.string.enable_android_auto_desc),
                            isChecked = playerButtonsConfig.andAutoEnabled,
                            enabled = true,
                            onCheckedChange = { enabled ->
                                val updated = playerButtonsConfig.copy(andAutoEnabled = enabled)
                                playerButtonsConfig = updated
                                PlayerButtonsStore.save(context, updated)
                                val intent = Intent().setClassName(context.packageName, "com.quackify.app.PlaybackService")
                                    .setAction("com.quackify.app.REFRESH")
                                runSuspendCatching { context.startService(intent) }
                            }
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { playerButtonsSheetOpen = true }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                                Text(
                                    text = stringResource(R.string.notification_and_car_controls),
                                    style = EncoreTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Medium,
                                        color = EncoreColors.TextPrimary
                                    )
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = stringResource(R.string.notification_and_car_controls_desc),
                                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                                )
                            }
                            Icon(
                                painter = painterResource(R.drawable.encore_icon_chevron_right_24),
                                contentDescription = null,
                                tint = EncoreColors.TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        if (playerButtonsSheetOpen) {
                            PlayerButtonsConfigSheet(
                                initialConfig = playerButtonsConfig,
                                onSave = { updated ->
                                    playerButtonsConfig = updated
                                    PlayerButtonsStore.save(context, updated)
                                    val intent = Intent().setClassName(context.packageName, "com.quackify.app.PlaybackService")
                                        .setAction("com.quackify.app.REFRESH")
                                    runSuspendCatching { context.startService(intent) }
                                },
                                onDismiss = { playerButtonsSheetOpen = false }
                            )
                        }
                    }
                    }

                }
                if (target == 2) {
                    item {
                        SettingsSectionHeader(title = stringResource(R.string.about))
                        Text(
                            text = stringResource(R.string.quackify_is_a_native_android_music_client_built),
                            style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = stringResource(R.string.latest_version),
                                    style = EncoreTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                                )
                                Text(
                                    text = when {
                                        updateChecking -> "Checking\u2026"
                                        updateError != null -> stringResource(R.string.update_check_failed)
                                        updateVersion != null -> stringResource(R.string.update_available)
                                        updateChecked -> stringResource(R.string.up_to_date)
                                        else -> "\u2014"
                                    },
                                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                                )
                            }
                            Text(
                                text = stringResource(R.string.check),
                                style = EncoreTheme.typography.bodyMediumBold.copy(color = EncoreColors.Green),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .encoreCardSurface(RoundedCornerShape(10.dp))
                                    .clickable { onCheckUpdates() }
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                        SettingsInfoRow(
                            title = stringResource(R.string.version),
                            value = version,
                            modifier = Modifier.combinedClickable(
                                onClick = {
                                    if (!debugUnlocked) {
                                        versionTaps++
                                        if (versionTaps >= 5) {
                                            debugUnlocked = true
                                            clientPrefs.edit().putBoolean("debugUnlocked", true).apply()
                                            toastState?.show(debugUnlockedLabel)
                                        }
                                    }
                                },
                                onLongClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    if (clipboard != null) {
                                        clipboard.setPrimaryClip(ClipData.newPlainText("Version", version))
                                        toastState?.show(versionCopiedLabel)
                                    }
                                    if (debugUnlocked || debugLogging) disableDebug()
                                }
                            ),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AboutLinkButton(label = stringResource(R.string.github), iconRes = R.drawable.ic_github_24, url = GITHUB_URL)
                            AboutLinkButton(label = stringResource(R.string.discord), iconRes = R.drawable.ic_discord_24, url = DISCORD_URL)
                        }
                        Text(
                            text = stringResource(R.string.copyright),
                            style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }

                    item {
                        SettingsSectionHeader(title = stringResource(R.string.app_links))
                        // The door to the system's app-link verdicts wears the
                        // category look now — a card row here read as another
                        // kind of control than the Profile activity door it
                        // answers to on the neighbouring page.
                        SettingsCategoryRow(
                            title = stringResource(R.string.open_app_links),
                            description = stringResource(R.string.open_app_links_subtitle),
                            onClick = {
                                val appLinks = Intent(
                                    Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                                    Uri.parse("package:${context.packageName}")
                                )
                                val opened = runSuspendCatching { context.startActivity(appLinks) }.isSuccess
                                if (!opened) {
                                    runSuspendCatching {
                                        context.startActivity(
                                            Intent(
                                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.parse("package:${context.packageName}")
                                            )
                                        )
                                    }
                                }
                            }
                        )
                    }

                    // Profile activity posts the now-playing to a linked
                    // chat account; with no session there is nothing to
                    // post and nowhere to link, so the whole section waits
                    // for a login instead of showing one inert row.
                    if (signedIn) {
                    item {
                        SettingsSectionHeader(title = stringResource(R.string.listening_activity))
                        SettingsCategoryRow(
                            title = stringResource(R.string.discord_presence),
                            description = stringResource(R.string.share_what_you_re_listening_to_on_your),
                            onClick = { category = 4 },
                            enabled = signedIn
                        )
                    }
                    }

                    // Playback's rows only bite once the player exists: a
                    // signed-out install sits in the login webview, where
                    // nothing can play, cache, crossfade or resume, so the
                    // section stays with the session that will use it.
                    if (signedIn) {
                    item {
                        SettingsSectionHeader(title = stringResource(R.string.playback))
                        // The section runs alphabetically, A-Z, like the
                        // other lists in the app; the benchmark moved to
                        // the Debug category's Tools.
                        SettingsToggleRow(
                            title = stringResource(R.string.automix),
                            subtitle = stringResource(R.string.automix_subtitle),
                            isChecked = automix,
                            enabled = true,
                            badge = stringResource(R.string.beta),
                            badgeInfo = stringResource(R.string.automix_warning),
                            onCheckedChange = { on ->
                                automix = on
                                clientPrefs.edit().putBoolean("automix", on).apply()
                                refreshTransition()
                            }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.autoplay),
                            subtitle = stringResource(R.string.keep_playing_a_station_when_the_album_or_playlis),
                            isChecked = autoplayOnEnd,
                            enabled = true,
                            onCheckedChange = { on ->
                                autoplayOnEnd = on
                                clientPrefs.edit().putBoolean("autoplayOnEnd", on).apply()
                            }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.autoplay_on_startup),
                            subtitle = stringResource(R.string.when_you_open_the_app_the_loaded_track_starts_pl),
                            isChecked = autoplayOnStartup,
                            enabled = true,
                            onCheckedChange = { on ->
                                autoplayOnStartup = on
                                clientPrefs.edit().putBoolean("autoplayOnStartup", on).apply()
                            }
                        )
                        SettingsSliderRow(
                            title = stringResource(R.string.crossfade),
                            subtitle = stringResource(R.string.crossfade_subtitle),
                            value = crossfadeSeconds,
                            maxValue = 12,
                            valueLabel = if (crossfadeSeconds == 0) {
                                stringResource(R.string.crossfade_off)
                            } else {
                                stringResource(R.string.crossfade_seconds, crossfadeSeconds)
                            },
                            onValueChange = { seconds ->
                                crossfadeSeconds = seconds
                                clientPrefs.edit().putInt("crossfadeMs", seconds * 1000).apply()
                                refreshTransition()
                            },
                            onLongClick = { crossfadeFineTuneOpen = true }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.gapless_playback),
                            subtitle = stringResource(R.string.prepares_the_next_track_while_the_current_one_pl),
                            isChecked = gapless,
                            enabled = true,
                            badge = stringResource(R.string.beta),
                            badgeInfo = stringResource(R.string.gapless_warning),
                            onCheckedChange = { on ->
                                gapless = on
                                clientPrefs.edit().putBoolean("gaplessPlayback", on).apply()
                            }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.realtime_connect_sync),
                            subtitle = stringResource(R.string.realtime_connect_sync_subtitle),
                            isChecked = realtimeConnectSync,
                            enabled = true,
                            onCheckedChange = { on ->
                                realtimeConnectSync = on
                                clientPrefs.edit().putBoolean("realtimeConnectSync", on).apply()
                            }
                        )
                        BroadcastNameSetting(
                            current = broadcastNameMode,
                            customName = broadcastCustomName,
                            onPickDefault = {
                                broadcastNameMode = BroadcastNameMode.DEFAULT
                                Device.setBroadcastNameMode(context, BroadcastNameMode.DEFAULT)
                                onBroadcastNameChange()
                            },
                            onPickCustom = {
                                broadcastCustomDialogOpen = true
                            },
                            onPickModel = {
                                broadcastNameMode = BroadcastNameMode.MODEL
                                Device.setBroadcastNameMode(context, BroadcastNameMode.MODEL)
                                onBroadcastNameChange()
                            },
                        )
                        if (broadcastCustomDialogOpen) {
                            BroadcastCustomNameDialog(
                                initial = broadcastCustomName,
                                onDismiss = { broadcastCustomDialogOpen = false },
                                onSave = { entered ->
                                    val trimmed = entered.trim()
                                    broadcastCustomName = trimmed
                                    Device.setCustomBroadcastName(context, trimmed)
                                    val nextMode = if (trimmed.isNotBlank()) BroadcastNameMode.CUSTOM else BroadcastNameMode.DEFAULT
                                    broadcastNameMode = nextMode
                                    Device.setBroadcastNameMode(context, nextMode)
                                    broadcastCustomDialogOpen = false
                                    onBroadcastNameChange()
                                },
                            )
                        }
                        SettingsToggleRow(
                            title = stringResource(R.string.best_part_jump),
                            subtitle = stringResource(R.string.best_part_jump_desc),
                            isChecked = bestPartJump,
                            onCheckedChange = { on ->
                                bestPartJump = on
                                PlayerExtras.setHighlightJumpEnabled(context, on)
                            }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.pause_on_disconnect),
                            subtitle = stringResource(R.string.pause_when_the_bluetooth_usb_or_wired_audio),
                            isChecked = pauseOnDisconnect,
                            enabled = true,
                            onCheckedChange = { on ->
                                pauseOnDisconnect = on
                                clientPrefs.edit().putBoolean("pauseOnDisconnect", on).apply()
                            }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.resume_on_connect),
                            subtitle = stringResource(R.string.resume_when_a_bluetooth_audio_device_connect),
                            isChecked = resumeOnConnect,
                            enabled = true,
                            onCheckedChange = { on ->
                                resumeOnConnect = on
                                clientPrefs.edit().putBoolean("resumeOnConnect", on).apply()
                            }
                        )
                        SettingsToggleRow(
                            title = stringResource(R.string.resume_on_headphone_plug),
                            subtitle = stringResource(R.string.resume_when_wired_headphones_are_plugged_in),
                            isChecked = resumeOnHeadphone,
                            enabled = true,
                            onCheckedChange = { on ->
                                resumeOnHeadphone = on
                                clientPrefs.edit().putBoolean("resumeOnHeadphone", on).apply()
                            }
                        )
                        if (streamSourcesSheetOpen) {
                            StreamSourcesSheet(
                                orderedSources = streamSources,
                                lockedSource = streamSourcesLock,
                                onOrderSelected = { order ->
                                    streamSources = order
                                    StreamSources.save(context, order)
                                },
                                onLockSelected = { source ->
                                    when (source) {
                                        null -> {
                                            StreamSources.unlock(context)
                                            streamSourcesLock = null
                                            toastState?.show(
                                                context.getString(R.string.stream_source_unlocked_toast)
                                            )
                                        }
                                        else -> {
                                            StreamSources.lock(context, source)
                                            streamSourcesLock = source
                                            streamSources = StreamSources.order(context)
                                            toastState?.show(
                                                context.getString(
                                                    R.string.stream_source_locked_toast,
                                                    context.getString(
                                                        when (source) {
                                                            StreamSource.SPOTIFY -> R.string.stream_source_spotify
                                                            StreamSource.YT_MUSIC -> R.string.stream_source_ytmusic
                                                        }
                                                    )
                                                )
                                            )
                                        }
                                    }
                                },
                                onDismiss = { streamSourcesSheetOpen = false }
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { streamSourcesSheetOpen = true }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                                Text(
                                    text = stringResource(R.string.stream_sources),
                                    style = EncoreTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Medium,
                                        color = EncoreColors.TextPrimary
                                    )
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = stringResource(R.string.stream_sources_row_desc),
                                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                                )
                            }
                            Text(
                                text = streamSourcesLabel,
                                style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.Green)
                            )
                        }
                        // The alphabet's tail: Volume normalization sorts
                        // after Stream sources, and Target loudness stays its
                        // child — it only reads while the toggle is on.
                        SettingsToggleRow(
                            title = stringResource(R.string.volume_normalization),
                            subtitle = stringResource(R.string.volume_normalization_subtitle),
                            isChecked = loudnessNormalize,
                            enabled = true,
                            onCheckedChange = { on ->
                                loudnessNormalize = on
                                clientPrefs.edit().putBoolean("loudnessNormalizeEnabled", on).apply()
                                // The correction must leave the buffers it
                                // is already shaping the moment the switch
                                // flips, not at the next track.
                                refreshLoudness(false)
                            }
                        )
                        if (loudnessNormalize) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { loudnessTargetSheetOpen = true }
                                    .padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = stringResource(R.string.target_loudness),
                                        style = EncoreTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                                    )
                                    Text(
                                        text = stringResource(R.string.volume_normalization_target_subtitle),
                                        style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                                    )
                                }
                                Text(
                                    text = loudnessTargetLabel(loudnessTarget),
                                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                                )
                            }
                        }
                    }
                    }

                    // The cache only ever fills from streams a session opens,
                    // and a signed-out install sits in the login webview
                    // with nothing to cache: the whole section waits for a
                    // login, same deal as Playback above.
                    if (signedIn) {
                    item {
                        SettingsSectionHeader(title = stringResource(R.string.song_caching))
                        if (songCacheLimitMb > 0) {
                            SettingsSliderRow(
                                title = stringResource(R.string.song_cache_limit),
                                subtitle = stringResource(R.string.song_cache_limit_desc),
                                value = songCacheLimitMb,
                                maxValue = 4096,
                                minValue = 1,
                                valueLabel = "${songCacheLimitMb} MB",
                                onValueChange = { mb ->
                                    songCacheLimitMb = mb
                                    SongCache.setLimitMb(context, mb)
                                },
                                onLongClick = { cacheFineTuneOpen = true }
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        songCacheEntries = SongCache.entries(context)
                                        songCacheSheetOpen = true
                                    }
                                    .padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                                    Text(
                                        text = stringResource(R.string.cached_songs),
                                        style = EncoreTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Medium,
                                            color = EncoreColors.TextPrimary
                                        )
                                    )
                                }
                                Text(
                                    text = songCacheSizeLabel,
                                    style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.Green)
                                )
                            }
                        }
                        SettingsToggleRow(
                            title = stringResource(R.string.song_caching),
                            subtitle = stringResource(R.string.song_caching_desc),
                            isChecked = songCacheLimitMb > 0,
                            enabled = true,
                            onCheckedChange = { on ->
                                songCacheLimitMb = if (on) 512 else 0
                                if (on) {
                                    SongCache.setLimitMb(context, 512)
                                } else {
                                    scope.launch {
                                        withContext(Dispatchers.IO) { SongCache.setLimitMb(context, 0) }
                                    }
                                }
                            }
                        )
                    }
                    }

                    // The fine-tune sheets used to live in an item here, in
                    // the More category: a long-press in General or
                    // Personalization flipped the state, but nothing was
                    // composed to answer it until the user wandered into More
                    // and scrolled this item into view. They are hoisted to
                    // the screen root now (see below), where they answer the
                    // press whatever category is open.
                    item {
                        if (songCacheSheetOpen) {
                            CachedSongsSheet(
                                entries = songCacheEntries,
                                context = context,
                                toastState = toastState,
                                // The sheet only ever shrinks the cache — the
                                // tick lands the new footprint on the label
                                // as the sheet closes.
                                onDismiss = {
                                    songCacheSheetOpen = false
                                    songCacheSizeTick++
                                }
                            )
                        }
                    }
                }

                if (target == 4) {
                    item {
                        PresenceSettingsPane(
                            onLinkAccount = { presenceLoginOpen = true },
                            playbackState = playbackState,
                            progressState = progressState,
                            toastState = toastState,
                        )
                    }
                }

                if (target == 3) {
                    item {
                        SettingsSectionHeader(title = stringResource(R.string.logging))
                        SettingsToggleRow(
                            title = stringResource(R.string.log_debug_infos),
                            subtitle = stringResource(R.string.log_debug_infos_subtitle),
                            isChecked = debugLogging,
                            enabled = true,
                            onCheckedChange = { on ->
                                debugLogging = on
                                clientPrefs.edit().putBoolean("debugLogging", on).apply()
                                Logs.floor = if (on) Logs.Level.DEBUG else Logs.Level.INFO
                                if (on) {
                                    val logger = Logs.of(Logs.Module.MAIN)
                                    DeviceInfo.collect(context).lines().forEach { logger.i(it) }
                                }
                            }
                        )
                    }
                    item {
                        SettingsSectionHeader(title = stringResource(R.string.tools))
                        // The tools run alphabetically, A-Z, like the other
                        // settings lists, with the two sp_dc account doors
                        // pinned to the bottom of the section.
                        val customSpDcLength = remember(spDcRevision) {
                            EncoreAuth.customSpDcLength(context)
                        }
                        // The forced connect glyph wears the layout picker's own
                        // dress: the value on the right names the shape every
                        // connect surface answers with, and a tap walks the set,
                        // Automatically first.
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    val entries = DeviceIconOptions.Force.entries
                                    val next = entries[(entries.indexOf(deviceIconForce) + 1) % entries.size]
                                    deviceIconForce = next
                                    DeviceIconOptions.setForce(context, next)
                                }
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 16.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.force_device_icons),
                                    style = EncoreTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Medium,
                                        color = EncoreColors.TextPrimary
                                    )
                                )
                                Text(
                                    text = stringResource(R.string.force_device_icons_subtitle),
                                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                                )
                            }
                            Text(
                                text = when (deviceIconForce) {
                                    DeviceIconOptions.Force.AUTO -> stringResource(R.string.layout_automatically)
                                    DeviceIconOptions.Force.PHONE -> stringResource(R.string.layout_phone)
                                    DeviceIconOptions.Force.TABLET -> stringResource(R.string.layout_tablet)
                                    DeviceIconOptions.Force.COMPUTER -> stringResource(R.string.device_icon_computer)
                                    DeviceIconOptions.Force.TV -> stringResource(R.string.device_icon_tv)
                                    DeviceIconOptions.Force.SPEAKER -> stringResource(R.string.device_icon_speaker)
                                    DeviceIconOptions.Force.CAST -> stringResource(R.string.device_icon_chromecast)
                                    DeviceIconOptions.Force.CAR -> stringResource(R.string.device_icon_car)
                                    DeviceIconOptions.Force.HEADPHONES -> stringResource(R.string.device_icon_headphones)
                                },
                                style = EncoreTheme.typography.bodyMediumBold.copy(color = EncoreColors.Green)
                            )
                        }
                        // The layout picker wears the category look too, but
                        // answers with the current value where its neighbours
                        // carry a chevron.
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    val next = PlayerViewOptions.FullscreenLayout.entries
                                        .let { it[(it.indexOf(fullscreenLayout) + 1) % it.size] }
                                    fullscreenLayout = next
                                    PlayerViewOptions.setFullscreenLayout(context, next)
                                }
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 16.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.fullscreen_player_layout),
                                    style = EncoreTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Medium,
                                        color = EncoreColors.TextPrimary
                                    )
                                )
                                Text(
                                    text = stringResource(R.string.fullscreen_player_layout_subtitle),
                                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                                )
                            }
                            Text(
                                text = when (fullscreenLayout) {
                                    PlayerViewOptions.FullscreenLayout.AUTO -> stringResource(R.string.layout_automatically)
                                    PlayerViewOptions.FullscreenLayout.TABLET -> stringResource(R.string.layout_tablet)
                                    PlayerViewOptions.FullscreenLayout.PHONE -> stringResource(R.string.layout_phone)
                                },
                                style = EncoreTheme.typography.bodyMediumBold.copy(color = EncoreColors.Green)
                            )
                        }
                        SettingsCategoryRow(
                            title = stringResource(R.string.open_logcat),
                            description = stringResource(R.string.open_logcat_subtitle),
                            onClick = { onOpenLogcat() }
                        )
                        // The benchmark is a one-shot: the tap arms it and
                        // restarts the app itself, so the fixture decodes
                        // through the player's own startup on the very next
                        // boot — the old arm-then-restart-yourself dance is
                        // gone, and the row is a plain button because there
                        // is nothing left to keep switched on.
                        if (debuggable) {
                            SettingsCategoryRow(
                                title = stringResource(R.string.automix_benchmark),
                                description = stringResource(R.string.automix_benchmark_subtitle),
                                onClick = {
                                    runSuspendCatching {
                                        automixPrefs.edit().putBoolean("automix.benchmark", true).apply()
                                    }
                                    val launch = context.packageManager
                                        .getLaunchIntentForPackage(context.packageName)
                                        ?.apply {
                                            addFlags(
                                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                                    Intent.FLAG_ACTIVITY_CLEAR_TASK
                                            )
                                        }
                                    if (launch != null) {
                                        runSuspendCatching { context.startActivity(launch) }
                                    }
                                    Runtime.getRuntime().exit(0)
                                }
                            )
                        }
                        SettingsCategoryRow(
                            title = stringResource(R.string.debug_spdc_preview),
                            description = stringResource(R.string.debug_spdc_preview_subtitle),
                            onClick = {
                                runSuspendCatching {
                                    context.startActivity(
                                        Intent(TestSpDcInvalidAction)
                                            .setPackage(context.packageName)
                                    )
                                }
                            }
                        )
                        // The notice preview rehearses a popup whose rows are
                        // the account's own feed: with no session there is no
                        // feed to sample, so the row stays visible but grey
                        // and inert until a login exists — same deal as the
                        // signed-out Log out row in General.
                        SettingsCategoryRow(
                            title = stringResource(R.string.debug_notice_preview),
                            description = stringResource(R.string.debug_notice_preview_subtitle),
                            onClick = { setNoticePreview(true) },
                            enabled = signedIn
                        )
                        // The update announcement is a whole activity now,
                        // so the only way to see every state of its design
                        // is to open it with sample data: the page answers
                        // this action with a fake release and a simulated
                        // download and install.
                        SettingsCategoryRow(
                            title = stringResource(R.string.debug_update_preview),
                            description = stringResource(R.string.debug_update_preview_subtitle),
                            onClick = {
                                runSuspendCatching {
                                    context.startActivity(
                                        Intent(TestUpdateAction)
                                            .setPackage(context.packageName)
                                    )
                                }
                            }
                        )
                        // When a custom sp_dc is installed the subtitle says
                        // so — with the cookie's length in bytes, never its
                        // value — so the debug door keeps reminding the
                        // tinkerer what session they are actually running on.
                        SettingsCategoryRow(
                            title = stringResource(R.string.sign_in_with_sp_dc),
                            description = if (customSpDcLength > 0) {
                                stringResource(R.string.sp_dc_installed_subtitle, customSpDcLength)
                            } else {
                                stringResource(R.string.sign_in_with_sp_dc_subtitle)
                            },
                            descriptionColor = if (customSpDcLength > 0) {
                                EncoreColors.Green
                            } else {
                                null
                            },
                            onClick = { spDcDialogOpen = true }
                        )
                        // The door reads as destructive only while it can
                        // actually hand something over: the title stays red
                        // on an exportable session and the whole row greys
                        // out and goes inert otherwise.
                        SettingsCategoryRow(
                            title = stringResource(R.string.export_my_sp_dc),
                            description = stringResource(R.string.export_my_sp_dc_subtitle),
                            onClick = { spDcExportWarnOpen = true },
                            enabled = spDcExportable,
                            titleColor = if (spDcExportable) EncoreColors.Error else null
                        )
                    }
                }

                if (target == 5) {
                    item {
                        lastFmSection?.invoke()
                    }
                }
            }
        }
    }

    // The fine-tune sheets live at the screen root, not inside any category:
    // a long-press on a slider row opens them from whichever category the row
    // lives in, and a sheet already waiting stays up while the user backs out
    // to the category list.
    if (lyricsOffsetFineTuneOpen) {
        FineTuneSliderSheet(
            title = stringResource(R.string.lyrics_offset),
            subtitle = stringResource(R.string.fine_tune_subtitle),
            value = lyricsOffsetTenths,
            minValue = 0,
            maxValue = LYRICS_OFFSET_TENTHS_MAX * 2,
            step = 1,
            formatValue = { tenths ->
                val seconds = (tenths - LYRICS_OFFSET_TENTHS_MAX) / 10f
                context.getString(R.string.lyrics_offset_value, seconds)
            },
            onValueChange = { tenths ->
                LyricsOptions.setOffsetTenths(
                    context,
                    tenths - LYRICS_OFFSET_TENTHS_MAX,
                )
            },
            onReset = {
                LyricsOptions.setOffsetTenths(context, 0)
            },
            onDismiss = { lyricsOffsetFineTuneOpen = false },
        )
    }
    if (homeShortcutsFineTuneOpen) {
        FineTuneSliderSheet(
            title = stringResource(R.string.home_shortcuts),
            subtitle = stringResource(R.string.fine_tune_subtitle),
            value = homeShortcuts,
            minValue = 0,
            maxValue = HomeLayoutStore.MAX_SHORTCUTS,
            step = 1,
            formatValue = { count ->
                if (count == 0) context.getString(R.string.home_shortcuts_off)
                else count.toString()
            },
            onValueChange = { count ->
                homeShortcuts = count
                HomeLayoutStore.setShortcutCount(context, count)
            },
            onReset = {
                homeShortcuts = HomeLayoutStore.DEFAULT_SHORTCUTS
                HomeLayoutStore.setShortcutCount(
                    context,
                    HomeLayoutStore.DEFAULT_SHORTCUTS,
                )
            },
            onDismiss = { homeShortcutsFineTuneOpen = false },
        )
    }
    if (cacheFineTuneOpen) {
        FineTuneSliderSheet(
            title = stringResource(R.string.song_cache_limit),
            subtitle = stringResource(R.string.fine_tune_subtitle),
            value = songCacheLimitMb,
            minValue = 128,
            maxValue = 4096,
            step = 64,
            formatValue = { mb -> "$mb MB" },
            onValueChange = { mb ->
                songCacheLimitMb = mb
                SongCache.setLimitMb(context, mb)
            },
            onReset = {
                songCacheLimitMb = 512
                SongCache.setLimitMb(context, 512)
            },
            onDismiss = { cacheFineTuneOpen = false },
        )
    }
    if (crossfadeFineTuneOpen) {
        FineTuneSliderSheet(
            title = stringResource(R.string.crossfade),
            subtitle = stringResource(R.string.fine_tune_subtitle),
            value = crossfadeSeconds,
            minValue = 0,
            maxValue = 12,
            step = 1,
            formatValue = { seconds ->
                if (seconds == 0) context.getString(R.string.crossfade_off)
                else context.getString(R.string.crossfade_seconds, seconds)
            },
            onValueChange = { seconds ->
                crossfadeSeconds = seconds
                clientPrefs.edit().putInt("crossfadeMs", seconds * 1000).apply()
                refreshTransition()
            },
            onReset = {
                crossfadeSeconds = 0
                clientPrefs.edit().putInt("crossfadeMs", 0).apply()
                refreshTransition()
            },
            onDismiss = { crossfadeFineTuneOpen = false },
        )
    }

    if (loudnessTargetSheetOpen) {
        LoudnessTargetSheet(
            current = loudnessTarget,
            onPick = { lufs ->
                loudnessTarget = lufs
                clientPrefs.edit().putString("loudnessTargetLufs", lufs.toString()).apply()
                refreshLoudness(true)
                loudnessTargetSheetOpen = false
            },
            onDismiss = { loudnessTargetSheetOpen = false },
        )
    }

    if (clearCacheSheetOpen) {
        ClearAllCacheSheet(
            onConfirm = {
                clearCacheSheetOpen = false
                runSuspendCatching {
                    context.startService(
                        Intent("com.quackify.app.CLEAR_APP_CACHE")
                            .setPackage(context.packageName)
                    )
                }
            },
            onDismiss = { clearCacheSheetOpen = false },
        )
    }

    if (logoutConfirmOpen) {
        DeleteConfirmDialog(
            title = stringResource(R.string.logout_confirm_title),
            message = stringResource(R.string.logout_confirm_message),
            confirmLabel = stringResource(R.string.log_out),
            onConfirm = onLogout,
            onDismiss = { logoutConfirmOpen = false }
        )
    }

    SpDcSignInDialog(
        isOpen = spDcDialogOpen,
        initialSpDc = activeSpDc,
        onRemove = {
            spDcDialogOpen = false
            EncoreAuth.removeCustomSpDc(context)
            restartApp(context)
        },
        onConfirm = { value ->
            spDcDialogOpen = false
            val spDc = value.trim().removePrefix("sp_dc=").substringBefore(";").trim()
            if (spDc.isNotBlank()) {
                scope.launch {
                    when (val outcome = EncoreAuth.fetchSpDcOutcome(context, spDc)) {
                        is EncoreAuth.SpDcOutcome.Ok -> {
                            val cookies = JSONObject()
                                .put("https://open.spotify.com", "sp_dc=$spDc")
                                .toString()
                            EncoreAuth.saveLogin(context, cookies, outcome.account, customSpDc = true)
                            Toast.makeText(
                                context,
                                context.getString(R.string.sp_dc_signed_in, outcome.account.name),
                                Toast.LENGTH_SHORT
                            ).show()
                            onSpDcSignedIn()
                            spDcRevision++
                            restartApp(context)
                        }
                        // The server could not be reached to vouch for the
                        // cookie, so the user decides: keep it and let the
                        // profile fill in later, or drop it and try again
                        // once the network is back.
                        EncoreAuth.SpDcOutcome.FetchFailed -> spDcUnchecked = spDc
                        EncoreAuth.SpDcOutcome.Rejected ->
                            Toast.makeText(context, R.string.sp_dc_rejected, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        },
        onDismiss = { spDcDialogOpen = false }
    )

    SpDcExportWarnDialog(
        isOpen = spDcExportWarnOpen,
        onConfirm = {
            spDcExportWarnOpen = false
            val spDc = EncoreAuth.spDc(context)
            if (spDc.isBlank()) {
                toastState?.show(spDcExportUnavailableLabel)
                return@SpDcExportWarnDialog
            }
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val copied = clipboard?.let {
                runSuspendCatching {
                    it.setPrimaryClip(ClipData.newPlainText("sp_dc", "sp_dc=$spDc"))
                }.isSuccess
            } == true
            if (copied) {
                toastState?.show(spDcExportedLabel)
            } else {
                toastState?.show(spDcExportFailedLabel)
            }
        },
        onDismiss = { spDcExportWarnOpen = false }
    )

    SpDcUncheckedConfirmDialog(
        spDc = spDcUnchecked,
        onConfirm = {
            val spDc = spDcUnchecked
                ?.trim()
                ?.removePrefix("sp_dc=")
                ?.trim()
            spDcUnchecked = null
            if (spDc.isNullOrBlank()) return@SpDcUncheckedConfirmDialog
            scope.launch {
                val cookies = JSONObject()
                    .put("https://open.spotify.com", "sp_dc=$spDc")
                    .toString()
                // The profile endpoints never answered, so there is nothing
                // to show yet; the account resolves and persists itself the
                // first time the app talks to Spotify with this session.
                EncoreAuth.saveLogin(
                    context,
                    cookies,
                    EncoreAuth.Account(name = context.getString(R.string.sp_dc_pending_name)),
                    customSpDc = true
                )
                Toast.makeText(context, R.string.sp_dc_signed_in_unchecked, Toast.LENGTH_SHORT).show()
                onSpDcSignedIn()
                spDcRevision++
                restartApp(context)
            }
        },
        onDismiss = { spDcUnchecked = null }
    )

    if (presenceLoginOpen) {
        // A full-screen window, not an in-place swap: the sign-in page has
        // to own the whole display (no nav bar, no mini player behind it)
        // both because passkey sheets inside an embedded view refuse to
        // finish, and because a login page floating above the app's own
        // chrome reads as a mistake.
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { presenceLoginOpen = false },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
            ),
        ) {
            com.quackify.compose.screens.PresenceLoginScreen(
                onLinked = { token ->
                    presenceLoginOpen = false
                    val app = context.applicationContext
                    com.quackify.backend.connect.presence.RichPresenceLink.retarget(app, token)
                    // Stored now; the pane behind this dialog watches the
                    // store, so the account row appears the moment it lands.
                    com.quackify.backend.connect.presence.PresenceLinkStore.save(
                        app, token, "", null
                    )
                },
                onClose = { presenceLoginOpen = false }
            )
        }
    }
}

private const val APP_RESTART_DELAY_MS = 400L
// The outgoing category page fades out over a much shorter window than the
// incoming one takes to slide in: it stops composing and redrawing sooner,
// which is most of the win on the way back from a heavy page like General.
private const val SUBPAGE_EXIT_FADE_MS = 90

/** The debug door swaps the whole session, so only a cold process start
 *  guarantees every in-memory hold (token memos, caches, the player) picks
 *  the new one up. The launch intent is registered with the system before
 *  the process dies, so the app comes straight back up on the new session. */
private fun restartApp(context: Context) {
    Handler(Looper.getMainLooper()).postDelayed({
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        if (intent == null) {
            (context as? Activity)?.recreate()
            return@postDelayed
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        Runtime.getRuntime().exit(0)
    }, APP_RESTART_DELAY_MS)
}

/**
 * The sp_dc could not be verified because the check itself failed — offline,
 * timeout, server hiccup. Presented in the same cinematic language as the
 * sp_dc entry dialog it follows: the gradient canvas, the centered message,
 * and two pill buttons — "keep it anyway" in the signature green, cancel
 * quiet in white. The cookie is only as good as the user's confidence, so
 * the choice belongs to them, not to a silent failure toast.
 */
@Composable
private fun SpDcUncheckedConfirmDialog(
    spDc: String?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    if (spDc.isNullOrBlank()) return
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF5A5A5A),
                            Color(0xFF242424),
                            Color(0xFF121212)
                        )
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {} // block outside clicks
                    ),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.sp_dc_check_failed_title),
                    style = EncoreTheme.typography.titleLarge.copy(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    ),
                    modifier = Modifier.padding(horizontal = 16.dp)
                )

                Spacer(modifier = Modifier.height(24.dp))

                Text(
                    text = stringResource(R.string.sp_dc_check_failed_body),
                    style = EncoreTheme.typography.bodyMedium.copy(
                        color = Color.White.copy(alpha = 0.75f),
                        textAlign = TextAlign.Center,
                        lineHeight = 22.sp
                    ),
                    modifier = Modifier.padding(horizontal = 16.dp)
                )

                Spacer(modifier = Modifier.height(48.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 28.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.cancel),
                            style = EncoreTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                fontSize = 14.sp
                            )
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .background(EncoreColors.Green)
                            .clickable(onClick = onConfirm)
                            .padding(horizontal = 32.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.sp_dc_keep_anyway),
                            style = EncoreTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = Color.Black,
                                fontSize = 14.sp
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpDcSignInDialog(
    isOpen: Boolean,
    initialSpDc: String,
    onRemove: () -> Unit,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    if (!isOpen) return

    var textFieldValue by remember(initialSpDc) {
        mutableStateOf(
            TextFieldValue(
                text = initialSpDc,
                selection = TextRange(0, initialSpDc.length)
            )
        )
    }

    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(150)
        focusRequester.requestFocus()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF5A5A5A),
                            Color(0xFF242424),
                            Color(0xFF121212)
                        )
                    )
                )
                .imePadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    ),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.sign_in_with_sp_dc),
                    style = EncoreTheme.typography.titleLarge.copy(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    ),
                    modifier = Modifier.padding(horizontal = 16.dp)
                )

                Spacer(modifier = Modifier.height(40.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    BasicTextField(
                        value = textFieldValue,
                        onValueChange = { textFieldValue = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                        textStyle = EncoreTheme.typography.bodyMedium.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        ),
                        singleLine = true,
                        cursorBrush = SolidColor(Color.White),
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                val trimmed = textFieldValue.text.trim()
                                if (trimmed.isNotBlank()) {
                                    onConfirm(trimmed)
                                }
                            }
                        )
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(Color.White.copy(alpha = 0.45f))
                    )
                }

                Spacer(modifier = Modifier.height(48.dp))

                val canConfirm = textFieldValue.text.trim().isNotBlank()

                if (initialSpDc.isNotBlank()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SpDcDialogPill(
                                label = stringResource(R.string.cancel),
                                background = Color.Transparent,
                                contentColor = Color.White,
                                onClick = onDismiss
                            )
                            SpDcDialogPill(
                                label = stringResource(R.string.remove_custom_sp_dc),
                                background = EncoreColors.Error,
                                contentColor = Color.White,
                                onClick = onRemove
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        SpDcDialogPill(
                            label = stringResource(R.string.sign_in),
                            background = if (canConfirm) EncoreColors.Green else EncoreColors.Green.copy(alpha = 0.4f),
                            contentColor = Color.Black,
                            enabled = canConfirm,
                            onClick = { onConfirm(textFieldValue.text.trim()) }
                        )
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SpDcDialogPill(
                            label = stringResource(R.string.cancel),
                            background = Color.Transparent,
                            contentColor = Color.White,
                            onClick = onDismiss
                        )
                        SpDcDialogPill(
                            label = stringResource(R.string.sign_in),
                            background = if (canConfirm) EncoreColors.Green else EncoreColors.Green.copy(alpha = 0.4f),
                            contentColor = Color.Black,
                            enabled = canConfirm,
                            onClick = { onConfirm(textFieldValue.text.trim()) }
                        )
                    }
                }
            }
        }
    }
}

/**
 * The gate before the clipboard ever sees the sp_dc: the sp_dc door's
 * cinematic canvas, but lit in the app's error red with the account lock
 * at its head. The cookie is the account's key, so the pill it guards is
 * the one place the app asks the user to accept a risk it cannot undo.
 */
@Composable
private fun SpDcExportWarnDialog(
    isOpen: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!isOpen) return
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF5A2020),
                            Color(0xFF241212),
                            Color(0xFF121212)
                        )
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {} // block outside clicks
                    ),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    painter = painterResource(R.drawable.encore_icon_locked_24),
                    contentDescription = null,
                    tint = EncoreColors.Error,
                    modifier = Modifier.size(32.dp)
                )
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = stringResource(R.string.sp_dc_export_title),
                    style = EncoreTheme.typography.titleLarge.copy(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    ),
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = stringResource(R.string.sp_dc_export_body),
                    style = EncoreTheme.typography.bodyMedium.copy(
                        color = Color.White.copy(alpha = 0.75f),
                        textAlign = TextAlign.Center,
                        lineHeight = 22.sp
                    ),
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(modifier = Modifier.height(48.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SpDcDialogPill(
                        label = stringResource(R.string.cancel),
                        background = Color.Transparent,
                        contentColor = Color.White,
                        onClick = onDismiss
                    )
                    SpDcDialogPill(
                        label = stringResource(R.string.sp_dc_export_confirm),
                        background = EncoreColors.Error,
                        contentColor = Color.White,
                        onClick = onConfirm
                    )
                }
            }
        }
    }
}

@Composable
private fun SpDcDialogPill(
    label: String,
    background: Color,
    contentColor: Color,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(24.dp))
            .background(background)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 28.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = EncoreTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Bold,
                color = if (enabled) contentColor else contentColor.copy(alpha = 0.6f),
                fontSize = 14.sp
            )
        )
    }
}

private const val GITHUB_URL = "https://github.com/CHEZ0K/chezokfi"
private const val DISCORD_URL = "https://discord.gg/NNXDGZEDFs"

@Composable
private fun AboutLinkButton(label: String, iconRes: Int, url: String) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .encoreCardSurface(RoundedCornerShape(10.dp))
            .clickable {
                runSuspendCatching {
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                }
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = label,
            modifier = Modifier.size(18.dp),
            tint = EncoreColors.TextPrimary
        )
        Text(
            text = label,
            style = EncoreTheme.typography.bodyMediumBold
        )
    }
}

@Composable
private fun ProfileSummary(account: EncoreAuth.Account?) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .encoreCardSurface(CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = account?.name?.trim()?.firstOrNull()?.uppercase() ?: "?",
                style = EncoreTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    color = EncoreColors.TextPrimary
                )
            )
            val avatar = account?.imageUrl.orEmpty()
            if (avatar.isNotBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(avatar)
                        .crossfade(true)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = account?.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.not_signed_in),
                style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
            val detail = account?.email?.takeIf { it.isNotBlank() }
                ?: account?.product?.replaceFirstChar { it.uppercase() }.orEmpty()
            if (detail.isNotBlank()) {
                Text(
                    text = detail,
                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                )
            }
        }
    }

}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = EncoreTheme.typography.titleMedium.copy(
            fontWeight = FontWeight.Bold,
            color = Color.White
        ),
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSliderRow(
    title: String,
    subtitle: String,
    value: Int,
    maxValue: Int,
    minValue: Int = 0,
    valueLabel: String,
    onValueChange: (Int) -> Unit,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .then(
                if (onLongClick == null) Modifier
                else Modifier.combinedClickable(
                    enabled = enabled,
                    onClick = {},
                    onLongClick = onLongClick,
                )
            )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Medium,
                    color = if (enabled) EncoreColors.TextPrimary
                    else EncoreColors.TextSecondary.copy(alpha = 0.5f)
                )
            )
            Text(
                text = valueLabel,
                style = EncoreTheme.typography.bodyMedium.copy(
                    color = if (enabled) EncoreColors.TextSecondary
                    else EncoreColors.TextSecondary.copy(alpha = 0.5f)
                )
            )
        }
        if (subtitle.isNotBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = EncoreTheme.typography.bodySmall.copy(
                    color = if (enabled) EncoreColors.TextSecondary
                    else EncoreColors.TextSecondary.copy(alpha = 0.5f)
                )
            )
        }
        val sliderState = rememberSliderState(
            value = value.toFloat(),
            steps = maxValue - minValue - 1,
            trackRange = minValue.toFloat()..maxValue.toFloat()
        )
        // The state owns the thumb position; when the value is rewritten
        // from outside (prefs reset, another screen changing it) the state
        // is nudged back in sync.
        LaunchedEffect(value) {
            sliderState.value = value.toFloat()
        }
        // The slider stays live even when a fine-tune sheet is attached: a
        // drag on the track still changes the value directly, and the hold
        // that opens the sheet is claimed from the row's text instead — the
        // slider consumes whatever lands on the track itself.
        Slider(
            state = sliderState,
            enabled = enabled,
            onValueChange = { onValueChange(it.roundToInt().coerceIn(minValue, maxValue)) },
            colors = SliderDefaults.colors(
                thumbColor = if (enabled) EncoreColors.Green else EncoreColors.TextSecondary,
                activeTrackColor = if (enabled) EncoreColors.Green else EncoreColors.TextSecondary,
                inactiveTrackColor = EncoreColors.Card
            )
        )
    }
}

@Composable
private fun SettingsAmbientFpsRow(
    cap: Int,
    onCycle: () -> Unit
) {
    val value = if (cap == AmbientOptions.FPS_DISPLAY) {
        stringResource(R.string.ambient_fps_match_display)
    } else {
        cap.toString()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onCycle)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 16.dp)
        ) {
            Text(
                text = stringResource(R.string.ambient_frame_rate),
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Medium,
                    color = EncoreColors.TextPrimary
                )
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.ambient_frame_rate_subtitle),
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
            )
        }
        Text(
            text = value,
            style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary)
        )
    }
}

@Composable
private fun SettingsSystemBarsRow(
    mode: SystemBarsMode,
    onCycleMode: () -> Unit
) {
    val subtitle = when (mode) {
        SystemBarsMode.BOTH -> stringResource(R.string.system_bars_desc_both)
        SystemBarsMode.STATUS_BAR_ONLY -> stringResource(R.string.system_bars_desc_status)
        SystemBarsMode.NAV_BAR_ONLY -> stringResource(R.string.system_bars_desc_nav)
        SystemBarsMode.NONE -> stringResource(R.string.system_bars_desc_none)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onCycleMode)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 16.dp)
        ) {
            Text(
                text = stringResource(R.string.system_bars),
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Medium,
                    color = EncoreColors.TextPrimary
                )
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
            )
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(onClick = onCycleMode),
            contentAlignment = Alignment.Center
        ) {
            SystemBarsIcon(mode = mode)
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    isChecked: Boolean,
    enabled: Boolean = true,
    badge: String = "",
    badgeInfo: String = "",
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium,
                        color = if (enabled) EncoreColors.TextPrimary else EncoreColors.TextSecondary
                    )
                )
                if (badge.isNotBlank() && badgeInfo.isNotBlank()) {
                    Spacer(modifier = Modifier.width(8.dp))
                    SettingsBadge(text = badge, info = badgeInfo)
                }
            }
            if (subtitle.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                )
            }
        }
        Switch(
            checked = isChecked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = EncoreColors.Green,
                uncheckedThumbColor = EncoreColors.TextSecondary,
                uncheckedTrackColor = EncoreColors.Card
            )
        )
    }
}

@Composable
private fun SettingsBadge(text: String, info: String) {
    var open by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        delay(4500)
        open = false
    }
    Box {
        Text(
            text = text,
            style = EncoreTheme.typography.marginal.copy(
                fontSize = 9.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
                color = EncoreColors.PureBlack
            ),
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(EncoreColors.Beta)
                .clickable { open = !open }
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
        if (open) {
            Popup(
                alignment = Alignment.TopStart,
                offset = IntOffset(-10, 24),
                onDismissRequest = { open = false }
            ) {
                val arrowHeight = with(density) { 7.dp.toPx() }
                val arrowWidth = with(density) { 14.dp.toPx() }
                val arrowColor = EncoreColors.CardElevated.copy(alpha = 0.94f)
                Column {
                    Canvas(
                        modifier = Modifier
                            .padding(start = with(density) { 14.dp })
                            .size(width = 14.dp, height = 7.dp)
                    ) {
                        val path = Path().apply {
                            moveTo(0f, arrowHeight)
                            lineTo(arrowWidth / 2f, 0f)
                            lineTo(arrowWidth, arrowHeight)
                            close()
                        }
                        drawPath(path, arrowColor)
                    }
                    Text(
                        text = info,
                        style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextPrimary),
                        modifier = Modifier
                            .widthIn(max = 240.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(arrowColor)
                            .border(1.dp, EncoreColors.Divider, RoundedCornerShape(8.dp))
                            .clickable { open = false }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsIconOption(
    label: String,
    iconRes: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(14.dp))
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) EncoreColors.Green else EncoreColors.Divider,
                    shape = RoundedCornerShape(14.dp)
                )
                .clickable(onClick = onClick)
        ) {
            Image(
                painter = painterResource(id = iconRes),
                contentDescription = label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = EncoreTheme.typography.marginal.copy(
                color = if (selected) EncoreColors.Green else EncoreColors.TextSecondary
            )
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SettingsCategoryRow(
    title: String,
    description: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    /** Overrides the title colour the enabled state would pick, for the
     *  rows whose colour carries a meaning (the red export door). */
    titleColor: Color? = null,
    /** Same, for the description (the green installed-sp_dc subtitle). */
    descriptionColor: Color? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(enabled = enabled, onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                text = title,
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Medium,
                    // An explicit colour, never Color.Unspecified: copy(color =
                    // Unspecified) erases the style's white and the text falls
                    // back to LocalContentColor, which nothing sets on this
                    // page — the titles rendered black-on-black and vanished,
                    // leaving only the descriptions.
                    color = titleColor ?: if (enabled) EncoreColors.TextPrimary
                    else EncoreColors.TextPrimary.copy(alpha = 0.5f)
                )
            )
            Text(
                text = description,
                style = EncoreTheme.typography.bodySmall.copy(
                    color = descriptionColor ?: if (enabled) EncoreColors.TextSecondary
                    else EncoreColors.TextSecondary.copy(alpha = 0.5f)
                )
            )
        }
        Icon(
            painter = painterResource(R.drawable.encore_icon_chevron_right_24),
            contentDescription = null,
            tint = if (enabled) EncoreColors.TextSecondary
            else EncoreColors.TextSecondary.copy(alpha = 0.5f),
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SettingsInfoRow(
    title: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = EncoreTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
        )
        Text(
            text = value,
            style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
        )
    }
}


/**
 * A slider's value on a surface built for precision: the whole range in a
 * sheet, with steps far finer than the inline row can afford, minus/plus
 * nudges, and a reset. Long-pressing the row opens it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FineTuneSliderSheet(
    title: String,
    subtitle: String,
    value: Int,
    minValue: Int,
    maxValue: Int,
    step: Int,
    formatValue: (Int) -> String,
    onValueChange: (Int) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    var localValue by remember { mutableStateOf(value.coerceIn(minValue, maxValue)) }
    val commit: (Int) -> Unit = { next ->
        val clamped = next.coerceIn(minValue, maxValue)
        localValue = clamped
        onValueChange(clamped)
    }
    LaunchedEffect(value) {
        localValue = value.coerceIn(minValue, maxValue)
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = EncoreColors.Card) {
        Text(
            text = title,
            style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary),
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
        Text(
            text = formatValue(localValue),
            style = EncoreTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                color = EncoreColors.TextPrimary
            ),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
        )
        val sliderState = rememberSliderState(
            value = localValue.toFloat(),
            steps = ((maxValue - minValue) / step - 1).coerceAtLeast(0),
            trackRange = minValue.toFloat()..maxValue.toFloat()
        )
        LaunchedEffect(localValue) {
            sliderState.value = localValue.toFloat()
        }
        Slider(
            state = sliderState,
            onValueChange = { raw ->
                val stepped = (minValue + ((raw - minValue) / step).roundToInt() * step)
                commit(stepped)
            },
            colors = SliderDefaults.colors(
                thumbColor = EncoreColors.Green,
                activeTrackColor = EncoreColors.Green,
                inactiveTrackColor = EncoreColors.Card
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            listOf(
                -step to stringResource(R.string.fine_tune_decrease),
                step to stringResource(R.string.fine_tune_increase),
            ).forEach { (delta, label) ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .encoreCardSurface(RoundedCornerShape(10.dp))
                        .clickable { commit(localValue + delta) }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = EncoreTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            color = EncoreColors.TextPrimary
                        )
                    )
                }
            }
        }
        Text(
            text = stringResource(R.string.fine_tune_reset),
            style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable {
                    onReset()
                }
                .padding(vertical = 12.dp),
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(20.dp))
    }
}

/**
 * The label a loudness target wears in the row and the sheet: the
 * choice's own name beside the number it stands for.
 */
@Composable
private fun loudnessTargetLabel(lufs: Double): String {
    val name = stringResource(
        when (lufs) {
            -11.0 -> R.string.loudness_target_loud
            -17.0 -> R.string.loudness_target_quiet
            -20.0 -> R.string.loudness_target_very_quiet
            else -> R.string.loudness_target_balanced
        }
    )
    return "$name (${lufs.toInt()} LUFS)"
}

/**
 * The volume normalizer's target: the four loudnesses the correction
 * aims every track at, one pick away, the current one marked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoudnessTargetSheet(
    current: Double,
    onPick: (Double) -> Unit,
    onDismiss: () -> Unit,
) {
    EncoreModalBottomSheet(
        onDismissRequest = onDismiss,
        properties = DarkSystemBarsSheet,
        containerColor = EncoreColors.Card
    ) {
        Text(
            text = stringResource(R.string.target_loudness),
            style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
        Text(
            text = stringResource(R.string.volume_normalization_target_subtitle),
            style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary),
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
        )
        listOf(
            Triple(-11.0, R.string.loudness_target_loud, R.string.loudness_target_loud_detail),
            Triple(-14.0, R.string.loudness_target_balanced, R.string.loudness_target_balanced_detail),
            Triple(-17.0, R.string.loudness_target_quiet, R.string.loudness_target_quiet_detail),
            Triple(-20.0, R.string.loudness_target_very_quiet, R.string.loudness_target_very_quiet_detail),
        ).forEach { (lufs, label, detail) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPick(lufs) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(label) + "  (${lufs.toInt()} LUFS)",
                        style = EncoreTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                    )
                    Text(
                        text = stringResource(detail),
                        style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                    )
                }
                if (lufs == current) {
                    Icon(
                        painter = painterResource(R.drawable.encore_icon_check_24),
                        contentDescription = stringResource(R.string.check),
                        tint = EncoreColors.Green,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CachedSongsSheet(
    entries: List<SongCache.Entry>,
    context: Context,
    toastState: QuackifyToastState?,
    onDismiss: () -> Unit,
) {
    var rows by remember { mutableStateOf(entries) }
    val clearedLabel = stringResource(R.string.cache_cleared)
    val clearFailedLabel = stringResource(R.string.cache_clear_failed)
    EncoreModalBottomSheet(
        onDismissRequest = onDismiss,
        properties = DarkSystemBarsSheet,
        containerColor = EncoreColors.Card
    ) {
        Text(
            text = stringResource(R.string.cached_songs),
            style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
        if (rows.isEmpty()) {
            Text(
                text = stringResource(R.string.song_caching_desc),
                style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary),
                modifier = Modifier.padding(16.dp)
            )
        }
        LazyColumn(modifier = Modifier.padding(bottom = 24.dp)) {
            items(rows, key = { it.trackUri }) { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entry.title.ifBlank { entry.trackUri.substringAfterLast(":") },
                            style = EncoreTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = entry.artist,
                            style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = {
                        SongCache.remove(context, entry.trackUri)
                        rows = rows.filterNot { it.trackUri == entry.trackUri }
                    }) {
                        Icon(
                            painter = painterResource(R.drawable.encore_icon_x_24),
                            contentDescription = stringResource(R.string.remove),
                            tint = EncoreColors.TextSecondary
                        )
                    }
                }
            }
            item {
                TextButton(
                    onClick = {
                        val cleared = SongCache.clear(context)
                        rows = emptyList()
                        toastState?.show(if (cleared) clearedLabel else clearFailedLabel)
                        onDismiss()
                    },
                    modifier = Modifier.padding(horizontal = 16.dp)
                ) {
                    Text(text = stringResource(R.string.clear_cache), color = EncoreColors.Green)
                }
            }
        }
    }
}

/**
 * The Storage row's one-question sheet: the ask is plain — whether the whole
 * app cache really goes — and the answer stays quiet until the sweep is
 * done, so the confirm only fires the service and drops the sheet. The
 * service does the rest: it sweeps, toasts and relaunches. The sheet wears
 * the restore-index look — the pill buttons and the full-open handle — so
 * the two confirmation sheets read as one family.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClearAllCacheSheet(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    EncoreModalBottomSheet(
        onDismissRequest = onDismiss,
        properties = DarkSystemBarsSheet,
        sheetState = sheetState,
        containerColor = EncoreColors.Card,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.3f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animatedNavigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = stringResource(R.string.clear_all_app_cache),
                style = EncoreTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = stringResource(R.string.clear_all_app_cache_body),
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                modifier = Modifier.padding(top = 8.dp, bottom = 20.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(EncoreColors.TextSecondary.copy(alpha = 0.14f))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        style = EncoreTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            fontSize = 14.sp
                        )
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(EncoreColors.Green)
                        .clickable(onClick = onConfirm),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.clear_cache),
                        style = EncoreTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = Color.Black,
                            fontSize = 14.sp
                        )
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}


/**
 * A three-way lean — left, centre, right — for one lyrics surface.
 * The same pills serve the fullscreen reader, the preview strip above
 * the title and the tablet's strip under the cover; each call site
 * passes its own title, description and the option it reads. Applying
 * here reflows any open reader too, since both read the same option.
 */
@Composable
private fun LyricsLayoutSetting(
    title: String,
    description: String,
    current: LyricsAlignment,
    enabled: Boolean,
    onPick: (LyricsAlignment) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = EncoreTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                color = if (enabled) EncoreColors.TextPrimary
                else EncoreColors.TextSecondary.copy(alpha = 0.5f)
            ),
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = description,
            style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LyricsAlignPick(
                label = stringResource(R.string.lyrics_alignment_left),
                active = current == LyricsAlignment.LEFT,
                enabled = enabled,
                onClick = { onPick(LyricsAlignment.LEFT) },
                modifier = Modifier.weight(1f),
            )
            LyricsAlignPick(
                label = stringResource(R.string.lyrics_alignment_center),
                active = current == LyricsAlignment.CENTER,
                enabled = enabled,
                onClick = { onPick(LyricsAlignment.CENTER) },
                modifier = Modifier.weight(1f),
            )
            LyricsAlignPick(
                label = stringResource(R.string.lyrics_alignment_right),
                active = current == LyricsAlignment.RIGHT,
                enabled = enabled,
                onClick = { onPick(LyricsAlignment.RIGHT) },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

/**
 * The word-synced highlight effect — the karaoke sweep, or the word-scale
 * pop — shared by every lyrics surface. The transcript keeps its own pick
 * in the transcript's three-dot menu.
 */
@Composable
private fun LyricsWordEffectSetting(
    current: WordSyncEffect,
    enabled: Boolean,
    onPick: (WordSyncEffect) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.word_sync_effect),
            style = EncoreTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                color = if (enabled) EncoreColors.TextPrimary
                else EncoreColors.TextSecondary.copy(alpha = 0.5f)
            ),
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.lyrics_word_sync_effect_desc),
            style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LyricsAlignPick(
                label = stringResource(R.string.word_sync_effect_sweep),
                active = current == WordSyncEffect.SWEEP,
                enabled = enabled,
                onClick = { onPick(WordSyncEffect.SWEEP) },
                modifier = Modifier.weight(1f),
            )
            LyricsAlignPick(
                label = stringResource(R.string.word_sync_effect_scale),
                active = current == WordSyncEffect.SCALE,
                enabled = enabled,
                onClick = { onPick(WordSyncEffect.SCALE) },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun BroadcastNameSetting(
    current: BroadcastNameMode,
    customName: String,
    onPickDefault: () -> Unit,
    onPickCustom: () -> Unit,
    onPickModel: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.broadcast_device_name),
            style = EncoreTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                color = EncoreColors.TextPrimary
            ),
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.broadcast_device_name_desc),
            style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LyricsAlignPick(
                label = stringResource(R.string.broadcast_name_default),
                active = current == BroadcastNameMode.DEFAULT,
                enabled = true,
                onClick = onPickDefault,
                modifier = Modifier.weight(1f),
            )
            LyricsAlignPick(
                label = customName.takeIf { it.isNotBlank() } ?: stringResource(R.string.broadcast_name_custom),
                active = current == BroadcastNameMode.CUSTOM,
                enabled = true,
                onClick = onPickCustom,
                modifier = Modifier.weight(1f),
            )
            LyricsAlignPick(
                label = stringResource(R.string.broadcast_name_model),
                active = current == BroadcastNameMode.MODEL,
                enabled = true,
                onClick = onPickModel,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun BroadcastCustomNameDialog(
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var draft by remember(initial) { mutableStateOf(initial) }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(EncoreColors.Card)
                .padding(20.dp)
        ) {
            Text(
                text = stringResource(R.string.broadcast_name_dialog_title),
                style = EncoreTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = EncoreColors.TextPrimary
                )
            )
            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(EncoreColors.Background)
                    .padding(horizontal = 12.dp, vertical = 12.dp)
            ) {
                if (draft.isEmpty()) {
                    Text(
                        text = stringResource(R.string.broadcast_name_dialog_hint),
                        style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary)
                    )
                }
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    textStyle = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextPrimary),
                    cursorBrush = SolidColor(EncoreColors.Green),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onSave(draft) }),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    text = stringResource(R.string.cancel),
                    style = EncoreTheme.typography.bodyMediumBold.copy(color = EncoreColors.TextSecondary),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.save),
                    style = EncoreTheme.typography.bodyMediumBold.copy(color = EncoreColors.Green),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSave(draft) }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun LyricsAlignPick(
    label: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    !enabled -> EncoreColors.Card
                    active -> EncoreColors.Green
                    else -> EncoreColors.Background
                }
            )
            .then(
                if (!active) Modifier.border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
                else Modifier
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = EncoreTheme.typography.bodySmallBold.copy(
                color = when {
                    !enabled -> EncoreColors.TextDisabled
                    active -> androidx.compose.ui.graphics.Color.Black
                    else -> EncoreColors.TextPrimary
                }
            )
        )
    }
}
