package fr.eloane.banshee.ui;

import fr.eloane.banshee.engine.Tables;
import java.util.Arrays;

/**
 * Colour constants and the palette arithmetic of the game's fades (0xRRGGBB ints).
 *
 * <p>Palettes of 16 colours: intro / end pictures, the same darkened (behind captions), the 7 gold
 * font colours followed by dark blue, the sepia ramp (Core logo), dark blue (0,4,25) everywhere.
 */
final class Pal {

    private Pal() { }

    /** (0,4,25): target of every "fade to blue". */
    static final int BLUE = 0x000419;

    /** palette of the intro pictures (introseq, 4 bitplanes). */
    static int[] INTRO;
    /** the intro palette darkened (picture behind the captions). */
    static int[] DARK;
    /** gold font colours 1..7 then dark blue (target list of). */
    static int[] GOLD16;
    /** palette of the ending pictures, the sepia ramp also used for the Core Design logo. */
    static int[] SEPIA;
    /** Font colours 1..7 (= title colours 1..7). */
    static int[] FONT_GOLD;

    /** Reads the palettes from the player's game executable (once, before the first screen). */
    static synchronized void load(Tables exe) {
        if (INTRO != null) return;
        DARK = palette(exe, "palette.intro.dark");
        GOLD16 = palette(exe, "palette.gold");
        SEPIA = palette(exe, "palette.ending");
        FONT_GOLD = Arrays.copyOf(GOLD16, 7);
        INTRO = palette(exe, "palette.intro");
    }

    private static int[] palette(Tables exe, String name) {
        int[] t = exe.table(name);
        int[] c = new int[t.length / 3];
        for (int i = 0; i < c.length; i++) c[i] = rgb(t[3 * i], t[3 * i + 1], t[3 * i + 2]);
        return c;
    }

    /** Colour 0 of the palette (screens drawn without a picture: language page, objectives). */
    static final int PLAIN_BG = 0x1a1126;

    static int rgb(int r, int g, int b) {
        return ((r & 255) << 16) | ((g & 255) << 8) | (b & 255);
    }

    static int r(int c) { return (c >> 16) & 255; }

    static int g(int c) { return (c >> 8) & 255; }

    static int b(int c) { return c & 255; }

    /** to + (from - to) * t / 256, rounded down. Clamped. */
    static int mix(int from, int to, int t) {
        return rgb(clamp(r(to) + (((r(from) - r(to)) * t) >> 8)),
                clamp(g(to) + (((g(from) - g(to)) * t) >> 8)),
                clamp(b(to) + (((b(from) - b(to)) * t) >> 8)));
    }

    /**
     * The fades to blue: same formula but only the low 16 bits of the product are kept, so
     * |diff * t| &gt; 32767 wraps, and the result is masked to 8 bits. This is the
     * original arithmetic (bright colours flicker near the end of those fades on real hardware too).
     */
    static int mixWord(int from, int to, int t) {
        return rgb(cw(r(from), r(to), t), cw(g(from), g(to), t), cw(b(from), b(to), t));
    }

    private static int cw(int from, int to, int t) {
        short p = (short) ((from - to) * t);
        return (to + (p >> 8)) & 255;
    }

    static int clamp(int v) {
        return v < 0 ? 0 : Math.min(255, v);
    }

    /** Linear RGB fade of a whole image toward {@code target} (equivalent to fading every palette entry). */
    static void fadeImage(int[] px, int target, int t) {
        for (int i = 0; i < px.length; i++) px[i] = mix(target, px[i], t);
    }
}
