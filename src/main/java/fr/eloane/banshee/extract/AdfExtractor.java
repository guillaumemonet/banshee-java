package fr.eloane.banshee.extract;

import fr.eloane.kit.amiga.pack.Rnc;
import fr.eloane.banshee.boot.Disks;
import fr.eloane.kit.adf.Adf;
import fr.eloane.kit.adf.AdfEntry;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * First extraction stage: the four disks (read by amiga-port-kit) → raw game files.
 *
 * <pre>
 *   &lt;out&gt;/adf/&lt;image&gt;.adf          the disk images
 *   &lt;out&gt;/files/diskN/...          AmigaDOS files of each disk
 *   &lt;out&gt;/unpacked/diskN/...       RNC-packed files, decompressed
 *   &lt;out&gt;/bans_exe/bans_hK.bin     the unpacked parts of the game executable
 * </pre>
 *
 * <p>Usage: {@code AdfExtractor [--out <dir>] [<folder>...]} (folders searched for the disks; default:
 * the kit's folders; default output {@code extracted}).
 */
public final class AdfExtractor {

    private final Path out;
    private final PrintStream log;

    public AdfExtractor(Path out, PrintStream log) {
        this.out = out;
        this.log = log;
    }

    /** Extracts the disks, given in the order 1..4; returns the number of errors (files that could not be unpacked). */
    public int extractAdfs(List<Adf> images) throws IOException {
        int errors = 0;
        int disk = 0;
        for (Adf adf : images) {
            disk++;
            log.printf("%s: volume %s, %s, disk%d%n", adf.name(), adf.volumeName().orElse("?"),
                    adf.isFfs() ? "FFS" : "OFS", disk);
            write(out.resolve("adf").resolve(adf.name()), adf.image());
            errors += extractDisk(adf, "disk" + disk);
        }
        return errors;
    }

    private int extractDisk(Adf adf, String disk) throws IOException {
        int errors = 0;
        Path files = out.resolve("files").resolve(disk);
        Path unpacked = out.resolve("unpacked").resolve(disk);
        for (AdfEntry e : adf.walk()) {
            if (!e.isFile()) {
                continue;
            }
            byte[] d = adf.read(e);
            write(files.resolve(e.path()), d);
            if (Rnc.is(d, 0)) {
                try {
                    byte[] u = Rnc.unpack(d);
                    write(unpacked.resolve(e.path()), u);
                    log.printf("  %-22s %7d -> %7d (RNC)%n", e.path(), d.length, u.length);
                } catch (RuntimeException ex) {
                    errors++;
                    log.printf("  %-22s FAIL %s%n", e.path(), ex.getMessage());
                }
            } else if (e.path().equalsIgnoreCase("bans.exe")) {
                List<byte[]> hunks = PackedExe.unpackHunks(d);
                for (int i = 0; i < hunks.size(); i++) {
                    write(out.resolve("bans_exe").resolve("bans_h" + i + ".bin"), hunks.get(i));
                }
                log.printf("  %-22s %7d -> %d hunks%n", e.path(), d.length, hunks.size());
            } else {
                log.printf("  %-22s %7d%n", e.path(), d.length);
            }
        }
        return errors;
    }

    private static void write(Path f, byte[] d) {
        try {
            Files.createDirectories(f.getParent());
            Files.write(f, d);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void main(String[] args) throws IOException {
        Path out = Path.of("extracted");
        List<Path> dirs = new java.util.ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--out") && i + 1 < args.length) {
                out = Path.of(args[++i]);
            } else {
                dirs.add(Path.of(args[i]));
            }
        }
        Disks d = Disks.find(dirs.toArray(new Path[0]));
        if (d == null) {
            System.err.println("the four Banshee disks were not found (see gradle checkDisks)");
            System.exit(2);
        }
        int errors = new AdfExtractor(out, System.out).extractAdfs(d.images());
        System.exit(errors == 0 ? 0 : 1);
    }
}
