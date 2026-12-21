package com.quackify.compose.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/** A correction at least this large can only be a seek, so the clock takes it
 *  whole; anything smaller rides the frames as a bounded glide. */
private const val SEEK_SNAP_MS = 600L

/** The per-frame caps the clock's catch-up slices obey: forward faster than
 *  the sound, backward slower, both small enough to read as the sweep gliding
 *  rather than stepping. */
private const val CATCH_UP_FORWARD_MS = 8L
private const val CATCH_UP_BACKWARD_MS = 4L

/** A word sung in a flash still crosses at the pace of a blink: every front
 *  is stretched to at least this long, so on fast passages the eye sees the
 *  fill travel instead of watching words land lit between two frames. */
private const val MIN_SWEEP_MS = 120L

/**
 * The song position, ticking every frame.
 *
 * The player reports where it is only about twice a second, which is fine for
 * a scrubber and far too coarse for a highlight that has to keep up with a
 * singer. Between readings this advances the last known position at one
 * millisecond per frame millisecond, and each new reading steers — rather
 * than sets — the clock: a reading only a little ahead of or behind the
 * estimate nudges it, one far away (a seek) snaps to it
 *
 * While paused, every reading is the truth, including a seek made while
 * paused.
 *
 * Returned as [State] rather than a plain value on purpose: read inside a
 * draw lambda or a [derivedStateOf], only the draw phase (or the derived
 * computation) re-runs each frame. Read in composition, the whole screen
 * would recompose sixty times a second — and a plain Long return would freeze
 * at whatever the first composition saw, which is exactly how the fullscreen
 * view once ended up stuck on the first line.
 */
@Composable
internal fun rememberLyricClock(
    reportedPositionMs: () -> Long,
    isPlaying: Boolean,
    trackKey: Any? = Unit,
    offsetMs: () -> Long = { LyricsOptions.offsetMs },
    /** Whether the frame loop runs at all. The player keeps a clock for the
     *  strips a fullscreen reader covers whole; while the reader is open
     *  its clock parks — no per-frame wakeups, no sweep repaints under the
     *  overlay — and the reader sweeps on its own. Resuming re-seeds from
     *  the live position, so the parked sweep lands true when it wakes. */
    ticking: Boolean = true,
): State<Long> {
    val clock = remember(trackKey) { mutableLongStateOf(0L) }
    var lastReported by remember(trackKey) { mutableLongStateOf(0L) }
    var lastFrameNanos by remember(trackKey) { mutableLongStateOf(0L) }
    // The frame loop is launched once per track, but the position lambda
    // comes from whatever composition first created it — capture it through
    // rememberUpdatedState so the loop keeps calling the freshest one and
    // keeps seeing the position state that lambda reads. Reading the position
    // through a derivedStateOf here instead froze the steering on the first
    // composition's value — the lambda reads no snapshot state of its own,
    // so the derived value computed once and never again: seeks were never
    // followed, drift was never corrected, and after the screen had been off
    // the sweep resumed from where it froze instead of where the song was.
    val currentReportPosition by rememberUpdatedState(reportedPositionMs)

    // The user's lyrics offset, applied where the clock is read rather than
    // where it is written — folding it into the stored value instead would
    // make every player reading look offset and poison the steering. Positive
    // (lyrics felt late) shifts the sweep earlier, negative (felt early)
    // later. Collected as state so dragging the offset slider retimes the
    // sweep mid-line, live.
    val offsetState = remember(trackKey) { mutableLongStateOf(0L) }
    LaunchedEffect(trackKey) {
        snapshotFlow { offsetMs() }.collect { offsetState.longValue = it }
    }

    // Paused: follow the readings exactly, so a seek while paused lands
    // immediately and nothing drifts.
    LaunchedEffect(isPlaying, trackKey, ticking) {
        if (isPlaying || !ticking) return@LaunchedEffect
        snapshotFlow { currentReportPosition() }.collect { reading ->
            clock.longValue = reading
        }
    }

    LaunchedEffect(isPlaying, trackKey, ticking) {
        if (!isPlaying || !ticking) return@LaunchedEffect
        lastFrameNanos = 0L
        lastReported = currentReportPosition()
        clock.longValue = lastReported
        var catchUp = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val elapsed = ((frameNanos - lastFrameNanos) / 1_000_000L).coerceIn(0L, 250L)
                    clock.longValue += elapsed
                    // Steer, don't set: reading corrections ride the frames in
                    // bounded slices instead of landing in one step, so the
                    // catch-up keeps the front moving at a near-constant rate
                    // — on a short word an instant nudge reads as the sweep
                    // skipping to the word's end, a bounded slice reads as a
                    // brief glide. Only a seek (a delta no drift or stall
                    // explains) is taken whole.
                    val slice = catchUp.coerceIn(-CATCH_UP_BACKWARD_MS, CATCH_UP_FORWARD_MS)
                    catchUp -= slice
                    clock.longValue += slice
                }
                lastFrameNanos = frameNanos
            }
            val reading = currentReportPosition()
            if (reading != lastReported) {
                val delta = reading - clock.longValue
                if (abs(delta) >= SEEK_SNAP_MS) {
                    clock.longValue = reading
                    catchUp = 0L
                } else {
                    catchUp = delta
                }
                lastReported = reading
            }
        }
    }
    // Read-time offset: both states are re-created with the track, so the
    // derived computation is keyed to them.
    return remember(clock, offsetState) {
        derivedStateOf { clock.longValue + offsetState.longValue }
    }
}

