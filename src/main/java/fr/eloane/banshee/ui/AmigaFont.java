package fr.eloane.banshee.ui;

import fr.eloane.kit.display.image.Png;
import fr.eloane.kit.display.image.Picture;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The 27-line proportional menu font, extracted by {@code ExportMenuFont} into
 * {@code assets/fonts/menu_font.png} (indexed, values 0..7) and {@code menu_font.txt} (metrics).
 *
 * <p>Each byte of a string (until 0xFF) selects a glyph 16 px wide (32 px for the wide ones) and
 * 27 lines high, 3 bitplanes; the glyph replaces the screen under its mask and x advances by the
 * glyph's advance. So a glyph pixel of value v (1..7) becomes colour v of the screen palette and
 * value 0 leaves the background untouched.
 *
 * <p>Alignment of the text lists (y, x, string): x &gt; 0 = left edge at x;
 * x = 0 = centred on the 640-pixel line; x &lt; 0 = right edge at -x.
 */
public final class AmigaFont {

    public static final int HEIGHT = 27;
    /** Advance used for a byte with no glyph (same as the space glyph). */
    private static final int MISSING_ADVANCE = 10;

    private final byte[] bitmap;    // glyph sheet, one byte per pixel (0..7)
    private final int sheetW, sheetH;
    private final int[] gx = new int[256], gy = new int[256], gw = new int[256], adv = new int[256];
    private final boolean[] present = new boolean[256];

    private AmigaFont(byte[] bitmap, int w, int h) {
        this.bitmap = bitmap;
        this.sheetW = w;
        this.sheetH = h;
    }

    public static AmigaFont load(Path fontsDir) throws IOException {
        Picture img = Png.read(fontsDir.resolve("menu_font.png"));
        int w = img.getWidth(), h = img.getHeight();
        byte[] px = new byte[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int sample = img.indexed() ? img.index(x, y) : img.getRGB(x, y) & 0xff;
                px[y * w + x] = (byte) (sample & 7);
            }
        }
        AmigaFont f = new AmigaFont(px, w, h);
        for (String line : Files.readAllLines(fontsDir.resolve("menu_font.txt"), StandardCharsets.UTF_8)) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] p = line.split("\\s+");
            int c = Integer.parseInt(p[0]) & 255;
            f.gx[c] = Integer.parseInt(p[1]);
            f.gy[c] = Integer.parseInt(p[2]);
            f.gw[c] = Integer.parseInt(p[3]);
            f.adv[c] = Integer.parseInt(p[4]);
            f.present[c] = true;
        }
        return f;
    }

    /** Width in pixels of a string in game encoding (sum of advances). */
    public int width(String s) {
        int w = 0;
        for (int i = 0; i < s.length(); i++) {
            int c = s.charAt(i) & 255;
            w += present[c] ? adv[c] : MISSING_ADVANCE;
        }
        return w;
    }

    /**
     * Draws with the original alignment rule (x &gt; 0 left, x = 0 centred on {@code lineWidth},
     * x &lt; 0 right-aligned at -x).
     *
     * @param colourBase added to every glyph value (0 = colours 1..7 as in the original)
     */
    public void drawAligned(IndexedFrame f, String s, int x, int y, int colourBase) {
        int px;
        if (x > 0) px = x;
        else if (x == 0) px = (f.width - width(s)) / 2;
        else px = -x - width(s);
        draw(f, s, px, y, colourBase);
    }

    /** Draws at pixel x (left), y (top). */
    public void draw(IndexedFrame f, String s, int x, int y, int colourBase) {
        for (int i = 0; i < s.length(); i++) {
            int c = s.charAt(i) & 255;
            if (!present[c]) {
                x += MISSING_ADVANCE;
                continue;
            }
            int w = gw[c];
            for (int yy = 0; yy < HEIGHT; yy++) {
                int sy = gy[c] + yy, dy = y + yy;
                if (sy >= sheetH || dy < 0 || dy >= f.height) continue;
                for (int xx = 0; xx < w; xx++) {
                    int sx = gx[c] + xx, dx = x + xx;
                    if (sx >= sheetW || dx < 0 || dx >= f.width) continue;
                    int v = bitmap[sy * sheetW + sx];
                    if (v != 0) f.pixels[dy * f.width + dx] = (byte) (v + colourBase);
                }
            }
            x += adv[c];
        }
    }
}
