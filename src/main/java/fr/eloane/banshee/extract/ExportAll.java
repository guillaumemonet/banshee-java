package fr.eloane.banshee.extract;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Generic asset export: still screens, palettes, sprite banks, sound samples and game texts.
 * Image decoding: {@link Amiga}.
 *
 * <ul>
 *   <li><b>screens/</b>: {@code banspic1/2} and {@code introscreen} = 256 AGA palette entries
 *       (2 words per colour, high and low nibbles) followed at +1024 by a 640x256, 8-plane
 *       row-interleaved bitmap → indexed PNG + RGB copy doubled vertically (aspect ratio);
 *       {@code disk1/picture.exe}: HAM8 640x512 picture, 64 base colours as RGB bytes at 0x514,
 *       bitmap at 1504+64; {@code disk2/core}: 640x256x4 logo, saved with a 16-level grey palette.</li>
 *   <li><b>palettes/</b>: GIMP {@code .gpl} + 16x16-swatch PNG for each screen and each level
 *       ({@code levelXf}: long at +2 = offset of 192 RGB triplets stored as words, low byte used).</li>
 *   <li><b>sprites/</b>: banks with a table of 20-byte entries ({@code >IHHhhhhhh}: offset, width
 *       in words, height, hotspot, bbox), 7 row-interleaved planes (mask + 6 colours) → RGBA PNG,
 *       JSON metadata and a sheet. Player banks ({@code plyrmisc}) and the enemy bank of each
 *       {@code levelXc} (long[2] of the header).</li>
 *   <li><b>sound/</b>: sample tables of 16-byte entries (long offset, word length in words, ...),
 *       terminated by a null entry or when the walk reaches the first sample; duplicates skipped.
 *       Written at 11025 Hz; {@link SoundRates} then sets their real rate.</li>
 *   <li><b>text/</b>: printable runs (&ge; 4 chars, Latin-1) of the game executable's data block, bytes 11400..23070.</li>
 * </ul>
 */
public final class ExportAll {

    private ExportAll() {
    }

    static final int RATE = 11025;

    /** Levels: name, code/graphics file ({@code levelXc}), data file ({@code levelXf}). */
    static final String[][] LEV = {
        {"level1", "disk2/level1c", "disk2/level1f"}, {"level2", "disk3/level2c", "disk3/level2f"},
        {"level3", "disk3/level3c", "disk4/level3f"}, {"level4", "disk4/level4c", "disk4/level4f"},
        {"boss", "disk1/bossc", "disk1/bossf"}};

    public static void run(Ctx c) {
        List<String> log = new ArrayList<>();

        // ---------- screens ----------
        Path sd = c.mk("screens");
        for (String[] s : new String[][]{{"disk4/banspic1", "banspic1"}, {"disk3/banspic2", "banspic2"},
                {"disk2/introscreen", "title_banshee"}}) {
            byte[] d = c.unpacked(s[0]);
            String name = s[1];
            int[] pal = Amiga.agaPal(d, 0);
            int[] idx = Amiga.planar(d, 1024, 640, 256, 8, true);
            Img.indexed(640, 256, Amiga.toBytes(idx), pal).save(sd.resolve(name + "_640x256.png"));
            Img.rgb(640, 256, Amiga.lookup(idx, pal)).resizeNearest(640, 512)
                    .save(sd.resolve(name + "_640x512_aspect.png"));
            writeGpl(pal, name, c.mk("palettes").resolve(name + ".gpl"));
            log.add("screen " + name);
        }

        byte[] d = c.file("disk1/picture.exe");
        int[] hpal = Amiga.rgbBytes(d, 0x514, 64);
        Img.rgb(640, 512, Amiga.ham8(Amiga.planar(d, 1504 + 64, 640, 512, 8, true), 640, 512, hpal))
                .save(sd.resolve("loading_picture_ham8_640x512.png"));
        writeGpl(hpal, "loading_picture_ham8_base", c.mk("palettes").resolve("loading_picture_ham8_base.gpl"));

        int[] gray16 = new int[16];
        for (int i = 0; i < 16; i++) {
            gray16[i] = i * 17 * 0x010101;
        }
        Img.indexed(640, 256, Amiga.toBytes(Amiga.planar(c.unpacked("disk2/core"), 0, 640, 256, 4, true)), gray16)
                .save(sd.resolve("core_design_logo_gray.png"));
        // cut-scenes: see ExportCutscenes

        // ---------- level palettes ----------
        Map<String, int[]> pals = new java.util.HashMap<>();
        for (String[] l : LEV) {
            pals.put(l[0], levelPalette(c.unpacked(l[2])));
            writeGpl(pals.get(l[0]), l[0], c.mk("palettes").resolve(l[0] + "_192colors.gpl"));
        }

        // ---------- sprites ----------
        exportSprites(c, c.unpacked("disk2/plyrmisc"), 0, first64(pals.get("level1")), "player_misc_lv1-2", log);
        exportSprites(c, c.unpacked("disk4/plyrmisc4"), 0, first64(pals.get("level3")), "player_misc_lv3-4", log);
        for (String[] l : LEV) {
            byte[] lc = c.unpacked(l[1]);
            exportSprites(c, lc, Bytes.u32(lc, 8), first64(pals.get(l[0])), l[0] + "_enemies", log);
        }

        // ---------- sounds ----------
        sampleTable(c, c.unpacked("disk2/soundfx"), 0, true, "soundfx_lv1-2", log);
        sampleTable(c, c.unpacked("disk4/soundfx4"), 0, true, "soundfx_lv3-4", log);
        for (String[] l : LEV) {
            byte[] lc = c.unpacked(l[1]);
            sampleTable(c, lc, Bytes.u32(lc, 0), false, l[0] + "_sfx", log);
        }

        // ---------- texts ----------
        byte[] h1 = c.hunk(1);
        String region = new String(h1, 11400, Math.min(23070, h1.length) - 11400,
                java.nio.charset.StandardCharsets.ISO_8859_1);
        Matcher m = Pattern.compile("[\\x20-\\x7e\\x80-\\xff]{4,}").matcher(region);
        List<String> txt = new ArrayList<>();
        while (m.find()) {
            txt.add(pyStrip(m.group()));
        }
        Ctx.writeText(c.mk("text").resolve("game_texts_story_credits_menus.txt"), String.join("\n", txt));
        System.out.println(String.join("\n", log));
    }

