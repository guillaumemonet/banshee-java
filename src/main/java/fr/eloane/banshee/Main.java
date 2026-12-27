package fr.eloane.banshee;

import fr.eloane.banshee.boot.Boot;
import fr.eloane.banshee.boot.Disks;
import fr.eloane.banshee.ui.GameWindow;
import fr.eloane.banshee.ui.SetupWindow;
import fr.eloane.banshee.ui.TitleScreen;
import fr.eloane.kit.data.Saves;
import java.awt.GraphicsEnvironment;
import java.io.PrintStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

/**
 * Entry point: makes sure the game data exists, then opens the window and shows the title sequence.
 *
 * <p>Data root (holding {@code assets/}, {@code extracted/}, {@code adf/}):
 * {@code -Dbanshee.assets=<root>/assets} (set by {@code gradle run} to {@code ../assets}), else the user data
 * folder ({@code %APPDATA%\Banshee}, {@code ~/Library/Application Support/Banshee}, {@code $XDG_DATA_HOME/banshee}
 * or {@code ~/.local/share/banshee}), which is what the jpackage release uses.
 *
 * <p>On first launch {@link Boot} builds the data from the 4 disks, found or imported through the
 * studio's launcher (amiga-port-kit): the player brings their own disks, the launcher only links to
 * the page where they can be found.
 * Optional: {@code -Dbanshee.lang=EN|DE|FR|DK}, {@code -Dbanshee.titleTune=<file in assets/music>}.
 */
public final class Main {

    private Main() { }

    /** User data folder of the release. */
    public static Path userDataRoot() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String home = System.getProperty("user.home");
        if (os.contains("win")) {
            String appData = System.getenv("APPDATA");
            return Paths.get(appData != null ? appData : home, "Banshee");
        }
        if (os.contains("mac")) {
            return Paths.get(home, "Library", "Application Support", "Banshee");
        }
        String xdg = System.getenv("XDG_DATA_HOME");
        return xdg != null && !xdg.isBlank() ? Paths.get(xdg, "banshee") : Paths.get(home, ".local", "share", "banshee");
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("sun.java2d.uiScale", System.getProperty("sun.java2d.uiScale", "1"));
        String prop = System.getProperty("banshee.assets");
        Path assets = ((prop != null && !prop.isBlank()) ? Paths.get(prop) : userDataRoot().resolve("assets"))
                .toAbsolutePath().normalize();
        Path root = assets.getParent();

        // Game data: built from the 4 disks (found, or imported by the player).
        String[] error = new String[1];
        if (!Boot.ensure(root, new Boot.Progress() {
            private SetupWindow win;

            @Override
            public PrintStream start() {
                if (GraphicsEnvironment.isHeadless()) {
                    return System.out;
                }
                win = new SetupWindow(System.out);
                win.open();
                return win.log();
            }

            @Override
            public void end() {
                if (win != null) {
                    win.close();
                }
            }
        }, error)) {
            if (error[0] != null) {
                System.err.println(error[0]);
                if (!GraphicsEnvironment.isHeadless()) {
                    javax.swing.JOptionPane.showMessageDialog(null, error[0], "Banshee",
                            javax.swing.JOptionPane.ERROR_MESSAGE);
                }
                System.exit(1);
            }
            System.exit(0);
        }
        GameWindow window = new GameWindow("Banshee");
        window.start(new TitleScreen(window.shell(), assets, Saves.desktop(Disks.config())));
        System.exit(0);
    }
}
