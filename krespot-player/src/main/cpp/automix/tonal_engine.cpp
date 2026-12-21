#include "tonal_engine.h"

#include <algorithm>
#include <cmath>
#include <cstdio>

#include "arena.h"
#include "kissfft/kiss_fft.h"
#include "kissfft/kiss_fftr.h"

namespace automix {

namespace {

const double MAJOR_PROFILE[12] = {
    6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88,
};

const double MINOR_PROFILE[12] = {
    6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 2.98, 2.69, 3.34, 3.17,
};

const double BEAT_WEIGHT_SPAN = 0.4;

double pearson(const double* a, const double* b) {
    double mean_a = 0.0;
    double mean_b = 0.0;
    for (int i = 0; i < 12; ++i) {
        mean_a += a[i];
        mean_b += b[i];
    }
    mean_a /= 12.0;
    mean_b /= 12.0;
    double cross = 0.0;
    double energy_a = 0.0;
    double energy_b = 0.0;
    for (int i = 0; i < 12; ++i) {
        const double da = a[i] - mean_a;
        const double db = b[i] - mean_b;
        cross += da * db;
        energy_a += da * da;
        energy_b += db * db;
    }
    const double denominator = std::sqrt(energy_a * energy_b);
    return denominator > 1e-12 ? cross / denominator : 0.0;
}

double profile_score(const double* chroma, const double* profile, int tonic) {
    double rotated[12];
    for (int i = 0; i < 12; ++i) rotated[i] = profile[(i - tonic + 12) % 12];
    return pearson(chroma, rotated);
}

double nearest_beat_distance(const double* beats, long n_beats, double t) {
    long low = 0;
    long high = n_beats;
    while (low < high) {
        const long mid = (low + high) / 2;
        if (beats[mid] < t) low = mid + 1; else high = mid;
    }
    double best = 1e30;
    if (low < n_beats) best = beats[low] - t;
    if (low > 0) {
        const double before = t - beats[low - 1];
        if (before < best) best = before;
    }
    return best;
}

}  // namespace

size_t tonal_stage_arena_bytes(long frames) {
    size_t bytes = 0;
    bytes += TONAL_FFT_SIZE * sizeof(kiss_fft_scalar);
    bytes += (TONAL_FFT_SIZE / 2 + 1) * sizeof(kiss_fft_cpx);
    bytes += 12 * sizeof(double);
    bytes += 64 * 1024;
    (void)frames;
    return bytes;
}

bool run_key(
    const float* pcm,
    long frames,
    int sample_rate,
    const double* beat_local_seconds,
    long n_beats,
    struct TonalResult* out) {
    out->key_index = -1;
    out->key_confidence = 0.0;
    if (sample_rate <= 0 || frames < TONAL_MIN_FRAMES) return false;

    struct AutomixArena* arena = automix_arena_create(tonal_stage_arena_bytes(frames));
    if (arena == nullptr) return false;

    kiss_fft_scalar* fft_in = static_cast<kiss_fft_scalar*>(
        automix_arena_alloc(arena, TONAL_FFT_SIZE * sizeof(kiss_fft_scalar)));
    kiss_fft_cpx* fft_out = static_cast<kiss_fft_cpx*>(
        automix_arena_alloc(arena, (TONAL_FFT_SIZE / 2 + 1) * sizeof(kiss_fft_cpx)));
    double* chroma = static_cast<double*>(automix_arena_alloc(arena, 12 * sizeof(double)));
    if (fft_in == nullptr || fft_out == nullptr || chroma == nullptr) {
        automix_arena_destroy(arena);
        return false;
    }
    for (int i = 0; i < 12; ++i) chroma[i] = 0.0;

    double window[TONAL_FFT_SIZE];
    for (size_t i = 0; i < TONAL_FFT_SIZE; ++i) {
        window[i] = 0.5 - 0.5 * std::cos(2.0 * 3.141592653589793 * static_cast<double>(i) / (TONAL_FFT_SIZE - 1));
    }

    const double frame_seconds = static_cast<double>(TONAL_FFT_SIZE) / sample_rate;
    const double beat_interval = n_beats >= 2
        ? (beat_local_seconds[n_beats - 1] - beat_local_seconds[0]) / static_cast<double>(n_beats - 1)
        : 0.0;

    kiss_fftr_cfg fft = kiss_fftr_alloc(static_cast<int>(TONAL_FFT_SIZE), 0, nullptr, nullptr);
    bool answered = false;
    if (fft != nullptr) {
        long used_frames = 0;
        for (long start = 0; start + static_cast<long>(TONAL_FFT_SIZE) <= frames; start += static_cast<long>(TONAL_HOP)) {
            for (size_t i = 0; i < TONAL_FFT_SIZE; ++i) {
                fft_in[i] = static_cast<kiss_fft_scalar>(pcm[start + static_cast<long>(i)] * window[i]);
            }
            kiss_fftr(fft, fft_in, fft_out);
            const double center = static_cast<double>(start) / sample_rate + frame_seconds * 0.5;
            double weight = 1.0;
            if (n_beats >= 2 && beat_interval > 0.0) {
                const double distance = nearest_beat_distance(beat_local_seconds, n_beats, center);
                weight = std::exp(-0.5 * std::pow(distance / (BEAT_WEIGHT_SPAN * beat_interval), 2.0));
            }
            for (size_t bin = 1; bin <= TONAL_FFT_SIZE / 2; ++bin) {
                const double hz = static_cast<double>(bin) * sample_rate / static_cast<double>(TONAL_FFT_SIZE);
                if (hz < TONAL_PITCH_FLOOR_HZ || hz > TONAL_PITCH_CEIL_HZ) continue;
                const double real = fft_out[bin].r;
                const double imag = fft_out[bin].i;
                const double power = real * real + imag * imag;
                const double midi = 69.0 + 12.0 * std::log2(hz / 440.0);
                if (midi < 0.0 || midi > 127.0) continue;
                const int pitch_class = static_cast<int>(midi + 0.5) % 12;
                chroma[pitch_class] += power * weight;
            }
            ++used_frames;
        }
        kiss_fftr_free(fft);

        double total = 0.0;
        for (int i = 0; i < 12; ++i) total += chroma[i];
        if (used_frames > 0 && total > 1e-12) {
            for (int i = 0; i < 12; ++i) chroma[i] /= total;
            int best = 0;
            double best_score = -1e30;
            for (int tonic = 0; tonic < 12; ++tonic) {
                const double major = profile_score(chroma, MAJOR_PROFILE, tonic);
                if (major > best_score) {
                    best_score = major;
                    best = tonic;
                }
                const double minor = profile_score(chroma, MINOR_PROFILE, tonic);
                if (minor > best_score) {
                    best_score = minor;
                    best = 12 + tonic;
                }
            }
            out->key_index = best;
            out->key_confidence = std::max(0.0, std::min(1.0, best_score));
            answered = true;
        }
    }
    automix_arena_destroy(arena);
    return answered;
}

int camelot_number_of(int key_index) {
    if (key_index < 0 || key_index >= 24) return -1;
    const int tonic = key_index < 12 ? key_index : key_index - 12;
    const int fifths = (tonic * 7) % 12;
    return ((7 + fifths) % 12) + 1;
}

int camelot_distance(int key_index_a, int key_index_b) {
    const int number_a = camelot_number_of(key_index_a);
    const int number_b = camelot_number_of(key_index_b);
    if (number_a < 0 || number_b < 0) return 12;
    int delta = number_a - number_b;
    if (delta < 0) delta += 12;
    return std::min(delta, 12 - delta);
}

}
