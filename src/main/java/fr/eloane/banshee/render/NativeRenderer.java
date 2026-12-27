package fr.eloane.banshee.render;

import fr.eloane.banshee.engine.Display;
import fr.eloane.banshee.engine.Game;
import fr.eloane.banshee.engine.Tables;
import fr.eloane.kit.display.image.Picture;
import fr.eloane.kit.display.image.Png;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The in-game picture of a {@link Game}: 320x256, the side panel on the left 64 columns, the playfield on the
 * right 256.
 *
 * <p>The picture is composed on colour numbers: {@link #frame()} (after each {@link Game#step()}) builds
 * {@link #indices()} (one hardware colour number 0..255 per pixel) and {@link #palette()} (256 RGB colours,
 * already faded); {@link #render(int[])} is only the lookup of one into the other, so that a GPU can take
 * over that last step (upload both, look the palette up in a shader).
 *
 * <p>Colour numbers: 0..63 play colours, 64..127 their lit / cloud set, 128..143 the panel and hardware sprite
 * colours, 192..255 the third play set (light sources). The playfield is rebuilt only on frames that ran a game
 * tick (the others show the same playfield with this frame's colours).
 */
public final class NativeRenderer {

    public static final int W = 320, H = 256;
    private static final int PF_X = 64, PF_W = 256;
    private static final int NAVY = 0x000419, WHITE = 0xfffaf0;

    private enum Kind { NORMAL, OPAQUE, BEHIND, RIPPLE, FLASH, FLASH_BEHIND, LOW3, LOW3_BEHIND, SHOT, WAVE, LIGHT, NONE }

    private static final Kind[] AIR = {Kind.NORMAL, Kind.OPAQUE, Kind.BEHIND, Kind.RIPPLE,
        Kind.FLASH, Kind.FLASH, Kind.FLASH_BEHIND, Kind.NONE};
    /**
     * Ground kinds 1 and 5: the reference renders the wobbling objects as NORMAL / FLASH; the original draws
     * them with a horizontal sine wobble.
     */
    private static final Kind[] GROUND = {Kind.NORMAL, Kind.NORMAL, Kind.NONE, Kind.NONE,
        Kind.FLASH, Kind.FLASH, Kind.LOW3, Kind.NONE};

    /** Data offsets in the game executable (see the engine's exe-tables.properties). */
    private static final int CYCLE_TABLE = Tables.offset("cycle"), CYCLE_TABLE_45 = Tables.offset("cycle.45"),
            LIGHT_RECTS = Tables.offset("light.rects"), LIGHT_ONE_PLANE = Tables.offset("light.one.plane"),
            SINE_BYTES = Tables.offset("cosine"), BOSS_PARTS = Tables.offset("boss.parts");

    private final Game g;
    private final int levelNo;
    private final Display d;

    // ---- assets
    private final int[] levelPal = new int[192], hudPal = new int[16];
    /** Colours the game-over dim and the pause go toward (64 playfield, 16 HUD). */
    private final int[] sepiaPal = new int[64], hudSepiaPal = new int[16];
    private boolean hasSepia;
    private final SpriteSet enemies, player, shots;
    private final byte[] tiles;              // tileset, 512 px wide, colour numbers 0..127 (bit 6 = priority)
    private final int tilesW;
    private final int[][] map;               // tile numbers, row 0 = top of the level
    private final byte[] cloudTiles;
    private final int cloudTilesW;
    private final int[][] cloudMap;
    private final boolean[] lightSheet;      // 320 x 320
    private final byte[] block0, block1;
    private final HudPanel hud;

    // ---- frame state
    private final byte[] bg = new byte[PF_W * H], pf = new byte[PF_W * H], light = new byte[PF_W * H];
    private final short[] sprites = new short[PF_W * H];
    private final int[] colours = new int[256];
    private final int[] faded = new int[256];
    private final byte[] out = new byte[W * H];
    private int visLeft, scrollTop, lightPlanes = 6, shakePx;
    private boolean flashWas;
    private int fadeFrame;
    private int cycleA, cycleB = 40, cycleC = 20, cycleD;
    private int lightningReads;
    /** Sprite boss blocks (3 and 4 of the level graphics), copied on first use: their parts are redrawn in place. */
    private final byte[][] bossBlocks = new byte[5][];
    private int bossResets;
    private byte[] rippleMasks;
    /** First screen row where the hardware sprites pass behind the non-zero playfield pixels (H = none). */
    private int splitRow = H;
    /**
     * The three places where the reference pictures depart from the original game: colour cycling every frame
     * (original: every tick), score odometer twice as fast, lightning colours rewritten every frame (original:
     * when a new lightning code is read). Off for the game; the picture test turns it on.
     */
    boolean referenceQuirks;

    /** Loads the graphics of the game's level from the assets folder (and the extracted game files beside it). */
    public NativeRenderer(Path assets, Game game) {
        this.g = game;
        this.d = game.display();
        this.levelNo = game.level();
        String lvl = levelNo == 5 ? "boss" : "level" + levelNo;
        try {
            Path ex = assets.toAbsolutePath().normalize().resolveSibling("extracted").resolve("bans_exe");
            block0 = Files.readAllBytes(ex.resolve("bans_h0.bin"));
            block1 = Files.readAllBytes(ex.resolve("bans_h1.bin"));
            readGpl(assets.resolve("palettes").resolve(lvl + "_192colors.gpl"), levelPal);
            readGpl(assets.resolve("misc").resolve("hud_colours_" + lvl + "_ingame.gpl"), hudPal);
            Path sep = assets.resolve("misc").resolve(lvl + "_sepia_palette.gpl");
            Path hudSep = assets.resolve("misc").resolve("hud_colours_" + lvl + "_sepia.gpl");
            hasSepia = Files.exists(sep) && Files.exists(hudSep);
            if (hasSepia) {
                readGpl(sep, sepiaPal);
                readGpl(hudSep, hudSepiaPal);
            }
            Path sp = assets.resolve("sprites");
            enemies = SpriteSet.load(sp.resolve(lvl + "_enemies"), levelPal);
            boolean late = levelNo >= 4;
            int[] playerPal = new int[192];
            readGpl(assets.resolve("palettes").resolve((late ? "level3" : "level1") + "_192colors.gpl"), playerPal);
            player = SpriteSet.load(sp.resolve(late ? "player_misc_lv3-4" : "player_misc_lv1-2"), playerPal);
            int[] shotPal = new int[192];
            readGpl(assets.resolve("palettes").resolve("level1_192colors.gpl"), shotPal);
            shots = SpriteSet.loadShots(assets.resolve("misc").resolve("player_shots"), shotPal);
            Path ld = assets.resolve("levels").resolve(lvl);
            Picture ts = Png.read(ld.resolve(lvl + "_tileset.png"));
            tilesW = ts.getWidth();
            tiles = indices(ts);
            map = readCsv(ld.resolve(lvl + "_map.csv"));
            Path cl = ld.resolve(lvl + "_clouds_tileset.png");
            if (Files.exists(cl)) {
                Picture ct = Png.read(cl);
                cloudTilesW = ct.getWidth();
                cloudTiles = indices(ct);
                cloudMap = readCsv(ld.resolve(lvl + "_clouds_map.csv"));
            } else {
                cloudTilesW = 0;
                cloudTiles = null;
                cloudMap = null;
            }
            if (late) {
                Picture ls = Png.read(assets.resolve("misc").resolve(
                        (levelNo == 5 ? "boss" : "level4") + "_xc3_light_sheet.png"));
                lightSheet = new boolean[ls.getWidth() * ls.getHeight()];
                for (int y = 0; y < ls.getHeight(); y++) {
                    for (int x = 0; x < ls.getWidth(); x++) {
                        lightSheet[y * ls.getWidth() + x] = (ls.getRGB(x, y) & 0xff) >= 128;
                    }
                }
            } else {
                lightSheet = null;
            }
            hud = new HudPanel(assets.resolve("hud"), lvl);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        for (int i = 0; i < 128; i++) colours[i] = levelPal[i];
        for (int i = 0; i < 64; i++) colours[192 + i] = levelPal[128 + i];
        for (int i = 0; i < 16; i++) colours[128 + i] = hudPal[i];
        for (int i = 144; i < 192; i++) colours[i] = hudPal[i & 15];
    }

    private static byte[] indices(Picture p) throws IOException {
        if (!p.indexed()) throw new IOException("not an indexed picture");
        byte[] b = new byte[p.getWidth() * p.getHeight()];
        for (int y = 0; y < p.getHeight(); y++) {
            for (int x = 0; x < p.getWidth(); x++) b[y * p.getWidth() + x] = (byte) p.index(x, y);
        }
        return b;
    }

    private static void readGpl(Path p, int[] into) throws IOException {
        int n = 0;
        for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
            String t = line.trim();
            if (t.isEmpty() || !Character.isDigit(t.charAt(0))) continue;
            String[] f = t.split("\\s+");
            if (n < into.length) {
                into[n++] = Integer.parseInt(f[0]) << 16 | Integer.parseInt(f[1]) << 8 | Integer.parseInt(f[2]);
            }
        }
    }

    private static int[][] readCsv(Path p) throws IOException {
        List<int[]> rows = new ArrayList<>();
        for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
            if (line.isBlank()) continue;
            String[] f = line.trim().split(",");
            int[] r = new int[f.length];
            for (int i = 0; i < f.length; i++) r[i] = Integer.parseInt(f[i].trim());
            rows.add(r);
        }
        return rows.toArray(new int[0][]);
    }

    private int word0(int off) {
        return (short) ((block0[off] & 0xff) << 8 | block0[off + 1] & 0xff);
    }

    private int word1(int off) {
        return (short) ((block1[off] & 0xff) << 8 | block1[off + 1] & 0xff);
    }

    // =============================================================================================
    // per frame

    /** Display work of one frame: call once after each {@link Game#step()}. */
    public void frame() {
        if (g.ticked()) playfield();
        effects();
        spriteLayer();
        hud.update(g, referenceQuirks);
        fadeFrame++;
        compose();
    }

    /** Colour number of each pixel (320 x 256) of the last {@link #frame()}. */
    public byte[] indices() {
        return out;
    }

    /** The 256 colours (0xRRGGBB) of the last {@link #frame()}, fade included. */
    public int[] palette() {
        int t = 256 - 16 * fadeFrame;
        for (int i = 0; i < 256; i++) faded[i] = t > 0 ? mix(colours[i], NAVY, t) : colours[i];
        return faded;
    }

    /** The picture of the last {@link #frame()} as 0xRRGGBB pixels (320 x 256). */
    public void render(int[] rgb) {
        int[] pal = palette();
        for (int i = 0; i < W * H; i++) rgb[i] = pal[out[i] & 0xff];
    }

    // =============================================================================================
    // playfield

    private void playfield() {
        int sx = g.scrollX();
        visLeft = Math.max(0, Math.min(128, (sx - 1) >> 1));
        scrollTop = g.scrollTop();
        background();
        System.arraycopy(bg, 0, pf, 0, pf.length);
        boolean lit = g.lightLayer();
        if (lit) lightBuffer();
        for (int i = 0; i < d.commandCount(); i++) command(i, lit);
    }

    private void background() {
        int rows = map.length;
        for (int r = 0; r < H; r++) {
            int line = d.backgroundLine(r);
            int o = r * PF_W;
            for (int c = 0; c < PF_W; c++) {
                int x = visLeft + c;
                int pos = d.backgroundTile(r, x >> 4);
                int t = 0;
                if (pos >= 0) {
                    int mr = rows - 1 - pos / 24;
                    if (mr >= 0) t = map[mr][23 - pos % 24];
                }
                int v = tiles[((t >> 5) * 16 + line) * tilesW + (t & 31) * 16 + (x & 15)];
                int patch = d.backgroundPatch(r, x >> 4);
                if (patch >= 0) v = (v & ~1) | ((patch >> (15 - (x & 15))) & 1);
                bg[o + c] = (byte) v;
            }
        }
    }

    /** Light planes from the game's light mask; x 0 of the mask = world x of the 32-pixel column of the scroll. */
    private void lightBuffer() {
        Arrays.fill(light, (byte) 0);
        lightPlanes = g.lightPlanes();
        int origin = visLeft & ~31;
        for (int r = 0; r < H; r++) {
            for (int c = 0; c < PF_W; c++) {
                int bx = visLeft + c - origin;
                if (bx >= 384) continue;
                int v = (g.lit(r, bx, 0) ? 0x40 : 0) | (g.lit(r, bx, 1) ? 0x80 : 0);
                light[r * PF_W + c] = (byte) v;
            }
        }
    }

    private Kind kind(int i, boolean lit) {
        int w = d.word(i), k = w >>> 13, frame = w & 0xfff;
        return switch (d.source(i)) {
            case Display.DECORATION -> d.behind(i) ? Kind.BEHIND : Kind.NORMAL;
            case Display.AIR -> k == 3 && lit ? Kind.NONE : AIR[k];
            // the reference renders the high particle list as LOW3 too; the original draws it as NORMAL
            case Display.PARTICLE_LOW, Display.PARTICLE_HIGH -> d.behind(i) ? Kind.LOW3_BEHIND : Kind.LOW3;
            case Display.SHOT -> frame >= 0x400 ? Kind.SHOT : Kind.NORMAL;
            case Display.WAVE -> Kind.WAVE;
            case Display.GROUND -> lit && (k == 0 || k == 4) && frame >= 0x1be ? Kind.LIGHT : GROUND[k];
            default -> Kind.NORMAL;
        };
    }

    private void command(int i, boolean lit) {
        Kind k = kind(i, lit);
        switch (k) {
            case NONE -> {
                return;
            }
            case RIPPLE -> {
                ripple(i);
                return;
            }
            case WAVE -> {
                wave();
                return;
            }
            case LIGHT -> {
                lightRect(i);
                return;
            }
            default -> { }
        }
        int frame = d.word(i) & 0xfff;
        SpriteSet set = d.bank(i) == Display.BANK_LEVEL ? enemies : frame >= 0x400 ? shots : player;
        SpriteSet.Sprite s = set.get(frame);
        if (s == null) return;
        int x0 = d.x(i) - s.hotX() - visLeft;
        int y0 = scrollTop - d.y(i) - s.hotY();
        byte[] pix = s.pix();
        for (int sy = 0; sy < s.h(); sy++) {
            int row = y0 + sy;
            if (row < 0 || row >= H) continue;
            for (int sx = 0; sx < s.w(); sx++) {
                int col = x0 + sx;
                if (col < 0 || col >= PF_W) continue;
                byte v = pix[sy * s.w() + sx];
                if (v == SpriteSet.CLEAR && k != Kind.OPAQUE) continue;
                int idx = v == SpriteSet.CLEAR ? 0 : v;
                int p = row * PF_W + col;
                int keep = pf[p] & 0xc0;
                boolean front = (bg[p] & 0x40) == 0;
                switch (k) {
                    case NORMAL, OPAQUE -> pf[p] = (byte) (keep | (idx & 63));
                    case BEHIND -> { if (front) pf[p] = (byte) (keep | (idx & 63)); }
                    case FLASH -> pf[p] = (byte) (keep | 1);
                    case FLASH_BEHIND -> { if (front) pf[p] = (byte) (keep | 1); }
                    case LOW3 -> pf[p] = (byte) (keep | (idx & 7));
                    case LOW3_BEHIND -> { if (front) pf[p] = (byte) (keep | (idx & 7)); }
                    case SHOT -> pf[p] = (byte) (keep | (idx & 3));
                    default -> { }
                }
            }
        }
    }

    /**
     * Ripple (level 3): inside a 1-plane mask 48 pixels wide (block 3 of the level graphics: per frame an 8-byte
     * entry of offset, x hotspot, height, y hotspot; 6 bytes per mask row), each playfield pixel takes the colour
     * of the pixel two rows below, from top to bottom (the picture is pulled up by two lines).
     */
    private void ripple(int i) {
        if (rippleMasks == null) rippleMasks = g.graphicsBlock(3);
        byte[] m = rippleMasks;
        if (m == null) return;
        int e = ((d.word(i) & 0xfff) << 3) - 8;
        if (e < 0 || e + 8 > m.length) return;
        int data = be16(m, e) & 0xffff;
        int x0 = d.x(i) - be16(m, e + 2) - visLeft;
        int h = be16(m, e + 4);
        int y0 = scrollTop - d.y(i) - be16(m, e + 6);
        for (int sy = 0; sy < h; sy++) {
            int row = y0 + sy;
            if (row < 0 || row >= H) continue;
            for (int sx = 0; sx < 48; sx++) {
                int col = x0 + sx;
                if (col < 0 || col >= PF_W) continue;
                int at = data + sy * 6 + (sx >> 3);
                if (at >= m.length || ((m[at] >> (7 - (sx & 7))) & 1) == 0) continue;
                int p = row * PF_W + col;
                int below = row + 2 < H ? pf[p + 2 * PF_W] : pf[p];
                pf[p] = (byte) ((pf[p] & 0xc0) | (below & 63));
            }
        }
    }

    /** The wavy beam: one pixel of colour 56 per row. */
    private void wave() {
        int row0 = d.waveRow();
        for (int i = 0; i < d.waveLength(); i++) {
            int row = row0 + i, col = d.waveX(i) - visLeft;
            if (row < 0 || row >= H || col < 0 || col >= PF_W) continue;
            int p = row * PF_W + col;
            if (d.waveBehind() && (bg[p] & 0x40) != 0) continue;
            pf[p] = (byte) ((pf[p] & 0xc0) | 56);
        }
    }

    /** A light source: a rectangle of the light sheet added to the light planes. */
    private void lightRect(int i) {
        int f = (d.word(i) & 0xfff) - 0x1be;
        boolean both = (block0[LIGHT_ONE_PLANE + f] & 0xff) == 0 && lightPlanes == 8;
        int e = LIGHT_RECTS + 16 * f;
        int off = word0(e), wb = word0(e + 2), h = word0(e + 4);
        int x0 = d.x(i) - word0(e + 6) - visLeft;
        int y0 = scrollTop - (d.y(i) + word0(e + 8));
        int ox = (off % 40) * 8, oy = off / 40;
        byte bits = (byte) (both ? 0xc0 : 0x40);
        for (int sy = 0; sy < h; sy++) {
            int row = y0 + sy;
            if (row < 0 || row >= H) continue;
            for (int sx = 0; sx < wb * 8; sx++) {
                int col = x0 + sx;
                if (col < 0 || col >= PF_W) continue;
                int lx = ox + sx, ly = oy + sy;
                while (lx >= 320) {
                    lx -= 320;
                    ly++;
                }
                if (ly >= 320 || !lightSheet[ly * 320 + lx]) continue;
                light[row * PF_W + col] |= bits;
            }
        }
    }

    // =============================================================================================
    // hardware sprite layer (particle overlay)

    private void spriteLayer() {
        Arrays.fill(sprites, (short) -1);
        if (d.overlay()) {
            for (int r = 0; r < H; r++) {
                for (int x = 0; x < PF_W; x++) {
                    int v = d.overlayPixel(x, r);
                    if (v != 0) sprites[r * PF_W + x] = (short) (136 + v);
                }
            }
        }
        spriteBoss();
        int line = g.spriteSplitLine();
        splitRow = line < 0 || line == 0xff ? H : Math.max(0, line - 0x2c);
    }

    // ---- sprite boss: attached pairs of 64-pixel 2-plane sprites (16 colours 128..143)

    private static int be16(byte[] b, int p) {
        return (short) ((b[p] & 0xff) << 8 | b[p + 1] & 0xff);
    }

    /**
     * The boss block: header (x hotspot, y hotspot, shown height in the high byte, column step in 2-pixel units,
     * sprite stride, mode, three part-state bytes), then the sprites: each a 16-byte control block then lines of
     * 16 bytes (8 of plane A, 8 of plane B), the odd sprite of a pair a stride further. Mode 0x8000: one pair, at
     * the frame offset of the boss; other modes: three pairs side by side.
     */
    private void spriteBoss() {
        int n = g.spriteBoss();
        if (g.spriteBossResets() != bossResets) {
            bossResets = g.spriteBossResets();
            byte[] b = block(n);
            if (b != null) {
                b[0xc] = (byte) 0xff;
                b[0xd] = (byte) 0xff;
                b[0xe] = (byte) 0xff;
                b[0xf] = 0;
            }
        }
        byte[] b = block(n);
        if (b == null) return;
        int hotX = be16(b, 0), hotY = be16(b, 2), height = (b[4] & 0xff);
        int step = (b[7] & 0xff) * 2, stride = be16(b, 8) & 0xffff, mode = be16(b, 0xa);
        boolean single = mode == (short) 0x8000;
        if (!single) bossParts(b, mode);
        int x0 = g.spriteBossX() - hotX - visLeft;
        int y0 = scrollTop + 1 - g.spriteBossY() - hotY;
        int data = 0x10 + (single ? g.spriteBossWord(3) : 0);
        int pairs = single ? 1 : 3;
        for (int k = 0; k < pairs; k++) {
            int sa = data + 2 * k * stride, sb = sa + stride;
            for (int line = 0; line < height; line++) {
                int row = y0 + line;
                if (row < 0 || row >= H) continue;
                int la = sa + 16 + line * 16, lb = sb + 16 + line * 16;
                if (la < 0 || lb + 16 > b.length) return;
                for (int x = 0; x < 64; x++) {
                    int col = x0 + k * step + x;
                    if (col < 0 || col >= PF_W) continue;
                    int bit = 7 - (x & 7), o = x >> 3;
                    int v = ((b[la + o] >> bit) & 1) | (((b[la + 8 + o] >> bit) & 1) << 1)
                            | (((b[lb + o] >> bit) & 1) << 2) | (((b[lb + 8 + o] >> bit) & 1) << 3);
                    if (v != 0) sprites[row * PF_W + col] = (short) (128 + v);
                }
            }
        }
    }

    private byte[] block(int n) {
        if (n <= 0) return null;
        if (bossBlocks[n] == null) bossBlocks[n] = g.graphicsBlock(n);
        return bossBlocks[n];
    }

    /**
     * Animated parts: the mode says which of the three part states drive which parts; each state is remembered in
     * a header byte and when it changes the part's lines are copied in place inside the sprite data.
     */
    private void bossParts(byte[] b, int mode) {
        if (mode == 0) return;
        int s0 = g.spriteBossWord(0), s1 = g.spriteBossWord(1), s2 = g.spriteBossWord(2);
        if (mode > 0) {
            int d3 = ((s2 & 0xffff) / 3 & 0xffff) % 3;
            if (changed(b, 0xc, d3)) {
                part(b, d3);
                int from = 0x1a14 + 2 * d3, from2 = 0x2bd2 + 2 * d3;
                tenLines(b, from, 0x156);
                tenLines(b, from, 0x1310);
                tenLines(b, from2, 0x1316);
                tenLines(b, from2, 0x24d0);
            }
            if (changed(b, 0xd, s0)) part(b, s0 + 3);
            if (changed(b, 0xe, s1)) part(b, s1 + 9);
        } else {
            if (changed(b, 0xc, s0)) part(b, s0 + 0xf);
            if (changed(b, 0xd, s1)) part(b, s1 + 0x12);
            if (changed(b, 0xe, s2)) {
                if ((s2 & 0xff) == 0) {
                    part(b, 0x15);
                    part(b, 0x16);
                } else {
                    part(b, s2 + 0x16);
                }
            }
        }
    }

    private static boolean changed(byte[] b, int at, int v) {
        if ((b[at] & 0xff) == (v & 0xff)) return false;
        b[at] = (byte) v;
        return true;
    }

    private static void copy(byte[] b, int from, int to, int n) {
        if (from < 0 || to < 0 || from + n > b.length || to + n > b.length) return;
        System.arraycopy(b, from, b, to, n);
    }

    private static void clear(byte[] b, int at, int n) {
        if (at < 0 || at + n > b.length) return;
        Arrays.fill(b, at, at + n, (byte) 0);
    }

    /** Ten lines of one word of each plane of both sprites of a pair (the second sprite 0x8e0 further). */
    private static void tenLines(byte[] b, int from, int to) {
        for (int i = 0; i < 10; i++, from += 16, to += 16) {
            copy(b, from, to, 2);
            copy(b, from + 8, to + 8, 2);
            copy(b, from + 0x8e0, to + 0x8e0, 2);
            copy(b, from + 0x8e8, to + 0x8e8, 2);
        }
    }

    /**
     * A part (16-byte entry of the parts table: source, destination, offset of the second sprite, width kind,
     * lines to copy - 1, lines to clear after them - 1). Width kind < 0: one word per plane (the second sprite gets
     * only its plane B word, written over its plane A one); 0: two words; > 0: whole lines.
     */
    private void part(byte[] b, int n) {
        int e = BOSS_PARTS + ((n & 0xffff) << 4);
        if (e + 12 > block0.length) return;
        int src = word0(e), dst = word0(e + 2), d6 = word0(e + 4), kind = word0(e + 6);
        int lines = word0(e + 8), clr = word0(e + 10);
        for (int i = 0; i <= lines; i++, src += 16, dst += 16) {
            if (kind < 0) {
                copy(b, src, dst, 2);
                copy(b, src + 8, dst + 8, 2);
                copy(b, src + 8 + d6, dst + d6, 2);
            } else if (kind == 0) {
                copy(b, src, dst, 4);
                copy(b, src + 8, dst + 8, 4);
                copy(b, src + d6, dst + d6, 4);
                copy(b, src + 8 + d6, dst + 8 + d6, 4);
            } else {
                copy(b, src + d6, dst + d6, 16);
                copy(b, src, dst, 16);
            }
        }
        for (int i = 0; i <= clr; i++, dst += 16) {
            if (kind > 0) {
                clear(b, dst + d6, 16);
                clear(b, dst, 16);
            } else {
                clear(b, dst, 4);
                clear(b, dst + 8, 4);
                clear(b, dst + d6, 4);
                clear(b, dst + 8 + d6, 4);
            }
        }
    }

    // =============================================================================================
    // colours

    static int mix(int c, int target, int t) {
        int r = ch(c >> 16) + (((ch(target >> 16) - ch(c >> 16)) * t) >> 8);
        int gr = ch(c >> 8) + (((ch(target >> 8) - ch(c >> 8)) * t) >> 8);
        int b = ch(c) + (((ch(target) - ch(c)) * t) >> 8);
        return clamp(r) << 16 | clamp(gr) << 8 | clamp(b);
    }

    private static int ch(int v) {
        return v & 255;
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : Math.min(255, v);
    }

    /** Colour effects of the frame: screen shake, white flash, storm and lightning, colour cycling. */
    private void effects() {
        shakePx = 0;
        if (g.paused() || g.dim() > 0) {
            dim(g.dim());
            return;
        }
        shakePx = shake(g.shakeShift());
        int v = g.flash();
        if (v != 0 || flashWas) flash(v);
        flashWas = v != 0;
        storm();
        if (g.flash() == 0 && (referenceQuirks || g.ticked())) cycle();
    }

    /** The reference renders the shake offset rounded to whole pixels; the original shifts by half pixels. */
    private static int shake(int halfPixels) {
        return (int) Math.round(halfPixels / 2.0);
    }

    private void flash(int v) {
        int t = (short) (v << 5);
        if (t > 0x100) t = (word1(SINE_BYTES + (t & 0xfffe)) & 0x3f) + 0xaa;
        if (t < 0) t = 0;
        int base = Math.abs((short) g.storm()) >= 0x200 ? 64 : 0;
        for (int i = 0; i < 64; i++) colours[i] = mix(levelPal[base + i], WHITE, t);
        for (int i = 1; i < 16; i++) colours[128 + i] = mix(hudPal[i], WHITE, t);
    }

    /** Paused or game over: the base colours, moved toward the sepia set by t/256. */
    private void dim(int t) {
        if (!hasSepia) return;
        int base = Math.abs((short) g.storm()) >= 0x200 ? 64 : 0;
        for (int i = 0; i < 64; i++) {
            colours[i] = mix(levelPal[base + i], sepiaPal[i], t);
            colours[64 + i] = mix(levelPal[64 + i], sepiaPal[i], t);
            colours[192 + i] = mix(levelPal[128 + i], sepiaPal[i], t);
        }
        for (int i = 1; i < 16; i++) colours[128 + i] = mix(hudPal[i], hudSepiaPal[i], t);
    }

    private void storm() {
        int v = (short) g.storm();
        if (v == 0 || g.flash() != 0) return;
        int d7;
        if (v > 0) {
            d7 = v - 2;
            if (v - 1 > 0x400) {
                int reads = g.lightningReads();
                if (referenceQuirks || reads != lightningReads) lightning(g.lightningCode());
                lightningReads = reads;
                return;
            }
        } else {
            d7 = -v;
        }
        if (d7 < 0) d7 = 0;
        int t = (d7 >> 2) & 0xffe;
        for (int i = 0; i < 64; i++) colours[i] = mix(levelPal[i], levelPal[64 + i], t);
        if ((v & 0x1f) == 0) {
            int tt = Math.abs(v) / 12;
            for (int i = 1; i < 16; i++) colours[128 + i] = mix(hudPal[i], NAVY, tt);
        }
    }

    /**
     * Lightning palette: storm set, 1/8 or 1/2 toward the lightning set, or the lightning set, written when a
     * code is read. With {@link #referenceQuirks}: the reference renders it rewritten every frame; the original
     * writes it once per code.
     */
    private void lightning(int code) {
        for (int i = 0; i < 64; i++) {
            int b = levelPal[64 + i], c = levelPal[128 + i];
            if (code <= 0) colours[i] = b;
            else if (code >= 3) colours[i] = c;
            else {
                int k = code == 1 ? 7 : 1, n = code == 1 ? 8 : 2;
                int r = (ch(b >> 16) * k + ch(c >> 16)) / n;
                int gr = (ch(b >> 8) * k + ch(c >> 8)) / n;
                int bl = (ch(b) * k + ch(c)) / n;
                colours[i] = r << 16 | gr << 8 | bl;
            }
        }
    }

    /**
     * Colour cycling, one step per tick. With {@link #referenceQuirks}: the reference renders it advancing every
     * frame; the original advances it every tick.
     */
    private void cycle() {
        switch (levelNo) {
            case 1 -> {
                cycleA += 2;
                cycleB += 4;
                cycleC -= 2;
                colours[60] = cycleColour(CYCLE_TABLE, cycleA & 0x7c);
                colours[61] = cycleColour(CYCLE_TABLE, cycleB & 0x7c);
                colours[62] = cycleColour(CYCLE_TABLE, cycleC & 0x3c);
            }
            case 2, 3 -> {
                cycleA += 2;
                colours[63] = cycleColour(CYCLE_TABLE, cycleA & 0x7c);
            }
            default -> {
                cycleD += 2;
                colours[31] = cycleColour(CYCLE_TABLE_45, cycleD & 0x7c);
            }
        }
    }

    /** A colour of a cycle table: a word of high nibbles then a word of low nibbles. */
    private int cycleColour(int table, int off) {
        int hi = word0(table + off) & 0xffff, lo = word0(table + off + 2) & 0xffff;
        int r = ((hi >> 8) & 15) << 4 | ((lo >> 8) & 15);
        int gr = ((hi >> 4) & 15) << 4 | ((lo >> 4) & 15);
        int b = (hi & 15) << 4 | (lo & 15);
        return r << 16 | gr << 8 | b;
    }

    // =============================================================================================
    // picture

    private void compose() {
        boolean clouds = d.clouds() && !g.lightLayer() && cloudMap != null;
        int t = d.cloudUpdates();
        for (int y = 0; y < H; y++) {
            int o = y * W;
            for (int x = 0; x < 64; x++) {
                int v = hud.out[y * 64 + x] & 15;
                out[o + x] = (byte) (v == 0 ? 0 : 128 + v);
            }
            int cloudRow = -1, cloudLine = 0;
            if (clouds) {
                int u = 2 * t - 32 - y;
                int k = Math.floorDiv(u + 15, 16);
                if (k >= 0 && k < cloudMap.length) {     // past the last row: the tile-0 words that follow it
                    cloudLine = 16 * k - u;
                    cloudRow = cloudMap.length - 1 - k;
                }
            }
            for (int x = 0; x < PF_W; x++) {
                int sx = x - shakePx;
                int hw;
                if (sx < 0 || sx >= PF_W) {
                    hw = 0;
                } else {
                    int p = y * PF_W + sx;
                    int v = pf[p] & 63;
                    if (clouds) {
                        hw = v | (cloudRow >= 0 ? cloud(cloudRow, cloudLine, visLeft + sx) : 0);
                    } else if (g.lightLayer()) {
                        int l = light[p] & 0xff;
                        hw = v | (lightPlanes >= 7 ? l & 0x40 : 0) | (lightPlanes == 8 ? l & 0x80 : 0);
                    } else {
                        hw = v;
                    }
                }
                int s = sprites[y * PF_W + x];
                if (s >= 0 && y >= splitRow && hw != 0) s = -1;
                out[o + PF_X + x] = (byte) (s >= 0 ? s : hw);
            }
        }
    }

    /** Cloud planes (bits 6 and 7) at a world x of a cloud tile line. */
    private int cloud(int row, int line, int x) {
        int t = cloudMap[row][Math.min(23, x >> 4)];
        int v = cloudTiles[((t >> 5) * 16 + line) * cloudTilesW + (t & 31) * 16 + (x & 15)] & 3;
        return (v & 1) << 6 | (v >> 1) << 7;
    }
}
