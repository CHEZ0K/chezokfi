#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <vector>

#include "automix/automix_native.h"

/*
 * Host-side harness for the automix native core: it stands up the same
 * code the device builds (minus the JNI skin), runs the golden fixtures
 * the analysis pipeline will be judged against, and times the stages of
 * one 96-second window so regressions show up in milliseconds before
 * they ever reach a phone.
 *
 * Build: tools/automix/host_build.sh -- run from the repo root.
 */

namespace {

using Clock = std::chrono::steady_clock;

double elapsed_ms(Clock::time_point from, Clock::time_point to) {
    return std::chrono::duration<double, std::milli>(to - from).count();
}

double sine(double hz, double seconds, double rate) {
    return 0.5 * std::sin(2.0 * 3.141592653589793 * hz * seconds / rate);
}

std::vector<float> metronome(double bpm, double rate, double seconds) {
    std::vector<float> pcm(static_cast<size_t>(rate * seconds), 0.0f);
    const double beat = 60.0 / bpm;
    for (double t = 0.0; t < seconds; t += beat) {
        const size_t center = static_cast<size_t>(t * rate);
        for (int offset = -40; offset <= 40; ++offset) {
            const size_t at = center + offset;
            if (at >= pcm.size()) break;
            const double decay = std::exp(-0.18 * std::abs(offset));
            pcm[at] += static_cast<float>(0.9 * decay * std::sin(0.9 * offset));
        }
    }
    return pcm;
}

int failures = 0;

void expect(const char* name, bool condition) {
    std::printf("  [%s] %s\n", condition ? "PASS" : "FAIL", name);
    if (!condition) ++failures;
}

void probe_fixtures() {
    std::printf("fixture: one second of 1 kHz at half amplitude\n");
    const double rate = 11025.0;
    std::vector<float> pcm(static_cast<size_t>(rate), 0.0f);
    for (size_t i = 0; i < pcm.size(); ++i) {
        pcm[i] = static_cast<float>(sine(1000.0, static_cast<double>(i), rate));
    }
    struct AutomixWindowProbe probe;
    char log_buffer[256] = {0};
    const int status = automix_analyze_window(
        pcm.data(), static_cast<long>(pcm.size()), static_cast<int>(rate), 0.0, 0u, &probe,
        log_buffer, sizeof(log_buffer));
    expect("the window answers ok", status == AMX_OK);
    expect("the rms sits near 0.3536", std::abs(probe.rms - 0.35355) < 0.002);
    expect("the dominant frequency hears 1 kHz",
        std::abs(probe.dominant_hz - 1000.0) < 30.0);
    expect("the peak decodes near -6.02 dBFS", std::abs(probe.peak_db + 6.0206) < 0.05);

    std::printf("fixture: guard rails\n");
    expect("a null window is refused",
        automix_analyze_window(nullptr, 44100, 44100, 0.0, 0u, &probe, log_buffer, sizeof(log_buffer))
            == AMX_ERR_NULL);
    expect("a dead sample rate is refused",
        automix_analyze_window(pcm.data(), 44100, 0, 0.0, 0u, &probe, log_buffer, sizeof(log_buffer))
            == AMX_ERR_RATE);
    expect("a short window is refused",
        automix_analyze_window(pcm.data(), 100, 44100, 0.0, 0u, &probe, log_buffer, sizeof(log_buffer))
            == AMX_ERR_FRAMES);
}

void bench_window() {
    const double rate = 11025.0;
    const double seconds = 96.0;
    std::vector<float> pcm = metronome(120.0, rate, seconds);
    for (size_t i = 0; i < pcm.size(); ++i) {
        pcm[i] = 0.7f * pcm[i] + 0.05f * std::sin(2.0 * 3.141592653589793 * 220.0 * i / rate);
    }
    struct AutomixWindowProbe probe;
    char log_buffer[256] = {0};

    const auto begin = Clock::now();
    const int status = automix_analyze_window(
        pcm.data(), static_cast<long>(pcm.size()), static_cast<int>(rate), 96.0, 0u, &probe,
        log_buffer, sizeof(log_buffer));
    const auto end = Clock::now();

    std::printf("bench: 96 s window (%zu frames)\n", pcm.size());
    std::printf("  status=%s (%d)\n", automix_status_name(status), status);
    std::printf("  total: %.3f ms\n", elapsed_ms(begin, end));
    std::printf("  rms=%.5f peak=%.3f peak_db=%.2f dominant=%.1f Hz\n",
        probe.rms, probe.peak, probe.peak_db, probe.dominant_hz);
    std::printf("  energy blocks=%ld mean=%.5f arena=%.0f bytes\n",
        probe.energy_blocks, probe.energy_mean, probe.arena_bytes);
    expect("the bench window answers ok", status == AMX_OK);
    expect("the metronome's kick is the loudest voice",
        probe.dominant_hz > 40.0 && probe.dominant_hz < 260.0);
}

void bench_full_analysis() {
    const double rate = 11025.0;
    const double seconds = 96.0;
    std::vector<float> pcm = metronome(120.0, rate, seconds);
    for (size_t i = 0; i < pcm.size(); ++i) {
        pcm[i] = 0.7f * pcm[i] + 0.05f * std::sin(2.0 * 3.141592653589793 * 220.0 * i / rate);
    }

    std::vector<double> beats(1024, 0.0);
    std::vector<double> bars(256, 0.0);
    std::vector<double> energy_quarter(512, 0.0);
    std::vector<double> energy_bar(256, 0.0);
    std::vector<double> phrases(64, 0.0);
    std::vector<double> vocal(256, 0.0);
    std::vector<double> onset(1024, 0.0);
    std::vector<double> sections(64, 0.0);
    std::vector<double> labels(64, 0.0);

    struct AutomixAnalysisRequest request;
    request.pcm = pcm.data();
    request.frames = static_cast<long>(pcm.size());
    request.sample_rate = static_cast<int>(rate);
    request.start_offset_seconds = 0.0;
    request.track_duration_seconds = seconds;
    request.flags = AMX_F_BEAT | AMX_F_KEY | AMX_F_SECTIONS | AMX_F_VOCAL | AMX_F_LOUDNESS;

    struct AutomixAnalysisBuffers buffers;
    buffers.beats = beats.data();
    buffers.beats_capacity = 1024;
    buffers.bars = bars.data();
    buffers.bars_capacity = 256;
    buffers.energy_quarter = energy_quarter.data();
    buffers.energy_quarter_capacity = 512;
    buffers.energy_bar = energy_bar.data();
    buffers.energy_bar_capacity = 256;
    buffers.phrases = phrases.data();
    buffers.phrases_capacity = 64;
    buffers.vocal_per_bar = vocal.data();
    buffers.vocal_per_bar_capacity = 256;
    buffers.onset_per_beat = onset.data();
    buffers.onset_per_beat_capacity = 1024;
    buffers.section_starts = sections.data();
    buffers.sections_capacity = 64;
    buffers.section_labels = labels.data();
    buffers.section_labels_capacity = 64;

    struct AutomixAnalysisReport report;
    char log_buffer[256] = {0};
    const auto begin = Clock::now();
    automix_analyze_full(&request, &buffers, &report, log_buffer, sizeof(log_buffer));
    const auto end = Clock::now();

    std::printf("bench: full analysis of the 96 s window\n");
    std::printf("  total wall: %.3f ms\n", elapsed_ms(begin, end));
    std::printf("  envelope=%.2f tempo=%.2f dp+refine=%.2f downbeat+energy=%.2f\n",
        report.stage_ms[0], report.stage_ms[1], report.stage_ms[2] + report.stage_ms[3],
        report.stage_ms[4] + report.stage_ms[5]);
    std::printf("  tonal=%.2f sections=%.2f vocal=%.2f loudness=%.2f silence=%.2f\n",
        report.stage_ms[7], report.stage_ms[8], report.stage_ms[9], report.stage_ms[10],
        report.stage_ms[6]);
    std::printf("  bpm=%.1f beats=%ld bars=%ld key=%d lufs=%.2f arena=%.0f bytes\n",
        report.bpm, report.n_beats, report.n_bars, report.key_index, report.lufs,
        report.arena_bytes);
    expect("the full analysis answers ok", report.status == AMX_OK);
    expect("the full analysis finds a grid", report.n_beats >= 64);
}

}  // namespace

int main() {
    std::printf("automix host harness\n");
    probe_fixtures();
    bench_window();
    bench_full_analysis();
    std::printf("\n%d failure(s)\n", failures);
    return failures == 0 ? 0 : 1;
}
