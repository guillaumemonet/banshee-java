package fr.eloane.banshee.extract;

/** Big-endian helpers for Amiga data. */
final class Bytes {

    private Bytes() {
    }

    static int u8(byte[] d, int o) {
        return d[o] & 0xff;
    }

    static int u16(byte[] d, int o) {
        return (d[o] & 0xff) << 8 | d[o + 1] & 0xff;
    }

    /** Big-endian 32-bit value (callers treat it as signed or mask it as needed). */
    static int u32(byte[] d, int o) {
        return (d[o] & 0xff) << 24 | (d[o + 1] & 0xff) << 16 | (d[o + 2] & 0xff) << 8 | d[o + 3] & 0xff;
    }
}
