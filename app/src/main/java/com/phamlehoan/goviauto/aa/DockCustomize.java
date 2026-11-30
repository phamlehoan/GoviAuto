// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import java.util.ArrayList;
import java.util.List;

/**
 * Màn "Tùy chỉnh dock" (vẽ trên canvas, kiểu tuỳ chỉnh của Android Auto): tick chọn app yêu thích
 * và đổi thứ tự lên/xuống. Toạ độ theo hệ lớp phủ (gốc ở góc vùng nội dung).
 */
final class DockCustomize {
    /** Một app có thể chọn. */
    static final class Entry {
        final String pkg;
        final String label;
        final Bitmap icon;

        Entry(String pkg, String label, Bitmap icon) {
            this.pkg = pkg;
            this.label = label == null ? "" : label;
            this.icon = icon;
        }
    }

    private static final class Row {
        int kind;          // 0 tiêu đề · 1 app yêu thích · 2 app thường
        String text;
        Entry e;
        int favIndex;
        int y;
        int h;
    }

    private static final int TOP = 64;
    private static final int ROW_H = 60;
    private static final int HEAD_H = 44;
    private static final int INK = 0xFFF5F5F7;
    private static final int MUTED = 0xFF9A9AA2;
    private static final int ORANGE = 0xFFFF6A2A;

    private final Context app;
    private final Paint paint;
    private final RectF r = new RectF();
    private final Path path = new Path();
    private final List<Row> rows = new ArrayList<Row>();
    private List<Entry> all = new ArrayList<Entry>();
    private List<String> favs = new ArrayList<String>();
    private int scroll;
    private int totalH;
    private int downY;
    private int lastY;
    private boolean moved;
    private String notice = "";

    DockCustomize(Context context, Paint paint) {
        this.app = context.getApplicationContext();
        this.paint = paint;
    }

    void open(List<Entry> entries) {
        all = entries == null ? new ArrayList<Entry>() : entries;
        favs = new ArrayList<String>(DockConfig.favourites(app));
        scroll = 0;
        notice = "";
        rebuild();
    }

