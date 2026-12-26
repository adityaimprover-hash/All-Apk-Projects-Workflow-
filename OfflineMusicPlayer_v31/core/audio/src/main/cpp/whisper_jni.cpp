// On-device Whisper (whisper.cpp) JNI bridge for offline lyric transcription.
// Pure CPU inference on a 16 kHz mono float buffer; no network, no upload.
#include <jni.h>
#include <android/log.h>
#include <string>
#include <vector>
#include <sstream>
#include <cmath>

#include "whisper.h"

#define LOG_TAG "WhisperJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::string jsonEscape(const std::string &s) {
    std::string out;
    out.reserve(s.size() + 8);
    for (unsigned char c : s) {
        switch (c) {
            case '"':  out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    snprintf(buf, sizeof(buf), "\\u%04x", c);
                    out += buf;
                } else {
                    out.push_back((char) c);
                }
        }
    }
    return out;
}

bool isSpecialTokenText(const std::string &t) {
    if (t.empty()) return true;
    if (t[0] == '[' && t.back() == ']') return true;   // [_BEG_], [_TT_...]
    if (t[0] == '<' && t.back() == '>') return true;   // <|endoftext|>
    return false;
}

// Trim leading spaces of a word piece.
std::string trimLeft(const std::string &s) {
    size_t i = 0;
    while (i < s.size() && (s[i] == ' ' || s[i] == '\t')) i++;
    return s.substr(i);
}

std::string trimRight(const std::string &s) {
    size_t n = s.size();
    while (n > 0 && (s[n - 1] == ' ' || s[n - 1] == '\t' || s[n - 1] == '\n' || s[n - 1] == '\r')) n--;
    return s.substr(0, n);
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_offline_musicplayer_core_audio_whisper_WhisperEngine_nativeInit(
        JNIEnv *env, jclass, jstring modelPath) {
    if (modelPath == nullptr) return 0;
    const char *path = env->GetStringUTFChars(modelPath, nullptr);
    whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    cparams.flash_attn = false;
    whisper_context *ctx = whisper_init_from_file_with_params(path, cparams);
    env->ReleaseStringUTFChars(modelPath, path);
    if (ctx == nullptr) {
        LOGE("whisper_init_from_file_with_params failed");
        return 0;
    }
    LOGI("whisper context ready");
    return (jlong) (intptr_t) ctx;
}

JNIEXPORT void JNICALL
Java_com_offline_musicplayer_core_audio_whisper_WhisperEngine_nativeFree(
        JNIEnv *, jclass, jlong handle) {
    if (handle == 0) return;
    whisper_free((whisper_context *) (intptr_t) handle);
}

/**
 * Transcribes 16 kHz mono float PCM and returns JSON:
 * {"language":"en","confidence":0.82,"lines":[{"startMs":..,"endMs":..,"text":"..",
 *   "words":[{"text":"..","startMs":..,"endMs":..}]}]}
 */
JNIEXPORT jstring JNICALL
Java_com_offline_musicplayer_core_audio_whisper_WhisperEngine_nativeTranscribe(
        JNIEnv *env, jclass, jlong handle, jfloatArray pcmArray, jint nThreads, jstring language) {
    whisper_context *ctx = (whisper_context *) (intptr_t) handle;
    if (ctx == nullptr || pcmArray == nullptr) return env->NewStringUTF("");

    jsize n = env->GetArrayLength(pcmArray);
    std::vector<float> pcm((size_t) n);
    env->GetFloatArrayRegion(pcmArray, 0, n, pcm.data());

    std::string langStr;
    if (language != nullptr) {
        const char *l = env->GetStringUTFChars(language, nullptr);
        if (l != nullptr) {
            langStr = l;
            env->ReleaseStringUTFChars(language, l);
        }
    }

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = nThreads > 0 ? nThreads : 4;
    params.translate = false;
    params.no_context = true;
    params.single_segment = false;
    params.print_special = false;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.token_timestamps = true;   // word-level timestamps
    params.max_len = 0;
    params.language = (langStr.empty() || langStr == "auto") ? nullptr : langStr.c_str();
    params.detect_language = (langStr.empty() || langStr == "auto");

    if (whisper_full(ctx, params, pcm.data(), (int) pcm.size()) != 0) {
        LOGE("whisper_full failed");
        return env->NewStringUTF("");
    }

    const int nSegments = whisper_full_n_segments(ctx);
    const int langId = whisper_full_lang_id(ctx);
    const char *langName = langId >= 0 ? whisper_lang_str(langId) : "en";

    std::ostringstream json;
    json << "{\"language\":\"" << jsonEscape(langName ? langName : "en") << "\",";
    double probSum = 0.0;
    long probCount = 0;

    std::ostringstream lines;
    int emittedLines = 0;
    for (int i = 0; i < nSegments; ++i) {
        const int64_t t0 = whisper_full_get_segment_t0(ctx, i) * 10;  // 10ms -> ms
        const int64_t t1 = whisper_full_get_segment_t1(ctx, i) * 10;
        const char *segText = whisper_full_get_segment_text(ctx, i);
        std::string text = trimRight(segText ? segText : "");
        if (text.empty()) continue;

        const int nTokens = whisper_full_n_tokens(ctx, i);
        std::ostringstream words;
        int wordCount = 0;
        std::string currentWord;
        int64_t wordStart = 0;
        int64_t wordEnd = 0;

        auto flushWord = [&]() {
            std::string w = trimRight(trimLeft(currentWord));
            if (!w.empty()) {
                if (wordCount > 0) words << ",";
                words << "{\"text\":\"" << jsonEscape(w) << "\",\"startMs\":" << wordStart
                      << ",\"endMs\":" << (wordEnd > wordStart ? wordEnd : wordStart + 1) << "}";
                wordCount++;
            }
            currentWord.clear();
        };

        for (int j = 0; j < nTokens; ++j) {
            const char *tok = whisper_full_get_token_text(ctx, i, j);
            if (tok == nullptr) continue;
            std::string t = tok;
            if (isSpecialTokenText(t)) continue;
            whisper_token_data td = whisper_full_get_token_data(ctx, i, j);
            if (td.p > 0.0f) {
                probSum += td.p;
                probCount++;
            }
            int64_t ts = td.t0 >= 0 ? td.t0 * 10 : t0;
            int64_t te = td.t1 >= 0 ? td.t1 * 10 : t1;
            bool startsNewWord = !currentWord.empty() && !t.empty() && t[0] == ' ';
            if (startsNewWord) {
                flushWord();
            }
            if (currentWord.empty()) {
                wordStart = ts;
            }
            wordEnd = te;
            currentWord += t;
        }
        flushWord();

        if (emittedLines > 0) lines << ",";
        lines << "{\"startMs\":" << t0 << ",\"endMs\":" << (t1 > t0 ? t1 : t0 + 1)
              << ",\"text\":\"" << jsonEscape(text) << "\",\"words\":[" << words.str() << "]}";
        emittedLines++;
    }

    double confidence = probCount > 0 ? (probSum / (double) probCount) : (emittedLines > 0 ? 0.9 : 0.0);
    if (confidence > 1.0) confidence = 1.0;
    if (confidence < 0.0) confidence = 0.0;

    json << "\"confidence\":" << confidence << ",\"lines\":[" << lines.str() << "]}";
    return env->NewStringUTF(json.str().c_str());
}

} // extern "C"
