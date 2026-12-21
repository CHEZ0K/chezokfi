#include "beat_engine.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>

#include "kissfft/kiss_fft.h"
#include "kissfft/kiss_fftr.h"
#include "neon_kernels.h"
#include "sections_engine.h"
#include "tonal_engine.h"
#include "vocal_engine.h"

namespace automix {

namespace {

const size_t FFT_SIZE = 1024;
const size_t HOP = 256;
const double LOW_BAND_HZ = 150.0;
const double MIN_SEARCH_BPM = 70.0;
const double MAX_SEARCH_BPM = 200.0;
const double MIN_VALID_BPM = 60.0;
const double MAX_VALID_BPM = 220.0;
const double MIN_TEMPO_CORRELATION = 0.12;
const double PHASE_WINDOW_SECONDS = 30.0;
const double ONSET_GATE = 0.15;
const double PHASE_GAIN = 0.22;
const double INTERVAL_GAIN = 0.01;
const double MAX_INTERVAL_DRIFT = 0.03;
const long MIN_BEATS = 8;
const long DOWNBEAT_BEAT_LIMIT = 256;
const double BASS_COMB_WEIGHT = 2.0;
const long COMB_SAMPLE_SPAN = 2;
const double ACCENT_FULL_WEIGHT = 0.1;
const long ACCENT_LEAD_FRAMES = 1;
const long ACCENT_TAIL_FRAMES = 6;
const double MIN_WINDOW_SECONDS = 12.0;
const long MIN_ENVELOPE_FRAMES = 64;
const long TRACK_CAPACITY = 512;

const double ENERGY_BLOCK_SECONDS = 0.25;
const double MIN_MEASURED_TAIL_SECONDS = 2.0;
const double MIN_TAIL_SILENCE_SECONDS = 0.5;
const double MAX_TAIL_SILENCE_SECONDS = 12.0;
const double MIN_HEAD_SILENCE_SECONDS = 0.3;
const double MAX_HEAD_SILENCE_SECONDS = 10.0;
const long MAX_HEAD_SILENCE_WINDOWS = 48;
const double ENERGY_DB_FLOOR = -90.0;
const double MIN_ENERGY_BAR_SECONDS = 0.01;
const double SILENCE_BEAT_MARGIN_SECONDS = 0.2;

using Clock = std::chrono::steady_clock;

double stage_elapsed_ms(Clock::time_point from) {
    return std::chrono::duration<double, std::milli>(Clock::now() - from).count();
}

void note(char* log_buffer, size_t log_capacity, const char* message) {
    if (log_buffer == nullptr || log_capacity == 0 || message == nullptr) return;
    std::snprintf(log_buffer, log_capacity, "%s", message);
}

struct Envelopes {
    double* full;
    double* low;
    double* raw_full;
    double* raw_low;
    long frames;
    double fps;
};

struct TrackedGrid {
    double* beats;
    long n_beats;
    double* intervals;
    long n_intervals;
};

struct Phase {
    double position;
    double score;
};

double sample_at(const double* envelope, long frames, double position) {
    if (position < 0.0 || position >= static_cast<double>(frames) - 1.0) return 0.0;
    const long left = static_cast<long>(position);
    const double fraction = position - left;
    return envelope[left] * (1.0 - fraction) + envelope[left + 1] * fraction;
}

double sample_beat_window(const double* envelope, long frames, double position, long lead, long tail) {
    double best = 0.0;
    for (long offset = -lead; offset <= tail; ++offset) {
        const double value = sample_at(envelope, frames, position + static_cast<double>(offset));
        if (value > best) best = value;
    }
    return best;
}

double correlation(const double* envelope, long frames, long lag) {
    if (lag <= 0 || lag >= frames) return 0.0;
    double cross = 0.0;
    double left_energy = 0.0;
    double right_energy = 0.0;
    for (long i = lag; i < frames; ++i) {
        const double left = envelope[i];
        const double right = envelope[i - lag];
        cross += left * right;
        left_energy += left * left;
        right_energy += right * right;
    }
    return cross / std::sqrt(std::max(1e-12, left_energy * right_energy));
}

void normalize_envelope(double* envelope, long frames, double fps) {
    if (frames <= 0) return;
    const long radius = std::max(2L, static_cast<long>(fps * 0.35));
    double* prefix = static_cast<double*>(std::malloc((frames + 1) * sizeof(double)));
    if (prefix == nullptr) return;
    prefix[0] = 0.0;
    for (long i = 0; i < frames; ++i) prefix[i + 1] = prefix[i] + envelope[i];
    for (long i = 0; i < frames; ++i) {
        const long left = std::max(0L, i - radius);
        const long right = std::min(frames, i + radius + 1);
        const double mean = (prefix[right] - prefix[left]) / std::max(1L, right - left);
        envelope[i] = std::max(0.0, envelope[i] - mean * 1.08);
    }
    std::free(prefix);
    double peak = 0.0;
    for (long i = 0; i < frames; ++i) if (envelope[i] > peak) peak = envelope[i];
    if (peak > 0.0) {
        for (long i = 0; i < frames; ++i) envelope[i] = std::sqrt(envelope[i] / peak);
    }
}

bool onset_envelopes(
    struct AutomixArena* arena,
    const float* pcm,
    long frames,
    int sample_rate,
    struct Envelopes* out) {
    if (frames < static_cast<long>(FFT_SIZE)) return false;
    const long env_frames = 1 + (frames - static_cast<long>(FFT_SIZE)) / static_cast<long>(HOP);
    if (env_frames < MIN_ENVELOPE_FRAMES) return false;
    const size_t bins = FFT_SIZE / 2;
    long low_bins = static_cast<long>(LOW_BAND_HZ * static_cast<double>(FFT_SIZE) / sample_rate);
    low_bins = std::max(2L, low_bins);
    if (low_bins >= static_cast<long>(bins) - 1) return false;

