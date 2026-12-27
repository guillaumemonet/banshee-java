package fr.eloane.banshee.extract;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Exports the HUD font, counters and gauges drawn into the side panel (run after {@link ExportHud}).
 *
 * <p>Source: {@code levelXf}, block at (header long +0x44):
 * <ul>
 *   <li>+0x000 font bitmap 192 x 8 used, 4 bitplanes row-interleaved (stride 0x60): odometer digits
 *       (column 2n = digit n, 2n+1 = rolling n to n+1), weapon boxes (cols 20/21), shield gauge lines (22-23).</li>
 *   <li>+0x3c0 middle plate with the boss energy gauge, 64 x 42, 4 planes, 32 bytes per line.</li>
 *   <li>+0x900 middle plate "players 1 / 2", same format.</li>
 *   <li>+0xe40 boss energy fill patterns, 80 x 16, 4 planes, 40 bytes per line.</li>
 * </ul>
 * Outputs in {@code assets/hud/}: {@code hud_font_<level>.png} (+ {@code _x4}), {@code hud_middle_*},
 * {@code hud_bossbar_*}, {@code hud_demo_<level>_x2.png} (panel rebuilt as the game draws it) and
 * {@code hud_font.json} (indent 1).
 */
public final class ExportHudFont {

    private static final int P2_DY = 0x8a0 / 16; // 138 lines

    private ExportHudFont() {
    }

    /** {@code planes()}: rows x (wBytes*8), plane k from byte offset {@code poffs[k]} of each line. */
    static byte[] planes(byte[] b, int off, int wBytes, int rows, int stride, int[] poffs) {
        int w = wBytes * 8;
        byte[] out = new byte[rows * w];
        for (int y = 0; y < rows; y++) {
            for (int k = 0; k < poffs.length; k++) {
                int q = off + y * stride + poffs[k];
                for (int x = 0; x < w; x++) {
                    int bit = b[q + x / 8] >> (7 - x % 8) & 1;
                    out[y * w + x] |= (byte) (bit << k);
                }
            }
        }
        return out;
    }

    /** Sprite-buffer byte offset → (x, y) in the 64x256 panel. */
    private static int[] pos(int off) {
        return new int[]{Math.floorMod(off - 16, 16) * 8, Math.floorDiv(off - 16, 16)};
    }

    private static final int[] SCORE = pos(0xd0 + 1);
    private static final int[] LIVES = pos(0xd0 + 0x176);
    private static final int[] LOOPS = pos(0xd0 + 0x176 + 0x150);
    private static final int[][] WEAPON = {pos(0xd0 + 0x176 + 0x150 + 0x2ab), pos(0xd0 + 0x176 + 0x150 + 0x1fb),
            pos(0xd0 + 0x176 + 0x150 + 0x14b)};
    private static final int[] SHIELD_BOTTOM = pos(0x625);
    private static final int[] SHIELD_TOP = pos(0x515);
    private static final int[] MIDDLE = pos(0x6d0);
    private static final int[] BOSSBAR = pos(0x793);

    private record G(byte[] px, int w, int h) {
    }

    private static G glyph(byte[] font, Map<String, Object> glyphs, String name) {
        int[] r = (int[]) glyphs.get(name);
        int x = r[0], y = r[1], w = r[2], h = r[3];
        byte[] o = new byte[w * h];
        for (int j = 0; j < h; j++) {
            System.arraycopy(font, (y + j) * 192 + x, o, j * w, w);
        }
        return new G(o, w, h);
    }

    private static void blit(byte[] dst, G s, int x, int y) {
        for (int j = 0; j < s.h; j++) {
            System.arraycopy(s.px, j * s.w, dst, (y + j) * 64 + x, s.w);
        }
    }

    private static void saveIdx(byte[] a, int w, int h, int[] pal, Path f) {
        Img.indexed(w, h, a, pal).transparent(0).save(f);
    }

