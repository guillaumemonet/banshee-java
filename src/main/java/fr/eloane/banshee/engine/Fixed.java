package fr.eloane.banshee.engine;

/**
 * The integer arithmetic of the original machine that changes trajectories: 16-bit words that wrap,
 * signed or unsigned views, rotations. Every such operation of the engine goes through here.
 */
public final class Fixed {

    private Fixed() {
    }

    /** A value kept as a signed 16-bit word. */
    public static int w(int v) {
        return (short) v;
    }

    /** A value kept as an unsigned 16-bit word. */
    public static int uw(int v) {
        return v & 0xffff;
    }

    /** Low byte replaced by {@code low byte - b}, high byte unchanged (8-bit subtract inside a word). */
    public static int subLowByte(int word, int b) {
        return (word & 0xff00) | ((word - b) & 0xff);
    }

    /** 16-bit rotate right. */
    public static int ror16(int v, int n) {
        v &= 0xffff;
        n &= 15;
        return ((v >>> n) | (v << (16 - n))) & 0xffff;
    }
}
