#include "neon_kernels.h"

#include <arm_neon.h>
#include <cmath>

float automix_rms(const float* pcm, size_t frames) {
    if (pcm == nullptr || frames == 0) return 0.0f;
    float32x4_t acc = vdupq_n_f32(0.0f);
    size_t frame = 0;
    for (; frame + 4 <= frames; frame += 4) {
        const float32x4_t lane = vld1q_f32(pcm + frame);
        acc = vmlaq_f32(acc, lane, lane);
    }
    float32_t total[4];
    vst1q_f32(total, acc);
    double sum = static_cast<double>(total[0]) + total[1] + total[2] + total[3];
    for (; frame < frames; ++frame) {
        const double sample = pcm[frame];
        sum += sample * sample;
    }
    const double mean = sum / static_cast<double>(frames);
    return mean > 0.0 ? static_cast<float>(std::sqrt(mean)) : 0.0f;
}

float automix_dot(const float* left, const float* right, size_t frames) {
    if (left == nullptr || right == nullptr || frames == 0) return 0.0f;
    float32x4_t acc = vdupq_n_f32(0.0f);
    size_t frame = 0;
    for (; frame + 4 <= frames; frame += 4) {
        const float32x4_t product = vmulq_f32(vld1q_f32(left + frame), vld1q_f32(right + frame));
        acc = vaddq_f32(acc, product);
    }
    float32_t total[4];
    vst1q_f32(total, acc);
    double sum = static_cast<double>(total[0]) + total[1] + total[2] + total[3];
    for (; frame < frames; ++frame) {
        sum += static_cast<double>(left[frame]) * static_cast<double>(right[frame]);
    }
    return static_cast<float>(sum);
}
