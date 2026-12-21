#include "automix_native.h"

#include <chrono>
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <limits>

#include "arena.h"
#include "beat_engine.h"
#include "neon_kernels.h"
#include "sections_engine.h"
#include "tonal_engine.h"
#include "vocal_engine.h"
#include "kissfft/kiss_fft.h"
#include "kissfft/kiss_fftr.h"

extern "C" {
#include "../loudness/loudness_native.h"
}

namespace {

const size_t FFT_SIZE = 1024;
const size_t ENERGY_BLOCK = 96;
const double NOT_MEASURED = std::numeric_limits<double>::quiet_NaN();

void report(char* log_buffer, size_t log_capacity, const char* message) {
    if (log_buffer == nullptr || log_capacity == 0 || message == nullptr) return;
    std::snprintf(log_buffer, log_capacity, "%s", message);
}

void note_stage(char* log_buffer, size_t log_capacity, const char* stage, const char* reason) {
    if (log_buffer == nullptr || log_capacity == 0) return;
    std::snprintf(log_buffer, log_capacity, "%s: %s", stage, reason);
}

float peak_of(const float* pcm, long frames) {
    float peak = 0.0f;
    for (long frame = 0; frame < frames; ++frame) {
        const float magnitude = pcm[frame] < 0.0f ? -pcm[frame] : pcm[frame];
        if (magnitude > peak) peak = magnitude;
    }
    return peak;
}

}  // namespace

extern "C" int automix_analyze_window(
    const float* pcm,
    long frames,
    int sample_rate,
    double start_offset_seconds,
    unsigned int flags,
    struct AutomixWindowProbe* out,
    char* log_buffer,
    size_t log_capacity) {
    if (out == nullptr) {
        report(log_buffer, log_capacity, "the probe destination is null");
        return AMX_ERR_NULL;
    }
    std::memset(out, 0, sizeof(*out));
    if (pcm == nullptr) {
        report(log_buffer, log_capacity, "the pcm window is null");
        return AMX_ERR_NULL;
    }
    if (sample_rate <= 0) {
        report(log_buffer, log_capacity, "the sample rate must be positive");
        return AMX_ERR_RATE;
    }
    if (frames < static_cast<long>(sample_rate)) {
        report(log_buffer, log_capacity, "the window is shorter than one second");
        return AMX_ERR_FRAMES;
    }
    if (flags != 0u) {
        report(log_buffer, log_capacity, "the flags field is reserved and must be zero");
        return AMX_ERR_ARGUMENT;
    }

    const size_t energy_blocks = static_cast<size_t>(frames) / ENERGY_BLOCK;
    const size_t fft_samples = static_cast<size_t>(frames) < FFT_SIZE
        ? static_cast<size_t>(frames)
        : FFT_SIZE;
    if ((fft_samples & (fft_samples - 1)) != 0) {
        report(log_buffer, log_capacity, "the fft stretch is not a power of two");
        return AMX_ERR_FRAMES;
    }

    size_t arena_bytes = static_cast<size_t>(frames) * sizeof(float);
    arena_bytes += (energy_blocks + 1) * sizeof(double);
    arena_bytes += fft_samples * sizeof(float);
    arena_bytes += (fft_samples / 2 + 1) * sizeof(kiss_fft_cpx);
    struct AutomixArena* arena = automix_arena_create(arena_bytes);
    if (arena == nullptr) {
        report(log_buffer, log_capacity, "the arena could not be carved");
        return AMX_ERR_OOM;
    }

    double* energies = static_cast<double*>(automix_arena_alloc(arena, (energy_blocks + 1) * sizeof(double)));
    float* fft_in = static_cast<float*>(automix_arena_alloc(arena, fft_samples * sizeof(float)));
    kiss_fft_cpx* fft_out = static_cast<kiss_fft_cpx*>(
        automix_arena_alloc(arena, (fft_samples / 2 + 1) * sizeof(kiss_fft_cpx)));
    int status = AMX_OK;
    if (energies == nullptr || fft_in == nullptr || fft_out == nullptr) {
        report(log_buffer, log_capacity, "the arena ran short of slabs");
        status = AMX_ERR_OOM;
    }

    if (status == AMX_OK) {
        kiss_fftr_cfg fft = kiss_fftr_alloc(static_cast<int>(fft_samples), 0, nullptr, nullptr);
        if (fft == nullptr) {
            report(log_buffer, log_capacity, "the fft plan refused to build");
            status = AMX_ERR_FFT;
        } else {
            for (size_t block = 0; block < energy_blocks; ++block) {
                energies[block] = automix_rms(pcm + block * ENERGY_BLOCK, ENERGY_BLOCK);
            }
            double energy_mean = 0.0;
            for (size_t block = 0; block < energy_blocks; ++block) energy_mean += energies[block];
            if (energy_blocks > 0) energy_mean /= static_cast<double>(energy_blocks);

            std::memcpy(fft_in, pcm, fft_samples * sizeof(float));
            kiss_fftr(fft, fft_in, fft_out);
            kiss_fftr_free(fft);

            size_t dominant_bin = 0;
            double dominant_power = -1.0;
            for (size_t bin = 1; bin <= fft_samples / 2; ++bin) {
                const double real = fft_out[bin].r;
                const double imag = fft_out[bin].i;
                const double power = real * real + imag * imag;
                if (power > dominant_power) {
                    dominant_power = power;
                    dominant_bin = bin;
                }
            }
            const double dominant_hz =
                static_cast<double>(dominant_bin) * sample_rate / static_cast<double>(fft_samples);

            const float rms = automix_rms(pcm, static_cast<size_t>(frames));
            const float peak = peak_of(pcm, frames);

            out->frames = frames;
            out->sample_rate = sample_rate;
            out->start_offset_seconds = start_offset_seconds;
            out->rms = rms;
            out->peak = peak;
            out->peak_db = peak > 0.0f ? 20.0 * std::log10(static_cast<double>(peak)) : -120.0;
            out->dominant_hz = dominant_hz;
            out->energy_blocks = static_cast<long>(energy_blocks);
            out->energy_mean = energy_mean;
        }
    }

    out->arena_bytes = static_cast<double>(automix_arena_capacity(arena));
    out->status = status;
    automix_arena_destroy(arena);
    return status;
}

