package fr.eloane.banshee.engine;

import static fr.eloane.banshee.engine.Fixed.w;

/**
 * The enemy objects: a pool of 50, the active list (update and draw order), creation from the spawn list and
 * from scripts, the script interpreter (45 opcodes; opcode 8 calls a {@link Natives special routine}),
 * collisions with the players and their shots, death and bonus drops.
 */
final class Enemies {

    static final int CONTINUE = 0, YIELD = 1, KILL = -1;
    static final int POOL = 50;

    final Game g;
    final LevelData lv;
    final Natives natives;
    final Enemy[] slots = new Enemy[POOL];
    Enemy head, tail, free;

    /** Homing target of the player weapons, chosen during the update. */
    Enemy homingTarget;
    int homingPriority;

    // interpreter state of the running script
    Enemy cur;
    int pc;

    Enemies(Game g, LevelData lv) {
        this.g = g;
        this.lv = lv;
        this.natives = new Natives(this);
        for (int i = POOL - 1; i >= 0; i--) {
            slots[i] = new Enemy(i);
            slots[i].nextFree = free;
            free = slots[i];
        }
    }

    // =============================================================================================
    // creation, removal

    Enemy create(int x, int y, int typeOffset, int spawnFlags, int bonus) {
        Enemy e = free;
        if (e == null) return null;
        free = e.nextFree;
        e.nextFree = null;
        e.active = true;
        spawnFlags &= 0xffff;
        if ((spawnFlags & 0x4000) != 0) {
            spawnFlags &= ~0x4000;
            e.prev = null;
            e.next = head;
            if (head != null) head.prev = e;
            else tail = e;
            head = e;
        } else {
            e.next = null;
            e.prev = tail;
            if (tail != null) tail.next = e;
            else head = e;
            tail = e;
        }
        e.bonus = w(bonus);
        int rec = lv.typeRecord(typeOffset);
        e.x = e.dispX = w(x) << 16;
        e.y = e.dispY = w(y) << 16;
        e.lastHitBy = 0;
        e.wobXAmp = e.wobYAmp = e.wobXAmpSpd = e.wobYAmpSpd = 0;
        e.wobXPhase = 0;
        e.wobYPhase = 0x200;
        e.wobXPhaseSpd = e.wobYPhaseSpd = 0;
        e.vx = e.vy = 0;
        e.unused3c = 0;
        e.spawnVX = g.nextSpawnVX;
        e.spawnVY = g.nextSpawnVY;
        e.frameList = -1;
        e.moveWait = e.animTimer = e.moveTimer = e.faceTimer = 0;
        e.moveDX = e.moveDY = 0;
        java.util.Arrays.fill(e.vars, 0);
        e.soundChannel = 0;
        e.spawnSignal = g.global(0x3ee);
        if (g.gameMode == 0xc0) {
            g.randomA = w(g.randomA + g.randomA);
            e.target = g.randomA < 0 ? g.players[1] : g.players[0];
        } else {
            e.target = (g.gameMode & 0x40) != 0 ? g.players[1] : g.players[0];
        }
        e.animScript = lv.scriptBase + lv.s16(rec);
        int flags = lv.u16(rec + 2);
        int cy = lv.s16(rec + 4), cx = lv.s16(rec + 6);
        e.clipXLow = e.clipXHigh = e.clipYLow = e.clipYHigh = 0;
        if ((short) spawnFlags < 0) {
            spawnFlags &= 0x7fff;
            flags |= 0x40;
            if (cx != 0) {
                if (cx < 0) e.clipXHigh = w(x + cx);
                else e.clipXLow = w(x + cx);
            }
            if (cy != 0) {
                if (cy < 0) e.clipYHigh = w(y + cy);
                else e.clipYLow = w(y + cy);
            }
        }
        e.flags = e.prevFlags = flags;
        e.energy = w(spawnFlags);
        e.priority = lv.s16(rec + 8);
        e.deathScript = lv.scriptBase + lv.s16(rec + 10);
        e.moveScript = rec + 12;
        return e;
    }

