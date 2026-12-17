package com.cozyting.miplay.host;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;

import java.nio.ByteBuffer;

/** AAC-LC 48 kHz stereo 256 kbps; emits one raw AU per 1024-frame block. */
final class AacEncoder {
    interface Sink { void onAu(byte[] au); }

    private final MediaCodec codec;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    private final Sink sink;
    private long frames = 0;

    AacEncoder(Sink sink) throws Exception {
        this.sink = sink;
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 48000, 2);
        f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        f.setInteger(MediaFormat.KEY_BIT_RATE, 256000);
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1024 * 4 * 2);
        codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        codec.start();
    }

    synchronized void encode(byte[] pcm, int len) {
        int in = codec.dequeueInputBuffer(20000);
        if (in >= 0) {
            ByteBuffer bb = codec.getInputBuffer(in);
            if (bb != null) {
                bb.clear();
                bb.put(pcm, 0, len);
            }
            codec.queueInputBuffer(in, 0, len, frames * 1000000L / 48000L, 0);
            frames += len / 4;
        }
        while (true) {
            int out = codec.dequeueOutputBuffer(info, 0);
            if (out < 0) break;
            if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                ByteBuffer ob = codec.getOutputBuffer(out);
                if (ob != null) {
                    byte[] au = new byte[info.size];
                    ob.position(info.offset);
                    ob.get(au);
                    sink.onAu(au);
                }
            }
            codec.releaseOutputBuffer(out, false);
        }
    }

    void release() {
        try { codec.stop(); } catch (Throwable ignored) {}
        try { codec.release(); } catch (Throwable ignored) {}
    }
}
