package fr.eloane.banshee.extract;

/**
 * Amiga graphics decoding.
 * Palettes are {@code int[]} of {@code 0xRRGGBB}; index images are {@code byte[]} row-major.
 */
public final class Amiga {

    private Amiga() {
    }

    /** AGA palette as stored by LoadRGB32-less code: pairs of words (high nibbles, low nibbles). */
    public static int[] agaPal(byte[] d, int off, int n) {
        int[] p = new int[n];
        for (int i = 0; i < n; i++) {
            int hi = Bytes.u16(d, off + 4 * i), lo = Bytes.u16(d, off + 4 * i + 2);
            int r = (hi >> 8 & 15) << 4 | (lo >> 8 & 15);
            int g = (hi >> 4 & 15) << 4 | (lo >> 4 & 15);
            int b = (hi & 15) << 4 | (lo & 15);
            p[i] = r << 16 | g << 8 | b;
        }
        return p;
    }

    public static int[] agaPal(byte[] d, int off) {
        return agaPal(d, off, 256);
    }

    /** OCS palette: one {@code 0RGB} word per colour, nibbles scaled by 17. */
    public static int[] ocsPal(byte[] d, int off, int n) {
        int[] p = new int[n];
        for (int i = 0; i < n; i++) {
            int w = Bytes.u16(d, off + 2 * i);
            p[i] = (w >> 8 & 15) * 17 << 16 | (w >> 4 & 15) * 17 << 8 | (w & 15) * 17;
        }
        return p;
    }

    /** Palette of {@code n} (R,G,B) bytes . */
    public static int[] rgbBytes(byte[] d, int off, int n) {
        int[] p = new int[n];
        for (int i = 0; i < n; i++) {
            p[i] = (d[off + 3 * i] & 0xff) << 16 | (d[off + 3 * i + 1] & 0xff) << 8 | d[off + 3 * i + 2] & 0xff;
        }
        return p;
    }

    /**
     * Bitplanes → indices ({@code amiimg.planar}). Values above 255 (depth &gt; 8) do not occur;
     * result is {@code int[]} so that HAM8 control bits stay available.
     */
    public static int[] planar(byte[] d, int off, int w, int h, int depth, boolean interleaved) {
        int bpr = w / 8;
        int[] idx = new int[w * h];
        for (int p = 0; p < depth; p++) {
            for (int y = 0; y < h; y++) {
                int row = interleaved ? off + (y * depth + p) * bpr : off + (p * h + y) * bpr;
                for (int xb = 0; xb < bpr; xb++) {
                    int b = row + xb < d.length ? d[row + xb] & 0xff : 0;
                    if (b == 0) {
                        continue;
                    }
                    int base = y * w + xb * 8;
                    for (int bit = 0; bit < 8; bit++) {
                        if ((b & 0x80 >> bit) != 0) {
                            idx[base + bit] |= 1 << p;
                        }
                    }
                }
            }
        }
        return idx;
    }

