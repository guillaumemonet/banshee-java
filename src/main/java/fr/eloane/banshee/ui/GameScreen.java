package fr.eloane.banshee.ui;

import fr.eloane.banshee.audio.SoundOutput;
import fr.eloane.banshee.engine.Game;
import fr.eloane.banshee.engine.GameOptions;
import fr.eloane.banshee.engine.GameResult;
import fr.eloane.banshee.engine.Input;
import fr.eloane.banshee.engine.Tables;
import fr.eloane.banshee.render.NativeRenderer;
import fr.eloane.kit.display.image.Painter;
import fr.eloane.kit.display.image.Picture;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * A game, level after level: the mission page, the level, the fade to blue at its end, then the next mission
 * page; or the game-over picture; or back to the title. The 320-pixel picture of the game is shown with each pixel
 * twice (640 x 256).
 *
 * <p>Keys: player 1 arrows, Space (fire), Alt or Return (second button; the touch LOOP key); player 2 W A S D, F, G. Esc quits (also from a
 * demo, like the fire buttons), P pauses, the other letters pause too, fire leaves the pause; F1 or N finishes the
 * level when the cheat is on. The keys reach the game as the original keyboard codes. A game starts at the level
 * given by {@code -Dbanshee.level} (1 by default).
 */
final class GameScreen implements Screen {

    private enum Phase { MISSION, PLAY, END_FADE, GAME_OVER, DONE }

    /** Mission page: 17 frames of fade-in, the page held (the original loads the level meanwhile), 33 of fade-out. */
    private static final int MISSION_IN = 17, MISSION_HOLD = 150, MISSION_OUT = 33;
    /** The fade to blue at the end of a level: t = 0, 16, .. 256. */
    private static final int END_FADE_FRAMES = 17;
    /** The GAME OVER picture: 3 frames of the last picture, 108 of brightening, 50 held, 65 of the HUD leaving. */
    private static final int GAME_OVER_FRAMES = 226;
    private static final int GO_W = 224, GO_H = 162, GO_X = 16, GO_Y = 47;
    /** Offset of the GAME OVER picture in the third hunk of the program, of the cosine table in the second. */
    private static final int GO_PICTURE = Tables.offset("game.over.picture"), COSINES = Tables.offset("cosine");
    private static final int PF_X = 64, PF_W = 256;

    private final TitleScreen title;
    private final Path assets;
    private final GameOptions options;
    private final int players;
    private final int demoLevel;
    private final Consumer<GameResult> onDone;
    private final int[] pixels = new int[NativeRenderer.W * NativeRenderer.H];
    private final Picture rgb = new Picture(Shell.WIDTH, Shell.HEIGHT, true);
    private final int[] held = new int[2];
    private final IndexedFrame page = new IndexedFrame(Shell.WIDTH, Shell.HEIGHT);
    private final int[] pageBase = new int[256], pagePal = new int[256];
    private final byte[] gameOverPicture;
    private final byte[] cosines;
    /** Mission pages of levels 1..5 (lists of centred lines, one after the other) in the game executable. */
    private static final int MISSIONS = Tables.offset("missions");
    private final byte[] exeText;
    private final int[] lastPicture = new int[NativeRenderer.W * NativeRenderer.H];
    private int[] sepia;

    private Game game;
    private NativeRenderer renderer;
    private SoundOutput sound;
    private Phase phase;
    private int phaseFrame;
    private int level;
    private boolean firstPage = true;
    private Runnable afterPhase;

    GameScreen(Screen.Host host, TitleScreen title, Path assets, int players, GameOptions options, int demoLevel,
               Consumer<GameResult> onDone) {
        this.title = title;
        this.assets = assets;
        this.players = players;
        this.options = options;
        this.demoLevel = demoLevel;
        this.onDone = onDone;
        Path exe = assets.toAbsolutePath().normalize().resolveSibling("extracted").resolve("bans_exe");
        gameOverPicture = gameOverPicture(read(exe.resolve("bans_h3.bin")));
        cosines = read(exe.resolve("bans_h1.bin"));
        exeText = Tables.forAssets(assets).fileOf("missions");
        if (demoLevel > 0) {
            level = demoLevel;
            begin(Game.demo(assets, demoLevel));
        } else {
            level = Math.max(1, Math.min(5, Integer.getInteger("banshee.level", 1)));
            mission(level, () -> begin(Game.play(assets, level, players, options)));
        }
    }

