// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

/** Xin quyền (consent) cho nguồn cảnh báo Waze Mod — dùng cho màn Android Auto. */
public final class AlertConsent {
    private AlertConsent() {}

    public interface Done {
        /** Kết quả cuối cùng của việc xin quyền (granted = false: nên tắt công tắc). */
        void done(String source, boolean granted);
    }

    public static final int NONE = 0;      // không cần xin quyền
    public static final int LAUNCHED = 1;  // đã mở màn hình xin quyền (kết quả đến qua handleResult)
    public static final int ERROR = -1;    // lỗi: nên tắt công tắc

    /** Bắt đầu xin quyền nếu cần. */
    public static int request(Activity a, String source, int reqCode) {
        try {
            if (AaAlerts.WAZE.equals(source) && !WazeModClient.hasAccess(a)) {
                if (AaAlerts.wazePackage(a) == null) return ERROR;   // chưa cài Waze Mod
                a.startActivityForResult(WazeModClient.consentIntent(a), reqCode);
                return LAUNCHED;
            }
        } catch (Throwable t) {
            AaLog.line(a, "cảnh báo: " + t.getMessage());
            return ERROR;
        }
        return NONE;
    }

    /** Xử lý kết quả của request(): chạy thử bộ đọc rồi kiểm tra sau ~3 s (mã trả về của Waze Mod không đáng tin). */
    public static void handleResult(final Activity a, final String source, int reqCode, int resultCode, final Done cb) {
        try { WazeModClient.start(a); } catch (Throwable ignored) {}
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            public void run() {
                if (a.isFinishing()) return;
                int st = WazeModClient.state();
                boolean ok = st == WazeModClient.ST_OK || WazeModClient.hasAccess(a);
                cb.done(AaAlerts.WAZE, ok || st == WazeModClient.ST_CONNECTING);
            }
        }, 3000);
    }
}
