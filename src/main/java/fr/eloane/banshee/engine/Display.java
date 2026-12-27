package fr.eloane.banshee.engine;

import java.util.ArrayList;
import java.util.List;

import static fr.eloane.banshee.engine.Fixed.w;

/**
 * Display-only state of a game: what the picture needs and the game logic never reads. Sprite records pushed
 * during a tick, explosion particles, decorations, smoke and sparks, the background ring, the cloud layer, the
 * particle overlay, the join message. It is updated by the tick (at the places the game does it) and read by a
 * renderer after each {@link Game#step()}.
 *
 * <p>Draw records ({@link #commandCount()}...) are rebuilt at the display stage of every tick, in drawing order
 * (back to front): decorations, air records, low particles, player shots, wavy beam, ground records, high
 * particles, join / pause plate. A record is (source, bank, x, y, word): x, y in world coordinates (y up), word =
 * frame number with the draw kind in bits 13..15 for the air / ground records.
 */
public final class Display {

    /** Sources of the draw records. */
    public static final int DECORATION = 0, AIR = 1, PARTICLE_LOW = 2, SHOT = 3, WAVE = 4, GROUND = 5,
            PARTICLE_HIGH = 6, PLATE = 7;
    /** Sprite banks: the level's sprites, the player / misc sprites (and the gun shots, frames 0x400 on). */
    public static final int BANK_LEVEL = 0, BANK_PLAYER = 1;

    private final Game g;

    Display(Game g) {
        this.g = g;
    }

    // =============================================================================================
    // record lists

    /** A growable list of records. */
    private static final class Records {
        int n;
        int[] src = new int[64], bank = new int[64], x = new int[64], y = new int[64], word = new int[64],
                flag = new int[64];

        void add(int s, int b, int px, int py, int wd, int f) {
            if (n == src.length) {
                int c = n * 2;
                src = java.util.Arrays.copyOf(src, c);
                bank = java.util.Arrays.copyOf(bank, c);
                x = java.util.Arrays.copyOf(x, c);
                y = java.util.Arrays.copyOf(y, c);
                word = java.util.Arrays.copyOf(word, c);
                flag = java.util.Arrays.copyOf(flag, c);
            }
            src[n] = s;
            bank[n] = b;
            x[n] = w(px);
            y[n] = w(py);
            word[n] = wd & 0xffff;
            flag[n] = f;
            n++;
        }

        void addAll(Records o) {
            for (int i = 0; i < o.n; i++) add(o.src[i], o.bank[i], o.x[i], o.y[i], o.word[i], o.flag[i]);
        }
    }

    private final Records air = new Records(), ground = new Records(), out = new Records();

    /** Start of a tick: the sprite record lists of the previous tick were consumed by its display stage. */
    void beginTick() {
        air.n = 0;
        ground.n = 0;
    }

    /** A sprite record of the air list (big low-flying objects, drawn under the players). */
    void air(int bank, int x, int y, int word) {
        air.add(AIR, bank, x, y, word, 0);
    }

    /** A sprite record of the ground list (players, ground enemies, pick-ups, smoke, sparks). */
    void ground(int bank, int x, int y, int word) {
        ground.add(GROUND, bank, x, y, word, 0);
    }

    /** Number of draw records of the last display stage. */
    public int commandCount() {
        return out.n;
    }

    public int source(int i) {
        return out.src[i];
    }

    public int bank(int i) {
        return out.bank[i];
    }

    public int x(int i) {
        return out.x[i];
    }

    public int y(int i) {
        return out.y[i];
    }

    /** Frame word (air / ground records: kind in bits 13..15; others: the frame). */
    public int word(int i) {
        return out.word[i];
    }

    /** Decorations and particles: drawn only where the background has no priority bit. */
    public boolean behind(int i) {
        return out.flag[i] != 0;
    }

    // ---- wavy beam (level 2): one pixel per screen row

    private int waveRow, waveLen;
    private boolean waveBehind;
    private final int[] waveX = new int[256];

    /** First screen row of the wavy beam (valid when a {@link #WAVE} record is present). */
    public int waveRow() {
        return waveRow;
    }

    /** Number of rows of the wavy beam. */
    public int waveLength() {
        return waveLen;
    }

    /** World x of the beam pixel on its row {@code i}. */
    public int waveX(int i) {
        return waveX[i];
    }

