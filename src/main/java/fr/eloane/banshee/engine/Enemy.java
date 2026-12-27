package fr.eloane.banshee.engine;

/**
 * One enemy object (also enemy bullets, turrets, bosses parts). Positions and velocities are 16.16 fixed point
 * (velocity in 1/256 px per tick). Scripts address the fields by their number ({@link #word}/{@link #setWord}).
 */
final class Enemy {

    final int slot;
    Enemy next, prev;               // active list
    Enemy nextFree;
    boolean active;

    Player target;
    int moveScript, animScript, deathScript;   // cursors: offsets in the level file
    int x, y, dispX, dispY;                    // 16.16
    int moveDX, moveDY;                        // old displayed - new displayed (16.16)
    int frameList = -1;                        // offset of the frame block in the level file, -1 = empty
    int vx, vy;                                // 1/256 px per tick
    int unused3c;
    int flags, prevFlags;
    int clipXLow, clipXHigh, clipYLow, clipYHigh;
    final int[] vars = new int[9];             // script variables (fields 0x4a..0x5a)
    int spawnSignal;
    int spawnVX, spawnVY;
    int wobXAmp, wobYAmp, wobXAmpSpd, wobYAmpSpd, wobXPhase, wobYPhase, wobXPhaseSpd, wobYPhaseSpd;
    int energy;
    int animTimer, moveTimer, moveWait;
    int priority;
    int faceTimer;
    int bonus;
    int lastHitBy;
    int soundChannel, soundSeq;

    Enemy(int slot) {
        this.slot = slot;
    }

    int xi() {
        return x >> 16;
    }

    int yi() {
        return y >> 16;
    }

    int dispXi() {
        return dispX >> 16;
    }

    int dispYi() {
        return dispY >> 16;
    }

    private static int hi(int l) {
        return (short) (l >> 16);
    }

    private static int lo(int l) {
        return (short) l;
    }

    private static int setHi(int l, int v) {
        return (v << 16) | (l & 0xffff);
    }

    private static int setLo(int l, int v) {
        return (l & 0xffff0000) | (v & 0xffff);
    }

    /** Signed word of a field, by its number as used in the scripts. */
    int word(int off) {
        if (off >= 0x4a && off <= 0x5a && (off & 1) == 0) return (short) vars[(off - 0x4a) >> 1];
        return switch (off) {
            case 0x10 -> hi(x); case 0x12 -> lo(x);
            case 0x14 -> hi(y); case 0x16 -> lo(y);
            case 0x18 -> hi(dispY); case 0x1a -> lo(dispY);
            case 0x1c -> hi(dispX); case 0x1e -> lo(dispX);
            case 0x20 -> hi(moveDX); case 0x22 -> lo(moveDX);
            case 0x24 -> hi(moveDY); case 0x26 -> lo(moveDY);
            case 0x34 -> hi(vx); case 0x36 -> lo(vx);
            case 0x38 -> hi(vy); case 0x3a -> lo(vy);
            case 0x3c -> (short) unused3c;
            case 0x3e -> (short) flags; case 0x40 -> (short) prevFlags;
            case 0x42 -> (short) clipXLow; case 0x44 -> (short) clipXHigh;
            case 0x46 -> (short) clipYLow; case 0x48 -> (short) clipYHigh;
            case 0x5c -> (short) spawnSignal;
            case 0x5e -> hi(spawnVX); case 0x60 -> lo(spawnVX);
            case 0x62 -> hi(spawnVY); case 0x64 -> lo(spawnVY);
            case 0x66 -> (short) wobXAmp; case 0x68 -> (short) wobYAmp;
            case 0x6a -> (short) wobXAmpSpd; case 0x6c -> (short) wobYAmpSpd;
            case 0x6e -> (short) wobXPhase; case 0x70 -> (short) wobYPhase;
            case 0x72 -> (short) wobXPhaseSpd; case 0x74 -> (short) wobYPhaseSpd;
            case 0x76 -> (short) energy; case 0x78 -> (short) animTimer;
            case 0x7a -> (short) moveTimer; case 0x7c -> (short) moveWait;
            case 0x7e -> (short) priority; case 0x80 -> (short) faceTimer;
            case 0x82 -> (short) bonus; case 0x84 -> (short) lastHitBy;
            case 0x8a -> (short) soundSeq;
            default -> throw new IllegalArgumentException("enemy field 0x" + Integer.toHexString(off));
        };
    }

    void setWord(int off, int v) {
        v = (short) v;
        if (off >= 0x4a && off <= 0x5a && (off & 1) == 0) {
            vars[(off - 0x4a) >> 1] = v;
            return;
        }
        switch (off) {
            case 0x10 -> x = setHi(x, v); case 0x12 -> x = setLo(x, v);
            case 0x14 -> y = setHi(y, v); case 0x16 -> y = setLo(y, v);
            case 0x18 -> dispY = setHi(dispY, v); case 0x1a -> dispY = setLo(dispY, v);
            case 0x1c -> dispX = setHi(dispX, v); case 0x1e -> dispX = setLo(dispX, v);
            case 0x20 -> moveDX = setHi(moveDX, v); case 0x22 -> moveDX = setLo(moveDX, v);
            case 0x24 -> moveDY = setHi(moveDY, v); case 0x26 -> moveDY = setLo(moveDY, v);
            case 0x34 -> vx = setHi(vx, v); case 0x36 -> vx = setLo(vx, v);
            case 0x38 -> vy = setHi(vy, v); case 0x3a -> vy = setLo(vy, v);
            case 0x3c -> unused3c = v;
            case 0x3e -> flags = v & 0xffff; case 0x40 -> prevFlags = v & 0xffff;
            case 0x42 -> clipXLow = v; case 0x44 -> clipXHigh = v;
            case 0x46 -> clipYLow = v; case 0x48 -> clipYHigh = v;
            case 0x5c -> spawnSignal = v;
            case 0x5e -> spawnVX = setHi(spawnVX, v); case 0x60 -> spawnVX = setLo(spawnVX, v);
            case 0x62 -> spawnVY = setHi(spawnVY, v); case 0x64 -> spawnVY = setLo(spawnVY, v);
            case 0x66 -> wobXAmp = v; case 0x68 -> wobYAmp = v;
            case 0x6a -> wobXAmpSpd = v; case 0x6c -> wobYAmpSpd = v;
            case 0x6e -> wobXPhase = v; case 0x70 -> wobYPhase = v;
            case 0x72 -> wobXPhaseSpd = v; case 0x74 -> wobYPhaseSpd = v;
            case 0x76 -> energy = v; case 0x78 -> animTimer = v;
            case 0x7a -> moveTimer = v; case 0x7c -> moveWait = v;
            case 0x7e -> priority = v; case 0x80 -> faceTimer = v;
            case 0x82 -> bonus = v; case 0x84 -> lastHitBy = v;
            case 0x8a -> soundSeq = v;
            default -> throw new IllegalArgumentException("enemy field 0x" + Integer.toHexString(off));
        }
    }
}
