package com.quackify.compose.downloads

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import android.net.Uri
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.quackify.backend.connect.command.AudioFile
import com.quackify.backend.connect.command.CommandTrack
import com.quackify.backend.connect.command.ContentType
import com.quackify.backend.connect.command.DirectFile
import com.quackify.backend.player.YtMusicStreams
import com.quackify.compose.playlist.TrackItem
import com.quackify.compose.R
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreTheme
import kotlin.math.roundToInt
import java.io.File
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.util.runSuspendCatching
import com.quackify.backend.core.store.StreamSource
import com.quackify.backend.library.lyrics.LrcParser
import com.quackify.backend.library.lyrics.SyncedLyricLine
import com.quackify.backend.library.lyrics.LyricsRepository
import com.quackify.backend.model.LyricLine
import com.quackify.backend.model.SyllableTiming
import com.quackify.backend.model.TrackLyrics
import com.quackify.backend.model.WordTimings
import com.quackify.backend.model.WordTiming
import com.quackify.compose.player.LyricsOptions

private val restoreLog = Logs.of(Logs.Module.DOWNLOADS)

/**
 * The track download engine. A download always rides the YouTube Music
 * catalogue alone — the resolve never asks Settings > More's Source Stream
 * order or lock for permission — because the download wants one known-good
 * rendition, not whichever catalogue the playback stack happens to trust
 * today.
 *
 * Landed copies live where the user can see and keep them, under
 * `Download/Quackify/Local Files`, while the live progress rides a StateFlow
 * the row items read (their thin bottom bars) and a foreground service the
 * system keeps the process alive for — a download no longer dies with the
 * app's last visible window. One download runs at a time: the foreground
 * notification tracks one flight, never a race of many.
 */
object TrackDownloads {

    /** The bridge's queue marker while the local files list owns playback. */
    const val LOCAL_QUEUE_CONTEXT = "quackify:local-files"

    /** One landed local file, as the Local Files page and the check see it. */
    data class LocalFileEntry(
        val uri: String,
        val title: String,
        val artist: String,
        val imageUrl: String?,
        val fileName: String,
        val filePath: String,
        val bytes: Long,
        val downloadedAt: Long,
        val contentUri: String = "",
        val durationMs: Long = 0L,
    ) {
        val imported: Boolean get() = contentUri.isNotBlank()
    }

    data class StoredLyricLine(
        val timeMs: Long,
        val text: String,
    )

    /** The live progress of one download, keyed by the track uri. */
    data class LiveProgress(
        val received: Long = 0,
        val total: Long = 0,
        val title: String = "",
        val artist: String = "",
        val imageUrl: String? = null,
        val failed: Boolean = false,
    ) {
        val fraction: Float
            get() = if (total > 0) (received.toFloat() / total).coerceIn(0f, 1f) else 0f
    }

    private const val STORE = "local_files.json"
    private const val LYRICS_STORE = "local_lyrics.json"
    private const val IMPORT_URI_PREFIX = "local:import:"
    private const val RESTORE_URI_PREFIX = "local:restore:"
    /** The channel the download notifications ride, made once, on demand. */
    const val CHANNEL_ID = "quackify.downloads"

    /** The foreground service's own face: the active flight's live progress. */
    const val FOREGROUND_NOTIFICATION_ID = 2001

    /** The settled notices ride apart, so the service's stop never wipes them. */
    private const val SETTLED_NOTIFICATION_ID = 2002
    private const val RELATIVE_DIR = "Download/Quackify/Local Files"

    /** The notification's content tap: open the app straight to Local Files. */
    const val EXTRA_OPEN_LOCAL_FILES = "quackify.extra.OPEN_LOCAL_FILES"

