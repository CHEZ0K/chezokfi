package com.quackify.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat as MediaNotificationCompat
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.media.VolumeProviderCompat
import androidx.media.MediaBrowserServiceCompat
import androidx.media.session.MediaButtonReceiver
import com.quackify.app.auto.AutoMediaTree
import com.quackify.backend.api.Search
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.net.ConnectivityMonitor
import com.quackify.backend.connect.presence.RichPresenceLink
import com.quackify.app.widget.WidgetSync
import com.quackify.backend.library.Krespot
import com.quackify.compose.components.RepeatMode
import com.quackify.compose.components.ShuffleMode
import com.quackify.compose.components.resolveRemoteImageUrl
import com.quackify.compose.playlist.TrackItem
import com.quackify.compose.settings.PlayerButtonAction
import com.quackify.compose.settings.PlayerButtonsConfig
import com.quackify.compose.settings.PlayerButtonsStore
import com.quackify.compose.shell.ComposePlaybackState
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import android.widget.Toast
import kotlinx.coroutines.withContext
import com.quackify.backend.core.util.runSuspendCatching

/**
 * The foreground leg of the player: a media notification the system styles
 * after the session, with like / shuffle / repeat around the usual
 * play/pause/previous/next controls, the track's artwork and a seekbar
 * extrapolated from the playback state. Everything the controls do is routed
 * straight into the bridge's listener, so the notification can never disagree
 * with the on-screen player.
 *
 * Implements MediaBrowserServiceCompat to power the full Android Auto and
 * automotive head-unit experience with dynamic Home, Recents, Library, and Browse.
 */
class PlaybackService : MediaBrowserServiceCompat() {

    private val log = Logs.of(Logs.Module.SERVICE)

    // The toast rides the system's queue, so a short beat lets it land
    // before the process goes down and the launcher intent brings the app
    // back from a cold start.
    private fun relaunchApp() {
        Handler(Looper.getMainLooper()).postDelayed({
            val intent = packageManager.getLaunchIntentForPackage(packageName)
            intent?.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent != null) startActivity(intent)
            Runtime.getRuntime().exit(0)
        }, 800L)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var session: MediaSessionCompat? = null

    /** The device the session routes volume to, or null while playback is local. */
    private var remoteRoutingDeviceId: String? = null
    private var remoteVolumeProvider: VolumeProviderCompat? = null

    private var watcher: Job? = null

    /** The bridge the session and the watcher currently drive. */
    private var ownedBridge: PlaybackBridge? = null
    private var stampClock = 0

    private var lastFmScrobbler: com.quackify.app.lastfm.LastFmPlaybackScrobbler? = null

    private var lastFmCredentialsFingerprint: String? = null
    /** Artwork for the current track and cover URL. Stored together so stale bitmaps never leak. */
    private var currentArtTrackUri = ""
    private var currentArtUrl = ""
    private var currentArt: Bitmap? = null
    private var artRefused = ""
    private var artRetryAt = 0L
    private var artJob: Job? = null

