package com.quackify.backend.player

import android.content.Context
import com.quackify.backend.connect.command.CommandTrack
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.net.Net
import com.quackify.backend.core.store.AppPrefs
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import com.quackify.backend.core.util.runSuspendCatching

private val log = Logs.of(Logs.Module.YTM)

private const val MUSIC_HOST = "https://music.youtube.com/youtubei/v1"

private const val VIDEO_HOST = "https://www.youtube.com/youtubei/v1"

private const val GAPIS_HOST = "https://youtubei.googleapis.com/youtubei/v1"

private const val SEARCH_SONGS = "EgWKAQIIAWoKEAkQChAFEAMQBA=="

private const val SEARCH_VIDEOS = "EgWKAQIQAWoKEAkQChAFEAMQBA=="

private const val WEB_REMIX_VERSION = "1.20250101.01.00"

private const val MUSIC_ORIGIN = "https://music.youtube.com"

/** The content playback nonce alphabet the device clients mint nonces from. */
private const val NONCE_ALPHABET =
    "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

private const val DURATION_TOLERANCE_MS = 40_000L

private const val CANDIDATES = 4

private const val VIDEO_CACHE = 32

/** The second store: the first one's remembered videos were picked by the looser reading this one replaced. */
private const val VIDEO_STORE = "quackify.ytm.v2"

private const val VIDEO_INDEX = "video.keys"

private const val STREAM_CACHE = 8

private const val URL_TTL_MS = 15 * 60_000L

private const val CREDIT_EXACT = 40

private const val CREDIT_SHARED = 15

/**
 * Carried by a match whose credit the runtime vouched for rather than
 * shared. A penalty, not a pass: any row genuinely carrying the asked-for
 * artist beats it, so it only decides what plays when nothing properly
 * credited exists.
 */
private const val CREDIT_VOUCHED = -30

/**
 * How exactly two runtimes must agree before one is allowed to stand in
 * for a shared credit: this is the only evidence there is in that case, so
 * it has to be the strong kind.
 */
private const val CREDIT_VOUCH_SECONDS = 2L

private const val LENGTH_TIGHT = 30

private const val LENGTH_CLOSE = 10

private const val VERSION_EXACT = 24

/** A shared live marker outranks every other partial version agreement. */
private const val VERSION_LIVE_SHARED = 18

private const val VERSION_MISS = -10

/** A different take of the song: ranked, but only as the last resort. */
private const val VERSION_TAKE_MISS = -32

/** Past this many seconds of drift the candidate is a different take. */
private const val LENGTH_LIMIT_SECONDS = 30L

/**
 * How far a take both sides mark the same way may still run: each side
 * trims its own crowd and its own fade, and no two trims agree.
 */
private const val TAKE_DRIFT_SECONDS = 90L

/**
 * Containment only counts while one core is nearly all of the other. Past
 * this share of the longer core, a shorter one is a different title hiding
 * inside it ("hello" inside "hello again"), not a different spelling.
 */
private const val CONTAINMENT_FLOOR = 0.75

private val ARTIST_SEPARATORS = Regex(
    """\s*(?:,|&|;|/|\s+and\s+|\s+x\s+|\s+with\s+|\s+feat\.?\s+|\s+ft\.?\s+)\s*""",
    RegexOption.IGNORE_CASE,
)

private val TYPE_LABELS = setOf("song", "video", "album", "single", "ep", "artist")

private val DURATION = Regex("""(\d+):(\d{2})""")

private val BRACKETED = Regex("""[(\[]([^()\[\]]*)[)\]]""")

private val FEATURING = Regex("""\b(feat|ft|featuring)\b.*""")

/** A catalogue title hyphenated onto its version line: "Song - Live in Mexico City". */
private val DASH_SEGMENT = Regex("""\s+[-–—]\s+""")

/** A remaster note and the year it wears, wherever the upload prints it without brackets. */
private val REMASTERED = Regex("""\bremaster(?:ed)?(?:\s*[（(\[]?\s*\d{4}\s*[）)\]]?)?""")

private val NON_ALNUM = Regex("""[^\p{L}\p{N}]""")

private val WHITESPACE = Regex("""\s+""")

private val QUOTES = Regex("[\"“”‘’]")

private val VERSION_WORDS = setOf(
    "remix", "rmx", "refix", "flip", "bootleg", "mashup", "medley", "live",
    "concert", "unplugged", "acoustic", "instrumental", "karaoke", "vocals",
    "vocal", "acapella", "acappella", "backing", "stems", "stem", "cover",
    "demo", "reprise", "remake", "rework", "extended", "edit", "version",
    "mix", "dub", "vip", "session", "sessions", "sped", "slowed", "reverb",
    "nightcore", "lofi", "orchestral", "symphonic", "part", "pt", "chapter",
    // The same takes in the scripts that upload them: a row wearing one of
    // these is as much another take as an English one, and without the word
    // in the set it scored as the original recording.
    "カバー", "カラオケ", "リミックス", "ライブ", "アコースティック", "インスト",
    "バージョン", "歌ってみた", "踊ってみた", "弾いてみた", "翻唱", "现场", "混音",
    "커버", "라이브", "리믹스",
)

/** The Latin take a marker in another script spells, so both spellings agree. */
private val VERSION_FOLD = mapOf(
    "カバー" to "cover", "歌ってみた" to "cover", "踊ってみた" to "cover",
    "弾いてみた" to "cover", "翻唱" to "cover", "커버" to "cover",
    "カラオケ" to "karaoke", "リミックス" to "remix", "混音" to "remix",
    "리믹스" to "remix", "ライブ" to "live", "现场" to "live", "라이브" to "live",
    "アコースティック" to "acoustic", "インスト" to "instrumental",
    "バージョン" to "version",
)

private val NEUTRAL_SEGMENTS = setOf(
    "albumversion", "originalversion", "originalmix", "singleversion",
    "radioversion", "radioedit", "stereoversion", "monoversion",
    "studioversion", "fullversion", "standardversion", "explicitversion",
    "deluxeversion", "originaltrack",
)

