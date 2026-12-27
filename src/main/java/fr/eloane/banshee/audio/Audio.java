package fr.eloane.banshee.audio;

import java.util.function.Function;
import fr.eloane.kit.audio.Mixer;
import fr.eloane.kit.audio.Speaker;

/**
 * The game's sound output: one mixer of the studio's kit (amiga-port-kit, kit-audio) for the music
 * and the sound effects (OpenAL on desktop, AudioTrack on Android). The sound of each game step is
 * rendered right after the step ({@link #step}), so it stays in step with the picture.
 */
public final class Audio {

    private static int rate = Mixer.RATE;
    private static Mixer mixer;
    private static volatile Speaker speaker;

    private Audio() {
    }

    /** The mixer's rate, before the first sound: the phone's own rate keeps Android's fast path. */
    public static synchronized void rate(int r) {
        if (mixer == null) {
            rate = r;
        }
    }

    public static synchronized Mixer mixer() {
        if (mixer == null) {
            mixer = new Mixer(rate);
        }
        return mixer;
    }

    /** Opens the sound output (once): {@code DesktopAudio::open}, {@code AndroidAudio::open}. */
    public static synchronized void start(Function<Mixer, Speaker> output) {
        if (speaker == null) {
            speaker = output.apply(mixer());
        }
    }

    /** The sound of one game step, after its logic. */
    public static void step() {
        Speaker s = speaker;
        if (s != null) {
            s.step();
        }
    }

    /** The pace of the steps (about 50 a second). */
    public static void pace(double stepsPerSecond) {
        Speaker s = speaker;
        if (s != null) {
            s.pace(stepsPerSecond);
        }
    }

    /** Silences the output while the game waits (window minimised). */
    public static synchronized void pause(boolean on) {
        if (speaker != null) {
            speaker.pause(on);
        }
    }

    public static synchronized void close() {
        if (speaker != null) {
            speaker.close();
            speaker = null;
        }
    }
}