    double* full = static_cast<double*>(automix_arena_alloc(arena, env_frames * sizeof(double)));
    double* low = static_cast<double*>(automix_arena_alloc(arena, env_frames * sizeof(double)));
    double* raw_full = static_cast<double*>(automix_arena_alloc(arena, env_frames * sizeof(double)));
    double* raw_low = static_cast<double*>(automix_arena_alloc(arena, env_frames * sizeof(double)));
    double* previous = static_cast<double*>(automix_arena_alloc(arena, bins * sizeof(double)));
    kiss_fft_scalar* fft_in = static_cast<kiss_fft_scalar*>(
        automix_arena_alloc(arena, FFT_SIZE * sizeof(kiss_fft_scalar)));
    kiss_fft_cpx* fft_out = static_cast<kiss_fft_cpx*>(
        automix_arena_alloc(arena, (bins + 1) * sizeof(kiss_fft_cpx)));
    if (full == nullptr || low == nullptr || raw_full == nullptr || raw_low == nullptr ||
        previous == nullptr || fft_in == nullptr || fft_out == nullptr) return false;
    std::memset(previous, 0, bins * sizeof(double));

    double window[FFT_SIZE];
    for (size_t i = 0; i < FFT_SIZE; ++i) {
        window[i] = 0.5 - 0.5 * std::cos(2.0 * 3.141592653589793 * static_cast<double>(i) / (FFT_SIZE - 1));
    }

    kiss_fftr_cfg fft = kiss_fftr_alloc(static_cast<int>(FFT_SIZE), 0, nullptr, nullptr);
    if (fft == nullptr) return false;
    for (long frame = 0; frame < env_frames; ++frame) {
        const long start = frame * static_cast<long>(HOP);
        for (size_t i = 0; i < FFT_SIZE; ++i) {
            fft_in[i] = static_cast<kiss_fft_scalar>(pcm[start + static_cast<long>(i)] * window[i]);
        }
        kiss_fftr(fft, fft_in, fft_out);
        double flux = 0.0;
        double low_flux = 0.0;
        for (size_t bin = 1; bin < bins; ++bin) {
            const double magnitude = std::log(1.0 + std::sqrt(
                static_cast<double>(fft_out[bin].r) * fft_out[bin].r +
                static_cast<double>(fft_out[bin].i) * fft_out[bin].i));
            const double rise = std::max(0.0, magnitude - previous[bin]);
            flux += rise;
            if (bin < static_cast<size_t>(low_bins)) low_flux += rise;
            previous[bin] = magnitude;
        }
        full[frame] = flux;
        low[frame] = low_flux;
    }
    kiss_fftr_free(fft);

