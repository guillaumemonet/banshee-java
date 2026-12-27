package fr.eloane.banshee.ui;

import fr.eloane.banshee.engine.Tables;
import fr.eloane.banshee.ui.AmigaText.Language;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/**
 * End sequence after the boss level on Normal / Hard (on Easy the title screen shows a text page).
 * <pre>
 * Tune "p60.end"; every fade lasts 129 frames.
 * Secret ending ("So close...") when the level ended with the bonus flag, else the normal one.
 * All blue. Five pictures (intro palette), alternately in planes 0-3 and 4-7, cross-faded (the
 * first one from blue): 5 x 129 frames. The last one doubled to hires and dimmed (129 frames).
 * Text pages: captions in planes 4-6, the letters fade from the dark picture to the gold font
 * colours, 500 frames or fire, then fade out; fire skips the remaining pages. Secret ending: one
 * page; normal ending: one page then the full credits (two pages).
 * Finally to blue while the music fades out, and it waits for the music to stop.
 * </pre>
 */
final class EndingScreen extends CutsceneBase {

    private static final int FADE = 129;          // t 0..256 step 2

    private final AmigaText strings;
    private final AmigaFont font;
    private final Language lang;
    private final Runnable onDone;
    /** Text pages of the endings in the game executable. */
    private static final int PAGES = Tables.offset("ending.pages");
    private final byte[] exeText;
    private final byte[][] pics = new byte[5][];
    private boolean pageActive;
    private int pageD7;

    /** @param bad true for endseq1 (the level-end flag was negative) */
    EndingScreen(Screen.Host host, Path assets, boolean withMusic, AmigaText text, AmigaFont font, Language lang,
            boolean bad, Runnable onDone) throws IOException {
        super(host, assets, withMusic);
        this.strings = text;
        this.font = font;
        this.lang = lang;
        this.onDone = onDone;
        Tables exe = Tables.forAssets(assets);
        Pal.load(exe);
        exeText = exe.fileOf("ending.pages");
        String seq = bad ? "endseq1" : "endseq2";
        for (int i = 0; i < 5; i++) pics[i] = loadLores(assets.resolve("screens/cutscenes/" + seq + "_00" + (i + 1) + ".png"));
        build(bad);
    }

    private void build(boolean bad) {
        int[] blue = fill16(Pal.BLUE);
        action(() -> {
            startMusic("banshee_end.mod");
            Arrays.fill(pal, Pal.BLUE);
            System.arraycopy(pics[0], 0, lo, 0, lo.length);
        });
        step(FADE, null, f -> groupsAll(Pal.INTRO, blue, f * 2));                       // from blue
        for (int k = 1; k < 5; k++) {
            final int pic = k;
            boolean toHi = (k & 1) == 1;
            step(FADE, () -> System.arraycopy(pics[pic], 0, toHi ? hi : lo, 0, lo.length),
                    toHi ? f -> groupsAll(Pal.INTRO, Pal.INTRO, 256 - f * 2)
                         : f -> groupsAll(Pal.INTRO, Pal.INTRO, f * 2));
        }
        step(FADE, () -> {                                                                // hires + dim
            System.arraycopy(pics[4], 0, lo, 0, lo.length);
            Arrays.fill(hi, (byte) 0);
            groupsAll(Pal.INTRO, Pal.INTRO, 256);
        }, f -> allBanksWord(Pal.DARK, Pal.INTRO, f * 2));
        // the pages of the game executable, one after the other: the bad ending's, then the good ending's
        // and its two credit pages
        int at = PAGES;
        if (bad) {
            page(TextLists.list(exeText, at, lang));
        } else {
            for (int k = 0; k < 3; k++) {
                at = TextLists.after(exeText, at);
                page(TextLists.list(exeText, at, lang));
            }
        }
        finale();
    }

    /** one text page. */
    private void page(List<TextLists.Line> lines) {
        step(FADE, () -> {
            text.clear(0);
            for (TextLists.Line l : lines) drawText(font, l.text(), l.x(), l.y());
            textToHi();
            pageActive = true;
        }, f -> {
            pageD7 = 256 - f * 2;
            groups1to7(Pal.DARK, Pal.GOLD16, pageD7);
        });
        hold(500);
        step(FADE, null, f -> {
            pageD7 = f * 2;
            groups1to7(Pal.DARK, Pal.GOLD16, pageD7);
        });
        action(() -> pageActive = false);
    }

    private void finale() {
        int[] blue = fill16(Pal.BLUE);
        step(FADE, () -> fadeOutMusic(2500), f -> allBanksWord(blue, Pal.DARK, f * 2));
        hold(10);
        action(this::closeMusic);
    }


    @Override
    protected void beforeStep() {
        if (!fire || !pageActive) return;
        // fire on a text page: fade the letters out from where they are and skip the other pages
        pageActive = false;
        clearSteps();
        final int start = pageD7;
        step(Math.max(1, (256 - start) / 2 + 1), null, f -> groups1to7(Pal.DARK, Pal.GOLD16, Math.min(256, start + f * 2)));
        finale();
    }

    @Override
    protected void onFinished() {
        onDone.run();
    }
}
