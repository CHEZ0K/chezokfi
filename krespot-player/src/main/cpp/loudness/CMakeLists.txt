# The volume normalizer's own engine: BS.1770-4 K-weighting, block
# gating and true peak, with no code shared with the automix engine
# beyond this build invocation. Flags match the module's other native
# targets; the biquads and the gating are plain C++ the compilers'
# autovectorizers already handle, measured in the host harness before
# any NEON hand-tuning is earned.
#
# -ffast-math is deliberately absent here: the measurement carries
# decibel answers the limiter trusts, and reordered summations are the
# kind of quiet drift the golden fixtures exist to catch.

set(SOURCES
    loudness_jni.cpp
    loudness_native.cpp
)

add_library(loudnessnative SHARED ${SOURCES})

target_compile_options(loudnessnative PRIVATE
    -O3
    -fvisibility=hidden
    -fno-exceptions
    -fno-rtti
    -Wall
    -Wno-unused-parameter
)
set_target_properties(loudnessnative PROPERTIES
    C_VISIBILITY_PRESET hidden
    CXX_VISIBILITY_PRESET hidden
)
target_link_libraries(loudnessnative PRIVATE log)
