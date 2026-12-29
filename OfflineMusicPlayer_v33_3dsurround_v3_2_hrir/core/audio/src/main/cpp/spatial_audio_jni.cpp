#include <jni.h>
#include <cstdint>
#include "spatial_audio_dsp.h"

using music_spatial::SpatialAudioDspEngine;

static inline SpatialAudioDspEngine* toEngine(jlong handle) {
    return reinterpret_cast<SpatialAudioDspEngine*>(handle);
}

static inline bool validateDirectBufferRange(
    jlong capacityBytes,
    jint offsetBytes,
    jint frameCount,
    jint channels,
    int bytesPerSample
) {
    if (capacityBytes <= 0 || offsetBytes < 0 || frameCount <= 0) return false;
    if (channels != 1 && channels != 2) return false;
    if ((offsetBytes % bytesPerSample) != 0) return false;
    const int64_t requiredBytes =
        static_cast<int64_t>(frameCount) * static_cast<int64_t>(channels) * static_cast<int64_t>(bytesPerSample);
    const int64_t endOffset = static_cast<int64_t>(offsetBytes) + requiredBytes;
    return endOffset <= static_cast<int64_t>(capacityBytes);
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
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeSetParameters(
    JNIEnv*,
    jobject,
    jlong handle,
    jboolean enabled,
    jint mode,
    jfloat spatialIntensity,
    jfloat bassEnhancement,
    jint routeProfile
) {
    auto* engine = toEngine(handle);
    if (engine) {
        engine->setParameters(
            enabled == JNI_TRUE,
            static_cast<int>(mode),
            static_cast<float>(spatialIntensity),
            static_cast<float>(bassEnhancement),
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
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeLoadMultiDirectionHrir(
    JNIEnv* env,
    jobject,
    jlong handle,
    jfloatArray azimuthsDeg,
    jfloatArray leftIrsFlat,
    jfloatArray rightIrsFlat,
    jint dirCount,
    jint tapCount
) {
    auto* engine = toEngine(handle);
    if (!engine) return JNI_FALSE;
    if (!azimuthsDeg || !leftIrsFlat || !rightIrsFlat || dirCount <= 0 || tapCount <= 0) {
        engine->loadMeasuredHrir(nullptr, nullptr, 0);
        return JNI_FALSE;
    }
    const jsize azLen = env->GetArrayLength(azimuthsDeg);
    const jsize lLen = env->GetArrayLength(leftIrsFlat);
    const jsize rLen = env->GetArrayLength(rightIrsFlat);
    const int64_t expectedFlat = static_cast<int64_t>(dirCount) * static_cast<int64_t>(tapCount);
    if (azLen < dirCount || lLen < expectedFlat || rLen < expectedFlat) {
        engine->loadMeasuredHrir(nullptr, nullptr, 0);
        return JNI_FALSE;
    }
    jfloat* ptrAz = env->GetFloatArrayElements(azimuthsDeg, nullptr);
    jfloat* ptrL = env->GetFloatArrayElements(leftIrsFlat, nullptr);
    jfloat* ptrR = env->GetFloatArrayElements(rightIrsFlat, nullptr);
    if (ptrAz && ptrL && ptrR) {
        engine->loadMultiDirectionHrir(
            ptrAz, ptrL, ptrR,
            static_cast<int>(dirCount),
            static_cast<int>(tapCount)
        );
    }
    if (ptrAz) env->ReleaseFloatArrayElements(azimuthsDeg, ptrAz, JNI_ABORT);
    if (ptrL) env->ReleaseFloatArrayElements(leftIrsFlat, ptrL, JNI_ABORT);
    if (ptrR) env->ReleaseFloatArrayElements(rightIrsFlat, ptrR, JNI_ABORT);
    return engine->hasMeasuredHrir() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeLoadSpatialHrirGrid(
    JNIEnv* env,
    jobject,
    jlong handle,
    jfloatArray azimuthsDeg,
    jfloatArray elevationsDeg,
    jfloatArray leftIrsFlat,
    jfloatArray rightIrsFlat,
    jint dirCount,
    jint tapCount
) {
    auto* engine = toEngine(handle);
    if (!engine) return JNI_FALSE;
    if (!azimuthsDeg || !leftIrsFlat || !rightIrsFlat || dirCount <= 0 || tapCount <= 0) {
        engine->loadMeasuredHrir(nullptr, nullptr, 0);
        return JNI_FALSE;
    }
    const jsize azLen = env->GetArrayLength(azimuthsDeg);
    const jsize elLen = elevationsDeg ? env->GetArrayLength(elevationsDeg) : dirCount;
    const jsize lLen = env->GetArrayLength(leftIrsFlat);
    const jsize rLen = env->GetArrayLength(rightIrsFlat);
    const int64_t expectedFlat = static_cast<int64_t>(dirCount) * static_cast<int64_t>(tapCount);
    if (azLen < dirCount || elLen < dirCount || lLen < expectedFlat || rLen < expectedFlat) {
        engine->loadMeasuredHrir(nullptr, nullptr, 0);
        return JNI_FALSE;
    }
    jfloat* ptrAz = env->GetFloatArrayElements(azimuthsDeg, nullptr);
    jfloat* ptrEl = elevationsDeg ? env->GetFloatArrayElements(elevationsDeg, nullptr) : nullptr;
    jfloat* ptrL = env->GetFloatArrayElements(leftIrsFlat, nullptr);
    jfloat* ptrR = env->GetFloatArrayElements(rightIrsFlat, nullptr);
    if (ptrAz && ptrL && ptrR && (!elevationsDeg || ptrEl)) {
        engine->loadSpatialHrirGrid(
            ptrAz, ptrEl, ptrL, ptrR,
            static_cast<int>(dirCount),
            static_cast<int>(tapCount)
        );
    }
    if (ptrAz) env->ReleaseFloatArrayElements(azimuthsDeg, ptrAz, JNI_ABORT);
    if (ptrEl) env->ReleaseFloatArrayElements(elevationsDeg, ptrEl, JNI_ABORT);
    if (ptrL) env->ReleaseFloatArrayElements(leftIrsFlat, ptrL, JNI_ABORT);
    if (ptrR) env->ReleaseFloatArrayElements(rightIrsFlat, ptrR, JNI_ABORT);
    return engine->hasMeasuredHrir() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeGetMeasuredHrirDirectionCount(
    JNIEnv*,
    jobject,
    jlong handle
) {
    auto* engine = toEngine(handle);
    return engine ? static_cast<jint>(engine->measuredHrirDirectionCount()) : 0;
}

JNIEXPORT jboolean JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeHasElevationHrir(
    JNIEnv*,
    jobject,
    jlong handle
) {
    auto* engine = toEngine(handle);
    return (engine && engine->hasElevationHrir()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeProcessFloat(
    JNIEnv* env,
    jobject,
    jlong handle,
    jobject inputBuffer,
    jint inputOffsetBytes,
    jobject outputBuffer,
    jint outputOffsetBytes,
    jint frameCount,
    jint inputChannels
) {
    auto* engine = toEngine(handle);
    if (!engine || !inputBuffer || !outputBuffer || frameCount <= 0) return;

    const jlong inCap = env->GetDirectBufferCapacity(inputBuffer);
    const jlong outCap = env->GetDirectBufferCapacity(outputBuffer);
    if (!validateDirectBufferRange(inCap, inputOffsetBytes, frameCount, inputChannels, static_cast<int>(sizeof(float))) ||
        !validateDirectBufferRange(outCap, outputOffsetBytes, frameCount, 2, static_cast<int>(sizeof(float)))) {
        return;
    }

    auto* rawIn = static_cast<const uint8_t*>(env->GetDirectBufferAddress(inputBuffer));
    auto* rawOut = static_cast<uint8_t*>(env->GetDirectBufferAddress(outputBuffer));
    if (!rawIn || !rawOut) return;

    const auto* inF = reinterpret_cast<const float*>(rawIn + inputOffsetBytes);
    auto* outF = reinterpret_cast<float*>(rawOut + outputOffsetBytes);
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
    jint outputOffsetBytes,
    jint frameCount,
    jint inputChannels
) {
    auto* engine = toEngine(handle);
    if (!engine || !inputBuffer || !outputBuffer || frameCount <= 0) return;

    const jlong inCap = env->GetDirectBufferCapacity(inputBuffer);
    const jlong outCap = env->GetDirectBufferCapacity(outputBuffer);
    if (!validateDirectBufferRange(inCap, inputOffsetBytes, frameCount, inputChannels, static_cast<int>(sizeof(int16_t))) ||
        !validateDirectBufferRange(outCap, outputOffsetBytes, frameCount, 2, static_cast<int>(sizeof(int16_t)))) {
        return;
    }

    auto* rawIn = static_cast<const uint8_t*>(env->GetDirectBufferAddress(inputBuffer));
    auto* rawOut = static_cast<uint8_t*>(env->GetDirectBufferAddress(outputBuffer));
    if (!rawIn || !rawOut) return;

    const auto* inS = reinterpret_cast<const int16_t*>(rawIn + inputOffsetBytes);
    auto* outS = reinterpret_cast<int16_t*>(rawOut + outputOffsetBytes);
    engine->processPcm16(inS, outS, static_cast<int>(frameCount), static_cast<int>(inputChannels));
}


JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeProcessPcm16ToFloat(
    JNIEnv* env,
    jobject,
    jlong handle,
    jobject inputBuffer,
    jint inputOffsetBytes,
    jobject outputBuffer,
    jint outputOffsetBytes,
    jint frameCount,
    jint inputChannels
) {
    auto* engine = toEngine(handle);
    if (!engine || !inputBuffer || !outputBuffer || frameCount <= 0) return;

    const jlong inCap = env->GetDirectBufferCapacity(inputBuffer);
    const jlong outCap = env->GetDirectBufferCapacity(outputBuffer);
    if (!validateDirectBufferRange(inCap, inputOffsetBytes, frameCount, inputChannels, static_cast<int>(sizeof(int16_t))) ||
        !validateDirectBufferRange(outCap, outputOffsetBytes, frameCount, 2, static_cast<int>(sizeof(float)))) {
        return;
    }

    auto* rawIn = static_cast<const uint8_t*>(env->GetDirectBufferAddress(inputBuffer));
    auto* rawOut = static_cast<uint8_t*>(env->GetDirectBufferAddress(outputBuffer));
    if (!rawIn || !rawOut) return;

    const auto* inS = reinterpret_cast<const int16_t*>(rawIn + inputOffsetBytes);
    auto* outF = reinterpret_cast<float*>(rawOut + outputOffsetBytes);
    engine->processPcm16ToFloat(inS, outF, static_cast<int>(frameCount), static_cast<int>(inputChannels));
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeProcessFloatToPcm16(
    JNIEnv* env,
    jobject,
    jlong handle,
    jobject inputBuffer,
    jint inputOffsetBytes,
    jobject outputBuffer,
    jint outputOffsetBytes,
    jint frameCount,
    jint inputChannels
) {
    auto* engine = toEngine(handle);
    if (!engine || !inputBuffer || !outputBuffer || frameCount <= 0) return;

    const jlong inCap = env->GetDirectBufferCapacity(inputBuffer);
    const jlong outCap = env->GetDirectBufferCapacity(outputBuffer);
    if (!validateDirectBufferRange(inCap, inputOffsetBytes, frameCount, inputChannels, static_cast<int>(sizeof(float))) ||
        !validateDirectBufferRange(outCap, outputOffsetBytes, frameCount, 2, static_cast<int>(sizeof(int16_t)))) {
        return;
    }

    auto* rawIn = static_cast<const uint8_t*>(env->GetDirectBufferAddress(inputBuffer));
    auto* rawOut = static_cast<uint8_t*>(env->GetDirectBufferAddress(outputBuffer));
    if (!rawIn || !rawOut) return;

    const auto* inF = reinterpret_cast<const float*>(rawIn + inputOffsetBytes);
    auto* outS = reinterpret_cast<int16_t*>(rawOut + outputOffsetBytes);
    engine->processFloatToPcm16(inF, outS, static_cast<int>(frameCount), static_cast<int>(inputChannels));
}


JNIEXPORT jboolean JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeLoadSadieBinary(
    JNIEnv* env,
    jobject,
    jlong handle,
    jbyteArray binaryBytes
) {
    auto* engine = toEngine(handle);
    if (!engine) return JNI_FALSE;
    if (!binaryBytes) {
        engine->loadMeasuredHrir(nullptr, nullptr, 0);
        return JNI_FALSE;
    }
    const jsize len = env->GetArrayLength(binaryBytes);
    if (len <= 0) {
        engine->loadMeasuredHrir(nullptr, nullptr, 0);
        return JNI_FALSE;
    }
    jbyte* ptr = env->GetByteArrayElements(binaryBytes, nullptr);
    bool ok = false;
    if (ptr) {
        ok = engine->loadSadieBinary(reinterpret_cast<const uint8_t*>(ptr), static_cast<size_t>(len), nullptr);
        env->ReleaseByteArrayElements(binaryBytes, ptr, JNI_ABORT);
    }
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeIsSadieMeasuredActive(
    JNIEnv*,
    jobject,
    jlong handle
) {
    auto* engine = toEngine(handle);
    return (engine && engine->isSadieMeasuredActive()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeGetMeasuredHrirSampleRate(
    JNIEnv*,
    jobject,
    jlong handle
) {
    auto* engine = toEngine(handle);
    return engine ? static_cast<jint>(engine->measuredHrirSampleRateHz()) : 0;
}

JNIEXPORT jint JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeGetMeasuredHrirTapCount(
    JNIEnv*,
    jobject,
    jlong handle
) {
    auto* engine = toEngine(handle);
    return engine ? static_cast<jint>(engine->measuredHrirTapCount()) : 0;
}

JNIEXPORT jint JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeGetMeasuredHrirReceiverCount(
    JNIEnv*,
    jobject,
    jlong handle
) {
    auto* engine = toEngine(handle);
    return engine ? static_cast<jint>(engine->measuredHrirReceiverCount()) : 0;
}

JNIEXPORT jlong JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeGetMeasuredHrirMemoryBytes(
    JNIEnv*,
    jobject,
    jlong handle
) {
    auto* engine = toEngine(handle);
    return engine ? static_cast<jlong>(engine->measuredHrirMemoryBytes()) : 0L;
}

JNIEXPORT jlong JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialAudioDsp_nativeGetMeasuredHrirConvolvedBlocks(
    JNIEnv*,
    jobject,
    jlong handle
) {
    auto* engine = toEngine(handle);
    return engine ? static_cast<jlong>(engine->measuredHrirConvolvedBlocks()) : 0L;
}

} // extern "C"
