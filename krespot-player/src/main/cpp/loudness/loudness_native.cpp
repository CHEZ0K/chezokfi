#include "loudness_native.h"

#include <cmath>
#include <cstdio>
#include <cstring>
#include <new>
#include <vector>

namespace {

const double PI = 3.141592653589793;

/* No real music layout carries more; a larger count is junk data. */
const int MAX_CHANNELS = 16;

/*
 * The K-weighting cascade: the stage parameters are the ones every
 * BS.1770-4 implementation re-derives its biquads from (the same numbers
 * libebur128 and ffmpeg's ebur128 carry), and the coefficients
 * themselves are computed for the rate the window actually arrives at,
 * so a 44.1 kHz chunk is weighted as correctly as the standard's own
 * 48 kHz example.
 */
struct Biquad {
    double b0, b1, b2, a1, a2;
    double z1, z2;

    double process(double x) {
        const double y = b0 * x + z1;
        z1 = b1 * x - a1 * y + z2;
        z2 = b2 * x - a2 * y;
        return y;
    }
};

Biquad high_shelf(double rate) {
    const double f0 = 1681.974450955533;
    const double gain_db = 3.999843853973347;
    const double q = 0.7071752369554196;
    const double k = std::tan(PI * f0 / rate);
    const double vh = std::pow(10.0, gain_db / 20.0);
    const double vb = std::pow(vh, 0.499666774154651);
    const double a0 = 1.0 + k / q + k * k;
    return Biquad{
        (vh + vb * k / q + k * k) / a0,
        2.0 * (k * k - vh) / a0,
        (vh - vb * k / q + k * k) / a0,
        2.0 * (k * k - 1.0) / a0,
        (1.0 - k / q + k * k) / a0,
        0.0,
        0.0,
    };
}

Biquad high_pass(double rate) {
    const double f0 = 38.135470876024422;
    const double q = 0.5003270373238773;
    const double k = std::tan(PI * f0 / rate);
    const double a0 = 1.0 + k / q + k * k;
    return Biquad{
        1.0,
        -2.0,
        1.0,
        2.0 * (k * k - 1.0) / a0,
        (1.0 - k / q + k * k) / a0,
        0.0,
        0.0,
    };
}

void report(char* log_buffer, size_t log_capacity, const char* message) {
    if (log_buffer == nullptr || log_capacity == 0 || message == nullptr) return;
    std::snprintf(log_buffer, log_capacity, "%s", message);
}

/*
 * The per-phase tap tables of the 4x true-peak oversampler: a
 * Blackman-windowed sinc evaluated at every quarter-sample offset, each
 * phase normalized to exact unity at DC. The kernel spans 12 input
 * samples a side. Linear interpolation was the cheaper alternative and
 * was passed over: it can shave up to half a dB off a genuine peak, and
 * the limiter downstream would then trust a number that is too low.
 */
class Oversampler {
public:
    Oversampler() {
        const int table_entries = 8 * RADIUS + 1;
        std::vector<double> kernel(table_entries);
        for (int entry = 0; entry < table_entries; ++entry) {
            const double tau = entry / 4.0 - RADIUS;
            const double sinc = tau == 0.0 ? 1.0 : std::sin(PI * tau) / (PI * tau);
            const double window = 0.42 + 0.5 * std::cos(PI * tau / RADIUS) +
                0.08 * std::cos(2.0 * PI * tau / RADIUS);
            kernel[entry] = sinc * window;
        }
        const auto kernel_at = [&](double tau) {
            const double position = (tau + RADIUS) * 4.0;
            const long index = static_cast<long>(std::lround(position));
            if (index < 0 || index >= table_entries) return 0.0;
            return kernel[index];
        };
        phases_.resize(4);
        for (int phase = 0; phase < 4; ++phase) {
            double sum = 0.0;
            std::vector<std::pair<int, double>> taps;
            for (int k = -RADIUS; k <= RADIUS; ++k) {
                const double coefficient = kernel_at(phase / 4.0 - k);
                if (coefficient == 0.0) continue;
                sum += coefficient;
                taps.emplace_back(k, coefficient);
            }
            const double normalizer = sum > 1e-12 ? 1.0 / sum : 1.0;
            for (auto& tap : taps) tap.second *= normalizer;
            phases_[phase] = std::move(taps);
        }
    }

    /*
     * An output time is only meaningful where the whole kernel fits
     * inside the signal: at the edges the truncated kernel leans on one
     * side alone and invents a crest that is not in the signal. The
     * signal's first and last RADIUS outputs are therefore left unread,
     * and the cross-chunk context below keeps every interior output
     * whole across feed boundaries.
     */
    void feed(const float* pcm, long frames, int stride) {
        for (long i = 0; i < frames; ++i) {
            history_.push_back(pcm[i * stride]);
        }
        const long held = static_cast<long>(history_.size());
        const long end = base_ + held;
        for (long output = evaluated_; output + RADIUS < end; ++output) {
            if (output < RADIUS) continue;
            for (int phase = 0; phase < 4; ++phase) {
                double sum = 0.0;
                for (const auto& tap : phases_[phase]) {
                    const long index = output + tap.first - base_;
                    if (index < 0 || index >= held) continue;
                    sum += history_[index] * tap.second;
                }
                const double magnitude = sum < 0.0 ? -sum : sum;
                if (magnitude > peak_) peak_ = magnitude;
            }
            evaluated_ = output + 1;
        }
        const long keep_from = evaluated_ - 1 - RADIUS;
        if (keep_from > base_) {
            const long drop = keep_from - base_;
            if (drop >= held) {
                history_.clear();
            } else {
                history_.erase(history_.begin(), history_.begin() + drop);
            }
            base_ = keep_from;
        }
    }