    public boolean waveBehind() {
        return waveBehind;
    }

    // =============================================================================================
    // particles (explosions, debris): a pool of 24 shared by two lists

    private static final int PARTICLES = 24;
    /** Data offset of the cosine table (read here as words of the second block). */
    private static final int COSINE = Tables.offset("cosine");
    /** Data-block offset of the frame list table of the particle types (byte offset by type). */
    private static final int PARTICLE_FRAMES = Tables.offset("particle.frames");

    private static final class Particle {
        int type, x, y, vx, vy, anim, flags;
    }

    private final List<Particle> low = new ArrayList<>(), high = new ArrayList<>();

    /**
     * A particle (16.16 position and velocity, per tick), in the low list (drawn under the shots) or the high
     * list (drawn last). Nothing happens when the 24 particles are in use.
     */
    void particle(boolean lowList, int type, int x, int y, int vx, int vy, int flags) {
        if (low.size() + high.size() >= PARTICLES) return;
        Particle p = new Particle();
        p.type = type;
        p.x = x;
        p.y = y;
        p.vx = vx;
        p.vy = vy;
        p.flags = flags;
        (lowList ? low : high).add(p);
    }

    /** Particle of an enemy script or routine: own displayed position + (dx, dy), velocity v minus the last move. */
    void particle(Enemy e, int type, int dx, int dy, int vx, int vy) {
        int x = (w((e.dispX >> 16) + dx) << 16) | (e.dispX & 0xffff);
        int y = (w((e.dispY >> 16) + dy) << 16) | (e.dispY & 0xffff);
        particle((e.flags & 0x80) != 0, type, x, y, -e.moveDX + ((w(vx) << 16) >> 8), -e.moveDY + ((w(vy) << 16) >> 8),
                e.flags & 0xffff);
    }

    private int particleFrame(Particle p) {
        int list = g.tables.long0(PARTICLE_FRAMES + p.type);
        return g.tables.word0(list + 2 * p.anim);
    }

    /** Moves the particles of a list, frees the finished ones and records the others. */
    private void particles(List<Particle> list, int src) {
        for (int i = 0; i < list.size(); ) {
            Particle p = list.get(i);
            int frame = particleFrame(p);
            boolean remove = frame < 0;
            if (!remove) {
                p.x += p.vx;
                p.vx -= p.vx >> 4;
                p.y += p.vy;
                p.vy -= p.vy >> 4;
                int y = w(p.y >> 16);
                remove = w(y - g.killWindowLow) < 0 || w(y - g.killWindowHigh) >= 0;
                if (!remove) {
                    p.anim++;
                    out.add(src, BANK_PLAYER, p.x >> 16, y, frame, p.flags & 0x40);
                }
            }
            if (remove) list.remove(i);
            else i++;
        }
    }

    // =============================================================================================
    // decorations (wrecks, craters): a pool of 48, static in the world

    private static final int DECORATIONS = 48;

    private static final class Decoration {
        int frame, x, y;
        boolean behind;
    }

    private final List<Decoration> decorations = new ArrayList<>();

    /** A decoration (level sprite) at a world position; refused when the 48 are in use. */
    void decoration(int frame, int x, int y, boolean behind) {
        if (decorations.size() >= DECORATIONS) return;
        Decoration d = new Decoration();
        d.frame = w(frame);
        d.x = w(x);
        d.y = w(y);
        d.behind = behind;
        decorations.add(d);
    }

    /**
     * Decorations below the screen are freed; on level 3 past 0x364c also those above it, except three frames
     * that are kept (not drawn while out of range).
     */
    private void decorations() {
        boolean late3 = g.levelNumber == 3 && w(g.scrollY - 0x364c) >= 0;
        int low = w(g.scrollY - 0x20), top = w(low + 0x140);
        for (int i = 0; i < decorations.size(); ) {
            Decoration d = decorations.get(i);
            boolean out = w(d.y - low) < 0 || (late3 && w(d.y - top) >= 0);
            if (!out) {
                this.out.add(DECORATION, BANK_LEVEL, d.x, d.y, d.frame, d.behind ? 1 : 0);
                i++;
                continue;
            }
            boolean kept = late3 && (d.frame == 0x32 || d.frame == 0x33 || d.frame == 0x289);
            if (kept) i++;
            else decorations.remove(i);
        }
    }

