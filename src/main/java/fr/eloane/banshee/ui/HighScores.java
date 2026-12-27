package fr.eloane.banshee.ui;

import fr.eloane.kit.data.Saves;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The high-score table: eight lines, best first. It starts with the game's own table and, when a saves folder is
 * given (amiga-port-kit, {@link Saves}), is kept from one session to the next in {@value #FILE}: one line per score,
 * {@code score<TAB>name}.
 */
final class HighScores {

    static final String FILE = "highscores.txt";

    /** A line: the name as drawn (after 4 spaces, or the star glyph for Hard) and the score. */
    record Line(String name, int score) {
    }

    private final List<Line> lines;
    private final Saves saves;
    private boolean joke;

    /** @param saves where the table is kept, or null to forget it at the end */
    HighScores(List<Line> defaults, Saves saves) {
        this.saves = saves;
        List<Line> kept = saves == null ? null : load(saves, defaults.size());
        lines = new ArrayList<>(kept != null ? kept : defaults);
    }

    int size() {
        return lines.size();
    }

    Line get(int i) {
        return lines.get(i);
    }

    /** True when a score beats the last one of the table. */
    boolean accepts(int score) {
        return score > lines.get(lines.size() - 1).score();
    }

    /** Inserts a score after those at least as good, drops the last one, and saves the table. */
    void insert(int score, String name) {
        int pos = 0;
        while (pos < lines.size() && lines.get(pos).score() >= score) pos++;
        if (pos >= lines.size()) return;
        lines.add(pos, new Line(name, score));
        lines.remove(lines.size() - 1);
        save();
    }

    /** The secret code's table. It lasts for the session only: the player's own scores stay in the file. */
    void joke(String[] names) {
        joke = true;
        for (int i = 0; i < lines.size(); i++) lines.set(i, new Line(names[i], 999999));
    }

    private void save() {
        if (saves == null || joke) return;
        StringBuilder s = new StringBuilder();
        for (Line l : lines) s.append(l.score()).append('\t').append(l.name()).append('\n');
        try {
            saves.writeText(FILE, s.toString());
        } catch (IOException e) {
            System.err.println("high scores not saved: " + e);
        }
    }

    /** The saved table, or null when there is none or it cannot be read. */
    private static List<Line> load(Saves saves, int size) {
        try {
            String text = saves.readText(FILE).orElse(null);
            if (text == null) return null;
            List<Line> out = new ArrayList<>();
            for (String l : text.split("\r?\n")) {
                int tab = l.indexOf('\t');
                out.add(new Line(l.substring(tab + 1), Integer.parseInt(l.substring(0, tab))));
            }
            if (out.size() == size) return out;
            System.err.println("high scores ignored: " + out.size() + " lines instead of " + size);
        } catch (IOException | RuntimeException e) {
            System.err.println("high scores ignored: " + e);
        }
        return null;
    }
}
