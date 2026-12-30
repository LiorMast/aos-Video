// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

/*
 * How loud each pitch band is in parts of the sound of a video (SoundBands.java). FFmpeg reads the file
 * through Java (FileSource.java), so that every protocol of the app works, and only the parts it needs.
 */

#include <jni.h>
#include <math.h>
#include <stdlib.h>

#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/channel_layout.h>
#include <libavutil/tx.h>
#include <libswresample/swresample.h>

// as in SoundBands.java
#define BANDS 32
#define PER_SECOND 8
#define FINE 0
#define NO_SOUND 1
#define UNREADABLE 2

#define LOWEST_HZ 100
#define HIGHEST_HZ 4500
// enough for the highest band
#define RATE 11025
#define WINDOW 4096
// a smaller one asks a server on the network too often
#define BUFFER (128 * 1024)

/* The file, as Java reads it. */
typedef struct {
    JNIEnv *env;
    jobject file;
    jmethodID read_at;
    jbyteArray buffer;
    int64_t position;
    int64_t size;
} Source;

static int read_source(void *opaque, uint8_t *to, int count) {
    Source *s = opaque;
    JNIEnv *env = s->env;
    if (s->position >= s->size) return AVERROR_EOF;
    // an exception stays until Java gets it: nothing more is read
    if ((*env)->ExceptionCheck(env)) return AVERROR_EXTERNAL;
    if (count > BUFFER) count = BUFFER;
    int read = (*env)->CallIntMethod(env, s->file, s->read_at, (jlong) s->position, s->buffer, (jint) count);
    if ((*env)->ExceptionCheck(env)) return AVERROR_EXTERNAL;
    if (read <= 0) return AVERROR_EOF;
    (*env)->GetByteArrayRegion(env, s->buffer, 0, read, (jbyte *) to);
    s->position += read;
    return read;
}

static int64_t seek_source(void *opaque, int64_t to, int whence) {
    Source *s = opaque;
    switch (whence & ~AVSEEK_FORCE) {
        case AVSEEK_SIZE: return s->size;
        case SEEK_SET: break;
        case SEEK_CUR: to += s->position; break;
        case SEEK_END: to += s->size; break;
        default: return AVERROR(EINVAL);
    }
    if (to < 0) return AVERROR(EINVAL);
    return s->position = to;
}

/* What turns sound into bands. */
typedef struct {
    AVTXContext *tx;
    av_tx_fn transform;
    float *in;
    AVComplexFloat *out;
    float window[WINDOW];
    int edges[BANDS + 1]; // where each band starts in out
} Analysis;

static int open_analysis(Analysis *a) {
    float scale = 1;
    a->in = av_malloc(WINDOW * sizeof(float));
    a->out = av_malloc((WINDOW / 2 + 1) * sizeof(AVComplexFloat));
    if (!a->in || !a->out || av_tx_init(&a->tx, &a->transform, AV_TX_FLOAT_RDFT, 0, WINDOW, &scale, 0) < 0) return 0;
    for (int i = 0; i < WINDOW; i++) a->window[i] = 0.5f - 0.5f * cosf(2 * (float) M_PI * i / WINDOW);
    for (int b = 0; b <= BANDS; b++) {
        double hz = LOWEST_HZ * pow((double) HIGHEST_HZ / LOWEST_HZ, (double) b / BANDS);
        a->edges[b] = (int) lround(hz * WINDOW / RATE);
        if (b > 0 && a->edges[b] <= a->edges[b - 1]) a->edges[b] = a->edges[b - 1] + 1;
    }
    return 1;
}

static void close_analysis(Analysis *a) {
    av_tx_uninit(&a->tx);
    av_free(a->in);
    av_free(a->out);
}

/* bands gets BANDS values for each moment there is enough sound for. */
static void analyse(Analysis *a, const float *sound, int count, uint8_t *bands, int moments) {
    for (int m = 0; m < moments; m++) {
        int from = (int) ((int64_t) m * RATE / PER_SECOND);
        if (from + WINDOW / 2 > count) return;
        for (int i = 0; i < WINDOW; i++) a->in[i] = from + i < count ? sound[from + i] * a->window[i] : 0;
        a->transform(a->tx, a->out, a->in, sizeof(float));
        for (int b = 0; b < BANDS; b++) {
            double power = 0;
            for (int k = a->edges[b]; k < a->edges[b + 1]; k++) power += a->out[k].re * a->out[k].re + a->out[k].im * a->out[k].im;
            double db = 10 * log10(power / ((double) WINDOW * WINDOW) + 1e-13);
            long value = lround((db + 120) * 2);
            bands[m * BANDS + b] = value < 1 ? 1 : value > 255 ? 255 : value; // 0 is no sound at all
        }
    }
}