    public static void run(Ctx c) {
        Path out = c.mk("hud");
        Map<String, Object> layout = PyJson.obj(
                "panel_size", new int[]{64, 256}, "player2_y_offset", P2_DY,
                "score", PyJson.obj("x", SCORE[0], "y", SCORE[1], "digits", 6, "digit_w", 8, "h", 8,
                        "source", "player score, BCD, low 6 digits",
                        "note", "odometer: the shown glyph column steps by 1 until it matches"),
                "lives", PyJson.obj("x", LIVES[0], "y", LIVES[1], "digits", 1, "w", 8, "h", 8,
                        "source", "player lives (max 9)"),
                "loops", PyJson.obj("x", LOOPS[0], "y", LOOPS[1], "digits", 1, "w", 8, "h", 8,
                        "source", "player loops (max 9)"),
                "weapon_level", PyJson.obj("boxes", weaponBoxes(), "source", "player weapon level (0..3)"),
                "shield", PyJson.obj("x", SHIELD_TOP[0], "y_top", SHIELD_TOP[1], "y_bottom", SHIELD_BOTTOM[1], "w", 16,
                        "max_lines", 18,
                        "source", "player shield (0..18): one line per point, grows upward; blinks below 6"),
                "middle_plate", PyJson.obj("x", MIDDLE[0], "y", MIDDLE[1], "w", 64, "h", 42,
                        "default", "hud_middle_players", "boss", "hud_middle_boss"),
                "boss_energy", PyJson.obj("x", BOSSBAR[0], "y", BOSSBAR[1], "w", 32, "h", 16, "steps", 32,
                        "source", "boss energy * 32 / boss maximum energy"));
        Map<String, Object> fg = new LinkedHashMap<>();
        for (int n = 0; n < 10; n++) {
            fg.put("digit_" + n, new int[]{16 * n, 0, 8, 8});
            fg.put("roll_" + n + "_" + (n + 1) % 10, new int[]{16 * n + 8, 0, 8, 8});
        }
        fg.put("weapon_off", new int[]{160, 0, 8, 6});
        fg.put("weapon_on", new int[]{168, 0, 8, 6});
        String[] sh = {"shield_top", "shield_body", "shield_empty", "shield_empty_blink", "shield_top_blink"};
        for (int r = 0; r < sh.length; r++) {
            fg.put(sh[r], new int[]{176, r, 16, 1});
        }
        Map<String, Object> levels = new LinkedHashMap<>();
        Map<String, Object> meta = PyJson.obj(
                "description", "Banshee HUD font, counters and gauges (drawn into the side panel sprite)",
                "font_png", "hud_font_<level>.png (192x8, indexed, index 0 transparent, palette = side_panel_<level>.gpl)",
                "glyphs_xywh", fg,
                "glyph_index_rule", "glyph column = value*2 (score digits, lives, loops); odd columns = rolling between digits",
                "layout_player1", layout, "levels", levels);

        byte[] prev = null;
        for (String[] l : ExportHud.LEVELS) {
            String name = l[0];
            byte[] cd = c.unpacked(l[1]), f = c.unpacked(l[2]);
            int b0 = Bytes.u32(f, 0x44);
            int[] pal = ExportHud.hudPal(f, b0 + 0x306);
            byte[] font = planes(f, b0, 24, 8, 0x60, new int[]{0, 0x18, 0x30, 0x48});
            byte[] midBoss = planes(f, b0 + 0x3c0, 8, 42, 0x20, new int[]{0, 8, 16, 24});
            byte[] midPl = planes(f, b0 + 0x900, 8, 42, 0x20, new int[]{0, 8, 16, 24});
            byte[] bossbar = planes(f, b0 + 0xe40, 10, 16, 0x28, new int[]{0, 10, 20, 30});
            byte[] raw = Arrays.copyOfRange(f, b0, Math.min(f.length, b0 + 0xe40 + 16 * 0x28));
            saveIdx(font, 192, 8, pal, out.resolve("hud_font_" + name + ".png"));
            ExportHud.rgba(font, 192, 8, pal).resizeNearest(192 * 4, 8 * 4).save(out.resolve("hud_font_" + name + "_x4.png"));
            saveIdx(midPl, 64, 42, pal, out.resolve("hud_middle_players_" + name + ".png"));
            saveIdx(midBoss, 64, 42, pal, out.resolve("hud_middle_boss_" + name + ".png"));
            saveIdx(bossbar, 80, 16, pal, out.resolve("hud_bossbar_" + name + ".png"));

            // demo panel: P1 score 012345, 3 lives, 2 loops, weapon 2, shield 12; P2 987650, 9, 0, 3, 4
            byte[] panel = ExportHud.panel(cd, Bytes.u32(cd, 4));
            blit(panel, new G(midPl, 64, 42), MIDDLE[0], MIDDLE[1]);
            Object[][] players = {{0, "012345", 3, 2, 2, 12}, {P2_DY, "987650", 9, 0, 3, 4}};
            for (Object[] p : players) {
                int dy = (int) p[0], lives = (int) p[2], loops = (int) p[3], weap = (int) p[4], shield = (int) p[5];
                String score = (String) p[1];
                for (int i = 0; i < score.length(); i++) {
                    blit(panel, glyph(font, fg, "digit_" + score.charAt(i)), SCORE[0] + 8 * i, SCORE[1] + dy);
                }
                blit(panel, glyph(font, fg, "digit_" + lives), LIVES[0], LIVES[1] + dy);
                blit(panel, glyph(font, fg, "digit_" + loops), LOOPS[0], LOOPS[1] + dy);
                for (int i = 0; i < WEAPON.length; i++) {
                    blit(panel, glyph(font, fg, i < weap ? "weapon_on" : "weapon_off"), WEAPON[i][0], WEAPON[i][1] + dy);
                }
                int x = SHIELD_BOTTOM[0], yb = SHIELD_BOTTOM[1];
                for (int k = 0; k < 18; k++) {
                    String nm = k < shield - 1 ? "shield_body" : k == shield - 1 ? "shield_top" : "shield_empty";
                    G g = glyph(font, fg, nm);
                    System.arraycopy(g.px, 0, panel, (yb - k + dy) * 64 + x, 16);
                }
            }
            ExportHud.rgba(panel, 64, 256, pal).resizeNearest(128, 512).save(out.resolve("hud_demo_" + name + "_x2.png"));
            boolean same = prev != null && Arrays.equals(slice(raw, 0, 0x360), slice(prev, 0, 0x360))
                    && Arrays.equals(slice(raw, 0x3c0, raw.length), slice(prev, 0x3c0, prev.length));
            levels.put(name, PyJson.obj("levelXf", l[2], "block_offset", String.format("0x%x", b0),
                    "same_graphics_as_previous", same));
            prev = raw;
            System.out.printf("%s font block @0x%x%n", name, b0);
        }
        PyJson.dump(meta, out.resolve("hud_font.json"), 1);
    }

    private static List<Object> weaponBoxes() {
        List<Object> l = new ArrayList<>();
        for (int i = 0; i < WEAPON.length; i++) {
            l.add(PyJson.obj("level", i + 1, "x", WEAPON[i][0], "y", WEAPON[i][1], "w", 8, "h", 6));
        }
        return l;
    }

    /** Slice semantics (clamped). */
    private static byte[] slice(byte[] b, int from, int to) {
        int a = Math.min(from, b.length), e = Math.min(to, b.length);
        return Arrays.copyOfRange(b, a, Math.max(a, e));
    }

    public static void main(String[] a) {
        run(Ctx.ofRoot(Path.of(a[0])));
    }
}
