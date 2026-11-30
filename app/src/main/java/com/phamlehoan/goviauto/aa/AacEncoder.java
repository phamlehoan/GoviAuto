// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.util.Log;

import java.nio.ByteBuffer;

/** LuxCar AacEncoder — PCM 48k stereo → AAC LC cho kênh audio AA khi HU yêu cầu. */
public final class AacEncoder {
    private static final String TAG = "JarvisAA";

    public interface Sink {
        void onAac(byte[] aac, int offset, int length);
    }

    private final Sink sink;
    private MediaCodec codec;
    private boolean started;
    private byte[] csd;

    public AacEncoder(Sink sink) {
        this.sink = sink;
    }

    public synchronized boolean start(int sampleRate, int channels) {
        stop();
        try {
            MediaFormat fmt = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels);
            fmt.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            fmt.setInteger(MediaFormat.KEY_BIT_RATE, 128000);
            fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, sampleRate * channels * 2 / 10);
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            started = true;
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "AacEncoder start", t);
            stop();
            return false;
        }
    }

    public synchronized void encode(byte[] pcm, int offset, int length) {
        if (!started || codec == null || pcm == null || length <= 0) return;
        try {
            int inIx = codec.dequeueInputBuffer(2_000);
            if (inIx >= 0) {
                ByteBuffer in = codec.getInputBuffer(inIx);
                if (in != null) {
                    in.clear();
                    int n = Math.min(length, in.remaining());
                    in.put(pcm, offset, n);
                    codec.queueInputBuffer(inIx, 0, n, System.nanoTime() / 1000L, 0);
                }
            }
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            for (;;) {
                int outIx = codec.dequeueOutputBuffer(info, 0);
                if (outIx == MediaCodec.INFO_TRY_AGAIN_LATER) break;
                if (outIx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = codec.getOutputFormat();
                    ByteBuffer csd0 = of.getByteBuffer("csd-0");
                    if (csd0 != null) {
                        csd = new byte[csd0.remaining()];
                        csd0.get(csd);
                    }
                    continue;
                }
                if (outIx < 0) continue;
                ByteBuffer out = codec.getOutputBuffer(outIx);
                if (out != null && info.size > 0 && sink != null
                        && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    byte[] frame = new byte[info.size];
                    out.position(info.offset);
                    out.limit(info.offset + info.size);
                    out.get(frame);
                    sink.onAac(frame, 0, frame.length);
                }
                codec.releaseOutputBuffer(outIx, false);
            }
        } catch (Throwable t) {
            Log.w(TAG, "AacEncoder encode", t);
        }
    }

    public byte[] codecConfig() {
        return csd;
    }

    public synchronized void stop() {
        started = false;
        if (codec != null) {
            try { codec.stop(); } catch (Exception ignored) {}
            try { codec.release(); } catch (Exception ignored) {}
            codec = null;
        }
    }
}
