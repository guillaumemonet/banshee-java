package fr.eloane.banshee.engine;

import static fr.eloane.banshee.engine.Fixed.w;

/**
 * The players' shots: a pool of 32 in a list kept sorted by decreasing y. Main gun and pod shots are pairs of
 * streams (left / right x, a stream is gone at {@link #GONE}); special weapons are single objects.
 */
final class Shots {

    static final int GONE = 0x8000 - 0x10000;      // stored signed: -32768
    static final int POOL = 32;

    static final class Shot {
        Shot next, prev, nextFree;
        int y, xL, xR, type;
        int yBot, yTop, boxL0, boxL1, boxR0, boxR1;
        int vx, vy;
        Enemy target;
        int owner, level, life, damage, frameL, frameR;
        // bomb blast area
        int blastYLow, blastYHigh, blastXLow, blastXHigh;
    }

    /** {delay, shape/dmgIdx narrow, medium, wide} per gun level. */
    private final int[][] GUN;
    private final int[] SPREAD;
    /** Shot damage rows: easy 1P, normal/hard 1P (= easy 2P), normal/hard 2P; two sub-rows of 8 words. */
    private final int[][] DMG;
    /** By special weapon level / 2 (the homing tables by shot level). */
    private final int[] BOMB_DELAY, BOMB_DMG, ROCKET_DELAY, ROCKET_DMG, HOMING_DAMP, HOMING_K;

    final Game g;
    final LevelData lv;
    Shot head, tail, free;
    /** The bomb whose blast is active (bombActive &lt; 0). */
    Shot blast;

    Shots(Game g, LevelData lv) {
        this.g = g;
        this.lv = lv;
        Tables t = g.tables;
        GUN = t.rows("shots.gun", 7);
        SPREAD = t.table("shots.spread");
        DMG = t.rows("shots.damage", 16);
        BOMB_DELAY = t.table("shots.bomb.delay");
        BOMB_DMG = t.table("shots.bomb.damage");
        ROCKET_DELAY = t.table("shots.rocket.delay");
        ROCKET_DMG = t.table("shots.rocket.damage");
        HOMING_DAMP = t.table("shots.homing.damp");
        HOMING_K = t.table("shots.homing.gain");
        System.arraycopy(t.table("shots.bomb.frames"), 0, BOMB_FRAME, 11, 28);
        for (int i = 0; i < POOL; i++) {
            Shot s = new Shot();
            s.nextFree = free;
            free = s;
        }
    }

    private Shot alloc() {
        Shot s = free;
        if (s == null) return null;
        free = s.nextFree;
        s.next = null;
        s.prev = tail;
        if (tail != null) tail.next = s;
        else head = s;
        tail = s;
        return s;
    }

    private Shot remove(Shot s) {
        Shot n = s.next;
        if (s.prev != null) s.prev.next = s.next;
        else head = s.next;
        if (s.next != null) s.next.prev = s.prev;
        else tail = s.prev;
        s.next = s.prev = null;
        s.nextFree = free;
        free = s;
        return n;
    }

    // =============================================================================================
    // firing

    void fire(Player p) {
        boolean can = g.inPlay(p) && (g.fireBits & 1 << p.bit) != 0 && p.death < 0
                && (g.shieldMode != 0 || p.loopIndex < 0);
        if (!can) {
            p.gunBurst = 0;
            p.gunDelay = Math.max(p.gunDelay - 1, 0);
            p.podBurst = 0;
            p.podDelay = Math.max(p.podDelay - 1, 0);
            p.specialDelay = Math.max(p.specialDelay - 1, 0);
            return;
        }
        gun(p);
        pods(p);
        special(p);
    }

    private int[] dmgRow() {
        int row = g.difficultyOption > 0 ? 0 : 1;
        if (g.gameMode == 0xc0) row++;
        return DMG[Math.min(row, 2)];
    }

    private int dmg(int byteIdx) {
        return dmgRow()[(((g.difficulty >> 1) & 0x10) + byteIdx) / 2];
    }

