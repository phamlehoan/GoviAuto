// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.adb;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.sun.security.x509.AlgorithmId;
import android.sun.security.x509.CertificateAlgorithmId;
import android.sun.security.x509.CertificateExtensions;
import android.sun.security.x509.CertificateIssuerName;
import android.sun.security.x509.CertificateSerialNumber;
import android.sun.security.x509.CertificateSubjectName;
import android.sun.security.x509.CertificateValidity;
import android.sun.security.x509.CertificateVersion;
import android.sun.security.x509.CertificateX509Key;
import android.sun.security.x509.KeyIdentifier;
import android.sun.security.x509.SubjectKeyIdentifierExtension;
import android.sun.security.x509.X500Name;
import android.sun.security.x509.X509CertImpl;
import android.sun.security.x509.X509CertInfo;
import android.util.Log;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Date;

import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import io.github.muntashirakon.adb.AdbStream;

/**
 * Gỡ lỗi không dây của Android 11+ để cầu nối ADB không còn phụ thuộc {@code adb tcpip 5555}
 * (cổng này mất sau mỗi lần khởi động lại). Ghép nối một lần bằng mã 6 số, sau đó tự nối qua mDNS.
 *
 * <p>Cần Wi-Fi đang nối (máy đang phát điểm truy cập thì Android không bật được Gỡ lỗi không dây).
 */
public final class WirelessAdb extends AbsAdbConnectionManager {
    private static final String TAG = "JarvisAA";
    private static final String PREFS = "jarvis_wadb";
    private static final String K_PAIRED = "paired";

    private static WirelessAdb instance;

    private final PrivateKey privateKey;
    private final Certificate certificate;

    public static boolean supported() {
        return Build.VERSION.SDK_INT >= 30;
    }

    public static synchronized WirelessAdb get(Context c) throws Exception {
        if (instance == null) instance = new WirelessAdb(c.getApplicationContext());
        return instance;
    }

    public static boolean isPaired(Context c) {
        return prefs(c).getBoolean(K_PAIRED, false);
    }

    static void markPaired(Context c, boolean v) {
        prefs(c).edit().putBoolean(K_PAIRED, v).apply();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private WirelessAdb(Context c) throws Exception {
        setApi(Build.VERSION.SDK_INT);
        File kf = new File(c.getFilesDir(), "wadb_key.pk8");
        File cf = new File(c.getFilesDir(), "wadb_cert.der");
        PrivateKey pk = null;
        Certificate cert = null;
        if (kf.exists() && cf.exists()) {
            try {
                pk = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(readAll(kf)));
                cert = CertificateFactory.getInstance("X.509")
                        .generateCertificate(new ByteArrayInputStream(readAll(cf)));
            } catch (Exception e) {
                Log.w(TAG, "WirelessAdb: khoá cũ hỏng, tạo lại", e);
                pk = null;
                cert = null;
            }
        }
        if (pk == null || cert == null) {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048, new SecureRandom());
            KeyPair kp = g.generateKeyPair();
            PublicKey pub = kp.getPublic();
            pk = kp.getPrivate();
            String alg = "SHA512withRSA";
            long now = System.currentTimeMillis();
            Date nb = new Date(now - 86400000L);
            Date na = new Date(now + 3650L * 86400000L);
            X500Name name = new X500Name("CN=Govi Auto");
            CertificateExtensions ext = new CertificateExtensions();
            ext.set("SubjectKeyIdentifier", new SubjectKeyIdentifierExtension(new KeyIdentifier(pub).getIdentifier()));
            X509CertInfo info = new X509CertInfo();
            info.set("version", new CertificateVersion(2));
            info.set("serialNumber", new CertificateSerialNumber(new java.util.Random().nextInt() & Integer.MAX_VALUE));
            info.set("algorithmID", new CertificateAlgorithmId(AlgorithmId.get(alg)));
            info.set("subject", new CertificateSubjectName(name));
            info.set("key", new CertificateX509Key(pub));
            info.set("validity", new CertificateValidity(nb, na));
            info.set("issuer", new CertificateIssuerName(name));
            info.set("extensions", ext);
            X509CertImpl impl = new X509CertImpl(info);
            impl.sign(pk, alg);
            cert = impl;
            writeAll(kf, pk.getEncoded());
            writeAll(cf, cert.getEncoded());
            markPaired(c, false);   // khoá mới → chưa được máy tin
        }
        this.privateKey = pk;
        this.certificate = cert;
    }

    @Override
    protected PrivateKey getPrivateKey() {
        return privateKey;
    }

    @Override
    protected Certificate getCertificate() {
        return certificate;
    }

    @Override
    protected String getDeviceName() {
        return "GoviRemote";
    }

    /** Nối tới adbd qua Gỡ lỗi không dây (đã ghép nối). @return "" nếu OK, không thì lý do. */
    public static String connect(Context c, long timeoutMs) {
        try {
            WirelessAdb w = get(c);
            if (w.isConnected()) return "";
            boolean ok = w.connectTls(c.getApplicationContext(), timeoutMs);
            return ok || w.isConnected() ? "" : "không nối được Gỡ lỗi không dây";
        } catch (Throwable t) {
            Log.w(TAG, "WirelessAdb.connect", t);
            return t.getClass().getSimpleName() + (t.getMessage() == null ? "" : ": " + t.getMessage());
        }
    }

    /** Chạy lệnh shell, trả toàn bộ đầu ra. */
    public String shell(String cmd, int timeoutMs) throws Exception {
        final AdbStream s = openStream("shell:" + cmd);
        final boolean[] done = new boolean[1];
        final int t = timeoutMs;
        Thread watchdog = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(t);
                } catch (InterruptedException e) {
                    return;
                }
                if (!done[0]) {
                    try { s.close(); } catch (Exception ignored) {}
                }
            }
        }, "wadb-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
        try {
            InputStream in = s.openInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            try {
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            } catch (IOException e) {
                // adbd đóng luồng ngay sau khi trả hết dữ liệu: thư viện ném "Stream closed" thay vì EOF.
                if (bo.size() == 0) throw e;
            }
            return bo.toString("UTF-8");
        } finally {
            done[0] = true;
            watchdog.interrupt();
            try { s.close(); } catch (Exception ignored) {}
        }
    }

    private static byte[] readAll(File f) throws IOException {
        byte[] b = new byte[(int) f.length()];
        FileInputStream in = new FileInputStream(f);
        try {
            int off = 0;
            while (off < b.length) {
                int n = in.read(b, off, b.length - off);
                if (n < 0) break;
                off += n;
            }
        } finally {
            in.close();
        }
        return b;
    }

    private static void writeAll(File f, byte[] data) throws IOException {
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(data);
        } finally {
            out.close();
        }
    }
}
