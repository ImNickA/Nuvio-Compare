#import "CompareMedia.h"
@import Libavformat;
@import Libavcodec;
@import Libavutil;
@import Libswresample;
#include <strings.h>

// Only local, self-contained media. No network protocols or nested playlists.
static int openLocal(const char *path, AVFormatContext **src) {
    AVDictionary *opts = NULL;
    av_dict_set(&opts, "protocol_whitelist", "file", 0);
    av_dict_set(&opts, "format_whitelist", "matroska,webm,mov,mp4,m4a,3gp,3g2,mj2,avi,mpegts,flv,asf,mpeg", 0);
    av_dict_set(&opts, "probesize", "2097152", 0);
    av_dict_set(&opts, "analyzeduration", "2500000", 0);
    int ret = avformat_open_input(src, path, NULL, &opts);
    av_dict_free(&opts);
    return ret;
}
static AVCodecContext *decoder(AVStream *stream) {
    const AVCodec *codec = avcodec_find_decoder(stream->codecpar->codec_id);
    if (!codec) return NULL;
    AVCodecContext *ctx = avcodec_alloc_context3(codec);
    if (!ctx) return NULL;
    ctx->thread_count = 1;
    ctx->max_pixels = 4096 * 2304;
    ctx->pkt_timebase = stream->time_base;
    if (avcodec_parameters_to_context(ctx,stream->codecpar)<0 || avcodec_open2(ctx,codec,NULL)<0)
        avcodec_free_context(&ctx);
    return ctx;
}

int compareFrame(const char *path) {
    AVFormatContext *src = NULL;
    AVCodecContext *ctx = NULL;
    AVPacket *pkt = av_packet_alloc();
    AVFrame *frame = av_frame_alloc();
    int ok = 0;
    if (!pkt || !frame || openLocal(path,&src)<0) goto done;
    int v = av_find_best_stream(src,AVMEDIA_TYPE_VIDEO,-1,-1,NULL,0);
    if (v<0 || !(ctx=decoder(src->streams[v]))) goto done;
    for (int n=0;n<180;n++) {
        int eof = av_read_frame(src,pkt)<0;
        if (eof || pkt->stream_index==v) {
            if (avcodec_send_packet(ctx,eof ? NULL : pkt)>=0 &&
                avcodec_receive_frame(ctx,frame)==0 && !(frame->flags & AV_FRAME_FLAG_CORRUPT) &&
                frame->decode_error_flags==0) { ok=1; break; }
        }
        av_packet_unref(pkt);
        if (eof) break;
    }
done:
    av_frame_free(&frame);
    av_packet_free(&pkt);
    avcodec_free_context(&ctx);
    avformat_close_input(&src);
    return ok;
}

typedef struct {
    AVCodecContext *dec, *enc;
    AVAudioFifo *fifo;
    SwrContext *swr;
    AVPacket *packet;
    AVStream *out;
    int64_t pts;
} Audio;

static int encode(Audio *a, AVFormatContext *dst, AVFrame *frame) {
    if (avcodec_send_frame(a->enc,frame)<0) return -1;
    int ret;
    while ((ret=avcodec_receive_packet(a->enc,a->packet))>=0) {
        av_packet_rescale_ts(a->packet,a->enc->time_base,a->out->time_base);
        a->packet->stream_index=a->out->index;
        if (av_interleaved_write_frame(dst,a->packet)<0) return -1;
    }
    return ret==AVERROR(EAGAIN)||ret==AVERROR_EOF ? 0 : -1;
}

