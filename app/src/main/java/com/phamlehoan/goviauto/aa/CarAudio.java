// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.projection.MediaProjection;
import android.os.Build;
import android.util.Log;

/**
 * Thu tiếng app trong ô (Maps/YouTube…) rồi đẩy PCM lên kênh audio AA → loa xe.
 * CẤM bật / raise loa S25U. Cần MediaProjection (xin một lần trên remote).
 */
public final class CarAudio {
    private static final String TAG = "JarvisAA";
    private static final int SAMPLE = 48000;
    private static final int CHANS = 2;

    public interface Sink {
        void onPcm(byte[] pcm, int offset, int length);
        void onAudioLog(String line);
    }

    private static volatile MediaProjection projection;
    private static volatile CarAudio active;

    private final Context app;
    private final Sink sink;
    private Thread thread;
    private volatile boolean running;
    private volatile boolean wanted;
    private AudioRecord record;

    public CarAudio(Context context, Sink sink) {
        this.app = context.getApplicationContext();
        this.sink = sink;
    }

    public static void setProjection(MediaProjection mp) {
        MediaProjection old = projection;
        projection = mp;
        if (old != null && old != mp) {
            try { old.stop(); } catch (Exception ignored) {}
        }
        CarAudio a = active;
        if (a != null && mp != null && a.wanted && !a.running) {
            a.start();
        }
        Runnable l = changeListener;
        if (l != null) l.run();
    }

    private static volatile Runnable changeListener;

    /** Báo cho giao diện khi quyền chia sẻ màn hình đổi (được cấp / bị dừng từ hệ thống). */
    public static void setChangeListener(Runnable r) {
        changeListener = r;
    }

    public static MediaProjection projectionOrNull() {
        return projection;
    }

    public static boolean hasProjection() {
        return projection != null;
    }

    public void start() {
        wanted = true;
        active = this;
        if (running) return;
        if (Build.VERSION.SDK_INT < 29) {
            sink.onAudioLog("máy quá cũ, chưa thu tiếng app");
            return;
        }
        MediaProjection mp = projection;
        if (mp == null) {
            if (ShellAudio.supported()) {
                // Không có quyền chia sẻ màn hình: thu tiếng qua cầu nối ADB (quyền shell).
                running = true;
                thread = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            ShellAudio.capture(app, sink, CarAudio.this);
                        } finally {
                            running = false;
                        }
                    }
                }, "jarvis-aa-audio-shell");
                thread.setDaemon(true);
                thread.start();
                return;
            }
            sink.onAudioLog("chưa cấp thu tiếng — đang xin quyền…");
            ShellAudio.preparePath(app, sink);
            return;
        }
        running = true;
        final MediaProjection use = mp;
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                captureLoop(use);
            }
        }, "jarvis-aa-audio");
        thread.setDaemon(true);
        thread.start();
    }

    boolean isRunning() {
        return running;
    }

    public void stop() {
        wanted = false;
        running = false;
        ShellAudio.stop();
        if (active == this) active = null;
        AudioRecord r = record;
        record = null;
        if (r != null) {
            try { r.stop(); } catch (Exception ignored) {}
            try { r.release(); } catch (Exception ignored) {}
        }
        Thread t = thread;
        thread = null;
        if (t != null) {
            try { t.interrupt(); } catch (Exception ignored) {}
        }
    }

    private void captureLoop(MediaProjection mp) {
        try {
            AudioPlaybackCaptureConfiguration cfg =
                    new AudioPlaybackCaptureConfiguration.Builder(mp)
                            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                            .addMatchingUsage(AudioAttributes.USAGE_GAME)
                            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                            .build();
            int min = AudioRecord.getMinBufferSize(SAMPLE,
                    AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            // ~20ms stereo 16-bit @ 48k — tránh OOM khi gửi AA liên tục.
            int chunk = SAMPLE * CHANS * 2 / 50;
            if (chunk < 2048) chunk = 2048;
            if (min < chunk) min = chunk;
            AudioFormat fmt = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                    .build();
            record = new AudioRecord.Builder()
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(Math.max(min, chunk * 4))
                    .setAudioPlaybackCaptureConfig(cfg)
                    .build();
            record.startRecording();
            // CẤM bật loa S25U: không raise STREAM_MUSIC / không unmute phone.
            // Tiếng chỉ đi đường PlaybackCapture → kênh AA → loa xe.
            ShellAudio.preparePath(app, sink);
            sink.onAudioLog("đang thu tiếng app → loa xe (không bật loa phone)");
            byte[] buf = new byte[chunk];
            while (running) {
                int n = record.read(buf, 0, buf.length);
                if (n > 0) sink.onPcm(buf, 0, n);
                else if (n < 0) {
                    sink.onAudioLog("AudioRecord lỗi " + n);
                    break;
                }
            }
        } catch (SecurityException se) {
            Log.w(TAG, "audio capture", se);
            sink.onAudioLog("máy chặn thu tiếng: " + se.getMessage());
            ShellAudio.preparePath(app, sink);
        } catch (Throwable t) {
            Log.w(TAG, "audio", t);
            sink.onAudioLog("audio: " + t.getClass().getSimpleName());
            ShellAudio.preparePath(app, sink);
        } finally {
            running = false;
            AudioRecord r = record;
            record = null;
            if (r != null) {
                try { r.stop(); } catch (Exception ignored) {}
                try { r.release(); } catch (Exception ignored) {}
            }
            // Giữ wanted=true để khi cấp lại projection thì start() lại được.
        }
    }

}
