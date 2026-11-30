// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Cảnh báo dẫn đường của Waze Mod hiển thị trên màn xe Android Auto (độc lập với Govi).
 * Bộ đọc (WazeModClient) ghi dữ liệu vào đây; CarDesktop vẽ bong bóng từ đây.
 * (Vietmap Live đã gỡ — xem docs/VIETMAP-LIVE.md.)
 */
public final class AaAlerts {
    public static final String WAZE = "waze";
    /** Dữ liệu cũ hơn mức này (ms) coi như đã hết (app tắt / không dẫn đường). */
    public static final long STALE_MS = 15000L;

    /** Một cảnh báo (camera, cảnh sát, tai nạn, kẹt xe…). */
    public static final class Alert {
        public String kind = "";      // mã ngắn: police, camera, accident, hazard, jam, other
        public String label = "";     // nhãn hiển thị
        public int distanceM = -1;    // khoảng cách tới cảnh báo (m), -1 nếu không rõ
    }

    /** Ảnh chụp trạng thái từ một ứng dụng. */
    public static final class Data {
        public String source = "";
        public int speedLimit = 0;        // km/h, 0 = không rõ
        public int speedNow = -1;         // km/h, -1 = không rõ
        public boolean navigating = false;
        public String roadName = "";
        public final List<Alert> alerts = new ArrayList<Alert>();
        public long updatedAt;            // SystemClock.uptimeMillis()
    }

    private static final Object LOCK = new Object();
    private static Data waze;
    private static volatile Runnable changeListener;

    private AaAlerts() {}

    public static void setListener(Runnable r) { changeListener = r; }

    // ---------- chế độ xem thử (dữ liệu giả): bộ đọc thật bị bỏ qua cho nguồn đang xem thử ----------
    private static volatile String demoSource = "";
    private static volatile long demoUntil;

    static void demoBegin(String source, long untilMs) {
        demoSource = source == null ? "" : source;
        demoUntil = untilMs;
    }

    static void demoEnd() {
        demoSource = "";
        demoUntil = 0L;
    }

    private static boolean demoBlocks(String source) {
        return source != null && source.equals(demoSource) && System.currentTimeMillis() < demoUntil;
    }

    /** Ghi dữ liệu GIẢ (chỉ AlertDemo gọi): đi qua được lớp chặn xem thử. */
    static void putDemo(Data d) {
        String keep = demoSource;
        demoSource = "";
        try { put(d); } finally { demoSource = keep; }
    }

    static void clearDemo(String source) {
        String keep = demoSource;
        demoSource = "";
        try { clear(source); } finally { demoSource = keep; }
    }

    /** Ghi dữ liệu mới của một nguồn ("waze"). */
    public static void put(Data d) {
        if (d == null) return;
        if (demoBlocks(d.source)) return;
        d.updatedAt = android.os.SystemClock.uptimeMillis();
        synchronized (LOCK) {
            if (WAZE.equals(d.source)) waze = d;
        }
        Runnable r = changeListener;
        if (r != null) r.run();
    }

    public static void clear(String source) {
        if (demoBlocks(source)) return;
        synchronized (LOCK) {
            if (WAZE.equals(source)) waze = null;
        }
        Runnable r = changeListener;
        if (r != null) r.run();
    }

    /** Dữ liệu còn mới của một nguồn, hoặc null nếu chưa có / đã cũ. */
    public static Data get(String source) {
        synchronized (LOCK) {
            Data d = WAZE.equals(source) ? waze : null;
            if (d == null) return null;
            if (android.os.SystemClock.uptimeMillis() - d.updatedAt > STALE_MS) return null;
            return d;
        }
    }

    // ---------- cài đặt bật/tắt từng nguồn ----------

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences("jarvis_aa_alerts", Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c, String source) {
        return p(c).getBoolean("on_" + source, false);
    }

    public static void setEnabled(Context c, String source, boolean on) {
        p(c).edit().putBoolean("on_" + source, on).apply();
        if (!on) clear(source);
    }

    // ---------- chia sẻ lên Govi (độc lập với công tắc hiển thị trên Android Auto) ----------

    public static boolean shareEnabled(Context c, String source) {
        return p(c).getBoolean("share_" + source, false);
    }

    public static void setShareEnabled(Context c, String source, boolean on) {
        p(c).edit().putBoolean("share_" + source, on).apply();
    }

    /** Nguồn đang bật chia sẻ lên Govi và đã cài đúng. */
    public static List<String> shareSources(Context c) {
        List<String> out = new ArrayList<String>();
        if (shareEnabled(c, WAZE) && installedOk(c, WAZE)) out.add(WAZE);
        return Collections.unmodifiableList(out);
    }

    // ---------- đã cài Waze Mod chưa ----------

    /**
     * Tên gói của Waze Mod đang cài (gói nào đăng ký service action {@code com.wazemod.api.action.BIND}), hoặc null.
     * Waze bản Google Play KHÔNG có action này nên không bao giờ được tính là Waze Mod.
     */
    public static String wazePackage(Context c) {
        return WazeModClient.findPackage(c);
    }

    /** Đã cài Waze Mod (không phải Waze Google Play). */
    public static boolean installedOk(Context c, String source) {
        if (!WAZE.equals(source)) return false;
        return wazePackage(c) != null;
    }

    /** Danh sách nguồn đang bật và đã cài đúng. */
    public static List<String> activeSources(Context c) {
        List<String> out = new ArrayList<String>();
        if (enabled(c, WAZE) && installedOk(c, WAZE)) out.add(WAZE);
        return Collections.unmodifiableList(out);
    }
}
