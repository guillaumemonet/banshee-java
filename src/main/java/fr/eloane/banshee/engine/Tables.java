package fr.eloane.banshee.engine;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The tables the engine reads from the player's own game executable (its two data blocks, unpacked by the data
 * build). Where each one lies is listed in {@code exe-tables.properties}: the port holds their places, never
 * their values.
 */
public final class Tables {

    /** Name to "file offset [layout count]", see the resource file. */
    private static final Properties LAYOUT = new Properties();

    static {
        try (InputStream in = Tables.class.getResourceAsStream("exe-tables.properties")) {
            if (in == null) throw new IllegalStateException("exe-tables.properties missing");
            LAYOUT.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static final Pattern FIELD = Pattern.compile("(\\d*)([bBwWlx])");

    private static String[] entry(String name) {
        String v = LAYOUT.getProperty(name);
        if (v == null) throw new IllegalArgumentException("no executable table " + name);
        return v.trim().split("\\s+");
    }

    /** Data offset of a named place in the player's executable. */
    public static int offset(String name) {
        return Integer.decode(entry(name)[1]);
    }

    private final Path dir;
    private final Map<String, byte[]> files = new HashMap<>();
    private final short[] cos = new short[1024];
    /** The two data blocks of the game executable. */
    private final byte[] block0, block1;
    /** The cosine table as stored, plus the byte that follows it (read at any byte offset by one routine). */
    private final byte[] cosBytes = new byte[2049];
    /** Death bonus: three pick-up icons per entry (player-2 icon numbers), entry = bonus / 6. */
    final int[][] bonus;

    Tables(Path extracted) {
        dir = extracted.resolve("bans_exe");
        block0 = file("bans_h0");
        block1 = file("bans_h1");
        int at = offset("cosine");
        for (int i = 0; i < 1024; i++) {
            cos[i] = (short) ((block1[at + 2 * i] & 0xff) << 8 | block1[at + 2 * i + 1] & 0xff);
        }
        System.arraycopy(block1, at, cosBytes, 0, cosBytes.length);
        bonus = rows("bonus", 3);
    }

    /** The tables of the game whose data were built beside {@code assets} (for the screens around the game). */
    public static Tables forAssets(Path assets) {
        return new Tables(Game.extracted(assets));
    }

    /** The whole file a named place lies in (for records that point to other places of the same file). */
    public byte[] fileOf(String name) {
        return file(entry(name)[0]);
    }

    private byte[] file(String name) {
        return files.computeIfAbsent(name, n -> {
            try {
                return Files.readAllBytes(dir.resolve(n + ".bin"));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    /** A named table, its fields in order (records repeated as many times as listed). */
    public int[] table(String name) {
        String[] e = entry(name);
        byte[] d = file(e[0]);
        int p = Integer.decode(e[1]);
        int count = Integer.parseInt(e[3]);
        int[] reps = new int[e[2].length()];
        char[] kinds = new char[e[2].length()];
        int fields = 0, perRecord = 0;
        Matcher m = FIELD.matcher(e[2]);
        while (m.find()) {
            reps[fields] = m.group(1).isEmpty() ? 1 : Integer.parseInt(m.group(1));
            kinds[fields] = m.group(2).charAt(0);
            if (kinds[fields] != 'x') perRecord += reps[fields];
            fields++;
        }
        int[] out = new int[perRecord * count];
        int n = 0;
        for (int r = 0; r < count; r++) {
            for (int f = 0; f < fields; f++) {
                for (int k = 0; k < reps[f]; k++) {
                    switch (kinds[f]) {
                        case 'x' -> p++;
                        case 'b' -> out[n++] = d[p++];
                        case 'B' -> out[n++] = d[p++] & 0xff;
                        case 'w' -> { out[n++] = (short) ((d[p] & 0xff) << 8 | d[p + 1] & 0xff); p += 2; }
                        case 'W' -> { out[n++] = (d[p] & 0xff) << 8 | d[p + 1] & 0xff; p += 2; }
                        default -> {
                            out[n++] = (d[p] & 0xff) << 24 | (d[p + 1] & 0xff) << 16 | (d[p + 2] & 0xff) << 8
                                    | d[p + 3] & 0xff;
                            p += 4;
                        }
                    }
                }
            }
        }
        return out;
    }

    /** A named table cut into rows of {@code width} values. */
    public int[][] rows(String name, int width) {
        int[] t = table(name);
        int[][] out = new int[t.length / width][];
        for (int i = 0; i < out.length; i++) {
            out[i] = Arrays.copyOfRange(t, i * width, i * width + width);
        }
        return out;
    }

    /** Cosine at a byte index (masked with 0x7fe), amplitude 4096. */
    int cos(int index) {
        return cos[(index & 0x7fe) >> 1];
    }

    /** Signed big-endian word at any byte offset 0..0x7ff of the cosine table (odd offsets straddle entries). */
    int cosWordAt(int offset) {
        return (short) ((cosBytes[offset] & 0xff) << 8 | cosBytes[offset + 1] & 0xff);
    }

    /** Signed word of the first data block at a data offset. */
    int word0(int offset) {
        return (short) ((block0[offset] & 0xff) << 8 | block0[offset + 1] & 0xff);
    }

    /** Unsigned byte of the first data block at a data offset. */
    int byte0(int offset) {
        return block0[offset] & 0xff;
    }

    /** Long of the first data block at a data offset. */
    int long0(int offset) {
        return word0(offset) << 16 | word0(offset + 2) & 0xffff;
    }

    /** Signed word of the second data block at a data offset. */
    int word1(int offset) {
        return (short) ((block1[offset] & 0xff) << 8 | block1[offset + 1] & 0xff);
    }
}
