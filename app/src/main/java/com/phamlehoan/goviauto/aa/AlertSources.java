// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;

import java.util.List;

/** Bật/tắt bộ đọc cảnh báo Waze Mod theo cài đặt và theo việc Android Auto có đang bật không. */
public final class AlertSources {
    private AlertSources() {}

    /** Chạy bộ đọc của nguồn đang bật (và chỉ khi Android Auto bật); tắt bộ đọc còn lại. */
    public static void refresh(Context c) {
        Context ctx = c.getApplicationContext();
        if (!com.phamlehoan.goviauto.util.IntegrityGuard.isUsable(ctx)) {
            try { AlertLink.stop(); } catch (Throwable ignored) {}
            try { WazeModClient.stop(); } catch (Throwable ignored) {}
            return;
        }
        boolean aa = false;
        try { aa = DesktopPrefs.aaEnabled(ctx); } catch (Throwable ignored) {}
        // Bộ đọc chạy khi cần cho HIỂN THỊ (công tắc hiển thị + Android Auto bật) HOẶC cho CHIA SẺ lên Govi.
        List<String> share = AaAlerts.shareSources(ctx);
        List<String> disp = aa ? AaAlerts.activeSources(ctx) : java.util.Collections.<String>emptyList();
        java.util.ArrayList<String> act = new java.util.ArrayList<String>(disp);
        for (int i = 0; i < share.size(); i++) if (!act.contains(share.get(i))) act.add(share.get(i));
        try {
            if (share.isEmpty()) AlertLink.stop();
            else { AlertLink.start(ctx); AlertLink.kick(ctx); }
        } catch (Throwable ignored) {}
        try {
            if (act.contains(AaAlerts.WAZE)) WazeModClient.start(ctx);
            else {
                WazeModClient.stop();
                AaAlerts.clear(AaAlerts.WAZE);
            }
        } catch (Throwable ignored) {}
    }

    /** Dừng hết (khi dịch vụ chiếu tắt). */
    public static void stopAll() {
        try { WazeModClient.stop(); } catch (Throwable ignored) {}
        try { AlertLink.stop(); } catch (Throwable ignored) {}
        AaAlerts.clear(AaAlerts.WAZE);
    }
}
