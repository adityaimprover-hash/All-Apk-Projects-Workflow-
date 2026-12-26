#include <jni.h>
#include <android/log.h>
#include <string>
#include <vector>
#include <cstring>
#include <unistd.h>
#include <sys/stat.h>

#define LOG_TAG "MusicMetadataJNI"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#ifdef HAVE_TAGLIB2
#include "fd_iostream.h"
#include <taglib/taglib.h>
#include <taglib/fileref.h>
#include <taglib/tag.h>
#include <taglib/tpropertymap.h>
#include <taglib/audioproperties.h>
#include <taglib/tbytevector.h>
#include <taglib/mpegfile.h>
#include <taglib/flacfile.h>
#include <taglib/mp4file.h>
#include <taglib/oggflacfile.h>
#include <taglib/vorbisfile.h>
#include <taglib/opusfile.h>
#include <taglib/asffile.h>
#include <taglib/apefile.h>
#include <taglib/wavfile.h>
#include <taglib/aifffile.h>
#endif

#ifdef HAVE_FFMPEG_PROBE
extern "C" {
#include <libavformat/avformat.h>
#include <libavcodec/avcodec.h>
#include <libavutil/avutil.h>
}
#endif

namespace {

struct ExtractedTrackInfo {
    std::string title;
    std::string artist;
    std::string album;
    std::string albumArtist;
    std::string genre;
    std::string composer;
    std::string discNumber;
    std::string audioCodec;
    int year = 0;
    int trackNumber = 0;
    long long durationMs = 0;
    int bitrateKbps = 0;
    int sampleRateHz = 0;
    std::vector<unsigned char> artwork;
};

#ifdef HAVE_TAGLIB2
std::string firstProp(const TagLib::PropertyMap &props, const char *key) {
    auto it = props.find(key);
    if (it != props.end() && !it->second.isEmpty()) {
        return it->second.front().to8Bit(true);
    }
    return "";
}

std::string detectTagLibCodec(TagLib::File *file) {
    if (!file) return "";
    if (dynamic_cast<TagLib::FLAC::File *>(file)) return "FLAC";
    if (dynamic_cast<TagLib::MPEG::File *>(file)) return "MP3";
    if (dynamic_cast<TagLib::Ogg::Opus::File *>(file)) return "Opus";
    if (dynamic_cast<TagLib::Ogg::Vorbis::File *>(file)) return "Vorbis";
    if (dynamic_cast<TagLib::Ogg::FLAC::File *>(file)) return "Ogg FLAC";
    if (dynamic_cast<TagLib::ASF::File *>(file)) return "WMA";
    if (dynamic_cast<TagLib::APE::File *>(file)) return "APE (Monkey's Audio)";
    if (dynamic_cast<TagLib::RIFF::WAV::File *>(file)) return "PCM WAV";
    if (dynamic_cast<TagLib::RIFF::AIFF::File *>(file)) return "PCM AIFF";
    if (auto *mp4 = dynamic_cast<TagLib::MP4::File *>(file)) {
        auto *props = mp4->audioProperties();
        if (props) {
            if (props->codec() == TagLib::MP4::Properties::ALAC) return "ALAC";
            if (props->codec() == TagLib::MP4::Properties::AAC) return "AAC";
        }
        return "MP4 Audio";
    }
    return "";
}

void readFromTagLibFileRef(const TagLib::FileRef &fileRef, ExtractedTrackInfo &out) {
    if (fileRef.isNull() || !fileRef.file()) return;

    if (const TagLib::Tag *tag = fileRef.tag()) {
        out.title = tag->title().to8Bit(true);
        out.artist = tag->artist().to8Bit(true);
        out.album = tag->album().to8Bit(true);
        out.genre = tag->genre().to8Bit(true);
        out.year = static_cast<int>(tag->year());
        out.trackNumber = static_cast<int>(tag->track());
    }

    const TagLib::PropertyMap props = fileRef.file()->properties();
    out.albumArtist = firstProp(props, "ALBUMARTIST");
    if (out.albumArtist.empty()) {
        out.albumArtist = firstProp(props, "ALBUM ARTIST");
    }
    out.composer = firstProp(props, "COMPOSER");
    out.discNumber = firstProp(props, "DISCNUMBER");

    if (const TagLib::AudioProperties *audio = fileRef.audioProperties()) {
        out.durationMs = audio->lengthInMilliseconds();
        out.bitrateKbps = audio->bitrate();
        out.sampleRateHz = audio->sampleRate();
    }

    out.audioCodec = detectTagLibCodec(fileRef.file());

    // TagLib 2.x unified embedded picture API (ID3v2 APIC, FLAC PICTURE, MP4 covr, Vorbis, WMA, APE)
    auto pictures = fileRef.complexProperties("PICTURE");
    if (!pictures.isEmpty()) {
        auto dataIt = pictures.front().find("data");
        if (dataIt != pictures.front().end()) {
            TagLib::ByteVector raw = dataIt->second.toByteVector();
            if (!raw.isEmpty()) {
                out.artwork.assign(
                    reinterpret_cast<const unsigned char *>(raw.data()),
                    reinterpret_cast<const unsigned char *>(raw.data()) + raw.size()
                );
            }
        }
    }
}
#endif

#ifdef HAVE_FFMPEG_PROBE
struct ProbeFdContext {
    int fd;
    int64_t pos;
    int64_t size;
};

static int probeReadPacket(void *opaque, uint8_t *buf, int bufSize) {
    auto *ctx = static_cast<ProbeFdContext *>(opaque);
    ssize_t n = pread64(ctx->fd, buf, static_cast<size_t>(bufSize), ctx->pos);
    if (n <= 0) return AVERROR_EOF;
    ctx->pos += n;
    return static_cast<int>(n);
}

static int64_t probeSeek(void *opaque, int64_t offset, int whence) {
    auto *ctx = static_cast<ProbeFdContext *>(opaque);
    if (whence == AVSEEK_SIZE) return ctx->size;
    int64_t next = ctx->pos;
    if (whence == SEEK_SET) next = offset;
    else if (whence == SEEK_CUR) next = ctx->pos + offset;
    else if (whence == SEEK_END) next = ctx->size + offset;
    if (next < 0) next = 0;
    if (next > ctx->size) next = ctx->size;
    ctx->pos = next;
    return ctx->pos;
}

void augmentWithFfmpegProbe(int fd, ExtractedTrackInfo &out) {
    int dupFd = dup(fd);
    if (dupFd < 0) return;

    struct stat st{};
    int64_t fileSize = (fstat(dupFd, &st) == 0) ? static_cast<int64_t>(st.st_size) : 0;
    auto *ioCtxData = new ProbeFdContext{dupFd, 0, fileSize};

    constexpr int kBufSize = 32768;
    auto *avBuf = static_cast<uint8_t *>(av_malloc(kBufSize));
    AVIOContext *avio = avio_alloc_context(
        avBuf, kBufSize, 0, ioCtxData, &probeReadPacket, nullptr, &probeSeek
    );
    AVFormatContext *fmt = avformat_alloc_context();
    fmt->pb = avio;
    fmt->flags |= AVFMT_FLAG_CUSTOM_IO;

    if (avformat_open_input(&fmt, nullptr, nullptr, nullptr) == 0) {
        if (avformat_find_stream_info(fmt, nullptr) >= 0) {
            int streamIdx = av_find_best_stream(fmt, AVMEDIA_TYPE_AUDIO, -1, -1, nullptr, 0);
            if (streamIdx >= 0) {
                AVStream *stream = fmt->streams[streamIdx];
                AVCodecParameters *par = stream->codecpar;
                const AVCodecDescriptor *desc = avcodec_descriptor_get(par->codec_id);
                if (desc && desc->name) {
                    out.audioCodec = desc->long_name ? desc->long_name : desc->name;
                }
                if (out.sampleRateHz <= 0 && par->sample_rate > 0) {
                    out.sampleRateHz = par->sample_rate;
                }
                if (out.bitrateKbps <= 0) {
                    int64_t br = par->bit_rate > 0 ? par->bit_rate : fmt->bit_rate;
                    if (br > 0) out.bitrateKbps = static_cast<int>(br / 1000);
                }
                if (out.durationMs <= 0 && fmt->duration != AV_NOPTS_VALUE && fmt->duration > 0) {
                    out.durationMs = fmt->duration / 1000;
                }
            }

            // Fill missing text tags from FFmpeg metadata dictionary (useful for AC3/DTS/AMR/WMA)
            auto readDict = [&](const char *key, std::string &target) {
                if (!target.empty()) return;
                AVDictionaryEntry *e = av_dict_get(fmt->metadata, key, nullptr, 0);
                if (e && e->value) target = e->value;
            };
            readDict("title", out.title);
            readDict("artist", out.artist);
            readDict("album", out.album);
            readDict("album_artist", out.albumArtist);
            readDict("genre", out.genre);
            readDict("composer", out.composer);
            readDict("disc", out.discNumber);
        }
        avformat_close_input(&fmt);
    } else {
        avformat_free_context(fmt);
    }

    if (avio) {
        av_freep(&avio->buffer);
        avio_context_free(&avio);
    }
    close(dupFd);
    delete ioCtxData;
}
#endif

/**
 * Converts arbitrary UTF-8 (including 4-byte emojis / supplementary Unicode planes and
 * potentially malformed legacy ID3 byte sequences) into a valid JVM jstring via UTF-16
 * surrogate pairs, completely preventing Android ART Modified-UTF-8 JNI aborts.
 */
jstring safeNewJString(JNIEnv *env, const std::string &utf8) {
    std::vector<jchar> utf16;
    utf16.reserve(utf8.size());
    const auto *data = reinterpret_cast<const uint8_t *>(utf8.data());
    const size_t len = utf8.size();
    size_t i = 0;
    while (i < len) {
        uint32_t cp = 0;
        const uint8_t c = data[i];
        if (c < 0x80) {
            cp = c;
            i += 1;
        } else if ((c & 0xE0) == 0xC0 && i + 1 < len && (data[i + 1] & 0xC0) == 0x80) {
            cp = ((c & 0x1Fu) << 6) | (data[i + 1] & 0x3Fu);
            if (cp < 0x80) cp = 0xFFFD;
            i += 2;
        } else if ((c & 0xF0) == 0xE0 && i + 2 < len &&
                   (data[i + 1] & 0xC0) == 0x80 && (data[i + 2] & 0xC0) == 0x80) {
            cp = ((c & 0x0Fu) << 12) | ((data[i + 1] & 0x3Fu) << 6) | (data[i + 2] & 0x3Fu);
            if (cp < 0x800 || (cp >= 0xD800 && cp <= 0xDFFF)) cp = 0xFFFD;
            i += 3;
        } else if ((c & 0xF8) == 0xF0 && i + 3 < len &&
                   (data[i + 1] & 0xC0) == 0x80 && (data[i + 2] & 0xC0) == 0x80 &&
                   (data[i + 3] & 0xC0) == 0x80) {
            cp = ((c & 0x07u) << 18) | ((data[i + 1] & 0x3Fu) << 12) |
                 ((data[i + 2] & 0x3Fu) << 6) | (data[i + 3] & 0x3Fu);
            if (cp < 0x10000 || cp > 0x10FFFF) cp = 0xFFFD;
            i += 4;
        } else {
            cp = 0xFFFD;
            i += 1;
        }

        if (cp <= 0xFFFF) {
            utf16.push_back(static_cast<jchar>(cp));
        } else {
            cp -= 0x10000;
            utf16.push_back(static_cast<jchar>(0xD800u + (cp >> 10)));
            utf16.push_back(static_cast<jchar>(0xDC00u + (cp & 0x3FFu)));
        }
    }
    return env->NewString(utf16.empty() ? nullptr : utf16.data(), static_cast<jsize>(utf16.size()));
}

jobject toJavaMetadata(JNIEnv *env, const ExtractedTrackInfo &info, const std::string &fallbackTitle) {
    jclass cls = env->FindClass("com/offline/musicplayer/core/metadata/RawTrackMetadata");
    if (!cls) return nullptr;

    jmethodID ctor = env->GetMethodID(
        cls,
        "<init>",
        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;"
        "Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;"
        "IIJII[B)V"
    );
    if (!ctor) {
        env->DeleteLocalRef(cls);
        return nullptr;
    }

    const std::string &finalTitle = info.title.empty() ? fallbackTitle : info.title;
    jstring jTitle = safeNewJString(env, finalTitle);
    jstring jArtist = safeNewJString(env, info.artist);
    jstring jAlbum = safeNewJString(env, info.album);
    jstring jAlbumArtist = safeNewJString(env, info.albumArtist);
    jstring jGenre = safeNewJString(env, info.genre);
    jstring jComposer = safeNewJString(env, info.composer);
    jstring jDiscNumber = safeNewJString(env, info.discNumber);
    jstring jCodec = safeNewJString(env, info.audioCodec);

    jbyteArray artArr = nullptr;
    if (!info.artwork.empty()) {
        artArr = env->NewByteArray(static_cast<jsize>(info.artwork.size()));
        if (artArr) {
            env->SetByteArrayRegion(
                artArr,
                0,
                static_cast<jsize>(info.artwork.size()),
                reinterpret_cast<const jbyte *>(info.artwork.data())
            );
        }
    }

    jobject result = env->NewObject(
        cls,
        ctor,
        jTitle,
        jArtist,
        jAlbum,
        jAlbumArtist,
        jGenre,
        jComposer,
        jDiscNumber,
        jCodec,
        static_cast<jint>(info.year),
        static_cast<jint>(info.trackNumber),
        static_cast<jlong>(info.durationMs),
        static_cast<jint>(info.bitrateKbps),
        static_cast<jint>(info.sampleRateHz),
        artArr
    );

    if (jTitle) env->DeleteLocalRef(jTitle);
    if (jArtist) env->DeleteLocalRef(jArtist);
    if (jAlbum) env->DeleteLocalRef(jAlbum);
    if (jAlbumArtist) env->DeleteLocalRef(jAlbumArtist);
    if (jGenre) env->DeleteLocalRef(jGenre);
    if (jComposer) env->DeleteLocalRef(jComposer);
    if (jDiscNumber) env->DeleteLocalRef(jDiscNumber);
    if (jCodec) env->DeleteLocalRef(jCodec);
    if (artArr) env->DeleteLocalRef(artArr);
    env->DeleteLocalRef(cls);

    return result;
}

} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_offline_musicplayer_core_metadata_TagLibMetadataReader_nativeIsTagLibAvailable(
        JNIEnv *, jobject) {
#ifdef HAVE_TAGLIB2
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_offline_musicplayer_core_metadata_TagLibMetadataReader_nativeReadFromFd(
        JNIEnv *env,
        jobject,
        jint fd,
        jstring jDisplayName,
        jstring jFallbackTitle) {
    const char *nameChars = env->GetStringUTFChars(jDisplayName, nullptr);
    const char *fallbackChars = env->GetStringUTFChars(jFallbackTitle, nullptr);

    std::string displayName = nameChars ? nameChars : "audio";
    std::string fallbackTitle = fallbackChars ? fallbackChars : "Unknown Track";

    if (nameChars) env->ReleaseStringUTFChars(jDisplayName, nameChars);
    if (fallbackChars) env->ReleaseStringUTFChars(jFallbackTitle, fallbackChars);

    ExtractedTrackInfo info;

#ifdef HAVE_TAGLIB2
    FdIOStream stream(fd, displayName);
    if (stream.isOpen()) {
        TagLib::FileRef fileRef(&stream, true, TagLib::AudioProperties::Accurate);
        readFromTagLibFileRef(fileRef, info);
    }
#endif

#ifdef HAVE_FFMPEG_PROBE
    augmentWithFfmpegProbe(fd, info);
#endif

    return toJavaMetadata(env, info, fallbackTitle);
}


extern "C" JNIEXPORT jstring JNICALL
Java_com_offline_musicplayer_core_metadata_TagLibMetadataReader_nativeGetTagLibVersion(
        JNIEnv *env, jobject) {
#ifdef HAVE_TAGLIB2
    std::string ver = std::to_string(TAGLIB_MAJOR_VERSION) + "." +
                      std::to_string(TAGLIB_MINOR_VERSION) + "." +
                      std::to_string(TAGLIB_PATCH_VERSION);
    return env->NewStringUTF(ver.c_str());
#else
    return env->NewStringUTF("UNAVAILABLE");
#endif
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_offline_musicplayer_core_metadata_TagLibMetadataReader_nativeIsFfmpegProbeAvailable(
        JNIEnv *, jobject) {
#ifdef HAVE_FFMPEG_PROBE
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}
