// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Trạng thái khoá màn hình điện thoại + màn đồng hồ toàn màn hình thay cho các ô khi đang khoá. */
final class PhoneLock {
    private static volatile boolean locked;
    private static long checkedAt;
    private static final SimpleDateFormat CLOCK = new SimpleDateFormat("HH:mm", Locale.US);
    private static final SimpleDateFormat DAY = new SimpleDateFormat("dd/MM", Locale.US);
    private static final RectF R = new RectF();

    private PhoneLock() {}

    /** Gọi từ luồng vẽ; kiểm tra thật tối đa ~2 lần/giây. */
    static boolean refresh(Context ctx) {
        long now = System.currentTimeMillis();
        if (now - checkedAt >= 500L) {
            checkedAt = now;
            try {
                KeyguardManager km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
                locked = km != null && km.isKeyguardLocked();
            } catch (Throwable t) {
                locked = false;
            }
        }
        return locked;
    }

    static boolean cached() {
        return locked;
    }

    static void draw(Canvas c, Paint paint, int w, int h, WallpaperBg wall) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        // Nền: hình nền điện thoại (nếu đọc được), không thì nền tối như cũ.
        if (wall == null || !wall.draw(c, paint, w, h)) {
            paint.setColor(0xFF08080C);
            c.drawRect(0, 0, w, h, paint);
        }
        float cx = w / 2f;
        float cy = h / 2f;
        Date now = new Date();
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setFakeBoldText(true);
        paint.setColor(0xFFF5F5F7);
        paint.setTextSize(Math.max(80, h * 0.26f));
        c.drawText(CLOCK.format(now), cx, cy + h * 0.06f, paint);
        paint.setFakeBoldText(false);
        paint.setColor(0xFF9A9AA2);
        paint.setTextSize(Math.max(22, h * 0.04f));
        c.drawText(DAY.format(now), cx, cy + h * 0.15f, paint);
        // Biểu tượng ổ khoá phía trên đồng hồ.
        float lw = Math.max(36, h * 0.07f);
        float ly = cy - h * 0.26f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(lw * 0.12f);
        paint.setColor(0xFFFF6A2A);
        R.set(cx - lw * 0.30f, ly - lw * 0.55f, cx + lw * 0.30f, ly + lw * 0.30f);
        c.drawArc(R, 180, 180, false, paint);
        c.drawLine(cx - lw * 0.30f, ly - lw * 0.12f, cx - lw * 0.30f, ly + lw * 0.05f, paint);
        c.drawLine(cx + lw * 0.30f, ly - lw * 0.12f, cx + lw * 0.30f, ly + lw * 0.05f, paint);
        paint.setStyle(Paint.Style.FILL);
        R.set(cx - lw * 0.46f, ly, cx + lw * 0.46f, ly + lw * 0.78f);
        c.drawRoundRect(R, lw * 0.12f, lw * 0.12f, paint);
        paint.setColor(0xFF08080C);
        c.drawCircle(cx, ly + lw * 0.34f, lw * 0.08f, paint);
        c.drawRect(cx - lw * 0.035f, ly + lw * 0.36f, cx + lw * 0.035f, ly + lw * 0.55f, paint);
        paint.setColor(0xFF9A9AA2);
        paint.setTextSize(Math.max(16, h * 0.03f));
        c.drawText("Điện thoại đang khóa — mở khóa để tiếp tục", cx, h - h * 0.08f, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }
}
