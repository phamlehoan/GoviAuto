// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.os.Handler;
import android.os.Looper;

/** Trạng thái chiếu xe dùng chung: GalSession/AaProjectionService ghi, màn hình điều khiển đọc. */
public final class AaStatus {
    public static final int IDLE = 0;
    public static final int WAITING = 1;
    public static final int CONNECTING = 2;
    public static final int LIVE = 3;

    public interface Listener {
        void onStatus(int state, String detail);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile int state = IDLE;
    private static volatile String detail = "";
    private static volatile Listener listener;

    private AaStatus() {}

    public static int state() { return state; }

    public static String detail() { return detail; }

    public static void setListener(Listener l) { listener = l; }

    public static void set(int s, String d) {
        String nd = d == null ? "" : d;
        if (state == s && nd.equals(detail)) return;
        state = s;
        detail = nd;
        final Listener l = listener;
        if (l != null) {
            final int fs = s;
            final String fd = nd;
            MAIN.post(new Runnable() {
                public void run() { l.onStatus(fs, fd); }
            });
        }
    }
}
