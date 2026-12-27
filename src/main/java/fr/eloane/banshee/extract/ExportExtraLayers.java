package fr.eloane.banshee.extract;

import fr.eloane.kit.display.image.Png;
import fr.eloane.kit.display.image.Picture;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Export of the 2-bitplane "cloud" overlay layer of level 1 and level 3 (run after {@link ExportLevels}: it reads {@code <level>_map_full.png}).
 *
 * <p>levelXf header +0x24 → layer map, +0x28 → layer tiles (only non-zero in level1f/level3f).
 * Map: word width (24), word height (300), long block size, then height x width words (tile index,
 * data row 0 appears first). Tiles: 64 bytes per 16x16 tile, per pixel row word plane A, word plane B;
 * the tile block runs up to the palette. While active the hardware colour is
 * {@code (bg & 63) | A<<6 | B<<7}; level palette entries 128-191 are loaded into colours 192-255.
 *
 * <p>Outputs ({@code assets/levels/<level>/}): {@code _clouds_tileset.png}, {@code _clouds_layer.png}
 * (indexed, 4 preview colours, index 0 transparent), {@code _clouds_map.csv} (row 0 = top = last data row), {@code _clouds.tmx}, {@code _clouds_frames.png}
 * (simulated screens: map | map + clouds) and {@code _clouds.json}. See below for the
 * full hardware analysis.
 */
public final class ExportExtraLayers {

    private ExportExtraLayers() {
    }

    private static final Object[][] LEVELS = {{"level1", "disk2/level1f", 6316, "type21"},
        {"level3", "disk4/level3f", 5010, "type100"}};
    private static final int[] PREVIEW = new int[256];
    private static final int COLS = 32;

    static {
        PREVIEW[1] = 150 << 16 | 150 << 8 | 160;
        PREVIEW[2] = 0xff00ff;
        PREVIEW[3] = 240 << 16 | 240 << 8 | 255;
    }

    private static void saveIndexed(int w, int h, byte[] px, Path f) {
        Img.indexed(w, h, px, PREVIEW).transparent(0).save(f);
    }

