package fr.eloane.banshee.boot;

import fr.eloane.banshee.extract.DataSetup;
import fr.eloane.kit.data.DataDirs;
import fr.eloane.kit.data.DiskSet;
import fr.eloane.kit.data.PortConfig;
import fr.eloane.kit.launcher.PortLauncher;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Optional;

/**
 * Start-up: the studio's launcher and, on first launch, the game data built from the four Banshee disks.
 *
 * <p>The disks come from the studio's launcher ({@link PortLauncher}, amiga-port-kit): studio logo
 * while it looks for them, then, if they are missing, a screen to import the player's own images
 * (file picker or drag and drop). Nothing is downloaded. The disks are recognised by the kit from
 * {@code config_adf.json} and kept in {@code ~/.amiga-ports/banshee/adf}.
 */
public final class Boot {

    private Boot() {
    }

    /** Shows the data being built (a log window, or the console). */
    public interface Progress {

        PrintStream start();

        default void end() {
        }
    }

    public static final Progress CONSOLE = () -> System.out;

    /**
     * Shows the launcher and makes sure the data exists under {@code root}.
     *
     * @return false if the player quit, or if the data could not be built (the reason is in
     *         {@code error[0]})
     */
    public static boolean ensure(Path root, Progress progress, String[] error) {
        if (new DataSetup(root, System.out).isReady()) {
            return welcome();
        }
        Disks d = disks(root);
        if (d == null) {
            return false;
        }
        PrintStream log = progress.start();
        try {
            new DataSetup(root, log).build(d);
            return true;
        } catch (IOException | RuntimeException e) {
            error[0] = "Cannot build the game data in " + root.toAbsolutePath().normalize() + ":\n" + e.getMessage();
            return false;
        } finally {
            progress.end();
        }
    }

    /**
     * The launcher when the data is already built: studio logo and Options, without looking for the disks, which are
     * no longer needed. False if the player quit.
     */
    private static boolean welcome() {
        PortConfig c = Disks.config();
        PortConfig noDisks = new PortConfig(c.game(), c.id(),
                new PortConfig.Data(false, "none", false, List.of(), Optional.empty()));
        return PortLauncher.launch(noDisks, PortLauncher.Options.defaults().withExitOnQuit(false)) != null;
    }

    /** The four disks through the studio's launcher, or null if the player quit. */
    public static Disks disks(Path root) {
        PortConfig config = Disks.config();
        DiskSet set = PortLauncher.launch(config, PortLauncher.Options.defaults()
                .withDirs(DataDirs.desktop(config)).withExitOnQuit(false));
        return set == null ? null : Disks.of(set);
    }

    /** {@code gradle checkDisks}: finds the disks (the launcher, if they are missing) and lists them. */
    public static void main(String[] args) {
        Path root = Paths.get(args.length > 0 ? args[0] : "..").toAbsolutePath().normalize();
        Disks d = Disks.find();
        if (d == null) {
            d = disks(root);
        }
        if (d == null) {
            System.err.println("[disks] not found");
            System.exit(1);
        }
        System.out.println("[disks] mounted:" + d.describe());
        System.exit(0);
    }
}
