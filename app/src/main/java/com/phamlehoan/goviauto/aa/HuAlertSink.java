// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.util.Log;

/**
 * Điểm gửi dòng ALERT:/ALERTSRC: (cảnh báo Waze Mod) lên Govi Pro trên xe.
 * Trước đây đi qua kênh chia sẻ dữ liệu của Govi Remote (GpsSharingService). Sau khi tách app, Govi Auto
 * KHÔNG còn kênh tới HU → hiện chỉ ghi log; nối lại khi quyết định cách Auto/Remote trao đổi.
 */
final class HuAlertSink {
    private HuAlertSink() {}

    static void send(String line) {
        if (line == null) return;
        Log.d("HuAlertSink", "bỏ qua (chưa có kênh tới xe): " + (line.length() > 60 ? line.substring(0, 60) : line));
    }
}
