package fr.eloane.banshee.render;

import fr.eloane.banshee.engine.Game;
import fr.eloane.kit.display.image.Picture;
import fr.eloane.kit.display.image.Png;

import java.io.IOException;
import java.nio.file.Path;

/**
 * The 64x256 side panel (colours 0..15 of the HUD set, 0 = the border colour): player 1 on top, player 2 below
 * (+138 lines), the middle plate (players or boss gauge). Rebuilt every frame from the game state.
 */
final class HudPanel {

    static final int W = 64, H = 256;
    private static final int P2_DY = 138;

    /** An indexed picture. */
    private record Img(int w, int h, byte[] pix) {
        static Img load(Path p) throws IOException {
            Picture pic = Png.read(p);
            if (!pic.indexed()) throw new IOException("not an indexed PNG: " + p);
            byte[] b = new byte[pic.getWidth() * pic.getHeight()];
            for (int y = 0; y < pic.getHeight(); y++) {
                for (int x = 0; x < pic.getWidth(); x++) b[y * pic.getWidth() + x] = (byte) pic.index(x, y);
            }
            return new Img(pic.getWidth(), pic.getHeight(), b);
        }
    }

    private final Img panel, font, midPlayers, midBoss, bossBar;
    /** The panel of this frame (colours 0..15). */
    final byte[] out = new byte[W * H];
    /**
     * Score odometer: glyph shown per digit (even = digit, odd = between two digits), one glyph step per tick for
     * one player in turn. The reference renders it one step every other frame per player (twice the original
     * speed).
     */
    private final int[][] shown = new int[2][6];
    private int frame, ticks;

    HudPanel(Path hud, String lvl) throws IOException {
        panel = Img.load(hud.resolve("side_panel_" + lvl + ".png"));
        font = Img.load(hud.resolve("hud_font_" + lvl + ".png"));
        midPlayers = Img.load(hud.resolve("hud_middle_players_" + lvl + ".png"));
        midBoss = Img.load(hud.resolve("hud_middle_boss_" + lvl + ".png"));
        bossBar = Img.load(hud.resolve("hud_bossbar_" + lvl + ".png"));
    }

    private void blit(Img src, int sx, int sy, int w, int h, int dx, int dy) {
        for (int y = 0; y < h; y++) {
            int ty = dy + y;
            if (ty < 0 || ty >= H) continue;
            for (int x = 0; x < w; x++) {
                int tx = dx + x;
                if (tx < 0 || tx >= W) continue;
                out[ty * W + tx] = src.pix[(sy + y) * src.w + sx + x];
            }
        }
    }

    private void glyph(int g, int x, int y) {
        blit(font, g * 8, 0, 8, 8, x, y);
    }

    /** One frame of the panel ({@code quirks}: the reference's odometer speed). */
    void update(Game g, boolean quirks) {
        frame++;
        boolean step;
        int who;
        if (quirks) {
            step = true;
            who = frame & 1;
        } else {
            step = g.ticked();
            if (step) ticks++;
            who = ticks & 1;
        }
        System.arraycopy(panel.pix, 0, out, 0, out.length);
        boolean boss = g.bossBar();
        blit(boss ? midBoss : midPlayers, 0, 0, 64, 42, 0, 108);
        if (boss) {
            int max = g.bossMax() & 0xffff;
            int v = max == 0 ? 0 : Math.min(32, Math.max(0, g.bossEnergy() * 32 / max));
            int empty = 32 - v;
            for (int c = 0; c < 4; c++) {
                int e = Math.max(0, Math.min(8, empty - 8 * c));
                blit(bossBar, (e == 0 ? 8 : Math.min(7, e)) * 8, 0, 8, 16, 24 + 8 * c, 120);
            }
        }
        for (int p = 0; p < 2; p++) {
            int dy = p == 0 ? 0 : P2_DY;
            int score = g.score(p);
            for (int d = 0; d < 6; d++) {
                int target = Math.min(9, (score >>> (4 * (5 - d))) & 15) * 2;
                if (step && who == p && shown[p][d] != target) shown[p][d] = (shown[p][d] + 1) % 20;
                glyph(shown[p][d], 8 + 8 * d, 12 + dy);
            }
            glyph(Math.min(9, Math.max(0, g.lives(p))) * 2, 48, 35 + dy);
            glyph(Math.min(9, Math.max(0, g.loops(p))) * 2, 48, 56 + dy);
            int tokens = g.tokens(p);
            int[] by = {99, 88, 77};
            for (int i = 0; i < 3; i++) blit(font, i < tokens ? 168 : 160, 0, 8, 6, 8, by[i] + dy);
            int energy = Math.max(0, Math.min(18, g.energy(p)));
            boolean blink = energy < 6 && ((frame >> 3) & 1) != 0;
            for (int k = 0; k < 18; k++) {
                int row = k < energy - 1 ? 1 : k == energy - 1 ? (blink ? 4 : 0) : (blink ? 3 : 2);
                blit(font, 176, row, 16, 1, 40, 97 - k + dy);
            }
        }
    }
}
