package fr.eloane.banshee.engine;

import static fr.eloane.banshee.engine.Enemies.CONTINUE;
import static fr.eloane.banshee.engine.Enemies.KILL;
import static fr.eloane.banshee.engine.Enemies.YIELD;
import static fr.eloane.banshee.engine.Fixed.w;

/**
 * Script special routines 64..126, the light-polygon objects (searchlights) and the beam phase step of the
 * display stage. Each routine reads its own operands from the script and returns CONTINUE / YIELD / KILL.
 * Script variables are named by their field number ({@code 0x4a} .. {@code 0x5a}); their meaning depends on
 * the routine.
 */
final class NativesHigh {

    // globals shared with the scripts (field numbers of the scripts)
    private static final int BAND_VX = 0x3e6;           // level 4 band leader's vx, 0x8000 = no leader
    private static final int BOSS_COMMAND = 0x3e8;      // boss level: command word for the boss parts
    private static final int BOSS_PROGRESS = 0x3ea;     // high byte: stage bits, low byte: destroyed parts
    private static final int BOSS_PHASE = 0x3ec;        // level 2 sprite boss phase counter
    private static final int SPAWN_SIGNAL = 0x3ee;      // copied into every new object
    private static final int BOSS_PART0 = 0x3f0, BOSS_PART1 = 0x3f2, BOSS_PART2 = 0x3f4;
    private static final int SPRITE_BOSS_FRAME = 0x3f6; // byte offset of the tilt frame of the final boss
    private static final int LIGHT_HOLD = 0x3fa;
    private static final int SCRATCH = 0x404;           // shared block: arm list, slot bytes, boss position
    private static final int ARM_LIST_FRAME0 = 0x408;   // non-zero while the arm boss runs
    private static final int ARM_ANCHOR_X = 0x440, ARM_ANCHOR_Y = 0x442;
    private static final int LIGHT_REQUEST = 0x4ec;
    private static final int LEVEL_END_REQUEST = 0x5e8;

    final Enemies en;
    final Game g;
    final LevelData lv;
    /** Words of the light-polygon objects that have no named field (by slot, index = field number / 2). */
    private final short[][] lightWords = new short[Enemies.POOL][0x48];

    NativesHigh(Enemies en) {
        this.en = en;
        this.g = en.g;
        this.lv = en.lv;
        Tables t = g.tables;
        PATH_LEFT = t.table("path.left");
        PATH_RIGHT = t.table("path.right");
        GUN_SHOTS = t.rows("gun.shots", 4);
        GLIDE_LEFT = t.table("glide.left");
        GLIDE_RIGHT = t.table("glide.right");
        DIR_BULLET = t.table("directed.bullet");
        DEBRIS = t.table("debris");
        TURRET5 = t.table("turret5");
        TURRET3 = t.table("turret3");
        L4_BOSS_PHASES = t.table("l4.boss.phases");
        L4_BOSS_STEP = t.table("l4.boss.step");
        L4_BOSS_FIRE = t.table("l4.boss.fire");
        L4_BOSS_SHOT = t.table("l4.boss.shot");
        COMMANDS_A = t.table("boss.commands.a");
        COMMANDS_B = t.table("boss.commands.b");
        SPREAD = t.table("spread");
        FROM_TABLE = t.table("from.table");
    }

    int run(int n, int at) {
        Enemy e = en.cur;
        return switch (n) {
            case 64 -> linkSpriteBoss(e);
            case 65 -> l2SpriteBoss(e, at);
            case 66 -> pathStep(e, at, PATH_LEFT);
            case 67 -> pathStep(e, at, PATH_RIGHT);
            case 68 -> jumpIfPlayerNear(e, at);
            case 69 -> hexBurst(e, 0x274);
            case 70 -> {
                e.setWord(0x4e, (e.word(0x4a) - e.word(0x4c)) & 15);
                yield CONTINUE;
            }
            case 71 -> driftFriction(e, at);
            case 72 -> treadFrame(e, at);
            case 73 -> fan(e, FAN4);
            case 74 -> fan(e, FAN3);
            case 75 -> playerCeilingFromY(e, at);
            case 76 -> beamBoss(e, at);
            case 77 -> rotatingLauncher(e, at);
            case 78 -> {
                g.beamObject = e;
                yield CONTINUE;
            }
            case 79 -> beamTip(e, at);
            case 80 -> followAnchor(e, at);
            case 81 -> armPod(e, at);
            case 82 -> cycleUntilOffscreen(e, at);
            case 83 -> aimFromArmList(e);
            case 84 -> armBossSpawnerL2(e, at);
            case 85 -> {
                g.setGlobal(LEVEL_END_REQUEST, 1);
                yield YIELD;
            }
            case 86 -> steppedGlide(e, 0x66, GLIDE_LEFT, GLIDE_RIGHT);
            case 87 -> {
                int r = en.val();
                int d = w(r - e.word(0x50) - e.word(0x4c));
                e.setWord(0x50, -d & 0x1e);
                yield CONTINUE;
            }
            case 88 -> fireDirBullet(e);
            case 89 -> hoverBob(e, at);
            case 90 -> debris(e);
            case 91 -> add3(e, -3);
            case 92 -> add3(e, 3);
            case 93 -> bandFollow(e, at);
            case 94 -> bandCoast(e, at);
            case 95 -> bandLeaderLeft(e);
            case 96 -> bandLeaderRight(e);
            case 97 -> bandMemberInit(e);
            case 98 -> turretTimed(e, at);
            case 99 -> accelerateAway(e, at);
            case 100 -> {                       // saves the map stream for the end of the reverse scroll
                g.display.saveStream();
                yield KILL;
            }
            case 101 -> startSlotSequence();
            case 102 -> claimSlot(e);
            case 103 -> {
                setGByte(e.word(0x54) & 0xffff, 1);
                yield CONTINUE;
            }
            case 104 -> claimSlotRandom(e);
            case 105 -> turret5Fire(e, at);
            case 106 -> l4SpriteBossPhases(e, at);
            case 107 -> {
                Player p = e.target;
                int dy = abs16(e.yi() - p.y);
                int dx = w(2 * abs16(e.xi() - p.x));
                if (w(dx - dy) < 0) {
                    en.pc += 2;
                    yield CONTINUE;
                }
                yield jumpOperand(0);
            }
            case 108 -> turret3Fire(e, at);
            case 109 -> {
                e.target = en.nearest(e);
                int c = g.randomC;
                c = w((c & 0xff00) | rorByte(c, 1));
                g.randomC = c;
                yield jumpOperand(w(c - 0x30) < 0 ? 2 : w(c - 0xd0) >= 0 ? 4 : 0);
            }
            case 110 -> {
                e.target = en.nearest(e);
                int d = w(e.xi() - e.target.x);
                yield jumpOperand(w(d - 0x1e) >= 0 ? 2 : w(d + 0x1e) < 0 ? 4 : 0);
            }
            case 111 -> countdown(e, 0x4a, at);
            case 112 -> fan4Down(e);
            case 113 -> bossCommandA(e, at);
            case 114 -> bossCommandB(e, at);
            case 115 -> hexBurst(e, 0x164);
            case 116 -> steppedGlide(e, 2, GLIDE_LEFT, GLIDE_RIGHT);
            case 117 -> {
                g.spriteBossBlock = 4;
                g.spriteBossOwner = e;
                g.spriteSplitLine = 0x8c;
                yield CONTINUE;
            }
            case 118 -> finalBoss(e, at);
            case 119 -> {
                int c = w(0x255 - g.scrollY);
                if (w(c - 236) >= 0) c = 236;
                g.screenYMax = c;
                e.energy = 10000;
                yield YIELD;
            }
            case 120 -> spawnFromTable(e);
            case 121 -> faceVelocity(e, at);
            case 122 -> {                       // as routine 35, with the second sprite block
                g.spriteBossBlock = 4;
                g.spriteBossOwner = e;
                g.spriteSplitLine = -1;
                g.borderSprites = Game.BORDER_SPRITES_SIDES;
                yield CONTINUE;
            }
            case 123 -> armBossSpawnerL4(e, at);
            case 124 -> {
                e.setWord(0x10, gw(SCRATCH));
                e.setWord(0x14, gw(SCRATCH + 2));
                yield loop(at);
            }
            case 125 -> screenExplosion(e);
            case 126 -> spiralExplosion(e);
            default -> throw new IllegalArgumentException("script routine " + n);
        };
    }

    // =============================================================================================
    // helpers

    private int gw(int off) {
        return g.global(off);
    }

    private void sgw(int off, int v) {
        g.setGlobal(off, v);
    }

