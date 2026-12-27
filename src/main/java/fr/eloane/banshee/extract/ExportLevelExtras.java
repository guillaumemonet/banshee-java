package fr.eloane.banshee.extract;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Exports the remaining level data blocks to {@code assets/misc/}.
 *
 * <ul>
 *   <li>{@code levelXf} header +0x44: HUD block, colour sets A (+0x300, in-game) and B (+0x360, sepia) for hardware
 *       colours 128..143 → {@code hud_colours_<level>_{ingame,sepia}.gpl}, {@code hud_colours_<level>.png},
 *       {@code side_panel_<level>_ingame_x2.png}.</li>
 *   <li>header +0x16: 64-colour sepia palette → {@code <level>_sepia_palette.gpl/.png} (swatch: normal palette
 *       from header +2, then sepia).</li>
 *   <li>header +0x3c: attract-mode demo recording, records of 4 words (count, P1 input, P2 input, buttons),
 *       count &lt; 0 = end → {@code demo_<level>.csv} (CSV, {@code \r\n}) and {@code .json} (indent 0).
 *       For bossf the pointer equals the HUD block: no demo.</li>
 *   <li>{@code levelXc} header longs [3] / [4] (preceded by a word = size/2 - 1): hardware-sprite boss
 *       (16-byte header + 4 or 6 sprites of 64 px), ripple masks (8-byte entries, 48-px 1-plane frames) or
 *       320x320 1-plane light sheet.</li>
 *   <li>{@code level_extras.json} (indent 1) summarises everything.</li>
 * </ul>
 */
public final class ExportLevelExtras {

    private static final int HUD_SPR = 4128;
    private static final Map<String, String> BOSS_USERS = Map.of(
            "level1/3", "level1 type136 (native 33 boss_display_attach_a)",
            "level2/3", "level2 type17 (native 35 boss_display_attach_border_sprites)",
            "level2/4", "level2 type133 (native 64 link_boss_part)",
            "level4/4", "level4 (native 122 install_boss_copper_bplcon3)",
            "boss/4", "boss level (native 117 install_boss_copper_split, tilt frames by native 118)");

    private ExportLevelExtras() {
    }

    private static String hex(int v) {
        return "0x" + Integer.toHexString(v);
    }

    private static void writeGpl(Path path, String name, int[] cols, List<String> labels) {
        StringBuilder g = new StringBuilder("GIMP Palette\nName: " + name + "\nColumns: 16\n#\n");
        for (int i = 0; i < Math.min(cols.length, labels.size()); i++) {
            g.append(ExportHud.gplRow(cols[i])).append('\t').append(labels.get(i)).append('\n');
        }
        Ctx.writeText(path, g.toString());
    }

    private static void swatch(int[] cols, Path path) {
        int cell = 16, perRow = 16;
        int rows = (cols.length + perRow - 1) / perRow;
        int w = perRow * cell, h = rows * cell;
        int[] a = new int[w * h];
        for (int i = 0; i < a.length; i++) {
            a[i] = 0xff000000;
        }
        for (int i = 0; i < cols.length; i++) {
            int y0 = i / perRow * cell, x0 = i % perRow * cell;
            for (int y = 0; y < cell; y++) {
                for (int x = 0; x < cell; x++) {
                    a[(y0 + y) * w + x0 + x] = 0xff000000 | cols[i];
                }
            }
        }
        Img.rgb(w, h, a).save(path);
    }

