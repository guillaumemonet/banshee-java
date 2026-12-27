package fr.eloane.banshee.extract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import fr.eloane.banshee.boot.Disks;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end check of the extraction: {@link Disks} → {@link AdfExtractor} → all exporters.
 *
 * <p>The disks are looked up like at first launch, with the parent folder as data root
 * (the kit's folders, {@code -Dport.adf.dir=<dir>}); the test is
 * skipped when they are absent (nothing is downloaded). Outputs are checked against the manifests
 * {@code extracted.sha1} / {@code assets.sha1} (resources, also used by {@link DataSetup}) (content hashes
 * from {@link AssetCompare#contentHash}; no game data in the repository). The extracted manifest only covers what the game uses ({@code unpacked/}, hunks 0,
 * 1, 3), which is identical across the known dumps of disk 1.
 */
class PipelineTest {

    private static Disks disks() {
        Disks d = Disks.find();
        assumeTrue(d != null, "no Banshee disks (put them in ../adf or use -Dport.adf.dir=<dir>)");
        return d;
    }

    @Test
    void setupBuildsThenSkips(@TempDir Path tmp) throws Exception {
        Disks d = disks();
        PrintStream quiet = new PrintStream(OutputStream.nullOutputStream());
        PrintStream out = System.out;
        System.setOut(quiet);
        try {
            DataSetup s = new DataSetup(tmp, quiet);
            org.junit.jupiter.api.Assertions.assertFalse(s.isReady());
            s.build(d);
            org.junit.jupiter.api.Assertions.assertTrue(s.isReady());
            // second launch: nothing to rebuild
            org.junit.jupiter.api.Assertions.assertTrue(new DataSetup(tmp, quiet).isReady());
        } finally {
            System.setOut(out);
        }
    }


    private static String resource(String name) throws IOException {
        return DataSetup.resource(name);
    }

    @Test
    void disksToAssets(@TempDir Path tmp) throws Exception {
        Disks d = disks();
        PrintStream quiet = new PrintStream(OutputStream.nullOutputStream());
        Ctx c = Ctx.ofRoot(tmp);
        assertEquals(4, d.images().size(), "disk images");
        assertEquals(0, new AdfExtractor(c.extracted(), quiet).extractAdfs(d.images()));
        assertEquals(List.of(), AssetCompare.verify(resource("extracted.sha1"), c.extracted()), "extracted/");

        PrintStream out = System.out;
        System.setOut(quiet);
        try {
            AssetExtractor.exportAll(c, (i, s) -> { });
        } finally {
            System.setOut(out);
        }
        assertEquals(List.of(), AssetCompare.verify(resource("assets.sha1"), c.assets()), "assets/");
        // nothing unexpected either
        long produced;
        try (var s = Files.walk(c.assets())) {
            produced = s.filter(Files::isRegularFile).count();
        }
        assertEquals(resource("assets.sha1").lines().count(), produced, "number of asset files");
    }
}