    /** Unlinks an object, puts it back on the free list; returns the object that followed it. */
    private Enemy remove(Enemy e) {
        Enemy n = e.next;
        g.sound.fadeOutOnRemoval(e.soundChannel, e.soundSeq);
        e.priority = 0;
        if (e.prev != null) e.prev.next = e.next;
        else head = e.next;
        if (e.next != null) e.next.prev = e.prev;
        else tail = e.prev;
        e.next = e.prev = null;
        e.active = false;
        e.nextFree = free;
        free = e;
        return n;
    }

    // =============================================================================================
    // per-tick update

    void update() {
        homingTarget = null;
        homingPriority = 0;
        g.stirRandom();
        Enemy e = head;
        while (e != null) {
            if (process(e)) e = remove(e);
            else e = e.next;
        }
        g.bombActive = 0;
    }

    /** One object; true = remove it. */
    private boolean process(Enemy e) {
        int p = w(e.priority);
        if (p >= homingPriority && p > 1) {
            if (p >= 0x100) return natives.lightPolygon(e);
            if (w(w(e.yi() + 16) - g.scrollY) >= 0) {
                homingPriority = p;
                homingTarget = e;
            }
        }
        if (e.moveWait == 0) {
            if (run(e, true) == KILL) return true;
        } else {
            e.moveWait = w(e.moveWait - 1);
        }
        if (wobble(e)) return true;
        e.animTimer = w(e.animTimer - 1);
        if (e.animTimer < 0) {
            if (run(e, false) == KILL) return true;
        }
        if ((e.flags & 3) != 3) collide(e);
        if (e.frameList >= 0 && lv.s16(e.frameList) >= 0) {
            int mode = e.prevFlags;
            e.prevFlags = e.flags;
            e.flags &= 0x7fff;
            spriteRecords(e, mode);
        }
        return false;
    }

    /** Data-block offset (globals) of the frame offset of the final boss sprite. */
    private static final int SPRITE_BOSS_FRAME = 0x3f6;

    /**
     * Display: the sprite records of an object, by its flags of the previous tick. Air objects (0x80): behind the
     * scenery (0x40, none if also 0x10), normal (no 0x100), opaque (no 0x200), else a ripple / none (and the hit
     * flash of the final boss sprite). Ground objects: one record from a variable (0x800), else the frame list.
     * The hit flash (0x8000) gives the white silhouette.
     */
    private void spriteRecords(Enemy e, int mode) {
        int list = e.frameList;
        int n = lv.s16(list);
        if ((mode & 0x80) != 0) {
            int k;
            if ((mode & 0x40) != 0) {
                if ((mode & 0x10) != 0) return;
                k = (mode & 0x8000) | 0x4000;
            } else if ((mode & 0x100) == 0) {
                k = mode & 0x8000;
            } else if ((mode & 0x200) == 0) {
                k = (mode & 0x8000) | 0x2000;
            } else {
                if ((short) mode < 0) g.setGlobal(SPRITE_BOSS_FRAME, g.global(SPRITE_BOSS_FRAME) + 0x33e0);
                k = 0x6000;
            }
            for (int i = 0; i <= n; i++) {
                g.display.air(Display.BANK_LEVEL, e.dispXi(), e.dispYi(), frameWord(e, lv.s16(list + 2 + 2 * i)) | k);
            }
            return;
        }
        if ((mode & 0x800) != 0) {
            int wd = (mode & 0x200) == 0 ? e.word(0x50) | 0xc000 : e.word(0x4a) | (mode & 0x8000);
            g.display.ground(Display.BANK_LEVEL, e.dispXi(), e.dispYi(), wd);
            return;
        }
        for (int i = 0; i <= n; i++) {
            g.display.ground(Display.BANK_LEVEL, e.dispXi(), e.dispYi(),
                    frameWord(e, lv.s16(list + 2 + 2 * i)) | (mode & 0x8000));
        }
    }

