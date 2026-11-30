// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Protobuf wire encoder/decoder nhỏ, đủ cho các message GAL/AAW mà client gửi và đọc. */
public final class Proto {
    private Proto() {}

    public static byte[] cat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) n += p.length;
        byte[] out = new byte[n];
        int o = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, o, p.length);
            o += p.length;
        }
        return out;
    }

    public static byte[] varintField(int field, long value) {
        ByteArrayOutputStream o = new ByteArrayOutputStream(12);
        putVarint(o, (field << 3));
        putVarint(o, value);
        return o.toByteArray();
    }

    public static byte[] lenField(int field, byte[] data) {
        if (data == null) data = new byte[0];
        ByteArrayOutputStream o = new ByteArrayOutputStream(8 + data.length);
        putVarint(o, (field << 3) | 2);
        putVarint(o, data.length);
        try {
            o.write(data);
        } catch (IOException ignored) {
            // ByteArrayOutputStream không ném IOException
        }
        return o.toByteArray();
    }

    public static byte[] strField(int field, String text) {
        if (text == null) text = "";
        return lenField(field, text.getBytes(StandardCharsets.UTF_8));
    }

    public static void putVarint(ByteArrayOutputStream o, long value) {
        long v = value;
        while ((v & ~0x7FL) != 0) {
            o.write((int) ((v & 0x7F) | 0x80));
            v >>>= 7;
        }
        o.write((int) v);
    }

    public static final class Reader {
        private final byte[] b;
        private int i;
        public int field;
        public int wire;

        public Reader(byte[] data) {
            this.b = data == null ? new byte[0] : data;
        }

        public boolean next() {
            if (i >= b.length) return false;
            long key = readVarint();
            field = (int) (key >>> 3);
            wire = (int) (key & 7);
            return field != 0;
        }

        public long varint() {
            return readVarint();
        }

        public byte[] bytes() {
            int n = (int) readVarint();
            if (n < 0 || i + n > b.length) n = Math.max(0, b.length - i);
            byte[] out = Arrays.copyOfRange(b, i, i + n);
            i += n;
            return out;
        }

        public String str() {
            return new String(bytes(), StandardCharsets.UTF_8);
        }

        public void skip() {
            if (wire == 0) {
                readVarint();
            } else if (wire == 1) {
                i = Math.min(b.length, i + 8);
            } else if (wire == 2) {
                bytes();
            } else if (wire == 5) {
                i = Math.min(b.length, i + 4);
            } else {
                i = b.length;
            }
        }

        private long readVarint() {
            long result = 0;
            int shift = 0;
            while (i < b.length && shift < 64) {
                int x = b[i++] & 0xFF;
                result |= (long) (x & 0x7F) << shift;
                if ((x & 0x80) == 0) break;
                shift += 7;
            }
            return result;
        }
    }
}
