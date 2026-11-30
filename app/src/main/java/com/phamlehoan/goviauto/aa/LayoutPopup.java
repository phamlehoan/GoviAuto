// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** Popup chọn bố cục neo cạnh nút bố cục trên dock, nhóm theo số ô (toạ độ màn hình đầy đủ). */
final class LayoutPopup {
    private static final int[][] GROUPS = {
            {DesktopLayout.SINGLE, DesktopLayout.SPLIT_H, DesktopLayout.SPLIT_V},
            {DesktopLayout.BIG_LEFT_2, DesktopLayout.BIG_RIGHT_2, DesktopLayout.BIG_TOP_2,
                    DesktopLayout.BIG_BOTTOM_2, DesktopLayout.COLS_3, DesktopLayout.ROWS_3},
            {DesktopLayout.GRID_2X2, DesktopLayout.BIG_LEFT_3, DesktopLayout.BIG_RIGHT_3,
                    DesktopLayout.BIG_TOP_3, DesktopLayout.BIG_BOTTOM_3, DesktopLayout.COLS_4,
                    DesktopLayout.ROWS_4}
    };
    private static final String[] TITLES = {"1 – 2 ô", "3 ô", "4 ô"};
    private static final int PER_ROW = 4;
    // Kích thước cơ sở; place() phóng to (tối đa ×SCALE_MAX) cho vừa màn hình để màn xe lớn vẫn dễ chạm.
    private static final float BASE_W = 128f, BASE_H = 84f, BASE_GAP = 8f, BASE_PAD = 16f, BASE_HEAD = 30f;
    private static final float SCALE_MAX = 1.6f;
    private float CARD_W = BASE_W, CARD_H = BASE_H, GAP = BASE_GAP, PAD = BASE_PAD, HEAD = BASE_HEAD;
    private float sc = 1f;
    private static final int INK = 0xFFF5F5F7;
    private static final int MUTED = 0xFF9A9AA2;
    private static final int ORANGE = 0xFFFF6A2A;

    private final RectF box = new RectF();
    private final RectF card = new RectF();
    private final RectF[] g = new RectF[4];
    private final Path tri = new Path();
    private float ax, ay;
    private int edge;

    LayoutPopup() {
        for (int i = 0; i < g.length; i++) g[i] = new RectF();
    }

    /** @param edge 0 dưới · 1 trái · 2 trên · 3 phải (vị trí dock); anchor = nút bố cục. */
    void place(int edge, RectF anchor, int w, int h) {
        this.edge = edge;
        float bw0 = BASE_PAD * 2 + PER_ROW * BASE_W + (PER_ROW - 1) * BASE_GAP;
        float bh0 = BASE_PAD * 2 - BASE_GAP;
        for (int[] grp : GROUPS) bh0 += BASE_HEAD + rowsOf(grp) * (BASE_H + BASE_GAP);
        sc = Math.min(SCALE_MAX, Math.min((w - 40f - 24f) / bw0, (h - 16f) / bh0));
        if (sc < 0.6f) sc = 0.6f;
        CARD_W = BASE_W * sc;
        CARD_H = BASE_H * sc;
        GAP = BASE_GAP * sc;
        PAD = BASE_PAD * sc;
        HEAD = BASE_HEAD * sc;
        float bw = bw0 * sc;
        float bh = bh0 * sc;
        float l, t;
        switch (edge) {
            case 1:
                l = anchor.right + 14;
                t = anchor.centerY() - bh / 2f;
                break;
            case 2:
                l = anchor.centerX() - bw / 2f;
                t = anchor.bottom + 14;
                break;
            case 3:
                l = anchor.left - 14 - bw;
                t = anchor.centerY() - bh / 2f;
                break;
            default:
                l = anchor.centerX() - bw / 2f;
                t = anchor.top - 14 - bh;
                break;
        }
        if (l + bw > w - 8) l = w - 8 - bw;
        if (l < 8) l = 8;
        if (t + bh > h - 8) t = h - 8 - bh;
        if (t < 8) t = 8;
        box.set(l, t, l + bw, t + bh);
        ax = anchor.centerX();
        ay = anchor.centerY();
    }

    private static int rowsOf(int[] grp) {
        return (grp.length + PER_ROW - 1) / PER_ROW;
    }

    private void cardRect(int gi, int ci, RectF out) {
        float y = box.top + PAD;
        for (int k = 0; k < gi; k++) y += HEAD + rowsOf(GROUPS[k]) * (CARD_H + GAP);
        y += HEAD + (ci / PER_ROW) * (CARD_H + GAP);
        float x = box.left + PAD + (ci % PER_ROW) * (CARD_W + GAP);
        out.set(x, y, x + CARD_W, y + CARD_H);
    }

