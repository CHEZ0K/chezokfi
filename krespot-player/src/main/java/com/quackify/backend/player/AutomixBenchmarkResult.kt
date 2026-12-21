package com.quackify.backend.player

/**
 * One armed run of the debug benchmark, in the shape the UI's sheet reads:
 * the fixture's decode time, the native core's per-stage milliseconds with
 * its musical answers, and the old Kotlin analyzer's total for the same
 * window. A null engine block means that side declined the fixture, and a
 * null decode means the window never landed at all.
 */
class AutomixBenchmarkResult(
    val decodeMs: Long?,
    val native: Native?,
    val kotlinMs: Long?,
    val kotlinBeats: Int,
    val kotlinConfidence: Double,
) {

    /** The native core's answer: the nine stage timings in their logged
     * order, followed by the musical figures the stages produced. */
    class Native(
        val stageMs: DoubleArray,
        val bpm: Double,
        val beats: Int,
        val keyIndex: Int,
        val lufs: Double,
    )
}
