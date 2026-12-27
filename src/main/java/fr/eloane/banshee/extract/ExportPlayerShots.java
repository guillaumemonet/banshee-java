package fr.eloane.banshee.extract;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Exports the main-gun / side-pod shot shapes (frames 0x400..0x412) to {@code assets/misc/player_shots/}.
 * <p>
 * The shots are not sprite-table entries but 16-px wide shapes drawn by the CPU, pre-shifted at
 * level start:
 * <ul>
 * <li>shape records in the game executable, one per frame, stride 0x5a; word +0 = height-1,
 * +2 = x origin, +4 = y origin (drawn at {@code x - origin x, y + origin y});</li>
 * <li>bitmaps in its data block, the shapes one after the other, {@code height} rows of three words
 * (plane 0, plane 1, mask). Planes 0/1 go to screen planes 0/1, planes 2..5 are cleared under the mask, so
 * the colour index is {@code p0 | p1 << 1} (colours 1..3 of the level palette).</li>
 * </ul>
 * The PNGs use the level-1 palette (first entries of {@code disk2/level1f}, as {@link ExportAll}).
 */
public final class ExportPlayerShots {

    private ExportPlayerShots() {
    }

    /** Hunk-0 offset of the shape records and their stride. */
    private static final int REC = 0x7e80, REC_STRIDE = 0x5a;
    /** Hunk-1 offset of the shot bitmaps. */
    private static final int GFX = 0x5b3a;
    /** Frames: the record table is indexed through, which has 19 entries. */
    private static final int FIRST = 0x400, COUNT = 19;
    /**
     * Sheet layout: hand-chosen in the original ad-hoc export (not game data): one row, cells of 20x24
     * (16 + 4, 21 + 3), scaled x4 nearest.
     */
    private static final int CELL_W = 20, CELL_H = 24, SCALE = 4;

    public static void run(Ctx c) {
        byte[] h0 = c.hunk(0), h1 = c.hunk(1);
        byte[] lf = c.unpacked("disk2/level1f");
        int po = Bytes.u32(lf, 2);
        int[] pal = new int[4];
        for (int i = 0; i < 4; i++) {
            int r = lf[po + 6 * i + 1] & 0xff, g = lf[po + 6 * i + 3] & 0xff, b = lf[po + 6 * i + 5] & 0xff;
            pal[i] = r << 16 | g << 8 | b;
        }
        Path od = c.mk("misc", "player_shots");
        List<Object> meta = new ArrayList<>();
        List<Img> ims = new ArrayList<>();
        int src = GFX;
        for (int k = 0; k < COUNT; k++) {
            int rec = REC + k * REC_STRIDE;
            int h = Bytes.u16(h0, rec) + 1;
            int xo = (short) Bytes.u16(h0, rec + 2), yo = (short) Bytes.u16(h0, rec + 4);
            int[] a = new int[16 * h];
            for (int y = 0; y < h; y++, src += 6) {
                int p0 = Bytes.u16(h1, src), p1 = Bytes.u16(h1, src + 2), m = Bytes.u16(h1, src + 4);
                for (int x = 0; x < 16; x++) {
                    int bit = 0x8000 >> x;
                    if ((m & bit) != 0) {
                        int ci = ((p0 & bit) != 0 ? 1 : 0) | ((p1 & bit) != 0 ? 2 : 0);
                        a[y * 16 + x] = 0xff000000 | pal[ci];
                    }
                }
            }
            Img im = Img.rgba(16, h, a);
            String fn = String.format("shot_%03x.png", FIRST + k);
            im.save(od.resolve(fn));
            ims.add(im);
            meta.add(PyJson.obj("frame", FIRST + k, "file", fn, "width", 16, "height", h,
                    "x_origin", xo, "y_origin", yo));
        }
        PyJson.dump(meta, od.resolve("player_shots.json"), 1);
        Img sheet = Img.rgba(COUNT * CELL_W, CELL_H);
        for (int k = 0; k < COUNT; k++) {
            Img i = ims.get(k);
            for (int y = 0; y < i.h; y++) {
                for (int x = 0; x < i.w; x++) {
                    sheet.argb[y * sheet.w + k * CELL_W + x] = i.argbAt(y * i.w + x);
                }
            }
        }
        sheet.resizeNearest(sheet.w * SCALE, sheet.h * SCALE).save(od.resolve("player_shots_sheet_x4.png"));
    }

    /** {@code root} (with extracted/ and assets/), or {@code extracted assets}. */
    public static void main(String[] a) {
        Ctx c = a.length >= 2 ? new Ctx(Path.of(a[0]), Path.of(a[1])) : Ctx.ofRoot(Path.of(a.length > 0 ? a[0] : "."));
        run(c);
    }
}
