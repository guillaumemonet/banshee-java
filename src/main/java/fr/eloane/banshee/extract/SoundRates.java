package fr.eloane.banshee.extract;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Sets each sound-effect WAV to the rate the game plays it at ({@code sound_rates.txt}, one
 * {@code file rate} line per sample). {@link ExportAll} writes them at 11025 Hz; only the rate
 * fields of the WAV header change.
 */
public final class SoundRates {

    private SoundRates() {
    }

    public static void run(Ctx c) {
        Path snd = c.assets().resolve("sound");
        for (String line : table().split("\n")) {
            line = line.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] p = line.split("\\s+");
            setRate(snd.resolve(p[0]), Integer.parseInt(p[1]));
        }
    }

    private static void setRate(Path wav, int rate) {
        try {
            byte[] d = Files.readAllBytes(wav);
            le32(d, 24, rate);           // sample rate
            le32(d, 28, rate);           // byte rate (8-bit mono)
            Files.write(wav, d);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void le32(byte[] d, int p, int v) {
        d[p] = (byte) v;
        d[p + 1] = (byte) (v >> 8);
        d[p + 2] = (byte) (v >> 16);
        d[p + 3] = (byte) (v >> 24);
    }

    private static String table() {
        try (InputStream in = SoundRates.class.getResourceAsStream("sound_rates.txt")) {
            if (in == null) {
                throw new IllegalStateException("sound_rates.txt missing");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
