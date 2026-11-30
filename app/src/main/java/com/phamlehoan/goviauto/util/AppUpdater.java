// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.phamlehoan.goviauto.util;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import com.phamlehoan.goviauto.BuildConfig;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cập nhật OTA: hỏi GitHub Releases (bản "latest", không cần token), so versionCode, tải {@value #ASSET} rồi cài qua
 * {@link AutoInstallSource#install} (nguồn cài là cửa hàng ứng dụng để Android Auto vẫn liệt kê app).
 *
 * versionCode của bản phát hành do CI ghi trong phần mô tả release dòng {@code versionCode: N}
 * (dự phòng: đuôi tag {@code -bN} → 100 + N). Bản pre-release không được coi là "latest" nên không được đề xuất.
 */
public final class AppUpdater {
    private static final String TAG = "AppUpdater";
    private static final String API = "https://api.github.com/repos/phamlehoan/GoviAuto/releases/latest";
    static final String ASSET = "govi-auto.apk";
    private static final String PREFS = "goviauto_update";
    private static final long CHECK_EVERY_MS = 6L * 60L * 60L * 1000L;
    private static final long MIN_APK_BYTES = 1024L * 1024L;
    private static volatile boolean busy;

    private AppUpdater() {}

    /**
     * @param manual true = người dùng bấm nút: bỏ qua giới hạn 6 giờ, bỏ qua "đã bỏ qua bản này" và báo cả khi đã mới nhất.
     */
    public static void checkAsync(final Activity act, final boolean manual) {
        if (act == null || busy) return;
        final Context app = act.getApplicationContext();
        final SharedPreferences sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        if (!manual && now - sp.getLong("checkedAt", 0L) < CHECK_EVERY_MS) return;
        busy = true;
        final Handler ui = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Release r = fetchLatest();
                    sp.edit().putLong("checkedAt", System.currentTimeMillis()).apply();
                    if (r == null || r.url == null) {
                        if (manual) toast(ui, act, "Không tìm thấy bản cập nhật");
                        return;
                    }
                    if (r.code <= BuildConfig.VERSION_CODE) {
                        if (manual) toast(ui, act, "Bạn đang dùng bản mới nhất");
                        return;
                    }
                    if (!manual && r.code <= sp.getInt("skippedCode", 0)) return;   // đã bỏ qua; chỉ hỏi lại khi có bản mới hơn
                    showDialog(ui, act, sp, r);
                } catch (Throwable t) {
                    Log.w(TAG, "kiểm tra cập nhật: " + t);
                    if (manual) toast(ui, act, "Không kiểm tra được cập nhật (lỗi mạng?)");
                } finally {
                    busy = false;
                }
            }
        }, "GoviAutoUpdate").start();
    }

    private static final class Release {
        String name = "";
        String notes = "";
        String url;
        long size;
        int code;
    }

    private static Release fetchLatest() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(API).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "GoviAuto-OTA");
        try {
            if (c.getResponseCode() != 200) return null;
            JSONObject j = new JSONObject(readAll(c.getInputStream()));
            if (j.optBoolean("prerelease") || j.optBoolean("draft")) return null;
            Release r = new Release();
            String tag = j.optString("tag_name", "");
            r.name = j.optString("name", tag);
            String body = j.optString("body", "");
            r.notes = body;
            Matcher m = Pattern.compile("versionCode:\\s*(\\d+)").matcher(body);
            if (m.find()) {
                r.code = Integer.parseInt(m.group(1));
            } else {
                Matcher t = Pattern.compile("-b(\\d+)$").matcher(tag);
                if (t.find()) r.code = 100 + Integer.parseInt(t.group(1));
            }
            JSONArray assets = j.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (ASSET.equals(a.optString("name"))) {
                        r.url = a.optString("browser_download_url", null);
                        r.size = a.optLong("size", 0L);
                    }
                }
            }
            return r;
        } finally {
            c.disconnect();
        }
    }

    private static void showDialog(Handler ui, final Activity act, final SharedPreferences sp, final Release r) {
        ui.post(new Runnable() {
            @Override public void run() {
                if (act.isFinishing()) return;
                String notes = r.notes.replaceAll("(?m)^versionCode:.*$", "").trim();
                if (notes.length() > 400) notes = notes.substring(0, 400) + "…";
                String msg = "Có bản mới: " + r.name + (notes.length() > 0 ? "\n\n" + notes : "")
                        + "\n\nBản đang dùng: " + BuildConfig.VERSION_NAME;
                new AlertDialog.Builder(act)
                        .setTitle("Cập nhật Govi Auto")
                        .setMessage(msg)
                        .setPositiveButton("Cập nhật", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) { download(act, r); }
                        })
                        .setNegativeButton("Bỏ qua", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                sp.edit().putInt("skippedCode", r.code).apply();
                            }
                        })
                        .show();
            }
        });
    }

    private static void download(final Activity act, final Release r) {
        final Handler ui = new Handler(Looper.getMainLooper());
        toast(ui, act, "Đang tải bản cập nhật…");
        new Thread(new Runnable() {
            @Override public void run() {
                File dst = new File(AutoInstallSource.dir(act), ASSET);
                File tmp = new File(dst.getPath() + ".part");
                HttpURLConnection c = null;
                try {
                    c = (HttpURLConnection) new URL(r.url).openConnection();
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(30000);
                    c.setRequestProperty("User-Agent", "GoviAuto-OTA");
                    if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
                    InputStream in = c.getInputStream();
                    FileOutputStream out = new FileOutputStream(tmp);
                    try {
                        byte[] buf = new byte[64 * 1024];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    } finally {
                        try { in.close(); } catch (Throwable ignored) {}
                        out.close();
                    }
                    if (tmp.length() < MIN_APK_BYTES || (r.size > 0 && tmp.length() != r.size)) {
                        throw new Exception("tệp tải về không đủ/không đúng kích thước");
                    }
                    PackageInfo pi = act.getPackageManager().getPackageArchiveInfo(tmp.getPath(), 0);
                    if (pi == null || !act.getPackageName().equals(pi.packageName)) {
                        throw new Exception("tệp tải về không phải Govi Auto");
                    }
                    if (dst.exists()) dst.delete();
                    if (!tmp.renameTo(dst)) throw new Exception("không lưu được tệp");
                    final File apk = dst;
                    ui.post(new Runnable() {
                        @Override public void run() { AutoInstallSource.install(act, apk); }
                    });
                } catch (Throwable t) {
                    Log.w(TAG, "tải cập nhật lỗi: " + t);
                    tmp.delete();
                    toast(ui, act, "Tải cập nhật lỗi: " + t.getMessage());
                } finally {
                    if (c != null) c.disconnect();
                }
            }
        }, "GoviAutoDownload").start();
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toString("UTF-8");
    }

    private static void toast(Handler ui, final Context c, final String s) {
        ui.post(new Runnable() {
            @Override public void run() { Toast.makeText(c, s, Toast.LENGTH_LONG).show(); }
        });
    }
}