    /** Byte of the globals (even number = high byte of the word). */
    private int gByte(int off) {
        int v = g.global(off & ~1);
        return ((off & 1) == 0 ? v >> 8 : v) & 0xff;
    }

    private void setGByte(int off, int b) {
        int v = g.global(off & ~1);
        v = (off & 1) == 0 ? (v & 0xff) | (b & 0xff) << 8 : (v & 0xff00) | (b & 0xff);
        g.setGlobal(off & ~1, v);
    }

    /** Byte of an object field (even number = high byte of the word). */
    private static int eByte(Enemy e, int off) {
        int v = e.word(off & ~1);
        return ((off & 1) == 0 ? v >> 8 : v) & 0xff;
    }

    private static void setEByte(Enemy e, int off, int b) {
        int v = e.word(off & ~1);
        v = (off & 1) == 0 ? (v & 0xff) | (b & 0xff) << 8 : (v & 0xff00) | (b & 0xff);
        e.setWord(off & ~1, v);
    }

    /** Cursor back onto the calling opcode: the routine runs again next tick. */
    private int loop(int at) {
        en.pc = at;
        return YIELD;
    }

    /** Jumps to the jump-target operand at {@code idx} bytes past the cursor. */
    private int jumpOperand(int idx) {
        en.pc = en.target(lv.s16(en.pc + idx));
        return CONTINUE;
    }

    /** Field -= 1; non-zero: run again next tick, zero: yield past the routine. */
    private int countdown(Enemy e, int field, int at) {
        int t = w(e.word(field) - 1);
        e.setWord(field, t);
        return t != 0 ? loop(at) : YIELD;
    }

    private static int abs16(int v) {
        return w(Math.abs(w(v)));
    }

    private static int muls(int a, int b) {
        return w(a) * w(b);
    }

    private static int rorByte(int v, int n) {
        v &= 0xff;
        return ((v >>> n) | (v << (8 - n))) & 0xff;
    }

    /** The word with only its low byte rotated right. */
    private static int rorLowByte(int v, int n) {
        return (v & 0xff00) | rorByte(v, n);
    }

    private static int dir16(int d0, int d1) {
        return Enemies.dirToVector(w(d0), w(d1), 0);
    }

    private Player pickLowerPlayer() {
        Player p1 = g.players[0], p2 = g.players[1];
        if (g.gameMode == 0xc0) return w(p1.y - p2.y) < 0 ? p1 : p2;
        return (g.gameMode & 0x80) != 0 ? p1 : p2;
    }

    private Enemy spawn(int x, int y, int type, int flags) {
        return en.create(w(x), w(y), type, flags, 0);
    }

    private static void setVelocity(Enemy c, int vx, int vy) {
        if (c == null) return;                  // pool empty: nothing to write
        c.vx = vx;
        c.vy = vy;
    }

    // =============================================================================================
    // level 1 / 2

    private int linkSpriteBoss(Enemy e) {
        g.spriteBossBlock = 4;
        g.spriteBossOwner = e;
        g.spriteBossResets++;
        return CONTINUE;
    }

    /** #65: level 2 sprite boss (intro, phase counter, side units, attack patterns). */
    private int l2SpriteBoss(Enemy e, int at) {
        int sig = gw(SPAWN_SIGNAL);
        sgw(SPAWN_SIGNAL, 0);
        // the unit type tests shift a register whose high word is left by the previous spawn: tracked here
        int d4 = sig & 0xffff;
        if (w(gw(BOSS_PHASE) - 0x2000) < 0) {
            if (sig == 0x3000) {
                e.setWord(0x54, 0x100c);
                sgw(BOSS_PART2, gw(BOSS_PART2) - 1);
            } else if (sig != 0x1000) {
                int t = w(e.word(0x54) - 1);
                e.setWord(0x54, t);
                if (t > 0 && (t & 3) == 0) {
                    if (t == 0x1000) e.setWord(0x54, ((rorLowByte(g.randomC, 5) & 0xffff) >>> 2) + 0x28);
                    else if (t > 0x1000) sgw(BOSS_PART2, gw(BOSS_PART2) - 1);
                    else if (t == 12) {
                        sgw(SPAWN_SIGNAL, 0x5000);
                        sgw(BOSS_PART2, gw(BOSS_PART2) + 1);
                    } else if (t < 12) sgw(BOSS_PART2, gw(BOSS_PART2) + 1);
                }
            }
        } else {
            int ctr = gw(BOSS_PHASE);
            if (w(ctr - 0x2900) < 0) {
                ctr = w(ctr + 0x10);
                sgw(BOSS_PHASE, ctr);
                if (ctr >= 0x2800) {
                    if ((ctr & 0x30) == 0) sgw(BOSS_PART2, gw(BOSS_PART2) + 1);
                } else if (ctr >= 0x27f0) {
                    sgw(SPAWN_SIGNAL, 10000);           // the turrets start firing
                }
            }
        }
        // side units
        if (!(w(g.bossEnergy - 0x6a4) < 0 && (gw(BOSS_PHASE) & 0xf) == 0)) {
            int t = w(e.word(0x50) - 1);
            e.setWord(0x50, t);
            if (t == 0) {
                if (gw(SPAWN_SIGNAL) != 0) {
                    e.setWord(0x50, t + 1);             // a message is pending: retry next tick
                } else {
                    e.setWord(0x50, ((rorLowByte(g.randomC, 4) & 0xffff) >>> 1) + 0x23);
                    sgw(SPAWN_SIGNAL, 0x2000);
                    d4 = ((d4 & 0xffff0000) | (g.randomB & 0xffff)) >>> 4;
                    int type = w(d4) > 0x555 || w(gw(BOSS_PHASE) - 0x2000) < 0 ? 0x23c : 0x254;
                    Enemy c = spawn(e.xi() - 0x2e, e.yi() + 0x28, type, 0x1c0);
                    // the spawn leaves the clip long of the type record in the register
                    d4 = c == null ? 0 : lv.u32(lv.typeRecord(type) + 4);
                }
            }
            t = w(e.word(0x52) - 1);
            e.setWord(0x52, t);
            if (t == 0) {
                if (gw(SPAWN_SIGNAL) != 0) {
                    e.setWord(0x52, t + 1);
                } else {
                    e.setWord(0x52, ((rorLowByte(g.randomC, 3) & 0xffff) >>> 1) + 0x23);
                    sgw(SPAWN_SIGNAL, 0x4000);
                    d4 = ((d4 & 0xffff0000) | (g.randomB & 0xffff)) >>> 4;
                    int type = w(d4) >= 0xaab && w(g.bossEnergy - 0x7d0) >= 0 ? 0x258 : 0x240;
                    spawn(e.xi() + 0x2e, e.yi() + 0x28, type, 0x1c0);
                }
            }
        }
        // attack pattern
        int old = e.word(0x4c) & 0xffff;
        int t4c = w(old - 1);
        e.setWord(0x4c, t4c);
        boolean choose;
        if (old == 0) {
            e.setWord(0x4e, w(-0x40 - g.randomC) >> 2);
            choose = true;
        } else if (t4c < 0) {
            choose = true;
        } else {
            choose = false;
            if ((t4c & 3) == 0) attackPattern(e, e.word(0x4e), t4c);
        }
        if (choose && w(e.word(0x4e) - e.word(0x4c)) >= 0) {
            if (gw(SPAWN_SIGNAL) != 0) {
                e.setWord(0x4c, e.word(0x4c) + 1);
            } else {
                int p = g.randomC & 0x18;
                int q = gw(BOSS_PHASE) & 3;
                if (q == 3) {
                    e.setWord(0x4c, 0);
                    e.setWord(0x4e, 0x7000);
                } else {
                    if (q != 0) p = (p & 8) + (q == 1 ? 0x10 : 0);
                    e.setWord(0x4c, 100);
                    e.setWord(0x4e, p);
                    sgw(SPAWN_SIGNAL, 0x8000 + (p >> 3));
                }
            }
        }
        e.setWord(0x14, e.yi() + 1);
        return loop(at);
    }

    private void attackPattern(Enemy e, int pattern, int t) {
        switch (pattern) {
            case 0x00 -> openPart(e, t, BOSS_PART0, 0, false);
            case 0x08 -> openPart(e, t, BOSS_PART0, 0, true);
            case 0x10 -> openPart(e, t, BOSS_PART1, 1, false);
            case 0x18 -> openPart(e, t, BOSS_PART1, 1, true);
            default -> { }
        }
    }

