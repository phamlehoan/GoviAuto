// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.ui;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import com.phamlehoan.goviauto.BuildConfig;
import com.phamlehoan.goviauto.R;
import com.phamlehoan.goviauto.util.RemoteLicense;

/** Màn chặn: phiên bản hiện tại thấp hơn mức tối thiểu. Không có đường đi tiếp, chỉ tải bản mới hoặc thoát. */
public class UpdateRequiredActivity extends Activity {
    private static final String DOWNLOAD_URL = "https://govicar.web.app/download";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_update_required);
        String min = RemoteLicense.minVersion(this);
        // Chỉ bản debug: xem thử màn hình qua adb --es min 9.9.9
        if (BuildConfig.DEBUG && getIntent() != null && getIntent().getStringExtra("min") != null) {
            min = getIntent().getStringExtra("min");
        }
        ((TextView) findViewById(R.id.update_info)).setText(
                "Phiên bản hiện tại " + BuildConfig.VERSION_NAME + ", yêu cầu tối thiểu " + min);
        findViewById(R.id.update_btn).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(DOWNLOAD_URL)));
                } catch (Throwable ignored) {
                }
            }
        });
    }

    @Override
    public void onBackPressed() {
        finishAffinity();
    }
}
