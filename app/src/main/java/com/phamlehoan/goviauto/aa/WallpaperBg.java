// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

/** Hình nền desktop = hình nền điện thoại (nạp 1 lần ngoài luồng UI, cache Bitmap, phủ kín + tối nhẹ). */
final class WallpaperBg {
    private static final int MAX_DIM = 1280;

    private final Context app;
    private final Rect src = new Rect();
    private final Rect dst = new Rect();
    private volatile Bitmap bmp;
    private volatile boolean closed;
    private volatile boolean loading;
    private long lastTryAt;
    private boolean everLogged;

    WallpaperBg(Context context) {
        app = context.getApplicationContext();
    }

    /** @return false nếu chưa có hình nền (caller vẽ nền cũ). */
    boolean draw(Canvas c, Paint paint, int w, int h) {
        Bitmap b = bmp;
        if (b == null) {
            long now = android.os.SystemClock.uptimeMillis();
            if (!loading && (lastTryAt == 0L || now - lastTryAt >= 30000L)) {
                lastTryAt = now;
                loading = true;
                Thread t = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            load();
                        } finally {
                            loading = false;
                        }
                    }
                }, "jarvis-aa-wallpaper");
                t.setDaemon(true);
                t.start();
            }
            return false;
        }
        if (b.isRecycled() || w <= 0 || h <= 0) return false;
        float scale = Math.max(w / (float) b.getWidth(), h / (float) b.getHeight());
        int sw = Math.min(b.getWidth(), Math.round(w / scale));
        int sh = Math.min(b.getHeight(), Math.round(h / scale));
        int sl = (b.getWidth() - sw) / 2;
        int st = (b.getHeight() - sh) / 2;
        src.set(sl, st, sl + sw, st + sh);
        dst.set(0, 0, w, h);
        paint.setShader(null);
        paint.setColor(0xFFFFFFFF);
        c.drawBitmap(b, src, dst, paint);
        paint.setColor(0xA0000000);   // làm tối để dock/chữ dễ đọc
        c.drawRect(0, 0, w, h, paint);
        return true;
    }

    private void fail(String what, Throwable t) {
        AaLog.line(app, "hình nền: " + what + " lỗi " + t.getClass().getSimpleName() + ": " + t.getMessage());
    }

    private Bitmap fromDrawable(Drawable d) {
        if (d == null) return null;
        int iw = d.getIntrinsicWidth();
        int ih = d.getIntrinsicHeight();
        if (d instanceof BitmapDrawable && ((BitmapDrawable) d).getBitmap() != null) {
            iw = ((BitmapDrawable) d).getBitmap().getWidth();
            ih = ((BitmapDrawable) d).getBitmap().getHeight();
        }
        if (iw <= 0 || ih <= 0) return null;
        float k = Math.min(1f, MAX_DIM / (float) Math.max(iw, ih));
        int tw = Math.max(1, Math.round(iw * k));
        int th = Math.max(1, Math.round(ih * k));
        Bitmap out = Bitmap.createBitmap(tw, th, Bitmap.Config.RGB_565);
        d.setBounds(0, 0, tw, th);
        d.draw(new Canvas(out));
        return out;
    }

    private void load() {
        Bitmap out = null;
        WallpaperManager wm = null;
        try {
            wm = WallpaperManager.getInstance(app);
        } catch (Throwable t) {
            fail("WallpaperManager", t);
        }
        if (wm != null) {
            try {
                out = fromDrawable(wm.getDrawable());
            } catch (Throwable t) {
                fail("getDrawable", t);
            }
            if (out == null) {
                try {
                    out = fromDrawable(wm.peekDrawable());
                } catch (Throwable t) {
                    fail("peekDrawable", t);
                }
            }
            if (out == null && android.os.Build.VERSION.SDK_INT >= 24) {
                android.os.ParcelFileDescriptor pfd = null;
                try {
                    pfd = wm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM);
                    if (pfd != null) {
                        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                        o.inJustDecodeBounds = true;
                        android.graphics.BitmapFactory.decodeFileDescriptor(pfd.getFileDescriptor(), null, o);
                        int ss = 1;
                        while (Math.max(o.outWidth, o.outHeight) / ss > MAX_DIM) ss *= 2;
                        o = new android.graphics.BitmapFactory.Options();
                        o.inSampleSize = ss;
                        o.inPreferredConfig = Bitmap.Config.RGB_565;
                        out = android.graphics.BitmapFactory.decodeFileDescriptor(pfd.getFileDescriptor(), null, o);
                    }
                } catch (Throwable t) {
                    fail("getWallpaperFile", t);
                } finally {
                    try { if (pfd != null) pfd.close(); } catch (Throwable ignored) {}
                }
            }
        }
        if (out == null && !everLogged) {
            everLogged = true;
            AaLog.line(app, "hình nền: không đọc được (thiếu quyền ảnh?) — dùng nền mặc định, thử lại sau 30 giây");
        }
        if (closed) {
            if (out != null) out.recycle();
            return;
        }
        if (out != null) AaLog.line(app, "hình nền: đã nạp " + out.getWidth() + "x" + out.getHeight());
        bmp = out;
    }

    void release() {
        closed = true;
        Bitmap b = bmp;
        bmp = null;
        if (b != null && !b.isRecycled()) b.recycle();
    }
}