/**
 * The line currently being sung, as a fraction of the whole lyrics list.
 * A [derivedStateOf] over the frame clock, so it only recomposes the lines
 * whose "active" bit actually flipped (a handful of times per song) rather
 * than everything reading the clock.
 */
@Composable
internal fun rememberActiveLyricIndex(
    clock: State<Long>,
    lyrics: List<TimeSyncedLyric>,
): State<Int> = remember(lyrics, clock) {
    derivedStateOf { lyrics.indexOfLast { clock.value >= it.startTimeMs }.coerceAtLeast(0) }
}

/**
 * A word-synced lyric line with the sung part lit, the rest dimmed, and
 * the front travelling across each word in time with the vocal.
 *
 * Two copies of the same text stacked: a dim one, and a bright one clipped
 * in the draw phase to the lit characters. Same string, same style, same
 * layout, so the bright copy lands exactly on top of the dim one and the
 * fronts move at a steady sub-letter rate instead of jumping a character
 * at a time. Both copies fill the layout width so a centered style (the
 * under-cover preview) keeps them overlaid; a copy that only wrapped its
 * own glyphs would sit at the leading edge while the other centered, and
 * the dimmed words would drift off the highlight.
 *
 * Each word carries its own front through its own characters on its own
 * clock, so a line with parts sung together — a lead vocal holding a long
 * note while a backing "(oh, oh, oh)" answers behind it — lights several
 * stretches at once instead of folding them into one boundary that only
 * ever moves forward. The lit stretches are drawn run by run, all in the
 * draw phase: no recomposition, and a line costs a few draws however many
 * parts it holds.
 */
@Composable
internal fun WordSyncedLyricSweepText(
    lyric: TimeSyncedLyric,
    positionMs: State<Long>,
    sungColor: Color,
    unsungColor: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    textAlign: TextAlign = TextAlign.Left,
) {
    var layout by remember(lyric.text) { mutableStateOf<TextLayoutResult?>(null) }
    val fronts = remember(lyric) { LyricCharFronts(lyric) }
    Box(modifier = modifier.fillMaxWidth()) {
        Text(
            text = lyric.text,
            style = style.copy(color = unsungColor, textAlign = textAlign),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { layout = it },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = lyric.text,
            style = style.copy(color = sungColor, textAlign = textAlign),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { layout = it },
            modifier = Modifier
                .matchParentSize()
                .drawWithContent {
                    val measured = layout ?: return@drawWithContent
                    if (!lyric.isWordSynced) {
                        if (positionMs.value >= lyric.startTimeMs) drawContent()
                        return@drawWithContent
                    }
                    drawTextFronts(measured, fronts.at(positionMs.value)) { drawContent() }
                },
        )
    }
}

