// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import com.phamlehoan.goviauto.adb.ShellBridge;

import java.nio.ByteBuffer;

/**
 * Ô LuxCar: tạo VirtualDisplay rồi nhờ cầu nối ADB
 * {@code am start --display} mở app thật vào ô (S25 chặn startActivity trực tiếp).
 */
public final class AppStage {
    private static final String TAG = "JarvisAA";
    /** Ô đặc biệt: phản chiếu màn hình điện thoại (chế độ không cần ADB). */
    public static final String MIRROR = "govi:mirror";
    /** Màn hình ảo phản chiếu dùng lại giữa các lần mở (Android 14+: mỗi MediaProjection chỉ tạo được một). */
    private static VirtualDisplay mirrorVd;
    private static MediaProjection mirrorProj;
    private int reqW;
    private int reqH;
    private int phoneW;
    private int phoneH;

    private final Context app;
    private ImageReader reader;
    private VirtualDisplay display;
    private HandlerThread thread;
    private int width;
    private int height;
    private int displayId = -1;
    private String pkg = "";
    private String failedPkg = "";
    private final Object frameLock = new Object();
    private Bitmap frame;
    /** Duong zero-copy (API 29+): ImageReader dung HardwareBuffer, khung la Bitmap phan cung, khong doc ve CPU. */
    private static volatile boolean hwBroken;
    private boolean hw;
    private Image heldImage;
    /** Duong CPU (du phong): hai Bitmap dung lai, khong cap phat moi khung. */
    private final Bitmap[] cpuBuf = new Bitmap[2];
    private int cpuIdx;
    private boolean frameCrop;
    private final Rect frameSrc = new Rect();
    private long lastCopyAt;
    private volatile String error = "";
    private volatile boolean launching;
    private long failedAt;
    private long lastFrameAt;
    private long lastWatchdogAt;
    private long lastStrandForceAt;
    /** Reader cũ sau khi đổi cỡ tại chỗ: giữ tới khi reader mới có khung đầu rồi mới đóng (không để ô bị đen). */
    private ImageReader retiredReader;

    public AppStage(Context context) {
        this.app = context.getApplicationContext();
    }

    public void drawInto(Canvas canvas, RectF dest, Paint paint) {
        synchronized (frameLock) {
            if (frame != null && !frame.isRecycled()) {
                if (MIRROR.equals(pkg)) {
                    RectF fit = new RectF();
                    fitMirror(dest, fit);
                    canvas.drawBitmap(frame, frameCrop ? frameSrc : null, fit, paint);
                } else {
                    canvas.drawBitmap(frame, frameCrop ? frameSrc : null, dest, paint);
                }
            }
        }
    }

    /** Vùng hiển thị của màn hình điện thoại trong ô (giữ tỉ lệ, canh giữa). */
    private void fitMirror(RectF dest, RectF out) {
        float ar = phoneW > 0 && phoneH > 0 ? phoneW / (float) phoneH : (width > 0 && height > 0 ? width / (float) height : 1f);
        float tw = Math.min(dest.width(), dest.height() * ar);
        float th = tw / ar;
        float l = dest.left + (dest.width() - tw) / 2f;
        float t = dest.top + (dest.height() - th) / 2f;
        out.set(l, t, l + tw, t + th);
    }

    /** Đổi toạ độ chạm trong ô sang toạ độ màn hình điện thoại. @return false nếu chạm ngoài vùng hình. */
    public boolean mapToPhone(RectF dest, float x, float y, float[] out) {
        if (!MIRROR.equals(pkg) || phoneW <= 0 || phoneH <= 0) return false;
        RectF fit = new RectF();
        fitMirror(dest, fit);
        if (!fit.contains(x, y)) return false;
        out[0] = (x - fit.left) / fit.width() * phoneW;
        out[1] = (y - fit.top) / fit.height() * phoneH;
        return true;
    }

    private int zoomPct = 100;
    private int baseDpi = 160;

    private int scaledDpi(int base) {
        return Math.max(60, Math.min(640, Math.round(base * zoomPct / 100f)));
    }