private val TRAILING_TAKES = setOf(
    "instrumental", "karaoke", "acapella", "acappella", "remix", "rmx", "nightcore",
)

/** Takes whose whole point is the missing vocal: never a stand-in for the vocal master. */
private val NOVOCAL_TAKES = setOf(
    "instrumental", "karaoke", "acapella", "acappella", "backing", "stems", "stem",
    "vocals", "vocal",
)

private val TRAILING_NOISE = setOf(
    "song", "songs", "video", "audio", "lyrics", "lyric", "official", "full",
    "hd", "hq", "4k", "mp3", "ost", "soundtrack", "mv", "visualizer",
)

/** Bracket words the catalogue never files a row under: credit glue, film
 *  packaging, official-video noise. A bracket's own words ride the query —
 *  these are the ones that only ever rode the cover. */
private val BRACKET_GLUE = setOf(
    "feat", "ft", "featuring", "with", "and", "prod", "produced", "by", "from", "of",
    "the", "a", "an", "music", "motion", "picture", "film", "movie", "theme", "score",
)

/** A bare year — a remaster's, a release's — never part of a title's identity. */
private val YEAR_ONLY = Regex("""\d{4}""")

/**
 * The openers that make a bracket a credit line rather than title identity.
 * The catalogue files the guest under the row's credit, never under the
 * title, so such a bracket's words ride the query but never the core.
 */
private val CREDIT_OPENERS = setOf("with", "feat", "ft", "featuring")

/** Credits that carry no artist worth asking for. */
private val QUERY_JUNK_NAMES = setOf(
    "variousartists", "various", "unknownartist", "unknown",
)

/**
 * Folded for comparing only: full-width forms come down to ASCII, Latin loses
 * its accents, and everything lowercases. An upload without a Turkish
 * keyboard files "Şımarık" under "Simarik", and both spellings are one
 * title. Queries keep their accents; this never leaves the matcher.
 */
private fun fold(text: String): String {
    val norm = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC).lowercase()
    return buildString(norm.length) {
        for (c in norm) when {
            c == 'ı' -> append('i')
            c.code < 0x80 || Character.UnicodeScript.of(c.code) != Character.UnicodeScript.LATIN -> append(c)
            else -> java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD).forEach {
                if (Character.getType(it) != Character.NON_SPACING_MARK.toInt()) append(it)
            }
        }
    }
}

/**
 * The credited artists, each as its own run of words, so that agreement is
 * measured on whole names: "Queen" is inside "Queensrÿche" as text and is
 * not one of its artists, while "Atif Aslam" is genuinely one of the two
 * names in "Atif Aslam, Tulsi Kumar".
 */
private fun artistNames(credit: String): Set<List<String>> =
    fold(credit).split(ARTIST_SEPARATORS)
        .map { name ->
            name.split(WHITESPACE)
                .map { it.replace(NON_ALNUM, "") }
                .filter { it.length > 1 }
        }
        .filter { it.isNotEmpty() && !(it.size == 1 && it[0] in TYPE_LABELS) }
        .toSet()

private fun sameArtist(a: List<String>, b: List<String>): Boolean = runOf(a, b) || runOf(b, a)

/** Whether [outer] carries [inner] as a run of whole words. */
private fun runOf(outer: List<String>, inner: List<String>): Boolean {
    if (inner.isEmpty() || inner.size > outer.size) return false
    return (0..outer.size - inner.size).any { at -> outer.subList(at, at + inner.size) == inner }
}

/** Every credited artist, so the question carries the whole credit the row was filed under. */
private fun creditedArtists(artists: String): String? {
    val names = artists.split(ARTIST_SEPARATORS)
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .filterNot { fold(it).replace(NON_ALNUM, "") in QUERY_JUNK_NAMES }
    return names.joinToString(" ").takeIf { it.isNotBlank() }
}

data class YtStream(
    val videoId: String,
    override val url: String,
    val bitrate: Int,
    val mime: String,
    override val headers: Map<String, String>,
    override val head: ByteArray,
    override val total: Long,
    /** The video's own length in ms, so callers never have to fall back on the track metadata. */
    val lengthMs: Long,
) : StreamBody {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is YtStream) return false
        return videoId == other.videoId &&
            url == other.url &&
            bitrate == other.bitrate &&
            mime == other.mime &&
            headers == other.headers &&
            head.contentEquals(other.head) &&
            total == other.total &&
            lengthMs == other.lengthMs
    }

    override fun hashCode(): Int {
        var result = videoId.hashCode()
        result = 31 * result + url.hashCode()
        result = 31 * result + bitrate
        result = 31 * result + mime.hashCode()
        result = 31 * result + headers.hashCode()
        result = 31 * result + head.contentHashCode()
        result = 31 * result + total.hashCode()
        result = 31 * result + lengthMs.hashCode()
        return result
    }
}

