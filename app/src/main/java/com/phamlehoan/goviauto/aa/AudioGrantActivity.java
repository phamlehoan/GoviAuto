// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;

/**
 * Màn trong suốt: xin MediaProjection thu tiếng app → loa xe.
 * Gọi khi phiên AA cần tiếng mà chưa có projection.
 */
public class AudioGrantActivity extends Activity {
    private static final int REQ = 73;
    private static final String PREFS = "jarvis_aa";
    private static final String KEY_WANT = "want_audio_capture";

    public static void markWanted(Context ctx, boolean want) {
        ctx.getApplicationContext().getSharedPreferences(PREFS, MODE_PRIVATE)
                .edit().putBoolean(KEY_WANT, want).apply();
    }

    public static boolean isWanted(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean(KEY_WANT, true);
    }

    public static void ensure(Context ctx) {
        if (Build.VERSION.SDK_INT < 29) return;
        if (CarAudio.hasProjection()) return;
        if (!isWanted(ctx)) return;
        Intent i = new Intent(ctx, AudioGrantActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            ctx.startActivity(i);
        } catch (Throwable t) {
            AaLog.line(ctx, "không mở được xin thu tiếng: " + t.getMessage());
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (CarAudio.hasProjection()) {
            finish();
            return;
        }
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 44);
            return;
        }
        launchCapture();
    }

    private void launchCapture() {
        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ);
        } catch (Throwable t) {
            AaLog.line(this, "xin thu tiếng: " + t.getMessage());
            finish();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == 44 && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            launchCapture();
        } else {
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ && resultCode == RESULT_OK && data != null) {
            markWanted(this, true);
            AudioProjectionService.start(this, resultCode, data);
            AaLog.line(this, "đã cấp thu tiếng (tự xin)");
        } else {
            AaLog.line(this, "chưa cấp thu tiếng");
        }
        finish();
    }
}