    /** Opens a boss part over the first ticks of the 100-tick countdown and closes it at the end. */
    private void openPart(Enemy e, int t, int part, int bit, boolean late) {
        if (!late && t <= 8) {
            sgw(part, (t & 0xffff) >>> 2);
        } else if (late && t <= 14) {
            int v = (w(t - 6) & 0xffff) >>> 2;
            sgw(part, v);
            if (v == 0) e.setWord(0x4c, 0);
        } else if (w(t - 0x5c) >= 0) {
            sgw(part, (w(100 - t) & 0xffff) >>> 2);
        } else if ((gByte(BOSS_PHASE + 1) >> bit & 1) != 0) {
            e.setWord(0x4c, 0);                         // stop early
        }
    }

    private final int[] PATH_LEFT;
    private final int[] PATH_RIGHT;

    /** #66 / #67: one step of a path table (1/256 px), counted by 0x4c. */
    private int pathStep(Enemy e, int at, int[] path) {
        int i = e.word(0x4e);
        e.setWord(0x4e, i + 4);
        int k = w(i) >> 1;
        e.x += path[k] << 8;
        e.y += path[k + 1] << 8;
        return countdown(e, 0x4c, at);
    }

    /** #68: jumps when a player is within about 75 px of the displayed position. */
    private int jumpIfPlayerNear(Enemy e, int at) {
        int m = g.gameMode;
        if ((m & 0x80) != 0 && near(e, g.players[0])) return jumpOperand(0);
        if (((m << 1) & 0xff) != 0 && near(e, g.players[1])) return jumpOperand(0);
        int t = w(e.word(0x4c) - 1);
        e.setWord(0x4c, t);
        if (t != 0) return loop(at);
        en.pc += 2;
        return YIELD;
    }

    private static boolean near(Enemy e, Player p) {
        int a = abs16(p.x - e.dispXi()), b = abs16(p.y - e.dispYi());
        if (w(b - a) < 0) {
            int t = a;
            a = b;
            b = t;
        }
        return w(b + ((a & 0xffff) >>> 1)) <= 75;
    }

    /** {vx, vy} of the six bullets: constants of the routine, not a table of the executable. */
    private static final int[] HEX = {0x600, 0, 0x300, 0x532, -0x300, 0x532, -0x600, 0, -0x300, -0x532, 0x300, -0x532};

    /** #69 / #115: six bullets in a hexagon (velocity through the next-spawn globals, tail insert). */
    private int hexBurst(Enemy e, int type) {
        int x = e.dispXi(), y = e.dispYi();
        for (int i = 0; i < HEX.length; i += 2) {
            g.nextSpawnVX = HEX[i];
            g.nextSpawnVY = HEX[i + 1];
            spawn(x, y, type, 3);
        }
        return CONTINUE;
    }

    /** #71: friction 207/256 per tick, dies off the play window. */
    private int driftFriction(Enemy e, int at) {
        int old = e.vx;
        e.vx = muls(e.vx, 207) >> 8;
        e.x += old << 8;
        int sx = e.xi() - 58;
        if (sx <= 0 || w(w(sx) - 268) >= 0) return KILL;
        old = e.vy;
        e.vy = muls(e.vy, 207) >> 8;
        e.y += old << 8;
        int sy = w(w(e.yi() - g.scrollY) + 6);
        if (sy < 0 || w(sy - 268) >= 0) return KILL;
        return countdown(e, 0x58, at);
    }

    /** #72: tank tread frame (487..492) following the vertical motion. */
    private int treadFrame(Enemy e, int at) {
        int y = e.yi();
        int f = w(y - e.word(0x4e));
        e.setWord(0x4e, y);
        f = w(f + e.word(0x4a));
        while (w(f - 0x1e7) < 0) f = w(f + 6);
        while (f > 0x1ec) f = w(f - 6);
        e.setWord(0x4a, f);
        return countdown(e, 0x4c, at);
    }

    /** {dx, dy, vx, vy} per bullet: constants of the routines, not tables of the executable. */
    private static final int[] FAN4 = {5, -3, 0x10b, -0x5e9, 10, 0, 0x300, -0x532, -10, 0, -0x300, -0x532,
        -5, -3, -0x10b, -0x5e9};
    private static final int[] FAN3 = {8, -5, 0x20d, -0x5a3, -8, -5, -0x20d, -0x5a3, 0, 0, 0, -0x600};

    /** #73 / #74: upward fans of bullets (tail insert, processed this tick). */
    private int fan(Enemy e, int[] t) {
        int x = e.dispXi(), y = w(e.dispYi() - 20);
        for (int i = 0; i < t.length; i += 4) {
            g.nextSpawnVX = t[i + 2];
            g.nextSpawnVY = t[i + 3];
            spawn(x + t[i], y + t[i + 1], 0x2c, 3);
        }
        return CONTINUE;
    }

    /** #75: the players cannot fly above the boss bottom. */
    private int playerCeilingFromY(Enemy e, int at) {
        en.word();
        int k = en.word();
        int c = w(e.yi() - g.scrollY - k);
        if (w(c - 236) >= 0) c = 236;
        g.screenYMax = c;
        int t = w(e.word(0x5a) - 1);
        e.setWord(0x5a, t);
        return t != 0 ? loop(at) : YIELD;
    }

    // ---- #76 level 2 wavy-beam boss

    /** Gun shots by frame (odd frames 0x101..0x113): dx, dy, vx, vy. */
    private final int[][] GUN_SHOTS;

    private int beamBoss(Enemy e, int at) {
        // homing units
        int t58 = w(e.word(0x58) - 1);
        e.setWord(0x58, t58);
        if (t58 < 0) {
            if (w(t58 + 0x40) < 0) {
                e.setWord(0x58, 100);
            } else if ((t58 & 7) == 0) {
                Player p1 = g.players[0], p2 = g.players[1];
                Player p = w(p1.y - p2.y) < 0 ? p2 : p1;    // larger world y, game mode not checked
                if (w(w(p.y - e.yi()) - 7) >= 0) {
                    Enemy c = spawn(e.dispXi(), e.dispYi() - 10, 0x284, 0x4003);
                    if (c != null) c.target = p;
                }
            }
        }
        // guns
        int ph = w(e.word(0x50) - 1);
        e.setWord(0x50, ph);
        if (ph < 0) {
            gunsAim(e, ph);
        } else if (ph == 0) {
            e.setWord(0x54, 10);
            e.setWord(0x56, 10);
            e.setWord(0x52, -w(g.randomC + 0x78));
        } else if (w(ph - 100) < 0 && w(ph - 15) >= 0) {
            gunsSweep(e, ph);
        }
        e.setWord(0x14, e.yi() + 1);
        return loop(at);
    }

    private void gunsAim(Enemy e, int ph) {
        if (ph < e.word(0x52) && (e.word(0x4a) & 1) == 0 && (e.word(0x4c) & 1) == 0) {
            e.setWord(0x50, 0x82);
            e.setWord(0x52, 0);
            return;
        }
        Player p1 = g.players[0], p2 = g.players[1];
        int m = g.gameMode;
        // left gun
        if ((e.word(0x4a) & 1) != 0) {
            e.setWord(0x4a, e.word(0x4a) - 1);
            e.setWord(0x54, 20);
        } else {
            int old = e.word(0x54);
            e.setWord(0x54, old - 1);
            if (old <= 1) {
                e.setWord(0x54, 15);
                e.setWord(0x4a, e.word(0x4a) + 1);
                gunShot(e, e.word(0x4a));
            } else if (w(old - 1) == 6) {
                int dx = w(e.dispXi() - 0x22), dy = w(e.dispYi() - 0x17);
                Player p = p1;
                if (m == 0xc0) {
                    if (w(dx - p2.x) >= 0 && w(dy - p2.y) >= 0) p = p2;
                } else if ((m & 0x80) == 0) {
                    p = p2;
                }
                int d = dir16(dx - p.x, dy - p.y);
                if (w(d - 8) >= 0) d = 0;
                if (d > 4) d = 4;
                if (stepGun(e, 0x4a, 0x100 + 2 * d)) e.setWord(0x54, 10);     // aligned: goes on to fire
            }
        }
        // right gun
        if ((e.word(0x4c) & 1) != 0) {
            e.setWord(0x4c, e.word(0x4c) - 1);
            e.setWord(0x56, 20);
            return;
        }
        int old = e.word(0x56);
        e.setWord(0x56, old - 1);
        if (old <= 1) {
            e.setWord(0x56, 15);
            e.setWord(0x4c, e.word(0x4c) + 1);
            gunShot(e, e.word(0x4c));
        } else if (w(old - 1) == 6) {
            int dx = w(e.dispXi() + 0x16), dy = w(e.dispYi() - 0x18);
            Player p = p2;
            if (m == 0xc0) {
                if (w(dx - p1.x) < 0 && w(dy - p1.y) >= 0) p = p1;
            } else if ((m & 0x80) != 0) {
                p = p1;
            }
            int d = -dir16(dx - p.x, dy - p.y) & 15;
            if (w(d - 8) >= 0) d = 0;
            else if (w(d - 4) >= 0) d = 4;
            if (stepGun(e, 0x4c, 0x10a + 2 * d)) e.setWord(0x56, 10);
        }
    }