/* The one that is read; the others are left out. -1 without any. */
static int find_audio(AVFormatContext *format) {
    int found = -1;
    for (unsigned i = 0; i < format->nb_streams; i++) {
        if (found < 0 && format->streams[i]->codecpar->codec_type == AVMEDIA_TYPE_AUDIO) found = (int) i;
        else format->streams[i]->discard = AVDISCARD_ALL;
    }
    return found;
}

static AVCodecContext *open_decoder(AVStream *stream) {
    const AVCodec *decoder = avcodec_find_decoder(stream->codecpar->codec_id);
    AVCodecContext *codec = decoder ? avcodec_alloc_context3(decoder) : NULL;
    if (!codec) return NULL;
    codec->pkt_timebase = stream->time_base;
    codec->thread_count = 1;
    if (avcodec_parameters_to_context(codec, stream->codecpar) < 0 || avcodec_open2(codec, decoder, NULL) < 0) avcodec_free_context(&codec);
    return codec;
}

static SwrContext *open_resampler(AVFrame *frame) {
    SwrContext *swr = NULL;
    AVChannelLayout mono = AV_CHANNEL_LAYOUT_MONO;
    if (frame->ch_layout.order == AV_CHANNEL_ORDER_UNSPEC) av_channel_layout_default(&frame->ch_layout, frame->ch_layout.nb_channels);
    if (swr_alloc_set_opts2(&swr, &mono, AV_SAMPLE_FMT_FLT, RATE, &frame->ch_layout, frame->format, frame->sample_rate, 0, NULL) < 0
            || swr_init(swr) < 0) swr_free(&swr);
    return swr;
}

/* Decodes from where the file is, one channel at RATE. Returns how many of the wanted samples there are. */
static int decode(AVFormatContext *format, int stream, AVCodecContext *codec, AVPacket *packet, AVFrame *frame, float *sound, int wanted) {
    SwrContext *swr = NULL;
    int format_of_swr = 0, rate_of_swr = 0, channels_of_swr = 0;
    int count = 0;
    int more = 1;
    while (more && count < wanted) {
        more = av_read_frame(format, packet) >= 0;
        if (more && packet->stream_index != stream) {
            av_packet_unref(packet);
            continue;
        }
        avcodec_send_packet(codec, more ? packet : NULL);
        av_packet_unref(packet);
        while (count < wanted && avcodec_receive_frame(codec, frame) >= 0) {
            // the sound may change on the way, to fewer channels for one: the old resampler would read missing ones
            if (!swr || frame->format != format_of_swr || frame->sample_rate != rate_of_swr
                    || frame->ch_layout.nb_channels != channels_of_swr) {
                swr_free(&swr);
                if (!(swr = open_resampler(frame))) break;
                format_of_swr = frame->format;
                rate_of_swr = frame->sample_rate;
                channels_of_swr = frame->ch_layout.nb_channels;
            }
            uint8_t *at = (uint8_t *) (sound + count);
            int made = swr_convert(swr, &at, wanted - count, (const uint8_t **) frame->extended_data, frame->nb_samples);
            if (made > 0) count += made;
        }
        av_frame_unref(frame);
    }
    avcodec_flush_buffers(codec); // also after the end of the file
    swr_free(&swr);
    return count;
}

