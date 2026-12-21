#include "vocal_engine.h"

#include <algorithm>
#include <cmath>
#include <cstdio>

#include "arena.h"
#include "kissfft/kiss_fft.h"
#include "kissfft/kiss_fftr.h"

namespace automix {

namespace {

const double POWER_FLOOR = 1e-16;

double clamp01(double value) {
    return value < 0.0 ? 0.0 : (value > 1.0 ? 1.0 : value);
}

}  // namespace

size_t vocal_stage_arena_bytes(long frames) {
    size_t bytes = 0;
    bytes += VOCAL_FFT_SIZE * sizeof(kiss_fft_scalar);
    bytes += (VOCAL_FFT_SIZE / 2 + 1) * sizeof(kiss_fft_cpx);
    bytes += (VOCAL_FFT_SIZE / 2 + 1) * sizeof(double);
    bytes += 32 * 1024;
    return bytes;
}

bool run_vocal(
    const float* pcm,
    long frames,
    int sample_rate,
    const double* bar_local_seconds,
    long n_bars,
    double* out_vocal_per_bar,
    long out_capacity,
    long* out_count) {
    *out_count = 0;
    if (sample_rate <= 0 || frames < VOCAL_MIN_FRAMES || n_bars <= 0 || bar_local_seconds == nullptr) {
        return false;
    }

    struct AutomixArena* arena = automix_arena_create(vocal_stage_arena_bytes(frames));
    if (arena == nullptr) return false;

    const long vocal_frames = 1 + (frames - static_cast<long>(VOCAL_FFT_SIZE)) / static_cast<long>(VOCAL_HOP);
    kiss_fft_scalar* fft_in = static_cast<kiss_fft_scalar*>(
        automix_arena_alloc(arena, VOCAL_FFT_SIZE * sizeof(kiss_fft_scalar)));
    kiss_fft_cpx* fft_out = static_cast<kiss_fft_cpx*>(
        automix_arena_alloc(arena, (VOCAL_FFT_SIZE / 2 + 1) * sizeof(kiss_fft_cpx)));
    double* band_power = static_cast<double*>(
        automix_arena_alloc(arena, (VOCAL_FFT_SIZE / 2 + 1) * sizeof(double)));
    if (fft_in == nullptr || fft_out == nullptr || band_power == nullptr) {
        automix_arena_destroy(arena);
        return false;
    }

    const long bins = VOCAL_FFT_SIZE / 2;
    const long mid_low_bin = std::max(1L, static_cast<long>(
        VOCAL_MID_LOW_HZ * VOCAL_FFT_SIZE / sample_rate));
    const long mid_high_bin = std::min(bins, static_cast<long>(
        VOCAL_MID_HIGH_HZ * VOCAL_FFT_SIZE / sample_rate));
    if (mid_high_bin - mid_low_bin < 4) {
        automix_arena_destroy(arena);
        return false;
    }

    double window[VOCAL_FFT_SIZE];
    for (size_t i = 0; i < VOCAL_FFT_SIZE; ++i) {
        window[i] = 0.5 - 0.5 * std::cos(2.0 * 3.141592653589793 * static_cast<double>(i) / (VOCAL_FFT_SIZE - 1));
    }

    kiss_fftr_cfg fft = kiss_fftr_alloc(static_cast<int>(VOCAL_FFT_SIZE), 0, nullptr, nullptr);
    bool answered = false;
    if (fft != nullptr) {
        const double frame_seconds = static_cast<double>(VOCAL_FFT_SIZE) / sample_rate;
        const long write_cap = std::min(out_capacity, VOCAL_MAX_BARS);
        long written = 0;
        long frame_cursor = 0;
        for (long bar = 0; bar < n_bars && written < write_cap; ++bar) {
            const double from = bar_local_seconds[bar];
            const double to = bar + 1 < n_bars
                ? bar_local_seconds[bar + 1]
                : from + 4.0;
            for (long b = mid_low_bin; b <= mid_high_bin; ++b) band_power[b] = 0.0;
            double total_sum = 0.0;
            double mid_sum = 0.0;
            long counted = 0;
            while (frame_cursor < vocal_frames) {
                const long start = frame_cursor * static_cast<long>(VOCAL_HOP);
                const double center = static_cast<double>(start) / sample_rate + frame_seconds * 0.5;
                if (center >= to) break;
                ++frame_cursor;
                if (center < from) continue;
                for (size_t i = 0; i < VOCAL_FFT_SIZE; ++i) {
                    fft_in[i] = static_cast<kiss_fft_scalar>(pcm[start + static_cast<long>(i)] * window[i]);
                }
                kiss_fftr(fft, fft_in, fft_out);
                for (long bin = 1; bin <= bins; ++bin) {
                    const double real = fft_out[bin].r;
                    const double imag = fft_out[bin].i;
                    const double power = real * real + imag * imag;
                    total_sum += power;
                    if (bin >= mid_low_bin && bin <= mid_high_bin) {
                        band_power[bin] += power;
                        mid_sum += power;
                    }
                }
                ++counted;
            }
            if (counted > 0) {
                const double ratio = total_sum > POWER_FLOOR ? mid_sum / total_sum : 0.0;
                double top[3] = {0.0, 0.0, 0.0};
                for (long b = mid_low_bin; b <= mid_high_bin; ++b) {
                    const double mean_power = band_power[b] / counted;
                    if (mean_power > top[0]) {
                        top[2] = top[1];
                        top[1] = top[0];
                        top[0] = mean_power;
                    } else if (mean_power > top[1]) {
                        top[2] = top[1];
                        top[1] = mean_power;
                    } else if (mean_power > top[2]) {
                        top[2] = mean_power;
                    }
                }
                const double concentration = mid_sum > POWER_FLOOR
                    ? (top[0] + top[1] + top[2]) * counted / mid_sum
                    : 0.0;
                out_vocal_per_bar[written++] = clamp01(1.5 * concentration * (0.5 + ratio));
            }
        }
        kiss_fftr_free(fft);
        *out_count = written;
        answered = written > 0;
    }
    automix_arena_destroy(arena);
    return answered;
}

}