extern "C" const char* automix_status_name(int status) {
    switch (status) {
        case AMX_OK: return "ok";
        case AMX_ERR_NULL: return "null argument";
        case AMX_ERR_RATE: return "bad sample rate";
        case AMX_ERR_FRAMES: return "bad frame count";
        case AMX_ERR_OOM: return "out of memory";
        case AMX_ERR_FFT: return "fft failure";
        case AMX_ERR_ARGUMENT: return "bad argument";
        default: return "unknown";
    }
}

extern "C" int automix_analyze_full(
    const struct AutomixAnalysisRequest* request,
    struct AutomixAnalysisBuffers* buffers,
    struct AutomixAnalysisReport* out,
    char* log_buffer,
    size_t log_capacity) {
    if (out == nullptr) {
        report(log_buffer, log_capacity, "the report destination is null");
        return AMX_ERR_NULL;
    }
    std::memset(out, 0, sizeof(*out));
    out->lufs = NOT_MEASURED;
    out->true_peak_db = NOT_MEASURED;
    if (request == nullptr || request->pcm == nullptr) {
        report(log_buffer, log_capacity, "the pcm window is null");
        return AMX_ERR_NULL;
    }
    if (request->sample_rate <= 0) {
        report(log_buffer, log_capacity, "the sample rate must be positive");
        return AMX_ERR_RATE;
    }
    if (request->frames < request->sample_rate) {
        report(log_buffer, log_capacity, "the window is shorter than one second");
        return AMX_ERR_FRAMES;
    }
    if (buffers == nullptr || buffers->beats == nullptr || buffers->bars == nullptr ||
        buffers->energy_quarter == nullptr || buffers->energy_bar == nullptr) {
        report(log_buffer, log_capacity, "the base result arrays must all be present");
        return AMX_ERR_NULL;
    }

    struct AutomixArena* arena = automix_arena_create(
        automix::analysis_arena_bytes(request->frames));
    if (arena == nullptr) {
        report(log_buffer, log_capacity, "the arena could not be carved");
        return AMX_ERR_OOM;
    }

    automix::BeatCoreOutput core;
    std::memset(&core, 0, sizeof(core));
    core.beats = buffers->beats;
    core.bars = buffers->bars;
    core.energy_quarter = buffers->energy_quarter;
    core.energy_bar = buffers->energy_bar;
    core.onset_per_beat = buffers->onset_per_beat;

    struct automix::BeatCoreInput input;
    input.pcm = request->pcm;
    input.frames = request->frames;
    input.sample_rate = request->sample_rate;
    input.start_offset_seconds = request->start_offset_seconds;
    input.track_duration_seconds = request->track_duration_seconds;
    input.flags = request->flags;
    input.beats_capacity = buffers->beats_capacity;
    input.bars_capacity = buffers->bars_capacity;
    input.energy_quarter_capacity = buffers->energy_quarter_capacity;
    input.energy_bar_capacity = buffers->energy_bar_capacity;
    input.onset_capacity = buffers->onset_per_beat != nullptr
        ? buffers->onset_per_beat_capacity
        : 0;

    double stage_ms[automix::STAGE_COUNT];
    automix::run_beat_core(&input, arena, &core, stage_ms, log_buffer, log_capacity);
    out->bpm = core.bpm;
    out->confidence = core.confidence;
    out->n_beats = core.n_beats;
    out->n_bars = core.n_bars;
    out->beats_per_bar = core.beats_per_bar;
    out->n_energy_quarter = core.n_energy_quarter;
    out->n_energy_bar = core.n_energy_bar;
    out->n_onset_beats = core.n_onset;
    out->head_silence_sec = core.head_silence_sec;
    out->tail_silence_sec = core.tail_silence_sec;

    const double timeline_delta = request->start_offset_seconds +
        (1024.0 / 2.0) / static_cast<double>(request->sample_rate);
    const long local_capacity = std::max(core.n_beats, core.n_bars) + 2;
    double* beat_locals = static_cast<double*>(
        automix_arena_alloc(arena, static_cast<size_t>(local_capacity) * sizeof(double)));
    double* bar_locals = static_cast<double*>(
        automix_arena_alloc(arena, static_cast<size_t>(local_capacity) * sizeof(double)));
    if (beat_locals != nullptr && bar_locals != nullptr) {
        for (long i = 0; i < core.n_beats; ++i) {
            beat_locals[i] = buffers->beats[i] - timeline_delta;
        }
        for (long i = 0; i < core.n_bars; ++i) {
            bar_locals[i] = buffers->bars[i] - timeline_delta;
        }
    }

    if ((request->flags & AMX_F_KEY) != 0u && beat_locals != nullptr) {
        const auto tonal_begin = std::chrono::steady_clock::now();
        automix::TonalResult tonal;
        tonal.key_index = -1;
        tonal.key_confidence = 0.0;
        const bool key_ok = automix::run_key(
            request->pcm, request->frames, request->sample_rate,
            beat_locals, core.n_beats, &tonal);
        out->key_index = tonal.key_index;
        out->key_confidence = tonal.key_confidence;
        stage_ms[automix::STAGE_TONAL] = std::chrono::duration<double, std::milli>(
            std::chrono::steady_clock::now() - tonal_begin).count();
        if (!key_ok) {
            note_stage(log_buffer, log_capacity, "the key stage", "declined the window");
        }
    }

    if ((request->flags & AMX_F_VOCAL) != 0u && bar_locals != nullptr &&
        buffers->vocal_per_bar != nullptr && buffers->vocal_per_bar_capacity > 0) {
        const auto vocal_begin = std::chrono::steady_clock::now();
        long n_vocal = 0;
        const bool vocal_ok = automix::run_vocal(
            request->pcm, request->frames, request->sample_rate,
            bar_locals, core.n_bars,
            buffers->vocal_per_bar, buffers->vocal_per_bar_capacity, &n_vocal);
        out->n_vocal_bars = n_vocal;
        stage_ms[automix::STAGE_VOCAL] = std::chrono::duration<double, std::milli>(
            std::chrono::steady_clock::now() - vocal_begin).count();
        if (!vocal_ok) {
            note_stage(log_buffer, log_capacity, "the vocal stage", "declined the window");
        }
    }

    if ((request->flags & AMX_F_SECTIONS) != 0u && bar_locals != nullptr &&
        buffers->section_starts != nullptr && buffers->section_labels != nullptr &&
        buffers->phrases != nullptr && buffers->sections_capacity > 0) {
        const auto sections_begin = std::chrono::steady_clock::now();
        automix::SectionsResult sections;
        sections.section_starts = buffers->section_starts;
        sections.section_labels = buffers->section_labels;
        sections.n_sections = 0;
        sections.phrases = buffers->phrases;
        sections.n_phrases = 0;
        const bool sections_ok = automix::run_sections(
            bar_locals, core.n_bars,
            buffers->energy_bar, core.n_energy_bar,
            buffers->vocal_per_bar, out->n_vocal_bars,
            timeline_delta, buffers->sections_capacity, buffers->phrases_capacity, &sections);
        out->n_sections = sections.n_sections;
        out->n_phrases = sections.n_phrases;
        stage_ms[automix::STAGE_SECTIONS] = std::chrono::duration<double, std::milli>(
            std::chrono::steady_clock::now() - sections_begin).count();
        if (!sections_ok) {
            note_stage(log_buffer, log_capacity, "the sections stage", "declined the window");
        }
    }

    if ((request->flags & AMX_F_LOUDNESS) != 0u) {
        const auto loudness_stage = std::chrono::steady_clock::now();
        // The automix window rides a mono downmix, so the loudness
        // core's channel count is one — the multi-channel signature
        // landed without this, its only pre-channel caller, being
        // walked along.
        void* loudness_state = loudness_begin(request->sample_rate, 1);
        if (loudness_state != nullptr) {
            loudness_chunk(loudness_state, request->pcm, request->frames);
            struct LoudnessMeasure measure;
            std::memset(&measure, 0, sizeof(measure));
            loudness_end(loudness_state, &measure, log_buffer, log_capacity);
            if (measure.status == LDW_OK) {
                out->lufs = measure.lufs;
                out->true_peak_db = measure.true_peak_db;
            } else {
                note_stage(log_buffer, log_capacity, "the loudness stage", "measured nothing usable");
            }
        } else {
            note_stage(log_buffer, log_capacity, "the loudness stage", "could not start");
        }
        stage_ms[automix::STAGE_LOUDNESS] = std::chrono::duration<double, std::milli>(
            std::chrono::steady_clock::now() - loudness_stage).count();
    }

    for (int i = 0; i < automix::STAGE_COUNT; ++i) out->stage_ms[i] = stage_ms[i];
    out->arena_bytes = static_cast<double>(automix_arena_capacity(arena));
    automix_arena_destroy(arena);
    return AMX_OK;
}

extern "C" int automix_measure_silence(
    const float* pcm,
    long frames,
    int sample_rate,
    double window_start_seconds,
    double track_duration_seconds,
    double* out_head_silence_sec,
    double* out_tail_silence_sec,
    char* log_buffer,
    size_t log_capacity) {
    if (pcm == nullptr || out_head_silence_sec == nullptr || out_tail_silence_sec == nullptr) {
        report(log_buffer, log_capacity, "the silence measurement needs its destinations");
        return AMX_ERR_NULL;
    }
    if (sample_rate <= 0) {
        report(log_buffer, log_capacity, "the sample rate must be positive");
        return AMX_ERR_RATE;
    }
    if (frames <= 0) {
        report(log_buffer, log_capacity, "the window carries no samples");
        return AMX_ERR_FRAMES;
    }
    *out_head_silence_sec = automix::measure_head_silence(pcm, frames, sample_rate);
    *out_tail_silence_sec = automix::measure_tail_silence(
        pcm, frames, sample_rate, window_start_seconds, track_duration_seconds);
    return AMX_OK;
}
