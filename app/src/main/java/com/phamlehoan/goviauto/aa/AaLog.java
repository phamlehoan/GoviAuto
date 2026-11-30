// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;

/** Nhật ký chiếu xe, hiện trên màn hình điện thoại. */
public final class AaLog {
    public static final String TAG = "JarvisAA";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ArrayList<String> LINES = new ArrayList<String>();
    private static Listener listener;

    public interface Listener {
        void onLine(String line);
    }

    private AaLog() {}

    public static void setListener(Listener l) {
        listener = l;
    }

    public static void line(Context context, String text) {
        Log.i(TAG, text);
        synchronized (LINES) {
            LINES.add(text);
            while (LINES.size() > 200) LINES.remove(0);
        }
        final Listener l = listener;
        if (l != null) {
            MAIN.post(new Runnable() {
                public void run() { l.onLine(text); }
            });
        }
    }

    public static String dump() {
        StringBuilder sb = new StringBuilder();
        synchronized (LINES) {
            for (String s : LINES) sb.append(s).append('\n');
        }
        return sb.toString();
    }

    public static void post(Runnable r) {
        MAIN.post(r);
    }
}
