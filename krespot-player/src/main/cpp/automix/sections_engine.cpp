#include "sections_engine.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>

#include "arena.h"

namespace automix {

namespace {

double clamp01(double value) {
    return value < 0.0 ? 0.0 : (value > 1.0 ? 1.0 : value);
}

double mean_of(const double* values, long from, long to) {
    if (to <= from) return 0.0;
    double sum = 0.0;
    for (long i = from; i < to; ++i) sum += values[i];
    return sum / static_cast<double>(to - from);
}

double std_of(const double* values, long count, double mean) {
    if (count <= 1) return 0.0;
    double sum = 0.0;
    for (long i = 0; i < count; ++i) {
        const double delta = values[i] - mean;
        sum += delta * delta;
    }
    return std::sqrt(sum / static_cast<double>(count - 1));
}

double similarity_of(const double* a, const double* b, int dims, double scale) {
    double distance = 0.0;
    for (int d = 0; d < dims; ++d) {
        const double delta = a[d] - b[d];
        distance += delta * delta;
    }
    return 1.0 / (1.0 + std::sqrt(distance) / scale);
}

}  // namespace

size_t sections_stage_arena_bytes(long n_bars) {
    const long bars = std::min(n_bars, SECTIONS_MAX_BARS);
    size_t bytes = 0;
    bytes += static_cast<size_t>(bars) * 3 * sizeof(double);
    bytes += static_cast<size_t>(bars) * static_cast<size_t>(bars) * sizeof(double);
    bytes += static_cast<size_t>(bars) * sizeof(double);
    bytes += static_cast<size_t>(bars) * 2 * sizeof(double);
    bytes += 32 * 1024;
    return bytes;
}

bool run_sections(
    const double* bar_local_seconds,
    long n_bars,
    const double* energy_bar_db,
    long n_energy_bars,
    const double* vocal_per_bar,
    long n_vocal_bars,
    double timeline_offset_seconds,
    long sections_capacity,
    long phrases_capacity,
    struct SectionsResult* out) {
    out->n_sections = 0;
    out->n_phrases = 0;
    if (n_bars < SECTIONS_MIN_BOUNDARY_GAP_BARS * 2 + 2 ||
        energy_bar_db == nullptr || bar_local_seconds == nullptr) {
        return false;
    }
    const long bars = std::min(n_bars, SECTIONS_MAX_BARS);
    const long energies = std::min(n_energy_bars, bars);
    if (energies < SECTIONS_MIN_BOUNDARY_GAP_BARS * 2 + 2) return false;

    struct AutomixArena* arena = automix_arena_create(sections_stage_arena_bytes(bars));
    if (arena == nullptr) return false;

    double* energy = static_cast<double*>(automix_arena_alloc(arena, static_cast<size_t>(bars) * sizeof(double)));
    double* energy_z = static_cast<double*>(automix_arena_alloc(arena, static_cast<size_t>(bars) * sizeof(double)));
    double* vocal = static_cast<double*>(automix_arena_alloc(arena, static_cast<size_t>(bars) * sizeof(double)));
    double* features = static_cast<double*>(automix_arena_alloc(arena, static_cast<size_t>(bars) * 3 * sizeof(double)));
    double* ssm = static_cast<double*>(automix_arena_alloc(arena,
        static_cast<size_t>(bars) * static_cast<size_t>(bars) * sizeof(double)));
    double* novelty = static_cast<double*>(automix_arena_alloc(arena, static_cast<size_t>(bars) * sizeof(double)));
    long* boundaries = static_cast<long*>(automix_arena_alloc(arena, static_cast<size_t>(bars) * sizeof(long)));
    if (energy == nullptr || energy_z == nullptr || vocal == nullptr || features == nullptr ||
        ssm == nullptr || novelty == nullptr || boundaries == nullptr) {
        automix_arena_destroy(arena);
        return false;
    }
    std::memcpy(energy, energy_bar_db, static_cast<size_t>(energies) * sizeof(double));
    for (long i = energies; i < bars; ++i) energy[i] = energy[energies - 1];
    for (long i = 0; i < bars; ++i) {
        vocal[i] = (i < n_vocal_bars && vocal_per_bar != nullptr) ? vocal_per_bar[i] : 0.5;
    }

    const double energy_mean = mean_of(energy, 0, bars);
    const double energy_std = std_of(energy, bars, energy_mean);
    for (long i = 0; i < bars; ++i) {
        energy_z[i] = energy_std > 1e-9 ? (energy[i] - energy_mean) / energy_std : 0.0;
    }

    for (long i = 0; i < bars; ++i) {
        features[i * 3 + 0] = energy_z[i];
        features[i * 3 + 1] = vocal[i] - 0.5;
        features[i * 3 + 2] = 0.0;
    }

    for (long i = 0; i < bars; ++i) {
        ssm[i * bars + i] = 1.0;
        for (long j = i + 1; j < bars; ++j) {
            const double similarity = similarity_of(&features[i * 3], &features[j * 3], 3, SECTIONS_FEATURE_SCALE);
            ssm[i * bars + j] = similarity;
            ssm[j * bars + i] = similarity;
        }
    }

    const long half = SECTIONS_KERNEL_BARS / 2;
    for (long t = half; t <= bars - half; ++t) {
        double cross_sum = 0.0;
        for (long i = -half; i < half; ++i) {
            for (long j = -half; j < half; ++j) {
                const double sign = (i < 0) != (j < 0) ? -1.0 : 1.0;
                const double tap = std::exp(
                    -(static_cast<double>(i * i + j * j)) / (2.0 * SECTIONS_NOVELTY_SIGMA * SECTIONS_NOVELTY_SIGMA));
                cross_sum += sign * tap * ssm[(t + i) * bars + (t + j)];
            }
        }
        novelty[t] = cross_sum;
    }
    for (long t = 0; t < bars; ++t) {
        if (t < half || t > bars - half) novelty[t] = 0.0;
    }