/**
 * The per-character fronts of one word-synced line: every word fills its
 * own characters between its own start and end, so parts sung at the same
 * time light at the same time and the line can carry as many fronts as
 * the vocal layering calls for. Characters no word owns ride the word
 * beside them, and once the last word lands the whole line stands sung.
 */
internal class LyricCharFronts(lyric: TimeSyncedLyric) {

    private val text = lyric.text
    private val words = lyric.words
    private val fractions = FloatArray(text.length)
    private val owned = BooleanArray(text.length)
    private val starts = IntArray(words.size)
    private val ends = IntArray(words.size)
    private val sweepEnds = LongArray(words.size)
    private val firstOwned = run {
        var cursor = 0
        words.forEachIndexed { index, word ->
            val start = text.indexOf(word.text, cursor).takeIf { it >= 0 } ?: cursor
            val end = (start + word.text.length).coerceAtMost(text.length)
            starts[index] = start
            ends[index] = end
            sweepEnds[index] = sweepEndMs(word)
            for (c in start until end) owned[c] = true
            cursor = end
        }
        owned.indexOf(true).let { if (it < 0) owned.size else it }
    }

    fun at(now: Long): FloatArray {
        fractions.fill(0f)
        if (words.isEmpty()) return fractions
        words.forEachIndexed { index, word ->
            val from = starts[index]
            val to = ends[index]
            if (from < to) {
                if (word.syllables.isEmpty()) {
                    front(from, to, word.startMs, word.endMs, now)
                } else {
                    word.syllables.forEach { syllable ->
                        front(
                            (from + syllable.startChar).coerceIn(from, to),
                            (from + syllable.endChar).coerceIn(from, to),
                            syllable.startMs,
                            syllable.endMs,
                            now,
                        )
                    }
                }
                // characters a syllable didn't reach still light once the
                // word they belong to has finished — its stretched finish,
                // so the leftover characters join the glide's tail instead
                // of snapping lit the instant the sung part ends
                if (now >= sweepEnds[index]) {
                    for (c in from until to) fractions[c] = 1f
                }
            }
        }
        var lineSweepEnd = 0L
        for (end in sweepEnds) if (end > lineSweepEnd) lineSweepEnd = end
        if (now >= lineSweepEnd) {
            fractions.fill(1f)
        } else {
            rideNeighbours(fractions, owned, firstOwned)
        }
        return fractions
    }

    private fun front(from: Int, to: Int, startMs: Long, endMs: Long, now: Long) {
        val span = maxOf(endMs - startMs, MIN_SWEEP_MS).coerceAtLeast(1L)
        val travelled = ((now - startMs).toFloat() / span).coerceIn(0f, 1f) * (to - from)
        for (c in from until to) {
            val fraction = (from + travelled - c).coerceIn(0f, 1f)
            if (fraction > fractions[c]) fractions[c] = fraction
        }
    }

    private fun sweepEndMs(word: LyricWordSpan): Long {
        var end = maxOf(word.endMs, word.startMs + MIN_SWEEP_MS)
        word.syllables.forEach { syllable ->
            end = maxOf(end, syllable.endMs, syllable.startMs + MIN_SWEEP_MS)
        }
        return end
    }
}

/**
 * The per-character fronts of one transcript line: each spoken word fills
 * its own range from its own start until the next word begins, so a line
 * can carry several fronts at once exactly like a sung one. The last word
 * holds no end of its own, so it lights whole the moment it starts — the
 * window every other word borrows is the next word's beginning.
 */
internal class TranscriptCharFronts(line: TranscriptLine) {

