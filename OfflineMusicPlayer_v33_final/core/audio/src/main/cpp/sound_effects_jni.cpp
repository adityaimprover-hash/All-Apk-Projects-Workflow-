#include <jni.h>
#include <cstdint>
#include "sound_effects_dsp.h"

using music_sfx::SoundEffectsDspEngine;
using music_sfx::SoundEffectsParams;

static inline SoundEffectsDspEngine* toSfxEngine(jlong handle) {
    return reinterpret_cast<SoundEffectsDspEngine*>(handle);
}

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_offline_musicplayer_core_audio_effects_NativeSoundEffectsDsp_nativeCreate(
    JNIEnv*,
    jobject
) {
    auto* engine = new SoundEffectsDspEngine();
    return reinterpret_cast<jlong>(engine);
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_effects_NativeSoundEffectsDsp_nativeDestroy(
    JNIEnv*,
    jobject,
    jlong handle
) {
    auto* engine = toSfxEngine(handle);
    delete engine;
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_effects_NativeSoundEffectsDsp_nativeConfigure(
    JNIEnv*,
    jobject,
    jlong handle,
    jint sampleRateHz
) {
    auto* engine = toSfxEngine(handle);
    if (engine) {
        engine->configure(static_cast<int>(sampleRateHz));
    }
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_effects_NativeSoundEffectsDsp_nativeReset(
    JNIEnv*,
    jobject,
    jlong handle
) {
    auto* engine = toSfxEngine(handle);
    if (engine) {
        engine->resetState();
    }
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_effects_NativeSoundEffectsDsp_nativeSetParameters(
    JNIEnv*,
    jobject,
    jlong handle,
    jboolean masterEnabled,
    jboolean abBypassDry,
    jboolean concertHallEnabled,
    jfloat concertHallIntensity,
    jfloat concertHallDecay,
    jfloat concertHallRoomSize,
    jfloat concertHallWetMix,
    jboolean studioRoomEnabled,
    jfloat studioRoomIntensity,
    jfloat studioRoomAmbience,
    jboolean largeRoomEnabled,
    jfloat largeRoomIntensity,
    jfloat largeRoomDimensions,
    jfloat largeRoomDecay,
    jboolean tubeAmpEnabled,
    jfloat tubeAmpIntensity,
    jfloat tubeAmpWarmth,
    jboolean clarityEnabled,
    jfloat clarityIntensity,
    jfloat clarityPresence,
    jboolean bassBoostEnabled,
    jfloat bassBoostIntensity,
    jfloat bassBoostDepth,
    jboolean virtualSurroundEnabled,
    jfloat virtualSurroundIntensity,
    jfloat virtualSurroundWidth,
    jboolean spatialAudioActive,
    jint spatialAudioMode
) {
    auto* engine = toSfxEngine(handle);
    if (!engine) return;
    SoundEffectsParams p;
    p.masterEnabled = (masterEnabled == JNI_TRUE);
    p.abBypassDry = (abBypassDry == JNI_TRUE);
    p.concertHallEnabled = (concertHallEnabled == JNI_TRUE);
    p.concertHallIntensity = static_cast<float>(concertHallIntensity);
    p.concertHallDecay = static_cast<float>(concertHallDecay);
    p.concertHallRoomSize = static_cast<float>(concertHallRoomSize);
    p.concertHallWetMix = static_cast<float>(concertHallWetMix);
    p.studioRoomEnabled = (studioRoomEnabled == JNI_TRUE);
    p.studioRoomIntensity = static_cast<float>(studioRoomIntensity);
    p.studioRoomAmbience = static_cast<float>(studioRoomAmbience);
    p.largeRoomEnabled = (largeRoomEnabled == JNI_TRUE);
    p.largeRoomIntensity = static_cast<float>(largeRoomIntensity);
    p.largeRoomDimensions = static_cast<float>(largeRoomDimensions);
    p.largeRoomDecay = static_cast<float>(largeRoomDecay);
    p.tubeAmpEnabled = (tubeAmpEnabled == JNI_TRUE);
    p.tubeAmpIntensity = static_cast<float>(tubeAmpIntensity);
    p.tubeAmpWarmth = static_cast<float>(tubeAmpWarmth);
    p.clarityEnabled = (clarityEnabled == JNI_TRUE);
    p.clarityIntensity = static_cast<float>(clarityIntensity);
    p.clarityPresence = static_cast<float>(clarityPresence);
    p.bassBoostEnabled = (bassBoostEnabled == JNI_TRUE);
    p.bassBoostIntensity = static_cast<float>(bassBoostIntensity);
    p.bassBoostDepth = static_cast<float>(bassBoostDepth);
    p.virtualSurroundEnabled = (virtualSurroundEnabled == JNI_TRUE);
    p.virtualSurroundIntensity = static_cast<float>(virtualSurroundIntensity);
    p.virtualSurroundWidth = static_cast<float>(virtualSurroundWidth);
    p.spatialAudioActive = (spatialAudioActive == JNI_TRUE);
    p.spatialAudioMode = static_cast<int>(spatialAudioMode);
    engine->setParameters(p);
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_effects_NativeSoundEffectsDsp_nativeProcessFloat(
    JNIEnv* env,
    jobject,
    jlong handle,
    jobject inputBuffer,
    jint inputOffsetBytes,
    jobject outputBuffer,
    jint frameCount,
    jint inputChannels
) {
    auto* engine = toSfxEngine(handle);
    if (!engine || !inputBuffer || !outputBuffer || frameCount <= 0 || inputOffsetBytes < 0) return;
    if (inputChannels != 1 && inputChannels != 2) return;
    auto* rawIn = static_cast<const uint8_t*>(env->GetDirectBufferAddress(inputBuffer));
    auto* rawOut = static_cast<uint8_t*>(env->GetDirectBufferAddress(outputBuffer));
    if (!rawIn || !rawOut) return;
    const jlong inCap = env->GetDirectBufferCapacity(inputBuffer);
    const jlong outCap = env->GetDirectBufferCapacity(outputBuffer);
    const int64_t reqInBytes = static_cast<int64_t>(inputOffsetBytes) +
        static_cast<int64_t>(frameCount) * static_cast<int64_t>(inputChannels) * 4LL;
    const int64_t reqOutBytes = static_cast<int64_t>(frameCount) * 2LL * 4LL;
    if (inCap < reqInBytes || outCap < reqOutBytes) return;
    const auto* inF = reinterpret_cast<const float*>(rawIn + inputOffsetBytes);
    auto* outF = reinterpret_cast<float*>(rawOut);
    engine->processFloat(inF, outF, static_cast<int>(frameCount), static_cast<int>(inputChannels));
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_effects_NativeSoundEffectsDsp_nativeProcessPcm16(
    JNIEnv* env,
    jobject,
    jlong handle,
    jobject inputBuffer,
    jint inputOffsetBytes,
    jobject outputBuffer,
    jint frameCount,
    jint inputChannels
) {
    auto* engine = toSfxEngine(handle);
    if (!engine || !inputBuffer || !outputBuffer || frameCount <= 0 || inputOffsetBytes < 0) return;
    if (inputChannels != 1 && inputChannels != 2) return;
    auto* rawIn = static_cast<const uint8_t*>(env->GetDirectBufferAddress(inputBuffer));
    auto* rawOut = static_cast<uint8_t*>(env->GetDirectBufferAddress(outputBuffer));
    if (!rawIn || !rawOut) return;
    const jlong inCap = env->GetDirectBufferCapacity(inputBuffer);
    const jlong outCap = env->GetDirectBufferCapacity(outputBuffer);
    const int64_t reqInBytes = static_cast<int64_t>(inputOffsetBytes) +
        static_cast<int64_t>(frameCount) * static_cast<int64_t>(inputChannels) * 2LL;
    const int64_t reqOutBytes = static_cast<int64_t>(frameCount) * 2LL * 2LL;
    if (inCap < reqInBytes || outCap < reqOutBytes) return;
    const auto* inS = reinterpret_cast<const int16_t*>(rawIn + inputOffsetBytes);
    auto* outS = reinterpret_cast<int16_t*>(rawOut);
    engine->processPcm16(inS, outS, static_cast<int>(frameCount), static_cast<int>(inputChannels));
}

} // extern "C"
