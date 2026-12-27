package fr.eloane.banshee.audio;

import fr.eloane.kit.audio.Paula;
import fr.eloane.kit.audio.ProTracker;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A ProTracker module of the game, played by the kit's replayer (PT2.3 semantics) on its own Paula,
 * mixed with the sound effects.
 */
public final class Music implements AutoCloseable {

    private final Paula paula;
    private final ProTracker player;

    private Music(byte[] module) throws IOException {
        paula = new Paula(Audio.mixer().rate());
        player = ProTracker.of(module, paula);
        Audio.mixer().add(paula);
    }

    public static Music load(Path p) throws IOException {
        return new Music(Files.readAllBytes(p));
    }

    /** Plays the song from the beginning. */
    public void start() {
        player.start();
    }

    /** Fades the song out linearly over {@code millis} ms, then stops. */
    public void fadeOut(int millis) {
        player.fadeOut(millis);
    }

    public boolean isPlaying() {
        return player.playing();
    }

    /** Music volume 0..1 (smoothed). */
    public void setVolume(float v) {
        player.volume(v);
    }

    @Override
    public void close() {
        player.stop();
        Audio.mixer().remove(paula);
    }
}
