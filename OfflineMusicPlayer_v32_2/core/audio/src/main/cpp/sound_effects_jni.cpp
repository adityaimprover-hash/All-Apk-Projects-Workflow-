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
Java_com_offline_musicplayer_core_audio_effects_NativeSoundEffectsDsp_nativeCreate(JNIEnv*, jobject) {
    auto* engine = new SoundEffectsDspEngine();
    return reinterpret_cast<jlong>(engine);
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_effects_NativeSoundEffectsDsp_nativeDestroy(JNIEnv*, jobject, jlong handle) {
    delete toSfxEngine(handle);
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_effects_NativeSoundEffectsDsp_nativeConfigure(JNIEnv*, jobject, jlong handle, jint sampleRateHz) {
    if (auto* engine = toSfxEngine(handle)) engine->configure(static_cast<int>(sampleRateHz));
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_effects_NativeSoundEffectsDsp_nativeReset(JNIEnv*, jobject, jlong handle) {
    if (auto* engine = toSfxEngine(handle)) engine->resetState();
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_effects_NativeSoundEffectsDsp_nativeSetParameters(
    JNIEnv*, jobject, jlong handle,
    jboolean masterEnabled, jboolean abBypassDry,
    jboolean concertHallEnabled, jfloat concertHallIntensity, jfloat concertHallDecay, jfloat concertHallRoomSize, jfloat concertHallWetMix,
    jboolean studioRoomEnabled, jfloat studioRoomIntensity, jfloat studioRoomAmbience,
    jboolean tubeAmpEnabled, jfloat tubeAmpIntensity, jfloat tubeAmpWarmth,
    jboolean clarityEnabled, jfloat clarityIntensity, jfloat clarityPresence,
    jboolean bassBoostEnabled, jfloat bassBoostIntensity, jfloat bassBoostDepth,
    jboolean spatialAudioActive, jint spatialAudioMode, jint routeProfile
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
    p.tubeAmpEnabled = (tubeAmpEnabled == JNI_TRUE);
    p.tubeAmpIntensity = static_cast<float>(tubeAmpIntensity);
    p.tubeAmpWarmth = static_cast<float>(tubeAmpWarmth);
    p.clarityEnabled = (clarityEnabled == JNI_TRUE);
    p.clarityIntensity = static_cast<float>(clarityIntensity);
    p.clarityPresence = static_cast<float>(clarityPresence);
    p.bassBoostEnabled = (bassBoostEnabled == JNI_TRUE);
    p.bassBoostIntensity = static_cast<float>(bassBoostIntensity);
    p.bassBoostDepth = static_cast<float>(bassBoostDepth);
    p.spatialAudioActive = (spatialAudioActive == JNI_TRUE);
    p.spatialAudioMode = static_cast<int>(spatialAudioMode);
    p.routeProfile = static_cast<int>(routeProfile);
    engine->setParameters(p);
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_effects_NativeSoundEffectsDsp_nativeProcessFloat(
    JNIEnv* env, jobject, jlong handle, jobject inputBuffer, jint inputOffsetBytes, jobject outputBuffer, jint frameCount, jint inputChannels
) {
    auto* engine = toSfxEngine(handle);
    if (!engine || !inputBuffer || !outputBuffer || frameCount <= 0) return;
    auto* rawIn = static_cast<const uint8_t*>(env->GetDirectBufferAddress(inputBuffer));
    auto* rawOut = static_cast<uint8_t*>(env->GetDirectBufferAddress(outputBuffer));
    if (!rawIn || !rawOut) return;
    engine->processFloat(reinterpret_cast<const float*>(rawIn + inputOffsetBytes), reinterpret_cast<float*>(rawOut), static_cast<int>(frameCount), static_cast<int>(inputChannels));
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_effects_NativeSoundEffectsDsp_nativeProcessPcm16(
    JNIEnv* env, jobject, jlong handle, jobject inputBuffer, jint inputOffsetBytes, jobject outputBuffer, jint frameCount, jint inputChannels
) {
    auto* engine = toSfxEngine(handle);
    if (!engine || !inputBuffer || !outputBuffer || frameCount <= 0) return;
    auto* rawIn = static_cast<const uint8_t*>(env->GetDirectBufferAddress(inputBuffer));
    auto* rawOut = static_cast<uint8_t*>(env->GetDirectBufferAddress(outputBuffer));
    if (!rawIn || !rawOut) return;
    engine->processPcm16(reinterpret_cast<const int16_t*>(rawIn + inputOffsetBytes), reinterpret_cast<int16_t*>(rawOut), static_cast<int>(frameCount), static_cast<int>(inputChannels));
}

} // extern "C"
