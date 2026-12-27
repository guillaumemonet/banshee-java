package fr.eloane.banshee.extract;

import java.nio.file.Path;

/**
 * Exports the in-game side panel (HUD) of each level.
 *
 * <p>The panel is not a bitplane image but a pair of attached AGA hardware sprites, 64 px wide,
 * 256 lines, stored in {@code levelXc} at header long[1]. Each sprite = 16-byte control block,
 * 256 lines of (8 bytes plane A + 8 bytes plane B), 16-byte end; colour = A | B&lt;&lt;1 (even sprite)
 * | A&lt;&lt;2 | B&lt;&lt;3 (odd sprite), 0 = transparent. Palette: hardware colours 128..143, loaded from
 * ({@code levelXf} header +0x44) + 0x300, 3 words (R,G,B 0..255) per colour; +0x360 = sepia variant.
 *
 * <p>Outputs in {@code assets/hud/}: {@code side_panel_<level>[_sepia].png} (indexed, index 0 transparent),
 * {@code ..._x2.png} (RGBA, nearest x2), {@code ....gpl}.
 */
public final class ExportHud {

    static final String[][] LEVELS = {
            {"level1", "disk2/level1c", "disk2/level1f"}, {"level2", "disk3/level2c", "disk3/level2f"},
            {"level3", "disk3/level3c", "disk4/level3f"}, {"level4", "disk4/level4c", "disk4/level4f"},
            {"boss", "disk1/bossc", "disk1/bossf"}};
    static final int SPR = 4128; // 16 + 256*16 + 16

    private ExportHud() {
    }

    /** {@code nlines} x 64 values 0..3 from 16-byte sprite lines starting at {@code start}. */
    static byte[] spriteLines(byte[] b, int start, int nlines) {
        byte[] out = new byte[nlines * 64];
        for (int y = 0; y < nlines; y++) {
            int q = start + 16 * y;
            for (int x = 0; x < 64; x++) {
                int a = b[q + x / 8] >> (7 - x % 8) & 1;
                int c = b[q + 8 + x / 8] >> (7 - x % 8) & 1;
                out[y * 64 + x] = (byte) (a | c << 1);
            }
        }
        return out;
    }

    /** The 64x256 panel indices (two attached sprites at {@code p}). */
    static byte[] panel(byte[] c, int p) {
        byte[] e = spriteLines(c, p + 16, 256), o = spriteLines(c, p + SPR + 16, 256);
        for (int i = 0; i < e.length; i++) {
            e[i] |= (byte) (o[i] << 2);
        }
        return e;
    }

    /** {@code n} colours of 3 big-endian words, each truncated to its low byte. */
    static int[] rgbWords(byte[] d, int p, int n) {
        int[] r = new int[n];
        for (int i = 0; i < n; i++) {
            int q = p + 6 * i;
            r[i] = (d[q + 1] & 0xff) << 16 | (d[q + 3] & 0xff) << 8 | d[q + 5] & 0xff;
        }
        return r;
    }

    /** 16-colour HUD palette: entry 0 black, entries 1..15 from {@code q}. */
    static int[] hudPal(byte[] f, int q) {
        int[] pal = new int[16];
        System.arraycopy(rgbWords(f, q, 15), 0, pal, 1, 15);
        return pal;
    }

    /** RGBA from indices: colour {@code pal[idx]}, alpha 255 where idx != 0. */
    static Img rgba(byte[] idx, int w, int h, int[] pal) {
        int[] a = new int[w * h];
        for (int i = 0; i < a.length; i++) {
            int k = idx[i] & 0xff;
            a[i] = (k != 0 ? 0xff000000 : 0) | pal[k];
        }
        return Img.rgba(w, h, a);
    }

    static String gplRow(int c) {
        return String.format("%3d %3d %3d", c >> 16 & 0xff, c >> 8 & 0xff, c & 0xff);
    }

    public static void run(Ctx c) {
        Path out = c.mk("hud");
        for (String[] l : LEVELS) {
            String name = l[0];
            byte[] cd = c.unpacked(l[1]), f = c.unpacked(l[2]);
            byte[] idx = panel(cd, Bytes.u32(cd, 4));
            int hud = Bytes.u32(f, 0x44);
            for (String[] v : new String[][]{{"", "0x306"}, {"_sepia", "0x366"}}) {
                String suffix = v[0];
                int q = hud + Integer.decode(v[1]);
                int[] pal = hudPal(f, q);
                Img.indexed(64, 256, idx, pal).transparent(0)
                        .save(out.resolve("side_panel_" + name + suffix + ".png"));
                rgba(idx, 64, 256, pal).resizeNearest(128, 512)
                        .save(out.resolve("side_panel_" + name + suffix + "_x2.png"));
                StringBuilder g = new StringBuilder("GIMP Palette\nName: banshee hud " + name + suffix + "\nColumns: 16\n#\n");
                for (int i = 0; i < 16; i++) {
                    g.append(gplRow(pal[i])).append('\t').append(i == 0 ? "transparent" : "hw colour " + (128 + i)).append('\n');
                }
                Ctx.writeText(out.resolve("side_panel_" + name + suffix + ".gpl"), g.toString());
            }
            System.out.printf("%s hud ok, palette @0x%x%n", name, hud + 0x306);
        }
    }

    public static void main(String[] a) {
        run(Ctx.ofRoot(Path.of(a[0])));
    }
}
