package fr.eloane.banshee.engine;

import static fr.eloane.banshee.engine.Enemies.CONTINUE;
import static fr.eloane.banshee.engine.Enemies.KILL;
import static fr.eloane.banshee.engine.Enemies.YIELD;
import static fr.eloane.banshee.engine.Fixed.w;

/**
 * Script special routines 0..63: bullet patterns, turrets, falling fragments, the swinging chain of level 1,
 * the two-armed boss of levels 2 and 4, and a few one-line helpers. Each reads its own operands from the
 * script of the current object and returns CONTINUE / YIELD / KILL like an opcode; "loop" means the routine
 * runs again on the next tick.
 *
 * <p>Script variables are addressed by their field numbers ({@code 0x4a}..), globals by their numbers
 * ({@link Game#global}), like the scripts do.
 */
final class NativesLow {

    // ---------------------------------------------------------------------------------------------
    // tables (velocities in 1/256 px per tick, offsets in pixels), read from the game executable at load time
    // (places in exe-tables.properties); the fans and the angle steps are constants of their routines

    /** #2: per direction {vx, vy, dx, dy} of a turret shot. */
    private final int[][] TURRET_DIR;
    /** #6: bullet velocities {vx, vy} of the four-gun boss, by gun frame. */
    private final int[][] BOSS_GUN_VEL;
    /** #9, #10, #11: five-shot fans. */
    private static final int[][] FAN_LEFT = {{391, -946}, {0, -1024}, {-391, -946}, {-724, -724}, {-946, -391}};
    private static final int[][] FAN_RIGHT = {{-391, -946}, {0, -1024}, {391, -946}, {724, -724}, {946, -391}};
    private static final int[][] FAN_DOWN = {{724, -724}, {391, -946}, {0, -1024}, {-391, -946}, {-724, -724}};
    /** #12: velocity chosen by the low 4 bits of the spawn y. */
    private final int[][] Y_VEL;
    /** #14: {frame delay for the caller, parameter handed to the child}. */
    private final int[][] PUFF;
    /** #22: {vx, vy, type offset, fall time} of the 12 fragments. */
    private final int[][] BURST12;
    /** #23: {vx, vy, type offset, child parameter} of the 16 fragments. */
    private final int[][] BURST16;
    /** #27: as {@link #TURRET_DIR} for the level-3 turret. */
    private final int[][] TURRET_DIR_B;
    /** #29: {vx, vy, dx, dy} by direction (7 frames per direction). */
    private final int[][] DIR7;
    /** #51: joint offsets {dx, dy} of an arm segment, by (angle + 0x22) / 4. */
    private final int[][] ARM;
    /** #53: {vx, vy, dx, dy} for the frames left / straight / right. */
    private final int[][] T3;
    /** #55: {vx, vy, dx, dy} by facing (16 directions; entry 14 is not symmetric, as in the game). */
    private final int[][] FACING;
    /** #56: thrust {tx, ty} by facing frame. */
    private final int[][] THRUST;
    /** #57: shot pattern {vx, vy} (x8 when fired); ends with a terminator entry. */
    private final int[][] PATTERN;
    /** #59: {vx, vy, dx, dy}. */
    private final int[][] DIRF;
    /** #60: {frame A, frame B, bomb x offset (0 = none)} of the last 4 ticks of a drop. */
    private final int[][] DROP;
    /** #63: {vx, vy} of the shot sequence. */
    private final int[][] SEQ;

    /**
     * #20/#21: the values the game leaves in the spawn velocity to name the player an attacker goes for. They
     * are copied into every later object like any spawn velocity (and may become a velocity there), so the
     * exact numbers are kept.
     */
    static final int PLAYER1_REF = 0x000725e2, PLAYER2_REF = 0x00072674;

    // globals used as shared state between the routines (numbers as used by the scripts)
    private static final int G_SPAWN_SIGNAL = 0x3ee;
    private static final int G_SLIDE_VX = 0x3e6, G_TURRET_L_COUNT = 0x3e8, G_TURRET_R_COUNT = 0x3ea;
    private static final int G_ATTACKERS = 0x3ec, G_TURRET_L_STATE = 0x3f0, G_TURRET_R_STATE = 0x3f2;
    private static final int G_CHAIN_X = 0x3f4, G_BOSS_MODE = 0x3f4;
    private static final int G_AMP_X = 0x434, G_AMP_Y = 0x436, G_OFS_X_TARGET = 0x438, G_OFS_Y_TARGET = 0x43a;
    private static final int G_OFS_X = 0x43c, G_OFS_Y = 0x43e, G_SUBPART_X = 0x440, G_SUBPART_Y = 0x442;
    /** Arm list of the two-armed boss: 6-byte entries (x, y, frame) from this global number on. */
    private static final int G_ARM_LIST = 0x404;
    /** x history ring of the chain (8 words). */
    private static final int G_CHAIN_HISTORY = 0x44c;

    final Enemies en;
    final Game g;

    /** Chain list of #37 (entries: frame, x, y 16.16); kept between ticks, never cleared. */
    private final int[] chainFrame = new int[256], chainX = new int[256], chainY = new int[256];
    /** Follower cursors (entry indexes) of #41 and #42. */
    private int chainEven, chainOdd;
    /** #47: the value the twin turrets compare with player 2's x (left by the previous computation). */
    private int turretLatch;
    // joint position while #51 builds the arm list
    private int jointX, jointY, armWrite;

    NativesLow(Enemies en) {
        this.en = en;
        this.g = en.g;
        Tables t = g.tables;
        TURRET_DIR = t.rows("turret.directions", 4);
        BOSS_GUN_VEL = t.rows("boss.gun.velocities", 2);
        Y_VEL = t.rows("y.velocities", 2);
        PUFF = t.rows("puff", 2);
        BURST12 = t.rows("burst12", 4);
        BURST16 = t.rows("burst16", 4);
        TURRET_DIR_B = t.rows("turret.directions.b", 4);
        DIR7 = t.rows("directions7", 4);
        ARM = t.rows("arm.joints", 2);
        T3 = t.rows("aiming.turret", 4);
        FACING = t.rows("facing", 4);
        THRUST = t.rows("thrust", 2);
        PATTERN = t.rows("shot.pattern", 2);
        DIRF = t.rows("directions.f", 4);
        DROP = t.rows("bomber.drop", 3);
        SEQ = t.rows("shot.sequence", 2);
    }

