// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto;

import android.app.Application;
import android.util.Log;

import com.phamlehoan.goviauto.aa.AaProjectionService;

/** Application entry point cho Govi Auto (Android Auto tách riêng khỏi Govi Remote). */
public class GoviAutoApp extends Application {
    private static final String TAG = "GoviAutoApp";
    private static GoviAutoApp instance;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        Log.i(TAG, "Govi Auto Application started");
        installCrashRecorder();
        try { com.phamlehoan.goviauto.util.RemoteLicense.init(this); } catch (Throwable ignored) {}
        try {
            AaProjectionService.start(this, "listen");
        } catch (Throwable t) {
            Log.w(TAG, "chưa bật cổng màn hình xe: " + t.getMessage());
        }
    }

    /** Ghi lại lỗi làm app thoát vào filesDir/crash.txt để xem lại ở lần mở sau (không cần adb). */
    private void installCrashRecorder() {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    java.io.StringWriter sw = new java.io.StringWriter();
                    e.printStackTrace(new java.io.PrintWriter(sw));
                    String s = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date())
                            + " luồng " + t.getName() + "\n" + sw;
                    java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(getFilesDir(), "crash.txt"));
                    out.write(s.getBytes("UTF-8"));
                    out.close();
                } catch (Throwable ignored) {
                }
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }

    /** Đọc và xóa báo cáo lỗi lần trước (null nếu không có). */
    public static String takeLastCrash(android.content.Context c) {
        try {
            java.io.File f = new java.io.File(c.getFilesDir(), "crash.txt");
            if (!f.exists()) return null;
            byte[] b = new byte[(int) Math.min(f.length(), 3000)];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int n = in.read(b);
            in.close();
            f.delete();
            return n > 0 ? new String(b, 0, n, "UTF-8") : null;
        } catch (Throwable t) {
            return null;
        }
    }

    public static GoviAutoApp getInstance() {
        return instance;
    }
}
