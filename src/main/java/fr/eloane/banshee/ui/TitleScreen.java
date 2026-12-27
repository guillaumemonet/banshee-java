package fr.eloane.banshee.ui;

import fr.eloane.kit.display.image.Picture;

import fr.eloane.kit.data.Saves;
import fr.eloane.kit.display.image.Painter;

import fr.eloane.banshee.audio.Music;
import fr.eloane.banshee.engine.GameOptions;
import fr.eloane.banshee.engine.GameResult;
import fr.eloane.banshee.engine.Tables;
import fr.eloane.banshee.ui.AmigaText.CreditLine;
import fr.eloane.banshee.ui.AmigaText.Language;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The front end: language page, intro, Core Design logo, title picture, main menu, options, high
 * scores, attract mode with a recorded demo, and what follows a game.
 *
 * <pre>
 * Start:       language page (English / Deutsch / Francais / Dansk, centred at y 65/90/115/140,
 *              250 frames then the current choice), then the intro ({@link IntroScreen}).
 * Title:       title tune, 234 blank frames or fire; title picture with a "flash" cross-fade from
 *              the bright palette 2 to its own palette 0 (32 frames), 187 frames or fire.
 * Main menu:   picture + menu text, flash cross-fade to palette 1. Four items, wrap-around, the
 *              selected band pulses (colours 1-7 of palette 0 times a 32-step table).
 *   0 Start Game      mission page, then the game ({@link GameScreen})
 *   1 Options         six items, 1500 idle frames back to the title
 *   2 Language        EN -> DE -> DK -> FR, page redrawn, cursor kept
 *   3 View Highscores table for 1000 frames or fire, then the title
 *   500 idle frames   attract mode: high scores 250 frames, the demo of the level played last,
 *                     the credits page 250 frames, title, menu.
 * After a game: quit -> title; game over or boss beaten -> high scores (Easy: a text page and
 *   the credits instead; boss beaten in Normal/Hard: the ending first, {@link EndingScreen}). Each
 *   final score beating the 8th one -> name entry ({@link NameEntryScreen}), inserted with 4 spaces
 *   before the name, or the star glyph in Hard; 230 frames or fire -> menu, else the table.
 * Secret codes typed in the front end: "I AM EXQUISITELY EVIL" Return (once): the table gets eight
 *   joke names with 999999; "FLEV17" Return: infinite lives. The background flashes once.
 * Options (values right-aligned at x 560):
 *   Player 1 / Player 2 control: Two Button (default), Mouse, One Button.
 *   Keep players on screen: On / Off.   Split powerups: On / Off.
 *   Difficulty: Normal -> Hard -> Easy -> Normal.
 *   Return to Main Menu / Esc. A changed value is redrawn after restoring the picture strip behind
 *   it (x 512-575 for On/Off, x 400-591 for the others).
 * Fades: palette 1 to dark blue (0,4,25) in 17 frames, page swap, back in 17 frames; slow fade to
 *   blue in 33 frames; flash = swap and cross-fade from palette 2 to palette 1 or 0 in 33 frames.
 *   Palettes: 0 = the picture's; 1 = colours 0-7 kept (font), the others averaged with colour 0
 *   (darkened background behind the text; the original averages R with colour 0's B and B with
 *   its R); 2 = ((1023 - c)/2 - c)/2 per component (bright negative used by the flash).
 * </pre>
 *
 * <p>Approximated: disk loading times, no mouse control, the name-entry tune starts at the
 * beginning of the module.
 */
public final class TitleScreen implements Screen {

    // ---- constants from the original -------------------------------------------------------------
    static final int W = Shell.WIDTH, H = Shell.HEIGHT;
    private static final int BLUE = 0x000419;                         // (0,4,25)
    /** Pulse table (32 words, x/256), read from the game executable. */
    private final int[] PULSE;
    /** The game executable's part holding the text pages. */
    private final byte[] exeText;
    private static final int PULSE_RESTART = 0x2e;
    /** Language page colour 0 (: AGA). */
    private static final int LANG_BG = 0x1a1126;

    /** Menu definitions: timeout (frames) and highlight bands [y0,y1). */
    private record MenuDef(int timeout, int[] y0, int[] y1) {
        int count() {
            return y0.length;
        }
    }

    private static final MenuDef MAIN_MENU = new MenuDef(500, new int[]{67, 92, 117, 142}, new int[]{92, 117, 142, 167});
    private static final MenuDef OPTIONS_MENU = new MenuDef(1500, new int[]{57, 84, 111, 138, 165, 192},
            new int[]{82, 109, 136, 163, 190, 217});
    private static final MenuDef LANG_MENU = new MenuDef(250, new int[]{67, 92, 117, 142}, new int[]{92, 117, 142, 167});

