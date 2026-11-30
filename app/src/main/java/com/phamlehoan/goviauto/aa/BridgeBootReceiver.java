// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.util.Log;

import com.phamlehoan.goviauto.adb.ShellBridge;

/**
 * LuxCar BridgeBoot/Wifi: khi có Wi-Fi thường sau reboot, thử nối lại ADB :5555
 * và persist stayon (S25 vẫn cần tcpip 5555 một lần nếu adbd tắt).
 */
public class BridgeBootReceiver extends BroadcastReceiver {
    private static final String TAG = "JarvisAA";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String a = intent.getAction();
        if (a == null) return;
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a)
                && !ConnectivityManager.CONNECTIVITY_ACTION.equals(a)
                && !"android.net.wifi.STATE_CHANGE".equals(a)) {
            return;
        }
        final Context app = context.getApplicationContext();
        if (!hasIp(app)) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(2500);
                    if (ShellBridge.ensure(app)) {
                        ShellBridge.tryPersistTcp(app);
                        Log.i(TAG, "BridgeBoot: ADB OK sau " + a);
                        AaLog.line(app, "cầu nối ADB tự nối lại sau mạng/boot");
                    } else {
                        Log.i(TAG, "BridgeBoot: chưa có :5555 — cần adb tcpip 5555");
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "BridgeBoot", t);
                }
            }
        }, "jarvis-aa-bridge-boot").start();
    }

    @SuppressWarnings("deprecation")
    private static boolean hasIp(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            NetworkInfo ni = cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected();
        } catch (Throwable t) {
            return false;
        }
    }
}
