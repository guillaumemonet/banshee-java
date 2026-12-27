package fr.eloane.banshee.engine;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** The logic file of a level ({@code levelNf} / {@code bossf}, unpacked): header values and data blocks. */
public final class LevelData {

    private static final String[][] FILES = {
        {"disk2", "level1f"}, {"disk3", "level2f"}, {"disk4", "level3f"}, {"disk4", "level4f"}, {"disk1", "bossf"}};
    private static final String[][] GRAPHICS = {
        {"disk2", "level1c"}, {"disk3", "level2c"}, {"disk3", "level3c"}, {"disk4", "level4c"}, {"disk1", "bossc"}};
    private static final String[][] PLAYER = {
        {"disk2", "plyrmisc"}, {"disk2", "plyrmisc"}, {"disk2", "plyrmisc"}, {"disk4", "plyrmisc4"}, {"disk4", "plyrmisc4"}};

    final byte[] d;
    /** Graphics file of the level: only its sprite frame table is used (hit boxes). */
    final byte[] gfx;
    final int frameTable;
    /** Player sprite bank: hit boxes of the ships and of their shots. */
    final byte[] player;
    final int typeTable, scriptBase;
    final int number;
    final int minGun, maxGun, minSpeed;
    final int demo;
    final int spawnList;

    LevelData(byte[] d, byte[] gfx, byte[] player) {
        this.d = d;
        this.gfx = gfx;
        this.player = player;
        frameTable = be32(gfx, 8);
        typeTable = u32(0x0e);
        scriptBase = u32(0x12);
        number = u16(0);
        spawnList = u32(0x1c);
        minGun = s16(0x36);
        maxGun = s16(0x38);
        minSpeed = s16(0x3a);
        demo = u32(0x3c);
    }

    /** Loads level 1..5 from the extracted game files. */
    public static LevelData load(Path extracted, int level) {
        return new LevelData(read(extracted, FILES[level - 1]), read(extracted, GRAPHICS[level - 1]),
                read(extracted, PLAYER[level - 1]));
    }

    private static byte[] read(Path extracted, String[] f) {
        try {
            return Files.readAllBytes(extracted.resolve("unpacked").resolve(f[0]).resolve(f[1]));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int be16(byte[] b, int p) {
        return (short) ((b[p] & 0xff) << 8 | b[p + 1] & 0xff);
    }

    private static int be32(byte[] b, int p) {
        return (be16(b, p) << 16) | (be16(b, p + 2) & 0xffff);
    }

    /**
     * A copy of a data block of the graphics file (offset from the block table at the start of the file, size from
     * the word before the block: number of words - 1), null if the entry is 0.
     */
    byte[] graphicsBlock(int index) {
        int p = be32(gfx, 4 * index);
        if (p <= 0 || p >= gfx.length) return null;
        int size = ((be16(gfx, p - 2) & 0xffff) + 1) * 2;
        return java.util.Arrays.copyOfRange(gfx, p, Math.min(gfx.length, p + size));
    }

    /** Hit box {x0, x1, yTop, yBottom} of a level sprite frame (1-based; 16-bit index arithmetic). */
    int[] enemyBox(int frame) {
        int p = frameTable + (short) (frame * 20) - 4;
        return new int[]{be16(gfx, p), be16(gfx, p + 2), be16(gfx, p + 4), be16(gfx, p + 6)};
    }

    /**
     * Word of the ship silhouette used by the light-beam test (31 lines of 40 bytes, in the fourth block of the
     * graphics file; levels with a light layer only).
     */
    int shipSilhouette(int line, int word) {
        int p = be32(gfx, 12) + 0x1d38 + line * 40 + 2 * word;
        return be16(gfx, p) & 0xffff;
    }

    /** Hit box of a player sprite frame (1-based). */
    int[] playerBox(int frame) {
        int p = frame * 20 - 4;
        return new int[]{be16(player, p), be16(player, p + 2), be16(player, p + 4), be16(player, p + 6)};
    }

    /** File offset of the record of an enemy type (byte offset in the type table). */
    int typeRecord(int typeOffset) {
        return u32(typeTable + (short) typeOffset);
    }

    int u16(int p) {
        return (d[p] & 0xff) << 8 | d[p + 1] & 0xff;
    }

    int s16(int p) {
        return (short) u16(p);
    }

    int u32(int p) {
        return u16(p) << 16 | u16(p + 2);
    }
}
