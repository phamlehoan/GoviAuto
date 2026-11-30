// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Bundle;
import android.util.Log;
import android.view.Surface;

import java.nio.ByteBuffer;

/** Encode desktop 1280×720 H.264 lên kênh video của đầu xe. */
public final class CarVideo implements Runnable {
    private static final String TAG = "JarvisAA";

    public interface Sink {
        void onCodecConfig(byte[] annexB);
        void onFrame(byte[] annexB);
        void onVideoError(String message);
    }

    /** Đích ~30 khung/giây. */
    private static final int FPS = 30;
    private static final long FRAME_MS = 1000L / FPS;
    /** 720p cần ~4–6 Mbps để chữ bản đồ/YouTube không nhoè; 2 Mbps cũ khiến hình mờ và vỡ khi cuộn. */
    private static final int BITRATE = 5_000_000;
    /** Ghi một khung lâu hơn mức này = mạng đang nghẽn → bỏ khung P cho tới khung I kế tiếp để không trễ dồn. */
    private static final long SLOW_WRITE_MS = 60;

    // Thong ke moi ~2 s (logcat tag JarvisAA, dong bat dau bang VIDEO stat) de do diem nghen.
    private long statAt;
    private int statFrames;
    private int statSent;
    private int statDropped;
    private long statDrawMs;
    private long statWriteMs;
    private long statWriteMax;
    private long statBytes;

    private final Sink sink;
    private final CarDesktop desktop;
    private boolean dropUntilKey;
    private long lastSyncRequest;
    private volatile boolean run;
    private MediaCodec codec;
    private Surface surface;
    private boolean sentConfig;
    private int viewW = GalWire.VIDEO_W;
    private int viewH = GalWire.VIDEO_H;

    public CarVideo(Context context, Sink sink) {
        this.sink = sink;
        this.desktop = new CarDesktop(context);
    }

    public void setStatus(String status) {
        desktop.setStatus(status);
    }

    public void touch(int action, int x, int y) {
        desktop.touch(action, x, y, viewW, viewH);
    }

    public void start() {
        if (run) return;
        run = true;
        Thread t = new Thread(this, "jarvis-aa-video");
        t.setPriority(Thread.NORM_PRIORITY + 1);
        t.start();
    }

    public void stop() {
        run = false;
        desktop.close();
    }