    /** Turns a gun one step toward {@code want}; false when it is already there. */
    private static boolean stepGun(Enemy e, int field, int want) {
        int cur = e.word(field);
        int diff = w(want - cur);
        if (diff == 0) return false;
        e.setWord(field, cur + (diff < 0 ? -2 : 2));
        return true;
    }

    /** Positive phase 15..99: scripted back-and-forth sweep of both guns. */
    private void gunsSweep(Enemy e, int ph) {
        int k = ph & 3;
        boolean right;
        if (ph > 0x54) {
            right = k == 2;
        } else if (k == 0) {
            if (eByte(e, 0x52) != 0) {
                e.setWord(0x4a, e.word(0x4a) + 2);
                if (e.word(0x4a) == 0x10a) {
                    e.setWord(0x4a, 0x106);
                    setEByte(e, 0x52, ~eByte(e, 0x52));
                }
            } else {
                e.setWord(0x4a, e.word(0x4a) - 2);
                if (e.word(0x4a) == 0xfe) {
                    e.setWord(0x4a, 0x102);
                    setEByte(e, 0x52, ~eByte(e, 0x52));
                }
            }
            right = false;
        } else if (k == 3) {
            right = false;
        } else if (k == 2) {
            e.setWord(0x4a, e.word(0x4a) + 1);
            gunShot(e, e.word(0x4a));
            right = true;
        } else {
            e.setWord(0x4a, e.word(0x4a) - 1);
            right = false;
        }
        if (right) {
            if (eByte(e, 0x53) != 0) {
                e.setWord(0x4c, e.word(0x4c) + 2);
                if (e.word(0x4c) == 0x114) {
                    e.setWord(0x4c, 0x110);
                    setEByte(e, 0x53, ~eByte(e, 0x53));
                }
            } else {
                e.setWord(0x4c, e.word(0x4c) - 2);
                if (e.word(0x4c) == 0x108) {
                    e.setWord(0x4c, 0x10c);
                    setEByte(e, 0x53, ~eByte(e, 0x53));
                }
            }
            return;
        }
        if (k == 1) {
            e.setWord(0x4c, e.word(0x4c) + 1);
            gunShot(e, e.word(0x4c));
        } else if (k == 0) {
            e.setWord(0x4c, e.word(0x4c) - 1);
        }
    }

    private void gunShot(Enemy e, int frame) {
        int i = w(frame - 0x101);
        if ((i & 1) != 0 || i < 0 || i >> 1 >= GUN_SHOTS.length) {
            throw new IllegalStateException("beam boss gun frame 0x" + Integer.toHexString(frame));
        }
        int[] s = GUN_SHOTS[i >> 1];
        g.nextSpawnVX = s[2];
        g.nextSpawnVY = s[3];
        spawn(e.dispXi() + s[0], e.dispYi() + s[1], 0x2c, 0x4003);
    }

    /** #77: rotating launcher, fires at four points of its turn. */
    private int rotatingLauncher(Enemy e, int at) {
        e.y += 0x1800;
        int o = e.word(0x4c);
        e.setWord(0x4e, o);
        int p = (o + 16) & 0x7fc;
        e.setWord(0x4c, p);
        e.setWord(0x4a, e.word(0x50) | w(p + p));
        if (crossed(p, o, 0xc0)) return launcherBits(e, at, 4);
        if (!lt16(p, 0x160)) {
            if (lt16(o, 0x160)) return launcherBits(e, at, 2);
            if (crossed(p, o, 0x200)) return launcherShot(e, at, ~4, -14, -52);
            if (crossed(p, o, 0x300)) return launcherShot(e, at, ~2, 5, -54);
            if (crossed(p, o, 0x4c0)) return launcherBits(e, at, 4);
            if (!lt16(p, 0x560) && lt16(o, 0x560)) return launcherBits(e, at, 2);
        }
        if (crossed(p, o, 0x600)) return launcherShot(e, at, ~2, 14, -52);
        if (crossed(p, o, 0x700)) return launcherShot(e, at, ~4, -5, -54);
        return loop(at);
    }

    private static boolean lt16(int a, int b) {
        return w(a - b) < 0;
    }

    private static boolean crossed(int p, int o, int l) {
        return !lt16(p, l) && lt16(o, l);
    }

    private int launcherBits(Enemy e, int at, int bits) {
        e.setWord(0x50, e.word(0x50) | bits);
        return loop(at);
    }

    private int launcherShot(Enemy e, int at, int keep, int dx, int dy) {
        e.setWord(0x50, e.word(0x50) & keep);
        spawn(e.dispXi() + dx, e.dispYi() + dy, 0x28c, 0x4003);
        return loop(at);
    }

    /** #79: tip of the wavy beam, following the beam boss and its sway. */
    private int beamTip(Enemy e, int at) {
        Enemy b = g.beamObject;
        if (b == null) return KILL;
        int bx = w(b.dispXi() - 23), by = w(b.dispYi() - 14);
        int ext = e.word(0x4a);
        if (ext != 45) {
            ext = w(ext + 1);
            if (lt16(ext, 0x2b)) {
                ext = w(ext + 1);
                if (lt16(ext, 0x26)) {
                    ext = w(ext + 1);
                    if (ext == 24) e.flags = 0x85;
                }
            }
            e.setWord(0x4a, ext);
        }
        e.setWord(0x14, by - ext);
        int x = bx;
        int n = w(ext - 19);
        if (n >= 0) {
            int sway = w(g.tables.cos(b.word(0x5a))) >> 5;
            int a = 0x2000;
            int acc = (bx << 16) | 0x8000;
            for (int i = n; i >= 0; i--) {
                a = w(a + sway);
                acc += g.tables.cos(((a & 0xffff) >>> 5) << 1) << 3;
            }
            x = acc >> 16;
        }
        e.setWord(0x10, x);
        return loop(at);
    }

    /** #80: stays on the arm boss anchor, lingers when the boss bar is full. */
    private int followAnchor(Enemy e, int at) {
        e.setWord(0x10, gw(ARM_ANCHOR_X));
        e.setWord(0x14, gw(ARM_ANCHOR_Y));
        if (g.bossMax == g.bossEnergy) {
            int t = w(e.word(0x4c) - 1);
            e.setWord(0x4c, t);
            if (t == 0) return KILL;
        }
        return loop(at);
    }

    /** #81 (no level uses it): pod carried by the arm boss, then launched from a hand. */
    private int armPod(Enemy e, int at) {
        int state = e.word(0x4a);
        if (!lt16(state, 1) && state != 1) {
            int side = e.word(0x54);
            if (side == 0) {
                e.setWord(0x10, gw(SCRATCH + 0x0c) + 0x23);
                e.setWord(0x14, gw(SCRATCH + 0x0e) + 0xa);
            } else {
                e.setWord(0x10, gw(SCRATCH + 0x1e) - 0x23);
                e.setWord(0x14, gw(SCRATCH + 0x20) + 0xa);
            }
            e.setWord(0x4e, e.word(0x4e) + 1);
            if (e.word(0x4e) != 3) return loop(at);
            e.setWord(0x14, e.yi() - 0x14);
            int vx = w(((g.randomB & 0xffff) * 11) >>> 8) - 0x200;
            int vy = w(-w(g.randomC << 2) + 0xfa00);
            if (side == 0) vx = -vx;
            e.vx = vx;
            e.vy = vy;
            return YIELD;
        }
        if (lt16(state, 1)) {
            if (e.word(0x4c) != 0x10) {
                e.setWord(0x4c, e.word(0x4c) + 3);
                if (e.word(0x4c) > 0x10) e.setWord(0x4c, 0x10);
            }
        } else if (e.word(0x4c) != 0x20) {
            e.setWord(0x4c, e.word(0x4c) + 1);
            if (e.word(0x4c) != 0x11) {
                e.setWord(0x4c, e.word(0x4c) + 2);
                if (e.word(0x4c) > 0x20) e.setWord(0x4c, 0x20);
            }
        }
        if (g.bossEnergy == 5000) return KILL;
        if (gw(BOSS_PHASE) == 0x7740 || gByte(BOSS_PHASE) == 0x78) {
            e.setWord(0x4a, e.word(0x4a) + 1);
            if (e.word(0x4a) == 2) {
                e.flags = 0x80;
                if (gw(BOSS_PHASE) != 0x7880) e.setWord(0x54, 1);
            }
        }
        e.setWord(0x10, gw(ARM_ANCHOR_X));
        e.setWord(0x14, gw(ARM_ANCHOR_Y) + 0x1c - e.word(0x4c));
        return loop(at);
    }