    /** @return mode (>=0) · -2 chạm trong popup nhưng không trúng thẻ · -1 ngoài popup. */
    int hit(float x, float y) {
        if (!box.contains(x, y)) return -1;
        for (int gi = 0; gi < GROUPS.length; gi++) {
            for (int ci = 0; ci < GROUPS[gi].length; ci++) {
                cardRect(gi, ci, card);
                if (card.contains(x, y)) return GROUPS[gi][ci];
            }
        }
        return -2;
    }

    void draw(Canvas c, Paint paint, int current) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF2121216);
        c.drawRoundRect(box, 20, 20, paint);
        // mũi nhọn trỏ về nút bố cục
        tri.reset();
        switch (edge) {
            case 1:
                tri.moveTo(box.left - 9, Math.max(box.top + 24, Math.min(box.bottom - 24, ay)));
                tri.lineTo(box.left + 2, Math.max(box.top + 24, Math.min(box.bottom - 24, ay)) - 9);
                tri.lineTo(box.left + 2, Math.max(box.top + 24, Math.min(box.bottom - 24, ay)) + 9);
                break;
            case 2:
                tri.moveTo(Math.max(box.left + 24, Math.min(box.right - 24, ax)), box.top - 9);
                tri.lineTo(Math.max(box.left + 24, Math.min(box.right - 24, ax)) - 9, box.top + 2);
                tri.lineTo(Math.max(box.left + 24, Math.min(box.right - 24, ax)) + 9, box.top + 2);
                break;
            case 3:
                tri.moveTo(box.right + 9, Math.max(box.top + 24, Math.min(box.bottom - 24, ay)));
                tri.lineTo(box.right - 2, Math.max(box.top + 24, Math.min(box.bottom - 24, ay)) - 9);
                tri.lineTo(box.right - 2, Math.max(box.top + 24, Math.min(box.bottom - 24, ay)) + 9);
                break;
            default:
                tri.moveTo(Math.max(box.left + 24, Math.min(box.right - 24, ax)), box.bottom + 9);
                tri.lineTo(Math.max(box.left + 24, Math.min(box.right - 24, ax)) - 9, box.bottom - 2);
                tri.lineTo(Math.max(box.left + 24, Math.min(box.right - 24, ax)) + 9, box.bottom - 2);
                break;
        }
        tri.close();
        c.drawPath(tri, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.4f);
        paint.setColor(0x38FFFFFF);
        c.drawRoundRect(box, 20, 20, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.LEFT);
        for (int gi = 0; gi < GROUPS.length; gi++) {
            cardRect(gi, 0, card);
            paint.setColor(MUTED);
            paint.setTextSize(16 * sc);
            c.drawText(TITLES[gi], box.left + PAD + 4, card.top - 8 * sc, paint);
            for (int ci = 0; ci < GROUPS[gi].length; ci++) {
                int mode = GROUPS[gi][ci];
                cardRect(gi, ci, card);
                boolean sel = mode == current;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(sel ? 0xFF3A2A20 : 0xFF1E1E24);
                c.drawRoundRect(card, 14 * sc, 14 * sc, paint);
                if (sel) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(3f * sc);
                    paint.setColor(ORANGE);
                    c.drawRoundRect(card, 14 * sc, 14 * sc, paint);
                    paint.setStyle(Paint.Style.FILL);
                }
                glyph(c, paint, mode, card.left + 12 * sc, card.top + 9 * sc, CARD_W - 24 * sc, CARD_H - 34 * sc, sel);
                paint.setColor(sel ? INK : MUTED);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTextSize(14 * sc);
                c.drawText(DesktopLayout.LABELS[mode], card.centerX(), card.bottom - 8 * sc, paint);
                paint.setTextAlign(Paint.Align.LEFT);
            }
        }
    }

    private void glyph(Canvas c, Paint paint, int mode, float l, float t, float w, float h, boolean sel) {
        float weight = DesktopLayout.defaultWeight(mode);
        if (mode == DesktopLayout.SPLIT_H || mode == DesktopLayout.SPLIT_V) weight = 0.5f;
        DesktopLayout.compute(mode, weight, l, t, l + w, t + h, 3 * sc, g);
        int n = DesktopLayout.paneCount(mode);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(sel ? ORANGE : 0xFF8A8A92);
        for (int i = 0; i < n; i++) {
            if (g[i].width() > 1) c.drawRoundRect(g[i], 3 * sc, 3 * sc, paint);
        }
    }
}
