package fr.eloane.banshee.ui;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Game texts, as exported to
 * {@code assets/text/game_texts_story_credits_menus.txt}.
 *
 * <p>File format: the export decoded every original byte as Latin-1 and wrote the result as UTF-8, so
 * each char of the decoded file is one original byte. 0xFF ends a string, 0xFE starts a translation
 * group of 4 strings (EN, DE, FR, DK). CR/LF were inserted by the export between runs of printable
 * bytes (the original separates some strings with 0x00 padding) and are treated as separators too.
 *
 * <p>Strings are kept in the game's own 8-bit encoding (one char = one byte code) because the menu font
 * ({@link AmigaFont}) is indexed by those codes. Custom codes: {@code ~}=ø, {@code =}=å, {@code +}=æ,
 * {@code "}=Æ, {@code $}=Å, 0x9C=Ø, {@code (}=©, {@code )}=™, 0x01..0x05 = Core logo pieces, and CP437
 * accents 0x81 ü, 0x82 é, 0x84 ä, 0x85 à, 0x8A è, 0x8B ï, 0x94 ö, 0xE1 ß. {@link #toUnicode} maps them.
 *
 * <p>Language selection: 0 = English, 1 = Deutsch, -1 = Français, -2 = Dansk (number of strings skipped after 0xFE).
 */
public final class AmigaText {

    /** Languages in file order (index into a 0xFE group). */
    public enum Language {
        EN(0, "English"), DE(1, "Deutsch"), FR(-1, "Francais"), DK(-2, "Dansk");

        /** Value of the original language variable. */
        public final int amigaCode;
        public final String nativeName;

        Language(int amigaCode, String nativeName) {
            this.amigaCode = amigaCode;
            this.nativeName = nativeName;
        }

        /**
         * The "English/Deutsch/..." main-menu entry adds 1 and wraps 2 -> -2:
         * EN -> DE -> DK -> FR -> EN.
         */
        public Language nextInMenuCycle() {
            return switch (this) {
                case EN -> DE;
                case DE -> DK;
                case DK -> FR;
                case FR -> EN;
            };
        }
    }

    /** One high-score entry (default table of the game). */
    public record HighScore(String name, int score) { }

    /** One credits line: label (drawn left at x=20) and name (right-aligned at x=620). */
    public record CreditLine(String label, String name) { }

    private final List<String[]> groups = new ArrayList<>();
    private final List<String> plain = new ArrayList<>();

    private AmigaText() { }

    public static AmigaText load(Path file) throws IOException {
        return parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    }

    static AmigaText parse(String decoded) {
        AmigaText t = new AmigaText();
        List<String> current = null;          // null = before the first 0xFE group
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i <= decoded.length(); i++) {
            char c = i < decoded.length() ? decoded.charAt(i) : 'ÿ';
            if (c == '\r') continue;
            if (c == 'ÿ' || c == '\n' || c == 'þ') {
                if (sb.length() > 0) {
                    if (current == null) t.plain.add(sb.toString()); else current.add(sb.toString());
                    sb.setLength(0);
                }
                if (c == 'þ') {
                    if (current != null) t.groups.add(current.toArray(new String[0]));
                    current = new ArrayList<>();
                }
                continue;
            }
            sb.append(c);
        }
        if (current != null && !current.isEmpty()) t.groups.add(current.toArray(new String[0]));
        return t;
    }

    /**
     * Translated string of the {@code occurrence}-th group whose English string is {@code english}
     * (e.g. "Options" exists twice: occurrence 0 = main-menu entry, 1 = options page title).
     * Returns {@code english} itself if not found.
     */
    public String tr(String english, int occurrence, Language lang) {
        int seen = 0;
        for (String[] g : groups) {
            if (g.length > 0 && g[0].equals(english)) {
                if (seen++ == occurrence) {
                    int idx = switch (lang) { case EN -> 0; case DE -> 1; case FR -> 2; case DK -> 3; };
                    return idx < g.length ? g[idx] : g[0];
                }
            }
        }
        return english;
    }

    public String tr(String english, Language lang) {
        return tr(english, 0, lang);
    }

    /**
     * "Normal" is stored after the Hard group without a 0xFE prefix, so the printer does
     * not skip anything: it reads "Normal" in every language.
     */
    public String normal() {
        for (String[] g : groups) {
            if (g.length > 4 && g[0].equals("Hard")) return g[4];
        }
        return "Normal";
    }

    /** All 0xFE groups (each EN, DE, FR, DK [, extra]). */
    public List<String[]> groups() {
        return Collections.unmodifiableList(groups);
    }

    /** Default high-score table: 8 scores (, 8-byte slots) followed by 8 names (, 20-byte slots). */
    public List<HighScore> defaultHighScores() {
        List<Integer> scores = new ArrayList<>();
        int i = 0;
        while (i < plain.size() && scores.size() < 8) {
            String s = plain.get(i).trim();
            i++;
            if (s.matches("\\d+")) scores.add(Integer.parseInt(s));
        }
        List<HighScore> out = new ArrayList<>();
        for (int k = 0; k < scores.size() && i < plain.size(); k++, i++) {
            out.add(new HighScore(plain.get(i).trim(), scores.get(k)));
        }
        return out;
    }

    /**
     * Short credits (shown in attract mode): label/name pairs up to the copyright line, which the
     * export truncated: the original is "(1994 " + the bytes 1..5,
     * i.e. "© 1994" followed by the Core logo glyphs.
     */
    public List<CreditLine> shortCredits() {
        List<CreditLine> out = new ArrayList<>();
        int i = 0;
        // skip scores and names (16 strings)
        int skipped = 0;
        while (i < plain.size() && skipped < 16) {
            if (!plain.get(i).isBlank()) skipped++;
            i++;
        }
        while (i + 1 < plain.size() && !plain.get(i).startsWith("(")) {
            out.add(new CreditLine(plain.get(i), plain.get(i + 1)));
            i += 2;
        }
        return out;
    }

    /** Copyright line of the credits page, restored with the Core logo glyph codes 1..5. */
    public static String copyrightLine() {
        return "(1994 \u0001\u0002\u0003\u0004\u0005";
    }

    /** Converts a string in the game encoding to readable Unicode (for logs / window titles). */
    public static String toUnicode(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(switch (c) {
                case '~' -> 'ø';
                case '=' -> 'å';
                case '+' -> 'æ';
                case '"' -> 'Æ';
                case '$' -> 'Å';
                case '\u009c' -> 'Ø';
                case '(' -> '©';
                case ')' -> '™';
                case '\u0081' -> 'ü';
                case '\u0082' -> 'é';
                case '\u0084' -> 'ä';
                case '\u0085' -> 'à';
                case '\u008a' -> 'è';
                case '\u008b' -> 'ï';
                case '\u0094' -> 'ö';
                case 'á' -> 'ß';
                case '\u0001', '\u0002', '\u0003', '\u0004', '\u0005' -> '#';
                default -> c;
            });
        }
        return b.toString();
    }
}
