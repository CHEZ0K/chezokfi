package com.quackify.compose.player

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * One point on a "most replayed" style curve: how much attention a stretch of
 * the song gets, normalised to 0..1, one entry per [stepMs] of the track.
 */
class ReplayCurve internal constructor(
    val stepMs: Long,
    val points: List<Float>,
) {
    val spanMs: Long get() = stepMs * points.size
}

/** Where the highlight of a song starts, and which signal found it. */
data class SongHighlight(val startMs: Long, val origin: Origin) {
    enum class Origin { REPLAYS, LYRICS, ESTIMATE }
}

/**
 * Finds the stretch of a song listeners keep coming back to, so the player can
 * offer a jump straight to it.
 *
 * Two signals are used, both cheap and neither of them touching the audio
 * itself: where the crowd replays a track the most (a replay curve, when the
 * stream source publishes one) and, failing that, where the words repeat (the
 * first chorus in time-synced lyrics). A fixed share of the duration is the
 * last resort for songs neither signal can place.
 *
 * Decoding the audio and hunting for the loudest sung stretch would be more
 * "accurate" in a laboratory sense, but a jump target is a guess about taste:
 * where people drag the scrubber back to *is* the answer, and the crowd has
 * already voted. It also costs nothing per track, so it can run the moment the
 * lyrics land.
 */
object SongHighlights {

    /** The opening of a song always looks "replayed": everyone starts there. */
    private const val SKIP_HEAD_MS = 5_000L

    /** A highlight needs this much song left after it to be worth jumping to. */
    private const val SKIP_TAIL_MS = 30_000L

    /** Skits, interludes and jingles have no highlight. */
    private const val MIN_DURATION_MS = 60_000L

    /** Below this many curve points the crowd signal is noise. */
    private const val MIN_POINTS = 10

    /** The peak must stand this far (as a share) above its surroundings. */
    private const val MIN_RELATIVE_RISE = 0.08f

    /** …and this far in absolute terms, since curve values are 0..1. */
    private const val MIN_ABSOLUTE_LIFT = 0.03f

    /** Smoothing window either side of a point, so one hot second can't win. */
    private const val SMOOTHING_HALF_MS = 4_500.0

    /** The neighbourhood a point is compared against to get its trend. */
    private const val TREND_HALF_MS = 45_000.0

    /** A quiet neighbourhood is raised to this, so silence can't flatter a bump. */
    private const val TREND_FLOOR = 0.05f

    /** Where the estimate lands, as a share of the duration. */
    private const val ESTIMATE_SHARE = 0.30f

    /** …but never earlier than this, which is past most intros. */
    private const val ESTIMATE_MIN_MS = 20_000L

    /** The estimate for a song of unknown length. */
    private const val ESTIMATE_UNKNOWN_MS = 45_000L

    /** How close a lyric line start must be to adopt it as the jump point. */
    private const val SNAP_BEFORE_MS = 4_000L
    private const val SNAP_AFTER_MS = 1_500L

    /** Lyric blocks longer than this many lines are verses, not choruses. */
    private const val MAX_CHORUS_BLOCK = 4

    /**
     * Where the crowd's replay peak starts, given a [curve] for a track of
     * [durationMs] (the curve's own span when unknown).
     *
     * The raw maximum is useless on its own: replay curves almost always decay
     * from start to end because listeners drift away, so the highest point is
     * usually the first few seconds. What marks a highlight is a bump *above
     * the local trend*, so every point is measured against the median of its
     * neighbourhood and the biggest rise wins. The winner is then walked back
     * to where the climb begins — the chorus starts where the heat turns on,
     * not where it peaks.
     */
    fun replayPeakMs(curve: ReplayCurve, durationMs: Long = 0L): Long? {
        val duration = durationMs.takeIf { it > 0 } ?: curve.spanMs
        val n = curve.points.size
        if (duration < MIN_DURATION_MS || n < MIN_POINTS) return null
        val step = curve.stepMs
        if (step <= 0) return null

        val smoothHalf = (SMOOTHING_HALF_MS / step).roundToInt().coerceAtLeast(1)
        val smoothed = FloatArray(n) { i ->
            var total = 0f
            var count = 0
            for (j in (i - smoothHalf).coerceAtLeast(0)..(i + smoothHalf).coerceAtMost(n - 1)) {
                total += curve.points[j]
                count++
            }
            total / count
        }

        val trendHalf = (TREND_HALF_MS / step).roundToInt().coerceAtLeast(3)
        val trend = FloatArray(n) { i ->
            // Point 0 is dropped from every window: its heat is just the play button.
            val from = (i - trendHalf).coerceAtLeast(1)
            val to = (i + trendHalf).coerceAtMost(n - 1)
            val window = (from..to).map { smoothed[it] }.sorted()
            window[window.size / 2]
        }

        fun riseAt(i: Int) = smoothed[i] / trend[i].coerceAtLeast(TREND_FLOOR) - 1f

        val earliest = maxOf(SKIP_HEAD_MS, 2 * step)
        val candidates = (0 until n).filter { i ->
            i * step >= earliest && i * step <= duration - SKIP_TAIL_MS
        }
        if (candidates.isEmpty()) return null
        val peak = candidates.maxBy { riseAt(it) }
        if (riseAt(peak) < MIN_RELATIVE_RISE ||
            smoothed[peak] - trend[peak] < MIN_ABSOLUTE_LIFT
        ) return null

        // Walk back while the rise is still at least half the peak's: the climb
        // towards a peak is the chorus building, so its foot is the entry point.
        val entryRise = riseAt(peak) * 0.5f
        var foot = peak
        while (foot - 1 in candidates && riseAt(foot - 1) >= entryRise) foot--
        // The smoothed curve ramps gently; the raw points say where it jumps.
        for (i in foot..peak) {
            if (curve.points[i] / trend[i].coerceAtLeast(TREND_FLOOR) - 1f >= entryRise) {
                return i * step
            }
        }
        return foot * step
    }