    private static final int[] MENU_Y = {65, 90, 115, 140};
    private static final int[] OPT_Y = {55, 82, 109, 136, 163};
    private static final String[] OPT_LABELS = {"Player 1 uses", "Player 2 uses", "Keep players on screen",
        "Difficulty level", "Split powerups"};

    /** In-memory options (original variables). */
    public static final class Settings {
        /** 0 Two Button, 1 Mouse, -1 One Button. */
        public int player1Control, player2Control;
        /** true = On (0). */
        public boolean keepPlayersOnScreen = true;
        /** 0 Normal, 1 Easy, -1 Hard. */
        public int difficulty;
        /** true = On (0). */
        public boolean splitPowerups = true;
        /** cheat (infinite lives), set by typing FLEV17 + Return in the front end. */
        public boolean infiniteLives = Boolean.getBoolean("banshee.cheat");
    }

    private enum Page { NONE, LANG, TITLE, MENU, OPTIONS, HISCORES, CREDITS, EASY_DONE }

    private enum Fx { BLUE_SWAP, BLUE_OUT, BLUE_OUT_SLOW, FLASH }

    private enum Mode { IDLE, FX, HOLD, MENU }

    // ---- resources --------------------------------------------------------------------------------
    private final Screen.Host host;
    private final Path assets;
    private final boolean withMusic;
    private final AmigaText text;
    private final AmigaFont font;
    private final IndexedFrame titlePic;
    private final int[] pal0, pal1, pal2;                 // title palettes 0/1/2
    private final int[] langPal = new int[256];
    private final HighScores highScores;
    private final List<CreditLine> credits;

    // ---- state ------------------------------------------------------------------------------------
    private final IndexedFrame frame = new IndexedFrame(W, H);
    private final Picture rgb = new Picture(W, H, true);
    private final int[] shown = new int[256];             // palette currently displayed
    private final int[] bandPal = new int[256];
    private int[] base = new int[256];                    // steady palette of the current page
    private Page page = Page.NONE;
    private boolean visible;
    private Language lang = Language.EN;
    private final Settings settings = new Settings();
    private Music music;

    private Mode mode = Mode.IDLE;
    // fx
    private Fx fx;
    private Page fxPage;
    private int fxFrame;
    private int[] fxFrom;
    private boolean fxFadeOut;
    private Runnable fxThen;
    // hold
    private int holdLeft;
    private Runnable holdFire, holdTimeout;
    // menu
    private MenuDef menu;
    private int sel;
    private int menuTimer;
    private int pulse;
    // after a game / demo
    private boolean musicLoaded;
    private int lastLevel;
    private java.util.ArrayDeque<int[]> candidates;
    private int flash0 = -1;                              // background colour flashed by a secret code (1 frame)
    private int cheatPosA, cheatPosB;
    private boolean cheatADone;
    // input (edge-triggered, OS auto-repeat ignored)
    private final Set<Integer> held = new HashSet<>();
    private boolean kUp, kDown, kFire, kEsc;

    /** @param saves where the high scores are kept, or null */
    public TitleScreen(Screen.Host host, Path assets, Saves saves) throws IOException {
        this(host, assets, saves, true);
    }

    TitleScreen(Screen.Host host, Path assets, Saves saves, boolean withMusic) throws IOException {
        this.host = host;
        this.assets = assets;
        this.withMusic = withMusic;
        Tables exe = Tables.forAssets(assets);
        Pal.load(exe);
        PULSE = exe.table("title.pulse");
        exeText = exe.fileOf("easy.done");
        text = AmigaText.load(assets.resolve("text/game_texts_story_credits_menus.txt"));
        font = AmigaFont.load(assets.resolve("fonts"));
        IndexedFrame.Picture title = IndexedFrame.loadIndexedPng(assets.resolve("screens/title_banshee_640x256.png"));
        titlePic = title.frame();
        pal0 = title.palette();
        pal1 = new int[256];
        pal2 = new int[256];
        buildPalettes(pal0, pal1, pal2);
        langPal[0] = LANG_BG;
        System.arraycopy(Pal.FONT_GOLD, 0, langPal, 1, 7);
        highScores = new HighScores(text.defaultHighScores().stream()
                .map(h -> new HighScores.Line("    " + h.name(), h.score())).toList(), saves);
        credits = text.shortCredits();
        java.util.Arrays.fill(shown, BLUE);
        String prop = System.getProperty("banshee.lang");
        if (prop != null) {
            for (Language l : Language.values()) if (l.name().equalsIgnoreCase(prop)) lang = l;
        }
    }