    int run(int n, int at) {
        Enemy e = en.cur;
        return switch (n) {
            case 0 -> {                                         // debug colour (no game effect)
                en.val();
                yield CONTINUE;
            }
            case 1 -> {
                f(0x4a, (f(0x50) - f(0x4a)) & 0x1c);
                yield CONTINUE;
            }
            case 2 -> turretShot(e, true);
            case 3 -> {
                e.vx = e.spawnVX;
                e.vy = e.spawnVY;
                yield CONTINUE;
            }
            case 4 -> randomHorizontalLaunch(e);
            case 5 -> waitPlayerBelow(e);
            case 6 -> fourGunBoss(e);
            case 7 -> {
                int v = g.global(G_SLIDE_VX);
                if (v == -0x8000) yield CONTINUE;
                e.vx = (e.vx & 0xffff0000) | (v & 0xffff);
                e.x += w(e.vx) << 8;
                yield loop(at);
            }
            case 8 -> decelerateAndPark(e, at);
            case 9 -> fan(e, FAN_LEFT);
            case 10 -> fan(e, FAN_RIGHT);
            case 11 -> fan(e, FAN_DOWN);
            case 12 -> {
                int[] t = Y_VEL[e.yi() & 15];
                e.vx = t[0];
                e.vy = t[1];
                yield CONTINUE;
            }
            case 13 -> {
                int px = w(e.xi() + 2), py = w(e.yi() - 0x14);
                setV(-1086, -1086);
                spawn(px, py, 0xb8, 0x4003);
                setV(1086, -1086);
                spawn(px, py, 0xb8, 0x4003);
                setV(0, -1536);
                spawn(px, py, 0xb8, 0x4003);
                yield CONTINUE;
            }
            case 14 -> puff(e);
            case 15 -> {
                e.animTimer = 0;
                int r = g.randomC;
                int d = ((0x1eaa + r) & 0xffff) >>> 2;
                e.vy = w(d - r);
                e.vx = 0;
                yield CONTINUE;
            }
            case 16 -> {
                int px = w(e.xi() + en.val());
                int type = w(en.val() << 2);
                setV(0, -1024);
                spawn(px, e.yi(), type, 0x4003);
                yield CONTINUE;
            }
            case 17 -> aimSelect(e, true);
            case 18 -> aimSelect(e, false);
            case 19 -> fireByPose(e);
            case 20 -> attacker(e);
            case 21 -> {
                if (e.spawnVX == PLAYER1_REF) e.target = g.players[0];
                else if (e.spawnVX == PLAYER2_REF) e.target = g.players[1];
                yield CONTINUE;
            }
            case 22 -> burst12(e);
            case 23 -> burst16(e);
            case 24 -> bossCounterGate();
            case 25 -> wanderCircle(e, at);
            case 26 -> randomChanceSpawn(e);
            case 27 -> turretShot(e, false);
            case 28 -> {
                int d = w(f(0x50) - f(0x4a));
                if (d < 0) d += 0x38;
                f(0x4a, d);
                yield CONTINUE;
            }
            case 29 -> turretDir7(e);
            case 30 -> turret3(e, at, 9, 7, 11, 0x28, 0x35, 0x2a);
            case 31 -> turret3(e, at, 3, 1, 5, 0x1d, 0x27, 0x16);
            case 32 -> {
                e.vy += 0x80;
                yield CONTINUE;
            }
            case 33 -> {
                g.spriteBossOwner = e;
                g.spriteBossBlock = 3;
                g.spriteSplitLine = -1;
                g.borderSprites = Game.BORDER_SPRITES_BAND;
                g.spriteBossResets++;
                yield CONTINUE;
            }
            case 34 -> {
                g.spriteBossBlock = 0;
                g.spriteSplitLine = -1;
                g.borderSprites = Game.BORDER_SPRITES_OFF;
                yield CONTINUE;
            }
            case 35 -> {
                g.spriteBossOwner = e;
                g.spriteBossBlock = 3;
                g.spriteSplitLine = -1;
                g.borderSprites = Game.BORDER_SPRITES_SIDES;
                yield CONTINUE;
            }
            case 36 -> {
                g.borderSprites = Game.BORDER_SPRITES_BAND;
                yield CONTINUE;
            }
            case 37 -> chainController(e, at);
            case 38 -> {
                int x = e.xi(), y = e.yi();
                setV(0x3a4, -0x224);
                spawn(x + 15, y + 6, 0, 0x4003);
                setV(0, -0x400);
                spawn(x, y + 2, 0, 0x4003);
                setV(-0x3a4, -0x224);
                spawn(x - 15, y + 6, 0, 0x4003);
                yield CONTINUE;
            }
            case 39 -> {
                setV(0x3a4, w((g.randomB & 0x1f) + 0xfcac));
                spawn(e.xi() + 12, e.yi(), 0, 0x4003);
                yield CONTINUE;
            }
            case 40 -> {
                int x = e.xi(), y = e.yi();
                setV(0x244, -0x2e4);
                param52(spawn(x + 17, y + 1, 0x24, 0x4003), 40);
                setV(0x109, -0x3dd);
                param52(spawn(x + 4, y, 0x24, 0x4003), 40);
                setV(-0x109, -0x3dd);
                param52(spawn(x - 4, y, 0x24, 0x4003), 40);
                setV(-0x244, -0x2e4);
                param52(spawn(x - 17, y + 1, 0x24, 0x4003), 40);
                yield CONTINUE;
            }
            case 41 -> chainFollow(e, at, chainEven, true);
            case 42 -> chainFollow(e, at, chainOdd + 1, false);
            case 43 -> {
                int dir = f(0x4a);
                if (dir != 0) {
                    int s = (f(0x4e) & 0xffff) >>> 1;
                    f(0x10, dir < 0 ? f(0x10) - s : f(0x10) + s);
                    f(0x4e, f(0x4e) - 1);
                    if (f(0x4e) < 0) f(0x4a, 0);
                }
                f(0x14, f(0x14) + 1);
                yield YIELD;
            }
            case 44 -> {
                f(0x50, 1);
                yield CONTINUE;
            }
            case 45 -> {
                int r = g.randomB;
                int v = w((r & 0x3ff) - 0x200);
                int x = e.xi();
                if (lt16(x, 0xae) && v < 0) v = w(-v);
                else if (!lt16(x, 0xd2) && v >= 0) v = w(-v);
                e.vx = v;
                e.vy = w(((r >>> 8) & 0xff) + 1000);
                f(0x10, x + (v >> 5));
                yield CONTINUE;
            }
            case 46 -> {
                if (g.secretMode == 0) e.flags |= 7;
                yield CONTINUE;
            }
            case 47 -> twinTurrets(e, at);
            case 48 -> projectile(e, at);
            case 49 -> {
                e.animTimer = 10000;
                f(0x4a, f(0x4a) + 1);
                f(0x4e, f(0x4e) + 1);
                if ((f(0x4e) & 0xf) == 0) f(0x4a, f(0x4a) - 0x10);
                e.x += e.vx << 8;
                int v = e.vy;
                e.vy = v - 0x30;
                e.y += v << 8;
                f(0x52, f(0x52) - 1);
                yield f(0x52) != 0 ? loop(at) : YIELD;
            }
            case 50 -> {
                int bx = w(e.xi() - 5), by = w(e.yi() - 5);
                setV(0, -0x600);
                param52(spawn(bx, by - 9, 0x24, 0x4003), 40);
                setV(-0x49e, -0x410);
                param52(spawn(bx - 26, by, 0x24, 0x4003), 40);
                setV(0x49e, -0x410);
                param52(spawn(bx + 26, by, 0x24, 0x4003), 40);
                yield CONTINUE;
            }
            case 51 -> armsBoss(e, at);
            case 52 -> armFollow(e, at);
            case 53 -> aimingTurretBurst(e, at);
            case 54 -> {
                f(0x50, (f(0x4c) - f(0x50)) & 0x1e);
                yield CONTINUE;
            }
            case 55 -> {
                e.flags &= ~0x40;
                int[] t = FACING[(f(0x4c) - 0xb0) >> 1];
                setV((e.vx >> 1) + t[0], (e.vy >> 1) + t[1]);
                spawn(e.xi() + t[2] + (w(e.vx) >> 8), e.yi() + t[3], 0x2c, 0x4003);
                f(0x52, f(0x52) + 2);
                e.animTimer = 1;
                yield CONTINUE;
            }
            case 56 -> steeringGunship(e, at);
            case 57 -> patternShooter(e, at);
            case 58 -> {
                int t = en.word();
                Player p = e.target;
                int dy = w(e.yi() - p.y);
                if (dy >= 0 && !lt16(w(dy + dy), abs16(e.xi() - p.x))) {
                    en.pc = en.target(t);
                    yield CONTINUE;
                }
                yield YIELD;
            }
            case 59 -> {
                int[] t = DIRF[en.val()];
                int[] v = jitter(t[0], t[1]);
                setV(v[0], v[1]);
                spawn(e.xi() + t[2], e.yi() + t[3], 0xf4, 0x4000);
                yield CONTINUE;
            }
            case 60 -> bomber(e, at);
            case 61 -> thrustAlongFacing(e, at);
            case 62 -> {
                int stop = g.scrollY + 0x80;
                if (g.levelNumber != 1) stop += 0x80;
                g.mapLoopPoint = w(stop);
                g.display.saveStream();
                yield CONTINUE;
            }
            case 63 -> {
                int[] t = SEQ[f(0x4c)];
                setV(t[0], t[1]);
                spawn(e.xi(), e.yi() - 10, 0xf4, 0x4000);
                f(0x4c, f(0x4c) + 1);
                yield CONTINUE;
            }
            default -> throw new IllegalArgumentException("script routine " + n);
        };
    }

    // =============================================================================================
    // shared helpers

    /** Own field by number. */
    private int f(int off) {
        return en.cur.word(off);
    }

    private void f(int off, int v) {
        en.cur.setWord(off, v);
    }

    /** High (signed) byte / low byte of a field word. */
    private int hiByte(int off) {
        return (byte) (f(off) >> 8);
    }

    private int loByte(int off) {
        return f(off) & 0xff;
    }

    private void setLoByte(int off, int b) {
        f(off, (f(off) & 0xff00) | (b & 0xff));
    }

    /** Runs again next tick. */
    private int loop(int at) {
        en.pc = at;
        return YIELD;
    }

    /** Velocity handed to the next created objects (kept until changed). */
    void setV(int vx, int vy) {
        g.nextSpawnVX = vx;
        g.nextSpawnVY = vy;
    }

    Enemy spawn(int x, int y, int typeOffset, int spawnFlags) {
        return en.create(w(x), w(y), typeOffset, spawnFlags, 0);
    }

    /** Parameter word of a just-created child (nothing when the pool was empty). */
    private static void param52(Enemy c, int v) {
        if (c != null) c.setWord(0x52, v);
    }

    /** a &lt; b as the sign of the wrapped word difference. */
    static boolean lt16(int a, int b) {
        return w(a - b) < 0;
    }

    static boolean lt8(int a, int b) {
        return (byte) (a - b) < 0;
    }

    static int abs16(int v) {
        v = w(v);
        return v < 0 ? w(-v) : v;
    }

    /** Rotates the low byte right, high byte untouched. */
    static int ror8(int v, int n) {
        int b = v & 0xff;
        n &= 7;
        b = ((b >>> n) | (b << (8 - n))) & 0xff;
        return (v & ~0xff) | b;
    }

    /** Random spread of a velocity from randomC (randomC unchanged). */
    int[] jitter(int vx, int vy) {
        int r = g.randomC & 0xffff;
        vx = w(vx + r);
        r = ror8(r, 4);
        vy = w(vy + r);
        return new int[]{vx, vy};
    }

    /** 16-way direction 0..16 of a vector (callers mask it). */
    static int dir16(int d0, int d1) {
        d0 = w(d0);
        d1 = w(d1);
        int dir = 0;
        if (d0 <= 0) {
            dir = 4;
            d0 = w(-d0);
            d1 = w(-d1);
        }
        if (d1 < 0) {
            dir += 2;
            d1 = w(-d1);
            int t = d0;
            d0 = d1;
            d1 = t;
        }
        dir *= 2;
        if (lt16(d1, 16)) d1 = 16;
        if (lt16(d0, 16)) d0 = 16;
        int q = Integer.divideUnsigned((d1 & 0xffff) << 4, d0 & 0xffff) & 0xffff;
        if (q < 0x50) {
            dir++;
            if (q < 0x17) {
                dir++;
                if (q < 0x0a) {
                    dir++;
                    if (q < 3) dir++;
                }
            }
        }
        return dir;
    }

    /** Leaves the playfield (16 px margin rule): {@code p} = position minus scroll. */
    static boolean offScreen16(int p) {
        p = w(p);
        return p + 6 <= 0 || w(w(p + 6) - 0x10c) >= 0;
    }

    private Player activePlayer() {
        return (g.gameMode & 0x40) != 0 ? g.players[1] : g.players[0];
    }

    // =============================================================================================
    // bullets and turrets

    /** #2 / #27: turret shot by direction. */
    private int turretShot(Enemy e, boolean first) {
        int[] t;
        int type;
        if (first) {
            e.flags &= ~0x40;
            int base = en.val();
            t = TURRET_DIR[w((f(0x50) - base) << 2) >> 4];
            setV(t[0], t[1]);
            type = en.val();
        } else {
            t = TURRET_DIR_B[w(f(0x50) - 0x1f0) >> 2];
            setV(t[0], t[1]);
            type = 0x1a8;
        }
        int px = w(e.xi() + t[2]), py = w(e.yi() + t[3]);
        px = w(px + (w(e.vx) >> 8));
        spawn(px, py, type, 0x4003);
        f(0x52, f(0x52) + (first ? 2 : 1));
        e.animTimer = 1;
        return YIELD;
    }

    /** #4. */
    private int randomHorizontalLaunch(Enemy e) {
        g.randomC = w((g.randomC & 0xff00) | ((g.randomC + 0x2a) & 0xff));
        int r = w(g.randomC - 0x80);
        int s = w((g.difficulty >> 1) + 0xc0);
        e.vx = (r * s) >> 6;
        e.vy = -1280;
        e.x += e.vx << 8;
        return CONTINUE;
    }

