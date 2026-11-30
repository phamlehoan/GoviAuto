// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Đầu xe giả nói đúng方言 Govi: version thô, TLS client, AUTH, rồi nhận H.264.
 */
public final class SimHeadUnit {
    private static final String TAG = "JarvisAA";

    public interface Log {
        void line(String text);
    }

    private SimHeadUnit() {}

    public static String run(Context context, Log log) {
        ServerSocket server = null;
        Socket head = null;
        try {
            server = new ServerSocket();
            final ServerSocket listen = server;
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress("127.0.0.1", 0));
            final Context app = context.getApplicationContext();
            final AtomicReference<Exception> phoneErr = new AtomicReference<Exception>();
            Thread phone = new Thread(new Runnable() {
                @Override
                public void run() {
                    Socket accepted = null;
                    try {
                        accepted = listen.accept();
                        accepted.setTcpNoDelay(true);
                        GalSession session = new GalSession(app,
                                accepted.getInputStream(), accepted.getOutputStream(),
                                new GalSession.Host() {
                                    public void onLog(String line) { say(log, "phone " + line); }
                                    public void onState(String state) { say(log, "phone " + state); }
                                    public void onStopped(String why) { say(log, "phone dừng " + why); }
                                });
                        session.run();
                    } catch (Exception e) {
                        phoneErr.set(e);
                    } finally {
                        if (accepted != null) try { accepted.close(); } catch (Exception ignored) {}
                    }
                }
            }, "jarvis-aa-phone");
            phone.start();

            head = new Socket();
            head.connect(new InetSocketAddress("127.0.0.1", listen.getLocalPort()), 4000);
            head.setTcpNoDelay(true);
            head.setSoTimeout(8000);
            String result = drive(head, log);
            try { head.close(); } catch (Exception ignored) {}
            try { listen.close(); } catch (Exception ignored) {}
            phone.join(4000);
            if (!"PASS".equals(result) && phoneErr.get() != null) {
                result = result + " / " + phoneErr.get().getMessage();
            }
            android.util.Log.i(TAG, "JARVIS_AA_SELFTEST " + result);
            say(log, "JARVIS_AA_SELFTEST " + result);
            return result;
        } catch (Exception e) {
            android.util.Log.e(TAG, "selftest", e);
            String fail = "FAIL " + e.getClass().getSimpleName() + ": " + e.getMessage();
            android.util.Log.i(TAG, "JARVIS_AA_SELFTEST " + fail);
            say(log, fail);
            return fail;
        } finally {
            if (head != null) try { head.close(); } catch (Exception ignored) {}
            if (server != null) try { server.close(); } catch (Exception ignored) {}
        }
    }

    private static String drive(Socket head, Log log) throws Exception {
        InputStream in = head.getInputStream();
        OutputStream out = head.getOutputStream();
        GalWire.writePayload(out, 0, 0, new byte[]{0x00, 0x01, 0x00, 0x01, 0x00, 0x01});
        say(log, "đầu xe gửi version");
        GalWire.Message ver = readMsg(in, null);
        if (ver == null || ver.id() != GalWire.MSG_VERSION_RESPONSE) {
            return "FAIL không có version response";
        }
        say(log, "đầu xe nhận version response");

        AaTls tls = AaTls.clientTrustAll();
        AaTls.Feed hello = tls.feed(null);
        for (int i = 0; i < hello.outbound.size(); i++) {
            plain(out, GalWire.MSG_ENCAPSULATED_SSL, hello.outbound.get(i));
        }
        int spins = 0;
        while (!tls.isReady() && spins++ < 40) {
            GalWire.Message m = readMsg(in, null);
            if (m == null) return "FAIL đứt TLS";
            if (m.id() != GalWire.MSG_ENCAPSULATED_SSL) continue;
            AaTls.Feed feed = tls.feed(m.rest());
            for (int i = 0; i < feed.outbound.size(); i++) {
                plain(out, GalWire.MSG_ENCAPSULATED_SSL, feed.outbound.get(i));
            }
        }
        if (!tls.isReady()) return "FAIL TLS chưa xong";
        say(log, "TLS xong");
        plain(out, GalWire.MSG_AUTH_COMPLETE, new byte[]{0x08, 0x00});

        boolean sawVideo = false;
        long deadline = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < deadline && !sawVideo) {
            GalWire.Message m;
            try {
                m = readMsg(in, tls);
            } catch (SocketTimeoutException te) {
                continue;
            }
            if (m == null) return "FAIL EOF trước hình";
            if (m.id() == GalWire.MSG_SERVICE_DISCOVERY_REQUEST) {
                say(log, "SDP request");
                enc(out, tls, GalWire.CH_CONTROL, false, GalWire.MSG_SERVICE_DISCOVERY_RESPONSE, new byte[0]);
            } else if (m.id() == GalWire.MSG_CHANNEL_OPEN_REQUEST) {
                say(log, "mở kênh " + m.channel);
                enc(out, tls, m.channel, true, GalWire.MSG_CHANNEL_OPEN_RESPONSE, new byte[]{0x08, 0x00});
            } else if (m.id() == GalWire.MEDIA_SETUP && m.channel == GalWire.CH_VIDEO) {
                say(log, "SETUP hình");
                enc(out, tls, GalWire.CH_VIDEO, false, GalWire.MEDIA_CONFIG,
                        new byte[]{0x08, 0x02, 0x10, 0x01, 0x18, 0x00});
                enc(out, tls, GalWire.CH_VIDEO, false, GalWire.MEDIA_VIDEO_FOCUS, new byte[]{0x08, 0x01});
            } else if (m.channel == GalWire.CH_VIDEO && (m.id() == GalWire.MEDIA_DATA || m.id() == GalWire.MEDIA_CODEC_CONFIG)) {
                if (m.rest() != null && m.rest().length > 0) {
                    say(log, "nhận H.264 id=" + m.id() + " " + m.rest().length + " byte");
                    sawVideo = true;
                }
            }
        }
        return sawVideo ? "PASS" : "FAIL không thấy H.264";
    }

    private static GalWire.Message readMsg(InputStream in, AaTls tls) throws Exception {
        GalWire.Frame frame = GalWire.readFrame(in);
        if (frame == null) return null;
        byte[] payload = frame.payload;
        if (tls != null && tls.isReady() && (frame.flags & GalWire.F_ENC) != 0) {
            payload = tls.unwrapApp(payload);
        }
        return new GalWire.Message(frame.channel, frame.flags, payload);
    }

    private static void plain(OutputStream out, int id, byte[] rest) throws Exception {
        GalWire.writePayload(out, GalWire.CH_CONTROL, 0, GalWire.body(id, rest));
    }

    private static void enc(OutputStream out, AaTls tls, int channel, boolean control,
                            int id, byte[] rest) throws Exception {
        int flags = GalWire.F_ENC | (control ? GalWire.F_CTRL : 0);
        // Cùng quy tắc với GalSession.sendEnc: mỗi TLS record một nhóm khung AAP riêng.
        for (byte[] record : tls.wrapAppRecords(GalWire.body(id, rest))) {
            GalWire.writePayload(out, channel, flags, record);
        }
    }

    private static void say(Log log, String text) {
        android.util.Log.i(TAG, text);
        if (log != null) log.line(text);
    }
}
