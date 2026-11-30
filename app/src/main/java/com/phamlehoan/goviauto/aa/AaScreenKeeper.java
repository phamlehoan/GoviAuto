// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import com.phamlehoan.goviauto.adb.ShellBridge;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Chống DOZE_SUSPEND trên VirtualDisplay (Samsung).
 * ADB đã chứng minh: tắt màn → VD state=DOZE_SUSPEND (HU hiện đồng hồ);
 * wakeup + stayon → VD state=ON, Maps/YouTube vẽ lại.
 * Không chỉ dựa Broadcast SCREEN_OFF (hay trễ/trượt) — poll isInteractive mỗi 150ms.
 */
public final class AaScreenKeeper {
    private static final String TAG = "JarvisAA";

    public interface Listener {
        void onKeepAlivePulse();
    }

    private static final Object LOCK = new Object();
    private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<Listener>();
    private static final Handler main = new Handler(Looper.getMainLooper());

    private static int holds;
    private static Context app;
    private static PowerManager.WakeLock cpuLock;
    private static PowerManager.WakeLock screenLock;
    private static BroadcastReceiver receiver;
    private static Thread watchThread;
    private static volatile boolean watchRun;
    private static String savedLockDisabled;
    private static String savedStayOnPlugged;
    private static long lastPulseAt;
    private static long lastWakeAttemptAt;

    private AaScreenKeeper() {}

    public static void addListener(Listener l) {
        if (l != null) listeners.addIfAbsent(l);
    }

    public static void removeListener(Listener l) {
        if (l != null) listeners.remove(l);
    }

    public static void hold(Context context) {
        if (context == null) return;
        synchronized (LOCK) {
            app = context.getApplicationContext();
            holds++;
            if (holds == 1) startLocked();
        }
    }

    public static void release() {
        synchronized (LOCK) {
            if (holds <= 0) return;
            holds--;
            if (holds == 0) stopLocked();
        }
    }

