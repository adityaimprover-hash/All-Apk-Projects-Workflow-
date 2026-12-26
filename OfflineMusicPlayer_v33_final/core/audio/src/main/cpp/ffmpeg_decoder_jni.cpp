#include <jni.h>
#include <android/log.h>
#include <sstream>
#include <string>
#include <vector>
#include "ffmpeg_core_decoder.h"

#define LOG_TAG "FfmpegDecoderJNI"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

extern "C" JNIEXPORT jboolean JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeFfmpegDecoder_nativeIsAvailable(
        JNIEnv *, jclass) {
#ifdef HAVE_FFMPEG
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeFfmpegDecoder_nativeGetFfmpegVersion(
        JNIEnv *env, jclass) {
#ifdef HAVE_FFMPEG
    std::ostringstream oss;
    oss << av_version_info()
        << " (avcodec " << AV_VERSION_MAJOR(avcodec_version()) << "." << AV_VERSION_MINOR(avcodec_version())
        << ", avformat " << AV_VERSION_MAJOR(avformat_version()) << "." << AV_VERSION_MINOR(avformat_version())
        << ", swresample " << AV_VERSION_MAJOR(swresample_version()) << "." << AV_VERSION_MINOR(swresample_version())
        << ")";
    return env->NewStringUTF(oss.str().c_str());
#else
    return env->NewStringUTF("UNAVAILABLE");
#endif
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeFfmpegDecoder_nativeProbeCapabilities(
        JNIEnv *env, jclass) {
    jclass strCls = env->FindClass("java/lang/String");
#ifdef HAVE_FFMPEG
    auto caps = offline_audio::probeCompiledCapabilities();
    jobjectArray arr = env->NewObjectArray(static_cast<jsize>(caps.size()), strCls, nullptr);
    for (size_t i = 0; i < caps.size(); ++i) {
        const auto &c = caps[i];
        std::ostringstream line;
        line << c.formatId << "|"
             << c.demuxerName << "|"
             << (c.demuxerAvailable ? "1" : "0") << "|"
             << c.codecName << "|"
             << (c.decoderAvailable ? "1" : "0");
        jstring entryStr = env->NewStringUTF(line.str().c_str());
        if (entryStr) {
            env->SetObjectArrayElement(arr, static_cast<jsize>(i), entryStr);
            env->DeleteLocalRef(entryStr);
        }
    }
    return arr;
#else
    return env->NewObjectArray(0, strCls, nullptr);
#endif
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeFfmpegDecoder_nativeOpenFd(
        JNIEnv *env, jclass, jint fd, jobjectArray errorHolder) {
#ifdef HAVE_FFMPEG
    auto *session = new offline_audio::FfmpegSession();
    std::string err;
    if (!session->initFromFd(fd, err)) {
        if (errorHolder && env->GetArrayLength(errorHolder) > 0) {
            env->SetObjectArrayElement(errorHolder, 0, env->NewStringUTF(err.c_str()));
        }
        delete session;
        return 0L;
    }
    return reinterpret_cast<jlong>(session);
#else
    if (errorHolder && env->GetArrayLength(errorHolder) > 0) {
        env->SetObjectArrayElement(
            errorHolder, 0,
            env->NewStringUTF("FFmpeg 7.1 native libraries are not linked in this build")
        );
    }
    return 0L;
#endif
}

extern "C" JNIEXPORT jint JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeFfmpegDecoder_nativeGetSampleRate(
        JNIEnv *, jclass, jlong handle) {
#ifdef HAVE_FFMPEG
    auto *session = reinterpret_cast<offline_audio::FfmpegSession *>(handle);
    return session ? session->sampleRate : 0;
#else
    return 0;
#endif
}

extern "C" JNIEXPORT jint JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeFfmpegDecoder_nativeGetChannels(
        JNIEnv *, jclass, jlong handle) {
#ifdef HAVE_FFMPEG
    auto *session = reinterpret_cast<offline_audio::FfmpegSession *>(handle);
    return session ? session->channels : 0;
#else
    return 0;
#endif
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeFfmpegDecoder_nativeIsFloatOutput(
        JNIEnv *, jclass, jlong handle) {
#ifdef HAVE_FFMPEG
    auto *session = reinterpret_cast<offline_audio::FfmpegSession *>(handle);
    return (session && session->useFloatOutput) ? JNI_TRUE : JNI_FALSE;
#else
    return JNI_FALSE;
#endif
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeFfmpegDecoder_nativeGetDurationUs(
        JNIEnv *, jclass, jlong handle) {
#ifdef HAVE_FFMPEG
    auto *session = reinterpret_cast<offline_audio::FfmpegSession *>(handle);
    return session ? session->durationUs : 0L;
#else
    return 0L;
#endif
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeFfmpegDecoder_nativeGetCodecName(
        JNIEnv *env, jclass, jlong handle) {
#ifdef HAVE_FFMPEG
    auto *session = reinterpret_cast<offline_audio::FfmpegSession *>(handle);
    return env->NewStringUTF(session ? session->codecName.c_str() : "");
#else
    return env->NewStringUTF("");
#endif
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeFfmpegDecoder_nativeSeekUs(
        JNIEnv *, jclass, jlong handle, jlong positionUs) {
#ifdef HAVE_FFMPEG
    auto *session = reinterpret_cast<offline_audio::FfmpegSession *>(handle);
    return (session && session->seekToUs(positionUs)) ? JNI_TRUE : JNI_FALSE;
#else
    return JNI_FALSE;
#endif
}

extern "C" JNIEXPORT jint JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeFfmpegDecoder_nativeReadPcm(
        JNIEnv *env, jclass, jlong handle, jbyteArray buffer, jint offset, jint length) {
#ifdef HAVE_FFMPEG
    auto *session = reinterpret_cast<offline_audio::FfmpegSession *>(handle);
    if (!session || !buffer || offset < 0 || length <= 0) return -1;
    const jsize arrLen = env->GetArrayLength(buffer);
    if (offset >= arrLen) return -1;
    const jint safeLen = (length > arrLen - offset) ? (arrLen - offset) : length;
    std::vector<uint8_t> temp(static_cast<size_t>(safeLen));
    int read = session->readPcm(temp.data(), safeLen);
    if (read > 0) {
        env->SetByteArrayRegion(buffer, offset, read, reinterpret_cast<const jbyte *>(temp.data()));
    }
    return read;
#else
    return -1;
#endif
}

extern "C" JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeFfmpegDecoder_nativeClose(
        JNIEnv *, jclass, jlong handle) {
#ifdef HAVE_FFMPEG
    auto *session = reinterpret_cast<offline_audio::FfmpegSession *>(handle);
    delete session;
#endif
}
