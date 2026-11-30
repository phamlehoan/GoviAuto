// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.KeyStore;

import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;

/**
 * Danh tính TLS phía điện thoại.
 * Ưu tiên {@code files/aap/identity.p12} (chứng chỉ đầu xe chấp nhận, mật khẩu trong identity.pass
 * hoặc mặc định jarvisaa). Không có thì dùng chứng chỉ Jarvis tự ký trong assets — đủ cho đầu xe
 * không kiểm Google và cho bài tự kiểm. Không nhúng khoá Google.
 */
public final class AaIdentity {
    public static final String PASS_DEFAULT = "jarvisaa";
    public static final String ASSET = "aa/jarvis-aa.p12";
    private static final String TAG = "JarvisAA";

    private static volatile KeyManager[] cached;
    private static volatile boolean cachedOverride;

    private AaIdentity() {}

    /** Gọi sớm khi service lên — tránh Govi timeout chờ version vì load PKCS12 chậm. */
    public static void warm(Context context) {
        try {
            keyManagers(context);
        } catch (Exception e) {
            Log.w(TAG, "AaIdentity.warm", e);
        }
    }

    public static KeyManager[] keyManagers(Context context) throws Exception {
        File override = new File(context.getFilesDir(), "aap/identity.p12");
        boolean useOverride = override.exists();
        KeyManager[] hit = cached;
        if (hit != null && cachedOverride == useOverride) return hit;

        KeyStore ks = KeyStore.getInstance("PKCS12");
        char[] pass = password(context, useOverride);
        InputStream in = useOverride
                ? new FileInputStream(override)
                : context.getAssets().open(ASSET);
        try {
            ks.load(in, pass);
        } finally {
            in.close();
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, pass);
        KeyManager[] keys = kmf.getKeyManagers();
        cached = keys;
        cachedOverride = useOverride;
        Log.i(TAG, "AaIdentity loaded override=" + useOverride);
        return keys;
    }

    private static char[] password(Context context, boolean override) {
        if (!override) return PASS_DEFAULT.toCharArray();
        File passFile = new File(context.getFilesDir(), "aap/identity.pass");
        if (!passFile.isFile()) return PASS_DEFAULT.toCharArray();
        try {
            FileInputStream in = new FileInputStream(passFile);
            try {
                byte[] buf = new byte[(int) Math.min(passFile.length(), 256)];
                int n = in.read(buf);
                if (n <= 0) return PASS_DEFAULT.toCharArray();
                return new String(buf, 0, n, "UTF-8").trim().toCharArray();
            } finally {
                in.close();
            }
        } catch (Exception e) {
            return PASS_DEFAULT.toCharArray();
        }
    }
}
