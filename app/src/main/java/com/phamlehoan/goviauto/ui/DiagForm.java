// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.os.Build;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.phamlehoan.goviauto.util.DiagReport;

/** Popup "Gửi log": tên xe, tên điện thoại, liên hệ, mô tả (bắt buộc) và lời nhắn; gửi lên Firestore. */
public final class DiagForm {
    private DiagForm() {}

    private static int dp(Activity a, int v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }

    private static EditText field(Activity act, LinearLayout parent, String hint, boolean multi) {
        EditText e = new EditText(act);
        e.setHint(hint);
        if (multi) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            e.setMinLines(3);
            e.setGravity(Gravity.TOP);
        } else {
            e.setInputType(InputType.TYPE_CLASS_TEXT);
            e.setSingleLine(true);
        }
        parent.addView(e, new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    public static void show(final Activity act, final Runnable onSent) {
        LinearLayout form = new LinearLayout(act);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(act, 20), dp(act, 12), dp(act, 20), dp(act, 4));

        TextView logInfo = new TextView(act);
        logInfo.setText("Log hệ thống: " + DiagReport.lineCount() + " dòng sẽ được đính kèm");
        logInfo.setTextColor(Color.parseColor("#9AA3B2"));
        logInfo.setTextSize(13);
        logInfo.setPadding(0, 0, 0, dp(act, 6));
        form.addView(logInfo);

        final EditText car = field(act, form, "Tên xe (*)", false);
        final EditText phone = field(act, form, "Tên điện thoại (*)", false);
        phone.setText(Build.MANUFACTURER + " " + Build.MODEL);
        final EditText contact = field(act, form, "Số điện thoại / Link Facebook (*)", false);
        final EditText desc = field(act, form, "Mô tả lỗi (*)", true);
        final EditText msg = field(act, form, "Lời nhắn đến tác giả", true);

        ScrollView sv = new ScrollView(act);
        sv.addView(form);

        final AlertDialog d = new AlertDialog.Builder(act)
                .setTitle("Gửi log")
                .setView(sv)
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Gửi", null)
                .create();
        d.show();
        d.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String c = car.getText().toString().trim();
                final String p = phone.getText().toString().trim();
                final String ct = contact.getText().toString().trim();
                final String ds = desc.getText().toString().trim();
                if (c.length() == 0 || p.length() == 0 || ct.length() == 0 || ds.length() == 0) {
                    Toast.makeText(act, "Vui lòng nhập đủ các mục có dấu (*)", Toast.LENGTH_SHORT).show();
                    return;
                }
                final Button send = d.getButton(DialogInterface.BUTTON_POSITIVE);
                send.setEnabled(false);
                send.setText("Đang gửi…");
                DiagReport.send(c, p, ct, ds, msg.getText().toString().trim(), new DiagReport.Result() {
                    @Override public void done(boolean ok, String error) {
                        if (ok) {
                            Toast.makeText(act, "Đã gửi, cảm ơn bạn!", Toast.LENGTH_LONG).show();
                            d.dismiss();
                            if (onSent != null) onSent.run();
                        } else {
                            send.setEnabled(true);
                            send.setText("Gửi");
                            Toast.makeText(act, "Gửi chưa được: " + error, Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
    }
}
