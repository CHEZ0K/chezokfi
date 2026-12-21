#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <vector>

#include "loudness/loudness_native.h"

/*
 * Host-side harness for the volume normalizer's native core: the golden
 * fixtures the BS.1770-4 measurement is judged against (the EBU's own
 * alignment answer among them), the channel summation checked against
 * every stereo pathology - correlated, out-of-phase, uncorrelated and
 * one-sided - and a timed full-track window. The same sources the
 * device builds compile here under a plain g++ toolchain.
 *
 * Build: tools/loudness/host_build.sh -- run from the repo root.
 */

namespace {

using Clock = std::chrono::steady_clock;

double elapsed_ms(Clock::time_point from, Clock::time_point to) {
    return std::chrono::duration<double, std::milli>(to - from).count();
}

int failures = 0;

void expect(const char* name, bool condition) {
    std::printf("  [%s] %s\n", condition ? "PASS" : "FAIL", name);
    if (!condition) ++failures;
}

std::vector<float> sine(double hz, double rate, double seconds, double amplitude) {
    std::vector<float> pcm(static_cast<size_t>(rate * seconds), 0.0f);
    for (size_t i = 0; i < pcm.size(); ++i) {
        pcm[i] = static_cast<float>(amplitude * std::sin(2.0 * 3.141592653589793 * hz * i / rate));
    }
    return pcm;
}

/* The interleaved stereo carriers the channel-summation fixtures ride on. */
std::vector<float> interleave(const std::vector<float>& left, const std::vector<float>& right) {
    std::vector<float> pcm(left.size() * 2);
    for (size_t i = 0; i < left.size(); ++i) {
        pcm[2 * i] = left[i];
        pcm[2 * i + 1] = right[i];
    }
    return pcm;
}

struct LoudnessMeasure measure_streamed(
        const std::vector<float>& pcm, double rate, int channels, int* status) {
    void* state = loudness_begin(static_cast<int>(rate), channels);
    char log_buffer[256] = {0};
    *status = LDW_ERR_STATE;
    struct LoudnessMeasure out;
    if (state == nullptr) return out;
    const long frames_per_chunk = static_cast<long>(0.1 * rate);  // 100 ms
    const long frames = static_cast<long>(pcm.size()) / channels;
    for (long from = 0; from < frames; from += frames_per_chunk) {
        const long take = std::min<long>(frames_per_chunk, frames - from);
        *status = loudness_chunk(state, pcm.data() + from * channels, take);
        if (*status != LDW_OK) {
            loudness_discard(state);
            return out;
        }
    }
    *status = loudness_end(state, &out, log_buffer, sizeof(log_buffer));
    if (*status != LDW_OK && *status != LDW_SILENT) {
        std::printf("  core says: %s\n", log_buffer);
    }
    return out;
}

void golden_fixtures() {
    std::printf("fixture: 1 kHz sine at -20 dBFS RMS for 10 s, chunked at 100 ms\n");
    const double rate = 48000.0;
    std::vector<float> pcm = sine(1000.0, rate, 10.0, 0.1414213562373095);
    int status = 0;
    struct LoudnessMeasure out = measure_streamed(pcm, rate, 1, &status);
    expect("the measurement answers ok", status == LDW_OK);
    expect("the loudness sits within half a unit of -20 LUFS",
        out.lufs > -20.5 && out.lufs < -19.5);
    expect("the true peak decodes near -17 dBTP", std::abs(out.true_peak_db + 17.0) < 0.3);

    std::printf("fixture: the same sine at 44.1 kHz\n");
    std::vector<float> pcm44 = sine(1000.0, 44100.0, 10.0, 0.1414213562373095);
    struct LoudnessMeasure out44 = measure_streamed(pcm44, 44100.0, 1, &status);
    expect("the 44.1 kHz answer agrees within 0.1 LU",
        status == LDW_OK && std::abs(out44.lufs - out.lufs) < 0.1);

    std::printf("fixture: a crest that lands between the samples\n");
    {
        std::vector<float> between(static_cast<size_t>(rate * 5.0));
        const double hz = 0.125 * rate;
        const double step = 2.0 * 3.141592653589793 * hz / rate;
        const double phase = 3.141592653589793 / 2.0 - step / 2.0;
        for (size_t i = 0; i < between.size(); ++i) {
            between[i] = static_cast<float>(0.5 * std::sin(step * i + phase));
        }
        float sample_peak = 0.0f;
        for (float value : between) {
            const float magnitude = value < 0.0f ? -value : value;
            if (magnitude > sample_peak) sample_peak = magnitude;
        }
        struct LoudnessMeasure outBetween = measure_streamed(between, rate, 1, &status);
        expect("the interpolated crest rises well above the sample peak",
            status == LDW_OK && outBetween.true_peak_db > 20.0 * std::log10(static_cast<double>(sample_peak)) + 0.5);
        expect("the interpolated crest stays within 0.3 dB of the 0.5 amplitude",
            status == LDW_OK && std::abs(outBetween.true_peak_db + 6.0206) < 0.3);
    }

    std::printf("fixture: correlated stereo, L = R\n");
    {
        std::vector<float> stereo = interleave(pcm, pcm);
        struct LoudnessMeasure same = measure_streamed(stereo, rate, 2, &status);
        expect("the correlated pair sits 3 dB over the mono answer",
            status == LDW_OK && std::abs(same.lufs - (out.lufs + 3.0103)) < 0.15);
        expect("the correlated pair keeps the mono true peak",
            status == LDW_OK && std::abs(same.true_peak_db - out.true_peak_db) < 0.05);
    }

    std::printf("fixture: out-of-phase stereo, L = -R\n");
    {
        std::vector<float> flipped(pcm.size());
        for (size_t i = 0; i < pcm.size(); ++i) flipped[i] = -pcm[i];
        std::vector<float> stereo = interleave(pcm, flipped);
        struct LoudnessMeasure outOfPhase = measure_streamed(stereo, rate, 2, &status);
        expect("the out-of-phase pair is not cancelled away",
            status == LDW_OK && std::abs(outOfPhase.lufs - (out.lufs + 3.0103)) < 0.15);
        expect("the out-of-phase pair peaks per channel, not per sum",
            status == LDW_OK && std::abs(outOfPhase.true_peak_db + 17.0) < 0.3);
    }

    std::printf("fixture: uncorrelated stereo, 1 kHz and 440 Hz\n");
    {
        std::vector<float> other = sine(440.0, rate, 10.0, 0.1414213562373095);
        std::vector<float> stereo = interleave(pcm, other);
        struct LoudnessMeasure independent = measure_streamed(stereo, rate, 2, &status);
        expect("the uncorrelated pair still sums the energies",
            status == LDW_OK && std::abs(independent.lufs - (out.lufs + 3.0103)) < 0.5);
    }

    std::printf("fixture: one-sided stereo, the right channel silent\n");
    {
        std::vector<float> silent(pcm.size(), 0.0f);
        std::vector<float> stereo = interleave(pcm, silent);
        struct LoudnessMeasure sided = measure_streamed(stereo, rate, 2, &status);
        expect("the one-sided pair agrees with the mono answer",
            status == LDW_OK && std::abs(sided.lufs - out.lufs) < 0.15);
        expect("the one-sided pair keeps the mono true peak",
            status == LDW_OK && std::abs(sided.true_peak_db - out.true_peak_db) < 0.05);
    }

    std::printf("fixture: silence\n");
    std::vector<float> quiet(480000, 0.0f);
    measure_streamed(quiet, 48000.0, 1, &status);
    expect("a silent window answers with the silence status", status == LDW_SILENT);

    std::printf("fixture: guard rails\n");
    struct LoudnessMeasure scratch;
    char log_buffer[256] = {0};
    expect("a null state is refused",
        loudness_chunk(nullptr, pcm.data(), 480) == LDW_ERR_NULL);
    expect("a dead rate opens no state", loudness_begin(0, 1) == nullptr);
    expect("a dead channel count opens no state", loudness_begin(48000, 0) == nullptr);
    expect("an absurd channel count opens no state", loudness_begin(48000, 17) == nullptr);
    void* tiny = loudness_begin(48000, 1);
    expect("a state that never fills a block answers short",
        tiny != nullptr && loudness_end(tiny, &scratch, log_buffer, sizeof(log_buffer)) == LDW_ERR_FRAMES);
}

void bench_track() {
    const double rate = 48000.0;
    const double seconds = 180.0;
    const size_t frames = static_cast<size_t>(rate * seconds);
    std::vector<float> left(frames), right(frames);
    for (size_t i = 0; i < frames; ++i) {
        const double t = i / rate;
        const double beat = std::fmod(t, 0.5) < 0.25 ? 1.0 : 0.0;
        left[i] = static_cast<float>(
            0.18 * beat * std::sin(2.0 * 3.141592653589793 * 60.0 * t) +
            0.12 * std::sin(2.0 * 3.141592653589793 * 440.0 * t));
        right[i] = static_cast<float>(
            0.18 * beat * std::sin(2.0 * 3.141592653589793 * 60.0 * t) +
            0.12 * std::sin(2.0 * 3.141592653589793 * 997.0 * t));
    }
    std::vector<float> pcm = interleave(left, right);
    int status = 0;
    const auto begin = Clock::now();
    struct LoudnessMeasure out = measure_streamed(pcm, rate, 2, &status);
    const auto end = Clock::now();
    std::printf("bench: 180 s stereo window (%zu frames, 100 ms chunks)\n", frames);
    std::printf("  status=%d lufs=%.2f true_peak=%.2f dBTP blocks=%ld\n",
        status, out.lufs, out.true_peak_db, out.blocks);
    std::printf("  total: %.1f ms\n", elapsed_ms(begin, end));
    expect("the bench window answers ok", status == LDW_OK);
}

}  // namespace

int main() {
    std::printf("loudness host harness\n");
    golden_fixtures();
    bench_track();
    std::printf("\n%d failure(s)\n", failures);
    return failures == 0 ? 0 : 1;
}
