// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiNetworkSpecifier;
import android.os.Build;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.UUID;

/**
 * Android Auto không dây trên Bluetooth RFCOMM, rồi TCP tới đầu xe (thường cổng 5277).
 * Khung WPP: uint16 BE (2 + protobuf) | uint16 BE message id | protobuf.
 */
public final class WppLink {
    public static final UUID AA_WIRELESS = UUID.fromString("4de17a00-52cb-11e6-bdf4-0800200c9a66");
    public static final int DEFAULT_PORT = 5277;

    public static final int WIFI_START_REQUEST = 1;
    public static final int WIFI_INFO_REQUEST = 2;
    public static final int WIFI_INFO_RESPONSE = 3;
    public static final int WIFI_VERSION_REQUEST = 4;
    public static final int WIFI_VERSION_RESPONSE = 5;
    public static final int WIFI_START_RESPONSE = 7;

    public interface Callback {
        void log(String line);
        void onTcpReady(Socket socket);
        void onWifiJoin(String ssid);
    }

    private final Context context;
    private final Callback callback;

    public WppLink(Context context, Callback callback) {
        this.context = context.getApplicationContext();
        this.callback = callback;
    }

    /** Hex của tối đa {@code max} byte đầu, để đọc nội dung gói khi cần soi giao thức. */
    static String hex(byte[] b, int max) {
        StringBuilder sb = new StringBuilder();
        int n = Math.min(b.length, max);
        for (int i = 0; i < n; i++) sb.append(String.format("%02x", b[i] & 0xFF));
        if (b.length > max) sb.append("…(+").append(b.length - max).append(")");
        return sb.toString();
    }

