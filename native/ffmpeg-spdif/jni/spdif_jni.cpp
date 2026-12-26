#include <jni.h>
#include <android/log.h>

#include <cstdint>
#include <cstring>
#include <mutex>
#include <new>
#include <string>
#include <vector>

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/channel_layout.h>
#include <libavutil/dict.h>
#include <libavutil/error.h>
#include <libavutil/mem.h>
#include <libavutil/version.h>
}

namespace {

constexpr const char* kLogTag = "CineArkSpdif";
constexpr int kAvioBufferSize = 64 * 1024;

// Mirrors app.cineark.tv.feature.player.audio.SpdifCodecId
constexpr jint kCodecAc3 = 1;
constexpr jint kCodecEac3 = 2;
constexpr jint kCodecDts = 3;
constexpr jint kCodecDtsHd = 4;
constexpr jint kCodecTrueHd = 5;

void log_av_error(const char* stage, int errnum) {
    char errbuf[AV_ERROR_MAX_STRING_SIZE] = {0};
    av_strerror(errnum, errbuf, sizeof(errbuf));
    __android_log_print(ANDROID_LOG_ERROR, kLogTag, "%s failed: %s (%d)", stage, errbuf, errnum);
}

AVCodecID resolve_av_codec_id(jint codec_id) {
    switch (codec_id) {
        case kCodecAc3:
            return AV_CODEC_ID_AC3;
        case kCodecEac3:
            return AV_CODEC_ID_EAC3;
        case kCodecDts:
        case kCodecDtsHd:
            return AV_CODEC_ID_DTS;
        case kCodecTrueHd:
            return AV_CODEC_ID_TRUEHD;
        default:
            return AV_CODEC_ID_NONE;
    }
}

struct SpdifMuxerContext {
    std::mutex mutex;
    AVFormatContext* fmt_ctx = nullptr;
    AVIOContext* avio_ctx = nullptr;
    AVPacket* pkt = nullptr;
    std::vector<uint8_t> in_buf;
    std::vector<uint8_t> out_buf;
    int64_t pts_counter = 0;
    bool header_written = false;

    jint codec_id = 0;
    jint sample_rate = 0;
    jint channel_count = 0;
    jint dtshd_rate = 0;

    void close_ffmpeg_locked() {
        if (fmt_ctx != nullptr && header_written) {
            // Avoid emitting spurious trailing bytes on teardown; reset clears output buffer.
            av_write_trailer(fmt_ctx);
        }
        header_written = false;
        if (fmt_ctx != nullptr) {
            fmt_ctx->pb = nullptr;
            avformat_free_context(fmt_ctx);
            fmt_ctx = nullptr;
        }
        if (avio_ctx != nullptr) {
            av_freep(&avio_ctx->buffer);
            avio_context_free(&avio_ctx);
        }
        if (pkt != nullptr) {
            av_packet_free(&pkt);
        }
        out_buf.clear();
        pts_counter = 0;
    }

