package fr.eloane.banshee.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eloane.kit.data.Saves;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The high-score table, in memory and from one session to the next (no game data needed). */
class HighScoresTest {

    private static List<HighScores.Line> defaults() {
        List<HighScores.Line> l = new ArrayList<>();
        for (int i = 8; i >= 1; i--) l.add(new HighScores.Line("    P" + i, i * 100));
        return l;
    }

    private static List<HighScores.Line> lines(HighScores h) {
        List<HighScores.Line> l = new ArrayList<>();
        for (int i = 0; i < h.size(); i++) l.add(h.get(i));
        return l;
    }

    @Test
    void keptForTheNextSession(@TempDir Path dir) {
        HighScores h = new HighScores(defaults(), Saves.of(dir));
        assertEquals(defaults(), lines(h));
        assertFalse(h.accepts(100));
        assertTrue(h.accepts(101));
        h.insert(500, "    Zoé £");             // after the equal score
        h.insert(900, "\u0006A  ");             // Hard: star glyph, spaces kept
        HighScores next = new HighScores(defaults(), Saves.of(dir));
        assertEquals(lines(h), lines(next));
        assertEquals(new HighScores.Line("\u0006A  ", 900), next.get(0));
        assertEquals(new HighScores.Line("    P5", 500), next.get(4));
        assertEquals(new HighScores.Line("    Zoé £", 500), next.get(5));
        assertEquals(8, next.size());
    }

    @Test
    void jokeTableIsNotSaved(@TempDir Path dir) {
        HighScores h = new HighScores(defaults(), Saves.of(dir));
        h.insert(950, "    ME");
        List<HighScores.Line> mine = lines(h);
        h.joke(new String[] {"a", "b", "c", "d", "e", "f", "g", "h"});
        h.insert(1_000_000, "    X");
        assertEquals(mine, lines(new HighScores(defaults(), Saves.of(dir))));
    }

    @Test
    void unreadableFileGivesTheDefaults(@TempDir Path dir) throws Exception {
        Saves s = Saves.of(dir);
        for (String bad : new String[] {"", "x\n", "12\tA\n", "a\tb\n".repeat(8)}) {
            s.writeText(HighScores.FILE, bad);
            assertEquals(defaults(), lines(new HighScores(defaults(), s)));
        }
        assertEquals(defaults(), lines(new HighScores(defaults(), null)));
    }
}