    private Entry find(String pkg) {
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).pkg != null && all.get(i).pkg.equals(pkg)) return all.get(i);
        }
        return null;
    }

    private void rebuild() {
        rows.clear();
        int y = 0;
        // bỏ app đã gỡ khỏi danh sách yêu thích
        for (int i = favs.size() - 1; i >= 0; i--) {
            if (!all.isEmpty() && find(favs.get(i)) == null) favs.remove(i);
        }
        Row h1 = new Row();
        h1.kind = 0;
        h1.text = favs.isEmpty() ? "Chưa có app yêu thích — chọn ở danh sách bên dưới"
                : "Yêu thích trên dock (" + favs.size() + "/" + DockConfig.MAX_FAV + ")";
        h1.y = y;
        h1.h = HEAD_H;
        rows.add(h1);
        y += HEAD_H;
        for (int i = 0; i < favs.size(); i++) {
            Row f = new Row();
            f.kind = 1;
            f.e = find(favs.get(i));
            f.favIndex = i;
            f.y = y;
            f.h = ROW_H;
            rows.add(f);
            y += ROW_H;
        }
        Row h2 = new Row();
        h2.kind = 0;
        h2.text = "Tất cả app";
        h2.y = y;
        h2.h = HEAD_H;
        rows.add(h2);
        y += HEAD_H;
        for (int i = 0; i < all.size(); i++) {
            Row a = new Row();
            a.kind = 2;
            a.e = all.get(i);
            a.y = y;
            a.h = ROW_H;
            rows.add(a);
            y += ROW_H;
        }
        totalH = y;
    }

    private void clampScroll(int h) {
        int max = Math.max(0, TOP + totalH - h + 16);
        if (scroll > max) scroll = max;
        if (scroll < 0) scroll = 0;
    }

    void onDown(int x, int y) {
        downY = y;
        lastY = y;
        moved = false;
    }

    void onMove(int x, int y, int h) {
        if (Math.abs(y - downY) > 16) moved = true;
        scroll -= (y - lastY);
        lastY = y;
        clampScroll(h);
    }

    private RectF doneRect(int w) {
        return new RectF(w - 24 - 120, 8, w - 24, 52);
    }

    /** @return true khi cần đóng màn tuỳ chỉnh. */
    boolean onUp(int x, int y, int w, int h) {
        if (moved) {
            moved = false;
            return false;
        }
        notice = "";
        if (y < TOP) {
            return doneRect(w).contains(x, y);
        }
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            int top = TOP + row.y - scroll;
            if (y < top || y >= top + row.h) continue;
            if (row.kind == 1 && row.e != null) {
                if (x >= w - 200 && x < w - 148) move(row.favIndex, -1);
                else if (x >= w - 140 && x < w - 88) move(row.favIndex, 1);
                else if (x >= w - 80) remove(row.favIndex);
            } else if (row.kind == 2 && row.e != null) {
                toggle(row.e.pkg);
            }
            return false;
        }
        return false;
    }

    private void toggle(String pkg) {
        int idx = favs.indexOf(pkg);
        if (idx >= 0) {
            favs.remove(idx);
        } else if (favs.size() >= DockConfig.MAX_FAV) {
            notice = "Tối đa " + DockConfig.MAX_FAV + " app yêu thích";
            return;
        } else {
            favs.add(pkg);
        }
        commit();
    }

    private void remove(int i) {
        if (i < 0 || i >= favs.size()) return;
        favs.remove(i);
        commit();
    }

    private void move(int i, int d) {
        int j = i + d;
        if (i < 0 || i >= favs.size() || j < 0 || j >= favs.size()) return;
        String t = favs.get(i);
        favs.set(i, favs.get(j));
        favs.set(j, t);
        commit();
    }

    private void commit() {
        DockConfig.save(app, favs);
        rebuild();
    }

    void draw(Canvas c, int w, int h) {
        clampScroll(h);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF2101012);
        c.drawRect(0, 0, w, h, paint);

        c.save();
        c.clipRect(0, TOP, w, h);
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            float y = TOP + row.y - scroll;
            if (y > h || y + row.h < TOP) continue;
            if (row.kind == 0) drawHead(c, row, y);
            else drawRow(c, row, y, w);
        }
        c.restore();

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF101012);
        c.drawRect(0, 0, w, TOP, paint);
        paint.setColor(INK);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTextSize(22);
        c.drawText("Tùy chỉnh dock", 24, 38, paint);
        if (notice.length() > 0) {
            paint.setColor(ORANGE);
            paint.setTextSize(15);
            c.drawText(notice, 250, 36, paint);
        }
        RectF d = doneRect(w);
        paint.setColor(ORANGE);
        c.drawRoundRect(d, 22, 22, paint);
        paint.setColor(0xFF1A0E08);
        paint.setFakeBoldText(true);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(18);
        c.drawText("Xong", d.centerX(), d.centerY() + 6, paint);
        paint.setFakeBoldText(false);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawHead(Canvas c, Row row, float y) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(MUTED);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTextSize(15);
        c.drawText(row.text, 24, y + 30, paint);
    }

    private void drawIcon(Canvas c, Entry e, float l, float t, float s) {
        r.set(l, t, l + s, t + s);
        if (e.icon != null) {
            c.drawBitmap(e.icon, null, r, paint);
        } else {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF2A2A32);
            c.drawRoundRect(r, 10, 10, paint);
            paint.setColor(INK);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(s * 0.5f);
            c.drawText(e.label.length() > 0 ? e.label.substring(0, 1) : "?", r.centerX(), r.centerY() + s * 0.18f, paint);
            paint.setTextAlign(Paint.Align.LEFT);
        }
    }

    private static String fit(String s, int max) {
        if (s.length() <= max) return s;
        return s.substring(0, max - 1) + "…";
    }

    private void drawRow(Canvas c, Row row, float y, int w) {
        Entry e = row.e;
        if (e == null) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(row.kind == 1 ? 0xFF22222A : 0xFF1A1A20);
        r.set(16, y + 3, w - 16, y + ROW_H - 3);
        c.drawRoundRect(r, 14, 14, paint);
        drawIcon(c, e, 28, y + 9, 42);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(INK);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTextSize(19);
        c.drawText(fit(e.label, 34), 88, y + 36, paint);
        float cy = y + ROW_H / 2f;
        if (row.kind == 1) {
            paint.setColor(0x26FFFFFF);
            boolean canUp = row.favIndex > 0;
            boolean canDown = row.favIndex < favs.size() - 1;
            paint.setColor(canUp ? INK : 0x55F5F5F7);
            arrow(c, w - 174, cy, true);
            paint.setColor(canDown ? INK : 0x55F5F5F7);
            arrow(c, w - 114, cy, false);
            paint.setColor(0xFFFF7A6A);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3.5f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            c.drawLine(w - 62, cy - 9, w - 44, cy + 9, paint);
            c.drawLine(w - 44, cy - 9, w - 62, cy + 9, paint);
            paint.setStrokeCap(Paint.Cap.BUTT);
            paint.setStyle(Paint.Style.FILL);
        } else {
            boolean on = favs.contains(e.pkg);
            float bx = w - 52;
            paint.setStyle(on ? Paint.Style.FILL : Paint.Style.STROKE);
            paint.setStrokeWidth(2.5f);
            paint.setColor(on ? ORANGE : MUTED);
            c.drawCircle(bx, cy, 14, paint);
            if (on) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(3f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setColor(0xFF1A0E08);
                c.drawLine(bx - 6, cy, bx - 2, cy + 5, paint);
                c.drawLine(bx - 2, cy + 5, bx + 7, cy - 5, paint);
                paint.setStrokeCap(Paint.Cap.BUTT);
            }
            paint.setStyle(Paint.Style.FILL);
        }
    }

    /** Mũi tên lên/xuống (tam giác đặc). */
    private void arrow(Canvas c, float cx, float cy, boolean up) {
        paint.setStyle(Paint.Style.FILL);
        path.reset();
        if (up) {
            path.moveTo(cx, cy - 10);
            path.lineTo(cx - 12, cy + 8);
            path.lineTo(cx + 12, cy + 8);
        } else {
            path.moveTo(cx, cy + 10);
            path.lineTo(cx - 12, cy - 8);
            path.lineTo(cx + 12, cy - 8);
        }
        path.close();
        c.drawPath(path, paint);
    }
}