    private void gun(Player p) {
        p.gunDelay = w(p.gunDelay - 1);
        if (p.gunDelay >= 0) return;
        p.gunBurst = w(p.gunBurst - 1);
        if (p.gunBurst >= 0) return;
        p.gunBurst = 3;
        p.gunDelay = 5;
        if (g.shieldMode != 0) g.sound.play(p.shotSfx(), 0x21c, 0x20);      // even without a free shot
        else g.sound.play(p.shotSfx(), 0x1b8, 0x18);
        Shot s = alloc();
        if (s == null) return;
        int half = p.bank == Bank.CENTRE ? 8 : 5;
        int[] row = GUN[p.gun / 16];
        int k = p.width / 4;
        p.gunDelay = row[0];
        p.gunBurst = 2;
        s.owner = p.pid;
        s.y = w(p.y - g.shieldMode - 9);
        s.xL = w(p.x - half);
        s.xR = w(p.x + half);
        s.life = 10;
        s.frameL = s.frameR = row[1 + 2 * k];
        s.damage = dmg(row[2 + 2 * k]);
        s.type = SPREAD[(p.spreadCycle & 6) / 2 + p.spread / 2];
        p.spreadCycle = w(p.spreadCycle + 2);
    }

    private void pods(Player p) {
        p.podDelay = w(p.podDelay - 1);
        if (p.podDelay >= 0) return;
        p.podBurst = w(p.podBurst - 1);
        if (p.podBurst >= 0) return;
        p.podDelay = w(0xa0 - p.gun) >> 4;
        p.podBurst = 4;
        int dmg = dmg(0);
        if (p.podA != 0) {
            Shot a = alloc();
            if (a == null) return;
            a.y = w(p.y - g.shieldMode + 6);
            a.xL = a.xR = p.x;
            podA(a, p, dmg);
            if (p.podB != 0) {
                Shot b = alloc();
                if (b != null) {
                    b.y = a.y;
                    b.xL = b.xR = p.x;
                    podB(b, p, dmg);
                }
            }
        } else if (p.podB != 0) {
            Shot b = alloc();
            if (b == null) return;
            b.y = w(p.y - g.shieldMode);
            b.xL = b.xR = p.x;
            podB(b, p, dmg);
        }
    }

    private static void podA(Shot s, Player p, int dmg) {
        s.frameL = 0x40f;
        s.frameR = 0x410;
        s.life = 11;
        s.type = 0x0c;
        s.damage = dmg;
        s.owner = p.pid;
    }

    private static void podB(Shot s, Player p, int dmg) {
        s.frameL = 0x411;
        s.frameR = 0x412;
        s.life = 17;
        s.type = 0x10;
        s.damage = dmg;
        s.owner = p.pid;
    }

    private void special(Player p) {
        p.specialDelay = w(p.specialDelay - 1);
        if (p.specialDelay >= 0) return;
        if (p.special < 0) {
            p.specialDelay = 0;
            return;
        }
        int lvl = p.specialLevel;
        switch (p.special) {
            case 0 -> bomb(p, lvl, 0x20);
            case 3 -> {
                p.special = 0;
                bomb(p, lvl, 0x24);
            }
            case 1 -> {
                p.specialDelay = lvl == 0 ? 20 : 13;
                Shot s = alloc();
                if (s == null) return;
                s.level = lvl >> 1;
                s.y = w(p.y - g.shieldMode + 2);
                s.xL = p.x;
                s.xR = GONE;
                s.frameL = 0x6d;
                s.life = 38;
                s.damage = 45;
                s.type = 0x1c;
                s.vx = 0;
                s.vy = 0x600;
                s.target = g.enemies.homingTarget;
                // no owner: the special shots keep the owner left in the pooled shot (as in the game)
                g.sound.play(p.pid != 0 ? 0x1d0 : 0x1c0, 0x258, 0x28);
            }
            case 2 -> {
                Shot s = alloc();
                if (s == null) return;
                s.y = w(p.y - g.shieldMode - 3);
                s.xL = p.x;
                s.xR = GONE;
                s.vy = 16;
                s.frameL = 0x7d;
                s.life = 31;
                s.type = 0x18;
                p.specialDelay = ROCKET_DELAY[lvl / 2];
                s.damage = ROCKET_DMG[lvl / 2];
                g.sound.play(p.pid != 0 ? 0x1f0 : 0x1e0, 0x2bc, 0x36);
            }
            default -> { }
        }
    }

