package fr.eloane.banshee.engine;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Lockstep check of the native engine against reference traces (one line of world state per frame),
 * made outside the repository and found in {@code -Dbanshee.traces} (default {@code ../traces}).
 * Run with {@code gradlew lockstep}; skipped when the traces are absent.
 */
@Tag("lockstep")
class LockstepTest {

    static final Path TRACES = Path.of(System.getProperty("banshee.traces", "../traces"));
    static final Path ASSETS = Path.of(System.getProperty("banshee.assets", "../assets"));
    /** {@code -PnoSound}: the sound fields are not compared. */
    static final boolean NO_SOUND = Boolean.getBoolean("banshee.lockstep.nosound");

    @ParameterizedTest(name = "demo level {0}")
    @ValueSource(ints = {1, 2, 3, 4})
    void demo(int level) throws IOException {
        Path ref = TRACES.resolve("demo" + level + ".trace");
        Assumptions.assumeTrue(Files.exists(ref), "no reference trace " + ref);
        List<String> lines = Files.readAllLines(ref);
        Game g = Game.demo(ASSETS, level);
        for (int f = 0; f < lines.size(); f++) {
            boolean running;
            try {
                running = g.step();
            } catch (RuntimeException ex) {
                fail(String.format("demo %d: frame %d/%d: %s", level, f, lines.size(), ex), ex);
                return;
            }
            String got = g.traceLine(f);
            String want = lines.get(f);
            if (!got.equals(want)) {
                fail(String.format("demo %d: diverges at frame %d/%d, %s%n  want: %s%n  got:  %s",
                        level, f, lines.size(), firstDifference(want, got), clip(want), clip(got)));
            }
            if (!running && f + 1 < lines.size() && g.state() != Game.State.GAME_OVER_FADE) {
                fail("demo " + level + ": ended at frame " + f + " instead of " + (lines.size() - 1));
            }
        }
    }

    @ParameterizedTest(name = "play {0}")
    @ValueSource(strings = {"1_1p", "1_2p", "2_1p", "2_2p", "3_1p", "3_2p", "4_1p", "4_2p", "5_1p", "5_2p"})
    void play(String name) throws IOException {
        Path ref = TRACES.resolve("play" + name + ".trace");
        Path in = TRACES.resolve("inputs/level" + name + ".txt");
        Assumptions.assumeTrue(Files.exists(ref) && Files.exists(in), "no reference trace " + ref);
        int level = name.charAt(0) - '0', players = name.charAt(2) - '0';
        GameOptions o = new GameOptions();
        o.infiniteLives = true;
        o.invincible = false;
        Game g = Game.play(ASSETS, level, players, o);
        compare("play " + name, g, Files.readAllLines(ref), script(in), false, false);
        Path snd = TRACES.resolve("sound/play" + name + ".sound");
        if (Files.exists(snd) && !NO_SOUND) compareSound("play " + name, level, players, o, Files.readAllLines(snd), script(in));
    }

    /**
     * Scripted plays with the menu options, the keyboard (pause, quit, level skip) and the sound field:
     * {@code <name>.trace} (lines with {@code | S ...}), {@code inputs/<name>.txt}, {@code <name>.records}
     * (end state, level-end flag, high-score records).
     */
    @ParameterizedTest(name = "options {0}")
    @ValueSource(strings = {"easy1_1p", "hard2_2p", "quit3_1p", "chain_1p"})
    void options(String name) throws IOException {
        Path ref = TRACES.resolve(name + ".trace");
        Path in = TRACES.resolve("inputs/" + name + ".txt");
        Assumptions.assumeTrue(Files.exists(ref) && Files.exists(in), "no reference trace " + ref);
        boolean chain = name.startsWith("chain");
        int level = chain ? 1 : name.charAt(name.length() - 4) - '0';
        int players = name.charAt(name.length() - 2) - '0';
        GameOptions o = new GameOptions();
        o.difficulty = name.startsWith("easy") ? -1 : name.startsWith("hard") ? 1 : 0;
        o.infiniteLives = chain;
        o.invincible = false;
        Game g = Game.play(ASSETS, level, players, o);
        g.sound().referenceEngine = true;
        Game end = compare(name, g, Files.readAllLines(ref), script(in), true, chain);
        Path rec = TRACES.resolve(name + ".records");
        if (Files.exists(rec)) {
            StringBuilder r = new StringBuilder();
            r.append("end=").append(end.state()).append(" level=").append(end.level())
                    .append(" flag=").append(end.levelEndFlag()).append(" records=");
            for (int[] x : end.scoreRecords(end.state() == Game.State.GAME_COMPLETE)) {
                r.append(' ').append(x[0]).append(':').append(x[1]);
            }
            org.junit.jupiter.api.Assertions.assertEquals(Files.readString(rec).strip(), r.toString(), name + " records");
        }
    }

