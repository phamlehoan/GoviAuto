// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.security.KeyManagementException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.ArrayList;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLEngineResult;
import javax.net.ssl.SSLException;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * TLS 1.2 cho phiên Android Auto. Điện thoại là SSL server, đầu xe là SSL client.
 * Chứng chỉ mặc định do Jarvis tự ký; đầu xe zin thường chỉ nhận chứng chỉ do Google cấp
 * (đặt đè bằng file identity.p12). Bản tự kiểm tin mọi chứng chỉ.
 */
public final class AaTls {
    public static final class Feed {
        public final ArrayList<byte[]> outbound = new ArrayList<byte[]>();
        public byte[] plain = new byte[0];
    }

    private final SSLEngine engine;
    private ByteBuffer inbox;
    private ByteBuffer appBuf;
    private ByteBuffer netBuf;
    private boolean ready;
    private boolean started;

    private AaTls(SSLEngine engine) {
        this.engine = engine;
        int app = Math.max(engine.getSession().getApplicationBufferSize(), 64 * 1024);
        int net = Math.max(engine.getSession().getPacketBufferSize(), 64 * 1024);
        appBuf = ByteBuffer.allocate(app);
        netBuf = ByteBuffer.allocate(net);
        inbox = ByteBuffer.allocate(256 * 1024);
    }

    public static AaTls server(KeyManager[] keys) throws NoSuchAlgorithmException, KeyManagementException {
        SSLContext ctx = SSLContext.getInstance("TLSv1.2");
        ctx.init(keys, new TrustManager[]{TRUST_ALL}, new SecureRandom());
        SSLEngine engine = ctx.createSSLEngine();
        engine.setUseClientMode(false);
        engine.setNeedClientAuth(false);
        engine.setWantClientAuth(false);
        engine.setEnabledProtocols(new String[]{"TLSv1.2"});
        // Chỉ cipher AA/Govi thường chấp nhận — tránh suite lạ làm HU đóng socket.
        try {
            String[] prefer = new String[]{
                    "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
                    "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384",
                    "TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA",
                    "TLS_ECDHE_RSA_WITH_AES_256_CBC_SHA",
                    "TLS_RSA_WITH_AES_128_CBC_SHA",
                    "TLS_RSA_WITH_AES_256_CBC_SHA",
                    "TLS_RSA_WITH_AES_128_GCM_SHA256"
            };
            java.util.ArrayList<String> ok = new java.util.ArrayList<String>();
            java.util.HashSet<String> supported = new java.util.HashSet<String>();
            for (String s : engine.getSupportedCipherSuites()) supported.add(s);
            for (String s : prefer) if (supported.contains(s)) ok.add(s);
            if (!ok.isEmpty()) engine.setEnabledCipherSuites(ok.toArray(new String[0]));
            else engine.setEnabledCipherSuites(engine.getSupportedCipherSuites());
        } catch (Exception ignored) {}
        return new AaTls(engine);
    }

    public static AaTls clientTrustAll() throws NoSuchAlgorithmException, KeyManagementException {
        SSLContext ctx = SSLContext.getInstance("TLSv1.2");
        ctx.init(null, new TrustManager[]{TRUST_ALL}, new SecureRandom());
        SSLEngine engine = ctx.createSSLEngine();
        engine.setUseClientMode(true);
        engine.setEnabledProtocols(new String[]{"TLSv1.2"});
        try {
            engine.setEnabledCipherSuites(engine.getSupportedCipherSuites());
        } catch (Exception ignored) {}
        return new AaTls(engine);
    }

    public boolean isReady() {
        return ready;
    }

    public Feed feed(byte[] incoming) throws SSLException {
        if (incoming != null && incoming.length > 0) {
            ensureInbox(incoming.length);
            inbox.put(incoming);
        }
        if (!started) {
            engine.beginHandshake();
            started = true;
        }
        Feed feed = new Feed();
        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        for (int guard = 0; guard < 64; guard++) {
            SSLEngineResult.HandshakeStatus hs = engine.getHandshakeStatus();
            if (hs == SSLEngineResult.HandshakeStatus.NEED_TASK) {
                Runnable task;
                while ((task = engine.getDelegatedTask()) != null) task.run();
                continue;
            }
            if (hs == SSLEngineResult.HandshakeStatus.FINISHED) {
                ready = true;
                break;
            }
            if (hs == SSLEngineResult.HandshakeStatus.NEED_WRAP) {
                wrapOnce(feed, ByteBuffer.allocate(0));
                continue;
            }
            if (hs == SSLEngineResult.HandshakeStatus.NEED_UNWRAP
                    || (hs == SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING && inbox.position() > 0)) {
                int n = unwrapOnce(plain);
                if (engine.getHandshakeStatus() == SSLEngineResult.HandshakeStatus.FINISHED) ready = true;
                if (n < 0) break;
                continue;
            }
            break;
        }
        feed.plain = plain.toByteArray();
        return feed;
    }

