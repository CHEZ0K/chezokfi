#!/bin/bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
CORE="$ROOT/krespot-player/src/main/cpp/loudness"
HOST="$ROOT/krespot-player/src/host"
BIN="$ROOT/tools/loudness/host_bench"

g++ -std=c++17 -O3 -Wall -Wextra -Wno-unused-parameter \
    -I"$CORE" -I"$ROOT/krespot-player/src/main/cpp" \
    "$HOST/loudness_host_bench.cpp" \
    "$CORE/loudness_native.cpp" \
    -lm -o "$BIN"

"$BIN"
