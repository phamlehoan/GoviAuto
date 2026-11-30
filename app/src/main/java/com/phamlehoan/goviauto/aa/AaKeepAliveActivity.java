// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Màn HUD (hắt kính lái) trên điện thoại, mở mỗi khi phiên Android Auto chạy.
 *
 * <p>Vừa giữ máy thức (FLAG_KEEP_SCREEN_ON) để VirtualDisplay giữ được Maps/YouTube, vừa là màn HUD:
 * nền đen, nội dung LẬT NGANG (phản xạ qua kính lái), có thanh chỉnh độ sáng, và chừa góc dưới-phải
 * cho Google Maps thu nhỏ. Độ sáng mặc định là độ sáng hệ thống — không còn ép về 0.
 */
public class AaKeepAliveActivity extends Activity {
    private static final String PREFS = "jarvis_hud";
    private static final String K_BRIGHT = "bright";   // 0..100, -1 = theo hệ thống
    private static final String K_FLIP = "flip";
    private static volatile boolean wanted;

    private final Handler h = new Handler();
    private FrameLayout flipBox;
    private TextView clockV, dateV, speedV, unitV, nowV;
    private LocationManager lm;
    private LocationListener locListener;
    private final SimpleDateFormat fmtClock = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat fmtDate = new SimpleDateFormat("EEE, d MMM", Locale.getDefault());

    private AlertHudView alertV;
    private LinearLayout navBox;
    private android.widget.ImageView navIconV;
    private TextView navDistV, navRoadV;

    /** Cập nhật khối chỉ dẫn rẽ từ thông báo Maps; không có quyền / không dẫn đường thì ẩn. */
    private void refreshNav() {
        if (navBox == null) return;
        // Chỉ dẫn rẽ Google Maps từng đọc từ thông báo của Govi Auto — Govi Auto không đọc thông báo Maps, nên luôn ẩn.
        if (navBox.getVisibility() != View.GONE) navBox.setVisibility(View.GONE);
    }

    /** Cảnh báo Waze Mod giống hệt bong bóng màn xe AA: vẽ qua AlertBubbles.drawStatic. */
    private static final class AlertHudView extends View {
        private final AlertBubbles bubbles;
        private final android.graphics.Paint pt = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final float maxH;
        private int wantW, wantH;

        AlertHudView(Context c, int maxHeightPx) {
            super(c);
            bubbles = new AlertBubbles(c);
            maxH = maxHeightPx;
        }

        /** Gọi mỗi giây: đo lại, ẩn khi không có dữ liệu, vẽ lại. */
        void refresh() {
            float[] s = null;
            try { s = bubbles.drawStatic(null, pt, 0f, 0f, maxH); } catch (Throwable ignored) {}
            if (s == null) {
                if (getVisibility() != View.GONE) setVisibility(View.GONE);
                return;
            }
            int pad = (int) Math.ceil(maxH * 0.2f);   // chừa lề cho icon app nhô ra ngoài góc trên-trái của biển
            int w = (int) Math.ceil(s[0]) + pad + 2, hh = (int) Math.ceil(s[1]) + pad + 2;
            if (w != wantW || hh != wantH) {
                wantW = w;
                wantH = hh;
                requestLayout();
            }
            if (getVisibility() != View.VISIBLE) setVisibility(View.VISIBLE);
            invalidate();
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(Math.max(1, wantW), Math.max(1, wantH));
        }