    private val text = line.text
    private val lineStartMs = line.startMs
    private val words = line.words
    private val fractions = FloatArray(text.length)
    private val owned = BooleanArray(text.length)
    private val firstOwned = run {
        words.forEach { word ->
            val from = word.startChar.coerceIn(0, text.length)
            val to = word.endChar.coerceIn(from, text.length)
            for (c in from until to) owned[c] = true
        }
        owned.indexOf(true).let { if (it < 0) owned.size else it }
    }

    fun at(now: Long): FloatArray {
        fractions.fill(0f)
        if (words.isEmpty()) {
            if (now >= lineStartMs) fractions.fill(1f)
            return fractions
        }
        if (now >= words.first().startMs) {
            words.forEachIndexed { index, word ->
                val from = word.startChar.coerceIn(0, text.length)
                val to = word.endChar.coerceIn(from, text.length)
                if (from >= to) return@forEachIndexed
                val nextStart = words.getOrNull(index + 1)?.startMs ?: (lineStartMs + 1L)
                val span = maxOf(nextStart - word.startMs, MIN_SWEEP_MS).coerceAtLeast(1L)
                val travelled = ((now - word.startMs).toFloat() / span).coerceIn(0f, 1f) * (to - from)
                for (c in from until to) fractions[c] = (from + travelled - c).coerceIn(0f, 1f)
            }
            rideNeighbours(fractions, owned, firstOwned)
        }
        return fractions
    }
}

/**
 * Characters no word covers ride the covered ones beside them — the ones
 * before the first word move with its opening, the rest with the word
 * before them — so a separator never hangs dark between lit words.
 */
private fun rideNeighbours(fractions: FloatArray, owned: BooleanArray, firstOwned: Int) {
    if (firstOwned >= fractions.size) return
    var carry = 0f
    for (c in fractions.indices) {
        if (owned[c]) carry = fractions[c]
        else if (c < firstOwned) fractions[c] = fractions[firstOwned]
        else fractions[c] = carry
    }
}

/**
 * Draws the bright copy once per lit run of characters, each clipped to
 * the run's own rectangle, so several fronts can travel one line at
 * once: the lead vocal's run clips where its front stands while a
 * backing run elsewhere in the line lights on its own clock. Fully sung
 * characters merge into the same run, and a run that wraps a line break
 * is cut per visual row — a single rect across the block lit two wrapped
 * rows in lock-step, which read as both sweeping together.
 */
internal fun DrawScope.drawTextFronts(
    measured: TextLayoutResult,
    fractions: FloatArray,
    content: () -> Unit,
) {
    val n = fractions.size
    var index = 0
    while (index < n) {
        if (fractions[index] <= 0f) {
            index++
            continue
        }
        val runStart = index
        while (index < n && fractions[index] > 0f) index++
        var c = runStart
        while (c < index) {
            val row = measured.getLineForOffset(c)
            var rowEnd = c
            while (rowEnd < index && measured.getLineForOffset(rowEnd) == row) rowEnd++
            var left = Float.MAX_VALUE
            var right = Float.MIN_VALUE
            var k = c
            while (k < rowEnd) {
                val x0 = measured.getHorizontalPosition(k, usePrimaryDirection = true)
                val x1 = measured.getHorizontalPosition((k + 1).coerceAtMost(n), usePrimaryDirection = true)
                if (x0 < left) left = x0
                val edge = x0 + (x1 - x0) * fractions[k]
                if (edge > right) right = edge
                k++
            }
            if (right > left) {
                clipRect(
                    left = left,
                    top = measured.getLineTop(row),
                    right = right,
                    bottom = measured.getLineBottom(row),
                ) {
                    content()
                }
            }
            c = rowEnd
        }
    }
}

/**
 * A word-synced line under whichever effect the reader picked: the karaoke
 * sweep that fills the sung part across the words, or the word-scale pop
 * that grows the word being sung and settles it back once it is done.
 * Every surface — the fullscreen reader, the preview strip, the card and
 * the tablet's under-cover strip — renders through here, so the pick in
 * Settings retimes them all at once.
 */
