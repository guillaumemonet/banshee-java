package fr.eloane.banshee.engine;

import static fr.eloane.banshee.engine.Fixed.w;

/** The 8 floating pick-ups dropped by enemies: collection by the players, flipping when shot. */
final class Pickups {

    static final class Pickup {
        int state;              // 0 free, -1 floating, 1..10 hit animation
        int x, y;
        final int[] icons = new int[3];
        int index, dx, dy, hits;
    }

    final Game g;
    final Pickup[] slots = new Pickup[8];
    /** Private generator of the drop motion; never reset during a run. */
    int seedA = 0xa743, seedB = 0x71ae;
    /** Set when the last {@link #drop} found a free slot. */
    boolean lastDropOk;

    Pickups(Game g) {
        this.g = g;
        for (int i = 0; i < 8; i++) slots[i] = new Pickup();
    }

    /** Drops the pick-up(s) of a bonus for the players in play. */
    void drop(int px, int py, int i1, int i2, int i3) {
        if (g.gameMode == 0xc0) {
            if (g.splitPowerups) {
                put(px, py, i1, i2, i3);
                put(px, py, i1 + 0x1a, i2 + 0x1a, i3 + 0x1a);
            } else {
                put(px, py, i1 + 0x51, i2 + 0x51, i3 + 0x51);
                put(px, py, i1 + 0x51, i2 + 0x51, i3 + 0x51);
            }
        } else if ((g.gameMode & 0x40) != 0) {
            put(px, py, i1, i2, i3);
        } else if ((g.gameMode & 0x80) != 0) {
            put(px, py, i1 + 0x1a, i2 + 0x1a, i3 + 0x1a);
        }
    }

    private void put(int px, int py, int i1, int i2, int i3) {
        Pickup s = null;
        for (Pickup p : slots) {
            if (p.state == 0) {
                s = p;
                break;
            }
        }
        lastDropOk = s != null;
        if (s == null) return;
        s.state = 5;
        seedA = Fixed.uw(seedA + 0x1376);
        seedB = Fixed.uw(seedB + seedA);
        int dx = (rol3(seedA + g.players[0].x) & 0x1f) - 16;
        int dy = (rol3(seedB + g.players[1].x) & 0x1f) + 16;
        if (dx >= 0 && px >= 0x120) dx = -dx;
        if (dx < 0 && px <= 0x60) dx = -dx;
        s.x = px;
        s.y = py;
        s.icons[0] = i1;
        s.icons[1] = i2;
        s.icons[2] = i3;
        s.index = 0;
        s.dx = dx;
        s.dy = dy;
        s.hits = 0;
        g.sound.play(0xd0, 0x258, 0x30);
    }

    private static int rol3(int v) {
        v &= 0xffff;
        return ((v << 3) | (v >>> 13)) & 0xffff;
    }

    void update() {
        for (Pickup s : slots) {
            if (s.state == 0) continue;
            if (s.y < g.killWindowLow) {
                s.state = 0;
                continue;
            }
            int frame;
            if (s.state < 0) {
                if (collect(s)) continue;
                if (shot(s)) continue;
                frame = s.icons[s.index];
            } else {
                // hit or drop animation: back to floating, on the next icon, when it reaches 10
                s.state++;
                frame = animationFrame(s);
                if (s.state == 10) {
                    s.state = -1;
                    s.index = (s.index + 1) % 3;
                }
            }
            g.display.ground(Display.BANK_PLAYER, s.x, s.y, frame);
            s.x = w(s.x + s.dx);
            s.dx = s.dx == -1 ? 0 : s.dx >> 1;
            s.y = w(s.y + s.dy - 1);
            s.dy = s.dy == -1 ? 0 : s.dy >> 1;
            if (s.y - g.scrollY + 10 < 0) s.state = 0;
        }
    }

    /**
     * Display: frame of the hit / drop animation: white silhouette, the icon, then the flip frames of the
     * owner's set.
     */
    private static int animationFrame(Pickup s) {
        if (s.state < 4) return 0x8093;
        if (s.state < 6) return s.icons[s.index];
        int f = s.state + 0x87;
        if (s.icons[0] >= 0xad) f += s.icons[0] >= 0xe4 ? 0x1a + 0x37 : 0x1a;
        return f;
    }

