package fr.eloane.banshee.extract;

import java.nio.file.Path;

/** WAV writer. */
public final class Media {

    private Media() {
    }

    /**
     * 8-bit mono PCM WAV from signed Amiga samples, in the reference layout
     * (44-byte header, samples converted with {@code (b + 128) & 255}).
     */
    public static void wav(byte[] signed, int off, int len, int rate, Path f) {
        Ctx.write(f, wavBytes(signed, off, len, rate));
    }

    public static byte[] wavBytes(byte[] signed, int off, int len, int rate) {
        byte[] o = new byte[44 + len];
        int dataLen = len;
        putStr(o, 0, "RIFF");
        le32(o, 4, 36 + dataLen);
        putStr(o, 8, "WAVE");
        putStr(o, 12, "fmt ");
        le32(o, 16, 16);
        le16(o, 20, 1);          // PCM
        le16(o, 22, 1);          // mono
        le32(o, 24, rate);
        le32(o, 28, rate);       // byte rate
        le16(o, 32, 1);          // block align
        le16(o, 34, 8);          // bits
        putStr(o, 36, "data");
        le32(o, 40, dataLen);
        for (int i = 0; i < len; i++) {
            o[44 + i] = (byte) (signed[off + i] + 128);
        }
        return o; // odd lengths are not padded
    }

    private static void putStr(byte[] o, int p, String s) {
        for (int i = 0; i < 4; i++) {
            o[p + i] = (byte) s.charAt(i);
        }
    }

    static void le16(byte[] o, int p, int v) {
        o[p] = (byte) v;
        o[p + 1] = (byte) (v >> 8);
    }

    static void le32(byte[] o, int p, int v) {
        le16(o, p, v);
        le16(o, p + 2, v >> 16);
    }

}
