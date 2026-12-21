#ifndef AUTOMIX_MIXPOINT_SCORE_H
#define AUTOMIX_MIXPOINT_SCORE_H

#include <stddef.h>

#ifdef __cplusplus
extern "C" {
#endif

/*
 * The packed layout of a window analysis as it crossed the bridge in
 * automixAnalyze, shared by the JNI packer and the mix-point picker so the
 * two never drift apart. Header slots first, then the curve arrays back to
 * back.
 */
const size_t AMX_PACKED_HEADER = 28;
const size_t AMX_PACK_SLOT_STATUS = 0;
const size_t AMX_PACK_SLOT_HEADER_LEN = 1;
const size_t AMX_PACK_SLOT_N_BEATS = 4;
const size_t AMX_PACK_SLOT_N_BARS = 5;
const size_t AMX_PACK_SLOT_KEY = 16;
const size_t AMX_PACK_SLOT_N_PHRASES = 18;
const size_t AMX_PACK_SLOT_N_VOCAL = 19;
const size_t AMX_PACK_SLOT_N_ONSET = 20;
const size_t AMX_PACK_SLOT_N_SECTIONS = 21;

enum MixPointStatus {
    AMX_POINTS_OK = 0,
    AMX_POINTS_DECLINED = 1,
};

struct AutomixPointRequest {
    const double* out_packed;
    long out_packed_len;
    const double* in_packed;
    long in_packed_len;
    double out_duration_sec;
    double in_duration_sec;
    double fade_span_sec;
    double out_silence_sec;
    double in_silence_sec;
};

struct AutomixPointPlan {
    int status;
    double out_point_sec;
    double in_point_sec;
    double score;
};

#ifdef __cplusplus
}
#endif

#ifdef __cplusplus

namespace automix {

const double W_PHRASE = 0.30;
const double W_SECTION_ALIGN = 0.15;
const double W_CAMELOT = 0.10;
const double W_ENERGY_MATCH = 0.10;
const double W_VOCAL_OVERLAP = 0.20;
const double W_IN_DROP = 0.15;
const double W_ONSET_DENSITY = 0.10;
const double ENERGY_MATCH_RANGE_DB = 6.0;
const double POINT_TIME_TOLERANCE_SEC = 0.15;
const double IN_POINT_WINDOW_BARS = 4.0;

}

extern "C" int automix_pick_points(
    const struct AutomixPointRequest* request,
    struct AutomixPointPlan* out,
    char* log_buffer,
    size_t log_capacity);

#endif

#endif
