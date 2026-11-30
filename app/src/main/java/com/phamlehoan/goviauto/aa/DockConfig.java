// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** App yêu thích hiện giữa dock (thứ tự có nghĩa). Lưu SharedPreferences, ngăn cách bằng dấu phẩy. */
public final class DockConfig {
    public static final int MAX_FAV = 6;
    private static final String PREF = "jarvis_aa_dock";
    private static final String KEY_FAVS = "favs";

    private DockConfig() {}

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** Lần đầu (chưa cấu hình): Bản đồ + YouTube. */
    public static List<String> favourites(Context c) {
        List<String> out = new ArrayList<String>();
        SharedPreferences sp = p(c);
        if (!sp.contains(KEY_FAVS)) {
            out.add("com.google.android.apps.maps");
            out.add("com.google.android.youtube");
            return out;
        }
        String raw = sp.getString(KEY_FAVS, "");
        if (raw == null || raw.length() == 0) return out;
        String[] parts = raw.split(",");
        for (int i = 0; i < parts.length && out.size() < MAX_FAV; i++) {
            String s = parts[i].trim();
            if (s.length() > 0 && !out.contains(s)) out.add(s);
        }
        return out;
    }

    public static void save(Context c, List<String> favs) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < favs.size() && i < MAX_FAV; i++) {
            if (i > 0) b.append(',');
            b.append(favs.get(i));
        }
        p(c).edit().putString(KEY_FAVS, b.toString()).apply();
    }
}
