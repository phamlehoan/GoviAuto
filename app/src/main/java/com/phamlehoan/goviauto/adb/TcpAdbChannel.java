// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.adb;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;

/** adbd qua TCP (cổng 5555). Chỉ dùng để thử giao thức; đường chính của tính năng là cáp USB. */
final class TcpAdbChannel implements AdbChannel {
    private final Socket socket = new Socket();
    private DataInputStream in;
    private OutputStream out;

    TcpAdbChannel(String host, int port) throws IOException {
        socket.connect(new InetSocketAddress(host, port), 4000);
        socket.setTcpNoDelay(true);
        in = new DataInputStream(socket.getInputStream());
        out = socket.getOutputStream();
    }

    @Override
    public void write(byte[] buf, int off, int len) throws IOException {
        out.write(buf, off, len);
        out.flush();
    }

    @Override
    public void readFully(byte[] buf, int off, int len, int timeoutMs) throws IOException {
        socket.setSoTimeout(timeoutMs);
        try {
            in.readFully(buf, off, len);
        } catch (SocketTimeoutException e) {
            throw e;
        }
    }

    @Override
    public void close() {
        try { socket.close(); } catch (IOException ignored) {}
    }
}