    private boolean collect(Pickup s) {
        int icon = s.icons[s.index];
        int base;
        Player[] who;
        if (icon < 0xad) {
            base = 0x93;
            who = new Player[]{g.players[1]};
        } else if (icon < 0xe4) {
            base = 0xad;
            who = new Player[]{g.players[0]};
        } else {
            base = 0xe4;
            who = g.players;
        }
        int x0 = s.x - 8, x1 = s.x + 7, top = s.y + 8, bot = s.y - 7;
        for (Player p : who) {
            if (!g.inPlay(p) || p.death >= 0 || !(g.shieldMode != 0 || p.loopIndex < 0)) continue;
            if (!p.overlaps(x0, x1, top, bot)) continue;
            s.state = 0;
            effect(p, icon - base);
            return true;
        }
        return false;
    }

    private boolean shot(Pickup s) {
        int icon = s.icons[s.index];
        int ignore = icon < 0xad ? 0 : icon < 0xe4 ? 2 : -1;
        int x0 = s.x - 8, x1 = s.x + 7, top = s.y + 8, bot = s.y - 7;
        for (Shots.Shot sh = g.shots.tail; sh != null; sh = sh.prev) {
            if (sh.owner == ignore || sh.type >= 0x0c) continue;
            if (top < sh.yBot || bot > sh.yTop) continue;
            boolean h = (sh.xL != Shots.GONE && x1 >= sh.boxL0 && x0 <= sh.boxL1)
                    || (sh.xR != Shots.GONE && x1 >= sh.boxR0 && x0 <= sh.boxR1);
            if (!h) continue;
            s.hits++;
            if (s.hits >= (g.difficultyOption < 0 ? 9 : 16)) {
                g.sound.play(0xe0, 0x258, 0x28);
                s.state = 0;
                g.display.particle(false, 4, s.x << 16, s.y << 16, 0, 0x30000, 0);
                return true;
            }
            g.sound.play(0xc0, 0x226, 0x28);
            s.state = 1;
            s.dy += 20;
            return false;
        }
        return false;
    }

    private void effect(Player p, int t) {
        apply(p, t);
        if (t == 4) {
            g.sound.play(0x220, 0x190, 0x30);
        } else if (t == 11) {
            g.sound.play(0xb0, 0x2bc, 0x40);            // twice: both ears
            g.sound.play(0xb0, 0x2bd, 0x40);
        } else {
            g.sound.play(0x130, 0xe6, 0x30);
        }
    }

    private void apply(Player p, int t) {
        switch (t) {
            case 0 -> {
                if (p.speed != 8) {
                    p.vSpeed++;
                    p.speed += 2;
                }
            }
            case 1 -> {
                if (g.maxGun > p.gun) p.gun += 16;
            }
            case 2 -> {
                if (p.width == 0) p.width = 4;
            }
            case 3 -> p.width = 8;
            case 4 -> {
                if (p.lives != 9) p.lives++;
            }
            case 5 -> {
                if (p.tokens != 3) p.tokens++;
            }
            case 6 -> {
                if (p.loops != 9) p.loops++;
            }
            case 8 -> p.score = Bcd.add(p.score, 0x1000);
            case 9 -> p.score = Bcd.add(p.score, 0x2000);
            case 10 -> p.score = Bcd.add(p.score, 0x5000);
            case 11 -> g.bombRequest = -1;
            case 12 -> {
                if ((p.special == 3 || p.special == 0) && p.specialLevel != 4) p.specialLevel += 2;
                p.special = 3;
            }
            case 13 -> {
                if (p.special == 1 && p.specialLevel != 4) p.specialLevel += 2;
                p.special = 1;
            }
            case 14 -> {
                if (p.special == 2 && p.specialLevel != 4) p.specialLevel += 2;
                p.special = 2;
            }
            case 15 -> {
                p.invulnTimer = 50;
                p.energy = Math.min(p.energy + 6, 18);
            }
            case 16 -> p.podA = 1;
            case 17 -> p.podB = 1;
            case 18 -> {
                if (p.spread != 16) p.spread += 8;
            }
            case 19 -> {
                if (p.spread != 0) p.spread -= 8;
            }
            default -> { }
        }
    }
}