    /** Giải một record (hoặc một cụm record) ứng dụng sau khi bắt tay xong. */
    public byte[] unwrapApp(byte[] record) throws SSLException {
        return feed(record).plain;
    }

    /**
     * Mã hoá một message ứng dụng thành các TLS record RIÊNG (mỗi phần tử = đúng một record).
     *
     * Tài liệu khung AAP ghi payload một khung mã hoá là "một TLS record" — khung AAP và record TLS
     * phải khớp biên nhau. Với plaintext trên khoảng ~16 KB (video I-frame là ví dụ hay gặp nhất),
     * SSLEngine tự cắt thành nhiều record; phải ghi mỗi record vào MỘT nhóm khung AAP riêng
     * (FIRST…LAST của chính record đó), không được nối phẳng rồi cắt lại theo size khác — cắt sai
     * biên record có thể khiến một số đầu xe không giải mã được, dù luồng byte về đích vẫn đúng.
     */
    public java.util.ArrayList<byte[]> wrapAppRecords(byte[] plain) throws SSLException {
        Feed feed = new Feed();
        ByteBuffer src = ByteBuffer.wrap(plain == null ? new byte[0] : plain);
        int spins = 0;
        while (src.hasRemaining() && spins++ < 64) {
            int before = src.position();
            wrapOnce(feed, src);
            if (src.position() == before && feed.outbound.isEmpty()) break;
        }
        return feed.outbound;
    }

    /** Như {@link #wrapAppRecords(byte[])} nhưng nối phẳng — chỉ dùng khi KHÔNG ghi thẳng ra khung AAP. */
    public byte[] wrapApp(byte[] plain) throws SSLException {
        return cat(wrapAppRecords(plain));
    }

    private final Object wrapLock = new Object();

    private void wrapOnce(Feed feed, ByteBuffer src) throws SSLException {
        synchronized (wrapLock) {
            wrapOnceLocked(feed, src);
        }
    }

    private void wrapOnceLocked(Feed feed, ByteBuffer src) throws SSLException {
        netBuf.clear();
        SSLEngineResult result = engine.wrap(src, netBuf);
        if (result.getStatus() == SSLEngineResult.Status.BUFFER_OVERFLOW) {
            netBuf = ByteBuffer.allocate(netBuf.capacity() * 2);
            wrapOnceLocked(feed, src);
            return;
        }
        netBuf.flip();
        if (netBuf.hasRemaining()) {
            byte[] rec = new byte[netBuf.remaining()];
            netBuf.get(rec);
            feed.outbound.add(rec);
        }
        if (result.getHandshakeStatus() == SSLEngineResult.HandshakeStatus.FINISHED) ready = true;
        runTasks();
    }

    /** @return số byte TLS đã tiêu thụ, -1 nếu thiếu dữ liệu */
    private int unwrapOnce(ByteArrayOutputStream plain) throws SSLException {
        if (inbox.position() == 0) return -1;
        inbox.flip();
        appBuf.clear();
        SSLEngineResult result;
        try {
            result = engine.unwrap(inbox, appBuf);
        } finally {
            inbox.compact();
        }
        if (result.getStatus() == SSLEngineResult.Status.BUFFER_OVERFLOW) {
            appBuf = ByteBuffer.allocate(appBuf.capacity() * 2);
            return 0;
        }
        if (result.getStatus() == SSLEngineResult.Status.BUFFER_UNDERFLOW) return -1;
        appBuf.flip();
        if (appBuf.hasRemaining()) {
            byte[] p = new byte[appBuf.remaining()];
            appBuf.get(p);
            plain.write(p, 0, p.length);
        }
        if (result.getHandshakeStatus() == SSLEngineResult.HandshakeStatus.FINISHED) ready = true;
        runTasks();
        return result.bytesConsumed();
    }

    private void runTasks() {
        Runnable task;
        while ((task = engine.getDelegatedTask()) != null) task.run();
    }

    private void ensureInbox(int extra) {
        if (inbox.remaining() >= extra) return;
        inbox.flip();
        ByteBuffer bigger = ByteBuffer.allocate(Math.max(inbox.capacity() * 2, inbox.remaining() + extra + 4096));
        bigger.put(inbox);
        inbox = bigger;
    }

    private static byte[] cat(ArrayList<byte[]> parts) {
        int n = 0;
        for (byte[] p : parts) n += p.length;
        byte[] out = new byte[n];
        int o = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, o, p.length);
            o += p.length;
        }
        return out;
    }

    private static final X509TrustManager TRUST_ALL = new X509TrustManager() {
        public void checkClientTrusted(X509Certificate[] chain, String authType) {}
        public void checkServerTrusted(X509Certificate[] chain, String authType) {}
        public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
    };
}