    /** #82: 4-frame animation until off screen. */
    private int cycleUntilOffscreen(Enemy e, int at) {
        int sx = w(e.xi() - ((g.scrollX & 0xffff) >>> 1)) + 6;
        if (sx <= 0 || !lt16(sx, 0x10c)) return KILL;
        int sy = w(w(e.yi() - g.scrollY) + 6);
        if (sy < 0 || !lt16(sy, 0x10c)) return KILL;
        e.setWord(0x52, e.word(0x52) + 1);
        e.setWord(0x50, (((e.word(0x52) & 0xffff) >>> 1) & 3) + e.word(0x4e));
        e.animTimer = 1;
        return loop(at);
    }

    /** #83: half the vector of the current arm segment (entries of 6 bytes: x, y, frame). */
    private int aimFromArmList(Enemy e) {
        int p = g.listCursor;
        e.setWord(0x52, w(gw(p) - gw(p - 6)) >> 1);
        e.setWord(0x54, w(gw(p + 2) - gw(p - 4)) >> 1);
        return YIELD;
    }

    private int armBossSpawnerL2(Enemy e, int at) {
        if (gw(ARM_LIST_FRAME0) == 0) return KILL;
        int t = w(e.word(0x4a) - 1);
        e.setWord(0x4a, t);
        if (t < 0) {
            e.setWord(0x4a, ((g.randomB & 0xff) >>> 1) + 70);
            int x = (g.randomB < 0 ? 266 : 110) + (g.randomC & 7);
            spawn(x, g.scrollY + 285, 0x2a8, 0xaf);
        }
        return loop(at);
    }

    // =============================================================================================
    // level 4 / boss

    private final int[] GLIDE_LEFT;
    private final int[] GLIDE_RIGHT;

    /** #86 / #116: stepped glide, phase 0x4a in [base, base + 6) moves left, [base + 6, base + 12) right. */
    private int steppedGlide(Enemy e, int base, int[] left, int[] right) {
        int ph = e.word(0x4a);
        int[] t;
        int first;
        if (lt16(ph, base + 6)) {
            ph = w(ph + 1);
            if (ph == base + 6) ph = base;
            t = left;
            first = base;
        } else {
            ph = w(ph + 1);
            if (ph == base + 12) ph = base + 6;
            t = right;
            first = base + 6;
        }
        e.setWord(0x4a, ph);
        int k = 2 * w(ph - first);
        e.setWord(0x10, e.xi() + t[k]);
        e.setWord(0x14, e.yi() + t[k + 1]);
        return CONTINUE;
    }

    private final int[] DIR_BULLET;

    /** #88: a bullet in the facing direction (16 directions, facing in 0x4c relative to the operand). */
    private int fireDirBullet(Enemy e) {
        Enemy c = spawn(e.xi(), e.yi(), 0, 0x4003);    // created before the operand is read
        int d = e.word(0x4c);
        int base = en.val();
        int i = w(w(d - base) << 2);
        if (c == null) return CONTINUE;
        if ((i & 7) != 0 || i < 0 || i >> 2 >= DIR_BULLET.length) {
            throw new IllegalStateException("direction bullet index " + i);
        }
        c.vx = DIR_BULLET[i >> 2];
        c.vy = DIR_BULLET[(i >> 2) + 1];
        c.setWord(0x4a, ((i & 0xffff) >>> 3) + 0x1ef);
        return CONTINUE;
    }

    /** Volume target of the object's own sound, if its channel still plays it. */
    private void ownVolumeTarget(Enemy e, int v) {
        if (g.sound.owns(e.soundChannel, e.soundSeq)) g.sound.owned(e.soundChannel).volTarget = v;
    }

    /** #89: hovering bob (vertical speed toward a target by the direction bits of 0x59). */
    private int hoverBob(Enemy e, int at) {
        int d1, bit;
        if (e.word(0x52) != 0) {
            d1 = w(e.word(0x52) - 1);
            e.setWord(0x52, d1);
            bit = 0;
        } else {
            ownVolumeTarget(e, 4);                      // the engine sound fades
            int t = w(e.word(0x54) - 1);
            e.setWord(0x54, t);
            if (t >= 0) return bobCountdown(e, at);
            int t56 = w(e.word(0x56) - 1);
            e.setWord(0x56, t56);
            if (t56 == 0) return KILL;
            d1 = 100;
            bit = 4;
        }
        ownVolumeTarget(e, 0x38);
        int vy = e.vy;
        if ((eByte(e, 0x59) >> bit & 1) != 0) {
            if (lt16(d1, 0x20)) {
                if (vy != 0) e.vy = vy + 8;
            } else if (vy != -0x100) {
                e.vy = vy - 0x10;
            }
        } else {
            if (lt16(d1, 0x20)) e.vy = vy - 8;
            else if (vy != 0x100) e.vy = vy + 0x10;
        }
        int oldY = e.yi();
        e.y += e.vy << 8;
        int dy = w(oldY - e.yi());
        if (dy > 0) {
            e.setWord(0x4a, e.word(0x4a) - 1);
            if (e.word(0x4a) == 0x71) e.setWord(0x4a, 0x74);
        } else if (dy < 0) {
            e.setWord(0x4a, e.word(0x4a) + 1);
            if (e.word(0x4a) == 0x75) e.setWord(0x4a, 0x72);
        }
        return bobCountdown(e, at);
    }

    private int bobCountdown(Enemy e, int at) {
        int t = w(e.word(0x4e) - 1);
        e.setWord(0x4e, t);
        if (t != 0) return loop(at);
        e.setWord(0x4e, 28);
        return CONTINUE;
    }

    private final int[] DEBRIS;

    private int debris(Enemy e) {
        int x = e.xi(), y = e.yi();
        for (int i = 0; i < DEBRIS.length; i += 2) {
            setVelocity(spawn(x, y, 0x15c, 0x4003), DEBRIS[i], DEBRIS[i + 1]);
        }
        return CONTINUE;
    }

    private static int add3(Enemy e, int d) {
        e.setWord(0x4a, e.word(0x4a) + d);
        e.setWord(0x4c, e.word(0x4c) + d);
        e.setWord(0x4e, e.word(0x4e) + d);
        return CONTINUE;
    }

    /** True when x is inside the band window [0x56, 0x50). */
    private static boolean inBand(Enemy e) {
        int x = e.xi();
        return w(x - e.word(0x50)) < 0 && w(x - e.word(0x56)) >= 0;
    }

    /** #93: band member moving with the leader; hittable only inside the window. */
    private int bandFollow(Enemy e, int at) {
        int v = gw(BAND_VX);
        if (v == w(0x8000)) return CONTINUE;
        e.setWord(0x36, v);
        e.x += e.word(0x36) << 8;
        if (inBand(e)) {
            e.flags &= 0xfff9;
            e.setWord(0x4e, e.word(0x4c));
        } else {
            e.setWord(0x4e, e.word(0x4a));
            e.flags |= 6;
        }
        return loop(at);
    }

    /** #94: band member coasting to a stop once the leader is gone. */
    private int bandCoast(Enemy e, int at) {
        sgw(BAND_VX, 0x8000);
        int v = e.word(0x36);
        if (w(v - 0x20) >= 0 || w(v + 0x28) < 0) {
            int d = v * 240 + 0x7c;
            e.x += d;
            e.setWord(0x36, d >> 8);
            int x = e.xi();
            if (w(x - e.word(0x50)) >= 0 || w(x - e.word(0x56)) < 0) {
                e.flags |= 6;
                e.setWord(0x4e, e.word(0x4a));
            } else {
                e.setWord(0x4e, e.word(0x4c));
                if (e.energy != 0) e.flags &= 0xfff9;
            }
        } else {
            e.flags |= 6;
            e.setWord(0x4e, e.word(0x4a));
            if (inBand(e)) {
                e.setWord(0x4e, e.word(0x4c));
                if (e.energy != 0) e.flags &= 0xfff9;
            }
        }
        return loop(at);
    }

    private int bandLeaderLeft(Enemy e) {
        e.setWord(0x50, e.word(0x50) + e.word(0x56));
        sgw(SPAWN_SIGNAL, 0);
        bandWindow(e);
        e.setWord(0x4a, 0xa7);
        e.setWord(0x4c, 0x99);
        e.setWord(0x4e, 0xa7);
        e.setWord(0x10, e.xi() - 0x180);
        e.setWord(0x36, 0x200);                 // low word of vx only
        return CONTINUE;
    }

