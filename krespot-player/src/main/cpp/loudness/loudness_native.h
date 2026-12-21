#ifndef LOUDNESS_NATIVE_H
#define LOUDNESS_NATIVE_H

#include <stddef.h>

#ifdef __cplusplus
extern "C" {
#endif

/*
 * Status codes the loudness core answers with. No exception ever crosses
 * the boundary; the caller reads the code and the reason line.
 */
enum LoudnessStatus {
    LDW_OK = 0,
    LDW_ERR_NULL = 1,
    LDW_ERR_RATE = 2,
    LDW_ERR_FRAMES = 3,
    LDW_SILENT = 4,
    LDW_ERR_STATE = 5,
};

/*
 * One measurement of a window: the integrated programme loudness
 * and the true peak, both under ITU-R BS.1770-4 / EBU R128. The PCM a
 * window carries is interleaved across its channels, and the standard's
 * channel summation - each channel K-weighted on its own, the energies
 * summed - is what the core implements: folding the channels down to
 * mono first would shave up to 6 dB off the answer and could cancel an
 * out-of-phase pair outright.
 */
struct LoudnessMeasure {
    int status;
    double lufs;
    double true_peak_db;
    long blocks;
};

/*
 * The streaming face of the measurement, three calls per window: begin
 * once with the rate and the channel count, chunk the interleaved PCM
 * through as it decodes (a chunk is any whole number of frames the
 * caller finds convenient), end once for the answer. All state - the
 * per-channel K-weighting biquads, the 100 ms hop accumulators behind
 * the 400 ms gating blocks, and the per-channel true-peak oversamplers'
 * cross-chunk context - lives inside the opaque state, so the peak
 * memory is the state itself, never the track.
 */
void* loudness_begin(int sample_rate, int channels);

int loudness_chunk(void* state, const float* pcm, long frames);

int loudness_end(void* state, struct LoudnessMeasure* out, char* log_buffer, size_t log_capacity);

/*
 * Closes a state the caller abandoned before the end: same teardown as
 * [loudness_end], no answer asked for.
 */
void loudness_discard(void* state);

#ifdef __cplusplus
}  // extern "C"
#endif

#endif
