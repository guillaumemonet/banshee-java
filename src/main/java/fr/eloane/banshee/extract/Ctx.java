package fr.eloane.banshee.extract;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Paths shared by the asset exporters: {@code extracted/} (output of {@link AdfExtractor}) as input,
 * {@code assets/} as output.
 */
public record Ctx(Path extracted, Path assets) {

    /** {@code root/extracted} and {@code root/assets}. */
    public static Ctx ofRoot(Path root) {
        return new Ctx(root.resolve("extracted"), root.resolve("assets"));
    }

    /** {@code extracted/unpacked/<rel>} (e.g. {@code "disk2/level1c"}). */
    public byte[] unpacked(String rel) {
        return read(extracted.resolve("unpacked").resolve(rel));
    }

    /** {@code extracted/files/<rel>} (raw AmigaDOS file). */
    public byte[] file(String rel) {
        return read(extracted.resolve("files").resolve(rel));
    }

    /** {@code extracted/bans_exe/bans_h<n>.bin}. */
    public byte[] hunk(int n) {
        return read(extracted.resolve("bans_exe").resolve("bans_h" + n + ".bin"));
    }

    /** Output directory {@code assets/<parts...>}, created if needed. */
    public Path mk(String... parts) {
        Path d = assets;
        for (String p : parts) {
            d = d.resolve(p);
        }
        try {
            Files.createDirectories(d);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return d;
    }

    public static byte[] read(Path f) {
        try {
            return Files.readAllBytes(f);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void write(Path f, byte[] d) {
        try {
            if (f.getParent() != null) {
                Files.createDirectories(f.getParent());
            }
            Files.write(f, d);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Writes text with {@code \n} line ends (the reference files were written with the platform line end; the
     * comparison tool ignores CR/LF differences). UTF-8 unless stated.
     */
    public static void writeText(Path f, String s) {
        writeText(f, s, StandardCharsets.UTF_8);
    }

    public static void writeText(Path f, String s, Charset cs) {
        write(f, s.getBytes(cs));
    }
}