        @Override
        protected void onDraw(android.graphics.Canvas cv) {
            float pad = (float) Math.ceil(maxH * 0.2f);
            try { bubbles.drawStatic(cv, pt, pad, pad, maxH); } catch (Throwable ignored) {}
        }
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            Date now = new Date();
            if (alertV != null) alertV.refresh();
            refreshNav();
            if (clockV != null) clockV.setText(fmtClock.format(now));
            if (dateV != null) dateV.setText(fmtDate.format(now));
            try {
                NowPlaying.Info np = NowPlaying.snapshot(AaKeepAliveActivity.this);
                if (nowV != null) nowV.setText(np.playing || np.artist.length() > 0 ? np.title : "");
            } catch (Throwable ignored) {}
            h.postDelayed(this, 1000L);
        }
    };

    /** HUD đang được yêu cầu bật (cho nút bật/tắt HUD trên dock). */
    public static boolean isWanted() {
        return wanted;
    }

    public static void ensure(Context ctx) {
        wanted = true;
        Intent i = new Intent(ctx, AaKeepAliveActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_NO_ANIMATION
                | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        try {
            ctx.startActivity(i);
        } catch (Throwable ignored) {
        }
        // Android 15/16 chặn mở màn hình từ nền (BAL_BLOCK) khi Remote không ở trước: nhờ cầu nối ADB mở thay.
        final Context app = ctx.getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!wanted) return;
                    if (com.phamlehoan.goviauto.adb.ShellBridge.isReady()
                            || com.phamlehoan.goviauto.adb.ShellBridge.ensure(app)) {
                        com.phamlehoan.goviauto.adb.ShellBridge.shell(
                                "am start --activity-single-top --activity-no-animation --activity-exclude-from-recents"
                                        + " -n " + app.getPackageName() + "/com.phamlehoan.goviauto.aa.AaKeepAliveActivity"
                                        + " >/dev/null 2>&1; echo ok", 6000);
                    }
                } catch (Throwable ignored) {
                }
            }
        }, "jarvis-aa-hud-start");
        t.setDaemon(true);
        t.start();
    }

    public static void dismiss(Context ctx) {
        wanted = false;
        Intent i = new Intent(ctx, AaKeepAliveActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_NO_ANIMATION
                | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        i.putExtra("finish", true);
        try {
            ctx.startActivity(i);
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyFlags();
        if (getIntent() != null && getIntent().getBooleanExtra("finish", false)) {
            finish();
            return;
        }
        if (!wanted) {
            finish();
            return;
        }
        // HUD hắt kính lái dùng màn ngang. (Android 8.0 cấm activity trong suốt khoá hướng nên bỏ qua ở đúng bản đó.)
        if (Build.VERSION.SDK_INT != Build.VERSION_CODES.O) {
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        }
        setContentView(buildUi());
        dismissKeyguard();
    }

    /** Hệ số co giãn HUD theo kích thước màn hình (cạnh ngắn 360dp = 1.0): màn lớn thì UI dãn ra tương ứng. */
    private float hs = 1f;

    private void computeScale() {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        float shortDp = Math.min(dm.widthPixels, dm.heightPixels) / dm.density;
        hs = Math.max(0.85f, Math.min(3f, shortDp / 360f));
    }

    private int dp(int v) {
        return (int) (v * hs * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView text(float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(sp * hs);
        t.setTextColor(color);
        t.setSingleLine(true);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        // --- Nội dung HUD (được lật ngang để phản xạ đúng chiều qua kính lái) ---
        flipBox = new FrameLayout(this);
        root.addView(flipBox, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setGravity(Gravity.TOP | Gravity.START);
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.START);
        ip.topMargin = dp(84);
        ip.leftMargin = dp(24);
        ip.rightMargin = dp(24);
        flipBox.addView(info, ip);

        clockV = text(64, 0xFF7CFFB2, true);
        dateV = text(16, 0xFF8FA69B, false);
        LinearLayout sp = new LinearLayout(this);
        sp.setOrientation(LinearLayout.HORIZONTAL);
        sp.setGravity(Gravity.BOTTOM);
        speedV = text(72, 0xFFFFFFFF, true);
        speedV.setText("--");
        unitV = text(18, 0xFF8FA69B, false);
        unitV.setText("km/h");
        // Chừa chỗ cho tốc độ tới 3 chữ số (888) để bộ biển cảnh báo bên phải không bị đè khi tốc độ tăng.
        speedV.setMinWidth((int) Math.ceil(speedV.getPaint().measureText("888")));
        // Số tốc độ ở trên, "km/h" xuống hàng ngay dưới (sát số, không bị đẩy xa khi tốc độ ít chữ số).
        LinearLayout speedBox = new LinearLayout(this);
        speedBox.setOrientation(LinearLayout.VERTICAL);
        speedBox.addView(speedV);
        speedBox.addView(unitV);
        sp.addView(speedBox);
        // Cảnh báo Waze Mod (giống bong bóng màn xe AA): nằm cùng hàng, bên phải khối tốc độ, không đè số.
        alertV = new AlertHudView(this, dp(92));
        alertV.setVisibility(View.GONE);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-2, -2);
        ap.leftMargin = dp(28);
        sp.addView(alertV, ap);
        nowV = text(16, 0xFFFFB58A, false);
        info.addView(clockV);
        info.addView(dateV);
        info.addView(nowV);
        // Hàng tốc độ + cảnh báo nằm ĐÁY màn hình (đồng hồ và độ sáng giữ ở trên), chừa ô Maps thu nhỏ bên phải.
        FrameLayout.LayoutParams spp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        spp.leftMargin = dp(24);
        spp.bottomMargin = dp(16);
        flipBox.addView(sp, spp);

        // Góc dưới-phải: icon chỉ dẫn rẽ đọc từ thông báo Google Maps (sau khi lật sẽ nằm góc dưới-trái trên kính).
        // Chưa cấp quyền đọc thông báo / hết dẫn đường → ẩn hẳn.
        navBox = new LinearLayout(this);
        navBox.setOrientation(LinearLayout.VERTICAL);
        navBox.setGravity(Gravity.CENTER_HORIZONTAL);
        navBox.setVisibility(View.GONE);
        navIconV = new android.widget.ImageView(this);
        navIconV.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        navBox.addView(navIconV, new LinearLayout.LayoutParams(dp(120), dp(120)));
        navDistV = text(30, 0xFFFFFFFF, true);
        navDistV.setGravity(Gravity.CENTER);
        navBox.addView(navDistV, new LinearLayout.LayoutParams(-2, -2));
        navRoadV = text(16, 0xFF8FA69B, false);
        navRoadV.setSingleLine(false);
        navRoadV.setMaxLines(2);
        navRoadV.setEllipsize(android.text.TextUtils.TruncateAt.END);
        navRoadV.setGravity(Gravity.CENTER);
        navBox.addView(navRoadV, new LinearLayout.LayoutParams(dp(190), -2));
        FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        mp.rightMargin = dp(16);
        mp.bottomMargin = dp(16);
        flipBox.addView(navBox, mp);

        // --- Thanh điều khiển (không lật) ---
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x66202028);
        bg.setCornerRadius(dp(22));
        bar.setBackground(bg);
        bar.setPadding(dp(14), dp(6), dp(10), dp(6));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        bp.topMargin = dp(36);
        bp.leftMargin = dp(16);
        bp.rightMargin = dp(16);
        root.addView(bar, bp);

        TextView lab = text(13, 0xFFB8BEC8, false);
        lab.setText("Độ sáng");
        bar.addView(lab);
        SeekBar sb = new SeekBar(this);
        sb.setMax(100);
        sb.setProgress(brightPref());
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, -2, 1f);
        sl.leftMargin = dp(10);
        sl.rightMargin = dp(10);
        bar.addView(sb, sl);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (!user) return;
                prefs().edit().putInt(K_BRIGHT, Math.max(2, p)).apply();
                applyBrightness();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {}

            @Override
            public void onStopTrackingTouch(SeekBar s) {}
        });
        final TextView flip = text(13, 0xFFFFFFFF, true);
        flip.setPadding(dp(12), dp(6), dp(12), dp(6));
        GradientDrawable fb = new GradientDrawable();
        fb.setColor(0xFF2A7F62);
        fb.setCornerRadius(dp(16));
        flip.setBackground(fb);
        flip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs().edit().putBoolean(K_FLIP, !prefs().getBoolean(K_FLIP, true)).apply();
                applyFlip(flip);
            }
        });
        bar.addView(flip);
        applyFlip(flip);
        applyBrightness();
        return root;
    }

    private void applyFlip(TextView btn) {
        boolean f = prefs().getBoolean(K_FLIP, true);
        if (flipBox != null) flipBox.setScaleX(f ? -1f : 1f);
        btn.setText(f ? "Lật: Bật" : "Lật: Tắt");
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private int brightPref() {
        int v = prefs().getInt(K_BRIGHT, -1);
        if (v >= 0) return v;
        try {
            return Math.round(android.provider.Settings.System.getInt(getContentResolver(),
                    android.provider.Settings.System.SCREEN_BRIGHTNESS) * 100f / 255f);
        } catch (Throwable t) {
            return 60;
        }
    }

    private void applyBrightness() {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        int v = prefs().getInt(K_BRIGHT, -1);
        lp.screenBrightness = v < 0 ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE : Math.max(0.02f, v / 100f);
        getWindow().setAttributes(lp);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.getBooleanExtra("finish", false)) {
            wanted = false;
            finish();
            return;
        }
        applyFlags();
        dismissKeyguard();
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyFlags();
        dismissKeyguard();
        if (!wanted) {
            finish();
            return;
        }
        h.removeCallbacks(tick);
        h.post(tick);
        startSpeed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(tick);
        stopSpeed();
    }

    private void startSpeed() {
        try {
            if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
            lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            if (lm == null) return;
            locListener = new LocationListener() {
                @Override
                public void onLocationChanged(Location l) {
                    if (speedV != null && l != null) {
                        speedV.setText(String.valueOf(Math.round(l.getSpeed() * 3.6f)));
                    }
                }

                @Override
                public void onStatusChanged(String p, int s, Bundle e) {}

                @Override
                public void onProviderEnabled(String p) {}

                @Override
                public void onProviderDisabled(String p) {}
            };
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, locListener);
        } catch (Throwable ignored) {}
    }

    private void stopSpeed() {
        try {
            if (lm != null && locListener != null) lm.removeUpdates(locListener);
        } catch (Throwable ignored) {}
        locListener = null;
    }

    private void dismissKeyguard() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
                if (km != null && km.isKeyguardLocked()) {
                    km.requestDismissKeyguard(this, null);
                }
            }
        } catch (Throwable ignored) {}
    }

    private void applyFlags() {
        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                        | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
                        | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        applyBrightness();
    }

    @Override
    public void onBackPressed() {
        // Chỉ đóng khi hết phiên AA.
    }
}