private class YtClient(
    val clientName: String,
    val clientVersion: String,
    val userAgent: String,
    val clientNumber: String = "",
    val host: String = VIDEO_HOST,
    val androidSdk: Int = 0,
    /** The site this client runs on, for browser-shaped clients only. */
    val origin: String = "",
    /**
     * Web-shaped clients: they need the visitor's session context, a signature
     * timestamp and a proof-of-origin token before innertube serves them.
     */
    val webFamily: Boolean = false,
    /** Cobalt-style TV clients announce their own user agent in the context. */
    val uaInContext: Boolean = false,
    /**
     * Device clients that ride the googleapis gateway: their player endpoint
     * takes the video id and a content playback nonce as query params.
     */
    val gapis: Boolean = false,
    /**
     * Whether the client can carry a po token. The googleapis gateway serves
     * the visionos player without any attestation at all.
     */
    val usesAtt: Boolean = true,
    val apiFormat: String = "",
    val clientScreen: String = "",
    val platform: String = "",
    val deviceMake: String = "",
    val deviceModel: String = "",
    val osName: String = "",
    val osVersion: String = "",
) {

    fun context(visitorData: String): JSONObject {
        val client = JSONObject()
            .put("clientName", clientName)
            .put("clientVersion", clientVersion)
            .put("hl", "en")
            .put("gl", "US")
        if (androidSdk > 0) client.put("androidSdkVersion", androidSdk)
        if (uaInContext) client.put("userAgent", userAgent)
        if (clientScreen.isNotBlank()) client.put("clientScreen", clientScreen)
        if (platform.isNotBlank()) client.put("platform", platform)
        if (deviceMake.isNotBlank()) client.put("deviceMake", deviceMake)
        if (deviceModel.isNotBlank()) client.put("deviceModel", deviceModel)
        if (osName.isNotBlank()) client.put("osName", osName)
        if (osVersion.isNotBlank()) client.put("osVersion", osVersion)
        if (visitorData.isNotBlank()) client.put("visitorData", visitorData)
        return JSONObject().put("client", client)
    }

    fun requestHeaders(visitorData: String): Map<String, String> {
        val headers = linkedMapOf(
            "Content-Type" to "application/json",
            "User-Agent" to userAgent,
            "Accept-Language" to "en-US,en;q=0.9",
        )
        if (clientNumber.isNotBlank()) {
            headers["X-YouTube-Client-Name"] = clientNumber
            headers["X-YouTube-Client-Version"] = clientVersion
        }
        if (origin.isNotBlank()) {
            headers["Origin"] = origin
            headers["Referer"] = "$origin/"
        }
        if (apiFormat.isNotBlank()) headers["X-Goog-Api-Format-Version"] = apiFormat
        if (webFamily) {
            headers["X-Goog-Api-Format-Version"] = "1"
            if (origin.isNotBlank()) headers["X-Origin"] = origin
            if (visitorData.isNotBlank()) headers["X-Goog-Visitor-Id"] = visitorData
        }
        return headers
    }

    fun mediaHeaders(): Map<String, String> {
        val headers = linkedMapOf("User-Agent" to userAgent)
        if (origin.isNotBlank()) {
            headers["Origin"] = origin
            headers["Referer"] = "$origin/"
        }
        return headers
    }
}

private val CLIENTS = listOf(
    // The googleapis gateway the visionos app rides: no attestation, no
    // signature timestamp, and the audio urls come out direct. It leads the
    // chain so a cold resolve never has to prime the webview attestation.
    YtClient(
        clientName = "VISIONOS",
        clientVersion = "1.04",
        userAgent = "com.google.visionos.youtube/1.04(RealityDevice17,1; U; CPU visionOS 26_6_0 like Mac OS X; US)",
        host = GAPIS_HOST,
        gapis = true,
        usesAtt = false,
        apiFormat = "2",
        clientScreen = "WATCH",
        platform = "MOBILE",
        deviceMake = "Apple",
        deviceModel = "RealityDevice17,1",
        osName = "visionOS",
        osVersion = "26.6.0.23O770",
    ),
    // The device clients take the content-bound po token in the player request
    // body; with it they hand out direct urls and want no token on the urls.
    YtClient(
        clientName = "ANDROID",
        clientVersion = "21.26.364",
        userAgent = "com.google.android.youtube/21.26.364 (Linux; U; Android 13) gzip",
        clientNumber = "3",
        androidSdk = 34,
    ),
    YtClient(
        clientName = "IOS",
        clientVersion = "21.29.1",
        userAgent = "com.google.ios.youtube/21.29.1 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X)",
        clientNumber = "5",
    ),
    YtClient(
        clientName = "WEB_REMIX",
        clientVersion = "1.20260707.12.00",
        userAgent = Net.DESKTOP_UA,
        clientNumber = "67",
        host = MUSIC_HOST,
        origin = MUSIC_ORIGIN,
        webFamily = true,
    ),
    YtClient(
        clientName = "TVHTML5_SIMPLY",
        clientVersion = "1.0",
        userAgent = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/25.lts.30.1034943-gold " +
                "(unlike Gecko), Unknown_TV_Unknown_0/Unknown (Unknown, Unknown)",
        clientNumber = "75",
        host = MUSIC_HOST,
        origin = MUSIC_ORIGIN,
        webFamily = true,
    ),
)

private class YtCandidate(
    val videoId: String,
    val title: String,
    val subtitle: String = "",
    val squareArt: Boolean = true,
) {
    val artists: Set<List<String>> by lazy { subtitleArtists() }

    val durationSeconds: Long by lazy {
        val groups = subtitle.split('•').lastOrNull()?.trim()?.let(DURATION::matchEntire)?.groupValues
        val minutes = groups?.getOrNull(1)?.toLongOrNull() ?: 0L
        val seconds = groups?.getOrNull(2)?.toLongOrNull() ?: 0L
        minutes * 60 + seconds
    }

    private fun subtitleArtists(): Set<List<String>> =
        artistNames(subtitle.split('•').firstOrNull()?.trim().orEmpty())
}

/** A match that served before: the video it landed on and the visitor the search that found it rode. */
private class VideoMatch(val videoId: String, val visitor: String)

/** The search reply: its candidates plus the visitor the server handed out. */
private class SearchMatch(val candidates: List<YtCandidate>, val visitorData: String)

/**
 * The YouTube Music catalogue, in the open: the player resolves its
 * alternate streams through it, and the download engine resolves its
 * YTM-only flights through it too, whatever the Source Stream stack says.
 */
object YtMusicStreams {

    private val streamFor = LinkedHashMap<String, YtStream>()

    private val expiresAt = HashMap<String, Long>()

    /**
     * A resolve that refuses the warm lease outright: the download wire asks
     * for this when a lease that probed fine still starved mid-file — its
     * video is pinned to a handful of CDN edges, and only a fresh lease
     * gets the chance to land on a different one.
     */
    suspend fun resolveFresh(context: Context, track: CommandTrack): YtStream? {
        forget(track.uri)
        return resolve(context, track)
    }

