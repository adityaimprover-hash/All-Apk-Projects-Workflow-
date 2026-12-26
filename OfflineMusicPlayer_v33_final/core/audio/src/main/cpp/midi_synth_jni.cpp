#include <jni.h>
#include <cstdint>
#include <cstring>
#include <vector>
#include <algorithm>

#ifdef HAVE_TINYSOUNDFONT
#define TSF_IMPLEMENTATION
#include "tsf.h"
#define TML_IMPLEMENTATION
#include "tml.h"

namespace {

struct MidiSession {
    tsf *synth = nullptr;
    tml_message *head = nullptr;
    tml_message *cursor = nullptr;
    int sampleRate = 44100;
    double currentMs = 0.0;
    double durationMs = 0.0;

    ~MidiSession() {
        if (head) tml_free(head);
        if (synth) tsf_close(synth);
    }

    bool init(const uint8_t *midiData, size_t midiLen, const uint8_t *sf2Data, size_t sf2Len) {
        head = tml_load_memory(midiData, static_cast<int>(midiLen));
        if (!head) return false;

        synth = tsf_load_memory(sf2Data, static_cast<int>(sf2Len));
        if (!synth) return false;

        tsf_channel_set_bank_preset(synth, 9, 128, 0); // GM percussion channel
        tsf_set_output(synth, TSF_STEREO_INTERLEAVED, sampleRate, 0.0f);

        unsigned int totalMs = 0;
        tml_get_info(head, nullptr, nullptr, nullptr, nullptr, &totalMs);
        durationMs = static_cast<double>(totalMs) + 500.0; // short release tail
        cursor = head;
        currentMs = 0.0;
        return true;
    }

    void applyMessage(const tml_message *msg) {
        switch (msg->type) {
            case TML_PROGRAM_CHANGE:
                tsf_channel_set_presetnumber(synth, msg->channel, msg->program, msg->channel == 9);
                break;
            case TML_NOTE_ON:
                tsf_channel_note_on(synth, msg->channel, msg->key, msg->velocity / 127.0f);
                break;
            case TML_NOTE_OFF:
                tsf_channel_note_off(synth, msg->channel, msg->key);
                break;
            case TML_PITCH_BEND:
                tsf_channel_set_pitchwheel(synth, msg->channel, msg->pitch_bend);
                break;
            case TML_CONTROL_CHANGE:
                tsf_channel_midi_control(synth, msg->channel, msg->control, msg->control_value);
                break;
            default:
                break;
        }
    }

    void seekToUs(int64_t targetUs) {
        if (!synth || !head) return;
        tsf_reset(synth);
        tsf_channel_set_bank_preset(synth, 9, 128, 0);
        double targetMs = std::max(0.0, static_cast<double>(targetUs) / 1000.0);
        cursor = head;
        while (cursor && cursor->time < targetMs) {
            if (cursor->type != TML_NOTE_ON && cursor->type != TML_NOTE_OFF) {
                applyMessage(cursor);
            }
            cursor = cursor->next;
        }
        currentMs = targetMs;
    }

    int readFloatPcm(uint8_t *dest, int maxBytes) {
        if (!synth || currentMs >= durationMs) return -1;
        constexpr int kFrameBytes = 2 * sizeof(float); // stereo float
        int totalFrames = maxBytes / kFrameBytes;
        if (totalFrames <= 0) return 0;

        auto *outFloats = reinterpret_cast<float *>(dest);
        int framesRendered = 0;

        while (framesRendered < totalFrames && currentMs < durationMs) {
            int chunk = std::min(64, totalFrames - framesRendered);
            double chunkMs = (static_cast<double>(chunk) * 1000.0) / static_cast<double>(sampleRate);
            currentMs += chunkMs;

            while (cursor && cursor->time <= currentMs) {
                applyMessage(cursor);
                cursor = cursor->next;
            }

            tsf_render_float(synth, outFloats + (framesRendered * 2), chunk, 0);
            framesRendered += chunk;
        }

        return framesRendered > 0 ? framesRendered * kFrameBytes : -1;
    }
};

} // namespace
#endif // HAVE_TINYSOUNDFONT

