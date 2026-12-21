#include "mixpoint_score.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>

#include "sections_engine.h"
#include "tonal_engine.h"

namespace {

struct PackedWindow {
    const double* beats;
    long n_beats;
    const double* bars;
    long n_bars;
    const double* energy_bar;
    long n_energy_bars;
    const double* phrases;
    long n_phrases;
    const double* vocal;
    long n_vocal_bars;
    const double* onset;
    long n_onset;
    const double* section_starts;
    const double* section_labels;
    long n_sections;
    int key_index;
};

bool parse_packed(const double* packed, long packed_len, struct PackedWindow* out) {
    if (packed == nullptr || packed_len < static_cast<long>(AMX_PACKED_HEADER)) return false;
    if (static_cast<long>(packed[AMX_PACK_SLOT_HEADER_LEN]) != static_cast<long>(AMX_PACKED_HEADER)) {
        return false;
    }
    const long n_beats = static_cast<long>(packed[AMX_PACK_SLOT_N_BEATS]);
    const long n_bars = static_cast<long>(packed[AMX_PACK_SLOT_N_BARS]);
    const long n_energy_quarter = static_cast<long>(packed[7]);
    const long n_energy_bar = static_cast<long>(packed[8]);
    const long n_phrases = static_cast<long>(packed[AMX_PACK_SLOT_N_PHRASES]);
    const long n_vocal = static_cast<long>(packed[AMX_PACK_SLOT_N_VOCAL]);
    const long n_onset = static_cast<long>(packed[AMX_PACK_SLOT_N_ONSET]);
    const long n_sections = static_cast<long>(packed[AMX_PACK_SLOT_N_SECTIONS]);
    // A corrupt or stale cached entry can carry negative counts: they would
    // shrink the body check below and walk the cursor backwards. Refuse.
    if (n_beats < 0 || n_bars < 0 || n_energy_quarter < 0 || n_energy_bar < 0 ||
        n_phrases < 0 || n_vocal < 0 || n_onset < 0 || n_sections < 0) {
        return false;
    }
    long cursor = static_cast<long>(AMX_PACKED_HEADER);
    const long body = n_beats + n_bars + n_energy_quarter + n_energy_bar + n_phrases +
        n_vocal + n_onset + 2 * n_sections;
    if (packed_len < cursor + body) return false;
    out->beats = packed + cursor;
    out->n_beats = n_beats;
    cursor += n_beats;
    out->bars = packed + cursor;
    out->n_bars = n_bars;
    cursor += n_bars;
    cursor += n_energy_quarter;
    out->energy_bar = packed + cursor;
    out->n_energy_bars = n_energy_bar;
    cursor += n_energy_bar;
    out->phrases = packed + cursor;
    out->n_phrases = n_phrases;
    cursor += n_phrases;
    out->vocal = packed + cursor;
    out->n_vocal_bars = n_vocal;
    cursor += n_vocal;
    out->onset = packed + cursor;
    out->n_onset = n_onset;
    cursor += n_onset;
    out->section_starts = packed + cursor;
    cursor += n_sections;
    out->section_labels = packed + cursor;
    out->n_sections = n_sections;
    out->key_index = static_cast<int>(packed[AMX_PACK_SLOT_KEY]);
    return true;
}

double paired_mean(const double* keys, const double* values, long count, double from, double to) {
    if (keys == nullptr || values == nullptr || count <= 0) return -1e30;
    double sum = 0.0;
    long counted = 0;
    for (long i = 0; i < count; ++i) {
        if (keys[i] < from || keys[i] >= to) continue;
        sum += values[i];
        ++counted;
    }
    return counted > 0 ? sum / counted : -1e30;
}

double energy_between(const double* bars, const double* energy, long n_bars, double from, double to) {
    if (n_bars <= 0 || energy == nullptr) return -60.0;
    double sum = 0.0;
    long counted = 0;
    for (long i = 0; i < n_bars; ++i) {
        if (bars[i] < from || bars[i] >= to) continue;
        sum += energy[i];
        ++counted;
    }
    return counted > 0 ? sum / counted : -60.0;
}

double mean_or(const double* keys, const double* values, long count, double from, double to, double fallback) {
    const double mean = paired_mean(keys, values, count, from, to);
    return mean <= -1e29 ? fallback : mean;
}

bool near_any(const double* values, long count, double t, double tolerance) {
    for (long i = 0; i < count; ++i) {
        if (std::fabs(values[i] - t) <= tolerance) return true;
    }
    return false;
}

long section_at(const struct PackedWindow& window, double t) {
    for (long i = 0; i < window.n_sections; ++i) {
        const double start = window.section_starts[i];
        const double next = i + 1 < window.n_sections ? window.section_starts[i + 1] : 1e30;
        if (t >= start && t < next) return i;
    }
    return -1;
}

// Energy role of a section label: drop is the high-energy class, breakdown and
// outro the low one, everything else rides in the middle. Aligned pairs share
// a role so a drop hands over to a drop-shaped start rather than into a dip.
int section_role(double label) {
    const int value = static_cast<int>(label);
    if (value == automix::SECTION_DROP) return 2;
    if (value == automix::SECTION_BREAKDOWN || value == automix::SECTION_OUTRO) return 0;
    return 1;
}

double camelot_term(int key_out, int key_in) {
    if (key_out < 0 || key_in < 0) return 0.0;
    if (key_out == key_in) return 1.0;
    if ((key_out % 12) == (key_in % 12)) return 1.0;
    const int distance = automix::camelot_distance(key_out, key_in);
    if (distance == 0) return 1.0;
    if (distance == 1) return 0.5;
    return 0.0;
}

double clamp01(double value) {
    return value < 0.0 ? 0.0 : (value > 1.0 ? 1.0 : value);
}

}  // namespace