    /** #5: a player within 50 px horizontally and not above → next op, else jump. */
    private int waitPlayerBelow(Enemy e) {
        int t = en.word();
        boolean found = false;
        if ((g.gameMode & 0x80) != 0) found = belowInColumn(e, g.players[0]);
        if (!found && (g.gameMode & 0x40) != 0) found = belowInColumn(e, g.players[1]);
        if (!found) en.pc = en.target(t);
        e.animTimer = 1;
        return YIELD;
    }

    private static boolean belowInColumn(Enemy e, Player p) {
        int d = w(w(e.dispXi() - p.x) + 0x32);
        return d >= 0 && d <= 0x64 && w(e.dispYi() - p.y) >= 0;
    }

    /** #9..#11. */
    private int fan(Enemy e, int[][] v) {
        for (int[] t : v) {
            setV(t[0], t[1]);
            spawn(e.xi(), e.yi(), 0xb8, 0x4003);
        }
        return CONTINUE;
    }

    /** #14. */
    private int puff(Enemy e) {
        int type = w(en.val() << 2);
        int px = e.xi();
        int py = w(e.yi() - 1 + (g.randomC & 3));
        px = w(px + en.val());
        f(0x52, f(0x52) - 1);
        int[] t = PUFF[w(f(0x52) << 2) >> 2];
        f(0x54, t[0]);
        g.setGlobal(0x3fc, t[1]);                   // high word of the next spawn vx only
        spawn(px, py, type, 0xc001);
        return CONTINUE;
    }

    /** #17 / #18. */
    private int aimSelect(Enemy e, boolean right) {
        int pose = right ? 0xa4 : 0xa7;
        int dy = w(e.yi() - e.target.y);
        if (dy > 0) {
            int dx = right ? w(e.xi() - e.target.x) : w(e.target.x - e.xi());
            if (dx <= 0 || w(dy - w(dx + dx)) >= 0) pose = right ? 0xad : 0xaa;
        }
        f(0x4a, pose);
        e.animTimer = 20;
        return YIELD;
    }

    /** #19. */
    private int fireByPose(Enemy e) {
        f(0x4a, f(0x4a) + 1);
        e.animTimer = 1;
        int pose = f(0x4a);
        if (pose > 0xa8) {
            int px = w(e.xi() + 3);
            if (pose == 0xab) px = w(px - 7);
            spawn(px, e.yi() - 0xe, 0x178, 0x4003);
        } else if (pose == 0xa8) {
            spawn(e.xi() - 0xe, e.yi() - 7, 0x17c, 0x4003);
        } else {
            spawn(e.xi() + 0xe, e.yi() - 7, 0x180, 0x4003);
        }
        return YIELD;
    }

    /** #20: one attacker at a time (two at most in two-player games), alternating players. */
    private int attacker(Enemy e) {
        int t = en.word();
        f(0x58, ((g.randomC & 0xffff) >>> 2) + 0x32);
        int count = g.global(G_ATTACKERS) & 0x7fff;
        Player p = null;
        if (g.gameMode == 0xc0) {
            if (w(count - 2) < 0) {
                g.setGlobal(G_ATTACKERS, g.global(G_ATTACKERS) ^ 0x8000);
                p = g.global(G_ATTACKERS) < 0 ? g.players[0] : g.players[1];
            }
        } else if (count == 0) {
            p = (g.gameMode & 0x80) != 0 ? g.players[0] : g.players[1];
        }
        if (p != null) {
            g.nextSpawnVX = p == g.players[0] ? PLAYER1_REF : PLAYER2_REF;
            int py = w(g.scrollY + 0x110);
            g.setGlobal(G_ATTACKERS, g.global(G_ATTACKERS) + 5);
            spawn(p.x, py, 0x200, 0x008c);
        }
        en.pc = en.target(t);
        return CONTINUE;
    }

    /** #22: 12 fragments, each placed from the previous one (offsets accumulate). */
    private int burst12(Enemy e) {
        Enemy from = e;
        for (int[] t : BURST12) {
            int px = 0, py = 0;
            if (from != null) {
                px = w(from.xi() + (w(t[0]) >> 6));
                py = w(w(from.yi() - 5) + (w(t[1]) >> 5));
            }
            int r = g.randomC & 0xffff;
            int vx = w(t[0] + r);
            r ^= 0x48;
            int vy = w(t[1] + r);
            g.randomC = w(ror8(r, 3));
            if (from == null) continue;
            setV(vx, vy);
            from = spawn(px, py, t[2], 0x403c);
            param52(from, t[3]);
        }
        return CONTINUE;
    }

    /** #23: 16 fragments at the same place. */
    private int burst16(Enemy e) {
        Enemy from = e;
        for (int[] t : BURST16) {
            g.randomC = w(ror8((g.randomC & 0xffff) ^ 0x48, 3));
            if (from == null) continue;
            setV(t[0], t[1]);
            from = spawn(from.xi(), from.yi(), t[2], 0x4003);
            param52(from, t[3]);
        }
        return CONTINUE;
    }

    /** #24. */
    private int bossCounterGate() {
        int t = en.word();
        int c = g.bossEnergy;
        if (c < 0) return KILL;
        int d = w(0x3d - c);
        if (d <= 1) {
            g.setGlobal(G_TURRET_L_COUNT, -1);
            return CONTINUE;
        }
        en.pc = en.target(t);
        f(0x4a, d);
        return CONTINUE;
    }

    /** #25: 2 px per tick along a heading that slowly turns (cos table read at any byte offset). */
    private int wanderCircle(Enemy e, int at) {
        f(0x4c, f(0x4c) - 1);
        if (f(0x4c) == 0) return YIELD;
        int h = f(0x4e);
        if ((g.randomA & 0xfff) > 0xfe0) f(0x50, -f(0x50));
        f(0x4e, f(0x4e) + f(0x50));
        h &= 0x7ff;
        e.x += g.tables.cosWordAt((h + 0x200) & 0x7ff) << 5;
        e.y += g.tables.cosWordAt(h) << 5;
        f(0x4a, ((h >>> 7) & 7) + 1);
        e.moveTimer = 12;
        return loop(at);
    }

    /** #26. */
    private int randomChanceSpawn(Enemy e) {
        int c = en.val();
        c = w(c - 0x40 + ((g.randomC & 0xffff) >>> 1));
        if (w(c - g.difficulty) >= 0) {
            en.skipVal();
            en.skipVal();
            return CONTINUE;
        }
        int type = en.val();
        int sf = en.val();
        spawn(e.xi(), e.yi(), type, sf);
        return CONTINUE;
    }

    /** #29. */
    private int turretDir7(Enemy e) {
        int k = (w(f(0x50) - 0x1b8) & 0xffff) / 7;
        int[] t = DIR7[k];
        int[] v = jitter(t[0], t[1]);
        setV(v[0], v[1]);
        int px = w(e.xi() + t[2]), py = w(e.yi() + t[3]);
        px = w(px + (w(e.vx) >> 8));
        spawn(px, py, 0, 0x4003);
        f(0x52, f(0x52) + 1);
        e.animTimer = 1;
        return YIELD;
    }

    /** #30 / #31: three-pose turret. {@code typeBase}: shot type offset = pose * 2 + typeBase. */
    private int turret3(Enemy e, int at, int centre, int left, int right, int aimT, int retargetT, int typeBase) {
        int old = f(0x4a);
        int t = w(old - 1);
        f(0x4a, t);
        if (old > 1) {
            if (t >= 5) {
                int ey = e.yi(), py = e.target.y;
                int dy = w(ey - py);
                if (!(ey > py)) dy = w(-dy);
                int dx = w(w(e.target.x - e.xi()) * 2);
                int pose = centre;
                if (dx >= 0) {
                    if (lt16(dy, dx) && f(0x4c) != left) pose = right;
                } else {
                    dx = w(-dx);
                    if (lt16(dy, dx) && f(0x4c) != right) pose = left;
                }
                if (pose != f(0x4c)) {
                    f(0x4a, aimT);
                    f(0x4c, pose);
                }
            } else if (!(e.yi() > e.target.y)) {
                f(0x4a, retargetT);
                e.target = en.nearest(e);
            }
        } else if (t == 0) {
            int pose = f(0x4c);
            int dx, dy;
            if (pose == left) {
                dx = -2;
                dy = 0;
            } else if (pose == centre) {
                dx = 0;
                dy = -2;
            } else if (pose == right) {
                dx = 2;
                dy = 0;
            } else {
                throw new IllegalStateException("three-pose turret: pose " + pose);
            }
            f(0x4c, pose + 1);
            spawn(e.xi() + dx, e.yi() + dy, w(pose * 2 + typeBase), 0x4003);
        } else {
            f(0x4c, f(0x4c) - 1);
            f(0x4a, aimT);
        }
        return loop(at);
    }

    /** #48: generic bullet mover (speed scaled by the menu difficulty); removed off screen. */
    private int projectile(Enemy e, int at) {
        int vxw = w(e.vx), vyw = w(e.vy);
        int dx, dy;
        if (g.difficultyOption == 0) {
            dx = vxw << 8;
            dy = vyw << 8;
        } else if (g.difficultyOption > 0) {
            dx = (vxw << 6) * 4 - (vxw << 6);
            dy = (vyw << 6) * 4 - (vyw << 6);
        } else {
            dx = (vxw << 6) * 4 + (vxw << 6);
            dy = (vyw << 6) * 4 + (vyw << 6);
        }
        e.x += dx;
        if (offScreen16(e.xi() - ((g.scrollX & 0xffff) >>> 1))) return KILL;
        e.y += dy;
        if (offScreen16(e.yi() - g.scrollY)) return KILL;
        if (f(0x4e) != 0) {
            f(0x54, f(0x54) + 1);
            f(0x50, f(0x4e) + (((f(0x54) & 0xffff) >>> 1) & 3));
        }
        return loop(at);
    }

