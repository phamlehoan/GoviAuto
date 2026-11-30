// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Desktop HU kiểu LuxCar: LayoutPicker (1/2/3/4 ô), GapMenu, dock media,
 * kéo seam chỉ đổi tỉ lệ vẽ — resize VD khi thả tay (mượt, ít nháy).
 */
public final class CarDesktop implements AaScreenKeeper.Listener {
    private static final int DOCK = 0xFF161618;
    private static final int ORANGE = 0xFFFF6A2A;
    private static final int INK = 0xFFF5F5F7;
    private static final int MUTED = 0xFF9A9AA2;
    private static final int TILE = 0xFF1A1A1E;
    private static final int PANEL = 0xE0101014;

    private static final String MAPS = "com.google.android.apps.maps";
    private static final String YOUTUBE = "com.google.android.youtube";
    private static final int MAX_PANE = 4;

    private final Context app;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private AlertBubbles alertBubbles;
    private final android.graphics.RectF alertArea = new android.graphics.RectF();
    private final RectF rect = new RectF();
    private final Path clip = new Path();
    private final RectF[] paneRect = new RectF[MAX_PANE];
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm", Locale.US);
    private final SimpleDateFormat day = new SimpleDateFormat("dd/MM", Locale.US);
    private final AppStage[] stage = new AppStage[MAX_PANE];
    private final String[] panePkg = new String[MAX_PANE];
    private final String[] paneName = new String[MAX_PANE];
    private volatile List<Item> apps = new ArrayList<Item>();
    /** Lớp phủ điều khiển từng ô (nút, zoom, đổi chỗ, tự ẩn) — xem TileOverlay. */
    private final TileOverlay ov;
    /** Tỉ lệ kéo của 3 ô / lưới 2x2 (khe dọc, khe ngang). */
    private float wA = 0.62f;
    private float wB = 0.5f;
    /** Loại khe đang kéo/vừa chạm: 1 khe dọc chính · 2 khe ngang (trên|dưới) · 3 khe ngang cột phải · 4 khe ngang lưới. */
    private int seamKind;
    /** Bấm giữ: đang giữ / ngón đã trôi xa / đã kích hoạt (hiện nút ô). */
    private boolean pressing;
    private boolean pressFar;
    private boolean pressFired;
    /** Danh sách app vừa mở: bỏ qua mọi sự kiện cho tới một lần chạm MỚI (tránh up/down trùng chọn nhầm app đầu). */
    private long listOpenedAt;
    private boolean listArmed;
    private boolean prevListOpen;

    private void markListOpened() {
        listOpenedAt = android.os.SystemClock.uptimeMillis();
        listArmed = false;
        prevListOpen = true;   // đã biết là vừa mở: đừng để nhánh phát hiện "mở từ nơi khác" đặt lại mốc và nuốt cú chạm đầu
    }

    private int layoutMode = DesktopLayout.SPLIT_H;

    // ----- bố cục tự do: vuốt từ lề mở ô, kéo khe tới sát lề để đóng -----
    private static final float EDGE_BAND = 28f;
    private static final float ZONE_PX = 48f;
    private static final int SEAM_FREE = 5;
    private FreeLayout.Node freeRoot;
    /** Cây tạm trong lúc kéo từ lề (đã gồm ô mới); null khi không kéo. */
    private FreeLayout.Node previewRoot;
    private int edgeCand = -1;
    private boolean edgeDrag;
    private boolean edgeBlocked;
    private FreeLayout.Node freeSeamNode;
    /** Cây con sẽ bị đóng nếu thả tay lúc này. */
    private FreeLayout.Node freeZone;
    private float split = 0.5f;
    private int focus;
    private boolean picker;
    private boolean layoutPicker;
    private boolean gapMenu;
    private boolean dragSeam;
    private boolean sizesDirty;
    private int pickerScroll;
    private boolean pickerMoved;
    private String pickerQuery = "";
    private boolean kbOpen;
    private static final int KB_H = 250;
    private static final int K_CHAR = 0, K_BACK = 1, K_SPACE = 2, K_CLEAR = 3, K_DONE = 4, K_CLOSE = 5;
    private static final int KB_H_PANE = 306;
    /** Bàn phím gõ vào ô app đang chọn (bàn phím hệ thống không hiện trong màn hình ảo). */
    private boolean paneKb;
    private final java.util.concurrent.ExecutorService keySender =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private int lastTouchY;
    private int downX;
    private int downY;
    private int downPane = -1;
    private int mirrorTab = -1;
    private boolean mirrorReady;
    private long lastNowPlayingAt;
    private NowPlaying.Info nowPlaying = new NowPlaying.Info();
    private volatile long playHoldUntil;
    private int lastAppliedW;
    private int lastAppliedH;

    // ----- dock động (bong bóng kính mờ, kéo thả vào 4 lề) -----
    private static final int EDGE_BOTTOM = 0, EDGE_LEFT = 1, EDGE_TOP = 2, EDGE_RIGHT = 3;
    private static final String[] EDGE_NAMES = {"Dock: dưới", "Dock: trái", "Dock: trên", "Dock: phải"};
    private static final int D_APPS = 0, D_SWAP = 1, D_LAYOUT = 2, D_GAP = 3,
            D_PREV = 4, D_PLAY = 5, D_NEXT = 6, D_GRIP = 7, D_CLOCK = 8, D_NOW = 9, D_KEYS = 10,
            D_VOICE = 11, D_HUD = 12, D_FAV0 = 13, FAV_MAX = 6, D_COUNT = D_FAV0 + FAV_MAX;
    private final String[] dockFavPkg = new String[FAV_MAX];
    private final LayoutPopup layoutPopup = new LayoutPopup();
    private final WallpaperBg wallpaper;
    private final DockCustomize customize;
    // Khung app yêu thích giữa dock: cuộn bằng vuốt dọc theo trục dock.
    private final RectF favFrame = new RectF();
    private boolean favFrameShown;
    private int favLastId = -1;
    private float favScroll;
    private float favScrollMax;
    private boolean favDownIn;
    private boolean favSwiping;
    private float favDownScroll;
    private boolean customizing;
    /** Độ dày bong bóng và lề quanh nó (px trên khung 1280×720). */
    private static final float DOCK_T = 84f;
    private static final float DOCK_M = 12f;
    /** Vùng góc trên-phải bị nút ⋮ của Govi trên xe che (px trong khung 1280×720). */
    private static final float CORNER_KEEP = 100f;

    private final RectF[] dockRect = new RectF[D_COUNT];
    private final boolean[] dockShown = new boolean[D_COUNT];
    private boolean dockDown;
    private boolean dockDragging;
    private long dockDownAt;
    private float dragX;
    private float dragY;
    private int dockEdge = EDGE_BOTTOM;

    {
        for (int i = 0; i < D_COUNT; i++) dockRect[i] = new RectF();
    }

    public CarDesktop(Context context) {
        app = context.getApplicationContext();
        wallpaper = new WallpaperBg(app);
        customize = new DockCustomize(app, paint);
        layoutMode = DesktopPrefs.layoutMode(app);
        if (layoutMode == DesktopLayout.FREE) {
            freeRoot = FreeLayout.parse(DesktopPrefs.freeTree(app));
            if (freeRoot == null) {
                layoutMode = DesktopLayout.SPLIT_H;
                DesktopPrefs.setLayoutMode(app, layoutMode);
            } else {
                DesktopLayout.freeCount = FreeLayout.count(freeRoot);
            }
        }
        split = DesktopPrefs.split(app);
        wA = DesktopPrefs.weightA(app, layoutMode == DesktopLayout.GRID_2X2 ? 0.5f : 0.62f);
        wB = DesktopPrefs.weightB(app, 0.5f);
        for (int i = 0; i < MAX_PANE; i++) {
            stage[i] = new AppStage(app);
            paneRect[i] = new RectF();
            panePkg[i] = null;
            paneName[i] = "";
        }
        panePkg[0] = MAPS;
        paneName[0] = "Bản đồ";
        panePkg[1] = YOUTUBE;
        paneName[1] = "YouTube";
        ov = new TileOverlay(app);
        if (TileMemory.has(app)) {
            for (int i = 0; i < MAX_PANE; i++) {
                String sp = TileMemory.pkg(app, i);
                if (AppStage.MIRROR.equals(sp)) continue;
                panePkg[i] = sp;
                paneName[i] = sp == null ? "" : TileMemory.name(app, i);
            }
        }
        loadAppsAsync();
        Thread bridge = new Thread(new Runnable() {
            @Override
            public void run() {
                boolean persistTried = false;
                int failStreak = 0;
                while (!Thread.currentThread().isInterrupted()) {
                    boolean ok = com.phamlehoan.goviauto.adb.ShellBridge.ensure(app);
                    if (ok) {
                        failStreak = 0;
                        if (!persistTried) {
                            com.phamlehoan.goviauto.adb.ShellBridge.tryPersistTcp(app);
                            persistTried = true;
                        }
                        int n = DesktopLayout.paneCount(layoutMode);
                        for (int i = 0; i < n; i++) {
                            if (panePkg[i] != null && !stage[i].hasFrame()) stage[i].retryLaunch();
                            try { Thread.sleep(400); } catch (InterruptedException e) { return; }
                        }
                    } else {
                        failStreak++;
                        if (failStreak >= 3) persistTried = false;
                    }
                    try { Thread.sleep(ok ? 12000 : 3000); } catch (InterruptedException e) {
                        return;
                    }
                }
            }
        }, "jarvis-aa-adb");
        bridge.setDaemon(true);
        bridge.start();
        AaScreenKeeper.addListener(this);
    }

    public void setStatus(String status) {
    }

    @Override
    public void onKeepAlivePulse() {
        int n = DesktopLayout.paneCount(layoutMode);
        for (int i = 0; i < n; i++) stage[i].nudgeAfterWake();
    }

    public void close() {
        AaScreenKeeper.removeListener(this);
        wallpaper.release();
        keySender.shutdownNow();
        for (int i = 0; i < MAX_PANE; i++) stage[i].close();
    }

