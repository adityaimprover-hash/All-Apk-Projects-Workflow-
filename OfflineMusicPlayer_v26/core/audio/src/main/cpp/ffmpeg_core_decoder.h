#ifndef OFFLINE_MUSIC_FFMPEG_CORE_DECODER_H
#define OFFLINE_MUSIC_FFMPEG_CORE_DECODER_H

#include <cstdint>
#include <cstring>
#include <string>
#include <vector>
#include <algorithm>
#include <unistd.h>
#include <sys/stat.h>

#ifdef HAVE_FFMPEG
extern "C" {
#include <libavformat/avformat.h>
#include <libavcodec/avcodec.h>
#include <libswresample/swresample.h>
#include <libavutil/avutil.h>
#include <libavutil/channel_layout.h>
#include <libavutil/opt.h>
}

namespace offline_audio {

struct FormatCapabilityStatus {
    std::string formatId;
    std::string demuxerName;
    std::string codecName;
    bool demuxerAvailable = false;
    bool decoderAvailable = false;
};

inline std::vector<FormatCapabilityStatus> probeCompiledCapabilities() {
    struct Spec {
        const char *id;
        const char *demuxer;
        AVCodecID codecId;
        const char *fallbackCodecName;
    };

    static const Spec kSpecs[] = {
        {"MP3",  "mp3",  AV_CODEC_ID_MP3,       "mp3"},
        {"FLAC", "flac", AV_CODEC_ID_FLAC,      "flac"},
        {"WAV",  "wav",  AV_CODEC_ID_PCM_S16LE, "pcm_s16le"},
        {"AAC",  "aac",  AV_CODEC_ID_AAC,       "aac"},
        {"M4A",  "mov",  AV_CODEC_ID_AAC,       "aac"},
        {"OGG",  "ogg",  AV_CODEC_ID_VORBIS,    "vorbis"},
        {"OPUS", "ogg",  AV_CODEC_ID_OPUS,      "opus"},
        {"WMA",  "asf",  AV_CODEC_ID_WMAV2,     "wmav2"},
        {"WMAPRO","asf", AV_CODEC_ID_WMAPRO,    "wmapro"},
        {"AIFF", "aiff", AV_CODEC_ID_PCM_S16BE, "pcm_s16be"},
        {"ALAC", "mov",  AV_CODEC_ID_ALAC,      "alac"},
        {"APE",  "ape",  AV_CODEC_ID_APE,       "ape"},
        {"AC3",  "ac3",  AV_CODEC_ID_AC3,       "ac3"},
        {"EAC3", "eac3", AV_CODEC_ID_EAC3,      "eac3"},
        {"DTS",  "dts",  AV_CODEC_ID_DTS,       "dca"},
        {"AMR",  "amr",  AV_CODEC_ID_AMR_NB,    "amrnb"},
    };

    std::vector<FormatCapabilityStatus> out;
    out.reserve(sizeof(kSpecs) / sizeof(kSpecs[0]));

    for (const auto &s : kSpecs) {
        const AVInputFormat *ifmt = av_find_input_format(s.demuxer);
        const AVCodec *dec = avcodec_find_decoder(s.codecId);
        FormatCapabilityStatus st;
        st.formatId = s.id;
        st.demuxerName = s.demuxer;
        st.demuxerAvailable = (ifmt != nullptr);
        st.decoderAvailable = (dec != nullptr);
        st.codecName = (dec && dec->name) ? dec->name : s.fallbackCodecName;
        out.push_back(st);
    }
    return out;
}

struct FdIoState {
    int fd = -1;
    int64_t pos = 0;
    int64_t size = 0;
};

static int fdReadPacket(void *opaque, uint8_t *buf, int bufSize) {
    auto *state = static_cast<FdIoState *>(opaque);
    if (state->fd < 0) return AVERROR_EOF;
    ssize_t n = pread(state->fd, buf, static_cast<size_t>(bufSize), static_cast<off_t>(state->pos));
    if (n <= 0) return AVERROR_EOF;
    state->pos += n;
    return static_cast<int>(n);
}

static int64_t fdSeek(void *opaque, int64_t offset, int whence) {
    auto *state = static_cast<FdIoState *>(opaque);
    if (whence == AVSEEK_SIZE) return state->size;
    int64_t target = state->pos;
    if (whence == SEEK_SET) target = offset;
    else if (whence == SEEK_CUR) target = state->pos + offset;
    else if (whence == SEEK_END) target = state->size + offset;
    if (target < 0) target = 0;
    if (target > state->size) target = state->size;
    state->pos = target;
    return state->pos;
}

class FfmpegSession {
public:
    FdIoState *ioState = nullptr;
    AVIOContext *avio = nullptr;
    AVFormatContext *fmtCtx = nullptr;
    AVCodecContext *codecCtx = nullptr;
    SwrContext *swrCtx = nullptr;
    AVPacket *packet = nullptr;
    AVFrame *frame = nullptr;
    int audioStreamIndex = -1;