    double novelty_mean = mean_of(novelty, half, bars - half);
    double novelty_std = std_of(novelty + half, bars - 2 * half, novelty_mean);
    const double threshold = novelty_mean + 0.5 * novelty_std;

    // Candidates arrive from two detectors: novelty peaks of the checkerboard
    // curve that also carry a real energy step, and direct larger energy
    // change-points on their own. The union keeps quiet boundaries the
    // adaptive novelty threshold would submerge while uniform windows that
    // merely change timbre stay section-free.
    long n_boundaries = 0;
    long last_boundary = -static_cast<long>(SECTIONS_MIN_BOUNDARY_GAP_BARS);
    for (long t = half; t <= bars - half; ++t) {
        const bool peak = novelty[t] > novelty[t - 1] && novelty[t] >= novelty[t + 1] &&
            novelty[t] > threshold;
        const double before = mean_of(energy, std::max(0L, t - 2), t);
        const double after = mean_of(energy, t, std::min(bars, t + 2));
        const double step = std::fabs(after - before);
        const bool energy_step = step >= 3.0;
        if (!energy_step && !(peak && step >= SECTIONS_ENERGY_STEP_DB)) continue;
        if (t - last_boundary < static_cast<long>(SECTIONS_MIN_BOUNDARY_GAP_BARS)) continue;
        boundaries[n_boundaries++] = t;
        last_boundary = t;
    }
    if (n_boundaries == 0) {
        automix_arena_destroy(arena);
        return false;
    }

    long segment_start[SECTIONS_MAX_SECTIONS];
    segment_start[0] = 0;
    long n_segments = 1;
    for (long i = 0; i < n_boundaries && n_segments < SECTIONS_MAX_SECTIONS; ++i) {
        segment_start[n_segments++] = boundaries[i];
    }

    double segment_energy[SECTIONS_MAX_SECTIONS];
    for (long s = 0; s < n_segments; ++s) {
        const long to = s + 1 < n_segments ? segment_start[s + 1] : bars;
        segment_energy[s] = mean_of(energy, segment_start[s], to);
    }
    long drop_segment = 0;
    long breakdown_segment = -1;
    for (long s = 0; s < n_segments; ++s) {
        if (segment_energy[s] > segment_energy[drop_segment]) drop_segment = s;
    }
    for (long s = 0; s < n_segments; ++s) {
        if (s == 0 || s == n_segments - 1) continue;
        if (breakdown_segment < 0 || segment_energy[s] < segment_energy[breakdown_segment]) {
            breakdown_segment = s;
        }
    }

    long labels[SECTIONS_MAX_SECTIONS];
    for (long s = 0; s < n_segments; ++s) labels[s] = SECTION_VERSE;
    labels[drop_segment] = SECTION_DROP;
    if (breakdown_segment > 0 && breakdown_segment < n_segments - 1 && breakdown_segment != drop_segment) {
        labels[breakdown_segment] = SECTION_BREAKDOWN;
    }
    if (labels[0] == SECTION_VERSE && segment_energy[0] < segment_energy[drop_segment]) {
        labels[0] = SECTION_INTRO;
    }
    if (labels[n_segments - 1] == SECTION_VERSE &&
        segment_energy[n_segments - 1] < segment_energy[drop_segment] &&
        segment_energy[n_segments - 1] < mean_of(segment_energy, 0, n_segments)) {
        labels[n_segments - 1] = SECTION_OUTRO;
    }
    for (long s = 0; s < n_segments; ++s) {
        if (labels[s] != SECTION_VERSE) continue;
        if (s + 1 < n_segments && labels[s + 1] == SECTION_DROP &&
            segment_energy[s] < segment_energy[s + 1]) {
            labels[s] = SECTION_BUILD;
        }
    }

    // The caller's arrays are the real ceiling: writes truncate to the
    // capacities handed in, never past them and never past the engine's own.
    const long section_cap = std::max(0L, std::min(SECTIONS_MAX_SECTIONS, sections_capacity));
    const long phrase_cap = std::max(0L, std::min(SECTIONS_MAX_PHRASES, phrases_capacity));
    long written = 0;
    for (long s = 0; s < n_segments && written < section_cap; ++s) {
        out->section_starts[written] = timeline_offset_seconds + bar_local_seconds[segment_start[s]];
        out->section_labels[written] = static_cast<double>(labels[s]);
        ++written;
    }
    out->n_sections = written;

    long written_phrases = 0;
    for (long multiple = PHRASE_BARS; multiple < bars && written_phrases < phrase_cap; multiple += PHRASE_BARS) {
        const double before = mean_of(energy, std::max(0L, multiple - PHRASE_BARS), multiple);
        const double after = mean_of(energy, multiple, std::min(bars, multiple + PHRASE_BARS));
        const bool strong_slot = (multiple / PHRASE_BARS) % 2 == 0;
        if (!strong_slot && std::fabs(after - before) < PHRASE_ENERGY_STEP_DB) continue;
        out->phrases[written_phrases++] = timeline_offset_seconds + bar_local_seconds[multiple];
    }
    out->n_phrases = written_phrases;

    automix_arena_destroy(arena);
    return true;
}

}