    private static int[] concat(int[] a, int[] b) {
        int[] r = new int[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    private static List<Object> rows(int[] cols) {
        List<Object> l = new ArrayList<>();
        for (int c : cols) {
            l.add(new int[]{c >> 16 & 0xff, c >> 8 & 0xff, c & 0xff});
        }
        return l;
    }

    /** OR of two attached-sprite line sets: even | odd &lt;&lt; 2 (64 px wide). */
    private static byte[] pair(byte[] b, int e, int o, int lines) {
        byte[] x = ExportHud.spriteLines(b, e, lines), y = ExportHud.spriteLines(b, o, lines);
        for (int i = 0; i < x.length; i++) {
            x[i] |= (byte) (y[i] << 2);
        }
        return x;
    }

    private static void put(byte[] dst, int dw, byte[] src, int sw, int sh, int x0, int y0) {
        for (int y = 0; y < sh; y++) {
            System.arraycopy(src, y * sw, dst, (y0 + y) * dw + x0, sw);
        }
    }

    private static String dirs(int w) {
        StringBuilder s = new StringBuilder();
        if ((w & 0x100) != 0) {
            s.append('U');
        }
        if ((w & 0x1) != 0) {
            s.append('D');
        }
        if ((w & 0x200) != 0) {
            s.append('L');
        }
        if ((w & 0x2) != 0) {
            s.append('R');
        }
        return s.toString();
    }

    public static void run(Ctx c) {
        Path out = c.mk("misc");
        Map<String, Object> summary = new LinkedHashMap<>();
        for (String[] l : ExportHud.LEVELS) {
            String name = l[0];
            byte[] cd = c.unpacked(l[1]), f = c.unpacked(l[2]);
            Map<String, Object> info = new LinkedHashMap<>();
            summary.put(name, info);
            int hud = Bytes.u32(f, 0x44);
            int[] setA = ExportHud.rgbWords(f, hud + 0x300, 16);
            int[] setB = ExportHud.rgbWords(f, hud + 0x360, 16);

            // ---------------- HUD colour sets + in-game panel
            List<String> labels = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                labels.add("hw colour " + (128 + i) + (i == 0 ? " (transparent for sprites)" : ""));
            }
            writeGpl(out.resolve("hud_colours_" + name + "_ingame.gpl"), "banshee " + name + " HUD/sprite colours in-game", setA, labels);
            writeGpl(out.resolve("hud_colours_" + name + "_sepia.gpl"), "banshee " + name + " HUD/sprite colours sepia", setB, labels);
            swatch(concat(setA, setB), out.resolve("hud_colours_" + name + ".png"));
            byte[] idx = ExportHud.panel(cd, Bytes.u32(cd, 4));
            ExportHud.rgba(idx, 64, 256, setA).resizeNearest(128, 512).save(out.resolve("side_panel_" + name + "_ingame_x2.png"));
            info.put("hud_colours", PyJson.obj("block", hex(hud), "ingame_set", "+0x300", "sepia_set", "+0x360",
                    "ingame", rows(setA), "sepia", rows(setB)));

            // ---------------- sepia palette (header +0x16)
            int sp = Bytes.u32(f, 0x16);
            int[] sep = ExportHud.rgbWords(f, sp, 64);
            List<String> cl = new ArrayList<>();
            for (int i = 0; i < 64; i++) {
                cl.add("colour " + i);
            }
            writeGpl(out.resolve(name + "_sepia_palette.gpl"), "banshee " + name + " sepia colours 0-63", sep, cl);
            int[] norm = ExportHud.rgbWords(f, Bytes.u32(f, 2), 64);
            swatch(concat(norm, sep), out.resolve(name + "_sepia_palette.png"));
            info.put("sepia_palette", PyJson.obj("offset", hex(sp), "colours", 64,
                    "swatch", name + "_sepia_palette.png (rows 1-4 normal, 5-8 sepia)"));

            // ---------------- demo recording (header +0x3c)
            int dp = Bytes.u32(f, 0x3c);
            if (dp == hud) {
                info.put("demo", null);
            } else {
                List<Object> recs = new ArrayList<>();
                StringBuilder csv = new StringBuilder("frame,frames,p1_dirs,p2_dirs,p1_fire,p2_fire,p1_button2,p2_button2,"
                        + "p1_raw,p2_raw,buttons_raw\r\n");
                int q = dp, frame = 0;
                while (true) {
                    int cnt = (short) Bytes.u16(f, q);
                    int p1 = Bytes.u16(f, q + 2), p2 = Bytes.u16(f, q + 4), bt = Bytes.u16(f, q + 6);
                    if (cnt < 0) {
                        break;
                    }
                    List<Object> raw = PyJson.list(String.format("0x%04x", p1), String.format("0x%04x", p2),
                            String.format("0x%04x", bt));
                    boolean f1 = (bt & 0x8000) != 0, f2 = (bt & 0x4000) != 0, b1 = (bt & 0x80) != 0, b2 = (bt & 0x40) != 0;
                    recs.add(PyJson.obj("frame", frame, "frames", cnt + 1, "p1", dirs(p1), "p2", dirs(p2),
                            "p1_fire", f1, "p2_fire", f2, "p1_button2", b1, "p2_button2", b2, "raw", raw));
                    csv.append(frame).append(',').append(cnt + 1).append(',').append(dirs(p1)).append(',').append(dirs(p2))
                            .append(',').append(f1 ? 1 : 0).append(',').append(f2 ? 1 : 0).append(',').append(b1 ? 1 : 0)
                            .append(',').append(b2 ? 1 : 0).append(',').append(raw.get(0)).append(',').append(raw.get(1))
                            .append(',').append(raw.get(2)).append("\r\n");
                    frame += cnt + 1;
                    q += 8;
                }
                Ctx.writeText(out.resolve("demo_" + name + ".csv"), csv.toString());
                double secs = new BigDecimal(frame / 50.0).setScale(1, RoundingMode.HALF_EVEN).doubleValue();
                PyJson.dump(PyJson.obj("level", name, "offset", hex(dp), "end", hex(q), "records", recs.size(),
                        "total_frames", frame, "seconds_50hz", secs,
                        "format", "4 words: count (lasts count+1 frames, <0 = end), P1 input, P2 input, buttons",
                        "input_bits", PyJson.obj("0x0100", "up", "0x0001", "down", "0x0200", "left", "0x0002", "right"),
                        "button_bits", PyJson.obj("0x8000", "P1 fire", "0x4000", "P2 fire", "0x0080", "P1 2nd button",
                                "0x0040", "P2 2nd button"),
                        "mode", "two players", "records_list", recs), out.resolve("demo_" + name + ".json"), 0);
                info.put("demo", PyJson.obj("offset", hex(dp), "records", recs.size(), "frames", frame));
            }

            // ---------------- levelXc blocks [3] / [4]
            for (int slot = 3; slot <= 4; slot++) {
                int bp = Bytes.u32(cd, 4 * slot);
                if (bp == 0) {
                    continue;
                }
                int size = (Bytes.u16(cd, bp - 2) + 1) * 2;
                byte[] b = java.util.Arrays.copyOfRange(cd, bp, Math.min(cd.length, bp + size));
                String tag = name + "_xc" + slot;
                String key = "xc" + slot;
                int hx = (short) Bytes.u16(b, 0), hy = (short) Bytes.u16(b, 2), hh = Bytes.u16(b, 4);
                int step = Bytes.u16(b, 6), stride = Bytes.u16(b, 8), mode = Bytes.u16(b, 10);
                if (stride != 0 && 16 + stride * ((size - 16) / stride) == size
                        && ((size - 16) / stride == 4 || (size - 16) / stride == 6)) {
                    // ---- hardware sprite boss
                    int nspr = (size - 16) / stride;
                    int[] pal = setA;
                    byte[] sheet, main;
                    int sheetW, sheetH, mainW, mainH, linesTotal, height;
                    String note;
                    if (mode == 0x8000) {
                        int fl = 0x530 / 16 - 2;
                        int frames = stride / 0x530;
                        int npairs = nspr / 2;
                        byte[][][] cols = new byte[npairs][frames][];
                        for (int pr = 0; pr < npairs; pr++) {
                            for (int fr = 0; fr < frames; fr++) {
                                int e = 16 + 2 * pr * stride + fr * 0x530 + 16;
                                int o = 16 + (2 * pr + 1) * stride + fr * 0x530 + 16;
                                cols[pr][fr] = pair(b, e, o, fl);
                            }
                        }
                        sheetH = frames * (fl + 4);
                        sheetW = npairs * 68;
                        sheet = new byte[sheetW * sheetH];
                        for (int pr = 0; pr < npairs; pr++) {
                            for (int fr = 0; fr < frames; fr++) {
                                put(sheet, sheetW, cols[pr][fr], 64, fl, pr * 68, fr * (fl + 4));
                            }
                        }
                        main = cols[0][2];
                        mainW = 64;
                        mainH = fl;
                        note = "mode 0x8000: pair 0 only is displayed, frame = tilt index 0..4 (2 = level); pair 1 is "
                                + "also stored (not displayed)";
                        linesTotal = fl;
                        height = hh >> 8;
                    } else {
                        linesTotal = stride / 16 - 2;
                        height = hh >> 8;
                        int npairs = nspr / 2;
                        List<byte[]> ims = new ArrayList<>();
                        for (int pr = 0; pr < npairs; pr++) {
                            int e = 16 + 2 * pr * stride + 16;
                            int o = 16 + (2 * pr + 1) * stride + 16;
                            ims.add(pair(b, e, o, linesTotal));
                        }
                        sheetH = linesTotal;
                        sheetW = npairs * 68;
                        sheet = new byte[sheetW * sheetH];
                        for (int pr = 0; pr < npairs; pr++) {
                            put(sheet, sheetW, ims.get(pr), 64, linesTotal, pr * 68, 0);
                        }
                        int dx = step * 2;
                        mainW = dx * (npairs - 1) + 64;
                        mainH = height;
                        main = new byte[mainW * mainH];
                        for (int pr = 0; pr < npairs; pr++) {
                            byte[] im = ims.get(pr);
                            for (int y = 0; y < Math.min(height, linesTotal); y++) {
                                for (int x = 0; x < 64; x++) {
                                    byte v = im[y * 64 + x];
                                    if (v != 0) {
                                        main[y * mainW + pr * dx + x] = v;
                                    }
                                }
                            }
                        }
                        note = "mode " + (short) mode + ": " + (mode == 0 ? "static"
                                : "lines below the displayed height hold animation parts copied in at run time");
                    }
                    ExportHud.rgba(sheet, sheetW, sheetH, pal).save(out.resolve(tag + "_sprite_boss_sheet.png"));
                    ExportHud.rgba(main, mainW, mainH, pal).resizeNearest(mainW * 2, mainH * 2)
                            .save(out.resolve(tag + "_sprite_boss_x2.png"));
                    info.put(key, PyJson.obj("kind", "sprite_boss", "offset", hex(bp), "size", size, "x_hotspot", hx,
                            "y_hotspot", hy, "displayed_height", hh >> 8, "column_step_px", step * 2,
                            "sprite_stride", stride, "sprites", nspr, "mode", String.format("0x%04x", mode),
                            "stored_lines", linesTotal, "note", note,
                            "used_by", BOSS_USERS.getOrDefault(name + "/" + slot, "?"),
                            "palette", "hud_colours_" + name + "_ingame.gpl",
                            "sheet", tag + "_sprite_boss_sheet.png (all stored lines, one 64-px column per pair)",
                            "assembled", tag + "_sprite_boss_x2.png (displayed part, columns at their step, x2)"));
                }
                if (info.containsKey(key)) {
                    continue;
                }
                int first = Bytes.u16(b, 0);
                if (8 <= first && first < 0x200 && first % 8 == 0 && size != 12800) {
                    // ---- ripple masks
                    int n = first / 8;
                    List<Object> ents = new ArrayList<>();
                    List<byte[]> ims = new ArrayList<>();
                    int[] hs = new int[n];
                    int hmax = 0;
                    for (int i = 0; i < n; i++) {
                        int off = Bytes.u16(b, 8 * i), xh = (short) Bytes.u16(b, 8 * i + 2);
                        int h = Bytes.u16(b, 8 * i + 4), yh = (short) Bytes.u16(b, 8 * i + 6);
                        byte[] bits = new byte[h * 48];
                        for (int k = 0; k < bits.length; k++) {
                            bits[k] = (byte) (b[off + k / 8] >> (7 - k % 8) & 1);
                        }
                        ims.add(bits);
                        hs[i] = h;
                        hmax = Math.max(hmax, h);
                        ents.add(PyJson.obj("frame", i + 1, "offset", off, "x_hotspot", xh, "height", h, "y_hotspot", yh,
                                "width", 48));
                    }
                    int sw = n * 52;
                    byte[] sheet = new byte[sw * hmax];
                    for (int i = 0; i < n; i++) {
                        byte[] im = ims.get(i);
                        for (int k = 0; k < im.length; k++) {
                            sheet[(k / 48) * sw + i * 52 + k % 48] = (byte) (im[k] * 255);
                        }
                    }
                    Img.gray(sw, hmax, sheet).resizeNearest(sw * 2, hmax * 2).save(out.resolve(tag + "_ripple_masks_x2.png"));
                    info.put(key, PyJson.obj("kind", "ripple_masks", "offset", hex(bp), "size", size, "entries", ents,
                            "used_by", "level3 type37 (flags 0x0387 -> draw kind 3, anim frame self[0x4a])",
                            "image", tag + "_ripple_masks_x2.png (frames 1.." + n + " left to right, x2)"));
                } else if (size == 12800) {
                    // ---- light sheet 320x320, 1 plane
                    byte[] px = new byte[320 * 320];
                    for (int k = 0; k < px.length; k++) {
                        px[k] = (byte) ((b[k / 8] >> (7 - k % 8) & 1) * 255);
                    }
                    Img.gray(320, 320, px).save(out.resolve(tag + "_light_sheet.png"));
                    info.put(key, PyJson.obj("kind", "light_sheet", "offset", hex(bp), "size", size, "width", 320,
                            "height", 320, "bitplanes", 1, "image", tag + "_light_sheet.png",
                            "player_silhouette_offset", "0x1d38 (line 187)"));
                } else {
                    info.put(key, PyJson.obj("kind", "unknown", "offset", hex(bp), "size", size));
                }
            }
            StringBuilder log = new StringBuilder(name + " {");
            boolean firstK = true;
            for (var e : info.entrySet()) {
                Object v = e.getValue();
                String kind = v instanceof Map<?, ?> m && m.containsKey("kind") ? (String) m.get("kind") : "";
                log.append(firstK ? "" : ", ").append('\'').append(e.getKey()).append("': '").append(kind).append('\'');
                firstK = false;
            }
            System.out.println(log.append('}'));
        }
        PyJson.dump(summary, out.resolve("level_extras.json"), 1);
    }

    public static void main(String[] a) {
        run(Ctx.ofRoot(Path.of(a[0])));
    }
}