    int sampleRate = 44100;
    int channels = 2;
    int sourceBitDepth = 16;
    bool useFloatOutput = false;
    int64_t durationUs = 0;
    std::string codecName;
    std::string containerName;

    std::vector<uint8_t> pendingPcm;
    size_t pendingOffset = 0;
    bool eofReached = false;

    ~FfmpegSession() {
        if (frame) av_frame_free(&frame);
        if (packet) av_packet_free(&packet);
        if (swrCtx) swr_free(&swrCtx);
        if (codecCtx) avcodec_free_context(&codecCtx);
        if (fmtCtx) avformat_close_input(&fmtCtx);
        if (avio) {
            av_freep(&avio->buffer);
            avio_context_free(&avio);
        }
        if (ioState) {
            if (ioState->fd >= 0) close(ioState->fd);
            delete ioState;
        }
    }

    bool initFromFd(int rawFd, std::string &errorOut) {
        int dupFd = dup(rawFd);
        if (dupFd < 0) {
            errorOut = "Unable to duplicate audio file descriptor";
            return false;
        }

        struct stat st{};
        int64_t fileSize = (fstat(dupFd, &st) == 0) ? static_cast<int64_t>(st.st_size) : 0;
        if (fileSize <= 0) {
            close(dupFd);
            errorOut = "Audio file is empty or unreadable";
            return false;
        }

        ioState = new FdIoState{dupFd, 0, fileSize};

        constexpr int kAvioBufSize = 32768;
        auto *avBuf = static_cast<uint8_t *>(av_malloc(kAvioBufSize));
        if (!avBuf) {
            errorOut = "Out of memory allocating AVIO buffer";
            return false;
        }

        avio = avio_alloc_context(avBuf, kAvioBufSize, 0, ioState, &fdReadPacket, nullptr, &fdSeek);
        if (!avio) {
            av_free(avBuf);
            errorOut = "Failed to initialize AVIOContext";
            return false;
        }

        fmtCtx = avformat_alloc_context();
        fmtCtx->pb = avio;
        fmtCtx->flags |= AVFMT_FLAG_CUSTOM_IO;

        int ret = avformat_open_input(&fmtCtx, nullptr, nullptr, nullptr);
        if (ret < 0) {
            char errBuf[128] = {0};
            av_strerror(ret, errBuf, sizeof(errBuf));
            errorOut = std::string("Unrecognized audio container: ") + errBuf;
            return false;
        }

        ret = avformat_find_stream_info(fmtCtx, nullptr);
        if (ret < 0) {
            errorOut = "Failed to inspect audio stream parameters";
            return false;
        }

        const AVCodec *decoder = nullptr;
        audioStreamIndex = av_find_best_stream(fmtCtx, AVMEDIA_TYPE_AUDIO, -1, -1, &decoder, 0);
        if (audioStreamIndex < 0 || !decoder) {
            errorOut = "No supported audio codec stream found in file";
            return false;
        }

        AVStream *stream = fmtCtx->streams[audioStreamIndex];
        codecCtx = avcodec_alloc_context3(decoder);
        if (!codecCtx) {
            errorOut = "Failed to allocate AVCodecContext";
            return false;
        }

        ret = avcodec_parameters_to_context(codecCtx, stream->codecpar);
        if (ret < 0) {
            errorOut = "Failed to copy codec parameters";
            return false;
        }

        ret = avcodec_open2(codecCtx, decoder, nullptr);
        if (ret < 0) {
            char errBuf[128] = {0};
            av_strerror(ret, errBuf, sizeof(errBuf));
            errorOut = std::string("Unsupported or corrupt audio codec: ") + errBuf;
            return false;
        }

        sampleRate = codecCtx->sample_rate > 0 ? codecCtx->sample_rate : 44100;
        int inChannels = codecCtx->ch_layout.nb_channels > 0 ? codecCtx->ch_layout.nb_channels : 2;
        channels = (inChannels == 1) ? 1 : 2;

        AVSampleFormat srcFmt = codecCtx->sample_fmt;
        int bytesPerSrcSample = av_get_bytes_per_sample(srcFmt);
        sourceBitDepth = (stream->codecpar->bits_per_raw_sample > 0)
            ? stream->codecpar->bits_per_raw_sample
            : (bytesPerSrcSample * 8);

        useFloatOutput = (bytesPerSrcSample > 2) ||
                         (srcFmt == AV_SAMPLE_FMT_FLT) ||
                         (srcFmt == AV_SAMPLE_FMT_FLTP) ||
                         (srcFmt == AV_SAMPLE_FMT_DBL) ||
                         (srcFmt == AV_SAMPLE_FMT_DBLP);

        AVSampleFormat outFmt = useFloatOutput ? AV_SAMPLE_FMT_FLT : AV_SAMPLE_FMT_S16;

        AVChannelLayout outLayout{};
        av_channel_layout_default(&outLayout, channels);

        AVChannelLayout inLayout{};
        if (codecCtx->ch_layout.nb_channels > 0) {
            av_channel_layout_copy(&inLayout, &codecCtx->ch_layout);
        } else {
            av_channel_layout_default(&inLayout, inChannels);
        }

        // Preserve original sample rate (inRate == outRate)
        ret = swr_alloc_set_opts2(
            &swrCtx,
            &outLayout, outFmt, sampleRate,
            &inLayout, srcFmt, sampleRate,
            0, nullptr
        );
        av_channel_layout_uninit(&outLayout);
        av_channel_layout_uninit(&inLayout);

        if (ret < 0 || !swrCtx || swr_init(swrCtx) < 0) {
            errorOut = "Failed to initialize libswresample audio converter";
            return false;
        }

        if (stream->duration != AV_NOPTS_VALUE && stream->duration > 0) {
            durationUs = av_rescale_q(stream->duration, stream->time_base, AV_TIME_BASE_Q);
        } else if (fmtCtx->duration != AV_NOPTS_VALUE && fmtCtx->duration > 0) {
            durationUs = fmtCtx->duration;
        } else {
            durationUs = 0;
        }

        codecName = decoder->long_name ? decoder->long_name : (decoder->name ? decoder->name : "FFmpeg");
        containerName = (fmtCtx->iformat && fmtCtx->iformat->name) ? fmtCtx->iformat->name : "unknown";

        packet = av_packet_alloc();
        frame = av_frame_alloc();
        return packet != nullptr && frame != nullptr;
    }

