// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

/**
 * Trạng thái remote đang chiếu lên màn xe: tab và bài đang phát.
 * Chạm trên xe gọi {@link #select(int)} để remote đổi tab.
 */
public final class CarMirror {
    public interface Tabs {
        void onCarTab(int tab);
    }

    public static final String[] NAMES = {"Nhạc", "Bản đồ", "YouTube", "TV"};

    public static volatile int tab;
    public static volatile String title = "Chưa phát";
    public static volatile String artist = "";
    public static volatile String kind = "Nhạc";
    public static volatile boolean playing;
    public static volatile String server = "";

    private static volatile Tabs tabs;

    private CarMirror() {}

    public static void setTabs(Tabs handler) {
        tabs = handler;
    }

    /** Điện thoại tự đổi tab — không gọi ngược lại listener. */
    public static void noteTab(int index) {
        if (index >= 0 && index < NAMES.length) tab = index;
    }

    public static void server(String ip) {
        server = ip == null ? "" : ip;
    }

    public static void media(String type, String song, String by, boolean isPlaying) {
        String t = type == null ? "" : type;
        if ("youtube".equals(t)) kind = "YouTube";
        else if ("tv".equals(t)) kind = "TV";
        else if ("none".equals(t) || t.length() == 0) kind = NAMES[clamp(tab)];
        else kind = "Nhạc";
        title = song == null || song.length() == 0 ? "Chưa phát" : song;
        artist = by == null ? "" : by;
        playing = isPlaying;
    }

    /** Chạm trên màn xe. */
    public static void select(int index) {
        if (index < 0 || index >= NAMES.length) return;
        tab = index;
        Tabs handler = tabs;
        if (handler != null) handler.onCarTab(index);
    }

    private static int clamp(int index) {
        if (index < 0) return 0;
        if (index >= NAMES.length) return 0;
        return index;
    }
}
