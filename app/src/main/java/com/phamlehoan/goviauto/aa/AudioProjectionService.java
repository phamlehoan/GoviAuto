// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.IBinder;

/**
 * Giữ MediaProjection sống (Android 14+ bắt buộc FGS) để CarAudio thu tiếng app trong ô.
 */
public class AudioProjectionService extends Service {
    public static final String EXTRA_CODE = "code";
    public static final String EXTRA_DATA = "data";
    private static final String CH = AaProjectionService.CHANNEL;
    private static final int NID = AaProjectionService.NOTIF;   // dùng chung MỘT thông báo với dịch vụ Android Auto

    public static void start(Context ctx, int resultCode, Intent data) {
        Intent i = new Intent(ctx, AudioProjectionService.class);
        i.putExtra(EXTRA_CODE, resultCode);
        i.putExtra(EXTRA_DATA, data);
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
        else ctx.startService(i);
    }

    /** Tắt chia sẻ màn hình (dừng MediaProjection). */
    public static void stop(Context ctx) {
        AudioGrantActivity.markWanted(ctx, false);
        ctx.stopService(new Intent(ctx, AudioProjectionService.class));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        ensureNotif();
        if (intent == null) return START_STICKY;
        int code = intent.getIntExtra(EXTRA_CODE, 0);
        Intent data = intent.getParcelableExtra(EXTRA_DATA);
        if (data == null) return START_STICKY;
        try {
            MediaProjectionManager mpm = (MediaProjectionManager)
                    getSystemService(MEDIA_PROJECTION_SERVICE);
            final MediaProjection mp = mpm.getMediaProjection(code, data);
            // Người dùng bấm "Dừng chia sẻ" của hệ thống → cập nhật trạng thái, đừng để Remote tưởng còn bật.
            mp.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    if (CarAudio.projectionOrNull() == mp) {
                        AudioGrantActivity.markWanted(AudioProjectionService.this, false);
                        CarAudio.setProjection(null);
                        AaLog.line(AudioProjectionService.this, "chia sẻ màn hình đã dừng (từ hệ thống)");
                        stopSelf();
                    }
                }
            }, new android.os.Handler(android.os.Looper.getMainLooper()));
            CarAudio.setProjection(mp);
            AaLog.line(this, "đã cấp thu tiếng app (PlaybackCapture)");
        } catch (Throwable t) {
            AaLog.line(this, "thu tiếng lỗi: " + t.getMessage());
        }
        return START_STICKY;
    }

    private void ensureNotif() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH)
                : new Notification.Builder(this);
        b.setContentTitle("Android Auto")
                .setContentText("Đang chiếu lên xe")
                .setSmallIcon(com.phamlehoan.goviauto.R.mipmap.ic_launcher)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true);
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NID, b.build(), 32 /* mediaProjection */);
        } else {
            startForeground(NID, b.build());
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        CarAudio.setProjection(null);
        try {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(Service.STOP_FOREGROUND_DETACH);
        } catch (Throwable ignored) {}
        super.onDestroy();
    }
}