static int drain(Audio *a, AVFormatContext *dst, int final) {
    int count;
    while ((count=av_audio_fifo_size(a->fifo))>0 && (final || count>=a->enc->frame_size)) {
        int n=FFMIN(count,a->enc->frame_size);
        AVFrame *out=av_frame_alloc();
        if (!out) return -1;
        out->format=a->enc->sample_fmt;
        out->sample_rate=a->enc->sample_rate;
        out->ch_layout=(AVChannelLayout)AV_CHANNEL_LAYOUT_STEREO;
        out->nb_samples=n;
        out->pts=a->pts;
        int ok=av_frame_get_buffer(out,0)>=0 && av_audio_fifo_read(a->fifo,(void **)out->data,n)==n &&
               encode(a,dst,out)==0;
        av_frame_free(&out);
        if (!ok) return -1;
        a->pts+=n;
    }
    return final ? encode(a,dst,NULL) : 0;
}

static int convertAudio(Audio *a, AVFormatContext *dst, AVPacket *pkt) {
    if (avcodec_send_packet(a->dec,pkt)<0) return -1;
    AVFrame *in=av_frame_alloc();
    if (!in) return -1;
    int ret;
    while ((ret=avcodec_receive_frame(a->dec,in))>=0) {
        if (!a->swr) {
            if (swr_alloc_set_opts2(&a->swr,&a->enc->ch_layout,a->enc->sample_fmt,a->enc->sample_rate,
                &in->ch_layout,in->format,in->sample_rate,0,NULL)<0 || swr_init(a->swr)<0) { ret=-1; break; }
            a->pts=in->pts==AV_NOPTS_VALUE ? 0 : av_rescale_q(in->pts,a->dec->pkt_timebase,a->enc->time_base);
        }
        uint8_t *samples[2]={NULL,NULL};
        int capacity=swr_get_out_samples(a->swr,in->nb_samples);
        if (capacity<=0 || capacity>1000000 || av_samples_alloc(samples,NULL,2,capacity,a->enc->sample_fmt,0)<0) { ret=-1; break; }
        int n=swr_convert(a->swr,samples,capacity,(const uint8_t **)in->extended_data,in->nb_samples);
        int ok=n>=0 && av_audio_fifo_write(a->fifo,(void **)samples,n)==n;
        av_freep(&samples[0]);
        av_frame_unref(in);
        if (!ok || drain(a,dst,0)<0) { ret=-1; break; }
    }
    av_frame_free(&in);
    if (ret!=AVERROR_EOF && ret!=AVERROR(EAGAIN)) return -1;
    if (!pkt && !a->swr) return -1;
    return pkt ? 0 : drain(a,dst,1);
}