    private int bandLeaderRight(Enemy e) {
        e.setWord(0x56, e.word(0x56) + e.word(0x50));
        sgw(SPAWN_SIGNAL, 1);
        bandWindow(e);
        e.setWord(0x4a, 0xa8);
        e.setWord(0x4c, 0x9a);
        e.setWord(0x4e, 0xa8);
        e.setWord(0x10, e.xi() + 0x180);
        e.vx = -0x200;
        return CONTINUE;
    }

    private void bandWindow(Enemy e) {
        sgw(BOSS_PART0, e.word(0x50));
        sgw(BOSS_PART1, e.word(0x56));
        e.clipXLow = w(e.word(0x56) + 0x18);
        e.clipXHigh = w(e.word(0x50) - 0x18);
    }

    private int bandMemberInit(Enemy e) {
        e.setWord(0x50, gw(BOSS_PART0));
        e.setWord(0x56, gw(BOSS_PART1));
        e.clipXLow = w(e.word(0x56) + 0x18);
        e.clipXHigh = w(e.word(0x50) - 0x18);
        e.setWord(0x10, e.xi() + (gw(SPAWN_SIGNAL) != 0 ? 0x180 : -0x180));
        return CONTINUE;
    }

    /** #98: 3-frame turret aiming at the lower player, with a recoil wobble. */
    private int turretTimed(Enemy e, int at) {
        int t = w(e.word(0x5a) - 1);
        e.setWord(0x5a, t);
        if (t >= 0) {
            e.setWord(0x52, e.word(0x52) + ((t & 1) != 0 ? -1 : 1));
        } else if (w(t + 4) < 0) {
            if (g.gameMode == 0) {
                e.setWord(0x5a, 0);
            } else {
                Player p = pickLowerPlayer();
                int dy = abs16(p.y - e.yi());
                int dx2 = w((p.x - e.xi()) * 2);
                int f = 0x9e;
                if (dx2 >= 0) {
                    if (w(dy - dx2) < 0) f = 0xa2;
                } else {
                    dx2 = w(-dx2);
                    if (w(dy - dx2) < 0) f = 0xa0;
                }
                int diff = w(f - e.word(0x52));
                if (diff == 0) {
                    if (e.word(0x5a) == -9) {
                        e.setWord(0x5a, 6);
                        if (w(p.y - e.yi()) >= 0) e.setWord(0x5a, -10);
                    }
                } else {
                    e.setWord(0x52, e.word(0x52) + (diff > 0 ? 2 : -2));
                    e.setWord(0x5a, 0);
                }
            }
        }
        return countdown(e, 0x54, at);
    }

    /** #99: accelerates (266/256 per tick, slight upward pull), dies off screen. */
    private int accelerateAway(Enemy e, int at) {
        int old = e.vx;
        e.vx = muls(e.vx, 266) >> 8;
        e.x += old << 8;
        int xw = e.xi();
        if (xw + 0x12 <= 0 || w(w(xw + 0x12) - 0x1a4) >= 0) return KILL;
        old = e.vy;
        e.vy = muls(e.vy - 8, 266) >> 8;
        e.y += old << 8;
        int yw = w(w(e.yi() - g.scrollY) + 0x12);
        if (yw < 0 || w(yw - 0x124) >= 0) return KILL;
        return countdown(e, 0x58, at);
    }

    // ---- level 3 formation slots (bytes of the shared block)

    private int startSlotSequence() {
        g.bossBarState = 1;
        g.bossMax = 60;
        g.bossEnergy = 0;
        g.listCursor = SCRATCH;
        g.savedSpawnPointer = g.spawnPointer;
        return KILL;
    }

    /** #102: claims the next slot; already destroyed: jump. The slot is kept in field 0x54 (0x52 = 0). */
    private int claimSlot(Enemy e) {
        int s = g.listCursor;
        g.listCursor = s + 1;
        if (gByte(s) == 0) {
            setSlot(e, s);
            en.pc += 2;
            return CONTINUE;
        }
        return jumpOperand(0);
    }

    private int claimSlotRandom(Enemy e) {
        int s = g.listCursor;
        g.listCursor = s + 1;
        if (gByte(s) != 0) return KILL;
        int d = w(6 * g.bossEnergy + 0x40);
        g.randomC = w(g.randomC ^ 0xa7);
        if (w(d - g.randomC) < 0) return jumpOperand(0);
        setSlot(e, s);
        en.pc += 2;
        return CONTINUE;
    }

    private static void setSlot(Enemy e, int s) {
        e.setWord(0x52, 0);
        e.setWord(0x54, s);
    }

    private final int[] TURRET5;

    /** #105: 5-frame turret; aligned for 12 ticks: fires. */
    private int turret5Fire(Enemy e, int at) {
        if (e.word(0x4e) == 50) {
            e.setWord(0x4e, 10);
            Enemy c = spawn(e.xi(), e.yi(), 0, 0x4003);
            int k = (w(e.word(0x4a) - 0x12e) & 0xffff) >>> 1;
            if (c != null) {
                if (k >= 5) throw new IllegalStateException("turret frame " + e.word(0x4a));
                c.setWord(0x4a, k + 0x1cc);
                c.vx = TURRET5[2 * k];
                c.vy = TURRET5[2 * k + 1];
            }
            return CONTINUE;
        }
        int t = w(e.word(0x4e) - 1);
        e.setWord(0x4e, t);
        if (t >= 0 || g.gameMode == 0) return loop(at);
        Player p = pickLowerPlayer();
        int dy = w(e.yi() - p.y);
        int f;
        if (dy == 0) {
            f = 0x132;
        } else {
            int q = w(Enemies.divs(w(p.x - e.xi()) << 8, abs16(dy)));
            f = w(q + 0xfe) < 0 ? 0x12e : w(q + 0x60) < 0 ? 0x130 : w(q - 0xfe) >= 0 ? 0x136
                    : w(q - 0x60) >= 0 ? 0x134 : 0x132;
        }
        aimTurret(e, 0x4a, f, 62, 4);
        return loop(at);
    }

    private static void aimTurret(Enemy e, int field, int want, int aligned, int moving) {
        e.setWord(0x4e, aligned);
        int diff = w(want - e.word(field));
        if (diff != 0) {
            e.setWord(field, e.word(field) + (diff < 0 ? -2 : 2));
            e.setWord(0x4e, moving);
        }
    }

    private final int[] TURRET3;

    /** #108: 3-frame turret firing a type per frame; aligned for 8 ticks: fires. */
    private int turret3Fire(Enemy e, int at) {
        if (e.word(0x4e) == 50) {
            e.setWord(0x4e, 5);
            int k = w(e.word(0x54) - 0x56) >> 1;
            if (k < 0 || k > 2) throw new IllegalStateException("turret frame " + e.word(0x54));
            spawn(e.xi() + TURRET3[3 * k + 1], e.yi() + TURRET3[3 * k + 2], TURRET3[3 * k], 0x4003);
            return CONTINUE;
        }
        int t = w(e.word(0x4e) - 1);
        e.setWord(0x4e, t);
        if (t >= 0 || g.gameMode == 0) return loop(at);
        Player p = pickLowerPlayer();
        int dy = w(e.yi() - p.y);
        int f;
        if (dy == 0) {
            f = 0x58;
        } else {
            int q = w(Enemies.divs(w(p.x - e.xi()) << 8, abs16(dy)));
            f = w(q + 0x36) < 0 ? 0x56 : w(q - 0x36) >= 0 ? 0x5a : 0x58;
        }
        e.setWord(0x4e, 58);
        int diff = w(f - e.word(0x54));
        if (diff != 0) {
            e.setWord(0x54, e.word(0x54) + (diff < 0 ? -2 : 2));
            e.setWord(0x4e, 5);
        }
        return loop(at);
    }

    // ---- #106 level 4 sprite boss

    /** Phase kinds by phase index (0 = step, 4 = fire, 8 = idle). */
    private final int[] L4_BOSS_PHASES;
    /** Step phase entries: part frame 1, part frame 2, dy. */
    private final int[] L4_BOSS_STEP;
    /** Fire phase entries: gun frame, shot (0 = none). */
    private final int[] L4_BOSS_FIRE;
    /** Shot velocities, shot 0x1e9..0x1ed. */
    private final int[] L4_BOSS_SHOT;

