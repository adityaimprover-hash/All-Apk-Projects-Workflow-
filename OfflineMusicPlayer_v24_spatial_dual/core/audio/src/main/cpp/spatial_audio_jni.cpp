// JNI bridge for the independent Spatial Audio DSP engine (V24).
// Pure JNI (no Android specific headers) so the same bridge can be compiled for the host.

#include <jni.h>

#include <cstdint>
#include <string>

#include "spatial_dsp.h"

namespace {

inline offline_spatial::SpatialDsp *dspFromHandle(jlong handle) {
    return reinterpret_cast<offline_spatial::SpatialDsp *>(static_cast<intptr_t>(handle));
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialDsp_nativeCreate(JNIEnv *, jclass) {
    auto *dsp = new offline_spatial::SpatialDsp();
    return static_cast<jlong>(reinterpret_cast<intptr_t>(dsp));
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialDsp_nativeDestroy(JNIEnv *, jclass, jlong handle) {
    delete dspFromHandle(handle);
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialDsp_nativeConfigure(
        JNIEnv *, jclass, jlong handle, jint sampleRate, jint inputChannels) {
    if (auto *dsp = dspFromHandle(handle)) {
        dsp->configure(sampleRate, inputChannels);
    }
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialDsp_nativeSetParams(
        JNIEnv *, jclass, jlong handle, jboolean enabled, jfloat intensity, jfloat stereoWidth,
        jfloat surroundDepth, jfloat bassEnhance, jfloat crossfeed, jfloat azimuthDeg) {
    if (auto *dsp = dspFromHandle(handle)) {
        offline_spatial::SpatialParams p;
        p.enabled = enabled == JNI_TRUE;
        p.intensity = intensity;
        p.stereoWidth = stereoWidth;
        p.surroundDepth = surroundDepth;
        p.bassEnhance = bassEnhance;
        p.crossfeed = crossfeed;
        p.azimuthDeg = azimuthDeg;
        dsp->setParams(p);
    }
}

JNIEXPORT jboolean JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialDsp_nativeProcess(
        JNIEnv *env, jclass, jlong handle, jobject input, jobject output, jint frames) {
    auto *dsp = dspFromHandle(handle);
    if (dsp == nullptr || frames <= 0) return JNI_FALSE;
    auto *in = static_cast<const float *>(env->GetDirectBufferAddress(input));
    auto *out = static_cast<float *>(env->GetDirectBufferAddress(output));
    if (in == nullptr || out == nullptr) return JNI_FALSE;
    const jlong inCapacity = env->GetDirectBufferCapacity(input);
    const jlong outCapacity = env->GetDirectBufferCapacity(output);
    if (inCapacity < static_cast<jlong>(frames) * dsp->inputChannels() ||
        outCapacity < static_cast<jlong>(frames) * 2) {
        return JNI_FALSE;
    }
    return dsp->process(in, out, frames) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialDsp_nativeReset(JNIEnv *, jclass, jlong handle) {
    if (auto *dsp = dspFromHandle(handle)) dsp->reset();
}

JNIEXPORT jboolean JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialDsp_nativeIsBypassed(JNIEnv *, jclass, jlong handle) {
    auto *dsp = dspFromHandle(handle);
    return (dsp == nullptr || dsp->isBypassed()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialDsp_nativeLatencySamples(JNIEnv *, jclass, jlong handle) {
    auto *dsp = dspFromHandle(handle);
    return dsp == nullptr ? 0 : dsp->latencySamples();
}

JNIEXPORT jstring JNICALL
Java_com_offline_musicplayer_core_audio_spatial_NativeSpatialDsp_nativeEngineVersion(JNIEnv *env, jclass) {
    return env->NewStringUTF(offline_spatial::engineVersion());
}

} // extern "C"
