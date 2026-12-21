#ifndef AUTOMIX_TONAL_ENGINE_H
#define AUTOMIX_TONAL_ENGINE_H

#include <stddef.h>

namespace automix {

const double TONAL_PITCH_FLOOR_HZ = 55.0;
const double TONAL_PITCH_CEIL_HZ = 2205.0;
const size_t TONAL_FFT_SIZE = 4096;
const size_t TONAL_HOP = 2048;
const long TONAL_MIN_FRAMES = 8192;

struct TonalResult {
    int key_index;
    double key_confidence;
};

size_t tonal_stage_arena_bytes(long frames);

bool run_key(
    const float* pcm,
    long frames,
    int sample_rate,
    const double* beat_local_seconds,
    long n_beats,
    struct TonalResult* out);

int camelot_number_of(int key_index);

int camelot_distance(int key_index_a, int key_index_b);

}

#endif
