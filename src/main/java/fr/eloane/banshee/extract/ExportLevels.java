package fr.eloane.banshee.extract;

import java.nio.file.Path;

/**
 * Level background export.
 *
 * <p>For each {@code levelXf} file (decoded with {@link LevelMap}) writes into {@code assets/levels/<level>/}:
 * <ul>
 *   <li>{@code <level>_tileset.png}: indexed PNG, 192-colour level palette (padded to 256), tile i at (i%32, i/32)</li>
 *   <li>{@code <level>_map_full.png}: whole map, indexed, row 0 = top of the level</li>
 *   <li>{@code <level>_map.csv}: tile indices ({@code np.savetxt} format)</li>
 *   <li>{@code <level>.tmx}: Tiled map (gid = tile index + 1)</li>
 *   <li>{@code <level>_info.json}</li>
 * </ul>
 * The palette is 192 x (R,G,B) words of which only the low byte is used.
 */
public final class ExportLevels {

    private ExportLevels() {
    }

    static final String[][] LEVELS = {{"level1", "disk2/level1f"}, {"level2", "disk3/level2f"},
        {"level3", "disk4/level3f"}, {"level4", "disk4/level4f"}, {"boss", "disk1/bossf"}};
    static final int COLS = 32;

    /** 192-entry level palette (word per component, low byte kept). */
    static int[] levelPalette(byte[] d, int off) {
        int[] p = new int[192];
        for (int i = 0; i < 192; i++) {
            int r = d[off + 6 * i + 1] & 0xff, g = d[off + 6 * i + 3] & 0xff, b = d[off + 6 * i + 5] & 0xff;
            p[i] = r << 16 | g << 8 | b;
        }
        return p;
    }

    static void blit(byte[] dst, int dw, int x0, int y0, byte[] tile) {
        for (int y = 0; y < 16; y++) {
            System.arraycopy(tile, y * 16, dst, (y0 + y) * dw + x0, 16);
        }
    }

    /** {@code np.savetxt(f, grid, fmt='%d', delimiter=',')}. */
    static String csv(int[][] grid, int add, String rowSep) {
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < grid.length; r++) {
            if (r > 0) {
                sb.append(rowSep);
            }
            for (int c = 0; c < grid[r].length; c++) {
                if (c > 0) {
                    sb.append(',');
                }
                sb.append(grid[r][c] + add);
            }
        }
        return sb.toString();
    }

    static String tmx(String name, int w, int h, int n, int rows, String trans, int[][] grid, String layer) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<map version=\"1.10\" orientation=\"orthogonal\" renderorder=\"right-down\" width=\"" + w
                + "\" height=\"" + h + "\" tilewidth=\"16\" tileheight=\"16\" infinite=\"0\" nextlayerid=\"2\" nextobjectid=\"1\">\n"
                + " <tileset firstgid=\"1\" name=\"" + name + "\" tilewidth=\"16\" tileheight=\"16\" tilecount=\"" + n
                + "\" columns=\"" + COLS + "\">\n"
                + "  <image source=\"" + name + "_tileset.png\"" + trans + " width=\"" + COLS * 16 + "\" height=\""
                + rows * 16 + "\"/>\n"
                + " </tileset>\n"
                + " <layer id=\"1\" name=\"" + layer + "\" width=\"" + w + "\" height=\"" + h + "\">\n"
                + "  <data encoding=\"csv\">\n"
                + csv(grid, 1, ",\n") + "\n"
                + "</data>\n"
                + " </layer>\n"
                + "</map>\n";
    }

    public static void run(Ctx c) {
        for (String[] lv : LEVELS) {
            String name = lv[0];
            byte[] d = c.unpacked(lv[1]);
            LevelMap.Header h = LevelMap.header(d);
            int[] pal = levelPalette(d, h.pal());
            int n = LevelMap.tileEntryCount(d, h.tiles());
            byte[][] tiles = new byte[n][];
            for (int i = 0; i < n; i++) {
                tiles[i] = LevelMap.decodeTile(d, h.tiles(), i);
            }
            Path od = c.mk("levels", name);

            int rows = (n + COLS - 1) / COLS;
            int tw = COLS * 16;
            byte[] ts = new byte[rows * 16 * tw];
            for (int i = 0; i < n; i++) {
                blit(ts, tw, (i % COLS) * 16, (i / COLS) * 16, tiles[i]);
            }
            Img.indexed(tw, rows * 16, ts, pal).save(od.resolve(name + "_tileset.png"));

            LevelMap.Map m = LevelMap.decodeMap(d);
            int[][] grid = m.grid();
            int H = grid.length, W = LevelMap.WIDTH;
            for (int[] row : grid) {
                for (int x = 0; x < W; x++) {
                    row[x] = Math.max(0, Math.min(n - 1, row[x]));
                }
            }
            byte[] big = new byte[H * 16 * W * 16];
            for (int r = 0; r < H; r++) {
                for (int x = 0; x < W; x++) {
                    blit(big, W * 16, x * 16, r * 16, tiles[grid[r][x]]);
                }
            }
            Img im = Img.indexed(W * 16, H * 16, big, pal);
            im.save(od.resolve(name + "_map_full.png"));

            Ctx.writeText(od.resolve(name + "_map.csv"), csv(grid, 0, "\n") + "\n");
            Ctx.writeText(od.resolve(name + ".tmx"), tmx(name, W, H, n, rows, "", grid, "background"));
            PyJson.dump(PyJson.obj("level", name, "tile_size", 16, "width_tiles", W, "height_tiles", H,
                    "tile_count", n, "map_png", name + "_map_full.png",
                    "note", "row 0 = top of level; the game scrolls upward starting at the bottom row"),
                    od.resolve(name + "_info.json"), 1);
            System.out.println(name + " tiles " + n + " map " + W + " x " + H + " stream " + m.count()
                    + " px " + W * 16 + " x " + H * 16);
        }
    }

    public static void main(String[] a) {
        run(Ctx.ofRoot(Path.of(a[0])));
    }
}