    /** Input script: frame -> {p1, p2, keys held (1 Esc, 2 P, 4 F1)}. */
    static TreeMap<Integer, int[]> script(Path in) throws IOException {
        TreeMap<Integer, int[]> script = new TreeMap<>();
        for (String l : Files.readAllLines(in)) {
            l = l.strip();
            if (l.isEmpty() || l.startsWith("#")) continue;
            String[] p = l.split("\\s+");
            script.put(Integer.parseInt(p[0]), new int[]{Integer.decode(p[1]), Integer.decode(p[2]),
                p.length > 3 ? Integer.decode(p[3]) : 0});
        }
        return script;
    }

    /** Amiga key codes of the script's key bits. */
    private static final int[][] KEYS = {{1, 0x45}, {2, 0x19}, {4, 0x50}};

    /**
     * Steps the game with the script and compares every line; with {@code sound} the reference lines carry the
     * sound field, else it is not compared. With {@code chain} a completed level goes on with the next one (fire
     * held = join). Returns the last level's game.
     */
    private static Game compare(String what, Game g, List<String> lines, TreeMap<Integer, int[]> script,
                                boolean sound, boolean chain) {
        int keys = 0;
        for (int f = 0; f < lines.size(); f++) {
            var e = script == null ? null : script.floorEntry(f);
            if (e != null) {
                g.setInput(0, e.getValue()[0]);
                g.setInput(1, e.getValue()[1]);
                int k = e.getValue()[2];
                for (int[] kc : KEYS) {
                    if (((k ^ keys) & kc[0]) != 0) g.key(kc[1], (k & kc[0]) != 0);
                }
                keys = k;
            }
            boolean running;
            try {
                running = g.step();
            } catch (RuntimeException ex) {
                fail(String.format("%s: frame %d/%d: %s", what, f, lines.size(), ex), ex);
                return g;
            }
            boolean withSound = sound && !NO_SOUND;
            String got = g.traceLine(f) + (withSound ? g.sound().traceField() : "");
            String want = lines.get(f);
            if (sound && !withSound) want = want.replaceFirst(" \\| S .*$| \\| S$", "");
            if (!got.equals(want)) {
                fail(String.format("%s: diverges at frame %d/%d, %s%n  want: %s%n  got:  %s",
                        what, f, lines.size(), firstDifference(want, got), clip(want, got), clip(got, want)));
            }
            if (!running && chain && g.state() == Game.State.LEVEL_COMPLETE) {
                int fire = (e != null && (e.getValue()[0] & Input.FIRE) != 0 ? 0x80 : 0)
                        | (e != null && (e.getValue()[1] & Input.FIRE) != 0 ? 0x40 : 0);
                Game next = g.nextLevel();
                next.sound().referenceEngine = g.sound().referenceEngine;
                next.start(fire == 0 ? 0x80 : fire);
                g = next;                           // keys still held give no new event
                g.setInput(0, e == null ? 0 : e.getValue()[0]);
                g.setInput(1, e == null ? 0 : e.getValue()[1]);
                continue;
            }
            if (!running && f + 1 < lines.size() && g.state() != Game.State.GAME_OVER_FADE) {
                fail(what + ": ended at frame " + f + " instead of " + (lines.size() - 1));
            }
        }
        return g;
    }

    /** The sound fields of a play (reference: one {@code | S ...} field per line). */
    private static void compareSound(String what, int level, int players, GameOptions o, List<String> lines,
                                     TreeMap<Integer, int[]> script) {
        Game g = Game.play(ASSETS, level, players, o);
        g.sound().referenceEngine = true;
        for (int f = 0; f < lines.size(); f++) {
            var e = script.floorEntry(f);
            if (e != null) {
                g.setInput(0, e.getValue()[0]);
                g.setInput(1, e.getValue()[1]);
            }
            g.step();
            String got = g.sound().traceField();
            if (!got.equals(lines.get(f))) {
                fail(String.format("%s sound: diverges at frame %d/%d%n  want: %s%n  got:  %s", what, f,
                        lines.size(), clip(lines.get(f), got), clip(got, lines.get(f))));
            }
        }
    }

    /** The first field (token, with its section P1 / P2 / E) that differs. */
    static String firstDifference(String want, String got) {
        String[] a = want.split(" "), b = got.split(" ");
        String section = "";
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            String x = i < a.length ? a[i] : "<none>", y = i < b.length ? b[i] : "<none>";
            if (x.equals("|") && i + 1 < a.length) section = a[i + 1] + " ";
            if (!x.equals(y)) return "field " + section + x + " (got " + y + ")";
        }
        return "same fields";
    }

    static String clip(String s) {
        return s.length() > 240 ? s.substring(0, 240) + "..." : s;
    }

    /** The line around its first difference with the other one. */
    static String clip(String s, String other) {
        int d = 0;
        while (d < s.length() && d < other.length() && s.charAt(d) == other.charAt(d)) d++;
        int from = Math.max(0, d - 120);
        String c = s.substring(from, Math.min(s.length(), d + 160));
        return (from > 0 ? "..." : "") + c + (d + 160 < s.length() ? "..." : "");
    }
}