    @Override
    public void run() {
        try {
            openCodec();
            // Nhịp đều ~30 khung/giây: trừ thời gian vẽ + xả encoder để không trôi nhịp (trước đây sleep cứng 50 ms ≈ 15–19 fps).
            long next = android.os.SystemClock.uptimeMillis();
            while (run) {
                long d0 = android.os.SystemClock.uptimeMillis();
                draw();
                statDrawMs += android.os.SystemClock.uptimeMillis() - d0;
                statFrames++;
                drain(2);
                logStats();
                next += FRAME_MS;
                long now = android.os.SystemClock.uptimeMillis();
                long wait = next - now;
                if (wait > 0) Thread.sleep(wait);
                else if (wait < -FRAME_MS * 4) next = now; // trễ quá nhiều → bắt nhịp lại, không chạy dồn
            }
        } catch (Exception e) {
            Log.e(TAG, "video", e);
            sink.onVideoError(e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            release();
        }
    }

    private void openCodec() throws Exception {
        MediaCodec enc = MediaCodec.createEncoderByType("video/avc");
        Exception last = null;
        int[][] modes = {{1}, {0}};
        for (int[] mode : modes) {
            try {
                MediaFormat fmt = MediaFormat.createVideoFormat("video/avc", viewW, viewH);
                fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
                fmt.setInteger(MediaFormat.KEY_BIT_RATE, BITRATE);
                fmt.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
                fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
                try {
                    // CBR giữ lưu lượng đều trên Wi‑Fi/USB; độ trễ thấp + ưu tiên thời gian thực (API tương ứng)
                    fmt.setInteger(MediaFormat.KEY_BITRATE_MODE,
                            MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR);
                    if (android.os.Build.VERSION.SDK_INT >= 23) fmt.setInteger(MediaFormat.KEY_PRIORITY, 0);
                    if (android.os.Build.VERSION.SDK_INT >= 30) fmt.setInteger(MediaFormat.KEY_LATENCY, 1);
                } catch (Throwable ignored) {}
                if (mode[0] == 1) {
                    fmt.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline);
                    fmt.setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel31);
                }
                enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                last = null;
                break;
            } catch (Exception e) {
                last = e;
                enc.reset();
            }
        }
        if (last != null) throw last;
        surface = enc.createInputSurface();
        enc.start();
        Bundle sync = new Bundle();
        sync.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
        enc.setParameters(sync);
        codec = enc;
    }

    private void draw() {
        if (surface == null) return;
        android.graphics.Canvas canvas = surface.lockHardwareCanvas();
        try {
            desktop.draw(canvas, viewW, viewH);
        } finally {
            surface.unlockCanvasAndPost(canvas);
        }
    }

    private void drain(long timeoutMs) {
        MediaCodec enc = codec;
        if (enc == null) return;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        for (;;) {
            int idx = enc.dequeueOutputBuffer(info, timeoutMs);
            if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) return;
            if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                sendCsd(enc.getOutputFormat());
                timeoutMs = 0;
                continue;
            }
            if (idx < 0) {
                timeoutMs = 0;
                continue;
            }
            ByteBuffer buf = outputBuffer(enc, idx);
            if (buf != null && info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                boolean key = (info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
                if (dropUntilKey && !key) {
                    // Đang nghẽn: bỏ khung P (giải mã sau khung mất sẽ vỡ hình), chờ khung I đã xin.
                    enc.releaseOutputBuffer(idx, false);
                    statDropped++;
                    timeoutMs = 0;
                    continue;
                }
                if (key) dropUntilKey = false;
                byte[] data = new byte[info.size];
                buf.position(info.offset);
                buf.limit(info.offset + info.size);
                buf.get(data);
                long t0 = android.os.SystemClock.uptimeMillis();
                sink.onFrame(data);
                long took = android.os.SystemClock.uptimeMillis() - t0;
                statSent++;
                statBytes += data.length;
                statWriteMs += took;
                if (took > statWriteMax) statWriteMax = took;
                if (took > SLOW_WRITE_MS && !key) {
                    dropUntilKey = true;
                    requestSync(enc);
                }
            } else if (buf != null && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                byte[] data = new byte[info.size];
                buf.position(info.offset);
                buf.limit(info.offset + info.size);
                buf.get(data);
                sink.onCodecConfig(data);
                sentConfig = true;
            }
            enc.releaseOutputBuffer(idx, false);
            timeoutMs = 0;
        }
    }

    private void logStats() {
        long now = android.os.SystemClock.uptimeMillis();
        if (statAt == 0) statAt = now;
        long span = now - statAt;
        if (span < 2000) return;
        Log.i(TAG, "VIDEO stat draw=" + (statFrames * 1000L / span) + "fps ("
                + (statFrames == 0 ? 0 : statDrawMs / statFrames) + "ms/khung) gui=" + (statSent * 1000L / span)
                + "fps " + (statBytes * 8 / span) + "kbps ghiTB="
                + (statSent == 0 ? 0 : statWriteMs / statSent) + "ms ghiMax=" + statWriteMax
                + "ms boKhung=" + statDropped);
        statAt = now;
        statFrames = 0;
        statSent = 0;
        statDropped = 0;
        statDrawMs = 0;
        statWriteMs = 0;
        statWriteMax = 0;
        statBytes = 0;
    }

    private void requestSync(MediaCodec enc) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastSyncRequest < 500) return;
        lastSyncRequest = now;
        try {
            Bundle sync = new Bundle();
            sync.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
            enc.setParameters(sync);
        } catch (Exception ignored) {}
    }

    private void sendCsd(MediaFormat format) {
        if (sentConfig) return;
        ByteBuffer sps = format.getByteBuffer("csd-0");
        ByteBuffer pps = format.getByteBuffer("csd-1");
        if (sps == null) return;
        sps = sps.duplicate();
        if (pps != null) pps = pps.duplicate();
        int sl = sps.remaining();
        int pl = pps == null ? 0 : pps.remaining();
        byte[] cfg = new byte[sl + pl];
        sps.get(cfg, 0, sl);
        if (pps != null) pps.get(cfg, sl, pl);
        sink.onCodecConfig(cfg);
        sentConfig = true;
    }

    @SuppressWarnings("deprecation")
    private static ByteBuffer outputBuffer(MediaCodec enc, int idx) {
        return enc.getOutputBuffers()[idx];
    }

    private void release() {
        Surface s = surface;
        surface = null;
        MediaCodec c = codec;
        codec = null;
        if (c != null) {
            try { c.stop(); } catch (Exception ignored) {}
            try { c.release(); } catch (Exception ignored) {}
        }
        if (s != null) s.release();
    }
}
