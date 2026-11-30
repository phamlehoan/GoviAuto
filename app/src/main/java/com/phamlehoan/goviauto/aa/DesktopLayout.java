// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.graphics.RectF;

/**
 * Bố cục ô kiểu LuxCar AutoLayout / LayoutSplit.
 * Hỗ trợ 1–4 ô. Ô 0 luôn là ô lớn nhất / chính. Chỉ SPLIT_H, SPLIT_V, BIG_LEFT_2, GRID_2X2 kéo được khe;
 * các kiểu còn lại chia theo tỉ lệ cố định.
 * Số 3 và 4 (Lớn trái / Lớn phải 2 ô) đã bỏ: giá trị đã lưu được đổi thành SPLIT_H, đừng dùng lại hai số này.
 */
public final class DesktopLayout {
    public static final int SINGLE = 0;
    public static final int SPLIT_H = 1;
    public static final int SPLIT_V = 2;
    public static final int BIG_LEFT_2 = 5;
    public static final int GRID_2X2 = 6;
    public static final int COLS_3 = 7;
    public static final int ROWS_3 = 8;
    public static final int BIG_RIGHT_2 = 9;
    public static final int BIG_TOP_2 = 10;
    public static final int BIG_BOTTOM_2 = 11;
    public static final int COLS_4 = 12;
    public static final int ROWS_4 = 13;
    public static final int BIG_LEFT_3 = 14;
    public static final int BIG_RIGHT_3 = 15;
    public static final int BIG_TOP_3 = 16;
    public static final int BIG_BOTTOM_3 = 17;
    /** Bố cục tự do (vuốt từ lề mở ô): cây chia đôi do CarDesktop giữ, không có trong ORDER / popup. */
    public static final int FREE = 18;
    public static final int MODE_COUNT = 19;

    /** Số ô hiện có của bố cục FREE (CarDesktop cập nhật mỗi khi cây đổi). */
    public static volatile int freeCount = 2;

    /** Thứ tự hiển thị trong popup / khi bấm chuyển. */
    public static final int[] ORDER = {
            SINGLE, SPLIT_H, SPLIT_V,
            BIG_LEFT_2, BIG_RIGHT_2, BIG_TOP_2, BIG_BOTTOM_2, COLS_3, ROWS_3,
            GRID_2X2, BIG_LEFT_3, BIG_RIGHT_3, BIG_TOP_3, BIG_BOTTOM_3, COLS_4, ROWS_4
    };

    public static final String[] LABELS = new String[MODE_COUNT];
    static {
        LABELS[SINGLE] = "Một màn";
        LABELS[SPLIT_H] = "Trái — Phải";
        LABELS[SPLIT_V] = "Trên — Dưới";
        LABELS[BIG_LEFT_2] = "Lớn trái";
        LABELS[BIG_RIGHT_2] = "Lớn phải";
        LABELS[BIG_TOP_2] = "Lớn trên";
        LABELS[BIG_BOTTOM_2] = "Lớn dưới";
        LABELS[COLS_3] = "3 cột";
        LABELS[ROWS_3] = "3 hàng";
        LABELS[GRID_2X2] = "Lưới 2×2";
        LABELS[BIG_LEFT_3] = "Lớn trái";
        LABELS[BIG_RIGHT_3] = "Lớn phải";
        LABELS[BIG_TOP_3] = "Lớn trên";
        LABELS[BIG_BOTTOM_3] = "Lớn dưới";
        LABELS[COLS_4] = "4 cột";
        LABELS[ROWS_4] = "4 hàng";
        LABELS[FREE] = "Tự do";
        for (int i = 0; i < MODE_COUNT; i++) if (LABELS[i] == null) LABELS[i] = "";
    }

    private DesktopLayout() {}

    public static int clampMode(int mode) {
        if (mode < 0 || mode >= MODE_COUNT) return SPLIT_H;
        if (mode == 3 || mode == 4) return SPLIT_H;
        return mode;
    }