    // =============================================================================================
    // smoke puffs of damaged ships and sparks of shots on armoured targets: a table of 8

    private final int[] fxState = new int[8], fxX = new int[8], fxY = new int[8], fxDX = new int[8], fxDY = new int[8];
    /** Smoke timer of each ship. */
    private final int[] smokeTimer = new int[2];

    /** Smoke emission of the ships, then the smoke and sparks move and are recorded (ground list). */
    void smokeAndSparks() {
        for (Player p : g.players) smoke(p);
        for (int i = 0; i < 8; i++) {
            int st = fxState[i];
            if (st > 0) {
                ground(BANK_PLAYER, fxX[i], fxY[i], (st & 0xffff) >>> 1);
                st++;
                fxState[i] = st;
                fxY[i] = w(fxY[i] - 1);
                if (st == 0x196) fxState[i] = 0;
            } else if (st < 0) {
                ground(BANK_PLAYER, fxX[i], fxY[i], (st & 1) != 0 ? 0x92 : 0xac);
                fxX[i] = w(fxX[i] + fxDX[i]);
                fxDX[i] >>= 1;
                fxY[i] = w(fxY[i] + fxDY[i]);
                fxDY[i] >>= 1;
                fxState[i] = w(st - 1);
                if (fxState[i] == -4) fxState[i] = 0;
            }
        }
    }

    private void smoke(Player p) {
        int k = p.pid >> 1;
        if (smokeTimer[k] != 0) {
            smokeTimer[k]--;
            return;
        }
        if (p.energy > 8 || p.energy == 0) return;
        int t = w(p.energy - 3 + (g.randomC & 7));
        smokeTimer[k] = Math.max(t, 2);
        if (g.bossBarState != 0 && g.levelNumber < 3 && w(g.scrollY - 0x2ee0) >= 0) {
            smokeTimer[k] = 100;
            return;
        }
        for (int i = 0; i < 8; i++) {
            if (fxState[i] != 0) continue;
            int r = g.randomC & 0xffff;
            fxX[i] = w(p.x - 8 + (r >>> 4));
            fxY[i] = w(p.y - 7 + (r & 3));
            fxState[i] = 0x182;
            return;
        }
    }

    /** A spark where a shot hit an armoured target (first free slot of the table). */
    void spark(int x, int y, boolean rotate) {
        for (int i = 0; i < 8; i++) {
            if (fxState[i] != 0) continue;
            int r = g.randomC & 0xffff;
            if (rotate) r = (r & 0xff00) | ((r & 0xff) >>> 2 | (r & 0xff) << 6) & 0xff;
            fxX[i] = w(x);
            fxY[i] = w(y);
            fxState[i] = -1;
            fxDX[i] = w((r & 15) - 8);
            fxDY[i] = w((r >>> 4) + 8);
            return;
        }
    }

    // =============================================================================================
    // background ring

    /**
     * The background is drawn row by row into a ring of 288 lines (18 rows of 16 lines, 24 tiles of 16 px), one
     * or two tiles per scroll step; the screen shows 256 consecutive lines of it, reading past its end into a
     * copy that is kept up to date one line per step (so lines read from the copy may be older than the ring).
     * Each line holds, per tile column, the position in the level's tile stream of the tile drawn there (the
     * stream gives the tiles of the level bottom row first, each row right to left), -1 = nothing drawn yet.
     */
    private static final int RING = 288, LINES = RING + 256;
    private final int[] ring = new int[LINES * 24];
    /**
     * Plane-0 word written over a tile line by the cloud layer (see {@link #cloudStep()}), -1 = none; it stays
     * until a tile is drawn there again (and is copied with its line).
     */
    private final int[] patch = new int[LINES * 24];
    /** Next stream position, position saved by the level scripts (map loops). */
    private int streamPos, savedPos;
    /** First line of the row being drawn, column offset of the next tile, first line shown. */
    private int rowLine, column, topLine;

    void ringInit() {
        java.util.Arrays.fill(ring, -1);
        java.util.Arrays.fill(patch, -1);
        int line = 528;
        for (int r = 0; r <= 16; r++, line -= 16) {
            for (int c = 23; c >= 0; c--) tile(line, c);
        }
        column = 23;
        rowLine = RING - 16;        // the first scroll step starts the row below it
        topLine = 0;
    }

