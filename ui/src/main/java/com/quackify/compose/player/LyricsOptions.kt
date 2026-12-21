package com.quackify.compose.player

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.quackify.backend.core.store.AppPrefs
import com.quackify.backend.core.store.StreamSource
import com.quackify.backend.library.lyrics.LyricsProvider
import java.util.Locale

/** Sentinel for "translate into whatever language the device is using". */
const val TRANSLATION_DEVICE_LANGUAGE = "device"

/** Lyrics offset range: ±10 seconds, in tenths of a second. */
const val LYRICS_OFFSET_TENTHS_MIN = -100
const val LYRICS_OFFSET_TENTHS_MAX = 100

/** Which third of the screen the fullscreen lyrics column occupies. */
enum class LyricsAlignment { LEFT, CENTER, RIGHT }

/** How a word-synced line highlights the word being sung. */
enum class WordSyncEffect { SWEEP, SCALE }

object LyricsOptions {

    private const val PREFS = "quackify.client"

    private const val KEY_ENABLED = "lyricsEnabled"

    private const val KEY_PREVIEW = "lyricsPreviewEnabled"

    /** The lyrics card that sits below the player in the fullscreen view. */
    private const val KEY_CARD = "lyricsCardEnabled"

    private const val KEY_PRIORITIZE_WORD_SYNCED = "lyricsPrioritizeWordSynced"

    private const val KEY_PROVIDER_ORDER = "lyricsProviderOrder"

    private const val KEY_YTM_PROVIDER_ORDER = "lyricsYtmProviderOrder"

    private const val KEY_TRANSLATION_ENABLED = "lyricsTranslationEnabled"

    private const val KEY_TRANSLATION_LANGUAGE = "lyricsTranslationLanguage"

    /** Positive: lyrics run late, show them earlier. Stored in ms, shown in tenths of a second. */
    private const val KEY_OFFSET_TENTHS = "lyricsOffsetTenths"

    /** Screen stays awake while the fullscreen lyrics reader is open. */
    private const val KEY_KEEP_SCREEN_ON = "lyricsKeepScreenOn"

    private const val KEY_DEEP_FEEL = "lyricsDeepFeel"

    private const val KEY_COOL_LYRICS = "lyricsCoolLyrics"

    /** The fullscreen reader ends with a blurred sneak peek of the next track's opening lines. */
    private const val KEY_NEXT_TRACK_PEEK = "lyricsNextTrackPeek"

    /** Where the fullscreen reader's column sits: left, centre or right of the screen. */
    private const val KEY_ALIGNMENT = "lyricsAlignment"

    /** Where the preview line above the title sits: left, centre or right. */
    private const val KEY_PREVIEW_ALIGNMENT = "lyricsPreviewAlignment"

    /** Where the tablet's line under the cover art sits: left, centre or right. */
    private const val KEY_UNDER_COVER_ALIGNMENT = "lyricsUnderCoverAlignment"

    /** Where the lyrics preview under the player sits: left, centre or right. */
    private const val KEY_CARD_ALIGNMENT = "lyricsCardAlignment"

    /** How word-synced lines highlight the sung word: sweep or scale. */
    private const val KEY_WORD_SYNC_EFFECT = "lyricsWordSyncEffect"

    private const val KEY_TRANSCRIPT_SMOOTH_SWEEP = "transcriptSmoothSweepEnabled"

    private const val KEY_TRANSCRIPT_OFFSET_TENTHS = "transcriptOffsetTenths"

    private const val KEY_TRANSCRIPT_TRANSLATION = "transcriptTranslationEnabled"

    /** The transcript card that sits below the player in the fullscreen view. */
    private const val KEY_TRANSCRIPT_CARD = "transcriptCardEnabled"

    /** Where the fullscreen transcript's column sits: left, centre or right. */
    private const val KEY_TRANSCRIPT_ALIGNMENT = "transcriptAlignment"

    /** How word-synced transcript lines highlight the spoken word. */
    private const val KEY_TRANSCRIPT_WORD_SYNC_EFFECT = "transcriptWordSyncEffect"

    var enabled by mutableStateOf(true)
        private set

    var preview by mutableStateOf(true)
        private set

    /** Whether the lyrics card below the player is shown at all. */
    var card by mutableStateOf(true)
        private set

    var prioritizeWordSynced by mutableStateOf(true)
        private set

    /** "device" follows the device locale; anything else is a language code. */
    var translationLanguage by mutableStateOf(TRANSLATION_DEVICE_LANGUAGE)
        private set

    var translationEnabled by mutableStateOf(false)
        private set

    /** The saved master chain; per-stream chains are filtered views of it. */
    var providerOrder by mutableStateOf(LyricsProvider.offered)
        private set