    public static int paneCount(int mode) {
        switch (clampMode(mode)) {
            case SINGLE: return 1;
            case SPLIT_H:
            case SPLIT_V: return 2;
            case BIG_LEFT_2:
            case BIG_RIGHT_2:
            case BIG_TOP_2:
            case BIG_BOTTOM_2:
            case COLS_3:
            case ROWS_3: return 3;
            case GRID_2X2:
            case BIG_LEFT_3:
            case BIG_RIGHT_3:
            case BIG_TOP_3:
            case BIG_BOTTOM_3:
            case COLS_4:
            case ROWS_4: return 4;
            case FREE: return Math.max(1, Math.min(4, freeCount));
            default: return 2;
        }
    }

    /** Tỉ lệ ô 0 mặc định của kiểu 2 ô. */
    public static float defaultWeight(int mode) {
        return 0.5f;
    }

    /** Tỉ lệ ô chính với các kiểu "lớn + nhỏ" cố định. */
    private static final float BIG = 0.62f;

    /**
     * Tính rect từng ô trong vùng content (đã trừ dock/pad).
     * @param weight tỉ lệ ô 0 theo trục chia chính (0.28–0.72), chỉ áp cho SPLIT_H / SPLIT_V
     */
    public static void compute(int mode, float weight, float left, float top, float right, float bottom,
            float gap, RectF[] out) {
        mode = clampMode(mode);
        if (weight < 0.28f) weight = 0.28f;
        if (weight > 0.72f) weight = 0.72f;
        float w = right - left;
        float h = bottom - top;
        for (int i = 0; i < out.length; i++) {
            if (out[i] == null) out[i] = new RectF();
            out[i].setEmpty();
        }
        switch (mode) {
            case SINGLE:
                out[0].set(left, top, right, bottom);
                break;
            case SPLIT_H: {
                float mid = left + (w - gap) * weight;
                out[0].set(left, top, mid, bottom);
                out[1].set(mid + gap, top, right, bottom);
                break;
            }
            case SPLIT_V: {
                float mid = top + (h - gap) * weight;
                out[0].set(left, top, right, mid);
                out[1].set(left, mid + gap, right, bottom);
                break;
            }
            case BIG_LEFT_2: {
                float mid = left + (w - gap) * BIG;
                float half = top + (h - gap) * 0.5f;
                out[0].set(left, top, mid, bottom);
                out[1].set(mid + gap, top, right, half);
                out[2].set(mid + gap, half + gap, right, bottom);
                break;
            }
            case BIG_RIGHT_2: {
                float mid = left + (w - gap) * (1f - BIG);
                float half = top + (h - gap) * 0.5f;
                out[0].set(mid + gap, top, right, bottom);
                out[1].set(left, top, mid, half);
                out[2].set(left, half + gap, mid, bottom);
                break;
            }
            case BIG_TOP_2: {
                float mid = top + (h - gap) * BIG;
                float half = left + (w - gap) * 0.5f;
                out[0].set(left, top, right, mid);
                out[1].set(left, mid + gap, half, bottom);
                out[2].set(half + gap, mid + gap, right, bottom);
                break;
            }
            case BIG_BOTTOM_2: {
                float mid = top + (h - gap) * (1f - BIG);
                float half = left + (w - gap) * 0.5f;
                out[0].set(left, mid + gap, right, bottom);
                out[1].set(left, top, half, mid);
                out[2].set(half + gap, top, right, mid);
                break;
            }
            case COLS_3:
                rowOf(out, 0, 3, left, top, right, bottom, gap);
                break;
            case ROWS_3:
                stack(out, 0, 3, left, top, right, bottom, gap);
                break;
            case GRID_2X2: {
                float mx = left + (w - gap) * 0.5f;
                float my = top + (h - gap) * 0.5f;
                out[0].set(left, top, mx, my);
                out[1].set(mx + gap, top, right, my);
                out[2].set(left, my + gap, mx, bottom);
                out[3].set(mx + gap, my + gap, right, bottom);
                break;
            }
            case BIG_LEFT_3: {
                float mid = left + (w - gap) * BIG;
                out[0].set(left, top, mid, bottom);
                stack(out, 1, 3, mid + gap, top, right, bottom, gap);
                break;
            }
            case BIG_RIGHT_3: {
                float mid = left + (w - gap) * (1f - BIG);
                out[0].set(mid + gap, top, right, bottom);
                stack(out, 1, 3, left, top, mid, bottom, gap);
                break;
            }
            case BIG_TOP_3: {
                float mid = top + (h - gap) * BIG;
                out[0].set(left, top, right, mid);
                rowOf(out, 1, 3, left, mid + gap, right, bottom, gap);
                break;
            }
            case BIG_BOTTOM_3: {
                float mid = top + (h - gap) * (1f - BIG);
                out[0].set(left, mid + gap, right, bottom);
                rowOf(out, 1, 3, left, top, right, mid, gap);
                break;
            }
            case COLS_4:
                rowOf(out, 0, 4, left, top, right, bottom, gap);
                break;
            case ROWS_4:
                stack(out, 0, 4, left, top, right, bottom, gap);
                break;
            default:
                out[0].set(left, top, right, bottom);
        }
    }

