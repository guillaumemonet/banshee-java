package fr.eloane.banshee.extract;

import fr.eloane.kit.display.image.Picture;
import fr.eloane.kit.display.image.Png;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Compares an asset tree produced by the Java exporters with a reference tree.
 *
 * <ul>
 *   <li>PNG (decoded by the studio's kit, as on Android): same size and colour type; indexed images
 *       must have the same indices and palette (with the transparent entries), other images the same
 *       ARGB pixels (fully transparent pixels are equal whatever their colour).</li>
 *   <li>Text ({@code .json .txt .tmx .csv .gpl}): equal after normalising CR/LF.</li>
 *   <li>Anything else: byte for byte.</li>
 * </ul>
 *
 * Usage: {@code AssetCompare <reference dir> <generated dir> [relative sub-path...]}, or
 * {@code AssetCompare --manifest <dir> [sub-path...]} to print a content manifest (see {@link #contentHash}).
 */
public final class AssetCompare {

    private static final List<String> TEXT = List.of(".json", ".txt", ".tmx", ".csv", ".gpl");

    private AssetCompare() {
    }

    /** Returns one message per difference (empty = identical). Only files under {@code subPaths} if given. */
    public static List<String> compare(Path ref, Path got, List<String> subPaths) throws IOException {
        List<String> diffs = new ArrayList<>();
        TreeSet<String> a = list(ref, subPaths), b = list(got, subPaths);
        for (String f : a) {
            if (!b.contains(f)) {
                diffs.add("missing: " + f);
            }
        }
        for (String f : b) {
            if (!a.contains(f)) {
                diffs.add("extra: " + f);
            }
        }
        for (String f : a) {
            if (b.contains(f)) {
                String d = compareFile(ref.resolve(f), got.resolve(f));
                if (d != null) {
                    diffs.add(f + ": " + d);
                }
            }
        }
        return diffs;
    }

    static TreeSet<String> list(Path dir, List<String> subPaths) throws IOException {
        TreeSet<String> r = new TreeSet<>();
        if (!Files.isDirectory(dir)) {
            return r;
        }
        try (Stream<Path> s = Files.walk(dir)) {
            s.filter(Files::isRegularFile)
                    .map(p -> dir.relativize(p).toString().replace(java.io.File.separatorChar, '/'))
                    .filter(p -> subPaths.isEmpty() || subPaths.stream().anyMatch(p::startsWith))
                    .forEach(r::add);
        }
        return r;
    }

    /** null if equivalent, else a description of the first difference. */
    public static String compareFile(Path ref, Path got) throws IOException {
        String n = ref.getFileName().toString().toLowerCase(Locale.ROOT);
        byte[] x = Files.readAllBytes(ref), y = Files.readAllBytes(got);
        if (Arrays.equals(x, y)) {
            return null;
        }
        if (n.endsWith(".png")) {
            return compareImages(x, y);
        }
        if (TEXT.stream().anyMatch(n::endsWith)) {
            String s = norm(x), t = norm(y);
            if (s.equals(t)) {
                return null;
            }
            int i = 0;
            while (i < Math.min(s.length(), t.length()) && s.charAt(i) == t.charAt(i)) {
                i++;
            }
            int line = (int) s.substring(0, i).chars().filter(c -> c == '\n').count() + 1;
            return "text differs at line " + line + ": ref «" + snippet(s, i) + "» got «" + snippet(t, i) + "»";
        }
        int i = 0;
        while (i < Math.min(x.length, y.length) && x[i] == y[i]) {
            i++;
        }
        return "bytes differ at " + i + " (sizes " + x.length + " / " + y.length + ")";
    }

    private static String norm(byte[] b) {
        return new String(b, java.nio.charset.StandardCharsets.ISO_8859_1).replace("\r\n", "\n");
    }

    private static String snippet(String s, int i) {
        int a = Math.max(0, i - 20), e = Math.min(s.length(), i + 40);
        return s.substring(a, e).replace("\n", "\\n");
    }

    private static String kind(Picture i) {
        return i.indexed() ? "indexed" : i.opaque() ? "rgb" : "rgba";
    }

    private static String compareImages(byte[] x, byte[] y) throws IOException {
        Picture a = Png.read(x), b = Png.read(y);
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) {
            return "size " + a.getWidth() + "x" + a.getHeight() + " / " + b.getWidth() + "x" + b.getHeight();
        }
        if (!kind(a).equals(kind(b))) {
            return "colour type " + kind(a) + " / " + kind(b);
        }
        int w = a.getWidth(), h = a.getHeight();
        if (a.indexed()) {
            for (int yy = 0; yy < h; yy++) {
                for (int xx = 0; xx < w; xx++) {
                    if (a.index(xx, yy) != b.index(xx, yy)) {
                        return "index differs at (" + xx + "," + yy + "): " + a.index(xx, yy) + " / " + b.index(xx, yy);
                    }
                }
            }
            int[] ca = a.palette(), cb = b.palette();
            for (int i = 0; i < Math.min(ca.length, cb.length); i++) {
                if (ca[i] != cb[i]) {
                    return String.format(Locale.ROOT, "palette entry %d: %08x / %08x", i, ca[i], cb[i]);
                }
            }
            return null;
        }
        for (int yy = 0; yy < h; yy++) {
            for (int xx = 0; xx < w; xx++) {
                int p = a.getRGB(xx, yy), q = b.getRGB(xx, yy);
                if (p != q && !((p >>> 24) == 0 && (q >>> 24) == 0)) {
                    return String.format(Locale.ROOT, "pixel (%d,%d): %08x / %08x", xx, yy, p, q);
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ manifests

    /**
     * Content fingerprint consistent with {@link #compareFile}: images hashed on their decoded content
     * (colour type, size, indices + palette or ARGB with fully transparent pixels zeroed), text after CR/LF
     * normalisation, anything else on its bytes. Lets a test check outputs without keeping the reference files.
     */
    public static String contentHash(Path f) throws IOException {
        String n = f.getFileName().toString().toLowerCase(Locale.ROOT);
        byte[] x = Files.readAllBytes(f);
        java.security.MessageDigest md;
        try {
            md = java.security.MessageDigest.getInstance("SHA-1");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        if (n.endsWith(".png")) {
            // buffered: a pixel at a time straight into the digest takes minutes on a phone
            java.io.DataOutputStream o = new java.io.DataOutputStream(new java.io.BufferedOutputStream(
                    new java.security.DigestOutputStream(OutputStreamNull.INSTANCE, md), 1 << 16));
            Picture i = Png.read(x);
            int w = i.getWidth(), h = i.getHeight();
            o.writeUTF(kind(i));
            o.writeInt(w);
            o.writeInt(h);
            if (i.indexed()) {
                for (int yy = 0; yy < h; yy++) {
                    for (int xx = 0; xx < w; xx++) {
                        o.writeByte(i.index(xx, yy));
                    }
                }
                for (int c : i.palette()) {
                    o.writeInt(c);
                }
            } else {
                for (int yy = 0; yy < h; yy++) {
                    for (int xx = 0; xx < w; xx++) {
                        int v = i.getRGB(xx, yy);
                        o.writeInt((v >>> 24) == 0 ? 0 : v);
                    }
                }
            }
            o.flush();
        } else if (TEXT.stream().anyMatch(n::endsWith)) {
            md.update(norm(x).getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        } else {
            md.update(x);
        }
        return java.util.HexFormat.of().formatHex(md.digest());
    }

    private static final class OutputStreamNull extends java.io.OutputStream {
        static final OutputStreamNull INSTANCE = new OutputStreamNull();

        @Override
        public void write(int b) {
        }

        @Override
        public void write(byte[] b, int off, int len) {
        }
    }

    /** Manifest text: one {@code <hash>  <relative path>} line per file, sorted by path. */
    public static String manifest(Path dir, List<String> subPaths, java.util.function.Predicate<String> keep)
            throws IOException {
        StringBuilder sb = new StringBuilder();
        for (String f : list(dir, subPaths)) {
            if (keep.test(f)) {
                sb.append(contentHash(dir.resolve(f))).append("  ").append(f).append('\n');
            }
        }
        return sb.toString();
    }

    /** Differences between a manifest and a directory (only the files listed in the manifest are checked). */
    public static List<String> verify(String manifest, Path dir) throws IOException {
        List<String> diffs = new ArrayList<>();
        for (String line : manifest.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            String hash = line.substring(0, 40), f = line.substring(42);
            Path p = dir.resolve(f);
            if (!Files.isRegularFile(p)) {
                diffs.add("missing: " + f);
            } else if (!contentHash(p).equals(hash)) {
                diffs.add("differs: " + f);
            }
        }
        return diffs;
    }

    public static void main(String[] args) throws IOException {
        if (args.length >= 2 && args[0].equals("--manifest")) {
            // AssetCompare --manifest <dir> [sub-path...] : print a manifest
            System.out.print(manifest(Path.of(args[1]), Arrays.stream(args).skip(2).toList(), f -> true));
            return;
        }
        if (args.length < 2) {
            System.err.println("usage: AssetCompare <reference dir> <generated dir> [sub-path...]");
            System.exit(2);
        }
        List<String> sub = Arrays.stream(args).skip(2).collect(Collectors.toList());
        List<String> d = compare(Path.of(args[0]), Path.of(args[1]), sub);
        d.forEach(System.out::println);
        int n = list(Path.of(args[0]), sub).size();
        System.out.println(d.isEmpty() ? "IDENTICAL (" + n + " files)" : d.size() + " difference(s) / " + n + " reference files");
        System.exit(d.isEmpty() ? 0 : 1);
    }
}