    /** Displayed position (base + wobble); true when it fell below the bottom of the screen. */
    private boolean wobble(Enemy e) {
        int oldY = e.dispY;
        e.wobYAmp = w(e.wobYAmp + e.wobYAmpSpd);
        int pos = e.y;
        if (e.wobYAmp != 0) {
            e.wobYPhase = (e.wobYPhase + e.wobYPhaseSpd) & 0x7fe;
            pos += g.tables.cos(e.wobYPhase) * e.wobYAmp;
        }
        if (pos - (g.killWindowLow << 16) < 0) return true;
        e.dispY = pos;
        e.moveDY = oldY - pos;
        int oldX = e.dispX;
        e.wobXAmp = w(e.wobXAmp + e.wobXAmpSpd);
        pos = e.x;
        if (e.wobXAmp != 0) {
            e.wobXPhase = (e.wobXPhase + e.wobXPhaseSpd) & 0x7fe;
            pos += g.tables.cos(e.wobXPhase) * e.wobXAmp;
        }
        e.dispX = pos;
        e.moveDX = oldX - pos;
        return false;
    }

    // =============================================================================================
    // interpreter

    int run(Enemy e, boolean move) {
        Enemy saved = cur;
        int savedPc = pc;
        cur = e;
        pc = move ? e.moveScript : e.animScript;
        int r;
        do {
            r = op();
        } while (r == CONTINUE);
        if (r != KILL) {
            if (move) e.moveScript = pc;
            else e.animScript = pc;
        }
        cur = saved;
        pc = savedPc;
        return r;
    }

    int word() {
        int v = lv.s16(pc);
        pc += 2;
        return v;
    }

    int uword() {
        return word() & 0xffff;
    }

    int lng() {
        int v = lv.u32(pc);
        pc += 4;
        return v;
    }

    /** VAL operand. */
    int val() {
        int k = uword();
        if (k == 0) return word();
        if (k < 0x8000) return cur.target.word(w(k - 0x4000));
        if (k < 0xc000) return g.global(k - 0x8000);
        return cur.word(k - 0xc000);
    }

    void skipVal() {
        if (uword() == 0) pc += 2;
    }

    /** R operand: a field reference (own field or global). */
    int ref() {
        return uword();
    }

    int get(int r) {
        return r >= 0xc000 ? cur.word(r - 0xc000) : g.global(r - 0x8000);
    }

    void set(int r, int v) {
        if (r >= 0xc000) cur.setWord(r - 0xc000, v);
        else g.setGlobal(r - 0x8000, v);
    }

    int target(int t) {
        return lv.scriptBase + w(t);
    }