    /** palette 0 -> palettes 1 (darkened behind text) and 2 (flash). */
    private static void buildPalettes(int[] p0, int[] p1, int[] p2) {
        int r0 = (p0[0] >> 16) & 255, g0 = (p0[0] >> 8) & 255, b0 = p0[0] & 255;
        for (int i = 0; i < 256; i++) {
            int r = (p0[i] >> 16) & 255, g = (p0[i] >> 8) & 255, b = p0[i] & 255;
            p2[i] = rgb(flash(r), flash(g), flash(b));
            if (i < 8) {
                p1[i] = p0[i];
            } else {
                // original: B averaged with colour 0's R, G with G, R with B (register mix-up), the
                // result is used modulo 256 (lsr.w on a negative difference) -> floor average.
                p1[i] = rgb(((r + b0) >> 1) & 255, ((g + g0) >> 1) & 255, ((b + r0) >> 1) & 255);
            }
        }
    }

    private static int flash(int c) {
        int t = (1023 - c) >> 1;
        return Math.max(0, Math.min(255, (t - c) >> 1));
    }

    private static int rgb(int r, int g, int b) {
        return (r << 16) | (g << 8) | b;
    }

    /** value = to + (from - to) * t / 256 per component (signed, rounded down). */
    private static int mix(int from, int to, int t) {
        int r = ((to >> 16) & 255) + (((((from >> 16) & 255) - ((to >> 16) & 255)) * t) >> 8);
        int g = ((to >> 8) & 255) + (((((from >> 8) & 255) - ((to >> 8) & 255)) * t) >> 8);
        int b = (to & 255) + ((((from & 255) - (to & 255)) * t) >> 8);
        return rgb(clamp(r), clamp(g), clamp(b));
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : Math.min(255, v);
    }

    public Settings settings() {
        return settings;
    }

    public Language language() {
        return lang;
    }

    AmigaText text() {
        return text;
    }

    AmigaFont font() {
        return font;
    }

    /** Colour 0 of the title picture (background of the first mission page). */
    int titleColour0() {
        return pal0[0];
    }

    /** The title picture (copy). */
    IndexedFrame titlePicture() {
        IndexedFrame f = new IndexedFrame(W, H);
        f.copyFrom(titlePic);
        return f;
    }

    /** Palette 1 (darkened picture behind text). */
    int[] palette1() {
        return pal1.clone();
    }

    // =============================================================================================
    // Flow
    // =============================================================================================

    private boolean started;

    @Override
    public void onShow() {
        if (!started) {
            started = true;
            boot();
        }
    }

    /** language selection, fade in only (= 0 after). */
    private void boot() {
        visible = false;
        startFx(Fx.BLUE_SWAP, Page.LANG, () -> startMenu(LANG_MENU, true));
    }

    private void languageChosen(int item) {
        lang = switch (item) {
            case 1 -> Language.DE;
            case 2 -> Language.FR;
            case 3 -> Language.DK;
            default -> Language.EN;
        };
        startFx(Fx.BLUE_OUT_SLOW, null, this::startIntro);
    }

    /** Intro cut-scenes, Core logo, PRESENTS ({@link IntroScreen}); then here. */
    private void startIntro() {
        try {
            host.setScreen(new IntroScreen(host, assets, withMusic, text, font, lang, this::introFinished));
        } catch (IOException ex) {
            System.err.println("intro unavailable: " + ex);
            introFinished();
        }
    }

    /** (calm bottom), then 234 blank frames or fire. */
    void introFinished() {
        host.setScreen(this);
        resetToBlank();
        startMusic();
        hold(234, this::toMenuBlue, this::titleFlash);
    }

    private void resetToBlank() {
        held.clear();
        visible = false;
        page = Page.NONE;
        frame.clear(0);
        java.util.Arrays.fill(shown, BLUE);
        java.util.Arrays.fill(base, BLUE);
    }

    /** title picture with the flash cross-fade to palette 0, 187 frames. */
    private void titleFlash() {
        startFx(Fx.FLASH, Page.TITLE, () -> hold(187, this::toMenuBlue, this::menuFlash));
    }

    /** main menu, cursor cleared, flash cross-fade to palette 1. */
    private void menuFlash() {
        sel = 0;
        startFx(Fx.FLASH, Page.MENU, () -> startMenu(MAIN_MENU, false));
    }

