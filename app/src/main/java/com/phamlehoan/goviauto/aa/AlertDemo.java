// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.content.pm.ApplicationInfo;

/**
 * Dữ liệu cảnh báo GIẢ để xem thử giao diện bong bóng (chỉ chạy ở bản debug).
 * Gọi: adb shell am start -n com.phamlehoan.goviauto/.aa.AutoCarActivity --es demo_alert waze --ei secs 90
 */
final class AlertDemo {
    private static volatile int token;

    private AlertDemo() {}

    static boolean allowed(Context c) {
        try {
            return (c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Đẩy dữ liệu giả của một nguồn ("waze") mỗi 3 giây trong secs giây; secs<=0 thì dừng và xóa. */
    static void run(final Context c, final String source, final int secs) {
        if (!allowed(c)) return;
        final int my = ++token;
        if (secs <= 0) {
            AaAlerts.demoEnd();
            AaAlerts.clear(source);
            return;
        }
        AaAlerts.demoBegin(source, System.currentTimeMillis() + secs * 1000L + 4000L);
        // Bật nguồn để bong bóng chịu vẽ (cần app đã cài đúng).
        AaAlerts.setEnabled(c, source, true);
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                long end = System.currentTimeMillis() + secs * 1000L;
                int dist = 480;
                while (token == my && System.currentTimeMillis() < end) {
                    AaAlerts.Data d = new AaAlerts.Data();
                    d.source = source;
                    d.navigating = true;
                    d.speedLimit = 50;
                    d.speedNow = 54;
                    d.roadName = "Nguyễn Văn Linh";
                    AaAlerts.Alert a = new AaAlerts.Alert();
                    a.kind = "camera";
                    a.label = "Camera tốc độ";
                    a.distanceM = dist;
                    d.alerts.add(a);
                    AaAlerts.putDemo(d);
                    dist = Math.max(40, dist - 25);
                    try { Thread.sleep(3000); } catch (InterruptedException e) { return; }
                }
                if (token == my) {
                    AaAlerts.demoEnd();
                    AaAlerts.clear(source);
                }
            }
        }, "jarvis-aa-demo");
        t.setDaemon(true);
        t.start();
    }
}
