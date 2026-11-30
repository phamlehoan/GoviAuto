// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.phamlehoan.goviauto.R;
import com.phamlehoan.goviauto.adb.ShellBridge;
import com.phamlehoan.goviauto.util.IntegrityGuard;

/**
 * LuxCar Permissions/SetupGuide (hành vi): checklist quyền cho chiếu xe — không VIP/OTA.
 */
public class AaSetupActivity extends Activity {
    private TextView tv;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!IntegrityGuard.enforce(this)) return;
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("Thiết lập chiếu màn xe");
        title.setTextSize(22);
        title.setPadding(0, 0, 0, pad);
        root.addView(title);

        tv = new TextView(this);
        tv.setTextSize(14);
        root.addView(tv);

        addBtn(root, "Cầu nối ADB :5555", new View.OnClickListener() {
            public void onClick(View v) {
                startActivity(new Intent(AaSetupActivity.this, AutoCarActivity.class));
            }
        });
        addBtn(root, "Thu tiếng app (MediaProjection)", new View.OnClickListener() {
            public void onClick(View v) {
                AudioGrantActivity.ensure(AaSetupActivity.this);
            }
        });
        addBtn(root, "Quyền thông báo (Now Playing / Maps)", new View.OnClickListener() {
            public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            }
        });
        addBtn(root, "Bỏ tối ưu pin (chống DOZE)", new View.OnClickListener() {
            public void onClick(View v) {
                if (Build.VERSION.SDK_INT >= 23) {
                    Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                    i.setData(Uri.parse("package:" + getPackageName()));
                    try {
                        startActivity(i);
                    } catch (Exception e) {
                        startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                    }
                }
            }
        });
        addBtn(root, "Mở Android Auto", new View.OnClickListener() {
            public void onClick(View v) {
                startActivity(new Intent(AaSetupActivity.this, AutoCarActivity.class));
            }
        });
        addBtn(root, "Desktop: đổi bố cục (1/2/3/4 ô)", new View.OnClickListener() {
            public void onClick(View v) {
                DesktopPrefs.cycleLayoutMode(AaSetupActivity.this);
                refresh();
            }
        });
        addBtn(root, "Desktop: đổi tỉ lệ seam", new View.OnClickListener() {
            public void onClick(View v) {
                DesktopPrefs.cycleSplitPreset(AaSetupActivity.this);
                refresh();
            }
        });
        addBtn(root, "Desktop: đổi khoảng cách (gap)", new View.OnClickListener() {
            public void onClick(View v) {
                DesktopPrefs.cycleGap(AaSetupActivity.this);
                refresh();
            }
        });

        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        StringBuilder sb = new StringBuilder();
        sb.append(check("ADB local :5555", ShellBridge.isReady() || tryAdb()));
        sb.append(check("Thu tiếng (MediaProjection)", CarAudio.hasProjection()));
        sb.append(check("Notification Listener", notifOk()));
        sb.append(check("Bỏ tối ưu pin", batteryOk()));
        sb.append(check("lockscreen.disabled (trong phiên)", true)).append(" — bật khi đang chiếu\n");
        sb.append(check("Shizuku (tuỳ chọn)", ShellAudio.shizukuPresent()));
        int lm = DesktopPrefs.layoutMode(this);
        sb.append("\nDesktop: ").append(DesktopLayout.LABELS[lm])
                .append("  split=").append(Math.round(DesktopPrefs.split(this) * 100))
                .append("%  gap=").append(DesktopPrefs.gapMode(this)).append('\n');
        sb.append("S25 dùng ADB bridge làm mặc định (như LuxCar khi chưa Shizuku).\n");
        sb.append("Sau reboot: cắm USB → adb tcpip 5555 một lần.\n");
        tv.setText(sb.toString());
    }

    private boolean tryAdb() {
        return ShellBridge.ensure(this);
    }

    private boolean notifOk() {
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        if (flat == null) return false;
        ComponentName cn = new ComponentName(this, com.phamlehoan.goviauto.service.AutoNotificationListener.class);
        return flat.contains(cn.flattenToString()) || flat.contains(getPackageName());
    }

    private boolean batteryOk() {
        if (Build.VERSION.SDK_INT < 23) return true;
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private static String check(String name, boolean ok) {
        return (ok ? "✓ " : "○ ") + name + "\n";
    }

    private void addBtn(LinearLayout root, String label, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setOnClickListener(click);
        root.addView(b);
    }
}