    /** main menu, cursor cleared, blue fade. */
    private void toMenuBlue() {
        sel = 0;
        startFx(Fx.BLUE_SWAP, Page.MENU, () -> startMenu(MAIN_MENU, false));
    }

    private void mainMenuChosen(int item) {
        switch (item) {
            case 0 -> startFx(Fx.BLUE_OUT, null, this::startGame);
            case 1 -> {
                sel = 0;
                startFx(Fx.BLUE_SWAP, Page.OPTIONS, () -> startMenu(OPTIONS_MENU, false));
            }
            case 2 -> {
                lang = lang.nextInMenuCycle();
                startFx(Fx.BLUE_SWAP, Page.MENU, () -> startMenu(MAIN_MENU, false));
            }
            case 3 -> startFx(Fx.BLUE_SWAP, Page.HISCORES,
                    () -> hold(1000, this::toMenuBlue, this::titleFlash));
            default -> host.quit();                                                 // item 4 = Esc: rts
        }
    }

    /** attract mode after 500 idle frames. */
    private void attract() {
        if (!musicLoaded) startMusic();
        startFx(Fx.BLUE_SWAP, Page.HISCORES, () -> hold(250, this::toMenuBlue, this::startDemo));
    }

    /** the demo of the level loaded last (table: 0, 1, 5 -> level 1). */
    private void startDemo() {
        stopMusic();
        int lvl = lastLevel >= 1 && lastLevel <= 4 ? lastLevel : 1;
        startFx(Fx.BLUE_OUT_SLOW, null, () ->
                host.setScreen(new GameScreen(host, this, assets, 2, gameOptions(), lvl, this::gameFinished)));
    }

    /** credits page (flash to palette 1), 250 frames, title. */
    private void creditsFlash() {
        startFx(Fx.FLASH, Page.CREDITS, () -> hold(250, this::toMenuBlue, this::titleFlash));
    }

    private void optionChosen(int item) {
        switch (item) {
            case 0 -> settings.player1Control = cycleControl(settings.player1Control);
            case 1 -> settings.player2Control = cycleControl(settings.player2Control);
            case 2 -> settings.keepPlayersOnScreen = !settings.keepPlayersOnScreen;
            case 3 -> settings.difficulty = settings.difficulty == 0 ? -1 : settings.difficulty == -1 ? 1 : 0;
            case 4 -> settings.splitPowerups = !settings.splitPowerups;
            default -> {
                toMenuBlue();
                return;
            }
        }
        // restore the strip behind the value and redraw it
        boolean onOff = item == 2 || item == 4;
        int y = OPT_Y[item];
        if (onOff) frame.copyRect(titlePic, 512, y, 64, AmigaFont.HEIGHT);
        else frame.copyRect(titlePic, 400, y, 192, AmigaFont.HEIGHT);
        font.drawAligned(frame, optionValue(item), -560, y, 0);
    }

    private static int cycleControl(int v) {
        v++;
        return v == 2 ? -1 : v;            // addq #1 ; cmpi #2 -> -1
    }

    private GameOptions gameOptions() {
        GameOptions o = new GameOptions();
        o.controlP1 = settings.player1Control < 0 ? 2 : settings.player1Control;     // -1 one button -> 2
        o.controlP2 = settings.player2Control < 0 ? 2 : settings.player2Control;
        o.keepPlayersOnScreen = settings.keepPlayersOnScreen;
        o.splitPowerups = settings.splitPowerups;
        o.difficulty = -settings.difficulty;          // easy / -1 hard -> GameOptions -1 easy / +1 hard
        o.infiniteLives = settings.infiniteLives;
        return o;
    }

    private void startGame() {
        if (music != null) music.fadeOut(1000);       // wait for the tune to stop
        musicLoaded = false;
        // start the game. Players: 1 (P2 joins by pressing fire, as in the original start loop)
        // -Dbanshee.players=2 starts both. Options from the menu variables.
        GameOptions o = gameOptions();
        host.setScreen(new GameScreen(host, this, assets, Integer.getInteger("banshee.players", 1), o, 0,
                this::gameFinished));
    }