    suspend fun resolve(context: Context, track: CommandTrack): YtStream? {
        cached(track.uri)?.let { warm ->
            // A url that served when it was warmed can be dead minutes later,
            // and a divert must not commit a stream nobody re-checked. The
            // probe is the same one a fresh resolve pays, and it re-seeds the
            // stream buffer on the way past.
            if (probe(warm.url, warm.headers) != null) {
                return warm
            }
            log.w("the warmed url for '${track.name.ifBlank { track.uri.takeLast(12) }}' " +
                    "stopped serving, resolving fresh"
            )
            forget(track.uri)
        }
        val remembered = recallVideo(context, track.uri)
        if (remembered != null) {
            val stream = streamOf(context, track, YtCandidate(remembered.videoId, track.name), remembered.visitor)
            if (stream != null) {
                remember(track.uri, stream)
                return stream
            }
            log.w("the remembered video '${remembered.videoId}' stopped serving, searching fresh")
            forgetVideo(context, track.uri)
        }
        val found = search(track)
        var ranked = officialRank(track, found.candidates)
        var visitor = found.visitorData
        if (ranked.isEmpty()) {
            // A credit can poison the question it rode in on: catalogues
            // that file a film song under its composer are asking for rows no
            // listener ever searched by, and the whole first round comes
            // back empty. The title alone is asked once, and only now that
            // the credited question has already failed.
            log.i("no official candidate for '${track.name}', asking the title alone")
            val retitled = search(track, withoutCredit = true)
            ranked = officialRank(track, retitled.candidates)
            if (retitled.candidates.isNotEmpty()) visitor = retitled.visitorData
        }
        if (ranked.isEmpty()) {
            // A music-video upload never files under the songs category, so a
            // track that only exists as a video is written off as missing
            // before the videos category is ever asked. It runs only once the
            // songs rounds have failed, so a resolve that finds its song
            // never pays for the extra search.
            log.i("no song candidate for '${track.name}', asking the videos category")
            val watched = search(track, videos = true)
            ranked = officialRank(track, watched.candidates, videos = true)
            if (watched.candidates.isNotEmpty()) visitor = watched.visitorData
            if (ranked.isEmpty()) {
                log.i("no official video candidate for '${track.name}', asking the title alone")
                val retitled = search(track, withoutCredit = true, videos = true)
                ranked = officialRank(track, retitled.candidates, videos = true)
                if (retitled.candidates.isNotEmpty()) visitor = retitled.visitorData
            }
        }
        if (ranked.isEmpty()) {
            log.w("no youtube music match for '${track.name.ifBlank { track.uri.takeLast(12) }}'")
            return null
        }
        for (candidate in ranked.take(CANDIDATES)) {
            val stream = streamOf(context, track, candidate, visitor) ?: continue
            remember(track.uri, stream)
            rememberVideo(context, track.uri, stream.videoId, visitor)
            return stream
        }
        log.w("no stream for '${track.name.ifBlank { track.uri.takeLast(12) }}' after ${ranked.size} ranked candidates")
        return null
    }

    /**
     * The catalogue's own audio for the track: a song row, the same take, the
     * same credit. Version markers score instead of veto, weighted so a live
     * query keeps ranking live takes above the studio master while a video
     * row, a cover by another artist or a grossly wrong length is still
     * dropped rather than streamed. Nothing ever falls back onto a row the
     * scores refused: the search engine's ordering is not an endorsement,
     * and a refused row is how the wrong song ends up playing.
     */
    private fun officialRank(
        track: CommandTrack,
        candidates: List<YtCandidate>,
        videos: Boolean = false,
    ): List<YtCandidate> {
        val wanted = TitleParts.of(track.name)
        val wantedArtists = artistNames(track.artists)
        return candidates.mapNotNull { candidate ->
            if (!videos && !candidate.squareArt) return@mapNotNull null
            val have = TitleParts.of(candidate.title)
            if (have.core.isBlank() || wanted.core.isBlank()) return@mapNotNull null
            if (!titlesMatch(wanted, have)) return@mapNotNull null
            val drift = driftSeconds(track, candidate)
            val credited = creditScore(wantedArtists, candidate.artists)
            // A credit that shares nobody with the row is a cover — unless
            // the title is exact and the runtime vouches for the master
            // underneath. Film catalogues file a song under its composer
            // while every store files it under its singer, and neither
            // credit mentions the other; only the length tells them apart,
            // so only the length may.
            val credit = credited
                ?: CREDIT_VOUCHED.takeIf {
                    wanted.core == have.core && drift != null && drift <= CREDIT_VOUCH_SECONDS
                }
                ?: return@mapNotNull null
            val version = versionScore(wanted.versions, have.versions)
            // A no-vocal take is not the song with the vocal left out of its
            // title: whatever the scores say, it is never what was asked for.
            if (have.versions.any { it in NOVOCAL_TAKES && it !in wanted.versions }) {
                return@mapNotNull null
            }
            val length = lengthScore(drift, credited, wanted.versions, have.versions)
                ?: return@mapNotNull null
            candidate to (credit + length + version)
        }.sortedByDescending { it.second }.map { it.first }
    }

    private fun versionScore(wanted: Set<String>, have: Set<String>): Int = when {
        wanted == have -> VERSION_EXACT
        "live" in wanted && "live" in have -> VERSION_LIVE_SHARED
        ("live" in wanted) != ("live" in have) -> VERSION_TAKE_MISS
        else -> VERSION_MISS
    }

    private fun titlesMatch(wanted: TitleParts, have: TitleParts): Boolean {
        if (wanted.core == have.core) return true
        if (wanted.core.length <= 3 || have.core.length <= 3) return false
        val longer = maxOf(wanted.core.length, have.core.length)
        val shorter = minOf(wanted.core.length, have.core.length)
        if (shorter < longer * CONTAINMENT_FLOOR) return false
        return wanted.core.contains(have.core) || have.core.contains(wanted.core)
    }

