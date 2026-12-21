#!/bin/bash
# Builds and runs the host-side harness for the automix native core on a
# plain g++ toolchain — no NDK and no cmake needed. The harness source and
# the core files it measures are the same ones the Android build compiles.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
CORE="$ROOT/krespot-player/src/main/cpp/automix"
HOST="$ROOT/krespot-player/src/host"
BIN="$ROOT/tools/automix/host_bench"

g++ -std=c++17 -O3 -Wall -Wextra -Wno-unused-parameter \
    -I"$CORE" -I"$ROOT/krespot-player/src/main/cpp" \
    "$HOST/automix_host_bench.cpp" \
    "$CORE/automix_native.cpp" \
    "$CORE/beat_engine.cpp" \
    "$CORE/tonal_engine.cpp" \
    "$CORE/vocal_engine.cpp" \
    "$CORE/sections_engine.cpp" \
    "$CORE/mixpoint_score.cpp" \
    "$CORE/arena.cpp" \
    "$ROOT/krespot-player/src/main/cpp/loudness/loudness_native.cpp" \
    "$CORE/neon_kernels_scalar.cpp" \
    "$CORE/kissfft/kiss_fft.c" \
    "$CORE/kissfft/kiss_fftr.c" \
    -lm -o "$BIN"

"$BIN"