    /** Back from a game or a demo (after the levels, after the demo). */
    void gameFinished(GameResult r) {
        host.setScreen(this);
        resetToBlank();
        lastLevel = r.level();
        if (r.demo()) {
            if (r.outcome() == GameResult.Outcome.QUIT) menuFlash();
            else creditsFlash();
            return;
        }
        boolean easy = settings.difficulty > 0;
        switch (r.outcome()) {
            case QUIT -> titleFlash();
            case GAME_COMPLETE -> {
                if (easy) {
                    startMusic();
                    startFx(Fx.FLASH, Page.EASY_DONE, () -> hold(250, this::toMenuBlue, this::creditsFlash));
                } else {
                    try {
                        host.setScreen(new EndingScreen(host, assets, withMusic, text, font, lang,
                                r.bossEscaped(), () -> {
                                    host.setScreen(this);
                                    resetToBlank();
                                    highScoreFlow(r.scores());
                                }));
                    } catch (IOException ex) {
                        System.err.println("ending unavailable: " + ex);
                        highScoreFlow(r.scores());
                    }
                }
            }
            default -> {                                                           // game over
                if (easy) {
                    startMusic();
                    creditsFlash();
                } else {
                    highScoreFlow(r.scores());
                }
            }
        }
    }

    /** high-score entries, then 230 frames, menu or table. */
    private void highScoreFlow(java.util.List<int[]> records) {
        musicLoaded = false;                       // loads the tune; started below
        java.util.List<int[]> sorted = new java.util.ArrayList<>(records);
        sorted.sort((a, b) -> Integer.compare(b[0], a[0]));
        candidates = new java.util.ArrayDeque<>(sorted);
        nextCandidate();
    }

    private void nextCandidate() {
        int[] c = candidates == null ? null : candidates.poll();
        if (c != null && highScores.accepts(c[0])) {
            if (music == null || !music.isPlaying()) startMusic();
            host.setScreen(new NameEntryScreen(this, c[1] != 0, name -> {
                insertHighScore(c[0], name);
                host.setScreen(this);
                held.clear();
                nextCandidate();
            }));
            return;
        }
        // music faded out and restarted, 230 frames or fire
        if (music != null) music.fadeOut(800);
        hold(40, this::afterEntriesRestart, this::afterEntriesRestart);
    }

    private void afterEntriesRestart() {
        startMusic();
        hold(230, this::toMenuBlue, () ->
                startFx(Fx.FLASH, Page.HISCORES, () -> hold(1000, this::toMenuBlue, this::titleFlash)));
    }

    private void insertHighScore(int score, String name) {
        String prefix = settings.difficulty != 0 ? "\u0006" : "    ";
        highScores.insert(score, prefix + name);
    }

    /** Called by the placeholder game screen to come back to the main menu. */
    void returnFromGame() {
        visible = false;
        held.clear();
        startMusic();
        sel = 0;
        startFx(Fx.BLUE_SWAP, Page.MENU, () -> startMenu(MAIN_MENU, false));
        host.setScreen(this);
    }

    private void startMusic() {
        if (!withMusic) return;
        try {
            if (music != null) {
                music.close();
                music = null;
            }
            // the game plays "p60.calm bottom4" on the title/menus; the intro
            // tune is only used by the intro cut-scenes. Override with -Dbanshee.titleTune=<file>.
            String tune = System.getProperty("banshee.titleTune", "banshee_calm_bottom.mod");
            Path p = assets.resolve("music").resolve(tune);
            if (!Files.exists(p)) return;
            music = Music.load(p);
            music.start();
            musicLoaded = true;
        } catch (IOException | RuntimeException | LinkageError ex) {
            System.err.println("title music unavailable: " + ex);
            music = null;
        }
    }

    private void stopMusic() {
        musicLoaded = false;
        if (music != null) {
            music.close();
            music = null;
        }
    }

    @Override
    public void dispose() {
        if (music != null) {
            music.close();
            music = null;
        }
    }

    // =============================================================================================
    // Pages
    // =============================================================================================

    private void showPage(Page p) {
        page = p;
        drawPage();
    }

