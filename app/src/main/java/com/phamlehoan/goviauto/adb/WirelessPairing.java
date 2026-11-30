// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.adb;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;

import com.phamlehoan.goviauto.R;

import java.net.InetAddress;

import io.github.muntashirakon.adb.android.AdbMdns;

/**
 * Ghép nối Gỡ lỗi không dây ngay trong app: dịch vụ ghép nối chỉ tồn tại khi hộp thoại "Ghép nối bằng mã"
 * của Cài đặt đang mở, nên ô nhập mã nằm trong thông báo (nhập được khi Cài đặt vẫn hiện phía sau).
 */
public final class WirelessPairing {
    private static final String TAG = "JarvisAA";
    private static final String CHANNEL = "jarvis_aa_pair";
    private static final int NID = 7119;
    static final String ACTION = "com.phamlehoan.goviauto.WADB_PAIR";
    static final String KEY_CODE = "code";
    private static final String HINT = "Mở Cài đặt › Gỡ lỗi không dây › Ghép nối thiết bị bằng mã ghép nối";

    private static AdbMdns mdns;
    private static volatile InetAddress host;
    private static volatile int port = -1;

    private WirelessPairing() {}

    /** Bắt đầu: dò dịch vụ ghép nối + hiện thông báo có ô nhập mã. */
    public static synchronized void begin(Context c) {
        if (!WirelessAdb.supported()) return;
        final Context app = c.getApplicationContext();
        stop();
        host = null;
        port = -1;
        try {
            mdns = new AdbMdns(app, AdbMdns.SERVICE_TYPE_TLS_PAIRING, new AdbMdns.OnAdbDaemonDiscoveredListener() {
                @Override
                public void onPortChanged(InetAddress h, int p) {
                    host = h;
                    port = h == null ? -1 : p;
                    Log.i(TAG, "WirelessPairing: dịch vụ ghép nối " + (h == null ? "mất" : h.getHostAddress() + ":" + p));
                    post(app, h == null ? HINT : "Đã thấy máy — nhập mã 6 số vào đây");
                }
            });
            mdns.start();
        } catch (Throwable t) {
            Log.w(TAG, "WirelessPairing.begin", t);
        }
        post(app, HINT);
    }

    public static synchronized void stop() {
        if (mdns != null) {
            try { mdns.stop(); } catch (Throwable ignored) {}
            mdns = null;
        }
    }

    private static Notification.Builder builder(Context app) {
        NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Ghép nối ADB", NotificationManager.IMPORTANCE_HIGH));
        }
        return Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(app, CHANNEL) : new Notification.Builder(app);
    }

    private static void post(Context app, String text) {
        try {
            NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            Intent i = new Intent(ACTION).setPackage(app.getPackageName());
            int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? (1 << 25) : 0);
            PendingIntent pi = PendingIntent.getBroadcast(app, 0, i, fl);
            RemoteInput ri = new RemoteInput.Builder(KEY_CODE).setLabel("Mã 6 số").build();
            Notification.Action act = new Notification.Action.Builder(R.mipmap.ic_launcher, "Nhập mã", pi)
                    .addRemoteInput(ri).build();
            nm.notify(NID, builder(app).setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("Ghép nối ADB không dây")
                    .setContentText(text)
                    .setOnlyAlertOnce(true)
                    .addAction(act)
                    .build());
        } catch (Throwable t) {
            Log.w(TAG, "WirelessPairing.post", t);
        }
    }

    private static void done(Context app, String text, boolean cancelSoon) {
        try {
            NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            Notification.Builder b = builder(app).setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("Ghép nối ADB không dây")
                    .setContentText(text);
            if (cancelSoon && Build.VERSION.SDK_INT >= 26) b.setTimeoutAfter(4000L);
            nm.notify(NID, b.build());
        } catch (Throwable ignored) {
        }
    }

    /** Nhận mã người dùng gõ trong thông báo. */
    public static final class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            Bundle r = RemoteInput.getResultsFromIntent(intent);
            if (r == null) return;
            CharSequence cs = r.getCharSequence(KEY_CODE);
            final String code = cs == null ? "" : cs.toString().replaceAll("\\D", "");
            final Context app = context.getApplicationContext();
            final InetAddress h = host;
            final int p = port;
            if (code.length() != 6) {
                post(app, "Mã phải đủ 6 số — nhập lại");
                return;
            }
            if (h == null || p < 0) {
                post(app, "Chưa thấy hộp thoại ghép nối — mở “Ghép nối bằng mã ghép nối” rồi nhập lại");
                return;
            }
            final BroadcastReceiver.PendingResult pr = goAsync();
            pair(app, code, new Result() {
                @Override public void done(boolean ok, String message) { pr.finish(); }
            });
        }
    }

    /** Kết quả ghép nối cho giao diện trong app. */
    public interface Result {
        void done(boolean ok, String message);
    }

    /** Đã thấy hộp thoại "Ghép nối bằng mã" của Cài đặt (có địa chỉ/cổng để ghép). */
    public static boolean hasPairingService() {
        return host != null && port >= 0;
    }

    /**
     * Ghép nối bằng mã 6 số — dùng chung cho ô nhập trên màn hình app và ô nhập trong thông báo.
     * Chạy ở luồng riêng; {@code cb} (có thể null) gọi lại từ luồng đó.
     */
    public static void pair(final Context c, String rawCode, final Result cb) {
        final Context app = c.getApplicationContext();
        final String code = rawCode == null ? "" : rawCode.replaceAll("\\D", "");
        final InetAddress h = host;
        final int p = port;
        if (code.length() != 6) {
            post(app, "Mã phải đủ 6 số — nhập lại");
            if (cb != null) cb.done(false, "Mã phải đủ 6 số");
            return;
        }
        if (h == null || p < 0) {
            post(app, "Chưa thấy hộp thoại ghép nối — mở “Ghép nối bằng mã ghép nối” rồi nhập lại");
            if (cb != null) cb.done(false, "Chưa thấy hộp thoại “Ghép nối bằng mã ghép nối” — mở nó rồi nhập lại");
            return;
        }
        done(app, "Đang ghép nối…", false);
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                String msg;
                try {
                    ok = WirelessAdb.get(app).pair(h.getHostAddress(), p, code);
                    if (ok) {
                        WirelessAdb.markPaired(app, true);
                        stop();
                        done(app, "Đã ghép nối — cầu nối ADB không cần cáp nữa", true);
                        msg = "Đã ghép nối";
                        ShellBridge.ensure(app);   // nối thử luôn để các ô mở được ngay
                    } else {
                        post(app, "Ghép nối thất bại — kiểm tra mã rồi nhập lại");
                        msg = "Ghép nối thất bại — kiểm tra mã";
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "WirelessPairing.pair", t);
                    post(app, "Lỗi ghép nối: " + t.getClass().getSimpleName() + " — mở lại hộp thoại mã và thử lại");
                    msg = "Lỗi ghép nối (" + t.getClass().getSimpleName() + ") — mở lại hộp thoại mã và thử lại";
                }
                if (cb != null) cb.done(ok, msg);
            }
        }, "wadb-pair").start();
    }
}