    bool seekToUs(int64_t targetUs) {
        if (!fmtCtx || !codecCtx || audioStreamIndex < 0) return false;
        AVStream *stream = fmtCtx->streams[audioStreamIndex];
        int64_t ts = av_rescale_q(std::max<int64_t>(0, targetUs), AV_TIME_BASE_Q, stream->time_base);
        int ret = av_seek_frame(fmtCtx, audioStreamIndex, ts, AVSEEK_FLAG_BACKWARD);
        if (ret < 0) {
            ret = avformat_seek_file(fmtCtx, audioStreamIndex, INT64_MIN, ts, ts, AVSEEK_FLAG_BACKWARD);
        }
        avcodec_flush_buffers(codecCtx);
        pendingPcm.clear();
        pendingOffset = 0;
        eofReached = false;
        return ret >= 0;
    }

    bool decodeNextFrameIntoPending() {
        pendingPcm.clear();
        pendingOffset = 0;
        int outSampleBytes = useFloatOutput ? 4 : 2;

        while (true) {
            int ret = avcodec_receive_frame(codecCtx, frame);
            if (ret == 0) {
                int outSamples = swr_get_out_samples(swrCtx, frame->nb_samples);
                if (outSamples <= 0) {
                    av_frame_unref(frame);
                    continue;
                }
                size_t neededBytes = static_cast<size_t>(outSamples) * channels * outSampleBytes;
                pendingPcm.resize(neededBytes);
                uint8_t *outPtrs[1] = { pendingPcm.data() };
                int converted = swr_convert(
                    swrCtx,
                    outPtrs,
                    outSamples,
                    const_cast<const uint8_t **>(frame->extended_data),
                    frame->nb_samples
                );
                av_frame_unref(frame);
                if (converted > 0) {
                    pendingPcm.resize(static_cast<size_t>(converted) * channels * outSampleBytes);
                    return true;
                }
                continue;
            } else if (ret == AVERROR_EOF) {
                eofReached = true;
                return false;
            } else if (ret != AVERROR(EAGAIN)) {
                eofReached = true;
                return false;
            }

            int readRet = av_read_frame(fmtCtx, packet);
            if (readRet < 0) {
                avcodec_send_packet(codecCtx, nullptr);
                continue;
            }
            if (packet->stream_index != audioStreamIndex) {
                av_packet_unref(packet);
                continue;
            }
            int sendRet = avcodec_send_packet(codecCtx, packet);
            av_packet_unref(packet);
            if (sendRet < 0 && sendRet != AVERROR(EAGAIN)) {
                continue;
            }
        }
    }

    int readPcm(uint8_t *dest, int maxBytes) {
        if (maxBytes <= 0) return 0;
        int totalWritten = 0;
        while (totalWritten < maxBytes) {
            if (pendingOffset < pendingPcm.size()) {
                size_t avail = pendingPcm.size() - pendingOffset;
                int toCopy = static_cast<int>(std::min<size_t>(avail, static_cast<size_t>(maxBytes - totalWritten)));
                std::memcpy(dest + totalWritten, pendingPcm.data() + pendingOffset, static_cast<size_t>(toCopy));
                pendingOffset += static_cast<size_t>(toCopy);
                totalWritten += toCopy;
            } else {
                if (eofReached || !decodeNextFrameIntoPending()) {
                    break;
                }
            }
        }
        return (totalWritten == 0 && eofReached) ? -1 : totalWritten;
    }
};

} // namespace offline_audio
#endif // HAVE_FFMPEG
#endif // OFFLINE_MUSIC_FFMPEG_CORE_DECODER_H