    /**
     * The first time the chorus rounds, read off time-synced [lines]: the
     * earliest line of the most-repeated lyric, walked back over the lines of
     * its block so the jump lands on the chorus's first line and not its hook.
     */
    fun chorusMs(lines: List<TimeSyncedLyric>, durationMs: Long): Long? {
        if (durationMs in 1 until MIN_DURATION_MS) return null
        val timed = lines.filter { it.startTimeMs >= 0 && it.text.isNotBlank() }
        if (timed.size < 4) return null
        val keys = timed.map { fold(it.text) }
        val counts = keys.filter { it.length >= 4 }.groupingBy { it }.eachCount()
        val best = counts.values.maxOrNull() ?: return null
        if (best < 2) return null

        val latest = if (durationMs > 0) durationMs - SKIP_TAIL_MS else Long.MAX_VALUE
        val hook = keys.indices.firstOrNull { i ->
            counts[keys[i]] == best &&
                timed[i].startTimeMs >= SKIP_HEAD_MS &&
                timed[i].startTimeMs <= latest
        } ?: return null

        var start = hook
        while (start - 1 >= 0) {
            val repeats = counts[keys[start - 1]] ?: 0
            if (repeats < 2 || repeats < best - 1) break
            if (timed[start - 1].startTimeMs < SKIP_HEAD_MS) break
            if (hook - start >= MAX_CHORUS_BLOCK) break
            start--
        }
        return timed[start].startTimeMs
    }

    /**
     * Pulls [targetMs] onto a natural boundary: a lyric line that begins just
     * before it (or just after), else a moment earlier, so a jump never opens
     * mid-word.
     */
    fun snapToLine(targetMs: Long, lineStarts: List<Long>): Long {
        lineStarts
            .filter { it in (targetMs - SNAP_BEFORE_MS)..(targetMs + SNAP_AFTER_MS) }
            .minByOrNull { abs(it - targetMs) + if (it > targetMs) SNAP_AFTER_MS else 0 }
            ?.let { return (it - 250).coerceAtLeast(0) }
        return (targetMs - 1_000).coerceAtLeast(0)
    }

    /** Somewhere past the intro, for a song no signal could place. */
    fun estimateMs(durationMs: Long): Long = when {
        durationMs <= 0 -> ESTIMATE_UNKNOWN_MS
        durationMs < MIN_DURATION_MS -> 0L
        else -> maxOf(ESTIMATE_MIN_MS, (durationMs * ESTIMATE_SHARE).toLong())
            .coerceAtMost(durationMs - SKIP_TAIL_MS)
    }

    /**
     * The highlight of a song [durationMs] long: its replay [curve] if it has
     * one, else the chorus in its [lines], else the [estimateMs] point.
     */
    fun locate(
        curve: ReplayCurve?,
        lines: List<TimeSyncedLyric>,
        durationMs: Long,
    ): SongHighlight {
        val lineStarts = lines.filter { it.startTimeMs >= 0 }.map { it.startTimeMs }
        curve?.let { replayPeakMs(it, durationMs) }?.let {
            return SongHighlight(snapToLine(it, lineStarts), SongHighlight.Origin.REPLAYS)
        }
        chorusMs(lines, durationMs)?.let {
            return SongHighlight(snapToLine(it, lineStarts), SongHighlight.Origin.LYRICS)
        }
        return SongHighlight(estimateMs(durationMs), SongHighlight.Origin.ESTIMATE)
    }

    /** Strips a lyric down to the characters that identify it. */
    private fun fold(text: String) = text.lowercase().filter { it.isLetterOrDigit() }
}
