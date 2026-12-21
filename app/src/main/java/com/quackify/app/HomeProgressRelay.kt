package com.quackify.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Carries "the episode progress store moved" from the playback service to
 * whoever is drawing the home shelf, which the service cannot reach directly.
 *
 * The activity mirrors the counter into [episodeProgressSignal] so the shelf's
 * remember key turns; listeners who prefer a flow can ride [count] instead.
 */
object HomeProgressRelay {

    private val counter = MutableStateFlow(0)

    /** How many bumps have landed so far. */
    val count: StateFlow<Int> get() = counter

    /** Announces that the store may have moved. */
    fun bump() {
        counter.value += 1
    }
}
