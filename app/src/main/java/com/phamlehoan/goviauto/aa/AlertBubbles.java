// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import java.util.List;

/**
 * Cảnh báo của Waze Mod vẽ thẳng lên màn xe (không có khung nền): mỗi nguồn một biển giới hạn tốc độ
 * (trắng, viền đỏ) với biểu tượng app ở góc trái-trên, tốc độ hiện tại ở góc phải-dưới
 * (1 nguồn) hoặc một viên nhỏ bên dưới (2 nguồn), và một dòng nhãn cảnh báo gần nhất.
 * Cả nhóm kéo được (chạm vào rồi di chuyển > 10 px), vị trí lưu dạng tỉ lệ 0..1 trong prefs jarvis_aa_alerts
 * (bubble_x / bubble_y). Toạ độ: cùng hệ toạ độ màn hình (view) như CarDesktop.draw/touch.
 */
public final class AlertBubbles {
    private static final String PREFS = "jarvis_aa_alerts";
    private static final String[] KEYS = {AaAlerts.WAZE};
    private static final String[] LETTERS = {"W"};
    private static final int[] COLORS = {0xFF33CCFF};
    private static final float DRAG_SLOP = 10f;
    private static final int ICON_PX = 96;

    private final Context app;
    private final RectF tmp = new RectF();
    private final RectF rect = new RectF();       // nhóm vừa vẽ (để kiểm tra chạm)
    private final RectF lastArea = new RectF();
    private final Path clip = new Path();
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private final AaAlerts.Data[] ds = new AaAlerts.Data[3];
    private final int[] idx = new int[3];
    private final Bitmap[] icons = new Bitmap[3];
    private final long[] iconTry = new long[3];
    private long checkedAt;
    private List<String> cached;
    private boolean drawn;
    private float fx = -1f, fy = -1f;             // vị trí đã lưu (tỉ lệ), <0 = mặc định
    private boolean loaded;

    private boolean dragging;
    private boolean moved;
    private float downX, downY, offX, offY;

    public AlertBubbles(Context ctx) {
        this.app = ctx.getApplicationContext();
    }

