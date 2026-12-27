package fr.eloane.banshee.engine;

/** One player ship. */
final class Player {

    /** 0 for player 1, 2 for player 2 (column in the two-player tables). */
    final int pid;
    /** Bit of this player in the game-mode, fire and loop-press bytes (7 = P1, 6 = P2). */
    final int bit;

    int x, y, prevX;
    /** Fraction word below y: only the automatic flight changes it (toggles 0x8000 each tick); homing reads it. */
    int yFraction;
    int score;                  // 8 BCD digits
    int nextLifeScore;          // BCD
    int lives, loops;
    int energy = 18;
    int gun, width, speed = 2, vSpeed = 5;
    int special = -1, specialLevel, spread, tokens, podA, podB;
    int death = -1;
    int loopIndex = -1;
    int invulnTimer = 50;
    int bank = Bank.CENTRE;
    boolean banking, safe;
    int input;                  // direction bits of this tick: 0x100 up, 0x001 down, 0x200 left, 0x002 right
    int animCounter = 1;
    /** Shield animation phase 0..11 (display only). */
    int shieldAnim;
    int engineTarget;
    int gunDelay, gunBurst, podDelay, podBurst, specialDelay, spreadCycle;
    int drawFlag;
    int knockTicks, knockMask, knockForce;
    boolean touched, contactEnabled;
    /** Levels 4/5: the ship was found in a light beam at the end of the last tick. */
    boolean lit;
    /** Hit boxes {x0, x1, yTop, yBottom}: A = wings, B = body. */
    final int[] boxA = new int[4], boxB = new int[4];

    Player(int index) {
        pid = index * 2;
        bit = index == 0 ? 7 : 6;
        x = index == 0 ? 144 : 240;
    }

    /** Engine sound: pitch (even index into the pitch table), its target, volume, channel handle and sequence. */
    int enginePitch = 0x32, engineVol, engineChannel = -1, engineSeq = -1;

    /** Explosion sound; + 0x10 falling, + 0x20 hit (global sound table). */
    int sfxBase() {
        return pid == 0 ? 0x30 : 0x80;
    }

    int engineSfx() {
        return pid == 0 ? 0x10 : 0x60;
    }

    int shotSfx() {
        return pid == 0 ? 0x20 : 0x70;
    }

    /** State after a (re)spawn. */
    void respawn(int scrollY) {
        nextLifeScore = ((score >>> 16) + 1) << 16;
        y = scrollY + 64;
        prevX = x;
        gunDelay = gunBurst = podDelay = podBurst = specialDelay = spreadCycle = 0;
        animCounter = 1;
        energy = 18;
        invulnTimer = 50;
        bank = Bank.CENTRE;
        banking = false;
        loopIndex = -1;
        death = -1;
    }

    /** Overlap of a box with the ship (box A, then box B; B is not tried when A misses in x). */
    boolean overlaps(int x0, int x1, int top, int bot) {
        if (x1 < boxA[0] || x0 > boxA[1]) return false;
        if (!(bot > boxA[2]) && top >= boxA[3]) return true;
        return !(x1 < boxB[0] || x0 > boxB[1] || bot > boxB[2] || top < boxB[3]);
    }

    /** A field read by an enemy script through its target (field numbers of the scripts). */
    int word(int off) {
        return switch (off) {
            case 0x00 -> 0;
            case 0x10 -> x;
            case 0x12 -> 0;
            case 0x14 -> y;
            case 0x16 -> (short) yFraction;
            case 0x28 -> pid;
            case 0x44 -> death;
            case 0x42 -> loopIndex;
            case 0x5c -> lives;
            case 0x64 -> energy;
            default -> throw new IllegalArgumentException("player field 0x" + Integer.toHexString(off));
        };
    }
}
