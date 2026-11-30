// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.annotation.TargetApi;
import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.os.Build;
import android.os.Looper;
import android.os.Process;

import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Chạy bằng quyền shell (app_process) qua cầu nối ADB — KHÔNG chạy trong app.
 *
 * <p>Thu tiếng hệ thống bằng nguồn REMOTE_SUBMIX (quyền CAPTURE_AUDIO_OUTPUT của shell) rồi phát PCM 16-bit
 * stereo 48 kHz qua TCP 127.0.0.1:port cho Remote. Không cần hộp thoại chia sẻ màn hình. Cùng cách scrcpy lấy tiếng.
 * Âm thanh bị chuyển hướng nên loa điện thoại im, tiếng chỉ ra loa xe.
 *
 * <p>Giao thức: Remote gửi {@code token\n}; helper trả 1 byte {@code 'K'} (rồi PCM liên tục) hoặc {@code 'E'}
 * + lý do + '\n'. Tự thoát khi Remote đóng kết nối hoặc 20 giây không ai nối vào.
 */
public final class AudioShellMain {
    private static final int SAMPLE = 48000;
    private static final int REMOTE_SUBMIX = 8;
    private static final String SHELL_PKG = "com.android.shell";

    private AudioShellMain() {}

    public static void main(String[] args) {
        int port = Integer.parseInt(args[0]);
        String token = args[1];
        log("start port=" + port + " sdk=" + Build.VERSION.SDK_INT);
        try {
            Looper.prepareMainLooper();
        } catch (Throwable ignored) {
        }
        ServerSocket ss = null;
        Socket s = null;
        try {
            ss = new ServerSocket(port, 1, InetAddress.getByName("127.0.0.1"));
            ss.setSoTimeout(20000);
            s = ss.accept();
            s.setTcpNoDelay(true);
            s.setSoTimeout(5000);
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();
            StringBuilder got = new StringBuilder();
            int c;
            while ((c = in.read()) >= 0 && c != '\n' && got.length() < 64) got.append((char) c);
            if (!token.equals(got.toString())) {
                log("token sai");
                return;
            }
            s.setSoTimeout(0);
            AudioRecord rec;
            try {
                rec = createRecord();
                rec.startRecording();
                if (rec.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                    throw new IllegalStateException("không bắt đầu thu được (state=" + rec.getRecordingState() + ")");
                }
            } catch (Throwable t) {
                log("createRecord: " + t);
                String m = ("E" + t.getClass().getSimpleName() + ": " + t.getMessage()).replace('\n', ' ') + "\n";
                out.write(m.getBytes("UTF-8"));
                out.flush();
                return;
            }
            out.write('K');
            out.flush();
            log("đang thu REMOTE_SUBMIX");
            byte[] buf = new byte[SAMPLE * 2 * 2 / 50];   // 20 ms
            while (true) {
                int n = rec.read(buf, 0, buf.length);
                if (n < 0) {
                    log("read=" + n);
                    break;
                }
                if (n > 0) out.write(buf, 0, n);
            }
            try { rec.stop(); } catch (Throwable ignored) {}
            try { rec.release(); } catch (Throwable ignored) {}
        } catch (Throwable t) {
            log("lỗi: " + t);
        } finally {
            try { if (s != null) s.close(); } catch (Throwable ignored) {}
            try { if (ss != null) ss.close(); } catch (Throwable ignored) {}
            log("thoát");
            System.exit(0);
        }
    }

    private static AudioRecord createRecord() throws Exception {
        AudioFormat fmt = new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build();
        int min = AudioRecord.getMinBufferSize(SAMPLE, AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord.Builder b = new AudioRecord.Builder();
        if (Build.VERSION.SDK_INT >= 31) {
            Method setContext = AudioRecord.Builder.class.getMethod("setContext", Context.class);
            setContext.invoke(b, new FakeContext(systemContext()));
        }
        b.setAudioSource(REMOTE_SUBMIX);
        b.setAudioFormat(fmt);
        b.setBufferSizeInBytes(Math.max(min, SAMPLE * 2 * 2 / 5));
        return b.build();
    }

    private static Context systemContext() throws Exception {
        Class<?> at = Class.forName("android.app.ActivityThread");
        Object thread = at.getMethod("systemMain").invoke(null);
        return (Context) at.getDeclaredMethod("getSystemContext").invoke(thread);
    }

    /** Làm như app "com.android.shell" (uid shell) để AudioRecord không bị từ chối vì thông tin gọi. */
    @TargetApi(31)
    private static final class FakeContext extends ContextWrapper {
        FakeContext(Context base) {
            super(base);
        }

        @Override
        public String getPackageName() {
            return SHELL_PKG;
        }

        @Override
        public String getOpPackageName() {
            return SHELL_PKG;
        }

        @Override
        public AttributionSource getAttributionSource() {
            AttributionSource.Builder b = new AttributionSource.Builder(Process.SHELL_UID);
            b.setPackageName(SHELL_PKG);
            return b.build();
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }
    }

    private static void log(String s) {
        System.err.println("[govi-audio] " + s);
    }
}