    /** #53. */
    private int aimingTurretBurst(Enemy e, int at) {
        f(0x4e, f(0x4e) - 1);
        if (f(0x4e) >= 0) {
            if ((f(0x4e) & 1) != 0) {
                int[] t = T3[f(0x4c) - 0xe4];
                int[] v = jitter(t[0], t[1]);
                setV(v[0], v[1]);
                spawn(w(e.xi() + t[2] + (w(e.vx) >> 8)), w(e.yi() + t[3]), 0x2c, 0x4000);
                f(0x4c, f(0x4c) + 3);
            } else {
                f(0x4c, f(0x4c) - 3);
            }
        } else if (lt16(f(0x4e), -8)) {
            boolean facing = false;
            if (g.gameMode != 0) {
                Player p;
                if (g.gameMode == 0xc0) p = lt16(g.players[0].y, g.players[1].y) ? g.players[0] : g.players[1];
                else p = (g.gameMode & 0x80) != 0 ? g.players[0] : g.players[1];
                int dx = w(w(p.x - e.xi()) * 2);
                int ady = abs16(p.y - e.yi());
                int dir = 0xe5;
                if (dx < 0) {
                    if (lt16(ady, w(-dx))) dir = 0xe4;
                } else if (lt16(ady, dx)) {
                    dir = 0xe6;
                }
                if (dir == f(0x4c)) {
                    facing = true;
                    if (f(0x4e) == -15) {
                        f(0x4e, 10);
                        if (w(p.y - e.yi()) >= 0) f(0x4e, -10);
                    }
                } else {
                    f(0x4c, f(0x4c) + (!lt16(dir, f(0x4c)) ? 1 : -1));
                }
            }
            if (!facing) f(0x4e, 0);
        }
        f(0x4a, f(0x4a) - 1);
        return f(0x4a) != 0 ? loop(at) : YIELD;
    }

    /** #56. */
    private int steeringGunship(Enemy e, int at) {
        f(0x4a, f(0x4a) + 1);
        if (f(0x4a) == 0xff) f(0x4a, 0xfc);
        if (!lt16(f(0x4c), 0xf3)) f(0x4c, f(0x4c) - 9);
        if (f(0x54) == 100) return loop(at);
        int[] t = THRUST[f(0x4c) - 0xea];
        e.vx = e.vx - (e.vx >> 4) + t[0];
        e.vy = e.vy - (e.vy >> 2) + 0x20 + t[1];
        e.x += e.vx << 8;
        e.y += e.vy << 8;
        f(0x50, ~f(0x50));
        if (f(0x50) != 0) {
            int d = (f(0x4e) + 4) & 0xf;
            if (!lt16(d, 9)) {
                f(0x54, 0xe);
                if (f(0x4c) != 0xee) f(0x4c, f(0x4c) + (lt16(f(0x4c), 0xee) ? 1 : -1));
                return loop(at);
            }
            d += 0xea;
            if (d != f(0x4c)) {
                f(0x54, 7);
                f(0x4c, f(0x4c) + (lt16(d, f(0x4c)) ? -1 : 1));
                return loop(at);
            }
        }
        f(0x54, f(0x54) - 1);
        if (f(0x54) != 0) return loop(at);
        f(0x4c, f(0x4c) + 9);
        setV(t[0] << 5, (t[1] << 4) + 0x40);
        param52(spawn(e.xi(), e.yi(), 0x30, 0x4003), 50);
        f(0x54, 10);
        return loop(at);
    }

    /** #57. */
    private int patternShooter(Enemy e, int at) {
        f(0x4a, f(0x4a) + 1);
        if (f(0x4a) == 0xff) f(0x4a, 0xfc);
        if (!lt16(f(0x4c), 0xf3)) f(0x4c, f(0x4c) - 9);
        f(0x54, f(0x54) - 1);
        boolean fire;
        if (f(0x54) == 0) {
            f(0x54, 10);
            fire = true;
        } else {
            fire = f(0x54) == 5;
            if (!fire && f(0x54) == 6) {
                if (f(0x56) != 0) {
                    if (f(0x4c) != 0xea) f(0x4c, f(0x4c) - 1);
                } else if (f(0x4c) != 0xf2) {
                    f(0x4c, f(0x4c) + 1);
                }
            }
        }
        if (fire) {
            int k = f(0x58) >> 3;
            if (k < PATTERN.length) {                  // past the last entry: the terminator
                f(0x58, f(0x58) + 8);
                int vy = PATTERN[k][1] << 3, vx = PATTERN[k][0] << 3;
                int px = w(e.dispXi() + 4), py = e.dispYi();
                if (f(0x56) != 0) {
                    vx = -vx;
                    px = w(px - 8);
                }
                setV(vx, vy);
                param52(spawn(px, py, 0x30, 0x4003), 50);
            }
        }
        return loop(at);
    }

    /** #60. */
    private int bomber(Enemy e, int at) {
        e.y += 0xffff8000;
        int t = f(0x58) - 1;
        f(0x58, t);
        if (t <= 0) {
            f(0x58, ((0x290 - g.difficulty) & 0xffff) >>> 3);
            spawn(e.xi() - 10, e.yi(), 0x38, 0x42ee);
        }
        if (f(0x54) == 0) {
            boolean below = false, inRange = false;
            if ((g.gameMode & 0x80) != 0) {
                Player p = g.players[0];
                if (w(e.yi() - p.y) >= 0) {
                    below = true;
                    int d = w(e.xi() - p.x);
                    if (!lt16(d, -32) && lt16(d, 32)) inRange = true;
                }
            }
            if (!inRange && (g.gameMode & 0x40) != 0) {
                Player p = g.players[1];
                if (w(e.yi() - p.y) >= 0) {
                    below = true;
                    int d = w(e.xi() - p.x);
                    if (!lt16(d, -32) && lt16(d, 32)) inRange = true;
                }
            }
            if (!inRange) {
                if (!below) e.vy -= 0x10;
                return loop(at);
            }
            f(0x54, 40);
        }
        f(0x54, f(0x54) - 1);
        if (lt16(f(0x54), 4)) {
            int[] d = DROP[f(0x54)];
            f(0x50, d[0]);
            f(0x52, d[1]);
            if (d[2] != 0) spawn(d[2] + e.xi(), e.yi() - 0x2c, 0x7c, 0x4003);
        }
        return loop(at);
    }

    /** #61. */
    private int thrustAlongFacing(Enemy e, int at) {
        int a = w((f(0x4c) - 0x22) << 7);
        a = (a - 0x600) & 0x7fe;
        e.vx = w(e.vx + (g.tables.cos(a) >> 4));
        a = (a - 0x600) & 0x7fe;
        int vy = w(e.vy + (g.tables.cos(a) >> 4));
        e.x += e.vx << 8;
        if (offScreen16(e.xi() - ((g.scrollX & 0xffff) >>> 1))) return KILL;
        e.vy = vy;
        e.y += e.vy << 8;
        if (offScreen16(e.yi() - g.scrollY)) return KILL;
        f(0x4e, f(0x4e) - 1);
        return f(0x4e) != 0 ? loop(at) : YIELD;
    }

    // =============================================================================================
    // level 1: sliding planes, four-gun boss, twin turrets, swinging chain

    /** #8. */
    private int decelerateAndPark(Enemy e, int at) {
        g.setGlobal(G_SLIDE_VX, 0x8000);
        int v = w(e.vx);
        int d = v * 256 - v * 8 + 0x7c;
        e.x += d;
        d >>= 8;
        e.vx = (e.vx & 0xffff0000) | (d & 0xffff);
        if (w(w(d) - 0x20) >= 0 || w(w(d) + 0x28) < 0) return loop(at);
        e.moveWait = 10000;
        return YIELD;
    }

    /** #6: four guns, each turning one frame per tick toward its player. */
    private int fourGunBoss(Enemy e) {
        if (g.gameMode == 0) return YIELD;
        f(0x4a, f(0x4a) + 3);
        int ex = e.dispXi(), ey = e.dispYi();
        if (g.gameMode != 0xc0) {
            Player p = activePlayer();
            int dx = w(w(ex - p.x) << 4), dy = w(w(ey - p.y) << 4);
            bottomGun1P(e, dx, dy);
            topGun1P(e, dx, dy);
            if (dx >= 0) {
                int d0 = w(dx - 0x80);
                int fr = w(((-dir16(d0, dy) + 0xc) & 0xf) + 0x15a);
                stepToward(0x54, clamp(fr, 0x160, 0x164));
                if (phase8()) bossFire(ex - 0xe, ey - 7, 0x4003, f(0x54) - 0x15f);
            } else {
                int d0 = w(dx + 0x80);
                int fr = w(((dir16(d0, dy) + 0xc) & 0xf) + 0x15f);
                stepToward(0x56, clamp(fr, 0x165, 0x169));
                if (phase8()) bossFire(ex + 0xe, ey - 7, 0x4003, -w(f(0x56) - 0x172));
            }
            return YIELD;
        }
        Player p1 = g.players[0], p2 = g.players[1];
        int dx1 = w(w(ex - p1.x) << 4), dy1 = w(w(ey - p1.y) << 4);
        int dx2 = w(w(ex - p2.x) << 4), dy2 = w(w(ey - p2.y) << 4);
        bottomGun2P(e, dx1, dy1, dx2, dy2);
        topGun2P(e, dx1, dy1, dx2, dy2);
        // left gun: a player on the left (the nearer if both)
        int d0 = 0, d1 = 0;
        boolean skip = false;
        if (dx1 >= 0) {
            if (dx2 < 0 || lt16(dx1, dx2)) {
                d0 = dx1;
                d1 = dy1;
            } else {
                d0 = dx2;
                d1 = dy2;
            }
        } else if (dx2 < 0) {
            skip = true;
        } else {
            d0 = dx2;
            d1 = dy2;
        }
        if (!skip) {
            d1 = w(d1 - 0xe0);
            d0 = w(d0 - 0x80);
            int fr = w(((-dir16(d0, d1) + 0xc) & 0xf) + 0x15a);
            stepToward(0x54, clamp(fr, 0x160, 0x164));
            if ((f(0x4a) & 0x3f) == 8) bossFire(ex - 0xe, ey - 7, 0x4003, f(0x54) - 0x15f);
        }
        // right gun: a player on the right (the nearer if both)
        if (dx1 < 0) {
            if (dx2 >= 0 || !lt16(dx1, dx2)) {
                d0 = dx1;
                d1 = dy1;
            } else {
                d0 = dx2;
                d1 = dy2;
            }
        } else {
            if (dx2 >= 0) return YIELD;
            d0 = dx2;
            d1 = dy2;
        }
        d0 = w(d0 + 0x80);
        d1 = w(d1 - 0xe0);
        int fr = w(((dir16(d0, d1) + 0xc) & 0xf) + 0x15f);
        stepToward(0x56, clamp(fr, 0x165, 0x169));
        if ((f(0x4a) & 0x3f) != 8) return YIELD;
        Enemy c = bossFire(ex + 0xe, ey - 7, 0x4003, -w(f(0x56) - 0x172));
        return c != null ? YIELD : CONTINUE;           // empty pool: the script goes on (as in the game)
    }

