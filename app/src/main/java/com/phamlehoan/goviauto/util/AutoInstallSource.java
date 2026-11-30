// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.util;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/**
 * Android Auto chỉ liệt kê app có nguồn cài là cửa hàng ứng dụng (com.android.vending). App cài bằng file APK hoặc adb
 * có nguồn rỗng. Lớp này nhận biết tình trạng đó và cho app tự cài lại chính nó qua trình cài đặt hệ thống kèm nguồn
 * "cửa hàng ứng dụng" (cùng cách Govi Remote và King Installer làm). Dùng cho cả cập nhật: cài APK mới bằng
 * {@link #install(Activity, File)}.
 */
public final class AutoInstallSource {
    static final String STORE = "com.android.vending";
    private static final String TAG = "AutoInstallSource";
    private static final String PREFS = "auto_install_source";
    private static final String KEY_ASKED_VERSION = "asked_version";
    private static final String KEY_PENDING = "pending_reinstall";

    /** Tên phiên bản đang chạy (vd 1.1.6). */
    static String currentVersion(Context c) {
        try {
            String v = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
            return v == null ? "0" : v;
        } catch (Throwable t) {
            return "0";
        }
    }

    /** So sánh số phiên bản kiểu 1.1.6 (phần không phải số bị bỏ qua); âm nếu a &lt; b. */
    static int compareVersions(String a, String b) {
        String[] pa = a.split("[^0-9]+"), pb = b.split("[^0-9]+");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            long x = i < pa.length && pa[i].length() > 0 ? Long.parseLong(pa[i]) : 0;
            long y = i < pb.length && pb[i].length() > 0 ? Long.parseLong(pb[i]) : 0;
            if (x != y) return x < y ? -1 : 1;
        }
        return 0;
    }

    private AutoInstallSource() {}

    /** Thư mục chứa APK chờ cài (OtaApkProvider chỉ phục vụ file trong này). */
    static File dir(Context c) {
        File base = c.getExternalCacheDir();
        if (base == null) base = c.getCacheDir();
        File d = new File(base, "ota");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    /** Nguồn cài hiện tại (null nếu không rõ). */
    public static String installer(Context c) {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                return c.getPackageManager().getInstallSourceInfo(c.getPackageName()).getInstallingPackageName();
            }
            return c.getPackageManager().getInstallerPackageName(c.getPackageName());
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean isTrusted(Context c) {
        return STORE.equals(installer(c));
    }

    /** Gọi khi app quay lại màn hình: nếu đang chờ người dùng bật quyền cài đặt và đã bật thì cài tiếp. */
    public static void resumePending(Activity act) {
        try {
            SharedPreferences sp = act.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            if (!sp.getBoolean(KEY_PENDING, false)) return;
            if (isTrusted(act)) { sp.edit().putBoolean(KEY_PENDING, false).apply(); return; }
            if (Build.VERSION.SDK_INT >= 26 && !act.getPackageManager().canRequestPackageInstalls()) return;
            reinstallSelf(act);
        } catch (Throwable t) {
            Log.w(TAG, "tiếp tục cài lại: " + t);
        }
    }

    /** Kiểm tra nguồn cài ở MỖI lần mở app; hỏi nếu chưa phải cửa hàng ứng dụng (Android 5.0+). */
    public static void maybePrompt(final Activity act) {
        try {
            if (Build.VERSION.SDK_INT < 21 || isTrusted(act)) return;
            final SharedPreferences sp = act.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            if (sp.getBoolean(KEY_PENDING, false)) return;   // đang chờ bật quyền: resumePending sẽ cài tiếp
            // Đã bấm Đóng / Cập nhật quyền ở phiên bản X thì không hỏi lại, trừ khi app lên phiên bản mới hơn X.
            final String cur = currentVersion(act);
            String asked = sp.getString(KEY_ASKED_VERSION, null);
            if (asked != null && compareVersions(cur, asked) <= 0) return;
            final String curFinal = cur;
            new AlertDialog.Builder(act)
                    .setTitle("Dùng Govi trên Android Auto")
                    .setMessage("Để Android Auto tin cậy và liệt kê Govi Auto, ứng dụng cần được cài đặt lại một lần.\n\n"
                            + "Bấm \"Cập nhật quyền\" rồi xác nhận cài đặt. Dữ liệu và cài đặt của bạn được giữ nguyên.\n\n"
                            + "Bạn có thể bỏ qua nếu không cần.")
                    .setPositiveButton("Cập nhật quyền", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            // Đánh dấu "đã hỏi" khi trình cài đặt thật sự được mở (xem reinstallSelf)
                            reinstallSelf(act);
                        }
                    })
                    .setNegativeButton("Đóng", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            sp.edit().putString(KEY_ASKED_VERSION, curFinal).apply();
                        }
                    })
                    .setCancelable(false)
                    .show();
        } catch (Throwable t) {
            Log.w(TAG, "hộp thoại nguồn cài: " + t);
        }
    }

    /** Chép APK đang chạy ra thư mục tạm rồi cài lại qua trình cài đặt hệ thống với nguồn cửa hàng. */
    public static void reinstallSelf(Activity act) {
        SharedPreferences sp = act.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        // Chưa cho phép "cài ứng dụng từ nguồn này": mở trang cài đặt, nhớ việc đang chờ; quay lại app sẽ tự cài tiếp
        if (Build.VERSION.SDK_INT >= 26 && !act.getPackageManager().canRequestPackageInstalls()) {
            sp.edit().putBoolean(KEY_PENDING, true).apply();
            try {
                act.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + act.getPackageName())));
                Toast.makeText(act, "Bật \"Cho phép từ nguồn này\" rồi quay lại — app sẽ tự cài tiếp",
                        Toast.LENGTH_LONG).show();
            } catch (Throwable t) {
                Log.w(TAG, "mở cài đặt nguồn không rõ: " + t);
            }
            return;
        }
        // Chỉ đánh dấu "đã hỏi" khi trình cài đặt thật sự được mở
        sp.edit().putBoolean(KEY_PENDING, false).putString(KEY_ASKED_VERSION, currentVersion(act)).apply();
        try {
            File src = new File(act.getApplicationInfo().sourceDir);
            File dst = new File(dir(act), "self.apk");
            FileInputStream in = new FileInputStream(src);
            FileOutputStream out = new FileOutputStream(dst);
            try {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } finally {
                try { in.close(); } catch (Throwable ignored) {}
                out.close();
            }
            install(act, dst);
        } catch (Throwable t) {
            Log.w(TAG, "cài lại lỗi: " + t);
            Toast.makeText(act, "Không cài lại được: " + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /** Cài một APK (đã nằm trong {@link #dir}) bằng intent cài đặt chuẩn kèm nguồn cửa hàng ứng dụng. */
    public static void install(Activity act, File apk) {
        if (Build.VERSION.SDK_INT >= 26 && !act.getPackageManager().canRequestPackageInstalls()) {
            act.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + act.getPackageName())));
            Toast.makeText(act, "Bật \"Cho phép cài ứng dụng từ nguồn này\" rồi quay lại bấm lần nữa",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Uri uri = Build.VERSION.SDK_INT >= 24
                ? Uri.parse("content://" + act.getPackageName() + ".ota/" + apk.getName())
                : Uri.fromFile(apk);
        Intent i = new Intent(Intent.ACTION_INSTALL_PACKAGE);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.putExtra(Intent.EXTRA_INSTALLER_PACKAGE_NAME, STORE);
        i.putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true);
        i.putExtra(Intent.EXTRA_RETURN_RESULT, false);
        i.putExtra("android.content.pm.extra.VERIFICATION_INSTALLER_PACKAGE", STORE);
        i.putExtra(Intent.EXTRA_REFERRER, Uri.parse("android-app://" + STORE));
        act.startActivity(i);
    }
}