    private int op() {
        int at = pc;
        int code = uword();
        Enemy e = cur;
        switch (code >> 2) {
            case 0 -> {                                     // frame
                int ticks = val();
                int n = lv.s16(pc);
                e.frameList = pc;
                pc += 2 + (n >= 0 ? 2 * (n + 1) : 0);
                if (ticks >= 0) {
                    e.animTimer = w(ticks);
                    return YIELD;
                }
                return CONTINUE;
            }
            case 1 -> {                                     // move
                int vx = word(), vy = word();
                return timed(at, () -> {
                    e.vx = vx;
                    e.vy = vy;
                    step(e);
                }, () -> step(e));
            }
            case 2 -> {                                     // accel_from
                int ax = word(), ay = word(), vx = word(), vy = word();
                return timed(at, () -> {
                    e.vx = vx;
                    e.x += e.vx << 8;
                    e.vx += ax;
                    e.vy = vy;
                    e.y += e.vy << 8;
                    e.vy += ay;
                }, () -> accel(e, ax, ay));
            }
            case 3 -> {                                     // accel
                int ax = word(), ay = word();
                return timed(at, () -> accel(e, ax, ay), () -> accel(e, ax, ay));
            }
            case 4, 9 -> {                                  // sound_rnd, sound
                int sel = word(), per = word(), vol = word();
                if (code >> 2 == 4) per = w(per + ((g.randomB & 0xffff) >>> 4 & 0x3f));
                if (g.sound.owns(e.soundChannel, e.soundSeq)) g.sound.hardStop(e.soundChannel);
                int h = g.sound.play(sel, per, vol);
                e.soundSeq = w(g.sound.seq(h, per));      // no channel: the period is kept instead
                e.soundChannel = h;
                return CONTINUE;
            }
            case 5 -> {                                     // set
                int v = val();
                set(ref(), v);
                return CONTINUE;
            }
            case 6 -> {                                     // add
                int v = val();
                int r = ref();
                set(r, get(r) + v);
                return CONTINUE;
            }
            case 7 -> {                                     // sub
                int v = val();
                int r = ref();
                set(r, get(r) - v);
                return CONTINUE;
            }
            case 8 -> {                                     // native
                int sub = uword() >> 2;
                return natives.run(sub, at);
            }
            case 10, 11, 12, 13 -> {                        // jeq, jne, jlt, jgt
                int v = val();
                int r = get(ref());
                int t = word();
                int c = code >> 2;
                boolean jump = c == 10 ? v == r : c == 11 ? v != r : c == 12 ? v < r : v > r;
                if (jump) pc = target(t);
                return CONTINUE;
            }
            case 14 -> {                                    // spawn
                int type = uword(), flags = uword();
                create(e.xi(), e.yi(), type, flags, 0);
                return CONTINUE;
            }
            case 15 -> {                                    // spawn_at
                int x = val(), y = val(), dx = word(), dy = word(), type = uword(), flags = uword();
                create(w(x + dx), w(y + dy), type, flags, 0);
                return CONTINUE;
            }
            case 16 -> {                                    // jmp
                pc = target(word());
                return CONTINUE;
            }
            case 17 -> {                                    // sound_mod: slides of the own sound
                int vt = word(), vs = word(), pt = word(), ps = word();
                if (g.sound.owns(e.soundChannel, e.soundSeq)) {
                    Sound.Channel c = g.sound.owned(e.soundChannel);
                    c.volTarget = vt;
                    c.volStep = vs;
                    c.perTarget = pt;
                    c.perStep = ps;
                }
                return CONTINUE;
            }
            case 18 -> {                                    // shot: explosion particle (display only)
                int type = uword();
                int dx = word(), dy;
                if ((dx & 0xffff) == 0x8000) {
                    dx = e.word(uword());
                    dy = e.word(uword());
                } else {
                    dy = word();
                }
                g.display.particle(e, type, dx, dy, 0, 0);
                return CONTINUE;
            }
            case 19 -> {                                    // loop
                int r = ref();
                int t = word();
                int v = w(get(r) - 1);
                set(r, v);
                if (v == 0) {
                    skipVal();
                } else if (v > 0) {
                    pc = target(t);
                } else {
                    set(r, val());
                    pc = target(t);
                }
                return CONTINUE;
            }
            case 20 -> {
                return KILL;
            }
            case 21 -> {                                    // wait
                e.moveWait = uword();
                return YIELD;
            }
            case 22 -> {                                    // mul8
                int f = val();
                int r = ref();
                set(r, (w(get(r)) * w(f)) >> 8);
                return CONTINUE;
            }
            case 23 -> {                                    // div8
                int d = val();
                int r = ref();
                int n = w(get(r)) << 8;
                int q = d == 0 ? Integer.MAX_VALUE : n / w(d);
                set(r, q == w(q) ? q : n);
                return CONTINUE;
            }
            case 24 -> {                                    // anim_wait
                e.animTimer = w(uword());
                return YIELD;
            }
            case 25, 26, 27 -> {                            // inc_wrap, dec_wrap, pingpong
                int a = word(), b = word();
                int r = ref();
                int wait = uword();
                int v = get(r);
                int c = code >> 2;
                if (c == 25) {
                    v = w(v + 1);
                    if (v == b) v = a;
                } else if (c == 26) {
                    v = w(v - 1);
                    if (v == a) v = b;
                } else if ((v & 0x4000) != 0) {
                    v = w(v - 1);
                    if (v <= a) v = w(v & ~0x4000);
                } else {
                    v = w(v + 1);
                    if (v >= b) v = w(v | 0x4000);
                }
                set(r, v);
                if (wait != 0) {
                    e.animTimer = w(wait - 1);
                    return YIELD;
                }
                return CONTINUE;
            }
            case 28 -> {                                    // damp
                int fx = word(), fy = word();
                return timed(at, () -> damp(e, fx, fy), () -> damp(e, fx, fy));
            }
            case 29 -> {                                    // bonus
                int dx = word(), dy = word(), i1 = word(), i2 = word(), i3 = word();
                int px = w(e.xi() + dx), py = w(e.yi() + dy);
                if (px >= 8 && px <= 0x178) g.pickups.drop(px, py, i1, i2, i3);
                return CONTINUE;
            }
            case 30 -> {                                    // score
                int who = uword();
                int bcd = lng();
                score(e, who, bcd);
                return CONTINUE;
            }
            case 31 -> {                                    // wobble8
                e.wobXPhaseSpd = word();
                e.wobYPhaseSpd = word();
                e.wobXAmpSpd = word();
                e.wobYAmpSpd = word();
                e.wobXPhase = word();
                e.wobYPhase = word();
                e.wobXAmp = word();
                e.wobYAmp = word();
                return CONTINUE;
            }
            case 32 -> {                                    // wobble4
                e.wobXPhaseSpd = word();
                e.wobYPhaseSpd = word();
                e.wobXAmpSpd = word();
                e.wobYAmpSpd = word();
                return CONTINUE;
            }
            case 33, 34 -> {
                return face(at, (code >> 2) == 33);
            }
            case 35 -> {                                    // shot_v: particle (display only)
                int type = uword(), dx = word(), dy = word();
                int vx = val(), vy = val();
                g.display.particle(e, type, dx, dy, vx, vy);
                return CONTINUE;
            }
            case 36 -> {                                    // set_script
                int field = uword();
                int t = target(word());
                if (field == 0x0c) e.moveScript = t;
                else if (field == 0x28) {
                    e.animScript = t;
                    e.animTimer = 0;
                } else e.deathScript = t;
                return CONTINUE;
            }
            case 37 -> {
                return home(at);
            }
            case 38 -> {                                    // difficulty jump
                int base = word(), stride = uword(), div = uword();
                int q = div == 0 ? 0 : (g.difficulty & 0xffff) / div;
                pc = lv.scriptBase + base + w(q * stride);
                return CONTINUE;
            }
            case 39 -> {                                    // score_sub
                int bcd = lng();
                int dd = word();
                Player p = ((e.lastHitBy >> 8) & 0xff) == 0 ? g.players[0] : g.players[1];
                p.score = bcd < p.score ? Bcd.sub(p.score, bcd) : 0;
                g.difficultyBias = w(g.difficultyBias + dd);
                return CONTINUE;
            }
            case 40 -> {                                    // event (display)
                g.display.event(uword());
                return CONTINUE;
            }
            case 41 -> {                                    // effect: decoration (display only)
                int frame = val(), dx = word(), dy = word();
                g.display.decoration(frame, e.dispXi() + dx, e.dispYi() + dy, (e.flags & 0x40) != 0);
                return CONTINUE;
            }
            case 42 -> {                                    // screen bomb request
                g.bombRequest = 1;
                return CONTINUE;
            }
            case 43 -> {
                e.target = nearest(e);
                return CONTINUE;
            }
            case 44 -> {                                    // keep
                return timed(at, () -> step(e), () -> step(e));
            }
            default -> throw new IllegalStateException("opcode " + code + " at " + at);
        }
    }