    private void bottomGun2P(Enemy e, int d0, int d1, int d2, int d3) {
        if (w(d1 + 0xf0) >= 0) {
            if (w(d3 + 0xf0) >= 0 && w(d1 - 0x320) >= 0) {
                d0 = d2;
                d1 = d3;
            }
        } else {
            if (w(d3 + 0xf0) < 0) return;
            d0 = d2;
            d1 = d3;
        }
        int fr = w(((-dir16(d0, d1) + 7) & 0xf) + 0x156);
        stepToward(0x52, clamp(fr, 0x15b, 0x15f));
        if ((((f(0x4a) ^ 0x10) & 0x1f) - 0x1d) < 0) return;
        bossFire(e.dispXi(), e.dispYi() + 0xf, 0x0001, f(0x52) - 0x156);
    }

    private void topGun2P(Enemy e, int d0, int d1, int d2, int d3) {
        if (w(d3 - 0x320) >= 0) {
            d0 = d2;
            d1 = d3;
        } else if (w(d1 - 0x320) < 0) {
            return;
        }
        int fr = w(((-dir16(d0, d1) + 7) & 0xf) + 0x165);
        stepToward(0x58, clamp(fr, 0x16a, 0x16e));
        if (((f(0x4a) & 0x1f) - 0x1e) < 0) return;
        bossFire(e.dispXi(), e.dispYi() - 0x3c, 0x4003, (f(0x58) - 0x165) & 0xf);
    }

    private void bottomGun1P(Enemy e, int d0, int d1) {
        d1 = w(d1 + 0xf0);
        if (d1 < 0) return;
        int fr = w(((-dir16(d0, d1) + 7) & 0xf) + 0x156);
        stepToward(0x52, clamp(fr, 0x15b, 0x15f));
        if (g.global(G_SPAWN_SIGNAL) != 1) {
            if ((((f(0x4a) ^ 0x20) & 0x3f) - 0x3d) < 0) return;
        } else if ((((f(0x4a) ^ 0x10) & 0x1f) - 0x1d) < 0) {
            return;
        }
        bossFire(e.dispXi(), e.dispYi() + 0xf, 0x0001, f(0x52) - 0x156);
    }

    private void topGun1P(Enemy e, int d0, int d1) {
        if (w(d1 - 0x320) < 0) return;
        int fr = w(((-dir16(d0, d1) + 7) & 0xf) + 0x165);
        stepToward(0x58, clamp(fr, 0x16a, 0x16e));
        if (g.global(G_SPAWN_SIGNAL) != 1) {
            if (((f(0x4a) & 0x3f) - 0x3e) < 0) return;
        } else if (((f(0x4a) & 0x1f) - 0x1e) < 0) {
            return;
        }
        bossFire(e.dispXi(), e.dispYi() - 0x3c, 0x4003, (f(0x58) - 0x165) & 0xf);
    }

    /** The global spawn signal doubles as the faster-fire flag of the four-gun boss. */
    private boolean phase8() {
        int t = f(0x4a) & 0x3f;
        if (g.global(G_SPAWN_SIGNAL) == 1) t &= 0x1f;
        return t == 8;
    }

    private static int clamp(int v, int lo, int hi) {
        v = w(v);
        return v < lo ? lo : Math.min(v, hi);
    }

    private void stepToward(int field, int t) {
        int v = f(field);
        if (t != v) f(field, v + (t > v ? 1 : -1));
    }

    private Enemy bossFire(int x, int y, int sflags, int idx) {
        int[] t = BOSS_GUN_VEL[idx];
        int[] v = jitter(t[0], t[1]);
        setV(v[0], v[1]);
        return spawn(x, y, 0x1ac, sflags);
    }

    /** #47: two turrets at fixed x on each side of the level-1 boss. */
    private int twinTurrets(Enemy e, int at) {
        // the value left by the wobble computation that precedes the anim script
        if (e.wobXAmp != 0) turretLatch = g.tables.cos(e.wobXPhase) * w(e.wobXAmp);
        else if (e.wobYAmp != 0) turretLatch = g.tables.cos(e.wobYPhase) * w(e.wobYAmp);
        else turretLatch = 0;
        turret(e, true, G_TURRET_L_COUNT, G_TURRET_L_STATE);
        turret(e, false, G_TURRET_R_COUNT, G_TURRET_R_STATE);
        return loop(at);
    }

    private void turret(Enemy e, boolean left, int cnt, int st) {
        int c = w(g.global(cnt) - 1);
        g.setGlobal(cnt, c);
        if (c > 9) return;
        if (c == 9) {
            int a = turretAim(e, left);
            if (a == g.global(st)) {
                g.setGlobal(cnt, 9);
                g.setGlobal(st, g.global(st) + 2);
                turretFire(e, left, st);
            } else {
                g.setGlobal(st, a);
                g.setGlobal(cnt, 0x2c);
            }
            return;
        }
        if (c == 7 || c == 5) g.setGlobal(st, g.global(st) - 1);
        if (g.global(cnt) < 0) {
            int a = turretAim(e, left);
            g.setGlobal(cnt, 0x23);
            g.setGlobal(st, a);
            if (a == 0) g.setGlobal(cnt, 0x37);
        }
    }

    private void turretFire(Enemy e, boolean left, int st) {
        int y = w(e.dispYi() + 0x14);
        int x = left ? 0x75 : 0x10b;
        setV(left ? 0x300 : -0x300, -0x300);
        if (w(g.global(st) - 3) >= 0) {
            y = w(y - 5);
            x = left ? 0x68 : 0x118;
            setV(0, -0x440);
        }
        turretLatch = y;
        if (spawn(x, y, 0x50, 0x0003) != null) turretLatch = 0;
    }

    /** 0 = player in the diagonal cone, 3 = straight down. */
    private int turretAim(Enemy e, boolean left) {
        Player p = g.players[0], p2 = g.players[1];
        if (g.gameMode == 0xc0) {
            // compares the left-over value, not player 1's x (as the game does)
            boolean less = lt16(turretLatch, p2.x);
            if (left ? less : !less) p = p2;
        } else if ((g.gameMode & 0x80) == 0) {
            p = p2;
        }
        int dx = left ? w(p.x - 0x68) : w(0x118 - p.x);
        if (dx < 0) return 3;
        int dy = w(w(p.y - e.yi()) - 0x28);
        if (dy < 0) dy = w(-dy);
        turretLatch = dy;
        return lt16(dy, w(dx + dx)) ? 0 : 3;
    }

    /** #37: the swinging chain; builds the list its segments follow (#41, #42). */
    private int chainController(Enemy e, int at) {
        if (f(0x4a) < 0) slide(e, false);
        else if (f(0x4a) > 0) slide(e, true);
        else {
            f(0x4c, f(0x4c) - 1);
            if (f(0x4c) < 0) {
                int a = f(0x56);
                if (w(a - 0x800) >= 0) startSlide(e, true);
                else if (!(a > -0x800)) startSlide(e, false);
            }
        }
        // swing
        g.setGlobal(G_CHAIN_X, e.xi());
        int ph = f(0x54);
        f(0x54, ph + 0x10);
        ph &= 0x7fe;
        if (ph == 0) f(0x56, f(0x56) - 3);
        f(0x56, f(0x56) + g.tables.cos(ph) / 28);
        int a = f(0x56);
        f(0x58, f(0x58) + 2);
        int h = G_CHAIN_HISTORY + (f(0x58) & 0xe);
        int d3 = w(g.global(h) - e.dispXi());
        if (a < 0) d3 = w(-d3);
        d3 = w(d3 << 2);
        int curv = w(0x160 + d3 + d3 + d3);
        if (curv < 0) curv = 0;
        if (curv > 0x400) curv = 0x400;
        g.setGlobal(h, e.dispXi());
        int bend = ((w(a) * w(curv)) >> 8) >> 4;
        a = w(a + 0x1000);
        int step = w(bend);
        a = w(a - 6 * step);
        int y = w(e.dispYi() - 0x14) << 16, x = e.dispXi() << 16;
        int n = f(0x52);
        int p = 0;
        if (n >= 0) {
            if (f(0x50) >= 0) {
                f(0x50, f(0x50) - 1);
                if (f(0x50) == 0) {
                    f(0x52, f(0x52) - 1);
                    f(0x50, 5);
                }
            }
            chainEven = chainOdd = 0;
            for (int i = 0; i <= n; i++) {
                a = clamp(a, 0, 0x2000);
                chainFrame[p] = (((0x2100 - a) & 0xffff) >>> 9 & 0xf) + 0x204;
                chainX[p] = x;
                chainY[p] = y;
                p++;
                int k = ((a & 0xffff) >>> 4) << 1;
                x += 176 * g.tables.cos(k);
                y += 176 * g.tables.cos(k + 0x200);
                a = w(a + step);
            }
        }
        a = clamp(a, 0, 0x2000);
        chainFrame[p] = (((0x2100 - a) & 0xffff) >>> 9 & 0x1f) + 0x204;
        chainX[p] = x;
        chainY[p] = y;
        chainFrame[p + 1] = 0;
        e.animTimer = 0;
        return loop(at);
    }

    private void slide(Enemy e, boolean right) {
        int s = f(0x4e);
        if (lt16(s, 6)) f(0x4e, s + 1);
        int step = (s & 0xffff) >>> 1;
        f(0x10, right ? f(0x10) + step : f(0x10) - step);
        int x = f(0x10);
        boolean passed = right ? x > e.target.x : lt16(x, e.target.x);
        if (passed) {
            f(0x4e, f(0x4e) - 2);
            if (f(0x4e) < 0) {
                f(0x4a, 0);
                f(0x4c, 10);
                return;
            }
        }
        if (right ? lt16(x, 0xf6) : x > 0x8a) return;
        f(0x10, right ? 0xf6 : 0x8a);
        f(0x4a, 0);
        f(0x4c, 10);
    }