    private void drawPage() {
        switch (page) {
            case NONE -> frame.clear(0);
            case LANG -> {
                frame.clear(0);
                // the four names, not translated
                for (int i = 0; i < 4; i++) font.drawAligned(frame, Language.values()[langOrder(i)].nativeName, 0, MENU_Y[i], 0);
                base = langPal.clone();
            }
            case TITLE -> {
                frame.copyFrom(titlePic);
                base = pal0.clone();
            }
            case MENU -> {
                frame.copyFrom(titlePic);
                String[] items = {text.tr("Start Game", lang), text.tr("Options", 0, lang),
                    text.tr("English", lang), text.tr("View Highscores", lang)};
                for (int i = 0; i < 4; i++) font.drawAligned(frame, items[i], 0, MENU_Y[i], 0);
                base = pal1.clone();
            }
            case OPTIONS -> {
                frame.copyFrom(titlePic);
                font.drawAligned(frame, text.tr("Options", 1, lang), 0, 0, 0);
                for (int i = 0; i < 5; i++) {
                    font.drawAligned(frame, text.tr(OPT_LABELS[i], lang), 80, OPT_Y[i], 0);
                    font.drawAligned(frame, optionValue(i), -560, OPT_Y[i], 0);
                }
                font.drawAligned(frame, text.tr("Return to Main Menu", lang), 0, 190, 0);
                base = pal1.clone();
            }
            case HISCORES -> {
                frame.copyFrom(titlePic);
                for (int i = 0; i < highScores.size(); i++) {
                    int y = 28 + 25 * i;
                    font.drawAligned(frame, (i + 1) + ". ", -100, y, 0);
                    font.drawAligned(frame, Integer.toString(highScores.get(i).score()), -600, y, 0);
                    font.drawAligned(frame, highScores.get(i).name(), 100, y, 0);
                }
                base = pal1.clone();
            }
            case CREDITS -> {
                frame.copyFrom(titlePic);
                for (int i = 0; i < credits.size(); i++) {
                    int y = 40 + 25 * i;
                    font.drawAligned(frame, credits.get(i).label(), 20, y, 0);
                    font.drawAligned(frame, credits.get(i).name(), -620, y, 0);
                }
                font.drawAligned(frame, AmigaText.copyrightLine(), 0, 228, 0);
                base = pal1.clone();
            }
            case EASY_DONE -> {
                frame.copyFrom(titlePic);
                for (TextLists.Line l : TextLists.list(exeText, Tables.offset("easy.done"), lang)) {
                    font.drawAligned(frame, l.text(), 0, l.y(), 0);
                }
                base = pal1.clone();
            }
        }
    }

    /** Language page order: English, Deutsch, Francais, Dansk. */
    private static int langOrder(int i) {
        return i;   // Language enum is declared in the same order
    }

    private String optionValue(int item) {
        return switch (item) {
            case 0 -> controlName(settings.player1Control);
            case 1 -> controlName(settings.player2Control);
            case 2 -> text.tr(settings.keepPlayersOnScreen ? "On" : "Off", lang);
            case 3 -> settings.difficulty == 0 ? text.normal()
                    : text.tr(settings.difficulty > 0 ? "Easy" : "Hard", lang);
            case 4 -> text.tr(settings.splitPowerups ? "On" : "Off", lang);
            default -> "";
        };
    }

    private String controlName(int v) {
        return text.tr(v == 0 ? "Two Button" : v > 0 ? "Mouse" : "One Button", lang);
    }

    // =============================================================================================
    // Fades / holds / menus
    // =============================================================================================

    private void startFx(Fx f, Page p, Runnable then) {
        mode = Mode.FX;
        fx = f;
        fxPage = p;
        fxThen = then;
        fxFrame = 0;
        fxFrom = shown.clone();
        fxFadeOut = (f == Fx.BLUE_SWAP && visible) || f == Fx.BLUE_OUT_SLOW || f == Fx.BLUE_OUT;
    }

    private void updateFx() {
        int f = fxFrame++;
        switch (fx) {
            case BLUE_SWAP -> {
                if (fxFadeOut) {
                    if (f <= 16) {
                        fade(fxFrom, BLUE, f * 16);
                        return;
                    }
                    f -= 17;
                }
                if (f == 0) showPage(fxPage);
                int t = 256 - f * 16;
                fade(base, BLUE, t);
                if (t <= 0) finishFx(true);
            }
            case BLUE_OUT -> {                        // first half of
                fade(fxFrom, BLUE, Math.min(256, f * 16));
                if (f >= 16) finishFx(false);
            }
            case BLUE_OUT_SLOW -> {
                fade(fxFrom, BLUE, Math.min(256, f * 8));
                if (f * 8 >= 256) finishFx(false);
            }
            case FLASH -> {
                if (f == 0) showPage(fxPage);
                int t = 256 - f * 8;
                for (int i = 0; i < 256; i++) shown[i] = mix(pal2[i], base[i], Math.max(0, t));
                if (t <= 0) finishFx(true);
            }
        }
    }

    /** c + (target - c) * t / 256. */
    private void fade(int[] from, int target, int t) {
        for (int i = 0; i < 256; i++) shown[i] = mix(target, from[i], t);
    }

