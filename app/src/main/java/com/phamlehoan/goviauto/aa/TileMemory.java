// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.content.SharedPreferences;

/** Nhớ app đã mở ở từng ô và mức phóng to của ô (bố cục do DesktopPrefs giữ). */
final class TileMemory {
    private static final String PREF = "jarvis_aa_tiles";
    private static final String KEY_SAVED = "saved";

    private TileMemory() {}

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    static boolean has(Context c) {
        return p(c).getBoolean(KEY_SAVED, false);
    }

    /** @return null nếu ô trống. */
    static String pkg(Context c, int i) {
        String v = p(c).getString("pkg" + i, "");
        return v == null || v.length() == 0 ? null : v;
    }

    static String name(Context c, int i) {
        String v = p(c).getString("name" + i, "");
        return v == null ? "" : v;
    }

    static void save(Context c, String[] pkg, String[] name) {
        SharedPreferences.Editor e = p(c).edit();
        e.putBoolean(KEY_SAVED, true);
        for (int i = 0; i < pkg.length; i++) {
            e.putString("pkg" + i, pkg[i] == null ? "" : pkg[i]);
            e.putString("name" + i, name[i] == null ? "" : name[i]);
        }
        e.apply();
    }

    static int zoom(Context c, int i) {
        return p(c).getInt("zoom" + i, 100);
    }

    static void saveZoom(Context c, int i, int pct) {
        p(c).edit().putInt("zoom" + i, pct).apply();
    }
}