    private void tile(int line, int col) {
        int p = streamPos++;
        for (int k = 0; k < 16; k++) {
            ring[(line + k) * 24 + col] = p;
            patch[(line + k) * 24 + col] = -1;
        }
    }

    private void copyLine(int from, int to) {
        System.arraycopy(ring, from * 24, ring, to * 24, 24);
        System.arraycopy(patch, from * 24, patch, to * 24, 24);
    }

    /** One forward scroll step; {@code s} = scrollY before the step, {@code loop} = map loop point reached. */
    void ringForward(int s, boolean loop) {
        if (loop) streamPos = savedPos;
        if ((s & 15) == 0) {
            column = 23;
            rowLine -= 16;
            if (rowLine < 0) rowLine = RING - 16;
        }
        topLine--;
        if (topLine < 0) topLine = RING - 1;
        else if (topLine < 256) copyLine(topLine, topLine + RING);
        tile(rowLine, column--);
        if ((s & 1) == 0) tile(rowLine, column--);
    }

    /** Start of a reverse scroll: tiles are then drawn left to right. */
    void ringReverseStart() {
        column = 0;
    }

    /** One reverse scroll step; {@code s} = scrollY after the step. */
    void ringReverse(int s) {
        int line = rowLine < 256 ? rowLine + RING : rowLine;    // drawn into the copy part when it has one
        tile(line, column++);
        if ((s & 1) == 0) tile(line, column++);
        int back = topLine - 32;
        if (back >= 0 && back < 256) copyLine(back + RING, back);
        if ((s & 15) == 0) {
            column = 0;
            rowLine += 16;
            if (rowLine >= RING) rowLine = 0;
        }
        topLine++;
        if (topLine >= RING) topLine = 0;
    }

    /** Native map-loop routines: the stream position is saved... */
    void saveStream() {
        savedPos = streamPos;
    }

    /** ...and restored at a map loop point or at the end of a reverse / fast scroll. */
    void restoreStream() {
        streamPos = savedPos;
    }

    /** Stream position of the tile shown at screen row {@code row} (0 = top), tile column {@code col}; -1 = none. */
    public int backgroundTile(int row, int col) {
        return ring[(topLine + row) * 24 + col];
    }

    /** Line (0..15, top first) of the tiles shown at screen row {@code row}. */
    public int backgroundLine(int row) {
        return (topLine + row) & 15;
    }

    /**
     * Bit 0 of the colours of the 16 pixels of tile column {@code col} at screen row {@code row} when the cloud
     * layer wrote over them (bit 15 = leftmost pixel), -1 when they are the tile's.
     */
    public int backgroundPatch(int row, int col) {
        return patch[(topLine + row) * 24 + col];
    }

    // =============================================================================================
    // level events of the scripts: cloud layer, particle overlay

    private boolean cloudsOn;
    private int cloudUpdates;
    /** Rows of the cloud layer; it scrolls one row per 8 updates and goes 21 rows after its last one. */
    private static final int CLOUD_ROWS = 300;

    /** Script event (sub-routine offset 0, 4, 8, 0xc, 0x10, 0x14). */
    void event(int sub) {
        switch (sub) {
            case 0x00 -> {
                cloudsOn = true;
                cloudUpdates = 0;
            }
            case 0x04 -> overlayStart(1);
            case 0x0c -> overlayStart(-1);
            case 0x08, 0x10, 0x14 -> {
                ovDrawn = 0;
                ovStop = true;
                ovSeed = 0;
                ovCount = 0;
            }
            default -> throw new IllegalStateException("event 0x" + Integer.toHexString(sub));
        }
    }

    /**
     * One tick of the cloud layer (the first one in the tick it starts): three tiles of a cloud row are drawn into
     * the 288-line cloud ring, eight updates per row; the ring moves up two lines and its two new top lines are
     * copied into the 256-line copy that follows it.
     *
     * <p>The copy of the second plane ends 8 bytes past the cloud memory, over the start of the background ring:
     * whenever the copied lines are lines 254-255 of the cloud ring (every 144 updates, from the 17th), the first
     * 64 pixels of background line 0 get, as their plane 0, the second plane of line 255 (row 18k+1, tile line
     * 15) at the bytes of its copy part: the words of cloud tiles 22 and 23, then two empty words.
     */
    void cloudStep() {
        if (!cloudsOn) return;
        cloudUpdates++;
        if (cloudUpdates > 8 * (CLOUD_ROWS + 21)) {
            cloudsOn = false;
            return;
        }
        if (cloudUpdates % 144 != 17) return;
        int row = (cloudUpdates - 17) / 144 * 18 + 1;
        patch[0] = cloudPlaneB(row, 22, 15);
        patch[1] = cloudPlaneB(row, 23, 15);
        patch[2] = 0;
        patch[3] = 0;
    }

