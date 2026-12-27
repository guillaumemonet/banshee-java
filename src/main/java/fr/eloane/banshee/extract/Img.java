package fr.eloane.banshee.extract;

import fr.eloane.kit.display.image.Picture;
import fr.eloane.kit.display.image.Png;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Minimal image model (grey, palette, RGB, RGBA), with PNG output.
 *
 * <ul>
 *   <li>{@link Mode#P}: 8-bit indices + 256-entry RGB palette, optional transparent index ({@code transparency=}).</li>
 *   <li>{@link Mode#L}: 8-bit grey.</li>
 *   <li>{@link Mode#RGB} / {@link Mode#RGBA}: pixels as {@code 0xAARRGGBB} ints (alpha ignored for RGB).</li>
 * </ul>
 */
public final class Img {

    public enum Mode { P, L, RGB, RGBA }

    public final Mode mode;
    public final int w;
    public final int h;
    /** P / L: one byte per pixel. */
    public final byte[] px;
    /** RGB / RGBA: one ARGB int per pixel. */
    public final int[] argb;
    /** P: 256 RGB entries ({@code 0xRRGGBB}). */
    public final int[] pal;
    /** P: transparent index or -1. */
    public int transparent = -1;

    private Img(Mode mode, int w, int h, byte[] px, int[] argb, int[] pal) {
        this.mode = mode;
        this.w = w;
        this.h = h;
        this.px = px;
        this.argb = argb;
        this.pal = pal;
    }

    /** Indexed image; {@code pal} is padded with black to 256 entries (like {@code putpalette}). */
    public static Img indexed(int w, int h, byte[] px, int[] pal) {
        int[] p = Arrays.copyOf(pal, 256);
        if (pal.length > 256) {
            p = Arrays.copyOf(pal, 256);
        }
        return new Img(Mode.P, w, h, px, null, p);
    }

    public static Img gray(int w, int h, byte[] px) {
        return new Img(Mode.L, w, h, px, null, null);
    }

    public static Img rgb(int w, int h, int[] argb) {
        return new Img(Mode.RGB, w, h, null, argb, null);
    }

    public static Img rgba(int w, int h, int[] argb) {
        return new Img(Mode.RGBA, w, h, null, argb, null);
    }

    public static Img rgba(int w, int h) {
        return rgba(w, h, new int[w * h]);
    }

    public Img transparent(int index) {
        this.transparent = index;
        return this;
    }

    public int index(int x, int y) {
        return px[y * w + x] & 0xff;
    }

    /** Pixel as ARGB whatever the mode (P: palette colour, alpha 0 for the transparent index). */
    public int argbAt(int i) {
        return switch (mode) {
            case P -> {
                int k = px[i] & 0xff;
                yield (k == transparent ? 0 : 0xff000000) | pal[k];
            }
            case L -> {
                int g = px[i] & 0xff;
                yield 0xff000000 | g << 16 | g << 8 | g;
            }
            case RGB -> 0xff000000 | argb[i];
            case RGBA -> argb[i];
        };
    }

    /** {@code im.convert('RGB')}. */
    public Img toRgb() {
        int[] a = new int[w * h];
        for (int i = 0; i < a.length; i++) {
            a[i] = 0xff000000 | argbAt(i);
        }
        return rgb(w, h, a);
    }

    // ------------------------------------------------------------------ PNG

    /** The image as PNG, written by the studio's kit (amiga-port-kit): indexed, grey, RGB or RGBA. */
    public byte[] png() {
        try {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            switch (mode) {
                case P -> {
                    int[] argb = new int[256];
                    for (int i = 0; i < 256; i++) {
                        argb[i] = (i == transparent ? 0 : 0xff000000) | pal[i] & 0xffffff;
                    }
                    Png.writeIndexed(w, h, px, argb, o);
                }
                case L -> Png.writeGray(w, h, px, o);
                case RGB -> Png.write(new Picture(w, h, argb.clone(), true), o);
                default -> Png.write(new Picture(w, h, argb.clone(), false), o);
            }
            return o.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void save(Path f) {
        Ctx.write(f, png());
    }

    // ------------------------------------------------------------------ resize

    /** Nearest-neighbour scaling: source = floor((x + 0.5) * in / out). */
    public Img resizeNearest(int nw, int nh) {
        int[] sx = new int[nw];
        for (int x = 0; x < nw; x++) {
            sx[x] = Math.min(w - 1, (int) Math.floor((x + 0.5) * w / nw));
        }
        int[] sy = new int[nh];
        for (int y = 0; y < nh; y++) {
            sy[y] = Math.min(h - 1, (int) Math.floor((y + 0.5) * h / nh));
        }
        if (mode == Mode.P || mode == Mode.L) {
            byte[] o = new byte[nw * nh];
            for (int y = 0; y < nh; y++) {
                for (int x = 0; x < nw; x++) {
                    o[y * nw + x] = px[sy[y] * w + sx[x]];
                }
            }
            Img r = new Img(mode, nw, nh, o, null, pal);
            r.transparent = transparent;
            return r;
        }
        int[] o = new int[nw * nh];
        for (int y = 0; y < nh; y++) {
            for (int x = 0; x < nw; x++) {
                o[y * nw + x] = argb[sy[y] * w + sx[x]];
            }
        }
        return new Img(mode, nw, nh, null, o, null);
    }
}
