#include <jni.h>

#include "loudness_native.h"

namespace {

const size_t MEASURE_DOUBLES = 4;

/*
 * The handle the JVM holds is the core state plus the channel count it
 * was opened with, so every chunk's frames can be derived from the
 * interleaved sample count without a second call crossing the boundary.
 */
struct LoudnessSession {
    void* core;
    int channels;
};

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_quackify_backend_player_loudness_LoudnessNative_beginMeasurement(
    JNIEnv* env,
    jobject thiz,
    jint sample_rate,
    jint channels) {
    if (sample_rate <= 0 || channels <= 0) return 0;
    void* core = loudness_begin(sample_rate, channels);
    if (core == nullptr) return 0;
    return reinterpret_cast<jlong>(new LoudnessSession{core, channels});
}

extern "C" JNIEXPORT void JNICALL
Java_com_quackify_backend_player_loudness_LoudnessNative_discard(
    JNIEnv* env,
    jobject thiz,
    jlong handle) {
    if (handle == 0) return;
    auto* session = reinterpret_cast<LoudnessSession*>(handle);
    loudness_discard(session->core);
    delete session;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_quackify_backend_player_loudness_LoudnessNative_chunkMeasurement(
    JNIEnv* env,
    jobject thiz,
    jlong handle,
    jfloatArray pcm) {
    if (handle == 0 || pcm == nullptr) return LDW_ERR_NULL;
    auto* session = reinterpret_cast<LoudnessSession*>(handle);
    const jsize samples = env->GetArrayLength(pcm);
    if (samples <= 0 || session->channels <= 0) return LDW_OK;
    const jsize frames = samples / session->channels;
    if (frames <= 0) return LDW_OK;
    jfloat* source = env->GetFloatArrayElements(pcm, nullptr);
    if (source == nullptr) return LDW_ERR_NULL;
    const int status = loudness_chunk(session->core, source, frames);
    env->ReleaseFloatArrayElements(pcm, source, JNI_ABORT);
    return status;
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_quackify_backend_player_loudness_LoudnessNative_finishMeasurement(
    JNIEnv* env,
    jobject thiz,
    jlong handle) {
    if (handle == 0) return nullptr;
    auto* session = reinterpret_cast<LoudnessSession*>(handle);
    struct LoudnessMeasure measure;
    char log_buffer[256] = {0};
    const int status = loudness_end(
        session->core, &measure, log_buffer, sizeof(log_buffer));
    delete session;

    const jdouble packed[MEASURE_DOUBLES] = {
        static_cast<jdouble>(status),
        measure.lufs,
        measure.true_peak_db,
        static_cast<jdouble>(measure.blocks),
    };
    jdoubleArray answer = env->NewDoubleArray(MEASURE_DOUBLES);
    if (answer == nullptr) return nullptr;
    env->SetDoubleArrayRegion(answer, 0, MEASURE_DOUBLES, packed);
    return answer;
}