    private int l4SpriteBossPhases(Enemy e, int at) {
        int old = e.word(0x5a);
        e.setWord(0x5a, old - 1);
        if (old - 1 > 0) {
            if (e.word(0x5a) == 4) blink(e);
        } else {
            e.setWord(0x5a, (Fixed.ror16(g.randomA, 4) & 63) + 20);
            blink(e);
        }
        int oldT = e.word(0x54);
        e.setWord(0x54, oldT - 1);
        if (oldT - 1 > 0) {
            return switch (l4Phase(e)) {
                case 0 -> l4Step(e, at);
                case 4 -> l4Fire(e, at);
                default -> loop(at);
            };
        }
        e.setWord(0x56, e.word(0x56) + 2);
        return switch (l4Phase(e)) {
            case 0 -> {
                e.setWord(0x54, 13);
                g.sound.play(0xffb0, 0x438, 0x40);
                yield l4Step(e, at);
            }
            case 4 -> {
                e.setWord(0x54, 33);
                yield loop(at);
            }
            default -> {
                e.setWord(0x54, 10);
                yield YIELD;
            }
        };
    }

    private int l4Phase(Enemy e) {
        int i = e.word(0x56);
        if (i < 0 || (i & 1) != 0 || i >> 1 >= L4_BOSS_PHASES.length) {
            throw new IllegalStateException("level 4 boss phase index " + i);
        }
        return L4_BOSS_PHASES[i >> 1];
    }

    private static void blink(Enemy e) {
        e.setWord(0x4c, e.word(0x4c) + 1);
        if (e.word(0x4c) == 0xcc) e.setWord(0x4c, 0xc9);
    }

    private int l4Step(Enemy e, int at) {
        int n = w(e.word(0x54) - 1);
        if (n >= 0) {
            int k = 3 * ((n & 0xffff) >>> 1);
            if ((n & 1) == 0) e.setWord(0x14, e.yi() + L4_BOSS_STEP[k + 2]);
            e.setWord(0x4e, L4_BOSS_STEP[k]);
            e.setWord(0x50, L4_BOSS_STEP[k + 1]);
        }
        return loop(at);
    }

    private int l4Fire(Enemy e, int at) {
        int k = w(e.word(0x54) - 9);
        if (k >= 0) {
            e.setWord(0x4a, L4_BOSS_FIRE[2 * k]);
            int shot = L4_BOSS_FIRE[2 * k + 1];
            if (shot != 0) {
                Enemy c = spawn(e.xi(), e.yi(), 0, 0x4fff);
                if (c != null) {
                    c.setWord(0x4a, shot);
                    c.vx = L4_BOSS_SHOT[2 * (shot - 0x1e9)];
                    c.vy = L4_BOSS_SHOT[2 * (shot - 0x1e9) + 1];
                }
            }
        }
        return loop(at);
    }

    /** {dx, dy, vx, vy} per bullet: constants of the routine, not a table of the executable. */
    private static final int[] FAN4_DOWN = {-20, -3, -0x500, -0x500, 20, -3, 0x500, -0x500, -6, -6, -0x100, -0x500,
        6, -6, 0x100, -0x500};

    private int fan4Down(Enemy e) {
        int x = e.xi(), y = w(e.yi() - 14);
        for (int i = 0; i < FAN4_DOWN.length; i += 4) {
            setVelocity(spawn(x + FAN4_DOWN[i], y + FAN4_DOWN[i + 1], 0x15c, 0x4003), FAN4_DOWN[i + 2],
                    FAN4_DOWN[i + 3]);
        }
        return CONTINUE;
    }

    /** Boss commands: command, ticks. */
    private final int[] COMMANDS_A;
    private final int[] COMMANDS_B;

    private int bossCommandA(Enemy e, int at) {
        if ((gByte(BOSS_PROGRESS) & 1) != 0) return YIELD;
        int t = w(e.word(0x4a) - 1);
        e.setWord(0x4a, t);
        if (t < 0) {
            int k = (g.randomC & 0x3c) >> 1;
            sgw(BOSS_COMMAND, COMMANDS_A[k]);
            e.setWord(0x4a, COMMANDS_A[k + 1]);
        }
        return loop(at);
    }

    /** #114: random command, skipping the commands of destroyed parts. */
    private int bossCommandB(Enemy e, int at) {
        if ((gByte(BOSS_PROGRESS) & 2) != 0) return YIELD;
        int t = w(e.word(0x4a) - 1);
        e.setWord(0x4a, t);
        if (t < 0) {
            int i = g.randomC;
            while (true) {
                i = (i + 0x2c) & 0x7c;
                int d = w((COMMANDS_B[i >> 1] >> 8) - 1);   // the part of the command, 0..3
                if (d >= 4) break;
                if ((gByte(BOSS_PROGRESS + 1) & 1 << (d & 7)) == 0) break;
            }
            sgw(BOSS_COMMAND, COMMANDS_B[i >> 1]);
            e.setWord(0x4a, COMMANDS_B[(i >> 1) + 1]);
        }
        return loop(at);
    }

    // ---- #118 final boss

    private final int[] SPREAD;

    private int finalBoss(Enemy e, int at) {
        // the split line follows a fixed world line until it leaves the screen (display)
        if (g.spriteSplitLine >= 0 && g.spriteSplitLine != 0xff) {
            int d = w(g.scrollY - 0x2e8);
            g.spriteSplitLine = d < 0 ? (d + 0xf5) & 0xff : -1;
        }
        // vertical: climb faster and faster
        int vy = e.vy;
        if (w(vy - 0x400) < 0) vy = 0x400;
        if (w(vy) != 0x1100) {
            vy = (vy & 0xffff0000) | ((vy + 0x17) & 0xffff);
            if (w(w(vy) - 0x1100) >= 0) vy = (vy & 0xffff0000) | 0x1100;
        }
        e.vy = vy;
        e.y += vy << 8;
        // horizontal chase
        int vx = e.vx;
        if (e.word(0x50) > 0) {
            e.setWord(0x50, e.word(0x50) - 1);
            if (vx != 0) {
                if (vx < 0) vx += 0x200;
                vx -= 0x100;
            }
        } else {
            int tx = e.target.x;
            if (w(tx - 0x80) < 0) tx = 0x80;
            if (w(tx - 0x100) >= 0) tx = 0x100;
            int dx = w(tx - e.xi());
            boolean change;
            if (dx > 7 || w(dx + 7) < 0) {
                int h = w(vx) >> 8;
                int stop = w(muls(h, h + 1)) >> 1;
                change = w(stop - abs16(dx)) >= 0;     // stopping distance reached
            } else {
                change = true;
            }
            if (change) {
                e.setWord(0x50, 15);
                Player p1 = g.players[0], p2 = g.players[1];
                if (g.gameMode == 0xc0) e.target = e.target == p1 ? p2 : p1;
                else e.target = (g.gameMode & 0x80) != 0 ? p1 : p2;
            } else if (dx >= 0) {
                if (vx < 0x1000) vx += 0x100;
            } else if (vx > -0x1000) {
                vx -= 0x100;
            }
        }
        e.vx = vx;
        int d0 = vx << 8;
        e.x += d0;
        // tilt frame and the engine sound
        int i = w(w(d0 >> 16) >> 2) + 2;
        i = Math.max(0, Math.min(4, i));
        sgw(SPRITE_BOSS_FRAME, i * 0x530);
        if (g.sound.owns(e.soundChannel, e.soundSeq)) {
            int a = Math.abs(i - 2);
            Sound.Channel c = g.sound.owned(e.soundChannel);
            c.volTarget = (a << 3) + 0x30;
            c.perTarget = w(0x5dc - (a << 6));
            c.volStep = 4;
            c.perStep = 0x10;
        }
        // phases
        int old = e.word(0x54);
        e.setWord(0x54, old - 1);
        if (old - 1 > 0) {
            finalBossPhase(e, e.word(0x56), false);
        } else {
            int sel = w(e.word(0x56) + 4);
            if (sel == 0x24) sel = 4;
            e.setWord(0x56, sel);
            finalBossPhase(e, sel, true);
        }
        int t = w(e.word(0x4a) - 1);
        e.setWord(0x4a, t);
        sgw(SCRATCH, e.xi());
        sgw(SCRATCH + 2, e.yi());
        return t != 0 ? loop(at) : YIELD;
    }

