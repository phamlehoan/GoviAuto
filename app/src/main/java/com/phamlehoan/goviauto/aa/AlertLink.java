// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;


import java.net.URLEncoder;
import java.util.List;

/**
 * Đẩy dữ liệu cảnh báo Waze Mod lên xe (Govi) qua kênh dòng HU:
 * {@code ALERTSRC:waze} và {@code ALERT:src|limit|speedNow|nav|kind~label~m;...}.
 * Chạy bằng Handler luồng chính, nhịp 1 s, nhẹ.
 */
public final class AlertLink {
    private static final long TICK_MS = 1000L;
    private static final long SRC_REPEAT_MS = 10000L;
    private static final long KEEPALIVE_MS = 3000L;

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static Context appCtx;
    private static boolean running;

    // trạng thái từng nguồn (hiện chỉ [0]=waze)
    private static final int N = 1;
    private static final String[] lastLine = new String[N];
    private static final long[] lastSentAt = new long[N];
    private static final boolean[] sentOnce = new boolean[N];
    private static String lastSrcLine;
    private static long lastSrcAt;

    private static final Runnable TICK = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            try { tick(false); } catch (Throwable ignored) {}
            H.postDelayed(this, TICK_MS);
        }
    };

    private AlertLink() {}

    public static void start(Context c) {
        appCtx = c.getApplicationContext();
        if (running) return;
        running = true;
        H.removeCallbacks(TICK);
        H.post(TICK);
    }

    /** Dừng; gửi lần cuối ALERTSRC rỗng + dòng xoá cho nguồn đã gửi. */
    public static void stop() {
        if (!running) return;
        running = false;
        H.removeCallbacks(TICK);
        try {
            for (int i = 0; i < N; i++) {
                if (sentOnce[i]) {
                    HuAlertSink.send("ALERT:" + srcName(i) + "|0|-1|0|");
                    sentOnce[i] = false;
                    lastLine[i] = null;
                }
            }
            HuAlertSink.send("ALERTSRC:");
        } catch (Throwable ignored) {}
        lastSrcLine = null;
    }

    /** Có thay đổi (bật/tắt nguồn): gửi ngay ALERTSRC mới. */
    public static void kick(Context c) {
        appCtx = c.getApplicationContext();
        if (!running) return;
        H.removeCallbacks(TICK);
        H.post(TICK);
    }

    private static String srcName(int i) {
        return AaAlerts.WAZE;
    }

    private static void tick(boolean unused) {
        Context c = appCtx;
        if (c == null) return;
        long now = SystemClock.uptimeMillis();

        // 1) danh sách nguồn đang bật + cài đúng
        List<String> act = AaAlerts.shareSources(c);
        StringBuilder sb = new StringBuilder("ALERTSRC:");
        boolean first = true;
        for (int i = 0; i < N; i++) {
            if (act.contains(srcName(i))) {
                if (!first) sb.append(',');
                sb.append(srcName(i));
                first = false;
            }
        }
        String srcLine = sb.toString();
        if (!srcLine.equals(lastSrcLine) || now - lastSrcAt >= SRC_REPEAT_MS) {
            HuAlertSink.send(srcLine);
            lastSrcLine = srcLine;
            lastSrcAt = now;
        }

        // 2) dữ liệu từng nguồn
        for (int i = 0; i < N; i++) {
            AaAlerts.Data d = act.contains(srcName(i)) ? AaAlerts.get(srcName(i)) : null;
            if (d == null) {
                if (sentOnce[i]) {
                    HuAlertSink.send("ALERT:" + srcName(i) + "|0|-1|0|");
                    sentOnce[i] = false;
                    lastLine[i] = null;
                }
                continue;
            }
            String line = build(d, srcName(i));
            boolean changed = !line.equals(lastLine[i]);
            if ((changed && now - lastSentAt[i] >= 1000L) || now - lastSentAt[i] >= KEEPALIVE_MS) {
                HuAlertSink.send(line);
                lastLine[i] = line;
                lastSentAt[i] = now;
                sentOnce[i] = true;
            }
        }
    }

    private static String build(AaAlerts.Data d, String src) {
        StringBuilder sb = new StringBuilder(160);
        sb.append("ALERT:").append(src).append('|')
                .append(d.speedLimit > 0 ? d.speedLimit : 0).append('|')
                .append(d.speedNow >= 0 ? d.speedNow : -1).append('|')
                .append(d.navigating ? 1 : 0).append('|');
        int n = Math.min(3, d.alerts.size());
        for (int k = 0; k < n; k++) {
            AaAlerts.Alert a = d.alerts.get(k);
            if (k > 0) sb.append(';');
            sb.append(a.kind == null || a.kind.length() == 0 ? "other" : a.kind.replace("~", "").replace(";", "").replace("|", ""))
                    .append('~').append(enc(a.label)).append('~')
                    .append(a.distanceM >= 0 ? a.distanceM : -1);
        }
        return sb.toString();
    }

    private static String enc(String s) {
        if (s == null || s.length() == 0) return "";
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (Throwable t) {
            return "";
        }
    }
}
