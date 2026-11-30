// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.view.accessibility.AccessibilityEvent;

/**
 * Chế độ phản chiếu (không cần ADB): chỉ dùng để GIẢ LẬP CHẠM/VUỐT lên màn hình điện thoại khi người
 * ngồi xe chạm vào hình phản chiếu trên màn xe. Không đọc nội dung màn hình (không đăng ký sự kiện,
 * không canRetrieveWindowContent).
 */
public class GoviAccessibilityService extends AccessibilityService {
    private static volatile GoviAccessibilityService instance;

    /** Hướng màn hình điện thoại hiện tại theo cấu hình của dịch vụ (đúng cả khi app khác tự xoay). 0 = chưa biết. */
    public static int orientation() {
        GoviAccessibilityService s = instance;
        if (s == null) return 0;
        try {
            return s.getResources().getConfiguration().orientation;
        } catch (Throwable t) {
            return 0;
        }
    }

    public static boolean isRunning() {
        return instance != null;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        AaLog.line(this, "Trợ năng Govi: sẵn sàng chạm cho chế độ phản chiếu");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    /** Nút Quay lại của điện thoại (chế độ phản chiếu). */
    public static boolean back() {
        GoviAccessibilityService s = instance;
        if (s == null) return false;
        try {
            return s.performGlobalAction(GLOBAL_ACTION_BACK);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Chạm một điểm (toạ độ pixel của màn hình điện thoại). */
    public static boolean tap(float x, float y) {
        return swipe(x, y, x, y, 40L);
    }

    /** Vuốt từ (x1,y1) tới (x2,y2) trong {@code durationMs} ms. */
    public static boolean swipe(float x1, float y1, float x2, float y2, long durationMs) {
        GoviAccessibilityService s = instance;
        if (s == null) return false;
        try {
            Path p = new Path();
            p.moveTo(x1, y1);
            if (x1 != x2 || y1 != y2) p.lineTo(x2, y2);
            GestureDescription g = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(p, 0, Math.max(1L, durationMs)))
                    .build();
            return s.dispatchGesture(g, null, null);
        } catch (Throwable t) {
            return false;
        }
    }
}
