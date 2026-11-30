// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Khung GAL (Android Auto / AAP), cùng bố cục aasdk:
 * byte0 channel, byte1 cờ, byte2-3 độ dài payload big-endian, rồi payload.
 * Cờ khớp Govi / aasdk: bit0 FIRST, bit1 LAST (BULK = cả hai),
 * bit2 CONTROL (0x04), bit3 ENCRYPTED (0x08).
 * Kênh dịch vụ khớp đầu xe Govi: input 1, cảm biến 2, hình 3, tiếng 4.
 */
public final class GalWire {
    public static final int CH_CONTROL = 0;
    public static final int PORT = 5277;
    public static final int MAX_PAYLOAD = 0x4000;

    public static final int F_FIRST = 0x01;
    public static final int F_LAST = 0x02;
    public static final int F_BULK = F_FIRST | F_LAST;
    public static final int F_CTRL = 0x04;
    public static final int F_ENC = 0x08;

    public static final int MSG_VERSION_REQUEST = 1;
    public static final int MSG_VERSION_RESPONSE = 2;
    public static final int MSG_ENCAPSULATED_SSL = 3;
    public static final int MSG_AUTH_COMPLETE = 4;
    public static final int MSG_SERVICE_DISCOVERY_REQUEST = 5;
    public static final int MSG_SERVICE_DISCOVERY_RESPONSE = 6;
    public static final int MSG_CHANNEL_OPEN_REQUEST = 7;
    public static final int MSG_CHANNEL_OPEN_RESPONSE = 8;
    public static final int MSG_CHANNEL_CLOSE = 9;
    public static final int MSG_PING_REQUEST = 11;
    public static final int MSG_PING_RESPONSE = 12;
    public static final int MSG_BYEBYE_REQUEST = 15;
    public static final int MSG_BYEBYE_RESPONSE = 16;
    public static final int MSG_AUDIO_FOCUS_REQUEST = 18;
    public static final int MSG_AUDIO_FOCUS_NOTIFICATION = 19;

    public static final int MEDIA_DATA = 0;
    public static final int MEDIA_CODEC_CONFIG = 1;
    public static final int MEDIA_SETUP = 32768;
    public static final int MEDIA_START = 32769;
    public static final int MEDIA_STOP = 32770;
    public static final int MEDIA_CONFIG = 32771;
    public static final int MEDIA_ACK = 32772;
    public static final int MEDIA_VIDEO_FOCUS_REQUEST = 32775;
    public static final int MEDIA_VIDEO_FOCUS = 32776;

    public static final int INPUT_REPORT = 32769;
    public static final int INPUT_BINDING_REQUEST = 32770;
    public static final int INPUT_BINDING_RESPONSE = 32771;

    public static final int CH_INPUT = 1;
    public static final int CH_SENSOR = 2;
    public static final int CH_VIDEO = 3;
    public static final int CH_AUDIO = 4;
    /** Kênh phụ — Govi có thể không mở; mở khi discovery cho phép. */
    public static final int CH_MIC = 5;
    public static final int CH_MEDIA_STATUS = 6;
    public static final int CH_NAV_STATUS = 7;
    public static final int CH_PHONE_STATUS = 8;
    public static final int SVC_VIDEO = CH_VIDEO;
    public static final int SVC_AUDIO = CH_AUDIO;
    public static final int SVC_INPUT = CH_INPUT;
    public static final int SVC_SENSOR = CH_SENSOR;

    /** Sensor batch / location-ish stubs. */
    public static final int SENSOR_BATCH = 32769;
    public static final int SENSOR_START = 32770;
    public static final int SENSOR_STOP = 32771;
    public static final int MIC_DATA = 0;
    public static final int MIC_START = 32769;
    public static final int MIC_STOP = 32770;
    public static final int MEDIA_PLAYBACK_STATUS = 32769;
    public static final int MEDIA_PLAYBACK_METADATA = 32770;
    public static final int NAV_STATUS = 32769;
    public static final int PHONE_STATUS = 32769;

    public static final int VIDEO_W = 1280;
    public static final int VIDEO_H = 720;

    private GalWire() {}

    public static final class Frame {
        public final int channel;
        public final int flags;
        public final byte[] payload;

        public Frame(int channel, int flags, byte[] payload) {
            this.channel = channel;
            this.flags = flags;
            this.payload = payload;
        }
    }

    public static final class Message {
        public final int channel;
        public final int flags;
        public final byte[] body;

        public Message(int channel, int flags, byte[] body) {
            this.channel = channel;
            this.flags = flags;
            this.body = body;
        }

        public boolean control() {
            return (flags & F_CTRL) != 0;
        }

        public int id() {
            if (body == null || body.length < 2) return -1;
            return ((body[0] & 0xFF) << 8) | (body[1] & 0xFF);
        }

        public byte[] rest() {
            if (body == null || body.length <= 2) return new byte[0];
            return Arrays.copyOfRange(body, 2, body.length);
        }
    }

    public static byte[] body(int messageId, byte[] rest) {
        if (rest == null) rest = new byte[0];
        byte[] out = new byte[2 + rest.length];
        out[0] = (byte) ((messageId >> 8) & 0xFF);
        out[1] = (byte) (messageId & 0xFF);
        System.arraycopy(rest, 0, out, 2, rest.length);
        return out;
    }

    public static void writeFrame(OutputStream out, int channel, int flags, byte[] payload) throws IOException {
        writePayload(out, channel, flags, payload);
    }

