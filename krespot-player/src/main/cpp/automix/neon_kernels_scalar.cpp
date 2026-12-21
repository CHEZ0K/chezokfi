#include "neon_kernels.h"

#include <cmath>

float automix_rms(const float* pcm, size_t frames) {
    if (pcm == nullptr || frames == 0) return 0.0f;
    double sum = 0.0;
    for (size_t frame = 0; frame < frames; ++frame) {
        const double sample = pcm[frame];
        sum += sample * sample;
    }
    const double mean = sum / static_cast<double>(frames);
    return mean > 0.0 ? static_cast<float>(std::sqrt(mean)) : 0.0f;
}

float automix_dot(const float* left, const float* right, size_t frames) {
    if (left == nullptr || right == nullptr || frames == 0) return 0.0f;
    double sum = 0.0;
    for (size_t frame = 0; frame < frames; ++frame) {
        sum += static_cast<double>(left[frame]) * static_cast<double>(right[frame]);
    }
    return static_cast<float>(sum);
}
