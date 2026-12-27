package fr.eloane.banshee.ui;

import fr.eloane.kit.display.image.Picture;

import fr.eloane.kit.display.image.Painter;

import fr.eloane.banshee.audio.Music;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.function.IntConsumer;

/**
 * Common machinery of the picture sequences (intro, Core logo, ending), shown on an 8-bitplane
 * screen: bitplanes 0-3 ("lo") hold a 16-colour picture (lores pictures are pixel-doubled to hires),
 * bitplanes 4-7 ("hi") hold either a second picture (cross-fades) or the caption text drawn with the
 * menu font (values 1..7). Every effect is a palette computation over the 16 groups of 16 colours
 * (group = hi, entry = lo), done per palette entry:
 * <ul>
 * <li>{@link #groupsAll}: colour(g,p) = T[g] + (P[p] - T[g]) * t / 256</li>
 * <li>{@link #groups1to7}: the same for the text groups 1..7 only, T = 7 entries</li>
 * <li>{@link #group0}: colours 0..15 = to[p] + (from[p] - to[p]) * t / 256, and the text groups fade
 *     with it from the gold font colours</li>
 * <li>{@link #allBanksWord}: colour(i + 16k) = T[i] + (P[i] - T[i]) * t / 256 with the original
 *     16-bit product wrap ({@link Pal#mixWord})</li>
 * </ul>
 * Timing is a queue of steps, one call of the step's per-frame function per PAL frame.
 */
abstract class CutsceneBase implements Screen {

    static final int W = Shell.WIDTH, H = Shell.HEIGHT;

    protected final Screen.Host host;
    protected final Path assets;
    protected final boolean withMusic;
    protected final byte[] lo = new byte[W * H];
    protected final byte[] hi = new byte[W * H];
    protected final IndexedFrame text = new IndexedFrame(W, H);
    protected final IndexedFrame frame = new IndexedFrame(W, H);
    protected final int[] pal = new int[256];
    private final Picture rgb = new Picture(W, H, true);
    protected Music music;

    /** One step: {@code frames} frames, {@code atStart} run once before the first frame. */
    protected record Step(int frames, Runnable atStart, IntConsumer perFrame) { }

    protected final ArrayDeque<Step> steps = new ArrayDeque<>();
    private Step cur;
    private int curFrame;
    protected boolean fire;
    private boolean finished;

    CutsceneBase(Screen.Host host, Path assets, boolean withMusic) {
        this.host = host;
        this.assets = assets;
        this.withMusic = withMusic;
        Arrays.fill(pal, Pal.BLUE);
    }

    // ---- steps ------------------------------------------------------------------------------------

    protected void step(int frames, Runnable atStart, IntConsumer perFrame) {
        steps.add(new Step(frames, atStart, perFrame));
    }

    protected void action(Runnable r) {
        steps.add(new Step(0, r, null));
    }

    protected void hold(int frames) {
        steps.add(new Step(frames, null, null));
    }

    /** Drops the remaining steps (the current one stops at once). */
    protected void clearSteps() {
        steps.clear();
        cur = null;
    }

    /** Called when the queue is empty. */
    protected abstract void onFinished();

    /** Called once per frame before the step (fire handling). */
    protected void beforeStep() { }

    @Override
    public void update() {
        beforeStep();
        while (cur == null || curFrame >= cur.frames()) {
            cur = steps.poll();
            curFrame = 0;
            if (cur == null) {
                if (!finished) {
                    finished = true;
                    onFinished();
                }
                fire = false;
                return;
            }
            if (cur.atStart() != null) cur.atStart().run();
        }
        if (cur.perFrame() != null) cur.perFrame().accept(curFrame);
        curFrame++;
        fire = false;
    }

    /** Index of the current step's frame (0-based), -1 if none. */
    protected int currentStepFrame() {
        return cur == null ? -1 : curFrame;
    }

    // ---- palette effects --------------------------------------------------------------------------