extern "C" JNIEXPORT jboolean JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeMidiDecoder_nativeIsAvailable(
        JNIEnv *, jclass) {
#ifdef HAVE_TINYSOUNDFONT
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeMidiDecoder_nativeOpen(
        JNIEnv *env, jclass, jbyteArray midiBytes, jbyteArray sf2Bytes) {
#ifdef HAVE_TINYSOUNDFONT
    if (!midiBytes || !sf2Bytes) return 0L;
    jsize midiLen = env->GetArrayLength(midiBytes);
    jsize sf2Len = env->GetArrayLength(sf2Bytes);
    if (midiLen <= 0 || sf2Len <= 0) return 0L;

    std::vector<uint8_t> midiBuf(static_cast<size_t>(midiLen));
    std::vector<uint8_t> sf2Buf(static_cast<size_t>(sf2Len));
    env->GetByteArrayRegion(midiBytes, 0, midiLen, reinterpret_cast<jbyte *>(midiBuf.data()));
    env->GetByteArrayRegion(sf2Bytes, 0, sf2Len, reinterpret_cast<jbyte *>(sf2Buf.data()));

    auto *session = new MidiSession();
    if (!session->init(midiBuf.data(), midiBuf.size(), sf2Buf.data(), sf2Buf.size())) {
        delete session;
        return 0L;
    }
    return reinterpret_cast<jlong>(session);
#else
    return 0L;
#endif
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeMidiDecoder_nativeGetDurationUs(
        JNIEnv *, jclass, jlong handle) {
#ifdef HAVE_TINYSOUNDFONT
    auto *session = reinterpret_cast<MidiSession *>(handle);
    return session ? static_cast<jlong>(session->durationMs * 1000.0) : 0L;
#else
    return 0L;
#endif
}

extern "C" JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeMidiDecoder_nativeSeekUs(
        JNIEnv *, jclass, jlong handle, jlong positionUs) {
#ifdef HAVE_TINYSOUNDFONT
    auto *session = reinterpret_cast<MidiSession *>(handle);
    if (session) session->seekToUs(positionUs);
#endif
}

extern "C" JNIEXPORT jint JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeMidiDecoder_nativeReadFloatPcm(
        JNIEnv *env, jclass, jlong handle, jbyteArray buffer, jint offset, jint length) {
#ifdef HAVE_TINYSOUNDFONT
    auto *session = reinterpret_cast<MidiSession *>(handle);
    if (!session || !buffer || offset < 0 || length <= 0) return -1;
    const jsize arrLen = env->GetArrayLength(buffer);
    if (offset >= arrLen) return -1;
    const jint safeLen = (length > arrLen - offset) ? (arrLen - offset) : length;
    std::vector<uint8_t> temp(static_cast<size_t>(safeLen));
    int read = session->readFloatPcm(temp.data(), safeLen);
    if (read > 0) {
        env->SetByteArrayRegion(buffer, offset, read, reinterpret_cast<const jbyte *>(temp.data()));
    }
    return read;
#else
    return -1;
#endif
}

extern "C" JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeMidiDecoder_nativeClose(
        JNIEnv *, jclass, jlong handle) {
#ifdef HAVE_TINYSOUNDFONT
    auto *session = reinterpret_cast<MidiSession *>(handle);
    delete session;
#endif
}


extern "C" JNIEXPORT jint JNICALL
Java_com_offline_musicplayer_core_audio_decoder_NativeMidiDecoder_nativeValidateSoundFont(
        JNIEnv *env, jclass, jbyteArray sf2Bytes) {
#ifdef HAVE_TINYSOUNDFONT
    if (!sf2Bytes) return -1;
    jsize sf2Len = env->GetArrayLength(sf2Bytes);
    if (sf2Len <= 0) return -1;

    std::vector<uint8_t> sf2Buf(static_cast<size_t>(sf2Len));
    env->GetByteArrayRegion(sf2Bytes, 0, sf2Len, reinterpret_cast<jbyte *>(sf2Buf.data()));

    tsf *synth = tsf_load_memory(sf2Buf.data(), static_cast<int>(sf2Buf.size()));
    if (!synth) return -1;

    int presetCount = tsf_get_presetcount(synth);
    tsf_close(synth);
    return static_cast<jint>(presetCount);
#else
    return -1;
#endif
}
