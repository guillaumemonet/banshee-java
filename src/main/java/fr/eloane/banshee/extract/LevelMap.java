package fr.eloane.banshee.extract;

import java.util.Arrays;

/**
 * Banshee (AGA) background tiles + map decoder.
 *
 * <p>Tiles: 7 bitplanes, a 2-bit code per plane in the tile table entry. Map: a stream decoded one
 * tile index at a time.
 *
 * <p>levelXf header: word level, long palette offset, long tile table offset, long map stream offset.
 * Tile table entry: bits 30-31 - 2*plane = plane code (0 = 16 words stored, 1 = all ones, 2 = all zeros,
 * 3 = one word repeated on 16 rows), low 18 bits = word offset of the plane data from the table start.
 */
public final class LevelMap {

    private LevelMap() {
    }

    /** Tiles per row (384 px playfield incl. hidden borders). */
    public static final int WIDTH = 24;

    public record Header(int level, int pal, int tiles, int map) {
    }

    public static Header header(byte[] d) {
        return new Header(Bytes.u16(d, 0), Bytes.u32(d, 2), Bytes.u32(d, 6), Bytes.u32(d, 10));
    }

    /** The table is followed directly by tile data: the first entry's offset (words) marks the table end. */
    public static int tileEntryCount(byte[] d, int t) {
        int first = Bytes.u32(d, t) & 0x3ffff;
        return first * 2 / 4;
    }

    /** One 16x16 tile as 256 indices (0..127), row-major. */
    public static byte[] decodeTile(byte[] d, int t, int index) {
        int ent = Bytes.u32(d, t + 4 * index);
        int q = t + (ent & 0x3ffff) * 2;
        byte[] idx = new byte[256];
        for (int pl = 0; pl < 7; pl++) {
            int code = ent >>> (30 - 2 * pl) & 3;
            for (int y = 0; y < 16; y++) {
                int word = switch (code) {
                    case 0 -> Bytes.u16(d, q + 2 * y);
                    case 1 -> 0xffff;
                    case 2 -> 0;
                    default -> Bytes.u16(d, q);
                };
                for (int x = 0; x < 16; x++) {
                    if ((word >> (15 - x) & 1) != 0) {
                        idx[y * 16 + x] |= (byte) (1 << pl);
                    }
                }
            }
            if (code == 0) {
                q += 32;
            } else if (code == 3) {
                q += 2;
            }
        }
        return idx;
    }

    /** Tile indices of the map stream (values may be transiently negative). */
    public static int[] mapStream(byte[] d, int start, int limit) {
        int[] out = new int[1024];
        int n = 0;
        int p = start;
        int v = 0;
        while (n < limit) {
            if (n + 64 > out.length) {
                out = Arrays.copyOf(out, out.length * 2);
            }
            int b = d[p++] & 0xff;
            int cnt = (b & 15) + 1;
            if ((b & 0x80) != 0) {
                int hi = (b << 4) & 0x700;
                for (int i = 0; i < cnt; i++) {
                    v = hi | d[p++] & 0xff;
                    out[n++] = v;
                }
                continue;
            }
            int op = b >> 4;
            if (op == 0) {
                for (int i = 0; i < cnt; i++) {
                    out[n++] = v;
                }
            } else if (op == 1) {
                for (int i = 0; i < cnt; i++) {
                    out[n++] = --v;
                }
            } else if (op == 2) {
                for (int i = 0; i < cnt; i++) {
                    out[n++] = --v;
                }
                v += 7;
                out[n++] = v;
            } else if (op == 3) {
                for (int i = 0; i < cnt; i++) {
                    out[n++] = ++v;
                }
            } else if (op == 4) {
                break;
            } else {
                int w = Bytes.u16(d, p - 1);
                int src = (p - 1) + 0x5000 - w;
                p++;
                int sb = d[src++] & 0xff;
                int hi = (sb << 4) & 0x700;
                for (int i = 0; i < (sb & 15) + 1; i++) {
                    v = hi | d[src++] & 0xff;
                    out[n++] = v;
                }
            }
            v &= 0xffff;
        }
        return Arrays.copyOf(out, n);
    }

    public static int[] mapStream(byte[] d, int start) {
        return mapStream(d, start, 200000);
    }

    /** Decoded map: {@code grid[row][col]}, row 0 = top of the level; {@code count} = stream length. */
    public record Map(int[][] grid, int count) {
    }

    public static Map decodeMap(byte[] d) {
        Header h = header(d);
        int[] seq = mapStream(d, h.map());
        int rows = (seq.length + WIDTH - 1) / WIDTH;
        int[][] grid = new int[rows][WIDTH];
        for (int i = 0; i < seq.length; i++) {
            int r = i / WIDTH, c = i % WIDTH;
            grid[rows - 1 - r][WIDTH - 1 - c] = seq[i];   // filled right->left, bottom->top
        }
        return new Map(grid, seq.length);
    }
}