    private void bomb(Player p, int lvl, int type) {
        if (g.bossBarState != 0 && g.levelNumber != 3) {
            p.specialDelay = 40;
            return;
        }
        Shot s = alloc();
        if (s == null) return;
        s.y = w(p.y - g.shieldMode - 15);
        s.xL = w(p.x + 4);
        s.xR = GONE;
        s.vy = 0x1000;
        s.frameL = 0x86;
        s.life = 39;
        s.type = type;
        s.level = lvl;
        p.specialDelay = BOMB_DELAY[lvl / 2];
        s.damage = BOMB_DMG[lvl / 2];
    }

    // =============================================================================================
    // motion

    void update() {
        int comp = (g.ffSpeed & 0xffff) >>> 3;
        Shot s = head;
        while (s != null) {
            s.life = w(s.life - 1);
            if (s.life < 0) {
                s = remove(s);
                continue;
            }
            s.y = w(s.y + comp);
            int r = move(s);
            if (r == 2 || (r == 0 && !box(s))) {
                s = remove(s);
                continue;
            }
            s = s.next;
        }
        sort();
    }

    /** 0 = box step, 1 = no box step, 2 = remove. */
    private int move(Shot s) {
        switch (s.type) {
            case 0x00 -> s.y = w(s.y + 25);
            case 0x04 -> {
                s.y = w(s.y + 25);
                spread(s, 2);
            }
            case 0x08 -> {
                s.y = w(s.y + 25);
                spread(s, 6);
            }
            case 0x0c -> {
                s.y = w(s.y + 1);
                spread(s, 20);
            }
            case 0x10 -> {
                s.y = w(s.y + 14);
                spread(s, 14);
            }
            case 0x18 -> {
                if (s.damage <= 0) return rocketSpent(s);
                s.frameL = 0x7d + ((s.frameL - 0x7d + 1) & 3);
                s.y = w(s.y + s.vy);
                if (s.vy != 2) s.vy = (s.vy & 0xffff) >>> 1;
                if (s.life == 19) {
                    s.type = 0x14;
                    s.frameL += 4;
                    s.y = w(s.y - 13);
                }
            }
            case 0x14 -> {
                if (s.damage <= 0) return rocketSpent(s);
                s.frameL = 0x81 + ((s.frameL - 0x81 + 1) & 3);
                s.y = w(s.y + s.vy);
                s.vy = w(s.vy + 1);
            }
            case 0x1c -> {
                return homing(s);
            }
            case 0x20, 0x24 -> {
                return bombStep(s);
            }
            default -> { }
        }
        return 0;
    }

    /** Display: a spent rocket leaves an explosion (high particles, keeping its vertical speed). */
    private int rocketSpent(Shot s) {
        g.display.particle(false, 4, s.xL << 16, w(s.y + 0x1e) << 16, 0, w(s.vy) << 16, 0);
        return 2;
    }

    private static void spread(Shot s, int d) {
        if (s.xL != GONE) {
            s.xL = w(s.xL - d);
            if (s.xL + 8 < 0) s.xL = GONE;
        }
        if (s.xR != GONE) {
            s.xR = w(s.xR + d);
            if (s.xR >= 392) s.xR = GONE;
        }
    }

    /** Bomb frame by remaining life (lives 11..38). */
    private final int[] BOMB_FRAME = new int[39];

    private void bombPhysics(Shot s) {
        s.y = w(s.y + (w(s.vy) >> 8));
        s.vy = ((((s.vy + 0x300) & 0xffff) * 0xec) >>> 8) - 0x300;
    }

    private int bombStep(Shot s) {
        if (s.life > 10) {
            s.frameL = BOMB_FRAME[s.life];
            bombPhysics(s);
            return 0;
        }
        if (s.life == 10) {
            g.sound.play(0x200, 0x384, 0x40);          // again on each tick it waits for another blast
            if (g.bombActive != 0) {
                s.life++;
                bombPhysics(s);
                return 0;
            }
            g.bombActive = -1;
            blast = s;
            s.frameL = 0x85;
            int r = 45 + 4 * s.level;
            s.blastYLow = w(s.y + 11 - r);
            s.blastYHigh = w(s.y + 11 + r);
            s.blastXLow = w(s.xL - 4 - r);
            s.blastXHigh = w(s.xL - 4 + r);
            blastParticle(s, 0, 0);
            return 1;
        }
        if (s.life == 8) {
            if (s.type != 0x20) {
                int k = 8 + 2 * s.level;
                if (w(k - g.shake) >= 0) g.shake = k;
            }
            fireParticle(s);
        } else if (s.life == 4) {
            fireParticle(s);
        }
        return 0;
    }