    /** Second-plane word of a tile line of the cloud map (row 0 = first drawn; past the last row: tile 0 words). */
    private int cloudPlaneB(int row, int col, int line) {
        LevelData lv = g.level;
        int map = lv.u32(0x24), tiles = lv.u32(0x28);
        if (row >= lv.u16(map + 2)) return 0;
        int t = lv.u16(map + 8 + 2 * (row * lv.u16(map) + col));
        return lv.u16(tiles + 64 * t + 4 * line + 2);
    }

    /** The cloud layer is shown (levels 1 and 3). */
    public boolean clouds() {
        return cloudsOn;
    }

    /** Number of cloud updates since the layer started. */
    public int cloudUpdates() {
        return cloudUpdates;
    }

    // ---- particle overlay (levels 1-3): six 128x128 frames of 2-bit dots, drawn by XOR

    private int ovMode, ovShown, ovDrawn, ovCount, ovSeed;
    private boolean ovStop;
    private final byte[][] ovFrames = new byte[6][0x1000];

    private void overlayStart(int mode) {
        ovMode = mode;
        ovDrawn = 0;
        ovShown = 0;
        ovStop = false;
        ovSeed = 0;
        ovCount = 0;
    }

    /** One tick of the overlay: frames advance, then up to 8 / 16 dots are toggled into the frame drawn. */
    void overlayStep() {
        if (ovMode == 0) return;
        ovShown = ovShown == 5 ? 0 : ovShown + 1;
        ovDrawn = ovDrawn == 5 ? 0 : ovDrawn + 1;
        byte[] f = ovFrames[ovDrawn];
        if (ovMode < 0) {
            int limit = g.levelNumber == 2 ? 100 : 200;
            if (ovCount == limit) {
                overlayEnd();
                return;
            }
            ovCount++;
            int seed = ror1(ovSeed + 0x310f);
            ovSeed = seed;
            boolean l2 = g.levelNumber == 2;
            for (int k = ovCount < 8 ? ovCount - 1 : 7; k >= 0; k--) {
                int r = seed;
                seed = ror1(seed + 0x310f);
                int size = ((r & 3) + 6) * 2;
                int off = w((k * size) >> 1);
                int row = ((r + off + k) << 4) & 0xffff;
                int x = (r >>> 8) - off + k;
                if (size < 13) {
                    if (!l2) {
                        dot(f, row, x, false, true);
                        dot(f, row + 0x10, x - 1, true, true);
                    } else {
                        dot(f, row, x, true, false);
                        dot(f, row + 0x10, x - 1, true, true);
                    }
                } else {
                    if (!l2) dot(f, row, x, false, true);
                    dot(f, row + 0x10, x - 1, false, true);
                    dot(f, row + 0x20, x - 2, true, false);
                    dot(f, row + 0x30, x - 3, true, false);
                    dot(f, row + 0x40, x - 4, true, true);
                }
            }
        } else {
            if (ovCount == 200) {
                overlayEnd();
                return;
            }
            ovCount++;
            int seed = ror1(ovSeed + 0xa349);
            ovSeed = seed;
            for (int k = ovCount < 16 ? ovCount - 1 : 15; k >= 0; k--) {
                int r = seed;
                seed = ror1(seed + 0xa349);
                int size = (r & 7) + 6;
                int off = k * size;
                int x = (r >>> 8) + off - k;
                int row = ((r + ((off & 0xffff) >>> 1) + k + k) << 3) & 0xffff;
                if (size >= 9) {
                    row += 0x10;
                    x += 1;
                    dot(f, row, x, true, false);
                }
                dot(f, row + 0x10, x + 1, false, true);
            }
        }
    }

    private static int ror1(int v) {
        v &= 0xffff;
        return ((v >>> 1) | (v << 15)) & 0xffff;
    }