    private fun creditScore(wanted: Set<List<String>>, have: Set<List<String>>): Int? {
        if (wanted.isEmpty() || have.isEmpty()) return 0
        val shared = wanted.any { w -> have.any { h -> sameArtist(w, h) } }
        if (!shared) return null
        return if (wanted == have) CREDIT_EXACT else CREDIT_SHARED
    }

    /**
     * Points for the runtimes agreeing, or null when they are too far apart
     * to be the same recording. The strongest signal a wrong song cannot
     * fake: the ten-minute loop, the snippet, the album side. A take both
     * sides mark the same way is measured more kindly — each side trims its
     * own crowd and its own fade, and the same live master is routinely half
     * a minute apart between catalogues.
     */
    private fun lengthScore(
        drift: Long?,
        credited: Int?,
        wanted: Set<String>,
        have: Set<String>,
    ): Int? = when {
        drift == null -> 0
        drift <= 3 -> LENGTH_TIGHT
        drift <= 10 -> LENGTH_CLOSE
        drift <= LENGTH_LIMIT_SECONDS -> 0
        credited != null && credited > 0 && wanted.isNotEmpty() && wanted == have &&
            drift <= TAKE_DRIFT_SECONDS -> 0
        else -> null
    }

    /** How far the row's stated runtime sits from the track's, or null when either side stays quiet. */
    private fun driftSeconds(track: CommandTrack, candidate: YtCandidate): Long? {
        val wantedSec = track.durationMs / 1000
        if (wantedSec <= 0 || candidate.durationSeconds <= 0) return null
        return kotlin.math.abs(wantedSec - candidate.durationSeconds)
    }

    private class TitleParts private constructor(
        val words: List<String>,
        val core: String,
        val versions: Set<String>,
        val asking: List<String>,
    ) {

        /** The title as it should be asked for: the words it spells, in the order it spells them. */
        fun spaced(): String = asking.joinToString(" ")

        companion object {
            fun of(raw: String): TitleParts {
                var text = fold(raw).replace(QUOTES, " ")
                var asking = text
                val versions = LinkedHashSet<String>()
                var depth = 3
                while (depth-- > 0) {
                    val strippedText = stripBrackets(text, versions, false)
                    val strippedAsking = stripBrackets(asking, versions, true)
                    if (strippedText == text && strippedAsking == asking) break
                    text = strippedText
                    asking = strippedAsking
                }
                // An aside the upload never bothered to close keeps the rest
                // of the line: better to read its words as marks than to let
                // half of it bleed into the core. Its own words still ride
                // the query with everything the closed ones kept.
                text = closeOpenBracket(text, versions, false)
                asking = closeOpenBracket(asking, versions, true)
                // A remaster is the same recording wearing a new year, and
                // the year it drags in would otherwise sit in the core.
                text = REMASTERED.replace(text, " ")
                asking = REMASTERED.replace(asking, " ")
                text = text.replace(FEATURING, " ")
                asking = asking.replace(FEATURING, " ")
                val segments = text.split(DASH_SEGMENT)
                if (segments.size > 1) {
                    for (index in 1 until segments.size) {
                        bracketKeep(segments[index], versions, false)
                    }
                    text = segments.first()
                }
                val askSegments = asking.split(DASH_SEGMENT)
                if (askSegments.size > 1) {
                    asking = askSegments.joinToString(" ")
                }
                var words = text.split(WHITESPACE)
                    .map { it.replace(NON_ALNUM, "") }
                    .filter { it.isNotEmpty() }
                // The article one catalogue drops and another keeps is a
                // spelling, not a different title: "The Chain" files under
                // "Chain" too — for the matcher. The query keeps asking
                // with the article the title spells.
                if (words.size > 1 && words.first() == "the") words = words.drop(1)
                while (words.size > 1) {
                    val last = words.last()
                    if (last in TRAILING_TAKES) {
                        versions += last
                        words = words.dropLast(1)
                    } else if (last in TRAILING_NOISE) {
                        words = words.dropLast(1)
                    } else break
                }
                var askWords = asking.split(WHITESPACE)
                    .map { it.replace(NON_ALNUM, "") }
                    .filter { it.isNotEmpty() }
                while (askWords.size > 1 && askWords.last() in TRAILING_NOISE) {
                    askWords = askWords.dropLast(1)
                }
                return TitleParts(words, words.joinToString(""), versions, askWords)
            }

            private fun stripBrackets(source: String, versions: MutableSet<String>, withMarks: Boolean): String {
                var cursor = 0
                var out: StringBuilder? = null
                for (match in BRACKETED.findAll(source)) {
                    val kept = bracketKeep(match.groupValues[1], versions, withMarks)
                    if (out == null) out = StringBuilder(source.length)
                    out.append(source, cursor, match.range.first).append(' ')
                        .append(kept.joinToString(" ")).append(' ')
                    cursor = match.range.last + 1
                }
                out ?: return source
                out.append(source, cursor, source.length)
                return out.toString()
            }

            private fun closeOpenBracket(source: String, versions: MutableSet<String>, withMarks: Boolean): String {
                val open = source.indexOfFirst { it == '(' || it == '[' }
                if (open < 0) return source
                val kept = bracketKeep(source.substring(open + 1), versions, withMarks)
                return source.substring(0, open) + " " + kept.joinToString(" ")
            }

            /**
             * Files the segment's take markers under [versions] and answers
             * the words of its own that the query should still carry. The
             * catalogue files "Love Nwatiti (ah, ah, ah)" under the whole
             * name, and a query asked without its brackets comes back with
             * the plain original take — so the bracket's own words ride
             * along now, take markers among them and in their spelled
             * order when [withMarks] holds. What stays behind is packaging
             * and credit glue (the official-video noise, a feat line whose
             * credit the artist side already carries) and a bare remaster
             * year.
             */
            private fun bracketKeep(segment: String, versions: MutableSet<String>, withMarks: Boolean): List<String> {
                val words = segment.split(WHITESPACE)
                    .map { it.replace(NON_ALNUM, "") }
                    .filter { it.isNotEmpty() }
                if (words.isEmpty() || words.joinToString("") in NEUTRAL_SEGMENTS) return emptyList()
                // A bracket a credit opener introduces is the credit it
                // spells: "Ojos Tristes (with The Marías)" is filed by the
                // catalogue under "Ojos Tristes" with the guest in the credit,
                // and the guest's name left in the core would outgrow the row
                // and refuse the very song the query asked for. The query keeps
                // asking with the guest; only the core drops the line.
                if (words.first() in CREDIT_OPENERS && !withMarks) return emptyList()
                val marks = words.filter { it in VERSION_WORDS }
                if (marks.isNotEmpty()) versions += marks.map { VERSION_FOLD[it] ?: it }
                return words.filterNot {
                    (!withMarks && it in VERSION_WORDS) || it in TRAILING_NOISE || it in TYPE_LABELS ||
                        it in BRACKET_GLUE || YEAR_ONLY.matches(it)
                }
            }
        }
    }

