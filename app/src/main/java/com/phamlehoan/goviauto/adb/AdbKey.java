// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.adb;

import android.content.Context;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

/**
 * Khóa RSA 2048 của điện thoại để xác thực với adbd. Màn hình xe hỏi người dùng đúng MỘT lần
 * ("Luôn cho phép"); các lần sau adbd tự nhận ra khóa này.
 */
final class AdbKey {
    /** Tiền tố DigestInfo SHA-1 (adbd coi "token" 20 byte như đã băm sẵn). */
    private static final byte[] SHA1_PREFIX = {
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    private final KeyPair pair;

    private AdbKey(KeyPair pair) {
        this.pair = pair;
    }

    static AdbKey loadOrCreate(Context c) throws IOException, GeneralSecurityException {
        File priv = new File(c.getFilesDir(), "adb_key.pk8");
        File pub = new File(c.getFilesDir(), "adb_key.x509");
        if (priv.isFile() && pub.isFile()) {
            try {
                KeyFactory kf = KeyFactory.getInstance("RSA");
                PrivateKey sk = kf.generatePrivate(new PKCS8EncodedKeySpec(readAll(priv)));
                java.security.PublicKey pk = kf.generatePublic(new X509EncodedKeySpec(readAll(pub)));
                return new AdbKey(new KeyPair(pk, sk));
            } catch (Exception ignored) {
                // file hỏng → tạo lại
            }
        }
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair kp = g.generateKeyPair();
        writeAll(priv, kp.getPrivate().getEncoded());
        writeAll(pub, kp.getPublic().getEncoded());
        return new AdbKey(kp);
    }

    /** Ký "token" 20 byte adbd gửi (PKCS#1 v1.5 trên DigestInfo SHA-1 của token). */
    byte[] sign(byte[] token) throws GeneralSecurityException {
        Signature s = Signature.getInstance("NONEwithRSA");
        s.initSign(pair.getPrivate());
        s.update(SHA1_PREFIX);
        s.update(token);
        return s.sign();
    }

    /** Khóa công khai ở định dạng của adb (base64 của struct RSAPublicKey + tên), kết thúc bằng NUL. */
    byte[] publicKeyForAdb() {
        RSAPublicKey pk = (RSAPublicKey) pair.getPublic();
        BigInteger n = pk.getModulus();
        BigInteger two32 = BigInteger.ONE.shiftLeft(32);
        long n0 = n.mod(two32).longValue();
        long n0inv = two32.subtract(BigInteger.valueOf(n0).modInverse(two32)).mod(two32).longValue();
        BigInteger rr = BigInteger.ONE.shiftLeft(2048 * 2).mod(n);

        ByteArrayOutputStream o = new ByteArrayOutputStream(524);
        le32(o, 64);                       // số từ 32-bit của modulus (2048 bit)
        le32(o, n0inv);
        o.write(leBytes(n, 256), 0, 256);
        o.write(leBytes(rr, 256), 0, 256);
        le32(o, pk.getPublicExponent().longValue());
        String b64 = Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP) + " govi-auto@phone";
        byte[] raw = b64.getBytes();
        byte[] withNul = new byte[raw.length + 1];
        System.arraycopy(raw, 0, withNul, 0, raw.length);
        return withNul;
    }

    private static void le32(ByteArrayOutputStream o, long v) {
        o.write((int) (v & 0xFF));
        o.write((int) ((v >> 8) & 0xFF));
        o.write((int) ((v >> 16) & 0xFF));
        o.write((int) ((v >> 24) & 0xFF));
    }

    private static byte[] leBytes(BigInteger v, int size) {
        byte[] be = v.toByteArray();
        byte[] out = new byte[size];
        for (int i = 0; i < size; i++) {
            int src = be.length - 1 - i;
            out[i] = src >= 0 ? be[src] : 0;
        }
        return out;
    }

    private static byte[] readAll(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            return bo.toByteArray();
        } finally {
            in.close();
        }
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
