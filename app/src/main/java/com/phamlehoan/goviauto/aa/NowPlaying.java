// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.ComponentName;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.util.Log;


import java.util.List;

/** LuxCar NowPlayingController — đọc MediaSession cho widget Nhạc trên desktop. */
public final class NowPlaying {
    private static final String TAG = "JarvisAA";

    public static final class Info {
        public String title = "Chưa phát";
        public String artist = "";
        public boolean playing;
        public String packageName = "";
    }

    private NowPlaying() {}

    public static Info snapshot(Context context) {
        Info info = new Info();
        if (context == null || Build.VERSION.SDK_INT < 21) return info;
        try {
            MediaSessionManager msm = (MediaSessionManager)
                    context.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return info;
            ComponentName listener = new ComponentName(context, com.phamlehoan.goviauto.service.AutoNotificationListener.class);
            List<MediaController> list;
            try {
                list = msm.getActiveSessions(listener);
            } catch (SecurityException se) {
                // Chưa cấp Notification Listener — vẫn cập nhật từ CarMirror nếu có.
                fillFromMirror(info);
                return info;
            }
            MediaController best = null;
            for (int i = 0; i < list.size(); i++) {
                MediaController c = list.get(i);
                if (c == null) continue;
                if (isPlayingState(c.getPlaybackState())) {
                    best = c;
                    break;
                }
                if (best == null) best = c;
            }
            if (best == null) {
                fillFromMirror(info);
                return info;
            }
            info.packageName = best.getPackageName() == null ? "" : best.getPackageName();
            PlaybackState st = best.getPlaybackState();
            info.playing = isPlayingState(st);
            MediaMetadata md = best.getMetadata();
            if (md != null) {
                String t = md.getString(MediaMetadata.METADATA_KEY_TITLE);
                String a = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
                if (t != null && t.length() > 0) info.title = t;
                if (a != null) info.artist = a;
            }
            CarMirror.media(
                    info.packageName.contains("youtube") ? "youtube" : "music",
                    info.title, info.artist, info.playing);
        } catch (Throwable t) {
            Log.w(TAG, "NowPlaying", t);
            fillFromMirror(info);
        }
        return info;
    }

    /** Đang phát gồm cả đệm/chuyển bài — YouTube hay báo BUFFERING nên icon cứ kẹt ở "play". */
    private static boolean isPlayingState(PlaybackState st) {
        if (st == null) return false;
        int s = st.getState();
        return s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING
                || s == PlaybackState.STATE_FAST_FORWARDING || s == PlaybackState.STATE_REWINDING
                || s == PlaybackState.STATE_SKIPPING_TO_NEXT || s == PlaybackState.STATE_SKIPPING_TO_PREVIOUS;
    }

    public static boolean playPause(Context context) {
        MediaController c = active(context);
        if (c == null || c.getTransportControls() == null) return false;
        if (isPlayingState(c.getPlaybackState())) {
            c.getTransportControls().pause();
        } else {
            c.getTransportControls().play();
        }
        return true;
    }

    public static boolean skip(Context context, boolean next) {
        MediaController c = active(context);
        if (c == null || c.getTransportControls() == null) return false;
        if (next) c.getTransportControls().skipToNext();
        else c.getTransportControls().skipToPrevious();
        return true;
    }

    private static MediaController active(Context context) {
        if (context == null || Build.VERSION.SDK_INT < 21) return null;
        try {
            MediaSessionManager msm = (MediaSessionManager)
                    context.getSystemService(Context.MEDIA_SESSION_SERVICE);
            ComponentName listener = new ComponentName(context, com.phamlehoan.goviauto.service.AutoNotificationListener.class);
            List<MediaController> list = msm.getActiveSessions(listener);
            for (int i = 0; i < list.size(); i++) {
                MediaController c = list.get(i);
                if (isPlayingState(c.getPlaybackState())) return c;
            }
            return list.isEmpty() ? null : list.get(0);
        } catch (Throwable t) {
            return null;
        }
    }

    private static void fillFromMirror(Info info) {
        info.title = CarMirror.title;
        info.artist = CarMirror.artist;
        info.playing = CarMirror.playing;
    }
}
