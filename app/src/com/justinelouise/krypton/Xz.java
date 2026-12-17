package com.justinelouise.krypton;

import java.io.*;

/** Reads a .xz file (LZMA2 blocks) as a plain stream. Checksums are skipped; the rootfs is checked another way. */
final class Xz extends InputStream {
    private static final int MAX_DICT = 64 << 20;   // the largest window xz -9 uses

    private final InputStream in;
    private byte[] dict;                    // circular window of the last bytes written
    private int dictSize, pos, filled;
    private final byte[] one = new byte[1];

    // Pending output of the current chunk, handed out by read().
    private byte[] chunk = new byte[1 << 16];
    private int chunkLen, chunkPos;

    private boolean inBlock, done;
    private long blockBytes;                // compressed bytes of the block read so far
    private int checkSize, blockHeader;

    // LZMA state
    private int lc, lp, pb, state, rep0, rep1, rep2, rep3;
    private short[] probs;
    private int range, code;
    private byte[] src;
    private int srcPos, srcEnd;

    Xz(InputStream in) throws IOException {
        this.in = in;
        byte[] h = new byte[12];
        readFully(h, 12);
        if ((h[0] & 0xFF) != 0xFD || h[1] != '7' || h[2] != 'z' || h[3] != 'X' || h[4] != 'Z' || h[5] != 0) {
            throw new IOException("not an xz file");
        }
        int flags = h[7] & 0x0F;
        checkSize = flags == 0 ? 0 : flags <= 3 ? 4 : flags <= 6 ? 8 : flags <= 9 ? 16 : flags <= 12 ? 32 : 64;
    }

    @Override public int read() throws IOException {
        return read(one, 0, 1) == -1 ? -1 : one[0] & 0xFF;
    }

    @Override public int read(byte[] b, int off, int len) throws IOException {
        if (len == 0) return 0;
        while (chunkPos == chunkLen) {
            if (done) return -1;
            nextChunk();
        }
        int n = Math.min(len, chunkLen - chunkPos);
        System.arraycopy(chunk, chunkPos, b, off, n);
        chunkPos += n;
        return n;
    }

    @Override public void close() throws IOException {
        in.close();
    }

    private void readFully(byte[] b, int n) throws IOException {
        for (int i = 0; i < n; ) {
            int r = in.read(b, i, n - i);
            if (r < 0) throw new EOFException("xz file is cut short");
            i += r;
        }
    }

    private int u8() throws IOException {
        int c = in.read();
        if (c < 0) throw new EOFException("xz file is cut short");
        blockBytes++;
        return c;
    }

    /** Decodes the next LZMA2 chunk into `chunk`, moving on to the next block when one ends. */
    private void nextChunk() throws IOException {
        chunkLen = chunkPos = 0;
        if (!inBlock) {
            int first = in.read();
            if (first <= 0) {               // 0 = the index: no more blocks
                done = true;
                return;
            }
            startBlock(first);
        }
        int control = u8();
        if (control == 0) {                 // end of this block: padding, then the check
            long skip = (4 - (blockHeader + blockBytes) % 4) % 4 + checkSize;
            for (long i = 0; i < skip; i++) if (in.read() < 0) throw new EOFException("xz file is cut short");
            inBlock = false;
            return;
        }
        if (control == 1 || control == 2) {
            if (control == 1) resetDict();
            int n = ((u8() << 8) | u8()) + 1;
            ensureChunk(n);
            for (int i = 0; i < n; ) {
                int r = in.read(chunk, i, n - i);
                if (r < 0) throw new EOFException("xz file is cut short");
                i += r;
            }
            blockBytes += n;
            for (int i = 0; i < n; i++) put(chunk[i]);
            chunkLen = n;
            return;
        }
        if (control < 0x80) throw new IOException("bad xz data");
        int unpacked = (((control & 0x1F) << 16) | (u8() << 8) | u8()) + 1;
        int packed = ((u8() << 8) | u8()) + 1;
        int mode = (control >> 5) & 3;
        if (mode == 3) resetDict();
        if (mode >= 2) {
            int props = u8();
            if (props > 224) throw new IOException("bad xz data");
            pb = props / 45;
            props %= 45;
            lp = props / 9;
            lc = props % 9;
            if (lc + lp > 4) throw new IOException("bad xz data");
            probs = new short[1846 + (0x300 << (lc + lp))];
        }
        if (mode >= 1) resetState();
        if (probs == null) throw new IOException("bad xz data");
        if (src == null || src.length < packed) src = new byte[Math.max(packed, 1 << 16)];
        readFully(src, packed);
        blockBytes += packed;
        srcPos = 0;
        srcEnd = packed;
        ensureChunk(unpacked);
        lzma(unpacked);
    }