extern "C" int automix_pick_points(
    const struct AutomixPointRequest* request,
    struct AutomixPointPlan* out,
    char* log_buffer,
    size_t log_capacity) {
    if (out == nullptr) return AMX_POINTS_DECLINED;
    std::memset(out, 0, sizeof(*out));
    out->status = AMX_POINTS_DECLINED;
    if (request == nullptr || request->out_packed == nullptr || request->in_packed == nullptr) {
        if (log_buffer != nullptr && log_capacity > 0) {
            std::snprintf(log_buffer, log_capacity, "the picker needs both packed windows");
        }
        return AMX_POINTS_DECLINED;
    }
    struct PackedWindow out_window;
    struct PackedWindow in_window;
    if (!parse_packed(request->out_packed, request->out_packed_len, &out_window) ||
        !parse_packed(request->in_packed, request->in_packed_len, &in_window)) {
        if (log_buffer != nullptr && log_capacity > 0) {
            std::snprintf(log_buffer, log_capacity, "the packed layout was not recognised");
        }
        return AMX_POINTS_DECLINED;
    }

    const double span = request->fade_span_sec;
    const double out_end = request->out_duration_sec;
    const double out_from = std::max(0.0, out_end - span - 4.0);
    const double out_to = std::max(0.0, out_end - 1.0);
    const double in_from = request->in_silence_sec;
    const double in_to = request->in_silence_sec +
        automix::IN_POINT_WINDOW_BARS * 2.0;

    double out_candidates[128];
    long n_out_candidates = 0;
    auto add_out = [&](double t) {
        if (t < out_from || t > out_to) return;
        if (n_out_candidates >= 128) return;
        for (long i = 0; i < n_out_candidates; ++i) {
            if (std::fabs(out_candidates[i] - t) < 0.05) return;
        }
        out_candidates[n_out_candidates++] = t;
    };
    for (long i = 0; i < out_window.n_phrases; ++i) add_out(out_window.phrases[i]);
    for (long i = 0; i < out_window.n_sections; ++i) add_out(out_window.section_starts[i]);
    for (long i = 0; i < out_window.n_bars; ++i) add_out(out_window.bars[i]);

    double in_candidates[64];
    long n_in_candidates = 0;
    auto add_in = [&](double t) {
        if (t < in_from || t > in_to) return;
        if (n_in_candidates >= 64) return;
        for (long i = 0; i < n_in_candidates; ++i) {
            if (std::fabs(in_candidates[i] - t) < 0.05) return;
        }
        in_candidates[n_in_candidates++] = t;
    };
    for (long i = 0; i < in_window.n_sections; ++i) add_in(in_window.section_starts[i]);
    for (long i = 0; i < in_window.n_bars; ++i) add_in(in_window.bars[i]);

    if (n_out_candidates == 0 || n_in_candidates == 0) {
        if (log_buffer != nullptr && log_capacity > 0) {
            std::snprintf(log_buffer, log_capacity, "no boundary candidates inside the blend window");
        }
        return AMX_POINTS_DECLINED;
    }

    double best_score = -1e30;
    double best_phrase_word = -1.0;
    double best_out = 0.0;
    double best_in = 0.0;
    bool found = false;
    for (long o = 0; o < n_out_candidates; ++o) {
        const double out_point = out_candidates[o];
        const bool out_on_phrase = near_any(out_window.phrases, out_window.n_phrases,
            out_point, automix::POINT_TIME_TOLERANCE_SEC);
        const bool out_on_section = near_any(out_window.section_starts, out_window.n_sections,
            out_point, automix::POINT_TIME_TOLERANCE_SEC);
        const double out_local_energy = energy_between(out_window.bars, out_window.energy_bar,
            out_window.n_energy_bars, out_point, out_point + span);
        const double out_local_vocal = mean_or(out_window.bars, out_window.vocal,
            out_window.n_vocal_bars, out_point, out_point + span, 0.0);
        double phrase_word = 0.0;
        for (long p = 0; p < out_window.n_phrases; ++p) {
            if (std::fabs(out_window.phrases[p] - out_point) <= automix::POINT_TIME_TOLERANCE_SEC) {
                long earlier = 0;
                for (long q = 0; q < out_window.n_phrases; ++q) {
                    if (out_window.phrases[q] < out_window.phrases[p] - 0.05) ++earlier;
                }
                const double word = earlier == 0 ? 32.0 : (earlier % 4 == 0 ? 32.0 : (earlier % 2 == 0 ? 16.0 : 8.0));
                phrase_word = std::max(phrase_word, word);
            }
        }
        for (long i = 0; i < n_in_candidates; ++i) {
            const double in_point = in_candidates[i];
            const bool in_on_section = near_any(in_window.section_starts, in_window.n_sections,
                in_point, automix::POINT_TIME_TOLERANCE_SEC);
            const long in_section = section_at(in_window, in_point);
            const bool in_drop = in_section >= 0 &&
                static_cast<int>(in_window.section_labels[in_section]) == automix::SECTION_DROP;
            const double in_local_energy = energy_between(in_window.bars, in_window.energy_bar,
                in_window.n_energy_bars, in_point, in_point + span);
            const double in_local_vocal = mean_or(in_window.bars, in_window.vocal,
                in_window.n_vocal_bars, in_point, in_point + span, 0.0);
            const double in_local_onset = mean_or(in_window.beats, in_window.onset,
                in_window.n_onset, in_point, in_point + span, 0.0);

            bool section_aligned = false;
            if (out_on_section && in_on_section && in_section >= 0) {
                const long out_section = section_at(out_window, out_point);
                if (out_section >= 0) {
                    section_aligned = section_role(out_window.section_labels[out_section]) ==
                        section_role(in_window.section_labels[in_section]);
                }
            }

            const double phrase = out_on_phrase ? 1.0 : 0.0;
            const double align = section_aligned ? 1.0 : 0.0;
            const double camelot = camelot_term(out_window.key_index, in_window.key_index);
            const double energy_match = 1.0 - std::min(1.0,
                std::fabs(out_local_energy - in_local_energy) / automix::ENERGY_MATCH_RANGE_DB);
            const double vocal_overlap = std::min(out_local_vocal, in_local_vocal);
            const double drop = in_drop ? 1.0 : 0.0;

            double score = automix::W_PHRASE * phrase +
                automix::W_SECTION_ALIGN * align +
                automix::W_CAMELOT * camelot +
                automix::W_ENERGY_MATCH * energy_match -
                automix::W_VOCAL_OVERLAP * vocal_overlap -
                automix::W_IN_DROP * drop -
                automix::W_ONSET_DENSITY * in_local_onset;
            score = clamp01(score);

            if (!found || score > best_score + 1e-9 ||
                (std::fabs(score - best_score) <= 1e-9 && phrase_word > best_phrase_word)) {
                found = true;
                best_score = score;
                best_phrase_word = phrase_word;
                best_out = out_point;
                best_in = in_point;
            }
        }
    }

    if (!found) {
        if (log_buffer != nullptr && log_capacity > 0) {
            std::snprintf(log_buffer, log_capacity, "no pair survived the scoring pass");
        }
        return AMX_POINTS_DECLINED;
    }
    out->status = AMX_POINTS_OK;
    out->out_point_sec = best_out;
    out->in_point_sec = best_in;
    out->score = best_score;
    return AMX_POINTS_OK;
}