    /** Ghi một message, cắt 16KB. Frame FIRST kèm tổng 4 byte như Govi. */
    public static void writePayload(OutputStream out, int channel, int extraFlags, byte[] full) throws IOException {
        if (full == null) full = new byte[0];
        int extra = extraFlags & ~0x03;
        synchronized (out) {
            if (full.length <= MAX_PAYLOAD) {
                writeOne(out, channel, extra | F_BULK, full.length, -1, full, 0, full.length);
            } else {
                int offset = 0;
                boolean first = true;
                while (offset < full.length) {
                    int chunk = Math.min(MAX_PAYLOAD, full.length - offset);
                    int kind;
                    if (first) kind = F_FIRST;
                    else if (offset + chunk >= full.length) kind = F_LAST;
                    else kind = 0;
                    writeOne(out, channel, extra | kind, chunk, first ? full.length : -1, full, offset, chunk);
                    offset += chunk;
                    first = false;
                }
            }
            out.flush();
        }
    }

    private static void writeOne(OutputStream out, int channel, int flags, int frameSize,
                                 int total, byte[] src, int off, int len) throws IOException {
        out.write(channel & 0xFF);
        out.write(flags & 0xFF);
        out.write((frameSize >> 8) & 0xFF);
        out.write(frameSize & 0xFF);
        if ((flags & 0x03) == F_FIRST) {
            out.write((total >> 24) & 0xFF);
            out.write((total >> 16) & 0xFF);
            out.write((total >> 8) & 0xFF);
            out.write(total & 0xFF);
        }
        out.write(src, off, len);
    }

    public static Frame readFrame(InputStream in) throws IOException {
        byte[] hdr = readFully(in, 4);
        if (hdr == null) return null;
        int channel = hdr[0] & 0xFF;
        int flags = hdr[1] & 0xFF;
        int frameSize = ((hdr[2] & 0xFF) << 8) | (hdr[3] & 0xFF);
        int total = -1;
        if ((flags & 0x03) == F_FIRST) {
            byte[] t = readFully(in, 4);
            if (t == null) throw new EOFException("cụt tổng frame");
            total = ((t[0] & 0xFF) << 24) | ((t[1] & 0xFF) << 16)
                    | ((t[2] & 0xFF) << 8) | (t[3] & 0xFF);
        }
        byte[] payload = frameSize == 0 ? new byte[0] : readFully(in, frameSize);
        if (payload == null) throw new EOFException("cụt frame");
        int kind = flags & 0x03;
        if (kind == F_BULK || kind == F_LAST) {
            return new Frame(channel, flags, payload);
        }
        ByteArrayOutputStream acc = new ByteArrayOutputStream();
        acc.write(payload, 0, payload.length);
        int expect = total > 0 ? total : Integer.MAX_VALUE;
        while (acc.size() < expect) {
            Frame next = readContinuation(in);
            if (next == null) break;
            if (next.payload != null && next.payload.length > 0) {
                acc.write(next.payload, 0, next.payload.length);
            }
            int nk = next.flags & 0x03;
            if (nk == F_LAST || nk == F_BULK) break;
        }
        return new Frame(channel, (flags & ~0x03) | F_BULK, acc.toByteArray());
    }

    private static Frame readContinuation(InputStream in) throws IOException {
        byte[] hdr = readFully(in, 4);
        if (hdr == null) return null;
        int flags = hdr[1] & 0xFF;
        int frameSize = ((hdr[2] & 0xFF) << 8) | (hdr[3] & 0xFF);
        if ((flags & 0x03) == F_FIRST && readFully(in, 4) == null) return null;
        byte[] payload = frameSize == 0 ? new byte[0] : readFully(in, frameSize);
        if (payload == null) return null;
        return new Frame(hdr[0] & 0xFF, flags, payload);
    }

    /** Ghép FIRST/MIDDLE/LAST thành một message. Payload đã giải mã nếu có. */
    public static final class Assembler {
        private int channel = -1;
        private int flags;
        private final ByteArrayOutputStream buf = new ByteArrayOutputStream();

        public Message push(int channel, int flags, byte[] piece) {
            if ((flags & F_FIRST) != 0) {
                buf.reset();
                this.channel = channel;
                this.flags = flags;
            } else if (this.channel < 0) {
                this.channel = channel;
                this.flags = flags;
            }
            if (piece != null && piece.length > 0) {
                buf.write(piece, 0, piece.length);
            }
            if ((flags & F_LAST) != 0) {
                byte[] body = buf.toByteArray();
                int ch = this.channel;
                int fl = this.flags | (flags & (F_CTRL | F_ENC));
                buf.reset();
                this.channel = -1;
                return new Message(ch, fl, body);
            }
            return null;
        }
    }

    public static List<byte[]> splitTlsRecords(byte[] data) {
        List<byte[]> out = new ArrayList<byte[]>();
        if (data == null || data.length == 0) return out;
        int i = 0;
        while (i + 5 <= data.length) {
            int type = data[i] & 0xFF;
            if (type < 20 || type > 25) break;
            int len = ((data[i + 3] & 0xFF) << 8) | (data[i + 4] & 0xFF);
            int rec = 5 + len;
            if (len < 0 || i + rec > data.length) break;
            out.add(Arrays.copyOfRange(data, i, i + rec));
            i += rec;
        }
        if (out.isEmpty()) out.add(data);
        return out;
    }

    public static byte[] readFully(InputStream in, int n) throws IOException {
        byte[] buf = new byte[n];
        int o = 0;
        while (o < n) {
            int r = in.read(buf, o, n - o);
            if (r < 0) {
                if (o == 0) return null;
                throw new EOFException("đứt giữa frame");
            }
            o += r;
        }
        return buf;
    }
}
