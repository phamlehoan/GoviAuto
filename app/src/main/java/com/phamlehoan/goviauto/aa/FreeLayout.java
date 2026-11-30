// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.graphics.RectF;

import java.util.List;

/**
 * Bố cục tự do (chế độ DesktopLayout.FREE): cây chia đôi. Lá = số ô (0..3, liền mạch); nút chia = hai nhánh
 * cạnh nhau (sideBySide) hoặc trên-dưới, ratio là phần của nhánh a (trái/trên).
 * Chuỗi lưu: lá = một chữ số; nút = 'h' (cạnh nhau) hoặc 'v' (trên-dưới) + 2 chữ số % + nhánh a + nhánh b.
 */
final class FreeLayout {
    static final float MIN_RATIO = 0.12f;
    static final float MAX_RATIO = 0.88f;

    static final class Node {
        int leaf = -1;
        boolean sideBySide;
        float ratio = 0.5f;
        Node a;
        Node b;

        boolean isLeaf() { return leaf >= 0; }
    }

    private FreeLayout() {}

    static Node leaf(int pane) {
        Node n = new Node();
        n.leaf = pane;
        return n;
    }

    static Node split(boolean sideBySide, float ratio, Node a, Node b) {
        Node n = new Node();
        n.sideBySide = sideBySide;
        n.ratio = ratio;
        n.a = a;
        n.b = b;
        return n;
    }

    static int count(Node n) {
        if (n == null) return 0;
        return n.isLeaf() ? 1 : count(n.a) + count(n.b);
    }

    static void leaves(Node n, List<Integer> out) {
        if (n == null) return;
        if (n.isLeaf()) {
            out.add(Integer.valueOf(n.leaf));
            return;
        }
        leaves(n.a, out);
        leaves(n.b, out);
    }

    /** Tính rect từng ô (theo chỉ số lá) trong vùng cho trước. */
    static void compute(Node n, float l, float t, float r, float b, float gap, RectF[] out) {
        for (int i = 0; i < out.length; i++) {
            if (out[i] == null) out[i] = new RectF();
            out[i].setEmpty();
        }
        place(n, l, t, r, b, gap, out);
    }

    private static void place(Node n, float l, float t, float r, float b, float gap, RectF[] out) {
        if (n == null) return;
        if (n.isLeaf()) {
            if (n.leaf >= 0 && n.leaf < out.length) out[n.leaf].set(l, t, r, b);
            return;
        }
        if (n.sideBySide) {
            float mid = l + (r - l - gap) * n.ratio;
            place(n.a, l, t, mid, b, gap, out);
            place(n.b, mid + gap, t, r, b, gap, out);
        } else {
            float mid = t + (b - t - gap) * n.ratio;
            place(n.a, l, t, r, mid, gap, out);
            place(n.b, l, mid + gap, r, b, gap, out);
        }
    }

    /** Rect (l,t,r,b) của một nút trong cây; false nếu không thấy. */
    static boolean rectOf(Node root, Node target, float l, float t, float r, float b, float gap, float[] out) {
        if (root == null) return false;
        if (root == target) {
            out[0] = l;
            out[1] = t;
            out[2] = r;
            out[3] = b;
            return true;
        }
        if (root.isLeaf()) return false;
        if (root.sideBySide) {
            float mid = l + (r - l - gap) * root.ratio;
            return rectOf(root.a, target, l, t, mid, b, gap, out)
                    || rectOf(root.b, target, mid + gap, t, r, b, gap, out);
        }
        float mid = t + (b - t - gap) * root.ratio;
        return rectOf(root.a, target, l, t, r, mid, gap, out)
                || rectOf(root.b, target, l, mid + gap, r, b, gap, out);
    }

    /** Gom mọi nút chia cùng rect của chúng (để tìm khe gần ngón tay). */
    static void collectSplits(Node n, float l, float t, float r, float b, float gap,
            List<Node> nodes, List<float[]> rects) {
        if (n == null || n.isLeaf()) return;
        nodes.add(n);
        rects.add(new float[]{l, t, r, b});
        if (n.sideBySide) {
            float mid = l + (r - l - gap) * n.ratio;
            collectSplits(n.a, l, t, mid, b, gap, nodes, rects);
            collectSplits(n.b, mid + gap, t, r, b, gap, nodes, rects);
        } else {
            float mid = t + (b - t - gap) * n.ratio;
            collectSplits(n.a, l, t, r, mid, gap, nodes, rects);
            collectSplits(n.b, l, mid + gap, r, b, gap, nodes, rects);
        }
    }