    public String touch(int action, int x, int y, int viewW, int viewH) {
        Shell L = shell(viewW, viewH);
        Shell O = overlayShell(L);
        int lx = x - (int) L.ovL;
        int ly = y - (int) L.ovT;
        if (PhoneLock.cached()) return "";   // điện thoại đang khoá: chỉ hiện đồng hồ, bỏ qua chạm
        try {
            if (alertBubbles != null && alertBubbles.onTouch(action, x, y)) return "";   // kéo bong bóng cảnh báo
        } catch (Throwable ignored) {
        }

        // Danh sách app (toàn màn hoặc trong ô) chỉ nhận chọn bằng một lần chạm mới sau khi mở.
        boolean listOpen = picker || ov.pickerOpen();
        long nowT = android.os.SystemClock.uptimeMillis();
        if (listOpen && !prevListOpen && nowT - listOpenedAt > 1000L) {
            listOpenedAt = nowT;
            listArmed = false;
        }
        prevListOpen = listOpen;
        if (listOpen) {
            if (action == 0) {
                if (nowT - listOpenedAt < 250L) return "";
                listArmed = true;
            } else if (!listArmed) {
                return "";
            }
        }

        if (action == 0) {
            resetEdge();
            if (!L.bubble.contains(x, y)) {
                ov.onDown();
                // Chạm vào nội dung app (không trúng nút) → ẩn nút/khung ngay.
                int fo = focus;
                if (ov.tileVisibleAtDown() && fo < DesktopLayout.paneCount(layoutMode)
                        && ov.hit(paneRect[fo], x, y, zoomAvailable(fo)) == TileOverlay.H_NONE) {
                    ov.hideTile();
                }
            }
        } else if (action == 2 && pressing && !pressFired) {
            int mdx = x - downX;
            int mdy = y - downY;
            if (mdx * mdx + mdy * mdy > 24 * 24) pressFar = true;
        }

        // --- đang giữ dock: kéo sang lề khác khi bấm giữ ~0,45 s rồi kéo, hoặc kéo từ vạch cầm ---
        if (action == 2 && dockDown && favDownIn && !dockDragging) {
            // Vuốt trong khung app yêu thích: cuộn danh sách, không kéo dock, không mở app.
            float dd = L.vertical ? (y - downY) : (x - downX);
            if (favSwiping || Math.abs(dd) > 12f) {
                favSwiping = true;
                favScroll = favDownScroll - dd;
                if (favScroll > favScrollMax) favScroll = favScrollMax;
                if (favScroll < 0f) favScroll = 0f;
            }
            return "";
        }
        if (action == 2 && dockDown) {
            if (!dockDragging) {
                float dx = x - downX;
                float dy = y - downY;
                boolean far = dx * dx + dy * dy > 18 * 18;
                boolean held = android.os.SystemClock.uptimeMillis() - dockDownAt > 450;
                boolean onGrip = hitDockId(downX, downY, L) == D_GRIP;
                if (far && (onGrip || held)) {
                    dockDragging = true;
                    picker = false;
                    layoutPicker = false;
                    gapMenu = false;
                }
            }
            if (dockDragging) {
                dragX = x;
                dragY = y;
            }
            return "";
        }
        if (action == 2 && edgeCand >= 0 && edgeMove(x, y, L)) return "";
        // --- danh sách app trong ô / kéo-thả đổi chỗ ô ---
        if (ov.pickerOpen() && !dockDown && (action != 0 || !L.bubble.contains(x, y))) {
            return tilePickerTouch(action, x, y, L);
        }
        if (ov.dragging() && action == 2) {
            ov.dragMove(x, y);
            return "";
        }
        // Tay nắm 3 chấm ở mép trên ô: chạm xuống rồi kéo > ~10 px là nhấc ô lên ngay (không cần bấm giữ).
        if (action == 2 && !ov.dragging() && !dockDown && !dragSeam && downPane >= 0
                && downPane < DesktopLayout.paneCount(layoutMode) && ov.tileVisibleAtDown()
                && ov.hit(paneRect[downPane], downX, downY, zoomAvailable(downPane)) == TileOverlay.H_HANDLE
                && (x - downX) * (x - downX) + (y - downY) * (y - downY) > 10 * 10) {
            ov.startDrag(downPane, x, y);
            return "";
        }
        // Đã bấm giữ (≥0,5 s) rồi kéo: nhấc ô lên để đổi chỗ (từ dải nút, viền ô, hoặc ô trống).
        if (action == 2 && !ov.dragging() && pressFired && !dockDown && !dragSeam && downPane >= 0
                && downPane < DesktopLayout.paneCount(layoutMode)
                && dragEligible(downPane, downX, downY)
                && (x - downX) * (x - downX) + (y - downY) * (y - downY) > 24 * 24) {
            ov.startDrag(downPane, x, y);
            return "";
        }
        if (action == 2 && pressFired && !dragSeam && !dockDown) return "";
        if (action == 2 && dragSeam && seamKind == SEAM_FREE) {
            freeSeamDrag(x, y, L);
            return "";
        }
        if (action == 2 && dragSeam && seamKind != 0) {
            ov.pokeSeam();
            float next;
            if (seamKind == 1) {
                next = (x - L.contentL) / Math.max(1f, L.contentW);
            } else {
                next = (y - L.contentT) / Math.max(1f, L.contentH);
            }
            if (next < 0.28f) next = 0.28f;
            if (next > 0.72f) next = 0.72f;
            if (seamKind == 1 && (layoutMode == DesktopLayout.BIG_LEFT_2 || layoutMode == DesktopLayout.GRID_2X2)) {
                wA = next;
            } else if (seamKind == 1 || seamKind == 2) {
                split = next;
            } else {
                wB = next;
            }
            // Chỉ đổi tỉ lệ vẽ — chưa resize VD (LuxCar: kéo rồi thả mới chốt).
            return "";
        }
        if (action == 2 && customizing) {
            customize.onMove(lx, ly, O.h);
            return "";
        }
        if (action == 2 && picker) {
            // Đã kéo quá ngưỡng thì coi là cuộn — nhả tay KHÔNG được chọn app.
            if (Math.abs(y - downY) > 16 || Math.abs(x - downX) > 16) pickerMoved = true;
            pickerScroll -= (y - lastTouchY);
            int rows = (pickerList().size() + 4) / 5;
            int gridBottom = kbOpen ? O.h - KB_H : O.h;
            int maxScroll = Math.max(0, 64 + rows * 118 - gridBottom + 24);
            if (pickerScroll > maxScroll) pickerScroll = maxScroll;
            if (pickerScroll < 0) pickerScroll = 0;
            lastTouchY = y;
            return "";
        }
        if (action == 0) {
            lastTouchY = y;
            downX = x;
            downY = y;
            dockDown = L.bubble.contains(x, y);
            dockDragging = false;
            dockDownAt = android.os.SystemClock.uptimeMillis();
            favDownIn = dockDown && favFrameShown && favFrame.contains(x, y)
                    && hitDockId(x, y, L) != D_GRIP;
            favSwiping = false;
            favDownScroll = favScroll;
            pickerMoved = false;
            if (customizing) customize.onDown(lx, ly);
            dragSeam = !dockDown && !customizing && nearSeam(x, y, L);
            downPane = dragSeam || dockDown || customizing || picker || layoutPicker || gapMenu || inPaneKb(lx, ly, O)
                    ? -1 : hitPane(x, y);
            if (downPane >= 0) focus = downPane;
            seamKind = dragSeam ? seamAt(x, y, L) : 0;
            if (dragSeam && seamKind == 0) dragSeam = false;
            if (dragSeam) ov.pokeSeam();
            if (!(dockDown || customizing || picker || layoutPicker || gapMenu || paneKb || dragSeam || ov.pickerOpen())) {
                edgeCand = edgeBandAt(x, y, L);
                if (edgeCand >= 0 && ov.tileVisibleAtDown() && focus < DesktopLayout.paneCount(layoutMode)
                        && ov.hit(paneRect[focus], x, y, zoomAvailable(focus)) != TileOverlay.H_NONE) {
                    edgeCand = -1;
                }
            }
            pressing = downPane >= 0;
            pressFar = false;
            pressFired = false;
            return "";
        }
        if (action != 1) return "";
        boolean wasFired = pressFired;
        pressing = false;
        pressFired = false;
        if (edgeCand >= 0 && (edgeDrag || edgeBlocked)) return finishEdge(L);
        edgeCand = -1;

        if (ov.dragging()) {
            int from = ov.dragFrom();
            int to = hitPane(x, y);
            ov.endDrag();
            ov.hide();
            downPane = -1;
            if (from >= 0 && to >= 0 && to != from) {
                swapPanes(from, to);
                focus = to;
                return "Đã đổi chỗ ô";
            }
            return "";
        }
        if (dockDown) {
            ov.closePicker();
            if (favSwiping) {
                favSwiping = false;
                favDownIn = false;
                dockDown = false;
                downPane = -1;
                return "";
            }
            favDownIn = false;
            boolean was = dockDragging;
            dockDown = false;
            dockDragging = false;
            downPane = -1;
            if (was) {
                int e = nearestEdge(x, y, viewW, viewH);
                if (e != dockEdge) {
                    dockEdge = e;
                    DesktopPrefs.setDockEdge(app, e);
                    sizesDirty = true;
                }
                return EDGE_NAMES[e];
            }
            return handleDockTap(x, y, L);
        }

        if (dragSeam && seamKind == SEAM_FREE) {
            dragSeam = false;
            return freeSeamRelease(x, y, L);
        }
        boolean wasDrag = dragSeam;
        dragSeam = false;
        if (wasDrag && seamKind != 0
                && Math.abs(x - downX) < 18 && Math.abs(y - downY) < 18) {
            return seamTap(x, y, L);
        }
        if (wasDrag && seamKind != 0) {
            ov.hide();
            DesktopPrefs.setSplit(app, split);
            DesktopPrefs.setWeights(app, wA, wB);
            sizesDirty = true;
            applyStages(L, true);
            float shown = split;
            if (layoutMode == DesktopLayout.BIG_LEFT_2 || layoutMode == DesktopLayout.GRID_2X2) {
                shown = seamKind == 1 ? wA : wB;
            }
            return "Cỡ ô " + Math.round(shown * 100) + "%";
        }

        if (inPaneKb(lx, ly, O)) {
            downPane = -1;
            return handlePaneKey(lx, ly, O);
        }
        if (customizing) {
            downPane = -1;
            if (customize.onUp(lx, ly, O.w, O.h)) {
                customizing = false;
                sizesDirty = true;
            }
            return "";
        }
        if (layoutPicker) {
            int hit = layoutPopup.hit(x, y);   // popup vẽ theo toạ độ màn hình
            if (hit >= 0) {
                setLayoutMode(hit);
                layoutPicker = false;
                return DesktopLayout.LABELS[hit];
            }
            if (hit == -2) return "";          // chạm vào nền popup: giữ nguyên
            layoutPicker = false;
            return "";
        }
        if (gapMenu) {
            String g = handleGapMenu(lx, ly, O);
            gapMenu = false;
            return g;
        }
        if (picker) {
            downPane = -1;
            if (pickerMoved) {
                pickerMoved = false;
                return "";
            }
            String handled = handlePickerTap(lx, ly, O);
            if (handled != null) return handled;
            Item hit = hitApp(lx, ly, O);
            if (hit != null) {
                assign(focus, hit.pkg, hit.label);
                picker = false;
                kbOpen = false;
                pickerQuery = "";
                if (MAPS.equals(hit.pkg)) CarMirror.select(1);
                else if (YOUTUBE.equals(hit.pkg)) CarMirror.select(2);
            } else {
                picker = false;
            }
            sizesDirty = true;
            return "";
        }

        if (wasFired) {   // bấm giữ vừa hiện nút ô: nhả tay không coi là chạm vào app
            downPane = -1;
            return "";
        }
        String ovTap = overlayTap(x, y, L);
        if (ovTap != null) return ovTap;

        // Chạm seam (không kéo) → hiện nút đổi chỗ + vạch kéo.
        if (nearSeam(downX, downY, L) && Math.abs(x - downX) < 18 && Math.abs(y - downY) < 18) {
            return seamTap(x, y, L);
        }

        int pane = downPane >= 0 ? downPane : hitPane(x, y);
        if (pane >= 0) focus = pane;
        if (pane >= 0 && panePkg[pane] == null) {
            // Ô trống: chạm đâu cũng mở danh sách app ngay trong ô đó.
            downPane = -1;
            pickerQuery = "";
            kbOpen = false;
            picker = false;
            paneKb = false;
            ov.openPicker(pane);
            markListOpened();
            return "Chọn app cho ô " + (pane + 1);
        }
        if (pane >= 0 && panePkg[pane] != null) {
            forwardTouch(pane, downX, downY, x, y);
        }
        downPane = -1;
        return pane >= 0 ? paneName[pane] : "";
    }

    private void setLayoutMode(int mode) {
        layoutMode = DesktopLayout.clampMode(mode);
        DesktopPrefs.setLayoutMode(app, layoutMode);
        if (layoutMode == DesktopLayout.SPLIT_H || layoutMode == DesktopLayout.SPLIT_V) {
            if (split < 0.4f || split > 0.6f) split = 0.5f;
        }
        DesktopPrefs.setSplit(app, split);
        if (layoutMode == DesktopLayout.BIG_LEFT_2) {
            wA = 0.62f;
            wB = 0.5f;
            DesktopPrefs.setWeights(app, wA, wB);
        } else if (layoutMode == DesktopLayout.GRID_2X2) {
            wA = 0.5f;
            wB = 0.5f;
            DesktopPrefs.setWeights(app, wA, wB);
        }
        int n = DesktopLayout.paneCount(layoutMode);
        if (n >= 2 && panePkg[1] == null) {
            panePkg[1] = YOUTUBE;
            paneName[1] = "YouTube";
        }
        if (n >= 3 && panePkg[2] == null) {
            panePkg[2] = null;
            paneName[2] = "Ô 3";
        }
        if (n >= 4 && panePkg[3] == null) {
            panePkg[3] = null;
            paneName[3] = "Ô 4";
        }
        if (focus >= n) focus = 0;
        // Đóng ô thừa.
        for (int i = n; i < MAX_PANE; i++) {
            panePkg[i] = null;
            paneName[i] = "";
            stage[i].close();
        }
        sizesDirty = true;
    }

    // ======================= BỐ CỤC TỰ DO =======================

    private void resetEdge() {
        edgeCand = -1;
        edgeDrag = false;
        edgeBlocked = false;
        previewRoot = null;
        freeZone = null;
        if (layoutMode == DesktopLayout.FREE && freeRoot != null) DesktopLayout.freeCount = FreeLayout.count(freeRoot);
    }

    /** Lề nội dung (EDGE_*) mà điểm chạm nằm sát (trong EDGE_BAND), -1 nếu không. */
    private int edgeBandAt(int x, int y, Shell L) {
        boolean inX = x >= L.contentL && x <= L.contentR;
        boolean inY = y >= L.contentT && y <= L.contentB;
        float best = EDGE_BAND;
        int e = -1;
        if (inY && x >= L.ovL && x - L.contentL < best) { best = x - L.contentL; e = EDGE_LEFT; }
        if (inY && x <= L.ovR && L.contentR - x < best) { best = L.contentR - x; e = EDGE_RIGHT; }
        if (inX && y >= L.ovT && y - L.contentT < best) { best = y - L.contentT; e = EDGE_TOP; }
        if (inX && y <= L.ovB && L.contentB - y < best) { e = EDGE_BOTTOM; }
        return e;
    }

    /** Ngón tay đang kéo từ lề. @return true nếu cú kéo này do tính năng mở ô xử lý (không chuyển cho phần khác). */
    private boolean edgeMove(int x, int y, Shell L) {
        if (!edgeDrag && !edgeBlocked) {
            float dx = x - downX;
            float dy = y - downY;
            float in;
            float side;
            switch (edgeCand) {
                case EDGE_LEFT: in = dx; side = dy; break;
                case EDGE_RIGHT: in = -dx; side = dy; break;
                case EDGE_TOP: in = dy; side = dx; break;
                default: in = -dy; side = dx; break;
            }
            if (in < 24f) {
                if (Math.abs(side) > 24f || in < -24f) edgeCand = -1;   // vuốt dọc theo lề / ra ngoài: không phải mở ô
                return false;
            }
            if (Math.abs(side) > in) {
                edgeCand = -1;
                return false;
            }
            int n = DesktopLayout.paneCount(layoutMode);
            pressing = false;
            pressFired = false;
            downPane = -1;
            ov.hide();
            if (n >= MAX_PANE) {
                edgeBlocked = true;
                return true;
            }
            if (layoutMode != DesktopLayout.FREE) {
                // Đổi bố cục có sẵn thành cây (giữ nguyên số ô → app và màn hình ảo không đổi).
                computeLayout(L);
                FreeLayout.Node root = FreeLayout.fromRects(paneRect, n);
                if (root == null) {
                    edgeCand = -1;
                    return false;
                }
                freeRoot = root;
                layoutMode = DesktopLayout.FREE;
                DesktopLayout.freeCount = n;
                DesktopPrefs.setLayoutMode(app, DesktopLayout.FREE);
                DesktopPrefs.setFreeTree(app, FreeLayout.encode(freeRoot));
            }
            edgeDrag = true;
        }
        if (edgeBlocked) return true;
        int n = FreeLayout.count(freeRoot);
        float f;
        switch (edgeCand) {
            case EDGE_LEFT: f = (x - L.contentL) / L.contentW; break;
            case EDGE_RIGHT: f = (L.contentR - x) / L.contentW; break;
            case EDGE_TOP: f = (y - L.contentT) / L.contentH; break;
            default: f = (L.contentB - y) / L.contentH; break;
        }
        if (f < 0.15f) f = 0.15f;
        if (f > 0.85f) f = 0.85f;
        FreeLayout.Node fresh = FreeLayout.leaf(n);
        switch (edgeCand) {
            case EDGE_LEFT: previewRoot = FreeLayout.split(true, f, fresh, freeRoot); break;
            case EDGE_RIGHT: previewRoot = FreeLayout.split(true, 1f - f, freeRoot, fresh); break;
            case EDGE_TOP: previewRoot = FreeLayout.split(false, f, fresh, freeRoot); break;
            default: previewRoot = FreeLayout.split(false, 1f - f, freeRoot, fresh); break;
        }
        DesktopLayout.freeCount = n + 1;
        return true;
    }

    private String finishEdge(Shell L) {
        boolean blocked = edgeBlocked;
        FreeLayout.Node made = previewRoot;
        edgeCand = -1;
        edgeDrag = false;
        edgeBlocked = false;
        previewRoot = null;
        downPane = -1;
        if (blocked) return "Tối đa 4 ô";
        if (made == null) {
            if (freeRoot != null) DesktopLayout.freeCount = FreeLayout.count(freeRoot);
            return "";
        }
        int n = FreeLayout.count(made) - 1;   // chỉ số ô mới (các ô luôn đánh số liền mạch)
        freeRoot = made;
        DesktopLayout.freeCount = n + 1;
        panePkg[n] = null;
        paneName[n] = "";
        stage[n].close();
        ov.resetZoom(n);
        focus = n;
        DesktopPrefs.setFreeTree(app, FreeLayout.encode(freeRoot));
        sizesDirty = true;
        computeLayout(L);
        applyStages(L, true);
        return "Đã mở ô " + (n + 1);
    }

    private int freeSeamAt(int x, int y, Shell L) {
        freeSeamNode = null;
        if (freeRoot == null) return 0;
        List<FreeLayout.Node> nodes = new ArrayList<FreeLayout.Node>();
        List<float[]> rects = new ArrayList<float[]>();
        FreeLayout.collectSplits(freeRoot, L.contentL, L.contentT, L.contentR, L.contentB, L.gap, nodes, rects);
        float best = 28f;
        for (int i = 0; i < nodes.size(); i++) {
            FreeLayout.Node nd = nodes.get(i);
            float[] q = rects.get(i);
            float d;
            if (nd.sideBySide) {
                float sx = q[0] + (q[2] - q[0] - L.gap) * nd.ratio + L.gap / 2f;
                if (y < q[1] - 8 || y > q[3] + 8) continue;
                d = Math.abs(x - sx);
            } else {
                float sy = q[1] + (q[3] - q[1] - L.gap) * nd.ratio + L.gap / 2f;
                if (x < q[0] - 8 || x > q[2] + 8) continue;
                d = Math.abs(y - sy);
            }
            if (d < best) {
                best = d;
                freeSeamNode = nd;
            }
        }
        return freeSeamNode == null ? 0 : SEAM_FREE;
    }

