#include <jni.h>

#include <cstdlib>

#include "automix_native.h"
#include "arena.h"
#include "mixpoint_score.h"

namespace {

/*
 * The packed shape of the probe as it crosses into Kotlin: one float per
 * field, in the order AutomixNative.kt reads them back, with the status
 * code riding first so a null return can stay reserved for the two
 * argument shapes that never reach the core at all.
 */
const size_t PROBE_FLOATS = 11;

/*
 * The full analysis crosses the bridge as one flat double array: a header
 * block whose layout AutomixNative.kt mirrors slot by slot, then the beat,
 * bar, energy, phrase, vocal, onset and section curves back to back. Slot
 * one carries the header length so a mismatched build fails loudly instead
 * of reading garbage offsets.
 */
const size_t ANALYSIS_HEADER_DOUBLES = 28;

const size_t BEATS_CAPACITY = 1024;
const size_t BARS_CAPACITY = 256;
const size_t QUARTER_CAPACITY = 512;
const size_t BAR_ENERGY_CAPACITY = 256;
const size_t PHRASES_CAPACITY = 64;
const size_t VOCAL_CAPACITY = 256;
const size_t ONSET_CAPACITY = 1024;
const size_t SECTIONS_CAPACITY = 64;

}  // namespace

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_quackify_backend_player_AutomixNative_automixProbe(
    JNIEnv* env,
    jobject thiz,
    jfloatArray pcm,
    jint sample_rate,
    jdouble start_offset_seconds,
    jint flags) {
    if (pcm == nullptr) return nullptr;
    const jsize frames = env->GetArrayLength(pcm);
    if (frames <= 0 || sample_rate <= 0) return nullptr;
    if (static_cast<long>(frames) < static_cast<long>(sample_rate)) return nullptr;

    jfloat* source = env->GetFloatArrayElements(pcm, nullptr);
    if (source == nullptr) return nullptr;

    struct AutomixWindowProbe probe;
    char log_buffer[256];
    const int status = automix_analyze_window(
        source,
        frames,
        sample_rate,
        start_offset_seconds,
        static_cast<unsigned int>(flags),
        &probe,
        log_buffer,
        sizeof(log_buffer));

    env->ReleaseFloatArrayElements(pcm, source, JNI_ABORT);

    const float packed[PROBE_FLOATS] = {
        static_cast<float>(status),
        static_cast<float>(probe.frames),
        static_cast<float>(probe.sample_rate),
        static_cast<float>(probe.start_offset_seconds),
        static_cast<float>(probe.rms),
        static_cast<float>(probe.peak),
        static_cast<float>(probe.peak_db),
        static_cast<float>(probe.dominant_hz),
        static_cast<float>(probe.energy_blocks),
        static_cast<float>(probe.energy_mean),
        static_cast<float>(probe.arena_bytes),
    };
    jfloatArray answer = env->NewFloatArray(PROBE_FLOATS);
    if (answer == nullptr) return nullptr;
    env->SetFloatArrayRegion(answer, 0, PROBE_FLOATS, packed);
    return answer;
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_quackify_backend_player_AutomixNative_automixAnalyze(
    JNIEnv* env,
    jobject thiz,
    jfloatArray pcm,
    jint sample_rate,
    jdouble start_offset_seconds,
    jdouble track_duration_seconds,
    jint flags) {
    if (pcm == nullptr) return nullptr;
    const jsize frames = env->GetArrayLength(pcm);
    if (frames <= 0 || sample_rate <= 0) return nullptr;
    if (static_cast<long>(frames) < static_cast<long>(sample_rate)) return nullptr;

    jfloat* source = env->GetFloatArrayElements(pcm, nullptr);
    if (source == nullptr) return nullptr;

    double* beats = static_cast<double*>(std::malloc(BEATS_CAPACITY * sizeof(double)));
    double* bars = static_cast<double*>(std::malloc(BARS_CAPACITY * sizeof(double)));
    double* energy_quarter = static_cast<double*>(std::malloc(QUARTER_CAPACITY * sizeof(double)));
    double* energy_bar = static_cast<double*>(std::malloc(BAR_ENERGY_CAPACITY * sizeof(double)));
    double* phrases = static_cast<double*>(std::malloc(PHRASES_CAPACITY * sizeof(double)));
    double* vocal_per_bar = static_cast<double*>(std::malloc(VOCAL_CAPACITY * sizeof(double)));
    double* onset_per_beat = static_cast<double*>(std::malloc(ONSET_CAPACITY * sizeof(double)));
    double* section_starts = static_cast<double*>(std::malloc(SECTIONS_CAPACITY * sizeof(double)));
    double* section_labels = static_cast<double*>(std::malloc(SECTIONS_CAPACITY * sizeof(double)));
    jdoubleArray answer = nullptr;
    if (beats != nullptr && bars != nullptr && energy_quarter != nullptr &&
        energy_bar != nullptr && phrases != nullptr && vocal_per_bar != nullptr &&
        onset_per_beat != nullptr && section_starts != nullptr && section_labels != nullptr) {
        struct AutomixAnalysisRequest request;
        request.pcm = source;
        request.frames = frames;
        request.sample_rate = sample_rate;
        request.start_offset_seconds = start_offset_seconds;
        request.track_duration_seconds = track_duration_seconds;
        request.flags = static_cast<unsigned int>(flags);

        struct AutomixAnalysisBuffers buffers;
        buffers.beats = beats;
        buffers.beats_capacity = BEATS_CAPACITY;
        buffers.bars = bars;
        buffers.bars_capacity = BARS_CAPACITY;
        buffers.energy_quarter = energy_quarter;
        buffers.energy_quarter_capacity = QUARTER_CAPACITY;
        buffers.energy_bar = energy_bar;
        buffers.energy_bar_capacity = BAR_ENERGY_CAPACITY;
        buffers.phrases = phrases;
        buffers.phrases_capacity = PHRASES_CAPACITY;
        buffers.vocal_per_bar = vocal_per_bar;
        buffers.vocal_per_bar_capacity = VOCAL_CAPACITY;
        buffers.onset_per_beat = onset_per_beat;
        buffers.onset_per_beat_capacity = ONSET_CAPACITY;
        buffers.section_starts = section_starts;
        buffers.sections_capacity = SECTIONS_CAPACITY;
        buffers.section_labels = section_labels;
        buffers.section_labels_capacity = SECTIONS_CAPACITY;

        struct AutomixAnalysisReport report;
        char log_buffer[256] = {0};
        const int status = automix_analyze_full(
            &request,
            &buffers,
            &report,
            log_buffer,
            sizeof(log_buffer));

        const size_t body = static_cast<size_t>(report.n_beats) + report.n_bars +
            report.n_energy_quarter + report.n_energy_bar + report.n_phrases +
            report.n_vocal_bars + report.n_onset_beats + 2 * report.n_sections;
        const size_t total = ANALYSIS_HEADER_DOUBLES + body;
        answer = env->NewDoubleArray(static_cast<jsize>(total));
        if (answer != nullptr) {
            double header[ANALYSIS_HEADER_DOUBLES];
            header[0] = static_cast<double>(status);
            header[1] = static_cast<double>(ANALYSIS_HEADER_DOUBLES);
            header[2] = report.bpm;
            header[3] = report.confidence;
            header[4] = static_cast<double>(report.n_beats);
            header[5] = static_cast<double>(report.n_bars);
            header[6] = static_cast<double>(report.beats_per_bar);
            header[7] = static_cast<double>(report.n_energy_quarter);
            header[8] = static_cast<double>(report.n_energy_bar);
            header[9] = report.head_silence_sec;
            header[10] = report.tail_silence_sec;
            header[11] = report.stage_ms[0] + report.stage_ms[1] + report.stage_ms[2] +
                report.stage_ms[3] + report.stage_ms[4] + report.stage_ms[5] +
                report.stage_ms[6] + report.stage_ms[7] + report.stage_ms[8] +
                report.stage_ms[9] + report.stage_ms[10];
            header[12] = report.stage_ms[0];
            header[13] = report.stage_ms[1];
            header[14] = report.stage_ms[2] + report.stage_ms[3];
            header[15] = report.stage_ms[4] + report.stage_ms[5];
            header[16] = static_cast<double>(report.key_index);
            header[17] = report.key_confidence;
            header[18] = static_cast<double>(report.n_phrases);
            header[19] = static_cast<double>(report.n_vocal_bars);
            header[20] = static_cast<double>(report.n_onset_beats);
            header[21] = static_cast<double>(report.n_sections);
            header[22] = report.lufs;
            header[23] = report.true_peak_db;
            header[24] = report.stage_ms[7];
            header[25] = report.stage_ms[8];
            header[26] = report.stage_ms[9];
            header[27] = report.stage_ms[10];
            env->SetDoubleArrayRegion(answer, 0, ANALYSIS_HEADER_DOUBLES, header);
            size_t cursor = ANALYSIS_HEADER_DOUBLES;
            env->SetDoubleArrayRegion(answer, static_cast<jsize>(cursor),
                static_cast<jsize>(report.n_beats), beats);
            cursor += static_cast<size_t>(report.n_beats);
            env->SetDoubleArrayRegion(answer, static_cast<jsize>(cursor),
                static_cast<jsize>(report.n_bars), bars);
            cursor += static_cast<size_t>(report.n_bars);
            env->SetDoubleArrayRegion(answer, static_cast<jsize>(cursor),
                static_cast<jsize>(report.n_energy_quarter), energy_quarter);
            cursor += static_cast<size_t>(report.n_energy_quarter);
            env->SetDoubleArrayRegion(answer, static_cast<jsize>(cursor),
                static_cast<jsize>(report.n_energy_bar), energy_bar);
            cursor += static_cast<size_t>(report.n_energy_bar);
            env->SetDoubleArrayRegion(answer, static_cast<jsize>(cursor),
                static_cast<jsize>(report.n_phrases), phrases);
            cursor += static_cast<size_t>(report.n_phrases);
            env->SetDoubleArrayRegion(answer, static_cast<jsize>(cursor),
                static_cast<jsize>(report.n_vocal_bars), vocal_per_bar);
            cursor += static_cast<size_t>(report.n_vocal_bars);
            env->SetDoubleArrayRegion(answer, static_cast<jsize>(cursor),
                static_cast<jsize>(report.n_onset_beats), onset_per_beat);
            cursor += static_cast<size_t>(report.n_onset_beats);
            env->SetDoubleArrayRegion(answer, static_cast<jsize>(cursor),
                static_cast<jsize>(report.n_sections), section_starts);
            cursor += static_cast<size_t>(report.n_sections);
            env->SetDoubleArrayRegion(answer, static_cast<jsize>(cursor),
                static_cast<jsize>(report.n_sections), section_labels);
        }
    }
    std::free(beats);
    std::free(bars);
    std::free(energy_quarter);
    std::free(energy_bar);
    std::free(phrases);
    std::free(vocal_per_bar);
    std::free(onset_per_beat);
    std::free(section_starts);
    std::free(section_labels);
    env->ReleaseFloatArrayElements(pcm, source, JNI_ABORT);
    return answer;
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_quackify_backend_player_AutomixNative_automixPickPoints(
    JNIEnv* env,
    jobject thiz,
    jdoubleArray out_packed,
    jdoubleArray in_packed,
    jdouble out_duration_seconds,
    jdouble in_duration_seconds,
    jdouble fade_span_seconds,
    jdouble out_silence_seconds,
    jdouble in_silence_seconds) {
    if (out_packed == nullptr || in_packed == nullptr) return nullptr;
    const jsize out_len = env->GetArrayLength(out_packed);
    const jsize in_len = env->GetArrayLength(in_packed);
    if (out_len < static_cast<jsize>(AMX_PACKED_HEADER) ||
        in_len < static_cast<jsize>(AMX_PACKED_HEADER)) {
        return nullptr;
    }
    jdouble* out_elems = env->GetDoubleArrayElements(out_packed, nullptr);
    jdouble* in_elems = env->GetDoubleArrayElements(in_packed, nullptr);
    jdoubleArray answer = nullptr;
    if (out_elems != nullptr && in_elems != nullptr) {
        struct AutomixPointRequest request;
        request.out_packed = out_elems;
        request.out_packed_len = out_len;
        request.in_packed = in_elems;
        request.in_packed_len = in_len;
        request.out_duration_sec = out_duration_seconds;
        request.in_duration_sec = in_duration_seconds;
        request.fade_span_sec = fade_span_seconds;
        request.out_silence_sec = out_silence_seconds;
        request.in_silence_sec = in_silence_seconds;
        struct AutomixPointPlan plan;
        char log_buffer[256] = {0};
        automix_pick_points(&request, &plan, log_buffer, sizeof(log_buffer));
        const double packed[4] = {
            static_cast<double>(plan.status),
            plan.out_point_sec,
            plan.in_point_sec,
            plan.score,
        };
        answer = env->NewDoubleArray(4);
        if (answer != nullptr) {
            env->SetDoubleArrayRegion(answer, 0, 4, packed);
        }
    }
    if (out_elems != nullptr) {
        env->ReleaseDoubleArrayElements(out_packed, out_elems, JNI_ABORT);
    }
    if (in_elems != nullptr) {
        env->ReleaseDoubleArrayElements(in_packed, in_elems, JNI_ABORT);
    }
    return answer;
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_quackify_backend_player_AutomixNative_automixSilence(
    JNIEnv* env,
    jobject thiz,
    jfloatArray pcm,
    jint sample_rate,
    jdouble window_start_seconds,
    jdouble track_duration_seconds) {
    if (pcm == nullptr) return nullptr;
    const jsize frames = env->GetArrayLength(pcm);
    if (frames <= 0 || sample_rate <= 0) return nullptr;

    jfloat* source = env->GetFloatArrayElements(pcm, nullptr);
    if (source == nullptr) return nullptr;

    double head_silence = 0.0;
    double tail_silence = 0.0;
    char log_buffer[256] = {0};
    const int status = automix_measure_silence(
        source,
        frames,
        sample_rate,
        window_start_seconds,
        track_duration_seconds,
        &head_silence,
        &tail_silence,
        log_buffer,
        sizeof(log_buffer));
    env->ReleaseFloatArrayElements(pcm, source, JNI_ABORT);

    const double packed[3] = {
        static_cast<double>(status),
        head_silence,
        tail_silence,
    };
    jdoubleArray answer = env->NewDoubleArray(3);
    if (answer == nullptr) return nullptr;
    env->SetDoubleArrayRegion(answer, 0, 3, packed);
    return answer;
}