    protected void groupsAll(int[] p, int[] t, int amount) {
        for (int g = 0; g < 16; g++) {
            for (int i = 0; i < 16; i++) pal[g * 16 + i] = Pal.mix(p[i], t[g], amount);
        }
    }

    protected void groups1to7(int[] p, int[] t, int amount) {
        for (int v = 1; v <= 7; v++) {
            for (int i = 0; i < 16; i++) pal[v * 16 + i] = Pal.mix(p[i], t[v - 1], amount);
        }
    }

    protected void group0(int[] from, int[] to, int t) {
        for (int i = 0; i < 16; i++) pal[i] = Pal.mix(from[i], to[i], t);
        // text groups 1..7 = gold[v] + (colour0[i] - gold[v]) * t / 256
        for (int v = 1; v <= 7; v++) {
            for (int i = 0; i < 16; i++) pal[v * 16 + i] = Pal.mix(pal[i], Pal.GOLD16[v - 1], t);
        }
    }

    protected void allBanksWord(int[] p, int[] t, int amount) {
        for (int i = 0; i < 16; i++) {
            int c = Pal.mixWord(p[i], t[i], amount);
            for (int k = 0; k < 16; k++) pal[i + 16 * k] = c;
        }
    }

    protected static int[] fill16(int c) {
        int[] a = new int[16];
        Arrays.fill(a, c);
        return a;
    }

    // ---- pictures ---------------------------------------------------------------------------------

    /** Loads an indexed 320x256 cut-scene picture (indices 0..15; its PNG palette is ignored). */
    protected static byte[] loadLores(Path p) throws IOException {
        IndexedFrame f = IndexedFrame.loadIndexedPng(p).frame();
        byte[] out = new byte[W * H];
        for (int y = 0; y < H && y < f.height; y++) {
            for (int x = 0; x < W; x++) {
                int sx = x * f.width / W;
                out[y * W + x] = (byte) (f.pixels[y * f.width + sx] & 15);
            }
        }
        return out;
    }

    /** hi = text values (1..7) of {@link #text}. */
    protected void textToHi() {
        for (int i = 0; i < hi.length; i++) hi[i] = (byte) (text.pixels[i] & 7);
    }

    protected void drawText(AmigaFont font, String s, int x, int y) {
        font.drawAligned(text, s, x, y, 0);
    }

    // ---- music ------------------------------------------------------------------------------------

    protected void startMusic(String file) {
        if (!withMusic) return;
        try {
            Path p = assets.resolve("music").resolve(file);
            if (!Files.exists(p)) return;
            music = Music.load(p);
            music.start();
        } catch (IOException | RuntimeException | LinkageError ex) {
            System.err.println("music unavailable: " + ex);
            music = null;
        }
    }

    protected void fadeOutMusic(int ms) {
        if (music != null) music.fadeOut(ms);
    }

    protected void closeMusic() {
        if (music != null) {
            music.close();
            music = null;
        }
    }

    // ---- Screen -----------------------------------------------------------------------------------

    @Override
    public void render(Painter g) {
        for (int i = 0; i < frame.pixels.length; i++) frame.pixels[i] = (byte) (((hi[i] & 15) << 4) | (lo[i] & 15));
        frame.toRgb(rgb, pal, null, 0, 0);
        g.drawImage(rgb, 0, 0);
    }

    @Override
    public void keyPressed(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.VK_ENTER || k == KeyEvent.VK_SPACE || k == KeyEvent.VK_ESCAPE || k == KeyEvent.VK_CONTROL) {
            fire = true;
        }
    }

    @Override
    public void dispose() {
        closeMusic();
    }

    /** Renders the current frame (headless tests). */
    Picture renderToImage() {
        Picture img = new Picture(W, H, true);
        Painter g = img.createGraphics();
        try {
            render(g);
        } finally {
            g.dispose();
        }
        return img;
    }
}