    private static int[] readIndices(Path f) {
        try {
            Picture bi = Png.read(f);
            int w = bi.getWidth(), h = bi.getHeight();
            int[] o = new int[w * h];
            for (int i = 0; i < o.length; i++) {
                o[i] = bi.indexed() ? bi.index(i % w, i / w) : bi.getRGB(i % w, i / w) & 0xff;
            }
            return o;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void run(Ctx c) {
        for (Object[] lv : LEVELS) {
            String name = (String) lv[0], f = (String) lv[1], evType = (String) lv[3];
            int trigger = (Integer) lv[2];
            byte[] d = c.unpacked(f);
            int mp = Bytes.u32(d, 0x24), tl = Bytes.u32(d, 0x28), palOff = Bytes.u32(d, 2);
            if (mp == 0) {
                continue;
            }
            int w = Bytes.u16(d, mp), h = Bytes.u16(d, mp + 2), size = Bytes.u32(d, mp + 4);
            int[][] grid = new int[h][w];
            int gmax = 0;
            for (int r = 0; r < h; r++) {
                for (int x = 0; x < w; x++) {
                    grid[r][x] = Bytes.u16(d, mp + 8 + 2 * (r * w + x));
                    gmax = Math.max(gmax, grid[r][x]);
                }
            }
            int n = (palOff - tl) / 64;
            byte[][] tiles = new byte[n][256];
            long[] used = new long[4];
            for (int i = 0; i < n; i++) {
                for (int y = 0; y < 16; y++) {
                    int a = Bytes.u16(d, tl + 64 * i + 4 * y), b = Bytes.u16(d, tl + 64 * i + 4 * y + 2);
                    for (int x = 0; x < 16; x++) {
                        int v = (a >> (15 - x) & 1) | (b >> (15 - x) & 1) << 1;
                        tiles[i][y * 16 + x] = (byte) v;
                        used[v]++;
                    }
                }
            }
            if (gmax >= n) {
                throw new IllegalStateException("cloud map index out of range");
            }
            int[] pal = ExportLevels.levelPalette(d, palOff);
            Path od = c.mk("levels", name);

            int rows = (n + COLS - 1) / COLS;
            byte[] ts = new byte[rows * 16 * COLS * 16];
            for (int i = 0; i < n; i++) {
                ExportLevels.blit(ts, COLS * 16, (i % COLS) * 16, (i / COLS) * 16, tiles[i]);
            }
            saveIndexed(COLS * 16, rows * 16, ts, od.resolve(name + "_clouds_tileset.png"));

            int[][] disp = new int[h][];
            for (int r = 0; r < h; r++) {
                disp[r] = grid[h - 1 - r];
            }
            int bw = w * 16, bh = h * 16;
            byte[] big = new byte[bw * bh];
            for (int r = 0; r < h; r++) {
                for (int x = 0; x < w; x++) {
                    ExportLevels.blit(big, bw, x * 16, r * 16, tiles[disp[r][x]]);
                }
            }
            saveIndexed(bw, bh, big, od.resolve(name + "_clouds_layer.png"));
            Ctx.writeText(od.resolve(name + "_clouds_map.csv"), ExportLevels.csv(disp, 0, "\n") + "\n");
            Ctx.writeText(od.resolve(name + "_clouds.tmx"),
                    ExportLevels.tmx(name + "_clouds", w, h, n, rows, " trans=\"000000\"", disp, "clouds"));

            // simulated screens: ground scroll 1 px/frame, cloud row k drawn at frames 8k..8k+7
            int[] mpng = readIndices(od.resolve(name + "_map_full.png"));
            int mw = 384;
            int MH = mpng.length / mw;
            int[] times = {300, 900, 1500, 2100, 2500};
            List<int[]> shots = new ArrayList<>();
            for (int t : times) {
                int[] s = screen(t, trigger, MH, mpng, mw, h, w, grid, tiles, pal);
                if (s != null) {
                    shots.add(s);
                }
            }
            int sw = 384 + 4 + 384, shh = 256 + 6;
            int[] sheet = new int[sw * shh * shots.size()];
            for (int i = 0; i < shots.size(); i++) {
                System.arraycopy(shots.get(i), 0, sheet, i * shh * sw, 256 * sw);
            }
            for (int i = 0; i < sheet.length; i++) {
                sheet[i] |= 0xff000000;
            }
            Img.rgb(sw, shh * shots.size(), sheet).save(od.resolve(name + "_clouds_frames.png"));

            List<Object> usedL = new ArrayList<>();
            for (long u : used) {
                usedL.add(u);
            }
            List<Object> fr = new ArrayList<>();
            for (int i = 0; i < shots.size(); i++) {
                fr.add(times[i]);
            }
            PyJson.dump(PyJson.obj(
                    "level", name, "source", f, "map_offset", "0x" + Integer.toHexString(mp),
                    "tiles_offset", "0x" + Integer.toHexString(tl), "header_width", w, "header_height", h,
                    "header_block_size", size, "tile_count", n, "tile_size", 16, "bitplanes", 2,
                    "pixel_value_histogram", usedL,
                    "layer_png", name + "_clouds_layer.png", "map_csv", name + "_clouds_map.csv",
                    "map_note", "csv/png row 0 = top of the strip = last data row; data row 0 appears first (lowest)",
                    "start", PyJson.obj("event", "script opcode 40 sub-op 0",
                            "enemy_type", evType, "spawn_trigger_scroll_pos", trigger),
                    "motion", PyJson.obj("rows_per_8_frames", 1, "screen_speed_px_per_frame", 2,
                            "duration_frames", 8 * (h + 21), "note", "slides down the screen at 2 px/frame regardless of the "
                            + "map scroll; after the last row the empty row 299 is repeated 21 times, then the layer stops"),
                    "colour_rule", "hardware colour = (bg & 63) | A<<6 | B<<7 with 8 bitplanes; value 1 -> level palette[64+c], "
                            + "value 3 -> level palette[128+c] (palette entries 128-191 are loaded into colours 192-255)",
                    "preview_colours", PyJson.obj("0", "transparent", "1", "thick haze (plane A)", "3", "light haze (planes A+B)"),
                    "frames_png", PyJson.obj("file", name + "_clouds_frames.png", "frames_after_trigger", fr,
                            "layout", "each row: map alone | map + clouds; assumes 1 px/frame ground scroll")),
                    od.resolve(name + "_clouds.json"), 1);
            System.out.println(name + " clouds " + w + " x " + h + " tiles " + n + " histogram [" + used[0] + ", "
                    + used[1] + ", " + used[2] + ", " + used[3] + "] frames " + shots.size());
        }
    }

    /** Slice bounds {@code [a:b]} on a sequence of length {@code len}: returns {start, stop}. */
    private static int[] pySlice(int len, int a, int b) {
        if (a < 0) {
            a = Math.max(0, a + len);
        } else {
            a = Math.min(a, len);
        }
        if (b < 0) {
            b = Math.max(0, b + len);
        } else {
            b = Math.min(b, len);
        }
        return new int[] {a, Math.max(a, b)};
    }

    /** One simulated 772 x 256 screen (map alone | 4 px black | map + clouds), RGB ints, or null. */
    private static int[] screen(int t, int trigger, int MH, int[] mpng, int mw, int h, int w, int[][] grid,
            byte[][] tiles, int[] pal) {
        int bottom = trigger + t;
        int topRow = MH - (bottom + 256);
        int[] sl = pySlice(MH, topRow, topRow + 256);
        if (sl[1] - sl[0] < 256) {
            return null;
        }
        int y0 = sl[0];
        byte[] ov = new byte[(256 + 32) * 384];
        for (int k = Math.max(0, t / 8 - 20); k < Math.min(h + 21, t / 8 + 1); k++) {
            if (8 * k + 8 > t || 8 * (k + 18) <= t) {
                continue;
            }
            int s = Math.floorMod(256 - 16 * k + 2 * t, 288);
            if (s >= 256) {
                continue;
            }
            int kk = Math.min(k, h - 1);
            for (int x = 0; x < w; x++) {
                ExportLevels.blit(ov, 384, x * 16, s, tiles[grid[kk][x]]);
            }
        }
        int sw = 384 + 4 + 384;
        int[] out = new int[sw * 256];
        for (int y = 0; y < 256; y++) {
            for (int x = 0; x < 384; x++) {
                int bg = mpng[(y0 + y) * mw + x];
                int o = ov[y * 384 + x] & 0xff;
                int hw = o == 0 ? bg & 63 : (bg & 63) | (o & 1) << 6 | (o >> 1) << 7;
                int rgb;
                if (hw < 128) {
                    rgb = pal[hw];
                } else if (hw >= 192) {
                    rgb = pal[hw - 64];
                } else {
                    rgb = 0xff00ff;
                }
                out[y * sw + x] = pal[bg];
                out[y * sw + 388 + x] = rgb;
            }
        }
        return out;
    }

    public static void main(String[] a) {
        run(Ctx.ofRoot(Path.of(a[0])));
    }
}