    /** Timed ops (move, accel, damp, keep): N ticks = N+1 steps; the ticks operand follows the others. */
    private int timed(int at, Runnable start, Runnable step) {
        Enemy e = cur;
        int t = e.moveTimer - 1;
        e.moveTimer = w(t);
        if (t > 0) {
            step.run();
            pc = at;
            return YIELD;
        }
        if (t == 0) {
            step.run();
            skipVal();
            return YIELD;
        }
        start.run();
        int n = val();
        if (n != 0) {
            e.moveTimer = w(n);
            pc = at;
        }
        return YIELD;
    }

    static void step(Enemy e) {
        e.x += e.vx << 8;
        e.y += e.vy << 8;
    }

    private static void accel(Enemy e, int ax, int ay) {
        e.x += e.vx << 8;
        e.vx += ax;
        e.y += e.vy << 8;
        e.vy += ay;
    }

    private static void damp(Enemy e, int fx, int fy) {
        int[] r = dampAxis(e.x, e.vx, fx);
        e.x = r[0];
        e.vx = r[1];
        r = dampAxis(e.y, e.vy, fy);
        e.y = r[0];
        e.vy = r[1];
    }

    private static int[] dampAxis(int pos, int vel, int f) {
        int d1 = vel << 8;
        int out = (vel >>> 24) & 1;
        d1 = (d1 & 0xffff0000) | ((d1 + out) & 0xffff);
        pos += d1;
        int d2 = w(vel) * w(f);
        int bit = (d2 >> 7) & 1;
        d2 >>= 8;
        d2 = (d2 & 0xffff0000) | ((d2 + bit) & 0xffff);
        return new int[]{pos, d2};
    }