/* seconds: how long each part is. They are spread evenly, the first one at the start, the last one at the end. */
static int read_bands(AVFormatContext *format, const jint *seconds, int parts, uint8_t *bands, int moments) {
    int stream = find_audio(format);
    if (stream < 0) { // some formats tell their streams only while they are read
        for (unsigned i = 0; i < format->nb_streams; i++) format->streams[i]->discard = AVDISCARD_DEFAULT;
        if (avformat_find_stream_info(format, NULL) < 0) return UNREADABLE;
        if ((stream = find_audio(format)) < 0) return NO_SOUND;
    }
    AVStream *st = format->streams[stream];
    if (!st->codecpar->sample_rate || !st->codecpar->ch_layout.nb_channels) avformat_find_stream_info(format, NULL);
    AVCodecContext *codec = open_decoder(st);
    if (!codec) return UNREADABLE;

    int64_t duration = format->duration != AV_NOPTS_VALUE ? format->duration
            : st->duration != AV_NOPTS_VALUE ? av_rescale_q(st->duration, st->time_base, AV_TIME_BASE_Q) : 0;
    int64_t start = st->start_time != AV_NOPTS_VALUE ? st->start_time : 0;
    int longest = 0;
    for (int i = 0; i < parts; i++) if (seconds[i] > longest) longest = seconds[i];
    float *sound = av_malloc((longest + 1) * RATE * sizeof(float));
    AVPacket *packet = av_packet_alloc();
    AVFrame *frame = av_frame_alloc();
    Analysis analysis = {0};
    int result = UNREADABLE;
    if (sound && packet && frame && open_analysis(&analysis)) {
        for (int part = 0, moment = 0; part < parts; moment += seconds[part++] * PER_SECOND) {
            if (moment + seconds[part] * PER_SECOND > moments) break;
            if (part > 0) {
                int64_t length = seconds[part] * (int64_t) AV_TIME_BASE;
                int64_t from = part == parts - 1 ? duration - length : duration * part / (parts - 1) - length / 2;
                from = av_rescale_q(from < 0 ? 0 : from, AV_TIME_BASE_Q, st->time_base) + start;
                if (av_seek_frame(format, stream, from, AVSEEK_FLAG_BACKWARD) < 0) continue;
            }
            // one second more: the last moments reach beyond the part
            int count = decode(format, stream, codec, packet, frame, sound, (seconds[part] + 1) * RATE);
            if (count > 0) result = FINE;
            analyse(&analysis, sound, count, bands + moment * BANDS, seconds[part] * PER_SECOND);
        }
    }
    close_analysis(&analysis);
    av_frame_free(&frame);
    av_packet_free(&packet);
    av_free(sound);
    avcodec_free_context(&codec);
    return result;
}

JNIEXPORT jint JNICALL Java_com_archos_mediacenter_video_recommendations_SoundBands_nativeRead(JNIEnv *env, jclass clazz,
        jobject file, jlong size, jintArray java_seconds, jbyteArray java_bands) {
    Source source = {env, file, (*env)->GetMethodID(env, (*env)->GetObjectClass(env, file), "readAt", "(J[BI)I"),
            (*env)->NewByteArray(env, BUFFER), 0, size};
    if (!source.read_at || !source.buffer) return UNREADABLE;
    int length = (*env)->GetArrayLength(env, java_bands);
    int parts = (*env)->GetArrayLength(env, java_seconds);
    jint *seconds = (*env)->GetIntArrayElements(env, java_seconds, NULL);
    uint8_t *bands = calloc(length, 1);
    AVFormatContext *format = avformat_alloc_context();
    unsigned char *buffer = av_malloc(BUFFER);
    AVIOContext *io = buffer ? avio_alloc_context(buffer, BUFFER, 0, &source, read_source, NULL, seek_source) : NULL;
    int result = UNREADABLE;
    if (seconds && bands && format && io) {
        format->pb = io;
        format->probesize = 1 << 20;
        format->max_analyze_duration = AV_TIME_BASE;
        // frees format when it fails
        if (avformat_open_input(&format, NULL, NULL, NULL) >= 0) result = read_bands(format, seconds, parts, bands, length / BANDS);
        if ((*env)->ExceptionCheck(env)) result = UNREADABLE;
        else if (result == FINE) (*env)->SetByteArrayRegion(env, java_bands, 0, length, (jbyte *) bands);
    }
    avformat_close_input(&format);
    if (io) {
        av_freep(&io->buffer); // may be another one by now
        avio_context_free(&io);
    } else {
        av_free(buffer);
    }
    free(bands);
    if (seconds) (*env)->ReleaseIntArrayElements(env, java_seconds, seconds, JNI_ABORT);
    return result;
}
