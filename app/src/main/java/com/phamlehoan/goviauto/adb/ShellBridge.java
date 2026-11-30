// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.adb;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.util.Log;

/**
 * Cầu nối ADB local giống LuxCar: điện thoại nói với adbd của chính nó
 * (127.0.0.1:5555) để chạy lệnh shell như {@code am start --display}.
 * Cần bật một lần: {@code adb tcpip 5555} (cáp USB) hoặc Gỡ lỗi không dây.
 */
public final class ShellBridge {
    private static final String TAG = "JarvisAA";
    private static final String HOST = "127.0.0.1";
    private static final int PORT = 5555;

    private static final Object LOCK = new Object();
    private static AdbChannel channel;
    private static AdbConnection connection;
    private static String lastError = "chưa kết nối";
    private static boolean ready;
    private static WirelessAdb wadb;   // != null khi đang đi đường Gỡ lỗi không dây

    private ShellBridge() {}

    public static String status() {
        synchronized (LOCK) {
            return ready ? ("ADB sẵn sàng :" + PORT) : lastError;
        }
    }

    public static boolean isReady() {
        synchronized (LOCK) {
            return ready;
        }
    }

    private static int probeFailStreak;

    /** Kết nối / giữ phiên với adbd local. */
    public static boolean ensure(Context context) {
        synchronized (LOCK) {
            if (ready && (connection != null || wadb != null)) {
                try {
                    String id = run("echo ok", 3000);
                    if (id != null && id.toLowerCase().contains("ok")) {
                        probeFailStreak = 0;
                        return true;
                    }
                    probeFailStreak++;
                } catch (Exception e) {
                    probeFailStreak++;
                    Log.w(TAG, "ADB probe fail #" + probeFailStreak + ": "
                            + e.getClass().getSimpleName());
                }
                // Một lần timeout dưới tải không đóng kênh — tránh kéo theo relaunch app.
                if (probeFailStreak < 3) return true;
                closeLocked();
                probeFailStreak = 0;
            }
            Context app = context.getApplicationContext();
            try {
                closeLocked();
                channel = new TcpAdbChannel(HOST, PORT);
                connection = new AdbConnection(channel);
                AdbKey key = AdbKey.loadOrCreate(app);
                connection.connect(key, new AdbConnection.Listener() {
                    @Override
                    public void onWaitingForUserApproval() {
                        lastError = "Chờ bấm Cho phép gỡ lỗi USB trên điện thoại";
                        Log.i(TAG, lastError);
                    }
                }, 60000);
                String id = connection.shell("id", 8000);
                if (id == null || !id.contains("uid=")) {
                    lastError = "adbd không trả lời id";
                    closeLocked();
                    return false;
                }
                ready = true;
                lastError = "";
                probeFailStreak = 0;
                Log.i(TAG, "ShellBridge OK " + id.trim());
                return true;
            } catch (Exception e) {
                if (tryWireless(app)) return true;
                lastError = "ADB :" + PORT + " lỗi — " + e.getClass().getSimpleName()
                        + (e.getMessage() == null ? "" : (": " + e.getMessage()))
                        + " (mở lại ADB, hoặc ghép nối Gỡ lỗi không dây ở màn Android Auto)";
                Log.w(TAG, "ShellBridge", e);
                closeLocked();
                return false;
            }
        }
    }

    public static String shell(String cmd, int timeoutMs) throws Exception {
        synchronized (LOCK) {
            if (!ready || (connection == null && wadb == null)) {
                throw new IllegalStateException(lastError);
            }
            return run(cmd, timeoutMs);
        }
    }

    /**
     * Mở launcher của package lên VirtualDisplay.
     * Force-stop trước khi start để kéo task sang display mới (LuxCar TaskDisplayMover):
     * nếu app đang ở display cũ, {@code am start --display} chỉ báo
     * "delivered to currently running" và ô vẫn trống.
     */
    public static String launchOnDisplay(Context context, String packageName, int displayId) {
        return launchOnDisplay(context, packageName, displayId, true);
    }

    public static String launchOnDisplay(Context context, String packageName, int displayId,
            boolean forceStopFirst) {
        if (packageName == null || packageName.length() == 0 || displayId < 0) {
            return "thiếu package/display";
        }
        if (!ensure(context)) return status();
        ComponentName cn = resolveLauncher(context, packageName);
        // Samsung: -S phải đứng trước --display; sau --display bị parse thành displayId.
        // force-stop riêng đã đủ kéo task — không gắn -S sau --display.
        StringBuilder cmd = new StringBuilder();
        if (forceStopFirst) {
            cmd.append("am force-stop ").append(packageName).append("; ");
        }
        cmd.append("am start --display ").append(displayId);
        if (cn != null) {
            // Quote component: nested classes contain '$' which shell would expand.
            String comp = cn.getPackageName() + "/" + cn.getClassName();
            cmd.append(" -n '").append(comp).append("'");
        } else {
            cmd.append(" -a android.intent.action.MAIN")
                    .append(" -c android.intent.category.LAUNCHER ")
                    .append(packageName);
        }
        cmd.append(" 2>&1; echo RC=$?");
        try {
            String out = shell(cmd.toString(), 25000);
            Log.i(TAG, "am start --display " + displayId + " " + packageName + " → " + out);
            return out == null ? "" : out.trim();
        } catch (Exception e) {
            lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            Log.w(TAG, "launchOnDisplay", e);
            ready = false;
            return lastError;
        }
    }