    /** #33 face_player / #34 face_velocity. */
    private int face(int at, boolean player) {
        Enemy e = cur;
        int mode = word(), mul = word(), add = word();
        int r = ref();
        e.animTimer = 0;
        int old = w(e.faceTimer);
        int now = w(old - 1);
        e.faceTimer = now;
        if (old > 1) {
            if (!player || (now & 1) != 0) faceCompute(player, mode, mul, add, r);
            pc = at;
            return YIELD;
        }
        if (now == 0) {
            faceCompute(player, mode, mul, add, r);
            skipVal();
            return YIELD;
        }
        faceCompute(player, mode, mul, add, r);
        int v = val();
        if (v < 0) return CONTINUE;
        if (v == 0) return YIELD;
        e.faceTimer = w(v);
        pc = at;
        return YIELD;
    }

    private void faceCompute(boolean player, int mode, int mul, int add, int r) {
        Enemy e = cur;
        int d0, d1;
        if (player) {
            d0 = w(e.xi() - e.target.x);
            d1 = w(e.yi() - e.target.y - ((Math.abs(d0) & 0xffff) >>> 2));
        } else {
            d0 = w(-w(e.vx));
            d1 = w(-w(e.vy));
        }
        set(r, w(dirToVector(d0, d1, mode) * mul + add));
    }

    /** Direction 0..7 (mode &lt; 0) or 0..15 of a vector. */
    static int dirToVector(int d0, int d1, int mode) {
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
        int a = Math.max(w(d1), 16), b = Math.max(w(d0), 16);
        int slope = ((a << 4) & 0xffffffff) / b & 0xffff;
        if (mode < 0) {
            if (slope < 0x26) {
                dir++;
                if (slope < 6) dir++;
            }
            return dir & 7;
        }
        dir *= 2;
        if (slope < 0x50) {
            dir++;
            if (slope < 0x17) {
                dir++;
                if (slope < 0x0a) {
                    dir++;
                    if (slope < 3) dir++;
                }
            }
        }
        return dir & 15;
    }

    /** #37 home. */
    private int home(int at) {
        Enemy e = cur;
        int speed = word(), turn = word();
        int ticks = uword();
        int old = w(e.moveTimer);
        int now = w(old - 1);
        e.moveTimer = now;
        if (old > 1) {
            if ((now & 1) == 0) {
                step(e);
            } else {
                homing(e, speed, turn);
                if (offScreen(e)) return KILL;
            }
            pc = at;
            return YIELD;
        }
        if (now == 0) {
            homing(e, speed, turn);
            return YIELD;
        }
        homing(e, speed, turn);
        if (offScreen(e)) return KILL;
        if (ticks != 0) {
            e.moveTimer = w(ticks);
            pc = at;
        }
        return YIELD;
    }

    private void homing(Enemy e, int speed, int turn) {
        int d2 = (w(e.vx) * w(speed)) >> 12;
        int d3 = (w(e.vy) * w(speed)) >> 12;
        int dx = ((e.target.x << 16) - e.x) >> 15;
        int dy = ((e.target.y << 16 | e.target.yFraction) - e.y) >> 15;
        int a = Math.abs(w(dx)) & 0xffff, b = Math.abs(w(dy)) & 0xffff;
        if (b < a) {
            int t = a;
            a = b;
            b = t;
        }
        int m = w(b + (w(a) >> 1));
        if (m != 0) {
            d2 += w(divs(w(dx) * w(turn), m));
            d3 += w(divs(w(dy) * w(turn), m));
        }
        d3 += 0x10;
        e.vx = d2;
        e.vy = d3;
        e.x += d2 << 8;
        e.y += d3 << 8;
    }

    /** 32/16 signed division: quotient, or the low word of the dividend on overflow. */
    static int divs(int n, int d) {
        int q = n / d;
        return q == w(q) ? q : w(n);
    }

