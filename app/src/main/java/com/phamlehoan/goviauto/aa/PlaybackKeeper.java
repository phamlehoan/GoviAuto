// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.util.Log;

import com.phamlehoan.goviauto.adb.ShellBridge;

import java.util.concurrent.CopyOnWriteArraySet;

/**
 * LuxCar PlaybackKeeper: định kỳ whitelist / set-inactive=false cho app trong ô,
 * tránh standby đóng băng Maps/YouTube khi phone nền.
 */
public final class PlaybackKeeper {
    private static final String TAG = "JarvisAA";
    private static final long INTERVAL_MS = 45_000L;

    private static final CopyOnWriteArraySet<String> pkgs = new CopyOnWriteArraySet<String>();
    private static volatile Thread loop;
    private static volatile Context app;

    private PlaybackKeeper() {}

    public static void watch(Context context, String packageName) {
        if (context == null || packageName == null || packageName.length() == 0) return;
        app = context.getApplicationContext();
        pkgs.add(packageName);
        ensureLoop();
        // Lần đầu chạy ngay.
        ShellBridge.keepAppAlive(app, packageName);
    }

    public static void unwatch(String packageName) {
        if (packageName != null) pkgs.remove(packageName);
    }

    public static void clear() {
        pkgs.clear();
    }

    private static synchronized void ensureLoop() {
        if (loop != null && loop.isAlive()) return;
        loop = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!Thread.currentThread().isInterrupted()) {
                    try {
                        Thread.sleep(INTERVAL_MS);
                    } catch (InterruptedException e) {
                        return;
                    }
                    Context ctx = app;
                    if (ctx == null || pkgs.isEmpty()) continue;
                    if (!ShellBridge.isReady() && !ShellBridge.ensure(ctx)) continue;
                    for (String p : pkgs) {
                        try {
                            ShellBridge.keepAppAlive(ctx, p);
                        } catch (Throwable t) {
                            Log.w(TAG, "PlaybackKeeper " + p, t);
                        }
                    }
                }
            }
        }, "jarvis-aa-playkeep");
        loop.setDaemon(true);
        loop.start();
    }
}
