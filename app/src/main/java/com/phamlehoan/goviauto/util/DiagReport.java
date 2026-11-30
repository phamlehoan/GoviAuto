// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.util;

import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.phamlehoan.goviauto.BuildConfig;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Chẩn đoán lỗi: ghi log của chính app (logcat) vào bộ đệm và gửi báo cáo lên Firestore (REST, collection bug_reports).
 * Bộ ghi chạy nền suốt từ lúc bấm "Chẩn đoán", kể cả khi người dùng chuyển sang màn hình khác để tái hiện lỗi.
 */
public final class DiagReport {
    public static final String APP = "auto";
    private static final String PROJECT = "g-navi-pro";
    private static final int MAX_LINES = 1500;
    private static final int MAX_LOG_CHARS = 60000;

    public interface LineListener { void onLine(String line); }
    public interface Result { void done(boolean ok, String error); }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ArrayList<String> LINES = new ArrayList<String>();
    private static volatile LineListener listener;
    private static volatile boolean running;
    private static Process proc;

    private DiagReport() {}

    public static void setListener(LineListener l) { listener = l; }

    public static boolean isRunning() { return running; }

    public static synchronized void start() {
        if (running) return;
        running = true;
        synchronized (LINES) { LINES.clear(); }
        Thread t = new Thread(new Runnable() {
            @Override public void run() { pump(); }
        }, "diag-logcat");
        t.setDaemon(true);
        t.start();
    }

    public static synchronized void stop() {
        running = false;
        if (proc != null) { try { proc.destroy(); } catch (Throwable ignored) {} proc = null; }
    }

    public static void clear() {
        synchronized (LINES) { LINES.clear(); }
    }

    private static void pump() {
        BufferedReader r = null;
        try {
            try { Runtime.getRuntime().exec(new String[]{"logcat", "-c"}).waitFor(); } catch (Throwable ignored) {}
            proc = Runtime.getRuntime().exec(new String[]{"logcat", "-v", "time", "JarvisAA:V", "*:S"});
            r = new BufferedReader(new InputStreamReader(proc.getInputStream(), "UTF-8"), 8192);
            String s;
            while (running && (s = r.readLine()) != null) {
                final String line = s;
                synchronized (LINES) {
                    LINES.add(line);
                    while (LINES.size() > MAX_LINES) LINES.remove(0);
                }
                final LineListener l = listener;
                if (l != null) MAIN.post(new Runnable() { @Override public void run() { l.onLine(line); } });
            }
        } catch (Throwable ignored) {
        } finally {
            if (r != null) { try { r.close(); } catch (Throwable ignored) {} }
            running = false;
        }
    }

    public static String dump() {
        StringBuilder sb = new StringBuilder();
        sb.append("origin=").append(Provenance.buildId()).append('\n');   // dấu nguồn gốc bản dựng
        synchronized (LINES) { for (String s : LINES) sb.append(s).append('\n'); }
        return sb.toString();
    }

    public static int lineCount() {
        synchronized (LINES) { return LINES.size(); }
    }

    /** Thông tin máy kèm theo log (đầu báo cáo). */
    public static String header() {
        return "App: Govi Auto " + BuildConfig.VERSION_NAME + "\n"
                + "Thiết bị: " + Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE
                + " (SDK " + Build.VERSION.SDK_INT + ")\n";
    }

    /** Gửi báo cáo lên Firestore trên luồng nền; kết quả trả về luồng chính. */
    public static void send(final String carName, final String phoneName, final String contact,
                            final String description, final String message, final Result cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                String err = null;
                try {
                    err = post(carName, phoneName, contact, description, message);
                } catch (Throwable t) {
                    err = String.valueOf(t.getMessage());
                }
                final String e = err;
                MAIN.post(new Runnable() { @Override public void run() { cb.done(e == null, e); } });
            }
        }, "diag-send").start();
    }

    private static String post(String car, String phone, String contact, String desc, String msg) throws Exception {
        String key = BuildConfig.FIREBASE_API_KEY;
        if (key == null || key.length() == 0) return "Bản này chưa cấu hình gửi báo cáo";
        String log = header() + "\n" + dump();
        if (log.length() > MAX_LOG_CHARS) log = log.substring(log.length() - MAX_LOG_CHARS);

        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));

        JSONObject f = new JSONObject();
        f.put("app", str(APP));
        f.put("version", str(BuildConfig.VERSION_NAME));
        f.put("device", str(Build.MANUFACTURER + " " + Build.MODEL + " / Android " + Build.VERSION.RELEASE));
        f.put("carName", str(car));
        f.put("phoneName", str(phone));
        f.put("contact", str(contact));
        f.put("description", str(desc));
        f.put("message", str(msg));
        f.put("log", str(log));
        f.put("status", str("new"));
        f.put("createdAt", new JSONObject().put("timestampValue", iso.format(new Date())));
        byte[] body = new JSONObject().put("fields", f).toString().getBytes("UTF-8");

        URL url = new URL("https://firestore.googleapis.com/v1/projects/" + PROJECT
                + "/databases/(default)/documents/bug_reports?key=" + key);
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        try {
            c.setConnectTimeout(10000);
            c.setReadTimeout(20000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            OutputStream o = c.getOutputStream();
            o.write(body);
            o.close();
            int code = c.getResponseCode();
            if (code >= 200 && code < 300) return null;
            return "Máy chủ từ chối (" + code + ")";
        } finally {
            c.disconnect();
        }
    }

    private static JSONObject str(String v) throws Exception {
        return new JSONObject().put("stringValue", v == null ? "" : v);
    }
}