    private void freeSeamDrag(int x, int y, Shell L) {
        ov.pokeSeam();
        FreeLayout.Node nd = freeSeamNode;
        float[] q = new float[4];
        if (nd == null || !FreeLayout.rectOf(freeRoot, nd, L.contentL, L.contentT, L.contentR, L.contentB, L.gap, q)) return;
        float lo = nd.sideBySide ? q[0] : q[1];
        float hi = nd.sideBySide ? q[2] : q[3];
        float pos = nd.sideBySide ? x : y;
        // Kéo sát lề của nút này: phía bên kia lề là vùng "giải tỏa" (thả tay sẽ đóng các ô trong đó).
        freeZone = pos - lo < ZONE_PX ? nd.a : (hi - pos < ZONE_PX ? nd.b : null);
        float next = (pos - lo) / Math.max(1f, hi - lo);
        if (next < FreeLayout.MIN_RATIO) next = FreeLayout.MIN_RATIO;
        if (next > FreeLayout.MAX_RATIO) next = FreeLayout.MAX_RATIO;
        nd.ratio = next;
    }

    private String freeSeamRelease(int x, int y, Shell L) {
        FreeLayout.Node zone = freeZone;
        FreeLayout.Node nd = freeSeamNode;
        freeZone = null;
        if (Math.abs(x - downX) < 18 && Math.abs(y - downY) < 18) {
            ov.pokeSeam();
            return "";
        }
        if (zone != null) return closeFreeSubtree(zone, L);
        ov.hide();
        DesktopPrefs.setFreeTree(app, FreeLayout.encode(freeRoot));
        sizesDirty = true;
        applyStages(L, true);
        return nd == null ? "" : "Cỡ ô " + Math.round(nd.ratio * 100) + "%";
    }

    /** Đóng mọi ô trong cây con, ô còn lại lấp chỗ; các ô được đánh số lại liền mạch (app đi theo ô). */
    private String closeFreeSubtree(FreeLayout.Node zone, Shell L) {
        List<Integer> gone = new ArrayList<Integer>();
        FreeLayout.leaves(zone, gone);
        int oldN = FreeLayout.count(freeRoot);
        FreeLayout.Node root = FreeLayout.remove(freeRoot, zone);
        if (root == null) return "";
        boolean[] dead = new boolean[MAX_PANE];
        for (int i = 0; i < gone.size(); i++) {
            int p = gone.get(i).intValue();
            dead[p] = true;
            panePkg[p] = null;
            paneName[p] = "";
            stage[p].close();
            ov.resetZoom(p);
        }
        int[] map = new int[MAX_PANE];
        for (int i = 0; i < MAX_PANE; i++) map[i] = -1;
        int k = 0;
        for (int i = 0; i < oldN; i++) {
            if (dead[i]) continue;
            map[i] = k;
            if (i != k) swapPanes(k, i);   // ô thừa (đã đóng) luôn nằm ở vị trí k..i-1 nên đổi chỗ an toàn
            k++;
        }
        FreeLayout.relabel(root, map);
        focus = focus < oldN && map[focus] >= 0 ? map[focus] : 0;
        freeRoot = root;
        DesktopLayout.freeCount = k;
        if (k <= 1) {
            setLayoutMode(DesktopLayout.SINGLE);
        } else {
            DesktopPrefs.setFreeTree(app, FreeLayout.encode(freeRoot));
        }
        ov.hide();
        sizesDirty = true;
        computeLayout(L);
        applyStages(L, true);
        return "Đã đóng " + gone.size() + " ô";
    }

