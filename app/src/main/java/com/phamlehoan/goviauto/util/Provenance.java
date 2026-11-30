// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.util;

import android.util.Log;

/**
 * Dấu nguồn gốc: một mã cố định do tác giả đặt để chứng minh một bản sao xuất phát từ Govi Auto gốc
 * (bản sao hay giữ nguyên các hằng/ chuỗi nhỏ như thế này). Mã xuất hiện ở màn "Giấy phép & mã nguồn", nhật ký chẩn đoán
 * và gói báo cáo lỗi. Không dùng để khoá tính năng.
 */
public final class Provenance {
    /** Định danh nguồn gốc (không đổi giữa các bản). */
    private static final String ORIGIN = "GAUTO-PLH-2611-7F3A9C1E";

    private Provenance() {}

    /** Mã bản dựng hiển thị cho người dùng: nguồn gốc + phiên bản. */
    public static String buildId() {
        return ORIGIN + " · " + com.phamlehoan.goviauto.BuildConfig.VERSION_NAME;
    }

    /** Ghi một dòng nhật ký nguồn gốc lúc khởi động (hữu ích khi so khớp bản sao). */
    public static void logAtStart() {
        Log.i("GoviAuto", "origin=" + ORIGIN);
    }
}
