#include <jni.h>
#include <cstdint>
#include "spatial_audio_dsp.h"

using music_spatial::SpatialAudioDspEngine;

static inline SpatialAudioDspEngine* toEngine(jlong handle) {
    return reinterpret_cast<SpatialAudioDspEngine*>(handle);
}

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeCreate(
    JNIEnv*,
    jobject
) {
    auto* engine = new SpatialAudioDspEngine();
    return reinterpret_cast<jlong>(engine);
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeDestroy(
    JNIEnv*,
    jobject,
    jlong handle
) {
    auto* engine = toEngine(handle);
    delete engine;
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeConfigure(
    JNIEnv*,
    jobject,
    jlong handle,
    jint sampleRateHz
) {
    auto* engine = toEngine(handle);
    if (engine) {
        engine->configure(static_cast<int>(sampleRateHz));
    }
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeReset(
    JNIEnv*,
    jobject,
    jlong handle
) {
    auto* engine = toEngine(handle);
    if (engine) {
        engine->resetState();
    }
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeOnTrackTransition(
    JNIEnv*,
    jobject,
    jlong handle
) {
    auto* engine = toEngine(handle);
    if (engine) {
        engine->onTrackTransition();
    }
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeSetParameters(
    JNIEnv*,
    jobject,
    jlong handle,
    jboolean enabled,
    jint mode,
    jfloat spatialIntensity,
    jfloat stereoWidth,
    jfloat surroundDepth,
    jfloat frontRearPosition,
    jfloat roomSize,
    jfloat earlyReflection,
    jfloat bassEnhancement,
    jfloat crossfeed,
    jint routeProfile
) {
    auto* engine = toEngine(handle);
    if (engine) {
        engine->setParameters(
            enabled == JNI_TRUE,
            static_cast<int>(mode),
            static_cast<float>(spatialIntensity),
            static_cast<float>(stereoWidth),
            static_cast<float>(surroundDepth),
            static_cast<float>(frontRearPosition),
            static_cast<float>(roomSize),
            static_cast<float>(earlyReflection),
            static_cast<float>(bassEnhancement),
            static_cast<float>(crossfeed),
            static_cast<int>(routeProfile)
        );
    }
}

JNIEXPORT jboolean JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeLoadMeasuredHrir(
    JNIEnv* env,
    jobject,
    jlong handle,
    jfloatArray leftIr,
    jfloatArray rightIr
) {
    auto* engine = toEngine(handle);
    if (!engine) return JNI_FALSE;
    if (!leftIr || !rightIr) {
        engine->loadMeasuredHrir(nullptr, nullptr, 0);
        return JNI_FALSE;
    }
    const jsize lenL = env->GetArrayLength(leftIr);
    const jsize lenR = env->GetArrayLength(rightIr);
    const jsize len = (lenL < lenR) ? lenL : lenR;
    if (len <= 0) {
        engine->loadMeasuredHrir(nullptr, nullptr, 0);
        return JNI_FALSE;
    }
    jfloat* ptrL = env->GetFloatArrayElements(leftIr, nullptr);
    jfloat* ptrR = env->GetFloatArrayElements(rightIr, nullptr);
    if (ptrL && ptrR) {
        engine->loadMeasuredHrir(ptrL, ptrR, static_cast<int>(len));
    }
    if (ptrL) env->ReleaseFloatArrayElements(leftIr, ptrL, JNI_ABORT);
    if (ptrR) env->ReleaseFloatArrayElements(rightIr, ptrR, JNI_ABORT);
    return engine->hasMeasuredHrir() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeLoadMultiPositionHrir(
    JNIEnv* env,
    jobject,
    jlong handle,
    jint positionCount,
    jint tapCount,
    jint provenance,
    jfloatArray leftTapsFlat,
    jfloatArray rightTapsFlat
) {
    auto* engine = toEngine(handle);
    if (!engine) return JNI_FALSE;
    if (!leftTapsFlat || !rightTapsFlat || positionCount <= 0 || tapCount < 16) {
        engine->loadMultiPositionHrir(0, 0, music_spatial::kHrirProvenanceNone, nullptr, nullptr);
        return JNI_FALSE;
    }
    const jsize expected = static_cast<jsize>(positionCount) * static_cast<jsize>(tapCount);
    if (env->GetArrayLength(leftTapsFlat) < expected || env->GetArrayLength(rightTapsFlat) < expected) {
        return JNI_FALSE;
    }
    jfloat* ptrL = env->GetFloatArrayElements(leftTapsFlat, nullptr);
    jfloat* ptrR = env->GetFloatArrayElements(rightTapsFlat, nullptr);
    bool ok = false;
    if (ptrL && ptrR) {
        ok = engine->loadMultiPositionHrir(
            static_cast<int>(positionCount),
            static_cast<int>(tapCount),
            static_cast<int>(provenance),
            ptrL,
            ptrR
        );
    }
    if (ptrL) env->ReleaseFloatArrayElements(leftTapsFlat, ptrL, JNI_ABORT);
    if (ptrR) env->ReleaseFloatArrayElements(rightTapsFlat, ptrR, JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeProcessFloat(
    JNIEnv* env,
    jobject,
    jlong handle,
    jobject inputBuffer,
    jint inputOffsetBytes,
    jobject outputBuffer,
    jint frameCount,
    jint inputChannels
) {
    auto* engine = toEngine(handle);
    if (!engine || !inputBuffer || !outputBuffer || frameCount <= 0) return;

    auto* rawIn = static_cast<const uint8_t*>(env->GetDirectBufferAddress(inputBuffer));
    auto* rawOut = static_cast<uint8_t*>(env->GetDirectBufferAddress(outputBuffer));
    if (!rawIn || !rawOut) return;

    const auto* inF = reinterpret_cast<const float*>(rawIn + inputOffsetBytes);
    auto* outF = reinterpret_cast<float*>(rawOut);
    engine->processFloat(inF, outF, static_cast<int>(frameCount), static_cast<int>(inputChannels));
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeProcessPcm16(
    JNIEnv* env,
    jobject,
    jlong handle,
    jobject inputBuffer,
    jint inputOffsetBytes,
    jobject outputBuffer,
    jint frameCount,
    jint inputChannels
) {
    auto* engine = toEngine(handle);
    if (!engine || !inputBuffer || !outputBuffer || frameCount <= 0) return;

    auto* rawIn = static_cast<const uint8_t*>(env->GetDirectBufferAddress(inputBuffer));
    auto* rawOut = static_cast<uint8_t*>(env->GetDirectBufferAddress(outputBuffer));
    if (!rawIn || !rawOut) return;

    const auto* inS = reinterpret_cast<const int16_t*>(rawIn + inputOffsetBytes);
    auto* outS = reinterpret_cast<int16_t*>(rawOut);
    engine->processPcm16(inS, outS, static_cast<int>(frameCount), static_cast<int>(inputChannels));
}

} // extern "C"
