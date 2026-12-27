package fr.eloane.banshee.engine;

import static fr.eloane.banshee.engine.Fixed.w;

/**
 * The light layer of the 8-plane levels (levels 4 and 5, {@code shieldMode != 0}): a one-bit mask of the screen
 * where the searchlight polygons are drawn every tick, and the "is the ship lit" test made against it at the end
 * of the tick. A ship found lit loses energy on the next tick ({@link Game}, after the enemies).
 *
 * <p>The mask is 256 lines of 0x60 bytes (768 bits, only the first 288 used by the polygons, x 0 = playfield x
 * of the first 32-pixel column of the scroll), addressed linearly like a bitplane, so spans that run past a line
 * end wrap onto the next line as in the original.
 */
final class LightLayer {

    static final int LINES = 256;
    private static final int LONGS_PER_LINE = 0x60 / 4;
    private static final int RIGHT = 0x11f;
    /** Script globals: light hold (set by the final boss), light-source requests of this tick, sources shown. */
    private static final int LIGHT_HOLD = 0x3fa, LIGHT_REQUEST = 0x4ec, LIGHT_REQUEST_2 = 0x4ee, LIGHT_SOURCES = 0x4f0;
    /** Size of the shared list of registered polygons. */
    private static final int LIST = 64;

    private final Game g;
    private final int[] mask = new int[LINES * LONGS_PER_LINE];
    /** Polygons registered by the enemy update; entries stay until overwritten (see {@link #count}). */
    private final Enemy[] list = new Enemy[LIST];
    private int write;
    /** Registered polygons not yet tested; reset only by the lit test, so it grows while the test is held. */
    private int count;
    /** The layer is frozen this tick: no clear, no lit test (lightHold set and no player looping). */
    boolean held;

    LightLayer(Game g) {
        this.g = g;
    }

    /** Called by a light-polygon object on each of its ticks. */
    void register(Enemy e) {
        if (write < LIST) list[write] = e;
        write++;
        count = w(count + 1);
    }

    /** Bookkeeping before the polygons are drawn: clears the mask unless the layer is held. */
    void prepare() {
        if (g.shieldMode == 0) return;
        if (g.players[0].loopIndex < 0 && g.players[1].loopIndex < 0) {
            held = true;
            if (g.global(LIGHT_HOLD) != 0) return;
        }
        held = false;
        g.setGlobal(LIGHT_SOURCES, w(g.global(LIGHT_REQUEST) + g.global(LIGHT_REQUEST_2)));
        g.setGlobal(LIGHT_REQUEST, 0);
        java.util.Arrays.fill(mask, 0);
    }

    /** Draws every registered polygon; a polygon entirely off screen gets state -1 (its object is removed). */
    void draw(NativesHigh n) {
        write = 0;
        int c = count & 0xffff;
        for (int i = 0; i < c && i < LIST; i++) {
            Enemy e = list[i];
            if (e != null && polygon(n, e)) n.setLightWord(e, 0x20, -1);
        }
    }

