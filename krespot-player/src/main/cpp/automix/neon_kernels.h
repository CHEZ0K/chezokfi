#ifndef AUTOMIX_NEON_KERNELS_H
#define AUTOMIX_NEON_KERNELS_H

#include <stddef.h>

/*
 * Vector kernels the analysis leans on. On arm64 the float loops lower to
 * NEON through these intrinsics; every other target takes the portable
 * scalar fallback so the same source builds for the emulator and the host
 * harness. Both variants agree to a sample within rounding tolerance.
 */

float automix_rms(const float* pcm, size_t frames);

float automix_dot(const float* left, const float* right, size_t frames);

#endif