    private static void startLocked() {
        PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            if (cpuLock == null) {
                cpuLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:aa-cpu");
                cpuLock.setReferenceCounted(false);
            }
            if (!cpuLock.isHeld()) cpuLock.acquire();
        }
        // KHÔNG tự bật màn hình (nhiều máy tắt màn vẫn chiếu được): chỉ giữ CPU thức + chống DOZE.
        shellAntiDoze();
        Log.i(TAG, "AaScreenKeeper ON (CPU + chống DOZE, không ép sáng màn hình)");
        AaLog.line(app, "giữ CPU thức, không ép sáng màn hình");
        schedulePulse(800);
    }

    private static void stopLocked() {
        watchRun = false;
        if (watchThread != null) {
            try { watchThread.interrupt(); } catch (Exception ignored) {}
            watchThread = null;
        }
        unregisterScreenOff();
        main.removeCallbacksAndMessages(null);
        try {
            if (app != null) AaKeepAliveActivity.dismiss(app);
        } catch (Throwable ignored) {}
        restoreLockscreen();
        restoreStayOnPlugged();
        if (screenLock != null && screenLock.isHeld()) {
            try { screenLock.release(); } catch (Exception ignored) {}
        }
        if (cpuLock != null && cpuLock.isHeld()) {
            try { cpuLock.release(); } catch (Exception ignored) {}
        }
        Log.i(TAG, "AaScreenKeeper OFF");
        AaLog.line(app, "đã tắt chống DOZE / khóa màn");
        app = null;
    }

    /** Poll: mất interactive → ép wake ngay (không chờ Broadcast). */
    private static void startWatchdog() {
        if (watchThread != null) return;
        watchRun = true;
        watchThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (watchRun) {
                    try {
                        Context ctx = app;
                        if (ctx != null) {
                            PowerManager pm = (PowerManager)
                                    ctx.getSystemService(Context.POWER_SERVICE);
                            boolean interactive = pm != null && pm.isInteractive();
                            if (!interactive) {
                                Log.i(TAG, "watchdog: !interactive → forceWake");
                                forceWake("poll");
                            }
                        }
                        Thread.sleep(150);
                    } catch (InterruptedException e) {
                        return;
                    } catch (Throwable t) {
                        Log.w(TAG, "watchdog", t);
                        try { Thread.sleep(500); } catch (InterruptedException e) { return; }
                    }
                }
            }
        }, "jarvis-aa-screen-watch");
        watchThread.setDaemon(true);
        watchThread.setPriority(Thread.MAX_PRIORITY);
        watchThread.start();
    }

    private static void registerScreenOff() {
        if (receiver != null || app == null) return;
        receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) return;
                if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                    Log.i(TAG, "SCREEN_OFF broadcast → forceWake");
                    forceWake("broadcast");
                }
            }
        };
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.setPriority(IntentFilter.SYSTEM_HIGH_PRIORITY);
        if (Build.VERSION.SDK_INT >= 33) {
            app.registerReceiver(receiver, f, 0x4);
        } else {
            app.registerReceiver(receiver, f);
        }
    }

    private static void unregisterScreenOff() {
        if (receiver == null || app == null) return;
        try { app.unregisterReceiver(receiver); } catch (Exception ignored) {}
        receiver = null;
    }

    private static void forceWake(String reason) {
        long now = System.currentTimeMillis();
        // Tránh spam shell, nhưng wake-lock vẫn được re-acquire.
        boolean shellToo = (now - lastWakeAttemptAt) > 400L;
        if (shellToo) lastWakeAttemptAt = now;

        Context ctx = app;
        if (ctx == null) return;
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        if (pm != null) acquireScreenLock(pm);

        // Reflection wakeUp — một số build cho phép.
        tryWakeUpReflect(pm);

        try {
            AaKeepAliveActivity.ensure(ctx);
        } catch (Throwable ignored) {}

        if (shellToo) {
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    shellForceWake(reason);
                }
            }, "jarvis-aa-wake");
            t.setDaemon(true);
            t.start();
        }

        schedulePulse(500);
        schedulePulse(1500);
        schedulePulse(3000);
    }

    private static void acquireScreenLock(PowerManager pm) {
        try {
            @SuppressWarnings("deprecation")
            int flags = PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                    | PowerManager.ACQUIRE_CAUSES_WAKEUP
                    | PowerManager.ON_AFTER_RELEASE;
            if (screenLock == null) {
                screenLock = pm.newWakeLock(flags, "jarvis:aa-screen");
                screenLock.setReferenceCounted(false);
            }
            if (screenLock.isHeld()) {
                try { screenLock.release(); } catch (Exception ignored) {}
            }
            screenLock.acquire();
            if (cpuLock != null && !cpuLock.isHeld()) cpuLock.acquire();
        } catch (Throwable t) {
            Log.w(TAG, "acquireScreenLock", t);
        }
    }

    private static void tryWakeUpReflect(PowerManager pm) {
        if (pm == null) return;
        try {
            java.lang.reflect.Method m = PowerManager.class.getMethod("wakeUp", long.class);
            m.invoke(pm, SystemClock.uptimeMillis());
            Log.i(TAG, "PowerManager.wakeUp OK");
        } catch (Throwable ignored) {}
        try {
            java.lang.reflect.Method m = PowerManager.class.getMethod(
                    "userActivity", long.class, int.class, int.class);
            // USER_ACTIVITY_EVENT_OTHER=0, USER_ACTIVITY_FLAG_NO_BUTTON_LIGHTS? use 0
            m.invoke(pm, SystemClock.uptimeMillis(), 0, 0);
        } catch (Throwable ignored) {}
    }

    private static void schedulePulse(long delayMs) {
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                pulseListeners();
            }
        }, delayMs);
    }

    private static void pulseListeners() {
        long now = System.currentTimeMillis();
        if (now - lastPulseAt < 400L) return;
        lastPulseAt = now;
        for (Listener l : listeners) {
            try {
                l.onKeepAlivePulse();
            } catch (Throwable t) {
                Log.w(TAG, "listener", t);
            }
        }
    }

    private static void disableLockscreenForSession() {
        if (app == null) return;
        try {
            if (!ShellBridge.ensure(app)) return;
            try {
                savedLockDisabled = ShellBridge.shell(
                        "settings get secure lockscreen.disabled", 5000);
                if (savedLockDisabled != null) {
                    savedLockDisabled = savedLockDisabled.trim().replace("\n", "");
                }
            } catch (Throwable ignored) {
                savedLockDisabled = "0";
            }
            try {
                savedStayOnPlugged = ShellBridge.shell(
                        "settings get global stay_on_while_plugged_in", 5000);
                if (savedStayOnPlugged != null) {
                    savedStayOnPlugged = savedStayOnPlugged.trim().replace("\n", "");
                }
            } catch (Throwable ignored) {
                savedStayOnPlugged = "0";
            }
            ShellBridge.shell(
                    "settings put secure lockscreen.disabled 1; "
                            + "settings put global stay_on_while_plugged_in 7; "
                            + "locksettings set-disabled true 2>/dev/null; "
                            + "wm dismiss-keyguard 2>/dev/null; "
                            + "svc power stayon true; "
                            + "echo lock_off",
                    12000);
        } catch (Throwable t) {
            Log.w(TAG, "disableLockscreen", t);
        }
    }

    private static void restoreLockscreen() {
        if (app == null) return;
        String restore = (savedLockDisabled == null || savedLockDisabled.length() == 0
                || "null".equals(savedLockDisabled)) ? "0" : savedLockDisabled;
        try {
            if (ShellBridge.isReady() || ShellBridge.ensure(app)) {
                ShellBridge.shell(
                        "settings put secure lockscreen.disabled " + restore + "; "
                                + "locksettings set-disabled false 2>/dev/null; "
                                + "echo lock_restored",
                        8000);
            }
        } catch (Throwable ignored) {}
        savedLockDisabled = null;
    }

    private static void restoreStayOnPlugged() {
        if (app == null) return;
        String v = (savedStayOnPlugged == null || savedStayOnPlugged.length() == 0
                || "null".equals(savedStayOnPlugged)) ? "0" : savedStayOnPlugged;
        try {
            if (ShellBridge.isReady() || ShellBridge.ensure(app)) {
                ShellBridge.shell(
                        "settings put global stay_on_while_plugged_in " + v + "; echo stay_restored",
                        5000);
            }
        } catch (Throwable ignored) {}
        savedStayOnPlugged = null;
    }

    private static void shellForceWake(String reason) {
        if (app == null) return;
        try {
            // isReady trước — tránh ensure() chậm khi vừa doze.
            if (!ShellBridge.isReady() && !ShellBridge.ensure(app)) {
                Log.w(TAG, "shellForceWake no ADB (" + reason + ")");
                return;
            }
            String out = ShellBridge.shell(
                    "input keyevent 224; "
                            + "svc power stayon true; "
                            + "settings put secure lockscreen.disabled 1; "
                            + "settings put global stay_on_while_plugged_in 7; "
                            + "wm dismiss-keyguard 2>/dev/null; "
                            + "echo wake_" + reason,
                    8000);
            Log.i(TAG, "shellForceWake " + reason + " → "
                    + (out == null ? "" : out.replace('\n', ' ')));
        } catch (Throwable t) {
            Log.w(TAG, "shellForceWake", t);
        }
    }

    /** Chỉ chống DOZE: tắt tiết kiệm pin và đưa app vào danh sách không bị ngủ — KHÔNG giữ sáng màn hình. */
    private static void shellAntiDoze() {
        if (app == null) return;
        try {
            if (!ShellBridge.ensure(app)) return;
            ShellBridge.shell("settings put global low_power 0; dumpsys deviceidle whitelist +"
                    + app.getPackageName() + " 2>/dev/null; echo doze_ok", 8000);
        } catch (Throwable t) {
            Log.w(TAG, "shellAntiDoze", t);
        }
    }

    private static void shellStayAlive() {
        if (app == null) return;
        try {
            if (!ShellBridge.ensure(app)) return;
            String pkg = app.getPackageName();
            ShellBridge.shell(
                    "svc power stayon true; "
                            + "settings put global low_power 0; "
                            + "settings put global stay_on_while_plugged_in 7; "
                            + "settings put secure lockscreen.disabled 1; "
                            + "dumpsys deviceidle whitelist +" + pkg + " 2>/dev/null; "
                            + "echo stay_ok",
                    10000);
        } catch (Throwable t) {
            Log.w(TAG, "shellStayAlive", t);
        }
    }

    private static void shellReleaseStay() {
        if (app == null) return;
        try {
            if (ShellBridge.isReady() || ShellBridge.ensure(app)) {
                ShellBridge.shell("svc power stayon false 2>/dev/null; echo stay_off", 5000);
            }
        } catch (Throwable ignored) {}
    }
}