    private void finishFx(boolean nowVisible) {
        visible = nowVisible;
        if (nowVisible) System.arraycopy(base, 0, shown, 0, 256);
        mode = Mode.IDLE;
        Runnable r = fxThen;
        fxThen = null;
        if (r != null) r.run();
    }

    private void hold(int frames, Runnable onFire, Runnable onTimeout) {
        mode = Mode.HOLD;
        holdLeft = frames;
        holdFire = onFire;
        holdTimeout = onTimeout;
    }

    private void updateHold() {
        if (kFire || kEsc) {
            mode = Mode.IDLE;
            holdFire.run();
            return;
        }
        if (--holdLeft <= 0) {
            mode = Mode.IDLE;
            holdTimeout.run();
        }
    }

    private void startMenu(MenuDef def, boolean resetSel) {
        mode = Mode.MENU;
        menu = def;
        if (resetSel) sel = 0;
        if (sel >= def.count()) sel = 0;
        menuTimer = def.timeout();
        pulse = PULSE_RESTART;
    }

    private void updateMenu() {
        int old = sel;
        if (kDown) sel++;
        if (kUp) sel--;
        if (sel < 0) sel = menu.count() - 1;                   // wrap-around
        if (sel >= menu.count()) sel = 0;
        if (sel != old) {
            menuTimer = menu.timeout();
            pulse = PULSE_RESTART;
        }
        if (kFire) {
            choose(sel);
            return;
        }
        if (kEsc) {                                            // returns item "count"
            choose(menu.count());
            return;
        }
        if (--menuTimer <= 0) {
            if (menu == MAIN_MENU) attract();
            else if (menu == OPTIONS_MENU) titleFlash();
            else languageChosen(sel);                          // language page: current choice
        }
    }

    private void choose(int item) {
        if (menu == MAIN_MENU) {
            mode = Mode.IDLE;
            mainMenuChosen(item);
        } else if (menu == OPTIONS_MENU) {
            if (item >= 5) mode = Mode.IDLE;
            optionChosen(item);
        } else {
            mode = Mode.IDLE;
            if (item >= 4) host.quit();                        // -1: leave
            else languageChosen(item);
        }
    }

    /** pulsing colours 1-7 of the band (from palette 0 of the page). */
    private void computeBand() {
        int k = (pulse & 0x3e) >> 1;
        pulse += 2;
        int m = PULSE[k];
        System.arraycopy(shown, 0, bandPal, 0, 256);
        int[] src = page == Page.LANG ? langPal : pal0;
        for (int i = 1; i <= 7; i++) {
            int c = src[i];
            bandPal[i] = rgb(Math.min(255, (((c >> 16) & 255) * m) >> 8), Math.min(255, (((c >> 8) & 255) * m) >> 8),
                    Math.min(255, ((c & 255) * m) >> 8));
        }
    }

    // =============================================================================================
    // Screen
    // =============================================================================================

    @Override
    public void update() {
        switch (mode) {
            case FX -> updateFx();
            case HOLD -> updateHold();
            case MENU -> updateMenu();
            case IDLE -> { }
        }
        if (mode == Mode.MENU) computeBand();
        kUp = kDown = kFire = kEsc = false;
    }

    @Override
    public void render(Painter g) {
        boolean band = mode == Mode.MENU;
        int[] p = shown;
        if (flash0 >= 0) {                        // background colour flashed by a secret code
            p = shown.clone();
            p[0] = flash0;
            flash0 = -1;
        }
        frame.toRgb(rgb, p, band ? bandPal : null, band ? menu.y0()[sel] : 0, band ? menu.y1()[sel] : 0);
        g.drawImage(rgb, 0, 0);
    }

    @Override
    public void keyPressed(KeyEvent e) {
        int k = e.getKeyCode();
        if (!held.add(k)) return;                 // auto-repeat
        if (cheatKey(k)) return;                  // Space / Return inside a typed sequence are not fire
        switch (k) {
            case KeyEvent.VK_UP, KeyEvent.VK_KP_UP, KeyEvent.VK_NUMPAD8 -> kUp = true;
            case KeyEvent.VK_DOWN, KeyEvent.VK_KP_DOWN, KeyEvent.VK_NUMPAD2 -> kDown = true;
            case KeyEvent.VK_ENTER, KeyEvent.VK_SPACE, KeyEvent.VK_CONTROL -> kFire = true;
            case KeyEvent.VK_ESCAPE -> kEsc = true;
            case KeyEvent.VK_F1 -> setLanguage(Language.EN);
            case KeyEvent.VK_F2 -> setLanguage(Language.DE);
            case KeyEvent.VK_F3 -> setLanguage(Language.FR);
            case KeyEvent.VK_F4 -> setLanguage(Language.DK);
            default -> { }
        }
    }

