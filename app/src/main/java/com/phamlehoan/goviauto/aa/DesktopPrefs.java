// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.content.SharedPreferences;

/** Cài đặt desktop HU (dock/layout) — không VIP/OTA. */
public final class DesktopPrefs {
    private static final String PREF = "jarvis_aa_desktop";
    private static final String KEY_SPLIT = "split";
    private static final String KEY_GAP = "gap_mode";
    private static final String KEY_LAYOUT = "layout_mode";
    private static final String KEY_DOCK = "dock_edge";
    private static final String KEY_FREE = "free_tree";
    private static final String KEY_MIRROR = "mirror_mode";
    private static final String KEY_AA_ON = "aa_enabled";    private static final String KEY_GOVI_ROT = "govi_rot_set";

    private DesktopPrefs() {}

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static int layoutMode(Context c) {
        return DesktopLayout.clampMode(p(c).getInt(KEY_LAYOUT, DesktopLayout.SPLIT_H));
    }

    public static void setLayoutMode(Context c, int mode) {
        mode = DesktopLayout.clampMode(mode);
        p(c).edit().putInt(KEY_LAYOUT, mode).apply();
    }

    /** Cây bố cục tự do (FreeLayout.encode); rỗng nếu chưa có. */
    public static String freeTree(Context c) {
        return p(c).getString(KEY_FREE, "");
    }

    public static void setFreeTree(Context c, String tree) {
        p(c).edit().putString(KEY_FREE, tree == null ? "" : tree).apply();
    }

    public static float split(Context c) {
        float v = p(c).getFloat(KEY_SPLIT, 0.5f);
        if (v < 0.28f) v = 0.28f;
        if (v > 0.72f) v = 0.72f;
        return v;
    }

    public static void setSplit(Context c, float split) {
        if (split < 0.28f) split = 0.28f;
        if (split > 0.72f) split = 0.72f;
        p(c).edit().putFloat(KEY_SPLIT, split).apply();
    }

    /** Tỉ lệ kéo của bố cục 3 ô / lưới 2x2: khe dọc (A) và khe ngang (B). */
    public static float weightA(Context c, float def) {
        float v = p(c).getFloat("w_a", def);
        return v < 0.28f ? 0.28f : (v > 0.72f ? 0.72f : v);
    }

    public static float weightB(Context c, float def) {
        float v = p(c).getFloat("w_b", def);
        return v < 0.28f ? 0.28f : (v > 0.72f ? 0.72f : v);
    }

    public static void setWeights(Context c, float a, float b) {
        p(c).edit().putFloat("w_a", a).putFloat("w_b", b).apply();
    }

    /** 0=hep, 1=vừa, 2=rộng — nhân gap layout. */
    public static int gapMode(Context c) {
        return p(c).getInt(KEY_GAP, 1);
    }

    public static void setGapMode(Context c, int mode) {
        if (mode < 0) mode = 0;
        if (mode > 2) mode = 2;
        p(c).edit().putInt(KEY_GAP, mode).apply();
    }

    public static void cycleGap(Context c) {
        setGapMode(c, (gapMode(c) + 1) % 3);
    }

    public static void cycleSplitPreset(Context c) {
        float cur = split(c);
        float next;
        if (cur < 0.40f) next = 0.5f;
        else if (cur < 0.58f) next = 0.66f;
        else next = 0.34f;
        setSplit(c, next);
    }

    public static void cycleLayoutMode(Context c) {
        int cur = DesktopLayout.clampMode(layoutMode(c));
        int idx = 0;
        for (int i = 0; i < DesktopLayout.ORDER.length; i++) if (DesktopLayout.ORDER[i] == cur) idx = i;
        setLayoutMode(c, DesktopLayout.ORDER[(idx + 1) % DesktopLayout.ORDER.length]);
    }

    /** Remote đã bật khóa xoay ngang trong Govi (cần trả lại khi ngắt kết nối). */
    public static boolean goviRotSet(Context c) {
        return p(c).getBoolean(KEY_GOVI_ROT, false);
    }

    public static void setGoviRotSet(Context c, boolean v) {
        p(c).edit().putBoolean(KEY_GOVI_ROT, v).apply();
    }

    /** Android Auto đang bật (đã bấm Kết nối): quyết định có mở cổng 5277 khi mở app hay không. */
    public static boolean aaEnabled(Context c) {
        return p(c).getBoolean(KEY_AA_ON, false);
    }

    public static void setAaEnabled(Context c, boolean on) {
        p(c).edit().putBoolean(KEY_AA_ON, on).apply();
    }

    /** Chế độ phản chiếu (không cần ADB): ô duy nhất chiếu màn hình điện thoại đang chạy Govi. */
    public static boolean mirrorMode(Context c) {
        return p(c).getBoolean(KEY_MIRROR, false);
    }

    public static void setMirrorMode(Context c, boolean on) {
        p(c).edit().putBoolean(KEY_MIRROR, on).apply();
    }

    /** Vị trí dock: 0 dưới · 1 trái · 2 trên · 3 phải. */
    public static int dockEdge(Context c) {
        int v = p(c).getInt(KEY_DOCK, 0);
        return v < 0 || v > 3 ? 0 : v;
    }

    public static void setDockEdge(Context c, int edge) {
        if (edge < 0 || edge > 3) edge = 0;
        p(c).edit().putInt(KEY_DOCK, edge).apply();
    }

    public static void cycleDockEdge(Context c) {
        setDockEdge(c, (dockEdge(c) + 1) % 4);
    }
}