    private fun cached(trackUri: String): YtStream? = synchronized(streamFor) {
        if (expiresAt[trackUri]?.let { it > System.currentTimeMillis() } != true) return null
        return streamFor[trackUri]
    }

    private fun remember(trackUri: String, stream: YtStream) {
        synchronized(streamFor) {
            streamFor.remove(trackUri)
            streamFor[trackUri] = stream
            expiresAt[trackUri] = System.currentTimeMillis() + URL_TTL_MS
            while (streamFor.size > STREAM_CACHE) {
                val oldest = streamFor.keys.firstOrNull() ?: break
                streamFor.remove(oldest)
                expiresAt.remove(oldest)
            }
        }
    }

    /** Drops a cached stream whose url stopped serving, so the next resolve pays for a fresh one. */
    private fun forget(trackUri: String) {
        synchronized(streamFor) {
            streamFor.remove(trackUri)
            expiresAt.remove(trackUri)
        }
    }

    /** Persists the match so a later process start skips the search round trip. */
    private fun rememberVideo(context: Context, uri: String, videoId: String, visitor: String) {
        runSuspendCatching {
            val prefs = AppPrefs.prefs(context, VIDEO_STORE)
            val editor = prefs.edit()
                .putString(uri, JSONObject().put("v", videoId).put("vis", visitor).toString())
            val keys = prefs.getString(VIDEO_INDEX, "").orEmpty()
                .split(',').filter { it.isNotBlank() }.toMutableList()
            keys.remove(uri)
            keys.add(uri)
            while (keys.size > VIDEO_CACHE) editor.remove(keys.removeAt(0))
            editor.putString(VIDEO_INDEX, keys.joinToString(","))
            editor.apply()
        }
    }

    private fun recallVideo(context: Context, uri: String): VideoMatch? {
        val raw = runSuspendCatching {
            AppPrefs.prefs(context, VIDEO_STORE).getString(uri, null)
        }.getOrNull() ?: return null
        val json = runSuspendCatching { JSONObject(raw) }.getOrNull() ?: return null
        val videoId = json.optString("v").takeIf { it.isNotBlank() } ?: return null
        return VideoMatch(videoId, json.optString("vis"))
    }

    private fun forgetVideo(context: Context, uri: String) {
        runSuspendCatching {
            val prefs = AppPrefs.prefs(context, VIDEO_STORE)
            val keys = prefs.getString(VIDEO_INDEX, "").orEmpty()
                .split(',').filter { it.isNotBlank() }.toMutableList()
            if (!keys.remove(uri)) return
            prefs.edit().remove(uri).putString(VIDEO_INDEX, keys.joinToString(",")).apply()
        }
    }

    /**
     * The remembered video matches and the stream urls resolved on their
     * backs: the url side is only ever a minutes-long lease, the match side
     * is what skips the search round trip, and both rebuild themselves as
     * tracks play. Login and other credentials sit in their own stores and
     * never pass through here.
     */
    fun clearCache(context: Context) {
        synchronized(streamFor) {
            streamFor.clear()
            expiresAt.clear()
        }
        runSuspendCatching { AppPrefs.prefs(context, VIDEO_STORE).edit().clear().apply() }
        log.i("ytm video matches cleared")
    }

