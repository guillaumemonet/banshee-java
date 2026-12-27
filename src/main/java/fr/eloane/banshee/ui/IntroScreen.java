package fr.eloane.banshee.ui;

import fr.eloane.banshee.engine.Tables;
import fr.eloane.banshee.ui.AmigaText.Language;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Intro cut-scenes, then the Core Design logo and "PRESENTS".
 *
 * <h2>Intro</h2>
 * <pre>
 * Tune "p60.intro", pictures introseq.001..007; every colour starts at dark blue (0,4,25).
 * picture 1:  shown in lores planes 0-3, fade from blue (65 frames).
 * each one:   wait 96 frames; the picture is doubled to hires planes 0-3, planes 4-7 = caption text
 *             (English/German table, or the French/Danish one); colours 0-15 (no text) fade to the
 *             dark palette in 65 frames while the text groups keep the normal picture colours: the
 *             caption is the picture seen through the letters. The next picture is unpacked; the
 *             caption stays for the time the game gives that picture after it was drawn, then
 *             undim (33 frames).
 * next one:   lores 8 planes, planes 4-7 = old picture, planes 0-3 = new one, cross-fade (65 frames).
 * after #7:   wait 301 frames, fade to blue (33 frames) with the music fading out.
 * fire:       undim if a caption is shown, then the same fade to blue.
 * </pre>
 * <h2>Core / PRESENTS</h2>
 * <pre>
 * All blue; "core" (640x256, 4 planes) in planes 0-3; the sepia logo fades in (33 frames).
 * The title tune loads (disk time)                                    [approximated: CORE_DISK]
 * "PRESENTS" (y 115, centred) in planes 4-6; colours 0-15 fade to blue (33 frames). The text groups
 *             keep the sepia logo colours: only the logo seen through the letters remains.
 * The title picture loads (disk time)                                 [approximated: PRESENTS_DISK]
 * The letters jump to the gold font colours and fade to blue (17 frames).
 * Then (TitleScreen) the title tune, 234 blank frames or fire, the title.
 * </pre>
 */
final class IntroScreen extends CutsceneBase {

    /** Frames counted from the caption draw before the undim, by picture (read from the game executable). */
    private final int[] pictureTime;
    /** Caption lists of the 7 pictures, English/German then French/Danish (game executable). */
    private final byte[] captionData;
    private final int captionLists;

    // disk-time approximations (the original shows these while loading from floppy)
    static final int CORE_DISK = 100;
    static final int PRESENTS_DISK = 125;

    private final AmigaText strings;
    private final AmigaFont font;
    private final Language lang;
    private final Runnable onDone;
    private final byte[][] pics = new byte[7][];
    private final byte[] core = new byte[W * H];
    private boolean captionsDimmed;
    private int dimD7 = 256;
    private boolean introRunning;

    IntroScreen(Screen.Host host, Path assets, boolean withMusic, AmigaText text, AmigaFont font, Language lang,
            Runnable onDone) throws IOException {
        super(host, assets, withMusic);
        this.strings = text;
        this.font = font;
        this.lang = lang;
        this.onDone = onDone;
        Tables exe = Tables.forAssets(assets);
        Pal.load(exe);
        pictureTime = exe.table("intro.picture.time");
        captionData = exe.fileOf("intro.captions");
        captionLists = Tables.offset("intro.captions");
        for (int i = 0; i < 7; i++) {
            pics[i] = loadLores(assets.resolve("screens/cutscenes/introseq_00" + (i + 1) + ".png"));
        }
        IndexedFrame c = IndexedFrame.loadIndexedPng(assets.resolve("screens/core_design_logo_gray.png")).frame();
        for (int i = 0; i < core.length && i < c.pixels.length; i++) core[i] = (byte) (c.pixels[i] & 15);
        buildIntro();
    }

    private void buildIntro() {
        int[] blue = fill16(Pal.BLUE);
        action(() -> {
            introRunning = true;
            startMusic("banshee_intro.mod");
            java.util.Arrays.fill(pal, Pal.BLUE);
            System.arraycopy(pics[0], 0, lo, 0, lo.length);
            java.util.Arrays.fill(hi, (byte) 0);
        });
        step(65, null, f -> groupsAll(Pal.INTRO, blue, f * 4));
        for (int k = 0; k < 7; k++) {
            final int pic = k;
            if (k > 0) {                                                      // cross-fade
                step(65, () -> {
                    System.arraycopy(lo, 0, hi, 0, lo.length);               // planes 4-7 = old picture
                    System.arraycopy(pics[pic], 0, lo, 0, lo.length);        // planes 0-3 = new picture
                }, f -> groupsAll(Pal.INTRO, Pal.INTRO, f * 4));
            }
            hold(96);
            step(65, () -> {                                                  // captions
                text.clear(0);
                for (TextLists.Line c : captions(pic)) drawText(font, c.text(), c.x(), c.y());
                textToHi();
                captionsDimmed = true;
            }, f -> {
                dimD7 = 256 - f * 4;
                group0(Pal.INTRO, Pal.DARK, dimD7);
            });
            hold(pictureTime[k] - 65);
            step(33, null, f -> {                                             // undim, step 8
                dimD7 = f * 8;
                group0(Pal.INTRO, Pal.DARK, dimD7);
            });
            action(() -> captionsDimmed = false);
        }
        hold(301);
        fadeIntroToBlue();
    }

    /** The caption lines of a picture: the French and Danish texts have their own lists (other x). */
    private List<TextLists.Line> captions(int pic) {
        boolean alt = lang == Language.FR || lang == Language.DK;
        int list = TextLists.longAt(captionData, captionLists + 4 * (pic + (alt ? 7 : 0)));
        return TextLists.list(captionData, list, lang);
    }

    /** step 8, music fading. */
    private void fadeIntroToBlue() {
        int[] blue = fill16(Pal.BLUE);
        step(33, () -> fadeOutMusic(1300), f -> allBanksWord(blue, Pal.INTRO, f * 8));
        hold(17);                                                             // wait for the music
        action(() -> {
            introRunning = false;
            closeMusic();
        });
        buildCore();
    }

    private void buildCore() {
        int[] blue = fill16(Pal.BLUE);
        action(() -> {
            java.util.Arrays.fill(pal, Pal.BLUE);
            System.arraycopy(core, 0, lo, 0, lo.length);
            java.util.Arrays.fill(hi, (byte) 0);
        });
        step(33, null, f -> allBanksWord(Pal.SEPIA, blue, f * 8));
        hold(CORE_DISK);                                                      // (disk)
        step(33, () -> {
            text.clear(0);
            drawText(font, text_("PRESENTS"), 0, 115);
            textToHi();
        }, f -> group0(Pal.SEPIA, blue, 256 - f * 8));
        hold(PRESENTS_DISK);                                                  // (disk)
        step(17, null, f -> groups1to7(blue, Pal.GOLD16, f * 16));
    }

    private String text_(String english) {
        return strings.tr(english, lang);
    }

    @Override
    protected void beforeStep() {
        if (!fire || !introRunning) return;
        // fire during the intro: undim if a caption is shown, then fade to blue
        introRunning = false;
        clearSteps();
        if (captionsDimmed && dimD7 < 256) {
            final int start = dimD7;
            int n = (256 - start) / 8 + 1;
            step(n, null, f -> group0(Pal.INTRO, Pal.DARK, Math.min(256, start + f * 8)));
        }
        fadeIntroToBlue();
    }

    @Override
    protected void onFinished() {
        onDone.run();
    }
}
