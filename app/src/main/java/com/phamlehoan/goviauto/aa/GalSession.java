// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.content.Context;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Điện thoại đóng vai nguồn Android Auto cho đầu xe Govi.
 * Govi nối tới cổng 5277, gửi version, làm TLS client, rồi gửi AUTH.
 * Điện thoại trả version, gửi danh sách dịch vụ, mở kênh hình và nhận chạm.
 */
public final class GalSession implements Runnable, CarVideo.Sink, CarAudio.Sink, CarMic.Sink,
        AacEncoder.Sink {
    private static final String TAG = "JarvisAA";

    public interface Host {
        void onLog(String line);
        void onState(String state);
        void onStopped(String why);
    }

    private final Context app;
    private final InputStream in;
    private final OutputStream out;
    private final Host host;
    private final CarVideo video;
    private final CarAudio audio;
    private final CarMic mic;
    private AacEncoder aac;
    private AaTls tls;
    private volatile boolean closed;
    private boolean videoStarted;
    private boolean audioStarted;
    private boolean channelsAsked;
    private boolean setupSent;
    private boolean audioSetupSent;
    private boolean sensorOpened;
    private boolean micOpened;
    private boolean mediaOpened;
    private boolean screenHeld;
    private boolean preferAac;
    private byte[] audioScratch;
    private Thread statusPump;
    private boolean guardHeld;

    public GalSession(Context context, InputStream in, OutputStream out, Host host) {
        this.app = context.getApplicationContext();
        this.in = in;
        this.out = out;
        this.host = host;
        this.video = new CarVideo(this.app, this);
        this.audio = new CarAudio(this.app, this);
        this.mic = new CarMic(this.app, this);
    }

    private void guardBegin() {
        if (guardHeld) return;
        guardHeld = true;
        com.phamlehoan.goviauto.adb.DevModeGuard.begin(app);
    }

    private void guardEnd() {
        if (!guardHeld) return;
        guardHeld = false;
        com.phamlehoan.goviauto.adb.DevModeGuard.end(app);
    }

    public void close() {
        guardEnd();
        closed = true;
        video.stop();
        audio.stop();
        mic.stop();
        if (aac != null) aac.stop();
        if (statusPump != null) {
            try { statusPump.interrupt(); } catch (Exception ignored) {}
        }
        releaseScreen();
        try { in.close(); } catch (Exception ignored) {}
        try { out.close(); } catch (Exception ignored) {}
    }

    private void releaseScreen() {
        if (!screenHeld) return;
        screenHeld = false;
        AaScreenKeeper.release();
    }

    @Override
    public void run() {
        try {
            GalWire.Message ver = take(false);
            runAfterVersion(ver, false);
        } catch (Exception e) {
            if (!closed) {
                Log.e(TAG, "session", e);
                stop(e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        }
    }

    /** @param versionAlreadySent true nếu GoviListen đã trả VERSION_RESPONSE. */
    public void runAfterVersion(GalWire.Message ver, boolean versionAlreadySent) {
        try {
            guardBegin();   // tự bật Developer mode cho phiên này (tắt lại khi ngừng chiếu)
            // Bật chống DOZE ngay khi Govi nối — không chờ AUTH/video.
            if (!screenHeld) {
                AaScreenKeeper.hold(app);
                screenHeld = true;
            }
            tls = AaTls.server(AaIdentity.keyManagers(app));
            state("chờ đầu xe Govi");
            if (ver == null || ver.id() != GalWire.MSG_VERSION_REQUEST) {
                stop("không thấy version request");
                return;
            }
            if (!versionAlreadySent) {
                plain(GalWire.MSG_VERSION_RESPONSE, new byte[]{0x00, 0x01, 0x00, 0x01, 0x00, 0x00});
                log("trả version 1.1");
            }
            while (!tls.isReady() && !closed) {
                GalWire.Message m = take(false);
                if (m == null) {
                    stop("đứt khi TLS (Govi đóng socket — thường do nối 2 lần hoặc từ chối cert)");
                    return;
                }
                if (m.id() != GalWire.MSG_ENCAPSULATED_SSL) {
                    log("trong TLS gặp " + m.id());
                    continue;
                }
                byte[] sslIn = m.rest();
                log("TLS in " + sslIn.length + "B");
                try {
                    AaTls.Feed feed = tls.feed(sslIn);
                    log("TLS out " + feed.outbound.size() + " record, ready=" + tls.isReady());
                    for (byte[] rec : feed.outbound) plain(GalWire.MSG_ENCAPSULATED_SSL, rec);
                } catch (Exception te) {
                    Log.e(TAG, "TLS feed", te);
                    stop(CertRejection.describeTlsFailure(te));
                    return;
                }
            }
            state("TLS xong, chờ AUTH");
            boolean authed = false;
            while (!authed && !closed) {
                GalWire.Message m = take(true);
                if (m == null) {
                    stop("đứt trước AUTH");
                    return;
                }
                if (m.id() == GalWire.MSG_AUTH_COMPLETE) {
                    // AUTH_COMPLETE mang theo status (proto field 1, int32) — trước đây bỏ qua nội
                    // dung và coi MỌI AUTH_COMPLETE là thành công; một status âm là đầu xe từ chối.
                    int status = 0;
                    try {
                        Proto.Reader r = new Proto.Reader(m.rest());
                        if (r.next() && r.field == 1) status = (int) r.varint();
                    } catch (Exception ignored) {}
                    if (status != 0) {
                        stop(CertRejection.describeAuthStatus(status));
                        return;
                    }
                    authed = true;
                } else if (m.id() == GalWire.MSG_ENCAPSULATED_SSL) {
                    AaTls.Feed feed = tls.feed(m.rest());
                    for (byte[] rec : feed.outbound) plain(GalWire.MSG_ENCAPSULATED_SSL, rec);
                }
            }
            log("AUTH xong, hỏi dịch vụ");
            sendEnc(GalWire.CH_CONTROL, false, GalWire.MSG_SERVICE_DISCOVERY_REQUEST, new byte[0]);
            while (!closed) {
                GalWire.Message m = take(true);
                if (m == null) break;
                onMessage(m);
            }
            if (!closed) stop("đầu xe ngắt");
        } catch (Exception e) {
            if (!closed) {
                Log.e(TAG, "session", e);
                stop(e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        }
    }

    private void onMessage(GalWire.Message msg) throws Exception {
        int id = msg.id();
        if (id == GalWire.MSG_SERVICE_DISCOVERY_RESPONSE && !channelsAsked) {
            channelsAsked = true;
            readDeclaredChannels(msg.rest());
            readTouchSpace(msg.rest());
            log("đầu xe khai báo kênh " + declaredChannels + " (cảm ứng " + touchW + "x" + touchH + ")");
            // Hình/tiếng/cảm ứng/sensor là lõi — mở như cũ, không phụ thuộc việc đọc danh sách có
            // đúng không (đọc sai mà lại khoá mất hình thì còn hại hơn lỗi đang sửa).
            sendEnc(GalWire.CH_VIDEO, true, GalWire.MSG_CHANNEL_OPEN_REQUEST, openBody(GalWire.CH_VIDEO));
            sendEnc(GalWire.CH_AUDIO, true, GalWire.MSG_CHANNEL_OPEN_REQUEST, openBody(GalWire.CH_AUDIO));
            sendEnc(GalWire.CH_INPUT, true, GalWire.MSG_CHANNEL_OPEN_REQUEST, openBody(GalWire.CH_INPUT));
            sendEnc(GalWire.CH_SENSOR, true, GalWire.MSG_CHANNEL_OPEN_REQUEST, openBody(GalWire.CH_SENSOR));
            // Phụ — xe không phải lúc nào cũng có; mở kênh nó không khai báo từng khiến một số đầu xe
            // coi là vi phạm giao thức rồi đóng cả phiên (xem readDeclaredChannels).
            int[] optional = {GalWire.CH_MIC, GalWire.CH_MEDIA_STATUS, GalWire.CH_NAV_STATUS, GalWire.CH_PHONE_STATUS};
            for (int ch : optional) {
                if (wantsChannel(ch)) {
                    sendEnc(ch, true, GalWire.MSG_CHANNEL_OPEN_REQUEST, openBody(ch));
                } else {
                    log("bỏ qua kênh " + ch + " (đầu xe không khai báo)");
                }
            }
            state("đã mở kênh");
            return;
        }
        if (id == GalWire.MSG_CHANNEL_OPEN_RESPONSE && msg.channel == GalWire.CH_SENSOR && !sensorOpened) {
            sensorOpened = true;
            sendEnc(GalWire.CH_SENSOR, false, GalWire.SENSOR_START, new byte[]{0x08, 0x00});
            startStatusPump();
            log("sensor START");
            return;
        }
        if (id == GalWire.MSG_CHANNEL_OPEN_RESPONSE && msg.channel == GalWire.CH_MIC && !micOpened) {
            micOpened = true;
            log("mic channel OK — chờ MIC_START");
            return;
        }
        if (id == GalWire.MSG_CHANNEL_OPEN_RESPONSE && msg.channel == GalWire.CH_MEDIA_STATUS && !mediaOpened) {
            mediaOpened = true;
            startStatusPump();
            log("media status channel OK");
            return;
        }
        if (id == GalWire.MSG_CHANNEL_OPEN_RESPONSE && msg.channel == GalWire.CH_NAV_STATUS) {
            log("nav status channel OK");
            return;
        }
        if (id == GalWire.MSG_CHANNEL_OPEN_RESPONSE && msg.channel == GalWire.CH_PHONE_STATUS) {
            log("phone status channel OK");
            // Idle phone status stub — Govi không lỗi khi mở kênh.
            try {
                sendEnc(GalWire.CH_PHONE_STATUS, false, GalWire.PHONE_STATUS,
                        Proto.varintField(1, 0));
            } catch (Exception ignored) {}
            return;
        }
        if (msg.channel == GalWire.CH_MIC && id == GalWire.MIC_START) {
            mic.start();
            return;
        }
        if (msg.channel == GalWire.CH_MIC && id == GalWire.MIC_STOP) {
            mic.stop();
            return;
        }
        if (id == GalWire.MSG_CHANNEL_OPEN_RESPONSE && msg.channel == GalWire.CH_VIDEO && !setupSent) {
            setupSent = true;
            sendEnc(GalWire.CH_VIDEO, false, GalWire.MEDIA_SETUP, new byte[]{0x08, 0x00});
            log("video SETUP");
            return;
        }
        if (id == GalWire.MSG_CHANNEL_OPEN_RESPONSE && msg.channel == GalWire.CH_AUDIO && !audioSetupSent) {
            audioSetupSent = true;
            sendEnc(GalWire.CH_AUDIO, false, GalWire.MEDIA_SETUP, new byte[]{0x08, 0x00});
            log("audio SETUP");
            return;
        }
        if (id == GalWire.MEDIA_CONFIG && msg.channel == GalWire.CH_VIDEO) {
            if (!videoStarted) {
                sendEnc(GalWire.CH_VIDEO, false, GalWire.MEDIA_START,
                        Proto.cat(Proto.varintField(1, 1), Proto.varintField(2, 0)));
                video.setStatus("đang chiếu lên xe");
                video.start();
                videoStarted = true;
                state("đang chiếu hình");
            }
            return;
        }
        if (id == GalWire.MEDIA_CONFIG && msg.channel == GalWire.CH_AUDIO) {
            if (!audioStarted) {
                sendEnc(GalWire.CH_AUDIO, false, GalWire.MEDIA_START,
                        Proto.cat(Proto.varintField(1, 1), Proto.varintField(2, 0)));
                startAudioCapture();
            }
            return;
        }
        if (id == GalWire.MEDIA_START && msg.channel == GalWire.CH_AUDIO) {
            if (!audioStarted) startAudioCapture();
            return;
        }
        if (id == GalWire.MEDIA_STOP && msg.channel == GalWire.CH_AUDIO) {
            audio.stop();
            audioStarted = false;
            return;
        }
        if (id == GalWire.MEDIA_VIDEO_FOCUS) {
            log("video focus");
            return;
        }
        if (id == GalWire.MEDIA_ACK) return;
        if (msg.channel == GalWire.CH_INPUT && id == GalWire.INPUT_REPORT) {
            parseTouch(msg.rest());
            return;
        }
        if (id == GalWire.MSG_PING_REQUEST) {
            sendEnc(GalWire.CH_CONTROL, false, GalWire.MSG_PING_RESPONSE, msg.rest());
            return;
        }
        if (id == GalWire.MSG_BYEBYE_REQUEST) {
            sendEnc(GalWire.CH_CONTROL, false, GalWire.MSG_BYEBYE_RESPONSE, new byte[0]);
            stop("đầu xe ByeBye");
            return;
        }
        if (id == GalWire.MSG_AUDIO_FOCUS_REQUEST) {
            ShellAudio.preparePath(app, this);
            sendEnc(GalWire.CH_CONTROL, false, GalWire.MSG_AUDIO_FOCUS_NOTIFICATION, Proto.varintField(1, 1));
            log("audio focus → xe");
            return;
        }
        if (id == GalWire.INPUT_BINDING_REQUEST) {
            sendEnc(GalWire.CH_INPUT, false, GalWire.INPUT_BINDING_RESPONSE, new byte[]{0x08, 0x00});
        }
    }

    private void parseTouch(byte[] rest) {
        Proto.Reader r = new Proto.Reader(rest);
        int x = 0, y = 0, action = -1;
        boolean got = false;
        while (r.next()) {
            if (r.field == 3 && r.wire == 2) {
                Proto.Reader touch = new Proto.Reader(r.bytes());
                while (touch.next()) {
                    if (touch.field == 1 && touch.wire == 2) {
                        Proto.Reader p = new Proto.Reader(touch.bytes());
                        while (p.next()) {
                            if (p.field == 1) x = (int) p.varint();
                            else if (p.field == 2) y = (int) p.varint();
                            else p.skip();
                        }
                        got = true;
                    } else if (touch.field == 3) {
                        action = (int) touch.varint();
                    } else {
                        touch.skip();
                    }
                }
            } else {
                r.skip();
            }
        }
        if (got) {
            // Toạ độ chạm của đầu xe nằm trong không gian cảm ứng nó khai báo (480p=800x480, 720p=1280x720…),
            // còn hình ta gửi luôn là 1280x720 → quy đổi, nếu không chạm sẽ lệch (vd. 480p lệch lên 1/3 chiều cao).
            if (touchW > 0 && touchH > 0 && (touchW != GalWire.VIDEO_W || touchH != GalWire.VIDEO_H)) {
                x = x * GalWire.VIDEO_W / touchW;
                y = y * GalWire.VIDEO_H / touchH;
            }
            video.touch(action < 0 ? 0 : action, x, y);
        }
    }

    private volatile int touchW = GalWire.VIDEO_W;
    private volatile int touchH = GalWire.VIDEO_H;

    /** Các channel id đầu xe THẬT SỰ khai báo trong ServiceDiscoveryResponse (channels = field 1, lặp lại). */
    private final java.util.HashSet<Integer> declaredChannels = new java.util.HashSet<Integer>();

    /**
     * Đọc danh sách dịch vụ: mỗi phần tử {@code channels} có {@code id} (field 1, int32) — số kênh
     * đầu xe TỰ CHỌN cho dịch vụ đó, không phải hằng số cố định. Trước đây Govi Auto mở cứng 8 kênh
     * theo {@link GalWire} mà không soát danh sách này; đầu xe không khai báo kênh nào đó (rất
     * thường gặp: mic / trạng thái điều hướng / trạng thái điện thoại không phải xe nào cũng có)
     * mà vẫn nhận CHANNEL_OPEN_REQUEST cho kênh đó có thể bị một số đầu xe coi là vi phạm giao thức
     * và đóng cả phiên — một nguyên nhân mất kết nối không liên quan gì tới TLS/chứng chỉ.
     */
    private void readDeclaredChannels(byte[] rest) {
        try {
            Proto.Reader r = new Proto.Reader(rest);
            while (r.next()) {
                if (r.field == 1 && r.wire == 2) {
                    Proto.Reader ch = new Proto.Reader(r.bytes());
                    int chId = -1;
                    while (ch.next()) {
                        if (ch.field == 1) chId = (int) ch.varint();
                        else ch.skip();
                    }
                    if (chId >= 0) declaredChannels.add(chId);
                } else {
                    r.skip();
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "readDeclaredChannels", e);
        }
    }

    /** true nếu đầu xe khai báo kênh này trong ServiceDiscoveryResponse (hoặc danh sách rỗng/đọc lỗi — mở như cũ để không tự khoá tính năng khi phân tích thất bại). */
    private boolean wantsChannel(int channelId) {
        return declaredChannels.isEmpty() || declaredChannels.contains(channelId);
    }

    /** Đọc kích thước không gian cảm ứng đầu xe khai báo trong ServiceDiscoveryResponse. */
    private void readTouchSpace(byte[] rest) {
        try {
            Proto.Reader r = new Proto.Reader(rest);
            while (r.next()) {
                if (r.field == 1 && r.wire == 2) {
                    Proto.Reader ch = new Proto.Reader(r.bytes());
                    while (ch.next()) {
                        if (ch.field == 4 && ch.wire == 2) {
                            Proto.Reader in = new Proto.Reader(ch.bytes());
                            while (in.next()) {
                                if (in.field == 2 && in.wire == 2) {
                                    Proto.Reader t = new Proto.Reader(in.bytes());
                                    int w = 0, h = 0;
                                    while (t.next()) {
                                        if (t.field == 1) w = (int) t.varint();
                                        else if (t.field == 2) h = (int) t.varint();
                                        else t.skip();
                                    }
                                    if (w > 0 && h > 0) {
                                        touchW = w;
                                        touchH = h;
                                    }
                                } else {
                                    in.skip();
                                }
                            }
                        } else {
                            ch.skip();
                        }
                    }
                } else {
                    r.skip();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onCodecConfig(byte[] annexB) {
        if (closed || annexB == null) return;
        try {
            sendEnc(GalWire.CH_VIDEO, false, GalWire.MEDIA_CODEC_CONFIG, annexB);
            log("đã gửi SPS/PPS " + annexB.length);
        } catch (Exception e) {
            if (!closed) log("codec config: " + e.getMessage());
        }
    }

    @Override
    public void onFrame(byte[] annexB) {
        if (closed || annexB == null) return;
        try {
            byte[] body = new byte[8 + annexB.length];
            long ts = System.nanoTime() / 1000L;
            for (int i = 0; i < 8; i++) body[i] = (byte) ((ts >>> (56 - 8 * i)) & 0xFF);
            System.arraycopy(annexB, 0, body, 8, annexB.length);
            sendEnc(GalWire.CH_VIDEO, false, GalWire.MEDIA_DATA, body);
        } catch (Exception e) {
            if (!closed) log("gửi hình: " + e.getMessage());
        }
    }

    @Override
    public void onVideoError(String message) {
        log("encoder: " + message);
    }

    @Override
    public void onPcm(byte[] pcm, int offset, int length) {
        if (closed || pcm == null || length <= 0) return;
        if (preferAac && aac != null) {
            aac.encode(pcm, offset, length);
            return;
        }
        sendAudioPayload(pcm, offset, length);
    }

    @Override
    public void onAac(byte[] aacFrame, int offset, int length) {
        sendAudioPayload(aacFrame, offset, length);
    }

    private void sendAudioPayload(byte[] data, int offset, int length) {
        try {
            int need = 8 + length;
            synchronized (this) {
                if (audioScratch == null || audioScratch.length != need) {
                    audioScratch = new byte[need];
                }
                long ts = System.nanoTime() / 1000L;
                for (int i = 0; i < 8; i++) {
                    audioScratch[i] = (byte) ((ts >>> (56 - 8 * i)) & 0xFF);
                }
                System.arraycopy(data, offset, audioScratch, 8, length);
                sendEnc(GalWire.CH_AUDIO, false, GalWire.MEDIA_DATA, audioScratch);
            }
        } catch (OutOfMemoryError oom) {
            if (!closed) log("audio OOM — giảm chunk");
        } catch (Exception e) {
            if (!closed) log("gửi tiếng: " + e.getMessage());
        }
    }

    @Override
    public void onAudioLog(String line) {
        log(line);
    }

    @Override
    public void onMicPcm(byte[] pcm, int offset, int length) {
        if (closed || pcm == null || length <= 0) return;
        try {
            byte[] body = new byte[8 + length];
            long ts = System.nanoTime() / 1000L;
            for (int i = 0; i < 8; i++) body[i] = (byte) ((ts >>> (56 - 8 * i)) & 0xFF);
            System.arraycopy(pcm, offset, body, 8, length);
            sendEnc(GalWire.CH_MIC, false, GalWire.MIC_DATA, body);
        } catch (Exception e) {
            if (!closed) log("gửi mic: " + e.getMessage());
        }
    }

    @Override
    public void onMicLog(String line) {
        log(line);
    }

    private void startAudioCapture() {
        audioStarted = true;
        if (!CarAudio.hasProjection()) {
            // Không tự bật hộp thoại chia sẻ màn hình: chỉ báo, người dùng tự cấp ở màn Android Auto khi cần tiếng.
            log("chưa có thu tiếng — chiếu không tiếng (cấp ở màn Android Auto nếu cần)");
        }
        // Govi hiện nhận PCM ổn. AAC sẵn sàng (LuxCar AacEncoder) — bật khi HU yêu cầu.
        aac = new AacEncoder(this);
        if (aac.start(48000, 2)) {
            log("AAC encoder sẵn sàng (đang gửi PCM mặc định)");
            aac.stop();
        }
        aac = null;
        preferAac = false;
        ShellAudio.preparePath(app, this);
        audio.start();
        log("audio START");
    }

    private void startStatusPump() {
        if (statusPump != null) return;
        statusPump = new Thread(new Runnable() {
            @Override
            public void run() {
                String last = "";
                while (!closed && !Thread.currentThread().isInterrupted()) {
                    try {
                        NowPlaying.Info np = NowPlaying.snapshot(app);
                        String key = np.playing + "|" + np.title + "|" + np.artist;
                        if (!key.equals(last) && mediaOpened) {
                            last = key;
                            // Metadata tối giản protobuf-ish: field 1 string title
                            byte[] title = np.title.getBytes("UTF-8");
                            byte[] meta = new byte[2 + title.length];
                            meta[0] = 0x0A; // field1 length-delimited tag rough
                            meta[1] = (byte) Math.min(127, title.length);
                            System.arraycopy(title, 0, meta, 2, Math.min(title.length, 127));
                            sendEnc(GalWire.CH_MEDIA_STATUS, false,
                                    GalWire.MEDIA_PLAYBACK_METADATA, meta);
                            sendEnc(GalWire.CH_MEDIA_STATUS, false,
                                    GalWire.MEDIA_PLAYBACK_STATUS,
                                    Proto.varintField(1, np.playing ? 1 : 2));
                        }
                        // Sensor night/location heartbeat — giữ kênh sống.
                        if (sensorOpened) {
                            sendEnc(GalWire.CH_SENSOR, false, GalWire.SENSOR_BATCH,
                                    Proto.varintField(1, 1));
                        }
                        // Nav bước dẫn đường từ Maps notification prefs (nếu có).
                        try {
                            android.content.SharedPreferences nav =
                                    app.getSharedPreferences("javis_navigation_prefs", 0);
                            String dir = nav.getString("nav_direction", "");
                            if (dir != null && dir.length() > 0) {
                                byte[] raw = dir.getBytes("UTF-8");
                                byte[] body = new byte[2 + Math.min(raw.length, 120)];
                                body[0] = 0x0A;
                                body[1] = (byte) Math.min(120, raw.length);
                                System.arraycopy(raw, 0, body, 2, body[1] & 0xFF);
                                sendEnc(GalWire.CH_NAV_STATUS, false, GalWire.NAV_STATUS, body);
                            }
                        } catch (Exception ignored) {}
                        Thread.sleep(2000);
                    } catch (InterruptedException e) {
                        return;
                    } catch (Exception e) {
                        if (!closed) log("statusPump: " + e.getMessage());
                        try { Thread.sleep(3000); } catch (InterruptedException ie) { return; }
                    }
                }
            }
        }, "jarvis-aa-status");
        statusPump.setDaemon(true);
        statusPump.start();
    }

    private static byte[] openBody(int channel) {
        return new byte[]{0x08, 0x02, 0x10, (byte) (channel & 0x7F)};
    }

    private GalWire.Message take(boolean decrypt) throws Exception {
        GalWire.Frame frame = GalWire.readFrame(in);
        if (frame == null) return null;
        byte[] payload = frame.payload;
        if (decrypt && (frame.flags & GalWire.F_ENC) != 0) {
            if (!tls.isReady()) return new GalWire.Message(frame.channel, frame.flags, payload);
            payload = tls.unwrapApp(payload);
        }
        return new GalWire.Message(frame.channel, frame.flags, payload);
    }

    private void plain(int messageId, byte[] rest) throws IOException {
        GalWire.writePayload(out, GalWire.CH_CONTROL, 0, GalWire.body(messageId, rest));
    }

    /**
     * Mã hoá + ghi socket phải là MỘT khối nguyên tử: nhiều luồng (hình, tiếng, mic, trạng thái, phản hồi ping)
     * cùng gửi; nếu bản ghi TLS số n+1 ra socket trước số n thì xe báo BAD_RECORD_MAC và ngắt phiên.
     */
    private final Object txLock = new Object();

    private void sendEnc(int channel, boolean control, int messageId, byte[] rest) throws Exception {
        byte[] plain = GalWire.body(messageId, rest);
        int flags = GalWire.F_ENC | (control ? GalWire.F_CTRL : 0);
        synchronized (txLock) {
            // Mỗi TLS record ra MỘT nhóm khung AAP riêng — không nối phẳng rồi cắt lại theo size khác
            // (xem chú thích AaTls.wrapAppRecords). Hầu hết message < 16 KB nên chỉ có 1 record.
            for (byte[] record : tls.wrapAppRecords(plain)) {
                GalWire.writePayload(out, channel, flags, record);
            }
        }
    }

    private void state(String s) {
        if (s != null && s.indexOf("đang chiếu hình") >= 0) AaStatus.set(AaStatus.LIVE, s);
        else AaStatus.set(AaStatus.CONNECTING, s);
        host.onState(s);
        log(s);
    }

    private void log(String s) {
        Log.i(TAG, s);
        host.onLog(s);
    }

    private void stop(String why) {
        guardEnd();
        closed = true;
        AaStatus.set(AaStatus.IDLE, "");
        video.stop();
        audio.stop();
        mic.stop();
        if (aac != null) aac.stop();
        releaseScreen();
        host.onStopped(why);
        log(why);
    }
}