    /** Phóng to/thu nhỏ nội dung ô bằng cách đổi mật độ (dpi) của màn hình ảo; không áp cho ô phản chiếu. */
    public void setZoom(int pct) {
        if (pct == zoomPct) return;
        zoomPct = pct;
        if (display != null && !MIRROR.equals(pkg) && width > 0 && height > 0) {
            try {
                display.resize(width, height, scaledDpi(baseDpi));
            } catch (Throwable t) {
                Log.w(TAG, "zoom", t);
            }
        }
    }

    public void setHint(String text) {
        error = text == null ? "" : text;
    }

    public boolean hasFrame() {
        synchronized (frameLock) {
            return frame != null && !frame.isRecycled();
        }
    }

    public String error() {
        return error == null ? "" : error;
    }

    public String pkg() {
        return pkg;
    }

    public int displayId() {
        return displayId;
    }

    public synchronized void open(String packageName, int w, int h) {
        if (packageName == null) packageName = "";
        // Không recreate VD vì dao động layout nhỏ — đó là nguồn reload chập chờn.
        boolean rotated = false;
        if (MIRROR.equals(packageName) && display != null) {
            // Điện thoại xoay dọc/ngang → dựng lại màn hình ảo theo tỉ lệ mới (không thì ô bị co lại như cũ).
            try {
                DisplayMetrics m0 = realMetrics();
                rotated = m0.widthPixels != phoneW || m0.heightPixels != phoneH;
                displayDirty = false;
                if (rotated) Log.i(TAG, "điện thoại xoay: " + phoneW + "x" + phoneH + " → "
                        + m0.widthPixels + "x" + m0.heightPixels);
            } catch (Throwable ignored) {
            }
        }
        boolean sameApp = !rotated && packageName.equals(pkg) && display != null
                && Math.abs(w - reqW) < 120 && Math.abs(h - reqH) < 120;
        if (sameApp) {
            maybeWatchdog();
            return;
        }
        // Chỉ khóa fail tạm 8s — sau đó thử lại (VD đổi id / task kẹt display cũ).
        if (packageName.length() > 0 && packageName.equals(failedPkg)
                && Math.abs(w - reqW) < 120 && Math.abs(h - reqH) < 120
                && (System.currentTimeMillis() - failedAt) < 8000L) {
            pkg = packageName;
            return;
        }
        // Cùng app, chỉ đổi cỡ ô: đổi cỡ màn hình ảo tại chỗ (app chỉ nhận đổi cấu hình) thay vì huỷ rồi dựng lại
        // (làm app bị di chuyển/mở lại và ô đen một lúc, nhất là trên máy yếu).
        if (!rotated && packageName.length() > 0 && packageName.equals(pkg) && !MIRROR.equals(packageName)
                && display != null && resizeInPlace(w, h)) {
            return;
        }
        closeDisplay();
        pkg = packageName;
        reqW = w;
        reqH = h;
        error = "";
        frame = null;
        lastFrameAt = 0;
        if (packageName.length() == 0 || w < 64 || h < 64) return;
        if (MIRROR.equals(packageName)) {
            openMirror(w, h);
            return;
        }
        if (Build.VERSION.SDK_INT < 26) {
            fail(packageName, "máy không mở được app trong ô");
            return;
        }
        try {
            app.getPackageManager().getPackageInfo(packageName, 0);
        } catch (PackageManager.NameNotFoundException e) {
            fail(packageName, "chưa cài app");
            return;
        }
        width = w;
        height = h;
        try {
            thread = new HandlerThread("jarvis-aa-tile");
            thread.start();
            Handler handler = new Handler(thread.getLooper());
            reader = newReader(w, h);
            reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override
                public void onImageAvailable(ImageReader r) {
                    take(r);
                }
            }, handler);
            DisplayManager dm = (DisplayManager) app.getSystemService(Context.DISPLAY_SERVICE);
            // Android 14+: không có MediaProjection thì bắt buộc OWN_CONTENT_ONLY.
            // App khác vẫn có thể được shell đẩy vào ô bằng am start --display (cầu nối ADB).
            // FLAG_SUPPORTS_TOUCH (1<<6) — LuxCar cũng bật; giúp input -d tin cậy hơn.
            int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                    | DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
                    | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                    | (1 << 6);
            // DPI theo cạnh ngắn — UI Maps/YouTube đỡ “to quá” trên ô nhỏ.
            baseDpi = Math.max(120, Math.min(280, Math.min(w, h) / 3));
            int dpi = scaledDpi(baseDpi);
            try {
                display = dm.createVirtualDisplay("govi-tile-" + packageName, w, h, dpi,
                        reader.getSurface(), flags);
            } catch (SecurityException touchFlagBlocked) {
                Log.w(TAG, "SUPPORTS_TOUCH bị chặn, tạo VD không touch flag");
                flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                        | DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
                        | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY;
                display = dm.createVirtualDisplay("govi-tile-" + packageName, w, h, dpi,
                        reader.getSurface(), flags);
            }
            Log.i(TAG, "VirtualDisplay id=" + (display.getDisplay() == null ? -1
                    : display.getDisplay().getDisplayId()) + " " + w + "x" + h);
            if (display == null || display.getDisplay() == null) {
                fail(packageName, "không tạo được màn hình ảo");
                closeDisplay();
                return;
            }
            displayId = display.getDisplay().getDisplayId();
            // Lần tạo VD mới: cho phép force nếu soft không kéo được task.
            launchViaShell(packageName, displayId, true);
        } catch (SecurityException se) {
            Log.w(TAG, "tile blocked", se);
            fail(packageName, "máy chặn màn hình ảo");
            closeDisplay();
        } catch (Throwable t) {
            Log.w(TAG, "tile", t);
            fail(packageName, t.getClass().getSimpleName());
            closeDisplay();
        }
    }

    /**
     * Phản chiếu màn hình điện thoại bằng MediaProjection (không cần ADB / Developer mode).
     * Màn hình ảo có đúng tỉ lệ màn hình điện thoại, vừa khít trong ô.
     */
    private void openMirror(int w, int h) {
        MediaProjection mp = CarAudio.projectionOrNull();
        if (mp == null) {
            fail(MIRROR, "Chưa cấp quyền chiếu màn hình — mở Android Auto trên điện thoại và cấp thu tiếng");
            return;
        }
        try {
            DisplayMetrics real = realMetrics();
            watchRotation();
            phoneW = real.widthPixels;
            phoneH = real.heightPixels;
            float sc = Math.min(w / (float) phoneW, h / (float) phoneH);
            int vw = Math.max(64, ((int) (phoneW * sc)) & ~1);
            int vh = Math.max(64, ((int) (phoneH * sc)) & ~1);
            width = vw;
            height = vh;
            thread = new HandlerThread("jarvis-aa-mirror");
            thread.start();
            Handler handler = new Handler(thread.getLooper());
            reader = newReader(vw, vh);
            reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override
                public void onImageAvailable(ImageReader r) {
                    take(r);
                }
            }, handler);
            if (mirrorVd != null && mirrorProj != mp) {
                try { mirrorVd.release(); } catch (Exception ignored) {}
                mirrorVd = null;
            }
            if (mirrorVd == null) {
                try {
                    mp.registerCallback(new MediaProjection.Callback() {
                        @Override
                        public void onStop() {
                            mirrorVd = null;
                        }
                    }, handler);
                } catch (Throwable ignored) {
                }
                mirrorVd = mp.createVirtualDisplay("govi-mirror", vw, vh, real.densityDpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, handler);
                mirrorProj = mp;
            } else {
                mirrorVd.resize(vw, vh, real.densityDpi);
                mirrorVd.setSurface(reader.getSurface());
            }
            display = mirrorVd;
            displayId = display.getDisplay() == null ? 0 : display.getDisplay().getDisplayId();
            error = GoviAccessibilityService.isRunning() ? "" : "Bật Trợ năng Govi Auto để chạm vào màn hình";
            Log.i(TAG, "mirror " + vw + "x" + vh + " từ " + phoneW + "x" + phoneH);
        } catch (Throwable t) {
            Log.w(TAG, "mirror", t);
            fail(MIRROR, t instanceof SecurityException
                    ? "Quyền chiếu màn hình đã dùng — cấp lại thu tiếng trên điện thoại" : "phản chiếu lỗi");
            closeDisplay();
        }
    }

    private volatile boolean displayDirty = true;
    private DisplayManager.DisplayListener rotationListener;

    /** Kích thước thật của màn hình điện thoại, đọc mới từ DisplayManager (Context ứng dụng không luôn theo xoay màn). */
    private DisplayMetrics realMetrics() {
        DisplayMetrics m = new DisplayMetrics();
        DisplayManager dm = (DisplayManager) app.getSystemService(Context.DISPLAY_SERVICE);
        android.view.Display d = dm.getDisplay(android.view.Display.DEFAULT_DISPLAY);
        if (d == null) d = ((WindowManager) app.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay();
        d.getRealMetrics(m);
        // Khi app khác (Govi) tự xoay, kích thước đọc ở trên có thể chưa đổi: lấy hướng từ dịch vụ Trợ năng.
        int o = GoviAccessibilityService.orientation();
        boolean land = o == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        boolean port = o == android.content.res.Configuration.ORIENTATION_PORTRAIT;
        if ((land && m.widthPixels < m.heightPixels) || (port && m.widthPixels > m.heightPixels)) {
            int t = m.widthPixels;
            m.widthPixels = m.heightPixels;
            m.heightPixels = t;
            Log.i(TAG, "hướng theo Trợ năng: " + (land ? "ngang" : "dọc"));
        }
        return m;
    }

    /** Điện thoại xoay dọc/ngang (kể cả khi app khác như Govi tự xoay) → báo để dựng lại màn ảo. */
    private void watchRotation() {
        if (rotationListener != null) return;
        rotationListener = new DisplayManager.DisplayListener() {
            @Override public void onDisplayAdded(int id) {}
            @Override public void onDisplayRemoved(int id) {}
            @Override public void onDisplayChanged(int id) {
                if (id == android.view.Display.DEFAULT_DISPLAY) displayDirty = true;
            }
        };
        DisplayManager dm = (DisplayManager) app.getSystemService(Context.DISPLAY_SERVICE);
        dm.registerDisplayListener(rotationListener, new Handler(android.os.Looper.getMainLooper()));
    }

    private void launchViaShell(final String packageName, final int id) {
        launchViaShell(packageName, id, false);
    }

    /**
     * @param allowForce chỉ true lần mở VD mới. Retry/watchdog/ADB bridge dùng soft —
     *                   force-stop định kỳ là nguyên nhân 2 ô reload vài giây một lần.
     */
    private void launchViaShell(final String packageName, final int id, final boolean allowForce) {
        if (launching) return;
        // Chỉ bỏ qua khi khung còn tươi — khung cũ sau sleep có thể là đồng hồ hệ thống.
        if (hasFreshFrame(3000L) && packageName.equals(pkg) && id == displayId && !allowForce) {
            return;
        }
        launching = true;
        error = "đang mở qua ADB…";
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    for (int attempt = 1; attempt <= 4; attempt++) {
                        if (displayId != id || !packageName.equals(pkg)) return;
                        if (!ShellBridge.ensure(app)) {
                            error = ShellBridge.status();
                            Log.w(TAG, "ADB lần " + attempt + ": " + error);
                            try { Thread.sleep(1500L * attempt); } catch (InterruptedException ignored) {}
                            continue;
                        }
                        // LuxCar TaskDisplayMover: lần 1 kéo task — không force-stop.
                        if (attempt == 1) {
                            error = "đang kéo app vào ô…";
                            if (ShellBridge.movePackageToDisplay(app, packageName, id)) {
                                if (waitForFrame(8)) {
                                    failedPkg = "";
                                    failedAt = 0;
                                    error = "";
                                    Log.i(TAG, "ô " + id + " " + packageName + " move-stack OK");
                                    PlaybackKeeper.watch(app, packageName);
                                    return;
                                }
                            }
                        }
                        // Soft trước; chỉ force khi thật sự kẹt và được phép.
                        boolean needForce = allowForce && attempt >= 3;
                        String out = ShellBridge.launchOnDisplay(app, packageName, id, needForce);
                        if (out == null) out = "";
                        Log.i(TAG, "am start --display " + id + " " + packageName
                                + " lần " + attempt + (needForce ? " force" : " soft")
                                + " → " + out.replace('\n', ' '));
                        // Task của app đang nằm ở màn hình khác (vd. màn hình thật): am start chỉ kéo nó lên trước ở
                        // đó chứ không chuyển vào ô → buộc mở lại ngay trong ô (giới hạn 1 lần/60 s cho đường soft).
                        if (!needForce && out.toLowerCase().contains("current task has been brought to the front")) {
                            long nowMs = System.currentTimeMillis();
                            if (allowForce || nowMs - lastStrandForceAt > 60000L) {
                                lastStrandForceAt = nowMs;
                                out = ShellBridge.launchOnDisplay(app, packageName, id, true);
                                if (out == null) out = "";
                                Log.i(TAG, "task kẹt ở màn hình khác → force mở lại trong ô " + id + " → "
                                        + out.replace((char) 10, ' '));
                            }
                        }
                        if (isLaunchFailure(out)) {
                            // Soft miss: thử force một lần nếu được phép.
                            if (!needForce && allowForce
                                    && out.toLowerCase().contains("delivered to currently running")) {
                                out = ShellBridge.launchOnDisplay(app, packageName, id, true);
                                if (out == null) out = "";
                                Log.i(TAG, "am start force sau soft-miss → "
                                        + out.replace('\n', ' '));
                                if (isLaunchFailure(out)) {
                                    error = humanErr(out);
                                    try { Thread.sleep(800L); } catch (InterruptedException ignored) {}
                                    continue;
                                }
                            } else {
                                error = humanErr(out);
                                try { Thread.sleep(800L); } catch (InterruptedException ignored) {}
                                continue;
                            }
                        }
                        failedPkg = "";
                        failedAt = 0;
                        error = hasFrame() ? "" : "đã mở, chờ khung hình…";
                        if (waitForFrame(16)) {
                            error = "";
                            Log.i(TAG, "ô " + id + " " + packageName + " có hình");
                            PlaybackKeeper.watch(app, packageName);
                            return;
                        }
                    }
                    if (error == null || error.length() == 0) {
                        fail(packageName, ShellBridge.status());
                    } else {
                        failedPkg = packageName;
                        failedAt = System.currentTimeMillis();
                    }
                } finally {
                    launching = false;
                }
            }
        }, "jarvis-aa-am-display");
        t.setDaemon(true);
        t.start();
    }

    private boolean waitForFrame(int ticks) {
        for (int w = 0; w < ticks && !hasFrame(); w++) {
            try { Thread.sleep(400); } catch (InterruptedException ignored) { return hasFrame(); }
        }
        return hasFrame();
    }

    /** Gọi lại khi cầu nối ADB vừa sẵn sàng — soft only, không giết app đang chạy. */
    public void retryLaunch() {
        if (MIRROR.equals(pkg)) return;
        if (pkg == null || pkg.length() == 0 || displayId < 0) return;
        if (hasFreshFrame(8000L)) return;
        if (launching) return;
        failedPkg = "";
        failedAt = 0;
        launchViaShell(pkg, displayId, false);
    }

    /**
     * Sau SCREEN_OFF Samsung hay suspend VD → ô hiện đồng hồ hệ thống.
     * Kéo app lại: soft trước; nếu khung đã chết &gt;2.5s thì cho phép force một lần.
     */
    public void nudgeAfterWake() {
        if (MIRROR.equals(pkg)) return;
        if (pkg == null || pkg.length() == 0 || displayId < 0) return;
        if (launching) return;
        if (hasFreshFrame(2500L)) return;
        long now = System.currentTimeMillis();
        if (now - lastWatchdogAt < 1500L) return;
        lastWatchdogAt = now;
        boolean staleHard = lastFrameAt == 0 || (now - lastFrameAt) > 2500L;
        Log.i(TAG, "nudgeAfterWake " + pkg + " display=" + displayId
                + " force=" + staleHard
                + " age=" + (lastFrameAt == 0 ? -1 : (now - lastFrameAt)));
        failedPkg = "";
        failedAt = 0;
        launchViaShell(pkg, displayId, staleHard);
    }

    public boolean hasFreshFrame(long maxAgeMs) {
        if (!hasFrame()) return false;
        if (lastFrameAt <= 0) return true;
        return (System.currentTimeMillis() - lastFrameAt) <= maxAgeMs;
    }

    private void maybeWatchdog() {
        if (MIRROR.equals(pkg)) return;
        if (launching || displayId < 0 || pkg.length() == 0) return;
        long now = System.currentTimeMillis();
        // Có khung mới gần đây → ổn định.
        if (hasFreshFrame(20000L)) return;
        if (now - lastWatchdogAt < 20000L) return;
        lastWatchdogAt = now;
        if (failedPkg.equals(pkg) && (now - failedAt) < 15000L) return;
        Log.i(TAG, "watchdog soft-relaunch " + pkg + " display=" + displayId
                + " lastFrameAge=" + (lastFrameAt == 0 ? -1 : (now - lastFrameAt)));
        launchViaShell(pkg, displayId, false);
    }

    private static boolean isLaunchFailure(String out) {
        if (out == null) return true;
        String low = out.toLowerCase();
        if (low.contains("error type") || low.contains("error:")) return true;
        if (low.contains("does not exist") || low.contains("unable to resolve")) return true;
        if (low.contains("securityexception") || low.contains("rc=255")) return true;
        if (low.contains("exception") && !low.contains("warning")) return true;
        // Soft miss: app vẫn sống trên display khác → coi như cần force lại.
        if (low.contains("delivered to currently running") && !low.contains("starting:")) {
            return true;
        }
        return false;
    }

    private static String humanErr(String out) {
        if (out == null || out.length() == 0) return "am start thất bại";
        String low = out.toLowerCase();
        if (low.contains("does not exist") || low.contains("unable to resolve")) {
            return "không tìm thấy activity";
        }
        if (low.contains("securityexception")) return "máy chặn am start";
        if (low.contains("error type 3")) return "activity không tồn tại";
        return shortErr(out);
    }

    private static String shortErr(String out) {
        if (out == null || out.length() == 0) return "am start thất bại";
        String one = out.replace('\n', ' ').trim();
        if (one.length() > 80) one = one.substring(0, 77) + "…";
        return one;
    }

    public void close() {
        if (pkg != null && pkg.length() > 0) PlaybackKeeper.unwatch(pkg);
        closeDisplay();
        Bitmap old;
        Image held;
        synchronized (frameLock) {
            old = frame;
            frame = null;
            held = heldImage;
            heldImage = null;
            frameCrop = false;
        }
        if (old != null && old != cpuBuf[0] && old != cpuBuf[1]) old.recycle();
        for (int i = 0; i < cpuBuf.length; i++) {
            if (cpuBuf[i] != null) cpuBuf[i].recycle();
            cpuBuf[i] = null;
        }
        if (held != null) try { held.close(); } catch (Throwable ignored) {}
    }

    private void fail(String packageName, String reason) {
        failedPkg = packageName == null ? "" : packageName;
        failedAt = System.currentTimeMillis();
        error = reason == null ? "" : reason;
    }

    private ImageReader newReader(int w, int h) {
        hw = false;
        if (Build.VERSION.SDK_INT >= 29 && !hwBroken) {
            try {
                ImageReader rd = ImageReader.newInstance(w, h, android.graphics.PixelFormat.RGBA_8888, 3,
                        android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE);
                hw = true;
                return rd;
            } catch (Throwable t) {
                Log.w(TAG, "ImageReader phan cung khong duoc, dung duong CPU", t);
                hwBroken = true;
            }
        }
        return ImageReader.newInstance(w, h, android.graphics.PixelFormat.RGBA_8888, 3);
    }

    /** Duong zero-copy: boc HardwareBuffer cua khung thanh Bitmap, giu Image toi khi co khung moi thay the. */
    private void takeHw(ImageReader r) {
        if (r != reader) return;   // reader da dong (doi o / dong man): bo khung con sot
        Image image = null;
        try {
            image = r.acquireLatestImage();
            if (image == null) return;
            android.hardware.HardwareBuffer hb = image.getHardwareBuffer();
            Bitmap bmp = hb == null ? null : Bitmap.wrapHardwareBuffer(hb, null);
            if (bmp == null) throw new IllegalStateException("wrapHardwareBuffer null");
            Bitmap prev;
            Image prevImg;
            synchronized (frameLock) {
                prev = frame;
                prevImg = heldImage;
                frame = bmp;
                frameCrop = false;
                heldImage = image;
                image = null;
            }
            if (prev != null) prev.recycle();
            if (prevImg != null) prevImg.close();
            lastFrameAt = System.currentTimeMillis();
            closeRetiredReader();
            if (error != null && error.startsWith("đã mở")) error = "";
        } catch (Throwable t) {
            if (r != reader) return;   // loi do reader vua dong, khong phai loi phan cung
            Log.w(TAG, "khung o (phan cung) loi, chuyen sang duong CPU", t);
            hwBroken = true;
            final String p = pkg;
            final int w = reqW;
            final int h = reqH;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    closeDisplay();
                    open(p, w, h);
                }
            }, "jarvis-aa-tile-reopen").start();
        } finally {
            if (image != null) image.close();
        }
    }

    private void take(ImageReader r) {
        if (r != reader) return;   // khung sót của reader cũ (đã đổi cỡ / đóng)
        if (hw) {
            takeHw(r);
            return;
        }
        Image image = null;
        try {
            image = r.acquireLatestImage();
            if (image == null) return;
            long nowMs = android.os.SystemClock.uptimeMillis();
            if (nowMs - lastCopyAt < 22L) return;   // tran ~45 khung/s: encoder chi lay 30, do copy thua
            lastCopyAt = nowMs;
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer buf = plane.getBuffer();
            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();
            int rowPad = pixelStride == 0 ? 0 : rowStride - pixelStride * width;
            int bmpW = width + (pixelStride == 0 ? 0 : Math.max(0, rowPad / pixelStride));
            int next = 1 - cpuIdx;
            Bitmap t = cpuBuf[next];
            if (t == null || t.isRecycled() || t.getWidth() != bmpW || t.getHeight() != height) {
                t = Bitmap.createBitmap(bmpW, height, Bitmap.Config.ARGB_8888);
                cpuBuf[next] = t;
            }
            buf.rewind();
            t.copyPixelsFromBuffer(buf);
            synchronized (frameLock) {
                frame = t;
                cpuIdx = next;
                frameCrop = bmpW != width;
                frameSrc.set(0, 0, width, height);
            }
            lastFrameAt = System.currentTimeMillis();
            closeRetiredReader();
            if (error != null && error.startsWith("đã mở")) error = "";
        } catch (Throwable t) {
            Log.w(TAG, "khung ô", t);
        } finally {
            if (image != null) image.close();
        }
    }

    private boolean resizeInPlace(int w, int h) {
        if (thread == null || displayId < 0 || w < 64 || h < 64) return false;
        try {
            Handler handler = new Handler(thread.getLooper());
            ImageReader nr = newReader(w, h);
            nr.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override
                public void onImageAvailable(ImageReader r) {
                    take(r);
                }
            }, handler);
            ImageReader old = reader;
            reader = nr;   // khung còn sót của reader cũ sẽ bị bỏ
            baseDpi = Math.max(120, Math.min(280, Math.min(w, h) / 3));
            display.resize(w, h, scaledDpi(baseDpi));
            display.setSurface(nr.getSurface());
            width = w;
            height = h;
            reqW = w;
            reqH = h;
            if (retiredReader != null) {
                try { retiredReader.close(); } catch (Throwable ignored) {}
            }
            retiredReader = old;
            Log.i(TAG, "ô " + displayId + " " + pkg + " đổi cỡ tại chỗ → " + w + "x" + h);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "đổi cỡ tại chỗ lỗi — dựng lại ô", t);
            return false;
        }
    }

    private void closeRetiredReader() {
        ImageReader old = retiredReader;
        if (old == null) return;
        retiredReader = null;
        try { old.close(); } catch (Throwable ignored) {}
    }

    private synchronized void closeDisplay() {
        displayId = -1;
        if (display != null) {
            if (display == mirrorVd) {
                // Giữ màn hình ảo phản chiếu để lần mở sau dùng lại (không tạo thêm trên cùng MediaProjection).
                try { display.setSurface(null); } catch (Exception ignored) {}
            } else {
                try { display.release(); } catch (Exception ignored) {}
            }
            display = null;
        }
        synchronized (frameLock) {
            if (heldImage != null) {
                try { heldImage.close(); } catch (Throwable ignored) {}
                heldImage = null;
            }
        }
        closeRetiredReader();
        if (reader != null) {
            try { reader.close(); } catch (Exception ignored) {}
            reader = null;
        }
        if (thread != null) {
            thread.quitSafely();
            thread = null;
        }
    }
}
