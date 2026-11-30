// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;

/**
 * Bộ đọc dữ liệu từ Waze Mod qua API tích hợp "WazeMod" (Binder viết tay). Waze Mod KHÔNG phải Waze trên Google Play:
 * bản hiện tại là bản CLONE tên gói {@code com.chisadin.wazemod} (cài song song với Waze Play); bản cũ dùng {@code com.waze}.
 * Nhận diện bằng việc gói đó đăng ký service action {@link #ACTION_BIND}, không dựa vào tên gói.
 * Giao thức xem docs/waze-mod-api.md. Ghi kết quả vào AaAlerts (nguồn WAZE).
 *
 * Luồng: bindService -> kiểm API version -> lấy snapshot -> đăng ký listener (Binder của mình)
 * -> nhận ON_UPDATE. Thêm vòng hỏi snapshot 5 s/lần để dữ liệu không bị coi là cũ (STALE 15 s)
 * khi Waze không đẩy gì mới.
 */
public final class WazeModClient {
    /** Tên lớp service (đầy đủ, KHÔNG tương đối theo tên gói — gói clone khác gói com.waze). */
    public static final String SERVICE_CLASS = "com.waze.gw.WazeModDataService";
    public static final String ACTION_BIND = "com.wazemod.api.action.BIND";
    public static final String ACTION_CONSENT = "com.wazemod.api.action.REQUEST_ACCESS";

    private static final String DESC = "com.wazemod.api.IWazeModData";
    private static final String LISTENER_DESC = "com.wazemod.api.IWazeModListener";
    private static final int API_VERSION = 1;
    private static final int GET_API_VERSION = 2;
    private static final int GET_SNAPSHOT = 3;
    private static final int REGISTER_LISTENER = 4;
    private static final int UNREGISTER_LISTENER = 5;
    private static final int ON_UPDATE = 2;
    private static final int ON_REVOKED = 3;

    private static final long POLL_MS = 5000L;
    private static final long BACKOFF_MAX_MS = 15000L;

    /** Trạng thái để UI hiển thị. */
    public static final int ST_OFF = 0;          // chưa bật
    public static final int ST_CONNECTING = 1;   // đang kết nối
    public static final int ST_OK = 2;           // đã kết nối + có quyền
    public static final int ST_NO_ACCESS = 3;    // Waze từ chối: cần mở màn cấp quyền
    public static final int ST_UNAVAILABLE = 4;  // không bind được (Waze không phải bản mod / chưa cài)
    public static final int ST_BAD_VERSION = 5;  // sai phiên bản API

    private static final Object LOCK = new Object();
    private static Context app;
    private static boolean enabled;
    private static boolean bound;
    private static IBinder remote;
    private static ServiceConnection conn;
    private static Binder listenerBinder;
    private static HandlerThread thread;
    private static Handler worker;
    private static int backoffMs = 1000;
    private static volatile int state = ST_OFF;
    private static int gen; // tăng mỗi lần bind mới để bỏ qua callback cũ

    private WazeModClient() {}

    // ---------------- API công khai ----------------

    public static int state() { return state; }

    private static volatile String pkgCache;
    private static volatile long pkgCheckedAt;

