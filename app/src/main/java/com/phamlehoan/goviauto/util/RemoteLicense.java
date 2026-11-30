// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.phamlehoan.goviauto.BuildConfig;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Cổng phiên bản cho Govi Auto (cùng ý tưởng LicenseManager phía xe): đọc REST versions_auto/ trên Firebase RTDB,
 * không cần đăng nhập. Hiện MIỄN PHÍ cho mọi người; chỉ ép phiên bản tối thiểu để sau này buộc cập nhật.
 * Lỗi mạng / chưa có cache → KHÔNG khoá người dùng.
 */
public final class RemoteLicense {
    private static final String TAG = "RemoteLicense";
    private static final String URL_VERSIONS =
            "https://g-navi-pro-default-rtdb.asia-southeast1.firebasedatabase.app/versions_auto.json";
    private static final String PREFS = "goviauto_license";
    /** Chỉ để khỏi gọi liên tục khi người dùng chuyển màn qua lại; mỗi lần mở app đều kiểm lại. */
    private static final long REFRESH_MS = 30L * 1000;
    /** Đã ép cập nhật (đóng Android Auto + mở màn chặn) trong lần chặn hiện tại. */
    private static volatile boolean enforced;

    /**
     * Chỗ dành cho giấy phép trả phí sau này (licenses_auto/{deviceId}, như Govi). Hiện chưa có UI thanh toán.
     */
    public enum Status { FREE /* , TRIAL, PAID, EXPIRED — thêm khi có thu phí */ }

    private static volatile boolean fetching;

    private RemoteLicense() {}

    public static Status status(Context c) { return Status.FREE; }

    /** Gọi từ Application.onCreate. */
    public static void init(Context c) {
        // Khởi động app: luôn hỏi lại server, không dùng cache cũ
        prefs(c.getApplicationContext()).edit().putLong("checkedAt", 0L).apply();
        refreshIfStale(c);
    }

    /**
     * Bản đang cài thấp hơn mức tối thiểu: tắt phiên Android Auto rồi mở màn chặn (xoá hết màn cũ của app).
     * Gọi sau mỗi lần tải xong giá trị từ server. Android 10+ có thể từ chối mở màn từ nền; khi đó phiên AA vẫn
     * bị tắt và lần mở app/màn AA kế tiếp sẽ bị chặn.
     */
    private static void enforceIfBlocked(Context app) {
        if (!isBlocked(app)) { enforced = false; return; }
        if (enforced) return;
        enforced = true;
        Log.w(TAG, "bản " + BuildConfig.VERSION_NAME + " < min " + minVersion(app) + " → tắt Android Auto, ép cập nhật");
        try { app.stopService(new android.content.Intent(app,
                com.phamlehoan.goviauto.aa.AaProjectionService.class)); } catch (Throwable ignored) {}
        try { com.phamlehoan.goviauto.aa.AaKeepAliveActivity.dismiss(app); } catch (Throwable ignored) {}
        try {
            android.content.Intent i = new android.content.Intent(app,
                    com.phamlehoan.goviauto.ui.UpdateRequiredActivity.class);
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                    | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
            app.startActivity(i);
        } catch (Throwable t) {
            Log.w(TAG, "mở màn chặn: " + t);
        }
    }

    /** Gọi khi app quay lại foreground: làm mới nếu cache cũ hơn 6 giờ. */
    public static void refreshIfStale(Context c) {
        final Context app = c.getApplicationContext();
        long last = prefs(app).getLong("checkedAt", 0);
        if (System.currentTimeMillis() - last < REFRESH_MS && last != 0) return;
        if (fetching) return;
        fetching = true;
        new Thread(new Runnable() {
            @Override public void run() {
                try { fetch(app); } catch (Throwable t) { Log.w(TAG, "fetch lỗi: " + t); }
                finally { fetching = false; }
            }
        }, "RemoteLicense").start();
    }

    public static boolean isBlocked(Context c) {
        String min = minVersion(c);
        if (min == null || min.length() == 0) return false;
        return compare(min, BuildConfig.VERSION_NAME) > 0;
    }

    public static String minVersion(Context c) { return prefs(c).getString("min", ""); }

    public static String currentVersion(Context c) { return prefs(c).getString("current", ""); }

    /** So từng đoạn số; chuỗi không đọc được coi là 0.0.0 → trả 0 nếu một bên không parse được (cho phép). */
    static int compare(String a, String b) {
        int[] x = parse(a), y = parse(b);
        if (x == null || y == null) return 0;
        for (int i = 0; i < 4; i++) {
            if (x[i] != y[i]) return x[i] < y[i] ? -1 : 1;
        }
        return 0;
    }

    private static int[] parse(String v) {
        if (v == null) return null;
        v = v.trim();
        if (v.startsWith("v") || v.startsWith("V")) v = v.substring(1);
        if (v.length() == 0 || v.indexOf('-') >= 0 && v.startsWith("0.0.0")) return null;
        int dash = v.indexOf('-');
        if (dash >= 0) v = v.substring(0, dash);
        String[] p = v.split("\\.");
        if (p.length < 1 || p.length > 4) return null;
        int[] r = new int[4];
        try {
            for (int i = 0; i < p.length; i++) r[i] = Integer.parseInt(p[i].trim());
        } catch (NumberFormatException e) {
            return null;
        }
        return r;
    }

    private static void fetch(Context c) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(URL_VERSIONS).openConnection();
        h.setConnectTimeout(8000);
        h.setReadTimeout(8000);
        try {
            if (h.getResponseCode() != 200) return;
            InputStream in = h.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int n;
            while ((n = in.read(buf)) > 0 && bo.size() < 8192) bo.write(buf, 0, n);
            in.close();
            String body = new String(bo.toByteArray(), "UTF-8").trim();
            if (body.length() == 0 || "null".equals(body)) return;
            JSONObject o = new JSONObject(body);
            SharedPreferences.Editor e = prefs(c).edit();
            e.putString("min", o.optString("min", ""));
            e.putString("current", o.optString("current", ""));
            e.putLong("checkedAt", System.currentTimeMillis());
            e.apply();
            enforceIfBlocked(c);
        } finally {
            h.disconnect();
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