    public static String tapOnDisplay(Context context, int displayId, int x, int y) {
        if (!ensure(context)) return status();
        try {
            // motionevent targets virtual displays even when touch=NONE.
            String cmd = "input -d " + displayId + " motionevent DOWN " + x + " " + y
                    + "; input -d " + displayId + " motionevent UP " + x + " " + y
                    + " 2>&1; echo RC=$?";
            return shell(cmd, 8000);
        } catch (Exception e) {
            ready = false;
            return e.getMessage();
        }
    }

    public static String swipeOnDisplay(Context context, int displayId,
            int x1, int y1, int x2, int y2, int durationMs) {
        if (!ensure(context)) return status();
        try {
            return shell("input -d " + displayId + " swipe "
                    + x1 + " " + y1 + " " + x2 + " " + y2 + " " + durationMs
                    + " 2>&1; echo RC=$?", 8000);
        } catch (Exception e) {
            ready = false;
            return e.getMessage();
        }
    }

    /**
     * Kéo task đang chạy của package sang display (LuxCar moveTaskToDisplay).
     */
    public static boolean movePackageToDisplay(Context context, String packageName, int displayId) {
        if (!ensure(context) || packageName == null || displayId < 0) return false;
        try {
            // Android 10 in "TaskRecord{... #id ... StackId=n ...}", Android 11+ in "Task{... #id ...}";
            // giữ cả dòng "Display #N" để biết task đang nằm ở màn nào.
            String dump = shell("dumpsys activity activities | grep -E 'Display #|Task[{]|TaskRecord[{]'", 20000);
            if (dump == null) return false;
            java.util.regex.Pattern dp = java.util.regex.Pattern.compile("Display #([0-9]+)");
            java.util.regex.Pattern tp = java.util.regex.Pattern.compile("#([0-9]+)");
            java.util.regex.Pattern sp = java.util.regex.Pattern.compile("StackId=([0-9]+)");
            String[] lines = dump.split(String.valueOf((char) 10));
            int cur = -1;
            int task = -1;
            int stack = -1;
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i];
                java.util.regex.Matcher dm = dp.matcher(line);
                if (line.contains("Display #") && dm.find()) {
                    cur = Integer.parseInt(dm.group(1));
                    continue;
                }
                if (!line.contains(packageName)) continue;
                java.util.regex.Matcher tm = tp.matcher(line);
                if (!tm.find()) continue;
                if (cur == displayId) return true;   // đã nằm đúng ô
                if (task < 0) {
                    task = Integer.parseInt(tm.group(1));
                    java.util.regex.Matcher sm = sp.matcher(line);
                    if (sm.find()) stack = Integer.parseInt(sm.group(1));
                }
            }
            if (task < 0) return false;
            // Android 10: move-stack nhận STACK id (khác task id); Android 11+ giữ task id như trước.
            int id = (android.os.Build.VERSION.SDK_INT <= 29 && stack >= 0) ? stack : task;
            String out = shell("cmd activity display move-stack " + id + " " + displayId
                    + " 2>&1; echo RC=$?", 12000);
            Log.i(TAG, "movePackageToDisplay " + packageName + " task=" + task + " stack=" + stack
                    + " disp=" + displayId + " → " + (out == null ? "" : out.replace((char) 10, ' ')));
            return out != null && out.contains("RC=0") && !out.contains("Exception") && !out.contains("rror");
        } catch (Exception e) {
            Log.w(TAG, "movePackageToDisplay", e);
            return false;
        }
    }

    /**
     * LuxCar PlaybackKeeper: giữ app trong ô không bị standby / đóng băng nền.
     */
    public static void keepAppAlive(Context context, String packageName) {
        if (packageName == null || packageName.length() == 0) return;
        if (!ensure(context)) return;
        try {
            String cmd = "am set-inactive " + packageName + " false 2>/dev/null; "
                    + "cmd appops set " + packageName + " RUN_ANY_IN_BACKGROUND allow 2>/dev/null; "
                    + "cmd appops set " + packageName + " RUN_IN_BACKGROUND allow 2>/dev/null; "
                    + "dumpsys deviceidle whitelist +" + packageName + " 2>/dev/null; "
                    + "am set-standby-bucket " + packageName + " active 2>/dev/null; "
                    + "echo OK";
            String out = shell(cmd, 12000);
            Log.i(TAG, "keepAppAlive " + packageName + " → "
                    + (out == null ? "" : out.replace('\n', ' ')));
        } catch (Exception e) {
            Log.w(TAG, "keepAppAlive " + packageName, e);
        }
    }

    /** true nếu package đang có task trên displayId. */
    public static boolean isPackageOnDisplay(Context context, String packageName, int displayId) {
        if (!ensure(context) || packageName == null || displayId < 0) return false;
        try {
            String dump = shell("dumpsys activity activities | grep -E \"Task.|displayId=|display=\"", 20000);
            if (dump == null) return false;
            // displayId=N ... package hoặc task trên display
            return dump.contains(packageName) && (
                    dump.contains("displayId=" + displayId)
                            || dump.contains("display=" + displayId));
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * CẤM chỉnh STREAM_MUSIC / keyevent volume trên S25U (không được bật loa phone).
     * Volume xe do HU/Govi — không đụng loa điện thoại.
     */
    public static void adjustMusicVolume(Context context, int delta) {
        Log.i(TAG, "adjustMusicVolume bỏ qua (cấm loa phone) delta=" + delta);
    }

    /**
     * Cố giữ adbd TCP sau reboot: bật wireless debugging nếu máy cho phép.
     * S25 thường chặn setprop persist — khi đó vẫn cần {@code adb tcpip 5555} một lần sau reboot.
     */
    public static String tryPersistTcp(Context context) {
        if (!ensure(context)) return status();
        try {
            StringBuilder sb = new StringBuilder();
            String wifi = shell("settings put global adb_wifi_enabled 1 2>&1; settings get global adb_wifi_enabled", 8000);
            sb.append("adb_wifi=").append(wifi == null ? "?" : wifi.trim().replace('\n', ' '));
            String port = shell("getprop service.adb.tcp.port", 5000);
            sb.append(" tcp=").append(port == null ? "?" : port.trim());
            // Giữ màn/VD tỉnh táo — tránh ô đen DOZE_SUSPEND.
            shell("settings put global low_power 0; settings put system screen_off_timeout 1800000; svc power stayon true 2>/dev/null; echo ok", 8000);
            Log.i(TAG, "tryPersistTcp " + sb);
            return sb.toString();
        } catch (Exception e) {
            return e.getMessage() == null ? "persist fail" : e.getMessage();
        }
    }

    private static ComponentName resolveLauncher(Context context, String packageName) {
        PackageManager pm = context.getPackageManager();
        Intent probe = pm.getLaunchIntentForPackage(packageName);
        if (probe == null || probe.getComponent() == null) return null;
        return probe.getComponent();
    }

    private static String run(String cmd, int timeoutMs) throws Exception {
        if (wadb != null) return wadb.shell(cmd, timeoutMs);
        return connection.shell(cmd, timeoutMs);
    }

    /** Đường dự phòng: Gỡ lỗi không dây đã ghép nối (Android 11+), không cần cổng 5555. */
    private static boolean tryWireless(Context app) {
        if (!WirelessAdb.supported() || !WirelessAdb.isPaired(app)) return false;
        for (int attempt = 0; attempt < 2; attempt++) {
            closeLocked();
            try { Thread.sleep(400); } catch (InterruptedException ignored) {}   // để luồng đọc phiên cũ tắt hẳn
            String err = WirelessAdb.connect(app, 6000);
            if (err.length() > 0) {
                lastError = "Gỡ lỗi không dây: " + err + " (cần Wi-Fi đang nối và bật Gỡ lỗi không dây)";
                Log.w(TAG, "tryWireless#" + attempt + ": " + lastError);
                continue;
            }
            try {
                wadb = WirelessAdb.get(app);
                String id = wadb.shell("id", 8000);
                if (id == null || !id.contains("uid=")) {
                    lastError = "adbd không trả lời id (không dây)";
                    Log.w(TAG, "tryWireless#" + attempt + ": " + lastError);
                    continue;
                }
                ready = true;
                lastError = "";
                probeFailStreak = 0;
                Log.i(TAG, "ShellBridge OK (không dây) " + id.trim());
                return true;
            } catch (Exception e) {
                lastError = "Gỡ lỗi không dây: " + e.getClass().getSimpleName()
                        + (e.getMessage() == null ? "" : ": " + e.getMessage());
                Log.w(TAG, "tryWireless#" + attempt + ": " + lastError);
            }
        }
        closeLocked();
        return false;
    }

    /** Ngắt hẳn cầu nối ADB (Ngắt kết nối). */
    public static void disconnect() {
        synchronized (LOCK) {
            closeLocked();
            lastError = "đã ngắt";
        }
    }

    private static void closeLocked() {
        ready = false;
        if (wadb != null) {
            try { wadb.disconnect(); } catch (Exception ignored) {}
            wadb = null;
        }
        if (channel != null) {
            try { channel.close(); } catch (Exception ignored) {}
        }
        channel = null;
        connection = null;
    }
}
