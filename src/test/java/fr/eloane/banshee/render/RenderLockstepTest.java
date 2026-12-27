package fr.eloane.banshee.render;

import fr.eloane.banshee.engine.Game;
import fr.eloane.banshee.engine.GameOptions;
import fr.eloane.kit.display.image.Picture;
import fr.eloane.kit.display.image.Png;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pixel check of the renderer against reference pictures (320x256, the picture after the step of frame F):
 * the demos ({@code ../traces/frames/demoN_FFFFF.png}, every 25th frame) and the scripted plays
 * ({@code ../traces/play-frames/frames/playL_Pp_FFFFF.png}, every 50th frame, inputs of
 * {@code ../traces/inputs/levelL_Pp.txt}, infinite lives; plus every 10th frame while a sprite boss or the ripples are
 * on screen, {@code ../traces/play-frames/boss/frames/}). On a difference the first frame that differs is reported
 * with its pixel count and bounding box, and a diff picture is written to {@code build/render-diff/} (reference
 * left, ours middle, differences right in red).
 *
 * <p>{@code -Dbanshee.render.all=true} checks every picture of a run before failing (summary per run);
 * {@code -Dbanshee.render.from=F} skips the pictures before frame F; {@code -Dbanshee.render.only=play2_1p,demo3}
 * runs only those.
 */
@Tag("lockstep")
class RenderLockstepTest {

    static final Path TRACES = Path.of(System.getProperty("banshee.traces", "../traces"));
    static final Path ASSETS = Path.of(System.getProperty("banshee.assets", "../assets"));

    @ParameterizedTest(name = "demo level {0}")
    @ValueSource(ints = {1, 2, 3, 4})
    void demo(int level) throws IOException {
        Path frames = TRACES.resolve("frames");
        String base = "demo" + level;
        Assumptions.assumeTrue(Files.exists(picture(frames, base, 0)), "reference pictures absent");
        run(base, Game.demo(ASSETS, level), frames, 25, null, null);
    }

    @ParameterizedTest(name = "play {0}")
    @ValueSource(strings = {"1_1p", "1_2p", "2_1p", "2_2p", "3_1p", "3_2p", "4_1p", "4_2p", "5_1p", "5_2p"})
    void play(String name) throws IOException {
        Path frames = TRACES.resolve("play-frames").resolve("frames");
        Path in = TRACES.resolve("inputs/level" + name + ".txt");
        String base = "play" + name;
        Assumptions.assumeTrue(Files.exists(picture(frames, base, 0)) && Files.exists(in),
                "reference pictures absent");
        TreeMap<Integer, int[]> script = new TreeMap<>();
        for (String l : Files.readAllLines(in)) {
            l = l.strip();
            if (l.isEmpty() || l.startsWith("#")) continue;
            String[] p = l.split("\\s+");
            script.put(Integer.parseInt(p[0]), new int[]{Integer.decode(p[1]), Integer.decode(p[2])});
        }
        GameOptions o = new GameOptions();
        o.infiniteLives = true;
        o.invincible = false;
        Game g = Game.play(ASSETS, name.charAt(0) - '0', name.charAt(2) - '0', o);
        run(base, g, frames, 50, TRACES.resolve("play-frames").resolve("boss").resolve("frames"), script);
    }

    private static Path picture(Path frames, String base, int f) {
        return frames.resolve(String.format("%s_%05d.png", base, f));
    }

    /**
     * Steps a game and compares the picture of every {@code every}-th frame, and of every 10th frame that has a
     * picture in {@code dense} (when not null).
     */
    private static void run(String base, Game g, Path frames, int every, Path dense, TreeMap<Integer, int[]> script)
            throws IOException {
        String only = System.getProperty("banshee.render.only", "");
        Assumptions.assumeTrue(only.isEmpty() || java.util.Arrays.asList(only.split(",")).contains(base),
                "not selected");
        int last = 0;
        while (Files.exists(picture(frames, base, last + every))) last += every;
        int from = Integer.getInteger("banshee.render.from", 0);
        boolean all = Boolean.getBoolean("banshee.render.all");
        NativeRenderer r = new NativeRenderer(ASSETS, g);
        r.referenceQuirks = true;               // the reference pictures have them
        int[] rgb = new int[NativeRenderer.W * NativeRenderer.H];
        String first = null;
        int bad = 0, checked = 0;
        for (int f = 0; f <= last; f++) {
            if (script != null) {
                var e = script.floorEntry(f);
                if (e != null) {
                    g.setInput(0, e.getValue()[0]);
                    g.setInput(1, e.getValue()[1]);
                }
            }
            if (!g.step() && f < last && g.state() != Game.State.GAME_OVER_FADE) fail(base + ": ended at frame " + f);
            r.frame();
            if (f < from) continue;
            Path pic = picture(frames, base, f);
            if (f % every != 0) {
                if (dense == null || f % 10 != 0) continue;
                pic = picture(dense, base, f);
                if (!Files.exists(pic)) continue;
            }
            r.render(rgb);
            Picture ref = Png.read(pic);
            checked++;
            String diff = compare(base, f, ref, rgb);
            if (diff == null) continue;
            bad++;
            if (first == null) first = diff;
            if (!all) fail(diff);
            System.out.println(diff);
        }
        System.out.println(base + ": " + checked + " pictures checked, " + bad + " differ");
        if (first != null) fail(bad + "/" + checked + " pictures differ; first: " + first);
    }

    /** Null when equal, else a description (and a diff picture in build/render-diff). */
    private static String compare(String base, int f, Picture ref, int[] rgb) throws IOException {
        int w = NativeRenderer.W, h = NativeRenderer.H;
        int n = 0, x0 = w, y0 = h, x1 = -1, y1 = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if ((ref.getRGB(x, y) & 0xffffff) == (rgb[y * w + x] & 0xffffff)) continue;
                n++;
                x0 = Math.min(x0, x);
                y0 = Math.min(y0, y);
                x1 = Math.max(x1, x);
                y1 = Math.max(y1, y);
            }
        }
        if (n == 0) return null;
        Picture d = new Picture(3 * w, h, true);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int a = ref.getRGB(x, y) & 0xffffff, b = rgb[y * w + x] & 0xffffff;
                d.setRGB(x, y, 0xff000000 | a);
                d.setRGB(w + x, y, 0xff000000 | b);
                d.setRGB(2 * w + x, y, a == b ? 0xff000000 | ((a >> 2) & 0x3f3f3f) : 0xffff0000);
            }
        }
        Path out = Path.of("build", "render-diff", String.format("%s_%05d.png", base, f));
        Files.createDirectories(out.getParent());
        Png.write(d, out);
        return String.format("%s frame %d: %d pixels differ, box x %d..%d y %d..%d (diff %s)",
                base, f, n, x0, x1, y0, y1, out.toAbsolutePath());
    }
}
