#ifndef AUTOMIX_SECTIONS_ENGINE_H
#define AUTOMIX_SECTIONS_ENGINE_H

#include <stddef.h>

namespace automix {

enum SectionLabel {
    SECTION_INTRO = 0,
    SECTION_BUILD = 1,
    SECTION_DROP = 2,
    SECTION_BREAKDOWN = 3,
    SECTION_VERSE = 4,
    SECTION_OUTRO = 5,
    SECTION_LABEL_COUNT = 6,
};

const long SECTIONS_MAX_BARS = 128;
const long SECTIONS_MAX_SECTIONS = 64;
const long SECTIONS_MAX_PHRASES = 64;
const long SECTIONS_KERNEL_BARS = 8;
const double SECTIONS_MIN_BOUNDARY_GAP_BARS = 4.0;
const double SECTIONS_NOVELTY_SIGMA = 3.0;
const double SECTIONS_ENERGY_STEP_DB = 1.5;
const double SECTIONS_FEATURE_SCALE = 1.0;
const double PHRASE_ENERGY_STEP_DB = 1.5;
const long PHRASE_BARS = 8;

struct SectionsResult {
    double* section_starts;
    long n_sections;
    double* section_labels;
    double* phrases;
    long n_phrases;
};

size_t sections_stage_arena_bytes(long n_bars);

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
    struct SectionsResult* out);

}

#endif