    /** Display: a particle of the bomb blast at a random point of its radius. */
    private void fireParticle(Shot s) {
        int radius = 0x1e + 4 * s.level;
        int r = g.randomB & 0xffff;
        int dx = g.tables.cos(r & 0x7fe);
        int dy = g.tables.cos(((r >>> 8) | (r << 8)) & 0x7fe);
        blastParticle(s, ((radius * dy) >> 8) >> 4, ((radius * dx) >> 8) >> 4);
    }

    /** Display: a bomb blast particle (low particles) offset from the blast centre. */
    private void blastParticle(Shot s, int dy, int dx) {
        g.display.particle(true, 4, w(s.xL - 4 + dx) << 16, w(s.y + 0xb + dy) << 16, 0, 0, 0);
    }

    /**
     * Homing missile. Its target is kept until that object loses its priority (null = the "no target" point of
     * the level, which has a priority and so is never given up); the bounds are checked before the move.
     */
    private int homing(Shot s) {
        if (s.damage <= 0 || s.life == 0) {         // spent: an explosion keeping its velocity (display)
            g.display.particle(false, 8, s.xL << 16, w(s.y + 8) << 16, w(s.vx) << 8, w(s.vy) << 8, 0);
            return 2;
        }
        if (s.target != null && w(s.target.priority) == 0) s.target = g.enemies.homingTarget;
        if (w(s.xL + 0x18) < 0 || w(s.xL - 0x198) >= 0) return 2;
        int sy = w(s.y - g.scrollY);
        if (w(sy + 0x18) < 0 || w(sy - 0x118) >= 0) return 2;
        int tx, ty;
        if (s.target != null) {
            tx = s.target.xi();
            ty = s.target.yi();
        } else {
            tx = NO_TARGET_X;
            ty = w(g.scrollY + NO_TARGET_DY);
        }
        int damp = HOMING_DAMP[s.level], k = HOMING_K[s.level];
        int vx = damp * w(s.vx), vy = damp * w(s.vy);
        int dx = w(tx - s.xL), dy = w(ty - s.y);
        int a = w(Math.abs(dx));
        dy = w(dy - ((a & 0xffff) >>> 2));
        int b = w(Math.abs(dy));
        if (w(b - a) < 0) {
            int t = a;
            a = b;
            b = t;
        }
        int dist = w(b + (a >> 1));
        if (dist != 0) {
            int q = w(Enemies.divs(k, dist));
            vx += q * dx;
            vy += q * dy;
        }
        s.vx = w((vx + 0x80) >> 8);
        s.vy = w((vy + 0x80) >> 8);
        s.xL = w(s.xL + (s.vx >> 8));
        s.y = w(s.y + (s.vy >> 8));
        s.frameL = 0x6d + homingDirection(s.vx, s.vy);
        return 0;
    }

    /** Playfield point aimed at by a missile without target: x 192, 320 lines above the scroll position. */
    static final int NO_TARGET_X = 0xc0, NO_TARGET_DY = 0x140;

    /** One of 16 directions of a velocity (octant by signs, then the ratio of the minor to the major part). */
    private static int homingDirection(int vx, int vy) {
        int dir = 0;
        if (vx <= 0) {
            dir = 8;
            vx = w(-vx);
            vy = w(-vy);
        }
        if (vy < 0) {
            dir += 4;
            vy = w(-vy);
            int t = vx;
            vx = vy;
            vy = t;
        }
        if (w(vx - 0x10) < 0) vx = 0x10;
        long q = ((vy << 4) & 0xffffffffL) / (vx & 0xffff);
        int ratio = w(q > 0xffff ? vy << 4 : (int) q);
        if (ratio < 0x50) {
            dir++;
            if (ratio < 0x17) {
                dir++;
                if (ratio < 0x0a) {
                    dir++;
                    if (ratio < 3) dir++;
                }
            }
        }
        return dir & 0xf;
    }

