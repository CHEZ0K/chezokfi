#ifndef AUTOMIX_BEAT_ENGINE_H
#define AUTOMIX_BEAT_ENGINE_H

#include <stddef.h>
#include "arena.h"

/*
 * The beat core of the native analysis engine. Every stage runs inside one
 * window's arena and writes into caller-owned fixed-capacity arrays, so a
 * stage can decline with a log line instead of failing the whole window.
 */

namespace automix {

const long AMX_MAX_BEATS = 1024;
const long AMX_MAX_BARS = 256;
const long AMX_MAX_QUARTER_ENERGY = 512;
const long AMX_MAX_BAR_ENERGY = 256;

const int STAGE_ENVELOPE = 0;
const int STAGE_TEMPO = 1;
const int STAGE_DP = 2;
const int STAGE_REFINE = 3;
const int STAGE_DOWNBEAT = 4;
const int STAGE_ENERGY = 5;
const int STAGE_SILENCE = 6;
const int STAGE_TONAL = 7;
const int STAGE_SECTIONS = 8;
const int STAGE_VOCAL = 9;
const int STAGE_LOUDNESS = 10;
const int STAGE_COUNT = 11;

struct BeatCoreInput {
    const float* pcm;
    long frames;
    int sample_rate;
    double start_offset_seconds;
    double track_duration_seconds;
    unsigned flags;
    long beats_capacity;
    long bars_capacity;
    long energy_quarter_capacity;
    long energy_bar_capacity;
    long onset_capacity;
};

struct BeatCoreOutput {
    double bpm;
    double confidence;
    double* beats;
    long n_beats;
    double* bars;
    long n_bars;
    int beats_per_bar;
    double* energy_quarter;
    long n_energy_quarter;
    double* energy_bar;
    long n_energy_bar;
    double* onset_per_beat;
    long n_onset;
    double head_silence_sec;
    double tail_silence_sec;
};

size_t beat_core_arena_bytes(long frames);

size_t analysis_arena_bytes(long frames);

bool run_beat_core(
    const struct BeatCoreInput* input,
    struct AutomixArena* arena,
    struct BeatCoreOutput* out,
    double* stage_ms,
    char* log_buffer,
    size_t log_capacity);

double measure_head_silence(const float* pcm, long frames, int sample_rate);

double measure_tail_silence(
    const float* pcm,
    long frames,
    int sample_rate,
    double window_start_seconds,
    double track_duration_seconds);

}

#endif
