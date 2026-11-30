// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.adb;

import java.io.IOException;

/** Đường truyền byte tới adbd của màn hình xe: cáp USB (điện thoại làm chủ) hoặc TCP (thử nghiệm). */
interface AdbChannel {
    void write(byte[] buf, int off, int len) throws IOException;

    /** Đọc đủ {@code len} byte; quá {@code timeoutMs} không có dữ liệu thì ném SocketTimeoutException. */
    void readFully(byte[] buf, int off, int len, int timeoutMs) throws IOException;

    void close();
}
