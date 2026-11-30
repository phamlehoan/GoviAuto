// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.util;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import android.util.Log;
import android.widget.Toast;

import com.phamlehoan.goviauto.BuildConfig;

import java.security.MessageDigest;

/**
 * Chặn bản đóng gói lại (repack) của client. Giống tinh thần SignatureChecker phía xe nhưng dùng SHA-256:
 *  1. Chữ ký APK phải khớp SHA-256 chứng chỉ release. Giá trị này CI tính từ keystore rồi đưa vào BuildConfig
 *     thành 4 mảnh (SIG_A..D) — không có chuỗi 64 ký tự nguyên vẹn để tìm/sửa trong file DEX.
 *  2. Tên package không đổi.
 *  3. Bản release không được ở chế độ debuggable (kẻ đóng gói lại hay bật cờ này để gắn debugger).
 *
 * Giới hạn: không chống được người sửa smali để bỏ lời gọi kiểm tra; mục tiêu là chặn đóng gói lại
 * thông thường (đổi tên, ký lại bằng khoá khác, bật debug). Bản debug (BuildConfig.DEBUG) bỏ qua.
 */
public final class IntegrityGuard {
    private static final String TAG = "IntegrityGuard";
    private static final String PKG = "com.phamlehoan.goviauto";

    /** 0 chưa kiểm, 1 hợp lệ, 2 bị can thiệp. */
    private static volatile int state;

    private IntegrityGuard() {}

    /** Kết quả được nhớ lại sau lần kiểm đầu (chữ ký không đổi trong vòng đời tiến trình). */
    public static boolean isGenuine(Context c) {
        int s = state;
        if (s != 0) return s == 1;
        boolean ok = check(c.getApplicationContext());
        state = ok ? 1 : 2;
        if (!ok) Log.e(TAG, "ứng dụng không nguyên bản");
        return ok;
    }

    /** Dịch vụ chỉ chạy khi nguyên bản và chưa bị ép cập nhật. */
    public static boolean isUsable(Context c) {
        return isGenuine(c) && !RemoteLicense.isBlocked(c);
    }

    /** Dùng đầu Activity: không hợp lệ → báo và đóng. Trả về true nếu được tiếp tục. */
    public static boolean enforce(Activity a) {
        if (isGenuine(a)) {
            if (RemoteLicense.isBlocked(a)) {
                a.startActivity(new android.content.Intent(a,
                        com.phamlehoan.goviauto.ui.UpdateRequiredActivity.class));
                a.finish();
                return false;
            }
            return true;
        }
        Toast.makeText(a, "Ứng dụng đã bị chỉnh sửa hoặc đóng gói lại. Hãy cài bản chính thức.",
                Toast.LENGTH_LONG).show();
        a.finishAffinity();
        return false;
    }

    private static boolean check(Context c) {
        if (BuildConfig.DEBUG) return true;
        try {
            if (!PKG.equals(c.getPackageName())) return false;
            if ((c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) return false;

            String a = BuildConfig.SIG_A, b = BuildConfig.SIG_B, cc = BuildConfig.SIG_C, d = BuildConfig.SIG_D;
            if (a.length() != 16 || b.length() != 16 || cc.length() != 16 || d.length() != 16) {
                // Bản release dựng ở máy (không truyền -PclientSigSha256): chỉ để thử R8, CI luôn truyền
                Log.w(TAG, "không có chữ ký tham chiếu — bỏ qua kiểm chữ ký (build local)");
                return true;
            }
            String cur = signingCertSha256(c);
            if (cur == null || cur.length() != 64) return false;
            // So từng mảnh: sửa 1 chỗ trong DEX không đủ để qua mặt
            return cur.substring(0, 16).equals(a)
                    && cur.substring(16, 32).equals(b)
                    && cur.substring(32, 48).equals(cc)
                    && cur.substring(48, 64).equals(d);
        } catch (Throwable t) {
            Log.w(TAG, "check lỗi: " + t);
            return false;
        }
    }

    private static String signingCertSha256(Context c) throws Exception {
        PackageManager pm = c.getPackageManager();
        Signature[] sigs;
        if (Build.VERSION.SDK_INT >= 28) {
            PackageInfo pi = pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
            if (pi.signingInfo == null || pi.signingInfo.hasMultipleSigners()) return null;
            sigs = pi.signingInfo.getApkContentsSigners();
        } else {
            PackageInfo pi = pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNATURES);
            sigs = pi.signatures;
        }
        if (sigs == null || sigs.length != 1) return null;   // nhiều chữ ký = đáng ngờ
        byte[] h = MessageDigest.getInstance("SHA-256").digest(sigs[0].toByteArray());
        StringBuilder sb = new StringBuilder(64);
        for (byte x : h) {
            sb.append(Character.forDigit((x >> 4) & 0xF, 16)).append(Character.forDigit(x & 0xF, 16));
        }
        return sb.toString().toUpperCase();
    }
}