@Composable
internal fun WordSyncedLyricText(
    lyric: TimeSyncedLyric,
    positionMs: State<Long>,
    sungColor: Color,
    unsungColor: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    textAlign: TextAlign = TextAlign.Left,
) {
    if (LyricsOptions.wordSyncEffect == WordSyncEffect.SWEEP) {
        WordSyncedLyricSweepText(
            lyric = lyric,
            positionMs = positionMs,
            sungColor = sungColor,
            unsungColor = unsungColor,
            style = style,
            modifier = modifier,
            maxLines = maxLines,
            textAlign = textAlign,
        )
    } else {
        WordSyncedLyricScaleText(
            lyric = lyric,
            positionMs = positionMs,
            sungColor = sungColor,
            unsungColor = unsungColor,
            style = style,
            modifier = modifier,
            maxLines = maxLines,
            textAlign = textAlign,
        )
    }
}

/**
 * The word-scale effect: the word being sung grows and each finished word
 * settles back, so the highlight climbs the line one word at a time.
 */
@Composable
internal fun WordSyncedLyricScaleText(
    lyric: TimeSyncedLyric,
    positionMs: State<Long>,
    sungColor: Color,
    unsungColor: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    textAlign: TextAlign = TextAlign.Left,
) {
    val segments = remember(lyric) { lyricScaleSegments(lyric) }
    WordScaleFlowText(
        segments = segments,
        positionMs = positionMs,
        sungColor = sungColor,
        unsungColor = unsungColor,
        style = style,
        modifier = modifier,
        maxLines = maxLines,
        textAlign = textAlign,
    )
}

/** One renderable chunk of a word-synced line: a word with whatever
 *  whitespace trails it, or a run of text no word timing covers. */
internal class WordScaleSegment(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val isWord: Boolean,
)

private class WordFlowState(val started: BooleanArray, val active: BooleanArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WordFlowState) return false
        return started.contentEquals(other.started) && active.contentEquals(other.active)
    }

    override fun hashCode(): Int = 31 * started.contentHashCode() + active.contentHashCode()
}

/**
 * The line as word segments with their timings, splitting on the same
 * text-search rules the sweep's fronts use so both effects agree on where
 * each word starts.
 */
internal fun lyricScaleSegments(lyric: TimeSyncedLyric): List<WordScaleSegment> {
    val text = lyric.text
    val words = lyric.words
    if (words.isEmpty()) {
        return listOf(WordScaleSegment(text, lyric.startTimeMs, Long.MAX_VALUE, text.isNotEmpty()))
    }
    val segments = ArrayList<WordScaleSegment>(words.size + 1)
    val firstStart = text.indexOf(words.first().text).takeIf { it >= 0 } ?: 0
    if (firstStart > 0) {
        segments += WordScaleSegment(text.substring(0, firstStart), Long.MAX_VALUE, Long.MAX_VALUE, false)
    }
    var cursor = 0
    words.forEachIndexed { index, word ->
        val start = text.indexOf(word.text, cursor).takeIf { it >= 0 } ?: cursor
        val end = (start + word.text.length).coerceAtMost(text.length)
        val nextStart = if (index + 1 < words.size) {
            text.indexOf(words[index + 1].text, end).takeIf { it >= 0 } ?: text.length
        } else {
            text.length
        }
        val to = nextStart.coerceAtLeast(end).coerceAtMost(text.length)
        val from = start.coerceAtMost(to)
        if (from < to) {
            segments += WordScaleSegment(
                text.substring(from, to),
                word.startMs,
                word.endMs,
                word.text.isNotEmpty(),
            )
        }
        cursor = end
    }
    return segments
}

/** The transcript line as word segments, splitting on the word spans' own
 *  character ranges and holding each word lit until the next one starts —
 *  the same window the sweep's boundary travels. */