    private boolean offScreen(Enemy e) {
        int sx = w(e.xi() - (g.scrollX >>> 1));
        if (sx + 18 <= 0 || w(sx + 18) >= 0x124) return true;
        int sy = w(e.yi() - g.scrollY + 18);
        return sy < 0 || sy >= 0x124;
    }

    /** The nearer player (two players), else the one in play. */
    Player nearest(Enemy e) {
        if (g.gameMode == 0xc0) {
            Player p1 = g.players[0], p2 = g.players[1];
            int d1 = w(Math.abs(w(p1.x - e.dispXi())) + Math.abs(w(p1.y - e.dispYi())));
            int d2 = w(Math.abs(w(p2.x - e.dispXi())) + Math.abs(w(p2.y - e.dispYi())));
            return w(d2 - d1) >= 0 ? p1 : p2;
        }
        return (g.gameMode & 0x40) != 0 ? g.players[1] : g.players[0];
    }

    // =============================================================================================
    // score

    void score(Enemy e, int who, int bcd) {
        if (who == 0) {
            int o = (byte) e.lastHitBy;
            if (o == 0) g.addScore(g.players[0], bcd);
            else if (o > 0) g.addScore(g.players[1], bcd);
        } else {
            int m = (byte) g.gameMode;
            if (m > 0) g.addScore(g.players[1], bcd);
            else if (m < 0) {
                g.addScore(g.players[0], bcd);
                if ((m & 0x40) != 0) g.addScore(g.players[1], bcd);
            }
        }
        g.scoreTotal = Bcd.add(g.scoreTotal, bcd);
    }

    // =============================================================================================
    // collisions

    private void collide(Enemy e) {
        bombs(e);
        g.players[0].touched = g.players[1].touched = false;
        int list = e.frameList;
        if (bombKilledWithBonus) {
            bombKilledWithBonus = false;
            list = -2;
        }
        int n = list == -2 ? 0 : list < 0 ? -1 : lv.s16(list);
        if (n < 0) return;
        for (int i = 0; i <= n; i++) {
            int frame = list == -2 ? 0 : frameWord(e, lv.s16(list + 2 + 2 * i));
            if (testBox(e, lv.enemyBox(frame))) return;
        }
    }

    private boolean bombKilledWithBonus;

    int frameWord(Enemy e, int w) {
        return w >= 0 ? w : e.word(w & 0x7fff) & 0xbfff;
    }

    private void bombs(Enemy e) {
        if (g.bombActive < 0) {
            Shots.Shot b = g.shots.blast;
            if ((e.flags & 0x80) != 0 && b != null) {
                int dy = e.dispYi(), dx = e.dispXi();
                if (b.blastYLow <= dy && dy <= b.blastYHigh && b.blastXLow <= dx && dx <= b.blastXHigh) {
                    if (damage(e, b.owner, b.damage)) bombDeath(e);
                }
            }
        } else if (g.bombActive > 0 && (e.flags & 0x20) == 0) {
            if (damage(e, 0x80, 600)) bombDeath(e);
        }
    }

    private void bombDeath(Enemy e) {
        boolean dropped = e.bonus != 0;
        die(e);
        if (dropped && g.pickups.lastDropOk) bombKilledWithBonus = true;
    }

    /** True when the object died (stop testing it). */
    private boolean testBox(Enemy e, int[] box) {
        if (w(box[1] - box[0]) < 0) return false;
        int x0 = w(box[0] + e.dispXi()), x1 = w(box[1] + e.dispXi());
        if (e.clipXLow != 0 || e.clipXHigh != 0) {
            if (e.clipXHigh != 0 && e.clipXHigh < x1) {
                x1 = e.clipXHigh;
                if (x1 < x0) return false;
            }
            if (e.clipXLow != 0 && x0 < e.clipXLow) {
                x0 = e.clipXLow;
                if (x1 < x0) return false;
            }
        }
        int top = w(box[2] + e.dispYi()), bot = w(box[3] + e.dispYi());
        if (e.clipYLow != 0 || e.clipYHigh != 0) {
            if (e.clipYHigh == 0) {
                if (bot < e.clipYLow) bot = e.clipYLow;
            } else if (e.clipYHigh < top) {
                top = e.clipYHigh;
            }
        }
        if (bot > top) return false;
        if ((e.flags & 1) == 0) {
            for (Player p : g.players) {
                if (p.contactEnabled && !p.touched && contact(e, p, x0, x1, top, bot)) return true;
            }
        }
        if ((e.flags & 2) == 0) {
            if ((e.flags & 0x10) != 0) {
                g.shots.armoured(e, x0, x1, top, bot);
                return false;
            }
            return g.shots.hit(e, x0, x1, top, bot);
        }
        return false;
    }