    double peak() const { return peak_; }

private:
    static const int RADIUS = 12;

    std::vector<std::vector<std::pair<int, double>>> phases_;
    std::vector<float> history_;
    long base_ = 0;
    long evaluated_ = 0;
    double peak_ = 0.0;
};

/*
 * The whole measurement's state: the per-channel weighting filters, the
 * 100 ms hop accumulators that roll up into 400 ms gating blocks, the
 * per-channel oversamplers, and the bookkeeping of how far the signal
 * has run. BS.1770-4 weights every channel on its own and sums the
 * energies, so the biquads - and their filter memories - can never be
 * shared between channels.
 */
struct LoudnessState {
    int rate = 48000;
    int channels = 1;
    std::vector<Biquad> shelf;
    std::vector<Biquad> pass;
    long hop_frames = 0;
    long hop_filled = 0;
    double hop_sum = 0.0;
    double hops[4] = {0.0, 0.0, 0.0, 0.0};
    long hops_stored = 0;
    std::vector<double> blocks;
    std::vector<Oversampler> oversampler;
};

}  // namespace

extern "C" void* loudness_begin(int sample_rate, int channels) {
    if (sample_rate <= 0 || channels <= 0 || channels > MAX_CHANNELS) return nullptr;
    auto* state = new (std::nothrow) LoudnessState();
    if (state == nullptr) return nullptr;
    state->rate = sample_rate;
    state->channels = channels;
    state->shelf.assign(channels, high_shelf(static_cast<double>(sample_rate)));
    state->pass.assign(channels, high_pass(static_cast<double>(sample_rate)));
    state->oversampler.resize(channels);
    state->hop_frames = static_cast<long>(0.1 * sample_rate);
    return state;
}

extern "C" int loudness_chunk(void* handle, const float* pcm, long frames) {
    if (handle == nullptr || pcm == nullptr) return LDW_ERR_NULL;
    if (frames <= 0) return LDW_OK;
    auto* state = static_cast<LoudnessState*>(handle);
    const int channels = state->channels;
    for (int channel = 0; channel < channels; ++channel) {
        state->oversampler[channel].feed(pcm + channel, frames, channels);
    }
    for (long frame = 0; frame < frames; ++frame) {
        const float* samples = pcm + frame * channels;
        double energy = 0.0;
        for (int channel = 0; channel < channels; ++channel) {
            const double weighted = state->shelf[channel].process(samples[channel]);
            const double filtered = state->pass[channel].process(weighted);
            energy += filtered * filtered;
        }
        state->hop_sum += energy;
        ++state->hop_filled;
        if (state->hop_filled >= state->hop_frames) {
            state->hops[state->hops_stored % 4] = state->hop_sum / state->hop_filled;
            state->hop_sum = 0.0;
            state->hop_filled = 0;
            ++state->hops_stored;
            if (state->hops_stored >= 4) {
                const double block = (state->hops[0] + state->hops[1] +
                    state->hops[2] + state->hops[3]) / 4.0;
                state->blocks.push_back(block);
            }
        }
    }
    return LDW_OK;
}

extern "C" int loudness_end(void* handle, struct LoudnessMeasure* out, char* log_buffer, size_t log_capacity) {
    if (handle == nullptr) {
        report(log_buffer, log_capacity, "the measure state is null");
        return LDW_ERR_STATE;
    }
    auto* state = static_cast<LoudnessState*>(handle);
    std::vector<double> blocks = state->blocks;
    double peak = 0.0;
    for (const Oversampler& overs : state->oversampler) {
        if (overs.peak() > peak) peak = overs.peak();
    }
    delete state;
    if (out == nullptr) {
        report(log_buffer, log_capacity, "the measure destination is null");
        return LDW_ERR_NULL;
    }
    std::memset(out, 0, sizeof(*out));
    const long blocks_count = static_cast<long>(blocks.size());
    out->blocks = blocks_count;
    out->true_peak_db = peak > 0.0 ? 20.0 * std::log10(peak) : -1200.0;
    if (blocks_count == 0) {
        report(log_buffer, log_capacity, "the window never filled a gating block");
        out->status = LDW_ERR_FRAMES;
        return LDW_ERR_FRAMES;
    }

    const double absolute_gate = std::pow(10.0, -70.0 / 10.0);
    double gated_sum = 0.0;
    long gated_count = 0;
    for (long block = 0; block < blocks_count; ++block) {
        if (blocks[block] > absolute_gate) {
            gated_sum += blocks[block];
            ++gated_count;
        }
    }
    if (gated_count == 0) {
        report(log_buffer, log_capacity, "the window never rises above the absolute gate");
        out->status = LDW_SILENT;
        out->lufs = -1200.0;
        return LDW_SILENT;
    }
    const double relative_threshold = gated_sum / gated_count * std::pow(10.0, -10.0 / 10.0);
    double loudness_sum = 0.0;
    long loudness_count = 0;
    for (long block = 0; block < blocks_count; ++block) {
        if (blocks[block] > relative_threshold) {
            loudness_sum += blocks[block];
            ++loudness_count;
        }
    }
    if (loudness_count == 0) {
        report(log_buffer, log_capacity, "the window never rises above the relative gate");
        out->status = LDW_SILENT;
        out->lufs = -1200.0;
        return LDW_SILENT;
    }

    const double z = loudness_sum / static_cast<double>(loudness_count);
    out->status = LDW_OK;
    out->lufs = -0.691 + 10.0 * std::log10(z);
    return LDW_OK;
}

extern "C" void loudness_discard(void* handle) {
    if (handle == nullptr) return;
    delete static_cast<LoudnessState*>(handle);
}