    /** Khung cam cho ô mới đang kéo ra từ lề; phủ tối các ô sắp đóng khi kéo khe sát lề. */
    private void drawFreeOverlays(Canvas c) {
        if (layoutMode != DesktopLayout.FREE) return;
        if (edgeDrag && previewRoot != null) {
            int ni = FreeLayout.count(previewRoot) - 1;
            if (ni >= 0 && ni < MAX_PANE) {
                RectF r = paneRect[ni];
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(argb(0.16f, ORANGE));
                c.drawRoundRect(r, 18, 18, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(4);
                paint.setColor(ORANGE);
                c.drawRoundRect(r, 18, 18, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }
        if (dragSeam && seamKind == SEAM_FREE && freeZone != null) {
            List<Integer> ls = new ArrayList<Integer>();
            FreeLayout.leaves(freeZone, ls);
            paint.setTextAlign(Paint.Align.CENTER);
            for (int i = 0; i < ls.size(); i++) {
                int p = ls.get(i).intValue();
                if (p < 0 || p >= MAX_PANE) continue;
                RectF r = paneRect[p];
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xB3000000);
                c.drawRoundRect(r, 18, 18, paint);
                paint.setColor(INK);
                paint.setTextSize(22);
                c.drawText("Thả để đóng", r.centerX(), r.centerY() + 8, paint);
            }
            paint.setTextAlign(Paint.Align.LEFT);
        }
    }

    private boolean nearSeam(int x, int y, Shell L) {
        return seamAt(x, y, L) != 0;
    }

    private void computeLayout(Shell L) {
        if (layoutMode == DesktopLayout.FREE) {
            FreeLayout.Node root = previewRoot != null ? previewRoot : freeRoot;
            if (root != null) {
                FreeLayout.compute(root, L.contentL, L.contentT, L.contentR, L.contentB, L.gap, paneRect);
                return;
            }
        }
        DesktopLayout.computeEx(layoutMode, split, wA, wB, L.contentL, L.contentT, L.contentR, L.contentB,
                L.gap, paneRect);
    }

    /** Khe gần điểm chạm: 0 không có · 1 khe dọc chính · 2 khe ngang (2 ô trên|dưới) · 3 khe ngang cột phải · 4 khe ngang lưới. */
    private int seamAt(int x, int y, Shell L) {
        int m = layoutMode;
        if (DesktopLayout.paneCount(m) < 2) return 0;
        if (y < L.contentT || y > L.contentB || x < L.contentL || x > L.contentR) return 0;
        if (m == DesktopLayout.FREE) return freeSeamAt(x, y, L);
        computeLayout(L);
        float g = L.gap / 2f;
        if (m == DesktopLayout.GRID_2X2) {
            if (Math.abs(x - (paneRect[0].right + g)) < 28) return 1;
            if (Math.abs(y - (paneRect[0].bottom + g)) < 28) return 4;
            return 0;
        }
        if (m == DesktopLayout.BIG_LEFT_2) {
            if (Math.abs(x - (paneRect[0].right + g)) < 28) return 1;
            if (x > paneRect[1].left && Math.abs(y - (paneRect[1].bottom + g)) < 28) return 3;
            return 0;
        }
        if (DesktopLayout.supportsDragWeight(m)) {
            if (DesktopLayout.isHorizontalSeam(m)) {
                return Math.abs(x - (paneRect[0].right + g)) < 28 ? 1 : 0;
            }
            if (DesktopLayout.isVerticalSeam(m)) {
                return Math.abs(y - (paneRect[0].bottom + g)) < 28 ? 2 : 0;
            }
        }
        return 0;
    }

    /** Ô có cho kéo-thả đổi chỗ từ điểm (x,y) không: ô trống, dải nút trên-trái, hoặc viền ô. */
    private boolean dragEligible(int pane, int x, int y) {
        if (panePkg[pane] == null) return true;
        RectF r = paneRect[pane];
        if (ov.inGrab(r, x, y)) return true;
        float b = 30f;
        return x - r.left < b || r.right - x < b || y - r.top < b || r.bottom - y < b;
    }

    private int hitPane(int x, int y) {
        int n = DesktopLayout.paneCount(layoutMode);
        for (int i = 0; i < n; i++) {
            if (paneRect[i].contains(x, y)) return i;
        }
        return -1;
    }

    /** Chạm vào ô phản chiếu → giả lập chạm/vuốt lên màn hình điện thoại qua dịch vụ Trợ năng. */
    private void forwardMirror(int pane, int x0, int y0, int x1, int y1) {
        RectF r = paneRect[pane];
        float[] a = new float[2];
        float[] b = new float[2];
        if (!stage[pane].mapToPhone(r, x0, y0, a) || !stage[pane].mapToPhone(r, x1, y1, b)) return;
        boolean ok;
        float dx = b[0] - a[0];
        float dy = b[1] - a[1];
        if (dx * dx + dy * dy > 48 * 48) ok = GoviAccessibilityService.swipe(a[0], a[1], b[0], b[1], 280L);
        else ok = GoviAccessibilityService.tap(b[0], b[1]);
        if (!ok) stage[pane].setHint("Bật Trợ năng Govi Auto để chạm vào màn hình");
    }

    private void forwardTouch(final int pane, final int x0, final int y0,
            final int x1, final int y1) {
        if (AppStage.MIRROR.equals(panePkg[pane])) {
            forwardMirror(pane, x0, y0, x1, y1);
            return;
        }
        final int id = stage[pane].displayId();
        if (id < 0 || panePkg[pane] == null) return;
        RectF r = paneRect[pane];
        int pw = Math.max(1, (int) r.width());
        int ph = Math.max(1, (int) r.height());
        final int lx0 = Math.max(0, Math.min(pw - 1, (int) (x0 - r.left)));
        final int ly0 = Math.max(0, Math.min(ph - 1, (int) (y0 - r.top)));
        final int lx1 = Math.max(0, Math.min(pw - 1, (int) (x1 - r.left)));
        final int ly1 = Math.max(0, Math.min(ph - 1, (int) (y1 - r.top)));
        final int dx = lx1 - lx0;
        final int dy = ly1 - ly0;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                if (dx * dx + dy * dy > 36 * 36) {
                    com.phamlehoan.goviauto.adb.ShellBridge.swipeOnDisplay(
                            app, id, lx0, ly0, lx1, ly1, 280);
                } else {
                    com.phamlehoan.goviauto.adb.ShellBridge.tapOnDisplay(app, id, lx1, ly1);
                }
            }
        }, "jarvis-aa-tap");
        t.setDaemon(true);
        t.start();
    }

    private boolean mirrorApplied;

    /** Bật/tắt chế độ phản chiếu theo cài đặt: một ô duy nhất chiếu màn hình điện thoại (đang chạy Govi). */
    private void syncMirrorMode() {
        boolean mm = DesktopPrefs.mirrorMode(app);
        if (mm == mirrorApplied) return;
        mirrorApplied = mm;
        if (mm) {
            setLayoutMode(DesktopLayout.SINGLE);
            focus = 0;
            assign(0, AppStage.MIRROR, "Màn hình điện thoại");
            AaKeepAliveActivity.dismiss(app);   // gỡ lớp phủ đen để màn điện thoại (Govi) lộ ra
        } else {
            setLayoutMode(DesktopLayout.SPLIT_H);
            assign(0, MAPS, "Bản đồ");
            assign(1, YOUTUBE, "YouTube");
        }
        sizesDirty = true;
    }

    public void draw(Canvas c, int w, int h) {
        syncMirrorMode();
        if (!mirrorApplied) followPhoneTab();
        layoutMode = DesktopPrefs.layoutMode(app);
        if (layoutMode == DesktopLayout.FREE && freeRoot == null) setLayoutMode(DesktopLayout.SPLIT_H);
        Shell L = shell(w, h);
        Shell O = overlayShell(L);
        paint.setShader(new android.graphics.LinearGradient(
                0, 0, w, h, 0xFF0A0A12, 0xFF1A1210, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        computeLayout(L);
        // Điện thoại đang khoá: ẩn tạm mọi ô, chỉ hiện đồng hồ + ổ khoá (ô và app vẫn giữ nguyên để khôi phục).
        if (PhoneLock.refresh(app)) {
            PhoneLock.draw(c, paint, w, h, wallpaper);
            return;
        }
        wallpaper.draw(c, paint, w, h);   // hình nền điện thoại (nếu đọc được), không thì giữ nền gradient
        applyStages(L, false);

        int n = DesktopLayout.paneCount(layoutMode);
        for (int i = 0; i < n; i++) {
            drawPane(c, i, paneRect[i]);
        }
        drawSeamHandle(c, L);
        drawFreeOverlays(c);
        drawTileUi(c, L);
        if (picker || customizing) {
            // Các lớp phủ vẽ trong vùng nội dung (phần không bị dock chiếm).
            c.save();
            c.translate(L.ovL, L.ovT);
            c.clipRect(0, 0, O.w, O.h);
            if (picker) drawPicker(c, O.w, O.h, O);
            if (customizing) customize.draw(c, O.w, O.h);
            if (gapMenu) drawGapMenu(c, O.w, O.h, O);
            c.restore();
        }
        if (paneKb) {
            c.save();
            c.translate(L.ovL, L.ovT);
            c.clipRect(0, 0, O.w, O.h);
            drawKeyboard(c, O, true);
            c.restore();
        }
        try {
            if (alertBubbles == null) alertBubbles = new AlertBubbles(app);
            alertArea.set(L.ovL, L.ovT, L.ovL + O.w, L.ovT + O.h);
            alertBubbles.draw(c, paint, alertArea);
        } catch (Throwable ignored) {
        }
        drawDock(c, w, h, L);
        if (layoutPicker && !dockDragging && dockShown[D_LAYOUT]) {
            layoutPopup.place(dockEdge, dockRect[D_LAYOUT], w, h);
            layoutPopup.draw(c, paint, layoutMode);
        }
    }

    /** Chỉ resize VD khi dirty hoặc đổi kích thước khung lớn — không mỗi frame khi kéo. */
    private void applyStages(Shell L, boolean force) {
        int n = DesktopLayout.paneCount(layoutMode);
        boolean sizeChanged = Math.abs(L.contentW - lastAppliedW) > 40 || Math.abs(L.contentH - lastAppliedH) > 40;
        if (!force && !sizesDirty && !sizeChanged && !dragSeam) {
            // Vẫn đảm bảo app đúng ô với kích thước đã apply.
            for (int i = 0; i < n; i++) {
                RectF r = paneRect[i];
                if (r.width() < 64 || r.height() < 64) continue;
                ensureStage(i, (int) r.width(), (int) r.height(), false);
            }
            for (int i = n; i < MAX_PANE; i++) {
                if (stage[i].pkg().length() != 0) stage[i].close();
            }
            return;
        }
        if (dragSeam && !force) return;
        lastAppliedW = (int) L.contentW;
        lastAppliedH = (int) L.contentH;
        sizesDirty = false;
        for (int i = 0; i < n; i++) {
            RectF r = paneRect[i];
            ensureStage(i, (int) r.width(), (int) r.height(), true);
        }
        for (int i = n; i < MAX_PANE; i++) {
            panePkg[i] = null;
            if (stage[i].pkg().length() != 0) stage[i].close();
        }
    }

    private void followPhoneTab() {
        int tab = CarMirror.tab;
        if (!mirrorReady) {
            mirrorTab = tab;
            mirrorReady = true;
            return;
        }
        if (tab == mirrorTab) return;
        mirrorTab = tab;
        if (tab == 1) {
            focus = 0;
            assign(0, MAPS, "Bản đồ");
            if (DesktopLayout.paneCount(layoutMode) > 1 && panePkg[1] == null) {
                assign(1, YOUTUBE, "YouTube");
            }
        } else if (tab == 2) {
            int p = Math.min(1, DesktopLayout.paneCount(layoutMode) - 1);
            focus = p;
            assign(p, YOUTUBE, "YouTube");
            if (panePkg[0] == null) assign(0, MAPS, "Bản đồ");
        }
    }

    private void assign(int pane, String pkg, String name) {
        if (pane < 0 || pane >= MAX_PANE) return;
        String cur = panePkg[pane];
        if (pkg == null ? cur == null : pkg.equals(cur)) {
            if (name != null && name.length() > 0) paneName[pane] = name;
            return;
        }
        panePkg[pane] = pkg;
        paneName[pane] = name == null ? "" : name;
        if (pkg == null) stage[pane].close();
        sizesDirty = true;
    }

    private void ensureStage(int pane, int pw, int ph, boolean allowResize) {
        stage[pane].setZoom(ov.zoom(pane));
        String pkg = panePkg[pane];
        if (pkg == null || pkg.length() == 0) {
            if (stage[pane].pkg().length() != 0) stage[pane].close();
            return;
        }
        if (!allowResize && stage[pane].hasFrame()) {
            // Giữ VD cũ, scale bitmap khi vẽ — mượt khi kéo seam.
            return;
        }
        stage[pane].open(pkg, Math.max(64, pw), Math.max(64, ph));
    }

    private void drawPane(Canvas c, int pane, RectF r) {
        if (r.width() < 2 || r.height() < 2) return;
        if (panePkg[pane] == null && !stage[pane].hasFrame()) {
            // Ô chưa mở app: trong suốt để thấy hình nền phía sau (chỉ một lớp rất nhạt để nhận ra ô).
            paint.setColor(argb(0.07f, 0xFFFFFF));
        } else {
            paint.setColor(TILE);
        }
        c.drawRoundRect(r, 18, 18, paint);
        float frameA = ov.alpha(false);
        if (pane == focus && frameA > 0f) {
            // Viền nằm hoàn toàn NGOÀI ô (không đè lên vùng thao tác của ứng dụng).
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(4);
            paint.setColor(argb(frameA, ORANGE));
            clip.reset();
            clip.addRoundRect(r.left - 2, r.top - 2, r.right + 2, r.bottom + 2, 20, 20, Path.Direction.CW);
            c.drawPath(clip, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        if (stage[pane].hasFrame()) {
            c.save();
            clip.reset();
            clip.addRoundRect(r, 18, 18, Path.Direction.CW);
            c.clipPath(clip);
            stage[pane].drawInto(c, r, paint);
            c.restore();
            return;
        }
        float cx = r.centerX();
        float cy = r.centerY() - 12;
        if (panePkg[pane] == null) {
            // Ô trống: chỉ một nút tròn cam có biểu tượng danh sách app (không chữ "Ô n").
            float ecy = r.centerY();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(ORANGE);
            c.drawCircle(cx, ecy, 40, paint);
            paint.setColor(0xFFFFFFFF);
            for (int gy = -1; gy <= 1; gy++) {
                for (int gx = -1; gx <= 1; gx++) {
                    c.drawCircle(cx + gx * 13f, ecy + gy * 13f, 4.2f, paint);
                }
            }
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setColor(MUTED);
            paint.setTextSize(18);
            c.drawText("Chọn app để gán", cx, ecy + 78, paint);
            paint.setTextAlign(Paint.Align.LEFT);
            return;
        }
        Item item = find(panePkg[pane]);
        if (item != null && item.icon != null) {
            rect.set(cx - 32, cy - 32, cx + 32, cy + 32);
            c.drawBitmap(item.icon, null, rect, paint);
        } else {
            paint.setColor(panePkg[pane] == null ? ORANGE : 0xFF3A3A40);
            c.drawCircle(cx, cy, 32, paint);
            paint.setColor(INK);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(26);
            String letter = paneName[pane].length() == 0 ? "+" : paneName[pane].substring(0, 1);
            c.drawText(letter, cx, cy + 9, paint);
        }
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(INK);
        paint.setTextSize(20);
        c.drawText(paneName[pane].length() == 0 ? "Chọn app" : paneName[pane], cx, cy + 56, paint);
        String err = friendlyError(stage[pane].error());
        paint.setColor(MUTED);
        paint.setTextSize(14);
        if (err.length() > 0) c.drawText(fit(err, 56), cx, cy + 78, paint);
        else if (panePkg[pane] == null) c.drawText("Chạm Apps để gán", cx, cy + 78, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    /** Rút gọn lỗi kỹ thuật của cầu nối ADB thành một dòng người dùng hiểu được. */
    private static String friendlyError(String err) {
        if (err == null || err.length() == 0) return "";
        String low = err.toLowerCase();
        if (low.contains("econnrefused") || low.contains(":5555") || low.contains("adb")
                || low.contains("chưa kết nối") || low.contains("connectexception")) {
            return "Cầu nối ADB bị ngắt — thử lại sau vài giây, hoặc dùng chế độ phản chiếu";
        }
        return err;
    }

    private void drawSeamHandle(Canvas c, Shell L) {
        if (DesktopLayout.paneCount(layoutMode) < 2) return;
        float sa = ov.seamAlpha(dragSeam);
        if (sa <= 0f) return;
        float[] ctr = new float[2];
        int kind = seamInfo(L, ctr);
        if (kind != 0) ov.drawSeam(c, kind == 1, ctr[0], ctr[1], sa);
    }

    // ======================= DOCK ĐỘNG =======================

    private static void bubbleFor(int edge, int w, int h, RectF out) {
        float t = DOCK_T;
        float m = DOCK_M;
        switch (edge) {
            case EDGE_LEFT:
                out.set(m, m, m + t, h - m);
                break;
            case EDGE_TOP:
                // chừa góc trên-phải cho nút menu ⋮ nổi của Govi trên xe
                out.set(m, m, w - m - CORNER_KEEP, m + t);
                break;
            case EDGE_RIGHT:
                out.set(w - m - t, m + CORNER_KEEP, w - m, h - m);
                break;
            default:
                out.set(m, h - m - t, w - m, h - m);
                break;
        }
    }

    /** Lề gần ngón tay nhất (chuẩn hoá theo kích thước để màn rộng không lệch về trên/dưới). */
    private static int nearestEdge(float x, float y, int w, int h) {
        float dl = x / w;
        float dr = (w - x) / w;
        float dt = y / h;
        float db = (h - y) / h;
        float best = db;
        int e = EDGE_BOTTOM;
        if (dl < best) { best = dl; e = EDGE_LEFT; }
        if (dt < best) { best = dt; e = EDGE_TOP; }
        if (dr < best) { e = EDGE_RIGHT; }
        return e;
    }

    private void putDock(int id, float l, float t, float r, float b) {
        dockRect[id].set(l, t, r, b);
        dockShown[id] = true;
    }

    /**
     * Xếp các thành phần trong bong bóng, giống thanh tác vụ Windows / Samsung DeX:
     * ứng dụng + công cụ hệ thống ở đầu trái (dock ngang) hoặc đáy (dock dọc);
     * đa phương tiện + đồng hồ ở đầu phải (dock ngang) hoặc đỉnh (dock dọc); giữa là vạch cầm để kéo.
     */
    private boolean hasNowPlaying() {
        NowPlaying.Info n = nowPlaying;
        return n.playing || (n.title != null && n.title.length() > 0 && !"Chưa phát".equals(n.title));
    }

    private List<String> favCache = new ArrayList<String>();
    private long favAt;

    /** App yêu thích (đã lọc app còn cài), cache ngắn để không đọc prefs mỗi lần chạm/vẽ. */
    private List<String> dockFavs() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - favAt > 400L) {
            favAt = now;
            List<String> src = DockConfig.favourites(app);
            List<String> out = new ArrayList<String>();
            for (int k = 0; k < src.size() && out.size() < FAV_MAX; k++) {
                if (find(src.get(k)) != null) out.add(src.get(k));
            }
            favCache = out;
        }
        return favCache;
    }

    private void layoutDockItems(RectF b, boolean vert) {
        for (int i = 0; i < D_COUNT; i++) {
            dockShown[i] = false;
            dockRect[i].setEmpty();
        }
        for (int i = 0; i < FAV_MAX; i++) dockFavPkg[i] = null;
        favFrame.setEmpty();
        favFrameShown = false;
        favLastId = -1;
        List<String> favs = dockFavs();
        float pad = 14f;
        float clockLen = vert ? 50f : 124f;
        boolean playing = hasNowPlaying();
        float total = vert ? b.height() : b.width();
        // Chọn cỡ nút: ưu tiên nút công cụ + đồng hồ, rồi khung app yêu thích (tối thiểu ~2 icon),
        // rồi mới tới điều khiển nhạc; thiếu chỗ thì thu nhỏ nút, cuối cùng chỉ giữ nút phát/tạm dừng.
        float[][] tiers = {{56f, 64f, 8f}, {48f, 56f, 6f}, {42f, 48f, 4f}};
        int tier = -1;
        for (int t = 0; t < tiers.length; t++) {
            float tb = tiers[t][0], tg = tiers[t][2], tbig = tiers[t][1];
            float sysLen = 5 * tb + 4 * tg + 14;
            float media = playing ? 2 * tb + tbig + 2 * tg + (vert ? 8 : 22) : 0f;
            // Điều khiển nhạc được ưu tiên: khi đang phát thì khung app yêu thích không đòi chỗ tối thiểu.
            float fmin = playing ? 0f : 72 + 2 * tb + tg;
            if (total - (2 * pad + sysLen + clockLen + 10 + media) >= fmin) {
                tier = t;
                break;
            }
        }
        int mediaMode = playing ? 2 : 0;   // 0 không · 1 chỉ phát/tạm dừng · 2 đủ 3 nút
        if (tier < 0) {
            tier = tiers.length - 1;
            float tb = tiers[tier][0], tg = tiers[tier][2], tbig = tiers[tier][1];
            float sysLen = 5 * tb + 4 * tg + 14;
            mediaMode = 0;
            if (playing && total - (2 * pad + sysLen + clockLen + 10 + tbig + (vert ? 8 : 22)) >= 0f) mediaMode = 1;
        }
        float btn = tiers[tier][0];
        float big = tiers[tier][1];
        float gp = tiers[tier][2];
        int[] sys = {D_APPS, D_VOICE, D_LAYOUT, D_KEYS, D_HUD};
        if (!vert) {
            float cy = b.centerY();
            float x = b.left + pad;
            for (int k = 0; k < sys.length; k++) {
                putDock(sys[k], x, cy - btn / 2, x + btn, cy + btn / 2);
                x += btn + gp + (k == 0 ? 14 : 0);
            }
            float sysEnd = x;
            float xr = b.right - pad;
            // Đồng hồ luôn hiện, nằm ngoài cùng bên phải.
            putDock(D_CLOCK, xr - 124, b.top, xr, b.bottom);
            xr -= 124 + 10;
            if (mediaMode == 2) {
                putDock(D_NEXT, xr - btn, cy - btn / 2, xr, cy + btn / 2);
                xr -= btn + gp;
                putDock(D_PLAY, xr - big, cy - big / 2, xr, cy + big / 2);
                xr -= big + gp;
                putDock(D_PREV, xr - btn, cy - btn / 2, xr, cy + btn / 2);
                xr -= btn + 22;
            } else if (mediaMode == 1) {
                putDock(D_PLAY, xr - big, cy - big / 2, xr, cy + big / 2);
                xr -= big + 22;
            }
            if (mediaMode > 0) {
                // Thẻ bài đang phát được ưu tiên hơn khung app yêu thích: khung này chỉ giữ tối thiểu ~2 icon
                // (còn lại vuốt được); thẻ thu hẹp dần (tối thiểu 150) thay vì biến mất khi có nhiều app yêu thích.
                float minFav = favs.isEmpty() ? 0f : (btn + gp) + 28f;
                float nowW = Math.min(250f, xr - sysEnd - 24 - minFav);
                if (nowW >= 150f) {
                    putDock(D_NOW, xr - nowW, b.top + 12, xr, b.bottom - 12);
                    xr -= nowW + 12;
                }
            }
            float rightStart = xr;
            // Khung riêng cho app yêu thích (vạch cầm ở đầu trái, phần còn lại là khung vuốt được).
            float fl = sysEnd + 6;
            float fr = rightStart - 6;
            if (fr - fl >= 60) {
                float left = fl;
                if (fr - fl >= 130) {
                    left = fl;   // không còn vạch cầm
                }
                favFrame.set(left, b.top + 10, fr, b.bottom - 10);
                favFrameShown = true;
                int fn = Math.min(favs.size(), FAV_MAX);
                float vw = favFrame.width() - 28;
                float content = fn > 0 ? fn * (btn + gp) - gp : 0f;
                favScrollMax = Math.max(0f, content - vw);
                if (favScroll > favScrollMax) favScroll = favScrollMax;
                if (favScroll < 0f) favScroll = 0f;
                float fx = favScrollMax > 0f ? favFrame.left + 14 - favScroll
                        : favFrame.centerX() - content / 2f;
                for (int k = 0; k < fn; k++) {
                    dockFavPkg[k] = favs.get(k);
                    putDock(D_FAV0 + k, fx, cy - btn / 2, fx + btn, cy + btn / 2);
                    fx += btn + gp;
                }
                favLastId = fn > 0 ? D_FAV0 + fn - 1 : -1;
            }
        } else {
            float cx = b.centerX();
            float y = b.top + pad;
            putDock(D_CLOCK, b.left, y, b.right, y + 50);
            y += 50 + 10;
            float mediaEnd = y;
            if (mediaMode == 2) {
                putDock(D_PREV, cx - btn / 2, y, cx + btn / 2, y + btn);
                y += btn + gp;
                putDock(D_PLAY, cx - big / 2, y, cx + big / 2, y + big);
                y += big + gp;
                putDock(D_NEXT, cx - btn / 2, y, cx + btn / 2, y + btn);
                mediaEnd = y + btn;
            } else if (mediaMode == 1) {
                putDock(D_PLAY, cx - big / 2, y, cx + big / 2, y + big);
                mediaEnd = y + big;
            }
            float yb = b.bottom - pad;
            for (int k = 0; k < sys.length; k++) {
                putDock(sys[k], cx - btn / 2, yb - btn, cx + btn / 2, yb);
                yb -= btn + gp + (k == 0 ? 14 : 0);
            }
            float sysTop = yb;
            float ft = mediaEnd + 8;
            float fb = sysTop - 6;
            if (fb - ft >= 60) {
                float top = ft;
                if (fb - ft >= 130) {
                    top = ft;   // không còn vạch cầm
                }
                favFrame.set(b.left + 8, top, b.right - 8, fb);
                favFrameShown = true;
                int fn = Math.min(favs.size(), FAV_MAX);
                float vh = favFrame.height() - 28;
                float content = fn > 0 ? fn * (btn + gp) - gp : 0f;
                favScrollMax = Math.max(0f, content - vh);
                if (favScroll > favScrollMax) favScroll = favScrollMax;
                if (favScroll < 0f) favScroll = 0f;
                float fy = favScrollMax > 0f ? favFrame.top + 14 - favScroll
                        : favFrame.centerY() - content / 2f;
                for (int k = 0; k < fn; k++) {
                    dockFavPkg[k] = favs.get(k);
                    putDock(D_FAV0 + k, cx - btn / 2, fy, cx + btn / 2, fy + btn);
                    fy += btn + gp;
                }
                favLastId = fn > 0 ? D_FAV0 + fn - 1 : -1;
            }
        }
    }

    private int hitDockId(float x, float y, Shell L) {
        layoutDockItems(L.bubble, L.vertical);
        int[] order = {D_PLAY, D_PREV, D_NEXT, D_APPS, D_VOICE, D_LAYOUT, D_KEYS, D_HUD,
                D_FAV0, D_FAV0 + 1, D_FAV0 + 2, D_FAV0 + 3, D_FAV0 + 4, D_FAV0 + 5, D_GRIP, D_NOW};
        for (int k = 0; k < order.length; k++) {
            int id = order[k];
            if (!dockShown[id]) continue;
            if (id >= D_FAV0 && id < D_FAV0 + FAV_MAX && !favFrame.contains(x, y)) continue;   // chỉ phần nhìn thấy trong khung
            RectF hr = dockRect[id];
            if (x >= hr.left - 6 && x <= hr.right + 6 && y >= hr.top - 6 && y <= hr.bottom + 6) return id;
        }
        return -1;
    }

    /** Trợ lý giọng nói của điện thoại (không có cơ chế trợ lý riêng trong app): ACTION_VOICE_COMMAND. */
    private void startVoice() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    // Android 10+ chặn mở activity từ nền: nhờ cầu nối ADB mở thay nếu có.
                    if (android.os.Build.VERSION.SDK_INT >= 29
                            && com.phamlehoan.goviauto.adb.ShellBridge.isReady()) {
                        com.phamlehoan.goviauto.adb.ShellBridge.shell(
                                "am start -a android.intent.action.VOICE_COMMAND >/dev/null 2>&1; echo ok", 6000);
                        return;
                    }
                } catch (Throwable ignored) {
                }
                try {
                    Intent i = new Intent(Intent.ACTION_VOICE_COMMAND);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    app.startActivity(i);
                } catch (Throwable ignored) {
                }
            }
        }, "jarvis-aa-voice");
        t.setDaemon(true);
        t.start();
    }

    private String handleDockTap(int x, int y, Shell L) {
        int hitId = hitDockId(x, y, L);
        if (hitId >= 0 && hitId != D_GRIP && customizing) {
            customizing = false;
            favAt = 0L;
            sizesDirty = true;
        }
        if (hitId >= D_FAV0 && hitId < D_FAV0 + FAV_MAX) {
            String pkg = dockFavPkg[hitId - D_FAV0];
            if (pkg == null) return "Dock";
            if (DesktopPrefs.mirrorMode(app)) return "Chế độ phản chiếu không mở app riêng";
            Item it = find(pkg);
            String label = it != null ? it.label : pkg;
            picker = false;
            layoutPicker = false;
            kbOpen = false;
            assign(focus, pkg, label);
            if (MAPS.equals(pkg)) CarMirror.select(1);
            else if (YOUTUBE.equals(pkg)) CarMirror.select(2);
            sizesDirty = true;
            return label;
        }
        switch (hitId) {
            case D_PREV:
                NowPlaying.skip(app, false);
                return "Bài trước";
            case D_PLAY:
            case D_NOW:
                if (NowPlaying.playPause(app)) {
                    nowPlaying.playing = !nowPlaying.playing;   // đổi icon ngay, không đợi phiên nhạc báo lại
                    playHoldUntil = System.currentTimeMillis() + 1500L;
                }
                return nowPlaying.playing ? "Phát" : "Tạm dừng";
            case D_NEXT:
                NowPlaying.skip(app, true);
                return "Bài sau";
            case D_LAYOUT:
                layoutPicker = !layoutPicker;
                gapMenu = false;
                picker = false;
                return layoutPicker ? "Chọn bố cục" : "";
            case D_VOICE:
                layoutPicker = false;
                startVoice();
                return "Trợ lý giọng nói";
            case D_HUD:
                layoutPicker = false;
                if (DesktopPrefs.mirrorMode(app)) return "HUD không dùng được ở chế độ phản chiếu";
                if (AaKeepAliveActivity.isWanted()) {
                    AaKeepAliveActivity.dismiss(app);
                    return "Tắt HUD";
                }
                AaKeepAliveActivity.ensure(app);
                return "Bật HUD";
            case D_KEYS:
                paneKb = !paneKb;
                if (paneKb) {
                    picker = false;
                    kbOpen = false;
                    layoutPicker = false;
                    gapMenu = false;
                }
                return paneKb ? "Bàn phím" : "";
            case D_APPS:
                picker = !picker;
                if (picker) {
                    pickerQuery = "";
                    kbOpen = false;
                    paneKb = false;
                    pickerScroll = 0;
                }
                layoutPicker = false;
                gapMenu = false;
                return picker ? "Danh sách app" : "";
            default:
                return "Dock";
        }
    }

    /** Mở màn Tùy chỉnh dock (từ danh sách app). */
    private void openCustomize() {
        List<DockCustomize.Entry> list = new ArrayList<DockCustomize.Entry>();
        List<Item> src = apps;
        for (int k = 0; k < src.size(); k++) {
            Item it = src.get(k);
            if (AppStage.MIRROR.equals(it.pkg)) continue;
            list.add(new DockCustomize.Entry(it.pkg, it.label, it.icon));
        }
        customize.open(list);
        customizing = true;
        picker = false;
        kbOpen = false;
        layoutPicker = false;
    }

    // ======================= ĐIỀU KHIỂN TỪNG Ô (TileOverlay) =======================

    private boolean allPanesEmpty() {
        int n = DesktopLayout.paneCount(layoutMode);
        for (int i = 0; i < n; i++) {
            if (panePkg[i] != null) return false;
        }
        return true;
    }

    private boolean zoomAvailable(int pane) {
        return panePkg[pane] != null && !AppStage.MIRROR.equals(panePkg[pane]);
    }

    /** @return 0 không có khe, 1 hai ô cạnh nhau, 2 hai ô trên-dưới; out = tâm khe. */
    private int seamInfo(Shell L, float[] out) {
        if (DesktopLayout.paneCount(layoutMode) < 2) return 0;
        float g = L.gap / 2f;
        switch (seamKind) {
            case 1:
                out[0] = paneRect[0].right + g;
                out[1] = (L.contentT + L.contentB) / 2f;
                return 1;
            case 2:
                if (!DesktopLayout.isVerticalSeam(layoutMode)) return 0;
                out[0] = (L.contentL + L.contentR) / 2f;
                out[1] = paneRect[0].bottom + g;
                return 2;
            case 3:
                if (layoutMode != DesktopLayout.BIG_LEFT_2) return 0;
                out[0] = (paneRect[1].left + L.contentR) / 2f;
                out[1] = paneRect[1].bottom + g;
                return 2;
            case 4:
                if (layoutMode != DesktopLayout.GRID_2X2) return 0;
                out[0] = (L.contentL + L.contentR) / 2f;
                out[1] = paneRect[0].bottom + g;
                return 2;
            case SEAM_FREE: {
                if (layoutMode != DesktopLayout.FREE || freeSeamNode == null) return 0;
                float[] q = new float[4];
                if (!FreeLayout.rectOf(freeRoot, freeSeamNode, L.contentL, L.contentT, L.contentR, L.contentB,
                        L.gap, q)) return 0;
                if (freeSeamNode.sideBySide) {
                    out[0] = q[0] + (q[2] - q[0] - L.gap) * freeSeamNode.ratio + g;
                    out[1] = (q[1] + q[3]) / 2f;
                    return 1;
                }
                out[0] = (q[0] + q[2]) / 2f;
                out[1] = q[1] + (q[3] - q[1] - L.gap) * freeSeamNode.ratio + g;
                return 2;
            }
            default:
                return 0;
        }
    }

    private String seamTap(int x, int y, Shell L) {
        float[] ctr = new float[2];
        if (seamInfo(L, ctr) == 0) return "";
        if (ov.seamVisibleAtDown() && ov.hitSwap(ctr[0], ctr[1], x, y)
                && ov.hitSwap(ctr[0], ctr[1], downX, downY)) {
            int n = DesktopLayout.paneCount(layoutMode);
            int b = focus > 0 && focus < n ? focus : 1;
            if (seamKind == 3) swapPanes(1, 2);
            else if (seamKind == 4) swapPanes(0, 2);
            else if (seamKind == 2) swapPanes(0, 1);
            else swapPanes(0, b);
            ov.hide();
            return "Đã đổi chỗ ô";
        }
        ov.pokeSeam();
        return "";
    }

    /** Đổi chỗ hai ô (app, tên, màn hình ảo, mức zoom đi cùng nhau). */
    private void swapPanes(int a, int b) {
        if (a == b || a < 0 || b < 0 || a >= MAX_PANE || b >= MAX_PANE) return;
        String p = panePkg[a];
        panePkg[a] = panePkg[b];
        panePkg[b] = p;
        String nm = paneName[a];
        paneName[a] = paneName[b];
        paneName[b] = nm;
        AppStage s = stage[a];
        stage[a] = stage[b];
        stage[b] = s;
        ov.swapZoom(a, b);
        sizesDirty = true;
    }

    /** Ô này thành ô DUY NHẤT trên màn hình (giữ app của nó). */
    private void soloPane(int pane) {
        if (pane != 0) swapPanes(pane, 0);
        focus = 0;
        setLayoutMode(DesktopLayout.SINGLE);
    }

    /** Nút Quay lại của riêng app trong ô (phím BACK gửi đúng màn hình ảo; ô phản chiếu dùng Trợ năng). */
    private void tileBack(final int pane) {
        if (AppStage.MIRROR.equals(panePkg[pane])) {
            if (!GoviAccessibilityService.back()) stage[pane].setHint("Bật Trợ năng Govi Auto để dùng nút Quay lại");
            return;
        }
        final int id = stage[pane].displayId();
        if (id < 0) return;
        try {
            keySender.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        com.phamlehoan.goviauto.adb.ShellBridge.shell("input -d " + id + " keyevent 4", 4000);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /** Chạm nhả (không kéo) trúng nút lớn giữa màn hoặc nút của ô đang chọn. @return null nếu không trúng. */
    private String overlayTap(int x, int y, Shell L) {
        int n = DesktopLayout.paneCount(layoutMode);
        if (allPanesEmpty()) {
            float cx = (L.contentL + L.contentR) / 2f;
            float cy = (L.contentT + L.contentB) / 2f;
            if (ov.hitCenter(cx, cy, x, y) && ov.hitCenter(cx, cy, downX, downY)) {
                focus = 0;
                picker = true;
                markListOpened();
                pickerQuery = "";
                kbOpen = false;
                paneKb = false;
                pickerScroll = 0;
                layoutPicker = false;
                gapMenu = false;
                return "Danh sách app";
            }
        }
        if (!ov.tileVisibleAtDown() || focus >= n) return null;
        RectF r = paneRect[focus];
        boolean zoomOn = zoomAvailable(focus);
        int h = ov.hit(r, x, y, zoomOn);
        if (h == TileOverlay.H_NONE || h != ov.hit(r, downX, downY, zoomOn)) return null;
        downPane = -1;
        ov.poke();
        switch (h) {
            case TileOverlay.H_APPS:
                pickerQuery = "";
                picker = false;
                layoutPicker = false;
                gapMenu = false;
                paneKb = false;
                kbOpen = false;
                ov.openPicker(focus);
                markListOpened();
                return "Chọn app cho ô " + (focus + 1);
            case TileOverlay.H_HANDLE:
                return "";   // chạm tay nắm không làm gì; chỉ kéo mới đổi chỗ ô
            case TileOverlay.H_BACK:
                tileBack(focus);
                return "Quay lại";
            case TileOverlay.H_STAR:
                soloPane(focus);
                return "Chỉ một ô";
            case TileOverlay.H_ZOOM_OUT:
                return "Phóng " + ov.stepZoom(focus, -1) + "%";
            default:
                return "Phóng " + ov.stepZoom(focus, 1) + "%";
        }
    }

    /** Cảm ứng khi danh sách app trong ô đang mở: cuộn, chọn app (mở đúng ô đó), hoặc đóng. */
    private String tilePickerTouch(int action, int x, int y, Shell L) {
        int pane = ov.pickerPane();
        if (pane < 0 || pane >= DesktopLayout.paneCount(layoutMode)) {
            ov.closePicker();
            return "";
        }
        RectF r = paneRect[pane];
        Shell O = overlayShell(L);
        int lx = x - (int) L.ovL;
        int ly = y - (int) L.ovT;
        boolean kbHit = kbOpen && ly >= O.h - KB_H && ly <= O.h && lx >= 0 && lx <= O.w;
        boolean kbDown = kbOpen && (downY - (int) L.ovT) >= O.h - KB_H;
        if (action == 0) {
            downX = x;
            downY = y;
            lastTouchY = y;
            ov.pickerResetMoved();
            return "";
        }
        if (kbDown && action == 2) return "";
        if (kbHit && action == 1) {
            tileKbKey(lx, ly, O);
            return "";
        }
        if (action == 2) {
            if (Math.abs(y - downY) > 16 || Math.abs(x - downX) > 16) ov.pickerMarkMoved();
            List<Item> list = pickerList();
            ov.pickerScroll(lastTouchY - y, r, list.size());
            lastTouchY = y;
            return "";
        }
        if (action != 1) return "";
        if (ov.pickerMoved()) {
            ov.pickerResetMoved();
            return "";
        }
        List<Item> list = pickerList();
        int idx = ov.pickerHit(r, x, y, list.size());
        if (idx == TileOverlay.PICK_SEARCH) {
            kbOpen = !kbOpen;
            return "Tìm app";
        }
        if (idx == TileOverlay.PICK_CLOSE || !r.contains(x, y)) {
            ov.closePicker();
            kbOpen = false;
            pickerQuery = "";
            return "";
        }
        if (idx >= 0) {
            Item hit = list.get(idx);
            focus = pane;
            assign(pane, hit.pkg, hit.label);
            ov.closePicker();
            kbOpen = false;
            pickerQuery = "";
            sizesDirty = true;
            if (MAPS.equals(hit.pkg)) CarMirror.select(1);
            else if (YOUTUBE.equals(hit.pkg)) CarMirror.select(2);
        }
        return "";
    }

    /** Phím bấm trên bàn phím canvas khi tìm app trong danh sách của ô. */
    private void tileKbKey(int x, int y, Shell O) {
        List<Key> keys = kbKeys(O, false);
        for (int i = 0; i < keys.size(); i++) {
            Key k = keys.get(i);
            if (!k.r.contains(x, y)) continue;
            switch (k.type) {
                case K_BACK:
                    if (pickerQuery.length() > 0) pickerQuery = pickerQuery.substring(0, pickerQuery.length() - 1);
                    break;
                case K_SPACE:
                    if (pickerQuery.length() > 0 && !pickerQuery.endsWith(" ")) pickerQuery += " ";
                    break;
                case K_CLEAR:
                    pickerQuery = "";
                    break;
                case K_DONE:
                    kbOpen = false;
                    break;
                default:
                    if (pickerQuery.length() < 30) pickerQuery += k.label;
                    break;
            }
            ov.openPicker(ov.pickerPane());   // về đầu danh sách
            return;
        }
    }

    private void drawTileUi(Canvas c, Shell L) {
        int n = DesktopLayout.paneCount(layoutMode);
        // Bấm giữ ≥0,5 s không nhúc nhích trên ô → hiện nút/khung của ô (tự ẩn sau ~3,5 s).
        if (pressing && !pressFar && !pressFired && !dockDown && !dragSeam && downPane >= 0
                && downPane < n && !ov.pickerOpen()
                && android.os.SystemClock.uptimeMillis() - dockDownAt >= 500L) {
            pressFired = true;
            focus = downPane;
            ov.poke();
        }
        ov.persist(panePkg, paneName);
        if (ov.pickerOpen() && ov.pickerPane() >= n) ov.closePicker();
        boolean empty = allPanesEmpty();
        if (empty && !picker && !layoutPicker && !gapMenu && !ov.pickerOpen()) {
            ov.drawCenterButton(c, (L.contentL + L.contentR) / 2f, (L.contentT + L.contentB) / 2f);
        }
        if (ov.dragging() && ov.dragFrom() >= 0 && ov.dragFrom() < n) {
            int from = ov.dragFrom();
            RectF target = null;
            for (int i = 0; i < n; i++) {
                if (i != from && paneRect[i].contains(dragLastX(), dragLastY())) target = paneRect[i];
            }
            ov.drawDrag(c, paneRect[from], target, paneName[from]);
        }
        if (focus < n && !ov.pickerOpen() && !ov.dragging()) {
            ov.drawTile(c, paneRect[focus], ov.zoom(focus), zoomAvailable(focus));
        }
        if (ov.pickerOpen()) {
            List<Item> list = pickerList();
            List<String> labels = new ArrayList<String>(list.size());
            List<Bitmap> icons = new ArrayList<Bitmap>(list.size());
            for (int i = 0; i < list.size(); i++) {
                labels.add(list.get(i).label);
                icons.add(list.get(i).icon);
            }
            ov.drawPicker(c, paneRect[ov.pickerPane()], "Chọn app cho ô " + (ov.pickerPane() + 1),
                    pickerQuery, kbOpen, labels, icons);
            if (kbOpen) {
                Shell O = overlayShell(L);
                c.save();
                c.translate(L.ovL, L.ovT);
                c.clipRect(0, 0, O.w, O.h);
                drawKeyboard(c, O, false);
                c.restore();
            }
        }
    }

    private float dragLastX() {
        return ov.dragX();
    }

    private float dragLastY() {
        return ov.dragY();
    }

    private void swapFocusPanes() {
        int a = focus;
        int b = (focus + 1) % Math.max(2, DesktopLayout.paneCount(layoutMode));
        String p0 = panePkg[a], p1 = panePkg[b];
        String n0 = paneName[a], n1 = paneName[b];
        panePkg[a] = p1;
        panePkg[b] = p0;
        paneName[a] = n1;
        paneName[b] = n0;
        sizesDirty = true;
    }

    private String handleGapMenu(int x, int y, Shell L) {
        float cx = L.w / 2f;
        float cy = (L.contentT + L.contentB) / 2f;
        float bw = 160, bh = 52, gap = 12;
        float top = cy - (bh * 3 + gap * 2) / 2f;
        if (inBox(x, y, cx - bw / 2, top, bw, bh)) {
            swapFocusPanes();
            return "Đổi chỗ các ô";
        }
        if (inBox(x, y, cx - bw / 2, top + bh + gap, bw, bh)) {
            layoutPicker = true;
            return "Chọn bố cục";
        }
        if (inBox(x, y, cx - bw / 2, top + 2 * (bh + gap), bw, bh)) {
            split = 0.5f;
            DesktopPrefs.setSplit(app, split);
            sizesDirty = true;
            return "Chia đều";
        }
        return "";
    }

    private static boolean inBox(float x, float y, float l, float t, float w, float h) {
        return x >= l && x <= l + w && y >= t && y <= t + h;
    }

    private static int argb(float a, int rgb) {
        int al = Math.max(0, Math.min(255, (int) (a * 255f)));
        return (al << 24) | (rgb & 0xFFFFFF);
    }

    private void drawDock(Canvas c, int w, int h, Shell L) {
        refreshNowPlaying();
        float a = dockDragging ? 0.45f : 1f;
        if (dockDragging) drawSnapZones(c, w, h);
        drawBubble(c, L.bubble, a);
        layoutDockItems(L.bubble, L.vertical);
        drawDockItems(c, L.bubble, L.vertical, a);
        if (dockDragging) {
            // Ngón tay: vòng cam; bong bóng sẽ bám vào lề gần nhất khi thả.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(argb(0.30f, 0xFF6A2A));
            c.drawCircle(dragX, dragY, 44, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3);
            paint.setColor(ORANGE);
            c.drawCircle(dragX, dragY, 44, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    /** Bong bóng kính mờ: nền bán trong suốt, bo cong, viền sáng mảnh, bóng đổ mềm. */
    private void drawBubble(Canvas c, RectF b, float a) {
        float r = Math.min(b.width(), b.height()) * 0.46f;
        paint.setStyle(Paint.Style.FILL);
        // quầng sáng nhẹ phía sau để thấy được độ trong suốt
        float cx = b.centerX();
        float cy = b.centerY();
        float glow = Math.max(b.width(), b.height()) * 0.55f;
        paint.setShader(new android.graphics.RadialGradient(cx, cy, glow,
                argb(0.20f * a, 0xFF6A2A), 0x00FF6A2A, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(b.left - 40, b.top - 40, b.right + 40, b.bottom + 40, paint);
        paint.setShader(null);
        // bóng đổ giả (nhiều lớp mờ dần)
        for (int i = 5; i >= 1; i--) {
            rect.set(b.left - i * 3, b.top - i * 3 + 4, b.right + i * 3, b.bottom + i * 3 + 4);
            paint.setColor(argb(a * (0.060f - i * 0.009f), 0x000000));
            c.drawRoundRect(rect, r + i * 3, r + i * 3, paint);
        }
        // thân kính
        paint.setShader(new android.graphics.LinearGradient(b.left, b.top, b.left, b.bottom,
                argb(0.80f * a, 0x30303C), argb(0.66f * a, 0x15151D), android.graphics.Shader.TileMode.CLAMP));
        c.drawRoundRect(b, r, r, paint);
        // ánh sáng phản chiếu nửa trên
        paint.setShader(new android.graphics.LinearGradient(b.left, b.top, b.left, b.centerY(),
                argb(0.16f * a, 0xFFFFFF), argb(0.0f, 0xFFFFFF), android.graphics.Shader.TileMode.CLAMP));
        c.drawRoundRect(b, r, r, paint);
        paint.setShader(null);
        // viền
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.6f);
        paint.setColor(argb(0.22f * a, 0xFFFFFF));
        c.drawRoundRect(b, r, r, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawSnapZones(Canvas c, int w, int h) {
        int near = nearestEdge(dragX, dragY, w, h);
        RectF z = new RectF();
        for (int e = 0; e < 4; e++) {
            bubbleFor(e, w, h, z);
            z.inset(-4, -4);
            float r = Math.min(z.width(), z.height()) * 0.5f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(e == near ? argb(0.28f, 0xFF6A2A) : argb(0.06f, 0xFFFFFF));
            c.drawRoundRect(z, r, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(e == near ? 3f : 1.5f);
            paint.setColor(e == near ? ORANGE : argb(0.20f, 0xFFFFFF));
            c.drawRoundRect(z, r, r, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(INK);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(22);
        c.drawText("Thả để đặt dock ở lề này", w / 2f, h / 2f, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    /** Nền riêng cho một cụm nút (gộp các nút đang hiện), bo tròn kiểu viên thuốc. */
    private void drawGroupPlate(Canvas c, float a, int... ids) {
        RectF u = new RectF();
        boolean any = false;
        for (int i = 0; i < ids.length; i++) {
            if (!dockShown[ids[i]]) continue;
            if (!any) u.set(dockRect[ids[i]]);
            else u.union(dockRect[ids[i]]);
            any = true;
        }
        if (!any) return;
        u.inset(-7, -7);
        float rad = Math.min(u.width(), u.height()) * 0.5f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(argb(0.22f * a, 0x000000));
        c.drawRoundRect(u, rad, rad, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.2f);
        paint.setColor(argb(0.14f * a, 0xFFFFFF));
        c.drawRoundRect(u, rad, rad, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawDockItems(Canvas c, RectF b, boolean vert, float a) {
        drawGroupPlate(c, a, D_PREV, D_PLAY, D_NEXT);              // cụm điều khiển media
        drawGroupPlate(c, a, D_VOICE, D_LAYOUT, D_KEYS, D_HUD);    // cụm công cụ
        drawFavFrame(c, a);                                        // khung app yêu thích
        for (int id = 0; id < D_COUNT; id++) {
            if (!dockShown[id]) continue;
            RectF r = dockRect[id];
            if (id >= D_FAV0) {
                if (favFrameShown) {
                    c.save();
                    clipFav(c);
                    drawFav(c, id, r, a);
                    c.restore();
                    if (id == favLastId) drawFavFades(c, vert, a);
                }
                continue;
            }
            float cx = r.centerX();
            float cy = r.centerY();
            switch (id) {
                case D_CLOCK:
                    drawDockClock(c, r, vert, a);
                    break;
                case D_NOW:
                    drawNowCard(c, r, a);
                    break;
                case D_GRIP: {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(argb(0.30f * a, 0xFFFFFF));
                    if (vert) rect.set(cx - 3, cy - 20, cx + 3, cy + 20);
                    else rect.set(cx - 20, cy - 3, cx + 20, cy + 3);
                    c.drawRoundRect(rect, 3, 3, paint);
                    break;
                }
                default: {
                    boolean play = id == D_PLAY;
                    boolean on = (id == D_LAYOUT && layoutPicker) || (id == D_APPS && picker) || (id == D_KEYS && paneKb)
                            || (id == D_HUD && AaKeepAliveActivity.isWanted());
                    float rad = r.width() / 2f;
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(play ? argb(a, 0xFF6A2A) : (on ? argb(0.30f * a, 0xFF6A2A) : argb(0.10f * a, 0xFFFFFF)));
                    c.drawCircle(cx, cy, rad, paint);
                    if (on) {
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setStrokeWidth(2.2f);
                        paint.setColor(argb(a, 0xFF6A2A));
                        c.drawCircle(cx, cy, rad - 1, paint);
                        paint.setStyle(Paint.Style.FILL);
                    }
                    int col = play ? 0xFF1A0E08 : (on ? ORANGE : INK);
                    drawDockIcon(c, id, cx, cy, rad * 0.46f, a < 1f ? argb(a, col) : col);
                }
            }
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    /** Cắt vùng vẽ app yêu thích theo viên thuốc của khung (thụt 6 px), không tràn ra ngoài. */
    private void clipFav(Canvas c) {
        rect.set(favFrame);
        rect.inset(6f, 6f);
        float rad = Math.min(rect.width(), rect.height()) * 0.5f;
        clip.reset();
        clip.addRoundRect(rect, rad, rad, Path.Direction.CW);
        c.clipPath(clip);
    }

    /** Khung viên thuốc bao quanh vùng app yêu thích (luôn vẽ, kể cả khi trống). */
    private void drawFavFrame(Canvas c, float a) {
        if (!favFrameShown) return;
        float rad = Math.min(favFrame.width(), favFrame.height()) * 0.5f;
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(argb(0.22f * a, 0x000000));
        c.drawRoundRect(favFrame, rad, rad, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.4f);
        paint.setColor(argb(0.22f * a, 0xFFFFFF));
        c.drawRoundRect(favFrame, rad, rad, paint);
        paint.setStyle(Paint.Style.FILL);
        if (favLastId < 0) {
            paint.setColor(argb(0.45f * a, 0xFFFFFF));
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(14);
            if (favFrame.width() >= favFrame.height()) {
                c.drawText("App yêu thích", favFrame.centerX(), favFrame.centerY() + 5, paint);
            }
            paint.setTextAlign(Paint.Align.LEFT);
        }
    }

    /** Mờ dần ở mép bị cắt để gợi ý còn app phía đó. */
    private void drawFavFades(Canvas c, boolean vert, float a) {
        if (favScrollMax <= 0f) return;
        float f = 30f;
        int solid = argb(0.85f * a, 0x15151D);
        int clear = argb(0f, 0x15151D);
        c.save();
        clip.reset();
        float rad = Math.min(favFrame.width(), favFrame.height()) * 0.5f;
        clip.addRoundRect(favFrame, rad, rad, Path.Direction.CW);
        c.clipPath(clip);
        paint.setStyle(Paint.Style.FILL);
        if (favScroll > 1f) {
            if (vert) {
                paint.setShader(new android.graphics.LinearGradient(0, favFrame.top, 0, favFrame.top + f,
                        solid, clear, android.graphics.Shader.TileMode.CLAMP));
                c.drawRect(favFrame.left, favFrame.top, favFrame.right, favFrame.top + f, paint);
            } else {
                paint.setShader(new android.graphics.LinearGradient(favFrame.left, 0, favFrame.left + f, 0,
                        solid, clear, android.graphics.Shader.TileMode.CLAMP));
                c.drawRect(favFrame.left, favFrame.top, favFrame.left + f, favFrame.bottom, paint);
            }
        }
        if (favScroll < favScrollMax - 1f) {
            if (vert) {
                paint.setShader(new android.graphics.LinearGradient(0, favFrame.bottom - f, 0, favFrame.bottom,
                        clear, solid, android.graphics.Shader.TileMode.CLAMP));
                c.drawRect(favFrame.left, favFrame.bottom - f, favFrame.right, favFrame.bottom, paint);
            } else {
                paint.setShader(new android.graphics.LinearGradient(favFrame.right - f, 0, favFrame.right, 0,
                        clear, solid, android.graphics.Shader.TileMode.CLAMP));
                c.drawRect(favFrame.right - f, favFrame.top, favFrame.right, favFrame.bottom, paint);
            }
        }
        paint.setShader(null);
        c.restore();
    }

    /** Nút app yêu thích: biểu tượng app trong vòng tròn, viền cam nếu đang mở ở một ô. */
    private void drawFav(Canvas c, int id, RectF r, float a) {
        String pkg = dockFavPkg[id - D_FAV0];
        if (pkg == null) return;
        float cx = r.centerX();
        float cy = r.centerY();
        float rad = r.width() / 2f;
        boolean active = false;
        int n = DesktopLayout.paneCount(layoutMode);
        for (int k = 0; k < n; k++) {
            if (pkg.equals(panePkg[k])) active = true;
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(active ? argb(0.30f * a, 0xFF6A2A) : argb(0.10f * a, 0xFFFFFF));
        c.drawCircle(cx, cy, rad, paint);
        if (active) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.2f);
            paint.setColor(argb(a, 0xFF6A2A));
            c.drawCircle(cx, cy, rad - 1, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        Item it = find(pkg);
        float s = rad * 1.45f;
        rect.set(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f);
        if (it != null && it.icon != null) {
            paint.setColor(0xFFFFFFFF);
            paint.setAlpha(Math.max(0, Math.min(255, (int) (a * 255f))));
            c.drawBitmap(it.icon, null, rect, paint);
            paint.setAlpha(255);
        } else {
            paint.setColor(argb(a, INK));
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(24);
            String l = it == null || it.label.length() == 0 ? "?" : it.label.substring(0, 1);
            c.drawText(l, cx, cy + 8, paint);
            paint.setTextAlign(Paint.Align.LEFT);
        }
    }

    private static final String[] DOW = {"CN", "T2", "T3", "T4", "T5", "T6", "T7"};

    private static String dateFull(Date d) {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.setTime(d);
        return DOW[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1] + ", "
                + new SimpleDateFormat("dd/MM/yyyy", Locale.US).format(d);
    }

    /** Bề rộng chữ giờ (đậm) ở cỡ chữ cho trước, để chỉnh ngày bằng đúng chiều dài đó. */
    private float clockWidth(float size, Date now) {
        float old = paint.getTextSize();
        boolean bold = paint.isFakeBoldText();
        paint.setFakeBoldText(true);
        paint.setTextSize(size);
        float w = paint.measureText(clock.format(now));
        paint.setTextSize(old);
        paint.setFakeBoldText(bold);
        return w;
    }

    private void drawDockClock(Canvas c, RectF r, boolean vert, float a) {
        Date now = new Date();
        paint.setStyle(Paint.Style.FILL);
        paint.setFakeBoldText(true);
        paint.setColor(argb(a, INK));
        if (vert) {
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(24);
            c.drawText(clock.format(now), r.centerX(), r.top + 26, paint);
            paint.setFakeBoldText(false);
            paint.setColor(argb(a, MUTED));
            String dv = new SimpleDateFormat("dd/MM", Locale.US).format(now);
            paint.setTextSize(12);
            float tv = clockWidth(24f, now);
            float dvw = paint.measureText(dv);
            if (dvw > 0) paint.setTextSize(Math.max(9f, Math.min(16f, 12f * tv / dvw)));
            c.drawText(dv, r.centerX(), r.top + 44, paint);
        } else {
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setTextSize(36);
            c.drawText(clock.format(now), r.left, r.centerY() + 4, paint);
            paint.setFakeBoldText(false);
            paint.setColor(argb(a, MUTED));
            // Ngày đầy đủ (thứ, ngày/tháng/năm), co chữ cho dài đúng bằng đồng hồ.
            String ds = dateFull(now);
            paint.setTextSize(14);
            float tw = clockWidth(36f, now);
            float dw = paint.measureText(ds);
            if (dw > 0) paint.setTextSize(Math.max(9f, Math.min(18f, 14f * tw / dw)));
            c.drawText(ds, r.left, r.centerY() + 26, paint);
        }
        paint.setFakeBoldText(false);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawNowCard(Canvas c, RectF r, float a) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(argb(0.10f * a, 0xFFFFFF));
        c.drawRoundRect(r, 16, 16, paint);
        float midY = r.centerY();
        float ix = r.left + 24;
        paint.setColor(nowPlaying.playing ? argb(a, 0xFF6A2A) : argb(a, 0x66666F));
        float[] hs = {0.35f, 0.7f, 0.5f};
        float base = midY + r.height() * 0.2f;
        for (int k = 0; k < 3; k++) {
            float bh = r.height() * 0.42f * hs[k];
            float bx = ix - 12 + k * 9;
            c.drawRoundRect(bx, base - bh, bx + 5, base, 2, 2, paint);
        }
        float tx = r.left + 50;
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setFakeBoldText(true);
        paint.setColor(argb(a, INK));
        paint.setTextSize(17);
        boolean hasArtist = nowPlaying.artist != null && nowPlaying.artist.length() > 0;
        float tw = r.right - tx - 14;
        c.drawText(fitWidth(nowPlaying.title, tw), tx, hasArtist ? midY - 2 : midY + 6, paint);
        paint.setFakeBoldText(false);
        if (hasArtist) {
            paint.setColor(argb(a, MUTED));
            paint.setTextSize(13);
            c.drawText(fitWidth(nowPlaying.artist, tw), tx, midY + 18, paint);
        }
    }

    /** Biểu tượng nút dock vẽ bằng Path — không phụ thuộc font/emoji trên màn xe. */
    private void drawDockIcon(Canvas c, int id, float cx, float cy, float r, int color) {
        paint.setColor(color);
        paint.setStyle(Paint.Style.FILL);
        Path p = new Path();
        switch (id) {
            case D_PREV:
            case D_NEXT: {
                // Tam giác + vạch, bo tròn góc (nét dày kèm join tròn).
                float s = id == D_PREV ? -1f : 1f;
                float k = r * 0.12f;
                paint.setStyle(Paint.Style.FILL_AND_STROKE);
                paint.setStrokeWidth(k * 2);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setStrokeCap(Paint.Cap.ROUND);
                float tipX = cx + s * r * 0.85f;
                float backX = cx - s * r * 0.45f;
                p.moveTo(backX, cy - r * 0.72f + k);
                p.lineTo(backX, cy + r * 0.72f - k);
                p.lineTo(tipX - s * k, cy);
                p.close();
                c.drawPath(p, paint);
                float barX = cx + s * r * 0.95f;
                c.drawLine(barX, cy - r * 0.72f, barX, cy + r * 0.72f, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setStrokeCap(Paint.Cap.BUTT);
                paint.setStrokeJoin(Paint.Join.MITER);
                break;
            }
            case D_PLAY: {
                float k = r * 0.14f;
                paint.setStyle(Paint.Style.FILL_AND_STROKE);
                paint.setStrokeWidth(k * 2);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setStrokeCap(Paint.Cap.ROUND);
                if (nowPlaying.playing) {
                    // Pause: hai thanh bo tròn
                    float hh = r * 0.78f - k;
                    float gx = r * 0.36f;
                    c.drawLine(cx - gx, cy - hh, cx - gx, cy + hh, paint);
                    c.drawLine(cx + gx, cy - hh, cx + gx, cy + hh, paint);
                } else {
                    // Play: tam giác bo góc, lệch nhẹ về phải cho cân mắt
                    float ox = r * 0.08f;
                    p.moveTo(cx - r * 0.5f + ox + k, cy - r * 0.8f + k);
                    p.lineTo(cx - r * 0.5f + ox + k, cy + r * 0.8f - k);
                    p.lineTo(cx + r * 0.85f + ox - k, cy);
                    p.close();
                    c.drawPath(p, paint);
                }
                paint.setStyle(Paint.Style.FILL);
                paint.setStrokeCap(Paint.Cap.BUTT);
                paint.setStrokeJoin(Paint.Join.MITER);
                break;
            }
            case D_SWAP:
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(r * 0.2f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                c.drawLine(cx - r, cy - r * 0.42f, cx + r, cy - r * 0.42f, paint);
                c.drawLine(cx + r, cy - r * 0.42f, cx + r * 0.45f, cy - r * 0.95f, paint);
                c.drawLine(cx + r, cy - r * 0.42f, cx + r * 0.45f, cy + r * 0.1f, paint);
                c.drawLine(cx + r, cy + r * 0.42f, cx - r, cy + r * 0.42f, paint);
                c.drawLine(cx - r, cy + r * 0.42f, cx - r * 0.45f, cy - r * 0.1f, paint);
                c.drawLine(cx - r, cy + r * 0.42f, cx - r * 0.45f, cy + r * 0.95f, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setStrokeCap(Paint.Cap.BUTT);
                break;
            case D_LAYOUT:
                drawLayoutGlyphColored(c, layoutMode, cx - r, cy - r * 0.8f, r * 2, r * 1.6f, color);
                break;
            case D_KEYS: {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(r * 0.16f);
                rect.set(cx - r, cy - r * 0.62f, cx + r, cy + r * 0.62f);
                c.drawRoundRect(rect, r * 0.2f, r * 0.2f, paint);
                paint.setStyle(Paint.Style.FILL);
                for (int kx = -2; kx <= 2; kx++) {
                    c.drawCircle(cx + kx * r * 0.36f, cy - r * 0.22f, r * 0.08f, paint);
                }
                for (int kx = -1; kx <= 1; kx++) {
                    c.drawCircle(cx + kx * r * 0.36f, cy + r * 0.04f, r * 0.08f, paint);
                }
                c.drawRoundRect(cx - r * 0.5f, cy + r * 0.28f, cx + r * 0.5f, cy + r * 0.38f, 2, 2, paint);
                break;
            }
            case D_VOICE: {
                // Micro: viên thuốc + cung đỡ + chân đế
                rect.set(cx - r * 0.34f, cy - r * 0.95f, cx + r * 0.34f, cy + r * 0.25f);
                c.drawRoundRect(rect, r * 0.34f, r * 0.34f, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(r * 0.16f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                rect.set(cx - r * 0.7f, cy - r * 0.55f, cx + r * 0.7f, cy + r * 0.62f);
                c.drawArc(rect, 20, 140, false, paint);
                c.drawLine(cx, cy + r * 0.62f, cx, cy + r * 0.95f, paint);
                c.drawLine(cx - r * 0.35f, cy + r * 0.95f, cx + r * 0.35f, cy + r * 0.95f, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setStrokeCap(Paint.Cap.BUTT);
                break;
            }
            case D_HUD: {
                // Kính lái + chữ HUD
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(r * 0.16f);
                rect.set(cx - r, cy - r * 0.7f, cx + r, cy + r * 0.7f);
                c.drawRoundRect(rect, r * 0.25f, r * 0.25f, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setFakeBoldText(true);
                paint.setTextSize(r * 0.78f);
                c.drawText("HUD", cx, cy + r * 0.27f, paint);
                paint.setFakeBoldText(false);
                paint.setTextAlign(Paint.Align.LEFT);
                break;
            }
            case D_GAP: {
                float gap = r * (0.16f + DesktopPrefs.gapMode(app) * 0.14f);
                rect.set(cx - r, cy - r * 0.8f, cx - gap, cy + r * 0.8f);
                c.drawRoundRect(rect, 3, 3, paint);
                rect.set(cx + gap, cy - r * 0.8f, cx + r, cy + r * 0.8f);
                c.drawRoundRect(rect, 3, 3, paint);
                break;
            }
            default:
                for (int i = -1; i <= 1; i++) {
                    for (int j = -1; j <= 1; j++) {
                        c.drawCircle(cx + i * r * 0.62f, cy + j * r * 0.62f, r * 0.2f, paint);
                    }
                }
                break;
        }
    }

    private void drawLayoutGlyphColored(Canvas c, int mode, float l, float t, float w, float h, int color) {
        RectF[] g = new RectF[MAX_PANE];
        for (int k = 0; k < MAX_PANE; k++) g[k] = new RectF();
        float weight = DesktopLayout.defaultWeight(mode);
        if (mode == DesktopLayout.SPLIT_H || mode == DesktopLayout.SPLIT_V) weight = 0.5f;
        if (mode == DesktopLayout.FREE && freeRoot != null) {
            FreeLayout.compute(freeRoot, l, t, l + w, t + h, 3, g);
        } else {
            DesktopLayout.compute(mode, weight, l, t, l + w, t + h, 3, g);
        }
        int n = DesktopLayout.paneCount(mode);
        paint.setColor(color);
        for (int k = 0; k < n; k++) {
            if (g[k].width() > 1) c.drawRoundRect(g[k], 3, 3, paint);
        }
    }

    private void drawGapMenu(Canvas c, int w, int h, Shell L) {
        paint.setColor(0xCC000000);
        c.drawRect(0, 0, w, L.dockTop, paint);
        float cx = w / 2f;
        float cy = (L.contentT + L.contentB) / 2f;
        float bw = 160, bh = 52, gap = 12;
        float top = cy - (bh * 3 + gap * 2) / 2f;
        String[] items = {"Đổi chỗ các ô", "Chọn bố cục", "Chia đều 50/50"};
        for (int i = 0; i < 3; i++) {
            float t = top + i * (bh + gap);
            paint.setColor(0xFF222228);
            c.drawRoundRect(cx - bw / 2, t, cx + bw / 2, t + bh, 12, 12, paint);
            paint.setColor(INK);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(18);
            c.drawText(items[i], cx, t + 33, paint);
        }
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setColor(MUTED);
        paint.setTextSize(14);
        c.drawText("Kéo vạch để đổi cỡ · thả để áp dụng", cx - 140, top - 24, paint);
    }

    private void drawLayoutPicker(Canvas c, int w, int h, Shell L) {
        paint.setColor(PANEL);
        c.drawRect(0, 0, w, L.dockTop, paint);
        paint.setColor(INK);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTextSize(24);
        c.drawText("Chọn bố cục", 24, 44, paint);
        paint.setColor(MUTED);
        paint.setTextSize(14);
        c.drawText("Số ô và cách chia màn xe", 24, 68, paint);

        int cols = 4;
        float cardW = (w - 48 - 12 * (cols - 1)) / (float) cols;
        float cardH = cardW * 0.72f;
        for (int oi = 0; oi < DesktopLayout.ORDER.length; oi++) {
            int i = DesktopLayout.ORDER[oi];
            int col = oi % cols;
            int row = oi / cols;
            float x = 24 + col * (cardW + 12);
            float y = 90 + row * (cardH + 36);
            paint.setColor(i == layoutMode ? 0xFF3A2A20 : 0xFF1E1E24);
            c.drawRoundRect(x, y, x + cardW, y + cardH, 14, 14, paint);
            if (i == layoutMode) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(3);
                paint.setColor(ORANGE);
                c.drawRoundRect(x, y, x + cardW, y + cardH, 14, 14, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            drawLayoutGlyph(c, i, x + 10, y + 10, cardW - 20, cardH - 28);
            paint.setColor(INK);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(13);
            c.drawText(DesktopLayout.LABELS[i], x + cardW / 2f, y + cardH + 18, paint);
        }
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawLayoutGlyph(Canvas c, int mode, float l, float t, float w, float h) {
        RectF[] g = new RectF[MAX_PANE];
        for (int i = 0; i < MAX_PANE; i++) g[i] = new RectF();
        float weight = DesktopLayout.defaultWeight(mode);
        if (mode == DesktopLayout.SPLIT_H || mode == DesktopLayout.SPLIT_V) weight = 0.5f;
        DesktopLayout.compute(mode, weight, l, t, l + w, t + h, 4, g);
        int n = DesktopLayout.paneCount(mode);
        paint.setColor(0xFF8A8A92);
        for (int i = 0; i < n; i++) {
            if (g[i].width() > 1) c.drawRoundRect(g[i], 4, 4, paint);
        }
    }

    private int hitLayoutCard(int x, int y, Shell L) {
        int cols = 4;
        float cardW = (L.w - 48 - 12 * (cols - 1)) / (float) cols;
        float cardH = cardW * 0.72f;
        for (int oi = 0; oi < DesktopLayout.ORDER.length; oi++) {
            int i = DesktopLayout.ORDER[oi];
            int col = oi % cols;
            int row = oi / cols;
            float left = 24 + col * (cardW + 12);
            float top = 90 + row * (cardH + 36);
            if (x >= left && x <= left + cardW && y >= top && y <= top + cardH + 22) return i;
        }
        return -1;
    }

    private void refreshNowPlaying() {
        long now = System.currentTimeMillis();
        if (now - lastNowPlayingAt < 500L) return;
        lastNowPlayingAt = now;
        boolean hold = now < playHoldUntil;   // vừa bấm: giữ trạng thái đoán trước, chờ phiên nhạc cập nhật
        boolean was = nowPlaying.playing;
        nowPlaying = NowPlaying.snapshot(app);
        if (hold) nowPlaying.playing = was;
    }

    /** Danh sách app theo từ khoá (không phân biệt hoa thường và dấu tiếng Việt, mọi từ đều phải khớp). */
    private List<Item> pickerList() {
        // Chế độ phản chiếu: chỉ có "Màn hình điện thoại". Chế độ ADB: mọi app trừ "Màn hình điện thoại".
        boolean mirror = DesktopPrefs.mirrorMode(app);
        List<Item> all = new ArrayList<Item>();
        List<Item> src = apps;
        for (int i = 0; i < src.size(); i++) {
            Item it = src.get(i);
            if (AppStage.MIRROR.equals(it.pkg) == mirror) all.add(it);
        }
        String q = fold(pickerQuery).trim();
        if (q.length() == 0) return all;
        String[] tokens = q.split("\\s+");
        List<Item> out = new ArrayList<Item>();
        for (int i = 0; i < all.size(); i++) {
            Item it = all.get(i);
            boolean ok = true;
            for (int t = 0; t < tokens.length; t++) {
                if (it.key.indexOf(tokens[t]) < 0) {
                    ok = false;
                    break;
                }
            }
            if (ok) out.add(it);
        }
        return out;
    }

    private static String fold(String s) {
        if (s == null) return "";
        String n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD);
        StringBuilder b = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) {
            char ch = n.charAt(i);
            if (Character.getType(ch) == Character.NON_SPACING_MARK) continue;
            if (ch == '\u0111' || ch == '\u0110') ch = 'd';
            b.append(Character.toLowerCase(ch));
        }
        return b.toString();
    }

    /** Nút "Tùy chỉnh" (chọn app yêu thích cho dock) nằm giữa tiêu đề và ô tìm kiếm. */
    private RectF customRect(Shell O) {
        float right = Math.min(430f, O.w * 0.42f - 10f);
        return new RectF(290f, 10f, Math.max(300f, right), 54f);
    }

    private RectF searchRect(Shell O) {
        return new RectF(O.w * 0.42f, 10, O.w - 24, 54);
    }

    private static final class Key {
        final String label;
        final int type;
        final RectF r;

        Key(String label, int type, float l, float t, float rr, float b) {
            this.label = label;
            this.type = type;
            this.r = new RectF(l, t, rr, b);
        }
    }

    /** Bàn phím trên màn xe: 3 hàng chữ + hàng Xóa hết / cách / Xong. */
    private List<Key> kbKeys(Shell O, boolean pane) {
        List<Key> keys = new ArrayList<Key>();
        int total = pane ? KB_H_PANE : KB_H;
        float top = O.h - total + 14;
        float keyH = 50;
        float gap = 8;
        float side = 16;
        float keyW = (O.w - side * 2 - gap * 9) / 10f;
        String[] rows = pane
                ? new String[]{"1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm"}
                : new String[]{"qwertyuiop", "asdfghjkl", "zxcvbnm"};
        int last = rows.length - 1;
        for (int r = 0; r < rows.length; r++) {
            String row = rows[r];
            int n = row.length();
            float extra = r == last ? keyW * 1.6f + gap : 0;
            float rowW = n * keyW + (n - 1) * gap + extra;
            float x = (O.w - rowW) / 2f;
            float y = top + r * (keyH + gap);
            for (int i = 0; i < n; i++) {
                keys.add(new Key(row.substring(i, i + 1), K_CHAR, x, y, x + keyW, y + keyH));
                x += keyW + gap;
            }
            if (r == last) keys.add(new Key("Xóa", K_BACK, x, y, x + keyW * 1.6f, y + keyH));
        }
        float y = top + rows.length * (keyH + gap);
        float clearW = keyW * 2.2f;
        float doneW = keyW * 2.2f;
        keys.add(pane ? new Key("Đóng", K_CLOSE, side, y, side + clearW, y + keyH)
                : new Key("Xóa hết", K_CLEAR, side, y, side + clearW, y + keyH));
        keys.add(new Key("Cách", K_SPACE, side + clearW + gap, y, O.w - side - doneW - gap, y + keyH));
        keys.add(new Key(pane ? "Tìm" : "Xong", K_DONE, O.w - side - doneW, y, O.w - side, y + keyH));
        return keys;
    }

    private boolean inPaneKb(int lx, int ly, Shell O) {
        return paneKb && ly >= O.h - KB_H_PANE && ly <= O.h && lx >= 0 && lx <= O.w;
    }

    /** Gửi phím tới ô app đang chọn bằng input -d (có thứ tự, một luồng). */
    private void sendToPane(final String inputArgs) {
        final int id = stage[focus].displayId();
        if (id < 0) return;
        try {
            keySender.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        com.phamlehoan.goviauto.adb.ShellBridge.shell("input -d " + id + " " + inputArgs, 4000);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private String handlePaneKey(int x, int y, Shell O) {
        List<Key> keys = kbKeys(O, true);
        for (int i = 0; i < keys.size(); i++) {
            Key k = keys.get(i);
            if (!k.r.contains(x, y)) continue;
            switch (k.type) {
                case K_BACK:
                    sendToPane("keyevent 67");
                    break;
                case K_SPACE:
                    sendToPane("keyevent 62");
                    break;
                case K_DONE:
                    sendToPane("keyevent 66");
                    break;
                case K_CLOSE:
                    paneKb = false;
                    break;
                default:
                    sendToPane("text " + k.label);
                    break;
            }
            return "";
        }
        return "";
    }

    /** @return null nếu cú chạm không thuộc ô tìm kiếm / bàn phím / tiêu đề. */
    private String handlePickerTap(int x, int y, Shell O) {
        if (customRect(O).contains(x, y)) {
            openCustomize();
            return "Tùy chỉnh dock";
        }
        if (searchRect(O).contains(x, y)) {
            kbOpen = !kbOpen;
            return "Tìm app";
        }
        if (kbOpen) {
            List<Key> keys = kbKeys(O, false);
            for (int i = 0; i < keys.size(); i++) {
                Key k = keys.get(i);
                if (!k.r.contains(x, y)) continue;
                switch (k.type) {
                    case K_BACK:
                        if (pickerQuery.length() > 0) {
                            pickerQuery = pickerQuery.substring(0, pickerQuery.length() - 1);
                        }
                        break;
                    case K_SPACE:
                        if (pickerQuery.length() > 0 && !pickerQuery.endsWith(" ")) pickerQuery += " ";
                        break;
                    case K_CLEAR:
                        pickerQuery = "";
                        break;
                    case K_DONE:
                        kbOpen = false;
                        break;
                    default:
                        if (pickerQuery.length() < 30) pickerQuery += k.label;
                        break;
                }
                pickerScroll = 0;
                return "";
            }
            if (y >= O.h - KB_H) return "";   // khe giữa các phím
        }
        if (y < 60) return "";                 // vùng tiêu đề
        return null;
    }

    private void drawPicker(Canvas c, int w, int h, Shell L) {
        int gridBottom = kbOpen ? L.h - KB_H : L.h;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF0101012);
        c.drawRect(0, 0, w, L.h, paint);

        // lưới app (cắt trong vùng giữa tiêu đề và bàn phím)
        c.save();
        c.clipRect(0, 60, w, gridBottom);
        int cols = 5;
        int cellW = (w - 24) / cols;
        int cellH = 118;
        List<Item> list = pickerList();
        int n = list.size();
        for (int i = 0; i < n; i++) {
            int col = i % cols;
            int row = i / cols;
            int x = 12 + col * cellW;
            int y = 64 + row * cellH - pickerScroll;
            if (y > gridBottom || y + cellH < 60) continue;
            Item item = list.get(i);
            if (item.icon != null) {
                rect.set(x + cellW / 2f - 28, y, x + cellW / 2f + 28, y + 56);
                c.drawBitmap(item.icon, null, rect, paint);
            } else {
                // Mục không có biểu tượng (Nhạc, TV, Màn hình điện thoại): ô bo tròn + chữ cái đầu.
                rect.set(x + cellW / 2f - 28, y, x + cellW / 2f + 28, y + 56);
                paint.setColor(AppStage.MIRROR.equals(item.pkg) ? 0xFF3A2A20 : 0xFF2A2A32);
                c.drawRoundRect(rect, 14, 14, paint);
                paint.setColor(AppStage.MIRROR.equals(item.pkg) ? ORANGE : INK);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTextSize(26);
                c.drawText(item.label.length() > 0 ? item.label.substring(0, 1) : "?",
                        x + cellW / 2f, y + 38, paint);
            }
            paint.setColor(INK);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(15);
            c.drawText(fit(item.label, 14), x + cellW / 2f, y + 80, paint);
        }
        if (n == 0) {
            paint.setColor(MUTED);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(20);
            c.drawText("Không tìm thấy app nào", w / 2f, (60 + gridBottom) / 2f, paint);
        }
        c.restore();

        // tiêu đề + ô tìm kiếm
        paint.setColor(0xFF101012);
        c.drawRect(0, 0, w, 60, paint);
        paint.setColor(INK);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTextSize(22);
        c.drawText("Chọn app cho ô " + (focus + 1), 24, 40, paint);
        RectF cr = customRect(L);
        paint.setColor(0xFF2A2A34);
        c.drawRoundRect(cr, 22, 22, paint);
        paint.setColor(ORANGE);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(17);
        c.drawText("Tùy chỉnh", cr.centerX(), cr.centerY() + 6, paint);
        paint.setTextAlign(Paint.Align.LEFT);
        RectF sr = searchRect(L);
        paint.setColor(kbOpen ? 0xFF2A2A34 : 0xFF22222A);
        c.drawRoundRect(sr, 22, 22, paint);
        if (kbOpen) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2);
            paint.setColor(ORANGE);
            c.drawRoundRect(sr, 22, 22, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        // kính lúp
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.5f);
        paint.setColor(MUTED);
        c.drawCircle(sr.left + 26, sr.centerY() - 2, 8, paint);
        c.drawLine(sr.left + 32, sr.centerY() + 4, sr.left + 40, sr.centerY() + 12, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(20);
        if (pickerQuery.length() == 0) {
            paint.setColor(MUTED);
            c.drawText("Tìm app…", sr.left + 52, sr.centerY() + 7, paint);
        } else {
            paint.setColor(INK);
            c.drawText(pickerQuery + (kbOpen ? "|" : ""), sr.left + 52, sr.centerY() + 7, paint);
        }

        if (kbOpen) drawKeyboard(c, L, false);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawKeyboard(Canvas c, Shell O, boolean pane) {
        int total = pane ? KB_H_PANE : KB_H;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(pane ? 0xF815151A : 0xFF15151A);
        c.drawRect(0, O.h - total, O.w, O.h, paint);
        paint.setColor(0xFF2A2A31);
        c.drawRect(0, O.h - total, O.w, O.h - total + 1.5f, paint);
        List<Key> keys = kbKeys(O, pane);
        paint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < keys.size(); i++) {
            Key k = keys.get(i);
            boolean done = k.type == K_DONE;
            boolean special = k.type == K_BACK || k.type == K_CLEAR || k.type == K_SPACE || k.type == K_CLOSE;
            paint.setColor(done ? ORANGE : (special ? 0xFF33333C : 0xFF262630));
            c.drawRoundRect(k.r, 12, 12, paint);
            paint.setColor(done ? 0xFF1A0E08 : INK);
            paint.setFakeBoldText(done);
            paint.setTextSize(k.type == K_CHAR ? 24 : 17);
            c.drawText(k.label, k.r.centerX(), k.r.centerY() + (k.type == K_CHAR ? 8 : 6), paint);
            paint.setFakeBoldText(false);
        }
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private Item hitApp(int x, int y, Shell L) {
        int cols = 5;
        int cellW = Math.max(1, (L.w - 24) / cols);
        int cellH = 118;
        int gridBottom = kbOpen ? L.h - KB_H : L.h;
        if (y < 60 || y >= gridBottom) return null;
        int col = (x - 12) / cellW;
        if (col < 0 || col >= cols) return null;
        int row = (y - 64 + pickerScroll) / cellH;
        int index = row * cols + col;
        List<Item> list = pickerList();
        if (index < 0 || index >= list.size()) return null;
        return list.get(index);
    }

    private Item find(String pkg) {
        if (pkg == null) return null;
        List<Item> list = apps;
        for (int i = 0; i < list.size(); i++) {
            Item item = list.get(i);
            if (pkg.equals(item.pkg)) return item;
        }
        return null;
    }

    private void loadAppsAsync() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                loadApps();
            }
        }, "jarvis-aa-apps");
        t.setDaemon(true);
        t.start();
    }

    private void loadApps() {
        PackageManager pm = app.getPackageManager();
        List<Item> found = new ArrayList<Item>();
        found.add(new Item(AppStage.MIRROR, "Màn hình điện thoại", null));
        Intent probe = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(probe, 0);
        Collections.sort(list, new Comparator<ResolveInfo>() {
            @Override
            public int compare(ResolveInfo a, ResolveInfo b) {
                CharSequence la = a.loadLabel(pm);
                CharSequence lb = b.loadLabel(pm);
                String sa = la == null ? "" : la.toString();
                String sb = lb == null ? "" : lb.toString();
                return sa.compareToIgnoreCase(sb);
            }
        });
        // Không cắt cứng 60 app đầu: danh sách sắp theo chữ cái nên app đầu chữ Y (YouTube…) bị mất.
        int cap = Math.min(list.size(), 400);
        for (int i = 0; i < cap; i++) {
            ResolveInfo info = list.get(i);
            if (info.activityInfo == null) continue;
            String pkg = info.activityInfo.packageName;
            CharSequence label = info.loadLabel(pm);
            Bitmap icon = null;
            try {
                Drawable d = info.loadIcon(pm);
                icon = raster(d, 72);
            } catch (Throwable ignored) {}
            found.add(new Item(pkg, label == null ? pkg : label.toString(), icon));
        }
        apps = found;
    }

    private static Item widget(String label) {
        return new Item(null, label, null);
    }

    private static Bitmap raster(Drawable d, int size) {
        if (d == null) return null;
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        d.setBounds(0, 0, size, size);
        d.draw(c);
        return b;
    }

    /** Cắt chữ cho vừa bề ngang maxW theo cỡ chữ hiện tại của paint, thêm … nếu bị cắt. */
    private String fitWidth(String text, float maxW) {
        if (text == null) return "";
        if (paint.measureText(text) <= maxW) return text;
        int n = paint.breakText(text, true, Math.max(0f, maxW - paint.measureText("…")), null);
        return n <= 0 ? "…" : text.substring(0, n) + "…";
    }

    private static String fit(String text, int max) {
        if (text == null) return "";
        if (text.length() <= max) return text;
        return text.substring(0, max - 1) + "…";
    }

    private Shell shell(int w, int h) {
        Shell L = new Shell();
        L.w = w;
        L.h = h;
        L.pad = Math.max(10, w / 90);
        int gapMode = 1;   // khoảng cách ô cố định mặc định (đã gỡ nút/menu chỉnh khe)
        int baseGap = Math.max(8, w / 100);
        L.gap = gapMode == 0 ? Math.max(4, baseGap / 2)
                : (gapMode == 2 ? baseGap * 2 : baseGap);
        int e = DesktopPrefs.dockEdge(app);
        if (e != dockEdge) {
            dockEdge = e;
            sizesDirty = true;
        }
        L.vertical = dockEdge == EDGE_LEFT || dockEdge == EDGE_RIGHT;
        bubbleFor(dockEdge, w, h, L.bubble);
        float reserve = DOCK_T + 2 * DOCK_M;
        L.ovL = 0;
        L.ovT = 0;
        L.ovR = w;
        L.ovB = h;
        switch (dockEdge) {
            case EDGE_LEFT:
                L.ovL = reserve;
                break;
            case EDGE_TOP:
                L.ovT = reserve;
                break;
            case EDGE_RIGHT:
                L.ovR = w - reserve;
                break;
            default:
                L.ovB = h - reserve;
                break;
        }
        L.contentL = L.ovL + L.pad;
        L.contentT = L.ovT + L.pad;
        L.contentR = L.ovR - L.pad;
        L.contentB = L.ovB - L.pad;
        L.contentW = Math.max(1, L.contentR - L.contentL);
        L.contentH = Math.max(1, L.contentB - L.contentT);
        return L;
    }

    /** Hệ toạ độ cho các lớp phủ (chọn app / bố cục / menu khe): gốc ở góc vùng nội dung. */
    private static Shell overlayShell(Shell L) {
        Shell O = new Shell();
        O.w = (int) (L.ovR - L.ovL);
        O.h = (int) (L.ovB - L.ovT);
        O.pad = L.pad;
        O.gap = L.gap;
        O.dockTop = O.h;
        O.contentL = L.pad;
        O.contentT = L.pad;
        O.contentR = O.w - L.pad;
        O.contentB = O.h - L.pad;
        O.contentW = Math.max(1, O.contentR - O.contentL);
        O.contentH = Math.max(1, O.contentB - O.contentT);
        return O;
    }

    private static final class Shell {
        int w, h, pad, gap, dockTop;
        boolean vertical;
        final RectF bubble = new RectF();
        float ovL, ovT, ovR, ovB;
        float contentL, contentT, contentR, contentB, contentW, contentH;
    }

    private static final class Item {
        final String pkg;
        final String label;
        final Bitmap icon;
        /** Nhãn đã hạ chữ thường + bỏ dấu để tìm kiếm. */
        final String key;

        Item(String pkg, String label, Bitmap icon) {
            this.pkg = pkg;
            this.label = label;
            this.icon = icon;
            this.key = fold(label);
        }
    }
}
