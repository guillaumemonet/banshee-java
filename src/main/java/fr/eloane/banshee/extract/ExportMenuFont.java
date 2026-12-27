package fr.eloane.banshee.extract;

import fr.eloane.kit.amiga.pack.Rnc;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Exports the 27-pixel proportional menu / title font of the game.
 *
 * <p>Source ({@code extracted/bans_exe/bans_h1.bin}, hunk 1 DATA):
 * <ul>
 *   <li>+0x0602: RNC packed bitmap, unpacked 0x4bf0 bytes = 640 x 81, 3 bitplanes row-interleaved
 *       (stride 240).</li>
 *   <li>+0x0000: glyph table, 16-byte entries until a negative word: char.w, bitmap_offset.l, mask_offset.l,
 *       wide.w (0 = 16 px, else 32), advance.w, pad.w; bitmap_offset = y*240 + x/8.</li>
 *   <li>+0x05e6: colours 1..7 as AGA (hi, lo) word pairs; colour 0 = title background (0,0,17).</li>
 * </ul>
 * Outputs in {@code assets/fonts/}: {@code menu_font.png} (indexed, index 0 transparent),
 * {@code menu_font.json} (indent 1), {@code menu_font.txt}, {@code menu_font_preview_x2.png} (RGB, x2 / x4).
 */
public final class ExportMenuFont {

    private ExportMenuFont() {
    }

    public static void run(Ctx c) {
        byte[] h1 = c.hunk(1);
        Path out = c.mk("fonts");
        if (!(h1[0x602] == 'R' && h1[0x603] == 'N' && h1[0x604] == 'C' && h1[0x605] == 1)) {
            throw new IllegalStateException("no RNC\\x01 at data block +0x602");
        }
        byte[] raw = Rnc.unpack(h1, 0x602);
        if (raw.length != 0x4bf0) {
            throw new IllegalStateException("unexpected unpacked size " + raw.length);
        }
        int w = 640, h = 81;
        byte[] idx = Amiga.toBytes(Amiga.planar(raw, 0, w, h, 3, true));

        int[] cols = new int[8];
        cols[0] = 17;
        int[] aga = Amiga.agaPal(h1, 0x5e6, 7);
        System.arraycopy(aga, 0, cols, 1, 7);
        Img.indexed(w, h, idx, cols).transparent(0).save(out.resolve("menu_font.png"));

        TreeMap<Integer, Map<String, Object>> glyphs = new TreeMap<>();
        for (int p = 0; ; p += 16) {
            int ch = (short) Bytes.u16(h1, p);
            if (ch < 0) {
                break;
            }
            long boff = Bytes.u32(h1, p + 2) & 0xffffffffL, moff = Bytes.u32(h1, p + 6) & 0xffffffffL;
            int wide = Bytes.u16(h1, p + 10), adv = Bytes.u16(h1, p + 12);
            long y = boff / 240, xb = boff % 240;
            if (y != moff / 80 || xb != moff % 80) {
                throw new IllegalStateException("glyph " + ch + ": bitmap / mask offsets disagree");
            }
            glyphs.put(ch, PyJson.obj("x", (int) xb * 8, "y", (int) y, "w", wide != 0 ? 32 : 16, "h", 27, "advance", adv));
        }
        List<Object> colours = new ArrayList<>();
        for (int col : cols) {
            colours.add(new int[]{col >> 16 & 0xff, col >> 8 & 0xff, col & 0xff});
        }
        Map<String, Object> gj = new LinkedHashMap<>();
        StringBuilder txt = new StringBuilder("# menu font metrics, height 27\n# code x y w advance\n");
        StringBuilder chars = new StringBuilder();
        for (var e : glyphs.entrySet()) {
            int k = e.getKey();
            Map<String, Object> v = e.getValue();
            gj.put(Integer.toString(k), v);
            txt.append(k).append(' ').append(v.get("x")).append(' ').append(v.get("y")).append(' ')
                    .append(v.get("w")).append(' ').append(v.get("advance")).append('\n');
            chars.append(k >= 32 && k < 127 ? Character.toString(k) : String.format("\\x%02x", k));
        }
        PyJson.dump(PyJson.obj("source", "game executable data block: bitmap RNC @0x0602, glyph table @0x0000, colours @0x05e6",
                "height", 27, "colours", colours, "glyphs", gj), out.resolve("menu_font.json"), 1);
        Ctx.writeText(out.resolve("menu_font.txt"), txt.toString());
        int[] rgb = new int[w * h];
        for (int i = 0; i < rgb.length; i++) {
            rgb[i] = 0xff000000 | cols[idx[i] & 0xff];
        }
        Img.rgb(w, h, rgb).resizeNearest(w * 2, h * 4).save(out.resolve("menu_font_preview_x2.png"));
        System.out.println("menu font: " + glyphs.size() + " glyphs, chars: " + chars);
    }

    public static void main(String[] a) {
        run(Ctx.ofRoot(Path.of(a[0])));
    }
}