    /** End-of-tick test: sets the lit flag of the ships whose silhouette overlaps the mask. */
    void test() {
        if (g.shieldMode == 0 || held || count == 0) return;
        count = 0;
        for (Player p : g.players) p.lit = false;
        for (Player p : g.players) {
            if (g.inPlay(p) && touches(p)) p.lit = true;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // polygon

    /** 16-bit quotient of a 32-bit dividend (the low word of the dividend when it does not fit). */
    private static int q16(int n, int d) {
        return w(Enemies.divs(n, w(d)));
    }

    private int[] px = new int[16], py = new int[16];
    private int pn;

    private void emit(int x, int y) {
        px[pn] = w(x);
        py[pn] = w(y);
        pn++;
    }

    /**
     * Clips the outline of a polygon to x 0..287 and fills it. The vertices are the screen points of its parts,
     * walked backwards from the first highest one. True = entirely off screen.
     */
    private boolean polygon(NativesHigh n, Enemy e) {
        int verts = w(n.lightWord(e, 0x28)) + 1;
        if (verts <= 0) return true;
        int[] xs = new int[verts], ys = new int[verts];
        int top = 0, minY = 0x100, maxY = 0;
        for (int i = 0; i < verts; i++) {
            xs[i] = w(n.lightWord(e, 0x36 + 16 * i));
            ys[i] = w(n.lightWord(e, 0x38 + 16 * i));
            if (ys[i] < minY) {
                minY = ys[i];
                top = i;
            }
            if (ys[i] > maxY) maxY = ys[i];
        }
        if (maxY == 0 || minY == 0x100) return true;

        if (px.length < 2 * verts + 4) {
            px = new int[2 * verts + 4];
            py = new int[2 * verts + 4];
        }
        pn = 0;
        int ax = xs[top], ay = ys[top];
        if (ax >= 0 && ax <= RIGHT) emit(ax, ay);
        int i = top;
        for (int k = 0; k < verts; k++) {
            i = i == 0 ? verts - 1 : i - 1;
            int bx = xs[i], by = ys[i];
            if (ax < 0) {
                if (bx >= 0) {
                    emit(0, ay - q16(w(ax) * w(by - ay), bx - ax));
                    if (bx <= RIGHT) emit(bx, by);
                    else emit(RIGHT, by - q16(w(bx - RIGHT) * w(ay - by), ax - bx));
                }
            } else if (ax > RIGHT) {
                if (bx <= RIGHT) {
                    emit(RIGHT, ay - q16(w(ax - RIGHT) * w(by - ay), bx - ax));
                    if (bx >= 0) emit(bx, by);
                    else emit(0, by - q16(w(bx) * w(ay - by), ax - bx));
                }
            } else if (bx < 0) {
                emit(0, by - q16(w(bx) * w(ay - by), ax - bx));
            } else if (bx > RIGHT) {
                emit(RIGHT, by - q16(w(bx - RIGHT) * w(ay - by), ax - bx));
            } else {
                emit(bx, by);
            }
            ax = bx;
            ay = by;
        }
        if (pn == 0) return false;
        return fill();
    }

    /**
     * Scan fill of the clipped outline from its start point, a left chain walking forwards and a right chain
     * walking backwards (both 16.16 fixed point, restarted at each vertex). True = no visible line.
     */
    private boolean fill() {
        int m = pn;
        // closed outline: the start point at both ends
        int[] cx = new int[m + 1], cy = new int[m + 1];
        if (py[0] > py[m - 1]) {
            cx[0] = px[m - 1];
            cy[0] = py[m - 1];
            System.arraycopy(px, 0, cx, 1, m);
            System.arraycopy(py, 0, cy, 1, m);
        } else {
            System.arraycopy(px, 0, cx, 0, m);
            System.arraycopy(py, 0, cy, 0, m);
            cx[m] = px[0];
            cy[m] = py[0];
        }
        int left = 1, right = m;
        int xl = 0, xr = 0, sl = 0, sr = 0, restL = 0, restR = 0, dl, dr;
        int y = cy[0];
        boolean resume = false;
        if (y < 0) {
            // start above the screen: begin both chains at line 0
            int i = left;
            do {
                if (i == right) return true;
                i++;
            } while (cy[i - 1] <= 0);
            left = i;
            int x0 = cx[i - 2], y0 = cy[i - 2];
            xl = x0 << 16;
            int dx = w(cx[i - 1] - x0);
            if (dx != 0) {
                int q = q16(dx << 8, cy[i - 1] - y0);
                sl = q << 8;
                xl -= (w(y0) * q) << 8;
            }
            dl = cy[i - 1];
            int j = right - 1;
            while (cy[j] <= 0) {
                if (--j < 0) return false;
            }
            right = j;
            x0 = cx[j + 1];
            y0 = cy[j + 1];
            xr = x0 << 16;
            dx = w(cx[j] - x0);
            if (dx != 0) {
                int q = q16(dx << 8, cy[j] - y0);
                sr = q << 8;
                xr -= (w(y0) * q) << 8;
            }
            dr = cy[j];
            y = 0;
            resume = true;
        } else {
            dl = dr = 0;
        }
        while (true) {
            if (!resume) {
                boolean fetchRight = true;
                if (restL == 0) {
                    int i = left, d;
                    while (true) {
                        if (i > m) return false;
                        d = w(cy[i] - y);
                        i++;
                        if (d > 0) break;
                        if (d < 0) return false;
                    }
                    left = i;
                    int x0 = cx[i - 2];
                    xl = x0 << 16;
                    int dx = w(cx[i - 1] - x0);
                    sl = dx != 0 ? q16(dx << 8, d) << 8 : 0;
                    dl = d;
                    if (restR != 0) {
                        dr = restR;
                        fetchRight = false;
                    }
                } else {
                    dl = restL;
                }
                if (fetchRight) {
                    int j = right - 1, d;
                    while (true) {
                        if (j < 0) return false;
                        d = w(cy[j] - y);
                        if (d != 0) break;
                        j--;
                    }
                    right = j;
                    int x0 = cx[j + 1];
                    xr = x0 << 16;
                    int dx = w(cx[j] - x0);
                    sr = dx != 0 ? q16(dx << 8, d) << 8 : 0;
                    dr = d;
                }
            }
            resume = false;
            int lines;
            if (dr > dl) {
                restL = 0;
                restR = w(dr - dl);
                lines = dl;
            } else {
                restL = w(dl - dr);
                restR = 0;
                lines = dr;
            }
            int row = y;
            y += lines;
            int todo = w(lines - 1);
            if (todo < 0) return false;
            if (y >= LINES) {
                todo = w(todo - (y - LINES));
                if (todo < 0) return false;
            }
            for (int k = 0; k <= todo; k++, row++) {
                span(row, w(xl >> 16), w(xr >> 16));
                xl += sl;
                xr += sr;
            }
            if (y >= LINES) return false;
        }
    }

    /** Sets the pixels x0 &le; x &lt; x1 of a line, in whole 32-pixel columns as the original masks do. */
    private void span(int row, int x0, int x1) {
        int d = w((x1 & 0xffe0) - (x0 & 0xffe0));
        if (d < 0) return;
        int at = row * LONGS_PER_LINE + (w(x0 & 0xffe0) >> 5);
        int head = -1 >>> (x0 & 31);
        int tail = (x1 & 31) == 0 ? 0 : ~(-1 >>> (x1 & 31));
        if (d == 0) {
            or(at, head & tail);
            return;
        }
        or(at, head);
        int full = (d >> 5) - 1;
        for (int k = 1; k <= full; k++) or(at + k, -1);
        or(at + full + 1, tail);
    }

    private void or(int at, int bits) {
        if (at >= 0 && at < mask.length) mask[at] |= bits;
    }

    /** One pixel of the mask (display): line 0..255, x 0..767 along the line. */
    boolean bit(int line, int x) {
        if (line < 0 || line >= LINES || x < 0 || x >= 768) return false;
        return (mask[line * LONGS_PER_LINE + (x >> 5)] >>> (31 - (x & 31)) & 1) != 0;
    }

    /** Word of the mask at a byte offset (0 outside). */
    private int maskWord(int byteOffset) {
        int at = byteOffset >> 2;
        if (byteOffset < 0 || at >= mask.length) return 0;
        int v = mask[at];
        return ((byteOffset & 2) == 0 ? v >>> 16 : v) & 0xffff;
    }

    // ---------------------------------------------------------------------------------------------
    // ship test

    /** Silhouette of the ship (31 lines of 48 pixels) against the mask, at the ship's screen position. */
    private boolean touches(Player p) {
        int sx = w(p.x - ((((g.scrollX - 1) & 0xffff) >>> 1) & 0xffe0));
        int col = w((sx >> 4) - 1);
        int first = 0;
        if (col < 0) {
            if (col < -1) return false;
            first = 2;
        } else if (col >= 16) {
            if (col > 16) return false;
            first = 4;
        }
        int shift = sx & 15;
        int base = (w(g.scrollY - p.y + 0xf1) & 0xffff) * 0x60 + 2 * col;
        LevelData lv = g.level;
        for (int line = 0; line < 31; line++) {
            int prev = 0;
            for (int k = 0; k < 3; k++) {
                int a = k == 2 ? 0 : lv.shipSilhouette(line, first + k);
                int s = ((prev << 16 | a) >>> shift) & 0xffff;
                prev = a;
                if ((s & maskWord(base + line * 0x60 + 2 * k)) != 0) return true;
            }
        }
        return false;
    }
}
