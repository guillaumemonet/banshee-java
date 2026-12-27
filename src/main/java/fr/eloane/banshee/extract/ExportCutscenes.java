package fr.eloane.banshee.extract;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Exports the intro / ending cut-scene pictures with their real palettes.
 *
 * <p>Pictures: 320x256, 4 interleaved bitplanes ({@code introseq.00x}, {@code endseq1/2.00x} on disk 1).
 * Palettes: 16 colours of 3 words (R,G,B, low byte kept) in the game executable: intro, endings,
 * and two fade variants (exported as palettes only).
 *
 * <p>Outputs: {@code assets/screens/cutscenes/<name>_<nnn>.png} (indexed, no transparency),
 * {@code assets/palettes/cutscene_*.gpl} and {@code .png} (256x16 RGB swatch).
 */
public final class ExportCutscenes {

    private ExportCutscenes() {
    }

    private static int[] pal(byte[] h0, int off) {
        return ExportHud.rgbWords(h0, off, 16);
    }

    public static void run(Ctx c) {
        byte[] h0 = c.hunk(0);
        Path u = c.extracted().resolve("unpacked").resolve("disk1");
        Path out = c.mk("screens", "cutscenes");
        Path paldir = c.mk("palettes");
        Map<String, Integer> pals = new LinkedHashMap<>();
        pals.put("cutscene_intro", 0x3426);
        pals.put("cutscene_ending", 0x33c6);
        pals.put("cutscene_fade_dark", 0x3486);
        pals.put("cutscene_alt", 0x34e6);
        for (var e : pals.entrySet()) {
            int[] p = pal(h0, e.getValue());
            StringBuilder g = new StringBuilder(String.format("GIMP Palette\nName: banshee %s\nColumns: 16\n#\n",
                    e.getKey()));
            for (int col : p) {
                g.append(ExportHud.gplRow(col)).append('\n');
            }
            Ctx.writeText(paldir.resolve(e.getKey() + ".gpl"), g.toString());
            int[] sw = new int[256 * 16];
            for (int i = 0; i < sw.length; i++) {
                sw[i] = 0xff000000 | p[(i % 256) / 16];
            }
            Img.rgb(256, 16, sw).save(paldir.resolve(e.getKey() + ".png"));
        }

        List<String> names;
        try (Stream<Path> s = Files.list(u)) {
            names = s.map(p -> p.getFileName().toString()).filter(n -> n.matches("(intro|end)seq.*")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        int count = 0;
        for (String f : names) {
            int[] p = pal(h0, pals.get(f.startsWith("intro") ? "cutscene_intro" : "cutscene_ending"));
            byte[] idx = Amiga.toBytes(Amiga.planar(Ctx.read(u.resolve(f)), 0, 320, 256, 4, true));
            Img im = Img.indexed(320, 256, idx, p);
            im.save(out.resolve(f.replace('.', '_') + ".png"));
            count++;
        }
        System.out.println("cut-scenes: " + count + " pictures");
    }

    public static void main(String[] a) {
        run(Ctx.ofRoot(Path.of(a[0])));
    }
}
