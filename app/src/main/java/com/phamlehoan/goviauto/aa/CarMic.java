// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Log;

/**
 * LuxCar MicRouter (chiều HU→phone tối giản đảo ngược): thu mic phone gửi lên kênh mic AA
 * khi đầu xe mở microphone channel / yêu cầu voice.
 */
public final class CarMic {
    private static final String TAG = "JarvisAA";

    public interface Sink {
        void onMicPcm(byte[] pcm, int offset, int length);
        void onMicLog(String line);
    }

    private final Context app;
    private final Sink sink;
    private Thread thread;
    private volatile boolean running;
    private AudioRecord record;

    public CarMic(Context context, Sink sink) {
        this.app = context.getApplicationContext();
        this.sink = sink;
    }

    public void start() {
        if (running) return;
        running = true;
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                loop();
            }
        }, "jarvis-aa-mic");
        thread.setDaemon(true);
        thread.start();
    }

    public void stop() {
        running = false;
        AudioRecord r = record;
        record = null;
        if (r != null) {
            try { r.stop(); } catch (Exception ignored) {}
            try { r.release(); } catch (Exception ignored) {}
        }
        Thread t = thread;
        thread = null;
        if (t != null) try { t.interrupt(); } catch (Exception ignored) {}
    }

    private void loop() {
        try {
            int sample = 16000;
            int min = AudioRecord.getMinBufferSize(sample,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            record = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    sample, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(min, 3200));
            record.startRecording();
            sink.onMicLog("mic phone → kênh AA");
            byte[] buf = new byte[640];
            while (running) {
                int n = record.read(buf, 0, buf.length);
                if (n > 0) sink.onMicPcm(buf, 0, n);
                else if (n < 0) break;
            }
        } catch (SecurityException se) {
            sink.onMicLog("cần quyền RECORD_AUDIO cho mic");
            Log.w(TAG, "CarMic", se);
        } catch (Throwable t) {
            sink.onMicLog("mic: " + t.getClass().getSimpleName());
            Log.w(TAG, "CarMic", t);
        } finally {
            running = false;
            AudioRecord r = record;
            record = null;
            if (r != null) {
                try { r.stop(); } catch (Exception ignored) {}
                try { r.release(); } catch (Exception ignored) {}
            }
        }
    }
}
