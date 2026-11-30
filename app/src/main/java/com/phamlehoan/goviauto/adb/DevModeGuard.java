// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.adb;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

/**
 * Tự bật Developer options + Gỡ lỗi USB khi bắt đầu chiếu lên xe và tự TẮT khi ngừng chiếu,
 * để điện thoại "sạch" lúc dùng app ngân hàng/nhà nước.
 *
 * <p>Cần quyền {@code WRITE_SECURE_SETTINGS}, cấp MỘT lần qua ADB:
 * {@code adb shell pm grant com.phamlehoan.goviauto android.permission.WRITE_SECURE_SETTINGS}
 * (quyền giữ nguyên sau khi khởi động lại máy). Chỉ tắt những công tắc do chính ta bật; nếu trước đó
 * người dùng đã bật sẵn thì giữ nguyên.
 */
public final class DevModeGuard {
    private static final String TAG = "JarvisAA";
    private static final String PERM = "android.permission.WRITE_SECURE_SETTINGS";
    private static final String PREFS = "jarvis_devguard";
    private static final String K_ENABLED = "enabled";
    private static final String K_PENDING = "pending";
    private static final String K_PREV_DEV = "prev_dev";
    private static final String K_PREV_ADB = "prev_adb";
    private static final String K_A11Y = "a11y_by_us";
    private static final String K_PREV_A11Y_ON = "prev_a11y_on";
    private static final String G_DEV = "development_settings_enabled";
    private static final String G_ADB = "adb_enabled";
    /** Android 15+: tắt việc ẩn nội dung thông báo/app khi đang chia sẻ màn hình (ta chỉ chiếu cho màn xe). */
    private static final String G_SHARE = "disable_screen_share_protections_for_apps_and_notifications";
    private static final String K_PREV_SHARE = "prev_share";
    /** Chờ trước khi tắt để các lần nối lại chớp nhoáng không bật/tắt liên tục. */
    private static final long OFF_DELAY_MS = 15000L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static int holders;
    private static Runnable offTask;

    private DevModeGuard() {}

    public static boolean canToggle(Context c) {
        return c.checkSelfPermission(PERM) == PackageManager.PERMISSION_GRANTED;
    }

    /** Người dùng có bật tính năng tự bật/tắt không (mặc định bật khi đã có quyền). */
    public static boolean isEnabled(Context c) {
        return prefs(c).getBoolean(K_ENABLED, true);
    }