int compareMP4(const char *input, const char *output, int (^cancelled)(void)) {
    AVFormatContext *src=NULL,*dst=NULL;
    AVPacket *pkt=av_packet_alloc();
    Audio a={0};
    int status=-1, audio=-1, video=-1, videos=0, audios=0;
    if (!pkt || openLocal(input,&src)<0 || avformat_find_stream_info(src,NULL)<0) goto done;
    video=av_find_best_stream(src,AVMEDIA_TYPE_VIDEO,-1,-1,NULL,0);
    for (unsigned i=0;i<src->nb_streams;i++) {
        AVStream *s=src->streams[i];
        if (s->codecpar->codec_type!=AVMEDIA_TYPE_AUDIO) continue;
        AVDictionaryEntry *lang=av_dict_get(s->metadata,"language",NULL,0);
        if (lang && (!strcasecmp(lang->value,"eng") || !strcasecmp(lang->value,"en") ||
                     !strncasecmp(lang->value,"en-",3))) {
            audio=i;
            if (!(s->disposition & (AV_DISPOSITION_COMMENT|AV_DISPOSITION_VISUAL_IMPAIRED))) break;
        }
    }
    if (audio<0) { status=-2; goto done; }
    if (video<0) goto done;
    AVStream *vi=src->streams[video], *ai=src->streams[audio];
    enum AVCodecID codec=vi->codecpar->codec_id;
    if (codec!=AV_CODEC_ID_H264 && codec!=AV_CODEC_ID_HEVC) { status=-3; goto done; }
    if (avformat_alloc_output_context2(&dst,NULL,"mp4",output)<0 || !dst) goto done;
    AVStream *vo=avformat_new_stream(dst,NULL);
    a.out=avformat_new_stream(dst,NULL);
    if (!vo || !a.out || avcodec_parameters_copy(vo->codecpar,vi->codecpar)<0) goto done;
    vo->codecpar->codec_tag=codec==AV_CODEC_ID_HEVC ? MKTAG('h','v','c','1') : 0;
    vo->time_base=vi->time_base;
    vo->avg_frame_rate=vi->avg_frame_rate;
    av_dict_set(&a.out->metadata,"language","eng",0);
    if (ai->codecpar->codec_id==AV_CODEC_ID_AAC) {
        if (avcodec_parameters_copy(a.out->codecpar,ai->codecpar)<0) goto done;
        a.out->codecpar->codec_tag=0;
        a.out->time_base=ai->time_base;
    } else {
        const AVCodec *encoder=avcodec_find_encoder(AV_CODEC_ID_AAC);
        if (!encoder || !(a.dec=decoder(ai)) || !(a.enc=avcodec_alloc_context3(encoder))) goto done;
        a.enc->sample_fmt=AV_SAMPLE_FMT_FLTP;
        a.enc->sample_rate=48000;
        a.enc->ch_layout=(AVChannelLayout)AV_CHANNEL_LAYOUT_STEREO;
        a.enc->time_base=(AVRational){1,48000};
        a.enc->bit_rate=192000;
        a.enc->flags |= AV_CODEC_FLAG_GLOBAL_HEADER;
        if (avcodec_open2(a.enc,encoder,NULL)<0 || a.enc->frame_size<=0 ||
            avcodec_parameters_from_context(a.out->codecpar,a.enc)<0) goto done;
        a.out->time_base=a.enc->time_base;
        a.fifo=av_audio_fifo_alloc(a.enc->sample_fmt,2,2048);
        a.packet=av_packet_alloc();
        if (!a.fifo || !a.packet) goto done;
    }
    if (avio_open(&dst->pb,output,AVIO_FLAG_WRITE)<0 || avformat_write_header(dst,NULL)<0) goto done;
    int ret;
    int64_t firstPTS=AV_NOPTS_VALUE;
    AVRational fps=av_guess_frame_rate(src,vi,NULL);
    while (!cancelled() && (ret=av_read_frame(src,pkt))>=0) {
        int index=pkt->stream_index;
        if (index==audio || index==video) {
            if (index==audio) audios++;
            if (index==audio && a.enc) {
                if (convertAudio(&a,dst,pkt)<0) goto done;
            } else {
                AVStream *to=index==video ? vo : a.out;
                if (index==video) {
                    if (firstPTS==AV_NOPTS_VALUE) firstPTS=pkt->pts;
                    if (pkt->dts==AV_NOPTS_VALUE && fps.num>0 && fps.den>0 && pkt->pts!=AV_NOPTS_VALUE)
                        pkt->dts=firstPTS+av_rescale_q(videos-vi->codecpar->video_delay,av_inv_q(fps),vi->time_base);
                    videos++;
                }
                av_packet_rescale_ts(pkt,src->streams[index]->time_base,to->time_base);
                pkt->stream_index=to->index;
                pkt->pos=-1;
                if (av_interleaved_write_frame(dst,pkt)<0) goto done;
            }
        }
        av_packet_unref(pkt);
    }
    if (cancelled() || ret!=AVERROR_EOF || !videos || !audios || (a.enc && convertAudio(&a,dst,NULL)<0)) goto done;
    if (av_write_trailer(dst)>=0 && dst->pb->error>=0) status=0;
done:
    if (dst) { if (avio_closep(&dst->pb)<0) status=-1; avformat_free_context(dst); }
    avformat_close_input(&src);
    av_packet_free(&pkt);
    av_packet_free(&a.packet);
    avcodec_free_context(&a.dec);
    avcodec_free_context(&a.enc);
    av_audio_fifo_free(a.fifo);
    swr_free(&a.swr);
    return status;
}