    /**
     * Tên gói Waze Mod đang cài: gói đầu tiên đăng ký service action {@link #ACTION_BIND}; null nếu chưa cài.
     * Waze Google Play không có action này nên không bao giờ khớp. Cần {@code <queries>} action BIND trong manifest.
     */
    public static String findPackage(Context c) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - pkgCheckedAt < 2000L && pkgCheckedAt != 0L) return pkgCache;
        String found = null;
        try {
            java.util.List<android.content.pm.ResolveInfo> l = c.getPackageManager()
                    .queryIntentServices(new Intent(ACTION_BIND), 0);
            if (l != null) {
                for (int i = 0; i < l.size(); i++) {
                    android.content.pm.ServiceInfo si = l.get(i).serviceInfo;
                    if (si != null && si.packageName != null) { found = si.packageName; break; }
                }
            }
        } catch (Throwable ignored) {
        }
        pkgCache = found;
        pkgCheckedAt = now;
        return found;
    }

    /** Làm mới ngay lần dò gói kế tiếp (sau khi vừa cài / gỡ). */
    public static void invalidatePackageCache() {
        pkgCheckedAt = 0L;
    }

    /** Intent mở màn cấp quyền của Waze Mod. PHẢI mở bằng startActivityForResult (Waze đọc getCallingPackage). */
    public static Intent consentIntent(Context c) {
        Intent i = new Intent(ACTION_CONSENT);
        String pkg = findPackage(c);
        if (pkg != null) i.setPackage(pkg);
        return i;
    }

    /** Đã được Waze cấp quyền (theo lần kết nối gần nhất, lưu lại để UI hỏi nhanh). */
    public static boolean hasAccess(Context c) {
        if (state == ST_OK) return true;
        if (state == ST_NO_ACCESS) return false;
        try {
            return prefs(c).getBoolean("granted", false);
        } catch (Throwable t) {
            return false;
        }
    }

    public static void start(Context c) {
        if (c == null) return;
        synchronized (LOCK) {
            app = c.getApplicationContext();
            enabled = true;
            if (thread == null) {
                thread = new HandlerThread("WazeModClient");
                thread.start();
                worker = new Handler(thread.getLooper());
            }
            if (bound) return;
            backoffMs = 1000;
            final int g = ++gen;
            worker.post(new Runnable() { public void run() { doBind(g); } });
        }
    }

    public static void stop() {
        Context c;
        synchronized (LOCK) {
            enabled = false;
            c = app;
            if (worker != null) {
                worker.removeCallbacksAndMessages(null);
                worker.post(new Runnable() { public void run() { teardown(true); } });
            }
            gen++;
            state = ST_OFF;
        }
        AaAlerts.clear(AaAlerts.WAZE);
    }

    // ---------------- kết nối ----------------

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("jarvis_aa_alerts", Context.MODE_PRIVATE);
    }

    private static void doBind(final int g) {
        Context c;
        synchronized (LOCK) {
            if (!enabled || g != gen || bound) return;
            c = app;
        }
        if (c == null) return;
        state = ST_CONNECTING;
        try {
            String pkg = findPackage(c);
            if (pkg == null) {   // chưa cài Waze Mod (Waze Google Play không có API này)
                state = ST_UNAVAILABLE;
                scheduleRetry(g);
                return;
            }
            Intent i = new Intent(ACTION_BIND);
            i.setComponent(new ComponentName(pkg, SERVICE_CLASS));
            ServiceConnection sc = new ServiceConnection() {
                public void onServiceConnected(ComponentName n, IBinder b) {
                    final IBinder fb = b;
                    Handler w = worker;
                    if (w != null) w.post(new Runnable() { public void run() { onConnected(g, fb); } });
                }
                public void onServiceDisconnected(ComponentName n) {
                    Handler w = worker;
                    if (w != null) w.post(new Runnable() { public void run() { onLost(g, false); } });
                }
            };
            boolean ok = c.bindService(i, sc, Context.BIND_AUTO_CREATE);
            if (ok) {
                synchronized (LOCK) { conn = sc; bound = true; }
            } else {
                try { c.unbindService(sc); } catch (Throwable ignore) {}
                state = ST_UNAVAILABLE;
                scheduleRetry(g);
            }
        } catch (Throwable t) {
            state = ST_UNAVAILABLE;
            AaLog.line(c, "Waze: bind lỗi " + t.getClass().getSimpleName());
            scheduleRetry(g);
        }
    }

    private static void onConnected(int g, IBinder b) {
        synchronized (LOCK) {
            if (!enabled || g != gen) return;
            remote = b;
        }
        Context c = app;
        try {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            int ver;
            try {
                data.writeInterfaceToken(DESC);
                b.transact(GET_API_VERSION, data, reply, 0);
                reply.readException(); // SecurityException nếu chưa được cấp quyền
                ver = reply.readInt();
            } finally {
                data.recycle();
                reply.recycle();
            }
            if (ver != API_VERSION) {
                state = ST_BAD_VERSION;
                AaLog.line(c, "Waze: API version " + ver + " không khớp");
                return; // không retry: cần cập nhật app
            }
            state = ST_OK;
            try { prefs(c).edit().putBoolean("granted", true).apply(); } catch (Throwable ignore) {}
            backoffMs = 1000;
            registerListener(b);
            pollOnce(g);
        } catch (SecurityException se) {
            state = ST_NO_ACCESS;
            try { prefs(c).edit().putBoolean("granted", false).apply(); } catch (Throwable ignore) {}
            AaLog.line(c, "Waze: chưa cấp quyền truy cập");
            // Giữ kết nối; thử lại chậm (người dùng có thể vừa bấm Cho phép)
            scheduleRetry(g);
        } catch (Throwable t) {
            AaLog.line(c, "Waze: lỗi kết nối " + t.getClass().getSimpleName());
            onLost(g, true);
        }
    }

    private static void registerListener(IBinder b) throws Exception {
        Binder lb;
        synchronized (LOCK) {
            if (listenerBinder == null) listenerBinder = new ListenerBinder();
            lb = listenerBinder;
        }
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC);
            data.writeStrongBinder(lb);
            b.transact(REGISTER_LISTENER, data, reply, 0);
            reply.readException();
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    /** Lấy snapshot hiện tại, đẩy vào AaAlerts, rồi hẹn lần hỏi kế tiếp. */
    private static void pollOnce(final int g) {
        IBinder b;
        synchronized (LOCK) {
            if (!enabled || g != gen || remote == null) return;
            b = remote;
        }
        try {
            Bundle s = readSnapshot(b);
            if (s != null) AaAlerts.put(parse(s));
        } catch (SecurityException se) {
            state = ST_NO_ACCESS;
            AaAlerts.clear(AaAlerts.WAZE);
            scheduleRetry(g);
            return;
        } catch (Throwable t) {
            onLost(g, true);
            return;
        }
        Handler w = worker;
        if (w != null) {
            w.postDelayed(new Runnable() { public void run() { pollOnce(g); } }, POLL_MS);
        }
    }

    private static Bundle readSnapshot(IBinder b) throws Exception {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC);
            b.transact(GET_SNAPSHOT, data, reply, 0);
            reply.readException();
            if (reply.readInt() == 0) return null;
            Bundle bu = Bundle.CREATOR.createFromParcel(reply);
            if (bu != null) bu.setClassLoader(Bundle.class.getClassLoader());
            return bu;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private static void onLost(int g, boolean forceRebind) {
        synchronized (LOCK) {
            if (g != gen) return;
        }
        AaAlerts.clear(AaAlerts.WAZE);
        teardown(false);
        synchronized (LOCK) {
            if (!enabled) return;
        }
        if (state == ST_OK || state == ST_CONNECTING) state = ST_UNAVAILABLE;
        scheduleRetry(g);
    }

    /** Hủy đăng ký + unbind. Giữ nguyên cờ enabled. */
    private static void teardown(boolean unregister) {
        IBinder b;
        ServiceConnection sc;
        Binder lb;
        Context c;
        synchronized (LOCK) {
            b = remote; sc = conn; lb = listenerBinder; c = app;
            remote = null; conn = null; bound = false;
        }
        if (b != null && lb != null) {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESC);
                data.writeStrongBinder(lb);
                b.transact(UNREGISTER_LISTENER, data, reply, 0);
            } catch (Throwable ignore) {
            } finally {
                data.recycle();
                reply.recycle();
            }
        }
        if (sc != null && c != null) {
            try { c.unbindService(sc); } catch (Throwable ignore) {}
        }
    }

    private static void scheduleRetry(final int g) {
        Handler w = worker;
        if (w == null) return;
        int d = backoffMs;
        backoffMs = (int) Math.min(BACKOFF_MAX_MS, backoffMs * 2L);
        w.postDelayed(new Runnable() {
            public void run() {
                synchronized (LOCK) {
                    if (!enabled || g != gen) return;
                }
                // Còn kết nối nhưng chưa có quyền: thử lại GET_API_VERSION trên kết nối cũ
                IBinder b;
                synchronized (LOCK) { b = remote; }
                if (b != null && state == ST_NO_ACCESS) {
                    onConnected(g, b);
                } else {
                    teardown(false);
                    doBind(g);
                }
            }
        }, d);
    }

    // ---------------- listener Binder (Waze gọi ngược vào) ----------------

    private static final class ListenerBinder extends Binder {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            try {
                if (code == ON_UPDATE) {
                    data.enforceInterface(LISTENER_DESC);
                    if (data.readInt() != 0) {
                        Bundle b = Bundle.CREATOR.createFromParcel(data);
                        if (b != null) {
                            b.setClassLoader(Bundle.class.getClassLoader());
                            AaAlerts.put(parse(b));
                        }
                    }
                    return true;
                }
                if (code == ON_REVOKED) {
                    data.enforceInterface(LISTENER_DESC);
                    state = ST_NO_ACCESS;
                    AaAlerts.clear(AaAlerts.WAZE);
                    try { prefs(app).edit().putBoolean("granted", false).apply(); } catch (Throwable ignore) {}
                    AaLog.line(app, "Waze: quyền bị thu hồi");
                    return true;
                }
            } catch (Throwable t) {
                return true; // nuốt lỗi, không làm sập tiến trình
            }
            try {
                return super.onTransact(code, data, reply, flags);
            } catch (Throwable t) {
                return false;
            }
        }
    }

    // ---------------- parse snapshot ----------------

    static AaAlerts.Data parse(Bundle b) {
        AaAlerts.Data d = new AaAlerts.Data();
        d.source = AaAlerts.WAZE;
        d.navigating = b.getBoolean("navigating", false);
        int lim = b.getInt("speed_limit", 0);
        d.speedLimit = lim > 0 && lim < 400 ? lim : 0;
        int sp = b.getInt("speed", -1);
        d.speedNow = sp >= 0 && sp < 500 ? sp : -1;
        String st = b.getString("current_street");
        d.roadName = st == null ? "" : st;
        try {
            Parcelable[] arr = b.getParcelableArray("alerts");
            if (arr != null) {
                for (int i = 0; i < arr.length && d.alerts.size() < 3; i++) {
                    if (!(arr[i] instanceof Bundle)) continue;
                    Bundle a = (Bundle) arr[i];
                    int type = a.getInt("type", 0);
                    AaAlerts.Alert al = new AaAlerts.Alert();
                    al.distanceM = a.getInt("distance_m", -1);
                    fillKind(al, type, a.getInt("value", 0));
                    d.alerts.add(al);
                }
            }
        } catch (Throwable ignore) {
        }
        return d;
    }

    /** Ánh xạ mã loại cảnh báo của Waze mod (HudAlertCodec) sang kind/label. */
    private static void fillKind(AaAlerts.Alert al, int type, int value) {
        switch (type) {
            case 1: al.kind = "police"; al.label = "Cảnh sát"; return;
            case 2: al.kind = "camera"; al.label = value > 0 ? "Camera tốc độ " + value : "Camera tốc độ"; return;
            case 3: al.kind = "camera"; al.label = "Camera đèn đỏ"; return;
            case 40: al.kind = "camera"; al.label = "Camera điện thoại"; return;
            case 41: al.kind = "camera"; al.label = "Camera giả"; return;
            case 42: al.kind = "camera"; al.label = "Camera dây an toàn"; return;
            case 43: al.kind = "camera"; al.label = "Camera khoảng cách"; return;
            case 44: al.kind = "camera"; al.label = "Camera làn xe buýt"; return;
            case 45: al.kind = "camera"; al.label = "Camera tiếng ồn"; return;
            case 46: al.kind = "camera"; al.label = "Camera biển dừng"; return;
            case 5: al.kind = "accident"; al.label = "Tai nạn"; return;
            case 6: al.kind = "jam"; al.label = "Kẹt xe"; return;
            case 7: al.kind = "hazard"; al.label = "Đường đóng"; return;
            case 4: al.kind = "hazard"; al.label = "Nguy hiểm"; return;
            case 13: al.kind = "hazard"; al.label = "Xe dừng"; return;
            case 14: al.kind = "hazard"; al.label = "Thi công"; return;
            case 15: al.kind = "hazard"; al.label = "Ổ gà"; return;
            case 17: al.kind = "hazard"; al.label = "Làn bị chặn"; return;
            case 18: al.kind = "hazard"; al.label = "Đường nguy hiểm"; return;
            case 47: case 48: case 49: al.kind = "hazard"; al.label = "Vật cản trên đường"; return;
            case 50: al.kind = "hazard"; al.label = "Ngập nước"; return;
            case 51: al.kind = "hazard"; al.label = "Sương mù"; return;
            case 54: case 55: al.kind = "hazard"; al.label = "Đường trơn"; return;
            case 56: al.kind = "hazard"; al.label = "Gờ giảm tốc"; return;
            case 57: al.kind = "hazard"; al.label = "Khu vực trường học"; return;
            case 59: al.kind = "hazard"; al.label = "Cua nguy hiểm"; return;
            case 11: al.kind = "hazard"; al.label = "Đường sắt"; return;
            case 8: al.kind = "other"; al.label = "Giảm tốc"; return;
            default: al.kind = "other"; al.label = "Cảnh báo"; return;
        }
    }
}
