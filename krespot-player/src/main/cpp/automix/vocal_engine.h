#ifndef AUTOMIX_VOCAL_ENGINE_H
#define AUTOMIX_VOCAL_ENGINE_H

#include <stddef.h>

namespace automix {

const double VOCAL_MID_LOW_HZ = 300.0;
const double VOCAL_MID_HIGH_HZ = 3000.0;
const size_t VOCAL_FFT_SIZE = 512;
const size_t VOCAL_HOP = 256;
const long VOCAL_MIN_FRAMES = 2048;
const long VOCAL_MAX_BARS = 256;

size_t vocal_stage_arena_bytes(long frames);

bool run_vocal(
    const float* pcm,
    long frames,
    int sample_rate,
    const double* bar_local_seconds,
    long n_bars,
    double* out_vocal_per_bar,
    long out_capacity,
    long* out_count);

}

#endif