    /** Tóm tắt mạng của máy: từng mạng (Wi-Fi/4G, có internet không, mạng mặc định) và Wi-Fi đang nối. */
    public static String netInfo(Context c) {
        StringBuilder sb = new StringBuilder();
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network act = Build.VERSION.SDK_INT >= 23 ? cm.getActiveNetwork() : null;
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc == null) continue;
                String t = nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "WIFI"
                        : nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "4G"
                        : nc.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) ? "BT" : "khác";
                sb.append(t).append(n.equals(act) ? "*mặc định" : "")
                        .append(nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ? "(có internet)" : "(không internet)")
                        .append("; ");
            }
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager)
                    c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            android.net.wifi.WifiInfo wi = wm.getConnectionInfo();
            if (wi != null && wi.getNetworkId() != -1) {
                int ip = wi.getIpAddress();
                sb.append("Wi-Fi ssid=").append(wi.getSSID()).append(" tần số=").append(wi.getFrequency())
                        .append("MHz rssi=").append(wi.getRssi()).append(" ipMáy=")
                        .append(ip & 0xFF).append('.').append((ip >> 8) & 0xFF).append('.')
                        .append((ip >> 16) & 0xFF).append('.').append((ip >> 24) & 0xFF);
            } else {
                sb.append("Wi-Fi: chưa nối");
            }
        } catch (Throwable e) {
            sb.append("lỗi đọc mạng: ").append(e);
        }
        return sb.toString();
    }

    public void runSocket(InputStream in, OutputStream out) throws Exception {
        String deviceId = android.provider.Settings.Secure.getString(
                context.getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
        if (deviceId == null) deviceId = "jarvis";
        while (true) {
            int size = readU16(in);
            if (size < 2) continue;
            byte[] body = GalWire.readFully(in, size);
            if (body == null) {
                callback.log("WPP: xe đóng kênh Bluetooth (hết dữ liệu)");
                return;
            }
            int id = ((body[0] & 0xFF) << 8) | (body[1] & 0xFF);
            byte[] proto = new byte[body.length - 2];
            System.arraycopy(body, 2, proto, 0, proto.length);
            callback.log("WPP ← xe: id=" + id + " (" + proto.length + " byte) hex=" + hex(proto, 96));
            if (id == WIFI_VERSION_REQUEST) {
                int[] ver = majorMinor(proto, 1, 4);
                byte[] info = Proto.cat(
                        Proto.strField(1, deviceId),
                        Proto.strField(3, "Jarvis"));
                byte[] resp = Proto.cat(
                        Proto.varintField(1, ver[0]),
                        Proto.varintField(2, ver[1]),
                        Proto.varintField(4, 0),
                        Proto.lenField(6, info));
                send(out, WIFI_VERSION_RESPONSE, resp);
            } else if (id == WIFI_INFO_RESPONSE) {
                joinCarWifi(proto);
            } else if (id == WIFI_START_REQUEST) {
                String ip = stringField(proto, 1);
                int port = (int) varintField(proto, 2, DEFAULT_PORT);
                callback.log("WPP: xe yêu cầu bắt đầu, ip=" + ip + " cổng=" + port + " | mạng: " + netInfo(context));
                send(out, WIFI_START_RESPONSE, Proto.cat(
                        Proto.strField(1, ip == null ? "" : ip),
                        Proto.varintField(2, port),
                        Proto.varintField(3, 0)));
                if (ip != null && ip.length() > 0) connectTcp(ip, port);
            } else if (id != WIFI_VERSION_REQUEST && id != WIFI_INFO_RESPONSE && id != WIFI_START_REQUEST
                    && id != WIFI_INFO_REQUEST) {
                callback.log("WPP: gói id=" + id + " chưa được xử lý");
            } else if (id == WIFI_INFO_REQUEST) {
                callback.log("xe hỏi Wi-Fi của máy — bản này vào Wi-Fi của xe, không phát hotspot");
            }
        }
    }

    private void send(OutputStream out, int id, byte[] proto) throws Exception {
        callback.log("WPP → xe: id=" + id + " (" + (proto == null ? 0 : proto.length) + " byte) hex="
                + hex(proto == null ? new byte[0] : proto, 96));
        write(out, id, proto);
    }

    private void joinCarWifi(byte[] proto) {
        final String ssid = stringField(proto, 1);
        final String password = stringField(proto, 2);
        int security = (int) varintField(proto, 4, 8);
        callback.log("Wi-Fi xe ssid=" + ssid + " security=" + security);
        if (ssid == null || ssid.length() == 0) return;
        callback.onWifiJoin(ssid);
        if (Build.VERSION.SDK_INT < 29) {
            callback.log("Android dưới 10 không tự vào Wi-Fi xe được — hãy nối tay rồi cắm USB");
            return;
        }
        WifiNetworkSpecifier.Builder b = new WifiNetworkSpecifier.Builder().setSsid(ssid);
        if (password != null && password.length() > 0) {
            if (security == 32) b.setWpa3Passphrase(password);
            else b.setWpa2Passphrase(password);
        }
        NetworkRequest req = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .setNetworkSpecifier(b.build())
                .build();
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        cm.requestNetwork(req, new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                callback.log("đã vào Wi-Fi " + ssid);
                cm.bindProcessToNetwork(network);
            }

            @Override
            public void onUnavailable() {
                callback.log("không vào được Wi-Fi xe");
            }
        });
    }

    private void connectTcp(String ip, int port) {
        try {
            Socket socket = new Socket();
            // Wi-Fi xe không có internet nên Android giữ 4G làm mạng mặc định: ép riêng socket này đi qua Wi-Fi
            // (không đụng tới các kết nối khác của máy như cuộc gọi, 4G).
            try {
                ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
                Network wifi = null;
                for (Network n : cm.getAllNetworks()) {
                    NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                    if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) { wifi = n; break; }
                }
                if (wifi != null) {
                    wifi.bindSocket(socket);
                    callback.log("TCP đi qua Wi-Fi");
                } else {
                    callback.log("máy chưa nối Wi-Fi nào — hãy nối Wi-Fi của xe");
                }
            } catch (Exception e) {
                callback.log("không ép được qua Wi-Fi: " + e.getMessage());
            }
            long t0 = System.currentTimeMillis();
            callback.log("TCP nối tới " + ip + ":" + port + " …");
            socket.connect(new InetSocketAddress(ip, port), 8000);
            socket.setTcpNoDelay(true);
            callback.log("TCP đã nối " + ip + ":" + port + " sau " + (System.currentTimeMillis() - t0) + "ms, cục bộ="
                    + socket.getLocalAddress());
            callback.onTcpReady(socket);
        } catch (Exception e) {
            callback.log("TCP lỗi: " + e.getClass().getSimpleName() + ": " + e.getMessage() + " | mạng: " + netInfo(context));
        }
    }

    private static void write(OutputStream out, int id, byte[] proto) throws Exception {
        int n = 2 + (proto == null ? 0 : proto.length);
        out.write((n >> 8) & 0xFF);
        out.write(n & 0xFF);
        out.write((id >> 8) & 0xFF);
        out.write(id & 0xFF);
        if (proto != null) out.write(proto);
        out.flush();
    }

    private static int readU16(InputStream in) throws Exception {
        byte[] b = GalWire.readFully(in, 2);
        if (b == null) return -1;
        return ((b[0] & 0xFF) << 8) | (b[1] & 0xFF);
    }

    private static int[] majorMinor(byte[] proto, int defA, int defB) {
        int a = defA, b = defB;
        Proto.Reader r = new Proto.Reader(proto);
        while (r.next()) {
            if (r.field == 1 && r.wire == 0) a = (int) r.varint();
            else if (r.field == 2 && r.wire == 0) b = (int) r.varint();
            else r.skip();
        }
        return new int[]{a, b};
    }

    private static String stringField(byte[] proto, int field) {
        Proto.Reader r = new Proto.Reader(proto);
        while (r.next()) {
            if (r.field == field && r.wire == 2) return r.str();
            r.skip();
        }
        return null;
    }

    private static long varintField(byte[] proto, int field, long def) {
        Proto.Reader r = new Proto.Reader(proto);
        while (r.next()) {
            if (r.field == field && r.wire == 0) return r.varint();
            r.skip();
        }
        return def;
    }
}
