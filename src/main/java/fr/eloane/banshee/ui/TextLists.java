package fr.eloane.banshee.ui;

import fr.eloane.banshee.ui.AmigaText.Language;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Text pages read from the player's game executable (see {@code exe-tables.properties}): lists of records
 * (y, x, place of the text) ending with a negative y. A text starting with byte 0xFE holds the four languages
 * (English, German, French, Danish), each ended by 0xFF; any other text is the same in every language. The
 * strings stay in the game's own 8-bit encoding (one char = one byte), as {@link AmigaText} keeps them.
 */
final class TextLists {

    private TextLists() {
    }

    /** One line of a page. */
    record Line(int y, int x, String text) { }

    private static int word(byte[] d, int at) {
        return (short) ((d[at] & 0xff) << 8 | d[at + 1] & 0xff);
    }

    static int longAt(byte[] d, int at) {
        return (d[at] & 0xff) << 24 | (d[at + 1] & 0xff) << 16 | (d[at + 2] & 0xff) << 8 | d[at + 3] & 0xff;
    }

    /** The list at {@code at}, its texts in {@code lang}. */
    static List<Line> list(byte[] d, int at, Language lang) {
        List<Line> out = new ArrayList<>();
        for (int p = at; word(d, p) >= 0; p += 8) {
            out.add(new Line(word(d, p), word(d, p + 2), text(d, longAt(d, p + 4), lang)));
        }
        return out;
    }

    /** Place just after the list at {@code at} (the next list of a series). */
    static int after(byte[] d, int at) {
        int p = at;
        while (word(d, p) >= 0) p += 8;
        return p + 2;
    }

    static String text(byte[] d, int at, Language lang) {
        int p = at;
        if ((d[p] & 0xff) == 0xfe) {
            p++;
            int skip = switch (lang) { case EN -> 0; case DE -> 1; case FR -> 2; case DK -> 3; };
            for (int k = 0; k < skip; k++) {
                while ((d[p] & 0xff) != 0xff) p++;
                p++;
            }
        }
        int end = p;
        while ((d[end] & 0xff) != 0xff) end++;
        return new String(d, p, end - p, StandardCharsets.ISO_8859_1);
    }
}
