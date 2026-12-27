package fr.eloane.banshee.extract;

import fr.eloane.kit.audio.formats.P60;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;

/**
 * The game's music, The Player 6.0A modules, as ProTracker {@code M.K.} modules (converted by amiga-port-kit,
 * {@link P60}).
 *
 * <p>Outputs {@code music/banshee_intro.mod}, {@code banshee_end.mod}, {@code banshee_calm_bottom.mod}.
 */
public final class P60Mod {

    private P60Mod() {
    }

    public static void run(Ctx c) {
        String[][] mods = {{"disk1/P60.intro", "banshee_intro", "Banshee intro"},
            {"disk1/P60.end", "banshee_end", "Banshee end"},
            {"disk2/P60.calm bottom4", "banshee_calm_bottom", "Banshee calm_bottom"}};
        Path md = c.mk("music");
        for (String[] m : mods) {
            byte[] out;
            try {
                out = P60.toMod(c.unpacked(m[0]), m[2]);
            } catch (IOException e) {
                throw new UncheckedIOException(m[0] + ": " + e.getMessage(), e);
            }
            Ctx.write(md.resolve(m[1] + ".mod"), out);
            System.out.println(m[0] + " -> music/" + m[1] + ".mod (" + out.length + " bytes)");
        }
    }

    public static void main(String[] a) {
        run(Ctx.ofRoot(Path.of(a[0])));
    }
}