    /** The provider chain used while the audio streams from YouTube Music. */
    var ytmProviderOrder by mutableStateOf(LyricsProvider.offeredFor(StreamSource.YT_MUSIC))
        private set

    /**
     * How far off the vocal the lyrics feel, in tenths of a second. Positive
     * means lyrics arrive late, so the sweep is shifted earlier by that much.
     * The clamped range keeps one bad drag from throwing the sweep half a
     * minute away from the vocal.
     */
    var offsetTenths by mutableStateOf(0)
        private set

    var keepScreenOn by mutableStateOf(false)
        private set

    var deepFeelEnabled by mutableStateOf(false)
        private set

    var coolLyricsEnabled by mutableStateOf(false)
        private set

    var coolReaderHoldsWindow by mutableStateOf(false)

    var nextTrackPeek by mutableStateOf(true)
        private set

    /** Where the reader's column sits; the peek and credit line follow it.
     *  Left is the default — it reads like a page of text, and the centered
     *  column was the outlier users kept switching away from. */
    var alignment by mutableStateOf(LyricsAlignment.LEFT)
        private set

    /** Where the preview line above the title leans. Left keeps the strip
     *  reading like the page it has always been. */
    var previewAlignment by mutableStateOf(LyricsAlignment.LEFT)
        private set

    /** Where the tablet's line under the cover art leans. Centred matches
     *  the pane it sits in, which is itself centred under the artwork. */
    var underCoverAlignment by mutableStateOf(LyricsAlignment.CENTER)
        private set

    /** Where the lyrics preview under the player leans. */
    var cardAlignment by mutableStateOf(LyricsAlignment.LEFT)
        private set

    /** How word-synced lines highlight the sung word. The sweep is the
     *  long-standing default; the scale grows each word as it is sung. */
    var wordSyncEffect by mutableStateOf(WordSyncEffect.SWEEP)
        private set

    var transcriptSmoothSweep by mutableStateOf(true)
        private set

    var transcriptOffsetTenths by mutableStateOf(0)
        private set

    var transcriptTranslationEnabled by mutableStateOf(false)
        private set

    /** Whether the transcript card below the player is shown at all. */
    var transcriptCard by mutableStateOf(true)
        private set

    /** Where the fullscreen transcript's column sits. The transcript is
     *  prose, so it starts on the left; the reader can centre or right it. */
    var transcriptAlignment by mutableStateOf(LyricsAlignment.LEFT)
        private set

    /** How word-synced transcript lines highlight the spoken word, picked
     *  from the transcript's three-dot menu rather than Settings. */
    var transcriptWordSyncEffect by mutableStateOf(WordSyncEffect.SWEEP)
        private set

