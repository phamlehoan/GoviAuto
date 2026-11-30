// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.util;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.Log;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.util.EnumMap;
import java.util.Map;

/**
 * Hộp thoại "Ủng hộ tác giả": thông tin chuyển khoản MB Bank + thẻ VietQR vẽ bằng Canvas (không dùng ảnh dựng sẵn).
 * Payload VietQR tĩnh, KHÔNG có số tiền: người chuyển tự nhập.
 */
public final class DonateDialog {
    private static final String TAG = "DonateDialog";
    private static final String ACCOUNT_NAME = "PHAM LE HOAN";
    private static final String ACCOUNT_NO = "070365689999";
    private static final String TRANSFER_NOTE = "Govi Auto";
    private static final String VIETQR_PAYLOAD =
            "00020101021138560010A0000007270126000697042201120703656899990208QRIBFTTA53037045802VN6304bd32";

    private DonateDialog() {}

    public static void show(final Activity act) {
        final float dp = act.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding((int) (20 * dp), (int) (8 * dp), (int) (20 * dp), (int) (8 * dp));

        TextView info = new TextView(act);
        info.setText("Cảm ơn bạn đã ủng hộ Govi Auto!\n\n"
                + "Ngân hàng: MB Bank\n"
                + "Số tài khoản: " + ACCOUNT_NO + "\n"
                + "Chủ tài khoản: " + ACCOUNT_NAME + "\n"
                + "Nội dung: " + TRANSFER_NOTE);
        info.setTextSize(14);
        info.setPadding(0, 0, 0, (int) (12 * dp));
        box.addView(info);

        Bitmap card = drawCard((int) (480 * dp / 2f));
        if (card != null) {
            ImageView iv = new ImageView(act);
            iv.setImageBitmap(card);
            iv.setAdjustViewBounds(true);
            box.addView(iv, new LinearLayout.LayoutParams((int) (230 * dp), (int) (230 * dp * 720f / 530f)));
        }

        android.widget.ScrollView sv = new android.widget.ScrollView(act);
        sv.addView(box);
        new AlertDialog.Builder(act)
                .setTitle("Ủng hộ tác giả")
                .setView(sv)
                .setPositiveButton("Sao chép số tài khoản", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(ClipData.newPlainText("STK", ACCOUNT_NO));
                            Toast.makeText(act, "Đã sao chép " + ACCOUNT_NO, Toast.LENGTH_SHORT).show();
                        } catch (Throwable ignored) {
                        }
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    /** Vẽ thẻ VietQR (tên + số tài khoản, QR đỏ, chân thẻ), tỉ lệ 530:720. */
    private static Bitmap drawCard(int widthPx) {
        try {
            int w = Math.max(360, widthPx);
            int h = Math.round(w * 720f / 530f);
            QRCodeWriter writer = new QRCodeWriter();
            Map<EncodeHintType, Object> hints = new EnumMap<EncodeHintType, Object>(EncodeHintType.class);
            hints.put(EncodeHintType.MARGIN, 0);
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            BitMatrix m = writer.encode(VIETQR_PAYLOAD, BarcodeFormat.QR_CODE, 1, 1, hints);
            int n = m.getWidth();

            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(bmp);
            cv.scale(w / 530f, w / 530f);   // toạ độ thiết kế 530 x 720
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            RectF card = new RectF(0, 0, 530, 720);
            p.setColor(0xFFFDFDFE);
            cv.drawRoundRect(card, 28, 28, p);

            cv.save();
            Path clip = new Path();
            clip.addRoundRect(card, 28, 28, Path.Direction.CW);
            cv.clipPath(clip);
            p.setColor(0xFFEEF2FA);
            cv.drawRect(0, 0, 530, 122, p);
            cv.restore();
            drawStar(cv, p, 52, 62, 30, 0xFFE5334E);
            p.setTypeface(Typeface.DEFAULT);
            p.setColor(0xFF2A35C9);
            p.setTextSize(25);
            cv.drawText(ACCOUNT_NAME, 94, 56, p);
            p.setColor(0xFF2B3350);
            p.setTextSize(37);
            cv.drawText(ACCOUNT_NO, 94, 104, p);

            p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC));
            p.setColor(0xFFD62334);
            p.setTextSize(46);
            cv.drawText("V", 48, 188, p);
            float vw = p.measureText("V");
            p.setColor(0xFF1E2A5C);
            p.setTextSize(34);
            cv.drawText("IETQR", 48 + vw, 188, p);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setColor(0xFF1F2FD0);
            p.setTextSize(50);
            p.setTextAlign(Paint.Align.RIGHT);
            cv.drawText("MB", 482, 188, p);
            float mbw = p.measureText("MB");
            p.setTextAlign(Paint.Align.LEFT);
            drawStar(cv, p, 482 - mbw - 28, 172, 24, 0xFFE5334E);

            float qx = 48, qy = 214, qs = 434;
            float cell = qs / n;
            p.setColor(0xFFC80000);
            for (int y = 0; y < n; y++) {
                for (int x = 0; x < n; x++) {
                    if (m.get(x, y)) {
                        cv.drawRect(qx + x * cell, qy + y * cell,
                                qx + (x + 1) * cell + 0.4f, qy + (y + 1) * cell + 0.4f, p);
                    }
                }
            }

            p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC));
            p.setTextSize(19);
            p.setColor(0xFFD62334);
            cv.drawText("V", 44, 690, p);
            float v2 = p.measureText("V");
            p.setColor(0xFF1E2A5C);
            cv.drawText("IETQR", 44 + v2, 690, p);
            p.setTextSize(15);
            cv.drawText("Pay", 44 + v2 + p.measureText("IETQR") * 1.35f, 690, p);
            p.setTextSize(19);
            p.setColor(0xFFD62334);
            cv.drawText("V", 200, 690, p);
            p.setColor(0xFF1E2A5C);
            cv.drawText("IETQR", 200 + v2, 690, p);
            p.setTextSize(13);
            cv.drawText("Global", 200 + v2 + p.measureText("IETQR") * 1.9f, 690, p);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(24);
            p.setColor(0xFF2A3560);
            p.setTextAlign(Paint.Align.RIGHT);
            cv.drawText("napas ", 442, 690, p);
            p.setTextAlign(Paint.Align.LEFT);
            p.setColor(0xFF8DBB2C);
            cv.drawText("247", 442, 690, p);

            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            p.setColor(0xFFE2E7F0);
            cv.drawRoundRect(new RectF(0.75f, 0.75f, 529.25f, 719.25f), 28, 28, p);
            return bmp;
        } catch (Exception e) {
            Log.e(TAG, "vẽ VietQR: " + e.getMessage());
            return null;
        }
    }

    /** Biểu tượng hình sao 6 cánh vẽ bằng các nét bo tròn giao nhau. */
    private static void drawStar(Canvas cv, Paint p, float cx, float cy, float r, int color) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(r * 0.30f);
        p.setColor(color);
        for (int i = 0; i < 3; i++) {
            double a = Math.toRadians(i * 60 + 15);
            float dx = (float) Math.cos(a) * r * 0.82f, dy = (float) Math.sin(a) * r * 0.82f;
            cv.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
    }
}
