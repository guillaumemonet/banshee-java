package fr.eloane.banshee.extract;

import fr.eloane.banshee.boot.Disks;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * First-launch data build, driven by {@link fr.eloane.banshee.boot.Boot}.
 *
 * <ol>
 *   <li>If {@code <root>/assets} and {@code <root>/extracted} are complete (stamp file written after a verified
 *       extraction), nothing to do ({@link #isReady}).</li>
 *   <li>Otherwise {@link #build} extracts the disks found by {@link Disks} ({@link AdfExtractor} +
 *       {@link AssetExtractor#exportAll}) and checks the result against the embedded manifests
 *       {@code extracted.sha1} / {@code assets.sha1}; then writes the stamp.</li>
 * </ol>
 */
public final class DataSetup {

    /** Written in {@code assets/} once an extraction has been verified. */
    public static final String STAMP = ".banshee-data";
    /** To change with the converted files: data built by an older version is then built again. */
    private static final String VERSION = "2";

    private final Path root;
    private final PrintStream log;

    /** @param root folder holding {@code assets/} and {@code extracted/} */
    public DataSetup(Path root, PrintStream log) {
        this.root = root;
        this.log = log;
    }

    public Ctx ctx() {
        return Ctx.ofRoot(root);
    }

    /** True if a verified extraction is present and the files the game loads exist. */
    public boolean isReady() {
        Ctx c = ctx();
        Path stamp = c.assets().resolve(STAMP);
        try {
            if (!Files.isRegularFile(stamp) || !new String(Files.readAllBytes(stamp), StandardCharsets.UTF_8).strip().equals(VERSION)) {
                return false;
            }
        } catch (IOException e) {
            return false;
        }
        for (int h : new int[]{0, 1, 3}) {
            if (!Files.isRegularFile(c.extracted().resolve("bans_exe/bans_h" + h + ".bin"))) {
                return false;
            }
        }
        return Files.isDirectory(c.assets().resolve("sprites")) && Files.isDirectory(c.extracted().resolve("unpacked"));
    }

    /** Rebuilds {@code extracted/} and {@code assets/} from the four disks, then checks them. */
    public void build(Disks disks) throws IOException {
        Ctx c = ctx();
        log.println("Banshee data not found in " + root.toAbsolutePath().normalize() + ": building it");
        log.println("== disks -> " + c.extracted());
        if (new AdfExtractor(c.extracted(), log).extractAdfs(disks.images()) != 0) {
            throw new IOException("some files of the disks could not be unpacked");
        }
        List<String> bad = AssetCompare.verify(resource("extracted.sha1"), c.extracted());
        if (!bad.isEmpty()) {
            throw new IOException("these disks are not the expected Banshee AGA release ("
                    + bad.size() + " file(s) differ, e.g. " + bad.get(0) + ")");
        }
        long t0 = System.nanoTime();
        AssetExtractor.exportAll(c, (i, s) -> log.printf("== [%d/%d] %s%n", i + 1, AssetExtractor.STEPS.size(), s.name()));
        List<String> diffs = AssetCompare.verify(resource("assets.sha1"), c.assets());
        if (!diffs.isEmpty()) {
            throw new IOException("asset check failed: " + diffs.size() + " file(s), e.g. " + diffs.get(0));
        }
        Files.write(c.assets().resolve(STAMP), (VERSION + "\n").getBytes(StandardCharsets.UTF_8));
        log.printf("data ready in %.1f s%n", (System.nanoTime() - t0) / 1e9);
    }

    static String resource(String name) throws IOException {
        try (InputStream in = DataSetup.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IOException("missing resource " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