    /** {@code strip()} restricted to the whitespace that can occur here (space, NEL, NBSP). */
    static String pyStrip(String s) {
        int a = 0, b = s.length();
        while (a < b && isPySpace(s.charAt(a))) {
            a++;
        }
        while (b > a && isPySpace(s.charAt(b - 1))) {
            b--;
        }
        return s.substring(a, b);
    }

    private static boolean isPySpace(char ch) {
        return ch == ' ' || ch == '\u0085' || ch == ' ' || (ch >= 9 && ch <= 13) || (ch >= 0x1c && ch <= 0x1f);
    }

    /** 192 colours of a {@code levelXf} file: offset at +2, 576 big-endian words, low byte kept. */
    static int[] levelPalette(byte[] df) {
        int po = Bytes.u32(df, 2);
        int[] p = new int[192];
        for (int i = 0; i < 192; i++) {
            int r = df[po + 6 * i + 1] & 0xff, g = df[po + 6 * i + 3] & 0xff, b = df[po + 6 * i + 5] & 0xff;
            p[i] = r << 16 | g << 8 | b;
        }
        return p;
    }

    private static int[] first64(int[] p) {
        return java.util.Arrays.copyOf(p, 64);
    }

    /** GIMP palette + swatch PNG (16 columns of 16x16 blocks, padded with black). */
    static void writeGpl(int[] pal, String name, Path path) {
        StringBuilder sb = new StringBuilder("GIMP Palette\nName: " + name + "\nColumns: 16\n#\n");
        for (int i = 0; i < pal.length; i++) {
            sb.append(String.format("%3d %3d %3d\tcolor %d\n", pal[i] >> 16 & 0xff, pal[i] >> 8 & 0xff,
                    pal[i] & 0xff, i));
        }
        Ctx.writeText(path, sb.toString());
        int rows = (pal.length + 15) / 16;
        int w = 256, h = rows * 16;
        int[] a = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int k = (y / 16) * 16 + x / 16;
                a[y * w + x] = 0xff000000 | (k < pal.length ? pal[k] : 0);
            }
        }
        String s = path.getFileName().toString();
        Img.rgb(w, h, a).save(path.resolveSibling(s.substring(0, s.length() - 4) + ".png"));
    }

    static void exportSprites(Ctx c, byte[] d, int tpos, int[] pal, String out, List<String> log) {
        Amiga.SpriteTable t = Amiga.spriteTable(d, tpos);
        Path od = c.mk("sprites", out);
        List<Img> ims = new ArrayList<>();
        List<Object> meta = new ArrayList<>();
        for (int i = 0; i < t.entries().length; i++) {
            Amiga.SpriteEntry e = t.entries()[i];
            Amiga.Sprite s = Amiga.decodeSprite(d, t.base(), e);
            if (s == null || s.isEmpty()) {
                continue;
            }
            Img im = Amiga.spriteRgba(s, pal);
            ims.add(im);
            String fn = String.format("%s_%03d.png", out, i);
            im.save(od.resolve(fn));
            meta.add(PyJson.obj("id", i, "file", fn, "width", e.width(), "height", e.height(),
                    "hotspot_x", e.hotX(), "hotspot_y", e.hotY(),
                    "bbox", PyJson.list(e.bbox()[0], e.bbox()[1], e.bbox()[2], e.bbox()[3])));
        }
        Amiga.sheet(ims, 16, 2).save(c.assets().resolve("sprites").resolve(out + "_sheet.png"));
        PyJson.dump(meta, od.resolve(out + ".json"), 1);
        log.add("sprites " + out + ": " + ims.size());
    }

    static void sampleTable(Ctx c, byte[] d, int tpos, boolean absolute, String out, List<String> log) {
        Path od = c.mk("sound", out);
        Set<Long> seen = new HashSet<>();
        int p = tpos;
        long minoff = -1;
        int n = 0;
        while (true) {
            if (minoff >= 0 && p >= minoff) {
                break;
            }
            long off = Bytes.u32(d, p) & 0xffffffffL;
            int ln = Bytes.u16(d, p + 4);
            if (off == 0 && ln == 0) {
                break;
            }
            long start = absolute ? off : off + tpos;
            if (ln == 0 || start + ln * 2L > d.length) {
                break;
            }
            minoff = minoff < 0 ? start : Math.min(minoff, start);
            p += 16;
            if (!seen.add(start << 16 | ln)) {
                continue;
            }
            Media.wav(d, (int) start, ln * 2, RATE, od.resolve(String.format("%s_%02d.wav", out, n)));
            n++;
        }
        log.add("sound " + out + ": " + n);
    }

    public static void main(String[] a) {
        run(Ctx.ofRoot(Path.of(a[0])));
    }
}