    private void finalBossPhase(Enemy e, int sel, boolean start) {
        switch (sel) {
            case 0 -> { }
            case 4, 12, 24, 32 -> {
                if (start) {
                    sgw(LIGHT_HOLD, 1);
                    e.setWord(0x54, 50);
                }
                int t = e.word(0x54);
                if (t <= 0x24 && (t & 3) == 0) spawn(e.xi(), e.yi(), 0x4c, 0x40c3);
            }
            case 8, 16, 20, 28 -> {
                if (start) {
                    sgw(LIGHT_HOLD, 1);
                    e.setWord(0x54, 44);
                    e.setWord(0x52, -e.word(0x52));
                }
                int t = e.word(0x54);
                if (t <= 0x1c && (t & 1) == 0) {
                    Enemy c = spawn(e.xi(), e.yi(), 0x50, 0x4003);
                    int k = (t << 2 & 0xfff8) >> 2;
                    if (c != null) {
                        // quirk: the mirror test reads 0x4e while the phase change negates 0x52
                        c.vx = e.word(0x4e) < 0 ? -SPREAD[k] : SPREAD[k];
                        c.vy = SPREAD[k + 1];
                    }
                }
            }
            default -> throw new IllegalStateException("final boss phase " + sel);
        }
    }

    private final int[] FROM_TABLE;

    /** #120: boss shot from a table entry (offset, frame, velocity). */
    private int spawnFromTable(Enemy e) {
        Enemy c = spawn(e.xi(), e.yi(), 0x58, 0x4003);  // created before the operand is read
        int i = en.val();
        if (c == null) return CONTINUE;
        if (i < 0 || 5 * i >= FROM_TABLE.length) throw new IllegalStateException("boss shot entry " + i);
        int k = 5 * i;
        c.setWord(0x10, c.xi() + FROM_TABLE[k]);
        c.setWord(0x14, c.yi() + FROM_TABLE[k + 1]);
        c.setWord(0x4a, FROM_TABLE[k + 2]);
        c.vx = FROM_TABLE[k + 3];
        c.vy = FROM_TABLE[k + 4];
        return CONTINUE;
    }

    /** #121 (no level uses it): frame from the velocity direction every 3 ticks. */
    private int faceVelocity(Enemy e, int at) {
        int t = w(e.word(0x50) - 1);
        e.setWord(0x50, t);
        if (t < 0) {
            e.setWord(0x50, 2);
            e.setWord(0x4a, dir16(-e.word(0x36), -e.word(0x3a)) + 0x5d);
        }
        return loop(at);
    }

    private int armBossSpawnerL4(Enemy e, int at) {
        if (gw(ARM_LIST_FRAME0) == 0) return KILL;
        int t = w(e.word(0x4a) - 1);
        e.setWord(0x4a, t);
        if (t < 0) {
            e.setWord(0x4a, ((g.randomB & 0xff) >>> 1) + 170);
            boolean left = g.randomB >= 0;
            int y = w(w(g.scrollY + 300) - (g.randomC & 63));
            spawn(left ? 0x20 : 0x160, y, left ? 0x9c : 0xac, 0x12c);
        }
        return loop(at);
    }

    // ---- explosions (the particles are display only: only the random generator matters)

    /** Random step of the explosions: reads the word straddling randomA and randomB. */
    private void explosionRandom() {
        int straddle = ((g.randomA & 0xff) << 8) | ((g.randomB >> 8) & 0xff);
        g.randomA = w(Fixed.ror16(straddle - 0x4f17, 5));
    }

    /** #125: an explosion particle at a random point of the screen width, height from (randomC & mask) - value. */
    private int screenExplosion(Enemy e) {
        int left = w((g.scrollX >> 1) - e.xi());
        explosionRandom();
        int dx = w((g.randomA & 0xff) + left);
        int dy = g.randomC & en.val();
        dy = w(dy - en.val());
        g.display.particle(e, 4, dx, dy, 0, 0);
        return CONTINUE;
    }

    /** #126: explosion particles along a widening spiral around a random point of the screen. */
    private int spiralExplosion(Enemy e) {
        int left = w((g.scrollX >> 1) - e.xi() + 0x80);
        explosionRandom();
        int dx = w((g.randomA & 0x1f) - 0x10 + left);
        int dy = g.randomC & 0x1f;
        int a = e.word(0x54) & 0x7fe;
        dx = w(dx + (g.tables.cos(a) >> 6));
        dy = w(dy + (g.tables.cos((a + 0x200) & 0x7fe) >> 6));
        e.setWord(0x54, e.word(0x54) + e.word(0x52));
        e.setWord(0x52, e.word(0x52) + 2);
        g.display.particle(e, 4, dx, dy, 0, 0);
        return YIELD;
    }

    // =============================================================================================
    // light polygons

    int lightWord(Enemy e, int off) {
        return lw(e, off);
    }

    void setLightWord(Enemy e, int off, int v) {
        setLw(e, off, v);
    }

    /** Word of a light-polygon object by field number: named fields of the object, else its own store. */
    private int lw(Enemy e, int off) {
        return switch (off) {
            case 0x28, 0x2a, 0x2c, 0x2e, 0x30, 0x32, 0x86, 0x88 -> lightWords[e.slot][off >> 1];
            default -> e.word(off);
        };
    }

    private void setLw(Enemy e, int off, int v) {
        switch (off) {
            case 0x28, 0x2a, 0x2c, 0x2e, 0x30, 0x32, 0x86, 0x88 -> lightWords[e.slot][off >> 1] = (short) v;
            default -> e.setWord(off, v);
        }
    }

    /**
     * A rotating chain of parts (searchlight beams), priority &ge; 0x100: no script, collision or sprite. Its
     * data lives in the object's words from field 0x20 on (so the parts overlay other fields, e.g. the flags
     * and the energy, as in the original): 0x20 state (0 = init, &lt; 0 = remove), 0x22 angular acceleration,
     * 0x24 angular speed, 0x26 angle, 0x28 part count - 1, then from 0x2a parts of 16 bytes: x, y, timer, dx,
     * dy, (unused), screen x, screen y. True = remove.
     */
    boolean lightPolygon(Enemy e) {
        sgw(LIGHT_REQUEST, 1);
        g.light.register(e);
        int st = lw(e, 0x20);
        if (st < 0) return true;
        if (st == 0) {
            setLw(e, 0x20, 1);
            int src = e.moveScript;
            setLw(e, 0x22, lv.s16(src));
            setLw(e, 0x24, lv.s16(src + 2));
            setLw(e, 0x26, lv.s16(src + 4));
            int n = lv.u16(src + 6);
            setLw(e, 0x28, n);
            src += 8;
            for (int i = 0, p = 0x2a; i <= n; i++, p += 16, src += 12) {
                for (int k = 0; k < 12; k += 2) setLw(e, p + k, lv.s16(src + k));
                setLw(e, p + 12, 0);
                setLw(e, p + 14, 0);
            }
        }
        int speed = w(lw(e, 0x24) + lw(e, 0x22));
        setLw(e, 0x24, speed);
        int angle = w(lw(e, 0x26) + speed);
        setLw(e, 0x26, angle);
        int a = ((angle & 0xffff) >>> 4) & 0x7fe;
        int c = g.tables.cos(a), s = g.tables.cos((a + 0x200) & 0x7fe);
        int n = lw(e, 0x28) & 0xffff;
        int ox = w(e.xi() - (hScrollCoarse() & 0xffe0));
        int oy = g.scrollY - e.yi() + 0xff;
        for (int i = 0, p = 0x2a; i <= n; i++, p += 16) {
            int x = lw(e, p), y = lw(e, p + 2);
            int t = w(lw(e, p + 4) - 1);
            setLw(e, p + 4, t);
            if (t < 0) {
                x = w(x + lw(e, p + 6));
                y = w(y + lw(e, p + 8));
                setLw(e, p, x);
                setLw(e, p + 2, y);
            }
            int rx = w((muls(x, c) + muls(y, s)) >> 16);
            int ry = w((muls(y, c) - muls(x, s)) >> 16);
            ry = w(w(ry * 3) >> 2);
            setLw(e, p + 12, rx + ox);
            setLw(e, p + 14, ry + oy);
        }
        return false;
    }

    /** Coarse horizontal scroll: playfield x of the first 16-px column shown, times 16 (a display value). */
    private int hScrollCoarse() {
        return w(w((w(g.scrollX - 1) >> 5) * 2) << 3);
    }

    // =============================================================================================
    // display stage

    /** End-of-tick display step with logic effect: the wavy beam's phase advances while it is on screen. */
    void displayStep() {
        Enemy b = g.beamObject;
        if (b == null) return;
        int d0 = w(b.dispXi() - 0x17 - hScrollCoarse());
        if (d0 < -16) return;
        int d1 = w(0xff - w(b.dispYi() - 0x21 - g.scrollY));
        int d7 = w(0x21 + d1);
        if (d7 >= 0x100) d7 = 0xff;
        if (w(d7 - d1) < 0) return;
        b.setWord(0x5a, b.word(0x5a) + b.word(0x5c));
    }
}