    /** n ô cạnh nhau (chia đều theo chiều ngang) bắt đầu từ chỉ số first. */
    private static void rowOf(RectF[] out, int first, int n, float l, float t, float r, float b, float gap) {
        float cw = (r - l - gap * (n - 1)) / n;
        for (int i = 0; i < n; i++) {
            float x = l + i * (cw + gap);
            out[first + i].set(x, t, x + cw, b);
        }
    }

    /** n ô xếp chồng (chia đều theo chiều dọc) bắt đầu từ chỉ số first. */
    private static void stack(RectF[] out, int first, int n, float l, float t, float r, float b, float gap) {
        float ch = (b - t - gap * (n - 1)) / n;
        for (int i = 0; i < n; i++) {
            float y = t + i * (ch + gap);
            out[first + i].set(l, y, r, y + ch);
        }
    }

    private static float clampW(float v) {
        if (v < 0.28f) return 0.28f;
        if (v > 0.72f) return 0.72f;
        return v;
    }

    /**
     * Như compute(), nhưng 3 ô (lớn trái) / lưới 2x2 có hai tỉ lệ kéo được:
     * wA = vị trí khe dọc (trái|phải), wB = vị trí khe ngang (trên|dưới, trong cột phải hoặc toàn lưới).
     */
    public static void computeEx(int mode, float weight, float wA, float wB, float left, float top,
            float right, float bottom, float gap, RectF[] out) {
        mode = clampMode(mode);
        if (mode != BIG_LEFT_2 && mode != GRID_2X2) {
            compute(mode, weight, left, top, right, bottom, gap, out);
            return;
        }
        for (int i = 0; i < out.length; i++) {
            if (out[i] == null) out[i] = new RectF();
            out[i].setEmpty();
        }
        float mx = left + (right - left - gap) * clampW(wA);
        float my = top + (bottom - top - gap) * clampW(wB);
        if (mode == BIG_LEFT_2) {
            out[0].set(left, top, mx, bottom);
            out[1].set(mx + gap, top, right, my);
            out[2].set(mx + gap, my + gap, right, bottom);
        } else {
            out[0].set(left, top, mx, my);
            out[1].set(mx + gap, top, right, my);
            out[2].set(left, my + gap, mx, bottom);
            out[3].set(mx + gap, my + gap, right, bottom);
        }
    }

    public static boolean isHorizontalSeam(int mode) {
        mode = clampMode(mode);
        return mode == SPLIT_H || mode == BIG_LEFT_2;
    }

    public static boolean isVerticalSeam(int mode) {
        return clampMode(mode) == SPLIT_V;
    }

    public static boolean supportsDragWeight(int mode) {
        mode = clampMode(mode);
        return mode == SPLIT_H || mode == SPLIT_V;
    }
}