    private suspend fun search(
        track: CommandTrack,
        withoutCredit: Boolean = false,
        videos: Boolean = false,
    ): SearchMatch {
        // The catalogue is asked in the words it files the track under: the
        // title with its packaging stripped but its bracketed identity and
        // its take markers kept, plus the whole credit. A raw title hands the
        // backend the film the song is from and every guest it can carry —
        // words no row was ever filed under, and a track written off as
        // missing before any of the matching ever ran.
        val query = buildString {
            append(TitleParts.of(track.name).spaced())
            if (!withoutCredit) creditedArtists(track.artists)?.let { append(' ').append(it) }
        }.trim()
        if (query.isBlank()) return SearchMatch(emptyList(), "")
        val body = JSONObject()
            .put(
                "context",
                JSONObject().put(
                    "client",
                    JSONObject()
                        .put("clientName", "WEB_REMIX")
                        .put("clientVersion", WEB_REMIX_VERSION)
                        .put("hl", "en")
                        .put("gl", "US"),
                ),
            )
            .put("query", query)
            .put("params", if (videos) SEARCH_VIDEOS else SEARCH_SONGS)
        val headers = mapOf(
            "Content-Type" to "application/json",
            "User-Agent" to Net.DESKTOP_UA,
            "Origin" to "https://music.youtube.com",
            "Referer" to "https://music.youtube.com/",
            "X-YouTube-Client-Name" to "67",
            "X-YouTube-Client-Version" to WEB_REMIX_VERSION,
        )
        val response = Net.postJson("$MUSIC_HOST/search?prettyPrint=false", body.toString(), headers, tag = "ytm-search")
        val json = response?.takeIf { it.ok }?.json()
        if (json == null) {
            log.w("search failed ${response?.code ?: "no response"}")
            return SearchMatch(emptyList(), "")
        }
        val parsed = ArrayList<YtCandidate>()
        val seen = HashSet<String>()
        scanResults(json.opt("contents"), parsed, seen)
        // the reply's visitor rides along: the device clients borrow it when no
        // attestation session is around to provide one of its own
        val visitor = json.optJSONObject("responseContext")?.text("visitorData")
            ?.let { runSuspendCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            .orEmpty()
        log.i("search '${query.take(48)}' -> ${parsed.size} ${if (videos) "videos" else "songs"}")
        return SearchMatch(parsed, visitor)
    }

    private fun scanResults(node: Any?, out: MutableList<YtCandidate>, seen: MutableSet<String>) {
        when (node) {
            is JSONObject -> {
                val item = node.optJSONObject("musicResponsiveListItemRenderer")
                if (item != null) {
                    val videoId = item.optJSONObject("playlistItemData")?.text("videoId").orEmpty()
                    if (videoId.isNotBlank() && seen.add(videoId)) {
                        val title = columnText(item.optJSONArray("flexColumns"), 0)
                        val subtitle = columnText(item.optJSONArray("flexColumns"), 1)
                        out.add(YtCandidate(videoId, title, subtitle, squareArt(item)))
                    }
                }
                for (key in node.keys()) scanResults(node.opt(key), out, seen)
            }
            is JSONArray -> for (index in 0 until node.length()) scanResults(node.opt(index), out, seen)
        }
    }

    /**
     * Catalogue songs ship square album art; a music-video upload ships a
     * widescreen still. Missing dimensions count as square so a row is never
     * dropped over a field YouTube left out.
     */
    private fun squareArt(item: JSONObject): Boolean {
        val thumbs = item.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
        val last = thumbs?.optJSONObject(thumbs.length() - 1) ?: return true
        val width = last.text("width").toDoubleOrNull() ?: return true
        val height = last.text("height").toDoubleOrNull() ?: return true
        if (width <= 0.0 || height <= 0.0) return true
        return width / height in 0.85..1.15
    }

    private fun columnText(columns: JSONArray?, index: Int): String {
        val column = columns?.optJSONObject(index)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            ?.optJSONArray("runs")
            ?: return ""
        val parts = (0 until column.length()).mapNotNull { index ->
            column.optJSONObject(index)?.text("text").orEmpty().takeIf { it.isNotBlank() }
        }
        return parts.joinToString(" ").replace(Regex("\\s*•\\s*"), " • ").trim()
    }

    private suspend fun streamOf(
        context: Context,
        track: CommandTrack,
        candidate: YtCandidate,
        visitor: String,
    ): YtStream? {
        for (client in CLIENTS) {
            val session = if (client.usesAtt) PoTokenGate.session(context) else null
            if (client.webFamily && session == null) continue
            // The player request body carries the content-bound token (minted
            // per video); the stream urls carry the session-bound one instead.
            val contentToken = session?.let { PoTokenGate.videoToken(context, candidate.videoId) }
            val sessionToken = session?.requestToken
            val visitorData = session?.visitorData ?: visitor
            val poToken = contentToken ?: sessionToken?.takeIf { client.webFamily }
            var reply = playerFormats(client, candidate.videoId, visitorData, poToken)
            if (reply == null && client.webFamily && contentToken != null && contentToken != sessionToken) {
                // the surfaces disagree across sources; give the other binding a shot
                reply = playerFormats(client, candidate.videoId, visitorData, sessionToken)
            }
            if (reply == null) continue
            if (reply.lengthSeconds > 0L && track.durationMs > 0L &&
                kotlin.math.abs(reply.lengthSeconds * 1000L - track.durationMs) > driftLimitMs(track, candidate)
            ) {
                log.w("'${candidate.videoId}' is ${reply.lengthSeconds}s, the track is ${track.durationMs / 1000}s, wrong take")
                return null
            }
            var served = false
            for (format in orderedFormats(reply.formats)) {
                val base = format.text("url")
                if (base.isBlank()) continue
                // the device clients want their urls bare; the web family wants
                // the session-bound token riding the query string
                val urls = ArrayList<String>()
                urls.add(base)
                if (sessionToken != null) urls.add(base.withPot(sessionToken))
                if (contentToken != null && contentToken != sessionToken) urls.add(base.withPot(contentToken))
                var picked: String? = null
                var seeded: Probe? = null
                for (url in urls) {
                    val probed = probe(url, client.mediaHeaders()) ?: continue
                    picked = url
                    seeded = probed
                    break
                }
                if (picked == null || seeded == null) {
                    log.w("itag ${format.optInt("itag")} from ${client.clientName} refused the probe")
                    continue
                }
                served = true
                val bitrate = format.optInt("averageBitrate", format.optInt("bitrate", 0))
                log.i("'${candidate.videoId}' via ${client.clientName} itag=${format.optInt("itag")} " +
                        "${format.text("mimeType")} ${bitrate}b serves"
                )
                return YtStream(
                    candidate.videoId,
                    picked,
                    bitrate,
                    format.text("mimeType"),
                    client.mediaHeaders(),
                    seeded.head,
                    seeded.total,
                    reply.lengthSeconds * 1000L,
                )
            }
            if (!served) {
                log.w("${client.clientName} offered no direct audio url for '${candidate.videoId}'")
            }
        }
        return null
    }

    private fun String.withPot(token: String): String =
        this + (if (contains('?')) "&" else "?") + "pot=$token"

    /**
     * How far the served video may run from the track before it is another
     * take. The search row's stated runtime is gone by now; the player's own
     * number is the honest one. A take the title marks the same way gets the
     * same crowd-and-fade leash here that the ranking gave it there.
     */
    private fun driftLimitMs(track: CommandTrack, candidate: YtCandidate): Long {
        val wanted = TitleParts.of(track.name)
        val have = TitleParts.of(candidate.title)
        val sameTake = wanted.versions.isNotEmpty() && wanted.versions == have.versions
        val credited = creditScore(artistNames(track.artists), candidate.artists)
        return if (sameTake && credited != null && credited > 0) {
            TAKE_DRIFT_SECONDS * 1000L
        } else {
            DURATION_TOLERANCE_MS
        }
    }

    /** A fresh content playback nonce, the device gateway's request salt. */
    private fun nonce(): String = buildString {
        repeat(12) { append(NONCE_ALPHABET[NONCE_ALPHABET.indices.random()]) }
    }

    private class PlayerReply(val lengthSeconds: Long, val formats: List<JSONObject>)

    private suspend fun playerFormats(
        client: YtClient,
        videoId: String,
        visitorData: String,
        poToken: String?,
    ): PlayerReply? {
        val body = JSONObject()
            .put("context", client.context(visitorData))
            .put("videoId", videoId)
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)
        if (client.webFamily) {
            body.put("playbackContext", JSONObject().put("contentPlaybackContext",
                JSONObject().put("signatureTimestamp", SignatureStamp.current())))
        }
        if (poToken != null) {
            body.put("serviceIntegrityDimensions",
                JSONObject().put("poToken", poToken))
        }
        val endpoint = if (client.gapis) {
            // the googleapis gateway wants the video id and a fresh playback
            // nonce up front, both as query params and in the body
            val nonce = nonce()
            body.put("cpn", nonce)
            "${client.host}/player?prettyPrint=false&t=$nonce&id=$videoId"
        } else {
            "${client.host}/player?prettyPrint=false"
        }
        val response = Net.postJson(
            endpoint,
            body.toString(),
            client.requestHeaders(visitorData),
            tag = "ytm-player",
        )
        val json = response?.takeIf { it.ok }?.json()
        if (json == null) {
            log.w("${client.clientName} player ${response?.code ?: "no response"}")
            return null
        }
        val status = json.optJSONObject("playabilityStatus")?.text("status").orEmpty()
        if (status != "OK") {
            log.w("${client.clientName} playability $status")
            return null
        }
        val adaptive = json.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats")
        if (adaptive == null) {
            log.w("${client.clientName} playability ok but no streaming data")
            return null
        }
        val formats = (0 until adaptive.length()).mapNotNull { adaptive.optJSONObject(it) }
        if (formats.isEmpty()) {
            log.w("${client.clientName} playability ok but no formats")
            return null
        }
        val length = json.optJSONObject("videoDetails")?.text("lengthSeconds")?.toLongOrNull() ?: 0L
        return PlayerReply(length, formats)
    }

