package com.quackify.compose.shell

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.quackify.backend.api.ArtistBanStore
import com.quackify.backend.api.Collection2
import com.quackify.backend.api.Podcasts
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.backend.library.Krespot
import com.quackify.backend.model.AlbumDetail
import com.quackify.backend.model.ArtistDetail
import com.quackify.backend.model.CollectionDetail
import com.quackify.backend.model.ShowDetail
import com.quackify.compose.components.QuackifyToastState
import com.quackify.compose.downloads.TrackDownloads
import com.quackify.compose.playlist.TrackItem
import com.quackify.compose.player.LyricsOptions
import com.quackify.compose.sheets.EntityOptions
import com.quackify.compose.sheets.SleepTimerOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import com.quackify.compose.R
import com.quackify.backend.core.util.runSuspendCatching

internal class ShellSheetsEnv(
    val flags: ShellUiFlags,
    val local: ShellLocalState,
    val active: ShellActiveEntity,
    val navController: ShellNavController,
    val playbackState: ComposePlaybackState?,
    val playerListener: ComposePlayerListener?,
    val shellScope: CoroutineScope,
    val context: Context,
    val currentScreen: ShellScreen,
    val isPlayerExpanded: Boolean,
    val setIsPlayerExpanded: (Boolean) -> Unit,
    val pushCurrentState: () -> Unit,
    val setCurrentScreen: (ShellScreen) -> Unit,
    val currentTrackTitle: String,
    val currentArtist: String,
    val isLiked: Boolean,
    val currentCoverUrl: String,
    val connectedDevice: String,
    val handleBack: () -> Unit,
    val handleQueueAdd: (String) -> Unit,
    val handleQueueAddNext: (String) -> Unit,
    val toastState: QuackifyToastState? = null,
    /** Returns true (and fires the offline toast) when a play/queue action
     * must be refused because the network watchdog says we are offline. */
    val blockedOffline: () -> Boolean = { false },
    val shareEntity: (String) -> Unit,
    val copyEntityLink: (String) -> Unit,
    val openPlaylist: (String, String, String?) -> Unit,
    val openArtist: (String, String) -> Unit,
    val openAlbum: (String, String, String) -> Unit,
    val userDisplayName: String,
    val userAvatarUrl: String,
    val userColorHex: String,
    val savedAccounts: List<EncoreAuth.Account>,
    val activeAccountId: String,
    val playlistDetail: CollectionDetail?,
    val playlistTracks: List<TrackItem>? = null,
    val libraryFolderChoices: List<Pair<String, String>> = emptyList(),
    val playlistSaved: Boolean?,
    val albumDetail: AlbumDetail?,
    val albumSaved: Boolean?,
    val onAlbumSavedToggle: ((String, Boolean) -> Unit)?,
    val showDetail: ShowDetail?,
    val onShowFollowToggle: ((String, Boolean) -> Unit)?,
    val artistDetail: ArtistDetail?,
    val artistFollowed: Boolean?,
    val artistBanned: Boolean?,
    val onArtistBanChanged: ((String, Boolean) -> Unit)?,
    val trackTasteExcluded: Boolean?,
    val setTrackTasteExcluded: (Boolean?) -> Unit,
    val tasteExclusionCache: MutableMap<String, Boolean>,
    val canvasFilePath: String?,
    val isCanvasAllowed: Boolean,
    val isCanvasEnabled: Boolean,
    val canvasResolution: Int,
    val setLocalDevice: (String) -> Unit,
    val handleOpenSettings: () -> Unit,
    val onLoadProfile: (() -> Unit)?,
    val onOpenHistory: (() -> Unit)?,
    val onOpenActivity: (() -> Unit)?,
    val onOpenFriendActivity: (() -> Unit)? = null,
    val activityUnread: Boolean,
    val whatsNewUnread: Boolean = false,
    val onAddToPlaylist: ((TrackItem) -> Unit)?,
    val onShowCredits: ((String) -> Unit)?,
    val onEditPlaylist: ((String) -> Unit)?,
    val onTogglePlaylistSaved: ((String, Boolean) -> Unit)?,
    val onDeletePlaylist: (suspend (String) -> Boolean)?,
    val onSwitchAccount: ((String) -> Unit)?,
    val onAddAccount: (() -> Unit)?,
    val onRemoveAccount: ((String) -> Unit)?,
    val onArtistFollowToggle: ((String, Boolean) -> Unit)?,
    val onArtistFollowed: (suspend (String) -> Boolean?)?,
    val onArtistImage: (suspend (String) -> String?)?,
    val onArtistRadio: (suspend (String) -> String?)?,
    val onCanvasToggle: ((Boolean) -> Unit)?,
    val onCanvasResolution: ((Int) -> Unit)?,
    val onPlaylistDefaultName: (suspend () -> String)?,
    val onRemoveTrackFromPlaylist: ((String, String) -> Unit)?,
    /** Applied after a successful privacy flip so the loaded playlist page
     *  repaints its lock/globe icon right away. */
    val onPlaylistPrivacyChanged: ((String, Boolean) -> Unit)?,
)