    fun load(context: Context) {
        val prefs = AppPrefs.prefs(context, PREFS)
        enabled = prefs.getBoolean(KEY_ENABLED, true)
        preview = prefs.getBoolean(KEY_PREVIEW, true)
        card = prefs.getBoolean(KEY_CARD, true)
        prioritizeWordSynced = prefs.getBoolean(KEY_PRIORITIZE_WORD_SYNCED, true)
        providerOrder = readProviderOrder(prefs.getString(KEY_PROVIDER_ORDER, null))
        ytmProviderOrder = LyricsProvider.orderedFor(
            readProviderOrder(
                prefs.getString(KEY_YTM_PROVIDER_ORDER, null),
                LyricsProvider.offeredFor(StreamSource.YT_MUSIC),
            ),
            StreamSource.YT_MUSIC,
        )
        translationEnabled = prefs.getBoolean(KEY_TRANSLATION_ENABLED, false)
        translationLanguage = prefs.getString(KEY_TRANSLATION_LANGUAGE, null)
            ?.takeIf { it.isNotBlank() }
            ?: TRANSLATION_DEVICE_LANGUAGE
        offsetTenths = prefs.getInt(KEY_OFFSET_TENTHS, 0).coerceIn(LYRICS_OFFSET_TENTHS_MIN, LYRICS_OFFSET_TENTHS_MAX)
        keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN_ON, false)
        deepFeelEnabled = prefs.getBoolean(KEY_DEEP_FEEL, false)
        coolLyricsEnabled = prefs.getBoolean(KEY_COOL_LYRICS, false)
        nextTrackPeek = prefs.getBoolean(KEY_NEXT_TRACK_PEEK, true)
        alignment = prefs.getString(KEY_ALIGNMENT, null)
            ?.let { saved -> LyricsAlignment.entries.firstOrNull { it.name == saved } }
            ?: LyricsAlignment.LEFT
        previewAlignment = prefs.getString(KEY_PREVIEW_ALIGNMENT, null)
            ?.let { saved -> LyricsAlignment.entries.firstOrNull { it.name == saved } }
            ?: LyricsAlignment.LEFT
        underCoverAlignment = prefs.getString(KEY_UNDER_COVER_ALIGNMENT, null)
            ?.let { saved -> LyricsAlignment.entries.firstOrNull { it.name == saved } }
            ?: LyricsAlignment.CENTER
        cardAlignment = prefs.getString(KEY_CARD_ALIGNMENT, null)
            ?.let { saved -> LyricsAlignment.entries.firstOrNull { it.name == saved } }
            ?: LyricsAlignment.LEFT
        wordSyncEffect = prefs.getString(KEY_WORD_SYNC_EFFECT, null)
            ?.let { saved -> WordSyncEffect.entries.firstOrNull { it.name == saved } }
            ?: WordSyncEffect.SWEEP
        transcriptSmoothSweep = prefs.getBoolean(KEY_TRANSCRIPT_SMOOTH_SWEEP, true)
        transcriptOffsetTenths = prefs.getInt(KEY_TRANSCRIPT_OFFSET_TENTHS, 0)
            .coerceIn(LYRICS_OFFSET_TENTHS_MIN, LYRICS_OFFSET_TENTHS_MAX)
        transcriptTranslationEnabled = prefs.getBoolean(KEY_TRANSCRIPT_TRANSLATION, false)
        transcriptCard = prefs.getBoolean(KEY_TRANSCRIPT_CARD, true)
        transcriptAlignment = prefs.getString(KEY_TRANSCRIPT_ALIGNMENT, null)
            ?.let { saved -> LyricsAlignment.entries.firstOrNull { it.name == saved } }
            ?: LyricsAlignment.LEFT
        transcriptWordSyncEffect = prefs.getString(KEY_TRANSCRIPT_WORD_SYNC_EFFECT, null)
            ?.let { saved -> WordSyncEffect.entries.firstOrNull { it.name == saved } }
            ?: WordSyncEffect.SWEEP
    }

    fun setEnabled(context: Context, value: Boolean) {
        enabled = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_ENABLED, value).apply()
    }

    fun setPreview(context: Context, value: Boolean) {
        preview = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_PREVIEW, value).apply()
    }

    fun setCard(context: Context, value: Boolean) {
        card = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_CARD, value).apply()
    }

    fun setPrioritizeWordSynced(context: Context, value: Boolean) {
        prioritizeWordSynced = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_PRIORITIZE_WORD_SYNCED, value).apply()
    }

    fun setTranslationEnabled(context: Context, value: Boolean) {
        translationEnabled = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_TRANSLATION_ENABLED, value).apply()
    }

    fun setTranslationLanguage(context: Context, code: String) {
        translationLanguage = code
        AppPrefs.edit(context, PREFS).putString(KEY_TRANSLATION_LANGUAGE, code).apply()
    }

    /**
     * The language tag lyrics should be translated into right now: the saved
     * code, or the device locale's tag when the user chose to follow it.
     */
    fun translationTargetTag(context: Context): String {
        if (translationLanguage != TRANSLATION_DEVICE_LANGUAGE) return translationLanguage
        val locales = context.resources.configuration.locales
        val tag = if (!locales.isEmpty) locales[0].toLanguageTag() else Locale.getDefault().toLanguageTag()
        return tag.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) } ?: "en"
    }

    fun setProviderOrder(context: Context, providers: List<LyricsProvider>) {
        providerOrder = LyricsProvider.ordered(providers)
        AppPrefs.edit(context, PREFS)
            .putString(KEY_PROVIDER_ORDER, providerOrder.joinToString(",") { it.name })
            .apply()
    }

    fun setYtmProviderOrder(context: Context, providers: List<LyricsProvider>) {
        ytmProviderOrder = LyricsProvider.orderedFor(providers, StreamSource.YT_MUSIC)
        AppPrefs.edit(context, PREFS)
            .putString(KEY_YTM_PROVIDER_ORDER, ytmProviderOrder.joinToString(",") { it.name })
            .apply()
    }

    /** Persists the chain the given stream should be asked through, in its own order. */
    fun setOrderFor(context: Context, stream: StreamSource, providers: List<LyricsProvider>) {
        when (stream) {
            StreamSource.SPOTIFY -> setProviderOrder(context, providers)
            StreamSource.YT_MUSIC -> setYtmProviderOrder(context, providers)
        }
    }

    /** The chain the given stream should be asked through, in its own order. */
    fun providerOrderFor(stream: StreamSource): List<LyricsProvider> = when (stream) {
        StreamSource.SPOTIFY -> LyricsProvider.orderedFor(providerOrder, StreamSource.SPOTIFY)
        StreamSource.YT_MUSIC -> ytmProviderOrder
    }

    fun setOffsetTenths(context: Context, tenths: Int) {
        val clamped = tenths.coerceIn(LYRICS_OFFSET_TENTHS_MIN, LYRICS_OFFSET_TENTHS_MAX)
        offsetTenths = clamped
        AppPrefs.edit(context, PREFS).putInt(KEY_OFFSET_TENTHS, clamped).apply()
    }

    fun setKeepScreenOn(context: Context, value: Boolean) {
        keepScreenOn = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_KEEP_SCREEN_ON, value).apply()
    }

    fun setDeepFeelEnabled(context: Context, value: Boolean) {
        deepFeelEnabled = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_DEEP_FEEL, value).apply()
    }

    fun setCoolLyricsEnabled(context: Context, value: Boolean) {
        coolLyricsEnabled = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_COOL_LYRICS, value).apply()
    }

    fun setNextTrackPeek(context: Context, value: Boolean) {
        nextTrackPeek = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_NEXT_TRACK_PEEK, value).apply()
    }

    fun setAlignment(context: Context, value: LyricsAlignment) {
        alignment = value
        AppPrefs.edit(context, PREFS).putString(KEY_ALIGNMENT, value.name).apply()
    }

    fun setPreviewAlignment(context: Context, value: LyricsAlignment) {
        previewAlignment = value
        AppPrefs.edit(context, PREFS).putString(KEY_PREVIEW_ALIGNMENT, value.name).apply()
    }

    fun setUnderCoverAlignment(context: Context, value: LyricsAlignment) {
        underCoverAlignment = value
        AppPrefs.edit(context, PREFS).putString(KEY_UNDER_COVER_ALIGNMENT, value.name).apply()
    }

    fun setCardAlignment(context: Context, value: LyricsAlignment) {
        cardAlignment = value
        AppPrefs.edit(context, PREFS).putString(KEY_CARD_ALIGNMENT, value.name).apply()
    }

    fun setWordSyncEffect(context: Context, value: WordSyncEffect) {
        wordSyncEffect = value
        AppPrefs.edit(context, PREFS).putString(KEY_WORD_SYNC_EFFECT, value.name).apply()
    }

    fun setTranscriptSmoothSweep(context: Context, value: Boolean) {
        transcriptSmoothSweep = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_TRANSCRIPT_SMOOTH_SWEEP, value).apply()
    }

    fun setTranscriptOffsetTenths(context: Context, tenths: Int) {
        val clamped = tenths.coerceIn(LYRICS_OFFSET_TENTHS_MIN, LYRICS_OFFSET_TENTHS_MAX)
        transcriptOffsetTenths = clamped
        AppPrefs.edit(context, PREFS).putInt(KEY_TRANSCRIPT_OFFSET_TENTHS, clamped).apply()
    }

    fun setTranscriptTranslationEnabled(context: Context, value: Boolean) {
        transcriptTranslationEnabled = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_TRANSCRIPT_TRANSLATION, value).apply()
    }

    fun setTranscriptCard(context: Context, value: Boolean) {
        transcriptCard = value
        AppPrefs.edit(context, PREFS).putBoolean(KEY_TRANSCRIPT_CARD, value).apply()
    }

    fun setTranscriptAlignment(context: Context, value: LyricsAlignment) {
        transcriptAlignment = value
        AppPrefs.edit(context, PREFS).putString(KEY_TRANSCRIPT_ALIGNMENT, value.name).apply()
    }

    fun setTranscriptWordSyncEffect(context: Context, value: WordSyncEffect) {
        transcriptWordSyncEffect = value
        AppPrefs.edit(context, PREFS).putString(KEY_TRANSCRIPT_WORD_SYNC_EFFECT, value.name).apply()
    }

    /** The sweep position offset to apply, in milliseconds. */
    val offsetMs: Long get() = offsetTenths * 100L

    /** The transcript timing offset to apply, in milliseconds. */
    val transcriptOffsetMs: Long get() = transcriptOffsetTenths * 100L

    private fun readProviderOrder(
        saved: String?,
        fallback: List<LyricsProvider> = LyricsProvider.offered,
    ): List<LyricsProvider> {
        if (saved.isNullOrBlank()) return fallback
        val parsed = saved.split(',').mapNotNull { name ->
            LyricsProvider.entries.firstOrNull { it.name == name.trim() }
        }
        if (parsed.isEmpty()) return fallback
        return LyricsProvider.ordered(parsed)
    }
}