    /** Bỏ cả cây con target: nhánh còn lại thế chỗ cha. Trả gốc mới (null nếu target là gốc). */
    static Node remove(Node root, Node target) {
        if (root == null || root == target) return null;
        if (root.isLeaf()) return root;
        if (root.a == target) return root.b;
        if (root.b == target) return root.a;
        root.a = remove(root.a, target);
        root.b = remove(root.b, target);
        return root;
    }

    /** Đổi số ô theo bảng map[cũ] = mới. */
    static void relabel(Node n, int[] map) {
        if (n == null) return;
        if (n.isLeaf()) {
            n.leaf = map[n.leaf];
            return;
        }
        relabel(n.a, map);
        relabel(n.b, map);
    }

    // ----- lưu / đọc -----

    static String encode(Node n) {
        StringBuilder sb = new StringBuilder();
        write(n, sb);
        return sb.toString();
    }

    private static void write(Node n, StringBuilder sb) {
        if (n.isLeaf()) {
            sb.append((char) ('0' + n.leaf));
            return;
        }
        int pct = Math.round(n.ratio * 100f);
        if (pct < 5) pct = 5;
        if (pct > 95) pct = 95;
        sb.append(n.sideBySide ? 'h' : 'v');
        if (pct < 10) sb.append('0');
        sb.append(pct);
        write(n.a, sb);
        write(n.b, sb);
    }

    /** Đọc chuỗi đã lưu; null nếu hỏng hoặc số ô ngoài 1..4. */
    static Node parse(String s) {
        if (s == null || s.length() == 0) return null;
        int[] pos = {0};
        try {
            Node n = read(s, pos);
            if (pos[0] != s.length()) return null;
            int c = count(n);
            if (c < 1 || c > 4) return null;
            return n;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Node read(String s, int[] pos) {
        char ch = s.charAt(pos[0]++);
        if (ch >= '0' && ch <= '3') return leaf(ch - '0');
        boolean sbs;
        if (ch == 'h') sbs = true;
        else if (ch == 'v') sbs = false;
        else throw new IllegalArgumentException("bad");
        int pct = Integer.parseInt(s.substring(pos[0], pos[0] + 2));
        pos[0] += 2;
        Node a = read(s, pos);
        Node b = read(s, pos);
        return split(sbs, pct / 100f, a, b);
    }

    // ----- đổi bố cục có sẵn (ô chia hình chữ nhật) thành cây -----

    /** Dựng cây từ rect của n ô (chỉ số = số ô). Bố cục có sẵn đều chia được bằng nhát cắt thẳng; null nếu không. */
    static Node fromRects(RectF[] r, int n) {
        int[] idx = new int[n];
        for (int i = 0; i < n; i++) idx[i] = i;
        return build(r, idx, n);
    }

    private static Node build(RectF[] r, int[] idx, int cnt) {
        if (cnt == 1) return leaf(idx[0]);
        float L = Float.MAX_VALUE, T = Float.MAX_VALUE, R = -Float.MAX_VALUE, B = -Float.MAX_VALUE;
        for (int k = 0; k < cnt; k++) {
            RectF q = r[idx[k]];
            L = Math.min(L, q.left);
            T = Math.min(T, q.top);
            R = Math.max(R, q.right);
            B = Math.max(B, q.bottom);
        }
        for (int pass = 0; pass < 2; pass++) {
            boolean sbs = pass == 0;
            for (int k = 0; k < cnt; k++) {
                float c = sbs ? r[idx[k]].right : r[idx[k]].bottom;
                if (c >= (sbs ? R : B) - 1.5f) continue;
                int[] ga = new int[cnt];
                int[] gb = new int[cnt];
                int na = 0, nb = 0;
                float minB = Float.MAX_VALUE;
                boolean ok = true;
                for (int j = 0; j < cnt && ok; j++) {
                    RectF q = r[idx[j]];
                    float lo = sbs ? q.left : q.top;
                    float hi = sbs ? q.right : q.bottom;
                    if (hi <= c + 1.5f) ga[na++] = idx[j];
                    else if (lo >= c + 1.5f) {
                        gb[nb++] = idx[j];
                        minB = Math.min(minB, lo);
                    } else ok = false;
                }
                if (!ok || na == 0 || nb == 0) continue;
                float gap = minB - c;
                float total = (sbs ? R - L : B - T) - gap;
                float ratio = ((c - (sbs ? L : T)) / Math.max(1f, total));
                if (ratio < 0.08f) ratio = 0.08f;
                if (ratio > 0.92f) ratio = 0.92f;
                Node childA = build(r, ga, na);
                Node childB = build(r, gb, nb);
                if (childA == null || childB == null) continue;
                return split(sbs, ratio, childA, childB);
            }
        }
        return null;
    }
}