/**
 * The persistent bottom sheets (track options, entity options, sort, create,
 * devices, queue, sleep timer and the profile drawer), extracted from
 * EncoreAppShell so that composable stays under the JIT method-size limit.
 */
@Composable
internal fun ShellSheetsHost(env: ShellSheetsEnv) {
    val playbackState = env.playbackState
    val active = env.active
    val flags = env.flags
    val local = env.local
    val currentTrackUri = playbackState?.trackUri.orEmpty()
    val playbackPlaylist = local.trackOptionsPlaybackPlaylist
        .takeIf { flags.isTrackOptionsOpen && flags.isTrackOptionsFromPlayer }.orEmpty()
    val selectedTrackUri = local.trackForOptions?.uri.orEmpty()
    val playbackRemovalTarget by produceState("", playbackPlaylist, selectedTrackUri, env.activeAccountId) {
        value = ""
        if (playbackPlaylist.isBlank() || selectedTrackUri.isBlank()) return@produceState
        val detail = Krespot.collections.collection(env.context, playbackPlaylist, hydrateSaved = false)
            ?: return@produceState
        if (detail.uri != playbackPlaylist || !detail.editable) return@produceState
        if (detail.tracks.any { it.uri == selectedTrackUri }) {
            value = playbackPlaylist
            return@produceState
        }
        var offset = detail.offset + detail.fetched
        while (detail.fetched > 0 && offset < detail.total) {
            val page = Krespot.collections.collectionMore(env.context, playbackPlaylist, offset)
                ?: return@produceState
            if (page.offset != offset || page.fetched <= 0) return@produceState
            if (page.rows.any { it.uri == selectedTrackUri }) {
                value = playbackPlaylist
                return@produceState
            }
            offset += page.fetched
        }
    }
    val removalPlaylist = when {
        flags.isTrackOptionsFromPlayer -> playbackRemovalTarget.takeIf { it == playbackPlaylist }.orEmpty()
        env.currentScreen == ShellScreen.PLAYLIST && active.playlistUri.startsWith("spotify:playlist:") &&
            env.playlistDetail?.uri == active.playlistUri && env.playlistDetail?.editable == true &&
            env.playlistTracks.orEmpty().any { it.uri == selectedTrackUri } -> active.playlistUri
        else -> ""
    }
    val artistBlockedMsg = stringResource(R.string.artist_blocked)
    val radioFailedMsg = stringResource(R.string.couldn_t_load_radio)
    val artistUnblockedMsg = stringResource(R.string.artist_unblocked)
    val artistUpdateFailedMsg = stringResource(R.string.couldnt_update_this_artist)
    val tasteExcludedMsg = stringResource(R.string.excluded_from_taste_profile)
    val tasteIncludedMsg = stringResource(R.string.included_in_taste_profile)
    val tasteUpdateFailedMsg = stringResource(R.string.couldnt_update_taste_profile)
    val playlistNowPublicMsg = stringResource(R.string.playlist_now_public)
    val playlistNowPrivateMsg = stringResource(R.string.playlist_now_private)
    val playlistPrivacyFailedMsg = stringResource(R.string.couldnt_update_this_playlist)
    val trackRadioTitle = stringResource(R.string.radio_title, local.trackForOptions?.title.orEmpty())
    val albumRadioTitle = stringResource(R.string.radio_title, active.albumTitle)

    val sheetArtistFromPlayer = flags.isArtistOptionsFromPlayer || flags.isArtistOptionsFromList
    val sheetArtistName = if (sheetArtistFromPlayer) local.artistOptionsName else active.artistName
    val sheetArtistUri = if (sheetArtistFromPlayer) local.artistOptionsUri else active.artistUri
    val sheetArtistAvatarUrl = if (sheetArtistFromPlayer) {
        local.artistOptionsAvatarUrl
    } else {
        active.artistAvatarUrl
            ?: env.artistDetail?.imageUrl?.takeIf { it.isNotBlank() }
            ?: env.artistDetail?.headerImageUrl?.takeIf { it.isNotBlank() }
    }
    var sheetArtistAvatarLoading by remember { mutableStateOf(false) }
    // On the artist page the sheet reuses the page's own detail fetch, so the
    // photo is loading while that answer is still on its way.
    val artistPageLoading = !sheetArtistFromPlayer && sheetArtistAvatarUrl.isNullOrBlank() &&
        env.artistDetail == null && sheetArtistUri.startsWith("spotify:artist:")
    val artistRadioTitle = stringResource(R.string.radio_title, sheetArtistName)
    var artistBannedState by remember { mutableStateOf<Boolean?>(null) }
    // The track options sheet's badge source: verified answers per artist
    // uri, cached in the composition so the second sheet on the same artist
    // costs nothing.
    var trackArtistVerified by remember { mutableStateOf(false) }
    val artistVerifiedCache = remember { HashMap<String, Boolean>() }
    LaunchedEffect(
        flags.isTrackOptionsOpen,
        local.trackForOptions?.uri,
        local.trackForOptions?.artistUri,
    ) {
        if (!flags.isTrackOptionsOpen) {
            trackArtistVerified = false
            return@LaunchedEffect
        }
        val artistUri = local.trackForOptions?.artistUri.orEmpty()
        trackArtistVerified = false
        if (!artistUri.startsWith("spotify:artist:")) return@LaunchedEffect
        artistVerifiedCache[artistUri]?.let {
            trackArtistVerified = it
            return@LaunchedEffect
        }
        val verified = runSuspendCatching {
            Krespot.artists.artist(env.context, artistUri)?.verified == true
        }.getOrNull()
        if (verified != null) {
            if (artistVerifiedCache.size >= 24) artistVerifiedCache.clear()
            artistVerifiedCache[artistUri] = verified
            trackArtistVerified = verified
        }
    }
    // The privacy flip rides the loaded playlist detail; the override keeps
    // what this device last set until the playlist reloads.
    var playlistPrivacyOverride by remember(active.playlistUri) { mutableStateOf<Boolean?>(null) }
    val playlistIsPrivate = playlistPrivacyOverride ?: env.playlistDetail?.isPrivate ?: false
    val canAdministratePlaylist = env.playlistDetail?.canAdministratePermissions == true
    val playlistPrivacyToggle: (Boolean) -> Unit = { toPublic ->
        val uri = active.playlistUri
        if (uri.startsWith("spotify:playlist:")) {
            val previous = playlistPrivacyOverride
            playlistPrivacyOverride = !toPublic
            env.shellScope.launch {
                val ok = runSuspendCatching { Krespot.playlists.setPrivacy(env.context, uri, toPublic) }
                    .getOrDefault(false)
                if (ok) {
                    env.onPlaylistPrivacyChanged?.invoke(uri, !toPublic)
                    env.toastState?.show(
                        if (toPublic) playlistNowPublicMsg else playlistNowPrivateMsg
                    )
                } else {
                    if (uri == active.playlistUri) {
                        playlistPrivacyOverride = previous
                        env.toastState?.show(playlistPrivacyFailedMsg)
                    }
                }
            }
        }
    }
    LaunchedEffect(flags.isArtistOptionsOpen, sheetArtistUri) {
        if (!flags.isArtistOptionsOpen) return@LaunchedEffect
        if (!sheetArtistUri.startsWith("spotify:artist:")) return@LaunchedEffect
        artistBannedState = runSuspendCatching { Collection2.artistBanned(env.context, sheetArtistUri) }.getOrNull()
    }
    LaunchedEffect(flags.isArtistOptionsOpen, sheetArtistUri) {
        if (!flags.isArtistOptionsOpen) return@LaunchedEffect
        if (!sheetArtistFromPlayer) return@LaunchedEffect
        if (!sheetArtistUri.startsWith("spotify:artist:")) return@LaunchedEffect
        if (local.artistOptionsFollowed == null) {
            local.artistOptionsFollowed = env.onArtistFollowed?.invoke(sheetArtistUri)
        }
    }
    // The picker sheet's three-dot and the player's artist long-press hand
    // over an artist whose image the local state may not carry yet, so the
    // avatar arrives here instead of riding it in — with a shimmer while it
    // is being fetched.
    LaunchedEffect(flags.isArtistOptionsOpen, sheetArtistUri) {
        if (!flags.isArtistOptionsOpen) return@LaunchedEffect
        if (!sheetArtistFromPlayer) {
            sheetArtistAvatarLoading = false
            return@LaunchedEffect
        }
        if (!sheetArtistUri.startsWith("spotify:artist:")) return@LaunchedEffect
        if (!local.artistOptionsAvatarUrl.isNullOrBlank()) {
            sheetArtistAvatarLoading = false
            return@LaunchedEffect
        }
        sheetArtistAvatarLoading = true
        local.artistOptionsAvatarUrl = env.onArtistImage?.invoke(sheetArtistUri)
        sheetArtistAvatarLoading = false
    }

    val playlistEntity = if (active.playlistUri.isBlank() && active.playlistTitle.isBlank()) null
    else EntityOptions(
        title = env.playlistDetail?.title?.takeIf { it.isNotBlank() } ?: active.playlistTitle,
        subtitle = if (active.playlistUri.startsWith("spotify:playlist:"))
            stringResource(R.string.playlist_by, env.playlistDetail?.creator?.takeIf { it.isNotBlank() } ?: env.userDisplayName)
        else "",
        imageUrl = active.playlistCoverUrl ?: env.playlistDetail?.imageUrl?.takeIf { it.isNotBlank() },
        uri = active.playlistUri,
    )

    ShellSheets(
        flags = SheetFlags(
            profileDrawer = flags.isProfileDrawerOpen,
            accounts = flags.isAccountsSheetOpen,
            trackOptions = flags.isTrackOptionsOpen,
            playlistOptions = flags.isPlaylistOptionsOpen,
            albumOptions = flags.isAlbumOptionsOpen,
            showOptions = flags.isShowOptionsOpen,
            artistOptions = flags.isArtistOptionsOpen,
            sort = flags.isSortSheetOpen,
            create = flags.isCreateSheetOpen,
            device = flags.isDeviceSheetOpen,
            queue = flags.isQueueSheetOpen,
            sleepTimer = flags.isSleepTimerOpen,
            canvasResolutionSheet = flags.isCanvasResolutionSheetOpen,
            lyricsProviderSheet = flags.isLyricsProviderSheetOpen,
            audioPipelineSheet = flags.isAudioPipelineSheetOpen
        ),
        selectedTrack = local.trackForOptions,
        devices = playbackState?.devices.orEmpty(),
        connectedDevice = env.connectedDevice,
        queueFromContext = playbackState?.queueFromContext.orEmpty(),
        canAddToQueue = local.trackForOptions?.uri
            ?.takeIf { it.isNotBlank() }
            ?.let { uri ->
                uri != currentTrackUri &&
                    playbackState?.queue.orEmpty().none { it.uri == uri } &&
                    !com.quackify.compose.bans.ArtistBans.isBanned(local.trackForOptions?.artistUri.orEmpty())
            } ?: false,
        trackArtistVerified = trackArtistVerified,
        currentTrackTitle = env.currentTrackTitle,
        currentTrackArtist = env.currentArtist,
        currentTrackUri = currentTrackUri,
        currentTrackCoverUrl = env.currentCoverUrl.takeIf { it.isNotBlank() },
        currentTrackIsExplicit = playbackState?.explicit ?: false,
        playlistEntity = playlistEntity,
        playlistEditable = active.playlistUri.startsWith("spotify:playlist:") && env.playlistDetail?.editable == true,
        playlistSaved = if (active.playlistUri.startsWith("spotify:playlist:")) env.playlistSaved else null,
        albumTitle = active.albumTitle,
        albumArtist = active.albumArtist,
        albumCoverUrl = active.albumCoverUrl,
        albumUri = active.albumUri.ifBlank { env.albumDetail?.uri.orEmpty() },
        albumSaved = env.albumSaved,
        onToggleAlbumSaved = {
            val uri = active.albumUri.ifBlank { env.albumDetail?.uri.orEmpty() }
            if (uri.startsWith("spotify:album:")) {
                env.onAlbumSavedToggle?.invoke(uri, env.albumSaved != true)
            }
        },
        showName = env.showDetail?.name.orEmpty(),
        showPublisher = env.showDetail?.publisher.orEmpty(),
        showCoverUrl = env.showDetail?.imageUrl?.takeIf { it.isNotBlank() },
        showUri = active.showUri.ifBlank { env.showDetail?.uri.orEmpty() },
        showFollowing = env.showDetail?.saved == true,
        onShowFollowToggle = {
            val uri = active.showUri.ifBlank { env.showDetail?.uri.orEmpty() }
            if (uri.startsWith("spotify:show:")) {
                env.onShowFollowToggle?.invoke(uri, env.showDetail?.saved != true)
            }
        },
        onDismissShowOptions = { flags.isShowOptionsOpen = false },
        artistName = sheetArtistName,
        artistAvatarUrl = sheetArtistAvatarUrl,
        artistUri = sheetArtistUri,
        artistAvatarLoading = sheetArtistAvatarLoading || artistPageLoading,
        artistFollowing = if (sheetArtistFromPlayer) local.artistOptionsFollowed == true
        else env.artistFollowed == true,
        artistBanned = artistBannedState == true,
        onArtistFollowToggle = {
            if (sheetArtistUri.startsWith("spotify:artist:")) {
                val next = if (sheetArtistFromPlayer) local.artistOptionsFollowed != true
                else env.artistFollowed != true
                if (sheetArtistFromPlayer) local.artistOptionsFollowed = next
                env.onArtistFollowToggle?.invoke(sheetArtistUri, next)
            }
        },
        onDontPlayArtist = toggle@{
            if (!sheetArtistUri.startsWith("spotify:artist:")) return@toggle
            val previous = artistBannedState
            val next = previous != true
            artistBannedState = next
            env.shellScope.launch {
                val ok = Collection2.setArtistBanned(env.context, sheetArtistUri, next)
                if (!ok) {
                    artistBannedState = previous
                } else {
                    env.onArtistBanChanged?.invoke(sheetArtistUri, next)
                    ArtistBanStore.invalidate()
                    com.quackify.compose.bans.ArtistBans.setBanned(sheetArtistUri, next)
                }
                env.toastState?.show(
                    when {
                        ok && next -> artistBlockedMsg
                        ok -> artistUnblockedMsg
                        else -> artistUpdateFailedMsg
                    }
                )
            }
        },
        onArtistRadio = {
            flags.isArtistOptionsOpen = false
            env.setIsPlayerExpanded(false)
            val artistUriNow = sheetArtistUri
            if (artistUriNow.startsWith("spotify:artist:")) {
                env.shellScope.launch {
                    val radio = env.onArtistRadio?.invoke(artistUriNow)
                    if (radio != null && radio.startsWith("spotify:playlist:")) {
                        env.openPlaylist(artistRadioTitle, radio, null)
                    } else {
                        env.toastState?.show(radioFailedMsg)
                    }
                }
            }
        },
        sortOption = local.sortOption,
        sortDirection = local.sortDirection,
        sleepTimer = if (env.playerListener != null) playbackState?.sleepTimer else local.sleepTimer,
        sleepTimerEndsAtMs = if (env.playerListener != null) {
            playbackState?.sleepTimerEndsAtMs ?: 0L
        } else {
            local.sleepTimerEndsAtMs
        },
        userDisplayName = env.userDisplayName,
        userAvatarUrl = env.userAvatarUrl,
        userColorHex = env.userColorHex,
        savedAccounts = env.savedAccounts,
        activeAccountId = env.activeAccountId,
        isFolder = env.currentScreen == ShellScreen.FOLDER,
        canvasAvailable = flags.isTrackOptionsFromPlayer && env.isCanvasAllowed && env.canvasFilePath != null,
        isCanvasEnabled = env.isCanvasEnabled,
        onCanvasToggle = { env.onCanvasToggle?.invoke(!env.isCanvasEnabled) },
        // The row and Settings > "Line above the title" are the same switch
        // (LyricsOptions.preview), so they always read the same value. It
        // only shows while the master lyrics switch is on too - toggling the
        // line with lyrics themselves off is a no-op that reads as broken.
        // Episodes carry a transcript instead of lyrics, and the transcript
        // preview is not gated by the master lyrics switch, so for them the
        // row reads "transcript under cover" and is always offered.
        lyricsUnderCoverAvailable = flags.isTrackOptionsFromPlayer &&
            (local.trackForOptions?.uri.orEmpty().startsWith("spotify:episode:") || LyricsOptions.enabled),
        isLyricsUnderCoverEnabled = LyricsOptions.preview,
        onLyricsUnderCoverToggle = { LyricsOptions.setPreview(env.context, !LyricsOptions.preview) },
        // The card row follows the same shape: the same switch as Settings >
        // "Lyrics under the cover", offered only from the player's three-dot
        // sheet and only while lyrics are on. Episodes get a transcript card
        // instead, which this switch deliberately leaves alone.
        showLyricsCardRow = flags.isTrackOptionsFromPlayer &&
            !local.trackForOptions?.uri.orEmpty().startsWith("spotify:episode:") &&
            LyricsOptions.enabled,
        isLyricsCardEnabled = LyricsOptions.card,
        onLyricsCardToggle = { LyricsOptions.setCard(env.context, !LyricsOptions.card) },
        // The podcast twin of the card row: the transcript card below the
        // player gets the same three-dot switch, offered only from the
        // player's sheet on an episode — the same single doorway the lyrics
        // card has, and nowhere else (not even Settings).
        showTranscriptCardRow = flags.isTrackOptionsFromPlayer &&
            local.trackForOptions?.uri.orEmpty().startsWith("spotify:episode:"),
        isTranscriptCardEnabled = LyricsOptions.transcriptCard,
        onTranscriptCardToggle = {
            LyricsOptions.setTranscriptCard(env.context, !LyricsOptions.transcriptCard)
        },
        canvasResolution = env.canvasResolution,
        onCanvasResolution = { res -> env.onCanvasResolution?.invoke(res) },
        lyricsProviderOrder = LyricsOptions.providerOrder,
        onLyricsProviderOrder = { order -> LyricsOptions.setProviderOrder(env.context, order) },
        activeStreamKey = playbackState?.streamSource.orEmpty(),
        onDismissLyricsProvider = { flags.isLyricsProviderSheetOpen = false },
        onDismissProfile = { flags.isProfileDrawerOpen = false },
        onDismissAccounts = { flags.isAccountsSheetOpen = false },
        onSwitchAccount = { id -> env.onSwitchAccount?.invoke(id) },
        onAddAccount = { env.onAddAccount?.invoke() },
        onRemoveAccount = { id -> env.onRemoveAccount?.invoke(id) },
        onOpenAccounts = { flags.isAccountsSheetOpen = true },
        onDismissTrackOptions = { flags.isTrackOptionsOpen = false },
        onDismissPlaylistOptions = { flags.isPlaylistOptionsOpen = false },
        onDismissAlbumOptions = { flags.isAlbumOptionsOpen = false },
        onDismissArtistOptions = {
            flags.isArtistOptionsOpen = false
            flags.isArtistOptionsFromPlayer = false
            flags.isArtistOptionsFromList = false
        },
        onDismissSort = { flags.isSortSheetOpen = false },
        onDismissCreate = { flags.isCreateSheetOpen = false },
        onDismissDevice = { flags.isDeviceSheetOpen = false },
        onDismissQueue = { flags.isQueueSheetOpen = false },
        onDismissSleepTimer = { flags.isSleepTimerOpen = false },
        onCanvasResolutionClick = { flags.isCanvasResolutionSheetOpen = true },
        onDismissCanvasResolution = { flags.isCanvasResolutionSheetOpen = false },
        playlistIsPrivate = playlistIsPrivate,
        canAdministratePlaylist = canAdministratePlaylist,
        onPlaylistPrivacyToggle = playlistPrivacyToggle,
        pipeline = playbackState?.pipeline ?: PipelineInfo(),
        trackOptionsFromPlayer = flags.isTrackOptionsFromPlayer,
        trackOptionsFromLocalFiles = flags.isTrackOptionsFromPlayer &&
                playbackState?.contextUri == TrackDownloads.LOCAL_QUEUE_CONTEXT,
        onAudioPipeline = { flags.isAudioPipelineSheetOpen = true },
        onDismissAudioPipeline = { flags.isAudioPipelineSheetOpen = false },
        onShowCredits = {
            local.trackForOptions?.let { track ->
                flags.isCreditsOpen = true
                local.creditsTrack = track
                env.onShowCredits?.invoke(track.uri)
            }
        },
        onEditPlaylist = {
            if (active.playlistUri.startsWith("spotify:playlist:") && active.playlistUri.isNotEmpty()) env.onEditPlaylist?.invoke(active.playlistUri)
        },
        onTogglePlaylistSaved = {
            if (active.playlistUri.startsWith("spotify:playlist:") && active.playlistUri.isNotEmpty()) {
                env.onTogglePlaylistSaved?.invoke(active.playlistUri, !(env.playlistSaved ?: false))
            }
        },
        onDeletePlaylist = {
            env.shellScope.launch {
                val ok = env.onDeletePlaylist?.invoke(active.playlistUri) ?: false
                if (ok) env.handleBack()
            }
        },
        onCopyLink = { uri -> env.copyEntityLink(uri) },
        onShare = { uri -> env.shareEntity(uri) },
        onWhatsNew = { env.pushCurrentState(); env.setCurrentScreen(ShellScreen.NOTIFICATIONS) },
        onNotifications = {
            env.navController.openActivity()
            env.onOpenActivity?.invoke()
        },
        notificationsUnread = env.activityUnread,
        whatsNewUnread = env.whatsNewUnread,
        onFriendActivity = {
            env.navController.openFriendActivity()
            env.onOpenFriendActivity?.invoke()
        },
        onProfile = {
            env.pushCurrentState()
            env.setCurrentScreen(ShellScreen.PROFILE)
            env.onLoadProfile?.invoke()
        },
        onHistory = {
            env.pushCurrentState()
            env.setCurrentScreen(ShellScreen.HISTORY)
            env.onOpenHistory?.invoke()
        },
        onSettings = env.handleOpenSettings,
        onAddToQueue = { track -> env.handleQueueAdd(track.uri) },
        onPlayNext = if (env.playerListener != null) {
            { track -> env.handleQueueAddNext(track.uri) }
        } else null,
        onViewArtist = { artist, uri ->
            flags.isTrackOptionsOpen = false
            env.setIsPlayerExpanded(false)
            val track = local.trackForOptions
            val uris = track?.artistUris.orEmpty().filter { it.startsWith("spotify:artist:") }
            if (uris.size > 1) {
                local.artistListTrack = track
                flags.isArtistListOpen = true
            } else {
                env.openArtist(artist, uri)
            }
        },
        onViewAlbum = { album, uri ->
            flags.isTrackOptionsOpen = false
            env.setIsPlayerExpanded(false)
            env.openAlbum(album, local.trackForOptions?.artist ?: "", uri)
        },
        // History rows for episodes carry the show uri in either the artist or
        // the album slot depending on which path decorated them; when neither
        // does, the episode detail fetch is the only source left.
        onViewShow = {
            flags.isTrackOptionsOpen = false
            env.setIsPlayerExpanded(false)
            val track = local.trackForOptions
            val episodeUri = track?.uri.orEmpty()
            if (track != null && episodeUri.startsWith("spotify:episode:")) {
                val known = track.albumUri.takeIf { it.startsWith("spotify:show:") }
                    ?: track.artistUri.takeIf { it.startsWith("spotify:show:") }
                if (known != null) {
                    env.navController.openShow(known)
                } else {
                    env.shellScope.launch {
                        val showUri = runSuspendCatching {
                            Podcasts.episode(env.context, episodeUri)?.showUri
                        }.getOrNull().orEmpty()
                        if (showUri.startsWith("spotify:show:")) {
                            env.navController.openShow(showUri)
                        }
                    }
                }
            }
        },
        onViewEpisode = {
            flags.isTrackOptionsOpen = false
            env.setIsPlayerExpanded(false)
            val episodeUri = local.trackForOptions?.uri.orEmpty()
            if (episodeUri.startsWith("spotify:episode:")) {
                env.navController.openEpisode(episodeUri)
            }
        },
        onSortSelected = { selected, direction -> local.sortOption = selected; local.sortDirection = direction },
        onGoToArtist = { artist ->
            flags.isAlbumOptionsOpen = false
            env.setIsPlayerExpanded(false)
            env.openArtist(artist, env.albumDetail?.artistUri.orEmpty())
        },
        onCreatePlaylist = {
            env.shellScope.launch {
                local.playlistCreateName = env.onPlaylistDefaultName?.invoke() ?: "My Playlist"
                flags.isCreatePlaylistOpen = true
            }
        },
        onCreateFolder = { local.folderDraft = FolderDraft(mode = FolderMode.CREATE) },
        onSelectDevice = { id ->
            env.setLocalDevice(id)
            flags.isDeviceSheetOpen = false
            env.playerListener?.onDeviceSheetVisible(false)
            env.playerListener?.onSelectDevice(id)
        },
        onVolumeChange = { id, level -> env.playerListener?.onVolumeChange(id, level) },
        onDeviceVisible = { visible -> env.playerListener?.onDeviceSheetVisible(visible) },
        onScanLocalNetwork = { env.playerListener?.onScanLocalNetworkDevices() },
        userQueue = playbackState?.queue.orEmpty(),
        queueBusy = playbackState?.queueBusy == true,
        trackTasteExcluded = env.trackTasteExcluded,
        trackPlaysOverride = local.trackOptionsPlays,
        onToggleTasteExclusion = toggle@{ exclude ->
            val track = local.trackForOptions
            val uri = track?.uri.orEmpty()
            if (!uri.startsWith("spotify:track:")) return@toggle
            val previous = env.trackTasteExcluded
            env.setTrackTasteExcluded(exclude)
            env.tasteExclusionCache[uri] = exclude
            env.shellScope.launch {
                val ok = Collection2.setExcludedFromTasteProfile(env.context, uri, exclude)
                if (uri == local.trackForOptions?.uri) {
                    if (!ok) {
                        env.setTrackTasteExcluded(previous)
                        if (previous != null) env.tasteExclusionCache[uri] = previous
                    }
                    Toast.makeText(
                        env.context,
                        when {
                            ok && exclude -> tasteExcludedMsg
                            ok -> tasteIncludedMsg
                            else -> tasteUpdateFailedMsg
                        },
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        },
        queueSourceContext = playbackState?.queueContextLabel?.takeIf { it.isNotBlank() }
            ?: playbackState?.contextLabel?.takeIf { it.isNotBlank() } ?: "",
        onQueueTrackSelect = { track ->
            if (!env.blockedOffline()) {
                if (env.playerListener != null) {
                    if (track.uri.isNotEmpty()) {
                        env.playerListener.onPlayUri(track.uri)
                    } else {
                        env.playerListener.onTrackSelect(track.title, track.artist)
                    }
                }
            }
        },
        onRemoveFromQueue = { track ->
            val upcoming = playbackState?.queue.orEmpty().filter { it.uri.isNotBlank() } +
                playbackState?.queueFromContext.orEmpty()
            val remaining = upcoming.filterNot { it.uri == track.uri }.map { it.uri }
            if (remaining.size != upcoming.size) {
                env.playerListener?.onQueueSet(
                    remaining + playbackState?.queue.orEmpty().filter { it.uri.isBlank() }.map { it.uri }
                )
            }
        },
        onHideRecommendation = { track ->
            env.playerListener?.onQueueHideRecommendation(track.uri)
        },
        onReorderQueue = { reordered ->
            val hidden = playbackState?.queue.orEmpty()
                .filter { it.uri.isBlank() }
                .map { it.uri }
            val contextUris = playbackState?.queueFromContext.orEmpty()
                .map { it.uri }
                .filter { it.isNotBlank() }
            env.playerListener?.onQueueSet(
                reordered.map { it.uri }.filter { it.isNotBlank() } + contextUris + hidden
            )
        },
        onReorderContext = { reordered ->
            val hidden = playbackState?.queue.orEmpty()
                .filter { it.uri.isBlank() }
                .map { it.uri }
            val queueUris = playbackState?.queue.orEmpty()
                .map { it.uri }
                .filter { it.isNotBlank() }
            env.playerListener?.onQueueSet(
                queueUris + reordered.map { it.uri }.filter { it.isNotBlank() } + hidden
            )
        },
        onClearQueue = { env.playerListener?.onQueueClear() },
        onSleepTimerSelected = { option ->
            local.sleepTimer = if (option == SleepTimerOption.Off) null else option
            local.sleepTimerEndsAtMs = (option as? SleepTimerOption.Timed)
                ?.let { System.currentTimeMillis() + it.minutes * 60_000L } ?: 0L
            env.playerListener?.onSleepTimer(option)
        },
        // The sleep timer row only belongs to the fullscreen player's own
        // three-dot menu; list rows and episode option sheets share this
        // callback, so it stays null unless the sheet was opened from there.
        onSleepTimerClick = if (flags.isTrackOptionsFromPlayer) {
            { flags.isSleepTimerOpen = true }
        } else null,
        onRemoveTrackFromPlaylist = if (removalPlaylist.isNotBlank() && selectedTrackUri.isNotBlank()) {
            {
                val trackUri = selectedTrackUri
                val playlistUri = removalPlaylist
                flags.isTrackOptionsOpen = false
                if (trackUri.isNotBlank() && playlistUri.isNotBlank()) {
                    env.onRemoveTrackFromPlaylist?.invoke(playlistUri, trackUri)
                }
            }
        } else null,
        onSongRadio = {
            val trackNow = local.trackForOptions
            flags.isTrackOptionsOpen = false
            env.setIsPlayerExpanded(false)
            if (trackNow != null && trackNow.uri.startsWith("spotify:track:")) {
                env.shellScope.launch {
                    val radio = env.onArtistRadio?.invoke(trackNow.uri)
                    if (radio != null && radio.startsWith("spotify:playlist:")) {
                        env.openPlaylist(trackRadioTitle, radio, null)
                    } else {
                        env.toastState?.show(radioFailedMsg)
                    }
                }
            }
        },
        onAlbumRadio = {
            flags.isAlbumOptionsOpen = false
            env.setIsPlayerExpanded(false)
            val albumUriNow = active.albumUri.ifBlank { env.albumDetail?.uri.orEmpty() }
            if (albumUriNow.startsWith("spotify:album:")) {
                env.shellScope.launch {
                    val radio = env.onArtistRadio?.invoke(albumUriNow)
                    if (radio != null && radio.startsWith("spotify:playlist:")) {
                        env.openPlaylist(albumRadioTitle, radio, null)
                    } else {
                        env.toastState?.show(radioFailedMsg)
                    }
                }
            }
        },
        onAddToPlaylistFromAlbum = {
            flags.isAlbumOptionsOpen = false
            local.addTrackTarget = TrackItem(
                title = active.albumTitle,
                artist = active.albumArtist,
                uri = active.albumUri.ifBlank { env.albumDetail?.uri.orEmpty() }
            )
            flags.isAddToPlaylistOpen = true
        },
        onAddToPlaylistFromTrack = {
            val track = local.trackForOptions
            if (track != null && track.uri.startsWith("spotify:track:")) {
                flags.isTrackOptionsOpen = false
                env.onAddToPlaylist?.invoke(track)
                local.addTrackTarget = track
                flags.isAddToPlaylistOpen = true
            }
        },
        onAddPlaylistToAnother = {
            val uri = active.playlistUri
            val rows = env.playlistTracks.orEmpty().filter { it.uri.startsWith("spotify:track:") }
            if (uri.startsWith("spotify:playlist:") && rows.isNotEmpty()) {
                flags.isPlaylistOptionsOpen = false
                // The stand-in carries the playlist URI; the Save in sheet
                // expands it back into these rows when a destination is
                // picked, mirroring how albums add their whole track list.
                val standIn = TrackItem(
                    title = active.playlistTitle,
                    artist = env.playlistDetail?.creator.orEmpty(),
                    uri = uri,
                )
                env.onAddToPlaylist?.invoke(rows.first())
                local.addTrackTarget = standIn
                flags.isAddToPlaylistOpen = true
            }
        },
        onPlaylistMoveToFolder = {
            val uri = active.playlistUri
            if (uri.startsWith("spotify:playlist:")) {
                flags.isPlaylistOptionsOpen = false
                local.folderDraft = FolderDraft(
                    mode = FolderMode.PICKER,
                    folderUri = uri,
                    title = active.playlistTitle,
                    folders = env.libraryFolderChoices,
                )
            }
        },
        canPlaylistMoveToFolder = active.playlistUri.startsWith("spotify:playlist:")
    )
}
