#ifndef AUTOMIX_NATIVE_H
#define AUTOMIX_NATIVE_H

#include <stddef.h>

#ifdef __cplusplus
extern "C" {
#endif

#define AMX_F_BEAT 0x1u
#define AMX_F_KEY 0x2u
#define AMX_F_SECTIONS 0x4u
#define AMX_F_VOCAL 0x8u
#define AMX_F_LOUDNESS 0x10u

/*
 * Status codes every native entry answers with. Native code never throws
 * and never crashes the process on bad input: the caller reads the code
 * and the message the core wrote into the log buffer.
 */
enum AutomixStatus {
    AMX_OK = 0,
    AMX_ERR_NULL = 1,
    AMX_ERR_RATE = 2,
    AMX_ERR_FRAMES = 3,
    AMX_ERR_OOM = 4,
    AMX_ERR_FFT = 5,
    AMX_ERR_ARGUMENT = 6,
};

/*
 * One window's probe. This is the foundation skeleton: the numbers the
 * cheap stages can already stand behind (level, peak, the dominant
 * frequency a 1024-point real FFT hears in the opening stretch, and the
 * 0.25s energy block mean). The later stages hang off the same window
 * entry, one call per window, with this struct growing at its tail.
 */
struct AutomixWindowProbe {
    int status;
    long frames;
    int sample_rate;
    double start_offset_seconds;
    double rms;
    double peak;
    double peak_db;
    double dominant_hz;
    long energy_blocks;
    double energy_mean;
    double arena_bytes;
};

/*
 * The single window entry. pcm must hold frames mono samples at
 * sample_rate; the core copies nothing in beyond the caller's buffer and
 * allocates every intermediate out of one arena it frees before
 * returning. log_buffer receives the failure reason, if any, truncated
 * to log_capacity.
 */
int automix_analyze_window(
    const float* pcm,
    long frames,
    int sample_rate,
    double start_offset_seconds,
    unsigned int flags,
    struct AutomixWindowProbe* out,
    char* log_buffer,
    size_t log_capacity);

const char* automix_status_name(int status);

#ifdef __cplusplus
}

namespace automix {
struct BeatCoreOutput;
}

extern "C" {
#endif

/*
 * The full window analysis: one call hands the whole mono quarter-rate window
 * over and the answer carries the beat grid, the energy curves, the silence
 * measurements and, per flags, the tonal and structural stages. Every array is
 * owned by the caller with its capacity; values beyond a capacity are
 * truncated, never fatal, and a declined stage leaves its counts at zero
 * without sinking the others.
 */
struct AutomixAnalysisRequest {
    const float* pcm;
    long frames;
    int sample_rate;
    double start_offset_seconds;
    double track_duration_seconds;
    unsigned int flags;
};

struct AutomixAnalysisBuffers {
    double* beats;
    long beats_capacity;
    double* bars;
    long bars_capacity;
    double* energy_quarter;
    long energy_quarter_capacity;
    double* energy_bar;
    long energy_bar_capacity;
    double* phrases;
    long phrases_capacity;
    double* vocal_per_bar;
    long vocal_per_bar_capacity;
    double* onset_per_beat;
    long onset_per_beat_capacity;
    double* section_starts;
    long sections_capacity;
    double* section_labels;
    long section_labels_capacity;
};

struct AutomixAnalysisReport {
    int status;
    double bpm;
    double confidence;
    long n_beats;
    long n_bars;
    int beats_per_bar;
    long n_energy_quarter;
    long n_energy_bar;
    double head_silence_sec;
    double tail_silence_sec;
    int key_index;
    double key_confidence;
    long n_phrases;
    long n_vocal_bars;
    long n_onset_beats;
    long n_sections;
    double lufs;
    double true_peak_db;
    double stage_ms[11];
    double arena_bytes;
};

int automix_analyze_full(
    const struct AutomixAnalysisRequest* request,
    struct AutomixAnalysisBuffers* buffers,
    struct AutomixAnalysisReport* out,
    char* log_buffer,
    size_t log_capacity);

/*
 * The silence-only measurement for windows that never earn a full grid: the
 * same thresholds and block sizes the full entry applies, answered in one
 * call so short head windows keep a single native path.
 */
int automix_measure_silence(
    const float* pcm,
    long frames,
    int sample_rate,
    double window_start_seconds,
    double track_duration_seconds,
    double* out_head_silence_sec,
    double* out_tail_silence_sec,
    char* log_buffer,
    size_t log_capacity);

#ifdef __cplusplus
}  // extern "C"
#endif

#endif
