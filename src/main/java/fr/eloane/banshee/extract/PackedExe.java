package fr.eloane.banshee.extract;

import fr.eloane.kit.amiga.HunkFile;
import fr.eloane.kit.amiga.pack.Rnc;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Unpacks an AmigaDOS executable crunched with the RNC ProPack executable packer (hunks and RNC streams read by
 * amiga-port-kit).
 *
 * <p>The packed file is a normal hunk executable: hunk 0 is the decruncher stub, then each packed
 * CODE/DATA hunk holds {@code allocBytes:u32 allocLongsAndMemFlags:u32} followed by an RNC
 * stream (method 1 or 2) whose output is the original hunk; BSS hunks are the decruncher's work buffers.
 * The unpacked hunks are returned in file order, exactly as the decompressor produces them
 * (relocation info included, not applied) — these are {@code extracted/bans_exe/bans_h0..h3.bin}.
 */
public final class PackedExe {

    private static final int RNC_AT = 8;

    private PackedExe() {
    }

    public static List<byte[]> unpackHunks(byte[] exe) {
        List<byte[]> out = new ArrayList<>();
        for (HunkFile.Hunk h : HunkFile.read(exe).hunks()) {
            byte[] d = h.data();
            if (d.length > RNC_AT + Rnc.HEADER && Rnc.is(d, RNC_AT)) {
                out.add(Rnc.unpack(Arrays.copyOfRange(d, RNC_AT, d.length)));
            }
        }
        if (out.isEmpty()) {
            throw new IllegalArgumentException("no RNC-packed hunk found");
        }
        return out;
    }
}
