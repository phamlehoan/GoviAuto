// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.util.Log;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Nghe cổng 5277. Trả VERSION ngay khi nhận request — Govi timeout rất ngắn.
 * Chỉ drop phiên cũ sau khi version đã trả.
 */
public final class GoviListen {
    private static final String TAG = "JarvisAA";
    private static volatile boolean started;
    private static volatile GalSession current;
    private static volatile Socket currentSocket;
    private static volatile ServerSocket serverSocket;

    private GoviListen() {}

    public static synchronized void start(Context context) {
        if (started) return;
        started = true;
        final Context app = context.getApplicationContext();
        AaIdentity.warm(app);
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                loop(app);
            }
        }, "jarvis-aa-listen");
        thread.setDaemon(true);
        thread.start();
    }

    private static void loop(final Context app) {
        ServerSocket server;
        try {
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(GalWire.PORT));
            serverSocket = server;
        } catch (Exception e) {
            started = false;
            Log.e(TAG, "không mở cổng " + GalWire.PORT + ": " + e.getMessage());
            AaLog.line(app, "không mở cổng " + GalWire.PORT + ": " + e.getMessage());
            return;
        }
        Log.i(TAG, "nghe cổng " + GalWire.PORT);
        AaLog.line(app, "nghe cổng " + GalWire.PORT + " cho màn hình Govi");
        while (true) {
            Socket socket = null;
            try {
                socket = server.accept();
                socket.setTcpNoDelay(true);
                // Bo dem gui nho: mac dinh Android tu noi toi hang MB nen hinh tre hang giay truoc khi lenh ghi bi chan
                // va co che bo khung cua CarVideo kip phan ung. 128 KB ~ 0,2 s o 5 Mbps.
                try { socket.setSendBufferSize(128 * 1024); } catch (Exception ignored) {}
                final Socket client = socket;
                Log.i(TAG, "Govi nối từ " + client.getInetAddress());
                AaLog.line(app, "màn hình nối " + client.getInetAddress());
                Thread session = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            InputStream in = client.getInputStream();
                            OutputStream out = client.getOutputStream();
                            GalWire.Frame frame = GalWire.readFrame(in);
                            if (frame == null) {
                                Log.i(TAG, "probe rỗng — bỏ");
                                return;
                            }
                            GalWire.Message ver = new GalWire.Message(frame.channel, frame.flags, frame.payload);
                            if (ver.id() != GalWire.MSG_VERSION_REQUEST) {
                                Log.i(TAG, "không phải version (" + ver.id() + ") — bỏ");
                                return;
                            }
                            // Trả version NGAY — không chờ drop/load cert.
                            GalWire.writePayload(out, GalWire.CH_CONTROL, 0,
                                    GalWire.body(GalWire.MSG_VERSION_RESPONSE,
                                            new byte[]{0x00, 0x01, 0x00, 0x01, 0x00, 0x00}));
                            Log.i(TAG, "trả version 1.1 (nhanh)");
                            AaLog.line(app, "trả version 1.1");

                            dropCurrent();
                            GalSession gal = new GalSession(app, in, out, HOST);
                            current = gal;
                            currentSocket = client;
                            try {
                                gal.runAfterVersion(ver, true);
                            } finally {
                                gal.close();
                                if (current == gal) current = null;
                                if (currentSocket == client) currentSocket = null;
                            }
                        } catch (Exception e) {
                            Log.w(TAG, "session accept", e);
                            AaLog.line(app, "accept: " + e.getMessage());
                        } finally {
                            try { client.close(); } catch (Exception ignored) {}
                        }
                    }
                }, "jarvis-aa-govi");
                session.start();
            } catch (Exception e) {
                if (serverSocket != server) return;   // đã stop()
                Log.e(TAG, "accept", e);
                if (socket != null) try { socket.close(); } catch (Exception ignored) {}
            }
        }
    }

    /** Tắt hẳn: đóng cổng 5277 và phiên đang chạy. */
    public static boolean isListening() {
        return serverSocket != null;
    }

    public static synchronized void stop() {
        ServerSocket s = serverSocket;
        serverSocket = null;
        started = false;
        if (s != null) {
            try { s.close(); } catch (Exception ignored) {}
        }
        dropCurrent();
    }

    private static void dropCurrent() {
        GalSession gal = current;
        Socket sock = currentSocket;
        current = null;
        currentSocket = null;
        if (gal != null) {
            try { gal.close(); } catch (Exception ignored) {}
        }
        if (sock != null) {
            try { sock.close(); } catch (Exception ignored) {}
        }
    }

    private static final GalSession.Host HOST = new GalSession.Host() {
        @Override
        public void onLog(String line) {
            AaLog.line(null, line);
        }

        @Override
        public void onState(String state) {
            AaLog.line(null, state);
        }

        @Override
        public void onStopped(String why) {
            AaLog.line(null, why);
        }
    };
}