    public static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(K_ENABLED, on).apply();
    }

    public static boolean isActive(Context c) {
        return prefs(c).getBoolean(K_PENDING, false);
    }

    /** Cấp quyền qua cầu nối ADB đang chạy. @return thông báo kết quả. */
    public static String grantViaAdb(Context c) {
        if (canToggle(c)) return "Đã có quyền";
        if (!ShellBridge.ensure(c)) return "Chưa nối được ADB: " + ShellBridge.status();
        try {
            String out = ShellBridge.shell("pm grant " + c.getPackageName() + " " + PERM + " 2>&1; echo done", 8000);
            return canToggle(c) ? "Đã cấp quyền" : ("Chưa cấp được: " + (out == null ? "" : out.trim()));
        } catch (Exception e) {
            return "Lỗi: " + e.getMessage();
        }
    }

    private static String a11yComponent(Context c) {
        return new android.content.ComponentName(c.getPackageName(),
                "com.phamlehoan.goviauto.aa.GoviAccessibilityService").flattenToString();
    }

    /**
     * Chế độ phản chiếu cần Trợ năng để chạm: tự bật trong lúc chiếu (nếu đã có quyền) và tự tắt khi ngừng,
     * vì nhiều app ngân hàng cũng cảnh báo dịch vụ Trợ năng lạ.
     */
    public static synchronized boolean accessibilityBegin(Context c) {
        Context app = c.getApplicationContext();
        if (!isEnabled(app) || !canToggle(app)) return false;
        try {
            android.content.ContentResolver cr = app.getContentResolver();
            String list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            String me = a11yComponent(app);
            if (list != null && list.contains(me)) return true;
            SharedPreferences p = prefs(app);
            if (!isActive(app)) {
                int dev = Settings.Global.getInt(cr, G_DEV, 0);
                int adb = Settings.Global.getInt(cr, G_ADB, 0);
                p.edit().putInt(K_PREV_DEV, dev).putInt(K_PREV_ADB, adb).apply();
            }
            int on = Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0);
            p.edit().putBoolean(K_A11Y, true).putInt(K_PREV_A11Y_ON, on).putBoolean(K_PENDING, true).apply();
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    (list == null || list.length() == 0) ? me : (list + ":" + me));
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            Log.i(TAG, "DevModeGuard: bật Trợ năng chạm cho chế độ phản chiếu");
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "DevModeGuard.accessibilityBegin: " + t);
            return false;
        }
    }

    private static void a11yRestore(Context app) {
        SharedPreferences p = prefs(app);
        if (!p.getBoolean(K_A11Y, false)) return;
        try {
            android.content.ContentResolver cr = app.getContentResolver();
            String list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            String me = a11yComponent(app);
            if (list != null) {
                StringBuilder sb = new StringBuilder();
                for (String part : list.split(":")) {
                    if (part.length() == 0 || part.equals(me)) continue;
                    if (sb.length() > 0) sb.append(':');
                    sb.append(part);
                }
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, sb.toString());
                if (sb.length() == 0) {
                    Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, p.getInt(K_PREV_A11Y_ON, 0));
                }
            }
            Log.i(TAG, "DevModeGuard: đã tắt Trợ năng chạm");
        } catch (Throwable t) {
            Log.w(TAG, "DevModeGuard.a11yRestore: " + t);
        }
        p.edit().putBoolean(K_A11Y, false).apply();
    }

    private static final String G_ADB_WIFI = "adb_wifi_enabled";

    /** Developer options / Gỡ lỗi USB / Gỡ lỗi không dây còn bật không (đọc trực tiếp từ hệ thống). */
    public static boolean developerStillOn(Context c) {
        try {
            android.content.ContentResolver cr = c.getContentResolver();
            return Settings.Global.getInt(cr, G_DEV, 0) != 0
                    || Settings.Global.getInt(cr, G_ADB, 0) != 0
                    || Settings.Global.getInt(cr, G_ADB_WIFI, 0) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Ngắt kết nối: tắt hẳn Gỡ lỗi không dây, Gỡ lỗi USB và Developer options (kể cả khi người dùng tự bật
     * từ trước), trả Trợ năng và bảo vệ chia sẻ màn hình. Cần WRITE_SECURE_SETTINGS.
     * @return true nếu đã tắt sạch; false thì phải mở Cài đặt cho người dùng tự tắt.
     */
    public static synchronized boolean forceOff(Context c) {
        Context app = c.getApplicationContext();
        holders = 0;
        if (offTask != null) {
            MAIN.removeCallbacks(offTask);
            offTask = null;
        }
        shareProtectRestore(app);
        a11yRemoveAlways(app);
        if (canToggle(app)) {
            try {
                android.content.ContentResolver cr = app.getContentResolver();
                Settings.Global.putInt(cr, G_ADB_WIFI, 0);
                Settings.Global.putInt(cr, G_ADB, 0);
                Settings.Global.putInt(cr, G_DEV, 0);
                Log.i(TAG, "DevModeGuard: ngắt kết nối — đã tắt Developer mode");
            } catch (Throwable t) {
                Log.w(TAG, "DevModeGuard.forceOff: " + t);
            }
        }
        prefs(app).edit().putBoolean(K_PENDING, false).apply();
        return !developerStillOn(app);
    }

    public static boolean devOptionsOn(Context c) {
        try { return Settings.Global.getInt(c.getContentResolver(), G_DEV, 0) != 0; }
        catch (Throwable t) { return false; }
    }

    public static boolean wirelessDebugOn(Context c) {
        try { return Settings.Global.getInt(c.getContentResolver(), G_ADB_WIFI, 0) != 0; }
        catch (Throwable t) { return false; }
    }

    /**
     * Kết nối: bật lại Developer options + Gỡ lỗi USB + Gỡ lỗi không dây nếu đã bị tắt (cần WRITE_SECURE_SETTINGS).
     * Ghi nhớ trạng thái cũ để Ngắt kết nối trả về.
     * @return true nếu sau khi ghi, cả ba đã bật.
     */
    public static synchronized boolean enableForConnect(Context c) {
        Context app = c.getApplicationContext();
        if (!canToggle(app)) return false;
        try {
            android.content.ContentResolver cr = app.getContentResolver();
            if (!isActive(app)) {
                prefs(app).edit().putInt(K_PREV_DEV, Settings.Global.getInt(cr, G_DEV, 0))
                        .putInt(K_PREV_ADB, Settings.Global.getInt(cr, G_ADB, 0)).putBoolean(K_PENDING, true).apply();
            }
            Settings.Global.putInt(cr, G_DEV, 1);
            Settings.Global.putInt(cr, G_ADB, 1);
            Settings.Global.putInt(cr, G_ADB_WIFI, 1);
            Log.i(TAG, "DevModeGuard: bật lại Developer mode để kết nối");
        } catch (Throwable t) {
            Log.w(TAG, "DevModeGuard.enableForConnect: " + t);
        }
        return devOptionsOn(app) && wirelessDebugOn(app);
    }

    /** Trợ năng của Govi Auto còn nằm trong danh sách đang bật không (đọc trực tiếp từ hệ thống). */
    public static boolean a11yStillOn(Context c) {
        try {
            String list = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return list != null && list.contains(a11yComponent(c));
        } catch (Throwable t) {
            return false;
        }
    }

    /** Gỡ Trợ năng của ta khỏi danh sách đang bật bất kể ai đã bật (app ngân hàng không cho giao dịch khi còn Trợ năng lạ). */
    private static void a11yRemoveAlways(Context app) {
        if (!canToggle(app)) return;
        try {
            android.content.ContentResolver cr = app.getContentResolver();
            String list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            String me = a11yComponent(app);
            if (list == null || !list.contains(me)) return;
            StringBuilder sb = new StringBuilder();
            for (String part : list.split(":")) {
                if (part.length() == 0 || part.equals(me)) continue;
                if (sb.length() > 0) sb.append(':');
                sb.append(part);
            }
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, sb.toString());
            if (sb.length() == 0) {
                SharedPreferences p = prefs(app);
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED,
                        p.getBoolean(K_A11Y, false) ? p.getInt(K_PREV_A11Y_ON, 0) : 0);
            }
            prefs(app).edit().putBoolean(K_A11Y, false).apply();
            Log.i(TAG, "DevModeGuard: đã gỡ Trợ năng khi ngắt kết nối");
        } catch (Throwable t) {
            Log.w(TAG, "DevModeGuard.a11yRemoveAlways: " + t);
        }
    }

    /** Gọi khi một phiên chiếu bắt đầu. */
    public static synchronized void begin(Context c) {
        Context app = c.getApplicationContext();
        holders++;
        if (offTask != null) {
            MAIN.removeCallbacks(offTask);
            offTask = null;
        }
        if (!isEnabled(app) || !canToggle(app)) return;
        shareProtectOff(app);
        if (isActive(app)) return;
        try {
            int dev = Settings.Global.getInt(app.getContentResolver(), G_DEV, 0);
            int adb = Settings.Global.getInt(app.getContentResolver(), G_ADB, 0);
            prefs(app).edit().putInt(K_PREV_DEV, dev).putInt(K_PREV_ADB, adb).putBoolean(K_PENDING, true).apply();
            if (dev == 0) Settings.Global.putInt(app.getContentResolver(), G_DEV, 1);
            if (adb == 0) Settings.Global.putInt(app.getContentResolver(), G_ADB, 1);
            Log.i(TAG, "DevModeGuard: bật Developer mode cho phiên chiếu (trước đó dev=" + dev + " adb=" + adb + ")");
        } catch (Throwable t) {
            Log.w(TAG, "DevModeGuard.begin: " + t);
        }
    }

    /** Gọi khi một phiên chiếu kết thúc. Tắt lại sau một khoảng ngắn nếu không còn phiên nào. */
    public static synchronized void end(final Context c) {
        final Context app = c.getApplicationContext();
        if (holders > 0) holders--;
        if (holders > 0) return;
        if (!isActive(app) && !prefs(app).contains(K_PREV_SHARE)) return;
        if (offTask != null) MAIN.removeCallbacks(offTask);
        offTask = new Runnable() {
            @Override
            public void run() {
                restoreNow(app);
            }
        };
        MAIN.postDelayed(offTask, OFF_DELAY_MS);
    }

    /** Gọi khi dịch vụ khởi động lại: nếu lần trước bị dừng đột ngột thì trả công tắc về như cũ. */
    public static synchronized void restoreIfStale(Context c) {
        Context app = c.getApplicationContext();
        if (holders == 0 && (isActive(app) || prefs(app).contains(K_PREV_SHARE))) restoreNow(app);
    }

    private static void shareProtectOff(Context app) {
        try {
            SharedPreferences p = prefs(app);
            if (p.contains(K_PREV_SHARE)) return;   // đã tắt rồi trong phiên này
            int prev = Settings.Global.getInt(app.getContentResolver(), G_SHARE, 0);
            p.edit().putInt(K_PREV_SHARE, prev).apply();
            if (prev == 0) Settings.Global.putInt(app.getContentResolver(), G_SHARE, 1);
        } catch (Throwable t) {
            Log.w(TAG, "DevModeGuard.shareProtect: " + t);
        }
    }

    private static void shareProtectRestore(Context app) {
        SharedPreferences p = prefs(app);
        if (!p.contains(K_PREV_SHARE)) return;
        try {
            Settings.Global.putInt(app.getContentResolver(), G_SHARE, p.getInt(K_PREV_SHARE, 0));
        } catch (Throwable t) {
            Log.w(TAG, "DevModeGuard.shareRestore: " + t);
        }
        p.edit().remove(K_PREV_SHARE).apply();
    }

    private static synchronized void restoreNow(Context app) {
        if (holders > 0) return;
        shareProtectRestore(app);
        if (!isActive(app)) return;
        SharedPreferences p = prefs(app);
        int prevDev = p.getInt(K_PREV_DEV, 0);
        int prevAdb = p.getInt(K_PREV_ADB, 0);
        offTask = null;
        a11yRestore(app);
        try {
            // Tắt Gỡ lỗi USB trước, rồi Developer options; chỉ tắt cái mà ta đã bật.
            if (prevAdb == 0) Settings.Global.putInt(app.getContentResolver(), G_ADB, 0);
            if (prevDev == 0) Settings.Global.putInt(app.getContentResolver(), G_DEV, 0);
            Log.i(TAG, "DevModeGuard: đã trả Developer mode về như trước (dev=" + prevDev + " adb=" + prevAdb + ")");
        } catch (Throwable t) {
            Log.w(TAG, "DevModeGuard.restore: " + t);
        }
        p.edit().putBoolean(K_PENDING, false).apply();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