    bool open_ffmpeg_locked() {
        close_ffmpeg_locked();

        const AVCodecID av_codec = resolve_av_codec_id(codec_id);
        if (av_codec == AV_CODEC_ID_NONE || sample_rate <= 0 || channel_count <= 0) {
            __android_log_print(
                ANDROID_LOG_ERROR,
                kLogTag,
                "Invalid muxer params: codec=%d sampleRate=%d channels=%d dtshdRate=%d",
                codec_id,
                sample_rate,
                channel_count,
                dtshd_rate
            );
            return false;
        }

        int ret = avformat_alloc_output_context2(&fmt_ctx, nullptr, "spdif", nullptr);
        if (ret < 0 || fmt_ctx == nullptr) {
            log_av_error("avformat_alloc_output_context2(spdif)", ret);
            close_ffmpeg_locked();
            return false;
        }

        uint8_t* avio_buffer = static_cast<uint8_t*>(av_malloc(kAvioBufferSize));
        if (avio_buffer == nullptr) {
            __android_log_print(ANDROID_LOG_ERROR, kLogTag, "Failed to allocate AVIO buffer");
            close_ffmpeg_locked();
            return false;
        }

        avio_ctx = avio_alloc_context(
            avio_buffer,
            kAvioBufferSize,
            /* write_flag = */ 1,
            this,
            /* read_packet = */ nullptr,
            &SpdifMuxerContext::write_packet_cb,
            /* seek = */ nullptr
        );
        if (avio_ctx == nullptr) {
            av_free(avio_buffer);
            __android_log_print(ANDROID_LOG_ERROR, kLogTag, "avio_alloc_context failed");
            close_ffmpeg_locked();
            return false;
        }

        fmt_ctx->pb = avio_ctx;
        fmt_ctx->flags |= AVFMT_FLAG_CUSTOM_IO | AVFMT_FLAG_FLUSH_PACKETS;

        AVStream* st = avformat_new_stream(fmt_ctx, nullptr);
        if (st == nullptr) {
            __android_log_print(ANDROID_LOG_ERROR, kLogTag, "avformat_new_stream failed");
            close_ffmpeg_locked();
            return false;
        }

        st->codecpar->codec_type = AVMEDIA_TYPE_AUDIO;
        st->codecpar->codec_id = av_codec;
        st->codecpar->sample_rate = sample_rate;
#if LIBAVUTIL_VERSION_MAJOR >= 58
        av_channel_layout_default(&st->codecpar->ch_layout, channel_count);
#else
        st->codecpar->channels = channel_count;
        st->codecpar->channel_layout =
            static_cast<uint64_t>(av_get_default_channel_layout(channel_count));
#endif
        st->time_base = AVRational{1, sample_rate};

        AVDictionary* opts = nullptr;
        // Keep default 16-bit Little-Endian (matching Android AudioFormat.ENCODING_IEC61937).
        if (codec_id == kCodecDtsHd && dtshd_rate > 0) {
            const std::string rate_str = std::to_string(dtshd_rate);
            av_dict_set(&opts, "dtshd_rate", rate_str.c_str(), 0);
            av_dict_set(&opts, "dtshd_fallback_time", "-1", 0);
        }

        ret = avformat_write_header(fmt_ctx, &opts);
        av_dict_free(&opts);
        if (ret < 0) {
            log_av_error("avformat_write_header(spdif)", ret);
            close_ffmpeg_locked();
            return false;
        }
        header_written = true;

        pkt = av_packet_alloc();
        if (pkt == nullptr) {
            __android_log_print(ANDROID_LOG_ERROR, kLogTag, "av_packet_alloc failed");
            close_ffmpeg_locked();
            return false;
        }

        // Discard anything emitted during write_header.
        out_buf.clear();
        __android_log_print(
            ANDROID_LOG_INFO,
            kLogTag,
            "spdif muxer opened: codec=%d sampleRate=%d ch=%d dtshdRate=%d",
            codec_id,
            sample_rate,
            channel_count,
            dtshd_rate
        );
        return true;
    }

#if LIBAVFORMAT_VERSION_MAJOR >= 61
    static int write_packet_cb(void* opaque, const uint8_t* buf, int buf_size) {
#else
    static int write_packet_cb(void* opaque, uint8_t* buf, int buf_size) {
#endif
        if (opaque == nullptr || buf == nullptr || buf_size <= 0) {
            return 0;
        }
        auto* self = static_cast<SpdifMuxerContext*>(opaque);
        self->out_buf.insert(self->out_buf.end(), buf, buf + buf_size);
        return buf_size;
    }
};

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_app_cineark_tv_feature_player_audio_SpdifMuxer_nativeCreate(
    JNIEnv* /* env */,
    jclass /* clazz */,
    jint codec_id,
    jint sample_rate,
    jint channel_count,
    jint dtshd_rate
) {
    auto* ctx = new (std::nothrow) SpdifMuxerContext();
    if (ctx == nullptr) {
        return 0L;
    }
    ctx->codec_id = codec_id;
    ctx->sample_rate = sample_rate;
    ctx->channel_count = channel_count;
    ctx->dtshd_rate = dtshd_rate;

    bool opened = false;
    {
        std::lock_guard<std::mutex> lock(ctx->mutex);
        opened = ctx->open_ffmpeg_locked();
        if (!opened) {
            ctx->close_ffmpeg_locked();
        }
    }
    if (!opened) {
        delete ctx;
        return 0L;
    }
    return reinterpret_cast<jlong>(ctx);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_app_cineark_tv_feature_player_audio_SpdifMuxer_nativeWritePacket(
    JNIEnv* env,
    jclass /* clazz */,
    jlong handle,
    jbyteArray input,
    jint offset,
    jint length
) {
    if (handle == 0L || input == nullptr || offset < 0 || length <= 0) {
        return nullptr;
    }
    const jsize arr_len = env->GetArrayLength(input);
    if (offset > arr_len || length > arr_len - offset) {
        return nullptr;
    }

    auto* ctx = reinterpret_cast<SpdifMuxerContext*>(handle);
    std::lock_guard<std::mutex> lock(ctx->mutex);
    if (ctx->fmt_ctx == nullptr || ctx->pkt == nullptr || !ctx->header_written) {
        return nullptr;
    }

    const size_t padded_size = static_cast<size_t>(length) + AV_INPUT_BUFFER_PADDING_SIZE;
    if (ctx->in_buf.size() < padded_size) {
        ctx->in_buf.resize(padded_size);
    }
    env->GetByteArrayRegion(
        input,
        offset,
        length,
        reinterpret_cast<jbyte*>(ctx->in_buf.data())
    );
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return nullptr;
    }
    std::memset(ctx->in_buf.data() + length, 0, AV_INPUT_BUFFER_PADDING_SIZE);

    ctx->out_buf.clear();
    av_packet_unref(ctx->pkt);
    ctx->pkt->data = ctx->in_buf.data();
    ctx->pkt->size = length;
    ctx->pkt->stream_index = 0;
    ctx->pkt->pts = ctx->pts_counter;
    ctx->pkt->dts = ctx->pts_counter;
    ctx->pts_counter += 1;

    const int write_ret = av_write_frame(ctx->fmt_ctx, ctx->pkt);
    // Detach caller-owned buffer immediately before returning/clearing.
    ctx->pkt->data = nullptr;
    ctx->pkt->size = 0;
    if (write_ret < 0) {
        log_av_error("av_write_frame(spdif)", write_ret);
        ctx->out_buf.clear();
        return nullptr;
    }
    if (ctx->fmt_ctx->pb != nullptr) {
        avio_flush(ctx->fmt_ctx->pb);
    }

    const jsize out_len = static_cast<jsize>(ctx->out_buf.size());
    jbyteArray result = env->NewByteArray(out_len);
    if (result == nullptr) {
        ctx->out_buf.clear();
        return nullptr;
    }
    if (out_len > 0) {
        env->SetByteArrayRegion(
            result,
            0,
            out_len,
            reinterpret_cast<const jbyte*>(ctx->out_buf.data())
        );
    }
    ctx->out_buf.clear();
    return result;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_app_cineark_tv_feature_player_audio_SpdifMuxer_nativeReset(
    JNIEnv* /* env */,
    jclass /* clazz */,
    jlong handle
) {
    if (handle == 0L) {
        return JNI_FALSE;
    }
    auto* ctx = reinterpret_cast<SpdifMuxerContext*>(handle);
    std::lock_guard<std::mutex> lock(ctx->mutex);
    return ctx->open_ffmpeg_locked() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_app_cineark_tv_feature_player_audio_SpdifMuxer_nativeDestroy(
    JNIEnv* /* env */,
    jclass /* clazz */,
    jlong handle
) {
    if (handle == 0L) {
        return;
    }
    auto* ctx = reinterpret_cast<SpdifMuxerContext*>(handle);
    {
        std::lock_guard<std::mutex> lock(ctx->mutex);
        ctx->close_ffmpeg_locked();
    }
    delete ctx;
}
