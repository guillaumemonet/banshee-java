package fr.eloane.banshee.boot;

import fr.eloane.kit.adf.Adf;
import fr.eloane.kit.data.DataDirs;
import fr.eloane.kit.data.DiskScanner;
import fr.eloane.kit.data.DiskSet;
import fr.eloane.kit.data.PortConfig;
import fr.eloane.kit.data.Progress;
import fr.eloane.kit.data.ScanResult;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The four Banshee disks, as found by amiga-port-kit ({@link DiskScanner}, {@code config_adf.json}):
 * images ({@code .adf}, {@code .zip}...) read and identified by the kit, in the order disk 1..4.
 */
public final class Disks {

    public static final int COUNT = 4;

    private final List<DiskSet.Disk> disks;

    private Disks(List<DiskSet.Disk> disks) {
        this.disks = List.copyOf(disks);
    }

    /** The disks of a set found by the kit (launcher or scanner). */
    public static Disks of(DiskSet set) {
        if (set.size() != COUNT) {
            throw new IllegalArgumentException("Banshee needs " + COUNT + " disks, got " + set.size());
        }
        return new Disks(set.disks());
    }

    /** The port's configuration ({@code config_adf.json} in the resources). */
    public static PortConfig config() {
        try {
            return PortConfig.locate(Disks.class.getClassLoader());
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    /**
     * Looks for the disks without asking anything: in {@code dirs} if given, else in the kit's
     * folders ({@code -Dport.adf.dir}, {@code ~/.amiga-ports/banshee/adf}, {@code ./adf}, {@code ../adf}).
     *
     * @return the disks, or null if some are missing
     */
    public static Disks find(Path... dirs) {
        PortConfig config = config();
        DataDirs where = dirs.length == 0 ? DataDirs.desktop(config)
                : DataDirs.of(dirs[0], java.util.Arrays.copyOfRange(dirs, 1, dirs.length));
        ScanResult r = new DiskScanner(config, where).scan(Progress.NONE);
        return r.complete() && r.disks().size() == COUNT ? new Disks(r.disks().disks()) : null;
    }

    /** The images, in the order 1..4. */
    public List<Adf> images() {
        List<Adf> out = new ArrayList<>();
        for (DiskSet.Disk d : disks) {
            out.add(d.adf());
        }
        return out;
    }

    /** The files the disks come from, in the order 1..4. */
    public List<Path> sources() {
        List<Path> out = new ArrayList<>();
        for (DiskSet.Disk d : disks) {
            out.add(d.source());
        }
        return out;
    }

    public String describe() {
        StringBuilder sb = new StringBuilder();
        for (DiskSet.Disk d : disks) {
            sb.append(String.format("%n  %s  volume %-8s %s  %s", d.id(), d.adf().volumeName().orElse("?"),
                    d.adf().isFfs() ? "FFS" : "OFS", d.source().toAbsolutePath().normalize()));
        }
        return sb.toString();
    }
}