    /** Box step; false = remove. */
    private boolean box(Shot s) {
        int f = s.frameL;
        if (f >= 0x400) f -= 0x335;
        int[] bb = lv.playerBox(f);
        if (s.y > g.scrollYTop) return false;
        s.yBot = w(s.y + bb[3]);
        s.yTop = w(s.y + bb[2]);
        if (s.xL != GONE) {
            s.boxL0 = w(s.xL + bb[0]);
            s.boxL1 = w(s.xL + bb[1]);
        } else if (s.xR == GONE) {
            return false;
        }
        if (s.xR != GONE) {
            s.boxR0 = w(s.xR + bb[0]);
            s.boxR1 = w(s.xR + bb[1]);
        }
        return true;
    }

    /** Insertion sort by decreasing y (stable). */
    private void sort() {
        if (head == null) return;
        Shot s = head.next;
        while (s != null) {
            Shot n = s.next;
            Shot p = s.prev;
            if (p.y < s.y) {
                // unlink s
                p.next = n;
                if (n != null) n.prev = p;
                else tail = p;
                Shot q = p;
                while (q.prev != null && q.prev.y < s.y) q = q.prev;
                // insert s before q
                s.prev = q.prev;
                s.next = q;
                if (q.prev != null) q.prev.next = s;
                else head = s;
                q.prev = s;
            }
            s = n;
        }
    }

    /** Display stage: frees shots whose two streams are gone, until the first one with a live left stream. */
    void freeConsumed() {
        Shot s = head;
        while (s != null) {
            if (s.xL != GONE) return;
            if (s.xR == GONE) s = remove(s);
            else s = s.next;
        }
    }

    // =============================================================================================
    // hits on enemies

    /** Shots against an enemy hit box; true = the enemy died. Scanned from the newest (lowest) shot. */
    boolean hit(Enemy e, int x0, int x1, int top, int bot) {
        for (Shot s = tail; s != null; s = s.prev) {
            if (bot > s.yTop) continue;                 // tested before the stop (a spent bomb has yBot > yTop)
            if (w(top - s.yBot) < 0) return false;
            boolean h1 = s.xL != GONE && x1 >= s.boxL0 && x0 <= s.boxL1;
            boolean h2 = s.xR != GONE && x1 >= s.boxR0 && x0 <= s.boxR1;
            int dmg;
            if (h1) {
                if (s.type >= 0x14) {
                    if (s.type >= 0x20 || e.priority == 0) continue;
                    dmg = s.damage;
                    if (dmg <= 0) continue;
                    if (s.type >= 0x1c) {
                        s.damage = 0;
                    } else {
                        if ((e.flags & 4) == 0) e.flags |= 0x8000;
                        e.lastHitBy = s.owner;
                        if ((e.flags & 0x400) != 0) g.bossEnergy = w(g.bossEnergy + dmg);
                        e.energy = w(e.energy - dmg);
                        s.damage = w(-e.energy);
                        if (s.damage < 0) continue;
                        g.enemies.die(e);
                        return true;
                    }
                } else {
                    s.xL = GONE;
                    if (h2) {
                        s.xR = GONE;
                        dmg = 2 * s.damage;
                    } else {
                        dmg = s.damage;
                    }
                }
            } else if (h2) {
                s.xR = GONE;
                dmg = s.damage;
            } else {
                continue;
            }
            if (g.enemies.damage(e, s.owner, dmg)) {
                g.enemies.die(e);
                return true;
            }
        }
        return false;
    }

    /** Shots against an armoured object: sparks only, the halves are consumed. */
    void armoured(Enemy e, int x0, int x1, int top, int bot) {
        for (Shot s = tail; s != null; s = s.prev) {
            if (s.type >= 0x20) continue;
            if (bot > s.yTop) continue;
            if (w(top - s.yBot) < 0) return;
            int sy = s.type < 0x0c ? bot : s.y;
            boolean h1 = s.xL != GONE && x1 >= s.boxL0 && x0 <= s.boxL1;
            if (h1) {
                g.sound.play(0x210, 0x15c, 0x30);
                g.display.spark(s.xL, sy, false);
                if (s.type >= 0x14) {
                    s.damage = 0;
                    continue;
                }
                s.xL = GONE;
            }
            boolean h2 = s.xR != GONE && x1 >= s.boxR0 && x0 <= s.boxR1;
            if (h2) {
                g.sound.play(0x210, 0x15e, 0x30);
                g.display.spark(s.xR, sy, true);
                s.xR = GONE;
            }
        }
    }
}