    private static byte[] read(Path p) {
        try {
            return Files.readAllBytes(p);
        } catch (IOException e) {
            return null;
        }
    }

    /** The picture of two bitplanes, each row: 28 bytes of plane 0 then 28 of plane 1. Values 0..3. */
    private static byte[] gameOverPicture(byte[] hunk) {
        if (hunk == null || hunk.length < GO_PICTURE + GO_H * 56) return null;
        byte[] pic = new byte[GO_W * GO_H];
        for (int y = 0; y < GO_H; y++) {
            for (int x = 0; x < GO_W; x++) {
                int a = GO_PICTURE + y * 56 + (x >> 3), bit = 7 - (x & 7);
                pic[y * GO_W + x] = (byte) ((hunk[a] >> bit & 1) | (hunk[a + 28] >> bit & 1) << 1);
            }
        }
        return pic;
    }

    /** 4096 cos(2 pi i / 1024), from the game's table. */
    private int cos(int i) {
        int o = COSINES + 2 * (i & 1023);
        if (cosines == null || o + 1 >= cosines.length) return (int) Math.round(4096 * Math.cos(Math.PI * i / 512));
        return (short) ((cosines[o] & 0xff) << 8 | cosines[o + 1] & 0xff);
    }

    // =============================================================================================
    // phases

    private void phase(Phase p, Runnable after) {
        phase = p;
        phaseFrame = 0;
        afterPhase = after;
    }

    private void then() {
        Runnable r = afterPhase;
        afterPhase = null;
        if (r != null) r.run();
    }

    /** The mission page of a level: gold letters on the title's colour 0 (first page of a game) or on dark violet. */
    private void mission(int lvl, Runnable after) {
        page.clear(0);
        int list = MISSIONS;
        for (int k = 1; k < lvl; k++) list = TextLists.after(exeText, list);
        for (TextLists.Line l : TextLists.list(exeText, list, title.language())) {
            title.font().drawAligned(page, l.text(), 0, l.y(), 0);
        }
        java.util.Arrays.fill(pageBase, 0);
        pageBase[0] = firstPage ? title.titleColour0() : Pal.PLAIN_BG;
        System.arraycopy(Pal.FONT_GOLD, 0, pageBase, 1, Pal.FONT_GOLD.length);
        firstPage = false;
        phase(Phase.MISSION, after);
    }

    /** A level starts: its picture, its sound, the dim colours of the game over. */
    private void begin(Game g) {
        game = g;
        level = g.level();
        renderer = new NativeRenderer(assets, g);
        if (sound == null) sound = new SoundOutput();
        sepia = readSepia(level);
        held[0] = held[1] = 0;
        phase(Phase.PLAY, null);
    }