    private void startSlide(Enemy e, boolean right) {
        f(0x4e, 0);
        f(0x4c, 0x19);
        Player p1, p2;
        if ((g.gameMode & 0x80) != 0) {
            p1 = p2 = g.players[0];
            if ((g.gameMode & 0x40) != 0) p2 = g.players[1];
        } else {
            if (g.gameMode == 0) return;
            p1 = p2 = g.players[1];
        }
        int x1 = p1.x, x2 = p2.x, x = e.xi();
        if (right) {
            if (lt16(x1, x)) {
                if (lt16(x2, x)) return;
                e.target = p2;
                f(0x4a, 1);
                return;
            }
            f(0x4a, 1);
            if (!lt16(x2, x)) {
                e.target = p2;
                if (g.randomA >= 0) return;
            }
            e.target = p1;
        } else {
            if (x1 > x) {
                if (x2 > x) return;
                e.target = p2;
                f(0x4a, -1);
                return;
            }
            f(0x4a, -1);
            if (!(x2 > x)) {
                e.target = p2;
                if (g.randomA >= 0) return;
            }
            e.target = p1;
        }
    }

    /** #41 / #42: a chain segment takes its entry of the list (the odd follower skips one). */
    private int chainFollow(Enemy e, int at, int k, boolean even) {
        if (chainFrame[k] == 0) return chainDetach(e, k);
        f(0x4a, even ? chainFrame[k] + 0x11 : chainFrame[k]);
        f(0x4e, e.x >> 16);
        f(0x50, e.x);
        f(0x52, e.y >> 16);
        f(0x54, e.y);
        e.x = chainX[k];
        e.y = chainY[k];
        e.energy = 10000;
        if (even) chainEven = k + 2;
        else chainOdd = k + 1;
        return loop(at);
    }

    /** End of the chain reached: the piece flies off with its last displacement plus a random kick. */
    private int chainDetach(Enemy e, int k) {
        e.flags = 7;
        f(0x4c, 5);
        chainX[k] = (w((chainX[k] >> 16) - 12) << 16) | (chainX[k] & 0xffff);
        int r = g.randomB;
        int prevX = (f(0x4e) << 16) | (f(0x50) & 0xffff);
        int d = prevX - e.x + (w(r) << 3);
        e.x -= d;
        e.vx = -(d >> 8);
        r = w(Fixed.ror16(r, 5));
        g.randomB = r;
        int prevY = (f(0x52) << 16) | (f(0x54) & 0xffff);
        d = prevY - e.y + (r << 3);
        e.y -= d;
        e.vy = -(d >> 8);
        return YIELD;
    }

    // =============================================================================================
    // levels 2 and 4: the two-armed boss

    /** #51. */
    private int armsBoss(Enemy e, int at) {
        e.energy = 10000;
        boolean alt = g.shieldMode != 0;
        int toggle = ~f(0x58) & 0xffff;
        f(0x58, toggle);
        if (toggle != 0) {
            f(0x54, f(0x54) + 1);
            if (f(0x54) == (alt ? 0x19a : 0x46)) f(0x54, alt ? 0x196 : 0x42);
        } else {
            f(0x56, f(0x56) + 1);
            if (f(0x56) == (alt ? 0x19e : 0x4a)) f(0x56, alt ? 0x19a : 0x46);
        }
        int px = w(e.dispXi() - 1), py = w(e.dispYi() - 0x14);
        int childType = alt ? 0x194 : 0x29c;
        if (hiByte(0x52) <= 0) {                        // the sub-part moves
            int t = loByte(0x52);
            if ((byte) t < 0) {                         // going down: count up to 0, accelerating
                int d = (t + 1) & 0xff;
                boolean fin = false;
                if (!lt8(d, 0xdb)) {
                    d = (d + 1) & 0xff;
                    if (!lt8(d, 0xe2)) {
                        d = (d + 1) & 0xff;
                        if ((byte) d >= 0) fin = true;
                    }
                }
                if (fin) {
                    f(0x52, hiByte(0x52) >= 0 ? 0x0130 : 0xffff);
                } else {
                    setLoByte(0x52, d);
                    int o = (byte) d;
                    if (lt16(o, -40)) o = -40;
                    py = w(py + o);
                }
            } else {                                    // going up to 0x28; spawns at steps 3 and 12
                int d = t;
                if (d != 0x28) {
                    d = w(d + 1);
                    if (lt16(d, 0x25)) {
                        d = w(d + 1);
                        if (lt16(d, 0x1e)) {
                            d = w(d + 1);
                            if (d == 0xf) {
                                g.setGlobal(G_ATTACKERS, 0);
                            } else if (d == 3 || d == 0xc) {
                                if (d == 0xc) g.setGlobal(G_ATTACKERS, 0x7740);
                                spawn(e.dispXi(), e.dispYi(), childType, 0x02ee);
                            }
                        }
                    }
                }
                setLoByte(0x52, d);
                py = w(py - d);
                g.nextSpawnVX = 0;                      // cleared after the spawn
            }
        }
        g.setGlobal(G_SUBPART_X, px);
        g.setGlobal(G_SUBPART_Y, py);
        if (g.global(G_BOSS_MODE) == 0) {
            switch (hiByte(0x52)) {
                case 0 -> armsPunch(e, childType);
                case 1 -> armsPause();
                case 2 -> armsGrab(e);
                case 3 -> armsSway(e);
                default -> { }                          // unreachable in play
            }
        } else {
            armsReset(e);
        }
        return armsTail(e, at, alt);
    }

    private void snapPlus1(int off) {
        f(off, (f(off) & 0xfffc) + 1);
    }

    private void snapMinus1(int off) {
        f(off, (f(off) & 0xfffc) - 1);
    }

    private void add(int off, int d) {
        f(off, f(off) + d);
    }

    private void addG(int off, int d) {
        g.setGlobal(off, g.global(off) + d);
    }

    private void armsReset(Enemy e) {
        int state = hiByte(0x52);
        if (state < 0) {
            armsSwing();
            return;
        }
        f(0x52, state == 0 ? 0xffc8 : 0xfffe);
        g.setGlobal(G_AMP_X, 600);
        g.setGlobal(G_AMP_Y, 650);
        f(0x62, 0x30);
        f(0x5e, 0x10a);
        f(0x60, 0x10a);
        snapPlus1(0x4a);
        snapPlus1(0x4c);
        snapPlus1(0x4e);
        snapPlus1(0x50);
        e.wobXPhaseSpd = 0x18;
        e.wobYPhaseSpd = 0x20;
        g.setGlobal(G_OFS_Y_TARGET, -45);
        g.setGlobal(G_OFS_X_TARGET, g.global(G_BOSS_MODE) == 1 ? -19 : 19);
    }

    private void armsSwing() {
        if (f(0x62) > 0) {
            add(0x62, -1);
            return;
        }
        f(0x5a, 0x5d);
        if (lt16(f(0x4a), -16)) f(0x5a, 0x5f);
        else if (!lt16(f(0x4a), 2)) f(0x5a, 0x5b);
        setLoByte(0x5e, loByte(0x5e) + 1);
        int c = loByte(0x5e);
        if (hiByte(0x5e) != 0) {                        // left arm toward negative angles
            if (!lt8(c, 0xb)) {
                boolean sk = false;
                if (!lt8(c, 0xe)) {
                    if (f(0x4a) <= -25) sk = true;
                    else add(0x4a, -2);
                }
                if (!sk && !lt16(f(0x4a), -21)) add(0x4a, -2);
                boolean sk2 = false;
                if (!lt8(c, 0x12)) {
                    if (f(0x4c) <= -17) sk2 = true;
                    else add(0x4c, -2);
                }
                if (!sk2) add(0x4c, -2);
                int both = 0;
                if (f(0x4a) <= -25) {
                    f(0x4a, -25);
                    both = 0x78;
                }
                if (f(0x4c) <= -17) {
                    f(0x4c, -17);
                    both += 8;
                }
                if ((byte) both < 0) f(0x5e, 0x0007);
            }
        } else {                                        // toward positive angles
            if (!lt8(c, 0xb)) {
                boolean sk = false;
                if (!lt8(c, 0xe)) {
                    if (f(0x4a) >= 0x15) sk = true;
                    else add(0x4a, 2);
                }
                if (!sk && !(f(0x4a) > 0xd)) add(0x4a, 2);
                boolean sk2 = false;
                if (!lt8(c, 0xe)) {
                    if (f(0x4c) >= 0x1b) sk2 = true;
                    else add(0x4c, 2);
                }
                if (!sk2 && !(f(0x4c) > 0x15)) add(0x4c, 2);
                int both = 0;
                if (!lt16(f(0x4a), 0x15)) {
                    f(0x4a, 0x15);
                    both = 0x78;
                }
                if (!lt16(f(0x4c), 0x1b)) {
                    f(0x4c, 0x1b);
                    both += 8;
                }
                if ((byte) both < 0) f(0x5e, 0x0107);
            }
        }
        f(0x5c, 0x5e);
        if (f(0x4e) > 0x10) f(0x5c, 0x60);
        else if (f(0x4e) <= -2) f(0x5c, 0x5c);
        setLoByte(0x60, loByte(0x60) + 1);
        c = loByte(0x60);
        if (lt8(c, 0xb)) return;
        if (hiByte(0x60) != 0) {                        // right arm toward positive angles
            boolean sk = false;
            if (!lt8(c, 0xe)) {
                if (f(0x4e) >= 0x17) sk = true;
                else add(0x4e, 2);
            }
            if (!sk && !(f(0x4e) > 0x13)) add(0x4e, 2);
            boolean sk2 = false;
            if (!lt8(c, 0x12)) {
                if (f(0x50) >= 0xf) sk2 = true;
                else add(0x50, 2);
            }
            if (!sk2) add(0x50, 2);
            int both = 0;
            if (f(0x4e) >= 0x17) {
                f(0x4e, 0x17);
                both = 0x78;
            }
            if (f(0x50) >= 0xf) {
                f(0x50, 0xf);
                both += 8;
            }
            if ((byte) both < 0) f(0x60, 0x0007);
        } else {                                        // toward negative angles
            boolean sk = false;
            if (!lt8(c, 0xe)) {
                if (f(0x4e) <= -19) sk = true;
                else add(0x4e, -2);
            }
            if (!sk && !(f(0x4e) < -15)) add(0x4e, -2);
            boolean sk2 = false;
            if (!lt8(c, 0xe)) {
                if (f(0x50) <= -29) sk2 = true;
                else add(0x50, -2);
            }
            if (!sk2 && !(f(0x50) < -23)) add(0x50, -2);
            int both = 0;
            if (f(0x4e) <= -19) {
                f(0x4e, -19);
                both = 0x78;
            }
            if (f(0x50) <= -29) {
                f(0x50, -29);
                both += 8;
            }
            if ((byte) both < 0) f(0x60, 0x0107);
        }
    }