    private void ensureChunk(int n) {
        if (chunk.length < n) chunk = new byte[n];
    }

    private void startBlock(int sizeByte) throws IOException {
        int size = (sizeByte + 1) * 4;
        byte[] h = new byte[size - 1];
        readFully(h, size - 1);
        int flags = h[0] & 0xFF, at = 1;
        if ((flags & 0x40) != 0) at = skipVli(h, at);
        if ((flags & 0x80) != 0) at = skipVli(h, at);
        if ((flags & 3) != 0 || h[at] != 0x21 || h[at + 1] != 1) throw new IOException("unsupported xz filter");
        int dictProp = h[at + 2] & 0xFF;
        if (dictProp > 40) throw new IOException("bad xz dictionary");
        long want = dictProp == 40 ? 0xFFFFFFFFL : (2L | (dictProp & 1)) << (dictProp / 2 + 11);
        if (want > MAX_DICT) throw new IOException("xz dictionary too large");
        if (dict == null || dictSize != (int) want) {
            dictSize = (int) want;
            dict = new byte[dictSize];
        }
        resetDict();
        probs = null;
        inBlock = true;
        blockHeader = size;
        blockBytes = 0;
    }

    private static int skipVli(byte[] h, int at) {
        while ((h[at++] & 0x80) != 0) { }
        return at;
    }

    private void resetDict() {
        pos = filled = 0;
    }

    private void resetState() {
        state = rep0 = rep1 = rep2 = rep3 = 0;
        java.util.Arrays.fill(probs, (short) 1024);
    }

    private void put(byte b) {
        dict[pos] = b;
        if (++pos == dictSize) pos = 0;
        if (filled < dictSize) filled++;
    }

    private int back(int distance) {   // distance is zero based: 0 = the last byte
        int i = pos - distance - 1;
        return dict[i < 0 ? i + dictSize : i] & 0xFF;
    }

    // ---- LZMA ----

    private static final int IS_MATCH = 0, IS_REP = 192, IS_REP0 = 204, IS_REP1 = 216, IS_REP2 = 228,
            IS_REP0_LONG = 240, POS_SLOT = 432, SPEC_POS = 688, ALIGN = 802, LEN = 818, REP_LEN = 1332,
            LITERAL = 1846;

    private int bit(int p) throws IOException {
        int bound = (range >>> 11) * probs[p];
        int r;
        if ((code ^ 0x80000000) < (bound ^ 0x80000000)) {
            range = bound;
            probs[p] += (2048 - probs[p]) >>> 5;
            r = 0;
        } else {
            range -= bound;
            code -= bound;
            probs[p] -= probs[p] >>> 5;
            r = 1;
        }
        if ((range & 0xFF000000) == 0) {
            range <<= 8;
            code = (code << 8) | next();
        }
        return r;
    }

    private int next() throws IOException {
        if (srcPos >= srcEnd) throw new IOException("bad xz data");
        return src[srcPos++] & 0xFF;
    }

    private int tree(int base, int bits) throws IOException {
        int m = 1;
        for (int i = 0; i < bits; i++) m = (m << 1) | bit(base + m);
        return m - (1 << bits);
    }

    private int treeReverse(int base, int bits) throws IOException {
        int m = 1, v = 0;
        for (int i = 0; i < bits; i++) {
            int b = bit(base + m);
            m = (m << 1) | b;
            v |= b << i;
        }
        return v;
    }

