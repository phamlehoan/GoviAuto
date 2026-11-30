// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;

import java.util.List;

/**
 * Lớp phủ điều khiển của từng ô trên màn xe: nút (danh sách app / quay lại / chỉ một ô) ở góc trên-trái,
 * phóng to ở góc dưới-phải, nút đổi chỗ ở khe giữa hai ô, kéo-thả đổi chỗ ô, danh sách app trong ô.
 * Tự ẩn sau ~4 s không chạm. Lớp này chỉ giữ trạng thái và vẽ; CarDesktop quyết định hành động.
 */
final class TileOverlay {
    static final int H_NONE = 0, H_APPS = 1, H_BACK = 2, H_STAR = 3, H_ZOOM_OUT = 4, H_ZOOM_IN = 5, H_HANDLE = 6;
    static final int PICK_NONE = -1, PICK_CLOSE = -2;
    static final int ZOOM_MIN = 50, ZOOM_MAX = 200, ZOOM_STEP = 10;

    private static final long SHOW_MS = 3500L;
    private static final long FADE_MS = 700L;
    private static final float BTN = 44f;
    private static final float GAP = 10f;
    private static final float MARGIN = 10f;
    private static final float SWAP_R = 28f;
    private static final int ORANGE = 0xFFFF6A2A;
    private static final int INK = 0xFFF5F5F7;
    private static final int MUTED = 0xFF9A9AA2;

    private final Context app;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private final float[] tmp = new float[2];
    private final int[] zoom = new int[4];

    private long activeAt;
    private long seamAt;
    private boolean tileVisAtDown;
    private boolean seamVisAtDown;

    private boolean dragging;
    private int dragFrom = -1;
    private float dragX;
    private float dragY;

    private int pickPane = -1;
    private int pickScroll;
    private boolean pickMoved;

    private String lastSig = "";

    TileOverlay(Context context) {
        app = context.getApplicationContext();
        for (int i = 0; i < zoom.length; i++) zoom[i] = clampZoom(TileMemory.zoom(app, i));
    }

    private static int clampZoom(int v) {
        if (v < ZOOM_MIN) return ZOOM_MIN;
        if (v > ZOOM_MAX) return ZOOM_MAX;
        return v;
    }

    private static int argb(float a, int rgb) {
        int al = Math.max(0, Math.min(255, (int) (a * 255f)));
        return (al << 24) | (rgb & 0xFFFFFF);
    }

    // ----- thời gian hiện/ẩn -----

    void onDown() {
        tileVisAtDown = alpha(false) > 0.3f;
        seamVisAtDown = seamAlpha(false) > 0.3f;
    }

    /** Ẩn riêng nút/khung của ô (khi người dùng chạm vào nội dung app). */
    void hideTile() {
        activeAt = 0;
    }

    void poke() {
        activeAt = SystemClock.uptimeMillis();
    }

    void pokeSeam() {
        seamAt = SystemClock.uptimeMillis();
    }

    /** Ẩn ngay (sau khi thả kéo seam / kéo ô). */
    void hide() {
        activeAt = 0;
        seamAt = 0;
    }

    boolean tileVisibleAtDown() {
        return tileVisAtDown;
    }

    boolean seamVisibleAtDown() {
        return seamVisAtDown;
    }

    private static float fade(long since, boolean force) {
        if (force) return 1f;
        if (since == 0) return 0f;
        long dt = SystemClock.uptimeMillis() - since;
        if (dt < SHOW_MS) return 1f;
        if (dt >= SHOW_MS + FADE_MS) return 0f;
        return 1f - (dt - SHOW_MS) / (float) FADE_MS;
    }

    float alpha(boolean force) {
        return fade(activeAt, force || dragging);
    }

    float seamAlpha(boolean force) {
        return fade(seamAt, force);
    }

    // ----- zoom -----

    int zoom(int pane) {
        return pane < 0 || pane >= zoom.length ? 100 : zoom[pane];
    }

    int stepZoom(int pane, int dir) {
        if (pane < 0 || pane >= zoom.length) return 100;
        zoom[pane] = clampZoom(zoom[pane] + dir * ZOOM_STEP);
        TileMemory.saveZoom(app, pane, zoom[pane]);
        return zoom[pane];
    }

    void resetZoom(int pane) {
        if (pane < 0 || pane >= zoom.length) return;
        zoom[pane] = 100;
        TileMemory.saveZoom(app, pane, 100);
    }