    @Override
    public void keyReleased(KeyEvent e) {
        held.remove(e.getKeyCode());
    }

    /** The two secret codes, as typed letters. */
    private static final String CHEAT_A = "I AM EXQUISITELY EVIL\n";
    private static final String CHEAT_B = "FLEV17\n";
    /** the 8 names written by sequence A (20-byte slots). */
    /** The 8 high-score names of the cheat, read from the game executable (trailing spaces dropped). */
    private String[] cheatNames() {
        String[] n = new String[8];
        int p = Tables.offset("cheat.names");
        for (int i = 0; i < n.length; i++) {
            n[i] = TextLists.text(exeText, p, Language.EN).stripTrailing();
            while ((exeText[p] & 0xff) != 0xff) p++;
            p++;
        }
        return n;
    }

    private static char keyChar(int vk) {
        if (vk >= KeyEvent.VK_A && vk <= KeyEvent.VK_Z) return (char) ('A' + vk - KeyEvent.VK_A);
        if (vk >= KeyEvent.VK_0 && vk <= KeyEvent.VK_9) return (char) ('0' + vk - KeyEvent.VK_0);
        if (vk >= KeyEvent.VK_NUMPAD0 && vk <= KeyEvent.VK_NUMPAD9) return (char) ('0' + vk - KeyEvent.VK_NUMPAD0);
        if (vk == KeyEvent.VK_SPACE) return ' ';
        if (vk == KeyEvent.VK_ENTER) return '\n';
        return 0;
    }

    /**
     * Secret code matcher (presses only): the next key advances, a repeat of the current key is
     * ignored, anything else restarts the sequence.
     */
    private boolean cheatKey(int vk) {
        char c = keyChar(vk);
        if (c == 0) {
            cheatPosA = 0;
            cheatPosB = 0;
            return false;
        }
        boolean mid = (cheatPosA > 0 && !cheatADone) || cheatPosB > 0;
        if (!cheatADone) {
            cheatPosA = matchStep(CHEAT_A, cheatPosA, c);
            if (cheatPosA == CHEAT_A.length()) {
                cheatADone = true;
                highScores.joke(cheatNames());
                flash0 = 0xccccff;
                if (page == Page.HISCORES && mode != Mode.FX) {
                    int[] keep = base;
                    drawPage();
                    base = keep;
                }
            }
        }
        cheatPosB = matchStep(CHEAT_B, cheatPosB, c);
        if (cheatPosB == CHEAT_B.length()) {
            cheatPosB = 0;
            settings.infiniteLives = true;
            flash0 = 0x0000ff;    
        }
        return mid && ((cheatPosA > 0 && !cheatADone) || cheatPosB > 0 || c == '\n');
    }

    private static int matchStep(String seq, int pos, char c) {
        if (pos >= seq.length()) return 0;
        if (seq.charAt(pos) == c) return pos + 1;
        if (pos > 0 && seq.charAt(pos - 1) == c) return pos;        // same key again: ignored
        return 0;
    }

    /** Test hook: types a sequence of key codes. */
    void typeKeys(int... vks) {
        for (int k : vks) pressKey(k);
    }

    boolean cheatOn() {
        return settings.infiniteLives;
    }

    /** F1-F4 (port extra): switch language and redraw the current page at once. */
    private void setLanguage(Language l) {
        lang = l;
        if (page != Page.NONE && page != Page.LANG && mode != Mode.FX) {
            int[] keep = base;
            drawPage();
            base = keep;
        }
    }

    // ---- test hooks (package-private) -------------------------------------------------------------

    /** Renders the current frame into a new 640x256 image (headless tests). */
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

    /** Simulates a key press + release (headless tests). */
    void pressKey(int keyCode) {
        keyPressed(new KeyEvent(KeyEvent.KEY_PRESSED, keyCode, KeyEvent.CHAR_UNDEFINED, KeyEvent.KEY_LOCATION_STANDARD));
        keyReleased(new KeyEvent(KeyEvent.KEY_RELEASED, keyCode, KeyEvent.CHAR_UNDEFINED, KeyEvent.KEY_LOCATION_STANDARD));
    }

    /** Current mode name (tests). */
    String debugState() {
        return mode + "/" + page + "/sel=" + sel + "/lang=" + lang;
    }
}
