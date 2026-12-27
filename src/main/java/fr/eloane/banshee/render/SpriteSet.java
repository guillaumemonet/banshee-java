package fr.eloane.banshee.render;

import fr.eloane.kit.display.image.Picture;
import fr.eloane.kit.display.image.Png;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * A set of exported sprites turned back into colour numbers: each opaque pixel of the RGBA pictures is mapped to
 * the nearest of the 64 play colours of a reference palette (the palette the set was exported with), so the
 * renderer can compose on colour numbers. Frames are numbered as the game does (1-based: frame N is the file of
 * id N-1); the gun shots are numbered from 0x400.
 */
final class SpriteSet {

    /** A sprite: size, hotspot, colour numbers ({@link #CLEAR} = transparent). */
    record Sprite(int w, int h, int hotX, int hotY, byte[] pix) { }

    static final byte CLEAR = (byte) 0xff;

    private final Path dir;
    private final int[] palette;
    private final Map<Integer, String> files = new HashMap<>();
    private final Map<Integer, int[]> hot = new HashMap<>();
    private final Map<Integer, Sprite> cache = new HashMap<>();
    private final Map<Integer, Integer> nearest = new HashMap<>();

    private SpriteSet(Path dir, int[] palette) {
        this.dir = dir;
        this.palette = palette;
    }

    /** A sprite set {@code dir/<name>.json} (ids 0-based, hotspots in the description). */
    static SpriteSet load(Path dir, int[] palette) throws IOException {
        SpriteSet s = new SpriteSet(dir, palette);
        for (Object o : Json.list(Json.read(dir.resolve(dir.getFileName() + ".json")))) {
            Map<String, Object> e = Json.map(o);
            int id = Json.num(e.get("id")) + 1;
            s.files.put(id, (String) e.get("file"));
            s.hot.put(id, new int[]{Json.num(e.get("hotspot_x")), Json.num(e.get("hotspot_y"))});
        }
        return s;
    }

    /** The gun shots: frames 0x400 on, hotspot = origin of the shape. */
    static SpriteSet loadShots(Path dir, int[] palette) throws IOException {
        SpriteSet s = new SpriteSet(dir, palette);
        for (Object o : Json.list(Json.read(dir.resolve("player_shots.json")))) {
            Map<String, Object> e = Json.map(o);
            int id = Json.num(e.get("frame"));
            s.files.put(id, (String) e.get("file"));
            s.hot.put(id, new int[]{Json.num(e.get("x_origin")), Json.num(e.get("y_origin"))});
        }
        return s;
    }

    /** The sprite of a frame number, null if the set has none. */
    Sprite get(int frame) {
        Sprite s = cache.get(frame);
        if (s != null || cache.containsKey(frame)) return s;
        String f = files.get(frame);
        if (f != null && Files.exists(dir.resolve(f))) {
            try {
                s = decode(Png.read(dir.resolve(f)), hot.get(frame));
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        }
        cache.put(frame, s);
        return s;
    }

    private Sprite decode(Picture img, int[] hs) {
        int w = img.getWidth(), h = img.getHeight();
        byte[] pix = new byte[w * h];
        int clear = img.indexed() ? img.transparentIndex() : -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = img.getRGB(x, y);
                boolean none = (clear >= 0 && img.index(x, y) == clear) || (argb >>> 24) < 128;
                pix[y * w + x] = none ? CLEAR : (byte) colour(argb & 0xffffff);
            }
        }
        return new Sprite(w, h, hs[0], hs[1], pix);
    }

    private int colour(int rgb) {
        Integer c = nearest.get(rgb);
        if (c != null) return c;
        int best = 0;
        long bestD = Long.MAX_VALUE;
        for (int i = 0; i < 64; i++) {
            int q = palette[i];
            long dr = ((q >> 16) & 255) - ((rgb >> 16) & 255);
            long dg = ((q >> 8) & 255) - ((rgb >> 8) & 255);
            long db = (q & 255) - (rgb & 255);
            long d = dr * dr + dg * dg + db * db;
            if (d < bestD) {
                bestD = d;
                best = i;
                if (d == 0) break;
            }
        }
        nearest.put(rgb, best);
        return best;
    }
}
