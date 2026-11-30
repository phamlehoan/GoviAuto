// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.util;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;

/**
 * Màn "Giấy phép & mã nguồn": thông báo bản quyền (Required Notice), giấy phép PolyForm Noncommercial 1.0.0,
 * liên kết tới mã nguồn và thông tin giấy phép thương mại. Bản phân phối lại phải giữ nguyên màn này.
 */
public final class LicenseNotice {
    public static final String SOURCE_URL = "https://github.com/phamlehoan/GoviAuto";

    private LicenseNotice() {}

    public static void show(final Activity act) {
        String msg = "Govi Auto\n"
                + "© 2026 Phạm Lê Hoàn\n\n"
                + "Phần mềm mã nguồn xem được (không phải mã nguồn mở), phát hành theo PolyForm Noncommercial License 1.0.0. "
                + "Bạn được đọc mã nguồn và dùng phi thương mại miễn phí. Không có bảo đảm nào đi kèm.\n\n"
                + "Mã nguồn: " + SOURCE_URL + "\n\n"
                + "Dùng thương mại (bán, cài sẵn, thu phí, doanh nghiệp kiếm lợi…) phải mua giấy phép thương mại của tác giả "
                + "(xem COMMERCIAL-LICENSE.md trong mã nguồn). Tên \"Govi\", logo và khoá ký thuộc tác giả — "
                + "dùng lại phải xin phép (TRADEMARKS.md).\n\n"
                + "Mã bản dựng: " + Provenance.buildId();
        new AlertDialog.Builder(act)
                .setTitle("Giấy phép & mã nguồn")
                .setMessage(msg)
                .setPositiveButton("Mở mã nguồn", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL)));
                        } catch (Throwable ignored) {
                        }
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }
}
