# Foundation of the on-device automix analysis engine. The heavy DSP
# (beat grid, key, sections, loudness) lands in later stages on this same
# library; today it carries the arena, the vendored kissfft, the NEON /
# scalar kernels and the JNI window entry.
#
# ABIs: arm64-v8a is the mandatory target; armeabi-v7a stays in for the
# low-end devices that still ship it and pays for it with half the SIMD
# width on the kernels; x86_64 is for the emulator and the host harness
# only, kept out of release packaging by the module's release abiFilters.

set(SOURCES
    automix_jni.cpp
    automix_native.cpp
    beat_engine.cpp
    tonal_engine.cpp
    vocal_engine.cpp
    sections_engine.cpp
    mixpoint_score.cpp
    arena.cpp
    ../loudness/loudness_native.cpp
    kissfft/kiss_fft.c
    kissfft/kiss_fftr.c
)

if(ANDROID_ABI STREQUAL "arm64-v8a" OR ANDROID_ABI STREQUAL "armeabi-v7a")
    list(APPEND SOURCES neon_kernels_arm.cpp)
else()
    list(APPEND SOURCES neon_kernels_scalar.cpp)
endif()

add_library(automixnative SHARED ${SOURCES})

target_compile_options(automixnative PRIVATE
    -O3
    -fvisibility=hidden
    -fno-exceptions
    -fno-rtti
    -Wall
    -Wno-unused-parameter
)
set_target_properties(automixnative PROPERTIES
    C_VISIBILITY_PRESET hidden
    CXX_VISIBILITY_PRESET hidden
)
target_include_directories(automixnative PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
target_link_libraries(automixnative PRIVATE log)
