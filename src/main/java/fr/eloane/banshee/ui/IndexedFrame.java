package fr.eloane.banshee.ui;

import fr.eloane.kit.display.image.Png;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * A chunky emulation of the Amiga 8-bitplane screen: one palette index per pixel, converted to RGB
 * with a 256-colour palette at display time, so palette fades and copper colour splits can be
 * reproduced exactly like the original (instead of alpha blending).
 */
public final class IndexedFrame {

    public final int width, height;
    public final byte[] pixels;

    public IndexedFrame(int width, int height) {
        this.width = width;
        this.height = height;
        this.pixels = new byte[width * height];
    }

    public void clear(int index) {
        Arrays.fill(pixels, (byte) index);
    }

    public void copyFrom(IndexedFrame o) {
        System.arraycopy(o.pixels, 0, pixels, 0, Math.min(pixels.length, o.pixels.length));
    }

    /** Copies a rectangle from {@code src} (same size frame), used to restore a background strip. */
    public void copyRect(IndexedFrame src, int x, int y, int w, int h) {
        for (int yy = Math.max(0, y); yy < Math.min(height, y + h); yy++) {
            int x0 = Math.max(0, x), x1 = Math.min(width, x + w);
            if (x1 > x0) System.arraycopy(src.pixels, yy * width + x0, pixels, yy * width + x0, x1 - x0);
        }
    }

    /**
     * Converts to RGB into {@code out} (an opaque picture of the same size).
     *
     * @param pal       0xRRGGBB per index (256 entries)
     * @param bandPal   optional palette used for rows [bandY0, bandY1) (copper split), may be null
     */
    public void toRgb(fr.eloane.kit.display.image.Picture out, int[] pal, int[] bandPal, int bandY0, int bandY1) {
        int[] dst = out.pixels();
        for (int y = 0; y < height; y++) {
            int[] p = (bandPal != null && y >= bandY0 && y < bandY1) ? bandPal : pal;
            int o = y * width;
            for (int x = 0; x < width; x++) dst[o + x] = p[pixels[o + x] & 255];
        }
    }

    /** An indexed picture: pixels + its palette (0xRRGGBB, 256 entries, missing entries black). */
    public record Picture(IndexedFrame frame, int[] palette) { }

    /** Loads an indexed (palette) PNG keeping the indices. */
    public static Picture loadIndexedPng(Path p) throws IOException {
        fr.eloane.kit.display.image.Picture img = Png.read(p);
        if (!img.indexed()) {
            throw new IOException("not an indexed PNG: " + p);
        }
        IndexedFrame f = new IndexedFrame(img.getWidth(), img.getHeight());
        for (int y = 0; y < f.height; y++) {
            for (int x = 0; x < f.width; x++) f.pixels[y * f.width + x] = (byte) img.index(x, y);
        }
        int[] cm = img.palette();
        int[] pal = new int[256];
        int n = Math.min(256, cm.length);
        for (int i = 0; i < n; i++) pal[i] = cm[i] & 0xffffff;
        return new Picture(f, pal);
    }
}