    const double fps = static_cast<double>(sample_rate) / static_cast<double>(HOP);
    std::memcpy(raw_full, full, env_frames * sizeof(double));
    std::memcpy(raw_low, low, env_frames * sizeof(double));
    normalize_envelope(full, env_frames, fps);
    normalize_envelope(low, env_frames, fps);
    out->full = full;
    out->low = low;
    out->raw_full = raw_full;
    out->raw_low = raw_low;
    out->frames = env_frames;
    out->fps = fps;
    return true;
}

long tempo_lag(const struct Envelopes& envelopes) {
    const double* envelope = envelopes.full;
    const long frames = envelopes.frames;
    const double fps = envelopes.fps;
    const long min_lag = std::max(2L, static_cast<long>(std::floor(fps * 60.0 / MAX_SEARCH_BPM)));
    const long max_lag = static_cast<long>(std::ceil(fps * 60.0 / MIN_SEARCH_BPM));
    if (max_lag >= frames) return -1;
    long best = min_lag;
    double best_score = -1e30;
    for (long lag = min_lag; lag <= max_lag; ++lag) {
        const double bpm = fps * 60.0 / lag;
        const double prior = std::exp(-std::pow((bpm - 118.0) / 75.0, 2.0));
        const double score = correlation(envelope, frames, lag) +
            0.45 * correlation(envelope, frames, lag * 2) + 0.06 * prior;
        if (score > best_score) {
            best_score = score;
            best = lag;
        }
    }
    long metrical = best;
    double metrical_score = -1e30;
    const double ratios[3] = {0.5, 1.0, 2.0};
    for (int i = 0; i < 3; ++i) {
        const long candidate = static_cast<long>(std::lround(best * ratios[i]));
        if (candidate < min_lag || candidate > max_lag) continue;
        const double bpm = fps * 60.0 / candidate;
        const double prior = std::exp(-0.5 * std::pow(std::log2(bpm / 130.0) / 0.55, 2.0));
        const double score = correlation(envelope, frames, candidate) * prior;
        if (score > metrical_score) {
            metrical_score = score;
            metrical = candidate;
        }
    }
    return metrical;
}

double parabolic_refine(const double* envelope, long frames, long lag) {
    if (lag <= 1 || lag >= frames - 1) return static_cast<double>(lag);
    const double left = correlation(envelope, frames, lag - 1);
    const double center = correlation(envelope, frames, lag);
    const double right = correlation(envelope, frames, lag + 1);
    const double denominator = left - 2.0 * center + right;
    if (std::fabs(denominator) < 1e-9) return static_cast<double>(lag);
    return static_cast<double>(lag) +
        std::max(-0.5, std::min(0.5, 0.5 * (left - right) / denominator));
}

struct Phase comb_phase(
    const double* envelope,
    const double* low,
    long frames,
    double lag,
    double limit_frames) {
    struct Phase answer;
    answer.position = 0.0;
    answer.score = 0.0;
    const double limit = std::min(limit_frames, static_cast<double>(frames - 1));
    const long phase_count = std::max(1L, static_cast<long>(std::lround(lag)));
    double best = 0.0;
    double best_score = -1e30;
    for (long phase = 0; phase < phase_count; ++phase) {
        double score = 0.0;
        long count = 0;
        double position = static_cast<double>(phase);
        while (position < limit) {
            score += sample_beat_window(envelope, frames, position, COMB_SAMPLE_SPAN, COMB_SAMPLE_SPAN) +
                BASS_COMB_WEIGHT * sample_beat_window(low, frames, position, COMB_SAMPLE_SPAN, COMB_SAMPLE_SPAN);
            ++count;
            position += lag;
        }
        score /= std::max(1L, count);
        if (score > best_score) {
            best_score = score;
            best = static_cast<double>(phase);
        }
    }
    answer.position = best;
    answer.score = best_score;
    return answer;
}

double first_onset(const double* envelope, long frames, double position, double lag) {
    const double end = static_cast<double>(frames - 1);
    double anchored = position;
    while (anchored < end && sample_beat_window(envelope, frames, anchored, COMB_SAMPLE_SPAN, COMB_SAMPLE_SPAN) < ONSET_GATE) {
        anchored += lag;
    }
    return anchored;
}

struct TrackedGrid track_beats(
    struct AutomixArena* arena,
    const double* envelope,
    long frames,
    double first_beat,
    double lag,
    long capacity) {
    struct TrackedGrid grid;
    grid.beats = static_cast<double*>(automix_arena_alloc(arena, TRACK_CAPACITY * sizeof(double)));
    grid.intervals = static_cast<double*>(automix_arena_alloc(arena, TRACK_CAPACITY * sizeof(double)));
    grid.n_beats = 0;
    grid.n_intervals = 0;
    if (grid.beats == nullptr || grid.intervals == nullptr) return grid;
    const double radius = lag * 0.25;
    const double max_drift = lag * MAX_INTERVAL_DRIFT;
    double position = first_beat;
    double interval = lag;
    const double end = static_cast<double>(frames - 1);
    while (position <= end + 1e-6) {
        if (grid.n_beats >= capacity) break;
        grid.beats[grid.n_beats++] = std::max(0.0, position);
        const double predicted = position + interval;
        if (predicted > end + 1e-6) break;
        double found = 0.0;
        double strength = 0.0;
        if (predicted + radius < end) {
            const long low = std::max(0L, static_cast<long>(std::floor(predicted - radius)));
            const long high = std::min(frames - 1, static_cast<long>(std::ceil(predicted + radius)));
            for (long frame = low; frame <= high; ++frame) {
                if (envelope[frame] > strength) {
                    strength = envelope[frame];
                    found = static_cast<double>(frame);
                }
            }
        }
        if (strength > ONSET_GATE && found > 0.0 && found + 1.0 < end) {
            const double left = sample_at(envelope, frames, found - 1.0);
            const double center = sample_at(envelope, frames, found);
            const double right = sample_at(envelope, frames, found + 1.0);
            const double denominator = left - 2.0 * center + right;
            if (std::fabs(denominator) > 1e-9) {
                found += std::max(-0.5, std::min(0.5, 0.5 * (left - right) / denominator));
            }
            const double error = found - predicted;
            position = predicted + PHASE_GAIN * error;
            interval = std::max(lag - max_drift, std::min(lag + max_drift, interval + INTERVAL_GAIN * error));
            if (grid.n_intervals < TRACK_CAPACITY) grid.intervals[grid.n_intervals++] = interval;
        } else {
            position = predicted;
        }
    }
    return grid;
}

double median_of(double* values, long count) {
    if (count <= 0) return 0.0;
    std::sort(values, values + count);
    return values[count / 2];
}

// Onset density per beat: local maxima of the raw flux envelope above an
// adaptive threshold (mean plus half a standard deviation), counted inside
// each beat's interval and normalized by the 95th percentile so one busy
// beat cannot flatten the whole curve.
void onset_density(
    const double* raw,
    long env_frames,
    const double* beats,
    long n_beats,
    double* out_counts) {
    if (env_frames <= 2 || n_beats <= 0) return;
    double mean = 0.0;
    for (long i = 0; i < env_frames; ++i) mean += raw[i];
    mean /= static_cast<double>(env_frames);
    double variance = 0.0;
    for (long i = 0; i < env_frames; ++i) {
        const double delta = raw[i] - mean;
        variance += delta * delta;
    }
    const double deviation = std::sqrt(variance / static_cast<double>(env_frames));
    const double threshold = mean + 0.5 * deviation;
    for (long i = 0; i < n_beats; ++i) {
        const long from = std::max(1L, static_cast<long>(beats[i]));
        const long to = i + 1 < n_beats
            ? static_cast<long>(beats[i + 1])
            : env_frames - 1;
        long count = 0;
        for (long j = from; j < to && j < env_frames - 1; ++j) {
            if (raw[j] > threshold && raw[j] > raw[j - 1] && raw[j] >= raw[j + 1]) ++count;
        }
        out_counts[i] = static_cast<double>(count);
    }
    double* sorted = static_cast<double*>(std::malloc(n_beats * sizeof(double)));
    if (sorted == nullptr) return;
    std::memcpy(sorted, out_counts, n_beats * sizeof(double));
    std::sort(sorted, sorted + n_beats);
    const double top = std::max(1.0, sorted[static_cast<long>((n_beats - 1) * 0.95)]);
    std::free(sorted);
    for (long i = 0; i < n_beats; ++i) {
        out_counts[i] = std::max(0.0, std::min(1.0, out_counts[i] / top));
    }
}

double percentile_of(double* values, long count, double fraction) {
    if (count <= 0) return 0.0;
    double* copy = static_cast<double*>(std::malloc(count * sizeof(double)));
    if (copy == nullptr) return 0.0;
    std::memcpy(copy, values, count * sizeof(double));
    std::sort(copy, copy + count);
    const long index = static_cast<long>((count - 1) * fraction);
    const double answer = copy[std::max(0L, std::min(count - 1, index))];
    std::free(copy);
    return answer;
}

long dp_beats(
    struct AutomixArena* arena,
    const double* envelope,
    long frames,
    double period,
    double* out_beats,
    long out_capacity) {
    if (period < 2.0 || frames < 8) return 0;
    double* cumulative = static_cast<double*>(automix_arena_alloc(arena, frames * sizeof(double)));
    double* backlink = static_cast<double*>(automix_arena_alloc(arena, frames * sizeof(double)));
    if (cumulative == nullptr || backlink == nullptr) return 0;
    const long half = std::max(1L, static_cast<long>(std::lround(0.5 * period)));
    const long span = std::max(half + 1L, static_cast<long>(std::lround(2.0 * period)));
    for (long i = 0; i < frames; ++i) {
        double best_score = 0.0;
        double best_link = -1.0;
        if (i >= half) {
            const long from = std::max(0L, i - span);
            for (long j = i - half; j >= from; --j) {
                const double gap = static_cast<double>(i - j);
                const double weight = std::exp(-0.5 * std::pow((gap - period) / (0.35 * period), 2.0));
                const double candidate = cumulative[j] * weight;
                if (candidate > best_score) {
                    best_score = candidate;
                    best_link = static_cast<double>(j);
                }
            }
        }
        cumulative[i] = envelope[i] + best_score;
        backlink[i] = best_link;
    }
    long tail_best = -1;
    double tail_score = -1e30;
    for (long i = std::max(0L, frames - span); i < frames; ++i) {
        if (cumulative[i] >= tail_score) {
            tail_score = cumulative[i];
            tail_best = i;
        }
    }
    if (tail_best < 0) return 0;
    double reversed[TRACK_CAPACITY];
    long count = 0;
    long cursor = tail_best;
    while (cursor >= 0 && count < TRACK_CAPACITY) {
        reversed[count++] = static_cast<double>(cursor);
        const double link = backlink[cursor];
        if (link < 0.0) break;
        cursor = static_cast<long>(link);
    }
    long out = 0;
    for (long i = count - 1; i >= 0 && out < out_capacity; --i) {
        out_beats[out++] = reversed[i];
    }
    return out;
}

double interval_median(
    struct AutomixArena* arena,
    const double* beats,
    long count) {
    if (count < 2) return 0.0;
    double* scratch = static_cast<double*>(automix_arena_alloc(arena, (count - 1) * sizeof(double)));
    if (scratch == nullptr) return 0.0;
    for (long i = 1; i < count; ++i) scratch[i - 1] = beats[i] - beats[i - 1];
    return median_of(scratch, count - 1);
}

double confidence_of(const double* envelope, long frames, const struct TrackedGrid& grid, double lag) {
    const double tempo_strength = std::max(0.0, std::min(1.0,
        correlation(envelope, frames, std::max(1L, static_cast<long>(std::lround(lag))))));
    if (tempo_strength < MIN_TEMPO_CORRELATION) return 0.0;
    double beat_strength = 0.0;
    for (long i = 0; i < grid.n_beats; ++i) {
        beat_strength += sample_at(envelope, frames, grid.beats[i]);
    }
    beat_strength = grid.n_beats == 0
        ? 0.0
        : std::max(0.0, std::min(1.0, beat_strength / grid.n_beats));
    double regularity = 0.5;
    if (grid.n_intervals >= 8) {
        double* sorted = static_cast<double*>(std::malloc(grid.n_intervals * sizeof(double)));
        if (sorted != nullptr) {
            std::memcpy(sorted, grid.intervals, grid.n_intervals * sizeof(double));
            std::sort(sorted, sorted + grid.n_intervals);
            const double median = sorted[grid.n_intervals / 2];
            const double q1 = sorted[grid.n_intervals / 4];
            const double q3 = sorted[(grid.n_intervals * 3) / 4];
            regularity = median > 0.0
                ? std::max(0.0, std::min(1.0, 1.0 - (q3 - q1) / median))
                : 0.0;
            std::free(sorted);
        }
    }
    return std::max(0.0, std::min(1.0, 0.45 * tempo_strength + 0.30 * beat_strength + 0.25 * regularity));
}

void downbeats(
    struct AutomixArena* arena,
    const struct Envelopes& envelopes,
    const double* beats,
    long n_beats,
    double* out_bars,
    long out_capacity,
    long* out_count,
    int* out_beats_per_bar) {
    *out_count = 0;
    *out_beats_per_bar = 4;
    const long limit = std::min(n_beats, DOWNBEAT_BEAT_LIMIT);
    double* accents = static_cast<double*>(automix_arena_alloc(arena, limit * sizeof(double)));
    if (accents == nullptr || limit < 8) return;
    double mean = 0.0;
    for (long i = 0; i < limit; ++i) {
        const double position = beats[i];
        accents[i] = sample_beat_window(envelopes.raw_low, envelopes.frames, position, ACCENT_LEAD_FRAMES, ACCENT_TAIL_FRAMES) +
            ACCENT_FULL_WEIGHT * sample_beat_window(envelopes.raw_full, envelopes.frames, position, ACCENT_LEAD_FRAMES, ACCENT_TAIL_FRAMES);
        mean += accents[i];
    }
    mean /= static_cast<double>(limit);
    long best_length = 4;
    double best_contrast = -1e30;
    long best_offset = 0;
    double best_offset_mean = -1e30;
    for (long length = 3; length <= 4; ++length) {
        double highest = -1e30;
        double lowest = 1e30;
        long peak_offset = 0;
        for (long offset = 0; offset < length; ++offset) {
            double sum = 0.0;
            long count = 0;
            for (long i = offset; i < limit; i += length) {
                sum += accents[i];
                ++count;
            }
            const double offset_mean = sum / std::max(1L, count);
            if (offset_mean > highest) {
                highest = offset_mean;
                peak_offset = offset;
            }
            if (offset_mean < lowest) lowest = offset_mean;
        }
        const double contrast = highest - lowest;
        if (contrast > best_contrast) {
            best_contrast = contrast;
            best_length = length;
            best_offset = peak_offset;
            best_offset_mean = highest;
        }
    }
    (void)best_offset_mean;
    long count = 0;
    for (long beat = best_offset; beat < n_beats && count < out_capacity; beat += best_length) {
        out_bars[count++] = beats[beat];
    }
    *out_count = count;
    *out_beats_per_bar = static_cast<int>(best_length);
}

void energy_curves(
    const float* pcm,
    long frames,
    int sample_rate,
    const double* bars_seconds,
    long n_bars,
    int beats_per_bar,
    double bpm,
    long energy_quarter_capacity,
    long energy_bar_capacity,
    struct BeatCoreOutput* out) {
    const long block = static_cast<long>(std::lround(sample_rate * ENERGY_BLOCK_SECONDS));
    if (block <= 0 || frames < block) return;
    const long blocks = frames / block;
    if (blocks <= 0) return;
    const long quarter_cap = std::max(1L, std::min(AMX_MAX_QUARTER_ENERGY, energy_quarter_capacity));
    long written = 0;
    for (long b = 0; b < blocks && written < quarter_cap; ++b) {
        const double rms = automix_rms(pcm + b * block, static_cast<size_t>(block));
        out->energy_quarter[written++] = rms > 0.0
            ? std::max(ENERGY_DB_FLOOR, 20.0 * std::log10(rms))
            : ENERGY_DB_FLOOR;
    }
    out->n_energy_quarter = written;
    if (n_bars <= 0) return;
    const long bar_cap = std::max(1L, std::min(AMX_MAX_BAR_ENERGY, energy_bar_capacity));
    long written_bars = 0;
    for (long bar = 0; bar < n_bars && written_bars < bar_cap; ++written_bars, ++bar) {
        const double from = bars_seconds[bar];
        const double to = bar + 1 < n_bars
            ? bars_seconds[bar + 1]
            : from + std::max(MIN_ENERGY_BAR_SECONDS,
                  beats_per_bar * 60.0 / std::max(1e-9, bpm));
        // Both ends clamp to the written count, not the theoretical block
        // count: a window longer than the quarter buffer's capacity stops
        // writing early, and indexing past `written` would read off the end
        // of the malloc'd buffer.
        const long first = std::min(
            std::max(0L, static_cast<long>(std::floor(from / ENERGY_BLOCK_SECONDS))), written);
        const long last = std::min(
            std::min(blocks, static_cast<long>(std::ceil(to / ENERGY_BLOCK_SECONDS))), written);
        double sum = 0.0;
        long count = 0;
        for (long b = first; b < last; ++b) {
            const double linear = std::pow(10.0, out->energy_quarter[b] / 20.0);
            sum += linear * linear;
            ++count;
        }
        const double mean_square = count > 0 ? sum / count : 0.0;
        out->energy_bar[written_bars] = mean_square > 0.0
            ? std::max(ENERGY_DB_FLOOR, 10.0 * std::log10(mean_square))
            : ENERGY_DB_FLOOR;
    }
    out->n_energy_bar = written_bars;
}

double block_rms(const float* pcm, long from, long count) {
    double sum = 0.0;
    for (long i = 0; i < count; ++i) {
        const double sample = pcm[from + i];
        sum += sample * sample;
    }
    return sum > 0.0 ? std::sqrt(sum / count) : 0.0;
}

struct Levels {
    double* values;
    long count;
    double noise_floor;
    double reference;
};

bool measure_levels(
    const float* pcm,
    long frames,
    int sample_rate,
    long window,
    long windows,
    struct Levels* out) {
    if (window <= 0 || windows < 1) return false;
    double* levels = static_cast<double*>(std::malloc(windows * sizeof(double)));
    if (levels == nullptr) return false;
    for (long index = 0; index < windows; ++index) {
        levels[index] = block_rms(pcm, index * window, window);
    }
    out->values = levels;
    out->count = windows;
    out->noise_floor = percentile_of(levels, windows, 0.05);
    out->reference = percentile_of(levels, windows, 0.85);
    return true;
}

double active_threshold_of(double noise_floor, double reference) {
    double threshold = std::max(0.0025, std::min(noise_floor * 2.6, reference * 0.28));
    return std::max(threshold, reference * 0.1);
}

double silence_threshold_of(double active_threshold, double reference) {
    return std::max(0.0015, std::min(active_threshold * 0.25, reference * 0.04));
}

}

double measure_head_silence(const float* pcm, long frames, int sample_rate) {
    if (sample_rate <= 0 || frames <= 0) return 0.0;
    const long window = static_cast<long>(std::lround(ENERGY_BLOCK_SECONDS * sample_rate));
    if (window <= 0) return 0.0;
    const long windows = std::min(frames / window, MAX_HEAD_SILENCE_WINDOWS);
    if (windows < 2) return 0.0;
    struct Levels levels;
    if (!measure_levels(pcm, frames, sample_rate, window, windows, &levels)) return 0.0;
    double silence = 0.0;
    if (levels.reference > 0.0) {
        const double active = active_threshold_of(levels.noise_floor, levels.reference);
        const double threshold = silence_threshold_of(active, levels.reference);
        long quiet = 0;
        while (quiet < windows && levels.values[quiet] < threshold) ++quiet;
        silence = quiet * ENERGY_BLOCK_SECONDS;
    }
    std::free(levels.values);
    if (silence < MIN_HEAD_SILENCE_SECONDS) return 0.0;
    return std::min(silence, MAX_HEAD_SILENCE_SECONDS);
}

double measure_tail_silence(
    const float* pcm,
    long frames,
    int sample_rate,
    double window_start_seconds,
    double track_duration_seconds) {
    if (sample_rate <= 0 || frames <= 0) return 0.0;
    const double window_sec = static_cast<double>(frames) / sample_rate;
    if (window_sec < MIN_MEASURED_TAIL_SECONDS) return 0.0;
    const long window = static_cast<long>(std::lround(ENERGY_BLOCK_SECONDS * sample_rate));
    if (window <= 0) return 0.0;
    const long windows = std::min(
        static_cast<long>(window_sec / ENERGY_BLOCK_SECONDS),
        frames / window);
    if (windows < 4) return 0.0;
    struct Levels levels;
    if (!measure_levels(pcm, frames, sample_rate, window, windows, &levels)) return 0.0;
    double silence = 0.0;
    if (levels.reference > 0.0) {
        const double active = active_threshold_of(levels.noise_floor, levels.reference);
        const double threshold = silence_threshold_of(active, levels.reference);
        long quiet_start = windows;
        while (quiet_start > 0 && levels.values[quiet_start - 1] < threshold) --quiet_start;
        if (quiet_start > 0) {
            silence = track_duration_seconds -
                (window_start_seconds + quiet_start * ENERGY_BLOCK_SECONDS);
        }
    }
    std::free(levels.values);
    if (silence < MIN_TAIL_SILENCE_SECONDS) return 0.0;
    return std::min(silence, MAX_TAIL_SILENCE_SECONDS);
}

size_t beat_core_arena_bytes(long frames) {
    const long env_frames = frames >= static_cast<long>(FFT_SIZE)
        ? 1 + (frames - static_cast<long>(FFT_SIZE)) / static_cast<long>(HOP)
        : 64;
    size_t bytes = 0;
    bytes += 4 * static_cast<size_t>(env_frames + 8) * sizeof(double);
    bytes += (FFT_SIZE / 2 + 1) * sizeof(kiss_fft_cpx);
    bytes += FFT_SIZE * sizeof(kiss_fft_scalar);
    bytes += (FFT_SIZE / 2) * sizeof(double);
    bytes += 2 * static_cast<size_t>(env_frames + 8) * sizeof(double);
    bytes += 2 * TRACK_CAPACITY * sizeof(double);
    bytes += (TRACK_CAPACITY - 1) * sizeof(double);
    bytes += DOWNBEAT_BEAT_LIMIT * sizeof(double);
    bytes += 64 * 1024;
    return bytes;
}

size_t analysis_arena_bytes(long frames) {
    size_t bytes = beat_core_arena_bytes(frames);
    const long env_frames = frames >= static_cast<long>(FFT_SIZE)
        ? 1 + (frames - static_cast<long>(FFT_SIZE)) / static_cast<long>(HOP)
        : 64;
    bytes += tonal_stage_arena_bytes(frames);
    bytes += vocal_stage_arena_bytes(frames);
    bytes += sections_stage_arena_bytes(AMX_MAX_BARS);
    bytes += 2 * static_cast<size_t>(env_frames + 8) * sizeof(double);
    bytes += 4 * TRACK_CAPACITY * sizeof(double);
    return bytes;
}

bool run_beat_core(
    const struct BeatCoreInput* input,
    struct AutomixArena* arena,
    struct BeatCoreOutput* out,
    double* stage_ms,
    char* log_buffer,
    size_t log_capacity) {
    for (int i = 0; i < STAGE_COUNT; ++i) stage_ms[i] = 0.0;
    const bool beat_requested = (input->flags & 0x1u) != 0u;

    const auto silence_begin = Clock::now();
    out->head_silence_sec = measure_head_silence(input->pcm, input->frames, input->sample_rate);
    out->tail_silence_sec = measure_tail_silence(
        input->pcm, input->frames, input->sample_rate,
        input->start_offset_seconds, input->track_duration_seconds);
    stage_ms[STAGE_SILENCE] = stage_elapsed_ms(silence_begin);

    if (!beat_requested) {
        note(log_buffer, log_capacity, "the beat extractor is switched off");
        return true;
    }
    if (static_cast<double>(input->frames) / input->sample_rate < MIN_WINDOW_SECONDS) {
        note(log_buffer, log_capacity, "the window is shorter than the analyzer accepts");
        return false;
    }

    const auto envelope_begin = Clock::now();
    struct Envelopes envelopes;
    if (!onset_envelopes(arena, input->pcm, input->frames, input->sample_rate, &envelopes)) {
        note(log_buffer, log_capacity, "the onset envelope could not be built");
        return false;
    }
    stage_ms[STAGE_ENVELOPE] = stage_elapsed_ms(envelope_begin);

    const auto tempo_begin = Clock::now();
    const long lag = tempo_lag(envelopes);
    if (lag <= 0) {
        note(log_buffer, log_capacity, "no tempo survived the autocorrelation search");
        return false;
    }
    const double refined = parabolic_refine(envelopes.full, envelopes.frames, lag);
    stage_ms[STAGE_TEMPO] = stage_elapsed_ms(tempo_begin);

    const auto dp_begin = Clock::now();
    double* dp_positions = static_cast<double*>(automix_arena_alloc(arena, TRACK_CAPACITY * sizeof(double)));
    if (dp_positions == nullptr) {
        note(log_buffer, log_capacity, "the arena ran short for the dp pass");
        return false;
    }
    const long dp_count = dp_beats(arena, envelopes.full, envelopes.frames, refined, dp_positions, TRACK_CAPACITY);
    stage_ms[STAGE_DP] = stage_elapsed_ms(dp_begin);
    if (dp_count < 2) {
        note(log_buffer, log_capacity, "the dynamic program found no beat path");
        return false;
    }

    const auto refine_begin = Clock::now();
    const double dp_interval = interval_median(arena, dp_positions, dp_count);
    double beat_lag = dp_interval > 0.0 ? dp_interval : refined;
    const long beats_cap = std::max(1L, std::min(TRACK_CAPACITY, input->beats_capacity));
    struct TrackedGrid grid = track_beats(
        arena, envelopes.full, envelopes.frames, dp_positions[0], beat_lag, beats_cap);
    if (grid.n_intervals >= 8) {
        double* intervals_copy = static_cast<double*>(
            automix_arena_alloc(arena, grid.n_intervals * sizeof(double)));
        if (intervals_copy != nullptr) {
            std::memcpy(intervals_copy, grid.intervals, grid.n_intervals * sizeof(double));
            beat_lag = median_of(intervals_copy, grid.n_intervals);
            const double anchored = first_onset(envelopes.full, envelopes.frames, dp_positions[0], beat_lag);
            grid = track_beats(arena, envelopes.full, envelopes.frames, anchored, beat_lag, beats_cap);
        }
    }
    stage_ms[STAGE_REFINE] = stage_elapsed_ms(refine_begin);
    if (grid.n_beats < MIN_BEATS) {
        note(log_buffer, log_capacity, "the tracked grid is too sparse to trust");
        return false;
    }

    const double bpm = envelopes.fps * 60.0 / beat_lag;
    if (!std::isfinite(bpm) || bpm < MIN_VALID_BPM || bpm > MAX_VALID_BPM) {
        note(log_buffer, log_capacity, "the tempo fell outside the believable range");
        return false;
    }

    const auto downbeat_begin = Clock::now();
    long n_bars = 0;
    int beats_per_bar = 4;
    const long bars_cap = std::max(1L, std::min(AMX_MAX_BARS, input->bars_capacity));
    downbeats(arena, envelopes, grid.beats, grid.n_beats, out->bars,
        bars_cap, &n_bars, &beats_per_bar);
    stage_ms[STAGE_DOWNBEAT] = stage_elapsed_ms(downbeat_begin);
    out->n_bars = n_bars;
    out->beats_per_bar = beats_per_bar;

    double* onset_counts = static_cast<double*>(
        automix_arena_alloc(arena, (grid.n_beats + 1) * sizeof(double)));
    if (onset_counts != nullptr && out->onset_per_beat != nullptr && input->onset_capacity > 0) {
        onset_density(envelopes.raw_full, envelopes.frames, grid.beats, grid.n_beats, onset_counts);
    }

    const auto energy_begin = Clock::now();
    double* bars_local = static_cast<double*>(
        automix_arena_alloc(arena, (n_bars + 1) * sizeof(double)));
    if (bars_local != nullptr) {
        for (long i = 0; i < n_bars; ++i) bars_local[i] = out->bars[i] / envelopes.fps;
        energy_curves(input->pcm, input->frames, input->sample_rate, bars_local, n_bars,
            beats_per_bar, bpm, input->energy_quarter_capacity, input->energy_bar_capacity, out);
    }
    stage_ms[STAGE_ENERGY] = stage_elapsed_ms(energy_begin);

    const double frame_center = FFT_SIZE / 2.0 / input->sample_rate;
    const double window_seconds = static_cast<double>(input->frames) / input->sample_rate;
    const double audible_end = window_seconds - out->tail_silence_sec - SILENCE_BEAT_MARGIN_SECONDS;
    const double audible_start = out->head_silence_sec;
    long kept = 0;
    for (long i = 0; i < grid.n_beats; ++i) {
        const double beat_seconds = grid.beats[i] / envelopes.fps;
        if (out->tail_silence_sec > 0.0 && beat_seconds > audible_end) continue;
        if (out->head_silence_sec > 0.0 && beat_seconds < audible_start) continue;
        out->beats[kept++] = input->start_offset_seconds + beat_seconds + frame_center;
    }
    out->n_beats = kept;
    out->n_onset = 0;
    if (onset_counts != nullptr && out->onset_per_beat != nullptr && input->onset_capacity > 0) {
        const long onset_cap = std::min(input->onset_capacity, TRACK_CAPACITY);
        long kept_cursor = 0;
        for (long i = 0; i < grid.n_beats && kept_cursor < kept && out->n_onset < onset_cap; ++i) {
            const double beat_seconds = grid.beats[i] / envelopes.fps;
            if (out->tail_silence_sec > 0.0 && beat_seconds > audible_end) continue;
            if (out->head_silence_sec > 0.0 && beat_seconds < audible_start) continue;
            if (kept_cursor >= kept) break;
            out->onset_per_beat[out->n_onset++] = onset_counts[i];
            ++kept_cursor;
        }
    }
    long kept_bars = 0;
    for (long i = 0; i < n_bars; ++i) {
        const double bar_seconds = out->bars[i] / envelopes.fps;
        if (out->tail_silence_sec > 0.0 && bar_seconds > audible_end) continue;
        if (out->head_silence_sec > 0.0 && bar_seconds < audible_start) continue;
        out->bars[kept_bars++] = input->start_offset_seconds + bar_seconds + frame_center;
    }
    out->n_bars = kept_bars;
    n_bars = kept_bars;
    out->bpm = bpm;
    out->confidence = confidence_of(envelopes.full, envelopes.frames, grid, beat_lag);
    if (!std::isfinite(out->confidence) || out->confidence <= 0.0) {
        note(log_buffer, log_capacity, "the grid earned no confidence");
        return false;
    }
    return true;
}

}