    private boolean contact(Enemy e, Player p, int x0, int x1, int top, int bot) {
        int[] a = p.boxA, b = p.boxB;
        if (x1 < a[0] || x0 > a[1]) return false;
        if (!(bot > a[2]) && top >= a[3]) {
            // hit on box A
        } else if (x1 < b[0] || x0 > b[1] || bot > b[2] || top < b[3]) {
            return false;
        }
        p.touched = true;
        if (!p.safe) {
            p.knockMask = 0;
            p.knockForce = 0;
            int dx = e.moveDX >> 16;
            if (dx > 0) {
                p.knockMask = 0xfffd;
                p.knockForce = 0x200;
                p.bank = 0;
                p.knockTicks = 2;
            } else if (dx < -1) {
                p.knockMask = 0xfdff;
                p.knockForce = 0x002;
                p.bank = 0x108;
                p.knockTicks = 2;
            }
            int dy = e.moveDY >> 16;
            if (dy > 0) {
                p.knockMask &= 0xfeff;
                p.knockForce |= 0x001;
                p.knockTicks = 2;
            } else if (dy < -1) {
                p.knockMask &= 0xfffe;
                p.knockForce |= 0x100;
                p.knockTicks = 2;
            }
            if ((e.flags & 0x10) != 0) {
                p.energy = 0;
                p.safe = true;
                p.death = 2;
                return false;
            }
            g.sound.play(p.sfxBase() + 0x20, 0x64, 0x28);
            if (e.energy == 0) {
                e.energy = 1;
                p.invulnTimer = 6;
                p.energy = w(p.energy - 1);
                if (p.energy > 0 && (g.difficulty & 0xffff) >= 0xa8) p.energy = w(p.energy - 1);
            } else {
                p.invulnTimer = 14;
                p.energy = w(p.energy - 3);
                int d = g.difficulty & 0xffff;
                if (p.energy > 0) p.energy = w(p.energy - (d > 0xfa ? 4 : d >>> 6));
            }
            if (p.energy <= 0) {
                p.energy = 0;
                p.safe = true;
                p.death = 2;
            }
        }
        if (w(p.drawFlag) > 0) return false;
        int dmg = 12;
        p.drawFlag = 1;
        if (p.loopIndex >= 0) {
            p.drawFlag = 0x8000;
            dmg = 32;
        }
        if (damage(e, p.pid, dmg)) {
            die(e);
            return true;
        }
        return false;
    }

    /** Takes damage; true = the object dies (unsigned borrow). */
    boolean damage(Enemy e, int attacker, int dmg) {
        if ((e.flags & 4) == 0) e.flags |= 0x8000;
        e.lastHitBy = w(attacker);
        if ((e.flags & 0x400) != 0) g.bossEnergy = w(g.bossEnergy + dmg);
        int old = e.energy & 0xffff;
        e.energy = w(old - dmg);
        return old < (dmg & 0xffff);
    }

    void die(Enemy e) {
        if ((e.flags & 0x400) != 0) {
            g.bossEnergy = w(g.bossEnergy + e.energy);
            e.flags &= ~0x400;
        }
        e.priority = 0;
        int nf = lv.u16(e.deathScript);
        if ((e.flags & 0x8000) != 0) nf |= 0x8000;
        nf |= e.flags & 0xc0;
        e.flags = nf;
        e.moveScript = e.deathScript + 2;
        e.moveTimer = 0;
        e.moveWait = 0;
        int b = e.bonus;
        g.pickups.lastDropOk = false;
        if (b == 0) return;
        e.bonus = 0;
        int px = e.xi(), py = e.yi();
        if (px < 8 || px > 0x178) return;
        int[] icons = g.tables.bonus[b / 6];
        g.pickups.drop(px, py, icons[0], icons[1], icons[2]);
    }
}