    private int direct(int bits) throws IOException {
        int v = 0;
        for (int i = 0; i < bits; i++) {
            range >>>= 1;
            code -= range;
            int t = code >> 31;
            code += range & t;
            v = (v << 1) + t + 1;
            if ((range & 0xFF000000) == 0) {
                range <<= 8;
                code = (code << 8) | next();
            }
        }
        return v;
    }

    private int length(int base, int posState) throws IOException {
        if (bit(base) == 0) return tree(base + 2 + (posState << 3), 3) + 2;
        if (bit(base + 1) == 0) return tree(base + 130 + (posState << 3), 3) + 10;
        return tree(base + 258, 8) + 18;
    }

    private void lzma(int unpacked) throws IOException {
        if (next() != 0) throw new IOException("bad xz data");
        range = 0xFFFFFFFF;
        code = 0;
        for (int i = 0; i < 4; i++) code = (code << 8) | next();
        int out = 0, posMask = (1 << pb) - 1;
        while (out < unpacked) {
            int posState = pos & posMask;   // the window is a multiple of 16 bytes, so this equals the stream position
            if (bit(IS_MATCH + (state << 4) + posState) == 0) {
                int prev = filled == 0 ? 0 : back(0);
                int base = LITERAL + 0x300 * (((pos & ((1 << lp) - 1)) << lc) + (prev >> (8 - lc)));
                int sym = 1;
                if (state >= 7) {
                    int match = back(rep0);
                    while (sym < 0x100) {
                        int mb = (match >> 7) & 1;
                        match <<= 1;
                        int b = bit(base + ((1 + mb) << 8) + sym);
                        sym = (sym << 1) | b;
                        if (mb != b) break;
                    }
                }
                while (sym < 0x100) sym = (sym << 1) | bit(base + sym);
                chunk[out++] = (byte) sym;
                put((byte) sym);
                state = state < 4 ? 0 : state < 10 ? state - 3 : state - 6;
                continue;
            }
            int len;
            if (bit(IS_REP + state) == 0) {
                rep3 = rep2;
                rep2 = rep1;
                rep1 = rep0;
                len = length(LEN, posState);
                state = state < 7 ? 7 : 10;
                int slot = tree(POS_SLOT + (Math.min(len - 2, 3) << 6), 6);
                if (slot < 4) {
                    rep0 = slot;
                } else {
                    int bits = (slot >> 1) - 1;
                    rep0 = (2 | (slot & 1)) << bits;
                    if (slot < 14) rep0 += treeReverse(SPEC_POS + rep0 - slot - 1, bits);
                    else rep0 += direct(bits - 4) << 4 | treeReverse(ALIGN, 4);
                }
                if (rep0 == -1) {            // end marker: not used inside LZMA2
                    throw new IOException("bad xz data");
                }
            } else {
                if (filled == 0) throw new IOException("bad xz data");
                if (bit(IS_REP0 + state) == 0) {
                    if (bit(IS_REP0_LONG + (state << 4) + posState) == 0) {
                        state = state < 7 ? 9 : 11;
                        byte b = (byte) back(rep0);
                        chunk[out++] = b;
                        put(b);
                        continue;
                    }
                } else {
                    int d;
                    if (bit(IS_REP1 + state) == 0) {
                        d = rep1;
                    } else {
                        if (bit(IS_REP2 + state) == 0) {
                            d = rep2;
                        } else {
                            d = rep3;
                            rep3 = rep2;
                        }
                        rep2 = rep1;
                    }
                    rep1 = rep0;
                    rep0 = d;
                }
                len = length(REP_LEN, posState);
                state = state < 7 ? 8 : 11;
            }
            if (rep0 >= filled || rep0 >= dictSize) throw new IOException("bad xz data");
            if (out + len > unpacked) throw new IOException("bad xz data");
            for (int i = 0; i < len; i++) {
                byte b = (byte) back(rep0);
                chunk[out++] = b;
                put(b);
            }
        }
        chunkLen = out;
    }
}