    public static byte[] toBytes(int[] idx) {
        byte[] b = new byte[idx.length];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) idx[i];
        }
        return b;
    }

    /** HAM8 decode ({@code amiimg.ham8}); {@code pal} = 64 base colours. Returns RGB pixels. */
    public static int[] ham8(int[] idx, int w, int h, int[] pal) {
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            int r = pal[0] >> 16 & 0xff, g = pal[0] >> 8 & 0xff, b = pal[0] & 0xff;
            for (int x = 0; x < w; x++) {
                int v = idx[y * w + x];
                int k = v >> 6 & 3;
                int val = (v & 63) << 2;
                switch (k) {
                    case 0 -> {
                        int c = pal[v & 63];
                        r = c >> 16 & 0xff;
                        g = c >> 8 & 0xff;
                        b = c & 0xff;
                    }
                    case 1 -> b = val | (b & 3);
                    case 2 -> r = val | (r & 3);
                    default -> g = val | (g & 3);
                }
                out[y * w + x] = 0xff000000 | r << 16 | g << 8 | b;
            }
        }
        return out;
    }

    /** RGB pixels {@code pal[idx]}. */
    public static int[] lookup(int[] idx, int[] pal) {
        int[] o = new int[idx.length];
        for (int i = 0; i < o.length; i++) {
            o[i] = 0xff000000 | pal[idx[i]];
        }
        return o;
    }

    // ------------------------------------------------------------------ sprites

    /** Sprite-table entry: {@code >IHHhhhhhh} = offset, width in words, height, hotspot x/y, bbox[4]. */
    public record SpriteEntry(int off, int words, int height, int hotX, int hotY, int[] bbox) {
        public int width() {
            return words * 16;
        }
    }

    /** {@code sprites.table}: entries + base of the graphics data ({@code tpos + table size}). */
    public record SpriteTable(SpriteEntry[] entries, int base) {
    }

    public static SpriteTable spriteTable(byte[] d, int tpos) {
        int tsz = Bytes.u32(d, tpos);
        int n = (tsz - 4) / 20;
        SpriteEntry[] e = new SpriteEntry[n];
        for (int i = 0; i < n; i++) {
            int p = tpos + 4 + 20 * i;
            int[] bb = new int[4];
            for (int k = 0; k < 4; k++) {
                bb[k] = (short) Bytes.u16(d, p + 12 + 2 * k);
            }
            e[i] = new SpriteEntry(Bytes.u32(d, p), Bytes.u16(d, p + 4), Bytes.u16(d, p + 6),
                    (short) Bytes.u16(d, p + 8), (short) Bytes.u16(d, p + 10), bb);
        }
        return new SpriteTable(e, tpos + tsz);
    }

    /** Decoded sprite: colour indices (6 planes) and mask (plane 0, 0/1). */
    public record Sprite(int w, int h, byte[] idx, byte[] mask) {
        public boolean isEmpty() {
            return w * h == 0;
        }
    }

    /** {@code sprites.decode}: 7 row-interleaved planes (mask + 6 colour); null if truncated. */
    public static Sprite decodeSprite(byte[] d, int base, SpriteEntry e) {
        int bpr = e.words * 2;
        int h = e.height;
        long start = (long) base + (e.off & 0xffffffffL);
        long need = (long) bpr * 7 * h;
        if (start > d.length || start + need > d.length) {
            if (need == 0 && start <= d.length) {
                return new Sprite(e.width(), h, new byte[0], new byte[0]);
            }
            return null;
        }
        int w = e.width();
        byte[] idx = new byte[w * h];
        byte[] mask = new byte[w * h];
        int s = (int) start;
        for (int y = 0; y < h; y++) {
            for (int p = 0; p < 7; p++) {
                int row = s + (y * 7 + p) * bpr;
                for (int xb = 0; xb < bpr; xb++) {
                    int b = d[row + xb] & 0xff;
                    for (int bit = 0; bit < 8; bit++) {
                        if ((b & 0x80 >> bit) != 0) {
                            int i = y * w + xb * 8 + bit;
                            if (p == 0) {
                                mask[i] = 1;
                            } else {
                                idx[i] |= (byte) (1 << (p - 1));
                            }
                        }
                    }
                }
            }
        }
        return new Sprite(w, h, idx, mask);
    }

    /** {@code sprites.rgba}: colour from {@code pal[idx]}, alpha = mask * 255. */
    public static Img spriteRgba(Sprite s, int[] pal) {
        int[] a = new int[s.w * s.h];
        for (int i = 0; i < a.length; i++) {
            a[i] = (s.mask[i] != 0 ? 0xff000000 : 0) | pal[s.idx[i] & 0xff];
        }
        return Img.rgba(s.w, s.h, a);
    }

    /** {@code sprites.sheet}: grid of RGBA images, cell = max size + pad, transparent background. */
    public static Img sheet(java.util.List<Img> imgs, int cols, int pad) {
        if (imgs.isEmpty()) {
            return null;
        }
        int cw = 0, ch = 0;
        for (Img i : imgs) {
            cw = Math.max(cw, i.w);
            ch = Math.max(ch, i.h);
        }
        cw += pad;
        ch += pad;
        int rows = (imgs.size() + cols - 1) / cols;
        Img s = Img.rgba(cols * cw, rows * ch);
        for (int k = 0; k < imgs.size(); k++) {
            Img i = imgs.get(k);
            int y0 = k / cols * ch, x0 = k % cols * cw;
            for (int y = 0; y < i.h; y++) {
                for (int x = 0; x < i.w; x++) {
                    s.argb[(y0 + y) * s.w + x0 + x] = i.argbAt(y * i.w + x);
                }
            }
        }
        return s;
    }
}