    private int[] readSepia(int lvl) {
        Path p = assets.resolve("misc").resolve((lvl == 5 ? "boss" : "level" + lvl) + "_sepia_palette.gpl");
        int[] c = new int[4];
        int n = 0;
        try {
            for (String line : Files.readAllLines(p)) {
                String t = line.trim();
                if (t.isEmpty() || !Character.isDigit(t.charAt(0))) continue;
                String[] f = t.split("\\s+");
                c[n++] = Pal.rgb(Integer.parseInt(f[0]), Integer.parseInt(f[1]), Integer.parseInt(f[2]));
                if (n == 4) return c;
            }
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        throw new IllegalStateException("fewer than 4 colours in " + p);
    }

    @Override
    public void update() {
        switch (phase) {
            case MISSION -> {
                if (++phaseFrame >= MISSION_IN + MISSION_HOLD + MISSION_OUT) then();
            }
            case END_FADE -> {
                if (++phaseFrame >= END_FADE_FRAMES) {
                    silence();
                    phase = Phase.DONE;
                    then();
                }
            }
            case GAME_OVER -> {
                if (++phaseFrame >= GAME_OVER_FRAMES) {
                    silence();
                    phase = Phase.DONE;
                    finish();
                }
            }
            case PLAY -> play();
            case DONE -> { }
        }
    }

    private void play() {
        game.setInput(0, held[0]);
        game.setInput(1, held[1]);
        boolean running = game.step();
        renderer.frame();
        sound.sync(game.sound());
        if (running) return;
        switch (game.state()) {
            case LEVEL_COMPLETE -> {
                if (demoLevel > 0) phase(Phase.END_FADE, this::finish);
                else phase(Phase.END_FADE, () -> mission(Math.min(5, level + 1), this::nextLevel));
            }
            case GAME_OVER -> {
                renderer.render(lastPicture);
                phase(Phase.GAME_OVER, null);
            }
            default -> phase(Phase.END_FADE, this::finish);       // game complete, quit
        }
    }

    /** The next level with the players of this one; those holding fire join at its start (player 1 by default). */
    private void nextLevel() {
        Game next = game.nextLevel();
        int fire = ((held[0] & Input.FIRE) != 0 ? 0x80 : 0) | ((held[1] & Input.FIRE) != 0 ? 0x40 : 0);
        next.start(fire != 0 ? fire : 0x80);
        int[] keep = held.clone();
        begin(next);
        held[0] = keep[0];
        held[1] = keep[1];
    }

    private void silence() {
        if (sound != null) {
            sound.close();
            sound = null;
        }
    }

    private void finish() {
        silence();
        phase = Phase.DONE;
        Game.State st = game.state();
        GameResult.Outcome outcome = switch (st) {
            case QUIT -> GameResult.Outcome.QUIT;
            case GAME_OVER, GAME_OVER_FADE -> GameResult.Outcome.GAME_OVER;
            default -> GameResult.Outcome.GAME_COMPLETE;
        };
        List<int[]> scores = demoLevel > 0 ? List.of()
                : game.scoreRecords(st == Game.State.GAME_COMPLETE);
        onDone.accept(new GameResult(outcome, game.level(), demoLevel > 0, game.levelEndFlag() < 0, scores,
                options.difficulty));
    }

    // =============================================================================================
    // pictures

    @Override
    public void render(Painter g) {
        if (phase == Phase.MISSION) {
            int f = phaseFrame, t;
            if (f < MISSION_IN) t = 256 - 16 * f;
            else if (f < MISSION_IN + MISSION_HOLD) t = 0;
            else t = Math.min(256, 8 * (f - MISSION_IN - MISSION_HOLD));
            for (int i = 0; i < 256; i++) pagePal[i] = Pal.mix(Pal.BLUE, pageBase[i], t);
            page.toRgb(rgb, pagePal, null, 0, 0);
            g.drawImage(rgb, 0, 0);
            return;
        }
        if (phase == Phase.DONE || renderer == null) {
            java.util.Arrays.fill(rgb.pixels(), 0xff000000 | Pal.BLUE);
            g.drawImage(rgb, 0, 0);
            return;
        }
        if (phase == Phase.GAME_OVER) {
            gameOver(pixels);
        } else {
            renderer.render(pixels);
            if (phase == Phase.END_FADE) Pal.fadeImage(pixels, Pal.BLUE, Math.min(256, 16 * phaseFrame));
        }
        int[] dst = rgb.pixels();
        for (int y = 0; y < NativeRenderer.H; y++) {
            int s = y * NativeRenderer.W, o = y * Shell.WIDTH;
            for (int x = 0; x < NativeRenderer.W; x++) {
                int c = 0xff000000 | pixels[s + x];
                dst[o + 2 * x] = c;
                dst[o + 2 * x + 1] = c;
            }
        }
        g.drawImage(rgb, 0, 0);
    }

    /**
     * The GAME OVER picture over the last picture of the level: its four sepia colours brighten toward white, then
     * the HUD panel slides out to the left.
     */
    private void gameOver(int[] dst) {
        int f = phaseFrame;
        if (f < 3 || gameOverPicture == null) {
            System.arraycopy(lastPicture, 0, dst, 0, dst.length);
            if (f < 3) return;
        }
        int k = Math.min(107, f - 3);
        int d = (4096 - cos(2 * k)) >> 4;
        int[] c = new int[4];
        for (int i = 0; i < 4; i++) {
            int s = sepia[i];
            c[i] = Pal.rgb(Pal.r(s) + ((255 - Pal.r(s)) * d >> 8), Pal.g(s) + ((255 - Pal.g(s)) * d >> 8),
                    Pal.b(s) + ((255 - Pal.b(s)) * d >> 8));
        }
        int hudX = 0;
        if (f >= 161) {
            int j = Math.min(64, f - 161);
            int hs = (((cos(4 * j) - 4096) >> 3) + 0x1fc) >> 3;
            if (hs < 0x1c) hs = 0;
            hudX = 2 * hs - 126;
        }
        int border = lastPicture[0];
        for (int y = 0; y < NativeRenderer.H; y++) {
            int o = y * NativeRenderer.W;
            for (int x = 0; x < PF_X; x++) {
                int sx = x - hudX;
                dst[o + x] = sx >= 0 && sx < PF_X ? lastPicture[o + sx] : border;
            }
            for (int x = 0; x < PF_W; x++) {
                int gx = x - GO_X, gy = y - GO_Y;
                int v = gameOverPicture != null && gx >= 0 && gx < GO_W && gy >= 0 && gy < GO_H
                        ? gameOverPicture[gy * GO_W + gx] : 0;
                dst[o + PF_X + x] = c[v];
            }
        }
    }

    // =============================================================================================
    // keys

    /** Original keyboard codes of the letters A..Z. */
    private static final int[] LETTERS = {
        0x20, 0x35, 0x33, 0x22, 0x12, 0x23, 0x24, 0x25, 0x17, 0x26, 0x27, 0x28, 0x37,
        0x36, 0x18, 0x19, 0x10, 0x13, 0x21, 0x14, 0x16, 0x34, 0x11, 0x32, 0x15, 0x31};
    private static final int ESC = 0x45, SPACE = 0x40, F1 = 0x50;

    @Override
    public void keyPressed(KeyEvent e) {
        key(e, true);
    }

    @Override
    public void keyReleased(KeyEvent e) {
        key(e, false);
    }

    private void key(KeyEvent e, boolean down) {
        int code = e.getKeyCode();
        int p = -1, bit = 0;
        switch (code) {
            case KeyEvent.VK_UP -> { p = 0; bit = Input.UP; }
            case KeyEvent.VK_DOWN -> { p = 0; bit = Input.DOWN; }
            case KeyEvent.VK_LEFT -> { p = 0; bit = Input.LEFT; }
            case KeyEvent.VK_RIGHT -> { p = 0; bit = Input.RIGHT; }
            case KeyEvent.VK_SPACE -> { p = 0; bit = Input.FIRE; }
            case KeyEvent.VK_ALT, KeyEvent.VK_ALT_GRAPH, KeyEvent.VK_ENTER -> { p = 0; bit = Input.FIRE2; }
            case KeyEvent.VK_W -> { p = 1; bit = Input.UP; }
            case KeyEvent.VK_S -> { p = 1; bit = Input.DOWN; }
            case KeyEvent.VK_A -> { p = 1; bit = Input.LEFT; }
            case KeyEvent.VK_D -> { p = 1; bit = Input.RIGHT; }
            case KeyEvent.VK_F -> { p = 1; bit = Input.FIRE; }
            case KeyEvent.VK_G -> { p = 1; bit = Input.FIRE2; }
            default -> { }
        }
        if (p >= 0) held[p] = down ? held[p] | bit : held[p] & ~bit;
        int amiga = amigaCode(code);
        if (amiga >= 0 && phase == Phase.PLAY && game != null) game.key(amiga, down);
    }

    /** The original keyboard code of a key the game reads as a key (not a joystick), or -1. */
    private int amigaCode(int code) {
        switch (code) {
            case KeyEvent.VK_ESCAPE: return ESC;
            case KeyEvent.VK_F1, KeyEvent.VK_N: return F1;
            case KeyEvent.VK_ALT, KeyEvent.VK_ALT_GRAPH, KeyEvent.VK_ENTER:
                return options.controlP1 == 2 ? SPACE : -1;        // one-button: the space bar loops
            case KeyEvent.VK_W, KeyEvent.VK_A, KeyEvent.VK_S, KeyEvent.VK_D, KeyEvent.VK_F, KeyEvent.VK_G:
                return -1;                                          // player 2's joystick
            default:
                if (code >= KeyEvent.VK_A && code <= KeyEvent.VK_Z) return LETTERS[code - KeyEvent.VK_A];
                if (code >= KeyEvent.VK_F2 && code <= KeyEvent.VK_F5) return F1 + 1 + code - KeyEvent.VK_F2;
                return -1;
        }
    }

    @Override
    public void dispose() {
        silence();
    }
}