    /** Toggles one dot: line (row & 0x7f0) / 16 of the frame, x 0..127 (bit 6 = right half). */
    private static void dot(byte[] f, int row, int x, boolean a, boolean b) {
        int at = (row & 0x7f0) + ((x & 0x3f) >> 3) + ((x & 0x40) << 5);
        int bit = 1 << (~x & 7);
        if (a) f[at] ^= (byte) bit;
        if (b) f[at + 8] ^= (byte) bit;
    }

    /** End of the drawing phase: the overlay goes only after a stop request (which replays and so clears it). */
    private void overlayEnd() {
        if (ovStop) ovMode = 0;
    }

    /** The particle overlay is shown. */
    public boolean overlay() {
        return ovMode != 0;
    }

    /**
     * Value 0..3 of the overlay at a playfield pixel: four 64-pixel columns, each showing one half of the
     * current 128-line frame, repeated below line 127.
     */
    public int overlayPixel(int x, int row) {
        int line = row < 127 ? row : row - 127;
        if (line >= 128) return 0;
        int k = x >> 6, px = x & 63;
        int at = ((k & 1) != 0 ? 0x800 : 0) + line * 16 + (px >> 3);
        byte[] f = ovFrames[ovShown];
        int bit = 7 - (px & 7);
        return ((f[at] >> bit) & 1) | (((f[at + 8] >> bit) & 1) << 1);
    }

    // =============================================================================================
    // join message

    /** "Press fire" message timer: +300 per join, cleared by the start of a game, -1 per tick (not while paused). */
    int joinTimer;

    // =============================================================================================
    // display stage

    /**
     * Display stage of a tick: decorations freed and recorded, the air records, particles moved, player shots,
     * wavy beam, ground records, join message.
     */
    void stage() {
        out.n = 0;
        decorations();
        out.addAll(air);
        particles(low, PARTICLE_LOW);
        for (Shots.Shot s = g.shots.head; s != null; s = s.next) {
            if (s.xL != Shots.GONE) {
                if (s.frameL == 0x85) continue;
                out.add(SHOT, BANK_PLAYER, s.xL, s.y, s.frameL, 0);
            }
            if (s.xR != Shots.GONE) out.add(SHOT, BANK_PLAYER, s.xR, s.y, s.frameR, 0);
        }
        wave();
        out.addAll(ground);
        particles(high, PARTICLE_HIGH);
        if (g.paused) {                         // the pause plate (the join message waits)
            out.add(PLATE, BANK_LEVEL, (g.scrollX >> 1) + 0xce, g.scrollY + 0x13, g.level.s16(0x30), 0);
        } else if (joinTimer != 0) {
            joinTimer = w(joinTimer - 1);
            if (joinTimer != 0 && (joinTimer & 15) >= 5) {
                int x = (g.scrollX >> 1) + 0x38, y = g.scrollY + 0x13;
                int f = g.level.s16(0x34);
                out.add(PLATE, BANK_LEVEL, x, y, f, 0);
                out.add(PLATE, BANK_LEVEL, x, y, f + g.credits + 1, 0);
            }
        }
    }

    /** The wavy beam of level 2 (one pixel per row along a sine), before its phase advances. */
    private void wave() {
        Enemy b = g.beamObject;
        if (b == null) return;
        int coarse = g.coarseX();
        int d0 = w(b.dispXi() - 0x17 - coarse);
        if (d0 < -16) return;
        int row = w(0xff - w(b.dispYi() - 0x21 - g.scrollY));
        int n = w(0x21 + row);
        if (n >= 0x100) n = 0xff;
        n = w(n - row);
        if (n < 0) return;
        int fx = (d0 << 16) | 0x8000;
        int ph = b.word(0x5a) & 0xffff;
        int d5 = g.tables.cos(ph) >> 5;
        int d4 = 0x2000;
        for (int i = 0; i <= n; i++) {
            d4 = (d4 + d5) & 0xffff;
            fx += g.tables.word1(COSINE + ((d4 >>> 5) << 1)) << 3;
            waveX[i] = w(w(fx >> 16) + coarse);
        }
        waveLen = n + 1;
        waveRow = row;
        waveBehind = (b.flags & 0x80) != 0;
        out.add(WAVE, BANK_LEVEL, 0, row, 0, waveBehind ? 1 : 0);
    }
}