internal fun transcriptScaleSegments(line: TranscriptLine): List<WordScaleSegment> {
    val text = line.text
    val words = line.words
    if (words.isEmpty()) {
        return listOf(WordScaleSegment(text, line.startMs, Long.MAX_VALUE, text.isNotEmpty()))
    }
    val segments = ArrayList<WordScaleSegment>(words.size + 1)
    val firstStart = words.first().startChar.coerceIn(0, text.length)
    if (firstStart > 0) {
        segments += WordScaleSegment(text.substring(0, firstStart), Long.MAX_VALUE, Long.MAX_VALUE, false)
    }
    words.forEachIndexed { index, word ->
        val start = word.startChar.coerceIn(0, text.length)
        val next = words.getOrNull(index + 1)
        val to = (next?.startChar ?: text.length).coerceIn(start, text.length)
        val segmentText = text.substring(start, to)
        if (segmentText.isNotEmpty()) {
            segments += WordScaleSegment(
                segmentText,
                word.startMs,
                next?.startMs ?: Long.MAX_VALUE,
                segmentText.isNotBlank(),
            )
        }
    }
    return segments
}

private const val WORD_SCALE_PEAK = 1.2f

/**
 * Word-synced text under the scale effect, laid out as a flow of word
 * segments: each word grows while it is being sung and settles back once
 * it is done, the sung words lit and the coming ones dimmed. Words sung at
 * the same time — a lead vocal holding a note while a backing part answers
 * — grow side by side, each on its own clock, and a word lights from its
 * own start rather than from the position it holds in the line. The grown
 * word's slot widens with the scale, so it pushes its neighbours apart
 * instead of drawing over them. The per-word state is derived from the
 * frame clock, so a word changing hands costs one recomposition, not one
 * per frame.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WordScaleFlowText(
    segments: List<WordScaleSegment>,
    positionMs: State<Long>,
    sungColor: Color,
    unsungColor: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    textAlign: TextAlign = TextAlign.Left,
) {
    val flow by remember(segments, positionMs) {
        val startedBuffers = arrayOf(BooleanArray(segments.size), BooleanArray(segments.size))
        val activeBuffers = arrayOf(BooleanArray(segments.size), BooleanArray(segments.size))
        var slot = 0
        derivedStateOf {
            val now = positionMs.value
            val started = startedBuffers[slot]
            val active = activeBuffers[slot]
            for (i in segments.indices) {
                val segment = segments[i]
                started[i] = segment.isWord && now >= segment.startMs
                active[i] = segment.isWord && now >= segment.startMs && now < segment.endMs
            }
            slot = 1 - slot
            WordFlowState(started, active)
        }
    }
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(2.dp, textAlign.toFlowAlignment()),
        maxLines = maxLines,
    ) {
        segments.forEachIndexed { index, segment ->
            if (segment.text.isEmpty()) return@forEachIndexed
            val sung = segment.isWord && flow.started[index]
            val scale by animateFloatAsState(
                targetValue = if (segment.isWord && flow.active[index]) WORD_SCALE_PEAK else 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
                label = "wordScale",
            )
            Text(
                text = segment.text,
                style = style.copy(color = if (sung) sungColor else unsungColor),
                modifier = Modifier
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                        val width = (placeable.width * scale).roundToInt()
                        // The slot widens with the scale and the word rides
                        // centred in it, so the grown word lands on its own
                        // glyphs instead of shifting as it grows.
                        layout(width, placeable.height) {
                            placeable.placeRelative(
                                ((width - placeable.width) / 2f).roundToInt(),
                                0,
                            )
                        }
                    }
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
            )
        }
    }
}

private fun TextAlign.toFlowAlignment(): Alignment.Horizontal = when (this) {
    TextAlign.Center -> Alignment.CenterHorizontally
    TextAlign.Right, TextAlign.End -> Alignment.End
    else -> Alignment.Start
}