    void swapZoom(int a, int b) {
        int t = zoom[a];
        zoom[a] = zoom[b];
        zoom[b] = t;
        TileMemory.saveZoom(app, a, zoom[a]);
        TileMemory.saveZoom(app, b, zoom[b]);
    }

    // ----- nhớ ô -----

    void persist(String[] pkg, String[] name) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pkg.length; i++) {
            if (AppStage.MIRROR.equals(pkg[i])) return;   // chế độ phản chiếu: không ghi đè app đã nhớ
            sb.append(pkg[i] == null ? "" : pkg[i]).append('|')
                    .append(name[i] == null ? "" : name[i]).append(';');
        }
        String sig = sb.toString();
        if (sig.equals(lastSig)) return;
        lastSig = sig;
        TileMemory.save(app, pkg, name);
    }

    // ----- nút trong ô -----

    private void btnCenter(RectF r, int i, float[] o) {
        o[0] = r.left + MARGIN + BTN / 2f + i * (BTN + GAP);
        o[1] = r.top + MARGIN + BTN / 2f;
    }

    /** Tay nắm kéo đổi chỗ ô: viên thuốc 3 chấm ở giữa mép trên. */
    private void handleRect(RectF r, RectF out) {
        out.set(r.centerX() - 44f, r.top + 8f, r.centerX() + 44f, r.top + 8f + 32f);
    }

    private void zoomRect(RectF r, RectF out) {
        float w = BTN * 2 + 70f;
        out.set(r.right - MARGIN - w, r.bottom - MARGIN - BTN, r.right - MARGIN, r.bottom - MARGIN);
    }

    int hit(RectF r, float x, float y, boolean zoomOn) {
        for (int i = 0; i < 3; i++) {
            btnCenter(r, i, tmp);
            if (Math.abs(x - tmp[0]) <= BTN / 2f + 5 && Math.abs(y - tmp[1]) <= BTN / 2f + 5) {
                return H_APPS + i;
            }
        }
        RectF hr = new RectF();
        handleRect(r, hr);
        if (x >= hr.left - 6 && x <= hr.right + 6 && y >= hr.top - 6 && y <= hr.bottom + 10) return H_HANDLE;
        if (zoomOn) {
            RectF z = new RectF();
            zoomRect(r, z);
            if (y >= z.top - 5 && y <= z.bottom + 5) {
                if (x >= z.left - 5 && x <= z.left + BTN + 6) return H_ZOOM_OUT;
                if (x >= z.right - BTN - 6 && x <= z.right + 5) return H_ZOOM_IN;
            }
        }
        return H_NONE;
    }

    /** Vùng bấm giữ để kéo ô: dải nút ở góc trên-trái. */
    boolean inGrab(RectF r, float x, float y) {
        float w = MARGIN * 2 + BTN * 3 + GAP * 2;
        return x >= r.left && x <= r.left + w && y >= r.top && y <= r.top + MARGIN * 2 + BTN;
    }

    void drawTile(Canvas c, RectF r, int pct, boolean zoomOn) {
        float a = alpha(false);
        if (a <= 0f) return;
        for (int i = 0; i < 3; i++) {
            btnCenter(r, i, tmp);
            disc(c, tmp[0], tmp[1], BTN / 2f, a);
            switch (i) {
                case 0:
                    iconApps(c, tmp[0], tmp[1], a);
                    break;
                case 1:
                    iconBack(c, tmp[0], tmp[1], a);
                    break;
                default:
                    iconStarFrame(c, tmp[0], tmp[1], a);
                    break;
            }
        }
        RectF hr = new RectF();
        handleRect(r, hr);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(argb(0.50f * a, 0x101014));
        c.drawRoundRect(hr, 16, 16, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.4f);
        paint.setColor(argb(0.25f * a, 0xFFFFFF));
        c.drawRoundRect(hr, 16, 16, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(argb(a, INK));
        for (int k = -1; k <= 1; k++) c.drawCircle(hr.centerX() + k * 16f, hr.centerY(), 3.4f, paint);
        if (zoomOn) {
            RectF z = new RectF();
            zoomRect(r, z);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(argb(0.50f * a, 0x101014));
            c.drawRoundRect(z, BTN / 2f, BTN / 2f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.4f);
            paint.setColor(argb(0.25f * a, 0xFFFFFF));
            c.drawRoundRect(z, BTN / 2f, BTN / 2f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(argb(a, INK));
            float my = z.centerY();
            float mx = z.left + BTN / 2f;
            c.drawLine(mx - 8, my, mx + 8, my, paint);
            float px = z.right - BTN / 2f;
            c.drawLine(px - 8, my, px + 8, my, paint);
            c.drawLine(px, my - 8, px, my + 8, paint);
            paint.setStrokeCap(Paint.Cap.BUTT);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(20);
            paint.setFakeBoldText(true);
            paint.setColor(argb(a, INK));
            c.drawText(pct + "%", z.centerX(), my + 7, paint);
            paint.setFakeBoldText(false);
            paint.setTextAlign(Paint.Align.LEFT);
        }
    }

    private void disc(Canvas c, float cx, float cy, float rad, float a) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(argb(0.50f * a, 0x101014));
        c.drawCircle(cx, cy, rad, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.4f);
        paint.setColor(argb(0.25f * a, 0xFFFFFF));
        c.drawCircle(cx, cy, rad, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void iconApps(Canvas c, float cx, float cy, float a) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(argb(a, INK));
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) c.drawCircle(cx + i * 8f, cy + j * 8f, 2.6f, paint);
        }
    }

    private void iconBack(Canvas c, float cx, float cy, float a) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3.6f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(argb(a, INK));
        path.reset();
        path.moveTo(cx + 4, cy - 10);
        path.lineTo(cx - 6, cy);
        path.lineTo(cx + 4, cy + 10);
        c.drawPath(path, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStrokeJoin(Paint.Join.MITER);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Khung vuông bo góc, ngôi sao nằm giữa. */
    private void iconStarFrame(Canvas c, float cx, float cy, float a) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.4f);
        paint.setColor(argb(a, INK));
        rect.set(cx - 12, cy - 12, cx + 12, cy + 12);
        c.drawRoundRect(rect, 6, 6, paint);
        paint.setStyle(Paint.Style.FILL);
        path.reset();
        for (int i = 0; i < 10; i++) {
            double ang = Math.toRadians(-90 + 36 * i);
            float rad = (i % 2 == 0) ? 7.5f : 3.4f;
            float px = cx + (float) Math.cos(ang) * rad;
            float py = cy + (float) Math.sin(ang) * rad + 0.5f;
            if (i == 0) path.moveTo(px, py);
            else path.lineTo(px, py);
        }
        path.close();
        c.drawPath(path, paint);
    }

    // ----- khe giữa hai ô -----

    boolean hitSwap(float cx, float cy, float x, float y) {
        return Math.abs(x - cx) <= SWAP_R + 6 && Math.abs(y - cy) <= SWAP_R + 6;
    }

    /**
     * Vạch kéo + nút đổi chỗ.
     * @param sideBySide true nếu hai ô nằm cạnh nhau (khe là đường dọc): biểu tượng mũi tên ngang
     */
    void drawSeam(Canvas c, boolean sideBySide, float cx, float cy, float a) {
        if (a <= 0f) return;
        // vạch kéo cỡ ô: nằm lệch khỏi nút đổi chỗ
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(argb(a, ORANGE));
        if (sideBySide) c.drawRoundRect(cx - 3, cy - 110, cx + 3, cy - 44, 4, 4, paint);
        else c.drawRoundRect(cx - 110, cy - 3, cx - 44, cy + 3, 4, 4, paint);
        if (sideBySide) c.drawRoundRect(cx - 3, cy + 44, cx + 3, cy + 110, 4, 4, paint);
        else c.drawRoundRect(cx + 44, cy - 3, cx + 110, cy + 3, 4, 4, paint);
        // nút đổi chỗ
        paint.setColor(argb(0.85f * a, 0x101014));
        c.drawCircle(cx, cy, SWAP_R, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(argb(a, ORANGE));
        c.drawCircle(cx, cy, SWAP_R, paint);
        paint.setStrokeWidth(3f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(argb(a, INK));
        float r = 11f;
        if (sideBySide) {
            c.drawLine(cx - r, cy - 5, cx + r, cy - 5, paint);
            c.drawLine(cx + r, cy - 5, cx + r - 5, cy - 10, paint);
            c.drawLine(cx + r, cy + 5, cx - r, cy + 5, paint);
            c.drawLine(cx - r, cy + 5, cx - r + 5, cy + 10, paint);
        } else {
            c.drawLine(cx - 5, cy - r, cx - 5, cy + r, paint);
            c.drawLine(cx - 5, cy + r, cx - 10, cy + r - 5, paint);
            c.drawLine(cx + 5, cy + r, cx + 5, cy - r, paint);
            c.drawLine(cx + 5, cy - r, cx + 10, cy - r + 5, paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    // ----- nút lớn giữa màn khi chưa mở app nào -----

    boolean hitCenter(float cx, float cy, float x, float y) {
        float dx = x - cx;
        float dy = y - cy;
        return dx * dx + dy * dy <= 80f * 80f;
    }

    void drawCenterButton(Canvas c, float cx, float cy) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(argb(0.95f, 0xFF6A2A));
        c.drawCircle(cx, cy, 64f, paint);
        paint.setColor(0xFF1A0E08);
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) c.drawCircle(cx + i * 20f, cy + j * 20f, 6.5f, paint);
        }
        paint.setColor(INK);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(22);
        c.drawText("Mở danh sách ứng dụng", cx, cy + 104f, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    // ----- kéo-thả đổi chỗ ô -----

    boolean dragging() {
        return dragging;
    }

    int dragFrom() {
        return dragFrom;
    }

    float dragX() {
        return dragX;
    }

    float dragY() {
        return dragY;
    }

    void startDrag(int from, float x, float y) {
        dragging = true;
        dragFrom = from;
        dragX = x;
        dragY = y;
    }

    void dragMove(float x, float y) {
        dragX = x;
        dragY = y;
    }

    void endDrag() {
        dragging = false;
        dragFrom = -1;
    }

    /** Làm tối ô nguồn, sáng ô đích và vẽ ô "nhấc lên" theo ngón tay. */
    void drawDrag(Canvas c, RectF from, RectF target, String label) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(argb(0.45f, 0x000000));
        c.drawRoundRect(from, 18, 18, paint);
        if (target != null) {
            paint.setColor(argb(0.25f, 0xFF6A2A));
            c.drawRoundRect(target, 18, 18, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(5f);
            paint.setColor(ORANGE);
            c.drawRoundRect(target, 18, 18, paint);
        }
        float gw = Math.min(260f, from.width() * 0.6f);
        float gh = Math.min(160f, from.height() * 0.6f);
        rect.set(dragX - gw / 2f, dragY - gh / 2f, dragX + gw / 2f, dragY + gh / 2f);
        for (int i = 4; i >= 1; i--) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(argb(0.07f, 0x000000));
            c.drawRoundRect(rect.left - i * 3, rect.top - i * 3 + 6, rect.right + i * 3,
                    rect.bottom + i * 3 + 6, 22, 22, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(argb(0.88f, 0x26262E));
        c.drawRoundRect(rect, 18, 18, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3f);
        paint.setColor(ORANGE);
        c.drawRoundRect(rect, 18, 18, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(INK);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(22);
        String t = label == null || label.length() == 0 ? "Ô trống" : label;
        if (t.length() > 18) t = t.substring(0, 17) + "…";
        c.drawText(t, rect.centerX(), rect.centerY() + 8, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    // ----- danh sách app trong ô -----

    boolean pickerOpen() {
        return pickPane >= 0;
    }

    int pickerPane() {
        return pickPane;
    }

    void openPicker(int pane) {
        pickPane = pane;
        pickScroll = 0;
        pickMoved = false;
    }

    void closePicker() {
        pickPane = -1;
        pickScroll = 0;
        pickMoved = false;
    }

    boolean pickerMoved() {
        return pickMoved;
    }

    void pickerResetMoved() {
        pickMoved = false;
    }

    void pickerMarkMoved() {
        pickMoved = true;
    }

    static final int PICK_SEARCH = -3;
    private static final float PICK_TITLE = 48f;
    private static final float PICK_HEAD = 96f;
    private static final float PICK_CELL_H = 100f;

    private static int pickCols(RectF r) {
        return Math.max(2, (int) (r.width() / 100f));
    }

    void pickerScroll(float dy, RectF r, int n) {
        int cols = pickCols(r);
        int rows = (n + cols - 1) / cols;
        float max = Math.max(0f, rows * PICK_CELL_H + 8f - (r.height() - PICK_HEAD));
        pickScroll += (int) dy;
        if (pickScroll > max) pickScroll = (int) max;
        if (pickScroll < 0) pickScroll = 0;
    }

    /** @return chỉ số app, {@link #PICK_CLOSE} nếu bấm nút đóng, {@link #PICK_NONE} nếu không trúng gì. */
    int pickerHit(RectF r, float x, float y, int n) {
        if (!r.contains(x, y)) return PICK_NONE;
        if (y < r.top + PICK_TITLE) {
            return x > r.right - 64f ? PICK_CLOSE : PICK_NONE;
        }
        if (y < r.top + PICK_HEAD) return PICK_SEARCH;
        int cols = pickCols(r);
        float cellW = r.width() / cols;
        int col = (int) ((x - r.left) / cellW);
        int row = (int) ((y - r.top - PICK_HEAD + pickScroll) / PICK_CELL_H);
        int idx = row * cols + col;
        if (col < 0 || col >= cols || row < 0 || idx >= n) return PICK_NONE;
        return idx;
    }

    void drawPicker(Canvas c, RectF r, String title, String query, boolean kbOpen,
            List<String> labels, List<Bitmap> icons) {
        c.save();
        path.reset();
        path.addRoundRect(r, 18, 18, Path.Direction.CW);
        c.clipPath(path);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF2101012);
        c.drawRect(r, paint);
        int cols = pickCols(r);
        float cellW = r.width() / cols;
        float top = r.top + PICK_HEAD;
        c.save();
        c.clipRect(r.left, top, r.right, r.bottom);
        int n = labels.size();
        paint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < n; i++) {
            int col = i % cols;
            int row = i / cols;
            float x = r.left + col * cellW;
            float y = top + row * PICK_CELL_H - pickScroll;
            if (y > r.bottom || y + PICK_CELL_H < top) continue;
            rect.set(x + cellW / 2f - 24, y + 8, x + cellW / 2f + 24, y + 56);
            Bitmap ic = icons.get(i);
            String lb = labels.get(i);
            if (ic != null) {
                c.drawBitmap(ic, null, rect, paint);
            } else {
                paint.setColor(0xFF2A2A32);
                c.drawRoundRect(rect, 12, 12, paint);
                paint.setColor(INK);
                paint.setTextSize(22);
                c.drawText(lb.length() > 0 ? lb.substring(0, 1) : "?", rect.centerX(), rect.centerY() + 8, paint);
            }
            paint.setColor(INK);
            paint.setTextSize(14);
            if (lb.length() > 12) lb = lb.substring(0, 11) + "…";
            c.drawText(lb, x + cellW / 2f, y + 78, paint);
        }
        if (n == 0) {
            paint.setColor(MUTED);
            paint.setTextSize(18);
            c.drawText("Không có app nào", r.centerX(), r.centerY(), paint);
        }
        c.restore();
        // tiêu đề + nút đóng
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setColor(0xFF101012);
        c.drawRect(r.left, r.top, r.right, top, paint);
        paint.setColor(INK);
        paint.setTextSize(20);
        c.drawText(title, r.left + 16, r.top + 31, paint);
        // ô tìm kiếm
        rect.set(r.left + 12, r.top + PICK_TITLE + 2, r.right - 12, r.top + PICK_HEAD - 8);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(kbOpen ? 0xFF2A2A34 : 0xFF22222A);
        c.drawRoundRect(rect, 18, 18, paint);
        if (kbOpen) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2);
            paint.setColor(ORANGE);
            c.drawRoundRect(rect, 18, 18, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.2f);
        paint.setColor(MUTED);
        float sy = rect.centerY();
        c.drawCircle(rect.left + 22, sy - 2, 7, paint);
        c.drawLine(rect.left + 27, sy + 3, rect.left + 34, sy + 10, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(18);
        if (query == null || query.length() == 0) {
            paint.setColor(MUTED);
            c.drawText("Tìm app…", rect.left + 46, sy + 6, paint);
        } else {
            paint.setColor(INK);
            c.drawText(query + (kbOpen ? "|" : ""), rect.left + 46, sy + 6, paint);
        }
        float xc = r.right - 30f;
        float yc = r.top + PICK_TITLE / 2f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(MUTED);
        c.drawLine(xc - 8, yc - 8, xc + 8, yc + 8, paint);
        c.drawLine(xc - 8, yc + 8, xc + 8, yc - 8, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
        c.restore();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3f);
        paint.setColor(ORANGE);
        c.drawRoundRect(r, 18, 18, paint);
        paint.setStyle(Paint.Style.FILL);
    }
}
