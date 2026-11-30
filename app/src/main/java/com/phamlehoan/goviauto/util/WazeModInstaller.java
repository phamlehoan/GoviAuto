// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.util;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;

import com.phamlehoan.goviauto.aa.AaAlerts;
import com.phamlehoan.goviauto.aa.WazeModClient;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cài đặt / cập nhật Waze Mod từ trang của tác giả Waze Mod (https://wazemod.io.vn).
 * Waze Mod KHÔNG phải Waze trên Google Play: bản clone riêng (tên gói com.chisadin.wazemod), cấp phép dùng mã nguồn,
 * dữ liệu và hướng phát triển riêng. Lớp này không bao giờ mở Google Play và không dùng bản Google Play.
 *
 * Cài bằng đúng cách King Installer: intent cài đặt chuẩn kèm nguồn cài com.android.vending
 * (xem {@link AutoInstallSource#install}). Tải ~170 MB, nên dùng Wi-Fi.
 */
public final class WazeModInstaller {
    /**
     * Liên kết tải MẶC ĐỊNH của tác giả Waze Mod (302 → tệp APK có dấu thời gian trong tên), dùng khi chưa đọc được
     * liên kết từ Firebase. Liên kết đang dùng do admin cấu hình ở RTDB node {@code waze_mod/download_url}
     * (xem {@link #downloadUrl}), đổi được mà không cần build lại app.
     */
    public static final String DEFAULT_DOWNLOAD_URL = "https://wazemod.io.vn/api/download/cmwxe05tw01o701nibe9ublh9";
    private static final String URL_CONFIG =
            "https://g-navi-pro-default-rtdb.asia-southeast1.firebasedatabase.app/waze_mod/download_url.json";
    private static final String KEY_URL = "download_url";
    /** Bản đã kiểm chứng khi viết tính năng này (dùng để nhận biết bản cũ khi chưa có mốc cài đặt). */
    public static final String KNOWN_VERSION_NAME = "5.27.90.900";
    public static final long KNOWN_VERSION_CODE = 1030751L;
    public static final int MIN_SDK = 29;
    public static final String REQUIRED_ABI = "arm64-v8a";
    public static final long APPROX_SIZE = 168L * 1024L * 1024L;

    private static final String PREFS = "waze_mod_installer";
    private static final String APK_NAME = "WazeMod.apk";
    private static final String PART_NAME = "WazeMod.apk.part";
    private static final Pattern STAMP = Pattern.compile("(\\d{8}_\\d{6})");

    private WazeModInstaller() {}

    /** Thông tin bản mới nhất trên máy chủ. */
    public static final class Remote {
        public String finalUrl = "";
        public String stamp = "";      // 20261126_170003 lấy từ tên tệp, rỗng nếu không có
        public String etag = "";
        public String lastModified = "";
        public long size;
    }

    public interface Listener {
        void onProgress(long done, long total);
        void onDone(File apk);
        void onError(String message);
    }

    /** Điều khiển một lần tải (huỷ được). */
    public static final class Task {
        private volatile boolean cancelled;
        public void cancel() { cancelled = true; }
        public boolean isCancelled() { return cancelled; }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------- liên kết tải (đọc từ Firebase RTDB) ----------

    /** Liên kết tải đang dùng: giá trị đã nhớ từ Firebase nếu hợp lệ, không thì liên kết mặc định trong app. */
    public static String downloadUrl(Context c) {
        try {
            String u = prefs(c).getString(KEY_URL, null);
            if (validUrl(u)) return u;
        } catch (Throwable ignored) {
        }
        return DEFAULT_DOWNLOAD_URL;
    }

    private static boolean validUrl(String u) {
        return u != null && u.startsWith("https://") && u.length() < 600 && u.indexOf(' ') < 0
                && u.indexOf('\n') < 0 && u.indexOf('\t') < 0;
    }

    /**
     * Đọc liên kết tải từ Firebase RTDB (REST, công khai, trả chuỗi JSON có nháy kép hoặc null), kiểm hợp lệ rồi nhớ lại.
     * Lỗi mạng / không có / không hợp lệ thì giữ nguyên giá trị cũ. CHẠY TRÊN LUỒNG NỀN; gọi trước mỗi lần kiểm bản mới
     * và trước mỗi lần tải.
     */
    public static void refreshUrl(Context c) {
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(URL_CONFIG).openConnection();
            h.setConnectTimeout(6000);
            h.setReadTimeout(6000);
            if (h.getResponseCode() != 200) return;
            InputStream in = h.getInputStream();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[512];
            int n;
            while ((n = in.read(buf)) > 0 && bo.size() < 2048) bo.write(buf, 0, n);
            in.close();
            String body = new String(bo.toByteArray(), "UTF-8").trim();
            if (body.length() < 2 || "null".equals(body)) return;
            Object v = new org.json.JSONTokener(body).nextValue();
            if (!(v instanceof String)) return;
            String u = ((String) v).trim();
            if (validUrl(u)) prefs(c).edit().putString(KEY_URL, u).apply();
        } catch (Throwable ignored) {
        } finally {
            if (h != null) h.disconnect();
        }
    }

    // ---------- điều kiện máy ----------

    /** Lý do máy không cài được Waze Mod (Android < 10 hoặc không phải arm64-v8a); null nếu đủ điều kiện. */
    public static String unsupportedReason() {
        if (Build.VERSION.SDK_INT < MIN_SDK) {
            return "Waze Mod cần Android 10 trở lên (máy này Android " + Build.VERSION.RELEASE + ").";
        }
        boolean arm64 = false;
        String[] abis = Build.SUPPORTED_ABIS;
        if (abis != null) {
            for (int i = 0; i < abis.length; i++) if (REQUIRED_ABI.equals(abis[i])) arm64 = true;
        }
        if (!arm64) return "Waze Mod chỉ có bản " + REQUIRED_ABI + " (máy này không hỗ trợ).";
        return null;
    }

    // ---------- đã cài gì ----------

    /** Tên gói Waze Mod đang cài (gói đăng ký service API của Waze Mod), hoặc null. */
    public static String installedPackage(Context c) {
        return AaAlerts.wazePackage(c);
    }

    public static String installedVersionName(Context c) {
        try {
            String pkg = installedPackage(c);
            if (pkg == null) return null;
            return c.getPackageManager().getPackageInfo(pkg, 0).versionName;
        } catch (Throwable t) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    public static long installedVersionCode(Context c) {
        try {
            String pkg = installedPackage(c);
            if (pkg == null) return -1L;
            PackageInfo pi = c.getPackageManager().getPackageInfo(pkg, 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Throwable t) {
            return -1L;
        }
    }

    // ---------- hỏi máy chủ bản mới nhất ----------

    /** Gọi HEAD tới liên kết tải (theo chuyển hướng). Chạy trên luồng nền. */
    public static Remote fetchRemote(Context c) throws IOException {
        refreshUrl(c);   // liên kết có thể vừa được admin đổi trên Firebase
        HttpURLConnection h = (HttpURLConnection) new URL(downloadUrl(c)).openConnection();
        try {
            h.setRequestMethod("HEAD");
            h.setInstanceFollowRedirects(true);
            h.setConnectTimeout(10000);
            h.setReadTimeout(15000);
            h.setRequestProperty("User-Agent", "GoviAuto");
            int code = h.getResponseCode();
            if (code != 200) throw new IOException("Máy chủ Waze Mod trả về HTTP " + code);
            Remote r = new Remote();
            r.finalUrl = h.getURL() == null ? "" : h.getURL().toString();
            Matcher m = STAMP.matcher(r.finalUrl);
            if (m.find()) r.stamp = m.group(1);
            String et = h.getHeaderField("ETag");
            r.etag = et == null ? "" : et;
            String lm = h.getHeaderField("Last-Modified");
            r.lastModified = lm == null ? "" : lm;
            String cl = h.getHeaderField("Content-Length");
            try { r.size = cl == null ? 0L : Long.parseLong(cl.trim()); } catch (NumberFormatException ignored) {}
            return r;
        } finally {
            h.disconnect();
        }
    }

    /** Mốc (dấu thời gian trong tên tệp, nếu không có thì ETag) dùng để so sánh bản. */
    private static String markOf(Remote r) {
        return r.stamp.length() > 0 ? r.stamp : r.etag;
    }

    /**
     * Đã cài Waze Mod và có bản mới hơn? Có mốc của lần cài gần nhất thì so mốc; chưa có mốc (cài từ nơi khác)
     * thì so mã phiên bản với bản đã kiểm chứng.
     */
    public static boolean updateAvailable(Context c, Remote remote) {
        if (installedPackage(c) == null) return false;
        String installedMark = prefs(c).getString("installed_mark", "");
        String remoteMark = remote == null ? "" : markOf(remote);
        if (installedMark.length() > 0 && remoteMark.length() > 0) return !installedMark.equals(remoteMark);
        return installedVersionCode(c) < KNOWN_VERSION_CODE;
    }

    /**
     * Gọi khi quay lại app: nếu bản vừa tải đã được cài (gói đúng, mã phiên bản không thấp hơn) thì ghi mốc cài đặt
     * và xoá tệp APK tạm.
     */
    public static void commitIfInstalled(Context c) {
        try {
            SharedPreferences p = prefs(c);
            String dlPkg = p.getString("dl_pkg", "");
            if (dlPkg.length() == 0) return;
            if (!dlPkg.equals(installedPackage(c))) return;
            long dlVc = p.getLong("dl_vc", 0L);
            if (installedVersionCode(c) < dlVc) return;
            p.edit().putString("installed_mark", p.getString("dl_mark", ""))
                    .remove("dl_pkg").remove("dl_vc").remove("dl_mark").apply();
            File apk = new File(AutoInstallSource.dir(c), APK_NAME);
            if (apk.exists()) apk.delete();
            WazeModClient.invalidatePackageCache();
        } catch (Throwable ignored) {
        }
    }

    // ---------- tải ----------

    /** Tệp APK đã tải sẵn và còn hợp lệ (dùng lại khi cài lại, không tải lần nữa). */
    public static File downloadedApk(Context c) {
        File f = new File(AutoInstallSource.dir(c), APK_NAME);
        if (!f.isFile() || f.length() < 10L * 1024L * 1024L) return null;
        if (prefs(c).getString("dl_pkg", "").length() == 0) return null;
        return f;
    }

    /** Kiểm tra còn đủ dung lượng cho tệp tải và quá trình cài; trả thông báo lỗi hoặc null. */
    public static String checkSpace(Context c, long size) {
        long need = size > 0 ? size : APPROX_SIZE;
        try {
            File dir = AutoInstallSource.dir(c);
            StatFs a = new StatFs(dir.getAbsolutePath());
            long freeDl = a.getAvailableBytes();
            if (freeDl < need + 64L * 1024L * 1024L) {
                return "Không đủ dung lượng để tải (cần khoảng " + (need / (1024 * 1024) + 64) + " MB trống).";
            }
            StatFs d = new StatFs(Environment.getDataDirectory().getAbsolutePath());
            if (d.getAvailableBytes() < need + 256L * 1024L * 1024L) {
                return "Không đủ dung lượng để cài (cần khoảng " + (need / (1024 * 1024) + 256) + " MB trống trong bộ nhớ máy).";
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * Tải APK (theo chuyển hướng) về thư mục tạm; báo tiến độ qua Listener (gọi trên luồng nền của lần tải).
     * Kiểm tra tệp tải về thật sự là Waze Mod (có service API) trước khi báo xong.
     */
    public static Task download(final Context ctx, final Remote remote, final Listener l) {
        final Task task = new Task();
        final Context c = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                File part = new File(AutoInstallSource.dir(c), PART_NAME);
                File out = new File(AutoInstallSource.dir(c), APK_NAME);
                HttpURLConnection h = null;
                InputStream in = null;
                FileOutputStream fo = null;
                try {
                    if (out.exists()) out.delete();
                    if (part.exists()) part.delete();
                    refreshUrl(c);   // luôn lấy liên kết mới nhất từ Firebase trước khi tải
                    h = (HttpURLConnection) new URL(downloadUrl(c)).openConnection();
                    h.setInstanceFollowRedirects(true);
                    h.setConnectTimeout(15000);
                    h.setReadTimeout(30000);
                    h.setRequestProperty("User-Agent", "GoviAuto");
                    int code = h.getResponseCode();
                    if (code != 200) throw new IOException("Máy chủ Waze Mod trả về HTTP " + code);
                    long total = h.getContentLength();
                    if (total <= 0 && remote != null) total = remote.size;
                    in = h.getInputStream();
                    fo = new FileOutputStream(part);
                    byte[] buf = new byte[64 * 1024];
                    long done = 0, last = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (task.isCancelled()) throw new IOException("cancelled");
                        fo.write(buf, 0, n);
                        done += n;
                        long now = System.currentTimeMillis();
                        if (now - last > 300L) { last = now; l.onProgress(done, total); }
                    }
                    fo.flush();
                    fo.close();
                    fo = null;
                    l.onProgress(done, total);
                    if (total > 0 && done != total) throw new IOException("Tải chưa đủ (" + done + "/" + total + " byte)");
                    if (!part.renameTo(out)) throw new IOException("Không lưu được tệp tải về");
                    String bad = verify(c, out, remote);
                    if (bad != null) { out.delete(); throw new IOException(bad); }
                    l.onDone(out);
                } catch (Throwable t) {
                    try { if (fo != null) fo.close(); } catch (Throwable ignored) {}
                    part.delete();
                    if (task.isCancelled()) l.onError("Đã huỷ tải.");
                    else l.onError(t.getMessage() == null ? t.toString() : t.getMessage());
                } finally {
                    try { if (in != null) in.close(); } catch (Throwable ignored) {}
                    if (h != null) h.disconnect();
                }
            }
        }, "WazeModDownload").start();
        return task;
    }

    /** Tệp tải về phải là APK có service API của Waze Mod; ghi lại gói / mã phiên bản / mốc để nhận biết sau khi cài. */
    @SuppressWarnings("deprecation")
    private static String verify(Context c, File apk, Remote remote) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageArchiveInfo(apk.getAbsolutePath(), PackageManager.GET_SERVICES);
            if (pi == null || pi.packageName == null) return "Tệp tải về không phải ứng dụng Android hợp lệ.";
            boolean api = false;
            if (pi.services != null) {
                for (int i = 0; i < pi.services.length; i++) {
                    ServiceInfo si = pi.services[i];
                    if (si != null && WazeModClient.SERVICE_CLASS.equals(si.name)) api = true;
                }
            }
            if (!api) return "Tệp tải về không phải Waze Mod (thiếu API tích hợp).";
            long vc = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            prefs(c).edit().putString("dl_pkg", pi.packageName).putLong("dl_vc", vc)
                    .putString("dl_mark", remote == null ? "" : markOf(remote)).apply();
            return null;
        } catch (Throwable t) {
            return "Không kiểm tra được tệp tải về: " + t.getMessage();
        }
    }

    // ---------- cài ----------

    /** Cài APK đã tải bằng trình cài đặt hệ thống với nguồn cài com.android.vending (như King Installer). */
    public static void install(Activity act, File apk) {
        AutoInstallSource.install(act, apk);
    }
}
