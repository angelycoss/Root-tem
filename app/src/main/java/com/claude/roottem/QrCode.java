package com.claude.roottem;

import java.nio.charset.StandardCharsets;

/** Generador mínimo de códigos QR (modo bytes, corrección M, versiones 1 a 10). Sin dependencias. */
public final class QrCode {
    private static final int[] ECC_PER_BLOCK = {-1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26};
    private static final int[] NUM_BLOCKS = {-1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5};
    private static final int MAX_VERSION = 9;

    public final int size;
    private final int version;
    private final boolean[][] modules;
    private final boolean[][] isFunction;

    public static QrCode encode(String text) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        int ver = 1;
        for (; ; ver++) {
            if (ver > MAX_VERSION) throw new IllegalArgumentException("Texto demasiado largo para el QR");
            int cap = numDataCodewords(ver) * 8;
            int need = 4 + 8 + data.length * 8;
            if (need <= cap) break;
        }
        BitBuf bb = new BitBuf();
        bb.append(0x4, 4);
        bb.append(data.length, 8);
        for (byte b : data) bb.append(b & 0xFF, 8);
        int cap = numDataCodewords(ver) * 8;
        bb.append(0, Math.min(4, cap - bb.len));
        bb.append(0, (8 - bb.len % 8) % 8);
        for (int pad = 0xEC; bb.len < cap; pad ^= 0xEC ^ 0x11) bb.append(pad, 8);
        byte[] cw = new byte[bb.len / 8];
        for (int i = 0; i < bb.len; i++) cw[i >>> 3] |= (bb.get(i) ? 1 : 0) << (7 - (i & 7));
        return new QrCode(ver, cw);
    }

    public boolean get(int x, int y) {
        return x >= 0 && x < size && y >= 0 && y < size && modules[y][x];
    }

    private QrCode(int ver, byte[] dataCodewords) {
        version = ver;
        size = ver * 4 + 17;
        modules = new boolean[size][size];
        isFunction = new boolean[size][size];
        drawFunctionPatterns();
        byte[] all = addEccAndInterleave(dataCodewords);
        drawCodewords(all);
        int best = 0;
        long bestPen = Long.MAX_VALUE;
        for (int m = 0; m < 8; m++) {
            applyMask(m);
            drawFormatBits(m);
            long pen = penalty();
            if (pen < bestPen) { bestPen = pen; best = m; }
            applyMask(m);
        }
        applyMask(best);
        drawFormatBits(best);
    }

    private void setFn(int x, int y, boolean dark) {
        modules[y][x] = dark;
        isFunction[y][x] = true;
    }

    private void drawFunctionPatterns() {
        for (int i = 0; i < size; i++) {
            setFn(6, i, i % 2 == 0);
            setFn(i, 6, i % 2 == 0);
        }
        drawFinder(3, 3);
        drawFinder(size - 4, 3);
        drawFinder(3, size - 4);
        int[] al = alignPositions();
        int n = al.length;
        for (int i = 0; i < n; i++)
            for (int j = 0; j < n; j++)
                if (!((i == 0 && j == 0) || (i == 0 && j == n - 1) || (i == n - 1 && j == 0))) drawAlign(al[i], al[j]);
        drawFormatBits(0);
        drawVersion();
    }

    private void drawFormatBits(int mask) {
        int data = (0 << 3) | mask; // corrección M = 00
        int rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = ((data << 10) | rem) ^ 0x5412;
        for (int i = 0; i <= 5; i++) setFn(8, i, bit(bits, i));
        setFn(8, 7, bit(bits, 6));
        setFn(8, 8, bit(bits, 7));
        setFn(7, 8, bit(bits, 8));
        for (int i = 9; i < 15; i++) setFn(14 - i, 8, bit(bits, i));
        for (int i = 0; i < 8; i++) setFn(size - 1 - i, 8, bit(bits, i));
        for (int i = 8; i < 15; i++) setFn(8, size - 15 + i, bit(bits, i));
        setFn(8, size - 8, true);
    }

    private void drawVersion() {
        if (version < 7) return;
        int rem = version;
        for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
        int bits = (version << 12) | rem;
        for (int i = 0; i < 18; i++) {
            boolean b = bit(bits, i);
            int a = size - 11 + i % 3, c = i / 3;
            setFn(a, c, b);
            setFn(c, a, b);
        }
    }

    private void drawFinder(int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++)
            for (int dx = -4; dx <= 4; dx++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                int x = cx + dx, y = cy + dy;
                if (x >= 0 && x < size && y >= 0 && y < size) setFn(x, y, dist != 2 && dist != 4);
            }
    }

    private void drawAlign(int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++)
            for (int dx = -2; dx <= 2; dx++)
                setFn(cx + dx, cy + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
    }

    private int[] alignPositions() {
        if (version == 1) return new int[0];
        int n = version / 7 + 2;
        int step = (version == 32) ? 26 : (version * 4 + n * 2 + 1) / (n * 2 - 2) * 2;
        int[] r = new int[n];
        r[0] = 6;
        for (int i = n - 1, pos = size - 7; i >= 1; i--, pos -= step) r[i] = pos;
        return r;
    }

    private static int rawModules(int ver) {
        int r = (16 * ver + 128) * ver + 64;
        if (ver >= 2) {
            int n = ver / 7 + 2;
            r -= (25 * n - 10) * n - 55;
            if (ver >= 7) r -= 36;
        }
        return r;
    }

    private static int numDataCodewords(int ver) {
        return rawModules(ver) / 8 - ECC_PER_BLOCK[ver] * NUM_BLOCKS[ver];
    }

    private byte[] addEccAndInterleave(byte[] data) {
        int nb = NUM_BLOCKS[version], eccLen = ECC_PER_BLOCK[version];
        int raw = rawModules(version) / 8;
        int numShort = nb - raw % nb;
        int shortLen = raw / nb;
        byte[][] blocks = new byte[nb][];
        byte[] div = rsDivisor(eccLen);
        for (int i = 0, k = 0; i < nb; i++) {
            int dl = shortLen - eccLen + (i < numShort ? 0 : 1);
            byte[] d = java.util.Arrays.copyOfRange(data, k, k + dl);
            k += dl;
            byte[] blk = java.util.Arrays.copyOf(d, shortLen + 1);
            byte[] ecc = rsRemainder(d, div);
            System.arraycopy(ecc, 0, blk, blk.length - eccLen, eccLen);
            blocks[i] = blk;
        }
        byte[] res = new byte[raw];
        for (int i = 0, k = 0; i < blocks[0].length; i++)
            for (int j = 0; j < nb; j++)
                if (i != shortLen - eccLen || j >= numShort) res[k++] = blocks[j][i];
        return res;
    }

    private void drawCodewords(byte[] data) {
        int i = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++)
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean up = ((right + 1) & 2) == 0;
                    int y = up ? size - 1 - vert : vert;
                    if (!isFunction[y][x] && i < data.length * 8) {
                        modules[y][x] = bit(data[i >>> 3] & 0xFF, 7 - (i & 7));
                        i++;
                    }
                }
        }
    }

    private void applyMask(int m) {
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++) {
                boolean inv;
                switch (m) {
                    case 0: inv = (x + y) % 2 == 0; break;
                    case 1: inv = y % 2 == 0; break;
                    case 2: inv = x % 3 == 0; break;
                    case 3: inv = (x + y) % 3 == 0; break;
                    case 4: inv = (x / 3 + y / 2) % 2 == 0; break;
                    case 5: inv = x * y % 2 + x * y % 3 == 0; break;
                    case 6: inv = (x * y % 2 + x * y % 3) % 2 == 0; break;
                    default: inv = ((x + y) % 2 + x * y % 3) % 2 == 0; break;
                }
                if (!isFunction[y][x] && inv) modules[y][x] = !modules[y][x];
            }
    }

    private long penalty() {
        long r = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (int a = 0; a < size; a++) {
                int run = 0;
                boolean prev = false;
                int[] hist = new int[7];
                for (int b = 0; b < size; b++) {
                    boolean c = pass == 0 ? modules[a][b] : modules[b][a];
                    if (b > 0 && c == prev) {
                        run++;
                        if (run == 5) r += 3; else if (run > 5) r++;
                    } else {
                        run = 1;
                    }
                    prev = c;
                }
                // patrón tipo buscador 1:1:3:1:1
                for (int b = 0; b + 11 <= size; b++) {
                    boolean m1 = true, m2 = true;
                    int[] p1 = {1, 0, 1, 1, 1, 0, 1, 0, 0, 0, 0};
                    int[] p2 = {0, 0, 0, 0, 1, 0, 1, 1, 1, 0, 1};
                    for (int k = 0; k < 11; k++) {
                        boolean c = pass == 0 ? modules[a][b + k] : modules[b + k][a];
                        if (c != (p1[k] == 1)) m1 = false;
                        if (c != (p2[k] == 1)) m2 = false;
                    }
                    if (m1) r += 40;
                    if (m2) r += 40;
                }
            }
        }
        for (int y = 0; y + 1 < size; y++)
            for (int x = 0; x + 1 < size; x++) {
                boolean c = modules[y][x];
                if (c == modules[y][x + 1] && c == modules[y + 1][x] && c == modules[y + 1][x + 1]) r += 3;
            }
        int dark = 0;
        for (boolean[] row : modules) for (boolean c : row) if (c) dark++;
        int total = size * size;
        int k = (int) ((Math.abs(dark * 20L - total * 10L) + total - 1) / total) - 1;
        r += Math.max(k, 0) * 10L;
        return r;
    }

    private static boolean bit(int x, int i) { return ((x >>> i) & 1) != 0; }

    private static byte[] rsDivisor(int degree) {
        byte[] r = new byte[degree];
        r[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < r.length; j++) {
                r[j] = (byte) mul(r[j] & 0xFF, root);
                if (j + 1 < r.length) r[j] ^= r[j + 1];
            }
            root = mul(root, 0x02);
        }
        return r;
    }

    private static byte[] rsRemainder(byte[] data, byte[] div) {
        byte[] r = new byte[div.length];
        for (byte b : data) {
            int f = (b ^ r[0]) & 0xFF;
            System.arraycopy(r, 1, r, 0, r.length - 1);
            r[r.length - 1] = 0;
            for (int i = 0; i < r.length; i++) r[i] ^= mul(div[i] & 0xFF, f);
        }
        return r;
    }

    private static int mul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z;
    }

    private static final class BitBuf {
        private boolean[] a = new boolean[4096];
        int len = 0;
        void append(int val, int n) {
            for (int i = n - 1; i >= 0; i--) a[len++] = ((val >>> i) & 1) != 0;
        }
        boolean get(int i) { return a[i]; }
    }
}