    private SharedPreferences prefs() {
        return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private void load() {
        if (loaded) return;
        loaded = true;
        try {
            SharedPreferences sp = prefs();
            fx = sp.getFloat("bubble_x", -1f);
            fy = sp.getFloat("bubble_y", -1f);
        } catch (Throwable ignored) {
        }
    }

    private List<String> sources() {
        long now = android.os.SystemClock.uptimeMillis();
        if (cached == null || now - checkedAt > 1500) {
            cached = AaAlerts.activeSources(app);
            checkedAt = now;
        }
        return cached;
    }

    private static boolean visible(AaAlerts.Data d) {
        return d != null && (d.navigating || d.speedLimit > 0 || !d.alerts.isEmpty());
    }

    /** Biểu tượng app (cache theo gói); lỗi thì null và thử lại sau 30 s. */
    private Bitmap icon(int i) {
        if (icons[i] != null) return icons[i];
        long now = android.os.SystemClock.uptimeMillis();
        if (iconTry[i] != 0 && now - iconTry[i] < 30000L) return null;
        iconTry[i] = now;
        try {
            String pkg = AaAlerts.wazePackage(app);   // gói Waze Mod đang cài (không phải Waze Google Play)
            if (pkg == null) return null;
            Drawable dr = app.getPackageManager().getApplicationIcon(pkg);
            Bitmap b = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            dr.setBounds(0, 0, ICON_PX, ICON_PX);
            dr.draw(cv);
            icons[i] = b;
        } catch (Throwable ignored) {
        }
        return icons[i];
    }

    // ---------- chạm ----------

    /** Có chạm trúng nhóm cảnh báo (lần vẽ gần nhất) không. */
    public boolean hit(float x, float y) {
        return drawn && rect.contains(x, y);
    }

    /** action: 0 xuống, 2 di chuyển, 1/3 nhả. Trả về true nếu đã xử lý sự kiện. */
    public boolean onTouch(int action, float x, float y) {
        if (action == 0) {
            if (!hit(x, y)) return false;
            dragging = true;
            moved = false;
            downX = x;
            downY = y;
            offX = x - rect.left;
            offY = y - rect.top;
            return true;
        }
        if (!dragging) return false;
        if (action == 2) {
            if (!moved && (Math.abs(x - downX) > DRAG_SLOP || Math.abs(y - downY) > DRAG_SLOP)) moved = true;
            if (moved) {
                float rx = lastArea.width() - rect.width(), ry = lastArea.height() - rect.height();
                fx = rx > 0 ? clamp01((x - offX - lastArea.left) / rx) : 0f;
                fy = ry > 0 ? clamp01((y - offY - lastArea.top) / ry) : 0f;
            }
            return true;
        }
        dragging = false;
        if (moved) {
            try {
                prefs().edit().putFloat("bubble_x", fx).putFloat("bubble_y", fy).apply();
            } catch (Throwable ignored) {
            }
        }
        moved = false;
        return true;
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    // ---------- vẽ ----------

    /** Vẽ cảnh báo trong vùng nội dung (toạ độ màn hình, không gồm dock). */
    public void draw(Canvas c, Paint p, RectF area) {
        drawn = false;
        List<String> src0 = sources();
        if (src0.isEmpty()) return;
        load();
        int n = 0;
        for (int i = 0; i < KEYS.length; i++) {
            AaAlerts.Data d = src0.contains(KEYS[i]) ? AaAlerts.get(KEYS[i]) : null;
            if (visible(d)) {
                ds[n] = d;
                idx[n] = i;
                n++;
            }
        }
        if (n == 0) return;
        lastArea.set(area);

        float dia = Math.max(72f, area.height() * 0.125f);
        float gap = dia * 0.08f;
        float m = dia * 0.08f;                     // lề cho huy hiệu nhô ra
        float extra = (n == 1 && ds[0].speedNow >= 0) ? dia * 0.14f : 0f;   // huy hiệu tốc độ góc phải-dưới
        float font = Math.max(12f, area.height() * 0.029f * 0.75f);
        p.setShader(null);
        p.setAntiAlias(true);
        p.setStyle(Paint.Style.FILL);
        p.setFakeBoldText(true);

        // Cảnh báo gần nhất trong mọi nguồn → huy hiệu trên biển của nó + một dòng nhãn bên dưới.
        AaAlerts.Alert best = null;
        int bestIdx = -1;
        for (int i = 0; i < n; i++) {
            AaAlerts.Alert a = nearest(ds[i]);
            if (a != null && (best == null || (a.distanceM >= 0 && (best.distanceM < 0 || a.distanceM < best.distanceM)))) {
                best = a;
                bestIdx = i;
            }
        }
        String label = best == null ? "" : shortLabel(best);
        float lw = 0f, lh = 0f;
        if (best != null) {
            p.setTextSize(font);
            lw = p.measureText(label);
            lh = font * 1.35f;
        }
        int sp = -1;
        if (n >= 2) {
            for (int i = 0; i < n && sp < 0; i++) sp = ds[i].speedNow;
        }
        // 2 nguồn: huy hiệu tốc độ ở giữa-dưới, chồng lên đáy cả hai biển (nhô xuống ~0.19 dia)
        float extraB = (n >= 2 && sp >= 0) ? dia * 0.19f : 0f;

        float rowW = n * dia + (n - 1) * gap;
        float W = Math.max(rowW + m + extra, lw + 8f);
        float H = m + dia + extra + extraB + (best != null ? lh : 0f) + 4f;

        // Vị trí (nhóm; vùng chạm đệm thêm 10 px)
        float left, top;
        if (fx < 0f || fy < 0f) {
            left = area.right - 12f - W;
            top = Math.max(area.top + 12f, 112f);   // chừa nút ⋮ của màn xe
        } else {
            left = area.left + fx * Math.max(0f, area.width() - W);
            top = area.top + fy * Math.max(0f, area.height() - H);
        }
        left = Math.max(area.left, Math.min(left, area.right - W));
        top = Math.max(area.top, Math.min(top, area.bottom - H));
        rect.set(left - 10f, top - 10f, left + W + 10f, top + H + 10f);
        drawn = true;

        float x0 = left;   // biển sát mép trái của nhóm
        float cy = top + m + dia / 2f;
        for (int i = 0; i < n; i++) {
            float cx = x0 + i * (dia + gap) + dia / 2f;
            drawSign(c, p, ds[i], idx[i], cx, cy, dia);
            if (n == 1 && ds[0].speedNow >= 0) {
                drawSpeedBadge(c, p, ds[0].speedNow, cx + dia * 0.36f, cy + dia * 0.36f, dia * 0.27f);
            }
        }
        if (n >= 2 && sp >= 0) {
            float bx = x0 + (dia + gap) / 2f + dia / 2f;   // giữa hai biển đầu
            drawSpeedBadge(c, p, sp, bx, cy + dia * 0.42f, dia * 0.27f);
        }
        float below = cy + dia / 2f + extra + extraB;
        if (best != null) {
            drawOutlined(c, p, label, left + lw / 2f + 2f, below + font * 1.05f, font);   // căn trái
        }
        p.setFakeBoldText(false);
        p.setTextAlign(Paint.Align.LEFT);
        p.setStyle(Paint.Style.FILL);
    }

    /**
     * Vẽ tĩnh (không kéo thả, không lưu vị trí) cùng kiểu với draw(): nhóm neo tại (left, top),
     * co sao cho tổng cao ≤ maxHeight. c == null → chỉ đo. Trả {rộng, cao} hoặc null nếu không có nguồn nào hiển thị.
     */
    public float[] drawStatic(Canvas c, Paint p, float left, float top, float maxHeight) {
        List<String> src0 = sources();
        if (src0.isEmpty()) return null;
        int n = 0;
        for (int i = 0; i < KEYS.length; i++) {
            AaAlerts.Data d = src0.contains(KEYS[i]) ? AaAlerts.get(KEYS[i]) : null;
            if (visible(d)) {
                ds[n] = d;
                idx[n] = i;
                n++;
            }
        }
        if (n == 0) return null;
        AaAlerts.Alert best = null;
        for (int i = 0; i < n; i++) {
            AaAlerts.Alert a = nearest(ds[i]);
            if (a != null && (best == null || (a.distanceM >= 0 && (best.distanceM < 0 || a.distanceM < best.distanceM)))) best = a;
        }
        int sp = -1;
        if (n >= 2) {
            for (int i = 0; i < n && sp < 0; i++) sp = ds[i].speedNow;
        }
        float extraF = (n == 1 && ds[0].speedNow >= 0) ? 0.14f : 0f;
        float extraBF = (n >= 2 && sp >= 0) ? 0.19f : 0f;
        // chiều cao = dia * (1 + 0.08 + extra + extraB + 0.27 nếu có nhãn) + 4
        float dia = Math.max(20f, (maxHeight - 4f) / (1.08f + extraF + extraBF + (best != null ? 0.27f : 0f)));
        float gap = dia * 0.08f, m = dia * 0.08f, extra = extraF * dia, extraB = extraBF * dia;
        float font = Math.max(10f, dia * 0.2f);
        p.setShader(null);
        p.setAntiAlias(true);
        p.setStyle(Paint.Style.FILL);
        p.setFakeBoldText(true);
        String label = best == null ? "" : shortLabel(best);
        float lw = 0f, lh = 0f;
        if (best != null) {
            p.setTextSize(font);
            lw = p.measureText(label);
            lh = font * 1.35f;
        }
        float W = Math.max(n * dia + (n - 1) * gap + m + extra, lw + 8f);
        float H = m + dia + extra + extraB + lh + 4f;
        if (c != null) {
            float cy = top + m + dia / 2f;
            for (int i = 0; i < n; i++) {
                float cx = left + i * (dia + gap) + dia / 2f;
                drawSign(c, p, ds[i], idx[i], cx, cy, dia);
                if (n == 1 && ds[0].speedNow >= 0) {
                    drawSpeedBadge(c, p, ds[0].speedNow, cx + dia * 0.36f, cy + dia * 0.36f, dia * 0.27f);
                }
            }
            if (n >= 2 && sp >= 0) {
                drawSpeedBadge(c, p, sp, left + (dia + gap) / 2f + dia / 2f, cy + dia * 0.42f, dia * 0.27f);
            }
            if (best != null) {
                drawOutlined(c, p, label, left + lw / 2f + 2f, cy + dia / 2f + extra + extraB + font * 1.05f, font);
            }
        }
        p.setFakeBoldText(false);
        p.setTextAlign(Paint.Align.LEFT);
        p.setStyle(Paint.Style.FILL);
        return new float[]{W, H};
    }

    private void drawSign(Canvas c, Paint p, AaAlerts.Data d, int srcIdx, float cx, float cy, float dia) {
        float r = dia / 2f;
        // Bóng/viền tối bên ngoài cho dễ đọc trên mọi nền
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x66000000);
        c.drawCircle(cx, cy, r + dia * 0.05f, p);
        p.setColor(0xFFFFFFFF);
        c.drawCircle(cx, cy, r, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dia * 0.12f);
        p.setColor(0xFFD32F2F);
        c.drawCircle(cx, cy, r - dia * 0.06f, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF111111);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(dia * (d.speedLimit > 0 ? 0.45f : 0.36f));
        c.drawText(d.speedLimit > 0 ? String.valueOf(d.speedLimit) : "--", cx, cy + dia * 0.16f, p);
        // Biểu tượng app ở góc trái-trên
        drawAppIcon(c, p, srcIdx, cx - dia * 0.354f, cy - dia * 0.354f, dia * 0.19f);
    }

    private void drawAppIcon(Canvas c, Paint p, int i, float cx, float cy, float r) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF);
        c.drawCircle(cx, cy, r + r * 0.14f, p);
        Bitmap b = icon(i);
        if (b != null) {
            c.save();
            clip.reset();
            clip.addCircle(cx, cy, r, Path.Direction.CW);
            try {
                c.clipPath(clip);
                src.set(0, 0, b.getWidth(), b.getHeight());
                dst.set(cx - r, cy - r, cx + r, cy + r);
                c.drawBitmap(b, src, dst, null);
            } catch (Throwable ignored) {
            }
            c.restore();
        } else {
            p.setColor(COLORS[i]);
            c.drawCircle(cx, cy, r, p);
            p.setColor(0xFFFFFFFF);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(r * 1.2f);
            c.drawText(LETTERS[i], cx, cy + r * 0.42f, p);
        }
    }

    private void drawSpeedBadge(Canvas c, Paint p, int speed, float cx, float cy, float r) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF000000);
        c.drawCircle(cx, cy, r, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(r * 0.14f);
        p.setColor(0xFFFFFFFF);
        c.drawCircle(cx, cy, r, p);
        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(r * (speed >= 100 ? 0.95f : 1.2f));
        c.drawText(String.valueOf(speed), cx, cy + r * 0.4f, p);
    }

    /** Viên nhỏ tốc độ hiện tại: số + "km/h" nhỏ. */
    private void drawSpeedPill(Canvas c, Paint p, String num, float cx, float top, float h, float w) {
        tmp.set(cx - w / 2f, top, cx + w / 2f, top + h);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xCC000000);
        c.drawRoundRect(tmp, h / 2f, h / 2f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2f);
        p.setColor(0xFFFFFFFF);
        c.drawRoundRect(tmp, h / 2f, h / 2f, p);
        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.LEFT);
        p.setTextSize(h * 0.78f);
        float nw = p.measureText(num);
        float x = tmp.left + h * 0.3f;
        float base = top + h * 0.5f + h * 0.28f;
        p.setColor(0xFFFFFFFF);
        c.drawText(num, x, base, p);
        p.setTextSize(h * 0.4f);
        p.setColor(0xCCFFFFFF);
        c.drawText("km/h", x + nw + h * 0.15f, base, p);
    }

    /** Chữ trắng đậm có viền đen (không cần nền). */
    private void drawOutlined(Canvas c, Paint p, String s, float cx, float base, float size) {
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(size);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(4f, size * 0.3f));
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(0xFF000000);
        c.drawText(s, cx, base, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF);
        c.drawText(s, cx, base, p);
    }

    private static AaAlerts.Alert nearest(AaAlerts.Data d) {
        AaAlerts.Alert best = null;
        for (int i = 0; i < d.alerts.size(); i++) {
            AaAlerts.Alert a = d.alerts.get(i);
            if (best == null) { best = a; continue; }
            int bd = best.distanceM < 0 ? Integer.MAX_VALUE : best.distanceM;
            int ad = a.distanceM < 0 ? Integer.MAX_VALUE : a.distanceM;
            if (ad < bd) best = a;
        }
        return best;
    }

    private static String shortLabel(AaAlerts.Alert a) {
        String l = labelOf(a);
        if (l.length() > 18) l = l.substring(0, 18) + "…";
        return a.distanceM >= 0 ? l + " · " + distText(a.distanceM) : l;
    }

    private static String distText(int m) {
        if (m >= 1000) {
            int t = (m + 50) / 100;
            return (t / 10) + "." + (t % 10) + " km";
        }
        return ((m + 5) / 10 * 10) + " m";
    }

    private static String labelOf(AaAlerts.Alert a) {
        if (a.label != null && a.label.length() > 0) return a.label;
        String k = a.kind == null ? "" : a.kind;
        if ("police".equals(k)) return "Cảnh sát";
        if ("camera".equals(k)) return "Camera";
        if ("accident".equals(k)) return "Tai nạn";
        if ("hazard".equals(k)) return "Nguy hiểm";
        if ("jam".equals(k)) return "Kẹt xe";
        return "Cảnh báo";
    }
}