    /** One step toward t: +1 or -1 (adds 2 when below, then always subtracts 1). */
    private void step1(int off, int t) {
        if (lt16(f(off), t)) add(off, 2);
        add(off, -1);
    }

    /** State 0: punches. */
    private void armsPunch(Enemy e, int childType) {
        if (f(0x64) == 0 && (byte) loByte(0x52) >= 0) f(0x52, 0x00b8);
        if (((g.global(G_ATTACKERS) >> 8) & 0xff) == 0x78) {
            g.setGlobal(G_ATTACKERS, 0);
            if (f(0x62) == 0xf && !lt16(f(0x64), 2)) spawn(e.dispXi(), e.dispYi(), childType, 0x0190);
        }
        if (lt16(f(0x52), 0x27)) return;
        add(0x62, -1);
        // left arm
        int old = f(0x5e);
        add(0x5e, -1);
        if (f(0x5e) < 0) {
            if (lt16(old, -10) && lt16(f(0x60), 0x10)) {
                f(0x5e, 0x12);
                int a = w((f(0x4a) & 0xfffc) - 1);
                if (lt16(a, -8)) a += 2;
                f(0x4a, a);
                snapPlus1(0x4c);
            }
        } else if (!(old < 0xf)) {                      // wind up
            if (f(0x4c) >= 0x1a) f(0x5a, 0x5b);
            if (f(0x4a) != -8) {
                step1(0x4a, -8);
                f(0x5e, 0x12);
                if (f(0x4a) != -8) step1(0x4a, -8);
            }
            if (f(0x4c) != 0x20) {
                step1(0x4c, 0x20);
                f(0x5e, 0x12);
                if (f(0x4c) != 0x20) step1(0x4c, 0x20);
            }
        } else {                                        // punch
            boolean punch = true;
            if (old == 0xe) {
                if (f(0x62) >= 0 || f(0x64) == 0) {
                    punch = false;
                    add(0x5e, 1);
                } else {
                    add(0x64, -1);
                    f(0x62, 0xf);
                    g.setGlobal(G_ATTACKERS, 0x7880);
                }
            }
            if (punch) {
                if (lt16(f(0x4c), 0x1a) && f(0x4a) != -12) add(0x4a, -2);
                if (f(0x4c) != 0x10) add(0x4c, -4);
                if (f(0x4c) == 0x10) {
                    f(0x5a, 0x5d);
                    f(0x5e, -1);
                }
            }
        }
        // right arm (mirror)
        old = f(0x60);
        add(0x60, -1);
        if (f(0x60) < 0) {
            if (!lt16(old, -10) || !lt16(f(0x5e), 0x10)) return;
            f(0x60, 0x12);
            int a = w((f(0x4e) & 0xfffc) + 1);
            if (a > 8) a -= 2;
            f(0x4e, a);
            snapMinus1(0x50);
            return;
        }
        if (!(old < 0xf)) {
            if (f(0x50) <= -26) f(0x5c, 0x5c);
            if (f(0x4e) != 8) {
                step1(0x4e, 8);
                f(0x60, 0x12);
                if (f(0x4e) != 8) step1(0x4e, 8);
            }
            if (f(0x50) == -32) return;
            step1(0x50, -32);
            f(0x60, 0x12);
            if (f(0x50) == -32) return;
            step1(0x50, -32);
            return;
        }
        if (old == 0xe) {
            if (f(0x62) >= 0 || f(0x64) == 0) {
                add(0x60, 1);
                return;
            }
            add(0x64, -1);
            f(0x62, 0xf);
            g.setGlobal(G_ATTACKERS, 0x7881);
        }
        if (f(0x50) > -22 && f(0x4e) != 0xc) add(0x4e, 2);
        if (f(0x50) != -16) add(0x50, 4);
        if (f(0x50) == -16) {
            f(0x5c, 0x5e);
            f(0x60, -1);
        }
    }

    /** State 1: pause, then a random choice of the next move. */
    private void armsPause() {
        setLoByte(0x52, loByte(0x52) - 1);
        if (loByte(0x52) != 0) return;
        int r = g.randomC & 0x3c;
        if (!lt16(r, 0x18)) {                           // grab
            g.setGlobal(G_AMP_Y, 0);
            if (g.global(G_OFS_Y_TARGET) > -48) g.setGlobal(G_OFS_Y_TARGET, -48);
            f(0x5e, 0);
            f(0x60, 0);
            int a = w((f(0x4c) & 0xfffc) - 1);
            if (a > 0xc) a += 2;
            f(0x4c, a);
            snapPlus1(0x4a);
            a = w((f(0x50) & 0xfffc) + 1);
            if (a < -20) a -= 2;
            f(0x50, a);
            snapMinus1(0x4e);
            f(0x52, 0x0220);
        } else if (r < 0xc) {                           // sway
            g.setGlobal(G_OFS_X_TARGET, 0);
            g.setGlobal(G_OFS_Y_TARGET, 0);
            f(0x52, 0x0300);
            g.setGlobal(G_AMP_X, 0x96);
            g.setGlobal(G_AMP_Y, 0xaa);
            snapPlus1(0x4a);
            snapPlus1(0x4c);
            snapPlus1(0x4e);
            snapPlus1(0x50);
        } else {                                        // punches
            g.setGlobal(G_AMP_X, 300);
            g.setGlobal(G_AMP_Y, 370);
            g.setGlobal(G_OFS_X_TARGET, 0);
            g.setGlobal(G_OFS_Y_TARGET, 0);
            f(0x52, 0);
            f(0x5e, 0x12);
            f(0x60, 0x12);
            int a = w((f(0x4a) & 0xfffc) - 1);
            if (lt16(a, -8)) a += 2;
            f(0x4a, a);
            snapPlus1(0x4c);
            a = w((f(0x4e) & 0xfffc) + 1);
            if (a > 8) a -= 2;
            f(0x4e, a);
            snapMinus1(0x50);
            f(0x62, 0);
            f(0x64, 9);
        }
    }

    /** State 2: retract the arms (stimer &gt; 0), then the grab sequence (stimer == 0). */
    private void armsGrab(Enemy e) {
        followOffset(G_OFS_X_TARGET, G_OFS_X, 0x10);
        int d4 = loByte(0x52);
        if (d4 == 0) {
            grab(e);
            return;
        }
        if (!((byte) d4 <= 5) && f(0x5a) == 0x63 && f(0x5c) == 0x64 && f(0x4a) == -19 && f(0x4c) == 13
                && f(0x4e) == 25 && f(0x50) == -19) {
            setLoByte(0x52, 5);
            retarget(e);
            return;
        }
        boolean fast = lt8(d4, 0x1c);
        int d = f(0x4a);
        if (d != -19) {
            if (d < -19) d += 2;
            else {
                d -= 2;
                if (fast && !(d <= -11)) d -= 2;
            }
        }
        f(0x4a, d);
        d = f(0x4e);
        if (d != 25) {
            if (d > 25) d -= 2;
            else {
                d += 2;
                if (fast && !(d >= 0x11)) d += 2;
            }
        }
        f(0x4e, d);
        d = f(0x4c);
        if (d != 13) {
            if (d < 13) {
                d += 2;
                if (fast && !(d >= 5)) d += 2;
            } else {
                d -= 2;
                if (fast && !(d <= 0x15)) d -= 2;
            }
        }
        f(0x4c, d);
        boolean fast50 = lt8(d4, 0x14);
        d = f(0x50);
        if (d != -19) {
            if (d > -19) {
                d -= 2;
                if (fast50 && !(d <= -11)) d -= 2;
            } else {
                d += 2;
                if (fast50 && !(d >= -27)) d += 2;
            }
        }
        f(0x50, d);
        setLoByte(0x52, loByte(0x52) - 1);
        if (d4 == 8) {
            f(0x5a, 0x63);
            f(0x5c, 0x64);
            retarget(e);
            return;
        }
        if (d4 != 0xd) return;
        if (f(0x5a) != 0x63) f(0x5a, 0x61);
        if (f(0x5c) != 0x64) f(0x5c, 0x62);
    }

    private void retarget(Enemy e) {
        if (g.gameMode == 0xc0) {
            int ey = w(e.dispYi() - 0x1e);
            boolean a1 = lt16(ey, g.players[0].y), a2 = lt16(ey, g.players[1].y);
            if (!a1 && a2) e.target = g.players[0];
            else if (a1 && !a2) e.target = g.players[1];
            else e.target = g.randomA >= 0 ? g.players[0] : g.players[1];
        } else {
            e.target = (byte) g.gameMode > 0 ? g.players[1] : g.players[0];
        }
    }

    private void grab(Enemy e) {
        add(0x60, 1);
        int d1 = f(0x60);
        switch (f(0x5e)) {
            case 0 -> grabAim(e);
            case 4 -> {
                int d5 = w(f(0x62) + 4);
                if (!lt16(d5, 0x11)) d5 = 0x11;
                int d6 = d5;
                f(0x4a, armStep(f(0x4a), d5, d1));
                d5 = w(f(0x62) + 4);
                if (!lt16(d5, 0x19)) d5 = 0x19;
                f(0x4c, armStep(f(0x4c), d5, d1));
                if (d6 == f(0x4a) && d5 == f(0x4c)) f(0x52, 0x010f);
            }
            case 8 -> {
                int d5 = w(f(0x64) - 4);
                if (lt16(d5, -15)) d5 = -15;
                int d6 = d5;
                f(0x4e, armStep(f(0x4e), d5, d1));
                d5 = w(f(0x64) - 4);
                if (lt16(d5, -23)) d5 = -23;
                f(0x50, armStep(f(0x50), d5, d1));
                if (d6 == f(0x4e) && d5 == f(0x50)) f(0x52, 0x010f);
            }
            case 0xc -> grabC(d1);
            case 0x10 -> grab10(d1);
            default -> throw new IllegalStateException("arms boss: grab selector " + f(0x5e));
        }
    }