    private fun orderedFormats(formats: List<JSONObject>): List<JSONObject> = formats.asSequence()
        .filter { it.text("mimeType").startsWith("audio/") }
        .filter { it.text("url").isNotBlank() }
        .sortedWith(
            compareBy(
                { !it.text("mimeType").startsWith("audio/mp4") },
                { -it.optInt("averageBitrate", it.optInt("bitrate", 0)) },
            ),
        )
        .toList()

    private class Probe(val head: ByteArray, val total: Long)

    /**
     * The serving check doubles as the stream seed: it pulls the first buffer
     * chunk and the total length out of the range reply, so playback starts
     * off bytes already in hand instead of re-opening the url.
     */
    private suspend fun probe(url: String, headers: Map<String, String>): Probe? {
        val sample = Net.blob(
            url,
            headers + mapOf("Range" to "bytes=0-${StreamBuffer.CHUNK - 1}"),
            tag = "ytm-probe",
        )?.takeIf { it.ok && it.bytes.isNotEmpty() } ?: return null
        val total = if (sample.code == 206) {
            sample.header("content-range").substringAfter('/').trim().toLongOrNull()
        } else {
            sample.bytes.size.toLong()
        }
        return Probe(sample.bytes, total ?: 0L)
    }
}

/**
 * The signature timestamp the web clients borrow from the web player build;
 * fetched rarely and cached hard because it only moves with player releases.
 */
private object SignatureStamp {

    private const val FRESH_MS = 12 * 60 * 60_000L

    @Volatile
    private var stamp: Int = 0

    @Volatile
    private var fetchedAt: Long = 0L

    private val lock = Mutex()

    suspend fun current(): Int {
        stamp.takeIf { it > 0 && System.currentTimeMillis() - fetchedAt < FRESH_MS }?.let { return it }
        return lock.withLock {
            stamp.takeIf { it > 0 && System.currentTimeMillis() - fetchedAt < FRESH_MS }?.let { return it }
            val found = fetch() ?: stamp
            if (found > 0) {
                stamp = found
                fetchedAt = System.currentTimeMillis()
            }
            found
        }
    }

    private suspend fun fetch(): Int? {
        val api = Net.get(
            "https://www.youtube.com/iframe_api",
            mapOf("User-Agent" to Net.DESKTOP_UA),
            tag = "ytm-sts",
        )?.takeIf { it.ok }?.body ?: run {
            log.w("iframe api refused, no signature timestamp")
            return null
        }
        // the api body escapes forward slashes inside its javascript strings
        val hash = Regex("""/s/player/([a-f0-9]{8})/""").find(api.replace("\\/", "/"))
            ?.groupValues?.getOrNull(1) ?: run {
            log.w("no player hash in the iframe api")
            return null
        }
        val base = Net.get(
            "https://www.youtube.com/s/player/$hash/player_ias.vflset/en_US/base.js",
            mapOf("User-Agent" to Net.DESKTOP_UA),
            tag = "ytm-sts",
        )?.takeIf { it.ok }?.body ?: run {
            log.w("player script $hash refused")
            return null
        }
        val value = Regex("""signatureTimestamp[=:]"?(\d{4,6})"?""").find(base)?.groupValues?.getOrNull(1)
        val parsed = value?.toIntOrNull() ?: 0
        if (parsed > 0) log.i("signature timestamp $parsed from player $hash")
        else log.w("no signature timestamp in player $hash")
        return parsed.takeIf { it > 0 }
    }
}