    /** Album title and album artist per album uri, for the session's album slots. */
    private val albumMeta = Collections.synchronizedMap(
        object : LinkedHashMap<String, Pair<String, String>>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, String>>?): Boolean =
                size > 32
        },
    )
    private val albumMetaInFlight = mutableSetOf<String>()

    /** Identity of the last posted notification; position ticks must not repost. */
    private var lastIdentity = ""
    private var lastRecordedTrack = ""

    /** The track whose playback state last carried the seek action. */
    private var seekShownForTrack = ""

    private val autoMediaTree by lazy { AutoMediaTree(this) }

    @Volatile
    private var finished = false

    override fun onCreate() {
        super.onCreate()
        channel()
        // A widget can bring the service up before any activity ran: make sure
        // the process-wide watchdog (and with it the Net offline gate) is alive.
        ConnectivityMonitor.ensureStarted(applicationContext)
        val bridge = PlaybackHost.ensure(this)
        WidgetSync.start(this)
        setUpSession(bridge)
        runSuspendCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, buildNotification(bridge.state), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, buildNotification(bridge.state))
            }
        }.onSuccess { PlaybackHost.markForeground() }.onFailure {
            log.w("startForeground skipped in background/bind mode (${it.message}), service remaining active for Android Auto")
        }
        watch(bridge)
        log.i("service created with a media session, the app owns nothing once it leaves recents")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            log.w("restarted by the system with null intent, keeping session active")
            return START_STICKY
        }
        // Every start that can arrive through startForegroundService — the
        // widget, Android Auto, a media button, a session callback — must be
        // answered with a startForeground, whichever door it came in: a
        // service that was only bound (Auto's browser) never ran onCreate's
        // foreground leg while alive, and leaving the obligation unanswered is
        // what makes the system kill the app with "did not then call
        // Service.startForeground()" a few seconds later. The loudness and
        // transition refreshes and the cache sweep are excepted: they arrive
        // from the settings while nothing may be playing at all, and they
        // must not conjure the service (or its notification) out of a dead
        // player — with no live bridge they quietly leave again.
        if (intent.action != ACTION_STOP &&
            intent.action != ACTION_REFRESH_LOUDNESS &&
            intent.action != ACTION_REFRESH_TRANSITION &&
            intent.action != ACTION_CLEAR_APP_CACHE
        ) {
            promoteForeground(PlaybackHost.bridge?.state ?: ComposePlaybackState())
        }
        val session = session
        if (session != null && Intent.ACTION_MEDIA_BUTTON == intent.action) {
            MediaButtonReceiver.handleIntent(session, intent)
            return START_NOT_STICKY
        }
        when (intent.action) {
            ACTION_STOP -> {
                log.i("stop requested, leaving the foreground")
                stopPlayback()
                return START_NOT_STICKY
            }
            ACTION_REFRESH_LOUDNESS -> {
                val bridge = PlaybackHost.bridge
                if (bridge == null || bridge.state.trackUri.isBlank()) {
                    log.i("loudness refresh arrived to a dead player, leaving")
                    stopSelf(startId)
                } else {
                    bridge.refreshLoudness(intent.getBooleanExtra(EXTRA_LOUDNESS_REPORT, false))
                }
            }
            ACTION_REFRESH_TRANSITION -> {
                val bridge = PlaybackHost.bridge
                if (bridge == null || bridge.state.trackUri.isBlank()) {
                    log.i("transition refresh arrived to a dead player, leaving")
                    stopSelf(startId)
                } else {
                    bridge.refreshTransition()
                }
            }
            ACTION_CLEAR_APP_CACHE -> {
                // The sweep needs no player at all, and it may take seconds
                // on a full cache: it runs on the IO dispatcher and only a
                // clean one ends in the relaunch — every cache instance,
                // dead or live, goes down with the old process and the
                // fresh one is the only state a swept cache can be trusted
                // from. A failed sweep only says so and leaves the app
                // standing.
                scope.launch {
                    try {
                        AppCaches.clear(this@PlaybackService)
                        val said = getString(com.quackify.compose.R.string.cache_cleared)
                        log.i("app cache cleared from settings, relaunching")
                        Toast.makeText(this@PlaybackService, said, Toast.LENGTH_SHORT).show()
                        relaunchApp()
                    } catch (error: Exception) {
                        log.e("app cache clear failed: ${error.message}")
                        val failed = getString(com.quackify.compose.R.string.cache_clear_failed)
                        Toast.makeText(this@PlaybackService, failed, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            ACTION_TOGGLE -> PlaybackHost.bridge?.listener?.onPlayPause()
            ACTION_NEXT -> PlaybackHost.bridge?.listener?.onSkipNext()
            ACTION_PREVIOUS -> PlaybackHost.bridge?.listener?.onSkipPrevious()
            ACTION_LIKE -> PlaybackHost.bridge?.listener?.onLikeToggle()
            ACTION_SHUFFLE -> PlaybackHost.bridge?.listener?.onShuffleToggle()
            ACTION_REPEAT -> PlaybackHost.bridge?.listener?.onRepeatToggle()
            ACTION_REWIND_15 -> PlaybackHost.bridge?.listener?.onSkipSeek(-15_000L)
            ACTION_FORWARD_15 -> PlaybackHost.bridge?.listener?.onSkipSeek(15_000L)
            ACTION_REFRESH -> {
                val state = PlaybackHost.bridge?.state
                if (state != null) {
                    lastIdentity = ""
                    lastSessionStateKey = ""
                    notify(buildNotification(state))
                    val session = session
                    if (session != null) {
                        val progress = PlaybackHost.bridge?.progressSnapshot ?: com.quackify.app.PlaybackProgressSnapshot(0, 0)
                        updatePlaybackState(session, state, progress, true)
                    }
                }
            }
        }
        PlaybackHost.ensure(this)
        // A service kept alive by an Android Auto binding survives
        // PlaybackHost.reset() (account switch): pick up the new bridge.
        if (session != null && !finished) currentBridge()
        WidgetSync.start(this)
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        log.i("task removed, checking playback state")
        val isPlaying = PlaybackHost.bridge?.state?.isPlaying == true
        if (isPlaying) {
            log.i("playback active, keeping service alive for background/auto")
            return
        }
        stopPlayback()
        // The listening card dies with the process: nothing after this will
        // ever publish or clear again, and the service would otherwise keep
        // rendering the last frame on the profile until it times out.
        runSuspendCatching { RichPresenceLink.shutdownAndClear() }
        PlaybackHost.teardown(this)
        super.onTaskRemoved(rootIntent)
    }

    private fun stopPlayback() {
        finished = true
        watcher?.cancel()
        artJob?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        PlaybackHost.markBackground()
        getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = super.onBind(intent)

    override fun onDestroy() {
        log.i("service destroyed")
        finished = true
        runCatching { accountListening(listening = false) }
        watcher?.cancel()
        artJob?.cancel()
        // A destroyed service with no bridge left means playback is over for
        // good — teardown already ran or never started — so the listening
        // card must go with it; a live bridge keeps its own publisher.
        if (!PlaybackHost.started) {
            runSuspendCatching { RichPresenceLink.shutdownAndClear() }
        }
        scope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        PlaybackHost.markBackground()
        getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        session?.isActive = false
        session?.release()
        session = null
        PlaybackHost.release()
        super.onDestroy()
    }

    private fun channel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Playback", NotificationManager.IMPORTANCE_LOW),
        )
    }

    /**
     * The bridge every session callback drives. After PlaybackHost.reset()
     * (account switch) a service still bound by Android Auto kept steering
     * the released bridge it was set up with, so every control went to a
     * dead player until Auto reconnected; this resolves (and re-watches) the
     * live one instead.
     */
    private fun currentBridge(): PlaybackBridge? {
        val owned = ownedBridge
        if (finished) return owned
        val live = PlaybackHost.bridge ?: PlaybackHost.ensure(this)
        if (live !== owned) rebind(live)
        return live
    }

    private fun liveBridge(): PlaybackBridge = currentBridge() ?: PlaybackHost.ensure(this)

    private fun rebind(bridge: PlaybackBridge) {
        log.i("session rebound to the live bridge device=${bridge.deviceId}")
        ownedBridge = bridge
        watcher?.cancel()
        lastIdentity = ""
        watch(bridge)
    }

    private fun setUpSession(initial: PlaybackBridge) {
        ownedBridge = initial
        val session = MediaSessionCompat(this, "Quackify")
        this.session = session
        // A new session starts with no queue: send it on the first update.
        lastQueueKey = null
        lastQueueRef = null
        session.setFlags(MediaSessionCompat.FLAG_HANDLES_QUEUE_COMMANDS)
        session.setSessionActivity(contentIntent())
        session.setCallback(object : MediaSessionCompat.Callback() {

            override fun onPlay() {
                log.i("onPlay received")
                PlaybackHost.startService(this@PlaybackService)
                val live = liveBridge()
                if (live.state.trackUri.isNotBlank()) {
                    if (!live.state.isPlaying) live.listener.onPlayPause()
                } else {
                    live.armMediaButtonResume()
                }
            }

            override fun onPause() {
                log.i("onPause received")
                val live = liveBridge()
                if (live.state.isPlaying) live.listener.onPlayPause()
            }

            override fun onSkipToNext() {
                log.i("onSkipToNext received")
                PlaybackHost.startService(this@PlaybackService)
                liveBridge().listener.onSkipNext()
            }

            override fun onSkipToPrevious() {
                log.i("onSkipToPrevious received")
                PlaybackHost.startService(this@PlaybackService)
                liveBridge().listener.onSkipPrevious()
            }

            override fun onSeekTo(pos: Long) {
                liveBridge().listener.onSeek(pos)
            }

            override fun onRewind() {
                liveBridge().listener.onSkipSeek(-15_000L)
            }

            override fun onFastForward() {
                liveBridge().listener.onSkipSeek(15_000L)
            }

            override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
                log.i("onPlayFromMediaId received: mediaId=$mediaId")
                PlaybackHost.startService(this@PlaybackService)
                session?.let { s ->
                    val playback = PlaybackStateCompat.Builder()
                        .setActions(
                            PlaybackStateCompat.ACTION_PLAY or
                            PlaybackStateCompat.ACTION_PAUSE or
                            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                            PlaybackStateCompat.ACTION_STOP
                        )
                        .setState(PlaybackStateCompat.STATE_BUFFERING, 0L, 1.0f, SystemClock.elapsedRealtime())
                        .build()
                    s.setPlaybackState(playback)
                    // Set outside updatePlaybackState: the next update must
                    // not be skipped as unchanged.
                    lastSessionStateKey = ""
                }
                if (!mediaId.isNullOrBlank()) {
                    val live = liveBridge()
                    if (mediaId.startsWith("spotify:track:") || mediaId.startsWith("spotify:episode:")) {
                        val extraCtx = extras?.getString("com.spotify.music.extra.CONTEXT_URI")
                        val rawCtx = extraCtx?.takeIf { it.isNotBlank() } ?: autoMediaTree.lastBrowsedContext.takeIf { it.isNotBlank() } ?: ""
                        val validCtx = rawCtx.takeIf {
                            it.startsWith("spotify:playlist:") ||
                            it.startsWith("spotify:album:") ||
                            it.startsWith("spotify:artist:") ||
                            it.startsWith("spotify:show:") ||
                            it.startsWith("spotify:collection:") ||
                            it.startsWith("spotify:user:") ||
                            it.startsWith("spotify:search:")
                        }
                        if (!validCtx.isNullOrBlank()) {
                            live.listener.onPlayTrack(mediaId, validCtx, -1)
                        } else {
                            live.listener.onPlayUri(mediaId)
                        }
                    } else {
                        live.listener.onPlayUri(mediaId)
                    }
                } else {
                    onPlay()
                }
            }

            override fun onPlayFromSearch(query: String?, extras: Bundle?) {
                log.i("onPlayFromSearch received: query=$query")
                PlaybackHost.startService(this@PlaybackService)
                if (!query.isNullOrBlank()) {
                    val live = liveBridge()
                    if (query.startsWith("spotify:track:") || query.startsWith("spotify:episode:")) {
                        val ctx = autoMediaTree.lastBrowsedContext.takeIf { it.startsWith("spotify:search:") } ?: Search.searchUriOf(query)
                        live.listener.onPlayTrack(query, ctx, -1)
                    } else if (query.startsWith("spotify:")) {
                        live.listener.onPlayUri(query)
                    } else {
                        val searchContextUri = Search.searchUriOf(query)
                        autoMediaTree.lastBrowsedContext = searchContextUri
                        scope.launch {
                            try {
                                val results = Search.query(applicationContext, query)
                                val topPlayable = results?.top?.takeIf { it.uri.startsWith("spotify:track:") || it.uri.startsWith("spotify:episode:") }
                                    ?: results?.tracks?.firstOrNull()
                                if (topPlayable != null) {
                                    live.listener.onPlayTrack(topPlayable.uri, searchContextUri, -1)
                                } else {
                                    live.listener.onPlayUri(query)
                                }
                            } catch (e: Exception) {
                                log.e("onPlayFromSearch failed for '$query'", e)
                                live.listener.onPlayUri(query)
                            }
                        }
                    }
                } else {
                    onPlay()
                }
            }

            override fun onSkipToQueueItem(queueId: Long) {
                val idx = queueId.toInt()
                val live = liveBridge()
                val queue = live.state.queue
                if (idx in queue.indices) {
                    val track = queue[idx]
                    live.listener.onPlayTrack(track.uri, live.state.contextUri, idx)
                }
            }

            override fun onCustomAction(action: String?, extras: Bundle?) {
                val live = liveBridge()
                when (action) {
                    CUSTOM_LIKE -> live.listener.onLikeToggle()
                    CUSTOM_SHUFFLE -> live.listener.onShuffleToggle()
                    CUSTOM_REPEAT -> live.listener.onRepeatToggle()
                    CUSTOM_SEEK_BACK_15, "SEEK_15_SECONDS_BACK", "SEEK_BACK_15_ACTION" ->
                        live.listener.onSkipSeek(-15_000L)
                    CUSTOM_SEEK_FORWARD_15, "SEEK_15_SECONDS_FORWARD", "SEEK_FORWARD_15_ACTION" ->
                        live.listener.onSkipSeek(15_000L)
                }
            }

            override fun onStop() {
                log.i("session stopped, leaving the foreground")
                stopSelf()
            }
        })
        session.isActive = true
        sessionToken = session.sessionToken
        session.setExtras(Bundle().apply {
            putBoolean("android.media.session.extra.SLOT_RESERVATION_SKIP_TO_PREV", true)
            putBoolean("android.media.session.extra.SLOT_RESERVATION_SKIP_TO_NEXT", true)
        })
        val hasTrack = initial.state.trackUri.isNotBlank() || initial.state.title.isNotBlank()
        updatePlaybackState(session, initial.state, initial.progressSnapshot, hasTrack)
        setMetadata(session, initial.state, initial.progressSnapshot)
        if (hasTrack) {
            val cover = initial.state.coverUrl.ifBlank { initial.coverUrlFor(initial.state.trackUri) }
            maybeLoadArt(initial.state.trackUri, cover)
        }
    }

    /**
     * Listening-time accounting: when the current stretch of local listening
     * was last counted (elapsed realtime), 0 while nothing plays here.
     */
    private var listenMarkAt = 0L

    /**
     * Adds listening time to the stats as it is heard on this device.
     *
     * This used to be a 10-second loop in the main screen's composition: it
     * stopped counting whenever the activity was gone (playback carries on
     * in this service), dropped the partial chunk at every pause, and also
     * counted music playing on another Connect device. Here the elapsed
     * time is counted while this device plays, flushed every
     * [LISTEN_FLUSH_MS] and at every stop.
     */
    private fun accountListening(listening: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (listenMarkAt == 0L) {
            if (listening) listenMarkAt = now
            return
        }
        val elapsed = now - listenMarkAt
        if (listening && elapsed < LISTEN_FLUSH_MS) return
        // Position ticks arrive twice a second while playing; a longer gap
        // means updates stopped arriving, so it is not counted in full.
        PlayStats.addPlayedMs(applicationContext, elapsed.coerceIn(0L, LISTEN_STEP_CAP_MS))
        listenMarkAt = if (listening) now else 0L
    }

    private fun promoteForeground(state: ComposePlaybackState) {
        runSuspendCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, buildNotification(state), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, buildNotification(state))
            }
        }.onSuccess { PlaybackHost.markForeground() }.onFailure {
            log.w("promoteForeground skipped: ${it.message}")
        }
    }

    /**
     * What the session's playback state last said. Controllers extrapolate
     * the position from (position, update time, speed), so the state is only
     * re-sent when something in it changed or the real position drifted from
     * that extrapolation (a seek, a stall) - not on every position tick, each
     * of which was a binder call fanned out to the notification, the lock
     * screen, Bluetooth and every connected controller. The key includes the
     * session's identity, so a recreated session always gets its first state.
     */
    private var lastSessionStateKey = ""
    private var lastSessionPositionMs = 0L
    private var lastSessionAtElapsedMs = 0L
    private var lastSessionSpeed = 0f

    private fun watch(bridge: PlaybackBridge) {
        watcher = scope.launch {
            snapshotFlow { PlaybackHost.generation.value }.collectLatest {
                val live = PlaybackHost.bridge ?: return@collectLatest
                coroutineScope {
                    launch {
                        snapshotFlow { live.state }.collect { state ->
                            apply(state, live.progressSnapshot)
                        }
                    }
                    launch {
                        snapshotFlow { live.progressSnapshot }.collect { progress ->
                            apply(live.state, progress)
                        }
                    }
                }
            }
        }
    }

    /** Key of the queue last pushed to the session, so progress ticks do not re-send it. */
    private var lastQueueKey: String? = null

    /**
     * The queue list the key above was built from. Ticks hand over the same
     * list object, so it is compared by reference first and the 50-row key
     * string is only rebuilt when the list really was replaced.
     */
    private var lastQueueRef: List<*>? = null

    private fun apply(state: ComposePlaybackState, progress: PlaybackProgressSnapshot) {
        if (finished) return

        // Last.fm playback integration. Missing credentials/session never
        // interrupts normal playback.
        val lastFmSettings =
            com.quackify.app.lastfm.LastFmSettings.load(applicationContext)

        val credentialsFingerprint =
            lastFmSettings.apiKey.trim() + "\u0000" + lastFmSettings.sharedSecret.trim()
        if (credentialsFingerprint != lastFmCredentialsFingerprint) {
            // Discard the cached client when the user's credentials change.
            lastFmScrobbler?.reset()
            lastFmScrobbler = null
            lastFmCredentialsFingerprint = credentialsFingerprint
        }
        if (com.quackify.app.lastfm.LastFmRuntime.isConfigured(
                lastFmSettings.apiKey,
                lastFmSettings.sharedSecret
            )
        ) {
            runSuspendCatching {
                val scrobbler = lastFmScrobbler
                    ?: com.quackify.app.lastfm.LastFmPlaybackScrobbler(
                        applicationContext,
                        com.quackify.app.lastfm.LastFmRuntime.client(
                            lastFmSettings.apiKey,
                            lastFmSettings.sharedSecret
                        ),
                        scope
                    ).also { lastFmScrobbler = it }

                val track = if (
                    state.trackUri.startsWith("spotify:track:")
                ) {
                    com.quackify.app.lastfm.LastFmTrack(
                        identity = state.trackUri,
                        title = state.title,
                        artist = state.artist,
                        durationMs = progress.durationMs
                    )
                } else {
                    null
                }

                scrobbler.onPlaybackUpdate(
                    track = track,
                    isPlaying = state.isPlaying,
                    positionMs = progress.positionMs,
                    sessionKey = com.quackify.app.lastfm.LastFmSecureStore
                        .getSessionKey(applicationContext)
                )
            }.onFailure {
                log.w("Last.fm playback integration failed: ${it.message}")
            }
        }

        val hasTrack = state.trackUri.isNotBlank() || state.title.isNotBlank()
        val session = session ?: return
        log.d("apply: track='${state.title}' playing=${state.isPlaying} buffering=${state.isBuffering} pos=${progress.positionMs}/${progress.durationMs}")
        accountListening(listening = hasTrack && state.isPlaying && !state.isBuffering && !state.controllingRemote)
        updatePlaybackState(session, state, progress, hasTrack)
        syncPlaybackRouting(state)
        stampEpisodeProgress(state, progress)

        // The queue only changes on track/queue edits; re-sending 50 parcelled
        // descriptions on every progress tick was pure binder churn.
        val queueChanged = state.queue !== lastQueueRef
        lastQueueRef = state.queue
        val queueKey = if (queueChanged || lastQueueKey == null) {
            state.queue.take(50).joinToString("\u0001") { "${it.uri}|${it.title}|${it.artist}|${it.imageUrl}" }
        } else {
            lastQueueKey
        }
        if (queueKey != lastQueueKey) {
            lastQueueKey = queueKey
            val queueItems = state.queue.take(50).mapIndexed { index, track ->
                val desc = MediaDescriptionCompat.Builder()
                    .setMediaId(track.uri)
                    .setTitle(track.title)
                    .setSubtitle(track.artist)
                    .apply {
                        val img = resolveRemoteImageUrl(track.imageUrl?.takeIf { it.isNotBlank() })
                        if (img != null) setIconUri(android.net.Uri.parse(img))
                    }
                    .build()
                MediaSessionCompat.QueueItem(desc, index.toLong())
            }
            session.setQueue(queueItems)
        }

        val isEpisode = state.trackUri.startsWith("spotify:episode:") || state.contextUri.startsWith("spotify:show:")

        val effectiveCover = state.coverUrl.ifBlank { PlaybackHost.bridge?.coverUrlFor(state.trackUri).orEmpty() }
        val resolvedCover = resolveRemoteImageUrl(effectiveCover).orEmpty()
        val hasArt = currentArt != null && currentArtTrackUri == state.trackUri && currentArtUrl == resolvedCover
        val identity = "${state.trackUri}|${state.title}|${state.artist}|" +
            "$resolvedCover|${state.isPlaying}|" +
            "${state.contextLabel}|$hasArt|" +
            "${state.isLiked}|${state.shuffleMode}|${state.repeatMode}|$isEpisode|" +
            "${state.albumName}|${state.albumUri}|" +
            "${state.controllingRemote}|${state.activeDeviceId}|${state.activeDeviceName}"
        if (identity == lastIdentity) {
            // State/progress ticks are also an opportunity to recover a failed cover.
            if (hasTrack && resolvedCover.isNotBlank() && resolvedCover == artRefused &&
                SystemClock.elapsedRealtime() >= artRetryAt
            ) maybeLoadArt(state.trackUri, resolvedCover)
            return
        }
        lastIdentity = identity
        log.i("setMetadata: title='${state.title}' artist='${state.artist}' playing=${state.isPlaying}")
        setMetadata(session, state, progress)
        if (hasTrack) {
            maybeLoadArt(state.trackUri, resolvedCover)
            maybeResolveAlbumMeta(state)
        }
        if (state.isPlaying) {
            promoteForeground(state)
            if (hasTrack && state.trackUri.isNotBlank() && state.trackUri != lastRecordedTrack) {
                lastRecordedTrack = state.trackUri
                runSuspendCatching {
                    PlayHistory.record(
                        applicationContext,
                        TrackItem(
                            title = state.title,
                            artist = state.artist,
                            uri = state.trackUri,
                            imageUrl = state.coverUrl.takeIf { it.isNotBlank() },
                            artistUri = state.artistUri,
                            albumUri = state.albumUri,
                            isExplicit = state.explicit,
                            durationMs = progress.durationMs,
                        ),
                        System.currentTimeMillis(),
                    )
                }
                val ctxUri = state.contextUri
                if (ctxUri.startsWith("spotify:playlist:")) {
                    val title = state.contextLabel.ifBlank { "Playlist" }
                    PlayStats.tallyPlaylist(applicationContext, ctxUri, title)
                }
            }
        }
        notify(buildNotification(state))
    }

    /**
     * While another device holds the stream the phone is only the remote's
     * controller: the session says so, which drops the "This phone" output
     * chip the media card would otherwise wear while the sound actually
     * plays elsewhere, and the hardware volume keys land on the remote
     * through its own volume steps. Local playback takes the session back
     * to the phone's own output.
     */
    private fun syncPlaybackRouting(state: ComposePlaybackState) {
        val session = this.session ?: return
        val activeId = state.activeDeviceId.takeIf { state.controllingRemote && it.isNotBlank() }
        if (activeId == remoteRoutingDeviceId) {
            val device = state.devices.firstOrNull { it.id == activeId }
            if (device != null && device.canControlVolume) {
                remoteVolumeProvider?.setCurrentVolume(device.volume)
            }
            return
        }
        if (activeId == null) {
            if (remoteRoutingDeviceId != null) {
                session.setPlaybackToLocal(AudioManager.STREAM_MUSIC)
                remoteRoutingDeviceId = null
                remoteVolumeProvider = null
            }
            return
        }
        val device = state.devices.firstOrNull { it.id == activeId }
        val controllable = device?.canControlVolume ?: true
        val steps = device?.volumeSteps?.takeIf { it > 0 } ?: 64
        val provider = object : VolumeProviderCompat(
            if (controllable) VolumeProviderCompat.VOLUME_CONTROL_ABSOLUTE
            else VolumeProviderCompat.VOLUME_CONTROL_FIXED,
            steps,
            (device?.volume ?: 0).coerceIn(0, steps)
        ) {
            override fun onSetVolumeTo(value: Int) {
                pushRemoteVolume(value)
            }

            override fun onAdjustVolume(direction: Int) {
                pushRemoteVolume((currentVolume + direction).coerceIn(0, maxVolume))
            }
        }
        remoteVolumeProvider = provider
        remoteRoutingDeviceId = activeId
        session.setPlaybackToRemote(provider)
    }

    private fun pushRemoteVolume(step: Int) {
        val deviceId = remoteRoutingDeviceId ?: return
        val steps = remoteVolumeProvider?.maxVolume ?: 0
        if (steps <= 0) return
        val level = (step * 65535 / steps).coerceIn(0, 65535)
        PlaybackHost.bridge?.setRemoteVolume(deviceId, level)
    }

    /** Episode position stamping: which episode, when, and whether it was playing. */
    private var stampedEpisodeUri = ""
    private var stampedAtElapsedMs = 0L
    private var stampedWhilePlaying = false

    /**
     * Keeps the home page's heard-share line for the episode on deck current:
     * a stamp every [EPISODE_STAMP_EVERY_MS] while it plays, and one more the
     * moment it pauses, so the line lands where listening stopped.
     *
     * This used to sit inside the once-per-track history block, so each
     * episode was stamped exactly once, at the position it started from, and
     * the line never moved while it played.
     */
    private fun stampEpisodeProgress(state: ComposePlaybackState, progress: PlaybackProgressSnapshot) {
        val uri = state.trackUri
        if (!uri.startsWith("spotify:episode:") || progress.durationMs <= 0L) return
        val now = SystemClock.elapsedRealtime()
        val live = state.isPlaying && !state.isBuffering
        val due = when {
            live -> uri != stampedEpisodeUri || !stampedWhilePlaying ||
                now - stampedAtElapsedMs >= EPISODE_STAMP_EVERY_MS
            // Paused (or stalled) after playing: land the exact spot once.
            else -> uri == stampedEpisodeUri && stampedWhilePlaying
        }
        if (!due) return
        stampedEpisodeUri = uri
        stampedAtElapsedMs = now
        stampedWhilePlaying = live
        runCatching {
            EpisodeProgressStore.stamp(applicationContext, uri, progress.positionMs, progress.durationMs)
        }
        stampClock++
        if (stampClock >= STAMP_BUMP_EVERY || !live) {
            stampClock = 0
            // The home shelf reads the store once per history change; the
            // service stamps it on its own clock, so the shelf needs telling
            // every few stamps or a cold start never learns where the
            // episode stands.
            com.quackify.app.HomeProgressRelay.bump()
        }
    }

    /**
     * Position, duration and the play state ride the session's playback
     * state; the system extrapolates the seekbar between updates, so this is
     * cheap to call at the bridge's ~1Hz without touching the notification.
     */
    private fun updatePlaybackState(
        session: MediaSessionCompat,
        state: ComposePlaybackState,
        progress: PlaybackProgressSnapshot,
        hasTrack: Boolean,
    ) {
        val playing = state.isPlaying
        val isEpisode = state.trackUri.startsWith("spotify:episode:") || state.contextUri.startsWith("spotify:show:")
        var actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID or
            PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH or
            PlaybackStateCompat.ACTION_SKIP_TO_QUEUE_ITEM or
            PlaybackStateCompat.ACTION_STOP
        if (state.repeatMode != RepeatMode.REPEAT_ONE) {
            actions = actions or PlaybackStateCompat.ACTION_SKIP_TO_NEXT
        }
        // The seek permission is sticky per track: right after a seek the
        // refresh that answers it can carry a transient disallow flag, and
        // re-posting without ACTION_SEEK_TO is what made the seekbar (with
        // it, on some skins, the whole control row) vanish mid-drag. A track
        // change or an ad clears it; the bridge still refuses seeks that are
        // genuinely not allowed.
        if (state.remoteCanSeek) seekShownForTrack = state.trackUri
        val seekAllowed = state.remoteCanSeek ||
                (seekShownForTrack.isNotEmpty() && seekShownForTrack == state.trackUri)
        if (seekAllowed) {
            actions = actions or PlaybackStateCompat.ACTION_SEEK_TO
        }
        if (isEpisode) {
            actions = actions or PlaybackStateCompat.ACTION_REWIND or PlaybackStateCompat.ACTION_FAST_FORWARD
        }
        val playback = PlaybackStateCompat.Builder()
            .setActions(actions)

        val activeIdx = state.queue.indexOfFirst { it.uri == state.trackUri }
        if (activeIdx >= 0) {
            playback.setActiveQueueItemId(activeIdx.toLong())
        }

        val config = PlayerButtonsStore.load(this)
        if (config.andAutoEnabled) {
            if (isEpisode) {
                playback.addCustomAction(
                    PlaybackStateCompat.CustomAction.Builder(
                        CUSTOM_SEEK_BACK_15,
                        "Rewind 15s",
                        R.drawable.encore_icon_seek_back_15,
                    ).build()
                )
                playback.addCustomAction(
                    PlaybackStateCompat.CustomAction.Builder(
                        CUSTOM_SEEK_FORWARD_15,
                        "Forward 15s",
                        R.drawable.encore_icon_seek_forward_15,
                    ).build()
                )
            } else {
                val addedActions = mutableSetOf<String>()
                for (action in config.slots) {
                    if (addedActions.contains(action.token)) continue
                    when (action) {
                        PlayerButtonAction.FAV -> {
                            playback.addCustomAction(
                                PlaybackStateCompat.CustomAction.Builder(
                                    CUSTOM_LIKE, if (state.isLiked) "Unlike" else "Like",
                                    if (state.isLiked) R.drawable.ic_notif_like_on else R.drawable.ic_notif_like
                                ).build()
                            )
                            addedActions.add(action.token)
                        }
                        PlayerButtonAction.SHUFFLE -> {
                            if (state.remoteCanShuffle) {
                                val resId = resolveShuffleAsset(state.shuffleMode)
                                playback.addCustomAction(
                                    PlaybackStateCompat.CustomAction.Builder(
                                        CUSTOM_SHUFFLE,
                                        resolveShuffleLabel(state.shuffleMode),
                                        resId,
                                    ).build()
                                )
                                addedActions.add(action.token)
                            }
                        }
                        PlayerButtonAction.REPEAT -> {
                            if (state.remoteCanRepeat) {
                                val resId = resolveRepeatAsset(state.repeatMode)
                                playback.addCustomAction(
                                    PlaybackStateCompat.CustomAction.Builder(
                                        CUSTOM_REPEAT,
                                        resolveRepeatLabel(state.repeatMode),
                                        resId,
                                    ).build()
                                )
                                addedActions.add(action.token)
                            }
                        }
                        else -> {}
                    }
                }
            }
        }
        val now = SystemClock.elapsedRealtime()
        val playbackState = when {
            state.isBuffering -> PlaybackStateCompat.STATE_BUFFERING
            playing -> PlaybackStateCompat.STATE_PLAYING
            hasTrack -> PlaybackStateCompat.STATE_PAUSED
            else -> PlaybackStateCompat.STATE_NONE
        }
        val speed = if (playing && !state.isBuffering) state.playbackSpeed else 0.0f
        playback.setState(
            playbackState,
            progress.positionMs,
            speed,
            now,
        )
        val built = playback.build()
        val key = buildString {
            append(System.identityHashCode(session)).append('|')
            append(playbackState).append('|').append(actions).append('|')
            append(activeIdx).append('|').append(speed)
            built.customActions.orEmpty().forEach { action ->
                append('|').append(action.action).append(':').append(action.name).append(':').append(action.icon)
            }
        }
        val expectedPositionMs = lastSessionPositionMs +
            ((now - lastSessionAtElapsedMs) * lastSessionSpeed).toLong()
        val drift = kotlin.math.abs(progress.positionMs - expectedPositionMs)
        if (key == lastSessionStateKey && drift < SESSION_POSITION_DRIFT_MS) return
        lastSessionStateKey = key
        lastSessionPositionMs = progress.positionMs
        lastSessionAtElapsedMs = now
        lastSessionSpeed = speed
        session.setPlaybackState(built)
    }

    private fun setMetadata(
        session: MediaSessionCompat,
        state: ComposePlaybackState,
        progress: PlaybackProgressSnapshot,
    ) {
        val title = state.title.ifBlank { "Quackify" }
        val artist = state.artist.ifBlank { "Ready to play" }
        val album = albumTitleFor(state)
        val albumArtist = albumArtistFor(state)
        val duration = if (progress.durationMs > 0L) progress.durationMs else -1L

        val effectiveCover = state.coverUrl.ifBlank { PlaybackHost.bridge?.coverUrlFor(state.trackUri).orEmpty() }
        val resolvedCover = resolveRemoteImageUrl(effectiveCover).orEmpty()
        val matchingArt = if (currentArt != null && currentArtTrackUri == state.trackUri && currentArtUrl == resolvedCover) {
            currentArt
        } else {
            null
        }

        val metadata = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, state.trackUri)
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, album)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ARTIST, albumArtist)
            .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, title)
            .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, artist)
            .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_DESCRIPTION, album)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, duration)
        if (resolvedCover.isNotBlank()) {
            metadata.putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, resolvedCover)
            metadata.putString(MediaMetadataCompat.METADATA_KEY_ART_URI, resolvedCover)
            metadata.putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI, resolvedCover)
        }
        if (matchingArt != null) {
            metadata.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, matchingArt)
            metadata.putBitmap(MediaMetadataCompat.METADATA_KEY_ART, matchingArt)
            metadata.putBitmap(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON, matchingArt)
        }
        session.setMetadata(metadata.build())
    }

    private fun albumTitleFor(state: ComposePlaybackState): String {
        state.albumName.takeIf { it.isNotBlank() }?.let { return it }
        val albumUri = state.albumUri
        if (albumUri.isNotBlank() && state.queueContext == albumUri && state.contextLabel.isNotBlank()) {
            return state.contextLabel
        }
        return albumMeta[albumUri]?.first.orEmpty()
    }

    private fun albumArtistFor(state: ComposePlaybackState): String =
        albumMeta[state.albumUri]?.second.orEmpty()

    private fun maybeResolveAlbumMeta(state: ComposePlaybackState) {
        val albumUri = state.albumUri.takeIf { it.startsWith("spotify:album:") } ?: return
        synchronized(albumMetaInFlight) {
            if (albumMeta.containsKey(albumUri)) return
            if (!albumMetaInFlight.add(albumUri)) return
        }
        scope.launch {
            val detail = withContext(Dispatchers.IO) {
                runSuspendCatching { Krespot.albums.album(applicationContext, albumUri) }.getOrNull()
            }
            synchronized(albumMetaInFlight) { albumMetaInFlight.remove(albumUri) }
            if (finished) return@launch
            if (detail == null) {
                albumMeta[albumUri] = "" to ""
                return@launch
            }
            albumMeta[albumUri] = detail.title to detail.artists
            val currentBridge = PlaybackHost.bridge ?: return@launch
            val currentState = currentBridge.state
            if (currentState.trackUri != state.trackUri) return@launch
            val session = session ?: return@launch
            setMetadata(session, currentState, currentBridge.progressSnapshot)
            lastIdentity = ""
            notify(buildNotification(currentState))
        }
    }

    private fun maybeLoadArt(trackUri: String, rawUrl: String) {
        val effective = rawUrl.ifBlank { PlaybackHost.bridge?.coverUrlFor(trackUri).orEmpty() }
        val target = resolveRemoteImageUrl(effective).orEmpty()
        if (trackUri.isBlank() || target.isBlank()) {
            artJob?.cancel()
            currentArtTrackUri = ""
            currentArtUrl = ""
            currentArt = null
            artRefused = ""
            artRetryAt = 0L
            return
        }
        if (currentArt != null && currentArtTrackUri == trackUri && currentArtUrl == target) return
        if (currentArtTrackUri == trackUri && currentArtUrl == target && artJob?.isActive == true) return
        if (target == artRefused && SystemClock.elapsedRealtime() < artRetryAt) return

        currentArtTrackUri = trackUri
        currentArtUrl = target
        currentArt = null
        artJob?.cancel()
        artJob = scope.launch {
            val bitmap = withContext(Dispatchers.IO) { fetchArt(target) }
            if (finished || currentArtTrackUri != trackUri || currentArtUrl != target) return@launch
            if (bitmap == null) {
                artRefused = target
                artRetryAt = SystemClock.elapsedRealtime() + 30_000L
                log.w("cover '${target.takeLast(28)}' could not be decoded, the notification stays bare")
                return@launch
            }
            val currentBridge = PlaybackHost.bridge ?: return@launch
            val currentState = currentBridge.state
            val progress = currentBridge.progressSnapshot
            if (currentState.trackUri != trackUri) {
                log.i("cover decoded for '${trackUri.takeLast(12)}' but player is now at '${currentState.trackUri.takeLast(12)}', discarding")
                return@launch
            }
            artRefused = ""
            artRetryAt = 0L
            currentArt = bitmap
            val session = session
            if (session != null) {
                setMetadata(session, currentState, progress)
            }
            lastIdentity = ""
            notify(buildNotification(currentState))
        }
    }

    /** Covers are public CDN images; ~512px is all a notification card wants. */
    private fun fetchArt(rawUrl: String): Bitmap? = runSuspendCatching {
        val resolved = resolveRemoteImageUrl(rawUrl) ?: return null
        val connection = URL(resolved).openConnection() as HttpURLConnection
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        connection.instanceFollowRedirects = true
        try {
            val bytes = connection.inputStream.use { it.readBytes() }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 512 || bounds.outHeight / (sample * 2) >= 512) {
                sample *= 2
            }
            BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        } finally {
            connection.disconnect()
        }
    }.getOrNull()

    private fun buildNotification(state: ComposePlaybackState): android.app.Notification {
        val hasTrack = state.trackUri.isNotBlank() || state.title.isNotBlank()
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_duck)
            .setContentIntent(contentIntent())
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        if (!hasTrack) {
            return builder
                .setContentTitle("Quackify")
                .setContentText("Nothing playing")
                .setStyle(
                    MediaNotificationCompat.MediaStyle()
                        .setMediaSession(session?.sessionToken)
                )
                .build()
        }
        val effectiveCover = state.coverUrl.ifBlank { PlaybackHost.bridge?.coverUrlFor(state.trackUri).orEmpty() }
        val resolvedCover = resolveRemoteImageUrl(effectiveCover).orEmpty()
        val matchingArt = if (currentArt != null && currentArtTrackUri == state.trackUri && currentArtUrl == resolvedCover) {
            currentArt
        } else {
            null
        }

        builder
            .setContentTitle(state.title.ifBlank { "Unknown track" })
            .setContentText(state.artist.ifBlank { "Unknown artist" })
            .setLargeIcon(matchingArt)
        if (state.controllingRemote && state.activeDeviceName.isNotBlank()) {
            builder.setSubText(state.activeDeviceName)
        } else if (state.contextLabel.isNotBlank()) {
            builder.setSubText(state.contextLabel)
        }
        val isEpisode = state.trackUri.startsWith("spotify:episode:") || state.contextUri.startsWith("spotify:show:")
        if (isEpisode) {
            builder.addAction(R.drawable.ic_notif_previous, "Previous", servicePending(ACTION_PREVIOUS))
            builder.addAction(R.drawable.encore_icon_seek_back_15, "Rewind 15s", servicePending(ACTION_REWIND_15))
            builder.addAction(
                if (state.isPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play,
                if (state.isPlaying) "Pause" else "Play",
                servicePending(ACTION_TOGGLE),
            )
            builder.addAction(R.drawable.encore_icon_seek_forward_15, "Forward 15s", servicePending(ACTION_FORWARD_15))
            if (state.repeatMode != RepeatMode.REPEAT_ONE) {
                builder.addAction(R.drawable.ic_notif_next, "Next", servicePending(ACTION_NEXT))
            }

            builder.setStyle(
                MediaNotificationCompat.MediaStyle()
                    .setMediaSession(session?.sessionToken)
                    .setShowActionsInCompactView(1, 2, 3)
            )
            return builder.build()
        }

        val config = PlayerButtonsStore.load(this)
        val nonNoneSlots = config.slots.filter { it != PlayerButtonAction.NONE }
        val slotsToUse = if (nonNoneSlots.isEmpty()) PlayerButtonsConfig.DEFAULT_SLOTS else nonNoneSlots

        // The compact view wants the ACTION indices — the positions among the
        // buttons actually added — not the slot positions. Comparing the two
        // used to drop play/pause or next from the compact row whenever an
        // empty slot sat in front of them, so the notification's controls
        // went missing for those layouts.
        val addedActionIndices = mutableListOf<Int>()
        var actionIdx = 0
        var prevActionIdx = -1
        var playActionIdx = -1
        var nextActionIdx = -1
        for (action in slotsToUse) {
            when (action) {
                PlayerButtonAction.PLAY -> {
                    builder.addAction(
                        if (state.isPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play,
                        if (state.isPlaying) "Pause" else "Play",
                        servicePending(ACTION_TOGGLE),
                    )
                    addedActionIndices.add(actionIdx)
                    playActionIdx = actionIdx
                    actionIdx++
                }
                PlayerButtonAction.PREV -> {
                    builder.addAction(R.drawable.ic_notif_previous, "Previous", servicePending(ACTION_PREVIOUS))
                    addedActionIndices.add(actionIdx)
                    prevActionIdx = actionIdx
                    actionIdx++
                }
                PlayerButtonAction.NEXT -> {
                    if (state.repeatMode != RepeatMode.REPEAT_ONE) {
                        builder.addAction(R.drawable.ic_notif_next, "Next", servicePending(ACTION_NEXT))
                        addedActionIndices.add(actionIdx)
                        nextActionIdx = actionIdx
                        actionIdx++
                    }
                }
                PlayerButtonAction.FAV -> {
                    builder.addAction(
                        if (state.isLiked) R.drawable.ic_notif_like_on else R.drawable.ic_notif_like,
                        if (state.isLiked) "Unlike" else "Like",
                        servicePending(ACTION_LIKE),
                    )
                    addedActionIndices.add(actionIdx)
                    actionIdx++
                }
                PlayerButtonAction.REPEAT -> {
                    val resId = resolveRepeatAsset(state.repeatMode)
                    builder.addAction(
                        resId,
                        resolveRepeatLabel(state.repeatMode),
                        servicePending(ACTION_REPEAT),
                    )
                    addedActionIndices.add(actionIdx)
                    actionIdx++
                }
                PlayerButtonAction.SHUFFLE -> {
                    val resId = resolveShuffleAsset(state.shuffleMode)
                    builder.addAction(
                        resId,
                        resolveShuffleLabel(state.shuffleMode),
                        servicePending(ACTION_SHUFFLE),
                    )
                    addedActionIndices.add(actionIdx)
                    actionIdx++
                }
                PlayerButtonAction.NONE -> {}
            }
        }

        val compactIndices = mutableListOf<Int>()
        if (playActionIdx >= 0) {
            if (prevActionIdx >= 0) compactIndices.add(prevActionIdx)
            compactIndices.add(playActionIdx)
            if (nextActionIdx >= 0) compactIndices.add(nextActionIdx)
        }
        val finalCompact = if (compactIndices.isNotEmpty()) {
            compactIndices.sorted().take(3).toIntArray()
        } else {
            addedActionIndices.take(3).toIntArray()
        }

        builder.setStyle(
            MediaNotificationCompat.MediaStyle()
                .setMediaSession(session?.sessionToken)
                .setShowActionsInCompactView(*finalCompact)
        )
        return builder.build()
    }

    private fun contentIntent(): PendingIntent {
        val open = Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .putExtra(EXTRA_OPEN_PLAYER, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(this, 0, open, pendingFlags())
    }

    private fun servicePending(action: String): PendingIntent =
        PendingIntent.getService(
            this,
            action.hashCode(),
            Intent(this, PlaybackService::class.java).setAction(action),
            pendingFlags(),
        )

    private fun pendingFlags(): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    private fun notify(notification: android.app.Notification) {
        if (finished) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun resolveRepeatAsset(mode: RepeatMode): Int = when (mode) {
        RepeatMode.REPEAT_ONE -> R.drawable.repone
        RepeatMode.REPEAT_ALL -> R.drawable.repon
        RepeatMode.OFF -> R.drawable.repoff
    }

    private fun resolveShuffleAsset(mode: ShuffleMode): Int = when (mode) {
        ShuffleMode.SMART_SHUFFLE -> R.drawable.smart_shuffle
        ShuffleMode.SHUFFLE -> R.drawable.shuffle
        ShuffleMode.OFF -> R.drawable.shuffleoff
    }

    private fun resolveRepeatLabel(mode: RepeatMode): String = when (mode) {
        RepeatMode.REPEAT_ONE -> "Repeat One"
        RepeatMode.REPEAT_ALL -> "Repeat All"
        RepeatMode.OFF -> "Repeat Off"
    }

    private fun resolveShuffleLabel(mode: ShuffleMode): String = when (mode) {
        ShuffleMode.SMART_SHUFFLE -> "Smart Shuffle"
        ShuffleMode.SHUFFLE -> "Shuffle On"
        ShuffleMode.OFF -> "Shuffle Off"
    }

    override fun onGetRoot(
        clientPackageName: String,
        clientUid: Int,
        rootHints: Bundle?
    ): BrowserRoot? = autoMediaTree.getRoot(clientPackageName, clientUid, rootHints)

    override fun onLoadChildren(
        parentId: String,
        result: Result<List<MediaBrowserCompat.MediaItem>>
    ) {
        autoMediaTree.loadChildren(parentId, result, scope)
    }

    override fun onSearch(
        query: String,
        extras: Bundle?,
        result: Result<List<MediaBrowserCompat.MediaItem>>
    ) {
        autoMediaTree.search(query, extras, result, scope)
    }

    companion object {
        private const val STAMP_BUMP_EVERY = 2

        /** How often the episode on deck has its position stamped while it plays. */
        private const val EPISODE_STAMP_EVERY_MS = 10_000L

        const val ROOT_ID = AutoMediaTree.ROOT_ID
        const val TAB_HOME = AutoMediaTree.TAB_HOME
        const val TAB_RECENTS = AutoMediaTree.TAB_RECENTS
        const val TAB_BROWSE = AutoMediaTree.TAB_BROWSE
        const val TAB_LIBRARY = AutoMediaTree.TAB_LIBRARY
        const val NODE_LIBRARY_PLAYLISTS = AutoMediaTree.NODE_LIBRARY_PLAYLISTS
        const val NODE_LIBRARY_ALBUMS = AutoMediaTree.NODE_LIBRARY_ALBUMS
        const val NODE_LIBRARY_ARTISTS = AutoMediaTree.NODE_LIBRARY_ARTISTS
        const val NODE_LIBRARY_PODCASTS = AutoMediaTree.NODE_LIBRARY_PODCASTS
                const val ACTION_STOP = "com.quackify.app.STOP"
        const val ACTION_REFRESH = "com.quackify.app.REFRESH"
        const val EXTRA_OPEN_PLAYER = "com.quackify.app.OPEN_PLAYER"
        /** How often heard time is added to the listening stats while playing. */
        private const val LISTEN_FLUSH_MS = 30_000L
        /** The most one accounting step may add (see accountListening). */
        private const val LISTEN_STEP_CAP_MS = 120_000L
        private const val ACTION_TOGGLE = "com.quackify.app.TOGGLE"
        /** Set from the settings screen (a different module), so the string
         *  is the contract: the ui sends the same literal. */
        const val ACTION_REFRESH_LOUDNESS = "com.quackify.app.REFRESH_LOUDNESS"
        /** Set on the refresh intent by the target-loudness pick, so the
         *  bridge answers with the feedback the shell toasts. Same contract
         *  as the action above: the ui sends the same literal. */
        const val EXTRA_LOUDNESS_REPORT = "com.quackify.app.LOUDNESS_REPORT"
        /** Same contract as the loudness one: the settings fire it when the
         *  automix or crossfade value moves under a live track. */
        const val ACTION_REFRESH_TRANSITION = "com.quackify.app.REFRESH_TRANSITION"
        /** Same contract again: the About row's confirmation sheet fires it. */
        const val ACTION_CLEAR_APP_CACHE = "com.quackify.app.CLEAR_APP_CACHE"
        private const val ACTION_NEXT = "com.quackify.app.NEXT"
        private const val ACTION_PREVIOUS = "com.quackify.app.PREVIOUS"
        private const val ACTION_LIKE = "com.quackify.app.LIKE"
        private const val ACTION_SHUFFLE = "com.quackify.app.SHUFFLE"
        private const val ACTION_REPEAT = "com.quackify.app.REPEAT"
        const val ACTION_REWIND_15 = "com.quackify.app.REWIND_15"
        const val ACTION_FORWARD_15 = "com.quackify.app.FORWARD_15"
        private const val CUSTOM_LIKE = "com.quackify.app.custom.LIKE"
        private const val CUSTOM_SHUFFLE = "com.quackify.app.custom.SHUFFLE"
        private const val CUSTOM_REPEAT = "com.quackify.app.custom.REPEAT"
        private const val CUSTOM_SEEK_BACK_15 = "com.quackify.app.custom.SEEK_BACK_15"
        private const val CUSTOM_SEEK_FORWARD_15 = "com.quackify.app.custom.SEEK_FORWARD_15"
        const val CHANNEL = "quackify-playback"
        const val NOTIFICATION_ID = 1

        /**
         * How far the real position may stray from what controllers
         * extrapolate before the session's playback state is re-sent.
         * Position reports come every ~500ms, so this sits above that jitter.
         */
        private const val SESSION_POSITION_DRIFT_MS = 1_500L
    }
}