    /**
     * The app module's way to stand the foreground home up. A Service is an
     * app-level component the ui layer cannot name, so MainActivity
     * registers the starter at startup and the engine calls it the moment
     * a flight takes a seat; until then the rows' own thin bars tell the
     * story alone.
     */
    @Volatile
    var foregroundStarter: ((Context) -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val flight = MutableStateFlow<Map<String, LiveProgress>>(emptyMap())
    private val landed = MutableStateFlow<List<LocalFileEntry>>(emptyList())
    private val gate = Mutex()
    private val jobs = ConcurrentHashMap<String, Job>()
    private val activeFlight = MutableStateFlow<String?>(null)
    private val lyricLines = LinkedHashMap<String, List<StoredLyricLine>>()

    @Volatile
    private var loaded = false
    private val loadLock = Any()

    /** The landed downloads, for anyone who wants to observe the list. */
    val registry: StateFlow<List<LocalFileEntry>> = landed.asStateFlow()

    /** The flights in the air, for the foreground service to show. */
    val flights: StateFlow<Map<String, LiveProgress>> = flight.asStateFlow()

    /** The uri of the flight the gate is currently transferring, if any. */
    val active: StateFlow<String?> = activeFlight.asStateFlow()

    /** Whether a name is one of the .lrc lyrics files the folder keeps beside
     * its tracks. Some devices' MediaStore appends the text/plain suffix the
     * moment the insert lands, so a lyric file can sit on disk spelled
     * ".lrc.txt" — both spellings count as lyrics, never as tracks. */
    private fun isLyricFile(name: String): Boolean {
        val lowered = name.lowercase()
        return lowered.endsWith(".lrc") || lowered.endsWith(".lrc.txt")
    }

    /** The spellings a lyric file for one audio name can answer to. */
    private fun lyricFileNames(audioName: String): List<String> {
        val base = File(audioName).nameWithoutExtension
        return listOf("$base.lrc", "$base.lrc.txt")
    }

    /** Brings the persisted registry in once per process; safe to call often. */
    fun load(context: Context) {
        synchronized(loadLock) {
            if (loaded) return
            loaded = true
            val file = File(context.filesDir, STORE)
            if (!file.exists()) {
                loadLyrics(context)
                return
            }
            val entries = runSuspendCatching {
                val array = JSONArray(file.readText())
                buildList {
                    for (index in 0 until array.length()) {
                        val json = array.optJSONObject(index) ?: continue
                        add(
                            LocalFileEntry(
                                uri = json.optString("uri"),
                                title = json.optString("title"),
                                artist = json.optString("artist"),
                                imageUrl = json.optString("imageUrl").ifBlank { null },
                                fileName = json.optString("fileName"),
                                filePath = json.optString("filePath"),
                                bytes = json.optLong("bytes"),
                                downloadedAt = json.optLong("downloadedAt"),
                                contentUri = json.optString("contentUri"),
                                durationMs = json.optLong("durationMs"),
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
            landed.value = entries.filterNot { isLyricFile(it.fileName) }.map { entry ->
                if (entry.artist.isBlank()) {
                    val base = entry.fileName.substringBeforeLast('.')
                    val parsed = parseArtistTitle(base)
                    if (parsed != null) entry.copy(
                        artist = parsed.first,
                        title = if (entry.title == base || entry.title.isBlank()) parsed.second else entry.title,
                    ) else entry
                } else entry
            }
            loadLyrics(context)
        }
    }

    private fun loadLyrics(context: Context) {
        val file = File(context.filesDir, LYRICS_STORE)
        if (!file.exists()) return
        runSuspendCatching {
            val root = JSONObject(file.readText())
            synchronized(lyricLines) {
                lyricLines.clear()
                for (key in root.keys()) {
                    val array = root.optJSONArray(key) ?: continue
                    val lines = buildList {
                        for (index in 0 until array.length()) {
                            val line = array.optJSONObject(index) ?: continue
                            add(StoredLyricLine(line.optLong("t"), line.optString("x")))
                        }
                    }
                    lyricLines[key] = lines
                }
            }
        }
    }

    private fun persist(context: Context) {
        val array = JSONArray()
        landed.value.forEach { entry ->
            array.put(
                JSONObject()
                    .put("uri", entry.uri)
                    .put("title", entry.title)
                    .put("artist", entry.artist)
                    .put("imageUrl", entry.imageUrl.orEmpty())
                    .put("fileName", entry.fileName)
                    .put("filePath", entry.filePath)
                    .put("bytes", entry.bytes)
                    .put("downloadedAt", entry.downloadedAt)
                    .put("contentUri", entry.contentUri)
                    .put("durationMs", entry.durationMs)
            )
        }
        runSuspendCatching { File(context.filesDir, STORE).writeText(array.toString()) }
    }

    /** Whether the track already has a landed local copy. */
    fun isDownloaded(uri: String): Boolean =
        uri.isNotBlank() && landed.value.any { it.uri == uri }

    /**
     * Asks the system to show the progress notification, politely: on
     * Android 13+ the POST_NOTIFICATIONS grant decides, and a first download
     * is the natural moment to ask for it. A refusal costs the notification
     * alone — the rows' thin bars keep telling the story either way.
     */
    fun ensureNotificationPermission(context: Context) {
        if (Build.VERSION.SDK_INT < 33) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            == PackageManager.PERMISSION_GRANTED
        ) return
        val activity = context.findActivity() ?: return
        runSuspendCatching {
            ActivityCompat.requestPermissions(
                activity,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                5001,
            )
        }
    }

    /**
     * Queues the track for a YTM-only download. Already-landed and in-flight
     * tracks are quietly skipped, so the three-place triggers can fire
     * freely: the queue never double-books a track.
     */
    fun enqueue(context: Context, track: TrackItem) {
        if (!track.uri.startsWith("spotify:track:")) return
        load(context)
        if (isDownloaded(track.uri)) return
        if (flight.value.containsKey(track.uri)) return
        ensureNotificationPermission(context)
        // The seat is claimed on the spot: the service always finds a
        // flight to hold in the foreground, and a queued row shows its
        // waiting sliver before its own bytes ever move.
        flight.value = flight.value + (
            track.uri to LiveProgress(title = track.title, artist = track.artist, imageUrl = track.imageUrl)
            )
        val app = context.applicationContext
        foregroundStarter?.invoke(app)
        jobs[track.uri] = scope.launch {
            gate.withLock { run(app, track) }
        }
    }

    /**
     * Drops a flight: a queued one never starts, an active one aborts on
     * the next chunk and discards its partial file. The row leaves the
     * map at once, so the preview and the service both see it gone.
     */
    fun cancel(uri: String) {
        jobs.remove(uri)?.cancel()
        if (flight.value.containsKey(uri)) {
            flight.value = flight.value - uri
        }
        if (activeFlight.value == uri) {
            activeFlight.value = null
        }
    }

    /**
     * The notification's Cancel: every flight drops at once — the active one
     * aborts on its next chunk and discards its partial file, and the queued
     * ones never start. The queue empties in one move.
     */
    fun cancelAll() {
        flight.value.keys.toList().forEach(::cancel)
    }

    /**
     * The notification's Skip: only the flight the gate is currently on drops,
     * and the queue moves straight to the next track.
     */
    fun skipCurrent(): Boolean {
        val active = flight.value.entries.firstOrNull()?.key ?: return false
        cancel(active)
        return true
    }

    /** The row items' read: the track's live fraction, or null when idle. */
    @Composable
    fun progressOf(uri: String?): Float? {
        if (uri.isNullOrBlank()) return null
        val live by flight.collectAsState()
        val progress = live[uri] ?: return null
        if (progress.failed) return null
        // The resolve leg has no total yet; the bar still owes the row a
        // sign of life, so it shows a sliver until the first bytes land.
        return if (progress.total > 0) progress.fraction else 0.04f
    }

    /** The registry as a composable would have it: loaded and observable. */
    @Composable
    fun rememberRegistry(context: Context): List<LocalFileEntry> {
        LaunchedEffect(Unit) { load(context) }
        val entries by registry.collectAsState()
        return entries
    }

    /**
     * How many landed files have gone missing from the Downloads folder.
     */
    fun missingCount(context: Context): Int {
        load(context)
        return landed.value.count { !entryExists(context, it) }
    }

    /**
     * The entries whose file the device no longer answers for, in the
     * registry's own order — what the check tallies, kept per row so the
     * list itself can wear the finding.
     */
    suspend fun missingEntries(context: Context): List<LocalFileEntry> = withContext(Dispatchers.IO) {
        load(context)
        landed.value.filterNot { entryExists(context, it) }
    }

    /** Whether the entry's own copy still opens: an imported SAF grant the
     *  provider took back, a moved file — the same checks [missingCount]
     *  tallies, answered for one entry. */
    fun entryOpens(context: Context, entry: LocalFileEntry): Boolean =
        entryExists(context, entry)

    /** The entry's playable source as a Uri: the imported grant as it
     *  stands, the plain file while the filesystem still answers for it,
     *  and otherwise the MediaStore Downloads row the download landed
     *  as — scoped storage keeps the raw path unreadable while a row the
     *  app itself inserted stays open through the content resolver. Null
     *  when nothing plays. */
    fun playableSource(context: Context, entry: LocalFileEntry): Uri? {
        if (entry.imported) {
            return runSuspendCatching { Uri.parse(entry.contentUri) }.getOrNull()
        }
        if (entry.filePath.isNotBlank() && File(entry.filePath).exists()) {
            return Uri.fromFile(File(entry.filePath))
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val row = runSuspendCatching { downloadsRow(context, entry) }.getOrNull()
            if (row != null) {
                return ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, row)
            }
        }
        return null
    }

    private fun entryExists(context: Context, entry: LocalFileEntry): Boolean {
        if (entry.imported) {
            return runSuspendCatching {
                context.contentResolver.openInputStream(Uri.parse(entry.contentUri))?.use { true } ?: false
            }.getOrDefault(false)
        }
        if (entry.filePath.isNotBlank() && File(entry.filePath).exists()) return true
        // Scoped storage keeps its own book: the recorded path is what the
        // insert-time query said, and a pending row moves once it settles,
        // so a healthy file can wear a stale path. The row itself is the
        // second opinion the check deserves before it calls a file missing.
        if (Build.VERSION.SDK_INT >= 29) {
            return runSuspendCatching { downloadsRow(context, entry) != null }.getOrDefault(false)
        }
        return false
    }

    /**
     * The Downloads row this entry landed as: by its recorded path or —
     * when the path trails the truth — by its own name in the folder both
     * know. Null when MediaStore holds no such row.
     */
    private fun downloadsRow(context: Context, entry: LocalFileEntry): Long? {
        val resolver = context.contentResolver
        val byPath: Long? = runSuspendCatching {
            resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DATA}=?",
                arrayOf(entry.filePath),
                null,
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }
        }.getOrNull()
        if (byPath != null) return byPath
        val byName: Long? = runSuspendCatching {
            resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                arrayOf(entry.fileName, "$RELATIVE_DIR/%"),
                null,
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }
        }.getOrNull()
        return byName
    }

    /**
     * Takes one landed file off the device and out of the registry: the
     * MediaStore row (or the plain file on the pre-scoped years) goes first,
     * and the registry's book follows only once the disk agreed — an entry
     * whose file had already wandered off still leaves, for the check would
     * only keep counting it as missing.
     */
    fun delete(context: Context, entry: LocalFileEntry): Boolean {
        load(context)
        if (entry.imported) {
            runSuspendCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(entry.contentUri),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            landed.value = landed.value - entry
            persist(context)
            return true
        }
        val diskAgreed = runSuspendCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                val row = downloadsRow(context, entry)
                row == null || context.contentResolver.delete(
                    ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, row),
                    null,
                    null,
                ) > 0
            } else {
                val file = File(entry.filePath)
                !file.exists() || file.delete()
            }
        }.getOrDefault(false)
        if (!diskAgreed) return false
        landed.value = landed.value - entry
        persist(context)
        return true
    }

    /**
     * Sweeps what nothing uses anymore out of Local Files: entries whose
     * source no longer answers go through delete() (the file, the row, the
     * grant), the zero-byte husks broken flights leave behind go with
     * them, and whatever then sits in the folder with no live entry
     * claiming it — a .lrc with no matching track, a track the registry
     * no longer holds — follows. The count it hands back is what the
     * toast says.
     */
    suspend fun clearUnused(context: Context): Int = withContext(Dispatchers.IO) {
        load(context)
        var swept = 0
        landed.value.toList().forEach { entry ->
            val husk = !entry.imported && entry.filePath.isNotBlank() &&
                File(entry.filePath).let { it.exists() && it.length() == 0L }
            if (husk || !entryOpens(context, entry)) {
                if (delete(context, entry)) swept++
            }
        }
        load(context)
        swept + sweepOrphans(context)
    }

    /**
     * Resets Local Files to a fresh install: every entry goes through
     * delete() — files, MediaStore rows, import grants — the folder keeps
     * nothing unclaimed after it, and the lyric store and the local
     * playlists built out of the files follow the registry into nothing.
     */
    suspend fun reset(context: Context): Unit = withContext(Dispatchers.IO) {
        load(context)
        landed.value.toList().forEach { entry -> delete(context, entry) }
        load(context)
        sweepOrphans(context)
        synchronized(lyricLines) {
            lyricLines.clear()
            runSuspendCatching { File(context.filesDir, LYRICS_STORE).delete() }
        }
        LocalPlaylists.clear(context)
    }

    /**
     * What sits in the Local Files folder with no live entry claiming it:
     * lyrics with no track to answer, tracks the registry no longer holds
     * and anything else a broken flight left parked. The .lrc beside a
     * claimed track is claimed with it, and a pending row belongs to a
     * flight still in the air.
     */
    private fun sweepOrphans(context: Context): Int {
        // A flight in the air owns its half-landed bytes: the sweep waits
        // for a quiet folder, or it would count the very file landing now.
        if (flight.value.isNotEmpty()) return 0
        val claimed = HashSet<String>()
        landed.value.forEach { entry ->
            if (entry.imported || entry.filePath.isBlank()) return@forEach
            val audio = File(entry.filePath).name
            claimed += audio
            claimed += lyricFileNames(audio)
        }
        var swept = 0
        if (Build.VERSION.SDK_INT >= 29) {
            runSuspendCatching {
                context.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    arrayOf(
                        MediaStore.MediaColumns._ID,
                        MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.IS_PENDING,
                    ),
                    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf("$RELATIVE_DIR/%"),
                    null,
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        if (cursor.getInt(2) == 1) continue
                        val name = cursor.getString(1) ?: continue
                        if (name in claimed) continue
                        val id = cursor.getLong(0)
                        if (context.contentResolver.delete(
                                ContentUris.withAppendedId(
                                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                    id,
                                ),
                                null,
                                null,
                            ) > 0
                        ) {
                            swept++
                        }
                    }
                }
            }
        } else {
            runSuspendCatching {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "Quackify/Local Files",
                )
                dir.listFiles()?.forEach { file ->
                    if (file.isFile && file.name !in claimed && file.delete()) swept++
                }
            }
        }
        return swept
    }

    fun importUris(context: Context, uris: List<Uri>): Int {
        if (uris.isEmpty()) return 0
        load(context)
        val app = context.applicationContext
        var added = 0
        val stamp = System.currentTimeMillis()
        uris.forEachIndexed { index, pick ->
            if (landed.value.any { it.contentUri == pick.toString() }) return@forEachIndexed
            runSuspendCatching {
                app.contentResolver.takePersistableUriPermission(
                    pick,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val displayName = runSuspendCatching {
                app.contentResolver.query(
                    pick,
                    arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        cursor.getString(0) to cursor.getLong(1)
                    } else {
                        null
                    }
                }
            }.getOrNull()
            val name = displayName?.first?.takeIf { it.isNotBlank() }
                ?: pick.lastPathSegment.orEmpty().ifBlank { "Import" }
            // The picker lists every file the folder holds, lyrics included:
            // a .lrc picked beside its track is not a song, and landing it
            // here would give the Local Files list a row that cannot play.
            if (isLyricFile(name)) return@forEachIndexed
            val meta = readAudioMeta(app, pick, name)
            landed.value = landed.value + LocalFileEntry(
                uri = "$IMPORT_URI_PREFIX${stamp.toString(36)}-$index",
                title = meta.first,
                artist = meta.second,
                imageUrl = null,
                fileName = name,
                filePath = "",
                bytes = displayName?.second ?: 0L,
                downloadedAt = System.currentTimeMillis(),
                contentUri = pick.toString(),
                durationMs = meta.third,
            )
            added++
        }
        if (added > 0) persist(app)
        return added
    }

    suspend fun restoreFromDisk(context: Context): Int = withContext(Dispatchers.IO) {
        load(context)
        val resolver = context.contentResolver
        var restored = 0
        if (Build.VERSION.SDK_INT >= 29) {
            var rows = 0
            var known = 0
            val scanned = runSuspendCatching {
                resolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    arrayOf(
                        MediaStore.MediaColumns._ID,
                        MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.DATA,
                        MediaStore.MediaColumns.SIZE,
                        MediaStore.MediaColumns.DATE_MODIFIED,
                    ),
                    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND " +
                        "(${MediaStore.MediaColumns.IS_PENDING}=0 OR ${MediaStore.MediaColumns.IS_PENDING} IS NULL)",
                    arrayOf("$RELATIVE_DIR/%"),
                    "${MediaStore.MediaColumns.DATE_MODIFIED} ASC",
                )
            }
            scanned.fold(
                { held ->
                    held?.use { moving ->
                        rows = moving.count
                        while (moving.moveToNext()) {
                            val rowId = moving.getLong(0)
                            val name = moving.getString(1).orEmpty()
                            val path = moving.getString(2).orEmpty()
                            if (name.isBlank() || isLyricFile(name)) continue
                            if (landed.value.any { it.fileName == name || (path.isNotBlank() && it.filePath == path) }) {
                                known++
                                continue
                            }
                            val contentUri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, rowId)
                            val meta = readAudioMeta(context, contentUri, name)
                            landed.value = landed.value + LocalFileEntry(
                                uri = "$RESTORE_URI_PREFIX$rowId",
                                title = meta.first,
                                artist = meta.second,
                                imageUrl = null,
                                fileName = name,
                                filePath = path,
                                bytes = moving.getLong(3),
                                downloadedAt = moving.getLong(4) * 1000L,
                                durationMs = meta.third,
                            )
                            restored++
                        }
                    }
                },
                { error ->
                    restoreLog.w("restore: the downloads query refused to answer: ${error.message}")
                },
            )
            restoreLog.i("restore: the index scan saw $rows row(s), $known already known, $restored re-added")
            if (restored == 0) {
                // The provider may hide the folder's rows from the query —
                // ownership quirks after a reinstall, an OEM's visibility
                // rules — while the folder itself still answers on the
                // filesystem, so the scan falls back to walking it.
                restored = scanLandedFolder(context)
            }
        } else {
            restored = scanLandedFolder(context)
        }
        if (restored > 0) persist(context)
        restored
    }

    /**
     * Rebuilds the index from the folder's own truth: the registry drops to
     * nothing — no file, row or grant is touched, no sweep runs — and the
     * restore walk then re-reads everything the folder still holds, so the
     * index ends up exactly what the device says it is. Files imported from
     * the device can't return this way, the same as any restore.
     */
    suspend fun rebuildIndex(context: Context): Int = withContext(Dispatchers.IO) {
        load(context)
        landed.value = emptyList()
        persist(context)
        restoreLog.i("rebuild: the index was reset to nothing, re-reading the folder")
        val rebuilt = restoreFromDisk(context)
        restoreLog.i("rebuild: the folder walk re-read $rebuilt file(s)")
        rebuilt
    }

    private fun scanLandedFolder(context: Context): Int {
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Quackify/Local Files",
        )
        val files = runSuspendCatching { dir.listFiles().orEmpty().filter { it.isFile } }
            .onFailure { error -> restoreLog.w("restore: the landed folder could not be walked: ${error.message}") }
            .getOrDefault(emptyList())
        var restored = 0
        files.forEach { file ->
            if (isLyricFile(file.name)) return@forEach
            if (landed.value.any { it.fileName == file.name || it.filePath == file.absolutePath }) return@forEach
            val meta = readAudioMeta(context, Uri.fromFile(file), file.name)
            landed.value = landed.value + LocalFileEntry(
                uri = "$RESTORE_URI_PREFIX${file.name.hashCode()}",
                title = meta.first,
                artist = meta.second,
                imageUrl = null,
                fileName = file.name,
                filePath = file.absolutePath,
                bytes = file.length(),
                downloadedAt = file.lastModified(),
                durationMs = meta.third,
            )
            restored++
        }
        restoreLog.i("restore: the folder walk saw ${files.size} file(s), $restored re-added")
        return restored
    }

    private fun readAudioMeta(context: Context, uri: Uri, displayName: String): Triple<String, String, Long> {
        val retriever = MediaMetadataRetriever()
        val base = displayName.substringBeforeLast('.')
        return try {
            retriever.setDataSource(context, uri)
            val taggedTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim()
                ?: ""
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.trim()
                ?.toLongOrNull()
                ?.takeIf { it > 0L }
                ?: 0L
            if (artist.isNullOrBlank()) {
                val parsed = parseArtistTitle(base)
                if (parsed != null) return Triple(taggedTitle ?: parsed.second, parsed.first, durationMs)
            }
            Triple(taggedTitle ?: base, artist.orEmpty(), durationMs)
        } catch (error: Exception) {
            val parsed = parseArtistTitle(base)
            if (parsed != null) Triple(parsed.second, parsed.first, 0L) else Triple(base, "", 0L)
        } finally {
            runSuspendCatching { retriever.release() }
        }
    }

    private fun parseArtistTitle(base: String): Pair<String, String>? {
        val trimmed = base.trim()
        if (trimmed.length < 3) return null
        for (symbol in listOf("—", "–", "•", "-", "_")) {
            val at = trimmed.indexOf(symbol)
            if (at > 0 && at < trimmed.length - 1) {
                val artist = trimmed.substring(0, at).trim(' ', '.', '\t')
                val title = trimmed.substring(at + symbol.length).trim(' ', '.', '\t')
                if (artist.isNotBlank() && title.isNotBlank()) return artist to title
            }
        }
        val space = trimmed.indexOf(' ')
        if (space > 0 && space < trimmed.length - 1) {
            val artist = trimmed.substring(0, space).trim(' ', '.')
            val title = trimmed.substring(space + 1).trim(' ', '.')
            if (artist.isNotBlank() && title.isNotBlank()) return artist to title
        }
        return null
    }

    fun saveLyrics(context: Context, uri: String, lines: List<StoredLyricLine>) {
        if (uri.isBlank() || lines.isEmpty()) return
        load(context)
        synchronized(lyricLines) {
            lyricLines[uri] = lines
            val root = JSONObject()
            lyricLines.forEach { (key, value) ->
                root.put(key, JSONArray().apply {
                    value.forEach { line ->
                        put(JSONObject().put("t", line.timeMs).put("x", line.text))
                    }
                })
            }
            runSuspendCatching {
                File(context.filesDir, LYRICS_STORE).writeText(root.toString())
            }
        }
    }

    fun storedLyrics(context: Context, uri: String): List<StoredLyricLine> {
        if (uri.isBlank()) return emptyList()
        load(context)
        synchronized(lyricLines) { return lyricLines[uri].orEmpty() }
    }

    /** How many wire legs one flight may spend: the first lease, plus one
     * fresh resolve when the first starved mid-file. */
    private const val WIRE_ATTEMPTS = 2

    private suspend fun run(context: Context, track: TrackItem) {
        val job = currentCoroutineContext()[Job]
        val initial = flight.value[track.uri] ?: LiveProgress(title = track.title)
        activeFlight.value = track.uri
        ensureChannel(context)
        try {
            val command = CommandTrack(
                uri = track.uri,
                name = track.title,
                artists = track.artist,
                album = track.albumName,
                albumUri = track.albumUri,
                durationMs = track.durationMs,
                imageUrl = track.imageUrl.orEmpty(),
                explicit = track.isExplicit,
                contentType = ContentType.TRACK,
                files = emptyList(),
                dualFiles = emptyList(),
                directFiles = emptyList(),
            )
            // YTM only: the download never consults the Source Stream stack.
            var stream = runSuspendCatching { YtMusicStreams.resolve(context, command) }.getOrNull()
            if (stream == null) {
                restoreLog.w("download '${track.title}' refused: the YTM resolve came back empty")
                throw IllegalStateException("the YTM resolve came back empty")
            }
            // A lease that probed fine can still starve mid-file: googlevideo
            // pins a video's urls to a handful of CDN edges, and one
            // throttling edge fails this track every single retry the same
            // way. The second leg takes the resolve fresh — the new lease
            // usually lands on a different edge — so the flight gets its one
            // honest second chance.
            for (attempt in 0 until WIRE_ATTEMPTS) {
                val live = stream ?: break
                try {
                    transferWire(context, track, live, initial)
                    return
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    discardTarget(context, track.uri)
                    restoreLog.w("download wire for '${track.title}' failed on " +
                            "attempt ${attempt + 1}: ${error.message}")
                    stream = if (attempt < WIRE_ATTEMPTS - 1) {
                        runSuspendCatching { YtMusicStreams.resolveFresh(context, command) }.getOrNull()
                    } else {
                        null
                    }
                }
            }
            throw IllegalStateException("the download wire never completed")
        } catch (cancelled: CancellationException) {
            discardTarget(context, track.uri)
            throw cancelled
        } catch (error: Exception) {
            discardTarget(context, track.uri)
            restoreLog.w("download of '${track.title}' failed: ${error.message}")
            notifySettled(context, track.title, false)
        } finally {
            if (jobs[track.uri] === job) {
                jobs.remove(track.uri)
                flight.value = flight.value - track.uri
                if (activeFlight.value == track.uri) {
                    activeFlight.value = null
                }
            }
        }
    }

    /** One wire leg: the MediaStore target, the stream's own connection, the
     * read loop and the landing. Anything it throws tears its half-landed
     * target back down before the caller decides what to do next. */
    private suspend fun transferWire(
        context: Context,
        track: TrackItem,
        stream: com.quackify.backend.player.YtStream,
        initial: LiveProgress,
    ) {
        val extension = when {
            stream.mime.contains("webm") -> "webm"
            else -> "m4a"
        }
        val displayName = fileName(track, extension)
        val target = openTarget(context, track.uri, displayName, stream.mime)
        val connection = openWire(stream)
        try {
            val total = stream.total.takeIf { it > 0 } ?: connection.contentLengthLong
            val input = connection.inputStream
            var received = 0L
            var lastPush = 0L
            val buffer = ByteArray(64 * 1024)
            target.first.use { out ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    received += read
                    // The flight state moves no faster than the eye
                    // reads it: the row bars and the notification see
                    // a steady tick, not one push per chunk.
                    val now = System.currentTimeMillis()
                    if (now - lastPush > 250) {
                        lastPush = now
                        flight.value = flight.value +
                            (track.uri to initial.copy(received = received, total = total))
                    }
                }
                flight.value = flight.value +
                    (track.uri to initial.copy(received = received, total = total))
            }
            val settledPath = settleTarget(context, track.uri)
            landed.value = landed.value + LocalFileEntry(
                uri = track.uri,
                title = track.title,
                artist = track.artist,
                imageUrl = track.imageUrl,
                fileName = displayName,
                filePath = settledPath ?: target.second,
                bytes = received,
                downloadedAt = System.currentTimeMillis(),
                durationMs = track.durationMs,
            )
            persist(context)
            saveLyricsFor(context, track, settledPath ?: target.second)
            notifySettled(context, track.title, true)
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun saveLyricsFor(context: Context, track: TrackItem, filePath: String) {
        // The download honours the lyrics configuration the player would
        // use for this track: the same provider order and the same
        // word-synced priority, so the lyrics that land are the ones the
        // user asked for, not a default nobody chose.
        val order = LyricsOptions.providerOrderFor(StreamSource.SPOTIFY)
        val result = runSuspendCatching {
            LyricsRepository.lyrics(
                context = context,
                trackUri = track.uri,
                title = track.title,
                artist = track.artist,
                durationMs = track.durationMs,
                sources = order.toSet(),
                order = order,
                prioritizeWordSynced = LyricsOptions.prioritizeWordSynced,
            )
        }.getOrNull() ?: return
        if (result.lines.isEmpty()) return
        saveLyrics(
            context,
            track.uri,
            result.lines.map { StoredLyricLine(it.timeMs, it.text) },
        )
        writeLyricFile(context, filePath, result.lines)
    }

    /**
     * The lyrics file that answers to the landed audio by name — the .lrc
     * the download lands beside its track, or one the user dropped in
     * beside it — read in the LRC both speak, word stamps included. Null
     * when no file answers for this entry.
     */
    suspend fun fileLyrics(context: Context, uri: String): TrackLyrics? {
        if (uri.isBlank()) return null
        load(context)
        val entry = landed.value.firstOrNull { it.uri == uri } ?: return null
        if (entry.imported || entry.filePath.isBlank()) return null
        val text = withContext(Dispatchers.IO) { readLyricFile(context, entry) } ?: return null
        val lines = runSuspendCatching { LrcParser.parse(text) }.getOrNull().orEmpty()
        if (lines.isEmpty()) return null
        return TrackLyrics(
            lines = lines.map { LyricLine(startTimeMs = it.timeMs, text = it.text) },
            provider = context.getString(R.string.local_files),
            synced = true,
            wordTimings = lines.map { line ->
                WordTimings(
                    words = line.words.map { word ->
                        WordTiming(
                            startMs = word.startMs,
                            endMs = word.endMs,
                            text = word.text,
                            syllables = word.syllables.map { s ->
                                SyllableTiming(s.startMs, s.endMs, s.startChar, s.endChar)
                            },
                        )
                    },
                    sungUntilMs = line.sungUntilMs,
                )
            },
        )
    }

    /**
     * The read: the plain file when the filesystem answers for it, and
     * otherwise — a settled row can wear a path the raw filesystem no
     * longer honours — the MediaStore row by its own name in the folder
     * both know.
     */
    private fun readLyricFile(context: Context, entry: LocalFileEntry): String? {
        val audio = File(entry.filePath)
        for (name in lyricFileNames(audio.name)) {
            val direct = File(audio.parentFile, name)
            runCatching { if (direct.exists()) return direct.readText() }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            for (name in lyricFileNames(audio.name)) {
                val read = runSuspendCatching {
                    context.contentResolver.query(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        arrayOf(MediaStore.MediaColumns._ID),
                        "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                        arrayOf(name, "$RELATIVE_DIR/%"),
                        null,
                    )?.use { cursor ->
                        if (!cursor.moveToFirst()) return@use null
                        val id = cursor.getLong(0)
                        context.contentResolver.openInputStream(
                            ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                        )?.use { it.readBytes().decodeToString() }
                    }
                }.getOrNull()
                if (read != null) return read
            }
        }
        return null
    }

    /**
     * The .lrc lands beside the audio under the same base name, so the
     * player finds it by name the next time the track plays. Scoped storage
     * takes it through MediaStore like the audio itself; the pre-scoped
     * years write the file straight down.
     */
    private fun writeLyricFile(context: Context, filePath: String, lines: List<SyncedLyricLine>) {
        if (filePath.isBlank()) return
        val parent = File(filePath).parentFile
        val names = lyricFileNames(File(filePath).name)
        val text = lines.joinToString("\n") { line -> line.toLrc() }
        if (text.isBlank()) return
        if (Build.VERSION.SDK_INT >= 29) {
            // Any lyrics file already sitting under either spelling goes
            // first: MediaStore renames a collision instead of replacing it,
            // and some devices append the text/plain suffix at insert — the
            // player reads by either name, a stale copy must not win.
            runCatching {
                context.contentResolver.delete(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    "${MediaStore.MediaColumns.DATA}=? OR ${MediaStore.MediaColumns.DATA}=?",
                    names.map { "${File(filePath).parent}${File.separator}$it" }.toTypedArray(),
                )
            }
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, names.first())
                    put(MediaStore.Downloads.RELATIVE_PATH, RELATIVE_DIR)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    values,
                ) ?: return
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(text.toByteArray())
                } ?: return
                context.contentResolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                    null,
                    null,
                )
            }
        } else {
            runCatching {
                names.forEach { File(parent, it).delete() }
                File(parent, names.first()).writeText(text)
            }
        }
    }

    private fun SyncedLyricLine.toLrc(): String {
        if (words.isEmpty()) return "[${lrcStamp(timeMs)}]$text"
        return words.joinToString(" ", prefix = "[${lrcStamp(timeMs)}]") { word ->
            "<${lrcStamp(word.startMs)}>${word.text}"
        }
    }

    private fun lrcStamp(ms: Long): String {
        val total = ms.coerceAtLeast(0L)
        return "%02d:%02d.%02d".format(total / 60_000, (total % 60_000) / 1_000, (total % 1_000) / 10)
    }

    /** `Artist - Title.ext`, with the characters a filename cannot carry gone. */
    private fun fileName(track: TrackItem, extension: String): String {
        val base = "${track.artist.ifBlank { "Unknown" }} - ${track.title}"
            .replace(Regex("[\\\\/:*?\"<>|\\u0000]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(120)
            .ifBlank { track.uri.takeLast(22) }
        return "$base.$extension"
    }

    /**
     * The landing spot. On scoped storage the file is born inside MediaStore
     * under `Download/Quackify/Local Files` — no permission asked — while the
     * pre-scoped years fall back on the public Downloads folder directly,
     * where the WRITE_EXTERNAL_STORAGE grant decides what may land.
     */
    private fun openTarget(
        context: Context,
        trackUri: String,
        displayName: String,
        mime: String,
    ): Pair<OutputStream, String> {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, RELATIVE_DIR)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("MediaStore refused the insert")
            val path = runSuspendCatching {
                resolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
                    ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            }.getOrNull().orEmpty()
            pendingByUri[trackUri] = uri
            return resolver.openOutputStream(uri)!! to path
        }
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Quackify/Local Files",
        )
        if (!dir.exists() && !dir.mkdirs()) {
            throw IllegalStateException("the Local Files folder could not be made")
        }
        var file = File(dir, displayName)
        var counter = 1
        while (file.exists()) {
            val base = displayName.substringBeforeLast('.')
            val dot = displayName.substringAfterLast('.', "m4a")
            file = File(dir, "$base ($counter).$dot")
            counter++
        }
        return file.outputStream() to file.absolutePath
    }

    /** The pending MediaStore rows this flight opened, for teardown on failure. */
    private val pendingByUri = HashMap<String, Uri>()

    /**
     * Publishes a landed MediaStore copy: the pending veil lifts and the
     * file becomes the user's own, visible in `Download/Quackify/Local
     * Files` for any file browser to see. The settle is also the move —
     * a pending row lives under its own interim name, so the path is
     * asked of the row only once the veil has lifted, and the answer is
     * handed back as the entry's own path.
     */
    private fun settleTarget(context: Context, trackUri: String): String? {
        val uri = pendingByUri.remove(trackUri) ?: return null
        return runSuspendCatching {
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null,
            )
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DATA),
                null,
                null,
                null,
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()
    }

    /**
     * Cleans the half-landed copy away: a failed download leaves nothing
     * behind but its notification.
     */
    private fun discardTarget(context: Context, uri: String) {
        val pending = pendingByUri.remove(uri)
        if (pending != null) {
            runSuspendCatching { context.contentResolver.delete(pending, null, null) }
        }
    }

    private fun openWire(stream: com.quackify.backend.player.YtStream): HttpURLConnection {
        val connection = URL(stream.url).openConnection() as HttpURLConnection
        stream.headers.forEach { (name, value) ->
            connection.setRequestProperty(name, value)
        }
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.connect()
        if (connection.responseCode !in 200..299) {
            connection.disconnect()
            throw IllegalStateException("the wire answered ${connection.responseCode}")
        }
        return connection
    }

    private fun notifySettled(context: Context, title: String, ok: Boolean) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.encore_icon_download_24)
            .setContentTitle(context.getString(if (ok) R.string.download_complete else R.string.download_failed))
            .setContentText(title)
            .setContentIntent(openLocalFilesPending(context))
            .setProgress(0, 0, false)
            .setOngoing(false)
            .setAutoCancel(true)
            .build()
        runSuspendCatching { manager.notify(SETTLED_NOTIFICATION_ID, notification) }
    }

    private fun openLocalFilesPending(context: Context): PendingIntent {
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(Intent.ACTION_MAIN)
                .setPackage(context.packageName)
                .addCategory(Intent.CATEGORY_LAUNCHER)
        open.putExtra(EXTRA_OPEN_LOCAL_FILES, true)
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            context,
            0,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** The channel the download notifications ride, made once, on demand. */
    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.downloads_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            )
        )
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}

/**
 * The thin bar a track row wears while its download runs: two dips tall,
 * glued to the row's bottom edge, filling with the flight's fraction,
 * with the flight's percent riding at the bar's right end — the same
 * number the notification carries, where the track itself lives. It
 * rides inside the row's own side inset so it never reads as a strip
 * laid across the whole screen. A row whose track is not in flight
 * renders nothing at all.
 */
@Composable
fun ThinDownloadBar(uri: String?, modifier: Modifier = Modifier) {
    val fraction = TrackDownloads.progressOf(uri) ?: return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(2.dp)
                .background(EncoreColors.TextSecondary.copy(alpha = 0.25f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .background(EncoreColors.Green)
            )
        }
        Text(
            text = "${(fraction * 100f).roundToInt().coerceIn(0, 100)}%",
            style = EncoreTheme.typography.bodySmall,
            color = EncoreColors.Green,
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}
