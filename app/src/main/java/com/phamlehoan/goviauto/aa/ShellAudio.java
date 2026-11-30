// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.os.Build;
import android.util.Log;

import com.phamlehoan.goviauto.adb.ShellBridge;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.SecureRandom;

/**
 * Thu tiếng qua cầu nối ADB (không cần hộp thoại chia sẻ màn hình): đẩy {@link AudioShellMain} chạy bằng quyền
 * shell, nó thu REMOTE_SUBMIX rồi phát PCM về cổng cục bộ; ở đây đọc PCM và đưa lên kênh âm thanh Android Auto.
 *
 * <p>Cần Android 12+ (SDK 31) và cầu nối ADB đang chạy. Loa điện thoại im vì tiếng bị chuyển hướng.
 * CẤM tự bật loa/âm lượng của điện thoại.
 */
public final class ShellAudio {
    private static final String TAG = "JarvisAA";
    private static final int PORT = 27183;
    private static final String MAIN = "com.phamlehoan.goviauto.aa.AudioShellMain";
    private static final String LOG = "/data/local/tmp/govi_audio.log";

    private static volatile Socket sock;

    private ShellAudio() {}

    /** Máy đủ điều kiện thu tiếng qua shell (chưa tính cầu nối ADB). */
    public static boolean supported() {
        return Build.VERSION.SDK_INT >= 31;
    }

    /** Chỉ kiểm tra cầu nối; không đụng loa phone. */
    public static void preparePath(Context context, CarAudio.Sink log) {
        Context app = context.getApplicationContext();
        boolean adb = ShellBridge.ensure(app);
        if (adb) {
            if (log != null) log.onAudioLog("shell audio: ADB OK (không bật loa phone)");
        } else if (log != null) {
            log.onAudioLog("shell audio: chưa ADB — dùng MediaProjection nếu có");
        }
    }

    public static boolean shizukuPresent() {
        try {
            Class.forName("rikka.shizuku.Shizuku");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void abandonFocus(Context context) {
        // no-op — không request focus nên không abandon
        Log.i(TAG, "abandonFocus skipped (cấm đụng loa phone)");
    }

    /**
     * Thu tiếng bằng helper shell và đẩy PCM cho {@code sink} tới khi {@code owner} dừng hoặc helper kết thúc.
     * Chặn luồng gọi. @return true nếu đã thu được (kể cả khi sau đó ngắt), false nếu không khởi động được.
     */
    public static boolean capture(Context context, CarAudio.Sink sink, CarAudio owner) {
        final Context app = context.getApplicationContext();
        if (!supported()) {
            sink.onAudioLog("thu tiếng qua ADB cần Android 12 trở lên");
            return false;
        }
        if (!(ShellBridge.isReady() || ShellBridge.ensure(app))) {
            sink.onAudioLog("thu tiếng qua ADB: chưa có cầu nối ADB");
            return false;
        }
        byte[] rnd = new byte[8];
        new SecureRandom().nextBytes(rnd);
        StringBuilder tk = new StringBuilder();
        for (int i = 0; i < rnd.length; i++) tk.append(String.format("%02x", rnd[i] & 0xff));
        String token = tk.toString();
        try {
            String cmd = "pkill -f " + MAIN + " >/dev/null 2>&1; "
                    + "CLASSPATH=$(pm path " + app.getPackageName() + " | head -n 1 | cut -d: -f2) "
                    + "nohup app_process /system/bin " + MAIN + " " + PORT + " " + token
                    + " >" + LOG + " 2>&1 </dev/null & echo started";
            String r = ShellBridge.shell(cmd, 8000);
            Log.i(TAG, "shell audio launch: " + (r == null ? "" : r.trim()));
        } catch (Exception e) {
            sink.onAudioLog("thu tiếng qua ADB: không chạy được helper (" + e.getMessage() + ")");
            return false;
        }
        Socket s = null;
        try {
            long until = System.currentTimeMillis() + 8000L;
            while (s == null && owner.isRunning()) {
                try {
                    Socket t = new Socket();
                    t.connect(new InetSocketAddress("127.0.0.1", PORT), 1000);
                    s = t;
                } catch (Exception e) {
                    if (System.currentTimeMillis() > until) throw e;
                    try { Thread.sleep(250); } catch (InterruptedException ie) { return true; }
                }
            }
            if (s == null) return true;
            sock = s;
            s.setTcpNoDelay(true);
            s.setSoTimeout(6000);
            OutputStream out = s.getOutputStream();
            out.write((token + "\n").getBytes("UTF-8"));
            out.flush();
            InputStream in = s.getInputStream();
            int st = in.read();
            if (st != 'K') {
                StringBuilder why = new StringBuilder();
                int c;
                while (st == 'E' && (c = in.read()) >= 0 && c != '\n' && why.length() < 200) why.append((char) c);
                sink.onAudioLog("thu tiếng qua ADB bị từ chối: " + (why.length() > 0 ? why : "helper không trả lời"));
                logTail(sink);
                return false;
            }
            s.setSoTimeout(0);
            sink.onAudioLog("đang thu tiếng qua ADB → loa xe (không cần chia sẻ màn hình, loa phone im)");
            byte[] buf = new byte[3840];
            while (owner.isRunning()) {
                int n = in.read(buf, 0, buf.length);
                if (n < 0) break;
                if (n > 0) sink.onPcm(buf, 0, n);
            }
            return true;
        } catch (Exception e) {
            if (owner.isRunning()) {
                sink.onAudioLog("thu tiếng qua ADB lỗi: " + e.getClass().getSimpleName());
                logTail(sink);
            }
            return false;
        } finally {
            closeSocket(s);
            sock = null;
        }
    }

    /** Dừng thu: đóng kết nối, helper tự thoát. */
    public static void stop() {
        closeSocket(sock);
        sock = null;
    }

    private static void closeSocket(Socket s) {
        if (s == null) return;
        try { s.close(); } catch (Exception ignored) {}
    }

    private static void logTail(CarAudio.Sink sink) {
        try {
            String r = ShellBridge.shell("tail -n 6 " + LOG + " 2>&1", 4000);
            if (r != null && r.trim().length() > 0) sink.onAudioLog("helper: " + r.trim().replace('\n', '|'));
        } catch (Exception ignored) {
        }
    }
}