    private void grabAim(Enemy e) {
        g.setGlobal(G_OFS_Y_TARGET, -64);
        Player p = e.target;
        int dy = w(e.dispYi() - p.y - 0x32);
        if (dy < 0) {
            f(0x52, 0x0107);
            return;
        }
        int dx = w(p.x - e.dispXi());
        int sel;
        if (dx >= 0) {
            if (!lt16(dx, 0x49)) {
                g.setGlobal(G_OFS_Y_TARGET, -79);
                sel = 4;
                dx = w(dx + 0xf);
                g.setGlobal(G_OFS_X_TARGET, 0x2c);
            } else {
                sel = 0x10;
                g.setGlobal(G_OFS_X_TARGET, 0x12);
            }
        } else if (lt16(dx, -73)) {
            g.setGlobal(G_OFS_Y_TARGET, -79);
            sel = 8;
            dx = w(dx - 0xf);
            g.setGlobal(G_OFS_X_TARGET, -44);
        } else {
            sel = 0xc;
            g.setGlobal(G_OFS_X_TARGET, -18);
        }
        f(0x5e, sel);
        f(0x60, 0);
        dy = w(dy + 0x20);
        f(0x62, armAngleTo(w(dx + 0x3c), dy));
        f(0x64, armAngleTo(w(dx - 0x3c), dy));
    }

    private void grab10(int d1) {
        if (lt16(d1, 0xa)) {
            f(0x4a, armStep(f(0x4a), f(0x62), d1));
            f(0x4c, armStep(f(0x4c), f(0x62), d1));
            return;
        }
        int d5 = w(f(0x64) + 4);
        if (d5 >= 0) d5 = 1;
        f(0x4e, armStep(f(0x4e), d5, d1));
        f(0x50, armStep(f(0x50), d5, d1));
        if (lt16(d1, 0xd)) return;
        f(0x4a, armStep(f(0x4a), -23, 2));
        f(0x4c, armStep(f(0x4c), 0x15, 2));
        if (f(0x60) == 0x11) f(0x52, 0x010a);
    }

    private void grabC(int d1) {
        if (!lt16(d1, 0x12)) {
            int d5 = w(f(0x64) + 4);
            if (d5 >= 0) d5 = 1;
            f(0x4e, armStep(f(0x4e), d5, d1));
            f(0x50, armStep(f(0x50), d5, d1));
            if (lt16(d1, 0x15)) return;
            f(0x4a, armStep(f(0x4a), -19, 2));
            f(0x4c, armStep(f(0x4c), 0xd, 2));
            if (f(0x60) == 0x19) f(0x52, 0x010a);
            return;
        }
        if (lt16(d1, 8)) {
            f(0x4e, armStep(f(0x4e), f(0x64), d1));
            f(0x50, armStep(f(0x50), f(0x64), d1));
            return;
        }
        int d5 = w(f(0x62) - 4);
        if (d5 < 0) d5 = 1;
        f(0x4a, armStep(f(0x4a), d5, d1));
        f(0x4c, armStep(f(0x4c), d5, d1));
        if (lt16(d1, 0xa)) return;
        f(0x4e, armStep(f(0x4e), 0x11, 2));
        f(0x50, armStep(f(0x50), -15, 2));
    }

    /** Angle toward t by 1..3 steps of 4 (n = number allowed), may overshoot. */
    private static int armStep(int a, int t, int n) {
        a = w(a);
        t = w(t);
        if (a == t) return a;
        int s = a < t ? 4 : -4;
        a = w(a + s);
        if (lt8(n, 2) || a == t) return a;
        a = w(a + s);
        if (lt8(n, 3) || a == t) return a;
        return w(a + s);
    }

    private static final int[] ANGLE_STEPS = {0xa2, 0x34, 0x1d, 0x13, 0x0d, 0x08, 0x04, 0x03};

    /** Arm angle (odd, -31..33) pointing along a vector. */
    private static int armAngleTo(int d0, int d1) {
        d0 = w(d0);
        d1 = w(d1);
        int k = 0;
        if (!(d0 > 0)) {
            k = 0x10;
            d0 = w(-d0);
            d1 = w(-d1);
        }
        if (d1 < 0) {
            k += 8;
            d1 = w(-d1);
            int t = d0;
            d0 = d1;
            d1 = t;
        }
        if (lt16(d1, 16)) d1 = 16;
        if (lt16(d0, 16)) d0 = 16;
        int q = Integer.divideUnsigned(w(d1) << 4, d0 & 0xffff) & 0xffff;
        for (int th : ANGLE_STEPS) {
            if (q >= th) break;
            k++;
        }
        k = w((((k + 0x10) << 2) & 0x7c) - 0x40);
        if (k > 0x20) k = 0x20;
        if (lt16(k, -0x20)) k = -0x20;
        return w(k + 1);
    }

    /** State 3: sway. */
    private void armsSway(Enemy e) {
        setLoByte(0x52, loByte(0x52) + 1);
        int t = loByte(0x52);
        if (t < 0x1e) return;
        boolean sway = false;
        if (t < 0x2d) {
            // still
        } else if (t == 0x2d) {
            e.wobXPhaseSpd = w(e.wobXPhaseSpd + 4);
            e.wobYPhaseSpd = w(e.wobYPhaseSpd + 0xc);
            g.setGlobal(G_OFS_Y_TARGET, -50);
            g.setGlobal(G_AMP_X, 900);
            g.setGlobal(G_AMP_Y, 1050);
        } else if (t == 0x50 || t == 0x8c) {
            e.wobYPhaseSpd = w(e.wobYPhaseSpd + 6);
            e.wobXPhaseSpd = w(e.wobXPhaseSpd + 6);
            sway = true;
        } else if (t < 0xee) {
            sway = true;
        } else {
            e.wobYPhaseSpd = w(e.wobYPhaseSpd - 1);
            e.wobXPhaseSpd = w(e.wobXPhaseSpd - 1);
            if (t < 0xfd) {
                sway = true;
            } else {
                f(0x52, 0x0134);
                g.setGlobal(G_AMP_X, 300);
                g.setGlobal(G_AMP_Y, 370);
                e.wobYPhaseSpd = w(e.wobYPhaseSpd - 8);
                return;
            }
        }
        if (!sway) {
            f(0x5a, 0x5f);
            f(0x5c, 0x60);
            if (lt8(loByte(0x52), 5)) return;
        }
        int ph = (e.wobYPhase - 0x1c0) & 0x7ff;
        if (ph < 0x180) {
            f(0x4a, step2(f(0x4a), -7));
            f(0x4c, step2(f(0x4c), 1));
            f(0x4e, step2(f(0x4e), 9));
            f(0x50, step2(f(0x50), 1));
            return;
        }
        ph = w(ph - 0x3c0);
        if (ph < 0 || ph >= 0x180) return;
        f(0x4a, step2(f(0x4a), -23));
        f(0x4c, step2(f(0x4c), -11));
        f(0x4e, step2(f(0x4e), 25));
        f(0x50, step2(f(0x50), 13));
    }

    private static int step2(int a, int t) {
        return a == t ? a : a < t ? w(a + 2) : w(a - 2);
    }

    /** Moves the current offset one pixel toward its target, dragging an own field with it. */
    private void followOffset(int target, int current, int field) {
        int t = g.global(target), c = g.global(current);
        if (t == c) return;
        if (!lt16(t, c)) {
            addG(current, 1);
            add(field, 1);
        } else {
            addG(current, -1);
            add(field, -1);
        }
    }

    /** Every tick: offsets, wobble amplitudes, and the arm list for the pieces (#52). */
    private int armsTail(Enemy e, int at, boolean alt) {
        g.listCursor = G_ARM_LIST;
        followOffset(G_OFS_X_TARGET, G_OFS_X, 0x10);
        followOffset(G_OFS_Y_TARGET, G_OFS_Y, 0x14);
        int t = g.global(G_AMP_X);
        if (t != w(e.wobXAmp)) e.wobXAmp = w(e.wobXAmp + (lt16(t, e.wobXAmp) ? -10 : 10));
        t = g.global(G_AMP_Y);
        if (t != w(e.wobYAmp)) e.wobYAmp = w(e.wobYAmp + (lt16(t, e.wobYAmp) ? -10 : 10));
        int base = alt ? 0x1a0 : 0x4a, handAdd = alt ? 0x156 : 0;
        armWrite = 0;
        jointX = w(e.dispXi() - 0x3c);
        jointY = w(e.dispYi() - 0x26);
        joint(f(0x4a), base);
        joint(f(0x4c), base);
        armEntry(f(0x5a) + handAdd);
        jointX = w(e.dispXi() + 0x3c);
        jointY = w(e.dispYi() - 0x26);
        joint(f(0x4e), base);
        joint(f(0x50), base);
        armEntry(f(0x5c) + handAdd);
        return loop(at);
    }

    private void joint(int angle, int base) {
        int d = (angle + 0x22) & 0xffff;
        armEntry((d >>> 2) + base);
        int[] o = ARM[(d & 0xfc) >> 2];
        jointX = w(jointX + o[0]);
        jointY = w(jointY - o[1]);
    }

    private void armEntry(int frame) {
        int p = G_ARM_LIST + 6 * armWrite++;
        g.setGlobal(p, jointX);
        g.setGlobal(p + 2, jointY);
        g.setGlobal(p + 4, frame);
    }

    /** #52: an arm piece takes the next entry of the arm list (no terminator: the entry after is normally 0). */
    private int armFollow(Enemy e, int at) {
        int p = g.listCursor;
        g.listCursor = p + 6;
        f(0x10, g.global(p));
        f(0x14, g.global(p + 2));
        int frame = g.global(p + 4);
        if (frame != 0) {
            if (f(0x50) == 0) f(0x4a, frame);
            return loop(at);
        }
        g.setGlobal(p + 4, 0);
        return YIELD;
    }
}
